/*
 * Copyright (C) 2026 LastWave Authors (https://github.com/Clash-Projects/LastWave-Native)
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

#pragma once

#include "DynamicsNodes.h"

#include <array>
#include <atomic>
#include <cstddef>
#include <cstdint>

namespace lastwave::audio {

/**
 * 2x/4x oversampled 6N1J Tube Simulator & Vintage Tape Saturation
 * with 10 Hz DC-blocking HPF and auto-gain compensation.
 */
class TubeTapeNode final {
public:
    enum Mode : int { kTube6N1J = 0, kTape = 1 };

    void configure(double sampleRate) noexcept;
    void reset() noexcept;
    void setParams(bool enabled, int mode, float driveDb, float warmth, float wetMix, int oversample = 2) noexcept;
    void process(float* interleaved, std::int32_t frameCount, std::int32_t channelCount) noexcept;

private:
    float shapeSample(float x, int mode, float driveLin, float warmth) const noexcept;

    double sampleRate_{48000.0};
    std::atomic<bool> enabled_{false};
    std::atomic<int> mode_{kTube6N1J};
    std::atomic<float> driveDb_{6.0f};
    std::atomic<float> warmth_{0.5f};
    std::atomic<float> wetMix_{0.5f};
    std::atomic<int> oversample_{2};

    std::array<double, 2> dcXPrev_{}, dcYPrev_{};
    std::array<float, 2> prevSample_{};
    std::array<float, 2> tapeLp_{};
};

/**
 * High-band Harmonic Exciter / Spectrum Extension (6–14 kHz)
 * with optional Lossy-Only Auto-Engage flag.
 */
class SpectrumExciterNode final {
public:
    void configure(double sampleRate) noexcept;
    void reset() noexcept;
    void setParams(bool enabled, float intensity, float cutoffHz, bool lossyOnlyAutoEngage, bool isLosslessStream) noexcept;
    void process(float* interleaved, std::int32_t frameCount, std::int32_t channelCount) noexcept;

private:
    double sampleRate_{48000.0};
    std::atomic<bool> enabled_{false};
    std::atomic<float> intensity_{0.35f};
    std::atomic<float> cutoffHz_{8000.0f};
    std::atomic<bool> lossyOnly_{true};
    std::atomic<bool> isLossless_{false};

    float appliedCutoff_{8000.0f};
    DynamicsBiquad hpf_{};
    DynamicsBiquad airShelf_{};
};

/**
 * Band-isolated Sub-Harmonic Bass Expander (f/2 octave-down) + Dynamic Bass
 * that tapers down smoothly at high playback levels to protect transducers.
 */
class SubHarmonicBassNode final {
public:
    void configure(double sampleRate) noexcept;
    void reset() noexcept;
    void setParams(bool enabled, float subAmount, float dynBassDb, float crossoverHz) noexcept;
    void process(float* interleaved, std::int32_t frameCount, std::int32_t channelCount) noexcept;

private:
    double sampleRate_{48000.0};
    std::atomic<bool> enabled_{false};
    std::atomic<float> subAmount_{0.3f};
    std::atomic<float> dynBassDb_{3.0f};
    std::atomic<float> crossoverHz_{90.0f};

    float appliedXover_{90.0f};
    DynamicsBiquad lpf_{};
    DynamicsBiquad subsonicHpf_{};
    float prevSignSample_{0.0f};
    float subFlip_{1.0f};
    float subEnv_{0.0f};
    float levelEnv_{0.0f};
};

/**
 * 8-line Hadamard FDN Room Reverb with damping LPFs, stereo width, and pre-delay.
 */
class RoomReverbNode final {
public:
    static constexpr std::size_t kLines = 8;
    static constexpr std::size_t kMaxPreDelay = 48000; // up to 100 ms @ 384kHz+
    static constexpr std::size_t kMaxLineLen = 16384;

    void configure(double sampleRate) noexcept;
    void reset() noexcept;
    void setParams(bool enabled, float roomSize, float damping, float width, float preDelayMs, float wetMix) noexcept;
    void process(float* interleaved, std::int32_t frameCount, std::int32_t channelCount) noexcept;

private:
    double sampleRate_{48000.0};
    std::atomic<bool> enabled_{false};
    std::atomic<float> roomSize_{0.5f};
    std::atomic<float> damping_{0.4f};
    std::atomic<float> width_{1.0f};
    std::atomic<float> preDelayMs_{15.0f};
    std::atomic<float> wetMix_{0.25f};

    std::array<float, kMaxPreDelay> preBufL_{}, preBufR_{};
    std::size_t preWrite_{0};

    std::array<std::array<float, kMaxLineLen>, kLines> lines_{};
    std::array<std::size_t, kLines> lineLengths_{1117, 1277, 1423, 1559, 1733, 1901, 2081, 2267};
    std::array<std::size_t, kLines> lineIdx_{};
    std::array<float, kLines> dampState_{};
};

/**
 * Stereo Echo/Delay with tone-damped feedback strictly clamped <= 0.92.
 */
class StereoEchoNode final {
public:
    static constexpr std::size_t kMaxDelaySamples = 384000; // 1.0s @ 384 kHz

    StereoEchoNode() noexcept;
    void configure(double sampleRate) noexcept;
    void reset() noexcept;
    void setParams(bool enabled, float delayMs, float feedback, float damp, float wetMix) noexcept;
    void process(float* interleaved, std::int32_t frameCount, std::int32_t channelCount) noexcept;

private:
    double sampleRate_{48000.0};
    std::atomic<bool> enabled_{false};
    std::atomic<float> delayMs_{280.0f};
    std::atomic<float> feedback_{0.35f};
    std::atomic<float> damp_{0.4f};
    std::atomic<float> wetMix_{0.2f};

    std::array<float, 192000> bufL_{}, bufR_{}; // 1s @ 192kHz
    std::size_t writeIdx_{0};
    float lpL_{0.0f}, lpR_{0.0f};
};

/**
 * Constant-power Stereo Pan/Balance + Mid/Side Formant-Band Voice Isolation.
 */
class VoiceAndPanNode final {
public:
    void configure(double sampleRate) noexcept;
    void reset() noexcept;
    void setPan(float pan) noexcept; // -1 (L) .. 0 (Center) .. +1 (R)
    void setVoiceIsolation(bool enabled, float amount, int mode) noexcept; // 0 = Enhance, 1 = Isolate
    void process(float* interleaved, std::int32_t frameCount, std::int32_t channelCount) noexcept;

private:
    double sampleRate_{48000.0};
    std::atomic<float> pan_{0.0f};
    std::atomic<bool> voiceEnabled_{false};
    std::atomic<float> voiceAmount_{0.5f};
    std::atomic<int> voiceMode_{0};
    DynamicsBiquad formantHpf_{};
    DynamicsBiquad formantLpf_{};
};

} // namespace lastwave::audio
