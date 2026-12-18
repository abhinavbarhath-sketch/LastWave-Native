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
 * Per-block parameter block handed from DspProcessor (which owns the atomic
 * targets) to Spatial8DNode. `wetTarget` is already gated by the caller:
 * mode off, a spatial-source veto, or A/B dry compare all arrive here as 0.
 */
struct Spatial8DParams {
    float wetTarget{0.0f};
    float roomMix{0.35f};
    std::int32_t mode{0}; // 0 = off, 1 = orbit, 2 = static azimuth
    float azimuthDeg{0.0f};
    float speedHz{0.15f};
    float headYawDeg{0.0f};
};

/**
 * Refined binaural 8D spatializer (analytical backend).
 *
 * Model: the stereo mix is a soundstage rotated by azimuth theta (the shipped
 * Kotlin semantics), rendered per ear with Woodworth ITD (cubic-interpolated
 * fractional delay), frequency-weighted equal-power ILD, and a far-ear-only
 * head-shadow low-pass. A Linkwitz-Riley 4th-order crossover at 280 Hz keeps
 * the LF band diotic and undelayed (a 1-pole complement leaks too much phase
 * error at 100 Hz — host-test measured), so bass never wanders with the
 * orbit. A small embedded Schroeder hall provides the `roomMix` return; the
 * independent RoomReverbNode (world-static FDN tail) runs downstream.
 *
 * Real-time contract: process() performs no allocation, locking, JNI, I/O or
 * logging, and evaluates transcendentals once per block (coefficients are
 * linearly ramped across the block's frames). All buffers are fixed-size
 * members. configure()/reset() are control-thread calls.
 */
class Spatial8DNode final {
public:
    // 512 entries cover the max Woodworth ITD (~254 samples at 384 kHz) plus
    // the cubic interpolation taps on both sides.
    static constexpr std::size_t kDelaySize = 512;
    static constexpr std::size_t kDelayMask = kDelaySize - 1;
    static constexpr std::size_t kCombs = 4;
    static constexpr std::size_t kAllpass = 2;
    // Hall lengths scale with sample rate (base values are @44.1 kHz);
    // sized for the 384 kHz ceiling.
    static constexpr std::size_t kMaxCombLen = 12288;
    static constexpr std::size_t kMaxAllpassLen = 6144;

    void configure(double sampleRate) noexcept;
    // Clears audio state (delay lines, filters, hall). Orbit phase and the
    // smoothed wet/room currents are preserved, matching the Kotlin stage's
    // reset() and the flush-on-seek behavior of the sink.
    void reset() noexcept;

    void process(
        float* interleaved,
        std::int32_t frameCount,
        std::int32_t channelCount,
        const Spatial8DParams& params) noexcept;

    [[nodiscard]] bool isActive() const noexcept {
        return active_.load(std::memory_order_relaxed);
    }
    [[nodiscard]] float currentWet() const noexcept {
        return telemetryWet_.load(std::memory_order_relaxed);
    }
    [[nodiscard]] float azimuthDeg() const noexcept {
        return telemetryAzimuthDeg_.load(std::memory_order_relaxed);
    }
    [[nodiscard]] std::int32_t latencySamples() const noexcept { return 0; }

private:
    // Double-precision DF-II transposed biquad, same conventions as
    // DspProcessor::Biquad (kept local so the node stays host-testable
    // without pulling in the whole processor).
    struct Biquad {
        double b0{1.0};
        double b1{0.0};
        double b2{0.0};
        double a1{0.0};
        double a2{0.0};
        double z1{0.0};
        double z2{0.0};

        double tick(double x) noexcept {
            const double y = b0 * x + z1;
            z1 = b1 * x - a1 * y + z2;
            z2 = b2 * x - a2 * y;
            return y;
        }
        void clear() noexcept {
            z1 = 0.0;
            z2 = 0.0;
        }
        void settle() noexcept {
            if (!std::isfinite(z1) || !std::isfinite(z2)) {
                z1 = 0.0;
                z2 = 0.0;
            } else {
                if (std::abs(z1) < 1e-20) z1 = 0.0;
                if (std::abs(z2) < 1e-20) z2 = 0.0;
            }
        }
    };

    struct Coeffs {
        double delayL{0.0};
        double delayR{0.0};
        double gainL{1.0};
        double gainR{1.0};
        double alphaFarL{1.0};
        double alphaFarR{1.0};
        double cross{0.0};
    };

    static Biquad makeLowPass(double sampleRate, double freqHz, double q) noexcept;
    static Biquad makeHighPass(double sampleRate, double freqHz, double q) noexcept;

    void clearState() noexcept;
    [[nodiscard]] Coeffs coeffsFor(double azimuthRad) const noexcept;
    [[nodiscard]] float readInterpolated(const float* buf, double delaySamples) const noexcept;
    void processHall(float input, float& outL, float& outR) noexcept;

    double sampleRate_{48000.0};
    double phaseRad_{0.0};     // orbit phase, preserved across reset()
    double azimuthRad_{0.0};   // smoothed effective azimuth (static mode)
    float currentWet_{0.0f};
    float currentRoom_{0.35f};

    std::atomic<bool> active_{false};
    std::atomic<float> telemetryWet_{0.0f};
    std::atomic<float> telemetryAzimuthDeg_{0.0f};

    // Per-configure coefficients (control thread writes, audio thread reads;
    // reconfiguration happens under the processor lock / between streams).
    float wetRampStep_{1.0f / 2400.0f};
    float roomAlpha_{0.001f};
    float azimuthAlpha_{0.001f};

    std::array<float, kDelaySize> delayL_{};
    std::array<float, kDelaySize> delayR_{};
    std::size_t delayWrite_{0};
    // Linkwitz-Riley 4 crossover at 280 Hz: [channel][biquad] bands.
    std::array<std::array<Biquad, 2>, 2> lpBand_{};
    std::array<std::array<Biquad, 2>, 2> hpBand_{};
    std::array<double, 2> lpFar_{};     // far-ear head-shadow states (L, R)

    std::array<std::array<float, kMaxCombLen>, kCombs> combL_{};
    std::array<std::array<float, kMaxCombLen>, kCombs> combR_{};
    std::array<std::size_t, kCombs> combLenL_{};
    std::array<std::size_t, kCombs> combLenR_{};
    std::array<std::size_t, kCombs> combIdxL_{};
    std::array<std::size_t, kCombs> combIdxR_{};
    std::array<float, kCombs> combLpL_{};
    std::array<float, kCombs> combLpR_{};
    std::array<std::array<float, kMaxAllpassLen>, kAllpass> apL_{};
    std::array<std::array<float, kMaxAllpassLen>, kAllpass> apR_{};
    std::array<std::size_t, kAllpass> apLenL_{};
    std::array<std::size_t, kAllpass> apLenR_{};
    std::array<std::size_t, kAllpass> apIdxL_{};
    std::array<std::size_t, kAllpass> apIdxR_{};
};

} // namespace lastwave::audio
