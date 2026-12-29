/*
 * Based on NetherFlow by Volodya.rua - https://github.com/volodya-rua/NetherFlow
 * GNU GPL v3 only, with additional terms (credit, name and logo): see NOTICE.
 * Ported to Kotlin for LastWave's zero-permission PCM audio pipeline.
 */
package com.lastwave.app.playback.edgelight

import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.common.Format
import com.google.android.material.color.utilities.Hct
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Collections
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Snapshot read by [com.lastwave.app.ui.edgelight.NetherFlowEdgeOverlay] inside draw scope.
 * Mutated in place every frame — zero per-frame allocations.
 */
class EdgeAudioSnapshot {
    val bands = FloatArray(NetherFlowAudioEngine.BAND_COUNT)
    val slow = FloatArray(NetherFlowAudioEngine.BAND_COUNT)
    var bass: Float = 0f
    var mids: Float = 0f
    var high: Float = 0f
    var kick: Float = 0f
    var energy: Float = 0f
    var beatFired: Boolean = false
    var timeSec: Double = 0.0
}

/**
 * NetherFlow-accurate audio hearing engine (64 perceptual log bands, 40 Hz–16 kHz,
 * per-band adaptive AGC, kick+click transient beat detector, AudioTrack latency alignment).
 *
 * Only runs while at least one edge-lighting surface registers via [setSourceActive].
 * Uses 1024-pt Radix-2 FFT with precomputed tables and ping-pong ring storage so the
 * audio thread never allocates per buffer.
 */
object NetherFlowAudioEngine {
    const val BAND_COUNT = 64
    private const val FFT_SIZE = 1024
    private const val HALF_FFT = FFT_SIZE / 2
    private const val MIN_FEED_INTERVAL_NS = 22_000_000L // ~45 Hz cap; UI smooths to 60–120 Hz
    private const val MIN_BEAT_INTERVAL_MS = 220.0
    private const val MAX_PENDING_FRAMES = 256

    // Precomputed Hanning window & bit-reversal lookup for 1024-pt FFT.
    private val window = FloatArray(FFT_SIZE) { i ->
        (0.5 - 0.5 * cos(2.0 * PI * i / (FFT_SIZE - 1))).toFloat()
    }
    private val bitReverse = IntArray(FFT_SIZE).also { table ->
        val bits = Integer.numberOfTrailingZeros(FFT_SIZE)
        for (i in 0 until FFT_SIZE) {
            table[i] = Integer.reverse(i) ushr (32 - bits)
        }
    }
    private val cosTable = FloatArray(HALF_FFT) { k -> cos(-2.0 * PI * k / FFT_SIZE).toFloat() }
    private val sinTable = FloatArray(HALF_FFT) { k -> sin(-2.0 * PI * k / FFT_SIZE).toFloat() }

    /** Exact NetherFlow perceptual frequency spacing: 40 Hz * 400^(k / 64). */
    fun bandHz(k: Int): Float = 40f * 400f.pow(k / 64f)

    /** Exponential frame-rate-independent smoothing matching NetherFlow's ease(rate, dt). */
    fun ease60(rate: Float, dtSec: Float): Float =
        1f - (1f - rate).pow((dtSec * 60f).coerceAtMost(4f))

    /** Exponential time-constant easing matching NetherFlow's edges/looks.rs ease(dt, tau). */
    fun easeTau(dtSec: Float, tauSec: Float): Float =
        1f - exp(-dtSec / tauSec.coerceAtLeast(1e-4f))

    /** Abramowitz & Stegun 7.1.26 error function (within 1.5e-7). */
    fun erf(x: Float): Float {
        val ax = abs(x)
        val t = 1f / (1f + 0.3275911f * ax)
        val poly = (((((1.061405429f * t - 1.453152027f) * t) + 1.421413741f) * t - 0.284496736f) * t + 0.254829592f) * t
        val y = 1f - poly * exp(-ax * ax)
        return if (x < 0f) -y else y
    }

    /** Standard normal CDF matching NetherFlow's phi(x). */
    fun phi(x: Float): Float = 0.5f * (1f + erf(x * 0.70710677f))

    /** Generates a cinema-grade secondary hue harmonious with [primaryArgb] using HCT. */
    fun harmonizeSecondaryArgb(primaryArgb: Int, isLightSurface: Boolean = false): Int {
        val hct = Hct.fromInt(primaryArgb)
        val shiftedHue = (hct.hue + 48.0) % 360.0
        val chroma = hct.chroma.coerceIn(36.0, 78.0)
        val tone = if (isLightSurface) 52.0 else 68.0
        return Hct.from(shiftedHue, chroma, tone).toInt()
    }

