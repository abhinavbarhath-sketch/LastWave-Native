package com.lastwave.app.ui.carpelines.effects

import androidx.media3.common.C
import androidx.media3.common.Format
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Collections
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** Matches CarpeLines' `data/audio/ExternalSpectrumAnalyzer.kt` model. */
data class SpectrumFrame(
    val bars: FloatArray,
    val bass: Float,
)

/**
 * Zero-permission real-time Radix-2 FFT spectrum feed tapped straight from LastWave's
 * [com.lastwave.app.playback.NativeProcessingAudioSink] PCM buffers. Only computes when
 * at least one [BetterLyricsSpectrumOverlay] source is mounted.
 */
object CarpeLinesSpectrumEngine {
    private const val FFT_SIZE = 256
    private const val HALF_FFT = FFT_SIZE / 2
    private const val BIN_COUNT = 48

    private val _frame = MutableStateFlow<SpectrumFrame?>(null)
    val frame: StateFlow<SpectrumFrame?> = _frame.asStateFlow()

    private val activeSources = Collections.synchronizedSet(HashSet<String>())

    @Volatile
    var isActive: Boolean = false
        private set

    @Volatile
    var sensitivity: Float = 1f

    private val window = FloatArray(FFT_SIZE) { i ->
        (0.5 - 0.5 * cos(2.0 * PI * i / (FFT_SIZE - 1))).toFloat()
    }
    private val binStarts = IntArray(BIN_COUNT) { b ->
        ((b.toFloat() / BIN_COUNT) * (b.toFloat() / BIN_COUNT) * (HALF_FFT - 2)).toInt().coerceIn(1, HALF_FFT - 2)
    }
    private val binEnds = IntArray(BIN_COUNT) { b ->
        val start = ((b.toFloat() / BIN_COUNT) * (b.toFloat() / BIN_COUNT) * (HALF_FFT - 2)).toInt().coerceIn(1, HALF_FFT - 2)
        (((b + 1).toFloat() / BIN_COUNT) * ((b + 1).toFloat() / BIN_COUNT) * (HALF_FFT - 1)).toInt().coerceIn(start + 1, HALF_FFT)
    }
    private val invLn10 = (1.0 / ln(10.0)).toFloat()
    private val invFftScale = 1f / (FFT_SIZE * 0.25f)
    private val realBuf = ThreadLocal.withInitial { FloatArray(FFT_SIZE) }
    private val imagBuf = ThreadLocal.withInitial { FloatArray(FFT_SIZE) }
    private val smoothBars = FloatArray(BIN_COUNT)
    private val outBuffers = arrayOf(FloatArray(BIN_COUNT), FloatArray(BIN_COUNT))
    @Volatile
    private var outIndex = 0
    @Volatile
    private var lastEmitNs = 0L
    private const val MIN_EMIT_INTERVAL_NS = 33_000_000L // ~30 Hz cap keeps audio thread lean

    fun setSourceActive(source: String, active: Boolean) {
        synchronized(activeSources) {
            if (active) activeSources.add(source) else activeSources.remove(source)
            isActive = activeSources.isNotEmpty()
            if (!isActive) {
                smoothBars.fill(0f)
                outBuffers[0].fill(0f)
                outBuffers[1].fill(0f)
                lastEmitNs = 0L
                _frame.value = null
            }
        }
    }

