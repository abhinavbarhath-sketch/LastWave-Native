#pragma once

#include <algorithm>
#include <array>
#include <cmath>
#include <cstdint>

namespace lastwave::dsp {

/**
 * 4x oversampled lookahead True-Peak Limiter (-0.5 dBTP default ceiling).
 * Detects inter-sample peaks via 4-point Catmull-Rom 4x interpolation over a
 * 64-sample lookahead ring buffer (all fixed-size, zero allocations).
 */
class TruePeakLimiter final {
public:
    static constexpr int32_t kLookaheadSamples = 64;
    static constexpr int32_t kRingSize = 128;
    static constexpr int32_t kRingMask = kRingSize - 1;

    void prepare(double sampleRate) noexcept {
        sampleRate_ = sampleRate > 1.0 ? sampleRate : 48000.0;
        // Fast 1.5 ms attack, smooth 65 ms release
        attackCoeff_ = 1.0f - static_cast<float>(std::exp(-1.0 / (0.0015 * sampleRate_)));
        releaseCoeff_ = 1.0f - static_cast<float>(std::exp(-1.0 / (0.065 * sampleRate_)));
        reset();
    }

    void reset() noexcept {
        ringL_.fill(0.0f);
        ringR_.fill(0.0f);
        peakRing_.fill(0.0f);
        writePos_ = 0;
        gainEnv_ = 1.0f;
        lastGrDb_ = 0.0f;
        clipCount_ = 0;
    }

    void setCeilingDb(float ceilingDb) noexcept {
        const float clamped = std::clamp(ceilingDb, -6.0f, -0.1f);
        ceilingLinear_ = std::pow(10.0f, clamped / 20.0f);
    }

    void process(float* stereoL, float* stereoR, int32_t frameCount) noexcept {
        if (!stereoL || !stereoR || frameCount <= 0) return;
        float maxGrDb = 0.0f;

        for (int32_t i = 0; i < frameCount; ++i) {
            // NaN/Inf guard
            const float inL = std::isfinite(stereoL[i]) ? stereoL[i] : 0.0f;
            const float inR = std::isfinite(stereoR[i]) ? stereoR[i] : 0.0f;

            const int32_t w = (writePos_ + 1) & kRingMask;
            writePos_ = w;
            ringL_[w] = inL;
            ringR_[w] = inR;

            // 4x oversampled inter-sample true peak over recent 4 samples
            const float tpL = estimate4xTruePeak(ringL_, w);
            const float tpR = estimate4xTruePeak(ringR_, w);
            const float tp = std::max(tpL, tpR);
            peakRing_[w] = tp;
            if (tp > ceilingLinear_) {
                ++clipCount_;
            }

            // Lookahead window max peak
            float windowMax = 0.0f;
            for (int32_t k = 0; k < kLookaheadSamples; ++k) {
                const float p = peakRing_[(w - k) & kRingMask];
                if (p > windowMax) windowMax = p;
            }

            const float desiredGain = (windowMax > ceilingLinear_ && windowMax > 1e-9f)
                ? (ceilingLinear_ / windowMax)
                : 1.0f;

            const float coeff = (desiredGain < gainEnv_) ? attackCoeff_ : releaseCoeff_;
            gainEnv_ += (desiredGain - gainEnv_) * coeff;
            gainEnv_ = std::clamp(gainEnv_, 0.01f, 1.0f);

            const int32_t readIdx = (w - kLookaheadSamples) & kRingMask;
            const float outL = std::clamp(ringL_[readIdx] * gainEnv_, -ceilingLinear_, ceilingLinear_);
            const float outR = std::clamp(ringR_[readIdx] * gainEnv_, -ceilingLinear_, ceilingLinear_);
            stereoL[i] = outL;
            stereoR[i] = outR;

            if (gainEnv_ < 0.9999f) {
                const float grDb = 20.0f * std::log10(gainEnv_);
                if (grDb < maxGrDb) maxGrDb = grDb;
            }
        }
        lastGrDb_ = maxGrDb;
    }

    float lastGainReductionDb() const noexcept { return lastGrDb_; }
    uint64_t clipCount() const noexcept { return clipCount_; }

private:
    static float estimate4xTruePeak(const std::array<float, kRingSize>& buf, int32_t w) noexcept {
        const float y0 = buf[(w - 3) & kRingMask];
        const float y1 = buf[(w - 2) & kRingMask];
        const float y2 = buf[(w - 1) & kRingMask];
        const float y3 = buf[w];
        float peak = std::max(std::abs(y1), std::abs(y2));
        const float c0 = y1;
        const float c1 = 0.5f * (y2 - y0);
        const float c2 = y0 - 2.5f * y1 + 2.0f * y2 - 0.5f * y3;
        const float c3 = 0.5f * (y3 - y0) + 1.5f * (y1 - y2);
        // Evaluate t = 0.25, 0.50, 0.75
        constexpr float kSubSteps[3] = {0.25f, 0.50f, 0.75f};
        for (float t : kSubSteps) {
            const float v = std::abs(((c3 * t + c2) * t + c1) * t + c0);
            if (v > peak) peak = v;
        }
        return peak;
    }

    double sampleRate_{48000.0};
    float ceilingLinear_{0.94406088f}; // -0.5 dBTP
    float attackCoeff_{0.02f};
    float releaseCoeff_{0.0005f};
    std::array<float, kRingSize> ringL_{};
    std::array<float, kRingSize> ringR_{};
    std::array<float, kRingSize> peakRing_{};
    int32_t writePos_{0};
    float gainEnv_{1.0f};
    float lastGrDb_{0.0f};
    uint64_t clipCount_{0};
};

} // namespace lastwave::dsp
