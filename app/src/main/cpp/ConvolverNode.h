/*
 * Copyright (C) 2026 LastWave Authors (https://github.com/Clash-Projects/LastWave-Native)
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

#pragma once

#include <array>
#include <atomic>
#include <cstddef>
#include <cstdint>
#include <vector>

namespace lastwave::audio {

/**
 * Self-contained radix-2 Cooley-Tukey FFT for real/complex audio blocks.
 * Precomputes twiddle factors on configure() so transform() is allocation-free.
 */
class Radix2Fft final {
public:
    void init(std::size_t fftSize);
    void forwardReal(const float* timeIn, float* realOut, float* imagOut) const noexcept;
    void inverseReal(const float* realIn, const float* imagIn, float* timeOut) const noexcept;
    void complexTransform(float* real, float* imag, bool inverse) const noexcept;

    [[nodiscard]] std::size_t size() const noexcept { return n_; }

private:
    std::size_t n_{0};
    std::size_t log2N_{0};
    std::vector<std::size_t> bitRev_;
    std::vector<float> cosTable_;
    std::vector<float> sinTable_;
};

/**
 * Uniform-partitioned overlap-add FFT Convolver for `.irs`/`.wav`/`.flac` IRs.
 *
 * All IR loading, resampling, and partition FFT precomputation happen off-thread
 * in [loadImpulseResponse()]. The audio thread atomically swaps to the latest
 * prepared IR bank without locks or heap allocations.
 */
class ConvolverNode final {
public:
    static constexpr std::size_t kBlockSize = 512;
    static constexpr std::size_t kFftSize = kBlockSize * 2; // 1024
    static constexpr std::size_t kMaxIrSamples = 480000;    // 10s @ 48 kHz

    ConvolverNode() noexcept;

    void configure(double sampleRate) noexcept;
    void reset() noexcept;

    /**
     * Control thread: prepares partitioned FFTs from interleaved or mono/stereo/true-stereo IR.
     * [channels] must be 1 (mono), 2 (dual-mono stereo), or 4 (true-stereo: LL, LR, RL, RR).
     */
    bool loadImpulseResponse(
        const float* irData,
        std::size_t frameCount,
        std::int32_t channels,
        bool autoGain = true) noexcept;

    void clearImpulseResponse() noexcept;
    void setParams(bool enabled, float wetMix, float preGainDb) noexcept;

    /** Audio thread: processes interleaved stereo Float32 in place. */
    void process(float* interleaved, std::int32_t frameCount, std::int32_t channelCount) noexcept;

    [[nodiscard]] std::int32_t latencySamples() const noexcept { return 0; }
    [[nodiscard]] bool isActive() const noexcept {
        return enabled_.load(std::memory_order_acquire) &&
            banks_[activeBank_.load(std::memory_order_acquire)].numPartitions > 0;
    }

private:
    struct IrBank {
        std::size_t numPartitions{0};
        std::int32_t irChannels{0};
        // Flattened [partition * (kFftSize) + bin] per path (up to 4 paths: LL, LR, RL, RR)
        std::array<std::vector<float>, 4> partReal{};
        std::array<std::vector<float>, 4> partImag{};
        float autoGainScale{1.0f};
    };

    void processBlock512(float* left, float* right) noexcept;

    Radix2Fft fft_{};
    std::array<IrBank, 2> banks_{};
    std::atomic<std::uint32_t> activeBank_{0};
    std::atomic<std::uint32_t> irRevision_{0};
    std::uint32_t appliedIrRevision_{0};

    std::atomic<bool> enabled_{false};
    std::atomic<float> wetMix_{1.0f};
    std::atomic<float> preGainDb_{0.0f};

    // Pre-allocated FDL (Frequency Delay Line) & overlap-add state
    std::size_t maxPartitions_{0};
    std::size_t fdlCursor_{0};
    std::vector<float> fdlRealL_, fdlImagL_;
    std::vector<float> fdlRealR_, fdlImagR_;
    std::array<float, kFftSize> timeBuf_{};
    std::array<float, kFftSize> accumRealL_{}, accumImagL_{};
    std::array<float, kFftSize> accumRealR_{}, accumImagR_{};
    std::array<float, kBlockSize> inAccumL_{}, inAccumR_{};
    std::array<float, kBlockSize> outBufL_{}, outBufR_{};
    std::array<float, kBlockSize> overlapL_{}, overlapR_{};
    std::size_t inPos_{0};
};

/**
 * Linear-Phase Graphic EQ using 4096-point Hann-windowed Overlap-Add FFT FIR.
 * Reports exact algorithmic latency (2048 samples) when enabled.
 */
class LinearPhaseGeqNode final {
public:
    static constexpr std::size_t kFftSize = 4096;
    static constexpr std::size_t kHopSize = 2048;
    static constexpr std::size_t kBandCount = 15;

    LinearPhaseGeqNode() noexcept;

    void configure(double sampleRate) noexcept;
    void reset() noexcept;

    /** Control thread: updates 15-band gains (dB) and builds symmetric zero-phase mag response. */
    void setBands(bool enabled, const float* gainsDb, std::size_t count) noexcept;

    void process(float* interleaved, std::int32_t frameCount, std::int32_t channelCount) noexcept;

    [[nodiscard]] std::int32_t latencySamples() const noexcept {
        return enabled_.load(std::memory_order_acquire) ? static_cast<std::int32_t>(kHopSize) : 0;
    }

private:
    void processHop() noexcept;

    Radix2Fft fft_{};
    double sampleRate_{48000.0};
    std::atomic<bool> enabled_{false};
    std::array<std::array<float, kFftSize>, 2> magResponse_{};
    std::atomic<std::uint32_t> activeMagIdx_{0};

    std::array<float, kFftSize> hann_{};
    std::array<float, kFftSize> inRingL_{}, inRingR_{};
    std::array<float, kFftSize> outAccumL_{}, outAccumR_{};
    std::array<float, kHopSize> readyL_{}, readyR_{};
    std::array<float, kFftSize> specReal_{}, specImag_{}, timeScratch_{};
    std::size_t hopPos_{0};
};

} // namespace lastwave::audio
