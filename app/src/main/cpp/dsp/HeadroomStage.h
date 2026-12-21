#pragma once

#include "../core/SmoothParam.h"
#include <algorithm>
#include <cmath>
#include <cstdint>

namespace lastwave::dsp {

/**
 * Applies ReplayGain + internal headroom (-3.0 dB default) and provides
 * click-free, volume-matched (+/- 0.1 dB) A/B bypass crossfading.
 */
class HeadroomStage final {
public:
    void prepare(double sampleRate) noexcept {
        sampleRate_ = sampleRate > 1.0 ? sampleRate : 48000.0;
        gainSmooth_.configure(sampleRate_, 10.0, 1.0f);
        abCrossfade_.configure(sampleRate_, 12.0, 1.0f);
    }

    void reset() noexcept {
        gainSmooth_.reset(targetLinear_);
    }

    void configure(float replayGainDb, float headroomDb, bool bypassAb) noexcept {
        const float clampedRg = std::clamp(replayGainDb, -18.0f, 12.0f);
        const float clampedHeadroom = std::clamp(headroomDb, -12.0f, 0.0f);
        targetLinear_ = std::pow(10.0f, (clampedRg + clampedHeadroom) / 20.0f);
        gainSmooth_.setTarget(targetLinear_);
        abCrossfade_.setTarget(bypassAb ? 0.0f : 1.0f);
    }

    /** Applies input headroom & ReplayGain, saving dry copy for A/B volume-matched bypass. */
    void processInput(
        const float* inL,
        const float* inR,
        float* wetL,
        float* wetR,
        float* dryMatchedL,
        float* dryMatchedR,
        int32_t frameCount) noexcept {
        for (int32_t i = 0; i < frameCount; ++i) {
            const float g = gainSmooth_.next();
            const float l = inL[i] * g;
            const float r = inR[i] * g;
            wetL[i] = l;
            wetR[i] = r;
            dryMatchedL[i] = l;
            dryMatchedR[i] = r;
        }
    }

    /** Blends wet and volume-matched dry signals during A/B comparison. */
    void blendOutput(
        float* wetL,
        float* wetR,
        const float* dryMatchedL,
        const float* dryMatchedR,
        int32_t frameCount) noexcept {
        for (int32_t i = 0; i < frameCount; ++i) {
            const float w = abCrossfade_.next();
            const float d = 1.0f - w;
            wetL[i] = wetL[i] * w + dryMatchedL[i] * d;
            wetR[i] = wetR[i] * w + dryMatchedR[i] * d;
        }
    }

    float currentWetFactor() const noexcept { return abCrossfade_.current(); }

private:
    double sampleRate_{48000.0};
    float targetLinear_{0.70794578f}; // -3.0 dB
    SmoothParam gainSmooth_;
    SmoothParam abCrossfade_;
};

} // namespace lastwave::dsp
