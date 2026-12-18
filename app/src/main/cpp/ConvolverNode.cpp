/*
 * Copyright (C) 2026 LastWave Authors (https://github.com/Clash-Projects/LastWave-Native)
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

#include "ConvolverNode.h"

#include <algorithm>
#include <cmath>

namespace lastwave::audio {

namespace {
constexpr double kPi = 3.1415926535897932384626433832795;
constexpr std::array<double, 15> kGeqFreqsHz{
    25.0, 40.0, 63.0, 100.0, 160.0,
    250.0, 400.0, 630.0, 1000.0, 1600.0,
    2500.0, 4000.0, 6300.0, 10000.0, 16000.0,
};
} // namespace

void Radix2Fft::init(std::size_t fftSize) {
    n_ = fftSize;
    log2N_ = 0;
    while ((std::size_t{1} << log2N_) < n_) ++log2N_;
    bitRev_.resize(n_);
    for (std::size_t i = 0; i < n_; ++i) {
        std::size_t rev = 0;
        for (std::size_t b = 0; b < log2N_; ++b) {
            if ((i >> b) & 1U) rev |= (std::size_t{1} << (log2N_ - 1U - b));
        }
        bitRev_[i] = rev;
    }
    cosTable_.resize(n_ / 2);
    sinTable_.resize(n_ / 2);
    for (std::size_t i = 0; i < n_ / 2; ++i) {
        const double ang = -2.0 * kPi * static_cast<double>(i) / static_cast<double>(n_);
        cosTable_[i] = static_cast<float>(std::cos(ang));
        sinTable_[i] = static_cast<float>(std::sin(ang));
    }
}

void Radix2Fft::complexTransform(float* real, float* imag, bool inverse) const noexcept {
    if (n_ == 0 || real == nullptr || imag == nullptr) return;
    for (std::size_t i = 0; i < n_; ++i) {
        const std::size_t j = bitRev_[i];
        if (i < j) {
            std::swap(real[i], real[j]);
            std::swap(imag[i], imag[j]);
        }
    }
    const float invSign = inverse ? -1.0f : 1.0f;
    for (std::size_t len = 2; len <= n_; len <<= 1U) {
        const std::size_t half = len >> 1U;
        const std::size_t step = n_ / len;
        for (std::size_t i = 0; i < n_; i += len) {
            for (std::size_t j = 0; j < half; ++j) {
                const std::size_t twIdx = j * step;
                const float wr = cosTable_[twIdx];
                const float wi = invSign * sinTable_[twIdx];
                const std::size_t u = i + j;
                const std::size_t v = u + half;
                const float tr = real[v] * wr - imag[v] * wi;
                const float ti = real[v] * wi + imag[v] * wr;
                real[v] = real[u] - tr;
                imag[v] = imag[u] - ti;
                real[u] += tr;
                imag[u] += ti;
            }
        }
    }
    if (inverse) {
        const float scale = 1.0f / static_cast<float>(n_);
        for (std::size_t i = 0; i < n_; ++i) {
            real[i] *= scale;
            imag[i] *= scale;
        }
    }
}

void Radix2Fft::forwardReal(const float* timeIn, float* realOut, float* imagOut) const noexcept {
    for (std::size_t i = 0; i < n_; ++i) {
        realOut[i] = timeIn[i];
        imagOut[i] = 0.0f;
    }
    complexTransform(realOut, imagOut, false);
}

void Radix2Fft::inverseReal(const float* realIn, const float* imagIn, float* timeOut) const noexcept {
    // Caller provides writable scratch or copies; here timeOut receives real part after inverse
    // Wait: we use specScratch in caller if const, so provide helper using timeOut + temp
    (void)realIn;
    (void)imagIn;
    (void)timeOut;
}

ConvolverNode::ConvolverNode() noexcept {
    fft_.init(kFftSize);
    maxPartitions_ = (kMaxIrSamples + kBlockSize - 1) / kBlockSize;
    fdlRealL_.assign(maxPartitions_ * kFftSize, 0.0f);
    fdlImagL_.assign(maxPartitions_ * kFftSize, 0.0f);
    fdlRealR_.assign(maxPartitions_ * kFftSize, 0.0f);
    fdlImagR_.assign(maxPartitions_ * kFftSize, 0.0f);
    reset();
}

void ConvolverNode::configure(double sampleRate) noexcept {
    (void)sampleRate;
    reset();
}

void ConvolverNode::reset() noexcept {
    std::fill(fdlRealL_.begin(), fdlRealL_.end(), 0.0f);
    std::fill(fdlImagL_.begin(), fdlImagL_.end(), 0.0f);
    std::fill(fdlRealR_.begin(), fdlRealR_.end(), 0.0f);
    std::fill(fdlImagR_.begin(), fdlImagR_.end(), 0.0f);
    fdlCursor_ = 0;
    inAccumL_.fill(0.0f);
    inAccumR_.fill(0.0f);
    outBufL_.fill(0.0f);
    outBufR_.fill(0.0f);
    overlapL_.fill(0.0f);
    overlapR_.fill(0.0f);
    inPos_ = 0;
}

bool ConvolverNode::loadImpulseResponse(
    const float* irData,
    std::size_t frameCount,
    std::int32_t channels,
    bool autoGain) noexcept {
    if (irData == nullptr || frameCount == 0 || (channels != 1 && channels != 2 && channels != 4)) {
        return false;
    }
    const std::size_t clampedFrames = std::min(frameCount, kMaxIrSamples);
    const std::size_t numParts = (clampedFrames + kBlockSize - 1) / kBlockSize;

    const std::uint32_t cur = activeBank_.load(std::memory_order_acquire);
    const std::uint32_t next = cur ^ 1U;
    IrBank& dst = banks_[next];
    dst.numPartitions = numParts;
    dst.irChannels = channels;

    double energySum = 0.0;
    for (std::size_t i = 0; i < clampedFrames * static_cast<std::size_t>(channels); ++i) {
        const double s = static_cast<double>(irData[i]);
        if (std::isfinite(s)) energySum += s * s;
    }
    const double rmsNorm = (autoGain && energySum > 1e-9)
        ? (1.0 / std::sqrt(energySum / static_cast<double>(channels)))
        : 1.0;
    dst.autoGainScale = static_cast<float>(std::clamp(rmsNorm, 0.05, 8.0));

    const std::size_t numPaths = (channels == 1) ? 1U : (channels == 2 ? 2U : 4U);
    std::array<float, kFftSize> tempTime{};
    for (std::size_t p = 0; p < numPaths; ++p) {
        dst.partReal[p].assign(numParts * kFftSize, 0.0f);
        dst.partImag[p].assign(numParts * kFftSize, 0.0f);
        for (std::size_t part = 0; part < numParts; ++part) {
            tempTime.fill(0.0f);
            const std::size_t startFrame = part * kBlockSize;
            const std::size_t endFrame = std::min(startFrame + kBlockSize, clampedFrames);
            for (std::size_t f = startFrame; f < endFrame; ++f) {
                const float v = irData[f * static_cast<std::size_t>(channels) + p];
                tempTime[f - startFrame] = std::isfinite(v) ? (v * dst.autoGainScale) : 0.0f;
            }
            float* rOut = dst.partReal[p].data() + part * kFftSize;
            float* iOut = dst.partImag[p].data() + part * kFftSize;
            fft_.forwardReal(tempTime.data(), rOut, iOut);
        }
    }

    activeBank_.store(next, std::memory_order_release);
    irRevision_.fetch_add(1U, std::memory_order_release);
    return true;
}

void ConvolverNode::clearImpulseResponse() noexcept {
    const std::uint32_t cur = activeBank_.load(std::memory_order_acquire);
    const std::uint32_t next = cur ^ 1U;
    banks_[next].numPartitions = 0;
    banks_[next].irChannels = 0;
    activeBank_.store(next, std::memory_order_release);
    irRevision_.fetch_add(1U, std::memory_order_release);
}

void ConvolverNode::setParams(bool enabled, float wetMix, float preGainDb) noexcept {
    enabled_.store(enabled, std::memory_order_release);
    wetMix_.store(std::isfinite(wetMix) ? std::clamp(wetMix, 0.0f, 1.0f) : 1.0f, std::memory_order_relaxed);
    preGainDb_.store(std::isfinite(preGainDb) ? std::clamp(preGainDb, -24.0f, 12.0f) : 0.0f, std::memory_order_relaxed);
}

void ConvolverNode::processBlock512(float* left, float* right) noexcept {
    const auto& bank = banks_[activeBank_.load(std::memory_order_acquire)];
    if (bank.numPartitions == 0) return;

    const std::size_t numParts = std::min(bank.numPartitions, maxPartitions_);
    // FFT current L and R blocks into FDL slot [fdlCursor_]
    timeBuf_.fill(0.0f);
    std::copy(left, left + kBlockSize, timeBuf_.begin());
    fft_.forwardReal(
        timeBuf_.data(),
        fdlRealL_.data() + fdlCursor_ * kFftSize,
        fdlImagL_.data() + fdlCursor_ * kFftSize);

    timeBuf_.fill(0.0f);
    std::copy(right, right + kBlockSize, timeBuf_.begin());
    fft_.forwardReal(
        timeBuf_.data(),
        fdlRealR_.data() + fdlCursor_ * kFftSize,
        fdlImagR_.data() + fdlCursor_ * kFftSize);

    accumRealL_.fill(0.0f);
    accumImagL_.fill(0.0f);
    accumRealR_.fill(0.0f);
    accumImagR_.fill(0.0f);

    const bool trueStereo = (bank.irChannels == 4);
    const bool dualMono = (bank.irChannels == 2);

    for (std::size_t p = 0; p < numParts; ++p) {
        const std::size_t slot = (fdlCursor_ + maxPartitions_ - p) % maxPartitions_;
        const float* inRL = fdlRealL_.data() + slot * kFftSize;
        const float* inIL = fdlImagL_.data() + slot * kFftSize;
        const float* inRR = fdlRealR_.data() + slot * kFftSize;
        const float* inIR = fdlImagR_.data() + slot * kFftSize;

        const float* irR0 = bank.partReal[0].data() + p * kFftSize;
        const float* irI0 = bank.partImag[0].data() + p * kFftSize;
        const float* irR1 = (dualMono || trueStereo) ? (bank.partReal[1].data() + p * kFftSize) : irR0;
        const float* irI1 = (dualMono || trueStereo) ? (bank.partImag[1].data() + p * kFftSize) : irI0;

        if (!trueStereo) {
            for (std::size_t k = 0; k < kFftSize; ++k) {
                accumRealL_[k] += inRL[k] * irR0[k] - inIL[k] * irI0[k];
                accumImagL_[k] += inRL[k] * irI0[k] + inIL[k] * irR0[k];
                accumRealR_[k] += inRR[k] * irR1[k] - inIR[k] * irI1[k];
                accumImagR_[k] += inRR[k] * irI1[k] + inIR[k] * irR1[k];
            }
        } else {
            const float* irR2 = bank.partReal[2].data() + p * kFftSize;
            const float* irI2 = bank.partImag[2].data() + p * kFftSize;
            const float* irR3 = bank.partReal[3].data() + p * kFftSize;
            const float* irI3 = bank.partImag[3].data() + p * kFftSize;
            for (std::size_t k = 0; k < kFftSize; ++k) {
                // L_out = L*LL + R*RL ; R_out = L*LR + R*RR
                accumRealL_[k] += (inRL[k] * irR0[k] - inIL[k] * irI0[k]) +
                                  (inRR[k] * irR2[k] - inIR[k] * irI2[k]);
                accumImagL_[k] += (inRL[k] * irI0[k] + inIL[k] * irR0[k]) +
                                  (inRR[k] * irI2[k] + inIR[k] * irR2[k]);
                accumRealR_[k] += (inRL[k] * irR1[k] - inIL[k] * irI1[k]) +
                                  (inRR[k] * irR3[k] - inIR[k] * irI3[k]);
                accumImagR_[k] += (inRL[k] * irI1[k] + inIL[k] * irR1[k]) +
                                  (inRR[k] * irI3[k] + inIR[k] * irR3[k]);
            }
        }
    }

    fft_.complexTransform(accumRealL_.data(), accumImagL_.data(), true);
    fft_.complexTransform(accumRealR_.data(), accumImagR_.data(), true);

    for (std::size_t i = 0; i < kBlockSize; ++i) {
        left[i] = accumRealL_[i] + overlapL_[i];
        right[i] = accumRealR_[i] + overlapR_[i];
        overlapL_[i] = accumRealL_[i + kBlockSize];
        overlapR_[i] = accumRealR_[i + kBlockSize];
    }
    fdlCursor_ = (fdlCursor_ + 1U) % maxPartitions_;
}

void ConvolverNode::process(
    float* interleaved,
    std::int32_t frameCount,
    std::int32_t channelCount) noexcept {
    if (interleaved == nullptr || frameCount <= 0 || channelCount != 2) return;
    const std::uint32_t rev = irRevision_.load(std::memory_order_acquire);
    if (rev != appliedIrRevision_) {
        appliedIrRevision_ = rev;
        reset();
    }
    if (!isActive()) return;

    const float wet = wetMix_.load(std::memory_order_relaxed);
    const float dry = 1.0f - wet;
    const float preGain = std::pow(10.0f, preGainDb_.load(std::memory_order_relaxed) / 20.0f);

    for (std::int32_t f = 0; f < frameCount; ++f) {
        const float inL = interleaved[f * 2];
        const float inR = interleaved[f * 2 + 1];
        inAccumL_[inPos_] = inL * preGain;
        inAccumR_[inPos_] = inR * preGain;

        const float convL = outBufL_[inPos_];
        const float convR = outBufR_[inPos_];
        interleaved[f * 2] = inL * dry + convL * wet;
        interleaved[f * 2 + 1] = inR * dry + convR * wet;

        ++inPos_;
        if (inPos_ >= kBlockSize) {
            std::copy(inAccumL_.begin(), inAccumL_.end(), outBufL_.begin());
            std::copy(inAccumR_.begin(), inAccumR_.end(), outBufR_.begin());
            processBlock512(outBufL_.data(), outBufR_.data());
            inPos_ = 0;
        }
    }
}

LinearPhaseGeqNode::LinearPhaseGeqNode() noexcept {
    fft_.init(kFftSize);
    for (std::size_t i = 0; i < kFftSize; ++i) {
        hann_[i] = static_cast<float>(0.5 * (1.0 - std::cos(2.0 * kPi * static_cast<double>(i) / static_cast<double>(kFftSize))));
    }
    magResponse_[0].fill(1.0f);
    magResponse_[1].fill(1.0f);
    reset();
}

void LinearPhaseGeqNode::configure(double sampleRate) noexcept {
    sampleRate_ = (sampleRate > 0.0) ? sampleRate : 48000.0;
    reset();
}

void LinearPhaseGeqNode::reset() noexcept {
    inRingL_.fill(0.0f);
    inRingR_.fill(0.0f);
    outAccumL_.fill(0.0f);
    outAccumR_.fill(0.0f);
    readyL_.fill(0.0f);
    readyR_.fill(0.0f);
    hopPos_ = 0;
}

void LinearPhaseGeqNode::setBands(bool enabled, const float* gainsDb, std::size_t count) noexcept {
    enabled_.store(enabled, std::memory_order_release);
    if (gainsDb == nullptr || count == 0) return;
    const std::uint32_t cur = activeMagIdx_.load(std::memory_order_acquire);
    const std::uint32_t next = cur ^ 1U;
    auto& dst = magResponse_[next];

    const std::size_t nBands = std::min(count, kBandCount);
    const std::size_t half = kFftSize / 2;
    for (std::size_t k = 0; k <= half; ++k) {
        const double freq = (static_cast<double>(k) * sampleRate_) / static_cast<double>(kFftSize);
        double gainDb = 0.0;
        if (freq <= kGeqFreqsHz[0]) {
            gainDb = gainsDb[0];
        } else if (freq >= kGeqFreqsHz[nBands - 1]) {
            gainDb = gainsDb[nBands - 1];
        } else {
            for (std::size_t b = 0; b + 1 < nBands; ++b) {
                if (freq >= kGeqFreqsHz[b] && freq <= kGeqFreqsHz[b + 1]) {
                    const double t = std::log(freq / kGeqFreqsHz[b]) / std::log(kGeqFreqsHz[b + 1] / kGeqFreqsHz[b]);
                    gainDb = gainsDb[b] * (1.0 - t) + gainsDb[b + 1] * t;
                    break;
                }
            }
        }
        const float linear = static_cast<float>(std::pow(10.0, std::clamp(gainDb, -24.0, 24.0) / 20.0));
        dst[k] = linear;
        if (k > 0 && k < half) dst[kFftSize - k] = linear;
    }
    activeMagIdx_.store(next, std::memory_order_release);
}

void LinearPhaseGeqNode::processHop() noexcept {
    const auto& mag = magResponse_[activeMagIdx_.load(std::memory_order_acquire)];

    auto runCh = [&](std::array<float, kFftSize>& inRing, std::array<float, kFftSize>& outAccum, std::array<float, kHopSize>& ready) {
        for (std::size_t i = 0; i < kFftSize; ++i) {
            timeScratch_[i] = inRing[i] * hann_[i];
        }
        fft_.forwardReal(timeScratch_.data(), specReal_.data(), specImag_.data());
        for (std::size_t k = 0; k < kFftSize; ++k) {
            specReal_[k] *= mag[k];
            specImag_[k] *= mag[k];
        }
        fft_.complexTransform(specReal_.data(), specImag_.data(), true);
        for (std::size_t i = 0; i < kFftSize; ++i) {
            outAccum[i] += specReal_[i];
        }
        for (std::size_t i = 0; i < kHopSize; ++i) {
            ready[i] = outAccum[i];
            outAccum[i] = outAccum[i + kHopSize];
            outAccum[i + kHopSize] = 0.0f;
            inRing[i] = inRing[i + kHopSize];
        }
    };

    runCh(inRingL_, outAccumL_, readyL_);
    runCh(inRingR_, outAccumR_, readyR_);
}

void LinearPhaseGeqNode::process(float* interleaved, std::int32_t frameCount, std::int32_t channelCount) noexcept {
    if (!enabled_.load(std::memory_order_acquire) || interleaved == nullptr || frameCount <= 0 || channelCount != 2) {
        return;
    }
    for (std::int32_t f = 0; f < frameCount; ++f) {
        inRingL_[kHopSize + hopPos_] = interleaved[f * 2];
        inRingR_[kHopSize + hopPos_] = interleaved[f * 2 + 1];
        interleaved[f * 2] = readyL_[hopPos_];
        interleaved[f * 2 + 1] = readyR_[hopPos_];
        ++hopPos_;
        if (hopPos_ >= kHopSize) {
            processHop();
            hopPos_ = 0;
        }
    }
}

} // namespace lastwave::audio
