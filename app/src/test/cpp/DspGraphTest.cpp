#include "DspGraph.h"

#include <cassert>
#include <cmath>
#include <iostream>
#include <vector>

using namespace lastwave::audio;

static void testSmoothVolumeRampIsClickFree() {
    SmoothVolumeController vol;
    vol.configure(48000.0);
    vol.reset(1.0f);
    vol.setTarget(0.25f, 20.0f); // 960 frames

    std::vector<float> buf(960 * 2, 1.0f);
    vol.process(buf.data(), 960, 2);

    // First frame should still be near 1.0, last frame near 0.25
    assert(buf[0] > 0.99f && buf[0] <= 1.0f);
    assert(std::abs(buf[959 * 2] - 0.25f) < 0.005f);
    // Monotonically non-increasing
    for (int f = 1; f < 960; ++f) {
        assert(buf[f * 2] <= buf[(f - 1) * 2] + 1e-6f);
    }
    std::cout << "[PASS] testSmoothVolumeRampIsClickFree\n";
}

static void testNanAndClipSanitization() {
    DspGraph graph;
    graph.configure(48000.0);

    float buf[8] = {
        0.5f, -0.5f,
        std::numeric_limits<float>::quiet_NaN(),
        std::numeric_limits<float>::infinity(),
        1.75f, -2.0f,
        0.1f, -0.1f,
    };

    graph.sanitizeAndMeterOutput(buf, 4, 2, 0.5f, 1.2f, false);

    assert(std::isfinite(buf[2]) && buf[2] == 0.0f);
    assert(std::isfinite(buf[3]) && buf[3] == 0.0f);
    assert(buf[4] == 1.0f);
    assert(buf[5] == -1.0f);

    float telemetry[kGraphTelemetryTotalFloats]{};
    assert(graph.readTelemetry(telemetry, kGraphTelemetryTotalFloats));
    assert(telemetry[5] == 1.2f); // limiterGrDb
    assert(telemetry[6] == 2.0f); // nanGuardCount == 2
    assert(telemetry[7] == 0.0f); // bitPerfectBypassed == false
    std::cout << "[PASS] testNanAndClipSanitization\n";
}

static void testBitPerfectBypassInvariant() {
    DspGraph graph;
    graph.configure(48000.0);

    float buf[4] = {0.25f, -0.25f, 1.2f, -1.2f};
    const float expected[4] = {0.25f, -0.25f, 1.2f, -1.2f};
    graph.sanitizeAndMeterOutput(buf, 2, 2, 1.2f, 0.0f, true);

    for (int i = 0; i < 4; ++i) {
        assert(buf[i] == expected[i]);
    }
    float telemetry[kGraphTelemetryTotalFloats]{};
    assert(graph.readTelemetry(telemetry, kGraphTelemetryTotalFloats));
    assert(telemetry[7] == 1.0f); // bitPerfectBypassed == true
    std::cout << "[PASS] testBitPerfectBypassInvariant\n";
}

static void testDoubleBufferedSnapshotAndCrossfade() {
    DspGraph graph;
    graph.configure(48000.0);

    DspNodeSlot slots[2] = {
        {DspNodeType::kParametricEq, true, 1.0f},
        {DspNodeType::kLimiter, true, 1.0f},
    };
    graph.publishSnapshot(slots, 2);
    const auto& snap = graph.acquireSnapshot();
    assert(snap.count == 2);
    assert(snap.slots[0].type == DspNodeType::kParametricEq);
    assert(snap.slots[1].type == DspNodeType::kLimiter);

    graph.startCrossfadeIfNeeded(snap.topologyRevision);
    assert(graph.isCrossfading());

    std::vector<float> oldBuf(960 * 2, 1.0f);
    std::vector<float> newBuf(960 * 2, 0.0f);
    graph.advanceCrossfade(oldBuf.data(), newBuf.data(), 960, 2);
    assert(!graph.isCrossfading());
    assert(newBuf[0] > 0.99f);
    assert(newBuf[959 * 2] < 0.02f);
    std::cout << "[PASS] testDoubleBufferedSnapshotAndCrossfade\n";
}

int main() {
    FtzDazGuard guard;
    testSmoothVolumeRampIsClickFree();
    testNanAndClipSanitization();
    testBitPerfectBypassInvariant();
    testDoubleBufferedSnapshotAndCrossfade();
    std::cout << "All DspGraphTest cases passed.\n";
    return 0;
}
