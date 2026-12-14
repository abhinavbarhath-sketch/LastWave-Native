package com.lastwave.app.playback.otherworldly

import androidx.media3.common.C
import androidx.media3.common.Format
import com.lastwave.app.data.otherworldly.engine.BandLevels
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Receives band levels from [BandAnalyzer] on the playback thread. */
interface BandListener {
    fun onBands(levels: BandLevels, isKick: Boolean, isVocalAccent: Boolean)
    fun onBandsFlushed() {}
}

/**
 * Five-band read-only analyser for DEAF-FIRST (4.4) / Infrasound (8.5),
 * modelled on MusicHapticsAnalyzer: same sink tap, same decimation, same
 * never-modify-the-buffer contract. Bands: sub <20 Hz, bass 20-120 Hz,
 * low-mid ~250 Hz, vocal ~1.1 kHz, high >6 kHz. Levels are peak-normalized
 * 0..1 so quiet masters still move the skin patterns.
 */
class BandAnalyzer(internal val listener: BandListener) {

    @Volatile var isAnalysisActive: Boolean = false

    private var encoding = C.ENCODING_INVALID
    private var channels = 0
    private var sampleRate = 0
    private var bytesPerFrame = 0

    private class Biquad {
        var b0 = 1f; var b1 = 0f; var b2 = 0f; var a1 = 0f; var a2 = 0f
        var x1 = 0f; var x2 = 0f; var y1 = 0f; var y2 = 0f
        var acc = 0f
        fun step(x: Float): Float {
            val y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
            x2 = x1; x1 = x; y2 = y1; y1 = y
            return y
        }
        fun reset() { x1 = 0f; x2 = 0f; y1 = 0f; y2 = 0f; acc = 0f }
    }

    private val sub = Biquad()
    private val bass = Biquad()
    private val lowMid = Biquad()
    private val vocal = Biquad()
    private val high = Biquad()

    private var windowFrames = 480
    private var windowCount = 0
    private val peaks = FloatArray(5) { 0.05f }
    private val slows = FloatArray(5) { 0.01f }
    private var framesSinceKick = COUNTER_CAP
    private var framesSinceVocal = COUNTER_CAP
    private var minKickFrames = 5280
    private var minVocalFrames = 3840

    fun analyze(buffer: ByteBuffer, format: Format?) {
        if (!isAnalysisActive || format == null || !buffer.hasRemaining()) return
        if (!ensureFormat(format)) return
        val data = buffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        while (data.remaining() >= bytesPerFrame) {
            var mono = readMonoFrame(data)
            if (data.remaining() >= bytesPerFrame) mono = (mono + readMonoFrame(data)) * 0.5f
            sub.acc += sub.step(mono).let { it * it }
            bass.acc += bass.step(mono).let { it * it }
            lowMid.acc += lowMid.step(mono).let { it * it }
            vocal.acc += vocal.step(mono).let { it * it }
            high.acc += high.step(mono).let { it * it }
            windowCount += DECIMATION
            framesSinceKick += DECIMATION
            framesSinceVocal += DECIMATION
            if (windowCount >= windowFrames) {
                val samples = (windowCount / DECIMATION).coerceAtLeast(1)
                val rms = FloatArray(5) { i ->
                    val b = when (i) { 0 -> sub; 1 -> bass; 2 -> lowMid; 3 -> vocal; else -> high }
                    val v = sqrt((b.acc / samples).toDouble()).toFloat()
                    b.acc = 0f
                    v
                }
                windowCount = 0
                evaluate(rms)
            }
        }
    }

    fun flush() {
        resetState()
        if (isAnalysisActive) listener.onBandsFlushed()
    }

    fun reset() {
        resetState()
        encoding = C.ENCODING_INVALID
        if (isAnalysisActive) listener.onBandsFlushed()
    }

    private fun evaluate(rms: FloatArray) {
        framesSinceKick = minOf(framesSinceKick, COUNTER_CAP)
        framesSinceVocal = minOf(framesSinceVocal, COUNTER_CAP)
        val norm = FloatArray(5)
        for (i in 0..4) {
            slows[i] = slows[i] * 0.96f + rms[i] * 0.04f
            peaks[i] = maxOf(rms[i], peaks[i] * 0.9985f).coerceAtLeast(0.006f)
            norm[i] = (rms[i] / peaks[i]).coerceIn(0f, 1f)
        }
        val bassRatio = rms[1] / maxOf(slows[1], 0.004f)
        val vocalRatio = rms[3] / maxOf(slows[3], 0.004f)
        val isKick = framesSinceKick >= minKickFrames && rms[1] > 0.005f && bassRatio > 1.3f && norm[1] > 0.45f
        val isVocal = framesSinceVocal >= minVocalFrames && rms[3] > 0.004f && vocalRatio > 1.28f && norm[3] > 0.45f
        if (isKick) framesSinceKick = 0
        if (isVocal) framesSinceVocal = 0
        listener.onBands(
            BandLevels(
                sub = norm[0], bass = norm[1], lowMid = norm[2], vocal = norm[3], high = norm[4],
                atMs = System.currentTimeMillis(),
            ),
            isKick, isVocal,
        )
    }

