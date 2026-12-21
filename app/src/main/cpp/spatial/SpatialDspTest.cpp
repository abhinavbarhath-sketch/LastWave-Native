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

    return 0;
}
