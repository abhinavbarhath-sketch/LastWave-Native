/*
 * Copyright (C) 2026 LastWave Authors (https://github.com/Clash-Projects/LastWave-Native)
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

#include "DspGraph.h"

#include <algorithm>
#include <cmath>

#if defined(__x86_64__) || defined(_M_X64) || defined(__i386__) || defined(_M_IX86)
#include <xmmintrin.h>
#include <pmmintrin.h>
#endif

namespace lastwave::audio {

namespace {
constexpr double kPi = 3.1415926535897932384626433832795;

float linearToDbfs(float linear) noexcept {
    if (!(linear > 1e-6f)) return -120.0f;
    return 20.0f * std::log10(linear);
}
} // namespace

FtzDazGuard::FtzDazGuard() noexcept {
#if defined(__aarch64__)
    std::uint64_t fpcr = 0;
    __asm__ __volatile__("mrs %0, fpcr" : "=r"(fpcr));
    prevFpcr_ = fpcr;
    fpcr |= (1ULL << 24); // FZ (Flush-to-zero)
    __asm__ __volatile__("msr fpcr, %0" : : "r"(fpcr));
#elif defined(__x86_64__) || defined(_M_X64) || defined(__i386__) || defined(_M_IX86)
    prevMxcsr_ = _mm_getcsr();
    _mm_setcsr(prevMxcsr_ | 0x8040U); // FTZ (bit 15) + DAZ (bit 6)
#endif
}

FtzDazGuard::~FtzDazGuard() noexcept {
#if defined(__aarch64__)
    __asm__ __volatile__("msr fpcr, %0" : : "r"(prevFpcr_));
#elif defined(__x86_64__) || defined(_M_X64) || defined(__i386__) || defined(_M_IX86)
    _mm_setcsr(prevMxcsr_);
#endif
}

void SmoothVolumeController::configure(double sampleRate) noexcept {
    sampleRate_ = (sampleRate > 0.0) ? sampleRate : 48000.0;
}

void SmoothVolumeController::setTarget(float targetGain, float rampMs) noexcept {
    const float safeGain = std::isfinite(targetGain) ? std::clamp(targetGain, 0.0f, 4.0f) : 1.0f;
    const float safeMs = std::isfinite(rampMs) ? std::clamp(rampMs, 15.0f, 250.0f) : 30.0f;
    targetGain_.store(safeGain, std::memory_order_relaxed);
    rampMs_.store(safeMs, std::memory_order_relaxed);
}

void SmoothVolumeController::reset(float initialGain) noexcept {
    const float safe = std::isfinite(initialGain) ? std::clamp(initialGain, 0.0f, 4.0f) : 1.0f;
    startGain_ = safe;
    currentGain_ = safe;
    activeTarget_ = safe;
    targetGain_.store(safe, std::memory_order_relaxed);
    rampFramesTotal_ = 0;
    rampFramesDone_ = 0;
}

void SmoothVolumeController::process(
    float* interleaved,
    std::int32_t frameCount,
    std::int32_t channelCount) noexcept {
    if (interleaved == nullptr || frameCount <= 0 || channelCount <= 0) return;

    const float desired = targetGain_.load(std::memory_order_relaxed);
    if (std::abs(desired - activeTarget_) > 1e-6f) {
        startGain_ = currentGain_;
        activeTarget_ = desired;
        const float ms = rampMs_.load(std::memory_order_relaxed);
        rampFramesTotal_ = std::max(1, static_cast<std::int32_t>(std::lround(sampleRate_ * (ms / 1000.0))));
        rampFramesDone_ = 0;
    }

    if (rampFramesDone_ >= rampFramesTotal_) {
        currentGain_ = activeTarget_;
        if (std::abs(currentGain_ - 1.0f) <= 1e-6f) return;
        const std::int32_t totalSamples = frameCount * channelCount;
        for (std::int32_t i = 0; i < totalSamples; ++i) {
            interleaved[i] *= currentGain_;
        }
        return;
    }

    for (std::int32_t f = 0; f < frameCount; ++f) {
        float g = activeTarget_;
        if (rampFramesDone_ < rampFramesTotal_) {
            ++rampFramesDone_;
            const double t = static_cast<double>(rampFramesDone_) / static_cast<double>(rampFramesTotal_);
            const double w = 0.5 * (1.0 - std::cos(kPi * t));
            g = static_cast<float>(startGain_ + (activeTarget_ - startGain_) * w);
        }
        currentGain_ = g;
        const std::int32_t base = f * channelCount;
        for (std::int32_t ch = 0; ch < channelCount; ++ch) {
            interleaved[base + ch] *= g;
        }
    }
}

DspGraph::DspGraph() noexcept {
    auto& initial = snapshots_[0];
    for (std::size_t i = 0; i < kMaxGraphNodes; ++i) {
        initial.slots[i].type = static_cast<DspNodeType>(i);
        initial.slots[i].enabled = true;
        initial.slots[i].wetMix = 1.0f;
    }
    initial.count = static_cast<std::uint32_t>(kMaxGraphNodes);
    initial.topologyRevision = 1;
    snapshots_[1] = initial;
    lastObservedRevision_ = 1;
}

void DspGraph::configure(double sampleRate) noexcept {
    sampleRate_ = (sampleRate > 0.0) ? sampleRate : 48000.0;
    crossfadeTotal_ = std::max(64, static_cast<std::int32_t>(std::lround(sampleRate_ * 0.020)));
}

void DspGraph::reset() noexcept {
    crossfadeRemaining_ = 0;
    scratch_.fill(0.0f);
}

void DspGraph::publishSnapshot(const DspNodeSlot* slots, std::uint32_t count) noexcept {
    if (slots == nullptr || count == 0) return;
    const std::uint32_t curIdx = activeSnapshotIdx_.load(std::memory_order_acquire);
    const std::uint32_t nextIdx = curIdx ^ 1U;
    const std::uint32_t nextRev = writeSeq_.fetch_add(1U, std::memory_order_relaxed) + 2U;

    DspGraphSnapshot& dst = snapshots_[nextIdx];
    const std::uint32_t clampedCount = std::min(count, static_cast<std::uint32_t>(kMaxGraphNodes));
    for (std::uint32_t i = 0; i < clampedCount; ++i) {
        dst.slots[i] = slots[i];
    }
    dst.count = clampedCount;
    dst.topologyRevision = nextRev;
    activeSnapshotIdx_.store(nextIdx, std::memory_order_release);
}

const DspGraphSnapshot& DspGraph::acquireSnapshot() noexcept {
    const std::uint32_t idx = activeSnapshotIdx_.load(std::memory_order_acquire);
    return snapshots_[idx];
}

void DspGraph::recordNodeMetrics(DspNodeType type, float cpuUs, std::int32_t latencySamples) noexcept {
    const auto idx = static_cast<std::size_t>(type);
    if (idx >= kMaxGraphNodes) return;
    const float prev = nodeCpuUs_[idx].load(std::memory_order_relaxed);
    const float ema = prev * 0.85f + cpuUs * 0.15f;
    nodeCpuUs_[idx].store(ema, std::memory_order_relaxed);
    nodeLatencySamples_[idx].store(std::max(0, latencySamples), std::memory_order_relaxed);
}

void DspGraph::startCrossfadeIfNeeded(std::uint32_t newRevision) noexcept {
    if (newRevision != lastObservedRevision_) {
        lastObservedRevision_ = newRevision;
        crossfadeRemaining_ = crossfadeTotal_;
    }
}

void DspGraph::advanceCrossfade(
    const float* oldBuf,
    float* newBuf,
    std::int32_t frameCount,
    std::int32_t channelCount) noexcept {
    if (crossfadeRemaining_ <= 0 || oldBuf == nullptr || newBuf == nullptr) return;
    for (std::int32_t f = 0; f < frameCount; ++f) {
        if (crossfadeRemaining_ <= 0) break;
        const double progress = 1.0 - static_cast<double>(crossfadeRemaining_) / static_cast<double>(crossfadeTotal_);
        const float wNew = static_cast<float>(std::sin(0.5 * kPi * progress));
        const float wOld = static_cast<float>(std::cos(0.5 * kPi * progress));
        const std::int32_t base = f * channelCount;
        for (std::int32_t ch = 0; ch < channelCount; ++ch) {
            newBuf[base + ch] = oldBuf[base + ch] * wOld + newBuf[base + ch] * wNew;
        }
        --crossfadeRemaining_;
    }
}

void DspGraph::sanitizeAndMeterOutput(
    float* interleaved,
    std::int32_t frameCount,
    std::int32_t channelCount,
    float inputPeakLinear,
    float limiterGrDb,
    bool bitPerfectBypassed) noexcept {
    bitPerfectBypassed_.store(bitPerfectBypassed, std::memory_order_relaxed);
    inputPeakDbfs_.store(linearToDbfs(inputPeakLinear), std::memory_order_relaxed);
    limiterGrDb_.store(limiterGrDb, std::memory_order_relaxed);

    float outPeak = 0.0f;
    std::uint32_t nans = 0;
    std::uint32_t clips = 0;

    if (!bitPerfectBypassed && interleaved != nullptr && frameCount > 0 && channelCount > 0) {
        const std::int32_t total = frameCount * channelCount;
        for (std::int32_t i = 0; i < total; ++i) {
            float x = interleaved[i];
            if (!std::isfinite(x)) {
                x = 0.0f;
                ++nans;
            } else {
                const float ax = std::abs(x);
                if (ax > 1.0f) {
                    x = std::clamp(x, -1.0f, 1.0f);
                    ++clips;
                }
                if (ax > outPeak) outPeak = ax;
            }
            interleaved[i] = x;
        }
    } else {
        outPeak = inputPeakLinear;
    }

    if (nans > 0) nanGuardCount_.fetch_add(nans, std::memory_order_relaxed);
    if (clips > 0) clipCount_.fetch_add(clips, std::memory_order_relaxed);
    outputPeakDbfs_.store(linearToDbfs(outPeak), std::memory_order_relaxed);

    std::int32_t totalLat = 0;
    float totalCpuUs = 0.0f;
    for (std::size_t i = 0; i < kMaxGraphNodes; ++i) {
        totalLat += nodeLatencySamples_[i].load(std::memory_order_relaxed);
        totalCpuUs += nodeCpuUs_[i].load(std::memory_order_relaxed);
    }
    totalLatencySamples_.store(totalLat, std::memory_order_relaxed);
    totalLatencyMs_.store(
        static_cast<float>((static_cast<double>(totalLat) * 1000.0) / sampleRate_),
        std::memory_order_relaxed);
    const float budgetUs = (frameCount > 0 && sampleRate_ > 0.0)
        ? static_cast<float>((static_cast<double>(frameCount) * 1'000'000.0) / sampleRate_)
        : 21333.0f;
    totalCpuPercent_.store(std::clamp((totalCpuUs / budgetUs) * 100.0f, 0.0f, 100.0f), std::memory_order_relaxed);
}

bool DspGraph::readTelemetry(float* out, std::size_t count) const noexcept {
    if (out == nullptr || count < kGraphTelemetryTotalFloats) return false;
    out[0] = static_cast<float>(totalLatencySamples_.load(std::memory_order_relaxed));
    out[1] = totalLatencyMs_.load(std::memory_order_relaxed);
    out[2] = totalCpuPercent_.load(std::memory_order_relaxed);
    out[3] = inputPeakDbfs_.load(std::memory_order_relaxed);
    out[4] = outputPeakDbfs_.load(std::memory_order_relaxed);
    out[5] = limiterGrDb_.load(std::memory_order_relaxed);
    out[6] = static_cast<float>(nanGuardCount_.load(std::memory_order_relaxed));
    out[7] = bitPerfectBypassed_.load(std::memory_order_relaxed) ? 1.0f : 0.0f;
    for (std::size_t i = 0; i < kMaxGraphNodes; ++i) {
        out[kGraphTelemetryHeaderFloats + i * 2] = nodeCpuUs_[i].load(std::memory_order_relaxed);
        out[kGraphTelemetryHeaderFloats + i * 2 + 1] =
            static_cast<float>(nodeLatencySamples_[i].load(std::memory_order_relaxed));
    }
    return true;
}

} // namespace lastwave::audio
