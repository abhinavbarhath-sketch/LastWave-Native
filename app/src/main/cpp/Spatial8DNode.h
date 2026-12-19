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
#include <vector>

namespace lastwave::audio {

/**
 * Per-block parameter block handed from DspProcessor (which owns the atomic
 * targets) to Spatial8DNode. `wetTarget` is already gated by the caller:
 * mode off, a spatial-source veto, or A/B dry compare all arrive here as 0.
 *
 * Extended fields carry neutral defaults so a caller that only sets the
 * legacy six fields reproduces the original analytical orbit: vocalLock 1
 * (Mid orbits fully), elevation 0, distance at the 1.5 m reference (unity
 * gain, open air LP), HRTF backend off. Product defaults (120 Hz anchor,
 * 0.30 vocal lock, Studio room) live in DspProcessor atomics / prefs, not
 * here, so host tests stay explicit.
 */
struct Spatial8DParams {
    float wetTarget{0.0f};
    float roomMix{0.35f};
    // 0 = off, 1 = circle orbit, 2 = manual/static, 3 = figure-8, 4 = pendulum.
    std::int32_t mode{0};
    float azimuthDeg{0.0f};
    float speedHz{0.15f};
    float headYawDeg{0.0f};

    float elevationDeg{0.0f};
    float distanceM{1.5f};
    float vocalLock{1.0f};       // Mid orbit factor 0..1 (1 = legacy full orbit)
    float bassCutoffHz{120.0f};
    std::int32_t bassAnchor{1};  // 1 = mono-sum sub-bass below cutoff, bypass rotation
    std::int32_t roomPreset{0};  // 0 = Studio, 1 = Hall, 2 = Open Air
    float crossfeed{0.0f};       // 0..1 extra opposite-ear bleed (-6..-12 dB region)
    float bpm{0.0f};
    std::int32_t bpmSync{0};
    float beatsPerOrbit{4.0f};
    float arcDeg{90.0f};         // pendulum half-arc
    float headPitchDeg{0.0f};
    float headRollDeg{0.0f};
    std::int32_t hrtfEnabled{0}; // 1 = FIR backend when a grid is loaded
};

/**
 * Refined binaural 8D spatializer (analytical backend) with optional HRIR
 * FIR backend, frequency-selective bass anchoring, Mid-Side vocal lock,
 * spherical trajectories (circle / figure-8 / pendulum / manual), distance
 * attenuation with air-absorption roll-off, and 6-DoF head compensation.
 *
 * Model: the stereo mix is split by a Linkwitz-Riley 4 crossover; the low
 * band recombines diotically (mono-summed when the bass anchor is on) and
 * bypasses rotation. The high band is decomposed to Mid/Side; Mid orbits at
 * `vocalLock` times the Side azimuth and is rendered per ear with Woodworth
 * ITD (cubic-interpolated fractional delay), frequency-weighted equal-power
 * ILD, and a far-ear head-shadow low-pass. Elevation scales the horizontal
 * ITD/ILD projection; distance scales gain (1/r about a 1.5 m reference)
 * and HF roll-off. Eight early-reflection taps plus an embedded Schroeder
 * hall (preset-tuned) provide the `roomMix` return. With the FIR backend
 * enabled, Mid is convolved with bilinearly interpolated HRIRs from the
 * loaded grid instead of the analytical delay/gain path, crossfaded
 * click-free between updates.
 *
 * Real-time contract: process() performs no allocation, locking, JNI, I/O
 * or logging, and evaluates transcendentals once per block (coefficients are
 * linearly ramped across the block's frames). All buffers are fixed-size
 * members. configure()/loadHrtfGrid()/reset() are control-thread calls; the
 * HRIR grid is published by atomic pointer swap (RCU-style deferred
 * reclamation: retired grids are freed only after newer publications), so
 * the audio thread can dereference its block snapshot without locks.
 */
class Spatial8DNode final {
public:
    Spatial8DNode() = default;
    ~Spatial8DNode();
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
    static constexpr std::size_t kMaxFirTaps = 512;
    static constexpr std::size_t kEarlyBufSize = 4096;
    static constexpr std::size_t kBleedBufSize = 32;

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
    [[nodiscard]] float elevationDeg() const noexcept {
        return telemetryElevationDeg_.load(std::memory_order_relaxed);
    }
    [[nodiscard]] float distanceM() const noexcept {
        return telemetryDistanceM_.load(std::memory_order_relaxed);
    }
    [[nodiscard]] float gainReductionDb() const noexcept {
        return telemetryGrDb_.load(std::memory_order_relaxed);
    }
    [[nodiscard]] double sampleRate() const noexcept { return sampleRate_; }
    [[nodiscard]] bool hasHrtfGrid() const noexcept {
        return hrtfGridPtr_.load(std::memory_order_acquire) != nullptr;
    }
    // 0 = analytical only, 1 = built-in procedural grid, 2 = custom grid.
    [[nodiscard]] std::int32_t hrtfProfileId() const noexcept {
        return hrtfProfileId_.load(std::memory_order_relaxed);
    }
    [[nodiscard]] std::int32_t latencySamples() const noexcept {
        return firTapsActive_ > 0 ? static_cast<std::int32_t>(firTapsActive_) : 0;
    }