    private val activeSources = Collections.synchronizedSet(HashSet<String>())

    @Volatile
    var isActive: Boolean = false
        private set

    @Volatile
    private var lastFeedNs: Long = 0L

    // Audio-thread scratch buffers (never shared across threads without ThreadLocal).
    private val realBuf = ThreadLocal.withInitial { FloatArray(FFT_SIZE) }
    private val imagBuf = ThreadLocal.withInitial { FloatArray(FFT_SIZE) }

    // Latency-aligned ring of quantized spectra (each slot is HALF_FFT floats in 0..1 + sampleRate + dueUptimeMs).
    private val lock = Any()
    private val pendingDueMs = LongArray(MAX_PENDING_FRAMES)
    private val pendingSampleRate = IntArray(MAX_PENDING_FRAMES)
    private val pendingSpectra = Array(MAX_PENDING_FRAMES) { FloatArray(HALF_FFT) }
    private var ringHead = 0
    private var ringTail = 0
    private var ringCount = 0

    // Latest spectrum held until replaced so steady playback never flashes zeros between buffers.
    private val liveSpectrum = FloatArray(HALF_FFT)
    private var liveSampleRate = 48_000
    private var hasLiveSpectrum = false

    // UI-thread hearing state (single consumer inside EdgeLightingController / Preview).
    internal class HearingState {
        val bands = FloatArray(BAND_COUNT)
        val slow = FloatArray(BAND_COUNT)
        val mean = FloatArray(BAND_COUNT)
        val peak = FloatArray(BAND_COUNT)
        val avg = FloatArray(111)
        var flux = 0f
        var dev = 0f
        var lastBeatMs = 0.0
        var kickEnv = 0f
        var prevBeatMs = 0.0
        var simPulseTimer = 0f
        var clockSec = 0.0

        fun reset() {
            bands.fill(0f)
            slow.fill(0f)
            mean.fill(0f)
            peak.fill(0f)
            avg.fill(0f)
            flux = 0f
            dev = 0f
            kickEnv = 0f
            lastBeatMs = 0.0
            prevBeatMs = 0.0
            simPulseTimer = 0f
        }
    }

    fun setSourceActive(source: String, active: Boolean) {
        synchronized(activeSources) {
            if (active) activeSources.add(source) else activeSources.remove(source)
            isActive = activeSources.isNotEmpty()
            if (!isActive) flush()
        }
    }

    fun flush() {
        synchronized(lock) {
            ringHead = 0
            ringTail = 0
            ringCount = 0
            hasLiveSpectrum = false
            liveSpectrum.fill(0f)
            lastFeedNs = 0L
        }
    }

    /**
     * Read-only PCM tap invoked from `NativeProcessingAudioSink` (before EQ, on a duplicate buffer).
     * Schedules the computed spectrum `bufferLeadMs` ahead so corner light pulses land on the audible beat.
     */
    fun feed(buffer: ByteBuffer, format: Format?, bufferLeadMs: Long) {
        if (!isActive || format == null || !buffer.hasRemaining()) return
        val nowNs = System.nanoTime()
        if (nowNs - lastFeedNs < MIN_FEED_INTERVAL_NS) return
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
        if (totalFrames < 64) return
        lastFeedNs = nowNs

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

        fft1024(re, im)

        val norm = 1f / (FFT_SIZE * 0.20f)
        val dueMs = SystemClock.uptimeMillis() + bufferLeadMs.coerceIn(0L, 4_000L)
        val sr = format.sampleRate.coerceIn(8_000, 192_000)
        synchronized(lock) {
            if (ringCount == MAX_PENDING_FRAMES) {
                // Drop oldest frame if consumer stalled (e.g., screen off).
                ringHead = (ringHead + 1) % MAX_PENDING_FRAMES
                ringCount--
            }
            val dst = pendingSpectra[ringTail]
            for (k in 0 until HALF_FFT) {
                val mag = sqrt(re[k] * re[k] + im[k] * im[k]) * norm
                dst[k] = mag.coerceIn(0f, 1f)
            }
            pendingDueMs[ringTail] = dueMs
            pendingSampleRate[ringTail] = sr
            ringTail = (ringTail + 1) % MAX_PENDING_FRAMES
            ringCount++
        }
    }

