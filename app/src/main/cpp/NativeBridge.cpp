/*
 * Copyright (C) 2026 LastWave Authors (https://github.com/Clash-Projects/LastWave-Native)
 *
 * SPDX-License-Identifier: GPL-3.0-only
 *
 * This file is part of LastWave.
 *
 * LastWave is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, version 3 of the License.
 *
 * LastWave is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with LastWave. If not, see <https://www.gnu.org/licenses/>.
 */

#include "AudioEngine.h"
#include "DspProcessor.h"

#include <jni.h>

#include <algorithm>
#include <array>
#include <cstddef>
#include <cstdint>
#include <exception>
#include <limits>
#include <memory>
#include <vector>

namespace {

using lastwave::audio::AudioEngine;
using lastwave::audio::PcmFormat;

// The handle owns one reference; a late Oboe error callback can own another.
using Holder = std::shared_ptr<AudioEngine>;

Holder* holderFrom(jlong handle) noexcept {
    return reinterpret_cast<Holder*>(static_cast<std::uintptr_t>(handle));
}

AudioEngine* fromHandle(jlong handle) noexcept {
    const auto* holder = holderFrom(handle);
    return holder != nullptr ? holder->get() : nullptr;
}

bool parseFormat(jint value, PcmFormat& format) noexcept {
    switch (value) {
        case 0: format = PcmFormat::Int16; return true;
        case 1: format = PcmFormat::PackedInt24; return true;
        case 2: format = PcmFormat::Int32; return true;
        case 3: format = PcmFormat::Float32; return true;
        default: return false;
    }
}

}  // namespace

extern "C" JNIEXPORT jlong JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeCreate(
    JNIEnv*,
    jobject) {
    try {
        auto* holder = new Holder(std::make_shared<AudioEngine>());
        return static_cast<jlong>(reinterpret_cast<std::uintptr_t>(holder));
    } catch (...) {
        return 0;
    }
}

