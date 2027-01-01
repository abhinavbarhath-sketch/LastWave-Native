/*
 * Copyright (C) 2026 LastWave Authors (https://github.com/Clash-Projects/LastWave-Native)
 *
 * SPDX-License-Identifier: GPL-3.0-only
 *
 * This file is part of LastWave.
 *
 * LastWave is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, version 3 of the License.
 *
 * LastWave is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with LastWave. If not, see <https://www.gnu.org/licenses/>.
 */

#pragma once

#include <algorithm>
#include <array>
#include <atomic>
#include <cmath>
#include <cstddef>
#include <cstdint>

#include "AdvancedNodes.h"
#include "ColorationNodes.h"
#include "ConvolverNode.h"
#include "DspGraph.h"
#include "DynamicsNodes.h"
#include "ParametricEq.h"
#include "spatial/SpatialDspCore.h"
#include "Spatial8DNode.h"
#include "VdcParser.h"
#include "Reverb.h"
#include "SoundGraph.h"

namespace lastwave::audio {

class DspProcessor final {
public:
    static constexpr std::size_t kEqualizerBandCount = 15;

    DspProcessor() noexcept;
    ~DspProcessor();

    void configure(double sampleRate) noexcept;
    void reset() noexcept;
    void setStudioMasterClarity(bool enabled) noexcept;
    void setBitPerfect(bool enabled) noexcept;
    void setPeakProtectionEnabled(bool enabled) noexcept;
    void setEqualizer(
        bool enabled,
        const float* gainsDb,
        std::size_t gainCount) noexcept;
    // Studio Master Clarity parameterization. All setters are lock-free
    // control-thread calls; the audio thread only performs atomic loads, so
    // process() stays allocation- and lock-free. Neutral defaults (wet 1.0,
    // all trims 0 dB, no Atmos bypass) reproduce the shipping curve
    // sample-exactly.
    static constexpr std::size_t kClarityTrimCount = 8;
    static constexpr int kClarityPresetReference = 0;
    static constexpr int kClarityPresetSpeaker = 1;
    static constexpr int kClarityPresetHeadphone = 2;
    static constexpr int kClarityPresetDac = 3;
    static constexpr int kClarityPresetBluetooth = 4;
    // Per-stage trim order: 0 sub-bass high-pass, 1 bass foundation,
    // 2 low-mid separation, 3 boxiness control, 4 presence detail,
    // 5 air shelf, 6 mono-bass high-pass, 7 exciter high-pass.
    // Peaking/shelf trims offset the stage design gain; high-pass trims
    // apply a linear post gain. Values are clamped to +-12 dB.
    void setClarityWet(float wet) noexcept;
    void setClarityTrims(const float* trimsDb, std::size_t trimCount) noexcept;
    void setClarityPreset(int preset) noexcept;
    // Atmos-aware bypass: while set, the clarity chain fully bypasses
    // independent of the on/off toggle. The toggle state itself is kept,
    // so clearing the flag restores the previous mix without clicks.
    void setClarityAtmosBypass(bool bypass) noexcept;
    static constexpr std::size_t kSpectrumBandCount = 16;
    static constexpr std::size_t kTelemetryCount = 6 + kSpectrumBandCount; // rmsL, rmsR, peakL, peakR, reductionDb, crestFactorDb, 16 bands

