#include "DynamicsNodes.h"

#include <cassert>
#include <cmath>
#include <iostream>
#include <vector>

using namespace lastwave::audio;

static void testIso226AnchoredAt1kHz() {
    const double at1k = Iso226LoudnessNode::contourOffsetDbAt1kAnchored(1000.0, 80.0, 50.0);
    assert(std::abs(at1k) < 1e-9);
    const double bassBoost = Iso226LoudnessNode::contourOffsetDbAt1kAnchored(50.0, 80.0, 50.0);
    assert(bassBoost > 2.0 && bassBoost <= 12.0);
    std::cout << "[PASS] testIso226AnchoredAt1kHz (1kHz=" << at1k << " dB, 50Hz=" << bassBoost << " dB)\n";
}

static void testTruePeakLimiterCeiling() {
    TruePeakLimiterNode lim;
    lim.configure(48000.0);
    lim.setParams(true, -0.5f, 50.0f, false);
    const float ceilingLin = std::pow(10.0f, -0.5f / 20.0f);

    std::vector<float> buf(4800 * 2);
    for (int f = 0; f < 4800; ++f) {
        const float s = 2.0f * std::sin(2.0f * 3.14159265f * 1000.0f * f / 48000.0f);
        buf[f * 2] = s;
        buf[f * 2 + 1] = s;
    }
    lim.process(buf.data(), 4800, 2);

    float maxOut = 0.0f;
    for (int f = 512; f < 4800; ++f) {
        maxOut = std::max(maxOut, std::max(std::abs(buf[f * 2]), std::abs(buf[f * 2 + 1])));
    }
    assert(maxOut <= ceilingLin + 1e-4f);
    assert(lim.gainReductionDb() > 3.0f);
    std::cout << "[PASS] testTruePeakLimiterCeiling (maxOut=" << maxOut << ", ceiling=" << ceilingLin
              << ", GR=" << lim.gainReductionDb() << " dB)\n";
}

static void testMultibandLr4SumStability() {
    MultibandCompNode mb;
    mb.configure(48000.0);
    const float splits[4] = {120.0f, 500.0f, 2200.0f, 8000.0f};
    mb.setGlobal(true, splits);
    for (std::size_t b = 0; b < 5; ++b) {
        MultibandCompNode::BandParams bp;
        bp.bypass = true;
        mb.setBand(b, bp);
    }
    std::vector<float> buf(2400 * 2);
    for (int f = 0; f < 2400; ++f) {
        const float s = 0.5f * std::sin(2.0f * 3.14159265f * 440.0f * f / 48000.0f);
        buf[f * 2] = s;
        buf[f * 2 + 1] = s;
    }
    mb.process(buf.data(), 2400, 2);
    for (float x : buf) {
        assert(std::isfinite(x) && std::abs(x) <= 1.0f);
    }
    std::cout << "[PASS] testMultibandLr4SumStability\n";
}

static void testDynamicAgcNoiseGate() {
    DynamicAgcNode agc;
    agc.configure(48000.0);
    agc.setParams(true, -14.0f, 12.0f, -55.0f);
    // Feed -80 dBFS noise floor (below -55 dBFS gate)
    std::vector<float> buf(4800 * 2, 1e-4f);
    agc.process(buf.data(), 4800, 2);
    // Gain must remain near 1.0 (not pumping noise!)
    assert(std::abs(buf[4799 * 2] - 1e-4f) < 1e-5f);
    std::cout << "[PASS] testDynamicAgcNoiseGate\n";
}

int main() {
    testIso226AnchoredAt1kHz();
    testTruePeakLimiterCeiling();
    testMultibandLr4SumStability();
    testDynamicAgcNoiseGate();
    std::cout << "All Milestone3Test cases passed.\n";
    return 0;
}
