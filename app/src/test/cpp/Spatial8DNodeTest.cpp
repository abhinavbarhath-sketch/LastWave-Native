#include "Spatial8DNode.h"

#include <cassert>
#include <cmath>
#include <cstring>
#include <iostream>
#include <vector>

using namespace lastwave::audio;

namespace {

constexpr double kPi = 3.1415926535897932384626433832795;
constexpr int kSr = 48000;

Spatial8DParams params(int mode, float azimuthDeg, float speedHz, float wet, float room) {
    Spatial8DParams p;
    p.mode = mode;
    p.azimuthDeg = azimuthDeg;
    p.speedHz = speedHz;
    p.wetTarget = wet;
    p.roomMix = room;
    p.headYawDeg = 0.0f;
    return p;
}

void runBlocks(Spatial8DNode& node, std::vector<float>& buf, const Spatial8DParams& p) {
    constexpr std::int32_t kBlock = 1024;
    const auto frames = static_cast<std::int32_t>(buf.size() / 2);
    for (std::int32_t pos = 0; pos < frames; pos += kBlock) {
        const std::int32_t n = std::min(kBlock, frames - pos);
        node.process(buf.data() + static_cast<std::size_t>(pos) * 2, n, 2, p);
    }
}

std::vector<float> sineStereo(std::size_t frames, double freqHz, float amp) {
    std::vector<float> buf(frames * 2);
    for (std::size_t i = 0; i < frames; ++i) {
        const float s = static_cast<float>(amp * std::sin(2.0 * kPi * freqHz *
                                                         static_cast<double>(i) / kSr));
        buf[i * 2] = s;
        buf[i * 2 + 1] = s;
    }
    return buf;
}

double rmsOf(const std::vector<float>& buf, std::size_t startFrame, std::size_t frameCount) {
    double sum = 0.0;
    for (std::size_t i = startFrame; i < startFrame + frameCount; ++i) {
        const double l = buf[i * 2];
        const double r = buf[i * 2 + 1];
        sum += l * l + r * r;
    }
    return std::sqrt(sum / static_cast<double>(frameCount * 2));
}

void testDisabledIsTransparent() {
    Spatial8DNode node;
    node.configure(kSr);
    std::vector<float> buf = sineStereo(4096, 440.0, 0.5f);
    const std::vector<float> expected = buf;
    runBlocks(node, buf, params(0, 0.0f, 0.15f, 0.0f, 0.35f));
    assert(std::memcmp(buf.data(), expected.data(), buf.size() * sizeof(float)) == 0);
    assert(!node.isActive());
    std::cout << "[PASS] testDisabledIsTransparent\n";
}

void testStaticRightEarFirst() {
    Spatial8DNode node;
    node.configure(kSr);
    const auto p = params(2, 90.0f, 0.15f, 1.0f, 0.0f);
    std::vector<float> settle(4800 * 2, 0.0f);
    runBlocks(node, settle, p); // wet ramp completes, delay lines hold silence

    std::vector<float> impulse(128 * 2, 0.0f);
    impulse[0] = 1.0f;
    impulse[1] = 1.0f;
    node.process(impulse.data(), 128, 2, p);

    int peakL = -1;
    int peakR = -1;
    float bestL = -1.0f;
    float bestR = -1.0f;
    for (int i = 0; i < 64; ++i) {
        if (impulse[i * 2] > bestL) { bestL = impulse[i * 2]; peakL = i; }
        if (impulse[i * 2 + 1] > bestR) { bestR = impulse[i * 2 + 1]; peakR = i; }
    }
    // Woodworth ITD at +90 deg is ~31.5 samples @48 kHz; the far-ear LP and
    // cubic interpolation smear the peak by a couple of samples.
    const int lag = peakL - peakR;
    assert(peakR >= 0 && peakR <= 2);
    assert(lag >= 26 && lag <= 37);
    std::cout << "[PASS] testStaticRightEarFirst (lag=" << lag << ")\n";
}

void testLowFrequencyTransparency() {
    Spatial8DNode node;
    node.configure(kSr);
    std::vector<float> buf = sineStereo(28800, 100.0, 0.5f);
    const std::vector<float> dry = buf;
    runBlocks(node, buf, params(2, 90.0f, 0.15f, 1.0f, 0.0f));
    double maxLR = 0.0;
    for (std::size_t i = 24000; i < 28800; ++i) {
        maxLR = std::max(maxLR, static_cast<double>(std::abs(buf[i * 2] - buf[i * 2 + 1])));
    }
    const double outRms = rmsOf(buf, 24000, 4800);
    const double dryRms = rmsOf(dry, 24000, 4800);
    // The 280 Hz LR4 split keeps LF diotic (maxLR ~0) and magnitude-coherent
    // (RMS preserved). Absolute LF phase rotates as in any minimum-phase
    // crossover — inaudible, and interaural coherence is what the image and
    // ear pressure depend on. (Sample-exact-vs-dry was the wrong criterion:
    // measured maxDiff 0.46 is pure phase rotation, maxLR 0.007.)
    assert(std::abs(outRms / dryRms - 1.0) < 0.02);
    assert(maxLR < 0.02);
    std::cout << "[PASS] testLowFrequencyTransparency (rmsRatio=" << outRms / dryRms
              << ", maxLR=" << maxLR << ")\n";
}

void testOrbitPowerIsStable() {
    auto measure = [](float azimuthDeg) {
        Spatial8DNode node;
        node.configure(kSr);
        std::vector<float> buf = sineStereo(28800, 1000.0, 0.5f);
        runBlocks(node, buf, params(2, azimuthDeg, 0.15f, 1.0f, 0.0f));
        return rmsOf(buf, 24000, 4800);
    };
    const double front = measure(0.0f);
    const double side = measure(90.0f);
    const double db = 20.0 * std::log10(side / front);
    // Equal-power ILD removes the gain dip; the far-ear LP at 1 kHz costs a
    // fraction of a dB, hence the 1 dB bound rather than sample-exactness.
    assert(std::abs(db) < 1.0);
    std::cout << "[PASS] testOrbitPowerIsStable (side-front=" << db << " dB)\n";
}

void testOrbitAdvances() {
    Spatial8DNode node;
    node.configure(kSr);
    std::vector<float> buf = sineStereo(kSr, 220.0, 0.25f);
    runBlocks(node, buf, params(1, 0.0f, 0.5f, 1.0f, 0.0f));
    const float az = node.azimuthDeg();
    assert(std::abs(std::abs(az) - 180.0f) < 4.0f); // 0.5 Hz * 1 s = half turn
    std::cout << "[PASS] testOrbitAdvances (azimuth=" << az << ")\n";
}

void testSilenceStaysSilentAndTailDecays() {
    Spatial8DNode node;
    node.configure(kSr);
    const auto p = params(2, 0.0f, 0.15f, 1.0f, 1.0f);
    std::vector<float> buf(kSr * 2, 0.0f);
    buf[0] = 0.8f;
    buf[1] = 0.8f;
    runBlocks(node, buf, p);
    for (float s : buf) assert(std::isfinite(s));
    const double tail = rmsOf(buf, kSr - 4800, 4800);
    assert(tail < 0.01);
    std::cout << "[PASS] testSilenceStaysSilentAndTailDecays (tailRms=" << tail << ")\n";
}

void testDisableRampDownClearsState() {
    Spatial8DNode node;
    node.configure(kSr);
    std::vector<float> tone = sineStereo(9600, 440.0, 0.5f);
    runBlocks(node, tone, params(1, 0.0f, 0.15f, 1.0f, 0.5f));
    assert(node.isActive());

    std::vector<float> silence(9600 * 2, 0.0f);
    runBlocks(node, silence, params(0, 0.0f, 0.15f, 0.0f, 0.35f));
    assert(!node.isActive());
    assert(node.currentWet() == 0.0f);

    // Replaying an impulse now must not resurrect stale delay-line audio.
    std::vector<float> impulse(256 * 2, 0.0f);
    impulse[0] = 1.0f;
    impulse[1] = 1.0f;
    const std::vector<float> expected = impulse;
    node.process(impulse.data(), 256, 2, params(0, 0.0f, 0.15f, 0.0f, 0.35f));
    assert(std::memcmp(impulse.data(), expected.data(), impulse.size() * sizeof(float)) == 0);
    std::cout << "[PASS] testDisableRampDownClearsState\n";
}

} // namespace

int main() {
    testDisabledIsTransparent();
    testStaticRightEarFirst();
    testLowFrequencyTransparency();
    testOrbitPowerIsStable();
    testOrbitAdvances();
    testSilenceStaysSilentAndTailDecays();
    testDisableRampDownClearsState();
    std::cout << "All Spatial8DNodeTest cases passed.\n";
    return 0;
}
