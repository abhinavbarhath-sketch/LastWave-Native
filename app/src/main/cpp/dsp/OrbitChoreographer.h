#pragma once

#include "../bridge/LockFreeParams.h"
#include "../core/SmoothParam.h"
#include <algorithm>
#include <cmath>
#include <cstdint>

namespace lastwave::dsp {

struct LayerPose final {
    float azimuthDeg{0.0f};
    float elevationDeg{0.0f};
    float distanceM{1.5f};
    float distanceGain{1.0f};
    float airAbsorptionCutoffHz{18000.0f};
    float dopplerRateScale{1.0f};
};

/**
 * Generates 3D spherical coordinates for the 3 spatial layers, fuses Android
 * 13-16 head-tracking quaternions + recenter offset, and tracks lightweight
 * energy onsets to optionally lock 1 rotation to 2, 4, or 8 bars.
 * Pure C++17, zero heap allocations, zero locks.
 */
class OrbitChoreographer final {
public:
    void prepare(double sampleRate) noexcept {
        sampleRate_ = sampleRate > 1.0 ? sampleRate : 48000.0;
        azimuthSmooth_.configure(sampleRate_, 12.0, 0.0f);
        elevationSmooth_.configure(sampleRate_, 12.0, 0.0f);
        distanceSmooth_.configure(sampleRate_, 12.0, 1.5f);
        reset();
    }

    void reset() noexcept {
        phaseRad_ = 0.0;
        driftPhaseRad_ = 0.0;
        energyEnv_ = 0.0f;
        prevEnergyEnv_ = 0.0f;
        samplesSinceBeat_ = 0.0;
        estimatedBpm_ = 120.0f;
        azimuthSmooth_.reset(0.0f);
        elevationSmooth_.reset(0.0f);
        distanceSmooth_.reset(1.5f);
    }

    /** Lightweight onset-based tempo tracker (~60-180 BPM) on mono sum. */
    void updateBeatTracker(const float* monoSubOrMid, int32_t frameCount) noexcept {
        double sumSq = 0.0;
        for (int32_t i = 0; i < frameCount; ++i) {
            const double s = static_cast<double>(monoSubOrMid[i]);
            sumSq += s * s;
        }
        const float rms = static_cast<float>(std::sqrt(sumSq / std::max(1, frameCount)));
        const float alpha = 0.08f;
        energyEnv_ += (rms - energyEnv_) * alpha;

        samplesSinceBeat_ += static_cast<double>(frameCount);
        const double beatSec = samplesSinceBeat_ / sampleRate_;

        // Detect sharp upward transient after refractory 0.30s (<= 200 BPM)
        if (beatSec > 0.30 && energyEnv_ > prevEnergyEnv_ * 1.38f && energyEnv_ > 0.025f) {
            if (beatSec < 1.05) {
                const float instBpm = std::clamp(static_cast<float>(60.0 / beatSec), 60.0f, 180.0f);
                estimatedBpm_ = estimatedBpm_ * 0.85f + instBpm * 0.15f;
            }
            samplesSinceBeat_ = 0.0;
        }
        prevEnergyEnv_ = prevEnergyEnv_ * 0.96f + energyEnv_ * 0.04f;
    }

    float detectedBpm() const noexcept { return estimatedBpm_; }

