#include "SofaHrtfProcessor.h"
#include "mysofa.h"
#include <algorithm>
#include <cmath>

namespace lastwave::dsp {

void SofaHrtfProcessor::prepare(double sampleRate) noexcept {
    sampleRate_ = sampleRate > 1.0 ? sampleRate : 48000.0;
    reset();
}

void SofaHrtfProcessor::reset() noexcept {
    for (auto& l : layers_) {
        l.histMono.fill(0.0f);
        l.histL.fill(0.0f);
        l.histR.fill(0.0f);
        l.writePos = 0;
        l.crossfadePos = kCrossfadeSamples;
        l.lastAzDeg = 999.0f;
        l.lastElDeg = 999.0f;
        l.lastSofaId = -1;
        l.airLpState = 0.0f;
        l.shadowLpL = 0.0f;
        l.shadowLpR = 0.0f;
        l.activeFir.irL.fill(0.0f);
        l.activeFir.irR.fill(0.0f);
        l.activeFir.irL[0] = 1.0f;
        l.activeFir.irR[0] = 1.0f;
        l.activeFir.length = 1;
        l.targetFir = l.activeFir;
    }
}

void SofaHrtfProcessor::setSofaHandle(MYSOFA_EASY* easy, int32_t filterLength, int32_t sofaId) noexcept {
    sofa_ = easy;
    sofaFilterLen_ = std::clamp(filterLength, 1, kMaxFirTaps);
    sofaId_ = sofaId;
    for (auto& l : layers_) {
        l.lastSofaId = -1; // Force click-free FIR crossfade to new SOFA on next block
    }
}

float SofaHrtfProcessor::readFractional(
    const std::array<float, kDelayLineSize>& buf,
    std::size_t writePos,
    float delaySamples) noexcept {
    const float clamped = std::clamp(delaySamples, 0.0f, static_cast<float>(kDelayLineSize - 4));
    const int32_t idxInt = static_cast<int32_t>(clamped);
    const float frac = clamped - static_cast<float>(idxInt);

    const std::size_t p0 = (writePos - static_cast<std::size_t>(idxInt) + 1u) & kDelayMask;
    const std::size_t p1 = (writePos - static_cast<std::size_t>(idxInt)) & kDelayMask;
    const std::size_t p2 = (writePos - static_cast<std::size_t>(idxInt) - 1u) & kDelayMask;
    const std::size_t p3 = (writePos - static_cast<std::size_t>(idxInt) - 2u) & kDelayMask;

    const float y0 = buf[p0];
    const float y1 = buf[p1];
    const float y2 = buf[p2];
    const float y3 = buf[p3];

    // 4-point Catmull-Rom / cubic Hermite interpolation
    const float c0 = y1;
    const float c1 = 0.5f * (y2 - y0);
    const float c2 = y0 - 2.5f * y1 + 2.0f * y2 - 0.5f * y3;
    const float c3 = 0.5f * (y3 - y0) + 1.5f * (y1 - y2);
    return ((c3 * frac + c2) * frac + c1) * frac + c0;
}

float SofaHrtfProcessor::convolveSample(
    const std::array<float, kDelayLineSize>& buf,
    std::size_t writePos,
    const std::array<float, kMaxFirTaps>& ir,
    int32_t len) noexcept {
    float acc0 = 0.0f;
    float acc1 = 0.0f;
    float acc2 = 0.0f;
    float acc3 = 0.0f;
    int32_t k = 0;
    for (; k + 3 < len; k += 4) {
        acc0 += buf[(writePos - static_cast<std::size_t>(k)) & kDelayMask] * ir[k];
        acc1 += buf[(writePos - static_cast<std::size_t>(k + 1)) & kDelayMask] * ir[k + 1];
        acc2 += buf[(writePos - static_cast<std::size_t>(k + 2)) & kDelayMask] * ir[k + 2];
        acc3 += buf[(writePos - static_cast<std::size_t>(k + 3)) & kDelayMask] * ir[k + 3];
    }
    float acc = (acc0 + acc1) + (acc2 + acc3);
    for (; k < len; ++k) {
        acc += buf[(writePos - static_cast<std::size_t>(k)) & kDelayMask] * ir[k];
    }
    return acc;
}

void SofaHrtfProcessor::loadFirForPose(LayerState& layer, const LayerPose& pose, bool useSofa) noexcept {
    constexpr float kDegToRad = 0.01745329251994329577f;
    FirSlot next{};
    if (useSofa && sofa_ != nullptr && sofaFilterLen_ > 0) {
        // Convert (azimuthDeg + = right, elevationDeg, distanceM) to SOFA Cartesian:
        // X = forward, Y = left (+left, so -right), Z = up
        const float azRad = pose.azimuthDeg * kDegToRad;
        const float elRad = pose.elevationDeg * kDegToRad;
        const float cosEl = std::cos(elRad);
        const float x = pose.distanceM * cosEl * std::cos(azRad);
        const float y = -pose.distanceM * cosEl * std::sin(azRad);
        const float z = pose.distanceM * std::sin(elRad);

        float delaySecL = 0.0f;
        float delaySecR = 0.0f;
        next.length = std::clamp(sofaFilterLen_, 1, kMaxFirTaps);
        mysofa_getfilter_float(
            sofa_,
            x, y, z,
            next.irL.data(),
            next.irR.data(),
            &delaySecL,
            &delaySecR);
        next.delaySamplesL = std::max(0.0f, delaySecL * static_cast<float>(sampleRate_));
        next.delaySamplesR = std::max(0.0f, delaySecR * static_cast<float>(sampleRate_));
    } else {
        // Analytical Woodworth ITD + frequency-weighted ILD fallback
        const float azRad = pose.azimuthDeg * kDegToRad;
        const float elRad = pose.elevationDeg * kDegToRad;
        const float cosEl = std::cos(elRad);
        const float absAz = std::abs(azRad);
        const float folded = (absAz <= 1.5707963f) ? absAz : (3.1415926f - absAz);
        const float itdSec = (0.0875f / 343.0f) * (folded + std::sin(folded)) * cosEl;
        const float itdSamples = itdSec * static_cast<float>(sampleRate_);
        next.delaySamplesL = (azRad >= 0.0f) ? itdSamples : 0.0f;
        next.delaySamplesR = (azRad < 0.0f) ? itdSamples : 0.0f;

        const float side = std::abs(std::sin(azRad)) * cosEl;
        const float farGain = 1.0f - 0.48f * side;
        next.length = 1;
        next.irL[0] = (azRad >= 0.0f) ? farGain : 1.0f;
        next.irR[0] = (azRad < 0.0f) ? farGain : 1.0f;
    }

    layer.activeFir = layer.targetFir;
    layer.targetFir = next;
    layer.crossfadePos = 0;
    layer.lastAzDeg = pose.azimuthDeg;
    layer.lastElDeg = pose.elevationDeg;
    layer.lastSofaId = sofaId_;
}

void SofaHrtfProcessor::processLayerAndAccumulate(
    int32_t layerIndex,
    const float* inMono,
    float* outL,
    float* outR,
    int32_t frameCount,
    const LayerPose& pose,
    bool useSofaHrtf) noexcept {
    if (layerIndex < 0 || layerIndex >= kNumLayers || frameCount <= 0) return;
    LayerState& layer = layers_[layerIndex];

    const float dAz = std::abs(OrbitChoreographer::wrapDeg(pose.azimuthDeg - layer.lastAzDeg));
    const float dEl = std::abs(pose.elevationDeg - layer.lastElDeg);
    const bool sofaChanged = (useSofaHrtf && sofa_ != nullptr && layer.lastSofaId != sofaId_);
    if (sofaChanged || dAz > 1.5f || dEl > 1.5f) {
        loadFirForPose(layer, pose, useSofaHrtf);
    }

    // Air absorption one-pole LPF coefficient
    constexpr float kTwoPi = 6.28318530718f;
    const float airAlpha = std::clamp(
        1.0f - std::exp(-kTwoPi * pose.airAbsorptionCutoffHz / static_cast<float>(sampleRate_)),
        0.02f, 1.0f);
    const float distGain = pose.distanceGain;

    for (int32_t i = 0; i < frameCount; ++i) {
        // Air absorption LPF + distance gain
        layer.airLpState += (inMono[i] * distGain - layer.airLpState) * airAlpha;
        const float x = layer.airLpState;

        const std::size_t w = (layer.writePos + 1u) & kDelayMask;
        layer.writePos = w;
        layer.histMono[w] = x;

        const float fracTargetL = readFractional(layer.histMono, w, layer.targetFir.delaySamplesL);
        const float fracTargetR = readFractional(layer.histMono, w, layer.targetFir.delaySamplesR);
        layer.histL[w] = fracTargetL;
        layer.histR[w] = fracTargetR;

        float targetL = fracTargetL;
        float targetR = fracTargetR;
        if (layer.targetFir.length > 1) {
            targetL = convolveSample(layer.histL, w, layer.targetFir.irL, layer.targetFir.length);
            targetR = convolveSample(layer.histR, w, layer.targetFir.irR, layer.targetFir.length);
        } else {
            targetL *= layer.targetFir.irL[0];
            targetR *= layer.targetFir.irR[0];
        }

        float sampleL = targetL;
        float sampleR = targetR;
        if (layer.crossfadePos < kCrossfadeSamples) {
            const float activeL = (layer.activeFir.length > 1)
                ? convolveSample(layer.histL, w, layer.activeFir.irL, layer.activeFir.length)
                : fracTargetL * layer.activeFir.irL[0];
            const float activeR = (layer.activeFir.length > 1)
                ? convolveSample(layer.histR, w, layer.activeFir.irR, layer.activeFir.length)
                : fracTargetR * layer.activeFir.irR[0];

            const float alpha = static_cast<float>(layer.crossfadePos) / static_cast<float>(kCrossfadeSamples);
            sampleL = activeL * (1.0f - alpha) + targetL * alpha;
            sampleR = activeR * (1.0f - alpha) + targetR * alpha;
            ++layer.crossfadePos;
        }

        outL[i] += sampleL;
        outR[i] += sampleR;
    }
}

} // namespace lastwave::dsp
