#include "../core/LastWaveDspEngine.h"
#include "mysofa.h"
#include <jni.h>
#include <algorithm>
#include <cstdint>

using namespace lastwave::dsp;

namespace {

LastWaveDspEngine* asEngine(jlong handle) noexcept {
    return reinterpret_cast<LastWaveDspEngine*>(handle);
}

void drainRetireQueue(LastWaveDspEngine* engine) noexcept {
    if (!engine) return;
    RetiredResource retired{};
    while (engine->retireQueue().pop(retired)) {
        if (retired.sofaHandle != nullptr) {
            mysofa_close(retired.sofaHandle);
        }
    }
}

} // namespace

extern "C" {

JNIEXPORT jlong JNICALL
Java_com_lastwave_app_playback_SpatialEngineBridge_nativeCreate(JNIEnv*, jobject) {
    return reinterpret_cast<jlong>(new LastWaveDspEngine());
}

JNIEXPORT void JNICALL
Java_com_lastwave_app_playback_SpatialEngineBridge_nativeDestroy(JNIEnv*, jobject, jlong handle) {
    LastWaveDspEngine* engine = asEngine(handle);
    if (!engine) return;
    // Drain any pending commands/retired handles safely during teardown
    EngineCommand cmd{};
    while (engine->cmdQueue().pop(cmd)) {
        if (cmd.type == EngineCmdType::SetSofaHandle && cmd.sofaHandle != nullptr) {
            mysofa_close(cmd.sofaHandle);
        }
    }
    drainRetireQueue(engine);
    delete engine;
}

JNIEXPORT void JNICALL
Java_com_lastwave_app_playback_SpatialEngineBridge_nativePrepare(
    JNIEnv*, jobject, jlong handle, jdouble sampleRate, jint maxFrames) {
    if (auto* engine = asEngine(handle)) {
        engine->prepare(sampleRate, maxFrames);
    }
}

JNIEXPORT void JNICALL
Java_com_lastwave_app_playback_SpatialEngineBridge_nativeReset(JNIEnv*, jobject, jlong handle) {
    if (auto* engine = asEngine(handle)) {
        engine->reset();
    }
}

JNIEXPORT jboolean JNICALL
Java_com_lastwave_app_playback_SpatialEngineBridge_nativeProcessDirect(
    JNIEnv* env, jobject, jlong handle,
    jobject srcBuf, jint srcOffsetBytes, jint srcFormat, jint srcChannels, jint frameCount,
    jobject dstBuf, jint dstOffsetBytes) {
    auto* engine = asEngine(handle);
    if (!engine || !srcBuf || !dstBuf || frameCount <= 0) return JNI_FALSE;

    const auto* srcBase = static_cast<const uint8_t*>(env->GetDirectBufferAddress(srcBuf));
    auto* dstBase = static_cast<uint8_t*>(env->GetDirectBufferAddress(dstBuf));
    if (!srcBase || !dstBase) return JNI_FALSE;

    const auto fmt = static_cast<PcmSampleFormat>(std::clamp<int32_t>(srcFormat, 0, 3));
    engine->processDirect(
        srcBase + std::max(0, srcOffsetBytes),
        fmt,
        srcChannels,
        frameCount,
        reinterpret_cast<float*>(dstBase + std::max(0, dstOffsetBytes)));
    return JNI_TRUE;
}

JNIEXPORT jboolean JNICALL
Java_com_lastwave_app_playback_SpatialEngineBridge_nativeProcessFloatInPlace(
    JNIEnv* env, jobject, jlong handle,
    jobject stereoFloatBuf, jint offsetBytes, jint frameCount) {
    auto* engine = asEngine(handle);
    if (!engine || !stereoFloatBuf || frameCount <= 0) return JNI_FALSE;
    auto* base = static_cast<uint8_t*>(env->GetDirectBufferAddress(stereoFloatBuf));
    if (!base) return JNI_FALSE;
    engine->processBlock(reinterpret_cast<float*>(base + std::max(0, offsetBytes)), frameCount);
    return JNI_TRUE;
}

JNIEXPORT jboolean JNICALL
Java_com_lastwave_app_playback_SpatialEngineBridge_nativeEncodeInt24WavChunk(
    JNIEnv* env, jobject, jlong handle,
    jobject srcFloatBuf, jint frameCount, jobject dstInt24Buf) {
    auto* engine = asEngine(handle);
    if (!engine || !srcFloatBuf || !dstInt24Buf || frameCount <= 0) return JNI_FALSE;
    const auto* src = static_cast<const float*>(env->GetDirectBufferAddress(srcFloatBuf));
    auto* dst = static_cast<uint8_t*>(env->GetDirectBufferAddress(dstInt24Buf));
    if (!src || !dst) return JNI_FALSE;
    engine->formatConverter().stereoFloat32ToInt24Packed(src, frameCount, dst);
    return JNI_TRUE;
}

JNIEXPORT void JNICALL
Java_com_lastwave_app_playback_SpatialEngineBridge_nativeSetParams(
    JNIEnv*, jobject, jlong handle,
    jboolean enabled, jboolean bypassAb,
    jfloat replayGainDb, jfloat headroomDb, jfloat wetMix,
    jboolean subBassAnchor, jfloat subBassCutoffHz,
    jint layerMode, jfloat vocalLock,
    jint trajectoryPreset, jfloat speedHz,
    jfloat manualAzimuthDeg, jfloat manualElevationDeg,
    jfloat radiusMeters, jfloat arcDeg,
    jboolean bpmSync, jfloat manualBpm, jfloat barsPerOrbit, jboolean doppler,
    jint headTrackingMode, jboolean hrtfEnabled,
    jint roomPreset, jfloat roomMix, jfloat outOfHeadDistance,
    jboolean autoEqEnabled, jint autoEqProfile, jfloat limiterCeilingDb) {
    auto* engine = asEngine(handle);
    if (!engine) return;
    auto& p = engine->params();
    p.enabled.store(enabled == JNI_TRUE, std::memory_order_relaxed);
    p.bypassAb.store(bypassAb == JNI_TRUE, std::memory_order_relaxed);
    p.replayGainDb.store(replayGainDb, std::memory_order_relaxed);
    p.headroomDb.store(headroomDb, std::memory_order_relaxed);
    p.wetMix.store(wetMix, std::memory_order_relaxed);
    p.subBassAnchorEnabled.store(subBassAnchor == JNI_TRUE, std::memory_order_relaxed);
    p.subBassCutoffHz.store(subBassCutoffHz, std::memory_order_relaxed);
    p.layerMode.store(layerMode, std::memory_order_relaxed);
    p.vocalLock.store(vocalLock, std::memory_order_relaxed);
    p.trajectoryPreset.store(trajectoryPreset, std::memory_order_relaxed);
    p.speedHz.store(speedHz, std::memory_order_relaxed);
    p.manualAzimuthDeg.store(manualAzimuthDeg, std::memory_order_relaxed);
    p.manualElevationDeg.store(manualElevationDeg, std::memory_order_relaxed);
    p.radiusMeters.store(radiusMeters, std::memory_order_relaxed);
    p.arcDeg.store(arcDeg, std::memory_order_relaxed);
    p.bpmSyncEnabled.store(bpmSync == JNI_TRUE, std::memory_order_relaxed);
    p.manualBpm.store(manualBpm, std::memory_order_relaxed);
    p.barsPerOrbit.store(barsPerOrbit, std::memory_order_relaxed);
    p.dopplerEnabled.store(doppler == JNI_TRUE, std::memory_order_relaxed);
    p.headTrackingMode.store(headTrackingMode, std::memory_order_relaxed);
    p.hrtfEnabled.store(hrtfEnabled == JNI_TRUE, std::memory_order_relaxed);
    p.roomPreset.store(roomPreset, std::memory_order_relaxed);
    p.roomMix.store(roomMix, std::memory_order_relaxed);
    p.outOfHeadDistance.store(outOfHeadDistance, std::memory_order_relaxed);
    p.autoEqEnabled.store(autoEqEnabled == JNI_TRUE, std::memory_order_relaxed);
    p.autoEqProfile.store(autoEqProfile, std::memory_order_relaxed);
    p.limiterCeilingDb.store(limiterCeilingDb, std::memory_order_relaxed);
}

JNIEXPORT void JNICALL
Java_com_lastwave_app_playback_SpatialEngineBridge_nativeWriteQuaternion(
    JNIEnv*, jobject, jlong handle, jfloat w, jfloat x, jfloat y, jfloat z) {
    if (auto* engine = asEngine(handle)) {
        engine->params().writeQuaternion(w, x, y, z);
    }
}

JNIEXPORT void JNICALL
Java_com_lastwave_app_playback_SpatialEngineBridge_nativeWriteRecenterQuaternion(
    JNIEnv*, jobject, jlong handle, jfloat w, jfloat x, jfloat y, jfloat z) {
    if (auto* engine = asEngine(handle)) {
        engine->params().writeRecenterQuaternion(w, x, y, z);
    }
}

JNIEXPORT jboolean JNICALL
Java_com_lastwave_app_playback_SpatialEngineBridge_nativeLoadSofaData(
    JNIEnv* env, jobject, jlong handle, jbyteArray sofaBytes, jfloat sampleRate, jint sofaId) {
    auto* engine = asEngine(handle);
    if (!engine || !sofaBytes) return JNI_FALSE;

    const jsize len = env->GetArrayLength(sofaBytes);
    if (len <= 0) return JNI_FALSE;
    jbyte* raw = env->GetByteArrayElements(sofaBytes, nullptr);
    if (!raw) return JNI_FALSE;

    int filterLen = 0;
    int err = 0;
    MYSOFA_EASY* easy = mysofa_open_data(
        reinterpret_cast<const char*>(raw),
        static_cast<long>(len),
        sampleRate > 1.0f ? sampleRate : 48000.0f,
        &filterLen,
        &err);
    env->ReleaseByteArrayElements(sofaBytes, raw, JNI_ABORT);

    if (!easy || err != MYSOFA_OK || filterLen <= 0) {
        if (easy) mysofa_close(easy);
        return JNI_FALSE;
    }

    EngineCommand cmd{};
    cmd.type = EngineCmdType::SetSofaHandle;
    cmd.sofaHandle = easy;
    cmd.sofaFilterLen = filterLen;
    cmd.sofaId = sofaId;
    if (!engine->cmdQueue().push(cmd)) {
        mysofa_close(easy);
        return JNI_FALSE;
    }
    return JNI_TRUE;
}

JNIEXPORT void JNICALL
Java_com_lastwave_app_playback_SpatialEngineBridge_nativeClearSofa(JNIEnv*, jobject, jlong handle) {
    if (auto* engine = asEngine(handle)) {
        EngineCommand cmd{};
        cmd.type = EngineCmdType::SetSofaHandle;
        cmd.sofaHandle = nullptr;
        cmd.sofaFilterLen = 0;
        cmd.sofaId = 0;
        engine->cmdQueue().push(cmd);
    }
}

JNIEXPORT void JNICALL
Java_com_lastwave_app_playback_SpatialEngineBridge_nativeDrainRetired(JNIEnv*, jobject, jlong handle) {
    drainRetireQueue(asEngine(handle));
}

JNIEXPORT jboolean JNICALL
Java_com_lastwave_app_playback_SpatialEngineBridge_nativePollTelemetry(
    JNIEnv* env, jobject, jlong handle, jfloatArray outFloats) {
    auto* engine = asEngine(handle);
    if (!engine || !outFloats || env->GetArrayLength(outFloats) < 13) return JNI_FALSE;
    const auto& t = engine->telemetry();
    jfloat buf[13] = {
        t.inputPeakDb.load(std::memory_order_relaxed),
        t.outputPeakDb.load(std::memory_order_relaxed),
        t.limiterGainReductionDb.load(std::memory_order_relaxed),
        t.currentAzimuthDeg.load(std::memory_order_relaxed),
        t.currentElevationDeg.load(std::memory_order_relaxed),
        static_cast<jfloat>(t.activeSofaId.load(std::memory_order_relaxed)),
        static_cast<jfloat>(t.clipCount.load(std::memory_order_relaxed)),
        static_cast<jfloat>(t.sampleRateHz.load(std::memory_order_relaxed)),
        static_cast<jfloat>(t.activeLayerMode.load(std::memory_order_relaxed)),
        t.detectedBpm.load(std::memory_order_relaxed),
        t.stem1AzimuthDeg.load(std::memory_order_relaxed),
        t.stem2AzimuthDeg.load(std::memory_order_relaxed),
        t.stem3AzimuthDeg.load(std::memory_order_relaxed),
    };
    env->SetFloatArrayRegion(outFloats, 0, 13, buf);
    return JNI_TRUE;
}

} // extern "C"
