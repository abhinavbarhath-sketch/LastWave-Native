#include "SofaHrtfConvolver.h"

#include <algorithm>
#include <cmath>
#include <mysofa.h>

namespace lastwave::audio::spatial {

namespace {
constexpr float kDegToRad = 0.017453292519943295f;
}

SofaHrtfConvolver::~SofaHrtfConvolver() {
    unloadSofa();
}

void SofaHrtfConvolver::configure(double sampleRate) noexcept {
    sampleRate_ = std::clamp(sampleRate, 8000.0, 384000.0);
    reset();
}

void SofaHrtfConvolver::reset() noexcept {
    inRingL_.fill(0.0f);
    inRingR_.fill(0.0f);
    writeIdx_ = 0;
    crossfadeRemaining_ = 0;
    lastQueryTheta_ = 999.0f;
    lastQueryPhi_ = 999.0f;
    queryCooldown_ = 0;
}

bool SofaHrtfConvolver::loadSofaBytes(const uint8_t* data, int32_t sizeBytes) noexcept {
    if (data == nullptr || sizeBytes <= 0) return false;
    int filterLen = 0;
    int err = 0;
    MYSOFA_EASY* next = mysofa_open_data(
        reinterpret_cast<const char*>(data),
        sizeBytes,
        static_cast<float>(sampleRate_),
        &filterLen,
        &err);
    if (next == nullptr || err != MYSOFA_OK || filterLen <= 0 || filterLen > kMaxIrLen) {
        if (next != nullptr) mysofa_close(next);
        return false;
    }

    int32_t measurements = 0;
    if (next->hrtf != nullptr) {
        measurements = static_cast<int32_t>(next->hrtf->M);
    }

    std::lock_guard<std::mutex> lock(sofaMutex_);
    irLen_.store(filterLen, std::memory_order_release);
    gridCount_.store(measurements, std::memory_order_release);
    lastQueryTheta_ = 999.0f;
    lastQueryPhi_ = 999.0f;
    MYSOFA_EASY* old = activeHandle_.exchange(next, std::memory_order_acq_rel);
    if (old != nullptr) {
        // Control-thread only: wait for any in-flight audio callback to finish
        // reading the previous handle before closing it (audio thread never locks).
        while (audioInUse_.load(std::memory_order_acquire) > 0) {
        }
        mysofa_close(old);
    }
    return true;
}

void SofaHrtfConvolver::unloadSofa() noexcept {
    std::lock_guard<std::mutex> lock(sofaMutex_);
    MYSOFA_EASY* old = activeHandle_.exchange(nullptr, std::memory_order_acq_rel);
    irLen_.store(0, std::memory_order_release);
    gridCount_.store(0, std::memory_order_release);
    if (old != nullptr) {
        while (audioInUse_.load(std::memory_order_acquire) > 0) {
        }
        mysofa_close(old);
    }
}

void SofaHrtfConvolver::updateFirForAngle(MYSOFA_EASY* h, float thetaDeg, float phiDeg) noexcept {
    if (h == nullptr) return;
    const int32_t len = irLen_.load(std::memory_order_acquire);
    if (len <= 0) return;

    // SOFA Cartesian: X = forward, Y = left, Z = up
    const float azRad = -thetaDeg * kDegToRad;
    const float elRad = phiDeg * kDegToRad;
    const float cosEl = std::cos(elRad);
    const float x = std::cos(azRad) * cosEl;
    const float y = std::sin(azRad) * cosEl;
    const float z = std::sin(elRad);

    FirSlot& target = usingSlotB_ ? slotA_ : slotB_;
    float dL = 0.0f, dR = 0.0f;
    mysofa_getfilter_float(h, x, y, z, target.irL.data(), target.irR.data(), &dL, &dR);
    target.delayL = std::clamp(static_cast<int32_t>(dL * static_cast<float>(sampleRate_)), 0, 256);
    target.delayR = std::clamp(static_cast<int32_t>(dR * static_cast<float>(sampleRate_)), 0, 256);
    target.len = std::min(len, kMaxIrLen);

    usingSlotB_ = !usingSlotB_;
    crossfadeRemaining_ = kCrossfadeSamples;
    lastQueryTheta_ = thetaDeg;
    lastQueryPhi_ = phiDeg;
}

bool SofaHrtfConvolver::processBinaural(
    float inL,
    float inR,
    float thetaDeg,
    float phiDeg,
    float& outL,
    float& outR) noexcept {
    audioInUse_.fetch_add(1, std::memory_order_acq_rel);
    MYSOFA_EASY* h = activeHandle_.load(std::memory_order_acquire);
    if (h == nullptr) {
        audioInUse_.fetch_sub(1, std::memory_order_release);
        return false;
    }

    if (queryCooldown_ > 0) {
        --queryCooldown_;
    } else if (std::abs(thetaDeg - lastQueryTheta_) > 1.5f || std::abs(phiDeg - lastQueryPhi_) > 1.5f) {
        updateFirForAngle(h, thetaDeg, phiDeg);
        queryCooldown_ = 32;
    }

    inRingL_[writeIdx_] = inL;
    inRingR_[writeIdx_] = inR;

    const FirSlot& cur = usingSlotB_ ? slotB_ : slotA_;
    const FirSlot& prev = usingSlotB_ ? slotA_ : slotB_;

    auto convolveSlot = [&](const FirSlot& s, float& sL, float& sR) noexcept {
        float accL = 0.0f, accR = 0.0f;
        const int32_t len = s.len;
        for (int32_t k = 0; k < len; ++k) {
            const int32_t idxL = (writeIdx_ - k - s.delayL + kRingSize) & (kRingSize - 1);
            const int32_t idxR = (writeIdx_ - k - s.delayR + kRingSize) & (kRingSize - 1);
            accL += inRingL_[idxL] * s.irL[k];
            accR += inRingR_[idxR] * s.irR[k];
        }
        sL = accL;
        sR = accR;
    };

    float curL = 0.0f, curR = 0.0f;
    convolveSlot(cur, curL, curR);

    if (crossfadeRemaining_ > 0) {
        float prevL = 0.0f, prevR = 0.0f;
        convolveSlot(prev, prevL, prevR);
        const float alpha = 1.0f - (static_cast<float>(crossfadeRemaining_) / static_cast<float>(kCrossfadeSamples));
        outL = prevL + alpha * (curL - prevL);
        outR = prevR + alpha * (curR - prevR);
        --crossfadeRemaining_;
    } else {
        outL = curL;
        outR = curR;
    }

    writeIdx_ = (writeIdx_ + 1) & (kRingSize - 1);
    audioInUse_.fetch_sub(1, std::memory_order_release);
    return true;
}

} // namespace lastwave::audio::spatial
