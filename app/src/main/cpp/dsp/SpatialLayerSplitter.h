#pragma once

#include "../bridge/LockFreeParams.h"
#include "SubBassAnchor.h"
#include <algorithm>
#include <cmath>
#include <cstdint>

namespace lastwave::dsp {

/**
 * Splits the high-passed stereo signal into 3 spatial layers so each layer
 * can sit at or orbit an independent 3D coordinate:
 *   Layer 0: Center Vocals / Lead (Mid band + Vocal presence, modulated by vocalLock)
 *   Layer 1: Stereo Instruments / Synths (Mid-high Side + Warm body)
 *   Layer 2: High Air / Percussion (> 4.5 kHz stereo sparkle)
 *
 * Also supports an optional Cached AI 4-Stem mode when pre-separated stem
 * buffers are supplied by background WorkManager caching (instant fallback
 * to Zero-Latency Multiband when uncached).
 */
class SpatialLayerSplitter final {
public:
    static constexpr int32_t kNumLayers = 3;

    void prepare(double sampleRate) noexcept {
        sampleRate_ = sampleRate > 1.0 ? sampleRate : 48000.0;
        for (int c = 0; c < 2; ++c) {
            airLp1_[c].setLowPassButterworth(sampleRate_, 4500.0);
            airLp2_[c].setLowPassButterworth(sampleRate_, 4500.0);
            airHp1_[c].setHighPassButterworth(sampleRate_, 4500.0);
            airHp2_[c].setHighPassButterworth(sampleRate_, 4500.0);
        }
        reset();
    }

    void reset() noexcept {
        for (int c = 0; c < 2; ++c) {
            airLp1_[c].reset();
            airLp2_[c].reset();
            airHp1_[c].reset();
            airHp2_[c].reset();
        }
    }

    /**
     * Produces 3 mono layer feeds:
     *   layerOut[0]: Vocals / Center Lead
     *   layerOut[1]: Stereo Instruments / Synths (L-R side energy + lower-mid body)
     *   layerOut[2]: High Air / Percussion (> 4.5 kHz)
     */
    void processZeroLatency(
        const float* inHighL,
        const float* inHighR,
        float* layer0Out,
        float* layer1Out,
        float* layer2Out,
        int32_t frameCount) noexcept {
        constexpr float kSqrtHalf = 0.70710678f;
        for (int32_t i = 0; i < frameCount; ++i) {
            const double xL = static_cast<double>(inHighL[i]);
            const double xR = static_cast<double>(inHighR[i]);

            // Phase-coherent LR4 split at 4.5 kHz for high air/percussion vs body
            const double bodyL = airLp2_[0].tick(airLp1_[0].tick(xL));
            const double bodyR = airLp2_[1].tick(airLp1_[1].tick(xR));
            const double airL = airHp2_[0].tick(airHp1_[0].tick(xL));
            const double airR = airHp2_[1].tick(airHp1_[1].tick(xR));

            // Mid/Side extraction on body for center vocal/lead vs stereo instruments
            const float midBody = static_cast<float>(0.5 * (bodyL + bodyR));
            const float sideBody = static_cast<float>(0.5 * (bodyL - bodyR));

            layer0Out[i] = midBody;
            layer1Out[i] = sideBody * (1.0f + kSqrtHalf);
            layer2Out[i] = static_cast<float>(0.5 * (airL + airR) + 0.5 * (airL - airR));
        }
    }

    /**
     * Optional Cached AI 4-Stem feed: caller provides pre-decoded stem slices
     * (vocals, drums, bass, other). Sub-bass anchor handles lows; vocals -> Layer 0,
     * other -> Layer 1, drums/percussion -> Layer 2.
     */
    static void processCachedStems(
        const float* stemVocals,
        const float* stemOther,
        const float* stemDrums,
        float* layer0Out,
        float* layer1Out,
        float* layer2Out,
        int32_t frameCount) noexcept {
        for (int32_t i = 0; i < frameCount; ++i) {
            layer0Out[i] = stemVocals[i];
            layer1Out[i] = stemOther[i];
            layer2Out[i] = stemDrums[i];
        }
    }

private:
    double sampleRate_{48000.0};
    DoubleBiquad airLp1_[2];
    DoubleBiquad airLp2_[2];
    DoubleBiquad airHp1_[2];
    DoubleBiquad airHp2_[2];
};

} // namespace lastwave::dsp