    fun analyze(buffer: ByteBuffer, format: Format?, sensitivityOverride: Float = sensitivity) {
        if (!isActive || format == null || !buffer.hasRemaining()) return
        val nowNs = System.nanoTime()
        if (nowNs - lastEmitNs < MIN_EMIT_INTERVAL_NS) return
        val channels = format.channelCount.coerceAtLeast(1)
        val enc = format.pcmEncoding
        val bytesPerSample = when (enc) {
            C.ENCODING_PCM_16BIT -> 2
            C.ENCODING_PCM_FLOAT, C.ENCODING_PCM_32BIT -> 4
            C.ENCODING_PCM_24BIT -> 3
            C.ENCODING_PCM_8BIT -> 1
            else -> return
        }
        val bytesPerFrame = bytesPerSample * channels
        val dup = buffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        val totalFrames = dup.remaining() / bytesPerFrame
        if (totalFrames < 16) return
        lastEmitNs = nowNs

        val re = realBuf.get() ?: return
        val im = imagBuf.get() ?: return
        val startPos = dup.position()
        val copyCount = min(totalFrames, FFT_SIZE)
        for (i in 0 until FFT_SIZE) {
            val sample = if (i < copyCount) {
                val frameOffset = startPos + i * bytesPerFrame
                var sum = 0f
                for (ch in 0 until channels) {
                    val pos = frameOffset + ch * bytesPerSample
                    sum += when (enc) {
                        C.ENCODING_PCM_FLOAT -> dup.getFloat(pos)
                        C.ENCODING_PCM_16BIT -> dup.getShort(pos) / 32768f
                        C.ENCODING_PCM_32BIT -> dup.getInt(pos) / 2147483648f
                        C.ENCODING_PCM_24BIT -> {
                            val b0 = dup.get(pos).toInt() and 0xFF
                            val b1 = dup.get(pos + 1).toInt() and 0xFF
                            val b2 = dup.get(pos + 2).toInt()
                            ((b2 shl 16) or (b1 shl 8) or b0) / 8388608f
                        }
                        C.ENCODING_PCM_8BIT -> ((dup.get(pos).toInt() and 0xFF) - 128) / 128f
                        else -> 0f
                    }
                }
                sum / channels
            } else 0f
            re[i] = sample * window[i]
            im[i] = 0f
        }

        fftInPlace(re, im)

        // Ping-pong preallocated output arrays to avoid allocating FloatArray(48) on the audio thread.
        val nextIdx = outIndex xor 1
        outIndex = nextIdx
        val bars = outBuffers[nextIdx]
        var bassSum = 0f
        var bassCount = 0
        for (b in 0 until BIN_COUNT) {
            val startBin = binStarts[b]
            val endBin = binEnds[b]
            var peak = 0f
            for (k in startBin until endBin) {
                val mag = sqrt(re[k] * re[k] + im[k] * im[k]) * invFftScale
                peak = max(peak, mag)
            }
            val compressed = (ln(1f + peak * 9f * sensitivityOverride) * invLn10).coerceIn(0f, 1f)
            val prev = smoothBars[b]
            val blended = if (compressed > prev) compressed * 0.7f + prev * 0.3f else prev * 0.80f + compressed * 0.20f
            smoothBars[b] = blended
            bars[b] = blended
            if (b < 6) {
                bassSum += blended
                bassCount++
            }
        }
        val bass = if (bassCount > 0) (bassSum / bassCount).coerceIn(0f, 1f) else 0f
        _frame.value = SpectrumFrame(bars = bars, bass = bass)
    }

    private fun fftInPlace(re: FloatArray, im: FloatArray) {
        val n = re.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                val tr = re[i]; re[i] = re[j]; re[j] = tr
                val ti = im[i]; im[i] = im[j]; im[j] = ti
            }
        }
        var len = 2
        while (len <= n) {
            val ang = -2.0 * PI / len
            val wlenRe = cos(ang).toFloat()
            val wlenIm = sin(ang).toFloat()
            var i = 0
            while (i < n) {
                var wRe = 1f
                var wIm = 0f
                for (k in 0 until len / 2) {
                    val uRe = re[i + k]
                    val uIm = im[i + k]
                    val vRe = re[i + k + len / 2] * wRe - im[i + k + len / 2] * wIm
                    val vIm = re[i + k + len / 2] * wIm + im[i + k + len / 2] * wRe
                    re[i + k] = uRe + vRe
                    im[i + k] = uIm + vIm
                    re[i + k + len / 2] = uRe - vRe
                    im[i + k + len / 2] = uIm - vIm
                    val nextRe = wRe * wlenRe - wIm * wlenIm
                    wIm = wRe * wlenIm + wIm * wlenRe
                    wRe = nextRe
                }
                i += len
            }
            len = len shl 1
        }
    }
}
