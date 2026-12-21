#pragma once

#include <algorithm>
#include <cmath>
#include <cstddef>
#include <cstdint>

#if defined(__ARM_NEON) || defined(__aarch64__)
#include <arm_neon.h>
#endif

namespace lastwave::dsp {

enum class PcmSampleFormat : int32_t {
    Int16 = 0,
    Int24Packed = 1,
    Int32 = 2,
    Float32 = 3,
};

/**
 * Pure C++17 sample format converter with ARM NEON fast-paths and TPDF
 * dithering for integer output/export. Real-time safe (no heap/locks).
 */
class FormatConverter final {
public:
    void setDitherSeed(uint32_t seed) noexcept {
        rngState_ = seed != 0u ? seed : 0x9E3779B9u;
    }

    static void toStereoFloat32(
        const uint8_t* src,
        PcmSampleFormat format,
        int32_t channels,
        int32_t frameCount,
        float* dstStereo) noexcept {
        if (!src || !dstStereo || frameCount <= 0 || channels <= 0) return;

        switch (format) {
            case PcmSampleFormat::Float32: {
                const float* f = reinterpret_cast<const float*>(src);
                if (channels == 2) {
                    std::copy_n(f, static_cast<std::size_t>(frameCount) * 2u, dstStereo);
                } else if (channels == 1) {
                    for (int32_t i = 0; i < frameCount; ++i) {
                        const float s = f[i];
                        dstStereo[i * 2] = s;
                        dstStereo[i * 2 + 1] = s;
                    }
                } else {
                    for (int32_t i = 0; i < frameCount; ++i) {
                        dstStereo[i * 2] = f[i * channels];
                        dstStereo[i * 2 + 1] = f[i * channels + 1];
                    }
                }
                break;
            }
            case PcmSampleFormat::Int16: {
                const int16_t* s16 = reinterpret_cast<const int16_t*>(src);
                constexpr float kScale = 1.0f / 32768.0f;
                int32_t i = 0;
#if defined(__ARM_NEON) || defined(__aarch64__)
                if (channels == 2) {
                    const float32x4_t vScale = vdupq_n_f32(kScale);
                    for (; i + 4 <= frameCount; i += 4) {
                        int16x8_t v16 = vld1q_s16(s16 + i * 2);
                        int32x4_t lo = vmovl_s16(vget_low_s16(v16));
                        int32x4_t hi = vmovl_s16(vget_high_s16(v16));
                        vst1q_f32(dstStereo + i * 2, vmulq_f32(vcvtq_f32_s32(lo), vScale));
                        vst1q_f32(dstStereo + i * 2 + 4, vmulq_f32(vcvtq_f32_s32(hi), vScale));
                    }
                }
#endif
                for (; i < frameCount; ++i) {
                    if (channels == 1) {
                        const float v = static_cast<float>(s16[i]) * kScale;
                        dstStereo[i * 2] = v;
                        dstStereo[i * 2 + 1] = v;
                    } else {
                        dstStereo[i * 2] = static_cast<float>(s16[i * channels]) * kScale;
                        dstStereo[i * 2 + 1] = static_cast<float>(s16[i * channels + 1]) * kScale;
                    }
                }
                break;
            }
            case PcmSampleFormat::Int24Packed: {
                constexpr float kScale = 1.0f / 8388608.0f;
                for (int32_t i = 0; i < frameCount; ++i) {
                    auto read24 = [](const uint8_t* p) -> float {
                        int32_t v = static_cast<int32_t>(p[0]) |
                                    (static_cast<int32_t>(p[1]) << 8) |
                                    (static_cast<int32_t>(p[2]) << 16);
                        if (v & 0x00800000) v |= 0xFF000000;
                        return static_cast<float>(v) * kScale;
                    };
                    const uint8_t* base = src + static_cast<std::size_t>(i) * channels * 3u;
                    const float l = read24(base);
                    const float r = (channels >= 2) ? read24(base + 3) : l;
                    dstStereo[i * 2] = l;
                    dstStereo[i * 2 + 1] = r;
                }
                break;
            }
            case PcmSampleFormat::Int32: {
                const int32_t* s32 = reinterpret_cast<const int32_t*>(src);
                constexpr float kScale = 1.0f / 2147483648.0f;
                for (int32_t i = 0; i < frameCount; ++i) {
                    if (channels == 1) {
                        const float v = static_cast<float>(s32[i]) * kScale;
                        dstStereo[i * 2] = v;
                        dstStereo[i * 2 + 1] = v;
                    } else {
                        dstStereo[i * 2] = static_cast<float>(s32[i * channels]) * kScale;
                        dstStereo[i * 2 + 1] = static_cast<float>(s32[i * channels + 1]) * kScale;
                    }
                }
                break;
            }
        }
    }

    /** TPDF-dithered Float32 stereo -> Int16 stereo */
    void stereoFloat32ToInt16(const float* srcStereo, int32_t frameCount, int16_t* dst) noexcept {
        if (!srcStereo || !dst || frameCount <= 0) return;
        const std::size_t total = static_cast<std::size_t>(frameCount) * 2u;
        for (std::size_t i = 0; i < total; ++i) {
            const float x = std::clamp(srcStereo[i], -1.0f, 1.0f) * 32767.0f + tpdf();
            const int32_t q = static_cast<int32_t>(std::lrintf(x));
            dst[i] = static_cast<int16_t>(std::clamp(q, -32768, 32767));
        }
    }

    /** TPDF-dithered Float32 stereo -> Int24 packed (3 bytes/sample) for lossless WAV export */
    void stereoFloat32ToInt24Packed(const float* srcStereo, int32_t frameCount, uint8_t* dst) noexcept {
        if (!srcStereo || !dst || frameCount <= 0) return;
        const std::size_t total = static_cast<std::size_t>(frameCount) * 2u;
        for (std::size_t i = 0; i < total; ++i) {
            const double x = static_cast<double>(std::clamp(srcStereo[i], -1.0f, 1.0f)) * 8388607.0 +
                             static_cast<double>(tpdf());
            const int32_t q = std::clamp(static_cast<int32_t>(std::llrint(x)), -8388608, 8388607);
            dst[i * 3u + 0u] = static_cast<uint8_t>(q & 0xFF);
            dst[i * 3u + 1u] = static_cast<uint8_t>((q >> 8) & 0xFF);
            dst[i * 3u + 2u] = static_cast<uint8_t>((q >> 16) & 0xFF);
        }
    }

private:
    float uniform01() noexcept {
        uint32_t x = rngState_;
        x ^= x << 13;
        x ^= x >> 17;
        x ^= x << 5;
        rngState_ = x;
        return static_cast<float>(x & 0x00FFFFFFu) * (1.0f / 16777216.0f);
    }

    float tpdf() noexcept {
        return uniform01() - uniform01();
    }

    uint32_t rngState_{0x9E3779B9u};
};

} // namespace lastwave::dsp
