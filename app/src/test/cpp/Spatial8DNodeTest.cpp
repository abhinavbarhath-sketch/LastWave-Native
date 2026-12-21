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
    // Legacy-neutral extended fields: the original node had a fixed 280 Hz
    // crossover, per-ear (non-mono) lows, full-orbit Mid and no distance
    // darkening. Legacy tests pin that configuration; new spec tests below
    // opt into the Phase 1+ behavior explicitly.
    p.bassAnchor = 0;
    p.bassCutoffHz = 280.0f;
    p.vocalLock = 1.0f;
    p.distanceM = 1.5f;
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

void testCrossoverFlatSum() {
    // LR4 property: LP+HP recombine flat. At front azimuth the spatial path
    // is identity, so steady-state RMS must track dry within +/-0.1 dB.
    for (const double freq : {50.0, 100.0, 120.0, 250.0, 1000.0}) {
        Spatial8DNode node;
        node.configure(kSr);
        auto p = params(2, 0.0f, 0.15f, 1.0f, 0.0f);
        p.bassCutoffHz = 120.0f;
        p.distanceM = 1.5f; // reference distance: gainDist = 1 (air LP costs <0.05 dB @1 kHz)
        std::vector<float> buf = sineStereo(28800, freq, 0.5f);
        const std::vector<float> dry = buf;
        runBlocks(node, buf, p);
        const double ratioDb = 20.0 * std::log10(rmsOf(buf, 24000, 4800) / rmsOf(dry, 24000, 4800));
        assert(std::abs(ratioDb) < 0.1);
    }
    std::cout << "[PASS] testCrossoverFlatSum\n";
}

void testBassAnchorMono() {
    Spatial8DNode node;
    node.configure(kSr);
    auto p = params(2, 90.0f, 0.15f, 1.0f, 0.0f);
    p.bassAnchor = 1;
    p.bassCutoffHz = 120.0f;
    std::vector<float> buf(28800 * 2);
    for (std::size_t i = 0; i < 28800; ++i) {
        const float s = static_cast<float>(0.5 * std::sin(2.0 * kPi * 40.0 * static_cast<double>(i) / kSr));
        buf[i * 2] = s;
        buf[i * 2 + 1] = s * 0.5f; // asymmetric lows must anchor to mono
    }
    runBlocks(node, buf, p);
    double maxLR = 0.0;
    for (std::size_t i = 24000; i < 28800; ++i) {
        maxLR = std::max(maxLR, static_cast<double>(std::abs(buf[i * 2] - buf[i * 2 + 1])));
    }
    assert(maxLR < 0.02);
    std::cout << "[PASS] testBassAnchorMono (maxLR=" << maxLR << ")\n";
}

void testVocalLockGroundsCenter() {
    const auto measureMaxLR = [](float vocalLock) {
        Spatial8DNode node;
        node.configure(kSr);
        auto p = params(2, 90.0f, 0.15f, 1.0f, 0.0f);
        p.vocalLock = vocalLock;
        p.bassCutoffHz = 120.0f;
        std::vector<float> buf = sineStereo(28800, 300.0, 0.5f); // pure Mid (L=R)
        runBlocks(node, buf, p);
        double maxLR = 0.0;
        for (std::size_t i = 24000; i < 28800; ++i) {
            maxLR = std::max(maxLR, static_cast<double>(std::abs(buf[i * 2] - buf[i * 2 + 1])));
        }
        return maxLR;
    };
    const double locked = measureMaxLR(0.0f);
    const double free = measureMaxLR(1.0f);
    assert(locked < 0.02);
    assert(free > 0.2);
    std::cout << "[PASS] testVocalLockGroundsCenter (locked=" << locked << ", free=" << free << ")\n";
}

void testTrajectoriesBounded() {
    {
        Spatial8DNode node;
        node.configure(kSr);
        auto p = params(3, 0.0f, 0.5f, 1.0f, 0.0f); // figure-8 (0.5 Hz: full period in the 2 s buffer)
        std::vector<float> buf = sineStereo(kSr * 2, 440.0, 0.25f);
        float minAz = 1e9f;
        float maxAz = -1e9f;
        for (std::size_t pos = 0; pos + 2048 <= buf.size() / 2; pos += 1024) {
            node.process(buf.data() + pos * 2, 1024, 2, p);
            const float az = node.azimuthDeg();
            minAz = std::min(minAz, az);
            maxAz = std::max(maxAz, az);
        }
        assert(minAz < -100.0f && maxAz > 100.0f);
        assert(maxAz <= 155.0f && minAz >= -155.0f);
    }
    {
        Spatial8DNode node;
        node.configure(kSr);
        auto p = params(4, 0.0f, 0.5f, 1.0f, 0.0f); // pendulum, 90 deg arc
        p.arcDeg = 90.0f;
        std::vector<float> buf = sineStereo(kSr * 2, 440.0, 0.25f);
        float minAz = 1e9f;
        float maxAz = -1e9f;
        for (std::size_t pos = 0; pos + 2048 <= buf.size() / 2; pos += 1024) {
            node.process(buf.data() + pos * 2, 1024, 2, p);
            const float az = node.azimuthDeg();
            minAz = std::min(minAz, az);
            maxAz = std::max(maxAz, az);
        }
        assert(minAz < -80.0f && maxAz > 80.0f);
        assert(maxAz <= 95.0f && minAz >= -95.0f);
    }
    std::cout << "[PASS] testTrajectoriesBounded\n";
}

