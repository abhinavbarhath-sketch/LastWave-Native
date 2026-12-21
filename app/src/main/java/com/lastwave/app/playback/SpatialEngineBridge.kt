package com.lastwave.app.playback

import android.util.Log
import com.lastwave.app.spatial.Spatial8dConfig
import com.lastwave.app.spatial.SpatialRoomPreset
import com.lastwave.app.spatial.SpatialTrajectoryMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Live telemetry polled from C++ TelemetrySnapshot (13 floats) without locks.
 */
data class SpatialEngineTelemetry(
    val inputPeakDb: Float = -120f,
    val outputPeakDb: Float = -120f,
    val limiterGainReductionDb: Float = 0f,
    val currentAzimuthDeg: Float = 0f,
    val currentElevationDeg: Float = 0f,
    val activeSofaId: Int = 0,
    val activeSofaName: String = "Analytical Woodworth / Built-In",
    val clipCount: Long = 0L,
    val sampleRateHz: Int = 48000,
    val activeLayerMode: Int = 0,
    val detectedBpm: Float = 120f,
    val stem1AzimuthDeg: Float = 0f,
    val stem2AzimuthDeg: Float = 120f,
    val stem3AzimuthDeg: Float = -120f,
    val outputRouteLabel: String = "AudioTrack Float32",
)

/**
 * Direct-ByteBuffer JNI wrapper around `lastwave::dsp::LastWaveDspEngine`.
 * Safe for both live Media3 playback and faster-than-real-time offline export.
 */
class SpatialEngineBridge : AutoCloseable {

    private var handle: Long = 0L

    init {
        if (ensureLoaded()) {
            handle = runCatching { nativeCreate() }.getOrDefault(0L)
        }
    }

    val isAvailable: Boolean
        get() = handle != 0L

    fun prepare(sampleRateHz: Double, maxFrames: Int = 4096) {
        val h = handle
        if (h != 0L) nativePrepare(h, sampleRateHz, maxFrames)
    }

    fun reset() {
        val h = handle
        if (h != 0L) nativeReset(h)
    }

    fun processDirect(
        srcDirect: ByteBuffer,
        srcOffsetBytes: Int,
        srcFormat: Int,
        srcChannels: Int,
        frameCount: Int,
        dstDirect: ByteBuffer,
        dstOffsetBytes: Int,
    ): Boolean {
        val h = handle
        if (h == 0L) return false
        return nativeProcessDirect(
            h, srcDirect, srcOffsetBytes, srcFormat, srcChannels, frameCount, dstDirect, dstOffsetBytes,
        )
    }

    fun processFloatInPlace(stereoFloatDirect: ByteBuffer, offsetBytes: Int, frameCount: Int): Boolean {
        val h = handle
        if (h == 0L) return false
        return nativeProcessFloatInPlace(h, stereoFloatDirect, offsetBytes, frameCount)
    }

    fun encodeInt24WavChunk(srcFloatDirect: ByteBuffer, frameCount: Int, dstInt24Direct: ByteBuffer): Boolean {
        val h = handle
        if (h == 0L) return false
        return nativeEncodeInt24WavChunk(h, srcFloatDirect, frameCount, dstInt24Direct)
    }

