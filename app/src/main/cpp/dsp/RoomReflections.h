#pragma once

#include "../bridge/LockFreeParams.h"
#include "../core/SmoothParam.h"
#include <array>
#include <cstdint>
#include <vector>

struct PFFFT_Setup;

namespace lastwave::dsp {

/**
 * Physical room acoustics combining early-reflection tap delays + pffft
 * partitioned True-Stereo (4-channel LL/LR/RL/RR) IR convolver.
 * All FFT buffers, partitioned spectra, and overlap-add state are pre-allocated
 * in prepare(). Zero allocations, zero locks inside processBlock().
 */
class RoomReflections final {
public:
    static constexpr int32_t kPartitionSize = 512;
    static constexpr int32_t kFftSize = 1024;
    static constexpr int32_t kNumPartitions = 16; // ~170 ms @ 48 kHz True-Stereo tail
    static constexpr int32_t kEarlyBufSize = 8192;
    static constexpr int32_t kEarlyMask = kEarlyBufSize - 1;
    static constexpr int32_t kNumEarlyTaps = 8;

    RoomReflections() = default;
    ~RoomReflections();

    RoomReflections(const RoomReflections&) = delete;
    RoomReflections& operator=(const RoomReflections&) = delete;

    void prepare(double sampleRate) noexcept;
    void reset() noexcept;

    /** Updates room preset (pre-computed IRs in pre-allocated slots). */
    void setPreset(RoomPreset preset, float roomMix, float outOfHeadDistance) noexcept;

    void process(float* stereoL, float* stereoR, int32_t frameCount) noexcept;

private:
    void buildPresetIr(RoomPreset preset) noexcept;
    void processPartitionBlock() noexcept;

    double sampleRate_{48000.0};
    RoomPreset currentPreset_{RoomPreset::MasteringRoom};
    SmoothParam wetSmooth_;
    SmoothParam distanceSmooth_;

    // Early reflection delay lines & taps
    std::array<float, kEarlyBufSize> earlyBufL_{};
    std::array<float, kEarlyBufSize> earlyBufR_{};
    int32_t earlyWritePos_{0};
    std::array<int32_t, kNumEarlyTaps> tapDelaysL_{};
    std::array<int32_t, kNumEarlyTaps> tapDelaysR_{};
    std::array<float, kNumEarlyTaps> tapGainsL_{};
    std::array<float, kNumEarlyTaps> tapGainsR_{};

    // pffft True-Stereo (LL, LR, RL, RR) partitioned convolver
    PFFFT_Setup* fftSetup_{nullptr};
    std::vector<float> fftWork_;
    std::vector<float> inputAccumL_;
    std::vector<float> inputAccumR_;
    std::vector<float> overlapOutL_;
    std::vector<float> overlapOutR_;
    std::vector<float> outputQueueL_;
    std::vector<float> outputQueueR_;
    int32_t blockFillPos_{0};

    // FDL (Frequency Delay Line) for L and R inputs
    std::vector<float> fdlL_;
    std::vector<float> fdlR_;
    int32_t fdlHead_{0};

    // True-Stereo partitioned spectra (LL, LR, RL, RR)
    std::vector<float> irSpecLL_;
    std::vector<float> irSpecLR_;
    std::vector<float> irSpecRL_;
    std::vector<float> irSpecRR_;
    std::vector<float> accumSpecL_;
    std::vector<float> accumSpecR_;
    std::vector<float> timeTemp_;
};

} // namespace lastwave::dsp
