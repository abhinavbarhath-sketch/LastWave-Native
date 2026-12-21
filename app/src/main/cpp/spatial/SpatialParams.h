#pragma once

#include <atomic>
#include <cstdint>

namespace lastwave::audio::spatial {

enum class TrajectoryMode : int32_t {
    OFF = 0,
    HORIZON = 1,
    FIGURE8 = 2,
    SPIRAL = 3,
    PENDULUM = 4,
    HELIX_12D = 5,
    MANUAL = 6,
    NEARFIELD = 7,
};

enum class BusMode : int32_t {
    DIRECT_BINAURAL = 0,
    FOA_BFORMAT = 1,
    HOA_HIGH_DETAIL = 2,
};

enum class RoomPreset : int32_t {
    NONE = 0,
    NEARFIELD = 1,
    STUDIO = 2,
    CONCERT_HALL = 3,
    OPEN_DOME = 4,
};

enum class LockMode : int32_t {
    HEAD_LOCKED = 0,
    WORLD_LOCKED = 1,
};

enum class DriftMode : int32_t {
    OFF = 0,
    GENTLE = 1,
    AUTO = 2,
};

struct alignas(64) SpatialParamBlock {
    std::atomic<bool> enabled{false};
    std::atomic<bool> bitPerfectBypass{false};

    // Trajectory & Elevation
    std::atomic<int32_t> trajectoryMode{static_cast<int32_t>(TrajectoryMode::OFF)};
    std::atomic<float> speedHz{0.12f};
    std::atomic<float> elevationRangeDeg{45.0f};
    std::atomic<float> manualThetaDeg{0.0f};
    std::atomic<float> manualPhiDeg{15.0f};
    std::atomic<float> virtualRadius{1.0f};
    std::atomic<float> intensityClamp{0.85f};
    std::atomic<bool> anchoredCoreEnabled{true};
    std::atomic<float> centerAnchorMix{0.55f};
    std::atomic<float> transientPinStrength{0.25f};

    // Room, Distance & Doppler
    std::atomic<int32_t> roomPreset{static_cast<int32_t>(RoomPreset::STUDIO)};
    std::atomic<float> earlyMix{0.25f};
    std::atomic<float> lateDecay{0.35f};
    std::atomic<float> airAbsorptionAmount{0.40f};
    std::atomic<bool> dopplerEnabled{false};

    // Head-Tracking
    std::atomic<bool> headTrackingEnabled{false};
    std::atomic<int32_t> lockMode{static_cast<int32_t>(LockMode::WORLD_LOCKED)};
    std::atomic<int32_t> driftMode{static_cast<int32_t>(DriftMode::GENTLE)};
    std::atomic<float> deadbandDeg{0.4f};
    std::atomic<float> smoothingDamping{0.85f};
    std::atomic<uint32_t> recenterEpoch{0};

    // SeqLock-protected quaternion (w, x, y, z)
    std::atomic<uint32_t> quatSeq{0};
    float quatW{1.0f};
    float quatX{0.0f};
    float quatY{0.0f};
    float quatZ{0.0f};

    // Ambisonics & Routing
    std::atomic<int32_t> busMode{static_cast<int32_t>(BusMode::DIRECT_BINAURAL)};
    std::atomic<float> msWidth{1.0f};
    std::atomic<float> haasDecorrelationMs{0.0f};

    // Safety & Guardrails
    std::atomic<int32_t> bassMonoHz{120}; // 0, 80, 120, 150
    std::atomic<bool> autoPhaseGuard{true};

    void writeQuaternion(float w, float x, float y, float z) noexcept {
        uint32_t seq = quatSeq.load(std::memory_order_relaxed);
        quatSeq.store(seq + 1, std::memory_order_release);
        quatW = w;
        quatX = x;
        quatY = y;
        quatZ = z;
        quatSeq.store(seq + 2, std::memory_order_release);
    }

    bool readQuaternion(float& w, float& x, float& y, float& z) const noexcept {
        for (int attempt = 0; attempt < 4; ++attempt) {
            uint32_t s1 = quatSeq.load(std::memory_order_acquire);
            if ((s1 & 1u) != 0u) continue;
            float lw = quatW;
            float lx = quatX;
            float ly = quatY;
            float lz = quatZ;
            uint32_t s2 = quatSeq.load(std::memory_order_acquire);
            if (s1 == s2) {
                w = lw;
                x = lx;
                y = ly;
                z = lz;
                return true;
            }
        }
        return false;
    }
};

struct alignas(64) SpatialTelemetry {
    std::atomic<float> thetaDeg{0.0f};
    std::atomic<float> phiDeg{0.0f};
    std::atomic<float> radius{1.0f};
    std::atomic<float> headYawDeg{0.0f};
    std::atomic<float> headPitchDeg{0.0f};
    std::atomic<float> headRollDeg{0.0f};
    std::atomic<float> driftBiasDeg{0.0f};
    std::atomic<float> correlation{1.0f};
    std::atomic<float> limiterGrDb{0.0f};
    std::atomic<float> cpuLoadPercent{0.0f};
    std::atomic<uint64_t> xrunCount{0};
    std::atomic<bool> bypassedBitPerfect{false};
    std::atomic<bool> pinnaFallbackActive{true};
    std::atomic<int32_t> sofaGridCount{0};
    std::atomic<int32_t> sampleRateHz{48000};
};

} // namespace lastwave::audio::spatial