extern "C" JNIEXPORT void JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeDestroy(
    JNIEnv*,
    jobject,
    jlong handle) {
    auto* holder = holderFrom(handle);
    if (holder == nullptr) return;
    // The open stream holds a reference back to its owner, so close it explicitly.
    (*holder)->stop();
    delete holder;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeStart(
    JNIEnv*,
    jobject,
    jlong handle,
    jint preferredOutputSampleRate) {
    auto* engine = fromHandle(handle);
    if (engine == nullptr) return JNI_FALSE;
    try {
        return engine->start(preferredOutputSampleRate) ? JNI_TRUE : JNI_FALSE;
    } catch (const std::exception&) {
        return JNI_FALSE;
    } catch (...) {
        return JNI_FALSE;
    }
}

extern "C" JNIEXPORT void JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeStop(
    JNIEnv*,
    jobject,
    jlong handle) {
    if (auto* engine = fromHandle(handle); engine != nullptr) engine->stop();
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeIsRunning(
    JNIEnv*,
    jobject,
    jlong handle) {
    const auto* engine = fromHandle(handle);
    return (engine != nullptr && engine->isRunning()) ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT void JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeFlushOutput(
    JNIEnv*,
    jobject,
    jlong handle) {
    if (auto* engine = fromHandle(handle); engine != nullptr) engine->flushOutput();
}

extern "C" JNIEXPORT void JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeSetPlaying(
    JNIEnv*,
    jobject,
    jlong handle,
    jboolean playing) {
    if (auto* engine = fromHandle(handle); engine != nullptr) {
        engine->setPlaying(playing == JNI_TRUE);
    }
}

extern "C" JNIEXPORT void JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeSetOutputVolume(
    JNIEnv*,
    jobject,
    jlong handle,
    jfloat volume) {
    if (auto* engine = fromHandle(handle); engine != nullptr) {
        engine->setOutputVolume(volume);
    }
}

extern "C" JNIEXPORT void JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeSetStudioMasterClarity(
    JNIEnv*,
    jobject,
    jlong handle,
    jboolean enabled) {
    if (auto* engine = fromHandle(handle); engine != nullptr) {
        engine->setStudioMasterClarity(enabled == JNI_TRUE);
    }
}

extern "C" JNIEXPORT void JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeSetClarityWet(
    JNIEnv*,
    jobject,
    jlong handle,
    jfloat wet) {
    if (fromHandle(handle) == nullptr) return;
    lastwave::audio::DspProcessor::broadcastClarityWet(wet);
}

extern "C" JNIEXPORT void JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeSetClarityTrims(
    JNIEnv* env,
    jobject,
    jlong handle,
    jfloatArray trimsDb) {
    if (fromHandle(handle) == nullptr || trimsDb == nullptr ||
        env->GetArrayLength(trimsDb) !=
            static_cast<jsize>(lastwave::audio::DspProcessor::kClarityTrimCount)) {
        return;
    }
    std::array<float, lastwave::audio::DspProcessor::kClarityTrimCount> trims{};
    env->GetFloatArrayRegion(trimsDb, 0, static_cast<jsize>(trims.size()), trims.data());
    if (env->ExceptionCheck()) return;
    lastwave::audio::DspProcessor::broadcastClarityTrims(trims.data(), trims.size());
}

extern "C" JNIEXPORT void JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeSetClarityPreset(
    JNIEnv*,
    jobject,
    jlong handle,
    jint preset) {
    if (fromHandle(handle) == nullptr) return;
    lastwave::audio::DspProcessor::broadcastClarityPreset(preset);
}

extern "C" JNIEXPORT void JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeSetClarityAtmosBypass(
    JNIEnv*,
    jobject,
    jlong handle,
    jboolean enabled) {
    if (fromHandle(handle) == nullptr) return;
    lastwave::audio::DspProcessor::broadcastClarityAtmosBypass(enabled == JNI_TRUE);
}

extern "C" JNIEXPORT void JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeSetCrossfeed(
    JNIEnv*,
    jobject,
    jlong handle,
    jboolean enabled,
    jfloat intensity) {
    if (fromHandle(handle) == nullptr) return;
    lastwave::audio::DspProcessor::broadcastCrossfeed(enabled == JNI_TRUE, intensity);
}

extern "C" JNIEXPORT void JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeSetCrossfeedTopology(
    JNIEnv*,
    jobject,
    jlong handle,
    jint topology) {
    if (fromHandle(handle) == nullptr) return;
    lastwave::audio::DspProcessor::broadcastCrossfeedTopology(topology);
}

extern "C" JNIEXPORT void JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeSetSpatial8d(
    JNIEnv*,
    jobject,
    jlong handle,
    jint mode,
    jfloat azimuthDeg,
    jfloat speedHz,
    jfloat intensity,
    jfloat roomMix,
    jint backend) {
    if (fromHandle(handle) == nullptr) return;
    lastwave::audio::DspProcessor::broadcastSpatial8d(
        mode, azimuthDeg, speedHz, intensity, roomMix, backend);
}

extern "C" JNIEXPORT void JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeSetSpatial8dEx(
    JNIEnv*,
    jobject,
    jlong handle,
    jint mode,
    jfloat azimuthDeg,
    jfloat speedHz,
    jfloat intensity,
    jfloat roomMix,
    jint backend,
    jfloat elevationDeg,
    jfloat distanceM,
    jfloat vocalLock,
    jboolean bassAnchor,
    jfloat bassCutoffHz,
    jint roomPreset,
    jfloat crossfeed,
    jfloat bpm,
    jboolean bpmSync,
    jfloat beatsPerOrbit,
    jfloat arcDeg) {
    if (fromHandle(handle) == nullptr) return;
    lastwave::audio::DspProcessor::broadcastSpatial8dEx(
        mode, azimuthDeg, speedHz, intensity, roomMix, backend,
        elevationDeg, distanceM, vocalLock, bassAnchor == JNI_TRUE,
        bassCutoffHz, roomPreset, crossfeed, bpm, bpmSync == JNI_TRUE,
        beatsPerOrbit, arcDeg);
}

extern "C" JNIEXPORT void JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeSetSpatial8dHeadYaw(
    JNIEnv*,
    jobject,
    jlong handle,
    jfloat yawDeg) {
    if (fromHandle(handle) == nullptr) return;
    lastwave::audio::DspProcessor::broadcastSpatial8dHeadYaw(yawDeg);
}

extern "C" JNIEXPORT void JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeSetSpatial8dHeadTracking(
    JNIEnv*,
    jobject,
    jlong handle,
    jfloat yawDeg,
    jfloat pitchDeg,
    jfloat rollDeg) {
    if (fromHandle(handle) == nullptr) return;
    lastwave::audio::DspProcessor::broadcastSpatial8dHeadTracking(
        yawDeg, pitchDeg, rollDeg);
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeLoadSpatialHrtf(
    JNIEnv* env,
    jobject,
    jlong handle,
    jfloatArray azimuthsDeg,
    jfloatArray elevationsDeg,
    jfloatArray firL,
    jfloatArray firR,
    jint taps) {
    if (fromHandle(handle) == nullptr || azimuthsDeg == nullptr ||
        elevationsDeg == nullptr || firL == nullptr || firR == nullptr ||
        taps <= 0 || taps > 512) {
        return JNI_FALSE;
    }
    const jsize dirs = env->GetArrayLength(azimuthsDeg);
    if (dirs <= 0 || dirs > 1024 ||
        env->GetArrayLength(elevationsDeg) != dirs ||
        env->GetArrayLength(firL) != dirs * taps ||
        env->GetArrayLength(firR) != dirs * taps) {
        return JNI_FALSE;
    }
    std::vector<float> azBuf(static_cast<std::size_t>(dirs));
    std::vector<float> elBuf(static_cast<std::size_t>(dirs));
    std::vector<float> firLBuf(static_cast<std::size_t>(dirs) * static_cast<std::size_t>(taps));
    std::vector<float> firRBuf(static_cast<std::size_t>(dirs) * static_cast<std::size_t>(taps));
    env->GetFloatArrayRegion(azimuthsDeg, 0, dirs, azBuf.data());
    env->GetFloatArrayRegion(elevationsDeg, 0, dirs, elBuf.data());
    env->GetFloatArrayRegion(firL, 0, static_cast<jsize>(firLBuf.size()), firLBuf.data());
    env->GetFloatArrayRegion(firR, 0, static_cast<jsize>(firRBuf.size()), firRBuf.data());
    if (env->ExceptionCheck()) return JNI_FALSE;
    return lastwave::audio::DspProcessor::broadcastLoadSpatialHrtfGrid(
        azBuf.data(), elBuf.data(), firLBuf.data(), firRBuf.data(),
        static_cast<std::size_t>(dirs), static_cast<std::size_t>(taps))
        ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT void JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeClearSpatialHrtf(
    JNIEnv*,
    jobject,
    jlong handle) {
    if (fromHandle(handle) == nullptr) return;
    lastwave::audio::DspProcessor::broadcastClearSpatialHrtf();
}

extern "C" JNIEXPORT void JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeSetSpatial8dSourceSpatial(
    JNIEnv*,
    jobject,
    jlong handle,
    jboolean spatial) {
    if (fromHandle(handle) == nullptr) return;
    lastwave::audio::DspProcessor::broadcastSpatial8dSourceSpatial(spatial == JNI_TRUE);
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeGetSpatial8dState(
    JNIEnv* env,
    jobject,
    jlong handle,
    jfloatArray outState) {
    if (fromHandle(handle) == nullptr || outState == nullptr ||
        env->GetArrayLength(outState) < 5) {
        return JNI_FALSE;
    }
    // 20-float telemetry layout (see DspProcessor::readSpatial8dState);
    // legacy callers with 5-float buffers keep indices 0..4.
    std::array<float, 20> buf{};
    const bool ok = lastwave::audio::DspProcessor::broadcastReadSpatial8dState(buf.data(), buf.size());
    const jsize writable = std::min<jsize>(env->GetArrayLength(outState), static_cast<jsize>(buf.size()));
    env->SetFloatArrayRegion(outState, 0, writable, buf.data());
    if (env->ExceptionCheck()) return JNI_FALSE;
    return ok ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT void JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeSetPreampTrimDb(
    JNIEnv*,
    jobject,
    jlong handle,
    jfloat trimDb) {
    if (fromHandle(handle) == nullptr) return;
    lastwave::audio::DspProcessor::broadcastPreampTrimDb(trimDb);
}

extern "C" JNIEXPORT void JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeSetToneControls(
    JNIEnv*,
    jobject,
    jlong handle,
    jfloat tiltDb,
    jfloat subBassDb) {
    if (fromHandle(handle) == nullptr) return;
    lastwave::audio::DspProcessor::broadcastToneControls(tiltDb, subBassDb);
}

extern "C" JNIEXPORT void JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeSetEqualLoudness(
    JNIEnv*,
    jobject,
    jlong handle,
    jboolean enabled,
    jfloat amount) {
    if (fromHandle(handle) == nullptr) return;
    lastwave::audio::DspProcessor::broadcastEqualLoudness(enabled == JNI_TRUE, amount);
}

extern "C" JNIEXPORT void JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeSetTubeWarmth(
    JNIEnv*,
    jobject,
    jlong handle,
    jfloat amount) {
    if (fromHandle(handle) == nullptr) return;
    lastwave::audio::DspProcessor::broadcastTubeWarmth(amount);
}

extern "C" JNIEXPORT void JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeSetChannelMode(
    JNIEnv*,
    jobject,
    jlong handle,
    jint mode) {
    if (fromHandle(handle) == nullptr) return;
    lastwave::audio::DspProcessor::broadcastChannelMode(mode);
}

extern "C" JNIEXPORT void JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeSetPolarityInvert(
    JNIEnv*,
    jobject,
    jlong handle,
    jboolean invert) {
    if (fromHandle(handle) == nullptr) return;
    lastwave::audio::DspProcessor::broadcastPolarityInvert(invert == JNI_TRUE);
}

extern "C" JNIEXPORT void JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeSetTestToneMode(
    JNIEnv*,
    jobject,
    jlong handle,
    jint mode) {
    if (fromHandle(handle) == nullptr) return;
    lastwave::audio::DspProcessor::broadcastTestToneMode(mode);
}

extern "C" JNIEXPORT void JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeSetResamplerConfig(
    JNIEnv*,
    jobject,
    jlong handle,
    jint qualityTier,
    jint phaseMode) {
    if (auto* engine = fromHandle(handle); engine != nullptr) {
        engine->setResamplerConfig(qualityTier, phaseMode);
    }
}

extern "C" JNIEXPORT void JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeSetStereoWidth(
    JNIEnv*,
    jobject,
    jlong handle,
    jfloat width) {
    if (fromHandle(handle) == nullptr) return;
    lastwave::audio::DspProcessor::broadcastStereoWidth(width);
}

extern "C" JNIEXPORT void JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeSetChannelBalance(
    JNIEnv*,
    jobject,
    jlong handle,
    jfloat balanceDb) {
    if (fromHandle(handle) == nullptr) return;
    lastwave::audio::DspProcessor::broadcastChannelBalance(balanceDb);
}

extern "C" JNIEXPORT void JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeSetNightMode(
    JNIEnv*,
    jobject,
    jlong handle,
    jboolean enabled) {
    if (fromHandle(handle) == nullptr) return;
    lastwave::audio::DspProcessor::broadcastNightMode(enabled == JNI_TRUE);
}

extern "C" JNIEXPORT void JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeSetAbCompareBypass(
    JNIEnv*,
    jobject,
    jlong handle,
    jboolean bypass,
    jfloat compensationDb) {
    if (fromHandle(handle) == nullptr) return;
    lastwave::audio::DspProcessor::broadcastAbCompare(bypass == JNI_TRUE, compensationDb);
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeGetAudioTelemetry(
    JNIEnv* env,
    jobject,
    jlong handle,
    jfloatArray outTelemetry) {
    if (fromHandle(handle) == nullptr || outTelemetry == nullptr ||
        env->GetArrayLength(outTelemetry) <
            static_cast<jsize>(lastwave::audio::DspProcessor::kTelemetryCount)) {
        return JNI_FALSE;
    }
    std::array<float, lastwave::audio::DspProcessor::kTelemetryCount> buf{};
    const bool ok = lastwave::audio::DspProcessor::broadcastReadTelemetry(buf.data(), buf.size());
    env->SetFloatArrayRegion(outTelemetry, 0, static_cast<jsize>(buf.size()), buf.data());
    if (env->ExceptionCheck()) return JNI_FALSE;
    return ok ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT void JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeSetSmoothVolume(
    JNIEnv*,
    jobject,
    jlong handle,
    jfloat targetGain,
    jfloat rampMs) {
    if (fromHandle(handle) != nullptr) {
        lastwave::audio::DspProcessor::broadcastSmoothVolume(targetGain, rampMs);
    }
}

extern "C" JNIEXPORT void JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeSetGraphSnapshot(
    JNIEnv* env,
    jobject,
    jlong handle,
    jintArray nodeTypes,
    jbooleanArray enabledFlags,
    jfloatArray wetMixes) {
    if (fromHandle(handle) == nullptr || nodeTypes == nullptr || enabledFlags == nullptr || wetMixes == nullptr) {
        return;
    }
    const jsize count = std::min({
        env->GetArrayLength(nodeTypes),
        env->GetArrayLength(enabledFlags),
        env->GetArrayLength(wetMixes),
        static_cast<jsize>(lastwave::audio::kMaxGraphNodes),
    });
    if (count <= 0) return;

    std::array<jint, lastwave::audio::kMaxGraphNodes> typesBuf{};
    std::array<jboolean, lastwave::audio::kMaxGraphNodes> enabledBuf{};
    std::array<jfloat, lastwave::audio::kMaxGraphNodes> wetBuf{};
    env->GetIntArrayRegion(nodeTypes, 0, count, typesBuf.data());
    env->GetBooleanArrayRegion(enabledFlags, 0, count, enabledBuf.data());
    env->GetFloatArrayRegion(wetMixes, 0, count, wetBuf.data());
    if (env->ExceptionCheck()) return;

    std::array<lastwave::audio::DspNodeSlot, lastwave::audio::kMaxGraphNodes> slots{};
    for (jsize i = 0; i < count; ++i) {
        const auto rawType = std::clamp(
            static_cast<std::int32_t>(typesBuf[i]),
            0,
            static_cast<std::int32_t>(lastwave::audio::kMaxGraphNodes) - 1);
        slots[static_cast<std::size_t>(i)] = {
            static_cast<lastwave::audio::DspNodeType>(rawType),
            enabledBuf[i] == JNI_TRUE,
            std::isfinite(wetBuf[i]) ? std::clamp(wetBuf[i], 0.0F, 1.0F) : 1.0F,
        };
    }
    lastwave::audio::DspProcessor::broadcastGraphSnapshot(
        slots.data(),
        static_cast<std::uint32_t>(count));
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeGetGraphTelemetry(
    JNIEnv* env,
    jobject,
    jlong handle,
    jfloatArray outTelemetry) {
    if (fromHandle(handle) == nullptr || outTelemetry == nullptr ||
        env->GetArrayLength(outTelemetry) <
            static_cast<jsize>(lastwave::audio::kGraphTelemetryTotalFloats)) {
        return JNI_FALSE;
    }
    std::array<float, lastwave::audio::kGraphTelemetryTotalFloats> buf{};
    const bool ok = lastwave::audio::DspProcessor::broadcastReadGraphTelemetry(buf.data(), buf.size());
    env->SetFloatArrayRegion(outTelemetry, 0, static_cast<jsize>(buf.size()), buf.data());
    if (env->ExceptionCheck()) return JNI_FALSE;
    return ok ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeLoadConvolverIr(
    JNIEnv* env, jobject, jlong handle, jfloatArray irData, jint channels, jboolean autoGain) {
    if (fromHandle(handle) == nullptr || irData == nullptr) return JNI_FALSE;
    const jsize len = env->GetArrayLength(irData);
    if (len <= 0 || channels <= 0) return JNI_FALSE;
    std::vector<float> buf(static_cast<std::size_t>(len));
    env->GetFloatArrayRegion(irData, 0, len, buf.data());
    if (env->ExceptionCheck()) return JNI_FALSE;
    const std::size_t frames = static_cast<std::size_t>(len) / static_cast<std::size_t>(channels);
    return lastwave::audio::DspProcessor::broadcastLoadConvolverIr(buf.data(), frames, channels, autoGain == JNI_TRUE)
        ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT void JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeSetConvolverParams(
    JNIEnv*, jobject, jlong handle, jboolean enabled, jfloat wetMix, jfloat preGainDb) {
    if (fromHandle(handle) != nullptr) {
        lastwave::audio::DspProcessor::broadcastConvolverParams(enabled == JNI_TRUE, wetMix, preGainDb);
    }
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeLoadVdcText(
    JNIEnv* env, jobject, jlong handle, jstring vdcText) {
    if (fromHandle(handle) == nullptr || vdcText == nullptr) return JNI_FALSE;
    const char* chars = env->GetStringUTFChars(vdcText, nullptr);
    if (chars == nullptr) return JNI_FALSE;
    const std::string text(chars);
    env->ReleaseStringUTFChars(vdcText, chars);
    return lastwave::audio::DspProcessor::broadcastLoadVdcText(text) ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT void JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeSetVdcParams(
    JNIEnv*, jobject, jlong handle, jboolean enabled, jfloat wetMix) {
    if (fromHandle(handle) != nullptr) {
        lastwave::audio::DspProcessor::broadcastVdcParams(enabled == JNI_TRUE, wetMix);
    }
}

extern "C" JNIEXPORT void JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeSetLinearPhaseGeq(
    JNIEnv* env, jobject, jlong handle, jboolean enabled, jfloatArray gainsDb) {
    if (fromHandle(handle) == nullptr || gainsDb == nullptr) return;
    const jsize len = std::min<jsize>(env->GetArrayLength(gainsDb), 15);
    std::array<float, 15> buf{};
    if (len > 0) env->GetFloatArrayRegion(gainsDb, 0, len, buf.data());
    if (env->ExceptionCheck()) return;
    lastwave::audio::DspProcessor::broadcastLinearPhaseGeq(enabled == JNI_TRUE, buf.data(), static_cast<std::size_t>(len));
}

extern "C" JNIEXPORT void JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeSetIso226Loudness(
    JNIEnv*, jobject, jlong handle, jboolean enabled, jfloat refPhon, jfloat curPhon, jfloat amount) {
    if (fromHandle(handle) != nullptr) {
        lastwave::audio::DspProcessor::broadcastIso226Loudness(enabled == JNI_TRUE, refPhon, curPhon, amount);
    }
}

extern "C" JNIEXPORT void JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeSetTruePeakLimiter(
    JNIEnv*, jobject, jlong handle, jboolean enabled, jfloat ceilingDbfs, jfloat releaseMs, jboolean softClip) {
    if (fromHandle(handle) != nullptr) {
        lastwave::audio::DspProcessor::broadcastTruePeakLimiter(enabled == JNI_TRUE, ceilingDbfs, releaseMs, softClip == JNI_TRUE);
    }
}

extern "C" JNIEXPORT void JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeSetDynamicAgc(
    JNIEnv*, jobject, jlong handle, jboolean enabled, jfloat targetDbfs, jfloat maxGainDb, jfloat gateDbfs) {
    if (fromHandle(handle) != nullptr) {
        lastwave::audio::DspProcessor::broadcastDynamicAgc(enabled == JNI_TRUE, targetDbfs, maxGainDb, gateDbfs);
    }
}

extern "C" JNIEXPORT void JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeSetMultibandGlobal(
    JNIEnv* env, jobject, jlong handle, jboolean enabled, jfloatArray splitsHz) {
    if (fromHandle(handle) == nullptr) return;
    std::array<float, 4> buf{120.0f, 500.0f, 2200.0f, 8000.0f};
    if (splitsHz != nullptr && env->GetArrayLength(splitsHz) >= 4) {
        env->GetFloatArrayRegion(splitsHz, 0, 4, buf.data());
        if (env->ExceptionCheck()) return;
    }
    lastwave::audio::DspProcessor::broadcastMultibandGlobal(enabled == JNI_TRUE, buf.data());
}

extern "C" JNIEXPORT void JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeSetMultibandBand(
    JNIEnv*, jobject, jlong handle, jint bandIdx,
    jfloat threshDb, jfloat ratio, jfloat kneeDb, jfloat atkMs, jfloat relMs, jfloat makeupDb,
    jboolean bypass, jboolean solo, jboolean mute) {
    if (fromHandle(handle) == nullptr || bandIdx < 0 || bandIdx >= 5) return;
    lastwave::audio::MultibandCompNode::BandParams bp;
    bp.threshDb = threshDb; bp.ratio = ratio; bp.kneeDb = kneeDb;
    bp.attackMs = atkMs; bp.releaseMs = relMs; bp.makeupDb = makeupDb;
    bp.bypass = bypass == JNI_TRUE; bp.solo = solo == JNI_TRUE; bp.mute = mute == JNI_TRUE;
    lastwave::audio::DspProcessor::broadcastMultibandBand(static_cast<std::size_t>(bandIdx), bp);
}

extern "C" JNIEXPORT void JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeSetFetComp(
    JNIEnv*, jobject, jlong handle, jboolean enabled, jfloat driveDb, jfloat ratio, jfloat atkMs, jfloat relMs, jfloat wet) {
    if (fromHandle(handle) != nullptr) {
        lastwave::audio::DspProcessor::broadcastFetComp(enabled == JNI_TRUE, driveDb, ratio, atkMs, relMs, wet);
    }
}

extern "C" JNIEXPORT void JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeSetTransientShaper(
    JNIEnv*, jobject, jlong handle, jboolean enabled, jfloat attackAmt, jfloat sustainAmt) {
    if (fromHandle(handle) != nullptr) {
        lastwave::audio::DspProcessor::broadcastTransientShaper(enabled == JNI_TRUE, attackAmt, sustainAmt);
    }
}

extern "C" JNIEXPORT void JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeSetTubeTape(
    JNIEnv*, jobject, jlong handle, jboolean enabled, jint mode, jfloat driveDb, jfloat warmth, jfloat wet, jint os) {
    if (fromHandle(handle) != nullptr) {
        lastwave::audio::DspProcessor::broadcastTubeTape(enabled == JNI_TRUE, mode, driveDb, warmth, wet, os);
    }
}

extern "C" JNIEXPORT void JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeSetSpectrumExciter(
    JNIEnv*, jobject, jlong handle, jboolean enabled, jfloat intensity, jfloat cutoffHz, jboolean lossyOnly, jboolean isLossless) {
    if (fromHandle(handle) != nullptr) {
        lastwave::audio::DspProcessor::broadcastSpectrumExciter(
            enabled == JNI_TRUE, intensity, cutoffHz, lossyOnly == JNI_TRUE, isLossless == JNI_TRUE);
    }
}

extern "C" JNIEXPORT void JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeSetSubHarmonicBass(
    JNIEnv*, jobject, jlong handle, jboolean enabled, jfloat subAmt, jfloat dynBassDb, jfloat xoverHz) {
    if (fromHandle(handle) != nullptr) {
        lastwave::audio::DspProcessor::broadcastSubHarmonicBass(enabled == JNI_TRUE, subAmt, dynBassDb, xoverHz);
    }
}

extern "C" JNIEXPORT void JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeSetRoomReverb(
    JNIEnv*, jobject, jlong handle, jboolean enabled, jfloat size, jfloat damp, jfloat width, jfloat preMs, jfloat wet) {
    if (fromHandle(handle) != nullptr) {
        lastwave::audio::DspProcessor::broadcastRoomReverb(enabled == JNI_TRUE, size, damp, width, preMs, wet);
    }
}

extern "C" JNIEXPORT void JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeSetStereoEcho(
    JNIEnv*, jobject, jlong handle, jboolean enabled, jfloat delayMs, jfloat fb, jfloat damp, jfloat wet) {
    if (fromHandle(handle) != nullptr) {
        lastwave::audio::DspProcessor::broadcastStereoEcho(enabled == JNI_TRUE, delayMs, fb, damp, wet);
    }
}

extern "C" JNIEXPORT void JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeSetVoiceAndPan(
    JNIEnv*, jobject, jlong handle, jfloat pan, jboolean voiceOn, jfloat voiceAmt, jint voiceMode) {
    if (fromHandle(handle) != nullptr) {
        lastwave::audio::DspProcessor::broadcastVoiceAndPan(pan, voiceOn == JNI_TRUE, voiceAmt, voiceMode);
    }
}

extern "C" JNIEXPORT void JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeSetDynamicEqGlobal(
    JNIEnv*, jobject, jlong handle, jboolean enabled, jboolean deltaListen) {
    if (fromHandle(handle) != nullptr) {
        lastwave::audio::DspProcessor::broadcastDynamicEqGlobal(enabled == JNI_TRUE, deltaListen == JNI_TRUE);
    }
}

extern "C" JNIEXPORT void JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeSetDynamicEqBand(
    JNIEnv*, jobject, jlong handle, jint idx, jboolean enabled,
    jfloat freqHz, jfloat q, jfloat threshDb, jfloat ratio, jfloat maxGainDb, jfloat atkMs, jfloat relMs) {
    if (fromHandle(handle) == nullptr || idx < 0 || idx >= 8) return;
    lastwave::audio::DynamicEqNode::BandConfig bc;
    bc.enabled = enabled == JNI_TRUE;
    bc.freqHz = freqHz; bc.q = q; bc.threshDb = threshDb;
    bc.ratio = ratio; bc.maxGainDb = maxGainDb; bc.attackMs = atkMs; bc.releaseMs = relMs;
    lastwave::audio::DspProcessor::broadcastDynamicEqBand(static_cast<std::size_t>(idx), bc);
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeCompileLiveprog(
    JNIEnv* env, jobject, jlong handle, jstring script) {
    if (fromHandle(handle) == nullptr || script == nullptr) return env->NewStringUTF("ERR:Invalid handle");
    const char* chars = env->GetStringUTFChars(script, nullptr);
    if (chars == nullptr) return env->NewStringUTF("ERR:OOM");
    const std::string src(chars);
    env->ReleaseStringUTFChars(script, chars);
    std::vector<lastwave::audio::LiveprogNode::SliderDecl> sliders;
    std::string err;
    if (!lastwave::audio::DspProcessor::broadcastCompileLiveprog(src, sliders, err)) {
        return env->NewStringUTF(("ERR:" + err).c_str());
    }
    std::string out = "OK:";
    for (std::size_t i = 0; i < sliders.size(); ++i) {
        if (i > 0) out += ";";
        out += sliders[i].name + "," + std::to_string(sliders[i].defaultVal) + "," +
               std::to_string(sliders[i].minVal) + "," + std::to_string(sliders[i].maxVal) + "," +
               std::to_string(sliders[i].step);
    }
    return env->NewStringUTF(out.c_str());
}

extern "C" JNIEXPORT void JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeSetLiveprogEnabled(
    JNIEnv*, jobject, jlong handle, jboolean enabled) {
    if (fromHandle(handle) != nullptr) {
        lastwave::audio::DspProcessor::broadcastLiveprogEnabled(enabled == JNI_TRUE);
    }
}

extern "C" JNIEXPORT void JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeSetLiveprogSlider(
    JNIEnv*, jobject, jlong handle, jint idx, jfloat value) {
    if (fromHandle(handle) != nullptr && idx >= 0) {
        lastwave::audio::DspProcessor::broadcastLiveprogSlider(static_cast<std::size_t>(idx), value);
    }
}

extern "C" JNIEXPORT void JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeSetReverb(
    JNIEnv*,
    jobject,
    jlong handle,
    jint type,
    jfloat amount) {
    if (auto* engine = fromHandle(handle); engine != nullptr) {
        engine->setReverb(type, amount);
    }
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeSetSoundModule(
    JNIEnv* env,
    jobject,
    jlong handle,
    jfloatArray program) {
    auto* engine = fromHandle(handle);
    if (engine == nullptr) return nullptr;
    lastwave::audio::SoundProgram decoded;
    if (program != nullptr) {
        std::vector<float> data(static_cast<std::size_t>(env->GetArrayLength(program)));
        env->GetFloatArrayRegion(program, 0, static_cast<jsize>(data.size()), data.data());
        if (env->ExceptionCheck()) return nullptr;
        const char* problem = lastwave::audio::SoundProgram::decode(data.data(), data.size(), decoded);
        if (problem != nullptr) return env->NewStringUTF(problem);
    }
    engine->setSoundModule(decoded);
    return nullptr;
}

extern "C" JNIEXPORT void JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeSetSoundBlend(
    JNIEnv*,
    jobject,
    jlong handle,
    jfloat leaving,
    jfloat arriving) {
    if (auto* engine = fromHandle(handle); engine != nullptr) {
        engine->setSoundBlend(leaving, arriving);
    }
}

extern "C" JNIEXPORT void JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeSetSoundSpeaker(
    JNIEnv*,
    jobject,
    jlong handle,
    jboolean speaker) {
    if (auto* engine = fromHandle(handle); engine != nullptr) {
        engine->setSoundSpeaker(speaker == JNI_TRUE);
    }
}

// Whether the engine would play it, without playing it.
extern "C" JNIEXPORT jstring JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeSoundProblem(
    JNIEnv* env,
    jobject,
    jfloatArray program) {
    if (program == nullptr) return nullptr;
    std::vector<float> data(static_cast<std::size_t>(env->GetArrayLength(program)));
    env->GetFloatArrayRegion(program, 0, static_cast<jsize>(data.size()), data.data());
    if (env->ExceptionCheck()) return nullptr;
    lastwave::audio::SoundProgram decoded;
    const char* problem = lastwave::audio::SoundProgram::decode(data.data(), data.size(), decoded);
    return problem == nullptr ? nullptr : env->NewStringUTF(problem);
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeIsSoundModuleOverloaded(
    JNIEnv*,
    jobject,
    jlong handle) {
    const auto* engine = fromHandle(handle);
    return (engine != nullptr && engine->isSoundModuleOverloaded()) ? JNI_TRUE : JNI_FALSE;
}
extern "C" JNIEXPORT void JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeSetBitPerfect(
    JNIEnv*,
    jobject,
    jlong handle,
    jboolean enabled) {
    if (auto* engine = fromHandle(handle); engine != nullptr) {
        engine->setBitPerfect(enabled == JNI_TRUE);
    }
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeIsBitPerfect(
    JNIEnv*,
    jobject,
    jlong handle) {
    const auto* engine = fromHandle(handle);
    return (engine != nullptr && engine->isBitPerfect()) ? JNI_TRUE : JNI_FALSE;
}



extern "C" JNIEXPORT void JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeSetEqualizer(
    JNIEnv* env,
    jobject,
    jlong handle,
    jboolean enabled,
    jfloatArray gainsDb) {
    auto* engine = fromHandle(handle);
    if (engine == nullptr || gainsDb == nullptr ||
        env->GetArrayLength(gainsDb) !=
            static_cast<jsize>(lastwave::audio::DspProcessor::kEqualizerBandCount)) {
        return;
    }
    std::array<float, lastwave::audio::DspProcessor::kEqualizerBandCount> gains{};
    env->GetFloatArrayRegion(gainsDb, 0, static_cast<jsize>(gains.size()), gains.data());
    if (env->ExceptionCheck()) return;
    engine->setEqualizer(enabled == JNI_TRUE, gains.data(), gains.size());
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeConfigureMediaProcessor(
    JNIEnv*,
    jobject,
    jlong handle,
    jint inputSampleRate,
    jint outputSampleRate,
    jint channelCount) {
    if (auto* engine = fromHandle(handle); engine != nullptr) {
        try {
            return engine->configureMediaProcessor(
                inputSampleRate, outputSampleRate, channelCount) ? JNI_TRUE : JNI_FALSE;
        } catch (const std::exception&) {
            return JNI_FALSE;
        } catch (...) {
            return JNI_FALSE;
        }
    }
    return JNI_FALSE;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeProcessMediaPcm(
    JNIEnv* env,
    jobject,
    jlong handle,
    jobject inputBuffer,
    jint inputByteOffset,
    jobject outputBuffer,
    jint outputByteOffset,
    jint frameCount,
    jint encoding,
    jint channelCount) {
    auto* engine = fromHandle(handle);
    auto* input = static_cast<std::uint8_t*>(env->GetDirectBufferAddress(inputBuffer));
    auto* output = static_cast<std::uint8_t*>(env->GetDirectBufferAddress(outputBuffer));
    const jlong inputCapacity = env->GetDirectBufferCapacity(inputBuffer);
    const jlong outputCapacity = env->GetDirectBufferCapacity(outputBuffer);
    PcmFormat format{};
    if (engine == nullptr || input == nullptr || output == nullptr ||
        inputCapacity < 0 || outputCapacity < 0 || inputByteOffset < 0 ||
        outputByteOffset < 0 || frameCount <= 0 ||
        (channelCount != 1 && channelCount != 2) || !parseFormat(encoding, format)) {
        return -1;
    }
    if (static_cast<std::size_t>(outputByteOffset) % alignof(float) != 0U) {
        return -1;
    }

    const std::size_t frames = static_cast<std::size_t>(frameCount);
    const std::size_t channels = static_cast<std::size_t>(channelCount);
    const std::size_t inputBytesPerFrame =
        lastwave::audio::PcmConverter::bytesPerSample(format) * channels;
    const std::size_t outputBytesPerFrame = sizeof(float) * channels;
    if (frames > std::numeric_limits<std::size_t>::max() / inputBytesPerFrame ||
        frames > std::numeric_limits<std::size_t>::max() / outputBytesPerFrame) {
        return -1;
    }
    const std::size_t inputOffset = static_cast<std::size_t>(inputByteOffset);
    const std::size_t outputOffset = static_cast<std::size_t>(outputByteOffset);
    const std::size_t requiredInput = frames * inputBytesPerFrame;
    if (inputOffset > static_cast<std::size_t>(inputCapacity) ||
        requiredInput > static_cast<std::size_t>(inputCapacity) - inputOffset ||
        outputOffset > static_cast<std::size_t>(outputCapacity) ||
        static_cast<std::size_t>(outputCapacity) - outputOffset < outputBytesPerFrame) {
        return -1;
    }
    const std::size_t outputFrameCapacity =
        (static_cast<std::size_t>(outputCapacity) - outputOffset) / outputBytesPerFrame;
    std::size_t outputFrames = 0;
    if (!engine->processMediaPcm(
        input + inputOffset,
        frames,
        format,
        reinterpret_cast<float*>(output + outputOffset),
        outputFrameCapacity,
        outputFrames)) {
        return -1;
    }
    return outputFrames <= static_cast<std::size_t>(std::numeric_limits<jint>::max())
        ? static_cast<jint>(outputFrames)
        : -1;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeFlushMediaProcessor(
    JNIEnv* env,
    jobject,
    jlong handle,
    jobject outputBuffer,
    jint outputByteOffset,
    jint channelCount) {
    auto* engine = fromHandle(handle);
    auto* output = static_cast<std::uint8_t*>(env->GetDirectBufferAddress(outputBuffer));
    const jlong outputCapacity = env->GetDirectBufferCapacity(outputBuffer);
    if (engine == nullptr || output == nullptr || outputCapacity < 0 ||
        outputByteOffset < 0 || (channelCount != 1 && channelCount != 2)) {
        return -1;
    }
    if (static_cast<std::size_t>(outputByteOffset) % alignof(float) != 0U) {
        return -1;
    }
    const std::size_t offset = static_cast<std::size_t>(outputByteOffset);
    const std::size_t bytesPerFrame = sizeof(float) * static_cast<std::size_t>(channelCount);
    if (offset > static_cast<std::size_t>(outputCapacity) ||
        static_cast<std::size_t>(outputCapacity) - offset < bytesPerFrame) {
        return -1;
    }
    const std::size_t frameCapacity =
        (static_cast<std::size_t>(outputCapacity) - offset) / bytesPerFrame;
    std::size_t outputFrames = 0;
    if (!engine->flushMediaProcessor(
            reinterpret_cast<float*>(output + offset),
            frameCapacity,
            outputFrames)) {
        return -1;
    }
    return outputFrames <= static_cast<std::size_t>(std::numeric_limits<jint>::max())
        ? static_cast<jint>(outputFrames)
        : -1;
}

extern "C" JNIEXPORT void JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeResetMediaProcessor(
    JNIEnv*,
    jobject,
    jlong handle) {
    if (auto* engine = fromHandle(handle); engine != nullptr) {
        engine->resetMediaProcessor();
    }
}

extern "C" JNIEXPORT jint JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeWritePcm(
    JNIEnv* env,
    jobject,
    jlong handle,
    jobject directBuffer,
    jint byteOffset,
    jint frameCount,
    jint encoding,
    jint inputSampleRate,
    jint inputChannelCount) {
    auto* engine = fromHandle(handle);
    auto* base = static_cast<std::uint8_t*>(env->GetDirectBufferAddress(directBuffer));
    const jlong capacity = env->GetDirectBufferCapacity(directBuffer);
    PcmFormat format{};
    if (engine == nullptr || base == nullptr || capacity < 0 || byteOffset < 0 ||
        frameCount <= 0 || inputSampleRate <= 0 ||
        (inputChannelCount != 1 && inputChannelCount != 2) ||
        !parseFormat(encoding, format)) {
        return 0;
    }

    const std::size_t bytesPerFrame = lastwave::audio::PcmConverter::bytesPerSample(format) *
        static_cast<std::size_t>(inputChannelCount);
    const std::size_t frames = static_cast<std::size_t>(frameCount);
    if (bytesPerFrame == 0 || frames > std::numeric_limits<std::size_t>::max() / bytesPerFrame) {
        return 0;
    }
    const std::size_t requiredBytes = frames * bytesPerFrame;
    const std::size_t offset = static_cast<std::size_t>(byteOffset);
    if (offset > static_cast<std::size_t>(capacity) ||
        requiredBytes > static_cast<std::size_t>(capacity) - offset) {
        return 0;
    }

    const std::size_t consumed = engine->writePcm(
        base + offset,
        frames,
        format,
        inputSampleRate,
        inputChannelCount);
    return static_cast<jint>(std::min<std::size_t>(
        consumed,
        static_cast<std::size_t>(std::numeric_limits<jint>::max())));
}

extern "C" JNIEXPORT jint JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeWriteProcessedPcm(
    JNIEnv* env,
    jobject,
    jlong handle,
    jobject directBuffer,
    jint byteOffset,
    jint frameCount,
    jint inputSampleRate,
    jint inputChannelCount) {
    auto* engine = fromHandle(handle);
    auto* base = static_cast<std::uint8_t*>(env->GetDirectBufferAddress(directBuffer));
    const jlong capacity = env->GetDirectBufferCapacity(directBuffer);
    if (engine == nullptr || base == nullptr || capacity < 0 || byteOffset < 0 ||
        frameCount <= 0 || inputSampleRate <= 0 ||
        (inputChannelCount != 1 && inputChannelCount != 2)) {
        return 0;
    }

    const std::size_t offset = static_cast<std::size_t>(byteOffset);
    if (offset % alignof(float) != 0U) return 0;
    const std::size_t frames = static_cast<std::size_t>(frameCount);
    const std::size_t channels = static_cast<std::size_t>(inputChannelCount);
    if (frames > std::numeric_limits<std::size_t>::max() / channels / sizeof(float)) {
        return 0;
    }
    const std::size_t requiredBytes = frames * channels * sizeof(float);
    if (offset > static_cast<std::size_t>(capacity) ||
        requiredBytes > static_cast<std::size_t>(capacity) - offset) {
        return 0;
    }

    const std::size_t accepted = engine->writeProcessedPcm(
        reinterpret_cast<const float*>(base + offset),
        frames,
        inputSampleRate,
        inputChannelCount);
    return static_cast<jint>(std::min<std::size_t>(
        accepted,
        static_cast<std::size_t>(std::numeric_limits<jint>::max())));
}

extern "C" JNIEXPORT void JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeFlushResampler(
    JNIEnv*,
    jobject,
    jlong handle) {
    if (auto* engine = fromHandle(handle); engine != nullptr) engine->flushResampler();
}

extern "C" JNIEXPORT jint JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeOutputSampleRate(
    JNIEnv*,
    jobject,
    jlong handle) {
    const auto* engine = fromHandle(handle);
    return engine == nullptr ? 0 : engine->outputSampleRate();
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeBufferedFrames(
    JNIEnv*,
    jobject,
    jlong handle) {
    const auto* engine = fromHandle(handle);
    return engine == nullptr ? 0 : static_cast<jlong>(engine->bufferedFrames());
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeUnderrunCount(
    JNIEnv*,
    jobject,
    jlong handle) {
    const auto* engine = fromHandle(handle);
    return engine == nullptr ? 0 : static_cast<jlong>(engine->underrunCount());
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeRenderedFrames(
    JNIEnv*,
    jobject,
    jlong handle) {
    const auto* engine = fromHandle(handle);
    return engine == nullptr ? 0 : static_cast<jlong>(engine->renderedFrames());
}

extern "C" JNIEXPORT jint JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeRequestedSampleRate(
    JNIEnv*,
    jobject,
    jlong handle) {
    const auto* engine = fromHandle(handle);
    return engine == nullptr ? 0 : engine->requestedSampleRate();
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeStreamOpenCount(
    JNIEnv*,
    jobject,
    jlong handle) {
    const auto* engine = fromHandle(handle);
    return engine == nullptr ? 0 : static_cast<jlong>(engine->streamOpenCount());
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeStreamRestartCount(
    JNIEnv*,
    jobject,
    jlong handle) {
    const auto* engine = fromHandle(handle);
    return engine == nullptr ? 0 : static_cast<jlong>(engine->streamRestartCount());
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeRateAdaptationCount(
    JNIEnv*,
    jobject,
    jlong handle) {
    const auto* engine = fromHandle(handle);
    return engine == nullptr ? 0 : static_cast<jlong>(engine->rateAdaptationCount());
}

extern "C" JNIEXPORT void JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeSetSpatialStudioParams(
    JNIEnv*,
    jobject,
    jboolean enabled,
    jint trajectoryMode,
    jfloat speedHz,
    jfloat elevationRangeDeg,
    jfloat manualThetaDeg,
    jfloat manualPhiDeg,
    jfloat virtualRadius,
    jfloat intensityClamp,
    jboolean anchoredCoreEnabled,
    jfloat centerAnchorMix,
    jfloat transientPinStrength,
    jint roomPreset,
    jfloat earlyMix,
    jfloat lateDecay,
    jfloat airAbsorptionAmount,
    jboolean dopplerEnabled,
    jboolean headTrackingEnabled,
    jint lockMode,
    jint driftMode,
    jfloat deadbandDeg,
    jfloat smoothingDamping,
    jint busMode,
    jfloat msWidth,
    jfloat haasDecorrelationMs,
    jint bassMonoHz,
    jboolean autoPhaseGuard) {
    auto& p = lastwave::audio::sharedSpatialParams();
    p.enabled.store(enabled == JNI_TRUE, std::memory_order_release);
    p.trajectoryMode.store(trajectoryMode, std::memory_order_relaxed);
    p.speedHz.store(speedHz, std::memory_order_relaxed);
    p.elevationRangeDeg.store(elevationRangeDeg, std::memory_order_relaxed);
    p.manualThetaDeg.store(manualThetaDeg, std::memory_order_relaxed);
    p.manualPhiDeg.store(manualPhiDeg, std::memory_order_relaxed);
    p.virtualRadius.store(virtualRadius, std::memory_order_relaxed);
    p.intensityClamp.store(intensityClamp, std::memory_order_relaxed);
    p.anchoredCoreEnabled.store(anchoredCoreEnabled == JNI_TRUE, std::memory_order_relaxed);
    p.centerAnchorMix.store(centerAnchorMix, std::memory_order_relaxed);
    p.transientPinStrength.store(transientPinStrength, std::memory_order_relaxed);
    p.roomPreset.store(roomPreset, std::memory_order_relaxed);
    p.earlyMix.store(earlyMix, std::memory_order_relaxed);
    p.lateDecay.store(lateDecay, std::memory_order_relaxed);
    p.airAbsorptionAmount.store(airAbsorptionAmount, std::memory_order_relaxed);
    p.dopplerEnabled.store(dopplerEnabled == JNI_TRUE, std::memory_order_relaxed);
    p.headTrackingEnabled.store(headTrackingEnabled == JNI_TRUE, std::memory_order_relaxed);
    p.lockMode.store(lockMode, std::memory_order_relaxed);
    p.driftMode.store(driftMode, std::memory_order_relaxed);
    p.deadbandDeg.store(deadbandDeg, std::memory_order_relaxed);
    p.smoothingDamping.store(smoothingDamping, std::memory_order_relaxed);
    p.busMode.store(busMode, std::memory_order_relaxed);
    p.msWidth.store(msWidth, std::memory_order_relaxed);
    p.haasDecorrelationMs.store(haasDecorrelationMs, std::memory_order_relaxed);
    p.bassMonoHz.store(bassMonoHz, std::memory_order_relaxed);
    p.autoPhaseGuard.store(autoPhaseGuard == JNI_TRUE, std::memory_order_relaxed);
}

extern "C" JNIEXPORT void JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeSetSpatialHeadPose(
    JNIEnv*,
    jobject,
    jfloat w,
    jfloat x,
    jfloat y,
    jfloat z) {
    lastwave::audio::sharedSpatialParams().writeQuaternion(w, x, y, z);
}

extern "C" JNIEXPORT void JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeTriggerSpatialRecenter(
    JNIEnv*,
    jobject) {
    lastwave::audio::sharedSpatialParams().recenterEpoch.fetch_add(1u, std::memory_order_release);
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeLoadSofaDataset(
    JNIEnv* env,
    jobject,
    jbyteArray data) {
    if (data == nullptr) return JNI_FALSE;
    const jsize len = env->GetArrayLength(data);
    if (len <= 0) return JNI_FALSE;
    jbyte* ptr = env->GetByteArrayElements(data, nullptr);
    if (ptr == nullptr) return JNI_FALSE;
    const bool ok = lastwave::audio::loadSharedSofaBytes(reinterpret_cast<const uint8_t*>(ptr), static_cast<int32_t>(len));
    env->ReleaseByteArrayElements(data, ptr, JNI_ABORT);
    return ok ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT void JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeUnloadSofaDataset(
    JNIEnv*,
    jobject) {
    lastwave::audio::unloadSharedSofa();
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeGetSpatialTelemetry(
    JNIEnv* env,
    jobject,
    jfloatArray outArray) {
    if (outArray == nullptr) return JNI_FALSE;
    if (env->GetArrayLength(outArray) < 15) return JNI_FALSE;
    const auto& t = lastwave::audio::sharedSpatialTelemetry();
    std::array<float, 15> buf{
        t.thetaDeg.load(std::memory_order_relaxed),
        t.phiDeg.load(std::memory_order_relaxed),
        t.radius.load(std::memory_order_relaxed),
        t.headYawDeg.load(std::memory_order_relaxed),
        t.headPitchDeg.load(std::memory_order_relaxed),
        t.headRollDeg.load(std::memory_order_relaxed),
        t.driftBiasDeg.load(std::memory_order_relaxed),
        t.correlation.load(std::memory_order_relaxed),
        t.limiterGrDb.load(std::memory_order_relaxed),
        t.cpuLoadPercent.load(std::memory_order_relaxed),
        static_cast<float>(t.xrunCount.load(std::memory_order_relaxed)),
        t.bypassedBitPerfect.load(std::memory_order_relaxed) ? 1.0f : 0.0f,
        t.pinnaFallbackActive.load(std::memory_order_relaxed) ? 1.0f : 0.0f,
        static_cast<float>(t.sofaGridCount.load(std::memory_order_relaxed)),
        static_cast<float>(t.sampleRateHz.load(std::memory_order_relaxed)),
    };
    env->SetFloatArrayRegion(outArray, 0, 15, buf.data());
    return JNI_TRUE;
}

extern "C" JNIEXPORT void JNICALL
Java_com_lastwave_app_playback_NativeAudioEngine_nativeSetMasteringConfig(
    JNIEnv*,
    jobject,
    jboolean enabled,
    jfloat replayGainDb,
    jboolean headroomPadEnabled,
    jfloat subBassExciterAmount,
    jboolean multibandEnabled,
    jfloat multibandAmount,
    jboolean stereoWidenerEnabled,
    jfloat stereoWidth,
    jboolean tubeSaturationEnabled,
    jfloat tubeDrive,
    jboolean roomReverbEnabled,
    jfloat roomMix,
    jboolean truePeakLimiterEnabled) {
    lastwave::audio::DspProcessor::broadcastMasteringConfig(
        enabled == JNI_TRUE,
        replayGainDb,
        headroomPadEnabled == JNI_TRUE,
        subBassExciterAmount,
        multibandEnabled == JNI_TRUE,
        multibandAmount,
        stereoWidenerEnabled == JNI_TRUE,
        stereoWidth,
        tubeSaturationEnabled == JNI_TRUE,
        tubeDrive,
        roomReverbEnabled == JNI_TRUE,
        roomMix,
        truePeakLimiterEnabled == JNI_TRUE);
}
