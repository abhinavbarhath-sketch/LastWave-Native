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

namespace lastwave::audio {

struct DynamicsBiquad {
    double b0{1.0}, b1{0.0}, b2{0.0}, a1{0.0}, a2{0.0};
    double z1L{0.0}, z2L{0.0}, z1R{0.0}, z2R{0.0};

    void clear() noexcept { z1L = z2L = z1R = z2R = 0.0; }
    double tick(double x, int ch) noexcept;
    void setButterworthLp2(double sr, double freq) noexcept;
    void setButterworthHp2(double sr, double freq) noexcept;
    void setPeaking(double sr, double freq, double q, double gainDb) noexcept;
    void setLowShelf(double sr, double freq, double gainDb) noexcept;
    void setHighShelf(double sr, double freq, double gainDb) noexcept;
};

/**
 * ISO 226:2023 Equal-Loudness Compensation anchored to 0 dB at 1 kHz.
 * Computes exact contour difference between [refPhon] and [currentPhon],
 * clamped to [-6, +12 dB].
 */
class Iso226LoudnessNode final {
public:
    static double contourOffsetDbAt1kAnchored(double freqHz, double refPhon, double currentPhon) noexcept;

    void configure(double sampleRate) noexcept;
    void reset() noexcept;
    void setParams(bool enabled, float refPhon, float currentPhon, float amount) noexcept;
    void process(float* interleaved, std::int32_t frameCount, std::int32_t channelCount) noexcept;

private:
    void rebuildFilters() noexcept;

    double sampleRate_{48000.0};
    std::atomic<bool> enabled_{false};
    std::atomic<float> refPhon_{80.0f};
    std::atomic<float> currentPhon_{65.0f};
    std::atomic<float> amount_{0.5f};

    float appliedRef_{80.0f}, appliedCur_{65.0f}, appliedAmt_{0.5f};
    std::array<DynamicsBiquad, 6> bands_{};
};

/**
 * 4x oversampled True-Peak Lookahead Limiter (5 ms lookahead) + soft-clip option.
 */
class TruePeakLimiterNode final {
public:
    static constexpr std::size_t kMaxLookaheadFrames = 2048;

    void configure(double sampleRate) noexcept;
    void reset() noexcept;
    void setParams(bool enabled, float ceilingDbfs, float releaseMs, bool softClip) noexcept;
    void process(float* interleaved, std::int32_t frameCount, std::int32_t channelCount) noexcept;

    [[nodiscard]] std::int32_t latencySamples() const noexcept {
        return enabled_.load(std::memory_order_acquire) ? lookaheadFrames_ : 0;
    }
    [[nodiscard]] float gainReductionDb() const noexcept { return lastGrDb_; }

private:
    float estimateTruePeak4x(float s0, float s1, float s2, float s3) const noexcept;

    double sampleRate_{48000.0};
    std::int32_t lookaheadFrames_{240};
    std::atomic<bool> enabled_{true};
    std::atomic<float> ceilingDbfs_{-0.3f};
    std::atomic<float> releaseMs_{60.0f};
    std::atomic<bool> softClip_{false};

    std::array<float, kMaxLookaheadFrames> ringL_{}, ringR_{};
    std::size_t writeIdx_{0};
    float prevL_[4]{}, prevR_[4]{};
    float envGain_{1.0f};
    float lastGrDb_{0.0f};
};

/**
 * Slow loudness-riding Dynamic AGC with noise-gate floor (-55 dBFS default).
 */
class DynamicAgcNode final {
public:
    void configure(double sampleRate) noexcept;
    void reset() noexcept;
    void setParams(bool enabled, float targetDbfs, float maxGainDb, float gateDbfs) noexcept;
    void process(float* interleaved, std::int32_t frameCount, std::int32_t channelCount) noexcept;

private:
    double sampleRate_{48000.0};
    std::atomic<bool> enabled_{false};
    std::atomic<float> targetDbfs_{-16.0f};
    std::atomic<float> maxGainDb_{9.0f};
    std::atomic<float> gateDbfs_{-55.0f};

    double rmsAccum_{0.0};
    float currentGain_{1.0f};
};

/**
 * 5-Band Linkwitz-Riley 4th-Order (LR4) Multiband Compressor.
 */
class MultibandCompNode final {
public:
    static constexpr std::size_t kBandCount = 5;

    struct BandParams {
        float threshDb{-18.0f};
        float ratio{2.5f};
        float kneeDb{4.0f};
        float attackMs{15.0f};
        float releaseMs{120.0f};
        float makeupDb{0.0f};
        bool bypass{false};
        bool solo{false};
        bool mute{false};
    };

    void configure(double sampleRate) noexcept;
    void reset() noexcept;
    void setGlobal(bool enabled, const float* splitFreqsHz) noexcept;
    void setBand(std::size_t bandIdx, const BandParams& params) noexcept;
    void process(float* interleaved, std::int32_t frameCount, std::int32_t channelCount) noexcept;

private:
    struct Lr4Crossover {
        DynamicsBiquad lp1, lp2, hp1, hp2;
        void configure(double sr, double freq) noexcept;
        void clear() noexcept;
        void split(double in, int ch, double& lowOut, double& highOut) noexcept;
    };

    void rebuildCrossovers() noexcept;

    double sampleRate_{48000.0};
    std::atomic<bool> enabled_{false};
    std::array<std::atomic<float>, 4> splitsHz_{
        120.0f, 500.0f, 2200.0f, 8000.0f
    };
    std::array<float, 4> appliedSplitsHz_{120.0f, 500.0f, 2200.0f, 8000.0f};
    std::array<Lr4Crossover, 4> crossovers_{};

    std::array<BandParams, kBandCount> bands_{};
    std::array<float, kBandCount> envDb_{};
};

/**
 * Fast peak-detecting FET Compressor (1176-style vocal/drum punch).
 */
class FetCompNode final {
public:
    void configure(double sampleRate) noexcept;
    void reset() noexcept;
    void setParams(bool enabled, float driveDb, float ratio, float attackMs, float releaseMs, float wetMix) noexcept;
    void process(float* interleaved, std::int32_t frameCount, std::int32_t channelCount) noexcept;

private:
    double sampleRate_{48000.0};
    std::atomic<bool> enabled_{false};
    std::atomic<float> driveDb_{6.0f};
    std::atomic<float> ratio_{4.0f};
    std::atomic<float> attackMs_{2.0f};
    std::atomic<float> releaseMs_{80.0f};
    std::atomic<float> wetMix_{1.0f};
    float env_{0.0f};
};

/**
 * Dual-envelope Attack / Sustain Transient Shaper.
 */
class TransientShaperNode final {
public:
    void configure(double sampleRate) noexcept;
    void reset() noexcept;
    void setParams(bool enabled, float attackAmount, float sustainAmount) noexcept;
    void process(float* interleaved, std::int32_t frameCount, std::int32_t channelCount) noexcept;

private:
    double sampleRate_{48000.0};
    std::atomic<bool> enabled_{false};
    std::atomic<float> attack_{-0.0f};
    std::atomic<float> sustain_{0.0f};
    float fastEnv_{0.0f};
    float slowEnv_{0.0f};
};

} // namespace lastwave::audio