    void setCrossfeed(bool enabled, float intensity) noexcept;
    void setCrossfeedTopology(int topology) noexcept;
    // Binaural 8D spatializer: mode 0 = off, 1 = orbit, 2 = static azimuth.
    // Runs even under the bit-perfect compat flag (the ParametricEq
    // precedent: the user asked for it), never on raw direct routes where
    // this processor is not invoked at all.
    void setSpatial8d(
        int mode, float azimuthDeg, float speedHz, float intensity,
        float roomMix, int backend) noexcept;
    // Full 8D parameter push (Phase 1-4). `backend` 1 enables the FIR/HRTF
    // path when a grid is loaded; mode 3 = figure-8, 4 = pendulum.
    void setSpatial8dEx(
        int mode, float azimuthDeg, float speedHz, float intensity,
        float roomMix, int backend,
        float elevationDeg, float distanceM, float vocalLock,
        bool bassAnchor, float bassCutoffHz, int roomPreset,
        float crossfeed, float bpm, bool bpmSync, float beatsPerOrbit,
        float arcDeg) noexcept;
    void setSpatial8dHeadYaw(float yawDeg) noexcept;
    void setSpatial8dHeadTracking(float yawDeg, float pitchDeg, float rollDeg) noexcept;
    bool loadSpatialHrtfGrid(
        const float* azimuthsDeg, const float* elevationsDeg,
        const float* firL, const float* firR,
        std::size_t directionCount, std::size_t tapCount) noexcept;
    void clearSpatialHrtf() noexcept;
    // Internal veto: true while the current source is multichannel spatial
    // content (Atmos/JOC) that the platform/OS spatializer owns.
    void setSpatial8dSourceSpatial(bool spatial) noexcept;
    // [azimuthDeg, backend, active, lastBlockCpuUs, currentWet]
    bool readSpatial8dState(float* out, std::size_t count) noexcept;
    void setStereoWidth(float width) noexcept;
    void setChannelBalance(float balanceDb) noexcept;
    void setNightMode(bool enabled) noexcept;
    void setPreampTrimDb(float trimDb) noexcept;
    void setToneControls(float tiltDb, float subBassDb) noexcept;
    void setEqualLoudness(bool enabled, float amount) noexcept;
    void setTubeWarmth(float amount) noexcept;
    void setChannelMode(int mode) noexcept;
    void setPolarityInvert(bool invert) noexcept;
    void setAbCompareBypass(bool bypass, float compensationDb) noexcept;
    void setTestToneMode(int mode) noexcept;
    void setSmoothVolume(float targetGain, float rampMs) noexcept;
    void setGraphSnapshot(const DspNodeSlot* slots, std::uint32_t count) noexcept;
    bool loadConvolverIr(const float* irData, std::size_t frameCount, std::int32_t channels, bool autoGain) noexcept;
    void setConvolverParams(bool enabled, float wetMix, float preGainDb) noexcept;
    bool loadVdcText(const std::string& text) noexcept;
    void setVdcParams(bool enabled, float wetMix) noexcept;
    void setLinearPhaseGeq(bool enabled, const float* gainsDb, std::size_t count) noexcept;
    void setIso226Loudness(bool enabled, float refPhon, float currentPhon, float amount) noexcept;
    void setTruePeakLimiter(bool enabled, float ceilingDbfs, float releaseMs, bool softClip) noexcept;
    void setDynamicAgc(bool enabled, float targetDbfs, float maxGainDb, float gateDbfs) noexcept;
    void setMultibandGlobal(bool enabled, const float* splitFreqsHz) noexcept;
    void setMultibandBand(std::size_t bandIdx, const MultibandCompNode::BandParams& params) noexcept;
    void setFetComp(bool enabled, float driveDb, float ratio, float attackMs, float releaseMs, float wetMix) noexcept;
    void setTransientShaper(bool enabled, float attackAmount, float sustainAmount) noexcept;
    void setTubeTape(bool enabled, int mode, float driveDb, float warmth, float wetMix, int oversample) noexcept;
    void setSpectrumExciter(bool enabled, float intensity, float cutoffHz, bool lossyOnly, bool isLossless) noexcept;
    void setSubHarmonicBass(bool enabled, float subAmount, float dynBassDb, float crossoverHz) noexcept;
    void setRoomReverb(bool enabled, float roomSize, float damping, float width, float preDelayMs, float wetMix) noexcept;
    void setStereoEcho(bool enabled, float delayMs, float feedback, float damp, float wetMix) noexcept;
    void setVoiceAndPan(float pan, bool voiceEnabled, float voiceAmount, int voiceMode) noexcept;
    void setDynamicEqGlobal(bool enabled, bool deltaListen) noexcept;
    void setDynamicEqBand(std::size_t idx, const DynamicEqNode::BandConfig& cfg) noexcept;
    bool compileLiveprog(const std::string& script, std::vector<LiveprogNode::SliderDecl>& outSliders, std::string& outError) noexcept;
    void setLiveprogEnabled(bool enabled) noexcept;
    void setLiveprogSlider(std::size_t idx, float value) noexcept;
    bool readTelemetry(float* out, std::size_t count) noexcept;
    bool readGraphTelemetry(float* out, std::size_t count) noexcept;

