#include "ConvolverNode.h"
#include "ParametricEq.h"
#include "VdcParser.h"

#include <cassert>
#include <cmath>
#include <iostream>
#include <vector>

using namespace lastwave::audio;

static void testPerChannelPeqAndNotch() {
    ParametricEq eq;
    eq.configure(48000.0, 2);

    std::int32_t lTypes[1] = {ParametricEq::kNotch};
    float lFreqs[1] = {1000.0f};
    float lGains[1] = {0.0f};
    float lQs[1] = {4.0f};
    std::uint8_t lOn[1] = {1};

    std::int32_t rTypes[1] = {ParametricEq::kPeaking};
    float rFreqs[1] = {1000.0f};
    float rGains[1] = {0.0f};
    float rQs[1] = {1.0f};
    std::uint8_t rOn[1] = {1};

    ParametricEq::publishPerChannel(
        true, false, 0.0f,
        lTypes, lFreqs, lGains, lQs, lOn, 1,
        rTypes, rFreqs, rGains, rQs, rOn, 1);

    constexpr int frames = 4800;
    std::vector<float> buf(frames * 2);
    for (int f = 0; f < frames; ++f) {
        const float s = std::sin(2.0f * 3.14159265f * 1000.0f * f / 48000.0f) * 0.5f;
        buf[f * 2] = s;
        buf[f * 2 + 1] = s;
    }
    assert(eq.process(buf.data(), frames, 2));

    // Measure steady-state RMS in second half: Left should be notched (< 0.05), Right untouched (~0.35)
    double sumL = 0.0, sumR = 0.0;
    for (int f = frames / 2; f < frames; ++f) {
        sumL += buf[f * 2] * buf[f * 2];
        sumR += buf[f * 2 + 1] * buf[f * 2 + 1];
    }
    const double rmsL = std::sqrt(sumL / (frames / 2));
    const double rmsR = std::sqrt(sumR / (frames / 2));
    assert(rmsL < 0.05);
    assert(rmsR > 0.30);
    std::cout << "[PASS] testPerChannelPeqAndNotch (rmsL=" << rmsL << ", rmsR=" << rmsR << ")\n";
}

static void testConvolverImpulse() {
    ConvolverNode conv;
    conv.configure(48000.0);
    std::vector<float> ir(512, 0.0f);
    ir[0] = 1.0f; // Dirac impulse
    assert(conv.loadImpulseResponse(ir.data(), ir.size(), 1, false));
    conv.setParams(true, 1.0f, 0.0f);

    std::vector<float> audio(1024 * 2, 0.0f);
    audio[0] = 0.5f;
    audio[1] = -0.5f;
    conv.process(audio.data(), 1024, 2);

    // Block size 512: output appears at frame 512
    assert(std::abs(audio[512 * 2] - 0.5f) < 1e-4f);
    assert(std::abs(audio[512 * 2 + 1] + 0.5f) < 1e-4f);
    std::cout << "[PASS] testConvolverImpulse\n";
}

static void testVdcParserAndStabilityGuard() {
    // One stable identity section + one unstable pole section (a2 = 1.5)
    const std::string vdcText =
        "# Sample DDC\n"
        "SR_48000:1.0,0.0,0.0,1.0,0.0,0.0,1.0,0.0,0.0,1.0,0.0,1.5\n";
    std::vector<VdcRateBank> banks;
    assert(VdcParser::parse(vdcText, banks));
    assert(banks.size() == 1);
    assert(banks[0].sampleRate == 48000);
    assert(banks[0].sections.size() == 1); // Unstable section rejected!

    VdcNode vdc;
    vdc.configure(48000.0);
    assert(vdc.loadBanks(banks));
    vdc.setParams(true, 1.0f);
    float buf[4] = {0.3f, -0.3f, 0.7f, -0.7f};
    vdc.process(buf, 2, 2);
    assert(std::abs(buf[0] - 0.3f) < 1e-6f);
    std::cout << "[PASS] testVdcParserAndStabilityGuard\n";
}

static void testLinearPhaseGeqLatency() {
    LinearPhaseGeqNode geq;
    geq.configure(48000.0);
    assert(geq.latencySamples() == 0);
    float gains[15]{};
    geq.setBands(true, gains, 15);
    assert(geq.latencySamples() == 2048);
    std::vector<float> buf(4096 * 2, 0.1f);
    geq.process(buf.data(), 4096, 2);
    std::cout << "[PASS] testLinearPhaseGeqLatency\n";
}

int main() {
    testPerChannelPeqAndNotch();
    testConvolverImpulse();
    testVdcParserAndStabilityGuard();
    testLinearPhaseGeqLatency();
    std::cout << "All Milestone2Test cases passed.\n";
    return 0;
}
