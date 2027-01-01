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

#include "DspProcessor.h"

#include <algorithm>
#include <chrono>
#include <cmath>
#include <mutex>
#include <vector>

namespace lastwave::audio {
namespace {

constexpr double kPi = 3.1415926535897932384626433832795;
constexpr std::array<double, DspProcessor::kEqualizerBandCount> kEqFrequenciesHz{
    25.0, 40.0, 63.0, 100.0, 160.0,
    250.0, 400.0, 630.0, 1000.0, 1600.0,
    2500.0, 4000.0, 6300.0, 10000.0, 16000.0,
};
// Updating 15 biquads every 32 samples was needlessly expensive while a
// preset was smoothing. 128 samples is still below perceptual control
// latency, while headroom analysis can run much less frequently because the
// sample limiter covers the short transition between analyses.
constexpr std::int32_t kEqCoefficientIntervalFrames = 128;
constexpr std::int32_t kEqHeadroomIntervalFrames = 1024;
// Optimal Q = sqrt(2) eliminates resonant ripple between 2/3-octave ISO bands for studio-grade smoothness.
constexpr double kEqQ = 1.4142135623730951;
// -0.5 dBFS ceiling protects against true-peak clipping while maintaining high dynamic impact.
constexpr float kOutputCeiling = 0.944060876F;
// -1.5 dBFS soft-knee threshold: perfectly linear below this.
constexpr float kSoftKneeThreshold = 0.841395141F;
constexpr float kEqualizerPreLimiterBoostDb = 1.0F;
constexpr float kClarityMakeupGain = 1.00F;
constexpr float kClarityStereoWidth = 1.10F;
constexpr float kAirExciterAmount = 0.06F;
// Studio Master Clarity design gains (dB). Balanced voicing: tighter bass,
// gentle low-mid cleanup without hollowing vocals, crisp presence, silky air.
constexpr double kClarityBassGainDb = 0.8;
constexpr double kClarityLowMidGainDb = -1.2;
constexpr double kClarityBoxinessGainDb = -0.6;
constexpr double kClarityPresenceGainDb = 1.4;
constexpr double kClarityAirGainDb = 1.8;
constexpr float kClarityTrimMinDb = -12.0F;
constexpr float kClarityTrimMaxDb = 12.0F;
// Native preset trim vectors in header-documented stage order 0..7.
// Mirrored as data in ClarityPresets.kt; REFERENCE is all zeros.
constexpr std::array<float, DspProcessor::kClarityTrimCount> kClarityPresetReferenceTrims{
    0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F};
// SPEAKER: reduced sub-bass lift for small drivers, slightly gentler air.
constexpr std::array<float, DspProcessor::kClarityTrimCount> kClarityPresetSpeakerTrims{
    0.0F, -1.5F, 0.0F, 0.0F, 0.0F, -0.5F, 0.0F, 0.0F};
// HEADPHONE: close-coupled drivers exaggerate bass and presence.
constexpr std::array<float, DspProcessor::kClarityTrimCount> kClarityPresetHeadphoneTrims{
    0.0F, -0.5F, 0.0F, 0.0F, -1.0F, 0.0F, 0.0F, 0.0F};
// DAC: revealing downstream chain, gentler top octave.
constexpr std::array<float, DspProcessor::kClarityTrimCount> kClarityPresetDacTrims{
    0.0F, 0.0F, 0.0F, 0.0F, 0.0F, -1.5F, 0.0F, -1.0F};
// BLUETOOTH BUDS (OnePlus Nord Buds / OPPO Enco): tightens consumer bass boom,
// lifts vocal clarity, tames top-octave sibilance and exciter fizz.
constexpr std::array<float, DspProcessor::kClarityTrimCount> kClarityPresetBluetoothTrims{
    0.0F, -1.6F, -0.5F, 0.0F, 0.4F, -0.6F, 0.0F, -2.5F};
constexpr std::array<double, DspProcessor::kSpectrumBandCount> kSpectrumBandFreqsHz{
    31.5, 50.0, 80.0, 125.0, 200.0, 315.0, 500.0, 800.0,
    1250.0, 2000.0, 3150.0, 5000.0, 8000.0, 12500.0, 16000.0, 20000.0};

double safeFrequency(double sampleRate, double frequency) noexcept {
    return std::clamp(frequency, 1.0, sampleRate * 0.45);
}

float sanitizedClarityTrim(float trimDb) noexcept {
    if (!std::isfinite(trimDb)) return 0.0F;
    return std::clamp(trimDb, kClarityTrimMinDb, kClarityTrimMaxDb);
}

float clarityTrimLinearGain(float trimDb) noexcept {
    // Exact unity for the neutral default, so untouched stages stay
    // bit-identical without needing a bypass branch in the audio loop.
    if (trimDb == 0.0F) return 1.0F;
    return std::pow(10.0F, trimDb / 20.0F);
}

// Live-instance registry backing the JNI broadcast helpers. Control thread
// only (construction, destruction, JNI setters); the audio thread never
// touches it.
std::mutex& clarityRegistryMutex() {
    static std::mutex mutex;
    return mutex;
}

std::vector<DspProcessor*>& clarityRegistry() {
    static std::vector<DspProcessor*> instances;
    return instances;
}

template <typename Fn>
void forEachDsp(Fn&& fn) {
    std::lock_guard<std::mutex> registryLock(clarityRegistryMutex());
    for (auto* instance : clarityRegistry()) {
        if (instance != nullptr) fn(instance);
    }
}

}  // namespace

DspProcessor::DspProcessor() noexcept {
    for (auto& gain : targetEqGainsDb_) gain.store(0.0F, std::memory_order_relaxed);
    for (auto& trim : targetClarityTrimsDb_) trim.store(0.0F, std::memory_order_relaxed);
    for (auto& band : telemetryBands_) band.store(0.0F, std::memory_order_relaxed);
    std::lock_guard<std::mutex> registryLock(clarityRegistryMutex());
    clarityRegistry().push_back(this);
}

DspProcessor::~DspProcessor() {
    std::lock_guard<std::mutex> registryLock(clarityRegistryMutex());
    auto& instances = clarityRegistry();
    instances.erase(
        std::remove(instances.begin(), instances.end(), this),
        instances.end());
}

void DspProcessor::configure(double sampleRate) noexcept {
    sampleRate_ = std::max(sampleRate, 8000.0);
    // Snap clarity parameterization set before the stream opened. Neutral
    // trims add exactly 0.0 to the design gains below, so the default
    // coefficients are unchanged from the previous fixed chain.
    currentClarityWet_ = std::clamp(
        targetClarityWet_.load(std::memory_order_acquire), 0.0F, 1.0F);
    for (std::size_t stage = 0; stage < kClarityTrimCount; ++stage) {
        const float trim = sanitizedClarityTrim(
            targetClarityTrimsDb_[stage].load(std::memory_order_acquire));
        currentClarityTrimsDb_[stage] = trim;
        appliedClarityTrimsDb_[stage] = trim;
        clarityTrimLinear_[stage] = clarityTrimLinearGain(trim);
    }
    clarityExciterAmount_ = kAirExciterAmount * clarityTrimLinear_[7];
    // Studio Master Clarity Acoustic Contouring:
    // 1. Subsonic highpass: tight 24 Hz cutoff removes rumble and saves amp headroom
    subBassHighPass_ = Biquad::highPass(sampleRate_, 24.0, 0.7071067811865476);
    // 2. Bass foundation: punchy 72 Hz body with controlled bandwidth
    bassFoundation_ = Biquad::peaking(
        sampleRate_, 72.0, 0.80,
        kClarityBassGainDb + static_cast<double>(currentClarityTrimsDb_[1]));
    // 3. Low-mid anti-mud: surgical 280 Hz dip removes boxiness and unmasks vocals
    lowMidSeparation_ = Biquad::peaking(
        sampleRate_, 280.0, 0.90,
        kClarityLowMidGainDb + static_cast<double>(currentClarityTrimsDb_[2]));
    // 4. Boxiness & resonance control: smooth 750 Hz control
    boxinessControl_ = Biquad::peaking(
        sampleRate_, 750.0, 0.85,
        kClarityBoxinessGainDb + static_cast<double>(currentClarityTrimsDb_[3]));
    // 5. Vocal presence & instrument detail: articulate 3400 Hz lift
    presenceDetail_ = Biquad::peaking(
        sampleRate_, 3400.0, 0.85,
        kClarityPresenceGainDb + static_cast<double>(currentClarityTrimsDb_[4]));
    // 6. Silky air shelf: pristine 10.5 kHz high-frequency extension
    airDetail_ = Biquad::highShelf(
        sampleRate_, 10500.0, 0.85,
        kClarityAirGainDb + static_cast<double>(currentClarityTrimsDb_[5]));
    // 7. Mono-Bass filter: 130 Hz highpass for Side channel (locks low-end to center, zero blur)
    monoBassFilter_ = Biquad::highPass(sampleRate_, 130.0, 0.7071067811865476);
    // 8. Harmonic air exciter: 6000 Hz highpass to isolate highs for tape-style harmonic sheen
    airExciterFilter_ = Biquad::highPass(sampleRate_, 6000.0, 0.7071067811865476);
    // Mastering chain crossovers & widener filters
    subBassLpL_ = Biquad::lowPass(sampleRate_, 110.0, 0.7071067811865476);
    subBassLpR_ = Biquad::lowPass(sampleRate_, 110.0, 0.7071067811865476);
    mbLowLpL_ = Biquad::lowPass(sampleRate_, 200.0, 0.7071067811865476);
    mbLowLpR_ = Biquad::lowPass(sampleRate_, 200.0, 0.7071067811865476);
    mbHighHpL_ = Biquad::highPass(sampleRate_, 3500.0, 0.7071067811865476);
    mbHighHpR_ = Biquad::highPass(sampleRate_, 3500.0, 0.7071067811865476);
    widenerHp_ = Biquad::highPass(sampleRate_, 250.0, 0.7071067811865476);
    appliedCrossfeedIntensity_ = std::clamp(
        targetCrossfeedIntensity_.load(std::memory_order_acquire), 0.0F, 1.0F);
    appliedCrossfeedTopology_ = targetCrossfeedTopology_.load(std::memory_order_acquire);
    reconfigureCrossfeed(appliedCrossfeedTopology_, appliedCrossfeedIntensity_);
    appliedTiltDb_ = std::clamp(targetTiltDb_.load(std::memory_order_acquire), -4.0F, 4.0F);
    appliedSubBassDb_ = std::clamp(targetSubBassDb_.load(std::memory_order_acquire), -6.0F, 6.0F);
    currentTiltDb_ = appliedTiltDb_;
    currentSubBassDb_ = appliedSubBassDb_;
    toneSubShelf_ = Biquad::lowShelf(sampleRate_, 55.0, 0.707, static_cast<double>(appliedSubBassDb_));
    toneTiltLow_ = Biquad::lowShelf(sampleRate_, 350.0, 0.65, -0.5 * static_cast<double>(appliedTiltDb_));
    toneTiltHigh_ = Biquad::highShelf(sampleRate_, 1400.0, 0.65, 0.5 * static_cast<double>(appliedTiltDb_));
    appliedIsoAmount_ = std::clamp(targetEqualLoudnessAmount_.load(std::memory_order_acquire), 0.0F, 1.0F);
    currentIsoWet_ = targetEqualLoudnessEnabled_.load(std::memory_order_acquire) ? 1.0F : 0.0F;
    isoLowShelf_ = Biquad::lowShelf(sampleRate_, 85.0, 0.7, 6.5 * static_cast<double>(appliedIsoAmount_));
    isoHighShelf_ = Biquad::highShelf(sampleRate_, 11500.0, 0.7, 3.0 * static_cast<double>(appliedIsoAmount_));
    currentPreampTrimDb_ = std::clamp(targetPreampTrimDb_.load(std::memory_order_acquire), -12.0F, 6.0F);
    preampTrimGain_ = std::pow(10.0F, currentPreampTrimDb_ / 20.0F);
    currentTubeWarmth_ = std::clamp(targetTubeWarmth_.load(std::memory_order_acquire), 0.0F, 1.0F);
    for (std::size_t i = 0; i < kSpectrumBandCount; ++i) {
        analyzerFilters_[i] = Biquad::bandPass(sampleRate_, safeFrequency(sampleRate_, kSpectrumBandFreqsHz[i]), 1.8);
    }
    rampPerFrame_ = static_cast<float>(1.0 / (sampleRate_ * 0.050));
    nightAttack_ = static_cast<float>(1.0 - std::exp(-1.0 / (sampleRate_ * 0.015)));
    nightRelease_ = static_cast<float>(1.0 - std::exp(-1.0 / (sampleRate_ * 0.350)));
    equalizerGainSmoothing_ = static_cast<float>(1.0 - std::exp(
        -static_cast<double>(kEqCoefficientIntervalFrames) / (sampleRate_ * 0.010)));
    limiterRelease_ = 1.0 - std::exp(-1.0 / (sampleRate_ * 0.150));
    dcBlockerR_ = static_cast<float>(
        std::exp(-2.0 * kPi * 10.0 / sampleRate_));
    microFadeFrameCount_ = std::max(
        1,
        static_cast<std::int32_t>(std::llround(sampleRate_ * 0.002)));
    currentWet_ = targetEnabled_.load(std::memory_order_acquire) ? 1.0F : 0.0F;
    const bool equalizerEnabled = targetEqualizerEnabled_.load(std::memory_order_acquire);
    activeEqualizerBands_ = 0;
    for (std::size_t band = 0; band < kEqualizerBandCount; ++band) {
        const bool bandFitsOutputRate = kEqFrequenciesHz[band] < sampleRate_ * 0.45;
        currentEqGainsDb_[band] = equalizerEnabled && bandFitsOutputRate
            ? targetEqGainsDb_[band].load(std::memory_order_acquire)
            : 0.0F;
        if (std::abs(currentEqGainsDb_[band]) >= 0.0005F) {
            equalizerBands_[band] = Biquad::peaking(
                sampleRate_, kEqFrequenciesHz[band], kEqQ, currentEqGainsDb_[band]);
            activeEqualizerBands_ |= static_cast<std::uint16_t>(1U << band);
        } else {
            equalizerBands_[band] = Biquad{};
        }
    }
    equalizerMaximumBoostDb_ = 0.0F;
    if (activeEqualizerBands_ != 0U) {
        for (std::size_t point = 0; point < kEqualizerBandCount * 2U - 1U; ++point) {
            const double frequency = point % 2U == 0U
                ? kEqFrequenciesHz[point / 2U]
                : std::sqrt(kEqFrequenciesHz[point / 2U] * kEqFrequenciesHz[point / 2U + 1U]);
            double magnitude = 1.0;
            for (const auto& band : equalizerBands_) {
                magnitude *= band.magnitude(sampleRate_, frequency);
            }
            equalizerMaximumBoostDb_ = std::max(
                equalizerMaximumBoostDb_,
                static_cast<float>(20.0 * std::log10(std::max(magnitude, 1.0e-12))));
        }
    }
    // Only explicit EQ boost reserves static headroom. Clarity and peak
    // protection use the linked limiter instead; permanently subtracting
    // 2-3 dB here was the main reason bypass sounded better.
    currentPreampDb_ = activeEqualizerBands_ != 0U
        ? -std::max(0.0F, equalizerMaximumBoostDb_ - kEqualizerPreLimiterBoostDb)
        : 0.0F;
    currentPreampGain_ = std::pow(10.0F, currentPreampDb_ / 20.0F);
    equalizerUpdateCountdown_ = 0;
    equalizerHeadroomCountdown_ = 0;
    appliedEqualizerRevision_ = targetEqualizerRevision_.load(std::memory_order_acquire);
    limiterGain_ = 1.0;
    clarityChainActive_ = currentWet_ > 0.0F;
    currentCrossfeedWet_ = targetCrossfeedEnabled_.load(std::memory_order_acquire) ? 1.0F : 0.0F;
    crossfeedChainActive_ = currentCrossfeedWet_ > 0.0F;
    spatialChainActive_ = spatial8d_.isActive();
    currentStereoWidth_ = std::clamp(targetStereoWidth_.load(std::memory_order_acquire), 0.50F, 1.50F);
    currentBalanceDb_ = std::clamp(targetBalanceDb_.load(std::memory_order_acquire), -6.0F, 6.0F);
    balanceGainL_ = currentBalanceDb_ > 0.001F ? std::pow(10.0F, -currentBalanceDb_ / 20.0F) : 1.0F;
    balanceGainR_ = currentBalanceDb_ < -0.001F ? std::pow(10.0F, currentBalanceDb_ / 20.0F) : 1.0F;
    currentNightWet_ = targetNightMode_.load(std::memory_order_acquire) ? 1.0F : 0.0F;
    nightChainActive_ = currentNightWet_ > 0.0F;
    currentAbDryWet_ = abCompareBypass_.load(std::memory_order_acquire) ? 1.0F : 0.0F;
    currentAbCompGain_ = std::pow(10.0F, std::clamp(abCompareCompDb_.load(std::memory_order_acquire), -12.0F, 12.0F) / 20.0F);
    parametricEq_.configure(sampleRate_, 2);
    spatialCore_.configure(sampleRate_);
    graph_.configure(sampleRate_);
    smoothVolume_.configure(sampleRate_);
    convolver_.configure(sampleRate_);
    vdc_.configure(sampleRate_);
    linearPhaseGeq_.configure(sampleRate_);
    iso226_.configure(sampleRate_);
    truePeakLimiter_.configure(sampleRate_);
    dynamicAgc_.configure(sampleRate_);
    multibandComp_.configure(sampleRate_);
    fetComp_.configure(sampleRate_);
    transientShaper_.configure(sampleRate_);
    tubeTape_.configure(sampleRate_);
    spectrumExciter_.configure(sampleRate_);
    subBass_.configure(sampleRate_);
    roomReverb_.configure(sampleRate_);
    stereoEcho_.configure(sampleRate_);
    voiceAndPan_.configure(sampleRate_);
    dynamicEq_.configure(sampleRate_);
    liveprog_.configure(sampleRate_);
    spatial8d_.configure(sampleRate_);
    reverb_.configure(sampleRate_);
    module_.configure(sampleRate_);
    reset();
}

void DspProcessor::reset() noexcept {
    subBassHighPass_.clear();
    bassFoundation_.clear();
    lowMidSeparation_.clear();
    boxinessControl_.clear();
    presenceDetail_.clear();
    airDetail_.clear();
    monoBassFilter_.clear();
    airExciterFilter_.clear();
    subBassLpL_.clear();
    subBassLpR_.clear();
    mbLowLpL_.clear();
    mbLowLpR_.clear();
    mbHighHpL_.clear();
    mbHighHpR_.clear();
    widenerHp_.clear();
    mbEnv_.fill(0.0F);
    prevTpSampleL_.fill(0.0F);
    prevTpSampleR_.fill(0.0F);
    truePeakGain_ = 1.0;
    roomDelayL_.fill(0.0F);
    roomDelayR_.fill(0.0F);
    roomWriteIdx_ = 0;
    crossfeed_.clear();
    cfDelayL_.fill(0.0F);
    cfDelayR_.fill(0.0F);
    cfDelayWrite_ = 0;
    toneSubShelf_.clear();
    toneTiltLow_.clear();
    toneTiltHigh_.clear();
    isoLowShelf_.clear();
    isoHighShelf_.clear();
    tubeDc_.fill(0.0F);
    for (auto& band : equalizerBands_) band.clear();
    for (auto& filter : analyzerFilters_) filter.clear();
    analyzerEnv_.fill(0.0F);
    parametricEq_.reset();
    spatialCore_.reset();
    graph_.reset();
    convolver_.reset();
    vdc_.reset();
    linearPhaseGeq_.reset();
    iso226_.reset();
    truePeakLimiter_.reset();
    dynamicAgc_.reset();
    multibandComp_.reset();
    fetComp_.reset();
    transientShaper_.reset();
    tubeTape_.reset();
    spectrumExciter_.reset();
    subBass_.reset();
    roomReverb_.reset();
    stereoEcho_.reset();
    voiceAndPan_.reset();
    dynamicEq_.reset();
    liveprog_.reset();
    spatial8d_.reset();
    reverb_.clear();
    module_.clear();
    limiterGain_ = 1.0;
    nightEnvelope_ = 0.0F;
    prevOutL_.fill(0.0F);
    prevOutR_.fill(0.0F);
    microFadePosition_ = 0;
    dcXPrev_.fill(0.0);
    dcYPrev_.fill(0.0);
    telemetryRmsL_.store(0.0F, std::memory_order_relaxed);
    telemetryRmsR_.store(0.0F, std::memory_order_relaxed);
    telemetryPeakL_.store(0.0F, std::memory_order_relaxed);
    telemetryPeakR_.store(0.0F, std::memory_order_relaxed);
    telemetryReductionDb_.store(0.0F, std::memory_order_relaxed);
    telemetryCrestDb_.store(0.0F, std::memory_order_relaxed);
    for (auto& band : telemetryBands_) band.store(0.0F, std::memory_order_relaxed);
}

void DspProcessor::setStudioMasterClarity(bool enabled) noexcept {
    targetEnabled_.store(enabled, std::memory_order_release);
}

void DspProcessor::setBitPerfect(bool enabled) noexcept {
    bitPerfectEnabled_.store(enabled, std::memory_order_release);
    sharedSpatialParams().bitPerfectBypass.store(enabled, std::memory_order_release);
    sharedSpatialTelemetry().bypassedBitPerfect.store(enabled, std::memory_order_relaxed);
}

void DspProcessor::setPeakProtectionEnabled(bool enabled) noexcept {
    peakProtectionEnabled_.store(enabled, std::memory_order_release);
}

void DspProcessor::setEqualizer(
    bool enabled,
    const float* gainsDb,
    std::size_t gainCount) noexcept {
    if (gainsDb != nullptr && gainCount == kEqualizerBandCount) {
        for (std::size_t band = 0; band < kEqualizerBandCount; ++band) {
            const float safeGain = std::isfinite(gainsDb[band]) ? gainsDb[band] : 0.0F;
            targetEqGainsDb_[band].store(
                std::clamp(safeGain, -12.0F, 12.0F),
                std::memory_order_release);
        }
    }
    targetEqualizerEnabled_.store(enabled, std::memory_order_release);
    targetEqualizerRevision_.fetch_add(1, std::memory_order_release);
}

void DspProcessor::setClarityWet(float wet) noexcept {
    if (!std::isfinite(wet)) wet = 1.0F;
    targetClarityWet_.store(std::clamp(wet, 0.0F, 1.0F), std::memory_order_release);
}

void DspProcessor::setClarityTrims(const float* trimsDb, std::size_t trimCount) noexcept {
    if (trimsDb != nullptr && trimCount == kClarityTrimCount) {
        for (std::size_t stage = 0; stage < kClarityTrimCount; ++stage) {
            targetClarityTrimsDb_[stage].store(
                sanitizedClarityTrim(trimsDb[stage]),
                std::memory_order_release);
        }
    }
}

void DspProcessor::setClarityPreset(int preset) noexcept {
    const float* trims = nullptr;
    switch (preset) {
        case kClarityPresetReference:
            trims = kClarityPresetReferenceTrims.data();
            break;
        case kClarityPresetSpeaker:
            trims = kClarityPresetSpeakerTrims.data();
            break;
        case kClarityPresetHeadphone:
            trims = kClarityPresetHeadphoneTrims.data();
            break;
        case kClarityPresetDac:
            trims = kClarityPresetDacTrims.data();
            break;
        case kClarityPresetBluetooth:
            trims = kClarityPresetBluetoothTrims.data();
            break;
        default:
            return;
    }
    setClarityTrims(trims, kClarityTrimCount);
}

void DspProcessor::setClarityAtmosBypass(bool bypass) noexcept {
    atmosBypassEnabled_.store(bypass, std::memory_order_release);
}

void DspProcessor::broadcastClarityWet(float wet) {
    std::lock_guard<std::mutex> registryLock(clarityRegistryMutex());
    for (auto* instance : clarityRegistry()) {
        if (instance != nullptr) instance->setClarityWet(wet);
    }
}

void DspProcessor::broadcastClarityTrims(const float* trimsDb, std::size_t trimCount) {
    std::lock_guard<std::mutex> registryLock(clarityRegistryMutex());
    for (auto* instance : clarityRegistry()) {
        if (instance != nullptr) instance->setClarityTrims(trimsDb, trimCount);
    }
}

void DspProcessor::broadcastClarityPreset(int preset) {
    std::lock_guard<std::mutex> registryLock(clarityRegistryMutex());
    for (auto* instance : clarityRegistry()) {
        if (instance != nullptr) instance->setClarityPreset(preset);
    }
}

void DspProcessor::broadcastClarityAtmosBypass(bool bypass) {
    std::lock_guard<std::mutex> registryLock(clarityRegistryMutex());
    for (auto* instance : clarityRegistry()) {
        if (instance != nullptr) instance->setClarityAtmosBypass(bypass);
    }
}

void DspProcessor::setMasteringConfig(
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
    bool truePeakLimiterEnabled) noexcept {
    masteringEnabled_.store(enabled, std::memory_order_release);
    targetReplayGainDb_.store(std::clamp(replayGainDb, -18.0F, 12.0F), std::memory_order_release);
    headroomPadEnabled_.store(headroomPadEnabled, std::memory_order_release);
    targetSubBassExciter_.store(std::clamp(subBassExciterAmount, 0.0F, 0.6F), std::memory_order_release);
    multibandEnabled_.store(multibandEnabled, std::memory_order_release);
    targetMultibandAmount_.store(std::clamp(multibandAmount, 0.0F, 1.0F), std::memory_order_release);
    stereoWidenerEnabled_.store(stereoWidenerEnabled, std::memory_order_release);
    // Stereo width shares the clarity widener's atomic (see DspProcessor.h).
    targetStereoWidth_.store(std::clamp(stereoWidth, 0.5F, 1.6F), std::memory_order_release);
    tubeSaturationEnabled_.store(tubeSaturationEnabled, std::memory_order_release);
    targetTubeDrive_.store(std::clamp(tubeDrive, 0.0F, 1.0F), std::memory_order_release);
    roomReverbEnabled_.store(roomReverbEnabled, std::memory_order_release);
    targetRoomMix_.store(std::clamp(roomMix, 0.0F, 0.45F), std::memory_order_release);
    truePeakLimiterEnabled_.store(truePeakLimiterEnabled, std::memory_order_release);
}

void DspProcessor::broadcastMasteringConfig(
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
    bool truePeakLimiterEnabled) {
    std::lock_guard<std::mutex> registryLock(clarityRegistryMutex());
    for (auto* instance : clarityRegistry()) {
        if (instance != nullptr) {
            instance->setMasteringConfig(
                enabled, replayGainDb, headroomPadEnabled, subBassExciterAmount,
                multibandEnabled, multibandAmount, stereoWidenerEnabled, stereoWidth,
                tubeSaturationEnabled, tubeDrive, roomReverbEnabled, roomMix,
                truePeakLimiterEnabled);
        }
    }
}

void DspProcessor::reconfigureCrossfeed(int topology, float intensity) noexcept {
    const float i = std::clamp(intensity, 0.0F, 1.0F);
    double cutoff = 650.0 + static_cast<double>(i) * 200.0;
    double levelDb = 3.0 + static_cast<double>(i) * 3.0;
    if (topology == 1) {
        cutoff = 600.0 + static_cast<double>(i) * 120.0;
        levelDb = 4.5 + static_cast<double>(i) * 4.0;
    } else if (topology == 2) {
        cutoff = 700.0 + static_cast<double>(i) * 150.0;
        levelDb = 3.5 + static_cast<double>(i) * 3.5;
    } else if (topology == 3) {
        // Anti-Fatigue: warm 550 Hz crossfeed + 350 us ITD for hard-panned stereo
        cutoff = 550.0 + static_cast<double>(i) * 100.0;
        levelDb = 4.0 + static_cast<double>(i) * 3.5;
    }
    crossfeed_.configure(sampleRate_, cutoff, levelDb);
}

void DspProcessor::setCrossfeed(bool enabled, float intensity) noexcept {
    targetCrossfeedEnabled_.store(enabled, std::memory_order_release);
    const float safeIntensity = std::isfinite(intensity) ? std::clamp(intensity, 0.0F, 1.0F) : 0.5F;
    targetCrossfeedIntensity_.store(safeIntensity, std::memory_order_release);
}

void DspProcessor::setCrossfeedTopology(int topology) noexcept {
    targetCrossfeedTopology_.store(std::clamp(topology, 0, 3), std::memory_order_release);
}

void DspProcessor::setSpatial8d(
    int mode, float azimuthDeg, float speedHz, float intensity,
    float roomMix, int backend) noexcept {
    // Legacy entry point: neutral extended values reproduce the original
    // analytical orbit (280 Hz per-ear lows, full-orbit Mid, reference
    // distance, Hall-tuned room) bit-for-bit.
    setSpatial8dEx(
        mode, azimuthDeg, speedHz, intensity, roomMix, backend,
        0.0F, 1.5F, 1.0F, false, 280.0F, 1, 0.0F, 0.0F, false, 4.0F, 90.0F);
}

void DspProcessor::setSpatial8dEx(
    int mode, float azimuthDeg, float speedHz, float intensity,
    float roomMix, int backend,
    float elevationDeg, float distanceM, float vocalLock,
    bool bassAnchor, float bassCutoffHz, int roomPreset,
    float crossfeed, float bpm, bool bpmSync, float beatsPerOrbit,
    float arcDeg) noexcept {
    const auto safe = [](float v, float fallback) {
        return std::isfinite(v) ? v : fallback;
    };
    targetSpatialMode_.store(std::clamp(mode, 0, 4), std::memory_order_release);
    targetSpatialAzimuthDeg_.store(
        std::clamp(safe(azimuthDeg, 0.0F), -180.0F, 180.0F), std::memory_order_release);
    targetSpatialSpeedHz_.store(
        std::clamp(safe(speedHz, 0.15F), 0.02F, 1.0F), std::memory_order_release);
    targetSpatialIntensity_.store(
        std::clamp(safe(intensity, 0.80F), 0.0F, 1.0F), std::memory_order_release);
    targetSpatialRoomMix_.store(
        std::clamp(safe(roomMix, 0.35F), 0.0F, 1.0F), std::memory_order_release);
    targetSpatialBackend_.store(std::clamp(backend, 0, 1), std::memory_order_release);
    targetSpatialElevationDeg_.store(
        std::clamp(safe(elevationDeg, 0.0F), -45.0F, 90.0F), std::memory_order_release);
    targetSpatialDistanceM_.store(
        std::clamp(safe(distanceM, 1.5F), 0.5F, 10.0F), std::memory_order_release);
    targetSpatialVocalLock_.store(
        std::clamp(safe(vocalLock, 0.30F), 0.0F, 1.0F), std::memory_order_release);
    targetSpatialBassAnchor_.store(bassAnchor, std::memory_order_release);
    targetSpatialBassCutoffHz_.store(
        std::clamp(safe(bassCutoffHz, 120.0F), 40.0F, 300.0F), std::memory_order_release);
    targetSpatialRoomPreset_.store(std::clamp(roomPreset, 0, 2), std::memory_order_release);
    targetSpatialCrossfeed_.store(
        std::clamp(safe(crossfeed, 0.0F), 0.0F, 1.0F), std::memory_order_release);
    targetSpatialBpm_.store(
        std::clamp(safe(bpm, 0.0F), 0.0F, 300.0F), std::memory_order_release);
    targetSpatialBpmSync_.store(bpmSync, std::memory_order_release);
    targetSpatialBeatsPerOrbit_.store(
        std::clamp(safe(beatsPerOrbit, 4.0F), 0.25F, 16.0F), std::memory_order_release);
    targetSpatialArcDeg_.store(
        std::clamp(safe(arcDeg, 90.0F), 10.0F, 180.0F), std::memory_order_release);
}

void DspProcessor::setSpatial8dHeadYaw(float yawDeg) noexcept {
    targetSpatialHeadYawDeg_.store(
        std::isfinite(yawDeg) ? yawDeg : 0.0F, std::memory_order_release);
}

void DspProcessor::setSpatial8dHeadTracking(
    float yawDeg, float pitchDeg, float rollDeg) noexcept {
    targetSpatialHeadYawDeg_.store(
        std::isfinite(yawDeg) ? yawDeg : 0.0F, std::memory_order_release);
    targetSpatialHeadPitchDeg_.store(
        std::clamp(std::isfinite(pitchDeg) ? pitchDeg : 0.0F, -90.0F, 90.0F),
        std::memory_order_release);
    targetSpatialHeadRollDeg_.store(
        std::clamp(std::isfinite(rollDeg) ? rollDeg : 0.0F, -180.0F, 180.0F),
        std::memory_order_release);
}

bool DspProcessor::loadSpatialHrtfGrid(
    const float* azimuthsDeg, const float* elevationsDeg,
    const float* firL, const float* firR,
    std::size_t directionCount, std::size_t tapCount) noexcept {
    return spatial8d_.loadHrtfGrid(
        azimuthsDeg, elevationsDeg, firL, firR, directionCount, tapCount);
}

void DspProcessor::clearSpatialHrtf() noexcept {
    spatial8d_.clearHrtfGrid();
}

void DspProcessor::setSpatial8dSourceSpatial(bool spatial) noexcept {
    targetSpatialSourceSpatial_.store(spatial, std::memory_order_release);
}

Spatial8DParams DspProcessor::loadSpatialParams(float wetTarget) const noexcept {
    Spatial8DParams params;
    params.wetTarget = wetTarget;
    params.roomMix = targetSpatialRoomMix_.load(std::memory_order_acquire);
    params.mode = targetSpatialMode_.load(std::memory_order_acquire);
    params.azimuthDeg = targetSpatialAzimuthDeg_.load(std::memory_order_acquire);
    params.speedHz = targetSpatialSpeedHz_.load(std::memory_order_acquire);
    params.headYawDeg = targetSpatialHeadYawDeg_.load(std::memory_order_acquire);
    params.elevationDeg = targetSpatialElevationDeg_.load(std::memory_order_acquire);
    params.distanceM = targetSpatialDistanceM_.load(std::memory_order_acquire);
    params.vocalLock = targetSpatialVocalLock_.load(std::memory_order_acquire);
    params.bassAnchor = targetSpatialBassAnchor_.load(std::memory_order_acquire) ? 1 : 0;
    params.bassCutoffHz = targetSpatialBassCutoffHz_.load(std::memory_order_acquire);
    params.roomPreset = targetSpatialRoomPreset_.load(std::memory_order_acquire);
    params.crossfeed = targetSpatialCrossfeed_.load(std::memory_order_acquire);
    params.bpm = targetSpatialBpm_.load(std::memory_order_acquire);
    params.bpmSync = targetSpatialBpmSync_.load(std::memory_order_acquire) ? 1 : 0;
    params.beatsPerOrbit = targetSpatialBeatsPerOrbit_.load(std::memory_order_acquire);
    params.arcDeg = targetSpatialArcDeg_.load(std::memory_order_acquire);
    params.headPitchDeg = targetSpatialHeadPitchDeg_.load(std::memory_order_acquire);
    params.headRollDeg = targetSpatialHeadRollDeg_.load(std::memory_order_acquire);
    params.hrtfEnabled = targetSpatialBackend_.load(std::memory_order_acquire);
    return params;
}

// Telemetry layout (floats): legacy 0..4 = azimuthDeg, backend, active,
// lastBlockCpuUs, wet. Extended 5..19 = elevationDeg, distanceM, headYawDeg,
// headPitchDeg, headRollDeg, gainReductionDb, cpuPercent, sampleRate,
// latencySamples, latencyMs, trajectoryMode, bassCutoffHz, vocalLock,
// roomPreset, hrtfProfileId.
bool DspProcessor::readSpatial8dState(float* out, std::size_t count) noexcept {
    if (out == nullptr || count < 5) return false;
    out[0] = spatial8d_.azimuthDeg();
    out[1] = static_cast<float>(targetSpatialBackend_.load(std::memory_order_acquire));
    out[2] = spatial8d_.isActive() ? 1.0F : 0.0F;
    out[3] = spatialLastCpuUs_.load(std::memory_order_relaxed);
    out[4] = spatial8d_.currentWet();
    if (count < 20) return true;
    const double sr = sampleRate_ > 0.0 ? sampleRate_ : 48000.0;
    const float cpuUs = spatialLastCpuUs_.load(std::memory_order_relaxed);
    const std::int32_t frames = spatialLastFrames_.load(std::memory_order_relaxed);
    const double blockUs = frames > 0 ? (static_cast<double>(frames) / sr) * 1e6 : 0.0;
    const float cpuPercent = blockUs > 0.0
        ? std::clamp(static_cast<float>(cpuUs / blockUs * 100.0), 0.0F, 100.0F)
        : 0.0F;
    const float latencySamples = static_cast<float>(spatial8d_.latencySamples());
    out[5] = spatial8d_.elevationDeg();
    out[6] = spatial8d_.distanceM();
    out[7] = targetSpatialHeadYawDeg_.load(std::memory_order_acquire);
    out[8] = targetSpatialHeadPitchDeg_.load(std::memory_order_acquire);
    out[9] = targetSpatialHeadRollDeg_.load(std::memory_order_acquire);
    out[10] = spatial8d_.gainReductionDb();
    out[11] = cpuPercent;
    out[12] = static_cast<float>(sr);
    out[13] = latencySamples;
    out[14] = static_cast<float>(latencySamples / sr * 1000.0);
    out[15] = static_cast<float>(targetSpatialMode_.load(std::memory_order_acquire));
    out[16] = targetSpatialBassCutoffHz_.load(std::memory_order_acquire);
    out[17] = targetSpatialVocalLock_.load(std::memory_order_acquire);
    out[18] = static_cast<float>(targetSpatialRoomPreset_.load(std::memory_order_acquire));
    out[19] = static_cast<float>(spatial8d_.hrtfProfileId());
    return true;
}

void DspProcessor::setStereoWidth(float width) noexcept {
    const float safeWidth = std::isfinite(width) ? std::clamp(width, 0.50F, 1.50F) : 1.0F;
    targetStereoWidth_.store(safeWidth, std::memory_order_release);
}

void DspProcessor::setChannelBalance(float balanceDb) noexcept {
    const float safeBal = std::isfinite(balanceDb) ? std::clamp(balanceDb, -6.0F, 6.0F) : 0.0F;
    targetBalanceDb_.store(safeBal, std::memory_order_release);
}

void DspProcessor::setNightMode(bool enabled) noexcept {
    targetNightMode_.store(enabled, std::memory_order_release);
}

void DspProcessor::setPreampTrimDb(float trimDb) noexcept {
    const float safeTrim = std::isfinite(trimDb) ? std::clamp(trimDb, -12.0F, 6.0F) : 0.0F;
    targetPreampTrimDb_.store(safeTrim, std::memory_order_release);
}

void DspProcessor::setToneControls(float tiltDb, float subBassDb) noexcept {
    const float safeTilt = std::isfinite(tiltDb) ? std::clamp(tiltDb, -4.0F, 4.0F) : 0.0F;
    const float safeSub = std::isfinite(subBassDb) ? std::clamp(subBassDb, -6.0F, 6.0F) : 0.0F;
    targetTiltDb_.store(safeTilt, std::memory_order_release);
    targetSubBassDb_.store(safeSub, std::memory_order_release);
}

void DspProcessor::setEqualLoudness(bool enabled, float amount) noexcept {
    targetEqualLoudnessEnabled_.store(enabled, std::memory_order_release);
    const float safeAmt = std::isfinite(amount) ? std::clamp(amount, 0.0F, 1.0F) : 0.5F;
    targetEqualLoudnessAmount_.store(safeAmt, std::memory_order_release);
}

void DspProcessor::setTubeWarmth(float amount) noexcept {
    const float safeAmt = std::isfinite(amount) ? std::clamp(amount, 0.0F, 1.0F) : 0.0F;
    targetTubeWarmth_.store(safeAmt, std::memory_order_release);
}

void DspProcessor::setChannelMode(int mode) noexcept {
    targetChannelMode_.store(std::clamp(mode, 0, 4), std::memory_order_release);
}

void DspProcessor::setPolarityInvert(bool invert) noexcept {
    targetPolarityInvert_.store(invert, std::memory_order_release);
}

void DspProcessor::setAbCompareBypass(bool bypass, float compensationDb) noexcept {
    abCompareBypass_.store(bypass, std::memory_order_release);
    const float safeComp = std::isfinite(compensationDb) ? std::clamp(compensationDb, -12.0F, 12.0F) : 0.0F;
    abCompareCompDb_.store(safeComp, std::memory_order_release);
}

void DspProcessor::setTestToneMode(int mode) noexcept {
    const int clamped = std::clamp(mode, 0, 6);
    const int prev = testToneMode_.exchange(clamped, std::memory_order_acq_rel);
    if (clamped == 0 || prev != clamped) {
        testTonePhase_ = 0.0;
        testSweepPosSec_ = 0.0;
    }
}

void DspProcessor::broadcastCrossfeed(bool enabled, float intensity) {
    forEachDsp([=](DspProcessor* d) { d->setCrossfeed(enabled, intensity); });
}

void DspProcessor::broadcastCrossfeedTopology(int topology) {
    forEachDsp([=](DspProcessor* d) { d->setCrossfeedTopology(topology); });
}

void DspProcessor::broadcastSpatial8d(
    int mode, float azimuthDeg, float speedHz, float intensity,
    float roomMix, int backend) {
    forEachDsp([=](DspProcessor* d) {
        d->setSpatial8d(mode, azimuthDeg, speedHz, intensity, roomMix, backend);
    });
}

void DspProcessor::broadcastSpatial8dHeadYaw(float yawDeg) {
    forEachDsp([=](DspProcessor* d) { d->setSpatial8dHeadYaw(yawDeg); });
}

void DspProcessor::broadcastSpatial8dEx(
    int mode, float azimuthDeg, float speedHz, float intensity,
    float roomMix, int backend,
    float elevationDeg, float distanceM, float vocalLock,
    bool bassAnchor, float bassCutoffHz, int roomPreset,
    float crossfeed, float bpm, bool bpmSync, float beatsPerOrbit,
    float arcDeg) {
    forEachDsp([=](DspProcessor* d) {
        d->setSpatial8dEx(
            mode, azimuthDeg, speedHz, intensity, roomMix, backend,
            elevationDeg, distanceM, vocalLock, bassAnchor, bassCutoffHz,
            roomPreset, crossfeed, bpm, bpmSync, beatsPerOrbit, arcDeg);
    });
}

void DspProcessor::broadcastSpatial8dHeadTracking(
    float yawDeg, float pitchDeg, float rollDeg) {
    forEachDsp([=](DspProcessor* d) {
        d->setSpatial8dHeadTracking(yawDeg, pitchDeg, rollDeg);
    });
}

bool DspProcessor::broadcastLoadSpatialHrtfGrid(
    const float* azimuthsDeg, const float* elevationsDeg,
    const float* firL, const float* firR,
    std::size_t directionCount, std::size_t tapCount) {
    bool ok = false;
    forEachDsp([&](DspProcessor* d) {
        ok |= d->loadSpatialHrtfGrid(
            azimuthsDeg, elevationsDeg, firL, firR, directionCount, tapCount);
    });
    return ok;
}

void DspProcessor::broadcastClearSpatialHrtf() {
    forEachDsp([](DspProcessor* d) { d->clearSpatialHrtf(); });
}

void DspProcessor::broadcastSpatial8dSourceSpatial(bool spatial) {
    forEachDsp([=](DspProcessor* d) { d->setSpatial8dSourceSpatial(spatial); });
}

bool DspProcessor::broadcastReadSpatial8dState(float* out, std::size_t count) {
    if (out == nullptr || count < 5) return false;
    std::lock_guard<std::mutex> registryLock(clarityRegistryMutex());
    DspProcessor* best = nullptr;
    std::uint64_t bestEpoch = 0U;
    for (auto* instance : clarityRegistry()) {
        if (instance == nullptr) continue;
        instance->telemetryActiveCounter_.store(45, std::memory_order_relaxed);
        const auto ep = instance->telemetryEpoch_.load(std::memory_order_relaxed);
        if (best == nullptr || ep > bestEpoch) {
            best = instance;
            bestEpoch = ep;
        }
    }
    if (best == nullptr) return false;
    return best->readSpatial8dState(out, count);
}

void DspProcessor::broadcastStereoWidth(float width) {
    forEachDsp([=](DspProcessor* d) { d->setStereoWidth(width); });
}

void DspProcessor::broadcastChannelBalance(float balanceDb) {
    forEachDsp([=](DspProcessor* d) { d->setChannelBalance(balanceDb); });
}

void DspProcessor::broadcastNightMode(bool enabled) {
    forEachDsp([=](DspProcessor* d) { d->setNightMode(enabled); });
}

void DspProcessor::broadcastPreampTrimDb(float trimDb) {
    forEachDsp([=](DspProcessor* d) { d->setPreampTrimDb(trimDb); });
}

void DspProcessor::broadcastToneControls(float tiltDb, float subBassDb) {
    forEachDsp([=](DspProcessor* d) { d->setToneControls(tiltDb, subBassDb); });
}

void DspProcessor::broadcastEqualLoudness(bool enabled, float amount) {
    forEachDsp([=](DspProcessor* d) { d->setEqualLoudness(enabled, amount); });
}

void DspProcessor::broadcastTubeWarmth(float amount) {
    forEachDsp([=](DspProcessor* d) { d->setTubeWarmth(amount); });
}

void DspProcessor::broadcastChannelMode(int mode) {
    forEachDsp([=](DspProcessor* d) { d->setChannelMode(mode); });
}

void DspProcessor::broadcastPolarityInvert(bool invert) {
    forEachDsp([=](DspProcessor* d) { d->setPolarityInvert(invert); });
}

void DspProcessor::broadcastAbCompare(bool bypass, float compensationDb) {
    forEachDsp([=](DspProcessor* d) { d->setAbCompareBypass(bypass, compensationDb); });
}

void DspProcessor::broadcastTestToneMode(int mode) {
    forEachDsp([=](DspProcessor* d) { d->setTestToneMode(mode); });
}

bool DspProcessor::readTelemetry(float* out, std::size_t count) noexcept {
    if (out == nullptr || count < kTelemetryCount) return false;
    telemetryActiveCounter_.store(45, std::memory_order_relaxed);
    out[0] = telemetryRmsL_.load(std::memory_order_relaxed);
    out[1] = telemetryRmsR_.load(std::memory_order_relaxed);
    out[2] = telemetryPeakL_.load(std::memory_order_relaxed);
    out[3] = telemetryPeakR_.load(std::memory_order_relaxed);
    out[4] = telemetryReductionDb_.load(std::memory_order_relaxed);
    out[5] = telemetryCrestDb_.load(std::memory_order_relaxed);
    for (std::size_t i = 0; i < kSpectrumBandCount; ++i) {
        out[6 + i] = telemetryBands_[i].load(std::memory_order_relaxed);
    }
    return telemetryEpoch_.load(std::memory_order_relaxed) > 0U;
}

bool DspProcessor::broadcastReadTelemetry(float* out, std::size_t count) {
    if (out == nullptr || count < kTelemetryCount) return false;
    std::lock_guard<std::mutex> registryLock(clarityRegistryMutex());
    DspProcessor* best = nullptr;
    std::uint64_t bestEpoch = 0U;
    for (auto* instance : clarityRegistry()) {
        if (instance == nullptr) continue;
        instance->telemetryActiveCounter_.store(45, std::memory_order_relaxed);
        const auto ep = instance->telemetryEpoch_.load(std::memory_order_relaxed);
        if (best == nullptr || ep > bestEpoch) {
            best = instance;
            bestEpoch = ep;
        }
    }
    if (best == nullptr) return false;
    return best->readTelemetry(out, count);
}

void DspProcessor::setSmoothVolume(float targetGain, float rampMs) noexcept {
    smoothVolume_.setTarget(targetGain, rampMs);
}

void DspProcessor::setGraphSnapshot(const DspNodeSlot* slots, std::uint32_t count) noexcept {
    graph_.publishSnapshot(slots, count);
}

bool DspProcessor::loadConvolverIr(
    const float* irData,
    std::size_t frameCount,
    std::int32_t channels,
    bool autoGain) noexcept {
    return convolver_.loadImpulseResponse(irData, frameCount, channels, autoGain);
}

void DspProcessor::setConvolverParams(bool enabled, float wetMix, float preGainDb) noexcept {
    convolver_.setParams(enabled, wetMix, preGainDb);
}

bool DspProcessor::loadVdcText(const std::string& text) noexcept {
    std::vector<VdcRateBank> banks;
    if (!VdcParser::parse(text, banks)) {
        vdc_.clear();
        return false;
    }
    return vdc_.loadBanks(banks);
}

void DspProcessor::setVdcParams(bool enabled, float wetMix) noexcept {
    vdc_.setParams(enabled, wetMix);
}

void DspProcessor::setLinearPhaseGeq(bool enabled, const float* gainsDb, std::size_t count) noexcept {
    linearPhaseGeq_.setBands(enabled, gainsDb, count);
}

void DspProcessor::setIso226Loudness(bool enabled, float refPhon, float currentPhon, float amount) noexcept {
    iso226_.setParams(enabled, refPhon, currentPhon, amount);
}

void DspProcessor::setTruePeakLimiter(bool enabled, float ceilingDbfs, float releaseMs, bool softClip) noexcept {
    truePeakLimiter_.setParams(enabled, ceilingDbfs, releaseMs, softClip);
}

void DspProcessor::setDynamicAgc(bool enabled, float targetDbfs, float maxGainDb, float gateDbfs) noexcept {
    dynamicAgc_.setParams(enabled, targetDbfs, maxGainDb, gateDbfs);
}

void DspProcessor::setMultibandGlobal(bool enabled, const float* splitFreqsHz) noexcept {
    multibandComp_.setGlobal(enabled, splitFreqsHz);
}

void DspProcessor::setMultibandBand(std::size_t bandIdx, const MultibandCompNode::BandParams& params) noexcept {
    multibandComp_.setBand(bandIdx, params);
}

void DspProcessor::setFetComp(bool enabled, float driveDb, float ratio, float attackMs, float releaseMs, float wetMix) noexcept {
    fetComp_.setParams(enabled, driveDb, ratio, attackMs, releaseMs, wetMix);
}

void DspProcessor::setTransientShaper(bool enabled, float attackAmount, float sustainAmount) noexcept {
    transientShaper_.setParams(enabled, attackAmount, sustainAmount);
}

void DspProcessor::setTubeTape(bool enabled, int mode, float driveDb, float warmth, float wetMix, int oversample) noexcept {
    tubeTape_.setParams(enabled, mode, driveDb, warmth, wetMix, oversample);
}

void DspProcessor::setSpectrumExciter(bool enabled, float intensity, float cutoffHz, bool lossyOnly, bool isLossless) noexcept {
    spectrumExciter_.setParams(enabled, intensity, cutoffHz, lossyOnly, isLossless);
}

void DspProcessor::setSubHarmonicBass(bool enabled, float subAmount, float dynBassDb, float crossoverHz) noexcept {
    subBass_.setParams(enabled, subAmount, dynBassDb, crossoverHz);
}

void DspProcessor::setRoomReverb(bool enabled, float roomSize, float damping, float width, float preDelayMs, float wetMix) noexcept {
    roomReverb_.setParams(enabled, roomSize, damping, width, preDelayMs, wetMix);
}

void DspProcessor::setStereoEcho(bool enabled, float delayMs, float feedback, float damp, float wetMix) noexcept {
    stereoEcho_.setParams(enabled, delayMs, feedback, damp, wetMix);
}

void DspProcessor::setVoiceAndPan(float pan, bool voiceEnabled, float voiceAmount, int voiceMode) noexcept {
    voiceAndPan_.setPan(pan);
    voiceAndPan_.setVoiceIsolation(voiceEnabled, voiceAmount, voiceMode);
}

void DspProcessor::setDynamicEqGlobal(bool enabled, bool deltaListen) noexcept {
    dynamicEq_.setGlobal(enabled, deltaListen);
}

void DspProcessor::setDynamicEqBand(std::size_t idx, const DynamicEqNode::BandConfig& cfg) noexcept {
    dynamicEq_.setBand(idx, cfg);
}

bool DspProcessor::compileLiveprog(
    const std::string& script,
    std::vector<LiveprogNode::SliderDecl>& outSliders,
    std::string& outError) noexcept {
    return liveprog_.compile(script, outSliders, outError);
}

void DspProcessor::setLiveprogEnabled(bool enabled) noexcept {
    liveprog_.setEnabled(enabled);
}

void DspProcessor::setLiveprogSlider(std::size_t idx, float value) noexcept {
    liveprog_.setSliderValue(idx, value);
}

bool DspProcessor::readGraphTelemetry(float* out, std::size_t count) noexcept {
    return graph_.readTelemetry(out, count);
}

void DspProcessor::broadcastSmoothVolume(float targetGain, float rampMs) {
    std::lock_guard<std::mutex> registryLock(clarityRegistryMutex());
    for (auto* instance : clarityRegistry()) {
        if (instance != nullptr) instance->setSmoothVolume(targetGain, rampMs);
    }
}

void DspProcessor::broadcastGraphSnapshot(const DspNodeSlot* slots, std::uint32_t count) {
    std::lock_guard<std::mutex> registryLock(clarityRegistryMutex());
    for (auto* instance : clarityRegistry()) {
        if (instance != nullptr) instance->setGraphSnapshot(slots, count);
    }
}

bool DspProcessor::broadcastLoadConvolverIr(const float* irData, std::size_t frameCount, std::int32_t channels, bool autoGain) {
    std::lock_guard<std::mutex> registryLock(clarityRegistryMutex());
    bool ok = false;
    for (auto* instance : clarityRegistry()) {
        if (instance != nullptr) ok |= instance->loadConvolverIr(irData, frameCount, channels, autoGain);
    }
    return ok;
}

void DspProcessor::broadcastConvolverParams(bool enabled, float wetMix, float preGainDb) {
    std::lock_guard<std::mutex> registryLock(clarityRegistryMutex());
    for (auto* instance : clarityRegistry()) {
        if (instance != nullptr) instance->setConvolverParams(enabled, wetMix, preGainDb);
    }
}

bool DspProcessor::broadcastLoadVdcText(const std::string& text) {
    std::lock_guard<std::mutex> registryLock(clarityRegistryMutex());
    bool ok = false;
    for (auto* instance : clarityRegistry()) {
        if (instance != nullptr) ok |= instance->loadVdcText(text);
    }
    return ok;
}

void DspProcessor::broadcastVdcParams(bool enabled, float wetMix) {
    std::lock_guard<std::mutex> registryLock(clarityRegistryMutex());
    for (auto* instance : clarityRegistry()) {
        if (instance != nullptr) instance->setVdcParams(enabled, wetMix);
    }
}

void DspProcessor::broadcastLinearPhaseGeq(bool enabled, const float* gainsDb, std::size_t count) {
    std::lock_guard<std::mutex> registryLock(clarityRegistryMutex());
    for (auto* instance : clarityRegistry()) {
        if (instance != nullptr) instance->setLinearPhaseGeq(enabled, gainsDb, count);
    }
}

void DspProcessor::broadcastIso226Loudness(bool enabled, float refPhon, float currentPhon, float amount) {
    std::lock_guard<std::mutex> registryLock(clarityRegistryMutex());
    for (auto* instance : clarityRegistry()) {
        if (instance != nullptr) instance->setIso226Loudness(enabled, refPhon, currentPhon, amount);
    }
}

void DspProcessor::broadcastTruePeakLimiter(bool enabled, float ceilingDbfs, float releaseMs, bool softClip) {
    std::lock_guard<std::mutex> registryLock(clarityRegistryMutex());
    for (auto* instance : clarityRegistry()) {
        if (instance != nullptr) instance->setTruePeakLimiter(enabled, ceilingDbfs, releaseMs, softClip);
    }
}

void DspProcessor::broadcastDynamicAgc(bool enabled, float targetDbfs, float maxGainDb, float gateDbfs) {
    std::lock_guard<std::mutex> registryLock(clarityRegistryMutex());
    for (auto* instance : clarityRegistry()) {
        if (instance != nullptr) instance->setDynamicAgc(enabled, targetDbfs, maxGainDb, gateDbfs);
    }
}

void DspProcessor::broadcastMultibandGlobal(bool enabled, const float* splitFreqsHz) {
    std::lock_guard<std::mutex> registryLock(clarityRegistryMutex());
    for (auto* instance : clarityRegistry()) {
        if (instance != nullptr) instance->setMultibandGlobal(enabled, splitFreqsHz);
    }
}

void DspProcessor::broadcastMultibandBand(std::size_t bandIdx, const MultibandCompNode::BandParams& params) {
    std::lock_guard<std::mutex> registryLock(clarityRegistryMutex());
    for (auto* instance : clarityRegistry()) {
        if (instance != nullptr) instance->setMultibandBand(bandIdx, params);
    }
}

void DspProcessor::broadcastFetComp(bool enabled, float driveDb, float ratio, float attackMs, float releaseMs, float wetMix) {
    std::lock_guard<std::mutex> registryLock(clarityRegistryMutex());
    for (auto* instance : clarityRegistry()) {
        if (instance != nullptr) instance->setFetComp(enabled, driveDb, ratio, attackMs, releaseMs, wetMix);
    }
}

void DspProcessor::broadcastTransientShaper(bool enabled, float attackAmount, float sustainAmount) {
    std::lock_guard<std::mutex> registryLock(clarityRegistryMutex());
    for (auto* instance : clarityRegistry()) {
        if (instance != nullptr) instance->setTransientShaper(enabled, attackAmount, sustainAmount);
    }
}

void DspProcessor::broadcastTubeTape(bool enabled, int mode, float driveDb, float warmth, float wetMix, int oversample) {
    std::lock_guard<std::mutex> registryLock(clarityRegistryMutex());
    for (auto* instance : clarityRegistry()) {
        if (instance != nullptr) instance->setTubeTape(enabled, mode, driveDb, warmth, wetMix, oversample);
    }
}

void DspProcessor::broadcastSpectrumExciter(bool enabled, float intensity, float cutoffHz, bool lossyOnly, bool isLossless) {
    std::lock_guard<std::mutex> registryLock(clarityRegistryMutex());
    for (auto* instance : clarityRegistry()) {
        if (instance != nullptr) instance->setSpectrumExciter(enabled, intensity, cutoffHz, lossyOnly, isLossless);
    }
}

void DspProcessor::broadcastSubHarmonicBass(bool enabled, float subAmount, float dynBassDb, float crossoverHz) {
    std::lock_guard<std::mutex> registryLock(clarityRegistryMutex());
    for (auto* instance : clarityRegistry()) {
        if (instance != nullptr) instance->setSubHarmonicBass(enabled, subAmount, dynBassDb, crossoverHz);
    }
}

void DspProcessor::broadcastRoomReverb(bool enabled, float roomSize, float damping, float width, float preDelayMs, float wetMix) {
    std::lock_guard<std::mutex> registryLock(clarityRegistryMutex());
    for (auto* instance : clarityRegistry()) {
        if (instance != nullptr) instance->setRoomReverb(enabled, roomSize, damping, width, preDelayMs, wetMix);
    }
}

void DspProcessor::broadcastStereoEcho(bool enabled, float delayMs, float feedback, float damp, float wetMix) {
    std::lock_guard<std::mutex> registryLock(clarityRegistryMutex());
    for (auto* instance : clarityRegistry()) {
        if (instance != nullptr) instance->setStereoEcho(enabled, delayMs, feedback, damp, wetMix);
    }
}

void DspProcessor::broadcastVoiceAndPan(float pan, bool voiceEnabled, float voiceAmount, int voiceMode) {
    std::lock_guard<std::mutex> registryLock(clarityRegistryMutex());
    for (auto* instance : clarityRegistry()) {
        if (instance != nullptr) instance->setVoiceAndPan(pan, voiceEnabled, voiceAmount, voiceMode);
    }
}

void DspProcessor::broadcastDynamicEqGlobal(bool enabled, bool deltaListen) {
    std::lock_guard<std::mutex> registryLock(clarityRegistryMutex());
    for (auto* instance : clarityRegistry()) {
        if (instance != nullptr) instance->setDynamicEqGlobal(enabled, deltaListen);
    }
}

void DspProcessor::broadcastDynamicEqBand(std::size_t idx, const DynamicEqNode::BandConfig& cfg) {
    std::lock_guard<std::mutex> registryLock(clarityRegistryMutex());
    for (auto* instance : clarityRegistry()) {
        if (instance != nullptr) instance->setDynamicEqBand(idx, cfg);
    }
}

bool DspProcessor::broadcastCompileLiveprog(
    const std::string& script,
    std::vector<LiveprogNode::SliderDecl>& outSliders,
    std::string& outError) {
    std::lock_guard<std::mutex> registryLock(clarityRegistryMutex());
    bool ok = false;
    for (auto* instance : clarityRegistry()) {
        if (instance != nullptr) ok |= instance->compileLiveprog(script, outSliders, outError);
    }
    return ok;
}

void DspProcessor::broadcastLiveprogEnabled(bool enabled) {
    std::lock_guard<std::mutex> registryLock(clarityRegistryMutex());
    for (auto* instance : clarityRegistry()) {
        if (instance != nullptr) instance->setLiveprogEnabled(enabled);
    }
}

void DspProcessor::broadcastLiveprogSlider(std::size_t idx, float value) {
    std::lock_guard<std::mutex> registryLock(clarityRegistryMutex());
    for (auto* instance : clarityRegistry()) {
        if (instance != nullptr) instance->setLiveprogSlider(idx, value);
    }
}

bool DspProcessor::broadcastReadGraphTelemetry(float* out, std::size_t count) {
    if (out == nullptr || count < kGraphTelemetryTotalFloats) return false;
    std::lock_guard<std::mutex> registryLock(clarityRegistryMutex());
    DspProcessor* best = nullptr;
    std::uint64_t bestEpoch = 0U;
    for (auto* instance : clarityRegistry()) {
        if (instance == nullptr) continue;
        const auto ep = instance->telemetryEpoch_.load(std::memory_order_relaxed);
        if (best == nullptr || ep > bestEpoch) {
            best = instance;
            bestEpoch = ep;
        }
    }
    if (best == nullptr) return false;
    return best->readGraphTelemetry(out, count);
}

void DspProcessor::updateTelemetry(
    const float* samples,
    std::int32_t frameCount,
    std::int32_t channelCount,
    float reductionDb) noexcept {
    if (samples == nullptr || frameCount <= 0) return;
    double sumSqL = 0.0;
    double sumSqR = 0.0;
    float peakL = 0.0F;
    float peakR = 0.0F;
    const std::int32_t stride = frameCount > 512 ? 2 : 1;
    std::int32_t counted = 0;
    for (std::int32_t frame = 0; frame < frameCount; ++frame) {
        const std::size_t idx = static_cast<std::size_t>(frame) * static_cast<std::size_t>(channelCount);
        const float l = std::isfinite(samples[idx]) ? samples[idx] : 0.0F;
        const float r = (channelCount == 2 && std::isfinite(samples[idx + 1U])) ? samples[idx + 1U] : l;
        const float mono = 0.5F * (l + r);
        if ((frame % stride) == 0) {
            sumSqL += static_cast<double>(l) * l;
            sumSqR += static_cast<double>(r) * r;
            peakL = std::max(peakL, std::abs(l));
            peakR = std::max(peakR, std::abs(r));
            ++counted;
        }
        for (std::size_t b = 0; b < kSpectrumBandCount; ++b) {
            if (kSpectrumBandFreqsHz[b] >= sampleRate_ * 0.45) continue;
            const float filtered = analyzerFilters_[b].tick(mono, 0);
            const float mag = std::abs(filtered);
            analyzerEnv_[b] = mag > analyzerEnv_[b]
                ? analyzerEnv_[b] + (mag - analyzerEnv_[b]) * 0.18F
                : analyzerEnv_[b] * 0.996F;
        }
    }
    const float invCount = counted > 0 ? (1.0F / static_cast<float>(counted)) : 1.0F;
    const float rmsL = static_cast<float>(std::sqrt(sumSqL * invCount));
    const float rmsR = static_cast<float>(std::sqrt(sumSqR * invCount));
    const float maxRms = std::max(rmsL, rmsR);
    const float maxPeak = std::max(peakL, peakR);
    const float crestDb = (maxRms > 1.0e-5F && maxPeak > maxRms)
        ? std::clamp(20.0F * std::log10(maxPeak / maxRms), 0.0F, 36.0F)
        : 0.0F;
    telemetryRmsL_.store(rmsL, std::memory_order_relaxed);
    telemetryRmsR_.store(rmsR, std::memory_order_relaxed);
    telemetryPeakL_.store(peakL, std::memory_order_relaxed);
    telemetryPeakR_.store(peakR, std::memory_order_relaxed);
    telemetryReductionDb_.store(std::max(0.0F, reductionDb), std::memory_order_relaxed);
    telemetryCrestDb_.store(crestDb, std::memory_order_relaxed);
    for (std::size_t b = 0; b < kSpectrumBandCount; ++b) {
        if (kSpectrumBandFreqsHz[b] >= sampleRate_ * 0.45) {
            telemetryBands_[b].store(0.0F, std::memory_order_relaxed);
        } else {
            analyzerFilters_[b].settle();
            telemetryBands_[b].store(std::clamp(analyzerEnv_[b] * 2.4F, 0.0F, 1.0F), std::memory_order_relaxed);
        }
    }
    telemetryEpoch_.fetch_add(1U, std::memory_order_relaxed);
    const std::int32_t prev = telemetryActiveCounter_.load(std::memory_order_relaxed);
    if (prev > 0) telemetryActiveCounter_.store(prev - 1, std::memory_order_relaxed);
}

void DspProcessor::applyClarityTrim(std::size_t stage, float trimDb) noexcept {
    const double trim = static_cast<double>(trimDb);
    switch (stage) {
        case 1:
            bassFoundation_.setPeaking(
                sampleRate_, 72.0, 0.80, kClarityBassGainDb + trim);
            break;
        case 2:
            lowMidSeparation_.setPeaking(
                sampleRate_, 280.0, 0.90, kClarityLowMidGainDb + trim);
            break;
        case 3:
            boxinessControl_.setPeaking(
                sampleRate_, 750.0, 0.85, kClarityBoxinessGainDb + trim);
            break;
        case 4:
            presenceDetail_.setPeaking(
                sampleRate_, 3400.0, 0.85, kClarityPresenceGainDb + trim);
            break;
        case 5:
            airDetail_.setHighShelf(
                sampleRate_, 10500.0, 0.85, kClarityAirGainDb + trim);
            break;
        case 0:
        case 6:
        case 7:
            clarityTrimLinear_[stage] = clarityTrimLinearGain(trimDb);
            clarityExciterAmount_ = kAirExciterAmount * clarityTrimLinear_[7];
            break;
        default:
            break;
    }
}

void DspProcessor::renderTestTone(
    float* samples,
    std::int32_t frameCount,
    std::int32_t channelCount,
    int mode) noexcept {
    const double sr = sampleRate_ > 8000.0 ? sampleRate_ : 48000.0;
    constexpr double kTwoPi = 2.0 * kPi;
    constexpr double kSweepSec = 6.0;
    constexpr double kMinHz = 20.0;
    const double maxHz = std::min(20000.0, sr * 0.45);
    const double ratio = maxHz / kMinHz;

    for (std::int32_t frame = 0; frame < frameCount; ++frame) {
        double freqHz = 440.0;
        float amp = 0.125F; // -18 dBFS reference level
        if (mode == 5) {
            const double t = std::fmod(testSweepPosSec_, kSweepSec) / kSweepSec;
            freqHz = kMinHz * std::pow(ratio, t);
            testSweepPosSec_ += 1.0 / sr;
            if (testSweepPosSec_ >= kSweepSec) testSweepPosSec_ -= kSweepSec;
        } else if (mode == 6) {
            freqHz = 1000.0;
            amp = 0.001F; // -60 dBFS quiet floor
        }
        testTonePhase_ += (kTwoPi * freqHz) / sr;
        if (testTonePhase_ >= kTwoPi) testTonePhase_ -= kTwoPi;
        const float s = static_cast<float>(std::sin(testTonePhase_)) * amp;
        const std::size_t idx = static_cast<std::size_t>(frame) * static_cast<std::size_t>(channelCount);
        if (channelCount == 1) {
            samples[idx] = (mode == 2) ? 0.0F : s;
        } else {
            float l = s;
            float r = s;
            if (mode == 1) {
                r = 0.0F;
            } else if (mode == 2) {
                l = 0.0F;
            } else if (mode == 4) {
                r = -s;
            }
            samples[idx] = l;
            samples[idx + 1U] = r;
        }
    }
}

void DspProcessor::process(
    float* samples,
    std::int32_t frameCount,
    std::int32_t channelCount) noexcept {
    if (samples == nullptr || frameCount <= 0 || (channelCount != 1 && channelCount != 2)) return;
    FtzDazGuard ftzDazGuard;
    const bool telemetryRequested = telemetryActiveCounter_.load(std::memory_order_relaxed) > 0;
    float inputPeakLinear = 0.0F;
    if (telemetryRequested) {
        const std::int32_t totalSamples = frameCount * channelCount;
        for (std::int32_t i = 0; i < totalSamples; i += 4) {
            const float ax = std::abs(samples[i]);
            if (std::isfinite(ax) && ax > inputPeakLinear) inputPeakLinear = ax;
        }
    }
    const int toneMode = testToneMode_.load(std::memory_order_acquire);
    if (toneMode != 0) {
        renderTestTone(samples, frameCount, channelCount, toneMode);
        if (telemetryRequested) updateTelemetry(samples, frameCount, channelCount, 0.0F);
        return;
    }
    const bool abBypassTargeted = abCompareBypass_.load(std::memory_order_acquire);
    const bool parametricApplied = !abBypassTargeted && parametricEq_.process(samples, frameCount, channelCount);
    const auto clampParametricOutput = [&]() noexcept {
        if (!parametricApplied) return;
        const std::size_t count = static_cast<std::size_t>(frameCount) *
            static_cast<std::size_t>(channelCount);
        for (std::size_t i = 0; i < count; ++i) {
            const float value = samples[i];
            samples[i] = std::isfinite(value) ? std::clamp(value, -1.0F, 1.0F) : 0.0F;
        }
    };
    // Binaural 8D targets, loaded once per block. The spatial-source veto
    // (multichannel spatial content belongs to the platform spatializer) and
    // A/B dry compare both force the wet target to zero; the node ramps down
    // click-free rather than switching.
    const int spatialModeNow =
        std::clamp(targetSpatialMode_.load(std::memory_order_acquire), 0, 4);
    const bool spatialVetoed =
        targetSpatialSourceSpatial_.load(std::memory_order_acquire);
    const float spatialIntensityNow =
        std::clamp(targetSpatialIntensity_.load(std::memory_order_acquire), 0.0F, 1.0F);
    // One spatializer per route: while Spatial Studio targets the signal,
    // the legacy 8D node stands down instead of double-orbiting with it.
    const auto& studioParams = sharedSpatialParams();
    const bool studioTargeted = studioParams.enabled.load(std::memory_order_acquire) &&
        studioParams.trajectoryMode.load(std::memory_order_acquire) != 0 &&
        !studioParams.bitPerfectBypass.load(std::memory_order_acquire);
    const float spatialWetTarget =
        (spatialModeNow == 0 || spatialVetoed || abBypassTargeted || studioTargeted)
            ? 0.0F
            : spatialIntensityNow;
    const bool spatialTargeted = spatialWetTarget > 0.0005F;
    if (spatialTargeted) spatialChainActive_ = true;
    const auto runSpatial8d = [&]() noexcept {
        spatialLastFrames_.store(frameCount, std::memory_order_relaxed);
        const auto cpuStart = telemetryRequested
            ? std::chrono::steady_clock::now()
            : std::chrono::steady_clock::time_point{};
        spatial8d_.process(
            samples, frameCount, channelCount, loadSpatialParams(spatialWetTarget));
        float cpuUs = 0.0F;
        if (telemetryRequested) {
            cpuUs = std::chrono::duration<float, std::micro>(
                        std::chrono::steady_clock::now() - cpuStart)
                        .count();
            spatialLastCpuUs_.store(cpuUs, std::memory_order_relaxed);
        }
        graph_.recordNodeMetrics(
            DspNodeType::kBinauralUpmix, cpuUs, spatial8d_.latencySamples());
        spatialChainActive_ = spatial8d_.isActive();
    };

    if (bitPerfectEnabled_.load(std::memory_order_acquire)) {
        // Spatial8D follows the ParametricEq precedent: an explicit user
        // enable runs even on the bit-perfect compat path (raw direct routes
        // never reach this processor). Output is still clamped below.
        if (spatialTargeted || spatialChainActive_) runSpatial8d();
        clampParametricOutput();
        sharedSpatialTelemetry().bypassedBitPerfect.store(true, std::memory_order_relaxed);
        graph_.sanitizeAndMeterOutput(samples, frameCount, channelCount, inputPeakLinear, 0.0F, true);
        if (telemetryRequested) updateTelemetry(samples, frameCount, channelCount, 0.0F);
        return;
    }
    // Atmos-aware bypass forces the clarity chain off independent of the
    // on/off toggle, keeping multichannel/spatial content untouched while
    // preserving the toggle state for stereo afterwards.
    const bool atmosBypassed = atmosBypassEnabled_.load(std::memory_order_acquire);
    const float target = (targetEnabled_.load(std::memory_order_acquire) && !atmosBypassed)
        ? 1.0F
        : 0.0F;
    const float crossfeedTarget = targetCrossfeedEnabled_.load(std::memory_order_acquire) ? 1.0F : 0.0F;
    const int desiredCfTopology = std::clamp(targetCrossfeedTopology_.load(std::memory_order_acquire), 0, 3);
    const float widthTarget = std::clamp(targetStereoWidth_.load(std::memory_order_acquire), 0.50F, 1.50F);
    const float balanceTarget = std::clamp(targetBalanceDb_.load(std::memory_order_acquire), -6.0F, 6.0F);
    const float nightTarget = targetNightMode_.load(std::memory_order_acquire) ? 1.0F : 0.0F;
    const float preampTrimTarget = std::clamp(targetPreampTrimDb_.load(std::memory_order_acquire), -12.0F, 6.0F);
    const float tiltTarget = std::clamp(targetTiltDb_.load(std::memory_order_acquire), -4.0F, 4.0F);
    const float subBassTarget = std::clamp(targetSubBassDb_.load(std::memory_order_acquire), -6.0F, 6.0F);
    const float isoTarget = targetEqualLoudnessEnabled_.load(std::memory_order_acquire) ? 1.0F : 0.0F;
    const float isoAmtTarget = std::clamp(targetEqualLoudnessAmount_.load(std::memory_order_acquire), 0.0F, 1.0F);
    const float tubeTarget = std::clamp(targetTubeWarmth_.load(std::memory_order_acquire), 0.0F, 1.0F);
    const int channelMode = std::clamp(targetChannelMode_.load(std::memory_order_acquire), 0, 4);
    const bool polarityInvert = targetPolarityInvert_.load(std::memory_order_acquire);
    const float abDryTarget = abBypassTargeted ? 1.0F : 0.0F;
    const float abCompGainTarget = abBypassTargeted
        ? std::pow(10.0F, std::clamp(abCompareCompDb_.load(std::memory_order_acquire), -12.0F, 12.0F) / 20.0F)
        : 1.0F;
    const bool peakProtectionEnabled = peakProtectionEnabled_.load(std::memory_order_acquire);
    const auto equalizerRevision = targetEqualizerRevision_.load(std::memory_order_acquire);
    if (equalizerRevision != appliedEqualizerRevision_) {
        appliedEqualizerRevision_ = equalizerRevision;
        equalizerUpdateCountdown_ = 0;
        equalizerHeadroomCountdown_ = 0;
    }
    if (target > 0.0F) clarityChainActive_ = true;
    if (crossfeedTarget > 0.0F) crossfeedChainActive_ = true;
    if (nightTarget > 0.0F) nightChainActive_ = true;

    bool targetEqualizerHasGain = false;
    if (targetEqualizerEnabled_.load(std::memory_order_acquire)) {
        for (std::size_t band = 0; band < kEqualizerBandCount; ++band) {
            if (kEqFrequenciesHz[band] < sampleRate_ * 0.45 &&
                std::abs(targetEqGainsDb_[band].load(std::memory_order_acquire)) >= 0.0005F) {
                targetEqualizerHasGain = true;
                break;
            }
        }
    }
    const bool reverbActive = reverb_.beginBlock();
    const bool moduleActive = module_.beginBlock();
    const bool enhancementTargeted = target > 0.0F ||
        targetEqualizerHasGain ||
        crossfeedTarget > 0.0F ||
        std::abs(widthTarget - 1.0F) >= 0.001F ||
        std::abs(balanceTarget) >= 0.005F ||
        nightTarget > 0.0F ||
        std::abs(preampTrimTarget) >= 0.005F ||
        std::abs(tiltTarget) >= 0.005F ||
        std::abs(subBassTarget) >= 0.005F ||
        isoTarget > 0.0F ||
        tubeTarget > 0.001F ||
        channelMode != 0 ||
        polarityInvert ||
        abDryTarget > 0.0F ||
        spatialTargeted ||
        reverb_.isOn() ||
        module_.isOn();
    const bool enhancementStateActive = currentWet_ > 0.0F ||
        currentCrossfeedWet_ > 0.0F ||
        std::abs(currentStereoWidth_ - 1.0F) >= 0.001F ||
        std::abs(currentBalanceDb_) >= 0.005F ||
        currentNightWet_ > 0.0F ||
        std::abs(currentPreampTrimDb_) >= 0.005F ||
        std::abs(currentTiltDb_) >= 0.005F ||
        std::abs(currentSubBassDb_) >= 0.005F ||
        currentIsoWet_ > 0.0F ||
        currentTubeWarmth_ > 0.001F ||
        currentAbDryWet_ > 0.0F ||
        reverbActive ||
        moduleActive ||
        activeEqualizerBands_ != 0U ||
        std::abs(currentPreampGain_ - 1.0F) >= 0.00001F ||
        std::abs(limiterGain_ - 1.0) >= 0.00001 ||
        spatialChainActive_ ||
        spatialCore_.isActive();
    // Peak protection is needed while an enhancement is active or releasing,
    // not on untouched program material. This restores a sample-transparent
    // bypass instead of permanently lowering ordinary 0 dBFS masters to -1 dB.
    const bool masteringOn = masteringEnabled_.load(std::memory_order_acquire);
    const bool spatialOn = sharedSpatialParams().enabled.load(std::memory_order_relaxed);
    const bool protectionRequired = peakProtectionEnabled &&
        (enhancementTargeted || enhancementStateActive || masteringOn);
    const bool controlsBypassed = !enhancementTargeted && !protectionRequired && !masteringOn && !spatialOn;
    const bool stateBypassed = !enhancementStateActive &&
        !reverbActive &&
        !moduleActive &&
        std::abs(currentReplayGainLinear_ - 1.0F) < 0.00001F &&
        std::abs(currentHeadroomLinear_ - 1.0F) < 0.00001F;
    // With every enhancement disabled, decoded PCM stays transparent.
    if (controlsBypassed && stateBypassed) {
        auto& st = sharedSpatialTelemetry();
        st.thetaDeg.store(0.0F, std::memory_order_relaxed);
        st.phiDeg.store(0.0F, std::memory_order_relaxed);
        st.headYawDeg.store(0.0F, std::memory_order_relaxed);
        st.headPitchDeg.store(0.0F, std::memory_order_relaxed);
        st.headRollDeg.store(0.0F, std::memory_order_relaxed);
        st.limiterGrDb.store(0.0F, std::memory_order_relaxed);
        st.cpuLoadPercent.store(0.0F, std::memory_order_relaxed);
        st.bypassedBitPerfect.store(false, std::memory_order_relaxed);
        st.sampleRateHz.store(static_cast<std::int32_t>(sampleRate_), std::memory_order_relaxed);
        clampParametricOutput();
        if (telemetryRequested) updateTelemetry(samples, frameCount, channelCount, 0.0F);
        return;
    }

    if (moduleActive) module_.process(samples, frameCount, channelCount);

    // Reconfigure crossfeed if intensity or topology changed.
    const float desiredCfIntensity = std::clamp(
        targetCrossfeedIntensity_.load(std::memory_order_acquire), 0.0F, 1.0F);
    if (std::abs(desiredCfIntensity - appliedCrossfeedIntensity_) > 0.01F ||
        desiredCfTopology != appliedCrossfeedTopology_) {
        appliedCrossfeedIntensity_ = desiredCfIntensity;
        appliedCrossfeedTopology_ = desiredCfTopology;
        reconfigureCrossfeed(appliedCrossfeedTopology_, appliedCrossfeedIntensity_);
    }
    const std::size_t cfItdFrames = (appliedCrossfeedTopology_ == 2)
        ? static_cast<std::size_t>(std::clamp<long>(std::llround(sampleRate_ * 0.0003), 1L, 240L))
        : (appliedCrossfeedTopology_ == 3)
        ? static_cast<std::size_t>(std::clamp<long>(std::llround(sampleRate_ * 0.00035), 1L, 240L))
        : 0U;

    // Once per block: an acquire load per frame is a barrier on ARM.
    const float targetRgLinear = masteringOn
        ? std::pow(10.0F, targetReplayGainDb_.load(std::memory_order_relaxed) / 20.0F)
        : 1.0F;
    const float targetHeadroom = (masteringOn && headroomPadEnabled_.load(std::memory_order_relaxed))
        ? 0.70794578F // -3.0 dB pre-stage headroom
        : 1.0F;
    const float targetSubExciter = masteringOn ? targetSubBassExciter_.load(std::memory_order_relaxed) : 0.0F;
    const bool mbOn = masteringOn && multibandEnabled_.load(std::memory_order_relaxed);
    const float mbAmt = targetMultibandAmount_.load(std::memory_order_relaxed);
    const bool tubeOn = masteringOn && tubeSaturationEnabled_.load(std::memory_order_relaxed);
    const float targetTube = tubeOn ? targetTubeDrive_.load(std::memory_order_relaxed) : 0.0F;
    const bool roomOn = masteringOn && roomReverbEnabled_.load(std::memory_order_relaxed);
    const float targetRoom = roomOn ? targetRoomMix_.load(std::memory_order_relaxed) : 0.0F;
    const bool tpOn = masteringOn && truePeakLimiterEnabled_.load(std::memory_order_relaxed);

    const float targetClarityMix = targetClarityWet_.load(std::memory_order_acquire);
    const float abRampPerFrame = rampPerFrame_ * 2.5F; // ~20 ms clickless A/B crossfade
    for (std::int32_t frame = 0; frame < frameCount; ++frame) {
        if (currentWet_ < target) {
            currentWet_ = std::min(target, currentWet_ + rampPerFrame_);
        } else if (currentWet_ > target) {
            currentWet_ = std::max(target, currentWet_ - rampPerFrame_);
        }
        if (currentCrossfeedWet_ < crossfeedTarget) {
            currentCrossfeedWet_ = std::min(crossfeedTarget, currentCrossfeedWet_ + rampPerFrame_);
        } else if (currentCrossfeedWet_ > crossfeedTarget) {
            currentCrossfeedWet_ = std::max(crossfeedTarget, currentCrossfeedWet_ - rampPerFrame_);
        }
        if (currentNightWet_ < nightTarget) {
            currentNightWet_ = std::min(nightTarget, currentNightWet_ + rampPerFrame_);
        } else if (currentNightWet_ > nightTarget) {
            currentNightWet_ = std::max(nightTarget, currentNightWet_ - rampPerFrame_);
        }
        if (currentIsoWet_ < isoTarget) {
            currentIsoWet_ = std::min(isoTarget, currentIsoWet_ + rampPerFrame_);
        } else if (currentIsoWet_ > isoTarget) {
            currentIsoWet_ = std::max(isoTarget, currentIsoWet_ - rampPerFrame_);
        }
        if (std::abs(preampTrimTarget - currentPreampTrimDb_) > 0.002F) {
            currentPreampTrimDb_ += (preampTrimTarget - currentPreampTrimDb_) * equalizerGainSmoothing_;
            if (std::abs(preampTrimTarget - currentPreampTrimDb_) < 0.005F) currentPreampTrimDb_ = preampTrimTarget;
            preampTrimGain_ = std::pow(10.0F, currentPreampTrimDb_ / 20.0F);
        }
        if (std::abs(tubeTarget - currentTubeWarmth_) > 0.0005F) {
            currentTubeWarmth_ += (tubeTarget - currentTubeWarmth_) * equalizerGainSmoothing_;
            if (std::abs(tubeTarget - currentTubeWarmth_) < 0.001F) currentTubeWarmth_ = tubeTarget;
        }
        if (currentAbDryWet_ < abDryTarget) {
            currentAbDryWet_ = std::min(abDryTarget, currentAbDryWet_ + abRampPerFrame);
        } else if (currentAbDryWet_ > abDryTarget) {
            currentAbDryWet_ = std::max(abDryTarget, currentAbDryWet_ - abRampPerFrame);
        }
        currentAbCompGain_ += (abCompGainTarget - currentAbCompGain_) * abRampPerFrame;
        if (std::abs(abCompGainTarget - currentAbCompGain_) < 0.0005F) {
            currentAbCompGain_ = abCompGainTarget;
        }
        if (std::abs(widthTarget - currentStereoWidth_) > 0.0002F) {
            currentStereoWidth_ += (widthTarget - currentStereoWidth_) * equalizerGainSmoothing_;
            if (std::abs(widthTarget - currentStereoWidth_) < 0.0005F) {
                currentStereoWidth_ = widthTarget;
            }
        }
        if (std::abs(balanceTarget - currentBalanceDb_) > 0.002F) {
            currentBalanceDb_ += (balanceTarget - currentBalanceDb_) * equalizerGainSmoothing_;
            if (std::abs(balanceTarget - currentBalanceDb_) < 0.005F) {
                currentBalanceDb_ = balanceTarget;
            }
            balanceGainL_ = currentBalanceDb_ > 0.001F ? std::pow(10.0F, -currentBalanceDb_ / 20.0F) : 1.0F;
            balanceGainR_ = currentBalanceDb_ < -0.001F ? std::pow(10.0F, currentBalanceDb_ / 20.0F) : 1.0F;
        }
        // Clarity wet/dry mix follows the same 50 ms ramp so mix and preset
        // moves never click. At the default 1.0 the factor stays exactly
        // 1.0, keeping the output bit-identical.
        if (currentClarityWet_ < targetClarityMix) {
            currentClarityWet_ = std::min(targetClarityMix, currentClarityWet_ + rampPerFrame_);
        } else if (currentClarityWet_ > targetClarityMix) {
            currentClarityWet_ = std::max(targetClarityMix, currentClarityWet_ - rampPerFrame_);
        }

        if (equalizerUpdateCountdown_-- <= 0) {
            const bool eqEnabled = targetEqualizerEnabled_.load(std::memory_order_acquire);
            bool coefficientsChanged = false;
            std::uint16_t nextActiveBands = 0;
            if (eqEnabled || activeEqualizerBands_ != 0U) {
                for (std::size_t band = 0; band < kEqualizerBandCount; ++band) {
                    const bool bandFitsOutputRate = kEqFrequenciesHz[band] < sampleRate_ * 0.45;
                    const float targetGain = eqEnabled && bandFitsOutputRate
                        ? targetEqGainsDb_[band].load(std::memory_order_acquire)
                        : 0.0F;
                    const float previousGain = currentEqGainsDb_[band];
                    currentEqGainsDb_[band] +=
                        (targetGain - currentEqGainsDb_[band]) * equalizerGainSmoothing_;
                    if (std::abs(targetGain - currentEqGainsDb_[band]) < 0.0005F) {
                        currentEqGainsDb_[band] = targetGain;
                    }
                    const bool bandChanged =
                        std::abs(previousGain - currentEqGainsDb_[band]) > 0.000001F;
                    coefficientsChanged = coefficientsChanged || bandChanged;
                    if (bandChanged) {
                        equalizerBands_[band].setPeaking(
                            sampleRate_, kEqFrequenciesHz[band], kEqQ, currentEqGainsDb_[band]);
                    }
                    if (std::abs(currentEqGainsDb_[band]) >= 0.0005F ||
                        std::abs(targetGain) >= 0.0005F) {
                        nextActiveBands |= static_cast<std::uint16_t>(1U << band);
                    }
                }
            }
            const auto deactivatedBands = static_cast<std::uint16_t>(
                activeEqualizerBands_ & static_cast<std::uint16_t>(~nextActiveBands));
            for (std::size_t band = 0; band < kEqualizerBandCount; ++band) {
                if ((deactivatedBands & static_cast<std::uint16_t>(1U << band)) != 0U) {
                    equalizerBands_[band].clear();
                }
            }
            activeEqualizerBands_ = nextActiveBands;
            if (activeEqualizerBands_ == 0U) {
                equalizerMaximumBoostDb_ = 0.0F;
                equalizerHeadroomCountdown_ = 0;
            } else if (coefficientsChanged && equalizerHeadroomCountdown_ <= 0) {
                equalizerMaximumBoostDb_ = 0.0F;
                for (std::size_t point = 0; point < kEqualizerBandCount * 2U - 1U; ++point) {
                    const double frequency = point % 2U == 0U
                        ? kEqFrequenciesHz[point / 2U]
                        : std::sqrt(
                            kEqFrequenciesHz[point / 2U] *
                            kEqFrequenciesHz[point / 2U + 1U]);
                    double magnitude = 1.0;
                    for (const auto& band : equalizerBands_) {
                        magnitude *= band.magnitude(sampleRate_, frequency);
                    }
                    equalizerMaximumBoostDb_ = std::max(
                        equalizerMaximumBoostDb_,
                        static_cast<float>(20.0 * std::log10(std::max(magnitude, 1.0e-12))));
                }
                equalizerHeadroomCountdown_ = kEqHeadroomIntervalFrames;
            } else {
                equalizerHeadroomCountdown_ -= kEqCoefficientIntervalFrames;
            }
            const float targetPreampDb = activeEqualizerBands_ != 0U
                ? -std::max(
                    0.0F,
                    equalizerMaximumBoostDb_ - kEqualizerPreLimiterBoostDb)
                : 0.0F;
            const float preampDelta = targetPreampDb - currentPreampDb_;
            // pow() is relatively expensive on 32-bit ARM. Once the smooth
            // transition has converged, retain the exact gain instead of
            // recomputing the same value hundreds of times per second.
            if (preampDelta != 0.0F) {
                currentPreampDb_ = std::abs(preampDelta) < 0.00001F
                    ? targetPreampDb
                    : currentPreampDb_ + preampDelta * equalizerGainSmoothing_;
                currentPreampGain_ = std::pow(10.0F, currentPreampDb_ / 20.0F);
            }
            // Per-stage clarity trims ease with the same refresh interval
            // and smoothing factor as the equalizer, so trim and preset
            // moves crossfade instead of clicking. Neutral trims never
            // trigger a rebuild, leaving every coefficient untouched.
            for (std::size_t stage = 0; stage < kClarityTrimCount; ++stage) {
                const float trimTarget =
                    targetClarityTrimsDb_[stage].load(std::memory_order_acquire);
                float& trimCurrent = currentClarityTrimsDb_[stage];
                trimCurrent += (trimTarget - trimCurrent) * equalizerGainSmoothing_;
                if (std::abs(trimTarget - trimCurrent) < 0.0005F) {
                    trimCurrent = trimTarget;
                }
                if (trimCurrent != appliedClarityTrimsDb_[stage]) {
                    appliedClarityTrimsDb_[stage] = trimCurrent;
                    applyClarityTrim(stage, trimCurrent);
                }
            }
            if (std::abs(subBassTarget - currentSubBassDb_) > 0.002F) {
                currentSubBassDb_ += (subBassTarget - currentSubBassDb_) * equalizerGainSmoothing_;
                if (std::abs(subBassTarget - currentSubBassDb_) < 0.005F) currentSubBassDb_ = subBassTarget;
                if (std::abs(currentSubBassDb_ - appliedSubBassDb_) > 0.01F) {
                    appliedSubBassDb_ = currentSubBassDb_;
                    toneSubShelf_.setLowShelf(sampleRate_, 55.0, 0.707, static_cast<double>(appliedSubBassDb_));
                }
            }
            if (std::abs(tiltTarget - currentTiltDb_) > 0.002F) {
                currentTiltDb_ += (tiltTarget - currentTiltDb_) * equalizerGainSmoothing_;
                if (std::abs(tiltTarget - currentTiltDb_) < 0.005F) currentTiltDb_ = tiltTarget;
                if (std::abs(currentTiltDb_ - appliedTiltDb_) > 0.01F) {
                    appliedTiltDb_ = currentTiltDb_;
                    toneTiltLow_.setLowShelf(sampleRate_, 350.0, 0.65, -0.5 * static_cast<double>(appliedTiltDb_));
                    toneTiltHigh_.setHighShelf(sampleRate_, 1400.0, 0.65, 0.5 * static_cast<double>(appliedTiltDb_));
                }
            }
            if (std::abs(isoAmtTarget - appliedIsoAmount_) > 0.01F) {
                appliedIsoAmount_ = isoAmtTarget;
                isoLowShelf_.setLowShelf(sampleRate_, 85.0, 0.7, 6.5 * static_cast<double>(appliedIsoAmount_));
                isoHighShelf_.setHighShelf(sampleRate_, 11500.0, 0.7, 3.0 * static_cast<double>(appliedIsoAmount_));
            }
            equalizerUpdateCountdown_ = kEqCoefficientIntervalFrames - 1;
        }

        const std::size_t offset = static_cast<std::size_t>(frame) *
            static_cast<std::size_t>(channelCount);
        // One-pole DC blocker ahead of all gain staging: a stream DC offset
        // asymmetrically consumes peak headroom and clicks at boundaries.
        const float rawLeft = samples[offset];
        const double dcInputLeft = std::isfinite(rawLeft) ? static_cast<double>(rawLeft) : 0.0;
        const double dcOutputLeft =
            dcInputLeft - dcXPrev_[0] + dcBlockerR_ * dcYPrev_[0];
        dcXPrev_[0] = dcInputLeft;
        dcYPrev_[0] = std::isfinite(dcOutputLeft) ? dcOutputLeft : 0.0;
        const float rawDryLeft = static_cast<float>(dcYPrev_[0]);
        float equalizedLeft = rawDryLeft * currentPreampGain_ * preampTrimGain_;
        float rawDryRight;
        float equalizedRight;
        if (channelCount == 2) {
            const float rawRight = samples[offset + 1U];
            const double dcInputRight = std::isfinite(rawRight) ? static_cast<double>(rawRight) : 0.0;
            const double dcOutputRight =
                dcInputRight - dcXPrev_[1] + dcBlockerR_ * dcYPrev_[1];
            dcXPrev_[1] = dcInputRight;
            dcYPrev_[1] = std::isfinite(dcOutputRight) ? dcOutputRight : 0.0;
            rawDryRight = static_cast<float>(dcYPrev_[1]);
            equalizedRight = rawDryRight * currentPreampGain_ * preampTrimGain_;
        } else {
            rawDryRight = rawDryLeft;
            equalizedRight = equalizedLeft;
        }
        if (std::abs(currentSubBassDb_) >= 0.005F) {
            equalizedLeft = toneSubShelf_.tick(equalizedLeft, 0);
            if (channelCount == 2) equalizedRight = toneSubShelf_.tick(equalizedRight, 1);
            else equalizedRight = equalizedLeft;
        }
        if (std::abs(currentTiltDb_) >= 0.005F) {
            equalizedLeft = toneTiltHigh_.tick(toneTiltLow_.tick(equalizedLeft, 0), 0);
            if (channelCount == 2) equalizedRight = toneTiltHigh_.tick(toneTiltLow_.tick(equalizedRight, 1), 1);
            else equalizedRight = equalizedLeft;
        }
        if (currentIsoWet_ > 0.0F) {
            const float isoL = isoHighShelf_.tick(isoLowShelf_.tick(equalizedLeft, 0), 0);
            const float isoR = channelCount == 2
                ? isoHighShelf_.tick(isoLowShelf_.tick(equalizedRight, 1), 1)
                : isoL;
            equalizedLeft += (isoL - equalizedLeft) * currentIsoWet_;
            equalizedRight += (isoR - equalizedRight) * currentIsoWet_;
        }
        if (activeEqualizerBands_ != 0U) {
            for (std::size_t band = 0; band < kEqualizerBandCount; ++band) {
                if ((activeEqualizerBands_ & static_cast<std::uint16_t>(1U << band)) == 0U) {
                    continue;
                }
                equalizedLeft = equalizerBands_[band].tick(equalizedLeft, 0);
                if (channelCount == 2) {
                    equalizedRight = equalizerBands_[band].tick(equalizedRight, 1);
                }
            }
            if (channelCount == 1) equalizedRight = equalizedLeft;
        }

        const float dryLeft = equalizedLeft;
        const float dryRight = equalizedRight;

        float outputLeft = dryLeft;
        float outputRight = dryRight;
        if (clarityChainActive_) {
            // Effective wet amount: enable crossfade times the clarity mix.
            // At the default mix of 1.0 this equals currentWet_ exactly.
            const float clarityMix = currentWet_ * currentClarityWet_;
            float wetLeft = subBassHighPass_.tick(dryLeft, 0) * clarityTrimLinear_[0];
            float wetRight = channelCount == 2
                ? subBassHighPass_.tick(dryRight, 1) * clarityTrimLinear_[0]
                : wetLeft;
            wetLeft = bassFoundation_.tick(wetLeft, 0);
            wetRight = channelCount == 2
                ? bassFoundation_.tick(wetRight, 1)
                : wetLeft;
            wetLeft = lowMidSeparation_.tick(wetLeft, 0);
            wetRight = channelCount == 2
                ? lowMidSeparation_.tick(wetRight, 1)
                : wetLeft;
            wetLeft = boxinessControl_.tick(wetLeft, 0);
            wetRight = channelCount == 2
                ? boxinessControl_.tick(wetRight, 1)
                : wetLeft;
            wetLeft = presenceDetail_.tick(wetLeft, 0);
            wetRight = channelCount == 2
                ? presenceDetail_.tick(wetRight, 1)
                : wetLeft;
            wetLeft = airDetail_.tick(wetLeft, 0);
            wetRight = channelCount == 2
                ? airDetail_.tick(wetRight, 1)
                : wetLeft;

            // Harmonic Air Exciter: extracts highs above 6 kHz and generates silky tape-style sheen
            const float exciterInLeft = airExciterFilter_.tick(dryLeft, 0);
            const float exciterInRight = channelCount == 2
                ? airExciterFilter_.tick(dryRight, 1)
                : exciterInLeft;
            const float excitedLeft = exciterInLeft - (exciterInLeft * exciterInLeft * exciterInLeft * 0.25F);
            const float excitedRight = exciterInRight - (exciterInRight * exciterInRight * exciterInRight * 0.25F);
            wetLeft += excitedLeft * clarityExciterAmount_;
            wetRight += excitedRight * clarityExciterAmount_;

            if (channelCount == 2) {
                const float mid = (wetLeft + wetRight) * 0.5F;
                const float rawSide = (wetLeft - wetRight) * 0.5F;
                // Mono-Bass (Anti-Blur): pass side through 130 Hz highpass so bass stays centered mono
                const float sideHigh = monoBassFilter_.tick(rawSide, 0) * clarityTrimLinear_[6];
                const float wideSide = sideHigh * kClarityStereoWidth;
                wetLeft = mid + wideSide;
                wetRight = mid - wideSide;
            }
            wetLeft *= kClarityMakeupGain;
            wetRight *= kClarityMakeupGain;
            // Headphone crossfeed is intentionally not applied globally: on
            // phone speakers and some OEM spatializers it can create phasey,
            // device-dependent coloration that listeners report as distortion.
            outputLeft += (wetLeft - dryLeft) * clarityMix;
            outputRight += (wetRight - dryRight) * clarityMix;
        }

        if (reverbActive) reverb_.process(outputLeft, outputRight);

        // Mid/Side Soundstage Width (skip at neutral 1.0x)
        if (channelCount == 2 && std::abs(currentStereoWidth_ - 1.0F) > 0.0005F) {
            const float mid = (outputLeft + outputRight) * 0.5F;
            const float side = (outputLeft - outputRight) * 0.5F * currentStereoWidth_;
            outputLeft = mid + side;
            outputRight = mid - side;
        }

        // Opt-in Binaural Crossfeed (BS2B Chu Moy / Jan Meier / Speaker ITD 300 us)
        if (crossfeedChainActive_ && channelCount == 2) {
            float cfLeft = outputLeft;
            float cfRight = outputRight;
            crossfeed_.process(cfLeft, cfRight);
            if (cfItdFrames > 0U) {
                const std::size_t rIdx = (cfDelayWrite_ + 256U - cfItdFrames) % 256U;
                const float delL = cfDelayL_[rIdx];
                const float delR = cfDelayR_[rIdx];
                cfDelayL_[cfDelayWrite_] = cfLeft - outputLeft;
                cfDelayR_[cfDelayWrite_] = cfRight - outputRight;
                cfDelayWrite_ = (cfDelayWrite_ + 1U) % 256U;
                cfLeft = outputLeft + delL;
                cfRight = outputRight + delR;
            }
            outputLeft += (cfLeft - outputLeft) * currentCrossfeedWet_;
            outputRight += (cfRight - outputRight) * currentCrossfeedWet_;
        }

        // Harmonic Tube Warmth (even-order waveshaping with running DC removal)
        if (currentTubeWarmth_ > 0.001F) {
            const float drive = currentTubeWarmth_ * 0.22F;
            auto warm = [&](float s, std::size_t ch) noexcept -> float {
                const float shaped = s + drive * (s * s - 0.18F * s * s * s);
                tubeDc_[ch] += (shaped - s - tubeDc_[ch]) * 0.0005F;
                return (shaped - tubeDc_[ch]) * (1.0F / (1.0F + 0.04F * currentTubeWarmth_));
            };
            outputLeft = warm(outputLeft, 0);
            if (channelCount == 2) outputRight = warm(outputRight, 1);
            else outputRight = outputLeft;
        }

        // Channel Routing & Absolute Polarity (0=Stereo, 1=Mono, 2=Left, 3=Right, 4=Swap)
        if (channelCount == 2 && channelMode != 0) {
            const float l = outputLeft;
            const float r = outputRight;
            switch (channelMode) {
                case 1: {
                    const float m = 0.5F * (l + r);
                    outputLeft = m; outputRight = m;
                    break;
                }
                case 2: outputRight = l; break;
                case 3: outputLeft = r; break;
                case 4: outputLeft = r; outputRight = l; break;
                default: break;
            }
        }
        if (polarityInvert) {
            outputLeft = -outputLeft;
            outputRight = -outputRight;
        }

        // Night Mode: gentle 2.5:1 RMS/peak leveling above -18 dBFS + 3 dB makeup
        if (nightChainActive_) {
            const float lvl = std::max(std::abs(outputLeft), std::abs(outputRight));
            const float envCoeff = (lvl > nightEnvelope_) ? nightAttack_ : nightRelease_;
            nightEnvelope_ += (lvl - nightEnvelope_) * envCoeff;
            float nightGain = 1.4125F;
            if (nightEnvelope_ > 0.1259F) {
                nightGain *= std::pow(nightEnvelope_ / 0.1259F, -0.6F);
            }
            outputLeft += (outputLeft * nightGain - outputLeft) * currentNightWet_;
            outputRight += (outputRight * nightGain - outputRight) * currentNightWet_;
        }

        // Loudness-matched A/B compare bypass blend
        if (currentAbDryWet_ > 0.0F) {
            const float abLeft = rawDryLeft * currentAbCompGain_;
            const float abRight = rawDryRight * currentAbCompGain_;
            outputLeft += (abLeft - outputLeft) * currentAbDryWet_;
            outputRight += (abRight - outputRight) * currentAbDryWet_;
        }

        // Fine L/R Channel Balance (pure attenuation to avoid extra clipping)
        outputLeft *= balanceGainL_;
        outputRight *= balanceGainR_;

        // Mastering Chain Stages 1, 2, 10, 11, 13, 15, 18 (de-zippered per sample).
        // Stage 12 (stereo widener) is not re-applied here: the clarity
        // widener above already applies currentStereoWidth_, which
        // setMasteringConfig also stores into (same atomic).
        const float ramp = rampPerFrame_;
        currentReplayGainLinear_ += (targetRgLinear - currentReplayGainLinear_) * ramp;
        currentHeadroomLinear_ += (targetHeadroom - currentHeadroomLinear_) * ramp;
        currentSubBassExciter_ += (targetSubExciter - currentSubBassExciter_) * ramp;
        currentTubeDrive_ += (targetTube - currentTubeDrive_) * ramp;
        currentRoomMix_ += (targetRoom - currentRoomMix_) * ramp;

        outputLeft *= currentReplayGainLinear_ * currentHeadroomLinear_;
        outputRight *= currentReplayGainLinear_ * currentHeadroomLinear_;

        // Stage 10: Psychoacoustic sub-bass harmonic synthesis (< 110 Hz)
        if (currentSubBassExciter_ > 0.0005F) {
            const float subL = subBassLpL_.tick(outputLeft, 0);
            const float subR = channelCount == 2 ? subBassLpR_.tick(outputRight, 1) : subL;
            outputLeft += std::tanh(subL * 2.0F) * currentSubBassExciter_ * 0.35F;
            outputRight += std::tanh(subR * 2.0F) * currentSubBassExciter_ * 0.35F;
        }

        // Stage 11: 3-Band Multiband Soft Compressor (Low < 200 Hz, Mid, High > 3500 Hz)
        if (mbOn && mbAmt > 0.001F) {
            const float lowL = mbLowLpL_.tick(outputLeft, 0);
            const float lowR = channelCount == 2 ? mbLowLpR_.tick(outputRight, 1) : lowL;
            const float highL = mbHighHpL_.tick(outputLeft, 0);
            const float highR = channelCount == 2 ? mbHighHpR_.tick(outputRight, 1) : highL;
            const float midL = outputLeft - lowL - highL;
            const float midR = outputRight - lowR - highR;
            auto compressBand = [mbAmt](float xL, float xR, float& env, float thresh) noexcept -> float {
                const float pk = std::max(std::abs(xL), std::abs(xR));
                env += (pk - env) * (pk > env ? 0.08F : 0.002F);
                if (env <= thresh) return 1.0F;
                const float over = env - thresh;
                const float target = thresh + over / (1.0F + 2.5F * mbAmt);
                return target / std::max(env, 1e-6F);
            };
            const float gLow = compressBand(lowL, lowR, mbEnv_[0], 0.45F);
            const float gMid = compressBand(midL, midR, mbEnv_[1], 0.40F);
            const float gHigh = compressBand(highL, highR, mbEnv_[2], 0.35F);
            outputLeft = lowL * gLow + midL * gMid + highL * gHigh;
            outputRight = lowR * gLow + midR * gMid + highR * gHigh;
        }

        // Stage 13: Tube Soft Saturation (even + odd warm harmonic curve)
        if (currentTubeDrive_ > 0.001F) {
            const float drive = 1.0F + currentTubeDrive_ * 1.8F;
            auto tubeCurve = [drive, mix = currentTubeDrive_](float x) noexcept -> float {
                const float driven = x * drive;
                const float sat = std::tanh(driven + 0.08F * driven * driven) / std::tanh(drive);
                return x + (sat - x) * mix;
            };
            outputLeft = tubeCurve(outputLeft);
            outputRight = tubeCurve(outputRight);
        }

        // Stage 15: Pre-allocated Room Reverb / Early Reflections
        if (currentRoomMix_ > 0.001F) {
            const std::size_t tap1 = (roomWriteIdx_ + kRoomDelayLen - 521U) % kRoomDelayLen;
            const std::size_t tap2 = (roomWriteIdx_ + kRoomDelayLen - 1187U) % kRoomDelayLen;
            const std::size_t tap3 = (roomWriteIdx_ + kRoomDelayLen - 2311U) % kRoomDelayLen;
            const float revL = (roomDelayR_[tap1] * 0.5F + roomDelayL_[tap2] * 0.35F - roomDelayR_[tap3] * 0.25F);
            const float revR = (roomDelayL_[tap1] * 0.5F + roomDelayR_[tap2] * 0.35F - roomDelayL_[tap3] * 0.25F);
            roomDelayL_[roomWriteIdx_] = outputLeft + revL * 0.28F;
            roomDelayR_[roomWriteIdx_] = outputRight + revR * 0.28F;
            roomWriteIdx_ = (roomWriteIdx_ + 1U) % kRoomDelayLen;
            outputLeft += revL * currentRoomMix_;
            outputRight += revR * currentRoomMix_;
        }

        // Stage 18: 4x Oversampled True-Peak Limiter capped at -1.0 dBTP (0.89125094F)
        if (tpOn) {
            constexpr float kTruePeakCeiling = 0.89125094F; // -1.0 dBTP
            auto estimate4xPeak = [](float x0, float x1, float x2) noexcept -> float {
                float m = std::max(std::abs(x1), std::abs(x2));
                const float dx = x2 - x1;
                const float d2 = (x2 - 2.0F * x1 + x0) * 0.5F;
                for (int k = 1; k <= 3; ++k) {
                    const float t = static_cast<float>(k) * 0.25F;
                    const float interp = x1 + t * dx - t * (1.0F - t) * d2;
                    m = std::max(m, std::abs(interp));
                }
                return m;
            };
            const float tpL = estimate4xPeak(prevTpSampleL_[0], prevTpSampleL_[1], outputLeft);
            const float tpR = estimate4xPeak(prevTpSampleR_[0], prevTpSampleR_[1], outputRight);
            prevTpSampleL_[0] = prevTpSampleL_[1]; prevTpSampleL_[1] = outputLeft;
            prevTpSampleR_[0] = prevTpSampleR_[1]; prevTpSampleR_[1] = outputRight;
            const float tpMax = std::max(tpL, tpR);
            const double reqTp = tpMax > kTruePeakCeiling ? static_cast<double>(kTruePeakCeiling / tpMax) : 1.0;
            if (reqTp < truePeakGain_) {
                truePeakGain_ = reqTp;
            } else {
                // Track in double so ULP rounding near 1.0 never stalls release.
                truePeakGain_ += (1.0 - truePeakGain_) * limiterRelease_;
                if (1.0 - truePeakGain_ < 0.00001) truePeakGain_ = 1.0;
            }
            const float tpGain = static_cast<float>(truePeakGain_);
            outputLeft *= tpGain;
            outputRight *= tpGain;
        }

        // 4x Oversampled True-Peak estimation (Catmull-Rom inter-sample check)
        auto truePeak4x = [](const std::array<float, 3>& prev, float y3) noexcept -> float {
            const float y0 = prev[0];
            const float y1 = prev[1];
            const float y2 = prev[2];
            float peakVal = std::abs(y3);
            const float a = -0.5F * y0 + 1.5F * y1 - 1.5F * y2 + 0.5F * y3;
            const float b = y0 - 2.5F * y1 + 2.0F * y2 - 0.5F * y3;
            const float c = -0.5F * y0 + 0.5F * y2;
            const float d = y1;
            for (const float t : {0.25F, 0.50F, 0.75F}) {
                const float interp = ((a * t + b) * t + c) * t + d;
                peakVal = std::max(peakVal, std::abs(interp));
            }
            return peakVal;
        };
        const float samplePeak = std::max(std::abs(outputLeft), std::abs(outputRight));
        float peak = samplePeak;
        if (protectionRequired) {
            const float tpL = truePeak4x(prevOutL_, outputLeft);
            const float tpR = channelCount == 2 ? truePeak4x(prevOutR_, outputRight) : tpL;
            prevOutL_[0] = prevOutL_[1]; prevOutL_[1] = prevOutL_[2]; prevOutL_[2] = outputLeft;
            prevOutR_[0] = prevOutR_[1]; prevOutR_[1] = prevOutR_[2]; prevOutR_[2] = outputRight;
            peak = std::max({samplePeak, tpL, tpR});
        }
        // Envelope true-peak limiter for extreme overloads (> 1.05 true-peak)
        constexpr float kLimiterEngageThreshold = 1.05F;
        const double requiredLimiterGain = protectionRequired && peak > kLimiterEngageThreshold
            ? static_cast<double>(kLimiterEngageThreshold / peak)
            : 1.0;
        if (requiredLimiterGain < limiterGain_) {
            limiterGain_ = requiredLimiterGain;
        } else {
            // Track in double so float32 ULP rounding near 1.0F never stalls
            // limiterGain_ (at 48 kHz, (1 - 0.999785) * 1.39e-4 < 0.5 ulp).
            limiterGain_ += (1.0 - limiterGain_) * limiterRelease_;
            if (1.0 - limiterGain_ < 0.00001) limiterGain_ = 1.0;
        }
        float finalGain = static_cast<float>(limiterGain_);
        if (microFadePosition_ < microFadeFrameCount_) {
            const double phase = kPi * static_cast<double>(microFadePosition_ + 1) /
                static_cast<double>(microFadeFrameCount_);
            finalGain *= static_cast<float>(0.5 * (1.0 - std::cos(phase)));
            ++microFadePosition_;
        }
        outputLeft *= finalGain;
        outputRight *= finalGain;
        if (protectionRequired) {
            auto softSaturate = [](float x) noexcept -> float {
                const float absX = std::abs(x);
                if (absX <= kSoftKneeThreshold) return x;
                constexpr float range = kOutputCeiling - kSoftKneeThreshold;
                const float excess = absX - kSoftKneeThreshold;
                const float ratio = std::tanh(excess / range);
                const float saturated = kSoftKneeThreshold + range * ratio;
                return x >= 0.0F ? saturated : -saturated;
            };
            outputLeft = softSaturate(outputLeft);
            outputRight = softSaturate(outputRight);
        }
        outputLeft = std::isfinite(outputLeft)
            ? std::clamp(outputLeft, -kOutputCeiling, kOutputCeiling)
            : 0.0F;
        outputRight = std::isfinite(outputRight)
            ? std::clamp(outputRight, -kOutputCeiling, kOutputCeiling)
            : 0.0F;
        samples[offset] = outputLeft;
        if (channelCount == 2) samples[offset + 1U] = outputRight;
    }
    for (std::size_t ch = 0; ch < dcXPrev_.size(); ++ch) {
        if (!std::isfinite(dcXPrev_[ch]) || !std::isfinite(dcYPrev_[ch])) {
            dcXPrev_[ch] = 0.0;
            dcYPrev_[ch] = 0.0;
        } else if (std::abs(dcYPrev_[ch]) < 1.0e-20) {
            dcYPrev_[ch] = 0.0;
        }
    }
    if (!std::isfinite(limiterGain_)) limiterGain_ = 1.0;
    if (!std::isfinite(currentPreampGain_)) currentPreampGain_ = 1.0F;
    crossfeed_.settle();
    for (auto& band : equalizerBands_) band.settle();
    for (Biquad* filter : {&subBassHighPass_, &bassFoundation_, &lowMidSeparation_, &boxinessControl_,
             &presenceDetail_, &airDetail_, &monoBassFilter_, &airExciterFilter_,
             &toneSubShelf_, &toneTiltLow_, &toneTiltHigh_, &isoLowShelf_, &isoHighShelf_}) {
        filter->settle();
    }

    if (target == 0.0F && currentWet_ == 0.0F && clarityChainActive_) {
        // Once bypass has fully crossfaded, stop burning CPU on a result that
        // is multiplied by zero. The next enable starts from clean state.
        subBassHighPass_.clear();
        bassFoundation_.clear();
        lowMidSeparation_.clear();
        boxinessControl_.clear();
        presenceDetail_.clear();
        airDetail_.clear();
        clarityChainActive_ = false;
    }
    if (crossfeedTarget == 0.0F && currentCrossfeedWet_ == 0.0F && crossfeedChainActive_) {
        crossfeed_.clear();
        crossfeedChainActive_ = false;
    }
    if (nightTarget == 0.0F && currentNightWet_ == 0.0F && nightChainActive_) {
        nightEnvelope_ = 0.0F;
        nightChainActive_ = false;
    }
    vdc_.process(samples, frameCount, channelCount);
    linearPhaseGeq_.process(samples, frameCount, channelCount);
    dynamicEq_.process(samples, frameCount, channelCount);
    iso226_.process(samples, frameCount, channelCount);
    convolver_.process(samples, frameCount, channelCount);
    tubeTape_.process(samples, frameCount, channelCount);
    subBass_.process(samples, frameCount, channelCount);
    spectrumExciter_.process(samples, frameCount, channelCount);
    multibandComp_.process(samples, frameCount, channelCount);
    fetComp_.process(samples, frameCount, channelCount);
    transientShaper_.process(samples, frameCount, channelCount);
    // Placement transform: runs on the finished tonal balance, before the
    // world-static room tail (RFC §2.2).
    if (spatialTargeted || spatialChainActive_) runSpatial8d();
    roomReverb_.process(samples, frameCount, channelCount);
    stereoEcho_.process(samples, frameCount, channelCount);
    voiceAndPan_.process(samples, frameCount, channelCount);
    liveprog_.process(samples, frameCount, channelCount);
    dynamicAgc_.process(samples, frameCount, channelCount);
    truePeakLimiter_.process(samples, frameCount, channelCount);
    if (channelCount == 2) {
        spatialCore_.process(samples, frameCount, channelCount, sharedSpatialParams(), sharedSpatialTelemetry());
    }
    graph_.recordNodeMetrics(DspNodeType::kParametricEq, 0.0f, linearPhaseGeq_.latencySamples());
    graph_.recordNodeMetrics(DspNodeType::kLimiter, 0.0f, truePeakLimiter_.latencySamples());
    smoothVolume_.process(samples, frameCount, channelCount);
    const float legacyGrDb = -20.0F * std::log10(std::max(static_cast<float>(limiterGain_), 1.0e-4F));
    const float reductionDb = std::max(legacyGrDb, truePeakLimiter_.gainReductionDb());
    graph_.sanitizeAndMeterOutput(samples, frameCount, channelCount, inputPeakLinear, reductionDb, false);
    if (telemetryRequested) {
        updateTelemetry(samples, frameCount, channelCount, reductionDb);
    }
}

spatial::SpatialParamBlock& sharedSpatialParams() noexcept {
    static spatial::SpatialParamBlock instance;
    return instance;
}

spatial::SpatialTelemetry& sharedSpatialTelemetry() noexcept {
    static spatial::SpatialTelemetry instance;
    return instance;
}

bool loadSharedSofaBytes(const uint8_t* data, int32_t sizeBytes) noexcept {
    std::lock_guard<std::mutex> registryLock(clarityRegistryMutex());
    bool anyLoaded = false;
    int32_t maxGridCount = 0;
    for (auto* instance : clarityRegistry()) {
        if (instance != nullptr && instance->spatialCore().loadSofaBytes(data, sizeBytes)) {
            anyLoaded = true;
            maxGridCount = std::max(maxGridCount, instance->spatialCore().sofaGridCount());
        }
    }
    if (anyLoaded) {
        sharedSpatialTelemetry().sofaGridCount.store(maxGridCount, std::memory_order_relaxed);
        sharedSpatialTelemetry().pinnaFallbackActive.store(maxGridCount < 12, std::memory_order_relaxed);
    }
    return anyLoaded;
}

void unloadSharedSofa() noexcept {
    std::lock_guard<std::mutex> registryLock(clarityRegistryMutex());
    for (auto* instance : clarityRegistry()) {
        if (instance != nullptr) instance->spatialCore().unloadSofa();
    }
    sharedSpatialTelemetry().sofaGridCount.store(0, std::memory_order_relaxed);
    sharedSpatialTelemetry().pinnaFallbackActive.store(true, std::memory_order_relaxed);
}

DspProcessor::Biquad DspProcessor::Biquad::lowPass(
    double sampleRate,
    double frequency,
    double q) noexcept {
    Biquad filter;
    const double omega = 2.0 * kPi * safeFrequency(sampleRate, frequency) / sampleRate;
    const double cosine = std::cos(omega);
    const double alpha = std::sin(omega) / (2.0 * std::max(q, 0.01));
    const double a0 = 1.0 + alpha;
    filter.b0 = ((1.0 - cosine) * 0.5) / a0;
    filter.b1 = (1.0 - cosine) / a0;
    filter.b2 = filter.b0;
    filter.a1 = (-2.0 * cosine) / a0;
    filter.a2 = (1.0 - alpha) / a0;
    return filter;
}

DspProcessor::Biquad DspProcessor::Biquad::bandPass(
    double sampleRate,
    double frequency,
    double q) noexcept {
    Biquad filter;
    const double omega = 2.0 * kPi * safeFrequency(sampleRate, frequency) / sampleRate;
    const double cosine = std::cos(omega);
    const double alpha = std::sin(omega) / (2.0 * std::max(q, 0.01));
    const double a0 = 1.0 + alpha;
    filter.b0 = alpha / a0;
    filter.b1 = 0.0;
    filter.b2 = -alpha / a0;
    filter.a1 = (-2.0 * cosine) / a0;
    filter.a2 = (1.0 - alpha) / a0;
    return filter;
}

DspProcessor::Biquad DspProcessor::Biquad::highPass(
    double sampleRate,
    double frequency,
    double q) noexcept {
    Biquad filter;
    const double omega = 2.0 * kPi * safeFrequency(sampleRate, frequency) / sampleRate;
    const double cosine = std::cos(omega);
    const double alpha = std::sin(omega) / (2.0 * std::max(q, 0.01));
    const double a0 = 1.0 + alpha;
    filter.b0 = ((1.0 + cosine) * 0.5) / a0;
    filter.b1 = -(1.0 + cosine) / a0;
    filter.b2 = filter.b0;
    filter.a1 = (-2.0 * cosine) / a0;
    filter.a2 = (1.0 - alpha) / a0;
    return filter;
}

DspProcessor::Biquad DspProcessor::Biquad::peaking(
    double sampleRate,
    double frequency,
    double q,
    double gainDb) noexcept {
    Biquad filter;
    const double omega = 2.0 * kPi * safeFrequency(sampleRate, frequency) / sampleRate;
    const double cosine = std::cos(omega);
    const double alpha = std::sin(omega) / (2.0 * std::max(q, 0.01));
    const double amplitude = std::pow(10.0, gainDb / 40.0);
    const double a0 = 1.0 + alpha / amplitude;
    filter.b0 = (1.0 + alpha * amplitude) / a0;
    filter.b1 = (-2.0 * cosine) / a0;
    filter.b2 = (1.0 - alpha * amplitude) / a0;
    filter.a1 = filter.b1;
    filter.a2 = (1.0 - alpha / amplitude) / a0;
    return filter;
}

DspProcessor::Biquad DspProcessor::Biquad::lowShelf(
    double sampleRate,
    double frequency,
    double slope,
    double gainDb) noexcept {
    Biquad filter;
    const double omega = 2.0 * kPi * safeFrequency(sampleRate, frequency) / sampleRate;
    const double cosine = std::cos(omega);
    const double sine = std::sin(omega);
    const double amplitude = std::pow(10.0, gainDb / 40.0);
    const double safeSlope = std::clamp(slope, 0.1, 1.0);
    const double alpha = (sine * 0.5) * std::sqrt(
        (amplitude + 1.0 / amplitude) * (1.0 / safeSlope - 1.0) + 2.0);
    const double beta = 2.0 * std::sqrt(amplitude) * alpha;
    const double a0 = (amplitude + 1.0) + (amplitude - 1.0) * cosine + beta;
    filter.b0 = amplitude * ((amplitude + 1.0) - (amplitude - 1.0) * cosine + beta) / a0;
    filter.b1 = 2.0 * amplitude * ((amplitude - 1.0) - (amplitude + 1.0) * cosine) / a0;
    filter.b2 = amplitude * ((amplitude + 1.0) - (amplitude - 1.0) * cosine - beta) / a0;
    filter.a1 = -2.0 * ((amplitude - 1.0) + (amplitude + 1.0) * cosine) / a0;
    filter.a2 = ((amplitude + 1.0) + (amplitude - 1.0) * cosine - beta) / a0;
    return filter;
}

DspProcessor::Biquad DspProcessor::Biquad::highShelf(
    double sampleRate,
    double frequency,
    double slope,
    double gainDb) noexcept {
    Biquad filter;
    const double omega = 2.0 * kPi * safeFrequency(sampleRate, frequency) / sampleRate;
    const double cosine = std::cos(omega);
    const double sine = std::sin(omega);
    const double amplitude = std::pow(10.0, gainDb / 40.0);
    const double safeSlope = std::clamp(slope, 0.1, 1.0);
    const double alpha = (sine * 0.5) * std::sqrt(
        (amplitude + 1.0 / amplitude) * (1.0 / safeSlope - 1.0) + 2.0);
    const double beta = 2.0 * std::sqrt(amplitude) * alpha;
    const double a0 =
        (amplitude + 1.0) - (amplitude - 1.0) * cosine + beta;
    filter.b0 = amplitude *
        ((amplitude + 1.0) + (amplitude - 1.0) * cosine + beta) / a0;
    filter.b1 = -2.0 * amplitude *
        ((amplitude - 1.0) + (amplitude + 1.0) * cosine) / a0;
    filter.b2 = amplitude *
        ((amplitude + 1.0) + (amplitude - 1.0) * cosine - beta) / a0;
    filter.a1 = 2.0 *
        ((amplitude - 1.0) - (amplitude + 1.0) * cosine) / a0;
    filter.a2 =
        ((amplitude + 1.0) - (amplitude - 1.0) * cosine - beta) / a0;
    return filter;
}

void DspProcessor::Biquad::setPeaking(
    double sampleRate,
    double frequency,
    double q,
    double gainDb) noexcept {
    const Biquad coefficients = peaking(sampleRate, frequency, q, gainDb);
    b0 = coefficients.b0;
    b1 = coefficients.b1;
    b2 = coefficients.b2;
    a1 = coefficients.a1;
    a2 = coefficients.a2;
}

void DspProcessor::Biquad::setLowShelf(
    double sampleRate,
    double frequency,
    double slope,
    double gainDb) noexcept {
    const Biquad coefficients = lowShelf(sampleRate, frequency, slope, gainDb);
    b0 = coefficients.b0;
    b1 = coefficients.b1;
    b2 = coefficients.b2;
    a1 = coefficients.a1;
    a2 = coefficients.a2;
}

void DspProcessor::Biquad::setHighShelf(
    double sampleRate,
    double frequency,
    double slope,
    double gainDb) noexcept {
    const Biquad coefficients = highShelf(sampleRate, frequency, slope, gainDb);
    b0 = coefficients.b0;
    b1 = coefficients.b1;
    b2 = coefficients.b2;
    a1 = coefficients.a1;
    a2 = coefficients.a2;
}

double DspProcessor::Biquad::magnitude(double sampleRate, double frequency) const noexcept {
    const double omega = 2.0 * kPi * safeFrequency(sampleRate, frequency) / sampleRate;
    const double cosine = std::cos(omega);
    const double sine = std::sin(omega);
    const double cosine2 = std::cos(2.0 * omega);
    const double sine2 = std::sin(2.0 * omega);
    const double numeratorReal = b0 + b1 * cosine + b2 * cosine2;
    const double numeratorImaginary = -b1 * sine - b2 * sine2;
    const double denominatorReal = 1.0 + a1 * cosine + a2 * cosine2;
    const double denominatorImaginary = -a1 * sine - a2 * sine2;
    const double numeratorPower = numeratorReal * numeratorReal +
        numeratorImaginary * numeratorImaginary;
    const double denominatorPower = denominatorReal * denominatorReal +
        denominatorImaginary * denominatorImaginary;
    return std::sqrt(numeratorPower / std::max(denominatorPower, 1.0e-24));
}

void DspProcessor::Crossfeed::configure(
    double sampleRate,
    double cutoffHz,
    double levelDb) noexcept {
    // Reference BS2B topology: complementary single-pole low-pass crossfeed
    // and high-boost direct path. 700 Hz / 4.5 dB is Bauer's default profile.
    const double frequencyLow = safeFrequency(sampleRate, cutoffHz);
    const double feedLevel = std::abs(levelDb);
    const double gainDbLow = feedLevel * (-5.0 / 6.0) - 3.0;
    const double gainDbHigh = feedLevel / 6.0 - 3.0;
    const double gainLow = std::pow(10.0, gainDbLow / 20.0);
    const double gainHigh = 1.0 - std::pow(10.0, gainDbHigh / 20.0);
    const double frequencyHigh = frequencyLow * std::pow(
        2.0,
        (gainDbLow - 20.0 * std::log10(gainHigh)) / 12.0);

    const double xLow = std::exp(-2.0 * kPi * frequencyLow / sampleRate);
    b1Low = xLow;
    a0Low = gainLow * (1.0 - xLow);

    const double xHigh = std::exp(
        -2.0 * kPi * safeFrequency(sampleRate, frequencyHigh) / sampleRate);
    b1High = xHigh;
    a0High = 1.0 - gainHigh * (1.0 - xHigh);
    a1High = -xHigh;
    gain = 1.0 / (1.0 - gainHigh + gainLow);
    clear();
}

}  // namespace lastwave::audio
