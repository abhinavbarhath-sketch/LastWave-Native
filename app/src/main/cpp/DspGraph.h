/*
 * Copyright (C) 2026 LastWave Authors (https://github.com/Clash-Projects/LastWave-Native)
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

#pragma once

#include <array>
#include <atomic>
#include <cmath>
#include <cstddef>
#include <cstdint>

namespace lastwave::audio {

/**
 * RAII guard enabling hardware Flush-to-Zero (FTZ) and Denormals-Are-Zero (DAZ)
 * on the real-time audio thread, restoring the previous floating-point control
 * register on scope exit. Prevents subnormal CPU spikes on quiet reverb/IIR tails.
 */
class FtzDazGuard final {
public:
    FtzDazGuard() noexcept;
    ~FtzDazGuard() noexcept;

    FtzDazGuard(const FtzDazGuard&) = delete;
    FtzDazGuard& operator=(const FtzDazGuard&) = delete;

private:
#if defined(__aarch64__)
    std::uint64_t prevFpcr_{0};
#elif defined(__x86_64__) || defined(_M_X64) || defined(__i386__) || defined(_M_IX86)
    unsigned int prevMxcsr_{0};
#endif
};

enum class DspNodeType : std::int32_t {
    kSmoothGain = 0,
    kPreamp = 1,
    kViperDdc = 2,
    kParametricEq = 3,
    kDynamicEq = 4,
    kEqualLoudness = 5,
    kConvolver = 6,
    kTubeTape = 7,
    kSubBass = 8,
    kSpectrumExciter = 9,
    kMultibandComp = 10,
    kFetComp = 11,
    kCompanderTransient = 12,
    kCrossfeed = 13,
    kReverb = 14,
    kEchoDelay = 15,
    kBinauralUpmix = 16,
    kVoiceIsolation = 17,
    kPanBalance = 18,
    kDynamicAgc = 19,
    kLimiter = 20,
    kLiveprog = 21,
    kCount = 22,
};

inline constexpr std::size_t kMaxGraphNodes = static_cast<std::size_t>(DspNodeType::kCount);
inline constexpr std::size_t kGraphTelemetryHeaderFloats = 8;
inline constexpr std::size_t kGraphTelemetryTotalFloats =
    kGraphTelemetryHeaderFloats + kMaxGraphNodes * 2; // [cpuUs, latencySamples] per node

struct DspNodeSlot {
    DspNodeType type{DspNodeType::kSmoothGain};
    bool enabled{false};
    float wetMix{1.0f};
};

struct DspGraphSnapshot {
    std::array<DspNodeSlot, kMaxGraphNodes> slots{};
    std::uint32_t count{0};
    std::uint32_t topologyRevision{0};
};

/**
 * Sample-accurate raised-cosine gain ramp (15–250 ms) for click-free
 * play/pause, seek, mute, volume, and output-device transitions.
 */
class SmoothVolumeController final {
public:
    void configure(double sampleRate) noexcept;
    void setTarget(float targetGain, float rampMs) noexcept;
    void reset(float initialGain = 1.0f) noexcept;
    void process(float* interleaved, std::int32_t frameCount, std::int32_t channelCount) noexcept;

    [[nodiscard]] float currentGain() const noexcept { return currentGain_; }

private:
    double sampleRate_{48000.0};
    std::atomic<float> targetGain_{1.0f};
    std::atomic<float> rampMs_{30.0f};
    float startGain_{1.0f};
    float currentGain_{1.0f};
    float activeTarget_{1.0f};
    std::int32_t rampFramesTotal_{0};
    std::int32_t rampFramesDone_{0};
};

/**
 * Lock-free, allocation-free, reorderable DSP graph coordinator.
 *
 * Control thread publishes immutable [DspGraphSnapshot] into an inactive
 * double-buffer slot. Audio thread loads the active slot atomically, detects
 * topology revisions, and runs a 20 ms equal-power crossfade between the
 * previous and new node order using pre-allocated scratch buffers.
 */
class DspGraph final {
public:
    static constexpr std::int32_t kMaxScratchFrames = 8192;

    DspGraph() noexcept;

    void configure(double sampleRate) noexcept;
    void reset() noexcept;

    /** Control thread: publishes a new node order/bypass snapshot lock-free. */
    void publishSnapshot(const DspNodeSlot* slots, std::uint32_t count) noexcept;

    /** Audio thread: reads the latest published snapshot (wait-free). */
    [[nodiscard]] const DspGraphSnapshot& acquireSnapshot() noexcept;

    /** Audio thread: updates per-node CPU EMA (us) and latency (samples). */
    void recordNodeMetrics(DspNodeType type, float cpuUs, std::int32_t latencySamples) noexcept;

    /** Audio thread: sanitizes output buffer against NaN/Inf and counts clips. */
    void sanitizeAndMeterOutput(
        float* interleaved,
        std::int32_t frameCount,
        std::int32_t channelCount,
        float inputPeakLinear,
        float limiterGrDb,
        bool bitPerfectBypassed) noexcept;

    /** Control thread: reads atomic telemetry into [out] (>= kGraphTelemetryTotalFloats). */
    bool readTelemetry(float* out, std::size_t count) const noexcept;

    [[nodiscard]] std::int32_t totalLatencySamples() const noexcept {
        return totalLatencySamples_.load(std::memory_order_relaxed);
    }

    /** Equal-power crossfade state helper for topology swaps. */
    [[nodiscard]] bool isCrossfading() const noexcept { return crossfadeRemaining_ > 0; }
    void startCrossfadeIfNeeded(std::uint32_t newRevision) noexcept;
    void advanceCrossfade(
        const float* oldBuf,
        float* newBuf,
        std::int32_t frameCount,
        std::int32_t channelCount) noexcept;

    /** Pre-allocated scratch buffer for dual-topology crossfade (max kMaxScratchFrames * 2). */
    float* scratchBuffer() noexcept { return scratch_.data(); }

private:
    std::array<DspGraphSnapshot, 2> snapshots_{};
    std::atomic<std::uint32_t> activeSnapshotIdx_{0};
    std::atomic<std::uint32_t> writeSeq_{0};
    std::uint32_t lastObservedRevision_{0};

    double sampleRate_{48000.0};
    std::int32_t crossfadeTotal_{960}; // 20 ms @ 48 kHz
    std::int32_t crossfadeRemaining_{0};
    std::array<float, kMaxScratchFrames * 2> scratch_{};

    std::array<std::atomic<float>, kMaxGraphNodes> nodeCpuUs_{};
    std::array<std::atomic<std::int32_t>, kMaxGraphNodes> nodeLatencySamples_{};

    std::atomic<std::int32_t> totalLatencySamples_{0};
    std::atomic<float> totalLatencyMs_{0.0f};
    std::atomic<float> totalCpuPercent_{0.0f};
    std::atomic<float> inputPeakDbfs_{-120.0f};
    std::atomic<float> outputPeakDbfs_{-120.0f};
    std::atomic<float> limiterGrDb_{0.0f};
    std::atomic<std::uint32_t> nanGuardCount_{0};
    std::atomic<std::uint32_t> clipCount_{0};
    std::atomic<bool> bitPerfectBypassed_{false};
};

} // namespace lastwave::audio
