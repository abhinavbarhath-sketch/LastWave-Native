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
    private const val MAX_LEAD_MS = 4_000L

    /** Keeps NaN/Infinity out of FFT & AGC state (Kotlin's `Float.NaN.coerceIn` returns NaN). */
    private fun sanitizeFinite(v: Float, lo: Float, hi: Float): Float =
        if (v.isFinite()) v.coerceIn(lo, hi) else 0f

    /**
     * Computes real audible lead time for a PCM buffer entering the sink:
     * `(presentationTimeUs - positionUs) / playbackSpeed`, bounded by the AudioTrack depth.
     * Replaces passing raw `getAudioTrackBufferSizeUs() / 1000L`, which is the ring capacity
     * (often 1–2.7 s too late) and `C.TIME_UNSET` on direct/USB outputs.
     */
    internal fun computeLeadMs(
        presentationTimeUs: Long,
        positionUs: Long,
        playbackSpeed: Float,
        bufferDepthUs: Long,
    ): Long {
        if (presentationTimeUs == C.TIME_UNSET || positionUs == Long.MIN_VALUE) return 0L
        val speed = if (playbackSpeed.isFinite() && playbackSpeed > 0.05f) playbackSpeed else 1f
        val deltaUs = presentationTimeUs - positionUs
        if (deltaUs <= 0L) return 0L
        val ceilingMs = if (bufferDepthUs != C.TIME_UNSET && bufferDepthUs > 0L) {
            (bufferDepthUs / 1000L).coerceIn(250L, MAX_LEAD_MS)
        } else {
            2_000L
        }
        val leadMs = (deltaUs / (1000.0 * speed)).toLong()
        return leadMs.coerceIn(0L, ceilingMs)
    }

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

    // Rolling mono PCM history so codecs emitting small chunks (e.g. 256 frames) still feed a
    // full continuous 1024-sample FFT window instead of zero-padded smeared bins.
    private val pcmRing = FloatArray(FFT_SIZE)
    private var pcmWritePos = 0
    private var pcmFilled = 0
    private var pcmSampleRate = 0

    // Monotonic counter bumped on flush() (seek / track switch) so each UI consumer resets its
    // transient beat-detector averages without waiting for them to drift down.
    @Volatile
    private var flushGeneration: Long = 0L

    // Latest spectrum held until replaced so steady playback never flashes zeros between buffers.
    private val liveSpectrum = FloatArray(HALF_FFT)
    private var liveSampleRate = 48_000
    private var hasLiveSpectrum = false

    // UI-thread hearing state (single consumer inside EdgeLightingController / Preview / Spectrum).
    internal class HearingState {
        val bands = FloatArray(BAND_COUNT)
        val slow = FloatArray(BAND_COUNT)
        val mean = FloatArray(BAND_COUNT)
        val peak = FloatArray(BAND_COUNT)
        val avg = FloatArray(111)
        val rawSpectrum = FloatArray(HALF_FFT)
        var lastFlushGen: Long = 0L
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
            rawSpectrum.fill(0f)
            flux = 0f
            dev = 0f
            kickEnv = 0f
            lastBeatMs = 0.0
            prevBeatMs = 0.0
            simPulseTimer = 0f
        }

        fun resetDetectorOnFlush() {
            mean.fill(0f)
            peak.fill(0f)
            avg.fill(0f)
            flux = 0f
            dev = 0f
            kickEnv = 0f
            lastBeatMs = 0.0
            prevBeatMs = 0.0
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
            pcmRing.fill(0f)
            pcmWritePos = 0
            pcmFilled = 0
            pcmSampleRate = 0
            lastFeedNs = 0L
            flushGeneration++
        }
    }

    /** Current flush epoch; exposed for regression verification. */
    internal fun currentFlushGeneration(): Long = flushGeneration

    /**
     * Read-only PCM tap invoked from `NativeProcessingAudioSink` (before EQ, on a duplicate buffer).
     * Schedules the computed spectrum `bufferLeadMs` ahead so visuals land on the audible beat.
     */
    fun feed(buffer: ByteBuffer, format: Format?, bufferLeadMs: Long) {
        if (!isActive || format == null || !buffer.hasRemaining()) return
        val nowNs = System.nanoTime()
        val prevNs = lastFeedNs
        if (prevNs != 0L && nowNs - prevNs < MIN_FEED_INTERVAL_NS) return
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
        if (totalFrames < 32) return
        lastFeedNs = nowNs

        val re = realBuf.get() ?: return
        val im = imagBuf.get() ?: return
        val startPos = dup.position()
        val sr = format.sampleRate.coerceIn(8_000, 192_000)

        // Append up to FFT_SIZE most recent frames into the rolling mono PCM window so short
        // codec chunks never get smeared by 75% zero padding.
        val takeFrames = min(totalFrames, FFT_SIZE)
        val skipFrames = totalFrames - takeFrames
        var filledLocal: Int
        synchronized(lock) {
            if (pcmSampleRate != sr) {
                pcmRing.fill(0f)
                pcmWritePos = 0
                pcmFilled = 0
                pcmSampleRate = sr
            }
            for (i in 0 until takeFrames) {
                val frameOffset = startPos + (skipFrames + i) * bytesPerFrame
                var sum = 0f
                for (ch in 0 until channels) {
                    val pos = frameOffset + ch * bytesPerSample
                    sum += when (enc) {
                        C.ENCODING_PCM_FLOAT -> sanitizeFinite(dup.getFloat(pos), -4f, 4f)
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
                pcmRing[pcmWritePos] = sanitizeFinite(sum / channels, -4f, 4f)
                pcmWritePos = (pcmWritePos + 1) % FFT_SIZE
                if (pcmFilled < FFT_SIZE) pcmFilled++
            }
            filledLocal = pcmFilled
            // Unwrap ring oldest → newest, remove DC offset (stops Hanning DC leakage into bin 1
            // sub-bass), and apply Hanning window.
            val readStart = (pcmWritePos - FFT_SIZE + FFT_SIZE) % FFT_SIZE
            val zeroHead = FFT_SIZE - filledLocal
            var dcSum = 0f
            for (i in zeroHead until FFT_SIZE) {
                dcSum += pcmRing[(readStart + i) % FFT_SIZE]
            }
            val dcMean = if (filledLocal > 0) dcSum / filledLocal else 0f
            for (i in 0 until FFT_SIZE) {
                val sample = if (i < zeroHead) 0f else (pcmRing[(readStart + i) % FFT_SIZE] - dcMean)
                re[i] = sample * window[i]
                im[i] = 0f
            }
        }
        if (filledLocal < 64) return

        fft1024(re, im)

        val norm = 1f / (FFT_SIZE * 0.22f)
        val dueMs = SystemClock.uptimeMillis() + bufferLeadMs.coerceIn(0L, MAX_LEAD_MS)
        synchronized(lock) {
            if (ringCount == MAX_PENDING_FRAMES) {
                // Drop oldest frame if consumer stalled (e.g., screen off).
                ringHead = (ringHead + 1) % MAX_PENDING_FRAMES
                ringCount--
            }
            val dst = pendingSpectra[ringTail]
            for (k in 0 until HALF_FFT) {
                val mag = sqrt(re[k] * re[k] + im[k] * im[k]) * norm
                dst[k] = sanitizeFinite(mag, 0f, 1f)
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

        var hasActiveLive = false
        var sampleRate = liveSampleRate
        val flushGen = flushGeneration
        if (state.lastFlushGen != flushGen) {
            state.lastFlushGen = flushGen
            state.resetDetectorOnFlush()
        }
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
                    // Snapshot into consumer-local buffer under lock so audio/other UI consumers
                    // can never tear the array mid-read.
                    System.arraycopy(liveSpectrum, 0, state.rawSpectrum, 0, HALF_FFT)
                    sampleRate = liveSampleRate
                    hasActiveLive = true
                }
            }
        }

        if (hasActiveLive) {
            val f = state.rawSpectrum
            val binHz = (sampleRate * 0.5f) / HALF_FFT
            for (k in 0 until BAND_COUNT) {
                // Start at bin 1.0 to reject DC offset energy leaking into the lowest sub-bass bars.
                val lo = (bandHz(k) / binHz).coerceIn(1f, (HALF_FFT - 2).toFloat())
                val hi = (bandHz(k + 1) / binHz).coerceIn(lo + 0.01f, (HALF_FFT - 1).toFloat())
                val rawUnclamped = if (hi - lo < 1f) {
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
                val raw = sanitizeFinite(rawUnclamped, 0f, 1f)
                // Per-band adaptive contrast: kicks & hits jump out regardless of mix loudness.
                state.mean[k] = sanitizeFinite(state.mean[k] + (raw - state.mean[k]) * ease60(0.03f, dt), 0f, 1f)
                state.peak[k] = sanitizeFinite(max(raw, state.peak[k] - dt * 0.15f), 0f, 1f)
                val jump = max(0f, raw - state.mean[k]) / max(0.06f, state.peak[k] - state.mean[k])
                val target = sanitizeFinite(jump * 0.62f + raw.pow(2.4f) * (0.45f + (k / 63f) * 0.5f), 0f, 1f)
                val rate = if (target > state.bands[k]) 0.65f else 0.13f
                state.bands[k] = sanitizeFinite(state.bands[k] + (target - state.bands[k]) * ease60(rate, dt), 0f, 1f)
            }

            // Kick (~90–230 Hz) + click (~1.9–5.2 kHz) flux beat detector (scaled to actual sampleRate).
            val kStart = (90f / binHz).toInt().coerceIn(1, 108)
            val kEnd = (230f / binHz).toInt().coerceIn(kStart + 1, 109)
            val cStart = (1900f / binHz).toInt().coerceIn(10, 108)
            val cEnd = (5200f / binHz).toInt().coerceIn(cStart + 1, 110)
            var kickRise = 0f
            var kickSum = 0f
            for (i in kStart..kEnd) {
                val fi = sanitizeFinite(f[i], 0f, 1f)
                kickRise += max(0f, fi - state.avg[i])
                kickSum += fi
            }
            var clickRise = 0f
            for (i in cStart..cEnd) {
                clickRise += max(0f, sanitizeFinite(f[i], 0f, 1f) - state.avg[i])
            }
            for (i in 0..110) {
                val fi = sanitizeFinite(f[i], 0f, 1f)
                state.avg[i] = sanitizeFinite(state.avg[i] + (fi - state.avg[i]) * ease60(0.15f, dt), 0f, 1f)
            }
            val flux = sanitizeFinite(
                kickRise / max(1, kEnd - kStart + 1) + 2f * clickRise / max(1, cEnd - cStart + 1),
                0f,
                10f,
            )
            // Scaled to 0..1 normalized magnitudes matching NetherFlow cover.rs (`0.5 / 255 ≈ 0.002`).
            val limit = state.flux + state.dev * 2.5f + 0.002f
            if (flux > limit && kickSum > 0.45f && nowMs - state.lastBeatMs > MIN_BEAT_INTERVAL_MS) {
                state.lastBeatMs = nowMs
                if (reactiveBeatPulse) {
                    state.kickEnv = 1f
                    out.beatFired = true
                }
            }
            state.dev = sanitizeFinite(state.dev + (abs(flux - state.flux) - state.dev) * ease60(0.1f, dt), 0f, 10f)
            state.flux = sanitizeFinite(state.flux + (flux - state.flux) * ease60(0.1f, dt), 0f, 10f)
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
        out.bass = sanitizeFinite(bassSum / 4f, 0f, 1f)
        out.mids = sanitizeFinite(midsSum / 32f, 0f, 1f)
        out.high = sanitizeFinite(highSum / 24f, 0f, 1f)
        out.kick = sanitizeFinite(state.kickEnv, 0f, 1f)
        out.energy = sanitizeFinite(out.bass * 0.55f + out.mids * 0.30f + out.high * 0.15f, 0f, 1f)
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