    fun applyConfig(
        config: Spatial8dConfig,
        bypassAb: Boolean = globalBypassAb,
        replayGainDb: Float = 0f,
        headroomDb: Float = -3.0f,
        layerMode: Int = 0,
        headTrackingMode: Int = 0,
        outOfHeadDistance: Float = 0.5f,
        autoEqEnabled: Boolean = false,
        autoEqProfile: Int = 0,
        dopplerEnabled: Boolean = false,
        limiterCeilingDb: Float = -0.5f,
    ) {
        val h = handle
        if (h == 0L) return
        val preset = when (config.trajectoryMode) {
            SpatialTrajectoryMode.MANUAL -> 0
            SpatialTrajectoryMode.CIRCLE -> 1
            SpatialTrajectoryMode.FIGURE_8 -> 2
            SpatialTrajectoryMode.PENDULUM -> 5
            SpatialTrajectoryMode.SPIRAL -> 4
        }
        val room = when (config.roomPreset) {
            SpatialRoomPreset.STUDIO -> 1
            SpatialRoomPreset.HALL -> 3
            SpatialRoomPreset.OPEN_AIR -> 0
        }
        nativeSetParams(
            handle = h,
            enabled = config.enabled,
            bypassAb = bypassAb,
            replayGainDb = replayGainDb,
            headroomDb = headroomDb,
            wetMix = config.intensity.coerceIn(0f, 1f),
            subBassAnchor = config.bassAnchorEnabled,
            subBassCutoffHz = config.bassCutoffHz.coerceIn(60f, 180f),
            layerMode = layerMode,
            vocalLock = config.vocalLock.coerceIn(0f, 1f),
            trajectoryPreset = preset,
            speedHz = config.speedHz.coerceIn(0.01f, 2f),
            manualAzimuthDeg = config.manualAzimuthDeg,
            manualElevationDeg = config.elevationDeg.coerceIn(-89f, 89f),
            radiusMeters = config.distanceM.coerceIn(0.4f, 8f),
            arcDeg = config.arcDeg.coerceIn(10f, 180f),
            bpmSync = config.bpmSyncEnabled,
            manualBpm = config.bpm.coerceIn(40f, 220f),
            barsPerOrbit = config.beatsPerOrbit.coerceIn(1f, 16f),
            doppler = dopplerEnabled,
            headTrackingMode = headTrackingMode,
            hrtfEnabled = config.hrtfBackendEnabled,
            roomPreset = room,
            roomMix = config.roomMix.coerceIn(0f, 1f),
            outOfHeadDistance = outOfHeadDistance.coerceIn(0f, 1f),
            autoEqEnabled = autoEqEnabled,
            autoEqProfile = autoEqProfile,
            limiterCeilingDb = limiterCeilingDb.coerceIn(-6f, -0.1f),
        )
    }

    fun writeQuaternion(w: Float, x: Float, y: Float, z: Float) {
        val h = handle
        if (h != 0L) nativeWriteQuaternion(h, w, x, y, z)
    }

    fun writeRecenterQuaternion(w: Float, x: Float, y: Float, z: Float) {
        val h = handle
        if (h != 0L) nativeWriteRecenterQuaternion(h, w, x, y, z)
    }

    fun loadSofaBytes(bytes: ByteArray, sampleRateHz: Float, sofaId: Int): Boolean {
        val h = handle
        if (h == 0L || bytes.isEmpty()) return false
        return nativeLoadSofaData(h, bytes, sampleRateHz, sofaId)
    }

    fun clearSofa() {
        val h = handle
        if (h != 0L) nativeClearSofa(h)
    }

    fun drainRetired() {
        val h = handle
        if (h != 0L) nativeDrainRetired(h)
    }

    fun pollTelemetry(outBuf: FloatArray = FloatArray(13)): SpatialEngineTelemetry? {
        val h = handle
        if (h == 0L || !nativePollTelemetry(h, outBuf)) return null
        drainRetired()
        return SpatialEngineTelemetry(
            inputPeakDb = outBuf[0],
            outputPeakDb = outBuf[1],
            limiterGainReductionDb = outBuf[2],
            currentAzimuthDeg = outBuf[3],
            currentElevationDeg = outBuf[4],
            activeSofaId = outBuf[5].toInt(),
            activeSofaName = activeSofaLabel,
            clipCount = outBuf[6].toLong(),
            sampleRateHz = outBuf[7].toInt().coerceAtLeast(8000),
            activeLayerMode = outBuf[8].toInt(),
            detectedBpm = outBuf[9],
            stem1AzimuthDeg = outBuf[10],
            stem2AzimuthDeg = outBuf[11],
            stem3AzimuthDeg = outBuf[12],
            outputRouteLabel = activeOutputRouteLabel,
        )
    }

    override fun close() {
        val h = handle
        if (h != 0L) {
            handle = 0L
            nativeDestroy(h)
        }
    }

