#pragma once

#include "../bridge/LockFreeParams.h"
#include "../bridge/SpscRingQueue.h"
#include "../dsp/AutoEqChain.h"
#include "../dsp/HeadroomStage.h"
#include "../dsp/OrbitChoreographer.h"
#include "../dsp/RoomReflections.h"
#include "../dsp/SofaHrtfProcessor.h"
#include "../dsp/SpatialLayerSplitter.h"
#include "../dsp/SubBassAnchor.h"
#include "../dsp/TruePeakLimiter.h"
#include "FormatConverter.h"
#include "SmoothParam.h"
#include <cstdint>
#include <vector>

struct MYSOFA_EASY;

namespace lastwave::dsp {

enum class EngineCmdType : uint8_t {
    SetSofaHandle = 0,
    SetAutoEqTable = 1,
};

struct EngineCommand final {
    EngineCmdType type{EngineCmdType::SetSofaHandle};
    MYSOFA_EASY* sofaHandle{nullptr};
    int32_t sofaFilterLen{0};
    int32_t sofaId{0};
    AutoEqTable eqTable{};
};

struct RetiredResource final {
    MYSOFA_EASY* sofaHandle{nullptr};
};

/**
 * Pure C++17 (zero JNI) top-level spatial audio engine.
 * Allocates all scratch buffers once in prepare(sampleRate, maxFrames).
 * Zero allocations, zero locks, zero blocking calls inside processBlock().
 */
class LastWaveDspEngine final {
public:
    static constexpr int32_t kDefaultMaxFrames = 4096;

    LastWaveDspEngine() = default;
    ~LastWaveDspEngine() = default;

    LastWaveDspEngine(const LastWaveDspEngine&) = delete;
    LastWaveDspEngine& operator=(const LastWaveDspEngine&) = delete;

    void prepare(double sampleRate, int32_t maxFrames = kDefaultMaxFrames) noexcept;
    void reset() noexcept;

    /** In-place stereo Float32 interleaved processing (hard real-time safe). */
    void processBlock(float* interleavedStereo, int32_t frameCount) noexcept;

    /**
     * Converts [src] (PCM16/24/32 or Float32, 1-2 channels) into stereo Float32
     * [dstStereo] and executes the full DSP chain. Used by Media3 direct buffers.
     */
    void processDirect(
        const uint8_t* src,
        PcmSampleFormat srcFormat,
        int32_t srcChannels,
        int32_t frameCount,
        float* dstStereo) noexcept;

    /** Optional Cached AI 4-Stem processing (zero allocations). */
    void processStemsBlock(
        const float* vocals,
        const float* other,
        const float* drums,
        const float* bass,
        float* outInterleavedStereo,
        int32_t frameCount) noexcept;

    DspParamBlock& params() noexcept { return params_; }
    const DspParamBlock& params() const noexcept { return params_; }

    TelemetrySnapshot& telemetry() noexcept { return telemetry_; }
    const TelemetrySnapshot& telemetry() const noexcept { return telemetry_; }

    SpscRingQueue<EngineCommand, 16>& cmdQueue() noexcept { return cmdQueue_; }
    SpscRingQueue<RetiredResource, 16>& retireQueue() noexcept { return retireQueue_; }
    FormatConverter& formatConverter() noexcept { return converter_; }

private:
    void drainCommands() noexcept;
    void runCoreChain(int32_t frameCount, bool useCachedStems, const float* stemVocals, const float* stemOther, const float* stemDrums, const float* stemBass) noexcept;

    double sampleRate_{48000.0};
    int32_t maxFrames_{kDefaultMaxFrames};
    bool prepared_{false};

    DspParamBlock params_{};
    TelemetrySnapshot telemetry_{};
    SpscRingQueue<EngineCommand, 16> cmdQueue_{};
    SpscRingQueue<RetiredResource, 16> retireQueue_{};

    MYSOFA_EASY* ownedSofa_{nullptr};
    FormatConverter converter_{};
    SmoothParam wetMixSmooth_{};

    // DSP modules
    HeadroomStage headroom_{};
    SubBassAnchor subBassAnchor_{};
    SpatialLayerSplitter splitter_{};
    OrbitChoreographer choreographer_{};
    SofaHrtfProcessor hrtf_{};
    RoomReflections room_{};
    AutoEqChain autoEq_{};
    AutoEqProfile lastAutoEqProfile_{AutoEqProfile::Flat};
    TruePeakLimiter limiter_{};

    // Pre-allocated scratch buffers (never resized in processBlock)
    std::vector<float> inL_;
    std::vector<float> inR_;
    std::vector<float> dryMatchedL_;
    std::vector<float> dryMatchedR_;
    std::vector<float> subMono_;
    std::vector<float> highL_;
    std::vector<float> highR_;
    std::vector<float> layer0_;
    std::vector<float> layer1_;
    std::vector<float> layer2_;
    std::vector<float> spatialL_;
    std::vector<float> spatialR_;
    std::vector<float> convertScratch_;
};

} // namespace lastwave::dsp
