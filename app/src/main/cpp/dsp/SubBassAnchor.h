#pragma once

#include <algorithm>
#include <cmath>
#include <cstdint>

namespace lastwave::dsp {

/**
 * 64-bit double-accumulator Direct Form II Transposed Biquad.
 * Prevents low-frequency quantization noise and coefficient drift.
 */
struct DoubleBiquad final {
    double b0{1.0}, b1{0.0}, b2{0.0};
    double a1{0.0}, a2{0.0};
    double z1{0.0}, z2{0.0};

    void reset() noexcept {
        z1 = 0.0;
        z2 = 0.0;
    }

    double tick(double x) noexcept {
        const double y = b0 * x + z1;
        z1 = b1 * x - a1 * y + z2;
        z2 = b2 * x - a2 * y;
        return y;
    }

    void setLowPassButterworth(double sampleRate, double freqHz) noexcept {
        constexpr double kPi = 3.14159265358979323846;
        constexpr double kSqrt2 = 1.41421356237309504880;
        const double w0 = 2.0 * kPi * std::clamp(freqHz, 20.0, sampleRate * 0.45) / sampleRate;
        const double cosW = std::cos(w0);
        const double sinW = std::sin(w0);
        const double alpha = sinW / kSqrt2;
        const double invA0 = 1.0 / (1.0 + alpha);
        b0 = ((1.0 - cosW) * 0.5) * invA0;
        b1 = (1.0 - cosW) * invA0;
        b2 = b0;
        a1 = (-2.0 * cosW) * invA0;
        a2 = (1.0 - alpha) * invA0;
    }

    void setHighPassButterworth(double sampleRate, double freqHz) noexcept {
        constexpr double kPi = 3.14159265358979323846;
        constexpr double kSqrt2 = 1.41421356237309504880;
        const double w0 = 2.0 * kPi * std::clamp(freqHz, 20.0, sampleRate * 0.45) / sampleRate;
        const double cosW = std::cos(w0);
        const double sinW = std::sin(w0);
        const double alpha = sinW / kSqrt2;
        const double invA0 = 1.0 / (1.0 + alpha);
        b0 = ((1.0 + cosW) * 0.5) * invA0;
        b1 = (-(1.0 + cosW)) * invA0;
        b2 = b0;
        a1 = (-2.0 * cosW) * invA0;
        a2 = (1.0 - alpha) * invA0;
    }
};

/**
 * Phase-coherent 4th-order Linkwitz-Riley (24 dB/oct) crossover locking
 * sub-bass strictly in mono/center while passing phase-aligned highs
 * to the 3D spatializer.
 */
class SubBassAnchor final {
public:
    void prepare(double sampleRate) noexcept {
        sampleRate_ = sampleRate > 1.0 ? sampleRate : 48000.0;
        updateCoefficients(cutoffHz_);
        reset();
    }

    void reset() noexcept {
        for (int c = 0; c < 2; ++c) {
            lp1_[c].reset();
            lp2_[c].reset();
            hp1_[c].reset();
            hp2_[c].reset();
        }
    }

    void setCutoffHz(float cutoffHz) noexcept {
        const double clamped = std::clamp(static_cast<double>(cutoffHz), 60.0, 180.0);
        if (std::abs(clamped - cutoffHz_) > 0.25) {
            cutoffHz_ = clamped;
            updateCoefficients(cutoffHz_);
        }
    }

    /**
     * Splits input L/R into mono-anchored sub-bass (outSubMono) and stereo high-band (outHighL/R).
     * When anchorEnabled == false, outSubMono is zeroed and outHighL/R passes full-band.
     */
    void process(
        const float* inL,
        const float* inR,
        float* outSubMono,
        float* outHighL,
        float* outHighR,
        int32_t frameCount,
        bool anchorEnabled) noexcept {
        if (!anchorEnabled) {
            for (int32_t i = 0; i < frameCount; ++i) {
                outSubMono[i] = 0.0f;
                outHighL[i] = inL[i];
                outHighR[i] = inR[i];
            }
            return;
        }
        for (int32_t i = 0; i < frameCount; ++i) {
            const double xL = static_cast<double>(inL[i]);
            const double xR = static_cast<double>(inR[i]);

            const double subL = lp2_[0].tick(lp1_[0].tick(xL));
            const double subR = lp2_[1].tick(lp1_[1].tick(xR));
            outSubMono[i] = static_cast<float>(0.5 * (subL + subR));

            outHighL[i] = static_cast<float>(hp2_[0].tick(hp1_[0].tick(xL)));
            outHighR[i] = static_cast<float>(hp2_[1].tick(hp1_[1].tick(xR)));
        }
    }

private:
    void updateCoefficients(double cutoffHz) noexcept {
        for (int c = 0; c < 2; ++c) {
            lp1_[c].setLowPassButterworth(sampleRate_, cutoffHz);
            lp2_[c].setLowPassButterworth(sampleRate_, cutoffHz);
            hp1_[c].setHighPassButterworth(sampleRate_, cutoffHz);
            hp2_[c].setHighPassButterworth(sampleRate_, cutoffHz);
        }
    }

    double sampleRate_{48000.0};
    double cutoffHz_{120.0};
    DoubleBiquad lp1_[2];
    DoubleBiquad lp2_[2];
    DoubleBiquad hp1_[2];
    DoubleBiquad hp2_[2];
};

} // namespace lastwave::dsp