    private external fun nativeCreate(): Long
    private external fun nativeDestroy(handle: Long)
    private external fun nativePrepare(handle: Long, sampleRate: Double, maxFrames: Int)
    private external fun nativeReset(handle: Long)
    private external fun nativeProcessDirect(
        handle: Long,
        srcBuf: ByteBuffer,
        srcOffsetBytes: Int,
        srcFormat: Int,
        srcChannels: Int,
        frameCount: Int,
        dstBuf: ByteBuffer,
        dstOffsetBytes: Int,
    ): Boolean
    private external fun nativeProcessFloatInPlace(
        handle: Long,
        stereoFloatBuf: ByteBuffer,
        offsetBytes: Int,
        frameCount: Int,
    ): Boolean
    private external fun nativeEncodeInt24WavChunk(
        handle: Long,
        srcFloatBuf: ByteBuffer,
        frameCount: Int,
        dstInt24Buf: ByteBuffer,
    ): Boolean
    private external fun nativeSetParams(
        handle: Long,
        enabled: Boolean,
        bypassAb: Boolean,
        replayGainDb: Float,
        headroomDb: Float,
        wetMix: Float,
        subBassAnchor: Boolean,
        subBassCutoffHz: Float,
        layerMode: Int,
        vocalLock: Float,
        trajectoryPreset: Int,
        speedHz: Float,
        manualAzimuthDeg: Float,
        manualElevationDeg: Float,
        radiusMeters: Float,
        arcDeg: Float,
        bpmSync: Boolean,
        manualBpm: Float,
        barsPerOrbit: Float,
        doppler: Boolean,
        headTrackingMode: Int,
        hrtfEnabled: Boolean,
        roomPreset: Int,
        roomMix: Float,
        outOfHeadDistance: Float,
        autoEqEnabled: Boolean,
        autoEqProfile: Int,
        limiterCeilingDb: Float,
    )
    private external fun nativeWriteQuaternion(handle: Long, w: Float, x: Float, y: Float, z: Float)
    private external fun nativeWriteRecenterQuaternion(handle: Long, w: Float, x: Float, y: Float, z: Float)
    private external fun nativeLoadSofaData(handle: Long, sofaBytes: ByteArray, sampleRate: Float, sofaId: Int): Boolean
    private external fun nativeClearSofa(handle: Long)
    private external fun nativeDrainRetired(handle: Long)
    private external fun nativePollTelemetry(handle: Long, outFloats: FloatArray): Boolean

    companion object {
        const val FORMAT_INT16 = 0
        const val FORMAT_INT24_PACKED = 1
        const val FORMAT_INT32 = 2
        const val FORMAT_FLOAT32 = 3

        @Volatile
        private var loaded = false

        @Volatile
        var activeHandle: Long = 0L

        @Volatile
        var activeBridge: SpatialEngineBridge? = null

        @Volatile
        var globalBypassAb: Boolean = false

        @Volatile
        var globalHeadTrackingMode: Int = 0

        @Volatile
        var globalAutoEqEnabled: Boolean = false

        @Volatile
        var globalAutoEqProfile: Int = 0

        @Volatile
        var globalDopplerEnabled: Boolean = false

        @Volatile
        var activeSofaLabel: String = "Analytical Woodworth / Built-In"

        @Volatile
        var activeOutputRouteLabel: String = "AudioTrack Float32"

        private val sofaIdCounter = AtomicInteger(1)
        private val pendingSofaBytes = java.util.concurrent.atomic.AtomicReference<Pair<String, ByteArray>?>(null)

        private val _telemetry = MutableStateFlow(SpatialEngineTelemetry())
        val telemetry: StateFlow<SpatialEngineTelemetry> = _telemetry.asStateFlow()

        fun ensureLoaded(): Boolean {
            if (loaded) return true
            return synchronized(this) {
                if (!loaded) {
                    loaded = runCatching {
                        System.loadLibrary("lastwave_audio")
                        true
                    }.onFailure { err ->
                        Log.w("SpatialEngineBridge", "Failed loading lastwave_audio", err)
                    }.getOrDefault(false)
                }
                loaded
            }
        }

        fun registerActive(bridge: SpatialEngineBridge) {
            activeBridge = bridge
            activeHandle = bridge.handle
            pendingSofaBytes.get()?.let { (name, bytes) ->
                val id = sofaIdCounter.incrementAndGet()
                if (bridge.loadSofaBytes(bytes, 48000f, id)) {
                    activeSofaLabel = name
                }
            }
        }

        fun writeActiveQuaternion(w: Float, x: Float, y: Float, z: Float) {
            activeBridge?.writeQuaternion(w, x, y, z)
        }

        fun writeActiveRecenterQuaternion(w: Float, x: Float, y: Float, z: Float) {
            activeBridge?.writeRecenterQuaternion(w, x, y, z)
        }

        fun loadSofaBytesOnActive(name: String, bytes: ByteArray, sampleRateHz: Float = 48000f): Boolean {
            pendingSofaBytes.set(name to bytes)
            activeSofaLabel = name
            val bridge = activeBridge ?: return false
            val id = sofaIdCounter.incrementAndGet()
            return bridge.loadSofaBytes(bytes, sampleRateHz, id)
        }

        fun pollActiveTelemetry(): SpatialEngineTelemetry? {
            val snap = activeBridge?.pollTelemetry() ?: return null
            _telemetry.value = snap
            return snap
        }
    }
}
