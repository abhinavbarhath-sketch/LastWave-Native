package com.lastwave.app.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import com.lastwave.app.spatial.Spatial8dStage
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Zero-copy Media3 [BaseAudioProcessor] driving [SpatialEngineBridge] (`LastWaveDspEngine`).
 * Accepts PCM_16BIT, PCM_24BIT, PCM_32BIT, and PCM_FLOAT (1-2 channels) and always
 * outputs stereo `C.ENCODING_PCM_FLOAT` at the input sample rate.
 */
@OptIn(UnstableApi::class)
class LastWaveSpatialAudioProcessor(
    private val stage: Spatial8dStage,
    private val bridge: SpatialEngineBridge = SpatialEngineBridge(),
) : BaseAudioProcessor() {

    private var directScratchIn: ByteBuffer = ByteBuffer.allocateDirect(0).order(ByteOrder.nativeOrder())

    val engineBridge: SpatialEngineBridge
        get() = bridge

    init {
        SpatialEngineBridge.registerActive(bridge)
    }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        val encoding = inputAudioFormat.encoding
        val supported = encoding == C.ENCODING_PCM_16BIT ||
            encoding == C.ENCODING_PCM_24BIT ||
            encoding == C.ENCODING_PCM_32BIT ||
            encoding == C.ENCODING_PCM_FLOAT
        if (!supported || inputAudioFormat.channelCount !in 1..2 || inputAudioFormat.sampleRate <= 0) {
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }
        bridge.prepare(inputAudioFormat.sampleRate.toDouble(), 4096)
        syncStageParams()
        return AudioProcessor.AudioFormat(
            inputAudioFormat.sampleRate,
            2,
            C.ENCODING_PCM_FLOAT,
        )
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining <= 0) return

        val ch = inputAudioFormat.channelCount.coerceIn(1, 2)
        val bytesPerFrame = when (inputAudioFormat.encoding) {
            C.ENCODING_PCM_16BIT -> 2 * ch
            C.ENCODING_PCM_24BIT -> 3 * ch
            C.ENCODING_PCM_32BIT, C.ENCODING_PCM_FLOAT -> 4 * ch
            else -> return
        }
        val frameCount = remaining / bytesPerFrame
        if (frameCount <= 0) return

        syncStageParams()

        val outBytes = frameCount * 2 * 4 // stereo Float32
        val outBuf = replaceOutputBuffer(outBytes).order(ByteOrder.nativeOrder())

        if (!bridge.isAvailable) {
            // Passthrough float fallback if native library failed to load
            copyFallbackFloat(inputBuffer, frameCount, ch, inputAudioFormat.encoding, outBuf)
            outBuf.flip()
            return
        }

        val srcFormatCode = when (inputAudioFormat.encoding) {
            C.ENCODING_PCM_16BIT -> SpatialEngineBridge.FORMAT_INT16
            C.ENCODING_PCM_24BIT -> SpatialEngineBridge.FORMAT_INT24_PACKED
            C.ENCODING_PCM_32BIT -> SpatialEngineBridge.FORMAT_INT32
            else -> SpatialEngineBridge.FORMAT_FLOAT32
        }

        val consumedBytes = frameCount * bytesPerFrame
        val srcDirect: ByteBuffer
        val srcOffset: Int
        if (inputBuffer.isDirect) {
            srcDirect = inputBuffer
            srcOffset = inputBuffer.position()
            inputBuffer.position(inputBuffer.position() + consumedBytes)
        } else {
            if (directScratchIn.capacity() < consumedBytes) {
                directScratchIn = ByteBuffer.allocateDirect(consumedBytes).order(ByteOrder.nativeOrder())
            }
            directScratchIn.clear()
            val oldLimit = inputBuffer.limit()
            inputBuffer.limit(inputBuffer.position() + consumedBytes)
            directScratchIn.put(inputBuffer)
            inputBuffer.limit(oldLimit)
            directScratchIn.flip()
            srcDirect = directScratchIn
            srcOffset = 0
        }

        outBuf.position(0)
        outBuf.limit(outBytes)
        bridge.processDirect(
            srcDirect = srcDirect,
            srcOffsetBytes = srcOffset,
            srcFormat = srcFormatCode,
            srcChannels = ch,
            frameCount = frameCount,
            dstDirect = outBuf,
            dstOffsetBytes = 0,
        )
        outBuf.position(0)
        outBuf.limit(outBytes)
    }

    override fun onFlush() {
        bridge.reset()
    }

    override fun onReset() {
        bridge.reset()
    }

    private fun syncStageParams() {
        val cfg = stage.config.value
        bridge.applyConfig(
            config = cfg,
            bypassAb = SpatialEngineBridge.globalBypassAb,
            headTrackingMode = SpatialEngineBridge.globalHeadTrackingMode,
            autoEqEnabled = SpatialEngineBridge.globalAutoEqEnabled,
            autoEqProfile = SpatialEngineBridge.globalAutoEqProfile,
            dopplerEnabled = SpatialEngineBridge.globalDopplerEnabled,
        )
    }

    private fun copyFallbackFloat(
        src: ByteBuffer,
        frames: Int,
        channels: Int,
        encoding: Int,
        dst: ByteBuffer,
    ) {
        val le = src.order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until frames) {
            val l: Float
            val r: Float
            when (encoding) {
                C.ENCODING_PCM_16BIT -> {
                    l = le.short / 32768f
                    r = if (channels >= 2) le.short / 32768f else l
                }
                C.ENCODING_PCM_24BIT -> {
                    fun read24(): Float {
                        val b0 = le.get().toInt() and 0xFF
                        val b1 = le.get().toInt() and 0xFF
                        val b2 = le.get().toInt()
                        return ((b2 shl 16) or (b1 shl 8) or b0) / 8388608f
                    }
                    l = read24()
                    r = if (channels >= 2) read24() else l
                }
                C.ENCODING_PCM_32BIT -> {
                    l = le.int / 2147483648f
                    r = if (channels >= 2) le.int / 2147483648f else l
                }
                else -> {
                    l = le.float
                    r = if (channels >= 2) le.float else l
                }
            }
            dst.putFloat(l)
            dst.putFloat(r)
        }
    }
}