    // Process-wide broadcast helpers for the JNI layer, which owns the
    // engine handle but not the individual DSP instances. Each call
    // forwards to every live instance (playback and media paths). Control
    // thread only; process() itself takes no locks.
    static void broadcastClarityWet(float wet);
    static void broadcastClarityTrims(const float* trimsDb, std::size_t trimCount);
    static void broadcastClarityPreset(int preset);
    static void broadcastClarityAtmosBypass(bool bypass);
    // 18-stage C++20 mastering chain controls (all enhancement stages OFF by default).
    void setMasteringConfig(
        bool enabled,
        float replayGainDb,
        bool headroomPadEnabled,
        float subBassExciterAmount,
        bool multibandEnabled,
        float multibandAmount,
        bool stereoWidenerEnabled,
        float stereoWidth,
        bool tubeSaturationEnabled,
        float tubeDrive,
        bool roomReverbEnabled,
        float roomMix,
        bool truePeakLimiterEnabled) noexcept;
    static void broadcastMasteringConfig(
        bool enabled,
        float replayGainDb,
        bool headroomPadEnabled,
        float subBassExciterAmount,
        bool multibandEnabled,
        float multibandAmount,
        bool stereoWidenerEnabled,
        float stereoWidth,
        bool tubeSaturationEnabled,
        float tubeDrive,
        bool roomReverbEnabled,
        float roomMix,
        bool truePeakLimiterEnabled);

    spatial::SpatialDspCore& spatialCore() noexcept { return spatialCore_; }

