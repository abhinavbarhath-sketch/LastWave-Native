#pragma once

#include "SubBassAnchor.h"
#include <algorithm>
#include <array>
#include <cmath>
#include <cstdint>

namespace lastwave::dsp {

enum class AutoEqProfile : int32_t {
    Flat = 0,
    HarmanOverEar2018 = 1,
    HarmanInEar2019 = 2,
    DiffuseFieldHrtf = 3,
};

struct PeqBandSpec final {
    float freqHz{1000.0f};
    float gainDb{0.0f};
    float q{1.0f};
    bool enabled{false};
};

struct AutoEqTable final {
    static constexpr int32_t kMaxBands = 12;
    std::array<PeqBandSpec, kMaxBands> bands{};
    int32_t count{0};
    float preampDb{0.0f};
};

/**
 * Cascaded parametric biquad chain with 64-bit double state accumulators.
 * Supports built-in Diffuse-Field/Harman AutoEQ headphone calibration profiles
 * plus user EQ bands to preserve 4-12 kHz HRTF localization cues.
 */
class AutoEqChain final {
public:
    static constexpr int32_t kMaxBands = AutoEqTable::kMaxBands;

    void prepare(double sampleRate) noexcept {
        sampleRate_ = sampleRate > 1.0 ? sampleRate : 48000.0;
        applyProfile(activeProfile_);
        reset();
    }

    void reset() noexcept {
        for (int32_t b = 0; b < kMaxBands; ++b) {
            biquadsL_[b].reset();
            biquadsR_[b].reset();
        }
    }

    void applyProfile(AutoEqProfile profile) noexcept {
        activeProfile_ = profile;
        AutoEqTable table{};
        switch (profile) {
            case AutoEqProfile::Flat:
                table.count = 0;
                table.preampDb = 0.0f;
                break;
            case AutoEqProfile::HarmanOverEar2018:
                table.preampDb = -2.5f;
                table.count = 4;
                table.bands[0] = {105.0f, 2.2f, 0.71f, true};
                table.bands[1] = {1800.0f, 1.4f, 1.2f, true};
                table.bands[2] = {5800.0f, -1.6f, 2.2f, true};
                table.bands[3] = {9500.0f, 1.8f, 1.5f, true};
                break;
            case AutoEqProfile::HarmanInEar2019:
                table.preampDb = -3.0f;
                table.count = 4;
                table.bands[0] = {90.0f, 2.6f, 0.71f, true};
                table.bands[1] = {3000.0f, 2.1f, 1.4f, true};
                table.bands[2] = {7800.0f, -2.0f, 2.5f, true};
                table.bands[3] = {11500.0f, 1.5f, 1.4f, true};
                break;
            case AutoEqProfile::DiffuseFieldHrtf:
                table.preampDb = -2.0f;
                table.count = 4;
                table.bands[0] = {220.0f, -1.2f, 0.8f, true};
                table.bands[1] = {2800.0f, 1.8f, 1.3f, true};
                table.bands[2] = {6500.0f, 1.5f, 1.8f, true};
                table.bands[3] = {10500.0f, 1.2f, 1.5f, true};
                break;
        }
        applyTable(table);
    }

    void applyTable(const AutoEqTable& table) noexcept {
        activeCount_ = std::clamp(table.count, 0, kMaxBands);
        preampLinear_ = std::pow(10.0, static_cast<double>(std::clamp(table.preampDb, -12.0f, 6.0f)) / 20.0);
        for (int32_t b = 0; b < activeCount_; ++b) {
            const auto& spec = table.bands[b];
            if (!spec.enabled || std::abs(spec.gainDb) < 0.02f) {
                setPassthrough(biquadsL_[b]);
                setPassthrough(biquadsR_[b]);
            } else {
                setPeaking(biquadsL_[b], sampleRate_, spec.freqHz, spec.gainDb, spec.q);
                biquadsR_[b].b0 = biquadsL_[b].b0;
                biquadsR_[b].b1 = biquadsL_[b].b1;
                biquadsR_[b].b2 = biquadsL_[b].b2;
                biquadsR_[b].a1 = biquadsL_[b].a1;
                biquadsR_[b].a2 = biquadsL_[b].a2;
            }
        }
    }

    void process(float* stereoL, float* stereoR, int32_t frameCount, bool enabled) noexcept {
        if (!enabled || activeCount_ <= 0) return;
        for (int32_t i = 0; i < frameCount; ++i) {
            double xL = static_cast<double>(stereoL[i]) * preampLinear_;
            double xR = static_cast<double>(stereoR[i]) * preampLinear_;
            for (int32_t b = 0; b < activeCount_; ++b) {
                xL = biquadsL_[b].tick(xL);
                xR = biquadsR_[b].tick(xR);
            }
            stereoL[i] = static_cast<float>(xL);
            stereoR[i] = static_cast<float>(xR);
        }
    }

private:
    static void setPassthrough(DoubleBiquad& q) noexcept {
        q.b0 = 1.0; q.b1 = 0.0; q.b2 = 0.0; q.a1 = 0.0; q.a2 = 0.0;
    }

    static void setPeaking(DoubleBiquad& bq, double sr, double freqHz, double gainDb, double qVal) noexcept {
        constexpr double kPi = 3.14159265358979323846;
        const double f = std::clamp(freqHz, 20.0, sr * 0.45);
        const double q = std::clamp(qVal, 0.25, 12.0);
        const double A = std::pow(10.0, std::clamp(gainDb, -15.0, 15.0) / 40.0);
        const double w0 = 2.0 * kPi * f / sr;
        const double cosW = std::cos(w0);
        const double sinW = std::sin(w0);
        const double alpha = sinW / (2.0 * q);
        const double invA0 = 1.0 / (1.0 + alpha / A);
        bq.b0 = (1.0 + alpha * A) * invA0;
        bq.b1 = (-2.0 * cosW) * invA0;
        bq.b2 = (1.0 - alpha * A) * invA0;
        bq.a1 = (-2.0 * cosW) * invA0;
        bq.a2 = (1.0 - alpha / A) * invA0;
    }

    double sampleRate_{48000.0};
    AutoEqProfile activeProfile_{AutoEqProfile::Flat};
    int32_t activeCount_{0};
    double preampLinear_{1.0};
    std::array<DoubleBiquad, kMaxBands> biquadsL_{};
    std::array<DoubleBiquad, kMaxBands> biquadsR_{};
};

} // namespace lastwave::dsp
