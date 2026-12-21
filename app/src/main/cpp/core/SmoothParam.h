#pragma once

#include <cmath>

namespace lastwave::dsp {

/**
 * One-pole zipper-free parameter smoother (default 5–15 ms).
 * Pure C++17, zero allocations, real-time audio-thread safe.
 */
class SmoothParam final {
public:
    void configure(double sampleRate, double timeMs = 10.0, float initial = 0.0f) noexcept {
        const double sr = sampleRate > 1.0 ? sampleRate : 48000.0;
        const double tau = (timeMs > 0.1 ? timeMs : 0.1) * 0.001;
        coeff_ = 1.0f - static_cast<float>(std::exp(-1.0 / (tau * sr)));
        current_ = initial;
        target_ = initial;
    }

    void reset(float value) noexcept {
        current_ = value;
        target_ = value;
    }

    void setTarget(float target) noexcept {
        target_ = target;
    }

    float next() noexcept {
        current_ += (target_ - current_) * coeff_;
        return current_;
    }

    float current() const noexcept { return current_; }
    float target() const noexcept { return target_; }

private:
    float current_{0.0f};
    float target_{0.0f};
    float coeff_{0.002f};
};

} // namespace lastwave::dsp