    /**
     * Advances phase by [frameCount] and outputs head-compensated 3D poses for
     * the 3 spatial layers.
     */
    void advanceBlock(
        int32_t frameCount,
        const DspParamBlock& params,
        LayerPose outPoses[3],
        float& outCenterAzimuthDeg,
        float& outCenterElevationDeg) noexcept {
        constexpr double kTwoPi = 6.28318530717958647692;
        constexpr double kPi = 3.14159265358979323846;

        const auto preset = static_cast<TrajectoryPreset>(params.trajectoryPreset.load(std::memory_order_relaxed));
        const bool bpmSync = params.bpmSyncEnabled.load(std::memory_order_relaxed);
        const float manualBpm = std::clamp(params.manualBpm.load(std::memory_order_relaxed), 40.0f, 220.0f);
        const float barsPerOrbit = std::clamp(params.barsPerOrbit.load(std::memory_order_relaxed), 1.0f, 16.0f);

        double speedHz = static_cast<double>(std::clamp(params.speedHz.load(std::memory_order_relaxed), 0.01f, 2.0f));
        if (bpmSync) {
            const float activeBpm = (estimatedBpm_ > 62.0f && estimatedBpm_ < 178.0f) ? estimatedBpm_ : manualBpm;
            const double beatsPerOrbit = static_cast<double>(barsPerOrbit) * 4.0;
            speedHz = static_cast<double>(activeBpm) / (60.0 * beatsPerOrbit);
        }

        const double dt = static_cast<double>(frameCount) / sampleRate_;
        if (preset != TrajectoryPreset::StaticSoundstage) {
            phaseRad_ = std::fmod(phaseRad_ + kTwoPi * speedHz * dt, kTwoPi);
        }
        driftPhaseRad_ = std::fmod(driftPhaseRad_ + kTwoPi * 0.037 * dt, kTwoPi);

        const float baseAz = params.manualAzimuthDeg.load(std::memory_order_relaxed);
        const float baseEl = std::clamp(params.manualElevationDeg.load(std::memory_order_relaxed), -89.0f, 89.0f);
        const float baseDist = std::clamp(params.radiusMeters.load(std::memory_order_relaxed), 0.4f, 8.0f);
        const float arcHalf = std::clamp(params.arcDeg.load(std::memory_order_relaxed), 10.0f, 180.0f);
        const float vocalLock = std::clamp(params.vocalLock.load(std::memory_order_relaxed), 0.0f, 1.0f);
        const bool doppler = params.dopplerEnabled.load(std::memory_order_relaxed);

        double rawAzDeg = baseAz;
        double rawElDeg = baseEl;
        double rawDist = baseDist;
        double radialVel = 0.0;

        switch (preset) {
            case TrajectoryPreset::StaticSoundstage:
                rawAzDeg = baseAz;
                rawElDeg = baseEl;
                rawDist = baseDist;
                break;
            case TrajectoryPreset::Classic360Orbit:
                rawAzDeg = phaseRad_ * (180.0 / kPi);
                rawElDeg = baseEl + 8.0 * std::sin(phaseRad_ * 2.0);
                rawDist = baseDist;
                break;
            case TrajectoryPreset::Figure8Infinity:
                rawAzDeg = 110.0 * std::sin(phaseRad_);
                rawElDeg = baseEl + 28.0 * std::sin(2.0 * phaseRad_);
                rawDist = baseDist * (1.0 + 0.15 * std::cos(phaseRad_));
                radialVel = -baseDist * 0.15 * speedHz * kTwoPi * std::sin(phaseRad_);
                break;
            case TrajectoryPreset::VerticalHalo:
                rawAzDeg = 22.0 * std::sin(phaseRad_);
                rawElDeg = 45.0 * std::cos(phaseRad_);
                rawDist = baseDist;
                break;
            case TrajectoryPreset::AscendingSpiral:
                rawAzDeg = phaseRad_ * (180.0 / kPi);
                rawElDeg = std::clamp(baseEl + 55.0 * std::sin(phaseRad_ * 0.5), -65.0, 80.0);
                rawDist = std::clamp(baseDist * (0.85 + 0.30 * (0.5 + 0.5 * std::cos(phaseRad_))), 0.45, 6.0);
                break;
            case TrajectoryPreset::Pendulum:
                rawAzDeg = arcHalf * std::sin(phaseRad_);
                rawElDeg = baseEl + 12.0 * std::cos(phaseRad_ * 2.0);
                rawDist = baseDist;
                break;
            case TrajectoryPreset::OrganicMicroDrift:
                rawAzDeg = baseAz + 18.0 * std::sin(phaseRad_) + 7.0 * std::cos(driftPhaseRad_ * 1.7);
                rawElDeg = baseEl + 10.0 * std::sin(driftPhaseRad_ * 1.3);
                rawDist = baseDist * (1.0 + 0.08 * std::sin(driftPhaseRad_));
                break;
        }

        // Fuse Android 13-16 head-tracking quaternion (recenter^-1 * head)
        float headYawDeg = 0.0f;
        float headPitchDeg = 0.0f;
        const auto htMode = static_cast<HeadTrackingMode>(params.headTrackingMode.load(std::memory_order_relaxed));
        if (htMode != HeadTrackingMode::Off) {
            float qw, qx, qy, qz, rw, rx, ry, rz;
            if (params.readQuaternion(qw, qx, qy, qz, rw, rx, ry, rz)) {
                // Relative quaternion q_rel = conj(recenter) * q
                const float cw = rw * qw + rx * qx + ry * qy + rz * qz;
                const float cx = rw * qx - rx * qw - ry * qz + rz * qy;
                const float cy = rw * qy + rx * qz - ry * qw - rz * qx;
                const float cz = rw * qz - rx * qy + ry * qx - rz * qw;
                // Extract yaw (Z) and pitch (X) in degrees
                const float sinYaw = 2.0f * (cw * cz + cx * cy);
                const float cosYaw = 1.0f - 2.0f * (cy * cy + cz * cz);
                headYawDeg = std::atan2(sinYaw, cosYaw) * (180.0f / static_cast<float>(kPi));

                const float sinPitch = std::clamp(2.0f * (cw * cx - cy * cz), -1.0f, 1.0f);
                headPitchDeg = std::asin(sinPitch) * (180.0f / static_cast<float>(kPi));
            }
        }

        const float htScale = (htMode == HeadTrackingMode::RoomLockedSpatial) ? 1.0f
                            : (htMode == HeadTrackingMode::HeadLocked8D) ? 0.35f : 0.0f;

        const float baseWrappedAz = wrapDeg(static_cast<float>(rawAzDeg) - headYawDeg * htScale);
        const float baseWrappedEl = std::clamp(static_cast<float>(rawElDeg) - headPitchDeg * htScale, -85.0f, 85.0f);

        outCenterAzimuthDeg = baseWrappedAz;
        outCenterElevationDeg = baseWrappedEl;

        // Layer 0 (Vocals/Lead): attenuated by vocalLock; stays focused front when vocalLock=0
        const float layer0Az = wrapDeg(baseWrappedAz * vocalLock - headYawDeg * htScale * (1.0f - vocalLock));
        // Layer 1 (Stereo Instruments): full orbit at wide offset
        const float layer1Az = wrapDeg(baseWrappedAz + (preset == TrajectoryPreset::StaticSoundstage ? -28.0f : 35.0f));
        // Layer 2 (High Air / Percussion): counter-offset + elevated sparkle
        const float layer2Az = wrapDeg(baseWrappedAz + (preset == TrajectoryPreset::StaticSoundstage ? 28.0f : -55.0f));
        const float layer2El = std::clamp(baseWrappedEl + 16.0f, -85.0f, 85.0f);

        const float azList[3] = {layer0Az, layer1Az, layer2Az};
        const float elList[3] = {baseWrappedEl, baseWrappedEl, layer2El};
        const float distList[3] = {
            std::clamp(static_cast<float>(rawDist) * (0.85f + 0.15f * vocalLock), 0.4f, 8.0f),
            static_cast<float>(rawDist),
            std::clamp(static_cast<float>(rawDist) * 1.15f, 0.4f, 8.0f),
        };

        const float dopplerScale = doppler
            ? std::clamp(1.0f - static_cast<float>(radialVel / 343.0), 0.985f, 1.015f)
            : 1.0f;

        for (int k = 0; k < 3; ++k) {
            outPoses[k].azimuthDeg = azList[k];
            outPoses[k].elevationDeg = elList[k];
            outPoses[k].distanceM = distList[k];
            // Inverse-distance gain normalized at 1.5 m reference, capped gently
            outPoses[k].distanceGain = std::clamp(1.5f / (0.65f + 0.56f * distList[k]), 0.35f, 1.25f);
            // Air absorption HF roll-off (20 kHz near -> ~7.5 kHz far)
            const float distExcess = std::max(0.0f, distList[k] - 1.0f);
            outPoses[k].airAbsorptionCutoffHz = std::clamp(19500.0f * std::exp(-0.18f * distExcess), 5500.0f, 20000.0f);
            outPoses[k].dopplerRateScale = dopplerScale;
        }
    }

    static float wrapDeg(float deg) noexcept {
        float d = std::fmod(deg, 360.0f);
        if (d > 180.0f) d -= 360.0f;
        if (d < -180.0f) d += 360.0f;
        return d;
    }

private:
    double sampleRate_{48000.0};
    double phaseRad_{0.0};
    double driftPhaseRad_{0.0};
    float energyEnv_{0.0f};
    float prevEnergyEnv_{0.0f};
    double samplesSinceBeat_{0.0};
    float estimatedBpm_{120.0f};

    SmoothParam azimuthSmooth_;
    SmoothParam elevationSmooth_;
    SmoothParam distanceSmooth_;
};

} // namespace lastwave::dsp