    static void broadcastCrossfeed(bool enabled, float intensity);
    static void broadcastCrossfeedTopology(int topology);
    static void broadcastSpatial8d(
        int mode, float azimuthDeg, float speedHz, float intensity,
        float roomMix, int backend);
    static void broadcastSpatial8dHeadYaw(float yawDeg);
    static void broadcastSpatial8dEx(
        int mode, float azimuthDeg, float speedHz, float intensity,
        float roomMix, int backend,
        float elevationDeg, float distanceM, float vocalLock,
        bool bassAnchor, float bassCutoffHz, int roomPreset,
        float crossfeed, float bpm, bool bpmSync, float beatsPerOrbit,
        float arcDeg);
    static void broadcastSpatial8dHeadTracking(float yawDeg, float pitchDeg, float rollDeg);
    static bool broadcastLoadSpatialHrtfGrid(
        const float* azimuthsDeg, const float* elevationsDeg,
        const float* firL, const float* firR,
        std::size_t directionCount, std::size_t tapCount);
    static void broadcastClearSpatialHrtf();
    static void broadcastSpatial8dSourceSpatial(bool spatial);
    static bool broadcastReadSpatial8dState(float* out, std::size_t count);
    static void broadcastStereoWidth(float width);
    static void broadcastChannelBalance(float balanceDb);
    static void broadcastNightMode(bool enabled);
    static void broadcastPreampTrimDb(float trimDb);
    static void broadcastToneControls(float tiltDb, float subBassDb);
    static void broadcastEqualLoudness(bool enabled, float amount);
    static void broadcastTubeWarmth(float amount);
    static void broadcastChannelMode(int mode);
    static void broadcastPolarityInvert(bool invert);
    static void broadcastAbCompare(bool bypass, float compensationDb);
    static void broadcastTestToneMode(int mode);
    static void broadcastSmoothVolume(float targetGain, float rampMs);
    static void broadcastGraphSnapshot(const DspNodeSlot* slots, std::uint32_t count);
    static bool broadcastLoadConvolverIr(const float* irData, std::size_t frameCount, std::int32_t channels, bool autoGain);
    static void broadcastConvolverParams(bool enabled, float wetMix, float preGainDb);
    static bool broadcastLoadVdcText(const std::string& text);
    static void broadcastVdcParams(bool enabled, float wetMix);
    static void broadcastLinearPhaseGeq(bool enabled, const float* gainsDb, std::size_t count);
    static void broadcastIso226Loudness(bool enabled, float refPhon, float currentPhon, float amount);
    static void broadcastTruePeakLimiter(bool enabled, float ceilingDbfs, float releaseMs, bool softClip);
    static void broadcastDynamicAgc(bool enabled, float targetDbfs, float maxGainDb, float gateDbfs);
    static void broadcastMultibandGlobal(bool enabled, const float* splitFreqsHz);
    static void broadcastMultibandBand(std::size_t bandIdx, const MultibandCompNode::BandParams& params);
    static void broadcastFetComp(bool enabled, float driveDb, float ratio, float attackMs, float releaseMs, float wetMix);
    static void broadcastTransientShaper(bool enabled, float attackAmount, float sustainAmount);
    static void broadcastTubeTape(bool enabled, int mode, float driveDb, float warmth, float wetMix, int oversample);
    static void broadcastSpectrumExciter(bool enabled, float intensity, float cutoffHz, bool lossyOnly, bool isLossless);
    static void broadcastSubHarmonicBass(bool enabled, float subAmount, float dynBassDb, float crossoverHz);
    static void broadcastRoomReverb(bool enabled, float roomSize, float damping, float width, float preDelayMs, float wetMix);
    static void broadcastStereoEcho(bool enabled, float delayMs, float feedback, float damp, float wetMix);
    static void broadcastVoiceAndPan(float pan, bool voiceEnabled, float voiceAmount, int voiceMode);
    static void broadcastDynamicEqGlobal(bool enabled, bool deltaListen);
    static void broadcastDynamicEqBand(std::size_t idx, const DynamicEqNode::BandConfig& cfg);
    static bool broadcastCompileLiveprog(const std::string& script, std::vector<LiveprogNode::SliderDecl>& outSliders, std::string& outError);
    static void broadcastLiveprogEnabled(bool enabled);
    static void broadcastLiveprogSlider(std::size_t idx, float value);
    static bool broadcastReadTelemetry(float* out, std::size_t count);
    static bool broadcastReadGraphTelemetry(float* out, std::size_t count);
    /** type is one of Reverb's; amount 0..1, zero is off. */
    void setReverb(int type, float amount) noexcept { reverb_.setTarget(type, amount); }
    /** The sound module, which plays before the listener's own effects. */
    [[nodiscard]] SoundModule& soundModule() noexcept { return module_; }
    [[nodiscard]] const SoundModule& soundModule() const noexcept { return module_; }
    void process(
        float* interleaved,
        std::int32_t frameCount,
        std::int32_t channelCount = 2) noexcept;

    [[nodiscard]] bool isStudioMasterClarityEnabled() const noexcept {
        return targetEnabled_.load(std::memory_order_acquire);
    }

    [[nodiscard]] bool isBitPerfectEnabled() const noexcept {
        return bitPerfectEnabled_.load(std::memory_order_acquire);
    }

private:
    struct Biquad final {
        double b0{1.0};
        double b1{0.0};
        double b2{0.0};
        double a1{0.0};
        double a2{0.0};
        std::array<double, 2> z1{};
        std::array<double, 2> z2{};

        static Biquad highPass(double sampleRate, double frequency, double q) noexcept;
        static Biquad lowPass(double sampleRate, double frequency, double q) noexcept;
        static Biquad bandPass(double sampleRate, double frequency, double q) noexcept;
        static Biquad peaking(
            double sampleRate,
            double frequency,
            double q,
            double gainDb) noexcept;
        static Biquad lowShelf(
            double sampleRate,
            double frequency,
            double slope,
            double gainDb) noexcept;
        static Biquad highShelf(
            double sampleRate,
            double frequency,
            double slope,
            double gainDb) noexcept;
        void setPeaking(
            double sampleRate,
            double frequency,
            double q,
            double gainDb) noexcept;
        void setLowShelf(
            double sampleRate,
            double frequency,
            double slope,
            double gainDb) noexcept;
        void setHighShelf(
            double sampleRate,
            double frequency,
            double slope,
            double gainDb) noexcept;