    private fun ensureFormat(format: Format): Boolean {
        val enc = format.pcmEncoding; val ch = format.channelCount; val sr = format.sampleRate
        if (enc == encoding && ch == channels && sr == sampleRate) return bytesPerFrame > 0
        encoding = enc; channels = ch; sampleRate = sr
        val bps = when (enc) {
            C.ENCODING_PCM_16BIT -> 2
            C.ENCODING_PCM_24BIT -> 3
            C.ENCODING_PCM_32BIT, C.ENCODING_PCM_FLOAT -> 4
            else -> 0
        }
        if (bps == 0 || ch <= 0 || sr < 8000) { bytesPerFrame = 0; return false }
        bytesPerFrame = bps * ch
        windowFrames = (sr * 0.010f).toInt().coerceAtLeast(128)
        minKickFrames = (sr * 0.110f).toInt()
        minVocalFrames = (sr * 0.080f).toInt()
        val rate = sr.toFloat() / DECIMATION
        lowPass(sub, rate, 20f)
        lowPass(bass, rate, 120f)
        bandPass(lowMid, rate, 250f, 0.7f)
        bandPass(vocal, rate, 1100f, 0.85f)
        highPass(high, rate, 6000f)
        resetState()
        return true
    }

    private fun lowPass(b: Biquad, rate: Float, fc: Float) {
        val w = (2.0 * PI * fc.coerceAtMost(rate * 0.45f) / rate).toFloat()
        val cosW = cos(w); val alpha = (sin(w) / (2 * 0.7071)).toFloat()
        val a0 = 1f + alpha
        b.b0 = ((1 - cosW) * 0.5).toFloat() / a0; b.b1 = (1 - cosW).toFloat() / a0; b.b2 = b.b0
        b.a1 = (-2 * cosW).toFloat() / a0; b.a2 = (1 - alpha) / a0
    }

    private fun bandPass(b: Biquad, rate: Float, fc: Float, q: Float) {
        val w = (2.0 * PI * fc.coerceAtMost(rate * 0.45f) / rate).toFloat()
        val cosW = cos(w); val alpha = (sin(w) / (2 * q)).toFloat()
        val a0 = 1f + alpha
        b.b0 = alpha / a0; b.b1 = 0f; b.b2 = -alpha / a0
        b.a1 = (-2 * cosW).toFloat() / a0; b.a2 = (1 - alpha) / a0
    }

    private fun highPass(b: Biquad, rate: Float, fc: Float) {
        val w = (2.0 * PI * fc.coerceAtMost(rate * 0.45f) / rate).toFloat()
        val cosW = cos(w); val alpha = (sin(w) / (2 * 0.7071)).toFloat()
        val a0 = 1f + alpha
        b.b0 = ((1 + cosW) * 0.5).toFloat() / a0; b.b1 = (-(1 + cosW)).toFloat() / a0; b.b2 = b.b0
        b.a1 = (-2 * cosW).toFloat() / a0; b.a2 = (1 - alpha) / a0
    }

    private fun readMonoFrame(data: ByteBuffer): Float {
        var sum = 0f
        when (encoding) {
            C.ENCODING_PCM_FLOAT -> repeat(channels) { sum += data.getFloat() }
            C.ENCODING_PCM_16BIT -> repeat(channels) { sum += data.getShort() / 32768f }
            C.ENCODING_PCM_32BIT -> repeat(channels) { sum += data.getInt() / 2147483648f }
            C.ENCODING_PCM_24BIT -> repeat(channels) {
                val b0 = data.get().toInt() and 0xFF
                val b1 = data.get().toInt() and 0xFF
                val b2 = data.get().toInt()
                sum += ((b2 shl 16) or (b1 shl 8) or b0) / 8388608f
            }
        }
        return (sum / channels).coerceIn(-1f, 1f)
    }

    private fun resetState() {
        listOf(sub, bass, lowMid, vocal, high).forEach { it.reset() }
        slows.fill(0.01f)
        windowCount = 0
        framesSinceKick = COUNTER_CAP
        framesSinceVocal = COUNTER_CAP
    }

    private companion object {
        const val DECIMATION = 2
        const val COUNTER_CAP = 1 shl 28
    }
}