void testDistanceAttenuation() {
    const auto measure = [](float distanceM) {
        Spatial8DNode node;
        node.configure(kSr);
        auto p = params(2, 0.0f, 0.15f, 1.0f, 0.0f);
        p.distanceM = distanceM;
        std::vector<float> buf = sineStereo(28800, 1000.0, 0.5f);
        runBlocks(node, buf, p);
        return rmsOf(buf, 24000, 4800);
    };
    const double nearRms = measure(0.5f);
    const double farRms = measure(10.0f);
    assert(farRms < nearRms * 0.35);
    std::cout << "[PASS] testDistanceAttenuation (ratio=" << farRms / nearRms << ")\n";
}

void testRapidSweepStaysFinite() {
    Spatial8DNode node;
    node.configure(kSr);
    std::uint32_t seed = 12345;
    const auto nextRandom = [&seed]() {
        seed = seed * 1664525u + 1013904223u;
        return static_cast<float>(seed >> 8) / 16777216.0f;
    };
    for (int block = 0; block < 200; ++block) {
        auto p = params(2, (nextRandom() - 0.5f) * 360.0f, 0.15f, 1.0f, nextRandom() * 0.5f);
        p.elevationDeg = (nextRandom() - 0.5f) * 135.0f;
        p.distanceM = 0.5f + nextRandom() * 9.5f;
        p.vocalLock = nextRandom();
        p.bassCutoffHz = 60.0f + nextRandom() * 140.0f;
        p.headYawDeg = (nextRandom() - 0.5f) * 360.0f;
        p.headPitchDeg = (nextRandom() - 0.5f) * 90.0f;
        std::vector<float> buf(1024 * 2);
        for (auto& s : buf) s = (nextRandom() - 0.5f) * 1.6f;
        node.process(buf.data(), 1024, 2, p);
        for (const float s : buf) {
            assert(std::isfinite(s));
            assert(std::abs(s) <= 0.892f);
        }
    }
    std::cout << "[PASS] testRapidSweepStaysFinite\n";
}

void testLimiterCeiling() {
    Spatial8DNode node;
    node.configure(kSr);
    auto p = params(2, 0.0f, 0.15f, 1.0f, 0.0f);
    p.distanceM = 0.5f;
    std::vector<float> buf = sineStereo(28800, 1000.0, 2.0f); // hot input
    runBlocks(node, buf, p);
    float peak = 0.0f;
    for (std::size_t i = 24000; i < 28800; ++i) {
        peak = std::max({peak, std::abs(buf[i * 2]), std::abs(buf[i * 2 + 1])});
    }
    assert(peak <= 0.8913f);
    assert(node.gainReductionDb() > 0.0f);
    std::cout << "[PASS] testLimiterCeiling (peak=" << peak << ", gr=" << node.gainReductionDb() << ")\n";
}

void testHrtfHotSwap() {
    Spatial8DNode node;
    node.configure(kSr);
    assert(node.hasHrtfGrid()); // built-in procedural grid
    const std::array<float, 4> azs{-180.0f, -90.0f, 0.0f, 90.0f};
    const std::array<float, 4> els{0.0f, 0.0f, 0.0f, 0.0f};
    constexpr std::size_t kTaps = 64;
    std::vector<float> firL(4 * kTaps, 0.0f);
    std::vector<float> firR(4 * kTaps, 0.0f);
    for (std::size_t d = 0; d < 4; ++d) {
        firL[d * kTaps + 10] = 1.0f;
        firR[d * kTaps + 10] = 1.0f;
    }
    assert(node.loadHrtfGrid(azs.data(), els.data(), firL.data(), firR.data(), 4, kTaps));
    assert(node.hrtfProfileId() == 2);
    assert(!node.loadHrtfGrid(azs.data(), els.data(), firL.data(), firR.data(), 4, 9999));

    auto p = params(1, 0.0f, 0.15f, 1.0f, 0.2f);
    p.hrtfEnabled = 1;
    std::vector<float> buf = sineStereo(14400, 440.0, 0.4f);
    const auto runHalf = [&node, &p](std::vector<float>& b, std::size_t frames) {
        for (std::size_t pos = 0; pos < frames; pos += 256) {
            const std::size_t n = std::min<std::size_t>(256, frames - pos);
            node.process(b.data() + pos * 2, static_cast<std::int32_t>(n), 2, p);
        }
    };
    runHalf(buf, buf.size() / 2);
    // Hot-swap mid-stream: the dual-convolver fade must stay finite/bounded.
    for (std::size_t d = 0; d < 4; ++d) {
        firL[d * kTaps + 20] = 0.5f;
        firR[d * kTaps + 20] = 0.5f;
    }
    assert(node.loadHrtfGrid(azs.data(), els.data(), firL.data(), firR.data(), 4, kTaps));
    runHalf(buf, buf.size() / 2);
    for (const float s : buf) assert(std::isfinite(s) && std::abs(s) <= 0.892f);

    node.clearHrtfGrid();
    assert(node.hrtfProfileId() == 0);
    assert(!node.hasHrtfGrid());
    std::vector<float> buf2 = sineStereo(4800, 440.0, 0.4f);
    runBlocks(node, buf2, p); // FIR requested but no grid: analytical fallback
    for (const float s : buf2) assert(std::isfinite(s));
    std::cout << "[PASS] testHrtfHotSwap\n";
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
    testCrossoverFlatSum();
    testBassAnchorMono();
    testVocalLockGroundsCenter();
    testTrajectoriesBounded();
    testDistanceAttenuation();
    testRapidSweepStaysFinite();
    testLimiterCeiling();
    testHrtfHotSwap();
    std::cout << "All Spatial8DNodeTest cases passed.\n";
    return 0;
}
