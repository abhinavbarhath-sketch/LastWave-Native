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
#include <string>
#include <vector>

namespace lastwave::audio {

struct VdcBiquad {
    double b0{1.0};
    double b1{0.0};
    double b2{0.0};
    double a1{0.0};
    double a2{0.0};
};

struct VdcRateBank {
    std::int32_t sampleRate{48000};
    std::vector<VdcBiquad> sections{};
};

/**
 * Strict parser for ViPER-DDC `.vdc` IIR correction files.
 * Validates finite coefficients and IIR pole stability (`|pole| < 0.9999`)
 * off-thread before handing sections to [VdcNode].
 */
class VdcParser final {
public:
    static constexpr std::size_t kMaxSosSections = 64;

    static bool parse(const std::string& text, std::vector<VdcRateBank>& outBanks) noexcept;
    static bool isStableSos(double a1, double a2) noexcept;
};

/**
 * Lock-free `double`-precision SOS cascade evaluator for `.vdc` headphone profiles.
 */
class VdcNode final {
public:
    void configure(double sampleRate) noexcept;
    void reset() noexcept;

    /** Control thread: loads parsed `.vdc` banks and selects nearest sample rate. */
    bool loadBanks(const std::vector<VdcRateBank>& banks) noexcept;
    void clear() noexcept;
    void setParams(bool enabled, float wetMix) noexcept;

    void process(float* interleaved, std::int32_t frameCount, std::int32_t channelCount) noexcept;

    [[nodiscard]] bool isActive() const noexcept {
        return enabled_.load(std::memory_order_acquire) &&
            banks_[activeBank_.load(std::memory_order_acquire)].count > 0;
    }

private:
    struct SosBank {
        std::array<VdcBiquad, VdcParser::kMaxSosSections> sos{};
        std::size_t count{0};
    };

    void selectBestBank() noexcept;

    double sampleRate_{48000.0};
    std::vector<VdcRateBank> cachedBanks_{};
    std::array<SosBank, 2> banks_{};
    std::atomic<std::uint32_t> activeBank_{0};
    std::atomic<std::uint32_t> revision_{0};
    std::uint32_t appliedRevision_{0};

    std::atomic<bool> enabled_{false};
    std::atomic<float> wetMix_{1.0f};

    std::array<std::array<double, 2>, VdcParser::kMaxSosSections> z1_{};
    std::array<std::array<double, 2>, VdcParser::kMaxSosSections> z2_{};
};

} // namespace lastwave::audio
