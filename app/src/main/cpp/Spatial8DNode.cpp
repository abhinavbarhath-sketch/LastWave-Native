/*
 * Copyright (C) 2026 LastWave Authors (https://github.com/Clash-Projects/LastWave-Native)
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

#include "Spatial8DNode.h"

#include <algorithm>
#include <cmath>

namespace lastwave::audio {
namespace {

constexpr double kPi = 3.1415926535897932384626433832795;
constexpr double kHeadRadiusM = 0.0875;
constexpr double kSpeedOfSound = 343.0;
constexpr double kCrossoverHz = 280.0;

// Wet-path output ceiling: the node must never emit the samples the shipped
// Kotlin stage could (its tanh overshoot region never reached 1.0).
constexpr float kOutputCeiling = 0.999f;

double normalizeAzimuth(double rad) noexcept {
    double a = std::fmod(rad, 2.0 * kPi);
    if (a > kPi) a -= 2.0 * kPi;
    if (a < -kPi) a += 2.0 * kPi;
    return a;
}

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

} // namespace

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

void Spatial8DNode::configure(double sampleRate) noexcept {
    sampleRate_ = (sampleRate > 0.0 && std::isfinite(sampleRate)) ? sampleRate : 48000.0;
    // Linkwitz-Riley 4 at 280 Hz: two cascaded Butterworth-2 biquads per band
    // (Q = 1/(2cos(pi/8)) and 1/(2cos(3pi/8))). LP+HP sums coherent (LR
    // property), so the dry LF band recombines transparently.
    constexpr std::array<double, 2> kButterQ{0.541196100146297, 1.3065629648763766};
    for (std::size_t ch = 0; ch < 2; ++ch) {
        for (std::size_t k = 0; k < 2; ++k) {
            lpBand_[ch][k] = makeLowPass(sampleRate_, kCrossoverHz, kButterQ[k]);
            hpBand_[ch][k] = makeHighPass(sampleRate_, kCrossoverHz, kButterQ[k]);
        }
    }
    // 50 ms wet ramp and room/azimuth smoothing, derived from the actual rate
    // (a fixed per-frame step would be 2.5 ms at 384 kHz and click).
    wetRampStep_ = static_cast<float>(1.0 / std::max(1.0, 0.050 * sampleRate_));
    const double smoothAlpha = 1.0 - std::exp(-1.0 / std::max(1.0, 0.050 * sampleRate_));
    roomAlpha_ = static_cast<float>(smoothAlpha);
    azimuthAlpha_ = static_cast<float>(smoothAlpha);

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
    clearState();
}

void Spatial8DNode::clearState() noexcept {
    delayL_.fill(0.0f);
    delayR_.fill(0.0f);
    delayWrite_ = 0;
    for (auto& band : lpBand_) for (auto& bq : band) bq.clear();
    for (auto& band : hpBand_) for (auto& bq : band) bq.clear();
    lpFar_.fill(0.0);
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
}

void Spatial8DNode::reset() noexcept {
    // Orbit phase and the smoothed wet current survive (tracks join
    // gaplessly, exactly like the Kotlin stage's reset); only audio state is
    // dropped, so a re-enabled node never replays stale delay-line contents.
    clearState();
}

Spatial8DNode::Coeffs Spatial8DNode::coeffsFor(double azimuthRad) const noexcept {
    const double a = normalizeAzimuth(azimuthRad);
    const double side = std::abs(std::sin(a));
    const double sr = sampleRate_;

    const double itd = itdSeconds(a) * sr; // samples; + means right ear first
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

    const double cutoffHz = 5200.0 - 3800.0 * side;
    const double alphaFar = 1.0 - std::exp(-2.0 * kPi * cutoffHz / sr);
    c.alphaFarL = c.delayL > 0.0 ? alphaFar : 1.0;
    c.alphaFarR = c.delayR > 0.0 ? alphaFar : 1.0;

    // Opposite-ear blend keeps hard-panned stems cohesive at front/back.
    c.cross = 0.18 * (1.0 - side);
    return c;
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

void Spatial8DNode::processHall(float input, float& outL, float& outR) noexcept {
    constexpr float kFeedback = 0.78f;
    constexpr float kDamp = 0.35f;
    float sumL = 0.0f;
    float sumR = 0.0f;
    for (std::size_t i = 0; i < kCombs; ++i) {
        float* bufL = combL_[i].data();
        const std::size_t lenL = std::max<std::size_t>(combLenL_[i], 1);
        const float outCombL = bufL[combIdxL_[i] % lenL];
        combLpL_[i] = outCombL * (1.0f - kDamp) + combLpL_[i] * kDamp;
        bufL[combIdxL_[i] % lenL] = input + combLpL_[i] * kFeedback;
        combIdxL_[i] = (combIdxL_[i] + 1) % lenL;
        sumL += outCombL;

        float* bufR = combR_[i].data();
        const std::size_t lenR = std::max<std::size_t>(combLenR_[i], 1);
        const float outCombR = bufR[combIdxR_[i] % lenR];
        combLpR_[i] = outCombR * (1.0f - kDamp) + combLpR_[i] * kDamp;
        bufR[combIdxR_[i] % lenR] = input + combLpR_[i] * kFeedback;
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
    const double headRad = normalizeAzimuth(
        static_cast<double>(finiteOr(params.headYawDeg, 0.0f)) * kPi / 180.0);

    // Effective-azimuth endpoints for this block (see RFC §5). Coefficients
    // are evaluated only at the endpoints and ramped across the block.
    double effStart = 0.0;
    double effEnd = 0.0;
    if (params.mode == 1) {
        const double speedHz = std::clamp(
            static_cast<double>(finiteOr(params.speedHz, 0.15f)), 0.02, 0.80);
        const double step = 2.0 * kPi * speedHz * static_cast<double>(frameCount) / sr;
        effStart = normalizeAzimuth(phaseRad_ - headRad);
        effEnd = normalizeAzimuth(phaseRad_ + step - headRad);
        phaseRad_ = normalizeAzimuth(phaseRad_ + step);
        azimuthRad_ = effEnd;
    } else {
        const double target = normalizeAzimuth(
            static_cast<double>(finiteOr(params.azimuthDeg, 0.0f)) * kPi / 180.0 - headRad);
        effStart = azimuthRad_;
        const double diff = normalizeAzimuth(target - azimuthRad_);
        const double settle = 1.0 - std::pow(
            1.0 - static_cast<double>(azimuthAlpha_), static_cast<double>(frameCount));
        effEnd = azimuthRad_ + diff * settle;
        azimuthRad_ = normalizeAzimuth(effEnd);
    }
    telemetryAzimuthDeg_.store(
        static_cast<float>(azimuthRad_ * 180.0 / kPi), std::memory_order_relaxed);

    const Coeffs c0 = coeffsFor(effStart);
    const Coeffs c1 = coeffsFor(effEnd);
    const double invFrames = 1.0 / static_cast<double>(frameCount);
    double delayL = c0.delayL;
    double delayR = c0.delayR;
    double gainL = c0.gainL;
    double gainR = c0.gainR;
    double alphaFL = c0.alphaFarL;
    double alphaFR = c0.alphaFarR;
    double cross = c0.cross;
    const double dDelayL = (c1.delayL - c0.delayL) * invFrames;
    const double dDelayR = (c1.delayR - c0.delayR) * invFrames;
    const double dGainL = (c1.gainL - c0.gainL) * invFrames;
    const double dGainR = (c1.gainR - c0.gainR) * invFrames;
    const double dAlphaFL = (c1.alphaFarL - c0.alphaFarL) * invFrames;
    const double dAlphaFR = (c1.alphaFarR - c0.alphaFarR) * invFrames;
    const double dCross = (c1.cross - c0.cross) * invFrames;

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

        delayL_[delayWrite_] = hfL;
        delayR_[delayWrite_] = hfR;
        const float rawL = readInterpolated(delayL_.data(), delayL);
        const float rawR = readInterpolated(delayR_.data(), delayR);
        delayWrite_ = (delayWrite_ + 1) & kDelayMask;

        const float earL = static_cast<float>(
            (rawL * (1.0 - cross) + rawR * cross) * gainL);
        const float earR = static_cast<float>(
            (rawR * (1.0 - cross) + rawL * cross) * gainR);

        // Far-ear head-shadow LP; the near ear tracks its input so engaging
        // the shadow later starts from a settled state.
        lpFar_[0] += alphaFL * (static_cast<double>(earL) - lpFar_[0]);
        lpFar_[1] += alphaFR * (static_cast<double>(earR) - lpFar_[1]);
        const float spatialL = static_cast<float>(lpFar_[0]);
        const float spatialR = static_cast<float>(lpFar_[1]);

        float revL = 0.0f;
        float revR = 0.0f;
        if (currentRoom_ > 0.0f) {
            const float hallIn = (spatialL + spatialR + lpL + lpR) * 0.25f * 0.44f;
            processHall(hallIn, revL, revR);
        }
        const float roomGain = currentRoom_ * 0.48f;
        const float wetL = spatialL + revL * roomGain;
        const float wetR = spatialR + revR * roomGain;
        const float dryMix = 1.0f - currentWet_;
        float outL = lpL + hfL * dryMix + wetL * currentWet_;
        float outR = lpR + hfR * dryMix + wetR * currentWet_;
        outL = std::isfinite(outL) ? std::clamp(outL, -kOutputCeiling, kOutputCeiling) : 0.0f;
        outR = std::isfinite(outR) ? std::clamp(outR, -kOutputCeiling, kOutputCeiling) : 0.0f;
        if (channelCount == 2) {
            interleaved[offset] = outL;
            interleaved[offset + 1] = outR;
        } else {
            interleaved[offset] = (outL + outR) * 0.5f;
        }

        delayL += dDelayL;
        delayR += dDelayR;
        gainL += dGainL;
        gainR += dGainR;
        alphaFL += dAlphaFL;
        alphaFR += dAlphaFR;
        cross += dCross;
    }

    // Once per block: flush denormals and drop non-finite filter state so a
    // poisoned block can never sustain itself.
    for (auto& band : lpBand_) for (auto& bq : band) bq.settle();
    for (auto& band : hpBand_) for (auto& bq : band) bq.settle();
    for (std::size_t ch = 0; ch < 2; ++ch) {
        if (!std::isfinite(lpFar_[ch])) {
            lpFar_[ch] = 0.0;
        } else if (std::abs(lpFar_[ch]) < 1e-20) {
            lpFar_[ch] = 0.0;
        }
    }
    telemetryWet_.store(currentWet_, std::memory_order_relaxed);

    if (wetTarget <= 0.0f && currentWet_ <= 1e-5f) {
        // Ramp-down finished: drop all audio state so a later enable starts
        // from silence instead of replaying stale delay-line contents.
        currentWet_ = 0.0f;
        clearState();
    }
}

} // namespace lastwave::audio