        [[nodiscard]] inline float tick(float input, std::size_t channel) noexcept {
            const double value = static_cast<double>(input);
            const double output = b0 * value + z1[channel];
            z1[channel] = b1 * value - a1 * output + z2[channel];
            z2[channel] = b2 * value - a2 * output;
            return static_cast<float>(output);
        }

        // Once per block, not per sample: five branches per tick cost more
        // than the whole filter. Output is already sanitized per sample.
        inline void settle() noexcept {
            for (std::size_t channel = 0; channel < z1.size(); ++channel) {
                if (!std::isfinite(z1[channel]) || !std::isfinite(z2[channel])) {
                    z1[channel] = 0.0;
                    z2[channel] = 0.0;
                }
                if (std::abs(z1[channel]) < 1.0e-20) z1[channel] = 0.0;
                if (std::abs(z2[channel]) < 1.0e-20) z2[channel] = 0.0;
            }
        }

        [[nodiscard]] double magnitude(double sampleRate, double frequency) const noexcept;

        inline void clear() noexcept {
            z1.fill(0.0);
            z2.fill(0.0);
        }
    };

    struct Crossfeed final {
        double a0Low{0.0};
        double b1Low{0.0};
        double a0High{1.0};
        double a1High{0.0};
        double b1High{0.0};
        double gain{1.0};
        std::array<double, 2> low{};
        std::array<double, 2> high{};
        std::array<double, 2> previousInput{};

        void configure(double sampleRate, double cutoffHz, double levelDb) noexcept;

        inline void process(float& left, float& right) noexcept {
            const double inputLeft = left;
            const double inputRight = right;
            low[0] = a0Low * inputLeft + b1Low * low[0];
            low[1] = a0Low * inputRight + b1Low * low[1];
            high[0] = a0High * inputLeft + a1High * previousInput[0] + b1High * high[0];
            high[1] = a0High * inputRight + a1High * previousInput[1] + b1High * high[1];
            previousInput[0] = inputLeft;
            previousInput[1] = inputRight;
            left = static_cast<float>((high[0] + low[1]) * gain);
            right = static_cast<float>((high[1] + low[0]) * gain);
        }

        inline void settle() noexcept {
            for (std::size_t ch = 0; ch < low.size(); ++ch) {
                if (!std::isfinite(low[ch])) low[ch] = 0.0;
                if (!std::isfinite(high[ch])) high[ch] = 0.0;
                if (!std::isfinite(previousInput[ch])) previousInput[ch] = 0.0;
                if (std::abs(low[ch]) < 1.0e-20) low[ch] = 0.0;
                if (std::abs(high[ch]) < 1.0e-20) high[ch] = 0.0;
            }
        }

        inline void clear() noexcept {
            low.fill(0.0);
            high.fill(0.0);
            previousInput.fill(0.0);
        }
    };

