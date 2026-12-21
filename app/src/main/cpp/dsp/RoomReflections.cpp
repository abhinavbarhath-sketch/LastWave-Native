#include "RoomReflections.h"
#include "pffft/pffft.h"
#include <algorithm>
#include <cmath>

namespace lastwave::dsp {

RoomReflections::~RoomReflections() {
    if (fftSetup_) {
        pffft_destroy_setup(fftSetup_);
        fftSetup_ = nullptr;
    }
}

void RoomReflections::prepare(double sampleRate) noexcept {
    sampleRate_ = sampleRate > 1.0 ? sampleRate : 48000.0;
    wetSmooth_.configure(sampleRate_, 15.0, 0.20f);
    distanceSmooth_.configure(sampleRate_, 15.0, 0.50f);

    if (!fftSetup_) {
        fftSetup_ = pffft_new_setup(kFftSize, PFFFT_REAL);
    }

    const std::size_t specSize = static_cast<std::size_t>(kNumPartitions) * static_cast<std::size_t>(kFftSize);
    fftWork_.assign(kFftSize, 0.0f);
    inputAccumL_.assign(kFftSize, 0.0f);
    inputAccumR_.assign(kFftSize, 0.0f);
    overlapOutL_.assign(kPartitionSize, 0.0f);
    overlapOutR_.assign(kPartitionSize, 0.0f);
    outputQueueL_.assign(kPartitionSize, 0.0f);
    outputQueueR_.assign(kPartitionSize, 0.0f);
    fdlL_.assign(specSize, 0.0f);
    fdlR_.assign(specSize, 0.0f);
    irSpecLL_.assign(specSize, 0.0f);
    irSpecLR_.assign(specSize, 0.0f);
    irSpecRL_.assign(specSize, 0.0f);
    irSpecRR_.assign(specSize, 0.0f);
    accumSpecL_.assign(kFftSize, 0.0f);
    accumSpecR_.assign(kFftSize, 0.0f);
    timeTemp_.assign(kFftSize, 0.0f);

    buildPresetIr(currentPreset_);
    reset();
}

void RoomReflections::reset() noexcept {
    earlyBufL_.fill(0.0f);
    earlyBufR_.fill(0.0f);
    earlyWritePos_ = 0;
    blockFillPos_ = 0;
    fdlHead_ = 0;
    std::fill(inputAccumL_.begin(), inputAccumL_.end(), 0.0f);
    std::fill(inputAccumR_.begin(), inputAccumR_.end(), 0.0f);
    std::fill(overlapOutL_.begin(), overlapOutL_.end(), 0.0f);
    std::fill(overlapOutR_.begin(), overlapOutR_.end(), 0.0f);
    std::fill(outputQueueL_.begin(), outputQueueL_.end(), 0.0f);
    std::fill(outputQueueR_.begin(), outputQueueR_.end(), 0.0f);
    std::fill(fdlL_.begin(), fdlL_.end(), 0.0f);
    std::fill(fdlR_.begin(), fdlR_.end(), 0.0f);
}

void RoomReflections::setPreset(RoomPreset preset, float roomMix, float outOfHeadDistance) noexcept {
    wetSmooth_.setTarget(preset == RoomPreset::AnechoicVoid ? 0.0f : std::clamp(roomMix, 0.0f, 1.0f));
    distanceSmooth_.setTarget(std::clamp(outOfHeadDistance, 0.0f, 1.0f));
    if (preset != currentPreset_) {
        currentPreset_ = preset;
        buildPresetIr(preset);
    }
}

void RoomReflections::buildPresetIr(RoomPreset preset) noexcept {
    if (!fftSetup_ || timeTemp_.size() < static_cast<std::size_t>(kFftSize)) return;

    float decayMs = 95.0f;
    float baseDelayMs = 8.0f;
    float crossRatio = 0.35f;
    switch (preset) {
        case RoomPreset::AnechoicVoid:
            decayMs = 1.0f; baseDelayMs = 1.0f; crossRatio = 0.0f;
            break;
        case RoomPreset::MasteringRoom:
            decayMs = 65.0f; baseDelayMs = 6.5f; crossRatio = 0.25f;
            break;
        case RoomPreset::JazzClub:
            decayMs = 115.0f; baseDelayMs = 11.0f; crossRatio = 0.38f;
            break;
        case RoomPreset::ConcertHall:
            decayMs = 165.0f; baseDelayMs = 17.5f; crossRatio = 0.48f;
            break;
        case RoomPreset::Cathedral:
            decayMs = 210.0f; baseDelayMs = 24.0f; crossRatio = 0.55f;
            break;
    }

    const float sr = static_cast<float>(sampleRate_);
    constexpr float kTapMultipliers[kNumEarlyTaps] = {1.0f, 1.43f, 1.91f, 2.53f, 3.17f, 4.09f, 5.11f, 6.23f};
    for (int t = 0; t < kNumEarlyTaps; ++t) {
        const float msL = baseDelayMs * kTapMultipliers[t];
        const float msR = baseDelayMs * (kTapMultipliers[t] + 0.14f * ((t & 1) ? 1.0f : -1.0f));
        tapDelaysL_[t] = std::clamp(static_cast<int32_t>(msL * 0.001f * sr), 1, kEarlyBufSize - 1);
        tapDelaysR_[t] = std::clamp(static_cast<int32_t>(msR * 0.001f * sr), 1, kEarlyBufSize - 1);
        const float g = (preset == RoomPreset::AnechoicVoid)
            ? 0.0f
            : 0.24f * std::exp(-msL / decayMs) * ((t & 1) ? -1.0f : 1.0f);
        tapGainsL_[t] = g;
        tapGainsR_[t] = g * 0.92f;
    }

    // Build deterministic pseudo-diffuse True-Stereo IR partitions (LL, LR, RL, RR)
    const float decaySamples = std::max(64.0f, decayMs * 0.001f * sr);
    const float fftNorm = 1.0f / static_cast<float>(kFftSize);
    uint32_t rng = 0x13579BDFu + static_cast<uint32_t>(preset) * 7919u;
    auto nextSign = [&rng]() -> float {
        rng ^= rng << 13;
        rng ^= rng >> 17;
        rng ^= rng << 5;
        return static_cast<float>(static_cast<int32_t>(rng & 0xFFFF) - 32768) / 32768.0f;
    };

    for (int32_t p = 0; p < kNumPartitions; ++p) {
        const auto buildChannel = [&](std::vector<float>& dstSpec, float scale) {
            std::fill(timeTemp_.begin(), timeTemp_.end(), 0.0f);
            if (preset != RoomPreset::AnechoicVoid) {
                for (int32_t i = 0; i < kPartitionSize; ++i) {
                    const float n = static_cast<float>(p * kPartitionSize + i);
                    const float env = std::exp(-n / decaySamples) * scale * fftNorm;
                    timeTemp_[i] = nextSign() * env;
                }
            }
            pffft_transform(
                fftSetup_,
                timeTemp_.data(),
                dstSpec.data() + static_cast<std::size_t>(p) * kFftSize,
                fftWork_.data(),
                PFFFT_FORWARD);
        };
        buildChannel(irSpecLL_, 0.16f);
        buildChannel(irSpecLR_, 0.16f * crossRatio);
        buildChannel(irSpecRL_, 0.16f * crossRatio);
        buildChannel(irSpecRR_, 0.16f);
    }
}

void RoomReflections::processPartitionBlock() noexcept {
    if (!fftSetup_) return;

    // Input block sits in [0..kPartitionSize), zero-padded in [kPartitionSize..kFftSize)
    std::fill(inputAccumL_.begin() + kPartitionSize, inputAccumL_.end(), 0.0f);
    std::fill(inputAccumR_.begin() + kPartitionSize, inputAccumR_.end(), 0.0f);

    const std::size_t headOffset = static_cast<std::size_t>(fdlHead_) * kFftSize;
    pffft_transform(fftSetup_, inputAccumL_.data(), fdlL_.data() + headOffset, fftWork_.data(), PFFFT_FORWARD);
    pffft_transform(fftSetup_, inputAccumR_.data(), fdlR_.data() + headOffset, fftWork_.data(), PFFFT_FORWARD);

    std::fill(accumSpecL_.begin(), accumSpecL_.end(), 0.0f);
    std::fill(accumSpecR_.begin(), accumSpecR_.end(), 0.0f);

    for (int32_t p = 0; p < kNumPartitions; ++p) {
        const int32_t fdlIdx = (fdlHead_ - p + kNumPartitions) % kNumPartitions;
        const float* xL = fdlL_.data() + static_cast<std::size_t>(fdlIdx) * kFftSize;
        const float* xR = fdlR_.data() + static_cast<std::size_t>(fdlIdx) * kFftSize;
        const std::size_t irOff = static_cast<std::size_t>(p) * kFftSize;

        pffft_zconvolve_accumulate(fftSetup_, xL, irSpecLL_.data() + irOff, accumSpecL_.data(), 1.0f);
        pffft_zconvolve_accumulate(fftSetup_, xR, irSpecRL_.data() + irOff, accumSpecL_.data(), 1.0f);
        pffft_zconvolve_accumulate(fftSetup_, xR, irSpecRR_.data() + irOff, accumSpecR_.data(), 1.0f);
        pffft_zconvolve_accumulate(fftSetup_, xL, irSpecLR_.data() + irOff, accumSpecR_.data(), 1.0f);
    }

    pffft_transform(fftSetup_, accumSpecL_.data(), timeTemp_.data(), fftWork_.data(), PFFFT_BACKWARD);
    for (int32_t i = 0; i < kPartitionSize; ++i) {
        outputQueueL_[i] = timeTemp_[i] + overlapOutL_[i];
        overlapOutL_[i] = timeTemp_[i + kPartitionSize];
    }

    pffft_transform(fftSetup_, accumSpecR_.data(), timeTemp_.data(), fftWork_.data(), PFFFT_BACKWARD);
    for (int32_t i = 0; i < kPartitionSize; ++i) {
        outputQueueR_[i] = timeTemp_[i] + overlapOutR_[i];
        overlapOutR_[i] = timeTemp_[i + kPartitionSize];
    }

    fdlHead_ = (fdlHead_ + 1) % kNumPartitions;
}

void RoomReflections::process(float* stereoL, float* stereoR, int32_t frameCount) noexcept {
    if (!stereoL || !stereoR || frameCount <= 0) return;

    for (int32_t i = 0; i < frameCount; ++i) {
        const float wet = wetSmooth_.next();
        const float dist = distanceSmooth_.next();
        const float dryL = stereoL[i];
        const float dryR = stereoR[i];

        const int32_t w = (earlyWritePos_ + 1) & kEarlyMask;
        earlyWritePos_ = w;
        earlyBufL_[w] = dryL;
        earlyBufR_[w] = dryR;

        float erL = 0.0f;
        float erR = 0.0f;
        if (wet > 1e-4f && currentPreset_ != RoomPreset::AnechoicVoid) {
            for (int t = 0; t < kNumEarlyTaps; ++t) {
                erL += earlyBufL_[(w - tapDelaysL_[t]) & kEarlyMask] * tapGainsL_[t];
                erR += earlyBufR_[(w - tapDelaysR_[t]) & kEarlyMask] * tapGainsR_[t];
            }
        }

        inputAccumL_[blockFillPos_] = dryL;
        inputAccumR_[blockFillPos_] = dryR;
        const float lateL = outputQueueL_[blockFillPos_];
        const float lateR = outputQueueR_[blockFillPos_];
        ++blockFillPos_;
        if (blockFillPos_ >= kPartitionSize) {
            processPartitionBlock();
            blockFillPos_ = 0;
        }

        const float erScale = 0.55f + 0.65f * dist;
        const float lateScale = 0.70f + 0.60f * dist;
        const float roomL = erL * erScale + lateL * lateScale;
        const float roomR = erR * erScale + lateR * lateScale;

        stereoL[i] = dryL + roomL * wet;
        stereoR[i] = dryR + roomR * wet;
    }
}

} // namespace lastwave::dsp
