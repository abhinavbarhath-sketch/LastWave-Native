#pragma once

#include <array>
#include <cstdint>
#include "SpatialParams.h"
#include "SofaHrtfConvolver.h"

namespace lastwave::audio::spatial {

/**
 * Lock-free, allocation-free 32-bit float spatial audio processor.
 * Supports 44.1 kHz - 192 kHz with 64-bit double biquad state accumulators
 * for Bass-Mono LR4 crossover and Air-Absorption / Pinna-Notch filtering.
 */
class SpatialDspCore final {
public:
    static constexpr int32_t kMaxDelaySamples = 16384; // >85ms @ 192 kHz
    static constexpr int32_t kEarlyTapCount = 6;
    static constexpr int32_t kFdnLines = 4;

    SpatialDspCore() noexcept;
    ~SpatialDspCore() = default;

    void configure(double sampleRate) noexcept;
    void reset() noexcept;
    bool isActive() const noexcept { return smoothedWet_ >= 1e-4f; }
    bool loadSofaBytes(const uint8_t* data, int32_t sizeBytes) noexcept {
        return sofaConvolver_.loadSofaBytes(data, sizeBytes);
    }
    void unloadSofa() noexcept { sofaConvolver_.unloadSofa(); }
    int32_t sofaGridCount() const noexcept { return sofaConvolver_.gridCount(); }

    void process(
        float* interleavedStereo,
        int32_t frameCount,
        int32_t channelCount,
        const SpatialParamBlock& params,
        SpatialTelemetry& telemetry) noexcept;

    struct DoubleBiquad {
        double b0{1.0}, b1{0.0}, b2{0.0}, a1{0.0}, a2{0.0};
        double z1{0.0}, z2{0.0};

        void reset() noexcept { z1 = 0.0; z2 = 0.0; }

        void setLowPass(double sr, double freqHz, double q) noexcept;
        void setHighPass(double sr, double freqHz, double q) noexcept;
        void setPeaking(double sr, double freqHz, double q, double gainDb) noexcept;

        double process(double x) noexcept {
            const double y = b0 * x + z1;
            z1 = b1 * x - a1 * y + z2;
            z2 = b2 * x - a2 * y;
            return y;
        }
    };

private:
    double sampleRate_{48000.0};
    SofaHrtfConvolver sofaConvolver_{};

    // Bass-Mono 4th-order Linkwitz-Riley (two cascaded 2nd-order Butterworth stages per channel)
    DoubleBiquad lpL1_, lpL2_, lpR1_, lpR2_;
    DoubleBiquad hpL1_, hpL2_, hpR1_, hpR2_;
    int32_t currentBassMonoHz_{-1};

    // Air-absorption LPF + Elevation Pinna-Notch EQ
    DoubleBiquad airLpfL_, airLpfR_;
    DoubleBiquad pinnaEqL_, pinnaEqR_;
    float lastAirCutoffHz_{-1.0f};
    float lastPinnaPhiDeg_{999.0f};

    // Trajectory state
    double phaseRad_{0.0};
    double transientEnv_{0.0};
    double prevRadius_{1.0};
    float smoothedWet_{0.0f};
    float smoothedRadius_{1.0f};
    float smoothedWidth_{1.0f};
    float smoothedPanL_{0.7071f};
    float smoothedPanR_{0.7071f};
    float smoothedDistGain_{0.8333f};
    float smoothedCoreMix_{0.55f};
    float smoothedRoomWet_{0.0f};

    // Head-tracking state
    uint32_t lastRecenterEpoch_{0};
    float refYawDeg_{0.0f};
    float refPitchDeg_{0.0f};
    float refRollDeg_{0.0f};
    float smoothedYawDeg_{0.0f};
    float smoothedPitchDeg_{0.0f};
    float smoothedRollDeg_{0.0f};
    float driftBiasDeg_{0.0f};

    // Fractional Doppler / Haas delay lines (pre-allocated)
    std::array<float, kMaxDelaySamples> dopplerBufL_{};
    std::array<float, kMaxDelaySamples> dopplerBufR_{};
    int32_t dopplerWriteIdx_{0};
    float dopplerDelaySamples_{64.0f};

    // Early reflections & 4-line Hadamard FDN late reverb (pre-allocated)
    std::array<float, kMaxDelaySamples> earlyBufL_{};
    std::array<float, kMaxDelaySamples> earlyBufR_{};
    int32_t earlyWriteIdx_{0};

    std::array<std::array<float, kMaxDelaySamples>, kFdnLines> fdnBuf_{};
    std::array<int32_t, kFdnLines> fdnWriteIdx_{};
    std::array<float, kFdnLines> fdnLpState_{};

    // Correlation meter & True-Peak soft limiter
    double corrNum_{0.0}, corrDenL_{1e-9}, corrDenR_{1e-9};
    float autoGuardWidthScale_{1.0f};
    float limiterEnv_{0.0f};

    void updateBassMonoCoeffs(int32_t hz) noexcept;
    void updateAirAndPinnaFilters(float airCutoffHz, float phiDeg) noexcept;
};

} // namespace lastwave::audio::spatial