    double sampleRate_{48000.0};
    float currentWet_{0.0F};
    float rampPerFrame_{1.0F / 2400.0F};
    std::atomic<bool> targetEnabled_{false};
    std::atomic<bool> bitPerfectEnabled_{false};
    std::atomic<bool> peakProtectionEnabled_{false};
    std::atomic<bool> targetEqualizerEnabled_{false};
    std::atomic<std::uint32_t> targetEqualizerRevision_{0};
    std::array<std::atomic<float>, kEqualizerBandCount> targetEqGainsDb_{};
    std::array<float, kEqualizerBandCount> currentEqGainsDb_{};
    std::array<Biquad, kEqualizerBandCount> equalizerBands_{};
    std::int32_t equalizerUpdateCountdown_{0};
    std::int32_t equalizerHeadroomCountdown_{0};
    std::uint32_t appliedEqualizerRevision_{0};
    std::uint16_t activeEqualizerBands_{0};
    float currentPreampDb_{0.0F};
    float currentPreampGain_{1.0F};
    float equalizerMaximumBoostDb_{0.0F};
    double limiterGain_{1.0};
    float equalizerGainSmoothing_{0.1F};
    double limiterRelease_{0.001};
    // One-pole DC blocker (10 Hz). Removes stream DC offset so peaks keep the
    // full symmetric headroom; transparent for DC-free program material.
    float dcBlockerR_{0.999F};
    std::array<double, 2> dcXPrev_{};
    std::array<double, 2> dcYPrev_{};
    DspGraph graph_{};
    SmoothVolumeController smoothVolume_{};
    ConvolverNode convolver_{};
    VdcNode vdc_{};
    LinearPhaseGeqNode linearPhaseGeq_{};
    Iso226LoudnessNode iso226_{};
    TruePeakLimiterNode truePeakLimiter_{};
    DynamicAgcNode dynamicAgc_{};
    MultibandCompNode multibandComp_{};
    FetCompNode fetComp_{};
    TransientShaperNode transientShaper_{};
    TubeTapeNode tubeTape_{};
    SpectrumExciterNode spectrumExciter_{};
    SubHarmonicBassNode subBass_{};
    RoomReverbNode roomReverb_{};
    StereoEchoNode stereoEcho_{};
    VoiceAndPanNode voiceAndPan_{};
    DynamicEqNode dynamicEq_{};
    LiveprogNode liveprog_{};
    std::int32_t microFadeFrameCount_{96};
    std::int32_t microFadePosition_{0};
    bool clarityChainActive_{false};
    // Clarity parameterization (see the setters above). Targets are atomic;
    // currents ease toward them with the existing ramps (wet follows the
    // 50 ms enable crossfade step, trims follow the equalizer gain easing
    // at the coefficient-refresh cadence). Neutral defaults keep the
    // shipping curve bit-identical: the mix factor stays exactly 1.0 and
    // no coefficient is ever rebuilt while trims are zero.
    std::atomic<float> targetClarityWet_{1.0F};
    float currentClarityWet_{1.0F};
    std::array<std::atomic<float>, kClarityTrimCount> targetClarityTrimsDb_{};
    std::array<float, kClarityTrimCount> currentClarityTrimsDb_{};
    std::array<float, kClarityTrimCount> appliedClarityTrimsDb_{};
    std::array<float, kClarityTrimCount> clarityTrimLinear_{
        1.0F, 1.0F, 1.0F, 1.0F, 1.0F, 1.0F, 1.0F, 1.0F};
    // Effective exciter level. Mirrors kAirExciterAmount in DspProcessor.cpp
    // while the exciter trim is neutral, so the default path is exact.
    float clarityExciterAmount_{0.18F};
    std::atomic<bool> atmosBypassEnabled_{false};
    Biquad subBassHighPass_{};
    Biquad bassFoundation_{};
    Biquad lowMidSeparation_{};
    Biquad boxinessControl_{};
    Biquad presenceDetail_{};
    Biquad airDetail_{};
    Biquad monoBassFilter_{};
    Biquad airExciterFilter_{};
    Crossfeed crossfeed_{};
    std::atomic<bool> targetCrossfeedEnabled_{false};
    std::atomic<float> targetCrossfeedIntensity_{0.5F};
    std::atomic<int> targetCrossfeedTopology_{0};
    float currentCrossfeedWet_{0.0F};
    float appliedCrossfeedIntensity_{0.5F};
    int appliedCrossfeedTopology_{0};
    bool crossfeedChainActive_{false};
    std::array<float, 256> cfDelayL_{};
    std::array<float, 256> cfDelayR_{};
    std::size_t cfDelayWrite_{0};

