#pragma once

#include <atomic>
#include <cstdint>

namespace lastwave::dsp {

enum class SpatialLayerMode : int32_t {
    ZeroLatencyMultiband = 0,
    CachedAiStems = 1,
};

enum class TrajectoryPreset : int32_t {
    StaticSoundstage = 0,
    Classic360Orbit = 1,
    Figure8Infinity = 2,
    VerticalHalo = 3,
    AscendingSpiral = 4,
    Pendulum = 5,
    OrganicMicroDrift = 6,
};

enum class RoomPreset : int32_t {
    AnechoicVoid = 0,
    MasteringRoom = 1,
    JazzClub = 2,
    ConcertHall = 3,
    Cathedral = 4,
};

enum class HeadTrackingMode : int32_t {
    Off = 0,
    HeadLocked8D = 1,
    RoomLockedSpatial = 2,
};

/**
 * Cache-line aligned lock-free parameter block shared between UI/control threads
 * and the hard real-time audio thread.
 */
struct alignas(64) DspParamBlock {
    // Master / headroom / bypass
    std::atomic<bool> enabled{false};
    std::atomic<bool> bypassAb{false};
    std::atomic<float> replayGainDb{0.0f};
    std::atomic<float> headroomDb{-3.0f};
    std::atomic<float> wetMix{0.85f};

    // Sub-Bass anchor (LR4 24 dB/oct)
    std::atomic<bool> subBassAnchorEnabled{true};
    std::atomic<float> subBassCutoffHz{120.0f};

    // Spatial layer splitter
    std::atomic<int32_t> layerMode{static_cast<int32_t>(SpatialLayerMode::ZeroLatencyMultiband)};
    std::atomic<float> vocalLock{0.35f};

    // Orbit choreographer
    std::atomic<int32_t> trajectoryPreset{static_cast<int32_t>(TrajectoryPreset::Classic360Orbit)};
    std::atomic<float> speedHz{0.15f};
    std::atomic<float> manualAzimuthDeg{0.0f};
    std::atomic<float> manualElevationDeg{0.0f};
    std::atomic<float> radiusMeters{1.5f};
    std::atomic<float> arcDeg{90.0f};
    std::atomic<bool> bpmSyncEnabled{false};
    std::atomic<float> manualBpm{120.0f};
    std::atomic<float> barsPerOrbit{4.0f};
    std::atomic<bool> dopplerEnabled{false};

    // Head-tracking mode + recenter offset (radians)
    std::atomic<int32_t> headTrackingMode{static_cast<int32_t>(HeadTrackingMode::Off)};

    // SOFA HRTF toggle
    std::atomic<bool> hrtfEnabled{true};

    // Room reflections
    std::atomic<int32_t> roomPreset{static_cast<int32_t>(RoomPreset::MasteringRoom)};
    std::atomic<float> roomMix{0.20f};
    std::atomic<float> outOfHeadDistance{0.5f};

    // AutoEQ headphone calibration + limiter
    std::atomic<int32_t> autoEqProfile{0};
    std::atomic<bool> autoEqEnabled{false};
    std::atomic<float> limiterCeilingDb{-0.5f};

    // SeqLock-protected head-tracking quaternion (w, x, y, z) + recenter quaternion
    alignas(64) std::atomic<uint32_t> quatSeq{0};
    float quatW{1.0f};
    float quatX{0.0f};
    float quatY{0.0f};
    float quatZ{0.0f};

    float recenterW{1.0f};
    float recenterX{0.0f};
    float recenterY{0.0f};
    float recenterZ{0.0f};

    void writeQuaternion(float w, float x, float y, float z) noexcept {
        const uint32_t seq = quatSeq.load(std::memory_order_relaxed);
        quatSeq.store(seq + 1u, std::memory_order_release);
        std::atomic_thread_fence(std::memory_order_release);
        quatW = w;
        quatX = x;
        quatY = y;
        quatZ = z;
        std::atomic_thread_fence(std::memory_order_release);
        quatSeq.store(seq + 2u, std::memory_order_release);
    }

    void writeRecenterQuaternion(float w, float x, float y, float z) noexcept {
        const uint32_t seq = quatSeq.load(std::memory_order_relaxed);
        quatSeq.store(seq + 1u, std::memory_order_release);
        std::atomic_thread_fence(std::memory_order_release);
        recenterW = w;
        recenterX = x;
        recenterY = y;
        recenterZ = z;
        std::atomic_thread_fence(std::memory_order_release);
        quatSeq.store(seq + 2u, std::memory_order_release);
    }

    bool readQuaternion(
        float& w, float& x, float& y, float& z,
        float& rw, float& rx, float& ry, float& rz) const noexcept {
        for (int attempt = 0; attempt < 4; ++attempt) {
            const uint32_t s1 = quatSeq.load(std::memory_order_acquire);
            if ((s1 & 1u) != 0u) continue;
            w = quatW;
            x = quatX;
            y = quatY;
            z = quatZ;
            rw = recenterW;
            rx = recenterX;
            ry = recenterY;
            rz = recenterZ;
            std::atomic_thread_fence(std::memory_order_acquire);
            const uint32_t s2 = quatSeq.load(std::memory_order_acquire);
            if (s1 == s2) return true;
        }
        return false;
    }
};

/**
 * Lock-free atomic telemetry snapshot polled by SignalPathDialog & Orbit Sphere UI.
 */
struct alignas(64) TelemetrySnapshot {
    std::atomic<float> inputPeakDb{-120.0f};
    std::atomic<float> outputPeakDb{-120.0f};
    std::atomic<float> limiterGainReductionDb{0.0f};
    std::atomic<float> currentAzimuthDeg{0.0f};
    std::atomic<float> currentElevationDeg{0.0f};
    std::atomic<int32_t> activeSofaId{0};
    std::atomic<uint64_t> clipCount{0};
    std::atomic<int32_t> sampleRateHz{48000};
    std::atomic<int32_t> activeLayerMode{0};
    std::atomic<float> detectedBpm{120.0f};
    std::atomic<float> stem1AzimuthDeg{0.0f};
    std::atomic<float> stem2AzimuthDeg{120.0f};
    std::atomic<float> stem3AzimuthDeg{-120.0f};
};

} // namespace lastwave::dsp
