#include "AdvancedNodes.h"
#include "ColorationNodes.h"

#include <cassert>
#include <cmath>
#include <iostream>
#include <vector>

using namespace lastwave::audio;

static void testTubeTapeAndExciterLossyBypass() {
    TubeTapeNode tube;
    tube.configure(48000.0);
    tube.setParams(true, TubeTapeNode::kTube6N1J, 12.0f, 0.7f, 1.0f, 4);

    std::vector<float> buf(2048 * 2);
    for (int f = 0; f < 2048; ++f) {
        const float s = 0.4f * std::sin(2.0f * 3.14159265f * 440.0f * f / 48000.0f);
        buf[f * 2] = s;
        buf[f * 2 + 1] = s;
    }
    tube.process(buf.data(), 2048, 2);
    for (float x : buf) assert(std::isfinite(x) && std::abs(x) <= 1.2f);

    // Exciter with lossyOnly=true and isLossless=true must be bit-exact bypass
    SpectrumExciterNode exc;
    exc.configure(48000.0);
    exc.setParams(true, 1.0f, 8000.0f, true, true);
    const std::vector<float> expected = buf;
    exc.process(buf.data(), 2048, 2);
    assert(buf == expected);
    std::cout << "[PASS] testTubeTapeAndExciterLossyBypass\n";
}

static void testSubBassReverbEchoAndPan() {
    SubHarmonicBassNode sub;
    sub.configure(48000.0);
    sub.setParams(true, 0.5f, 4.0f, 90.0f);

    RoomReverbNode rev;
    rev.configure(48000.0);
    rev.setParams(true, 0.6f, 0.4f, 1.0f, 10.0f, 0.3f);

    StereoEchoNode echo;
    echo.configure(48000.0);
    echo.setParams(true, 100.0f, 0.99f, 0.4f, 0.3f); // 0.99 clamped to 0.92

    VoiceAndPanNode vp;
    vp.configure(48000.0);
    vp.setPan(-1.0f); // Hard left

    std::vector<float> buf(4800 * 2, 0.2f);
    sub.process(buf.data(), 4800, 2);
    rev.process(buf.data(), 4800, 2);
    echo.process(buf.data(), 4800, 2);
    vp.process(buf.data(), 4800, 2);

    assert(std::abs(buf[4799 * 2 + 1]) < 1e-5f); // Hard left -> Right == 0
    assert(std::isfinite(buf[4799 * 2]));
    std::cout << "[PASS] testSubBassReverbEchoAndPan\n";
}

static void testDynamicEqAndLiveprog() {
    DynamicEqNode deq;
    deq.configure(48000.0);
    deq.setGlobal(true, false);
    DynamicEqNode::BandConfig bc;
    bc.enabled = true;
    bc.freqHz = 1000.0f;
    bc.threshDb = -20.0f;
    bc.maxGainDb = -6.0f;
    deq.setBand(0, bc);

    std::vector<float> buf(1024 * 2, 0.3f);
    deq.process(buf.data(), 1024, 2);
    for (float x : buf) assert(std::isfinite(x));

    LiveprogNode lp;
    lp.configure(48000.0);
    std::vector<LiveprogNode::SliderDecl> sliders;
    std::string err;
    const std::string script =
        "@slider1:Gain=0.5,0.0,2.0,0.05\n"
        "@sample\n"
        "spl0 = tanh(spl0 * slider1);\n"
        "spl1 = spl1 * slider1;\n";
    assert(lp.compile(script, sliders, err));
    assert(sliders.size() == 1);
    assert(sliders[0].name == "Gain");
    lp.setEnabled(true);
    lp.setSliderValue(0, 0.5f);

    float stereo[4] = {0.5f, 0.5f, -0.5f, -0.5f};
    lp.process(stereo, 2, 2);
    assert(std::abs(stereo[0] - std::tanh(0.25f)) < 1e-5f);
    assert(std::abs(stereo[1] - 0.25f) < 1e-5f);

    // Invalid script returns false with error message
    assert(!lp.compile("bad_line_without_equals", sliders, err));
    assert(!err.empty());
    std::cout << "[PASS] testDynamicEqAndLiveprog\n";
}

int main() {
    testTubeTapeAndExciterLossyBypass();
    testSubBassReverbEchoAndPan();
    testDynamicEqAndLiveprog();
    std::cout << "All Milestone4And6Test cases passed.\n";
    return 0;
}
