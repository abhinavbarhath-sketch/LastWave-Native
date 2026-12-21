#pragma once

#include <array>
#include <atomic>
#include <cstdint>
#include <mutex>

struct MYSOFA_EASY;

namespace lastwave::audio::spatial {

/**
 * Lock-free dual-slot FIR convolver backed by libmysofa.
 * Control thread loads/closes MYSOFA_EASY* under sofaMutex_; audio thread
 * never locks and crossfades smoothly over 96 samples whenever azimuth/elevation
 * shifts >1.5 deg or a new SOFA dataset is activated.
 */
class SofaHrtfConvolver final {
public:
    static constexpr int32_t kMaxIrLen = 512;
    static constexpr int32_t kRingSize = 1024;
    static constexpr int32_t kCrossfadeSamples = 96;

    SofaHrtfConvolver() noexcept = default;
    ~SofaHrtfConvolver();

    void configure(double sampleRate) noexcept;
    void reset() noexcept;

    /** Control thread only: parses .sofa bytes via mysofa_open_data. */
    bool loadSofaBytes(const uint8_t* data, int32_t sizeBytes) noexcept;
    void unloadSofa() noexcept;

    [[nodiscard]] bool isLoaded() const noexcept {
        return activeHandle_.load(std::memory_order_acquire) != nullptr;
    }
    [[nodiscard]] int32_t gridCount() const noexcept {
        return gridCount_.load(std::memory_order_relaxed);
    }

    /** Audio-thread safe: convolves mono/stereo input into binaural L/R. */
    bool processBinaural(
        float inL,
        float inR,
        float thetaDeg,
        float phiDeg,
        float& outL,
        float& outR) noexcept;

private:
    double sampleRate_{48000.0};
    std::mutex sofaMutex_;
    std::atomic<MYSOFA_EASY*> activeHandle_{nullptr};
    std::atomic<int32_t> audioInUse_{0};
    std::atomic<int32_t> irLen_{0};
    std::atomic<int32_t> gridCount_{0};

    // Dual-slot FIR buffers for click-free crossfade
    struct FirSlot {
        std::array<float, kMaxIrLen> irL{};
        std::array<float, kMaxIrLen> irR{};
        int32_t delayL{0};
        int32_t delayR{0};
        int32_t len{0};
    };

    FirSlot slotA_{};
    FirSlot slotB_{};
    bool usingSlotB_{false};
    int32_t crossfadeRemaining_{0};
    float lastQueryTheta_{999.0f};
    float lastQueryPhi_{999.0f};
    int32_t queryCooldown_{0};

    std::array<float, kRingSize> inRingL_{};
    std::array<float, kRingSize> inRingR_{};
    int32_t writeIdx_{0};

    void updateFirForAngle(MYSOFA_EASY* h, float thetaDeg, float phiDeg) noexcept;
};

} // namespace lastwave::audio::spatial
