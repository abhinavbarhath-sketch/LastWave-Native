#include "SpatialDspCore.h"

#include <algorithm>
#include <chrono>
#include <cmath>

namespace lastwave::audio::spatial {

namespace {
constexpr double kPi = 3.14159265358979323846;
constexpr double kTwoPi = 2.0 * kPi;
constexpr float kRadToDeg = 57.29577951308232f;
constexpr float kDegToRad = 0.017453292519943295f;

inline float sanitizeFloat(float v, float fallback = 0.0f) noexcept {
    return std::isfinite(v) ? v : fallback;
}

inline float wrapAngle180(float deg) noexcept {
    float r = std::fmod(deg + 180.0f, 360.0f);
    if (r < 0.0f) r += 360.0f;
    return r - 180.0f;
}

inline float readDelayHermite(const float* buf, int32_t writeIdx, float delaySamples) noexcept {
    const float clamped = std::clamp(delaySamples, 1.0f, static_cast<float>(SpatialDspCore::kMaxDelaySamples - 4));
    const int32_t intDelay = static_cast<int32_t>(clamped);
    const float frac = clamped - static_cast<float>(intDelay);
    const int32_t mask = SpatialDspCore::kMaxDelaySamples - 1;

    const float y0 = buf[(writeIdx - intDelay + 1 + SpatialDspCore::kMaxDelaySamples) & mask];
    const float y1 = buf[(writeIdx - intDelay + SpatialDspCore::kMaxDelaySamples) & mask];
    const float y2 = buf[(writeIdx - intDelay - 1 + SpatialDspCore::kMaxDelaySamples) & mask];
    const float y3 = buf[(writeIdx - intDelay - 2 + SpatialDspCore::kMaxDelaySamples) & mask];

    const float c0 = y1;
    const float c1 = 0.5f * (y2 - y0);
    const float c2 = y0 - 2.5f * y1 + 2.0f * y2 - 0.5f * y3;
    const float c3 = 0.5f * (y3 - y0) + 1.5f * (y1 - y2);
    return ((c3 * frac + c2) * frac + c1) * frac + c0;
}

inline void quaternionToEulerDeg(float w, float x, float y, float z, float& yawDeg, float& pitchDeg, float& rollDeg) noexcept {
    const float norm = std::sqrt(w * w + x * x + y * y + z * z);
    if (norm < 1e-6f) {
        yawDeg = pitchDeg = rollDeg = 0.0f;
        return;
    }
    w /= norm; x /= norm; y /= norm; z /= norm;

    const float sinr = 2.0f * (w * x + y * z);
    const float cosr = 1.0f - 2.0f * (x * x + y * y);
    rollDeg = std::atan2(sinr, cosr) * kRadToDeg;

    const float sinp = std::clamp(2.0f * (w * y - z * x), -1.0f, 1.0f);
    pitchDeg = std::asin(sinp) * kRadToDeg;

    const float siny = 2.0f * (w * z + x * y);
    const float cosy = 1.0f - 2.0f * (y * y + z * z);
    yawDeg = std::atan2(siny, cosy) * kRadToDeg;
}
} // namespace

void SpatialDspCore::DoubleBiquad::setLowPass(double sr, double freqHz, double q) noexcept {
    const double f = std::clamp(freqHz, 20.0, sr * 0.45);
    const double w0 = kTwoPi * f / sr;
    const double cosw = std::cos(w0);
    const double alpha = std::sin(w0) / (2.0 * std::max(0.1, q));
    const double a0 = 1.0 + alpha;
    b0 = ((1.0 - cosw) * 0.5) / a0;
    b1 = (1.0 - cosw) / a0;
    b2 = b0;
    a1 = (-2.0 * cosw) / a0;
    a2 = (1.0 - alpha) / a0;
}

void SpatialDspCore::DoubleBiquad::setHighPass(double sr, double freqHz, double q) noexcept {
    const double f = std::clamp(freqHz, 20.0, sr * 0.45);
    const double w0 = kTwoPi * f / sr;
    const double cosw = std::cos(w0);
    const double alpha = std::sin(w0) / (2.0 * std::max(0.1, q));
    const double a0 = 1.0 + alpha;
    b0 = ((1.0 + cosw) * 0.5) / a0;
    b1 = -(1.0 + cosw) / a0;
    b2 = b0;
    a1 = (-2.0 * cosw) / a0;
    a2 = (1.0 - alpha) / a0;
}

void SpatialDspCore::DoubleBiquad::setPeaking(double sr, double freqHz, double q, double gainDb) noexcept {
    const double f = std::clamp(freqHz, 20.0, sr * 0.45);
    const double a = std::pow(10.0, std::clamp(gainDb, -12.0, 12.0) / 40.0);
    const double w0 = kTwoPi * f / sr;
    const double cosw = std::cos(w0);
    const double alpha = std::sin(w0) / (2.0 * std::max(0.1, q));
    const double a0 = 1.0 + alpha / a;
    b0 = (1.0 + alpha * a) / a0;
    b1 = (-2.0 * cosw) / a0;
    b2 = (1.0 - alpha * a) / a0;
    a1 = (-2.0 * cosw) / a0;
    a2 = (1.0 - alpha / a) / a0;
}

SpatialDspCore::SpatialDspCore() noexcept {
    configure(48000.0);
}

void SpatialDspCore::configure(double sampleRate) noexcept {
    sampleRate_ = std::clamp(sampleRate, 8000.0, 384000.0);
    sofaConvolver_.configure(sampleRate_);
    currentBassMonoHz_ = -1;
    updateBassMonoCoeffs(120);
    updateAirAndPinnaFilters(18000.0f, 0.0f);
    reset();
}

void SpatialDspCore::reset() noexcept {
    lpL1_.reset(); lpL2_.reset(); lpR1_.reset(); lpR2_.reset();
    hpL1_.reset(); hpL2_.reset(); hpR1_.reset(); hpR2_.reset();
    airLpfL_.reset(); airLpfR_.reset();
    pinnaEqL_.reset(); pinnaEqR_.reset();
    lastAirCutoffHz_ = -1.0f;
    lastPinnaPhiDeg_ = 999.0f;
    sofaConvolver_.reset();

    smoothedPanL_ = 0.7071f;
    smoothedPanR_ = 0.7071f;
    smoothedDistGain_ = 0.8333f;
    smoothedCoreMix_ = 0.55f;
    smoothedRoomWet_ = 0.0f;

    dopplerBufL_.fill(0.0f);
    dopplerBufR_.fill(0.0f);
    dopplerWriteIdx_ = 0;
    dopplerDelaySamples_ = 64.0f;

    earlyBufL_.fill(0.0f);
    earlyBufR_.fill(0.0f);
    earlyWriteIdx_ = 0;

    for (auto& line : fdnBuf_) line.fill(0.0f);
    fdnWriteIdx_.fill(0);
    fdnLpState_.fill(0.0f);

    corrNum_ = 0.0;
    corrDenL_ = 1e-9;
    corrDenR_ = 1e-9;
    autoGuardWidthScale_ = 1.0f;
    limiterEnv_ = 0.0f;
    transientEnv_ = 0.0;
}

void SpatialDspCore::updateBassMonoCoeffs(int32_t hz) noexcept {
    if (hz == currentBassMonoHz_) return;
    currentBassMonoHz_ = hz;
    if (hz <= 0) return;
    constexpr double kButterQ = 0.7071067811865476;
    const double f = static_cast<double>(hz);
    lpL1_.setLowPass(sampleRate_, f, kButterQ);
    lpL2_.setLowPass(sampleRate_, f, kButterQ);
    lpR1_.setLowPass(sampleRate_, f, kButterQ);
    lpR2_.setLowPass(sampleRate_, f, kButterQ);
    hpL1_.setHighPass(sampleRate_, f, kButterQ);
    hpL2_.setHighPass(sampleRate_, f, kButterQ);
    hpR1_.setHighPass(sampleRate_, f, kButterQ);
    hpR2_.setHighPass(sampleRate_, f, kButterQ);
}

void SpatialDspCore::updateAirAndPinnaFilters(float airCutoffHz, float phiDeg) noexcept {
    // Only refresh biquad coefficients on meaningful changes to avoid per-block
    // phase steps / metallic chatter in the ear-sensitive 6-9 kHz band.
    if (std::abs(airCutoffHz - lastAirCutoffHz_) >= 50.0f) {
        lastAirCutoffHz_ = airCutoffHz;
        airLpfL_.setLowPass(sampleRate_, static_cast<double>(airCutoffHz), 0.7071);
        airLpfR_.setLowPass(sampleRate_, static_cast<double>(airCutoffHz), 0.7071);
    }

    if (std::abs(phiDeg - lastPinnaPhiDeg_) >= 1.0f) {
        lastPinnaPhiDeg_ = phiDeg;
        // Gentle elevation-coupled pinna-notch (6.5 - 9.5 kHz) when vertical HRTF is sparse
        const float normElev = std::clamp((phiDeg + 40.0f) / 130.0f, 0.0f, 1.0f);
        const double notchFreq = 6500.0 + 3000.0 * static_cast<double>(normElev);
        const double notchGainDb = -3.0 * static_cast<double>(std::abs(phiDeg) / 90.0f);
        pinnaEqL_.setPeaking(sampleRate_, notchFreq, 1.6, notchGainDb);
        pinnaEqR_.setPeaking(sampleRate_, notchFreq, 1.6, notchGainDb);
    }
}

void SpatialDspCore::process(
    float* interleavedStereo,
    int32_t frameCount,
    int32_t channelCount,
    const SpatialParamBlock& params,
    SpatialTelemetry& telemetry) noexcept {
    if (interleavedStereo == nullptr || frameCount <= 0 || channelCount < 2) {
        return;
    }

    const auto startTime = std::chrono::steady_clock::now();
    const bool bitPerfect = params.bitPerfectBypass.load(std::memory_order_acquire);
    const int32_t modeRaw = params.trajectoryMode.load(std::memory_order_acquire);
    const auto mode = static_cast<TrajectoryMode>(modeRaw);
    const bool active = params.enabled.load(std::memory_order_acquire) &&
        !bitPerfect &&
        mode != TrajectoryMode::OFF;

    telemetry.bypassedBitPerfect.store(bitPerfect, std::memory_order_relaxed);
    telemetry.sampleRateHz.store(static_cast<int32_t>(sampleRate_), std::memory_order_relaxed);

    const float targetWet = active ? std::clamp(params.intensityClamp.load(std::memory_order_relaxed), 0.0f, 1.0f) : 0.0f;

    // Fast path when fully bypassed and smoothed wet has reached zero
    if (!active && smoothedWet_ < 1e-4f) {
        double cNum = corrNum_, cDenL = corrDenL_, cDenR = corrDenR_;
        for (int32_t i = 0; i < frameCount; ++i) {
            const float l = sanitizeFloat(interleavedStereo[i * channelCount]);
            const float r = sanitizeFloat(interleavedStereo[i * channelCount + 1]);
            cNum = 0.999 * cNum + 0.001 * static_cast<double>(l) * static_cast<double>(r);
            cDenL = 0.999 * cDenL + 0.001 * static_cast<double>(l) * static_cast<double>(l);
            cDenR = 0.999 * cDenR + 0.001 * static_cast<double>(r) * static_cast<double>(r);
        }
        corrNum_ = cNum; corrDenL_ = cDenL; corrDenR_ = cDenR;
        const double denom = std::sqrt(std::max(1e-12, cDenL * cDenR));
        telemetry.correlation.store(static_cast<float>(std::clamp(cNum / denom, -1.0, 1.0)), std::memory_order_relaxed);
        telemetry.limiterGrDb.store(0.0f, std::memory_order_relaxed);
        telemetry.cpuLoadPercent.store(0.0f, std::memory_order_relaxed);
        // Report the idle front-center position while bypassed so the UI
        // visibly returns to rest instead of freezing the last orbit pose.
        smoothedYawDeg_ *= 0.9f;
        smoothedPitchDeg_ *= 0.9f;
        smoothedRollDeg_ *= 0.9f;
        telemetry.thetaDeg.store(0.0f, std::memory_order_relaxed);
        telemetry.phiDeg.store(0.0f, std::memory_order_relaxed);
        telemetry.radius.store(std::clamp(params.virtualRadius.load(std::memory_order_relaxed), 0.2f, 3.0f), std::memory_order_relaxed);
        telemetry.headYawDeg.store(smoothedYawDeg_, std::memory_order_relaxed);
        telemetry.headPitchDeg.store(smoothedPitchDeg_, std::memory_order_relaxed);
        telemetry.headRollDeg.store(smoothedRollDeg_, std::memory_order_relaxed);
        return;
    }

    // Read atomic parameters once per block
    const int32_t bassMonoHz = params.bassMonoHz.load(std::memory_order_relaxed);
    updateBassMonoCoeffs(bassMonoHz);

    const float speedHz = std::clamp(params.speedHz.load(std::memory_order_relaxed), 0.01f, 2.0f);
    const float elevRange = std::clamp(params.elevationRangeDeg.load(std::memory_order_relaxed), 0.0f, 90.0f);
    const float manualTheta = wrapAngle180(params.manualThetaDeg.load(std::memory_order_relaxed));
    const float manualPhi = std::clamp(params.manualPhiDeg.load(std::memory_order_relaxed), -40.0f, 90.0f);
    const float targetRadius = std::clamp(params.virtualRadius.load(std::memory_order_relaxed), 0.2f, 3.0f);
    const bool anchoredCore = params.anchoredCoreEnabled.load(std::memory_order_relaxed);
    const float centerAnchorMix = std::clamp(params.centerAnchorMix.load(std::memory_order_relaxed), 0.0f, 1.0f);
    const float transientPin = std::clamp(params.transientPinStrength.load(std::memory_order_relaxed), 0.0f, 1.0f);

    const auto roomPreset = static_cast<RoomPreset>(params.roomPreset.load(std::memory_order_relaxed));
    const float earlyMix = std::clamp(params.earlyMix.load(std::memory_order_relaxed), 0.0f, 1.0f);
    const float lateDecay = std::clamp(params.lateDecay.load(std::memory_order_relaxed), 0.0f, 0.85f);
    const float airAmount = std::clamp(params.airAbsorptionAmount.load(std::memory_order_relaxed), 0.0f, 1.0f);
    const bool dopplerOn = params.dopplerEnabled.load(std::memory_order_relaxed);

    const auto busMode = static_cast<BusMode>(params.busMode.load(std::memory_order_relaxed));
    const float requestedWidth = std::clamp(params.msWidth.load(std::memory_order_relaxed), 0.0f, 1.8f);
    const float haasMs = std::clamp(params.haasDecorrelationMs.load(std::memory_order_relaxed), 0.0f, 8.0f);
    const bool autoPhaseGuard = params.autoPhaseGuard.load(std::memory_order_relaxed);

    // Head-tracking update
    const bool htEnabled = params.headTrackingEnabled.load(std::memory_order_relaxed);
    const auto lockMode = static_cast<LockMode>(params.lockMode.load(std::memory_order_relaxed));
    const auto driftMode = static_cast<DriftMode>(params.driftMode.load(std::memory_order_relaxed));
    const float deadbandDeg = std::clamp(params.deadbandDeg.load(std::memory_order_relaxed), 0.0f, 3.0f);
    const float damping = std::clamp(params.smoothingDamping.load(std::memory_order_relaxed), 0.1f, 0.98f);
    const uint32_t recenterEpoch = params.recenterEpoch.load(std::memory_order_relaxed);

    if (htEnabled) {
        float qw = 1.0f, qx = 0.0f, qy = 0.0f, qz = 0.0f;
        if (params.readQuaternion(qw, qx, qy, qz)) {
            float rawYaw = 0.0f, rawPitch = 0.0f, rawRoll = 0.0f;
            quaternionToEulerDeg(qw, qx, qy, qz, rawYaw, rawPitch, rawRoll);
            if (recenterEpoch != lastRecenterEpoch_) {
                lastRecenterEpoch_ = recenterEpoch;
                refYawDeg_ = rawYaw;
                refPitchDeg_ = rawPitch;
                refRollDeg_ = rawRoll;
                driftBiasDeg_ = 0.0f;
            }
            float relYaw = wrapAngle180(rawYaw - refYawDeg_ - driftBiasDeg_);
            float relPitch = std::clamp(rawPitch - refPitchDeg_, -85.0f, 85.0f);
            float relRoll = std::clamp(rawRoll - refRollDeg_, -85.0f, 85.0f);

            // Drift compensation
            const float blockSec = static_cast<float>(frameCount) / static_cast<float>(sampleRate_);
            if (driftMode != DriftMode::OFF && std::abs(relYaw) < 25.0f) {
                const float driftRate = (driftMode == DriftMode::AUTO) ? 0.15f : 0.05f;
                driftBiasDeg_ += relYaw * driftRate * blockSec;
            }

            // Deadband + critically-damped smoothing
            const float alpha = 1.0f - damping;
            if (std::abs(relYaw - smoothedYawDeg_) > deadbandDeg) {
                smoothedYawDeg_ += alpha * wrapAngle180(relYaw - smoothedYawDeg_);
            }
            if (std::abs(relPitch - smoothedPitchDeg_) > deadbandDeg) {
                smoothedPitchDeg_ += alpha * (relPitch - smoothedPitchDeg_);
            }
            if (std::abs(relRoll - smoothedRollDeg_) > deadbandDeg) {
                smoothedRollDeg_ += alpha * (relRoll - smoothedRollDeg_);
            }
        }
    } else {
        smoothedYawDeg_ *= 0.9f;
        smoothedPitchDeg_ *= 0.9f;
        smoothedRollDeg_ *= 0.9f;
    }

    // Transient detection over block for transient-pinned motion
    double blockPeak = 0.0;
    for (int32_t i = 0; i < frameCount; ++i) {
        const float l = std::abs(sanitizeFloat(interleavedStereo[i * channelCount]));
        const float r = std::abs(sanitizeFloat(interleavedStereo[i * channelCount + 1]));
        blockPeak = std::max(blockPeak, static_cast<double>(std::max(l, r)));
    }
    const double envCoeff = (blockPeak > transientEnv_) ? 0.35 : 0.04;
    transientEnv_ += envCoeff * (blockPeak - transientEnv_);
    const double transientBoost = 1.0 + static_cast<double>(transientPin) * std::clamp((blockPeak - transientEnv_) * 6.0, 0.0, 2.5);

    // Advance trajectory phase normalized by sample rate
    const double blockDt = static_cast<double>(frameCount) / sampleRate_;
    phaseRad_ = std::fmod(phaseRad_ + kTwoPi * static_cast<double>(speedHz) * blockDt * transientBoost, kTwoPi * 4.0);

    float thetaDeg = 0.0f;
    float phiDeg = 0.0f;
    float effRadius = targetRadius;

    switch (mode) {
        case TrajectoryMode::OFF:
            thetaDeg = 0.0f; phiDeg = 0.0f;
            break;
        case TrajectoryMode::NEARFIELD:
            thetaDeg = 0.0f; phiDeg = 5.0f; effRadius = std::min(targetRadius, 0.9f);
            break;
        case TrajectoryMode::HORIZON:
            thetaDeg = wrapAngle180(static_cast<float>(phaseRad_) * kRadToDeg);
            phiDeg = 0.0f;
            break;
        case TrajectoryMode::FIGURE8:
            thetaDeg = 90.0f * std::sin(static_cast<float>(phaseRad_));
            phiDeg = elevRange * 0.65f * std::sin(2.0f * static_cast<float>(phaseRad_));
            break;
        case TrajectoryMode::SPIRAL:
            thetaDeg = wrapAngle180(static_cast<float>(phaseRad_) * kRadToDeg);
            phiDeg = elevRange * (0.5f + 0.5f * std::sin(static_cast<float>(phaseRad_) * 0.25f));
            break;
        case TrajectoryMode::PENDULUM:
            thetaDeg = 75.0f * std::sin(static_cast<float>(phaseRad_));
            phiDeg = elevRange * 0.35f * (1.0f - std::cos(static_cast<float>(phaseRad_)));
            break;
        case TrajectoryMode::HELIX_12D:
            thetaDeg = wrapAngle180(static_cast<float>(phaseRad_) * kRadToDeg);
            phiDeg = elevRange * std::sin(static_cast<float>(phaseRad_) * 0.5f);
            effRadius = std::clamp(targetRadius + 0.35f * std::cos(static_cast<float>(phaseRad_) * 0.5f), 0.25f, 3.0f);
            break;
        case TrajectoryMode::MANUAL:
            thetaDeg = manualTheta;
            phiDeg = manualPhi;
            break;
    }

    // Apply World-Locked inverse head-tracker rotation
    if (htEnabled && lockMode == LockMode::WORLD_LOCKED) {
        thetaDeg = wrapAngle180(thetaDeg - smoothedYawDeg_);
        phiDeg = std::clamp(phiDeg - smoothedPitchDeg_, -40.0f, 90.0f);
    }

    // Update air-absorption LPF & pinna-notch EQ
    const float distNorm = std::clamp((effRadius - 0.2f) / 2.8f, 0.0f, 1.0f);
    const float airCutoff = 19500.0f - airAmount * distNorm * 14500.0f; // 19.5kHz -> 5kHz
    updateAirAndPinnaFilters(airCutoff, phiDeg);

    // Inverse-square clamped distance attenuation
    const float distGain = 1.0f / (0.65f + 0.55f * effRadius);
    const float drDt = static_cast<float>((effRadius - prevRadius_) / std::max(1e-4, blockDt));
    prevRadius_ = effRadius;
    const float dopplerTargetDelay = dopplerOn
        ? std::clamp(64.0f + drDt * 6.0f, 8.0f, 256.0f)
        : 64.0f;

    // Room dimensions scaling
    const float roomScale = [&]() noexcept {
        switch (roomPreset) {
            case RoomPreset::NONE: return 0.0f;
            case RoomPreset::NEARFIELD: return 0.35f;
            case RoomPreset::STUDIO: return 0.70f;
            case RoomPreset::CONCERT_HALL: return 1.25f;
            case RoomPreset::OPEN_DOME: return 1.65f;
        }
        return 0.7f;
    }();
    const float roomWetScale = (roomPreset == RoomPreset::NONE) ? 0.0f : (earlyMix * (0.6f + 0.4f * distNorm));

    // Early tap offsets (in samples, bounded by kMaxDelaySamples)
    static constexpr std::array<float, kEarlyTapCount> kTapMs = {4.3f, 8.7f, 13.5f, 19.2f, 26.8f, 34.5f};
    static constexpr std::array<float, kEarlyTapCount> kTapGain = {0.42f, -0.34f, 0.28f, -0.22f, 0.17f, -0.13f};
    std::array<int32_t, kEarlyTapCount> tapSamples{};
    for (int32_t t = 0; t < kEarlyTapCount; ++t) {
        tapSamples[t] = std::clamp(static_cast<int32_t>(kTapMs[t] * roomScale * 0.001f * static_cast<float>(sampleRate_)), 1, kMaxDelaySamples - 4);
    }

    // FDN prime delay lengths scaled by sample rate and room size
    static constexpr std::array<float, kFdnLines> kFdnMs = {29.7f, 37.1f, 43.3f, 53.9f};
    std::array<int32_t, kFdnLines> fdnDelays{};
    for (int32_t l = 0; l < kFdnLines; ++l) {
        fdnDelays[l] = std::clamp(static_cast<int32_t>(kFdnMs[l] * std::max(0.4f, roomScale) * 0.001f * static_cast<float>(sampleRate_)), 16, kMaxDelaySamples - 4);
    }

    // Spherical projection weights (FOA W,X,Y,Z -> virtual binaural L/R)
    const float thetaRad = thetaDeg * kDegToRad;
    const float phiRad = phiDeg * kDegToRad;
    const float cosPhi = std::cos(phiRad);
    const float azSin = std::sin(thetaRad) * cosPhi;
    const float azCos = std::cos(thetaRad) * cosPhi;

    // Equal-power-normalized interaural pan weights (ramped per sample below to
    // prevent 50-200 Hz block-boundary zipper beating).
    const float panAngle = (azSin * 0.5f + 0.5f) * static_cast<float>(kPi * 0.5);
    const float frontLift = 0.92f + 0.08f * azCos;
    const float targetPanL = std::clamp(std::cos(panAngle) * frontLift * 1.15f, 0.25f, 1.20f);
    const float targetPanR = std::clamp(std::sin(panAngle) * frontLift * 1.15f, 0.25f, 1.20f);
    const float targetCoreMix = anchoredCore ? centerAnchorMix : 0.0f;
    const float busBoost = (busMode == BusMode::HOA_HIGH_DETAIL) ? 1.05f : 1.0f;

    const float invFrames = 1.0f / static_cast<float>(frameCount);
    const float wetStep = (targetWet - smoothedWet_) * invFrames;
    const float radiusStep = (effRadius - smoothedRadius_) * invFrames;
    const float effWidth = requestedWidth * (autoPhaseGuard ? autoGuardWidthScale_ : 1.0f);
    const float widthStep = (effWidth - smoothedWidth_) * invFrames;
    const float panLStep = (targetPanL - smoothedPanL_) * invFrames;
    const float panRStep = (targetPanR - smoothedPanR_) * invFrames;
    const float distGainStep = (distGain - smoothedDistGain_) * invFrames;
    const float coreMixStep = (targetCoreMix - smoothedCoreMix_) * invFrames;
    const float roomWetStep = (roomWetScale - smoothedRoomWet_) * invFrames;
    const int32_t haasSamples = std::clamp(static_cast<int32_t>(haasMs * 0.001f * static_cast<float>(sampleRate_)), 0, 1024);

    // Sample-rate-normalized limiter ballistics (~1 ms attack, ~120 ms release)
    // so the limiter never pumps/beats inside low-frequency bass cycles.
    const float limAttackCoeff = 1.0f - std::exp(-1.0f / (0.001f * static_cast<float>(sampleRate_)));
    const float limReleaseCoeff = 1.0f - std::exp(-1.0f / (0.120f * static_cast<float>(sampleRate_)));

    float maxGrDb = 0.0f;
    double cNum = corrNum_, cDenL = corrDenL_, cDenR = corrDenR_;
    constexpr float kLimiterThreshold = 0.89125f; // -1.0 dBTP

    for (int32_t i = 0; i < frameCount; ++i) {
        smoothedWet_ += wetStep;
        smoothedRadius_ += radiusStep;
        smoothedWidth_ += widthStep;
        smoothedPanL_ += panLStep;
        smoothedPanR_ += panRStep;
        smoothedDistGain_ += distGainStep;
        smoothedCoreMix_ += coreMixStep;
        smoothedRoomWet_ += roomWetStep;

        const float dryL = sanitizeFloat(interleavedStereo[i * channelCount]);
        const float dryR = sanitizeFloat(interleavedStereo[i * channelCount + 1]);

        // 1. Bass-Mono LR4 Crossover
        double lowMono = 0.0;
        double highL = static_cast<double>(dryL);
        double highR = static_cast<double>(dryR);
        if (bassMonoHz > 0) {
            const double lowL = lpL2_.process(lpL1_.process(static_cast<double>(dryL)));
            const double lowR = lpR2_.process(lpR1_.process(static_cast<double>(dryR)));
            lowMono = 0.5 * (lowL + lowR);
            highL = hpL2_.process(hpL1_.process(static_cast<double>(dryL)));
            highR = hpR2_.process(hpR1_.process(static_cast<double>(dryR)));
        }

        // 2. Anchored Core + Orbit Mid/Side Routing + M/S Width
        const double mid = 0.5 * (highL + highR);
        const double side = 0.5 * (highL - highR) * static_cast<double>(smoothedWidth_);
        const float coreSig = static_cast<float>(mid) * smoothedCoreMix_;
        const float orbitBaseL = static_cast<float>(mid * (1.0 - smoothedCoreMix_) + side);
        const float orbitBaseR = static_cast<float>(mid * (1.0 - smoothedCoreMix_) - side);

        // 3. Opt-In Doppler + Haas Delay Line (bypassed symmetrically when both are off
        // so R is never 1 sample out of phase with L).
        dopplerBufL_[dopplerWriteIdx_] = orbitBaseL;
        dopplerBufR_[dopplerWriteIdx_] = orbitBaseR;
        float orbL = orbitBaseL;
        float orbR = orbitBaseR;
        if (dopplerOn || haasSamples > 0) {
            dopplerDelaySamples_ += 0.0005f * (dopplerTargetDelay - dopplerDelaySamples_);
            orbL = dopplerOn
                ? readDelayHermite(dopplerBufL_.data(), dopplerWriteIdx_, dopplerDelaySamples_)
                : orbitBaseL;
            orbR = readDelayHermite(
                dopplerBufR_.data(),
                dopplerWriteIdx_,
                (dopplerOn ? dopplerDelaySamples_ : 1.0f) + static_cast<float>(haasSamples));
        }
        dopplerWriteIdx_ = (dopplerWriteIdx_ + 1) & (kMaxDelaySamples - 1);

        // 4. Spherical Projection + libmysofa HRTF / Elevation Pinna-Notch + Air-Absorption LPF
        float spatL = 0.0f;
        float spatR = 0.0f;
        const int32_t sofaGrids = sofaConvolver_.gridCount();
        telemetry.sofaGridCount.store(sofaGrids, std::memory_order_relaxed);
        float binauralL = 0.0f, binauralR = 0.0f;
        if (sofaConvolver_.processBinaural(orbL, orbR, thetaDeg, phiDeg, binauralL, binauralR)) {
            spatL = coreSig + binauralL * smoothedDistGain_ * busBoost;
            spatR = coreSig + binauralR * smoothedDistGain_ * busBoost;
        } else {
            spatL = coreSig + orbL * smoothedPanL_ * smoothedDistGain_ * busBoost;
            spatR = coreSig + orbR * smoothedPanR_ * smoothedDistGain_ * busBoost;
        }
        if (sofaGrids < 12) {
            spatL = static_cast<float>(pinnaEqL_.process(static_cast<double>(spatL)));
            spatR = static_cast<float>(pinnaEqR_.process(static_cast<double>(spatR)));
        }
        spatL = static_cast<float>(airLpfL_.process(static_cast<double>(spatL)));
        spatR = static_cast<float>(airLpfR_.process(static_cast<double>(spatR)));

        // 5. Hybrid Early Reflections + 4-Line Hadamard FDN Late Tail
        float roomL = 0.0f, roomR = 0.0f;
        if (smoothedRoomWet_ > 1e-4f) {
            earlyBufL_[earlyWriteIdx_] = spatL;
            earlyBufR_[earlyWriteIdx_] = spatR;
            for (int32_t t = 0; t < kEarlyTapCount; ++t) {
                const int32_t rIdx = (earlyWriteIdx_ - tapSamples[t] + kMaxDelaySamples) & (kMaxDelaySamples - 1);
                if ((t & 1) == 0) {
                    roomL += earlyBufL_[rIdx] * kTapGain[t];
                    roomR += earlyBufR_[rIdx] * kTapGain[t] * 0.75f;
                } else {
                    roomR += earlyBufR_[rIdx] * kTapGain[t];
                    roomL += earlyBufL_[rIdx] * kTapGain[t] * 0.75f;
                }
            }
            earlyWriteIdx_ = (earlyWriteIdx_ + 1) & (kMaxDelaySamples - 1);

            // 4-line Hadamard FDN
            std::array<float, kFdnLines> tap{};
            for (int32_t l = 0; l < kFdnLines; ++l) {
                const int32_t rIdx = (fdnWriteIdx_[l] - fdnDelays[l] + kMaxDelaySamples) & (kMaxDelaySamples - 1);
                const float raw = fdnBuf_[l][rIdx];
                fdnLpState_[l] += 0.25f * (raw - fdnLpState_[l]); // warmer HF damping
                tap[l] = fdnLpState_[l];
            }
            const float h0 = 0.5f * (tap[0] + tap[1] + tap[2] + tap[3]);
            const float h1 = 0.5f * (tap[0] - tap[1] + tap[2] - tap[3]);
            const float h2 = 0.5f * (tap[0] + tap[1] - tap[2] - tap[3]);
            const float h3 = 0.5f * (tap[0] - tap[1] - tap[2] + tap[3]);
            const float injL = spatL * 0.28f;
            const float injR = spatR * 0.28f;
            fdnBuf_[0][fdnWriteIdx_[0]] = injL + h0 * lateDecay;
            fdnBuf_[1][fdnWriteIdx_[1]] = injR + h1 * lateDecay;
            fdnBuf_[2][fdnWriteIdx_[2]] = injL + h2 * lateDecay;
            fdnBuf_[3][fdnWriteIdx_[3]] = injR + h3 * lateDecay;
            for (int32_t l = 0; l < kFdnLines; ++l) {
                fdnWriteIdx_[l] = (fdnWriteIdx_[l] + 1) & (kMaxDelaySamples - 1);
            }
            roomL += 0.30f * (tap[0] + tap[2]);
            roomR += 0.30f * (tap[1] + tap[3]);
        }

        // Recombine Bass-Mono + Wet Spatial + Room
        const float wetOutL = static_cast<float>(lowMono) + spatL + roomL * smoothedRoomWet_;
        const float wetOutR = static_cast<float>(lowMono) + spatR + roomR * smoothedRoomWet_;

        float outL = dryL + smoothedWet_ * (wetOutL - dryL);
        float outR = dryR + smoothedWet_ * (wetOutR - dryR);

        // 6. True-Peak Soft Limiter (-1.0 dBTP ceiling, bass-safe release)
        const float peak = std::max(std::abs(outL), std::abs(outR));
        const float envTarget = std::max(peak, kLimiterThreshold);
        const float limCoeff = (envTarget > limiterEnv_) ? limAttackCoeff : limReleaseCoeff;
        limiterEnv_ += limCoeff * (envTarget - limiterEnv_);
        if (limiterEnv_ > kLimiterThreshold) {
            const float gain = kLimiterThreshold / limiterEnv_;
            outL *= gain;
            outR *= gain;
            const float grDb = -20.0f * std::log10(std::max(1e-4f, gain));
            if (grDb > maxGrDb) maxGrDb = grDb;
        }

        outL = sanitizeFloat(outL);
        outR = sanitizeFloat(outR);
        interleavedStereo[i * channelCount] = outL;
        interleavedStereo[i * channelCount + 1] = outR;

        // 7. Post-spatializer Pearson Correlation
        cNum = 0.999 * cNum + 0.001 * static_cast<double>(outL) * static_cast<double>(outR);
        cDenL = 0.999 * cDenL + 0.001 * static_cast<double>(outL) * static_cast<double>(outL);
        cDenR = 0.999 * cDenR + 0.001 * static_cast<double>(outR) * static_cast<double>(outR);
    }

    corrNum_ = cNum;
    corrDenL_ = cDenL;
    corrDenR_ = cDenR;
    const double denom = std::sqrt(std::max(1e-12, cDenL * cDenR));
    const float corr = static_cast<float>(std::clamp(cNum / denom, -1.0, 1.0));

    if (autoPhaseGuard && corr < 0.0f) {
        autoGuardWidthScale_ = std::max(0.55f, autoGuardWidthScale_ - 0.02f);
    } else {
        autoGuardWidthScale_ = std::min(1.0f, autoGuardWidthScale_ + 0.01f);
    }

    const auto elapsedUs = std::chrono::duration_cast<std::chrono::microseconds>(
        std::chrono::steady_clock::now() - startTime).count();
    const double budgetUs = (static_cast<double>(frameCount) / sampleRate_) * 1e6;
    const float cpuPct = static_cast<float>(std::clamp((static_cast<double>(elapsedUs) / std::max(1.0, budgetUs)) * 100.0, 0.0, 100.0));

    telemetry.thetaDeg.store(thetaDeg, std::memory_order_relaxed);
    telemetry.phiDeg.store(phiDeg, std::memory_order_relaxed);
    telemetry.radius.store(effRadius, std::memory_order_relaxed);
    telemetry.headYawDeg.store(smoothedYawDeg_, std::memory_order_relaxed);
    telemetry.headPitchDeg.store(smoothedPitchDeg_, std::memory_order_relaxed);
    telemetry.headRollDeg.store(smoothedRollDeg_, std::memory_order_relaxed);
    telemetry.driftBiasDeg.store(driftBiasDeg_, std::memory_order_relaxed);
    telemetry.correlation.store(corr, std::memory_order_relaxed);
    telemetry.limiterGrDb.store(maxGrDb, std::memory_order_relaxed);
    telemetry.cpuLoadPercent.store(cpuPct, std::memory_order_relaxed);
    telemetry.pinnaFallbackActive.store(telemetry.sofaGridCount.load(std::memory_order_relaxed) < 12, std::memory_order_relaxed);
}

} // namespace lastwave::audio::spatial
