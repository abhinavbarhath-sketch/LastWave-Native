/*
 * Copyright (C) 2026 LastWave Authors (https://github.com/Clash-Projects/LastWave-Native)
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

#include "DynamicsNodes.h"

#include <algorithm>
#include <cmath>

namespace lastwave::audio {

namespace {
constexpr double kPi = 3.1415926535897932384626433832795;

// ISO 226:2023 29 1/3-octave frequencies (20 Hz .. 12.5 kHz)
constexpr std::array<double, 29> kIsoFreqs{
    20.0, 25.0, 31.5, 40.0, 50.0, 63.0, 80.0, 100.0, 125.0, 160.0,
    200.0, 250.0, 315.0, 400.0, 500.0, 630.0, 800.0, 1000.0, 1250.0, 1600.0,
    2000.0, 2500.0, 3150.0, 4000.0, 5000.0, 6300.0, 8000.0, 10000.0, 12500.0
};
// ISO 226:2023 alpha_f exponents
constexpr std::array<double, 29> kIsoAlpha{
    0.635, 0.602, 0.569, 0.537, 0.509, 0.482, 0.456, 0.433, 0.412, 0.391,
    0.373, 0.355, 0.338, 0.323, 0.309, 0.295, 0.283, 0.272, 0.263, 0.254,
    0.248, 0.245, 0.243, 0.242, 0.242, 0.244, 0.253, 0.269, 0.296
};
// ISO 226:2023 L_U transfer factors (dB)
constexpr std::array<double, 29> kIsoLu{
    -31.5, -27.2, -23.1, -19.3, -16.1, -13.1, -10.4, -8.2, -6.3, -4.6,
    -3.2, -2.1, -1.2, -0.5, 0.0, 0.4, 0.5, 0.0, -2.7, -4.2,
    -1.2, 1.4, 2.3, 1.0, -2.3, -7.2, -11.2, -10.9, -3.5
};
// ISO 226:2023 T_f hearing thresholds (dB SPL)
constexpr std::array<double, 29> kIsoTf{
    78.1, 68.7, 59.5, 51.1, 44.0, 37.5, 31.5, 26.5, 22.1, 17.9,
    14.4, 11.4, 8.6, 6.2, 4.4, 3.0, 2.2, 2.4, 3.5, 1.7,
    -1.3, -4.2, -6.0, -5.4, -1.5, 6.0, 12.6, 13.9, 12.3
};

double isoSplForPhon(std::size_t idx, double phon) noexcept {
    const double af = kIsoAlpha[idx];
    const double lu = kIsoLu[idx];
    const double tf = kIsoTf[idx];
    const double bf = 0.4 * std::pow(10.0, (tf + lu) / 10.0 - 9.0);
    const double term = (4.47e-3 * (std::pow(10.0, 0.025 * phon) - 1.15)) + std::pow(bf, af);
    const double lp = (10.0 / af) * std::log10(std::max(term, 1e-12)) - lu + 94.0;
    return lp;
}
} // namespace

double DynamicsBiquad::tick(double x, int ch) noexcept {
    double& s1 = (ch == 0) ? z1L : z1R;
    double& s2 = (ch == 0) ? z2L : z2R;
    const double y = b0 * x + s1;
    s1 = b1 * x - a1 * y + s2;
    s2 = b2 * x - a2 * y;
    return y;
}

void DynamicsBiquad::setButterworthLp2(double sr, double freq) noexcept {
    const double f = std::clamp(freq, 20.0, sr * 0.45);
    const double w0 = 2.0 * kPi * f / sr;
    const double c = std::cos(w0);
    const double alpha = std::sin(w0) / std::sqrt(2.0);
    const double a0 = 1.0 + alpha;
    b0 = ((1.0 - c) * 0.5) / a0;
    b1 = (1.0 - c) / a0;
    b2 = b0;
    a1 = (-2.0 * c) / a0;
    a2 = (1.0 - alpha) / a0;
}

void DynamicsBiquad::setButterworthHp2(double sr, double freq) noexcept {
    const double f = std::clamp(freq, 20.0, sr * 0.45);
    const double w0 = 2.0 * kPi * f / sr;
    const double c = std::cos(w0);
    const double alpha = std::sin(w0) / std::sqrt(2.0);
    const double a0 = 1.0 + alpha;
    b0 = ((1.0 + c) * 0.5) / a0;
    b1 = -(1.0 + c) / a0;
    b2 = b0;
    a1 = (-2.0 * c) / a0;
    a2 = (1.0 - alpha) / a0;
}

void DynamicsBiquad::setPeaking(double sr, double freq, double q, double gainDb) noexcept {
    const double f = std::clamp(freq, 20.0, sr * 0.45);
    const double w0 = 2.0 * kPi * f / sr;
    const double c = std::cos(w0);
    const double alpha = std::sin(w0) / (2.0 * std::max(q, 0.1));
    const double A = std::pow(10.0, gainDb / 40.0);
    const double a0 = 1.0 + alpha / A;
    b0 = (1.0 + alpha * A) / a0;
    b1 = (-2.0 * c) / a0;
    b2 = (1.0 - alpha * A) / a0;
    a1 = (-2.0 * c) / a0;
    a2 = (1.0 - alpha / A) / a0;
}

void DynamicsBiquad::setLowShelf(double sr, double freq, double gainDb) noexcept {
    const double f = std::clamp(freq, 20.0, sr * 0.45);
    const double w0 = 2.0 * kPi * f / sr;
    const double c = std::cos(w0);
    const double alpha = std::sin(w0) / std::sqrt(2.0);
    const double A = std::pow(10.0, gainDb / 40.0);
    const double sqA = 2.0 * std::sqrt(A) * alpha;
    const double a0 = (A + 1.0) + (A - 1.0) * c + sqA;
    b0 = (A * ((A + 1.0) - (A - 1.0) * c + sqA)) / a0;
    b1 = (2.0 * A * ((A - 1.0) - (A + 1.0) * c)) / a0;
    b2 = (A * ((A + 1.0) - (A - 1.0) * c - sqA)) / a0;
    a1 = (-2.0 * ((A - 1.0) + (A + 1.0) * c)) / a0;
    a2 = ((A + 1.0) + (A - 1.0) * c - sqA) / a0;
}

void DynamicsBiquad::setHighShelf(double sr, double freq, double gainDb) noexcept {
    const double f = std::clamp(freq, 20.0, sr * 0.45);
    const double w0 = 2.0 * kPi * f / sr;
    const double c = std::cos(w0);
    const double alpha = std::sin(w0) / std::sqrt(2.0);
    const double A = std::pow(10.0, gainDb / 40.0);
    const double sqA = 2.0 * std::sqrt(A) * alpha;
    const double a0 = (A + 1.0) - (A - 1.0) * c + sqA;
    b0 = (A * ((A + 1.0) + (A - 1.0) * c + sqA)) / a0;
    b1 = (-2.0 * A * ((A - 1.0) + (A + 1.0) * c)) / a0;
    b2 = (A * ((A + 1.0) + (A - 1.0) * c - sqA)) / a0;
    a1 = (2.0 * ((A - 1.0) - (A + 1.0) * c)) / a0;
    a2 = ((A + 1.0) - (A - 1.0) * c - sqA) / a0;
}

double Iso226LoudnessNode::contourOffsetDbAt1kAnchored(
    double freqHz, double refPhon, double currentPhon) noexcept {
    const double f = std::clamp(freqHz, kIsoFreqs.front(), kIsoFreqs.back());
    std::size_t lo = 0;
    while (lo + 1 < kIsoFreqs.size() - 1 && kIsoFreqs[lo + 1] < f) ++lo;
    const std::size_t hi = std::min(lo + 1, kIsoFreqs.size() - 1);
    const double t = (hi == lo) ? 0.0 : std::log(f / kIsoFreqs[lo]) / std::log(kIsoFreqs[hi] / kIsoFreqs[lo]);

    const double splCur = isoSplForPhon(lo, currentPhon) * (1.0 - t) + isoSplForPhon(hi, currentPhon) * t;
    const double splRef = isoSplForPhon(lo, refPhon) * (1.0 - t) + isoSplForPhon(hi, refPhon) * t;
    const double splCur1k = isoSplForPhon(17, currentPhon);
    const double splRef1k = isoSplForPhon(17, refPhon);

    const double diff = (splCur - splCur1k) - (splRef - splRef1k);
    return std::clamp(diff, -6.0, 12.0);
}

void Iso226LoudnessNode::configure(double sampleRate) noexcept {
    sampleRate_ = (sampleRate > 0.0) ? sampleRate : 48000.0;
    rebuildFilters();
    reset();
}

void Iso226LoudnessNode::reset() noexcept {
    for (auto& b : bands_) b.clear();
}

void Iso226LoudnessNode::setParams(bool enabled, float refPhon, float currentPhon, float amount) noexcept {
    enabled_.store(enabled, std::memory_order_release);
    refPhon_.store(std::clamp(refPhon, 50.0f, 95.0f), std::memory_order_relaxed);
    currentPhon_.store(std::clamp(currentPhon, 20.0f, 95.0f), std::memory_order_relaxed);
    amount_.store(std::clamp(amount, 0.0f, 1.0f), std::memory_order_relaxed);
}

void Iso226LoudnessNode::rebuildFilters() noexcept {
    constexpr std::array<double, 6> kCenters{40.0, 100.0, 250.0, 2500.0, 6300.0, 12500.0};
    for (std::size_t i = 0; i < 6; ++i) {
        const double gain = contourOffsetDbAt1kAnchored(kCenters[i], appliedRef_, appliedCur_) * appliedAmt_;
        if (i == 0) bands_[i].setLowShelf(sampleRate_, kCenters[i], gain);
        else if (i == 5) bands_[i].setHighShelf(sampleRate_, kCenters[i], gain);
        else bands_[i].setPeaking(sampleRate_, kCenters[i], 0.9, gain);
    }
}

void Iso226LoudnessNode::process(float* interleaved, std::int32_t frameCount, std::int32_t channelCount) noexcept {
    if (!enabled_.load(std::memory_order_acquire) || interleaved == nullptr || frameCount <= 0) return;
    const float r = refPhon_.load(std::memory_order_relaxed);
    const float c = currentPhon_.load(std::memory_order_relaxed);
    const float a = amount_.load(std::memory_order_relaxed);
    if (std::abs(r - appliedRef_) > 0.25f || std::abs(c - appliedCur_) > 0.25f || std::abs(a - appliedAmt_) > 0.01f) {
        appliedRef_ = r;
        appliedCur_ = c;
        appliedAmt_ = a;
        rebuildFilters();
    }
    for (std::int32_t f = 0; f < frameCount; ++f) {
        for (std::int32_t ch = 0; ch < channelCount; ++ch) {
            double x = interleaved[f * channelCount + ch];
            for (auto& b : bands_) x = b.tick(x, ch);
            interleaved[f * channelCount + ch] = static_cast<float>(x);
        }
    }
}

void TruePeakLimiterNode::configure(double sampleRate) noexcept {
    sampleRate_ = (sampleRate > 0.0) ? sampleRate : 48000.0;
    lookaheadFrames_ = std::clamp(
        static_cast<std::int32_t>(std::lround(sampleRate_ * 0.005)),
        32,
        static_cast<std::int32_t>(kMaxLookaheadFrames));
    reset();
}

void TruePeakLimiterNode::reset() noexcept {
    ringL_.fill(0.0f);
    ringR_.fill(0.0f);
    writeIdx_ = 0;
    std::fill(std::begin(prevL_), std::end(prevL_), 0.0f);
    std::fill(std::begin(prevR_), std::end(prevR_), 0.0f);
    envGain_ = 1.0f;
    lastGrDb_ = 0.0f;
}

void TruePeakLimiterNode::setParams(bool enabled, float ceilingDbfs, float releaseMs, bool softClip) noexcept {
    enabled_.store(enabled, std::memory_order_release);
    ceilingDbfs_.store(std::clamp(ceilingDbfs, -6.0f, -0.05f), std::memory_order_relaxed);
    releaseMs_.store(std::clamp(releaseMs, 10.0f, 500.0f), std::memory_order_relaxed);
    softClip_.store(softClip, std::memory_order_relaxed);
}

float TruePeakLimiterNode::estimateTruePeak4x(float s0, float s1, float s2, float s3) const noexcept {
    // 4-point Catmull-Rom cubic interpolation at t = 0.25, 0.50, 0.75 between s1 and s2
    float peak = std::max(std::abs(s1), std::abs(s2));
    const float a0 = -0.5f * s0 + 1.5f * s1 - 1.5f * s2 + 0.5f * s3;
    const float a1 = s0 - 2.5f * s1 + 2.0f * s2 - 0.5f * s3;
    const float a2 = -0.5f * s0 + 0.5f * s2;
    const float a3 = s1;
    for (float t : {0.25f, 0.50f, 0.75f}) {
        const float y = ((a0 * t + a1) * t + a2) * t + a3;
        peak = std::max(peak, std::abs(y));
    }
    return peak;
}

void TruePeakLimiterNode::process(float* interleaved, std::int32_t frameCount, std::int32_t channelCount) noexcept {
    if (!enabled_.load(std::memory_order_acquire) || interleaved == nullptr || frameCount <= 0) return;
    const float ceilingLin = std::pow(10.0f, ceilingDbfs_.load(std::memory_order_relaxed) / 20.0f);
    const float relCoeff = static_cast<float>(std::exp(-1.0 / (sampleRate_ * (releaseMs_.load(std::memory_order_relaxed) / 1000.0))));
    const bool soft = softClip_.load(std::memory_order_relaxed);
    const std::size_t la = static_cast<std::size_t>(lookaheadFrames_);

    float minGain = 1.0f;
    for (std::int32_t f = 0; f < frameCount; ++f) {
        const float inL = interleaved[f * channelCount];
        const float inR = (channelCount > 1) ? interleaved[f * channelCount + 1] : inL;

        prevL_[0] = prevL_[1]; prevL_[1] = prevL_[2]; prevL_[2] = prevL_[3]; prevL_[3] = inL;
        prevR_[0] = prevR_[1]; prevR_[1] = prevR_[2]; prevR_[2] = prevR_[3]; prevR_[3] = inR;

        const float tp = std::max(
            estimateTruePeak4x(prevL_[0], prevL_[1], prevL_[2], prevL_[3]),
            estimateTruePeak4x(prevR_[0], prevR_[1], prevR_[2], prevR_[3]));

        const float desiredGain = (tp > ceilingLin && tp > 1e-6f) ? (ceilingLin / tp) : 1.0f;
        if (desiredGain < envGain_) {
            envGain_ = desiredGain;
        } else {
            envGain_ = envGain_ * relCoeff + desiredGain * (1.0f - relCoeff);
        }
        minGain = std::min(minGain, envGain_);

        const std::size_t readIdx = (writeIdx_ + kMaxLookaheadFrames - la) % kMaxLookaheadFrames;
        const float delL = ringL_[readIdx];
        const float delR = ringR_[readIdx];
        ringL_[writeIdx_] = inL;
        ringR_[writeIdx_] = inR;
        writeIdx_ = (writeIdx_ + 1U) % kMaxLookaheadFrames;

        float outL = delL * envGain_;
        float outR = delR * envGain_;
        if (soft) {
            outL = std::tanh(outL / ceilingLin) * ceilingLin;
            outR = std::tanh(outR / ceilingLin) * ceilingLin;
        } else {
            outL = std::clamp(outL, -ceilingLin, ceilingLin);
            outR = std::clamp(outR, -ceilingLin, ceilingLin);
        }
        interleaved[f * channelCount] = outL;
        if (channelCount > 1) interleaved[f * channelCount + 1] = outR;
    }
    lastGrDb_ = -20.0f * std::log10(std::max(minGain, 1e-4f));
}

void DynamicAgcNode::configure(double sampleRate) noexcept {
    sampleRate_ = (sampleRate > 0.0) ? sampleRate : 48000.0;
    reset();
}

void DynamicAgcNode::reset() noexcept {
    rmsAccum_ = 0.0;
    currentGain_ = 1.0f;
}

void DynamicAgcNode::setParams(bool enabled, float targetDbfs, float maxGainDb, float gateDbfs) noexcept {
    enabled_.store(enabled, std::memory_order_release);
    targetDbfs_.store(std::clamp(targetDbfs, -24.0f, -9.0f), std::memory_order_relaxed);
    maxGainDb_.store(std::clamp(maxGainDb, 0.0f, 15.0f), std::memory_order_relaxed);
    gateDbfs_.store(std::clamp(gateDbfs, -70.0f, -35.0f), std::memory_order_relaxed);
}

void DynamicAgcNode::process(float* interleaved, std::int32_t frameCount, std::int32_t channelCount) noexcept {
    if (!enabled_.load(std::memory_order_acquire) || interleaved == nullptr || frameCount <= 0) return;
    const float targetLin = std::pow(10.0f, targetDbfs_.load(std::memory_order_relaxed) / 20.0f);
    const float maxGainLin = std::pow(10.0f, maxGainDb_.load(std::memory_order_relaxed) / 20.0f);
    const float gateLin = std::pow(10.0f, gateDbfs_.load(std::memory_order_relaxed) / 20.0f);
    const double rmsAlpha = 1.0 - std::exp(-1.0 / (sampleRate_ * 2.5));
    const float gainAlpha = static_cast<float>(1.0 - std::exp(-1.0 / (sampleRate_ * 0.4)));

    for (std::int32_t f = 0; f < frameCount; ++f) {
        double sq = 0.0;
        for (std::int32_t ch = 0; ch < channelCount; ++ch) {
            const double s = interleaved[f * channelCount + ch];
            sq += s * s;
        }
        sq /= static_cast<double>(channelCount);
        rmsAccum_ += rmsAlpha * (sq - rmsAccum_);
        const float rms = static_cast<float>(std::sqrt(std::max(rmsAccum_, 1e-12)));
        const float desired = (rms > gateLin)
            ? std::clamp(targetLin / rms, 0.25f, maxGainLin)
            : currentGain_;
        currentGain_ += gainAlpha * (desired - currentGain_);
        for (std::int32_t ch = 0; ch < channelCount; ++ch) {
            interleaved[f * channelCount + ch] *= currentGain_;
        }
    }
}

void MultibandCompNode::Lr4Crossover::configure(double sr, double freq) noexcept {
    lp1.setButterworthLp2(sr, freq);
    lp2.setButterworthLp2(sr, freq);
    hp1.setButterworthHp2(sr, freq);
    hp2.setButterworthHp2(sr, freq);
}

void MultibandCompNode::Lr4Crossover::clear() noexcept {
    lp1.clear(); lp2.clear(); hp1.clear(); hp2.clear();
}

void MultibandCompNode::Lr4Crossover::split(double in, int ch, double& lowOut, double& highOut) noexcept {
    lowOut = lp2.tick(lp1.tick(in, ch), ch);
    highOut = hp2.tick(hp1.tick(in, ch), ch);
}

void MultibandCompNode::configure(double sampleRate) noexcept {
    sampleRate_ = (sampleRate > 0.0) ? sampleRate : 48000.0;
    rebuildCrossovers();
    reset();
}

void MultibandCompNode::reset() noexcept {
    for (auto& xo : crossovers_) xo.clear();
    envDb_.fill(-60.0f);
}

void MultibandCompNode::setGlobal(bool enabled, const float* splitFreqsHz) noexcept {
    enabled_.store(enabled, std::memory_order_release);
    if (splitFreqsHz != nullptr) {
        for (std::size_t i = 0; i < 4; ++i) {
            splitsHz_[i].store(std::clamp(splitFreqsHz[i], 40.0f, 16000.0f), std::memory_order_relaxed);
        }
    }
}

void MultibandCompNode::setBand(std::size_t bandIdx, const BandParams& params) noexcept {
    if (bandIdx < kBandCount) bands_[bandIdx] = params;
}

void MultibandCompNode::rebuildCrossovers() noexcept {
    for (std::size_t i = 0; i < 4; ++i) {
        appliedSplitsHz_[i] = splitsHz_[i].load(std::memory_order_relaxed);
        crossovers_[i].configure(sampleRate_, appliedSplitsHz_[i]);
    }
}

void MultibandCompNode::process(float* interleaved, std::int32_t frameCount, std::int32_t channelCount) noexcept {
    if (!enabled_.load(std::memory_order_acquire) || interleaved == nullptr || frameCount <= 0) return;
    for (std::size_t i = 0; i < 4; ++i) {
        if (std::abs(splitsHz_[i].load(std::memory_order_relaxed) - appliedSplitsHz_[i]) > 1.0f) {
            rebuildCrossovers();
            break;
        }
    }
    bool anySolo = false;
    for (const auto& b : bands_) if (b.solo) anySolo = true;

    for (std::int32_t f = 0; f < frameCount; ++f) {
        std::array<double, kBandCount> bL{}, bR{};
        for (std::int32_t ch = 0; ch < channelCount; ++ch) {
            double rem = interleaved[f * channelCount + ch];
            for (std::size_t i = 0; i < 4; ++i) {
                double lo = 0.0, hi = 0.0;
                crossovers_[i].split(rem, ch, lo, hi);
                if (ch == 0) bL[i] = lo; else bR[i] = lo;
                rem = hi;
            }
            if (ch == 0) bL[4] = rem; else bR[4] = rem;
        }

        double outL = 0.0, outR = 0.0;
        for (std::size_t b = 0; b < kBandCount; ++b) {
            const auto& bp = bands_[b];
            if (bp.mute || (anySolo && !bp.solo)) continue;
            if (bp.bypass) {
                outL += bL[b];
                outR += (channelCount > 1) ? bR[b] : bL[b];
                continue;
            }
            const float level = static_cast<float>(std::max(std::abs(bL[b]), (channelCount > 1) ? std::abs(bR[b]) : 0.0));
            const float levelDb = 20.0f * std::log10(std::max(level, 1e-6f));
            const float atk = static_cast<float>(std::exp(-1.0 / (sampleRate_ * (bp.attackMs / 1000.0))));
            const float rel = static_cast<float>(std::exp(-1.0 / (sampleRate_ * (bp.releaseMs / 1000.0))));
            const float coeff = (levelDb > envDb_[b]) ? atk : rel;
            envDb_[b] = envDb_[b] * coeff + levelDb * (1.0f - coeff);

            const float over = envDb_[b] - bp.threshDb;
            float grDb = 0.0f;
            if (over > 0.0f) {
                grDb = over * (1.0f - 1.0f / std::max(bp.ratio, 1.0f));
            }
            const double g = std::pow(10.0, (bp.makeupDb - grDb) / 20.0);
            outL += bL[b] * g;
            outR += ((channelCount > 1) ? bR[b] : bL[b]) * g;
        }
        interleaved[f * channelCount] = static_cast<float>(outL);
        if (channelCount > 1) interleaved[f * channelCount + 1] = static_cast<float>(outR);
    }
}

void FetCompNode::configure(double sampleRate) noexcept {
    sampleRate_ = (sampleRate > 0.0) ? sampleRate : 48000.0;
    reset();
}

void FetCompNode::reset() noexcept { env_ = 0.0f; }

void FetCompNode::setParams(bool enabled, float driveDb, float ratio, float attackMs, float releaseMs, float wetMix) noexcept {
    enabled_.store(enabled, std::memory_order_release);
    driveDb_.store(std::clamp(driveDb, 0.0f, 24.0f), std::memory_order_relaxed);
    ratio_.store(std::clamp(ratio, 1.0f, 20.0f), std::memory_order_relaxed);
    attackMs_.store(std::clamp(attackMs, 0.1f, 50.0f), std::memory_order_relaxed);
    releaseMs_.store(std::clamp(releaseMs, 10.0f, 500.0f), std::memory_order_relaxed);
    wetMix_.store(std::clamp(wetMix, 0.0f, 1.0f), std::memory_order_relaxed);
}

void FetCompNode::process(float* interleaved, std::int32_t frameCount, std::int32_t channelCount) noexcept {
    if (!enabled_.load(std::memory_order_acquire) || interleaved == nullptr || frameCount <= 0) return;
    const float drive = std::pow(10.0f, driveDb_.load(std::memory_order_relaxed) / 20.0f);
    const float ratio = ratio_.load(std::memory_order_relaxed);
    const float wet = wetMix_.load(std::memory_order_relaxed);
    const float atk = static_cast<float>(std::exp(-1.0 / (sampleRate_ * (attackMs_.load(std::memory_order_relaxed) / 1000.0))));
    const float rel = static_cast<float>(std::exp(-1.0 / (sampleRate_ * (releaseMs_.load(std::memory_order_relaxed) / 1000.0))));

    for (std::int32_t f = 0; f < frameCount; ++f) {
        float peak = 0.0f;
        for (std::int32_t ch = 0; ch < channelCount; ++ch) {
            peak = std::max(peak, std::abs(interleaved[f * channelCount + ch] * drive));
        }
        const float coeff = (peak > env_) ? atk : rel;
        env_ = env_ * coeff + peak * (1.0f - coeff);
        const float envDb = 20.0f * std::log10(std::max(env_, 1e-6f));
        const float threshDb = -12.0f;
        const float grDb = (envDb > threshDb) ? (envDb - threshDb) * (1.0f - 1.0f / ratio) : 0.0f;
        const float g = std::pow(10.0f, -grDb / 20.0f);
        for (std::int32_t ch = 0; ch < channelCount; ++ch) {
            const float dry = interleaved[f * channelCount + ch];
            const float comp = std::tanh(dry * drive * g) / std::max(1.0f, drive * 0.5f);
            interleaved[f * channelCount + ch] = dry * (1.0f - wet) + comp * wet;
        }
    }
}

void TransientShaperNode::configure(double sampleRate) noexcept {
    sampleRate_ = (sampleRate > 0.0) ? sampleRate : 48000.0;
    reset();
}

void TransientShaperNode::reset() noexcept { fastEnv_ = slowEnv_ = 0.0f; }

void TransientShaperNode::setParams(bool enabled, float attackAmount, float sustainAmount) noexcept {
    enabled_.store(enabled, std::memory_order_release);
    attack_.store(std::clamp(attackAmount, -1.0f, 1.0f), std::memory_order_relaxed);
    sustain_.store(std::clamp(sustainAmount, -1.0f, 1.0f), std::memory_order_relaxed);
}

void TransientShaperNode::process(float* interleaved, std::int32_t frameCount, std::int32_t channelCount) noexcept {
    if (!enabled_.load(std::memory_order_acquire) || interleaved == nullptr || frameCount <= 0) return;
    const float atkAmt = attack_.load(std::memory_order_relaxed);
    const float susAmt = sustain_.load(std::memory_order_relaxed);
    const float fastA = static_cast<float>(1.0 - std::exp(-1.0 / (sampleRate_ * 0.002)));
    const float slowA = static_cast<float>(1.0 - std::exp(-1.0 / (sampleRate_ * 0.080)));

    for (std::int32_t f = 0; f < frameCount; ++f) {
        float peak = 0.0f;
        for (std::int32_t ch = 0; ch < channelCount; ++ch) {
            peak = std::max(peak, std::abs(interleaved[f * channelCount + ch]));
        }
        fastEnv_ += fastA * (peak - fastEnv_);
        slowEnv_ += slowA * (peak - slowEnv_);
        const float diff = fastEnv_ - slowEnv_;
        const float gain = std::clamp(1.0f + (diff > 0.0f ? atkAmt * diff * 4.0f : susAmt * (-diff) * 4.0f), 0.25f, 3.0f);
        for (std::int32_t ch = 0; ch < channelCount; ++ch) {
            interleaved[f * channelCount + ch] *= gain;
        }
    }
}

} // namespace lastwave::audio
