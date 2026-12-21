/*
 * Copyright (C) 2026 LastWave Authors (https://github.com/Clash-Projects/LastWave-Native)
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

#include "ColorationNodes.h"

#include <algorithm>
#include <cmath>

namespace lastwave::audio {

namespace {
constexpr double kPi = 3.1415926535897932384626433832795;
} // namespace

void TubeTapeNode::configure(double sampleRate) noexcept {
    sampleRate_ = (sampleRate > 0.0) ? sampleRate : 48000.0;
    reset();
}

void TubeTapeNode::reset() noexcept {
    dcXPrev_.fill(0.0);
    dcYPrev_.fill(0.0);
    prevSample_.fill(0.0f);
    tapeLp_.fill(0.0f);
}

void TubeTapeNode::setParams(bool enabled, int mode, float driveDb, float warmth, float wetMix, int oversample) noexcept {
    enabled_.store(enabled, std::memory_order_release);
    mode_.store((mode == kTape) ? kTape : kTube6N1J, std::memory_order_relaxed);
    driveDb_.store(std::clamp(driveDb, 0.0f, 24.0f), std::memory_order_relaxed);
    warmth_.store(std::clamp(warmth, 0.0f, 1.0f), std::memory_order_relaxed);
    wetMix_.store(std::clamp(wetMix, 0.0f, 1.0f), std::memory_order_relaxed);
    oversample_.store((oversample >= 4) ? 4 : 2, std::memory_order_relaxed);
}

float TubeTapeNode::shapeSample(float x, int mode, float driveLin, float warmth) const noexcept {
    const float driven = x * driveLin;
    if (mode == kTube6N1J) {
        // Asymmetric triode transfer: even 2nd-order + soft tanh saturation
        const float asym = driven + warmth * 0.25f * driven * driven;
        return std::tanh(asym) / std::max(1.0f, std::tanh(driveLin));
    } else {
        // Tape saturation: softer symmetric tanh
        return std::tanh(driven * 0.85f) / std::max(1.0f, std::tanh(driveLin * 0.85f));
    }
}

void TubeTapeNode::process(float* interleaved, std::int32_t frameCount, std::int32_t channelCount) noexcept {
    if (!enabled_.load(std::memory_order_acquire) || interleaved == nullptr || frameCount <= 0) return;
    const int mode = mode_.load(std::memory_order_relaxed);
    const float driveLin = std::pow(10.0f, driveDb_.load(std::memory_order_relaxed) / 20.0f);
    const float warmth = warmth_.load(std::memory_order_relaxed);
    const float wet = wetMix_.load(std::memory_order_relaxed);
    const int os = oversample_.load(std::memory_order_relaxed);
    const double dcR = std::exp(-2.0 * kPi * 10.0 / sampleRate_);

    for (std::int32_t f = 0; f < frameCount; ++f) {
        for (std::int32_t ch = 0; ch < channelCount && ch < 2; ++ch) {
            const float dry = interleaved[f * channelCount + ch];
            const float prev = prevSample_[ch];
            prevSample_[ch] = dry;

            // Oversampled waveshaping (linear upsample + box average downsample)
            float acc = 0.0f;
            for (int k = 1; k <= os; ++k) {
                const float t = static_cast<float>(k) / static_cast<float>(os);
                const float interp = prev + (dry - prev) * t;
                acc += shapeSample(interp, mode, driveLin, warmth);
            }
            float shaped = acc / static_cast<float>(os);
            if (mode == kTape) {
                // Subtle HF tape self-erasure shelf
                tapeLp_[ch] += (shaped - tapeLp_[ch]) * (1.0f - warmth * 0.35f);
                shaped = tapeLp_[ch];
            }

            // 10 Hz DC blocker
            const double y = static_cast<double>(shaped) - dcXPrev_[ch] + dcR * dcYPrev_[ch];
            dcXPrev_[ch] = static_cast<double>(shaped);
            dcYPrev_[ch] = y;

            interleaved[f * channelCount + ch] = dry * (1.0f - wet) + static_cast<float>(y) * wet;
        }
    }
}

void SpectrumExciterNode::configure(double sampleRate) noexcept {
    sampleRate_ = (sampleRate > 0.0) ? sampleRate : 48000.0;
    hpf_.setButterworthHp2(sampleRate_, appliedCutoff_);
    airShelf_.setHighShelf(sampleRate_, 12000.0, 2.5);
    reset();
}

void SpectrumExciterNode::reset() noexcept {
    hpf_.clear();
    airShelf_.clear();
}

void SpectrumExciterNode::setParams(
    bool enabled, float intensity, float cutoffHz, bool lossyOnlyAutoEngage, bool isLosslessStream) noexcept {
    enabled_.store(enabled, std::memory_order_release);
    intensity_.store(std::clamp(intensity, 0.0f, 1.0f), std::memory_order_relaxed);
    cutoffHz_.store(std::clamp(cutoffHz, 6000.0f, 14000.0f), std::memory_order_relaxed);
    lossyOnly_.store(lossyOnlyAutoEngage, std::memory_order_relaxed);
    isLossless_.store(isLosslessStream, std::memory_order_relaxed);
}

void SpectrumExciterNode::process(float* interleaved, std::int32_t frameCount, std::int32_t channelCount) noexcept {
    if (!enabled_.load(std::memory_order_acquire) || interleaved == nullptr || frameCount <= 0) return;
    if (lossyOnly_.load(std::memory_order_relaxed) && isLossless_.load(std::memory_order_relaxed)) return;

    const float cutoff = cutoffHz_.load(std::memory_order_relaxed);
    if (std::abs(cutoff - appliedCutoff_) > 50.0f) {
        appliedCutoff_ = cutoff;
        hpf_.setButterworthHp2(sampleRate_, appliedCutoff_);
    }
    const float amt = intensity_.load(std::memory_order_relaxed) * 0.45f;

    for (std::int32_t f = 0; f < frameCount; ++f) {
        for (std::int32_t ch = 0; ch < channelCount && ch < 2; ++ch) {
            const float x = interleaved[f * channelCount + ch];
            const double hi = hpf_.tick(x, ch);
            const double harm = std::tanh(hi * 3.0) + 0.35 * std::abs(hi);
            const double shaped = airShelf_.tick(harm, ch);
            interleaved[f * channelCount + ch] = x + static_cast<float>(shaped) * amt;
        }
    }
}

void SubHarmonicBassNode::configure(double sampleRate) noexcept {
    sampleRate_ = (sampleRate > 0.0) ? sampleRate : 48000.0;
    lpf_.setButterworthLp2(sampleRate_, appliedXover_);
    subsonicHpf_.setButterworthHp2(sampleRate_, 24.0);
    reset();
}

void SubHarmonicBassNode::reset() noexcept {
    lpf_.clear();
    subsonicHpf_.clear();
    prevSignSample_ = 0.0f;
    subFlip_ = 1.0f;
    subEnv_ = 0.0f;
    levelEnv_ = 0.0f;
}

void SubHarmonicBassNode::setParams(bool enabled, float subAmount, float dynBassDb, float crossoverHz) noexcept {
    enabled_.store(enabled, std::memory_order_release);
    subAmount_.store(std::clamp(subAmount, 0.0f, 1.0f), std::memory_order_relaxed);
    dynBassDb_.store(std::clamp(dynBassDb, 0.0f, 12.0f), std::memory_order_relaxed);
    crossoverHz_.store(std::clamp(crossoverHz, 50.0f, 140.0f), std::memory_order_relaxed);
}

void SubHarmonicBassNode::process(float* interleaved, std::int32_t frameCount, std::int32_t channelCount) noexcept {
    if (!enabled_.load(std::memory_order_acquire) || interleaved == nullptr || frameCount <= 0) return;
    const float xo = crossoverHz_.load(std::memory_order_relaxed);
    if (std::abs(xo - appliedXover_) > 2.0f) {
        appliedXover_ = xo;
        lpf_.setButterworthLp2(sampleRate_, appliedXover_);
    }
    const float subAmt = subAmount_.load(std::memory_order_relaxed) * 0.45f;
    const float dynMaxDb = dynBassDb_.load(std::memory_order_relaxed);
    const float envAlpha = static_cast<float>(1.0 - std::exp(-1.0 / (sampleRate_ * 0.050)));

    for (std::int32_t f = 0; f < frameCount; ++f) {
        const float inL = interleaved[f * channelCount];
        const float inR = (channelCount > 1) ? interleaved[f * channelCount + 1] : inL;
        const float mid = (inL + inR) * 0.5f;

        levelEnv_ += envAlpha * (std::abs(mid) - levelEnv_);
        // Taper dynamic bass down smoothly above -12 dBFS (0.25 linear)
        const float taper = std::clamp(1.0f - (levelEnv_ - 0.15f) * 2.0f, 0.15f, 1.0f);
        const float dynGain = std::pow(10.0f, (dynMaxDb * taper) / 20.0f) - 1.0f;

        const float bass = static_cast<float>(lpf_.tick(mid, 0));
        if (prevSignSample_ <= 0.0f && bass > 0.0f) {
            subFlip_ = -subFlip_;
        }
        prevSignSample_ = bass;
        subEnv_ += envAlpha * (std::abs(bass) - subEnv_);
        const float subSynth = static_cast<float>(subsonicHpf_.tick(subFlip_ * subEnv_ * subAmt, 0));

        const float boost = bass * dynGain + subSynth;
        interleaved[f * channelCount] = inL + boost;
        if (channelCount > 1) interleaved[f * channelCount + 1] = inR + boost;
    }
}

void RoomReverbNode::configure(double sampleRate) noexcept {
    sampleRate_ = (sampleRate > 0.0) ? sampleRate : 48000.0;
    const double scale = sampleRate_ / 44100.0;
    constexpr std::array<std::size_t, kLines> kBase{1117, 1277, 1423, 1559, 1733, 1901, 2081, 2267};
    for (std::size_t i = 0; i < kLines; ++i) {
        lineLengths_[i] = std::clamp(
            static_cast<std::size_t>(static_cast<double>(kBase[i]) * scale),
            std::size_t{64},
            kMaxLineLen - 1);
    }
    reset();
}

void RoomReverbNode::reset() noexcept {
    preBufL_.fill(0.0f);
    preBufR_.fill(0.0f);
    preWrite_ = 0;
    for (auto& l : lines_) l.fill(0.0f);
    lineIdx_.fill(0);
    dampState_.fill(0.0f);
}

void RoomReverbNode::setParams(bool enabled, float roomSize, float damping, float width, float preDelayMs, float wetMix) noexcept {
    enabled_.store(enabled, std::memory_order_release);
    roomSize_.store(std::clamp(roomSize, 0.1f, 0.95f), std::memory_order_relaxed);
    damping_.store(std::clamp(damping, 0.0f, 0.9f), std::memory_order_relaxed);
    width_.store(std::clamp(width, 0.0f, 1.0f), std::memory_order_relaxed);
    preDelayMs_.store(std::clamp(preDelayMs, 0.0f, 100.0f), std::memory_order_relaxed);
    wetMix_.store(std::clamp(wetMix, 0.0f, 1.0f), std::memory_order_relaxed);
}

void RoomReverbNode::process(float* interleaved, std::int32_t frameCount, std::int32_t channelCount) noexcept {
    if (!enabled_.load(std::memory_order_acquire) || interleaved == nullptr || frameCount <= 0) return;
    const float fb = 0.55f + roomSize_.load(std::memory_order_relaxed) * 0.35f;
    const float damp = damping_.load(std::memory_order_relaxed);
    const float width = width_.load(std::memory_order_relaxed);
    const float wet = wetMix_.load(std::memory_order_relaxed);
    const std::size_t preSamples = std::clamp(
        static_cast<std::size_t>(std::lround(sampleRate_ * (preDelayMs_.load(std::memory_order_relaxed) / 1000.0))),
        std::size_t{1},
        kMaxPreDelay - 1);

    for (std::int32_t f = 0; f < frameCount; ++f) {
        const float inL = interleaved[f * channelCount];
        const float inR = (channelCount > 1) ? interleaved[f * channelCount + 1] : inL;

        const std::size_t preRead = (preWrite_ + kMaxPreDelay - preSamples) % kMaxPreDelay;
        const float delL = preBufL_[preRead];
        const float delR = preBufR_[preRead];
        preBufL_[preWrite_] = inL;
        preBufR_[preWrite_] = inR;
        preWrite_ = (preWrite_ + 1U) % kMaxPreDelay;

        std::array<float, kLines> taps{};
        float sum = 0.0f;
        for (std::size_t i = 0; i < kLines; ++i) {
            const float raw = lines_[i][lineIdx_[i]];
            dampState_[i] = raw * (1.0f - damp) + dampState_[i] * damp;
            taps[i] = dampState_[i];
            sum += taps[i];
        }
        // Householder feedback matrix: y_i = x_i - (2/N) * sum(x)
        const float house = (2.0f / static_cast<float>(kLines)) * sum;
        float outL = 0.0f, outR = 0.0f;
        for (std::size_t i = 0; i < kLines; ++i) {
            const float feed = (i % 2 == 0) ? delL : delR;
            lines_[i][lineIdx_[i]] = feed * 0.25f + (taps[i] - house) * fb;
            lineIdx_[i] = (lineIdx_[i] + 1U) % lineLengths_[i];
            if (i % 2 == 0) outL += taps[i]; else outR += taps[i];
        }
        outL *= 0.35f;
        outR *= 0.35f;
        const float mid = (outL + outR) * 0.5f;
        const float side = (outL - outR) * 0.5f * width;
        const float revL = mid + side;
        const float revR = mid - side;

        interleaved[f * channelCount] = inL * (1.0f - wet * 0.5f) + revL * wet;
        if (channelCount > 1) {
            interleaved[f * channelCount + 1] = inR * (1.0f - wet * 0.5f) + revR * wet;
        }
    }
}

StereoEchoNode::StereoEchoNode() noexcept { reset(); }

void StereoEchoNode::configure(double sampleRate) noexcept {
    sampleRate_ = (sampleRate > 0.0) ? sampleRate : 48000.0;
    reset();
}

void StereoEchoNode::reset() noexcept {
    bufL_.fill(0.0f);
    bufR_.fill(0.0f);
    writeIdx_ = 0;
    lpL_ = lpR_ = 0.0f;
}

void StereoEchoNode::setParams(bool enabled, float delayMs, float feedback, float damp, float wetMix) noexcept {
    enabled_.store(enabled, std::memory_order_release);
    delayMs_.store(std::clamp(delayMs, 10.0f, 950.0f), std::memory_order_relaxed);
    feedback_.store(std::clamp(feedback, 0.0f, 0.92f), std::memory_order_relaxed);
    damp_.store(std::clamp(damp, 0.0f, 0.9f), std::memory_order_relaxed);
    wetMix_.store(std::clamp(wetMix, 0.0f, 1.0f), std::memory_order_relaxed);
}

void StereoEchoNode::process(float* interleaved, std::int32_t frameCount, std::int32_t channelCount) noexcept {
    if (!enabled_.load(std::memory_order_acquire) || interleaved == nullptr || frameCount <= 0) return;
    const std::size_t bufSize = bufL_.size();
    const std::size_t delaySamples = std::clamp(
        static_cast<std::size_t>(std::lround(sampleRate_ * (delayMs_.load(std::memory_order_relaxed) / 1000.0))),
        std::size_t{1},
        bufSize - 1);
    const float fb = feedback_.load(std::memory_order_relaxed);
    const float damp = damp_.load(std::memory_order_relaxed);
    const float wet = wetMix_.load(std::memory_order_relaxed);

    for (std::int32_t f = 0; f < frameCount; ++f) {
        const float inL = interleaved[f * channelCount];
        const float inR = (channelCount > 1) ? interleaved[f * channelCount + 1] : inL;

        const std::size_t readIdx = (writeIdx_ + bufSize - delaySamples) % bufSize;
        const float tapL = bufL_[readIdx];
        const float tapR = bufR_[readIdx];
        lpL_ = tapL * (1.0f - damp) + lpL_ * damp;
        lpR_ = tapR * (1.0f - damp) + lpR_ * damp;
        bufL_[writeIdx_] = inL + lpL_ * fb;
        bufR_[writeIdx_] = inR + lpR_ * fb;
        writeIdx_ = (writeIdx_ + 1U) % bufSize;

        interleaved[f * channelCount] = inL + tapL * wet;
        if (channelCount > 1) interleaved[f * channelCount + 1] = inR + tapR * wet;
    }
}

void VoiceAndPanNode::configure(double sampleRate) noexcept {
    sampleRate_ = (sampleRate > 0.0) ? sampleRate : 48000.0;
    formantHpf_.setButterworthHp2(sampleRate_, 280.0);
    formantLpf_.setButterworthLp2(sampleRate_, 3600.0);
    reset();
}

void VoiceAndPanNode::reset() noexcept {
    formantHpf_.clear();
    formantLpf_.clear();
}

void VoiceAndPanNode::setPan(float pan) noexcept {
    pan_.store(std::clamp(pan, -1.0f, 1.0f), std::memory_order_relaxed);
}

void VoiceAndPanNode::setVoiceIsolation(bool enabled, float amount, int mode) noexcept {
    voiceEnabled_.store(enabled, std::memory_order_release);
    voiceAmount_.store(std::clamp(amount, 0.0f, 1.0f), std::memory_order_relaxed);
    voiceMode_.store((mode == 1) ? 1 : 0, std::memory_order_relaxed);
}

void VoiceAndPanNode::process(float* interleaved, std::int32_t frameCount, std::int32_t channelCount) noexcept {
    if (interleaved == nullptr || frameCount <= 0 || channelCount != 2) return;
    const float pan = pan_.load(std::memory_order_relaxed);
    const bool vOn = voiceEnabled_.load(std::memory_order_acquire);
    const float vAmt = voiceAmount_.load(std::memory_order_relaxed);
    const int vMode = voiceMode_.load(std::memory_order_relaxed);
    if (std::abs(pan) < 1e-4f && !vOn) return;

    // Constant-power pan law: theta in [0, pi/2], unity at center * sqrt(2)
    const double theta = (static_cast<double>(pan) + 1.0) * 0.25 * kPi;
    const float panGainL = static_cast<float>(std::cos(theta) * 1.41421356);
    const float panGainR = static_cast<float>(std::sin(theta) * 1.41421356);

    for (std::int32_t f = 0; f < frameCount; ++f) {
        float l = interleaved[f * 2];
        float r = interleaved[f * 2 + 1];

        if (vOn) {
            const float mid = (l + r) * 0.5f;
            const float side = (l - r) * 0.5f;
            const float vocalBand = static_cast<float>(formantLpf_.tick(formantHpf_.tick(mid, 0), 0));
            if (vMode == 1) {
                // Isolate: attenuate sides and non-vocal band
                const float isolated = mid * (1.0f - vAmt * 0.7f) + vocalBand * (0.8f * vAmt);
                const float remSide = side * (1.0f - vAmt * 0.9f);
                l = isolated + remSide;
                r = isolated - remSide;
            } else {
                // Enhance: boost vocal formant presence in mid
                const float boostedMid = mid + vocalBand * (0.6f * vAmt);
                l = boostedMid + side;
                r = boostedMid - side;
            }
        }

        interleaved[f * 2] = l * panGainL;
        interleaved[f * 2 + 1] = r * panGainR;
    }
}

} // namespace lastwave::audio