    /**
     * Advances [state] by [dtSec] and fills [out] with the exact NetherFlow 64-band hearing +
     * beat impulse. When [simulatePulse] is true (Studio preview while paused), drives a subtle
     * synthetic 118 BPM showcase wave so every look can be auditioned without pressing Play.
     */
    internal fun step(
        state: HearingState,
        out: EdgeAudioSnapshot,
        dtSec: Float,
        isPlaying: Boolean,
        reactiveBeatPulse: Boolean,
        simulatePulse: Boolean = false,
    ) {
        val dt = dtSec.coerceIn(0.001f, 0.08f)
        state.clockSec += dt.toDouble()
        val nowMs = state.clockSec * 1000.0
        out.timeSec = state.clockSec
        out.beatFired = false

        var activeLive: FloatArray? = null
        var sampleRate = liveSampleRate
        if (isPlaying) {
            val uptime = SystemClock.uptimeMillis()
            synchronized(lock) {
                while (ringCount > 0 && pendingDueMs[ringHead] <= uptime) {
                    System.arraycopy(pendingSpectra[ringHead], 0, liveSpectrum, 0, HALF_FFT)
                    liveSampleRate = pendingSampleRate[ringHead]
                    hasLiveSpectrum = true
                    ringHead = (ringHead + 1) % MAX_PENDING_FRAMES
                    ringCount--
                }
                if (hasLiveSpectrum) {
                    activeLive = liveSpectrum
                    sampleRate = liveSampleRate
                }
            }
        }

        if (activeLive != null) {
            val f = activeLive
            val binHz = (sampleRate * 0.5f) / HALF_FFT
            for (k in 0 until BAND_COUNT) {
                val lo = (bandHz(k) / binHz).coerceIn(0f, (HALF_FFT - 2).toFloat())
                val hi = (bandHz(k + 1) / binHz).coerceIn(lo + 0.01f, (HALF_FFT - 1).toFloat())
                val raw = if (hi - lo < 1f) {
                    val i = floor(lo).toInt()
                    val fr = lo - i
                    f[i] * (1f - fr) + f[i + 1] * fr
                } else {
                    val loI = floor(lo).toInt()
                    val hiI = min(HALF_FFT, floor(hi).toInt() + 1)
                    var peakVal = 0f
                    for (i in loI until hiI) {
                        if (f[i] > peakVal) peakVal = f[i]
                    }
                    peakVal
                }
                // Per-band adaptive contrast: kicks & hits jump out regardless of mix loudness.
                state.mean[k] += (raw - state.mean[k]) * ease60(0.03f, dt)
                state.peak[k] = max(raw, state.peak[k] - dt * 0.15f)
                val jump = max(0f, raw - state.mean[k]) / max(0.06f, state.peak[k] - state.mean[k])
                val target = (jump * 0.62f + raw.pow(2.4f) * (0.45f + (k / 63f) * 0.5f)).coerceIn(0f, 1f)
                val rate = if (target > state.bands[k]) 0.65f else 0.13f
                state.bands[k] += (target - state.bands[k]) * ease60(rate, dt)
            }

            // Kick (~90–230 Hz) + click (~1.9–5.2 kHz) flux beat detector (scaled to actual sampleRate).
            val kStart = (90f / binHz).toInt().coerceIn(1, 108)
            val kEnd = (230f / binHz).toInt().coerceIn(kStart + 1, 109)
            val cStart = (1900f / binHz).toInt().coerceIn(10, 108)
            val cEnd = (5200f / binHz).toInt().coerceIn(cStart + 1, 110)
            var kickRise = 0f
            var kickSum = 0f
            for (i in kStart..kEnd) {
                kickRise += max(0f, f[i] - state.avg[i])
                kickSum += f[i]
            }
            var clickRise = 0f
            for (i in cStart..cEnd) {
                clickRise += max(0f, f[i] - state.avg[i])
            }
            for (i in 0..110) {
                state.avg[i] += (f[i] - state.avg[i]) * ease60(0.15f, dt)
            }
            val flux = kickRise / max(1, kEnd - kStart + 1) + 2f * clickRise / max(1, cEnd - cStart + 1)
            // Scaled to 0..1 normalized magnitudes matching NetherFlow cover.rs (`0.5 / 255 ≈ 0.002`).
            val limit = state.flux + state.dev * 2.5f + 0.002f
            if (flux > limit && kickSum > 0.45f && nowMs - state.lastBeatMs > MIN_BEAT_INTERVAL_MS) {
                state.lastBeatMs = nowMs
                if (reactiveBeatPulse) {
                    state.kickEnv = 1f
                    out.beatFired = true
                }
            }
            state.dev += (abs(flux - state.flux) - state.dev) * ease60(0.1f, dt)
            state.flux += (flux - state.flux) * ease60(0.1f, dt)
        } else if (simulatePulse) {
            // Showcase preview cadence (~118 BPM) only when user explicitly previews in Studio.
            state.simPulseTimer += dt
            val beatPeriod = 60f / 118f
            val hit = if (state.simPulseTimer >= beatPeriod) {
                state.simPulseTimer -= beatPeriod
                if (reactiveBeatPulse) {
                    state.kickEnv = 0.92f
                    out.beatFired = true
                }
                true
            } else false
            val phase = (state.simPulseTimer / beatPeriod).coerceIn(0f, 1f)
            val env = exp(-phase * 4.2f)
            for (k in 0 until BAND_COUNT) {
                val u = k / 63f
                val ripple = 0.5f + 0.5f * sin(state.clockSec * (3.2 + u * 5.0) - u * 6.5).toFloat()
                val bassLift = (1f - u) * env * 0.72f
                val target = (0.12f + ripple * 0.38f + bassLift + if (hit && k < 8) 0.25f else 0f).coerceIn(0f, 1f)
                val rate = if (target > state.bands[k]) 0.55f else 0.14f
                state.bands[k] += (target - state.bands[k]) * ease60(rate, dt)
            }
        } else {
            for (k in 0 until BAND_COUNT) {
                state.bands[k] += (0f - state.bands[k]) * ease60(0.12f, dt)
            }
        }

        state.kickEnv *= exp(-dt / 0.24f)
        if (!reactiveBeatPulse) {
            state.kickEnv = 0f
            out.beatFired = false
        }

        var bassSum = 0f
        var midsSum = 0f
        var highSum = 0f
        for (k in 0 until BAND_COUNT) {
            val v = state.bands[k]
            val slowRate = if (v > state.slow[k]) 0.25f else 0.04f
            state.slow[k] += (v - state.slow[k]) * ease60(slowRate, dt)
            out.bands[k] = v
            out.slow[k] = state.slow[k]
            when {
                k < 4 -> bassSum += v
                k in 8 until 40 -> midsSum += state.slow[k]
                k >= 40 -> highSum += v
            }
        }
        out.bass = (bassSum / 4f).coerceIn(0f, 1f)
        out.mids = (midsSum / 32f).coerceIn(0f, 1f)
        out.high = (highSum / 24f).coerceIn(0f, 1f)
        out.kick = state.kickEnv.coerceIn(0f, 1f)
        out.energy = (out.bass * 0.55f + out.mids * 0.30f + out.high * 0.15f).coerceIn(0f, 1f)
    }