    /**
     * Control thread: publishes a custom HRIR grid (azimuth/elevation per
     * direction, interleaved per-ear FIRs). Validates shapes and replaces
     * the previous grid atomically; the audio thread crossfades to it.
     * Returns false (keeping the current grid) on any malformed input.
     */
    bool loadHrtfGrid(
        const float* azimuthsDeg,
        const float* elevationsDeg,
        const float* firL,
        const float* firR,
        std::size_t directionCount,
        std::size_t tapCount) noexcept;
    void clearHrtfGrid() noexcept;

private:
    struct HrtfGrid {
        std::vector<float> azDeg;
        std::vector<float> elDeg;
        std::vector<float> firL; // [dir * taps + tap]
        std::vector<float> firR;
        std::size_t dirs{0};
        std::size_t taps{0};
        std::int32_t profileId{0};
    };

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
        double gainDist{1.0};
        double alphaDist{1.0};
    };

    struct Target {
        double azRad{0.0};
        double elRad{0.0};
    };

    static Biquad makeLowPass(double sampleRate, double freqHz, double q) noexcept;
    static Biquad makeHighPass(double sampleRate, double freqHz, double q) noexcept;

    void clearState() noexcept;
    void publishGrid(const HrtfGrid* grid) noexcept;
    void buildCrossover(double cutoffHz) noexcept;
    void buildBuiltInGrid() noexcept;
    [[nodiscard]] Coeffs coeffsFor(double azimuthRad, double elevationRad, double distanceM) const noexcept;
    [[nodiscard]] Target trajectoryAt(double phaseRad, const Spatial8DParams& params) const noexcept;
    [[nodiscard]] float readInterpolated(const float* buf, double delaySamples) const noexcept;
    [[nodiscard]] float convolveFir(const float* history, const float* fir, std::size_t taps) const noexcept;
    void refreshFirTarget(const HrtfGrid& grid, double azimuthRad, double elevationRad) noexcept;
    void processHall(float input, float& outL, float& outR) noexcept;

    double sampleRate_{48000.0};
    double phaseRad_{0.0};     // orbit phase, preserved across reset()
    double azimuthRad_{0.0};   // smoothed effective azimuth (manual mode)
    double elevationRad_{0.0}; // smoothed effective elevation (manual mode)
    float currentWet_{0.0f};
    float currentRoom_{0.35f};
    double crossoverHz_{120.0};

    std::atomic<bool> active_{false};
    std::atomic<float> telemetryWet_{0.0f};
    std::atomic<float> telemetryAzimuthDeg_{0.0f};
    std::atomic<float> telemetryElevationDeg_{0.0f};
    std::atomic<float> telemetryDistanceM_{1.5f};
    std::atomic<float> telemetryGrDb_{0.0f};
    std::atomic<std::int32_t> hrtfProfileId_{0};
    std::atomic<const HrtfGrid*> hrtfGridPtr_{nullptr};
    // Control-thread only: retired grids awaiting deferred deletion.
    std::array<const HrtfGrid*, 4> retiredGrids_{nullptr, nullptr, nullptr, nullptr};
    std::size_t retiredGridHead_{0};

    // Per-configure coefficients (control thread writes, audio thread reads;
    // reconfiguration happens under the processor lock / between streams).
    float wetRampStep_{1.0f / 2400.0f};
    float roomAlpha_{0.001f};
    float azimuthAlpha_{0.001f};

    std::array<float, kDelaySize> delayL_{};
    std::array<float, kDelaySize> delayR_{};
    std::array<float, kDelaySize> delayMid_{};
    std::array<float, kDelaySize> delaySide_{};
    std::size_t delayWrite_{0};
    // Linkwitz-Riley 4 crossover: [channel][biquad] bands.
    std::array<std::array<Biquad, 2>, 2> lpBand_{};
    std::array<std::array<Biquad, 2>, 2> hpBand_{};
    std::array<double, 2> lpFarMid_{};  // far-ear shadow states for Mid (L, R)
    std::array<double, 2> lpFarSide_{}; // far-ear shadow states for Side (L, R)
    std::array<double, 2> lpDist_{};    // air-absorption states (L, R)
    std::array<float, kEarlyBufSize> earlyBuf_{};
    std::size_t earlyWrite_{0};
    std::array<float, kBleedBufSize> bleedHistL_{};
    std::array<float, kBleedBufSize> bleedHistR_{};
    std::size_t bleedWrite_{0};

    // Active / fading-out FIR banks for the Mid convolution (audio thread).
    std::array<float, kMaxFirTaps> firActiveL_{};
    std::array<float, kMaxFirTaps> firActiveR_{};
    std::array<float, kMaxFirTaps> firPrevL_{};
    std::array<float, kMaxFirTaps> firPrevR_{};
    std::size_t firTapsActive_{0};
    std::size_t firTapsPrev_{0};
    std::int32_t firFadePos_{0};
    std::int32_t firFadeLen_{480};
    float firTargetAzRad_{1e30};
    float firTargetElRad_{1e30};

    // Hall tuning selected per block from the room preset (audio thread).
    float hallFeedback_{0.62f};
    float hallDamp_{0.45f};
    float hallWetScale_{0.30f};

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
