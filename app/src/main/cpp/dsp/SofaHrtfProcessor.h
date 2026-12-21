#pragma once

#include "OrbitChoreographer.h"
#include <array>
#include <cstddef>
#include <cstdint>

struct MYSOFA_EASY;

namespace lastwave::dsp {

/**
 * Dual-slot SOFA HRTF convolver + fractional ITD delay line for 3 spatial layers.
 * Calls mysofa_getfilter_float() in standard SOFA Cartesian coordinates
 * (X=forward, Y=left, Z=up) and linearly crossfades over 96 samples between
 * activeFIR and targetFIR whenever position shifts > 1.5 deg or a new SOFA swaps in.
 * Falls back cleanly to analytical Woodworth ITD/ILD if no SOFA is loaded.
 */
class SofaHrtfProcessor final {
public:
    static constexpr int32_t kNumLayers = 3;
    static constexpr int32_t kMaxFirTaps = 512;
    static constexpr int32_t kCrossfadeSamples = 96;
    static constexpr std::size_t kDelayLineSize = 1024;
    static constexpr std::size_t kDelayMask = kDelayLineSize - 1u;

    void prepare(double sampleRate) noexcept;
    void reset() noexcept;

    /** Sets the active SOFA handle (ownership stays managed via SpscRingQueue). */
    void setSofaHandle(MYSOFA_EASY* easy, int32_t filterLength, int32_t sofaId) noexcept;

    int32_t activeSofaId() const noexcept { return sofaId_; }

    /**
     * Spatializes a single mono layer buffer [inMono] at [pose] and accumulates
     * into [outL, outR]. Real-time safe: zero allocations, zero locks.
     */
    void processLayerAndAccumulate(
        int32_t layerIndex,
        const float* inMono,
        float* outL,
        float* outR,
        int32_t frameCount,
        const LayerPose& pose,
        bool useSofaHrtf) noexcept;

private:
    struct FirSlot {
        std::array<float, kMaxFirTaps> irL{};
        std::array<float, kMaxFirTaps> irR{};
        float delaySamplesL{0.0f};
        float delaySamplesR{0.0f};
        int32_t length{128};
    };

    struct LayerState {
        std::array<float, kDelayLineSize> histMono{};
        std::array<float, kDelayLineSize> histL{};
        std::array<float, kDelayLineSize> histR{};
        std::size_t writePos{0};

        FirSlot activeFir{};
        FirSlot targetFir{};
        int32_t crossfadePos{kCrossfadeSamples};
        float lastAzDeg{999.0f};
        float lastElDeg{999.0f};
        int32_t lastSofaId{-1};

        // Air-absorption & far-ear shadow one-pole LPFs
        float airLpState{0.0f};
        float shadowLpL{0.0f};
        float shadowLpR{0.0f};
    };

    void loadFirForPose(LayerState& layer, const LayerPose& pose, bool useSofa) noexcept;
    static float readFractional(const std::array<float, kDelayLineSize>& buf, std::size_t writePos, float delaySamples) noexcept;
    static float convolveSample(const std::array<float, kDelayLineSize>& buf, std::size_t writePos, const std::array<float, kMaxFirTaps>& ir, int32_t len) noexcept;

    double sampleRate_{48000.0};
    MYSOFA_EASY* sofa_{nullptr};
    int32_t sofaFilterLen_{0};
    int32_t sofaId_{0};
    std::array<LayerState, kNumLayers> layers_{};
};

} // namespace lastwave::dsp