    /** In-place 1024-pt Radix-2 Cooley–Tukey FFT using precomputed bit-reversal & twiddle tables. */
    private fun fft1024(re: FloatArray, im: FloatArray) {
        for (i in 0 until FFT_SIZE) {
            val j = bitReverse[i]
            if (i < j) {
                val tr = re[i]; re[i] = re[j]; re[j] = tr
                val ti = im[i]; im[i] = im[j]; im[j] = ti
            }
        }
        var len = 2
        while (len <= FFT_SIZE) {
            val half = len ushr 1
            val step = FFT_SIZE / len
            var i = 0
            while (i < FFT_SIZE) {
                var tableIdx = 0
                for (k in 0 until half) {
                    val wRe = cosTable[tableIdx]
                    val wIm = sinTable[tableIdx]
                    val idx1 = i + k
                    val idx2 = idx1 + half
                    val vRe = re[idx2] * wRe - im[idx2] * wIm
                    val vIm = re[idx2] * wIm + im[idx2] * wRe
                    val uRe = re[idx1]
                    val uIm = im[idx1]
                    re[idx1] = uRe + vRe
                    im[idx1] = uIm + vIm
                    re[idx2] = uRe - vRe
                    im[idx2] = uIm - vIm
                    tableIdx += step
                }
                i += len
            }
            len = len shl 1
        }
    }
}
