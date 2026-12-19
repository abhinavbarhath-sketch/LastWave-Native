/*
 * Copyright (C) 2026 LastWave Authors (https://github.com/Clash-Projects/LastWave-Native)
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

#include "Spatial8DNode.h"

#include <algorithm>
#include <cmath>
#include <utility>

namespace lastwave::audio {
namespace {

constexpr double kPi = 3.1415926535897932384626433832795;
constexpr double kHeadRadiusM = 0.0875;
constexpr double kSpeedOfSound = 343.0;
constexpr double kReferenceDistanceM = 1.5;

// Wet-path output ceiling: -1.0 dBFS sample peak. Resonant HRTF peaks and
// dense reflections can exceed the old 0.999 ceiling audibly; the downstream
// 4x true-peak limiter still guards inter-sample peaks.
constexpr float kOutputCeiling = 0.891251f;

double normalizeAzimuth(double rad) noexcept {
    double a = std::fmod(rad, 2.0 * kPi);
    if (a > kPi) a -= 2.0 * kPi;
    if (a < -kPi) a += 2.0 * kPi;
    return a;
}

double degToRad(double deg) noexcept { return deg * kPi / 180.0; }
double radToDeg(double rad) noexcept { return rad * 180.0 / kPi; }

// Signed Woodworth ITD in seconds: positive means the right ear is first.
double itdSeconds(double azimuthRad) noexcept {
    const double a = normalizeAzimuth(azimuthRad);
    const double mag = std::abs(a);
    const double folded = mag <= kPi / 2.0 ? mag : kPi - mag;
    const double magnitude = (kHeadRadiusM / kSpeedOfSound) * (folded + std::sin(folded));
    return a < 0.0 ? -magnitude : magnitude;
}

float finiteOr(float value, float fallback) noexcept {
    return std::isfinite(value) ? value : fallback;
}

double clampElevationRad(double rad) noexcept {
    return std::clamp(rad, degToRad(-45.0), degToRad(90.0));
}

void applyFarEarSmoothing(float* fir, std::size_t taps) noexcept {
    // One [0.2, 0.6, 0.2] pass: the FIR stand-in for the head-shadow LP so a
    // procedural HRIR's far ear darkens like the analytical path does.
    for (std::size_t i = taps; i-- > 0;) {
        const float left = i >= 1 ? fir[i - 1] : 0.0f;
        const float center = fir[i];
        const float right = i + 1 < taps ? fir[i + 1] : 0.0f;
        fir[i] = 0.2f * left + 0.6f * center + 0.2f * right;
    }
}

} // namespace

Spatial8DNode::~Spatial8DNode() {
    delete hrtfGridPtr_.load(std::memory_order_relaxed);
    for (const HrtfGrid* retired : retiredGrids_) delete retired;
}

void Spatial8DNode::publishGrid(const HrtfGrid* grid) noexcept {
    const HrtfGrid* previous = hrtfGridPtr_.exchange(grid, std::memory_order_acq_rel);
    if (previous == nullptr) return;
    // Keep the previous grid alive until three newer publications have
    // replaced it; audio blocks are milliseconds long while publications
    // are user-triggered file loads, so no reader can still hold it.
    const HrtfGrid* stale = retiredGrids_[retiredGridHead_];
    retiredGrids_[retiredGridHead_] = previous;
    retiredGridHead_ = (retiredGridHead_ + 1) % retiredGrids_.size();
    delete stale;
}

// RBJ biquad coefficients (same formulas as DspProcessor::Biquad).
Spatial8DNode::Biquad Spatial8DNode::makeLowPass(double sr, double freqHz, double q) noexcept {
    const double w = 2.0 * kPi * std::min(freqHz, sr * 0.45) / sr;
    const double cosW = std::cos(w);
    const double alpha = std::sin(w) / (2.0 * std::max(q, 0.01));
    const double a0 = 1.0 + alpha;
    Spatial8DNode::Biquad b;
    b.b0 = ((1.0 - cosW) * 0.5) / a0;
    b.b1 = (1.0 - cosW) / a0;
    b.b2 = ((1.0 - cosW) * 0.5) / a0;
    b.a1 = (-2.0 * cosW) / a0;
    b.a2 = (1.0 - alpha) / a0;
    return b;
}

Spatial8DNode::Biquad Spatial8DNode::makeHighPass(double sr, double freqHz, double q) noexcept {
    const double w = 2.0 * kPi * std::min(freqHz, sr * 0.45) / sr;
    const double cosW = std::cos(w);
    const double alpha = std::sin(w) / (2.0 * std::max(q, 0.01));
    const double a0 = 1.0 + alpha;
    Spatial8DNode::Biquad b;
    b.b0 = ((1.0 + cosW) * 0.5) / a0;
    b.b1 = (-(1.0 + cosW)) / a0;
    b.b2 = ((1.0 + cosW) * 0.5) / a0;
    b.a1 = (-2.0 * cosW) / a0;
    b.a2 = (1.0 - alpha) / a0;
    return b;
}

void Spatial8DNode::buildCrossover(double cutoffHz) noexcept {
    // Linkwitz-Riley 4: a Butterworth-2 biquad cascaded with itself per
    // band (Q = 1/sqrt(2) twice). LP+HP then sums coherent with unit
    // magnitude at every frequency (the LR property, -6 dB per band at fc)
    // — the previous Butterworth-4 Q pair (0.541/1.307) summed to +3 dB at
    // fc instead. Coefficients swap with filter state retained; the
    // transient settles in ~1 ms at these cutoffs and the wet ramp masks it.
    constexpr std::array<double, 2> kButterQ{0.7071067811865476, 0.7071067811865476};
    const double fc = std::clamp(cutoffHz, 40.0, std::min(300.0, sampleRate_ * 0.45));
    for (std::size_t ch = 0; ch < 2; ++ch) {
        for (std::size_t k = 0; k < 2; ++k) {
            // Preserve DF-II state across the coefficient swap: assigning a
            // fresh biquad would zero z1/z2 and click/drop level per rebuild
            // (the cutoff slider drags through per-block rebuilds).
            const double lpZ1 = lpBand_[ch][k].z1;
            const double lpZ2 = lpBand_[ch][k].z2;
            const double hpZ1 = hpBand_[ch][k].z1;
            const double hpZ2 = hpBand_[ch][k].z2;
            lpBand_[ch][k] = makeLowPass(sampleRate_, fc, kButterQ[k]);
            hpBand_[ch][k] = makeHighPass(sampleRate_, fc, kButterQ[k]);
            lpBand_[ch][k].z1 = lpZ1;
            lpBand_[ch][k].z2 = lpZ2;
            hpBand_[ch][k].z1 = hpZ1;
            hpBand_[ch][k].z2 = hpZ2;
        }
    }
    crossoverHz_ = fc;
}

void Spatial8DNode::buildBuiltInGrid() noexcept {
    // Procedural KEMAR-style grid: HRIRs synthesized from the same Woodworth
    // ITD / equal-power ILD / head-shadow model as the analytical backend,
    // with a fractional-delay delta per ear plus an elevation pinna notch.
    // This is a stand-in dataset, not measured HRTFs — loadHrtfGrid()
    // replaces it wholesale with a real (e.g. SOFA-derived) set.
    constexpr std::array<double, 6> kElevations{-45.0, -15.0, 0.0, 30.0, 60.0, 90.0};
    constexpr std::size_t kAzimuthSteps = 24;
    const double itdMaxSamples =
        std::abs(itdSeconds(kPi / 2.0)) * sampleRate_;
    const std::size_t taps = static_cast<std::size_t>(std::clamp(
        std::ceil(itdMaxSamples) + 48.0, 128.0, static_cast<double>(kMaxFirTaps)));
    constexpr double kHeadroom = 8.0;

    auto* grid = new HrtfGrid();
    grid->profileId = 1;
    grid->taps = taps;
    grid->dirs = kAzimuthSteps * kElevations.size();
    grid->azDeg.reserve(grid->dirs);
    grid->elDeg.reserve(grid->dirs);
    grid->firL.assign(grid->dirs * taps, 0.0f);
    grid->firR.assign(grid->dirs * taps, 0.0f);

    std::size_t dir = 0;
    for (const double elDeg : kElevations) {
        const double elRad = degToRad(elDeg);
        const double cosEl = std::max(0.0, std::cos(elRad));
        const double notchHz = 6000.0 + 4000.0 * (elDeg + 45.0) / 135.0;
        const std::size_t notchDelay = static_cast<std::size_t>(std::max(
            1.0, std::round(sampleRate_ / notchHz)));
        const float notchGain = static_cast<float>(0.35 * std::abs(std::sin(elRad)));
        for (std::size_t step = 0; step < kAzimuthSteps; ++step) {
            const double azDeg = -180.0 + static_cast<double>(step) * (360.0 / static_cast<double>(kAzimuthSteps));
            const double azRad = degToRad(azDeg);
            const Coeffs c = coeffsFor(azRad, elRad, kReferenceDistanceM);
            grid->azDeg.push_back(static_cast<float>(azDeg));
            grid->elDeg.push_back(static_cast<float>(elDeg));
            float* firL = grid->firL.data() + dir * taps;
            float* firR = grid->firR.data() + dir * taps;
            const auto placeDelta = [taps](float* fir, double delaySamples, double gain) {
                const double pos = std::clamp(delaySamples + kHeadroom, 0.0, static_cast<double>(taps - 2));
                const auto base = static_cast<std::size_t>(pos);
                const float frac = static_cast<float>(pos - static_cast<double>(base));
                fir[base] += static_cast<float>(gain) * (1.0f - frac);
                fir[base + 1] += static_cast<float>(gain) * frac;
            };
            (void)cosEl;
            placeDelta(firL, c.delayL, c.gainL);
            placeDelta(firR, c.delayR, c.gainR);
            if (c.delayL > 0.0) applyFarEarSmoothing(firL, taps);
            if (c.delayR > 0.0) applyFarEarSmoothing(firR, taps);
            if (notchGain > 0.0f && notchDelay < taps) {
                for (std::size_t i = taps; i-- > notchDelay;) {
                    firL[i] -= notchGain * firL[i - notchDelay];
                    firR[i] -= notchGain * firR[i - notchDelay];
                }
            }
            ++dir;
        }
    }
    publishGrid(grid);
    hrtfProfileId_.store(1, std::memory_order_relaxed);
}

bool Spatial8DNode::loadHrtfGrid(
    const float* azimuthsDeg,
    const float* elevationsDeg,
    const float* firL,
    const float* firR,
    std::size_t directionCount,
    std::size_t tapCount) noexcept {
    if (azimuthsDeg == nullptr || elevationsDeg == nullptr || firL == nullptr || firR == nullptr ||
        directionCount == 0 || directionCount > 1024 || tapCount == 0 || tapCount > kMaxFirTaps) {
        return false;
    }
    const std::size_t total = directionCount * tapCount;
    for (std::size_t i = 0; i < directionCount; ++i) {
        if (!std::isfinite(azimuthsDeg[i]) || !std::isfinite(elevationsDeg[i])) return false;
    }
    for (std::size_t i = 0; i < total; ++i) {
        if (!std::isfinite(firL[i]) || !std::isfinite(firR[i])) return false;
    }
    auto* grid = new HrtfGrid();
    grid->profileId = 2;
    grid->dirs = directionCount;
    grid->taps = tapCount;
    grid->azDeg.assign(azimuthsDeg, azimuthsDeg + directionCount);
    grid->elDeg.assign(elevationsDeg, elevationsDeg + directionCount);
    grid->firL.assign(firL, firL + total);
    grid->firR.assign(firR, firR + total);
    publishGrid(grid);
    hrtfProfileId_.store(2, std::memory_order_relaxed);
    return true;
}

void Spatial8DNode::clearHrtfGrid() noexcept {
    publishGrid(nullptr);
    hrtfProfileId_.store(0, std::memory_order_relaxed);
}

void Spatial8DNode::configure(double sampleRate) noexcept {
    sampleRate_ = (sampleRate > 0.0 && std::isfinite(sampleRate)) ? sampleRate : 48000.0;
    buildCrossover(crossoverHz_);
    // 50 ms wet ramp and room/azimuth smoothing, derived from the actual rate
    // (a fixed per-frame step would be 2.5 ms at 384 kHz and click).
    wetRampStep_ = static_cast<float>(1.0 / std::max(1.0, 0.050 * sampleRate_));
    const double smoothAlpha = 1.0 - std::exp(-1.0 / std::max(1.0, 0.050 * sampleRate_));
    roomAlpha_ = static_cast<float>(smoothAlpha);
    azimuthAlpha_ = static_cast<float>(smoothAlpha);
    firFadeLen_ = std::max(1, static_cast<std::int32_t>(std::llround(sampleRate_ * 0.010)));

    const double scale = sampleRate_ / 44100.0;
    constexpr std::array<int, kCombs> baseCombsL{1116, 1188, 1277, 1356};
    constexpr std::array<int, kCombs> baseCombsR{1139, 1211, 1300, 1379};
    constexpr std::array<int, kAllpass> baseApL{556, 441};
    constexpr std::array<int, kAllpass> baseApR{579, 464};
    const auto scaledLen = [scale](double base, double floorLen, std::size_t cap) {
        const double v = std::clamp(std::round(base * scale), floorLen, static_cast<double>(cap));
        return static_cast<std::size_t>(v);
    };
    for (std::size_t i = 0; i < kCombs; ++i) {
        combLenL_[i] = scaledLen(static_cast<double>(baseCombsL[i]), 32.0, kMaxCombLen);
        combLenR_[i] = scaledLen(static_cast<double>(baseCombsR[i]), 32.0, kMaxCombLen);
    }
    for (std::size_t i = 0; i < kAllpass; ++i) {
        apLenL_[i] = scaledLen(static_cast<double>(baseApL[i]), 16.0, kMaxAllpassLen);
        apLenR_[i] = scaledLen(static_cast<double>(baseApR[i]), 16.0, kMaxAllpassLen);
    }
    if (hrtfProfileId_.load(std::memory_order_relaxed) != 2) {
        buildBuiltInGrid();
    }
    clearState();
}

void Spatial8DNode::clearState() noexcept {
    delayL_.fill(0.0f);
    delayR_.fill(0.0f);
    delayMid_.fill(0.0f);
    delaySide_.fill(0.0f);
    delayWrite_ = 0;
    for (auto& band : lpBand_) for (auto& bq : band) bq.clear();
    for (auto& band : hpBand_) for (auto& bq : band) bq.clear();
    lpFarMid_.fill(0.0);
    lpFarSide_.fill(0.0);
    lpDist_.fill(0.0);
    earlyBuf_.fill(0.0f);
    earlyWrite_ = 0;
    bleedHistL_.fill(0.0f);
    bleedHistR_.fill(0.0f);
    bleedWrite_ = 0;
    firActiveL_.fill(0.0f);
    firActiveR_.fill(0.0f);
    firPrevL_.fill(0.0f);
    firPrevR_.fill(0.0f);
    firTapsActive_ = 0;
    firTapsPrev_ = 0;
    firFadePos_ = 0;
    firTargetAzRad_ = 1e30;
    firTargetElRad_ = 1e30;
    for (auto& line : combL_) line.fill(0.0f);
    for (auto& line : combR_) line.fill(0.0f);
    for (auto& line : apL_) line.fill(0.0f);
    for (auto& line : apR_) line.fill(0.0f);
    combIdxL_.fill(0);
    combIdxR_.fill(0);
    combLpL_.fill(0.0f);
    combLpR_.fill(0.0f);
    apIdxL_.fill(0);
    apIdxR_.fill(0);
    active_.store(false, std::memory_order_relaxed);
    telemetryWet_.store(0.0f, std::memory_order_relaxed);
    telemetryGrDb_.store(0.0f, std::memory_order_relaxed);
}

void Spatial8DNode::reset() noexcept {
    // Orbit phase and the smoothed wet current survive (tracks join
    // gaplessly, exactly like the Kotlin stage's reset); only audio state is
    // dropped, so a re-enabled node never replays stale delay-line contents.
    clearState();
}

Spatial8DNode::Coeffs Spatial8DNode::coeffsFor(
    double azimuthRad, double elevationRad, double distanceM) const noexcept {
    const double a = normalizeAzimuth(azimuthRad);
    const double el = clampElevationRad(elevationRad);
    const double cosEl = std::cos(el);
    const double sideBase = std::abs(std::sin(a));
    const double side = sideBase * std::max(cosEl, 0.0);
    const double sr = sampleRate_;

    // Elevation projects the source onto the horizontal plane: overhead
    // sources converge to diotic (ITD/ILD -> 0), as on a real head.
    const double itd = itdSeconds(a) * sr * cosEl; // samples; + = right first
    Coeffs c;
    c.delayL = itd > 0.0 ? itd : 0.0;
    c.delayR = itd < 0.0 ? -itd : 0.0;

    // Frequency-weighted ILD with equal-power normalization: total power is
    // invariant across the orbit, so rotation produces no loudness wobble.
    const double farGain = 1.0 - 0.62 * std::pow(side, 1.5);
    double gL = a >= 0.0 ? farGain : 1.0;
    double gR = a >= 0.0 ? 1.0 : farGain;
    const double power = std::sqrt(std::max(1e-12, gL * gL + gR * gR));
    const double norm = std::sqrt(2.0) / power;
    c.gainL = gL * norm;
    c.gainR = gR * norm;

    const double pinnaDarken = 1.0 - 0.30 * std::max(0.0, std::sin(el));
    const double cutoffHz = std::max(800.0, (5200.0 - 3800.0 * sideBase) * pinnaDarken);
    const double alphaFar = 1.0 - std::exp(-2.0 * kPi * cutoffHz / sr);
    c.alphaFarL = c.delayL > 0.0 ? alphaFar : 1.0;
    c.alphaFarR = c.delayR > 0.0 ? alphaFar : 1.0;

    // Opposite-ear blend keeps hard-panned stems cohesive at front/back.
    c.cross = 0.18 * (1.0 - side);

    // Distance: inverse-law gain about the 1.5 m reference (never so hot it
    // clips at 0.5 m, never silent at 10 m) plus air-absorption roll-off
    // from 12 kHz near to 4 kHz far, log-interpolated.
    const double dist = std::clamp(
        (std::isfinite(distanceM) && distanceM > 0.0) ? distanceM : kReferenceDistanceM,
        0.5, 10.0);
    c.gainDist = std::clamp(kReferenceDistanceM / dist, 0.15, 1.5);
    const double t = (dist - 0.5) / 9.5;
    const double distCutoff = std::exp(
        std::log(12000.0) + t * (std::log(4000.0) - std::log(12000.0)));
    c.alphaDist = 1.0 - std::exp(-2.0 * kPi * distCutoff / sr);
    return c;
}

Spatial8DNode::Target Spatial8DNode::trajectoryAt(
    double phaseRad, const Spatial8DParams& params) const noexcept {
    const double elBase = clampElevationRad(
        degToRad(static_cast<double>(finiteOr(params.elevationDeg, 0.0f))));
    Target t;
    t.elRad = elBase;
    switch (params.mode) {
        case 3: // Figure-8: Lissajous weave through front/rear hemispheres.
            t.azRad = degToRad(150.0) * std::sin(phaseRad);
            t.elRad = clampElevationRad(elBase + degToRad(35.0) * std::sin(2.0 * phaseRad));
            break;
        case 4: { // Pendulum / rear-arc sweep clamped to the configured arc.
            const double arc = degToRad(std::clamp(
                static_cast<double>(finiteOr(params.arcDeg, 90.0f)), 10.0, 180.0));
            t.azRad = arc * std::sin(phaseRad);
            break;
        }
        case 1:
        default: // Circle (and manual, handled by the caller).
            t.azRad = phaseRad;
            break;
    }
    return t;
}

float Spatial8DNode::readInterpolated(const float* buf, double delaySamples) const noexcept {
    const double clamped = std::clamp(delaySamples, 0.0, static_cast<double>(kDelaySize - 2));
    const auto intPart = static_cast<int>(clamped);
    const float frac = static_cast<float>(clamped - static_cast<double>(intPart));
    const auto wi = static_cast<int>(delayWrite_);
    const float p0 = buf[static_cast<std::size_t>((wi - intPart + 1) & static_cast<int>(kDelayMask))];
    const float p1 = buf[static_cast<std::size_t>((wi - intPart) & static_cast<int>(kDelayMask))];
    const float p2 = buf[static_cast<std::size_t>((wi - intPart - 1) & static_cast<int>(kDelayMask))];
    const float p3 = buf[static_cast<std::size_t>((wi - intPart - 2) & static_cast<int>(kDelayMask))];
    // Catmull-Rom cubic: linear interpolation low-passes and combs at large
    // fractional delays; this keeps the far-ear sheen to the intended LP only.
    const float t = frac;
    const float t2 = t * t;
    const float t3 = t2 * t;
    return 0.5f * ((2.0f * p1) + (-p0 + p2) * t +
                   (2.0f * p0 - 5.0f * p1 + 4.0f * p2 - p3) * t2 +
                   (-p0 + 3.0f * p1 - 3.0f * p2 + p3) * t3);
}

float Spatial8DNode::convolveFir(const float* history, const float* fir, std::size_t taps) const noexcept {
    const std::size_t n = std::min(taps, kMaxFirTaps);
    if (n == 0) return 0.0f;
    const auto wi = static_cast<int>(delayWrite_);
    float sum = 0.0f;
    for (std::size_t d = 0; d < n; ++d) {
        sum += fir[d] * history[static_cast<std::size_t>(
            (wi - static_cast<int>(d)) & static_cast<int>(kDelayMask))];
    }
    return sum;
}

void Spatial8DNode::refreshFirTarget(const HrtfGrid& grid, double azimuthRad, double elevationRad) noexcept {
    if (grid.dirs == 0 || grid.taps == 0 || grid.taps > kMaxFirTaps) return;
    const std::size_t dirs = grid.dirs;
    const std::size_t taps = grid.taps;
    const double azDeg = radToDeg(normalizeAzimuth(azimuthRad));
    const double elDeg = std::clamp(radToDeg(elevationRad), -90.0, 90.0);

    std::size_t idx00 = 0;
    std::size_t idx10 = 0;
    std::size_t idx01 = 0;
    std::size_t idx11 = 0;
    double azWeight = 0.0;
    double elWeight = 0.0;

    // Uniform row-major layout (azimuth fastest, elevation rows) is the
    // loader contract; irregular grids fall back to nearest direction.
    std::size_t azSteps = 1;
    while (azSteps < dirs && grid.elDeg[azSteps] == grid.elDeg[0]) ++azSteps;
    const bool uniform = azSteps >= 2 && dirs % azSteps == 0 && grid.azDeg[1] != grid.azDeg[0];
    if (uniform) {
        const std::size_t elSteps = dirs / azSteps;
        const double azStart = grid.azDeg[0];
        const double azStep = static_cast<double>(grid.azDeg[1]) - azStart;
        double rel = std::fmod(azDeg - azStart, 360.0);
        if (rel < 0.0) rel += 360.0;
        if (azStep < 0.0) rel = 360.0 - rel;
        const double azPos = rel / std::abs(azStep);
        const double azFloor = std::floor(azPos);
        const std::size_t azLo = static_cast<std::size_t>(static_cast<long long>(azFloor)) % azSteps;
        const std::size_t azHi = (azLo + 1) % azSteps;
        azWeight = std::clamp(azPos - azFloor, 0.0, 1.0);

        double elMin = grid.elDeg[0];
        double elMax = grid.elDeg[0];
        for (std::size_t row = 1; row < elSteps; ++row) {
            const double e = grid.elDeg[row * azSteps];
            elMin = std::min(elMin, e);
            elMax = std::max(elMax, e);
        }
        const double elClamped = std::clamp(elDeg, elMin, elMax);
        std::size_t elLoRow = 0;
        std::size_t elHiRow = 0;
        double bestBelow = -1e30;
        double bestAbove = 1e30;
        for (std::size_t row = 0; row < elSteps; ++row) {
            const double e = grid.elDeg[row * azSteps];
            if (e <= elClamped && e > bestBelow) { bestBelow = e; elLoRow = row; }
            if (e >= elClamped && e < bestAbove) { bestAbove = e; elHiRow = row; }
        }
        const double elLoDeg = grid.elDeg[elLoRow * azSteps];
        const double elHiDeg = grid.elDeg[elHiRow * azSteps];
        elWeight = (elHiRow == elLoRow || elHiDeg <= elLoDeg)
            ? 0.0
            : std::clamp((elClamped - elLoDeg) / (elHiDeg - elLoDeg), 0.0, 1.0);
        idx00 = elLoRow * azSteps + azLo;
        idx01 = elLoRow * azSteps + azHi;
        idx10 = elHiRow * azSteps + azLo;
        idx11 = elHiRow * azSteps + azHi;
    } else {
        double best = 1e30;
        std::size_t bestIdx = 0;
        for (std::size_t i = 0; i < dirs; ++i) {
            const double dAz = normalizeAzimuth(degToRad(azDeg - grid.azDeg[i]));
            const double dEl = degToRad(elDeg - grid.elDeg[i]);
            const double d = dAz * dAz + dEl * dEl;
            if (d < best) { best = d; bestIdx = i; }
        }
        idx00 = idx10 = idx01 = idx11 = bestIdx;
    }

    std::array<float, kMaxFirTaps> targetL{};
    std::array<float, kMaxFirTaps> targetR{};
    const float w00 = static_cast<float>((1.0 - azWeight) * (1.0 - elWeight));
    const float w10 = static_cast<float>((1.0 - azWeight) * elWeight);
    const float w01 = static_cast<float>(azWeight * (1.0 - elWeight));
    const float w11 = static_cast<float>(azWeight * elWeight);
    const float* srcL00 = grid.firL.data() + idx00 * taps;
    const float* srcR00 = grid.firR.data() + idx00 * taps;
    const float* srcL10 = grid.firL.data() + idx10 * taps;
    const float* srcR10 = grid.firR.data() + idx10 * taps;
    const float* srcL01 = grid.firL.data() + idx01 * taps;
    const float* srcR01 = grid.firR.data() + idx01 * taps;
    const float* srcL11 = grid.firL.data() + idx11 * taps;
    const float* srcR11 = grid.firR.data() + idx11 * taps;
    for (std::size_t tap = 0; tap < taps; ++tap) {
        targetL[tap] = w00 * srcL00[tap] + w10 * srcL10[tap] + w01 * srcL01[tap] + w11 * srcL11[tap];
        targetR[tap] = w00 * srcR00[tap] + w10 * srcR10[tap] + w01 * srcR01[tap] + w11 * srcR11[tap];
    }

    float maxDiff = (taps != firTapsActive_) ? 1.0f : 0.0f;
    if (taps == firTapsActive_) {
        for (std::size_t tap = 0; tap < taps; ++tap) {
            maxDiff = std::max(maxDiff, std::abs(targetL[tap] - firActiveL_[tap]));
            maxDiff = std::max(maxDiff, std::abs(targetR[tap] - firActiveR_[tap]));
        }
    }
    if (maxDiff > 1e-4f) {
        firPrevL_ = firActiveL_;
        firPrevR_ = firActiveR_;
        firTapsPrev_ = firTapsActive_;
        std::copy(targetL.begin(), targetL.begin() + static_cast<std::ptrdiff_t>(taps), firActiveL_.begin());
        std::copy(targetR.begin(), targetR.begin() + static_cast<std::ptrdiff_t>(taps), firActiveR_.begin());
        firTapsActive_ = taps;
        firFadePos_ = 0;
    }
    firTargetAzRad_ = static_cast<float>(azimuthRad);
    firTargetElRad_ = static_cast<float>(elevationRad);
}

void Spatial8DNode::processHall(float input, float& outL, float& outR) noexcept {
    float sumL = 0.0f;
    float sumR = 0.0f;
    for (std::size_t i = 0; i < kCombs; ++i) {
        float* bufL = combL_[i].data();
        const std::size_t lenL = std::max<std::size_t>(combLenL_[i], 1);
        const float outCombL = bufL[combIdxL_[i] % lenL];
        combLpL_[i] = outCombL * (1.0f - hallDamp_) + combLpL_[i] * hallDamp_;
        bufL[combIdxL_[i] % lenL] = input + combLpL_[i] * hallFeedback_;
        combIdxL_[i] = (combIdxL_[i] + 1) % lenL;
        sumL += outCombL;

        float* bufR = combR_[i].data();
        const std::size_t lenR = std::max<std::size_t>(combLenR_[i], 1);
        const float outCombR = bufR[combIdxR_[i] % lenR];
        combLpR_[i] = outCombR * (1.0f - hallDamp_) + combLpR_[i] * hallDamp_;
        bufR[combIdxR_[i] % lenR] = input + combLpR_[i] * hallFeedback_;
        combIdxR_[i] = (combIdxR_[i] + 1) % lenR;
        sumR += outCombR;
    }
    constexpr float kApGain = 0.5f;
    float yL = sumL * 0.25f;
    float yR = sumR * 0.25f;
    for (std::size_t i = 0; i < kAllpass; ++i) {
        float* bufL = apL_[i].data();
        const std::size_t lenL = std::max<std::size_t>(apLenL_[i], 1);
        const float apOutL = bufL[apIdxL_[i] % lenL];
        const float newL = yL + apOutL * kApGain;
        bufL[apIdxL_[i] % lenL] = newL;
        yL = apOutL - newL * kApGain;
        apIdxL_[i] = (apIdxL_[i] + 1) % lenL;

        float* bufR = apR_[i].data();
        const std::size_t lenR = std::max<std::size_t>(apLenR_[i], 1);
        const float apOutR = bufR[apIdxR_[i] % lenR];
        const float newR = yR + apOutR * kApGain;
        bufR[apIdxR_[i] % lenR] = newR;
        yR = apOutR - newR * kApGain;
        apIdxR_[i] = (apIdxR_[i] + 1) % lenR;
    }
    outL = yL;
    outR = yR;
}

void Spatial8DNode::process(
    float* interleaved,
    std::int32_t frameCount,
    std::int32_t channelCount,
    const Spatial8DParams& params) noexcept {
    if (interleaved == nullptr || frameCount <= 0 ||
        (channelCount != 1 && channelCount != 2)) {
        return;
    }
    const float wetTarget = std::clamp(finiteOr(params.wetTarget, 0.0f), 0.0f, 1.0f);
    if (wetTarget <= 0.0f && currentWet_ <= 1e-5f && !active_.load(std::memory_order_relaxed)) {
        return; // fully bypassed; state is already cleared
    }
    active_.store(true, std::memory_order_relaxed);

    const double sr = sampleRate_;
    const float roomTarget = std::clamp(finiteOr(params.roomMix, 0.35f), 0.0f, 1.0f);
    const double headYawRad = degToRad(static_cast<double>(finiteOr(params.headYawDeg, 0.0f)));
    const double headPitchRad = degToRad(static_cast<double>(finiteOr(params.headPitchDeg, 0.0f)));
    const double headRollRad = degToRad(static_cast<double>(finiteOr(params.headRollDeg, 0.0f)));
    const double vocalLock = std::clamp(
        static_cast<double>(finiteOr(params.vocalLock, 1.0f)), 0.0, 1.0);
    const double distanceM = std::clamp(
        static_cast<double>(finiteOr(params.distanceM, kReferenceDistanceM)), 0.5, 10.0);
    const bool bassAnchor = params.bassAnchor != 0;

    const double cutoffReq = std::clamp(
        static_cast<double>(finiteOr(params.bassCutoffHz, 120.0f)),
        40.0, std::min(300.0, sr * 0.45));
    if (std::abs(cutoffReq - crossoverHz_) > 0.5) {
        buildCrossover(cutoffReq);
    }

    // Room preset: (hall feedback, hall damping, early+hall wet scale).
    float presetFeedback = 0.62f;
    float presetDamp = 0.45f;
    float presetWet = 0.30f;
    double earlyScale = 1.0;
    switch (std::clamp(params.roomPreset, 0, 2)) {
        case 1: presetFeedback = 0.84f; presetDamp = 0.28f; presetWet = 0.48f; earlyScale = 1.6; break;
        case 2: presetFeedback = 0.45f; presetDamp = 0.60f; presetWet = 0.14f; earlyScale = 0.4; break;
        default: break;
    }
    hallFeedback_ += (presetFeedback - hallFeedback_) * 0.01f;
    hallDamp_ += (presetDamp - hallDamp_) * 0.01f;
    hallWetScale_ += (presetWet - hallWetScale_) * 0.01f;

    // Effective orbit speed: free-running, or BPM-locked (beats resolved
    // per orbit so one revolution lands on a musical boundary).
    double effSpeedHz = std::clamp(
        static_cast<double>(finiteOr(params.speedHz, 0.15f)), 0.02, 1.0);
    if (params.bpmSync != 0 && params.bpm > 0.0f && std::isfinite(params.bpm)) {
        const double beats = std::max(0.25, static_cast<double>(finiteOr(params.beatsPerOrbit, 4.0f)));
        effSpeedHz = std::clamp((static_cast<double>(params.bpm) / 60.0) / beats, 0.05, 1.0);
    }

    // Effective-position endpoints for this block (see RFC §5). Coefficients
    // are evaluated only at the endpoints and ramped across the block.
    double azStart = 0.0;
    double azEnd = 0.0;
    double elStart = 0.0;
    double elEnd = 0.0;
    if (params.mode == 1 || params.mode == 3 || params.mode == 4) {
        const double step = 2.0 * kPi * effSpeedHz * static_cast<double>(frameCount) / sr;
        const Target t0 = trajectoryAt(phaseRad_, params);
        const Target t1 = trajectoryAt(phaseRad_ + step, params);
        phaseRad_ = normalizeAzimuth(phaseRad_ + step);
        const auto compensate = [&](const Target& t) {
            // World-locking: subtract listener orientation. Roll couples
            // into elevation proportionally to azimuth (head tilt raises
            // one side of the stage), a first-order approximation.
            const double az = normalizeAzimuth(t.azRad - headYawRad);
            const double el = clampElevationRad(
                t.elRad - headPitchRad + headRollRad * std::sin(az) * 0.25);
            return std::pair<double, double>(az, el);
        };
        const auto s0 = compensate(t0);
        const auto s1 = compensate(t1);
        azStart = s0.first;
        elStart = s0.second;
        azEnd = s1.first;
        elEnd = s1.second;
        azimuthRad_ = azEnd;
        elevationRad_ = elEnd;
    } else {
        const double targetAz = normalizeAzimuth(
            degToRad(static_cast<double>(finiteOr(params.azimuthDeg, 0.0f))) - headYawRad);
        const double targetEl = clampElevationRad(
            degToRad(static_cast<double>(finiteOr(params.elevationDeg, 0.0f))) - headPitchRad);
        azStart = azimuthRad_;
        elStart = elevationRad_;
        const double settle = 1.0 - std::pow(
            1.0 - static_cast<double>(azimuthAlpha_), static_cast<double>(frameCount));
        azEnd = azimuthRad_ + normalizeAzimuth(targetAz - azimuthRad_) * settle;
        elEnd = elevationRad_ + (targetEl - elevationRad_) * settle;
        azimuthRad_ = normalizeAzimuth(azEnd);
        elevationRad_ = clampElevationRad(elEnd);
        azEnd = azimuthRad_;
        elEnd = elevationRad_;
    }
    telemetryAzimuthDeg_.store(static_cast<float>(radToDeg(azimuthRad_)), std::memory_order_relaxed);
    telemetryElevationDeg_.store(static_cast<float>(radToDeg(elevationRad_)), std::memory_order_relaxed);
    telemetryDistanceM_.store(static_cast<float>(distanceM), std::memory_order_relaxed);

    const Coeffs side0 = coeffsFor(azStart, elStart, distanceM);
    const Coeffs side1 = coeffsFor(azEnd, elEnd, distanceM);
    const Coeffs mid0 = coeffsFor(azStart * vocalLock, elStart, distanceM);
    const Coeffs mid1 = coeffsFor(azEnd * vocalLock, elEnd, distanceM);

    // FIR backend snapshot for this block (atomic pointer load; the grid
    // object is immutable after publication and retired deferred).
    const HrtfGrid* grid =
        params.hrtfEnabled != 0 ? hrtfGridPtr_.load(std::memory_order_acquire) : nullptr;
    const bool useHrtf = grid != nullptr && grid->dirs > 0 && grid->taps > 0;
    if (useHrtf) {
        refreshFirTarget(*grid, azEnd * vocalLock, elEnd);
    }
    const bool firActive = useHrtf && firTapsActive_ > 0;

    const double invFrames = 1.0 / static_cast<double>(frameCount);
    double delaySideL = side0.delayL;
    double delaySideR = side0.delayR;
    double gainSideL = side0.gainL;
    double gainSideR = side0.gainR;
    double delayMidL = mid0.delayL;
    double delayMidR = mid0.delayR;
    double gainMidL = mid0.gainL;
    double gainMidR = mid0.gainR;
    double alphaFL = side0.alphaFarL;
    double alphaFR = side0.alphaFarR;
    double alphaMidFL = mid0.alphaFarL;
    double alphaMidFR = mid0.alphaFarR;
    double cross = side0.cross;
    double gainDist = side0.gainDist;
    double alphaDist = side0.alphaDist;
    const double dDelaySideL = (side1.delayL - side0.delayL) * invFrames;
    const double dDelaySideR = (side1.delayR - side0.delayR) * invFrames;
    const double dGainSideL = (side1.gainL - side0.gainL) * invFrames;
    const double dGainSideR = (side1.gainR - side0.gainR) * invFrames;
    const double dDelayMidL = (mid1.delayL - mid0.delayL) * invFrames;
    const double dDelayMidR = (mid1.delayR - mid0.delayR) * invFrames;
    const double dGainMidL = (mid1.gainL - mid0.gainL) * invFrames;
    const double dGainMidR = (mid1.gainR - mid0.gainR) * invFrames;
    const double dAlphaFL = (side1.alphaFarL - side0.alphaFarL) * invFrames;
    const double dAlphaFR = (side1.alphaFarR - side0.alphaFarR) * invFrames;
    const double dAlphaMidFL = (mid1.alphaFarL - mid0.alphaFarL) * invFrames;
    const double dAlphaMidFR = (mid1.alphaFarR - mid0.alphaFarR) * invFrames;
    const double dCross = (side1.cross - side0.cross) * invFrames;
    const double dGainDist = (side1.gainDist - side0.gainDist) * invFrames;
    const double dAlphaDist = (side1.alphaDist - side0.alphaDist) * invFrames;

    const double crossfeedAmt = std::clamp(
        static_cast<double>(finiteOr(params.crossfeed, 0.0f)), 0.0, 1.0);
    const int microDelay = static_cast<int>(std::clamp(
        std::llround(crossfeedAmt * 0.0003 * sr), 0LL, static_cast<long long>(kBleedBufSize - 2)));

    // Early-reflection taps (ms, preset gain): directional wall bounces
    // panned alternately, read from the mono early buffer.
    constexpr std::array<double, 8> kEarlyMs{2.5, 5.0, 9.0, 14.0, 21.0, 30.0, 42.0, 57.0};
    constexpr std::array<float, 8> kEarlyGain{0.30f, 0.22f, 0.16f, 0.11f, 0.07f, 0.045f, 0.03f, 0.018f};
    std::array<std::size_t, 8> earlyTaps{};
    for (std::size_t i = 0; i < earlyTaps.size(); ++i) {
        const double samples = kEarlyMs[i] * earlyScale * sr / 1000.0;
        earlyTaps[i] = static_cast<std::size_t>(std::clamp(
            std::llround(samples), 1LL, static_cast<long long>(kEarlyBufSize - 1)));
    }
    const float earlyWet = static_cast<float>(earlyScale);

    float blockPeak = 0.0f;
    for (std::int32_t f = 0; f < frameCount; ++f) {
        if (currentWet_ < wetTarget) {
            currentWet_ = std::min(wetTarget, currentWet_ + wetRampStep_);
        } else if (currentWet_ > wetTarget) {
            currentWet_ = std::max(wetTarget, currentWet_ - wetRampStep_);
        }
        currentRoom_ += (roomTarget - currentRoom_) * roomAlpha_;
        if (std::abs(roomTarget - currentRoom_) < 1e-4f) currentRoom_ = roomTarget;

        const std::size_t offset = static_cast<std::size_t>(f) *
            static_cast<std::size_t>(channelCount);
        const float inL = interleaved[offset];
        const float inR = channelCount == 2 ? interleaved[offset + 1] : inL;

        // Linkwitz-Riley 4 split: the low band is phase-coherently recombined
        // and bypasses every spatial transform below; leakage into the
        // spatialized high band at 100 Hz is ~-46 dB (host-test verified).
        const double lpLd = lpBand_[0][0].tick(lpBand_[0][1].tick(static_cast<double>(inL)));
        const double lpRd = lpBand_[1][0].tick(lpBand_[1][1].tick(static_cast<double>(inR)));
        const double hpLd = hpBand_[0][0].tick(hpBand_[0][1].tick(static_cast<double>(inL)));
        const double hpRd = hpBand_[1][0].tick(hpBand_[1][1].tick(static_cast<double>(inR)));
        const float lpL = static_cast<float>(lpLd);
        const float lpR = static_cast<float>(lpRd);
        const float hfL = static_cast<float>(hpLd);
        const float hfR = static_cast<float>(hpRd);
        const float lpMono = 0.5f * (lpL + lpR);
        const float hfMid = 0.5f * (hfL + hfR);
        const float hfSide = 0.5f * (hfL - hfR);

        const std::size_t wi = delayWrite_;
        delayL_[wi] = hfL;
        delayR_[wi] = hfR;
        delayMid_[wi] = hfMid;
        delaySide_[wi] = hfSide;
        earlyBuf_[earlyWrite_] = hfMid * 0.7f + lpMono * 0.3f;

        float earMidL;
        float earMidR;
        if (firActive) {
            // Mid through the interpolated HRIR pair (dual-convolver
            // crossfade while the target FIR moves); Side stays analytical
            // so vocal lock still grounds the centre in FIR mode.
            float midL = convolveFir(delayMid_.data(), firActiveL_.data(), firTapsActive_);
            float midR = convolveFir(delayMid_.data(), firActiveR_.data(), firTapsActive_);
            if (firFadePos_ < firFadeLen_ && firTapsPrev_ > 0) {
                const float t = static_cast<float>(firFadePos_) / static_cast<float>(std::max(1, firFadeLen_));
                const float prevL = convolveFir(delayMid_.data(), firPrevL_.data(), firTapsPrev_);
                const float prevR = convolveFir(delayMid_.data(), firPrevR_.data(), firTapsPrev_);
                midL = prevL + (midL - prevL) * t;
                midR = prevR + (midR - prevR) * t;
                ++firFadePos_;
            } else {
                firFadePos_ = firFadeLen_;
            }
            earMidL = midL;
            earMidR = midR;
        } else {
            const float rawMidL = readInterpolated(delayMid_.data(), delayMidL);
            const float rawMidR = readInterpolated(delayMid_.data(), delayMidR);
            earMidL = rawMidL * static_cast<float>(gainMidL);
            earMidR = rawMidR * static_cast<float>(gainMidR);
        }
        const float rawSideL = readInterpolated(delaySide_.data(), delaySideL);
        const float rawSideR = readInterpolated(delaySide_.data(), delaySideR);
        const float earSideL = rawSideL * static_cast<float>(gainSideL);
        const float earSideR = rawSideR * static_cast<float>(gainSideR);

        // Far-ear head-shadow LP per component: Mid shadows by its own
        // (locked) azimuth, Side by the full azimuth; the near ear tracks
        // its input so engaging the shadow later starts settled. In FIR
        // mode the HRIR already encodes the shadow, so Mid passes through.
        if (firActive) {
            lpFarMid_[0] = earMidL;
            lpFarMid_[1] = earMidR;
        } else {
            lpFarMid_[0] += alphaMidFL * (static_cast<double>(earMidL) - lpFarMid_[0]);
            lpFarMid_[1] += alphaMidFR * (static_cast<double>(earMidR) - lpFarMid_[1]);
        }
        lpFarSide_[0] += alphaFL * (static_cast<double>(earSideL) - lpFarSide_[0]);
        lpFarSide_[1] += alphaFR * (static_cast<double>(earSideR) - lpFarSide_[1]);
        const double preL = lpFarMid_[0] + lpFarSide_[0];
        const double preR = lpFarMid_[1] + lpFarSide_[1];
        // Air absorption: the same one-pole on both ears (distance darkens
        // the whole image, not one side of it).
        lpDist_[0] += alphaDist * (preL - lpDist_[0]);
        lpDist_[1] += alphaDist * (preR - lpDist_[1]);
        const float spatialL = static_cast<float>(lpDist_[0]) * static_cast<float>(gainDist);
        const float spatialR = static_cast<float>(lpDist_[1]) * static_cast<float>(gainDist);

        bleedHistL_[bleedWrite_] = spatialL;
        bleedHistR_[bleedWrite_] = spatialR;
        const float bleedL = bleedHistR_[static_cast<std::size_t>(
            (static_cast<int>(bleedWrite_) - microDelay) & static_cast<int>(kBleedBufSize - 1))];
        const float bleedR = bleedHistL_[static_cast<std::size_t>(
            (static_cast<int>(bleedWrite_) - microDelay) & static_cast<int>(kBleedBufSize - 1))];
        bleedWrite_ = (bleedWrite_ + 1) & (kBleedBufSize - 1);

        const double crossEff = std::clamp(cross + crossfeedAmt * 0.22, 0.0, 0.55);
        const float otherL = static_cast<float>(
            spatialR * (1.0 - crossfeedAmt) + static_cast<double>(bleedL) * crossfeedAmt);
        const float otherR = static_cast<float>(
            spatialL * (1.0 - crossfeedAmt) + static_cast<double>(bleedR) * crossfeedAmt);
        const float earL = static_cast<float>(
            static_cast<double>(spatialL) * (1.0 - crossEff) + static_cast<double>(otherL) * crossEff);
        const float earR = static_cast<float>(
            static_cast<double>(spatialR) * (1.0 - crossEff) + static_cast<double>(otherR) * crossEff);

        float earlyL = 0.0f;
        float earlyR = 0.0f;
        const std::size_t ewi = earlyWrite_;
        for (std::size_t i = 0; i < earlyTaps.size(); ++i) {
            const float tap = earlyBuf_[static_cast<std::size_t>(
                (static_cast<int>(ewi) - static_cast<int>(earlyTaps[i])) &
                static_cast<int>(kEarlyBufSize - 1))];
            const float g = kEarlyGain[i] * earlyWet;
            if ((i % 2) == 0) {
                earlyL += tap * g * 0.85f;
                earlyR += tap * g * 0.15f;
            } else {
                earlyL += tap * g * 0.15f;
                earlyR += tap * g * 0.85f;
            }
        }

        float revL = 0.0f;
        float revR = 0.0f;
        if (currentRoom_ > 0.0f) {
            const float hallIn = (earL + earR) * 0.25f * 0.44f + lpMono * 0.11f;
            processHall(hallIn, revL, revR);
        }
        const float roomGain = currentRoom_ * 0.48f * hallWetScale_ / 0.30f;
        const float wetL = earL + (revL + earlyL) * roomGain;
        const float wetR = earR + (revR + earlyR) * roomGain;
        const float dryMix = 1.0f - currentWet_;
        const float anchorL = bassAnchor ? lpMono : lpL;
        const float anchorR = bassAnchor ? lpMono : lpR;
        float outL = anchorL + hfL * dryMix + wetL * currentWet_;
        float outR = anchorR + hfR * dryMix + wetR * currentWet_;
        blockPeak = std::max({blockPeak, std::abs(outL), std::abs(outR)});
        outL = std::isfinite(outL) ? std::clamp(outL, -kOutputCeiling, kOutputCeiling) : 0.0f;
        outR = std::isfinite(outR) ? std::clamp(outR, -kOutputCeiling, kOutputCeiling) : 0.0f;
        if (channelCount == 2) {
            interleaved[offset] = outL;
            interleaved[offset + 1] = outR;
        } else {
            interleaved[offset] = (outL + outR) * 0.5f;
        }

        delayWrite_ = (delayWrite_ + 1) & kDelayMask;
        earlyWrite_ = (earlyWrite_ + 1) & (kEarlyBufSize - 1);

        delaySideL += dDelaySideL;
        delaySideR += dDelaySideR;
        gainSideL += dGainSideL;
        gainSideR += dGainSideR;
        delayMidL += dDelayMidL;
        delayMidR += dDelayMidR;
        gainMidL += dGainMidL;
        gainMidR += dGainMidR;
        alphaFL += dAlphaFL;
        alphaFR += dAlphaFR;
        alphaMidFL += dAlphaMidFL;
        alphaMidFR += dAlphaMidFR;
        cross += dCross;
        gainDist += dGainDist;
        alphaDist += dAlphaDist;
    }

    // Once per block: flush denormals and drop non-finite filter state so a
    // poisoned block can never sustain itself.
    for (auto& band : lpBand_) for (auto& bq : band) bq.settle();
    for (auto& band : hpBand_) for (auto& bq : band) bq.settle();
    for (std::size_t ch = 0; ch < 2; ++ch) {
        if (!std::isfinite(lpFarMid_[ch])) {
            lpFarMid_[ch] = 0.0;
        } else if (std::abs(lpFarMid_[ch]) < 1e-20) {
            lpFarMid_[ch] = 0.0;
        }
        if (!std::isfinite(lpFarSide_[ch])) {
            lpFarSide_[ch] = 0.0;
        } else if (std::abs(lpFarSide_[ch]) < 1e-20) {
            lpFarSide_[ch] = 0.0;
        }
        if (!std::isfinite(lpDist_[ch])) {
            lpDist_[ch] = 0.0;
        } else if (std::abs(lpDist_[ch]) < 1e-20) {
            lpDist_[ch] = 0.0;
        }
    }
    telemetryWet_.store(currentWet_, std::memory_order_relaxed);
    const float grDb = blockPeak > kOutputCeiling && std::isfinite(blockPeak)
        ? std::clamp(20.0f * std::log10(blockPeak / kOutputCeiling), 0.0f, 24.0f)
        : 0.0f;
    telemetryGrDb_.store(grDb, std::memory_order_relaxed);

    if (wetTarget <= 0.0f && currentWet_ <= 1e-5f) {
        // Ramp-down finished: drop all audio state so a later enable starts
        // from silence instead of replaying stale delay-line contents.
        currentWet_ = 0.0f;
        clearState();
    }
}

} // namespace lastwave::audio
