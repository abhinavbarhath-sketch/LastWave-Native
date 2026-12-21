#include "SpatialDspCore.h"
#include "SpatialParams.h"

#include <cassert>
#include <cmath>
#include <vector>

int main() {
    using namespace lastwave::audio::spatial;

    SpatialParamBlock params;
    SpatialTelemetry telemetry;
    params.enabled.store(true);
    params.trajectoryMode.store(static_cast<int32_t>(TrajectoryMode::HELIX_12D));
    params.intensityClamp.store(1.0f);
    params.dopplerEnabled.store(true);

    // 1. Sample-rate sweep (44.1 kHz - 192 kHz) & finite/no-clipping check
    for (double sr : {44100.0, 48000.0, 88200.0, 96000.0, 192000.0}) {
        SpatialDspCore core;
        core.configure(sr);
        std::vector<float> buf(512 * 2);
        for (int i = 0; i < 512; ++i) {
            float s = 0.95f * std::sin(2.0f * 3.14159265f * 440.0f * i / static_cast<float>(sr));
            buf[i * 2] = s;
            buf[i * 2 + 1] = s;
        }
        core.process(buf.data(), 512, 2, params, telemetry);
        for (float v : buf) {
            assert(std::isfinite(v));
            assert(std::abs(v) <= 1.0f);
        }
        const float theta = telemetry.thetaDeg.load();
        assert(theta >= -180.0f && theta <= 180.0f);
    }

    // 2. Correlation accuracy on mono vs out-of-phase sine inputs under bypass
    params.enabled.store(false);
    SpatialDspCore corrCore;
    corrCore.configure(48000.0);
    std::vector<float> mono(2048 * 2);
    for (int i = 0; i < 2048; ++i) {
        float s = 0.5f * std::sin(2.0f * 3.14159265f * 1000.0f * i / 48000.0f);
        mono[i * 2] = s;
        mono[i * 2 + 1] = s;
    }
    corrCore.process(mono.data(), 2048, 2, params, telemetry);
    assert(telemetry.correlation.load() > 0.9f);

    std::vector<float> outPhase(2048 * 2);
    for (int i = 0; i < 2048; ++i) {
        float s = 0.5f * std::sin(2.0f * 3.14159265f * 1000.0f * i / 48000.0f);
        outPhase[i * 2] = s;
        outPhase[i * 2 + 1] = -s;
    }
    corrCore.process(outPhase.data(), 2048, 2, params, telemetry);
    assert(telemetry.correlation.load() < -0.5f);

    // 3. Verify enabling Spatial Studio produces measurably non-dry output
    auto makeStereoSine = [](int frames, double sr) {
        std::vector<float> v(frames * 2);
        for (int i = 0; i < frames; ++i) {
            float s = 0.5f * std::sin(2.0f * 3.14159265f * 440.0f * i / static_cast<float>(sr));
            v[i * 2] = s;
            v[i * 2 + 1] = s;
        }
        return v;
    };
    auto diffEnergy = [](const std::vector<float>& a, const std::vector<float>& b) {
        double sum = 0.0;
        for (size_t i = 0; i < a.size(); ++i) {
            const double d = static_cast<double>(a[i]) - static_cast<double>(b[i]);
            sum += d * d;
        }
        return sum;
    };

    const std::vector<float> dry = makeStereoSine(1024, 48000.0);
    for (TrajectoryMode mode : {
            TrajectoryMode::HORIZON,
            TrajectoryMode::FIGURE8,
            TrajectoryMode::SPIRAL,
            TrajectoryMode::PENDULUM,
            TrajectoryMode::HELIX_12D,
            TrajectoryMode::MANUAL,
            TrajectoryMode::NEARFIELD,
        }) {
        SpatialParamBlock p;
        SpatialTelemetry t;
        p.enabled.store(true);
        p.trajectoryMode.store(static_cast<int32_t>(mode));
        p.manualThetaDeg.store(75.0f);
        p.manualPhiDeg.store(30.0f);
        p.intensityClamp.store(1.0f);
        p.roomPreset.store(static_cast<int32_t>(RoomPreset::CONCERT_HALL));
        p.earlyMix.store(0.35f);
        p.lateDecay.store(0.45f);
        SpatialDspCore core;
        core.configure(48000.0);
        std::vector<float> wet = dry;
        core.process(wet.data(), 1024, 2, p, t);
        assert(diffEnergy(dry, wet) > 1e-2);
    }

    // 4. Verify changing manual azimuth & head-tracking yaw modulates output
    auto renderManual = [&](float thetaDeg, bool ht, float qz, float qw) {
        SpatialParamBlock p;
        SpatialTelemetry t;
        p.enabled.store(true);
        p.trajectoryMode.store(static_cast<int32_t>(TrajectoryMode::MANUAL));
        p.manualThetaDeg.store(thetaDeg);
        p.manualPhiDeg.store(10.0f);
        p.intensityClamp.store(1.0f);
        p.anchoredCoreEnabled.store(false);
        p.headTrackingEnabled.store(ht);
        p.lockMode.store(static_cast<int32_t>(LockMode::WORLD_LOCKED));
        p.deadbandDeg.store(0.0f);
        p.smoothingDamping.store(0.1f);
        if (ht) p.writeQuaternion(qw, 0.0f, 0.0f, qz);
        SpatialDspCore core;
        core.configure(48000.0);
        std::vector<float> out = dry;
        core.process(out.data(), 1024, 2, p, t);
        return out;
    };
    const auto leftBuf = renderManual(-90.0f, false, 0.0f, 1.0f);
    const auto rightBuf = renderManual(90.0f, false, 0.0f, 1.0f);
    assert(diffEnergy(leftBuf, rightBuf) > 1e-1);
    const auto htBuf = renderManual(0.0f, true, 0.70710678f, 0.70710678f);
    const auto centerBuf = renderManual(0.0f, false, 0.0f, 1.0f);
    assert(diffEnergy(centerBuf, htBuf) > 1e-2);

    return 0;
}
