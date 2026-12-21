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
#include <string>
#include <vector>

namespace lastwave::audio {

/**
 * Per-band Dynamic EQ (up to 8 bands) with threshold, ratio, attack/release,
 * max boost/cut, and delta-listen audition mode.
 */
class DynamicEqNode final {
public:
    static constexpr std::size_t kMaxBands = 8;

    struct BandConfig {
        bool enabled{false};
        float freqHz{1000.0f};
        float q{1.0f};
        float threshDb{-20.0f};
        float ratio{2.5f};
        float maxGainDb{-6.0f}; // negative = dynamic cut, positive = dynamic boost
        float attackMs{10.0f};
        float releaseMs{120.0f};
    };

    void configure(double sampleRate) noexcept;
    void reset() noexcept;
    void setGlobal(bool enabled, bool deltaListen) noexcept;
    void setBand(std::size_t idx, const BandConfig& cfg) noexcept;
    void process(float* interleaved, std::int32_t frameCount, std::int32_t channelCount) noexcept;

private:
    double sampleRate_{48000.0};
    std::atomic<bool> enabled_{false};
    std::atomic<bool> deltaListen_{false};
    std::array<BandConfig, kMaxBands> configs_{};
    std::array<DynamicsBiquad, kMaxBands> detectBpf_{};
    std::array<DynamicsBiquad, kMaxBands> activeFilter_{};
    std::array<float, kMaxBands> envDb_{};
    std::array<float, kMaxBands> appliedGainDb_{};
};

/**
 * Sandboxed Liveprog EEL2-style DSP scripting VM.
 *
 * Parses `@slider<N>:name=default,min,max,step` metadata and `@sample`
 * arithmetic statements (`spl0 = ...; spl1 = ...;`) off-thread into a
 * flat bytecode list. Executes on the audio thread with zero heap allocations
 * and a strict per-block instruction watchdog (`kMaxStepsPerSample`).
 */
class LiveprogNode final {
public:
    static constexpr std::size_t kMaxSliders = 8;
    static constexpr std::size_t kMaxInstructions = 256;
    static constexpr std::size_t kMaxStepsPerSample = 512;

    struct SliderDecl {
        std::string name{};
        float defaultVal{0.0f};
        float minVal{0.0f};
        float maxVal{1.0f};
        float step{0.01f};
    };

    enum class Op : std::uint8_t {
        kLoadSpl0, kLoadSpl1, kLoadSlider, kLoadConst, kLoadVar,
        kStoreSpl0, kStoreSpl1, kStoreVar,
        kAdd, kSub, kMul, kDiv, kTanh, kSin, kCos, kAbs, kMin, kMax, kClamp
    };

    struct Instr {
        Op op{Op::kLoadConst};
        std::uint16_t arg{0};
        float imm{0.0f};
    };

    void configure(double sampleRate) noexcept;
    void reset() noexcept;

    /**
     * Off-thread compiler: parses script text, extracts @slider declarations,
     * and returns true on success (or populates [outError]).
     */
    bool compile(const std::string& script, std::vector<SliderDecl>& outSliders, std::string& outError) noexcept;
    void setEnabled(bool enabled) noexcept;
    void setSliderValue(std::size_t idx, float value) noexcept;
    [[nodiscard]] bool watchdogTripped() const noexcept { return watchdogTripped_.load(std::memory_order_relaxed); }

    void process(float* interleaved, std::int32_t frameCount, std::int32_t channelCount) noexcept;

private:
    struct Program {
        std::array<Instr, kMaxInstructions> code{};
        std::size_t count{0};
    };

    double sampleRate_{48000.0};
    std::atomic<bool> enabled_{false};
    std::atomic<bool> watchdogTripped_{false};
    std::array<std::atomic<float>, kMaxSliders> sliders_{};
    std::array<Program, 2> programs_{};
    std::atomic<std::uint32_t> activeProg_{0};
    std::array<float, 32> vars_{};
};

} // namespace lastwave::audio