    Spatial8DNode spatial8d_{};
    std::atomic<int> targetSpatialMode_{0};
    std::atomic<float> targetSpatialAzimuthDeg_{0.0F};
    std::atomic<float> targetSpatialSpeedHz_{0.15F};
    std::atomic<float> targetSpatialIntensity_{0.80F};
    std::atomic<float> targetSpatialRoomMix_{0.35F};
    std::atomic<int> targetSpatialBackend_{0};
    std::atomic<float> targetSpatialHeadYawDeg_{0.0F};
    std::atomic<bool> targetSpatialSourceSpatial_{false};
    // Phase 1-4 extended targets (product defaults; the legacy setter
    // delegates with neutral values so old callers keep the old sound).
    std::atomic<float> targetSpatialElevationDeg_{0.0F};
    std::atomic<float> targetSpatialDistanceM_{1.5F};
    std::atomic<float> targetSpatialVocalLock_{0.30F};
    std::atomic<bool> targetSpatialBassAnchor_{true};
    std::atomic<float> targetSpatialBassCutoffHz_{120.0F};
    std::atomic<int> targetSpatialRoomPreset_{0};
    std::atomic<float> targetSpatialCrossfeed_{0.0F};
    std::atomic<float> targetSpatialBpm_{0.0F};
    std::atomic<bool> targetSpatialBpmSync_{false};
    std::atomic<float> targetSpatialBeatsPerOrbit_{4.0F};
    std::atomic<float> targetSpatialArcDeg_{90.0F};
    std::atomic<float> targetSpatialHeadPitchDeg_{0.0F};
    std::atomic<float> targetSpatialHeadRollDeg_{0.0F};
    bool spatialChainActive_{false};
    std::atomic<float> spatialLastCpuUs_{0.0F};
    std::atomic<std::int32_t> spatialLastFrames_{0};

    std::atomic<float> targetStereoWidth_{1.0F};
    float currentStereoWidth_{1.0F};

    std::atomic<float> targetBalanceDb_{0.0F};
    float currentBalanceDb_{0.0F};
    float balanceGainL_{1.0F};
    float balanceGainR_{1.0F};

    std::atomic<bool> targetNightMode_{false};
    float currentNightWet_{0.0F};
    float nightEnvelope_{0.0F};
    float nightAttack_{0.01F};
    float nightRelease_{0.0005F};
    bool nightChainActive_{false};

    std::atomic<float> targetPreampTrimDb_{0.0F};
    float currentPreampTrimDb_{0.0F};
    float preampTrimGain_{1.0F};

    std::atomic<float> targetTiltDb_{0.0F};
    std::atomic<float> targetSubBassDb_{0.0F};
    float currentTiltDb_{0.0F};
    float currentSubBassDb_{0.0F};
    float appliedTiltDb_{0.0F};
    float appliedSubBassDb_{0.0F};
    Biquad toneSubShelf_{};
    Biquad toneTiltLow_{};
    Biquad toneTiltHigh_{};

    std::atomic<bool> targetEqualLoudnessEnabled_{false};
    std::atomic<float> targetEqualLoudnessAmount_{0.5F};
    float currentIsoWet_{0.0F};
    float appliedIsoAmount_{0.5F};
    Biquad isoLowShelf_{};
    Biquad isoHighShelf_{};

    std::atomic<float> targetTubeWarmth_{0.0F};
    float currentTubeWarmth_{0.0F};
    std::array<float, 2> tubeDc_{};

    std::atomic<int> targetChannelMode_{0};
    std::atomic<bool> targetPolarityInvert_{false};
    std::atomic<int> testToneMode_{0};
    double testTonePhase_{0.0};
    double testSweepPosSec_{0.0};

    void renderTestTone(
        float* samples,
        std::int32_t frameCount,
        std::int32_t channelCount,
        int mode) noexcept;

    std::atomic<bool> abCompareBypass_{false};
    std::atomic<float> abCompareCompDb_{0.0F};
    float currentAbDryWet_{0.0F};
    float currentAbCompGain_{1.0F};

    std::array<float, 3> prevOutL_{};
    std::array<float, 3> prevOutR_{};

    std::atomic<std::int32_t> telemetryActiveCounter_{0};
    std::atomic<std::uint64_t> telemetryEpoch_{0};
    std::atomic<float> telemetryRmsL_{0.0F};
    std::atomic<float> telemetryRmsR_{0.0F};
    std::atomic<float> telemetryPeakL_{0.0F};
    std::atomic<float> telemetryPeakR_{0.0F};
    std::atomic<float> telemetryReductionDb_{0.0F};
    std::atomic<float> telemetryCrestDb_{0.0F};
    std::array<std::atomic<float>, kSpectrumBandCount> telemetryBands_{};
    std::array<Biquad, kSpectrumBandCount> analyzerFilters_{};
    std::array<float, kSpectrumBandCount> analyzerEnv_{};

    void reconfigureCrossfeed(int topology, float intensity) noexcept;

    // Loads the per-block spatial parameter block. `wetTarget` is gated by
    // the caller (mode, spatial-source veto, A/B bypass already applied).
    [[nodiscard]] Spatial8DParams loadSpatialParams(float wetTarget) const noexcept;

    void updateTelemetry(const float* samples, std::int32_t frameCount, std::int32_t channelCount, float reductionDb) noexcept;

    // AutoEQ / manual parametric EQ. Runs first in the chain and, unlike
    // the rest of the DSP, also while Bit-Perfect is on: the user asked for
    // the correction, so it is applied and the verdict reports "Direct + EQ".
    ParametricEq parametricEq_{};
    spatial::SpatialDspCore spatialCore_{};
    Reverb reverb_{};
    SoundModule module_;

    // Rebuilds one trimmed stage from its design spec plus the smoothed
    // trim value. Peaking/shelf stages keep filter state (coefficients
    // only, like the equalizer path); high-pass stages update their linear
    // post gain. Control-rate only, called from the coefficient tick.
    void applyClarityTrim(std::size_t stage, float trimDb) noexcept;

    // 18-stage mastering chain atomic parameters & pre-allocated state.
    // Stereo width intentionally reuses the clarity widener's
    // targetStereoWidth_/currentStereoWidth_ above (same atomics), so the
    // mastering widener toggle only gates Truth via setMasteringConfig's
    // atomic store; it is not applied a second time in process().
    std::atomic<bool> masteringEnabled_{false};
    std::atomic<float> targetReplayGainDb_{0.0F};
    std::atomic<bool> headroomPadEnabled_{false};
    std::atomic<float> targetSubBassExciter_{0.0F};
    std::atomic<bool> multibandEnabled_{false};
    std::atomic<float> targetMultibandAmount_{0.25F};
    std::atomic<bool> stereoWidenerEnabled_{false};
    std::atomic<bool> tubeSaturationEnabled_{false};
    std::atomic<float> targetTubeDrive_{0.20F};
    std::atomic<bool> roomReverbEnabled_{false};
    std::atomic<float> targetRoomMix_{0.12F};
    std::atomic<bool> truePeakLimiterEnabled_{false};

    float currentReplayGainLinear_{1.0F};
    float currentHeadroomLinear_{1.0F};
    float currentSubBassExciter_{0.0F};
    float currentTubeDrive_{0.0F};
    float currentRoomMix_{0.0F};

    // Stage 10/11/12/15 pre-allocated filters & delay lines
    Biquad subBassLpL_{};
    Biquad subBassLpR_{};
    Biquad mbLowLpL_{};
    Biquad mbLowLpR_{};
    Biquad mbHighHpL_{};
    Biquad mbHighHpR_{};
    Biquad widenerHp_{};
    std::array<float, 3> mbEnv_{};
    std::array<float, 2> prevTpSampleL_{};
    std::array<float, 2> prevTpSampleR_{};
    double truePeakGain_{1.0};
    static constexpr std::size_t kRoomDelayLen = 4096;
    std::array<float, kRoomDelayLen> roomDelayL_{};
    std::array<float, kRoomDelayLen> roomDelayR_{};
    std::size_t roomWriteIdx_{0};
};

spatial::SpatialParamBlock& sharedSpatialParams() noexcept;
spatial::SpatialTelemetry& sharedSpatialTelemetry() noexcept;
bool loadSharedSofaBytes(const uint8_t* data, int32_t sizeBytes) noexcept;
void unloadSharedSofa() noexcept;

}  // namespace lastwave::audio
