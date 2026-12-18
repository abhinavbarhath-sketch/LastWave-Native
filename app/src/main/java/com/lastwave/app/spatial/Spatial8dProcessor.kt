package com.lastwave.app.spatial

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.tanh

/** User-facing configuration for the real-time 8D binaural audio processor. */
data class Spatial8dConfig(
    val enabled: Boolean = false,
    /** Orbit speed in rotations per second (Hz). 0.15 Hz ≈ 6.7s per full 360° orbit. */
    val speedHz: Float = 0.15f,
    /** Spatial depth / wet blend (0f = dry, 1f = full 8D orbit). */
    val intensity: Float = 0.80f,
    /** Concert-hall / room ambience mix (0f = dry, 1f = spacious hall). */
    val roomMix: Float = 0.35f,
)

/**
 * Shared state holder for the 8D audio stage across playback decks, analogous
 * to [com.lastwave.app.playback.LoudnessStage]. Holds the active [config] and
 * the live orbiting azimuth angle so the UI can animate in sync with audio
 * without allocating on the audio thread.
 */
class Spatial8dStage {
    private val _config = MutableStateFlow(Spatial8dConfig())
    val config: StateFlow<Spatial8dConfig> = _config.asStateFlow()

    /** Current soundstage azimuth in degrees (-180..180, 0 = front), updated by the live deck. */
    @Volatile
    var currentAzimuthDeg: Float = 0f
        internal set

    fun update(transform: (Spatial8dConfig) -> Spatial8dConfig) {
        _config.value = transform(_config.value)
    }

    fun setConfig(newConfig: Spatial8dConfig) {
        _config.value = newConfig
    }

    fun createProcessor(): Spatial8dProcessor = Spatial8dProcessor(this)
}

/**
 * Real-time 8D binaural processor for interleaved stereo `PCM_FLOAT` audio.
 *
 * Combines:
 * 1. Continuous 360° head-orbiting azimuth using [BinauralMath] (Woodworth ITD
 *    with linear-interpolated fractional delay, ILD far-ear attenuation, and
 *    far-ear head-shadow low-pass filtering).
 * 2. Stereo-preserving cross-ear placement so wide stereo mixes retain depth.
 * 3. Lightweight allocation-free Schroeder stereo room reverb (4 damped combs
 *    + 2 allpass filters per channel) for the signature 8D spatial hall feel.
 * 4. Click-free wet/dry ramping on toggle.
 */
class Spatial8dProcessor(
    private val stage: Spatial8dStage,
) {
    private var configuredRate: Int = 0
    private var phaseRad: Double = 0.0
    private var currentWet: Float = 0f

    // Circular delay lines for fractional Woodworth ITD (512 samples supports up to 384 kHz).
    private val delaySize = 512
    private val delayMask = delaySize - 1
    private val delayL = FloatArray(delaySize)
    private val delayR = FloatArray(delaySize)
    private var delayWriteIdx = 0

    // One-pole head-shadow low-pass states.
    private var lpL = 0.0
    private var lpR = 0.0

    // Lightweight Schroeder stereo reverb (pre-allocated when sampleRate changes).
    private var combBufL: Array<FloatArray> = emptyArray()
    private var combBufR: Array<FloatArray> = emptyArray()
    private var combIdxL = IntArray(4)
    private var combIdxR = IntArray(4)
    private var combLpL = FloatArray(4)
    private var combLpR = FloatArray(4)

    private var apBufL: Array<FloatArray> = emptyArray()
    private var apBufR: Array<FloatArray> = emptyArray()
    private var apIdxL = IntArray(2)
    private var apIdxR = IntArray(2)

    /** Publishes an azimuth rendered by the native node (this stage bypassed). */
    fun publishAzimuth(azimuthDeg: Float) {
        stage.currentAzimuthDeg = azimuthDeg
    }

    fun reset() {
        delayL.fill(0f)
        delayR.fill(0f)
        delayWriteIdx = 0
        lpL = 0.0
        lpR = 0.0
        for (i in combBufL.indices) {
            combBufL[i].fill(0f)
            combBufR[i].fill(0f)
        }
        combIdxL.fill(0)
        combIdxR.fill(0)
        combLpL.fill(0f)
        combLpR.fill(0f)
        for (i in apBufL.indices) {
            apBufL[i].fill(0f)
            apBufR[i].fill(0f)
        }
        apIdxL.fill(0)
        apIdxR.fill(0)
    }

    /**
     * Processes an interleaved stereo `PCM_FLOAT` [ByteBuffer] in-place.
     * Leaves the buffer's position and limit untouched.
     */
    fun process(buffer: ByteBuffer, channelCount: Int, sampleRate: Int, publishAzimuth: Boolean = true) {
        if (channelCount != 2 || sampleRate <= 0 || !buffer.hasRemaining()) return
        val cfg = stage.config.value
        val targetWet = if (cfg.enabled) cfg.intensity.coerceIn(0f, 1f) else 0f
        if (targetWet <= 0f && currentWet <= 1e-5f) {
            currentWet = 0f
            return
        }

        ensureSampleRate(sampleRate)
        val originalOrder = buffer.order()
        buffer.order(ByteOrder.LITTLE_ENDIAN)
        try {
            val startPos = buffer.position()
            val endPos = buffer.limit()
            val frameCount = (endPos - startPos) / (Float.SIZE_BYTES * 2)
            if (frameCount <= 0) return

            val speedHz = cfg.speedHz.coerceIn(0.02f, 0.80f).toDouble()
            val roomMix = cfg.roomMix.coerceIn(0f, 1f)
            val phaseStep = 2.0 * PI * speedHz / sampleRate
            val rampStep = 1f / (0.020f * sampleRate).coerceAtLeast(1f)

            var pos = startPos
            for (f in 0 until frameCount) {
                val inL = buffer.getFloat(pos)
                val inR = buffer.getFloat(pos + 4)

                if (currentWet < targetWet) {
                    currentWet = (currentWet + rampStep).coerceAtMost(targetWet)
                } else if (currentWet > targetWet) {
                    currentWet = (currentWet - rampStep).coerceAtLeast(targetWet)
                }

                phaseRad = BinauralMath.normalizeAzimuth(phaseRad + phaseStep)

                val (outL, outR) = processStereoFrame(inL, inR, sampleRate, roomMix, currentWet)
                buffer.putFloat(pos, outL)
                buffer.putFloat(pos + 4, outR)
                pos += 8
            }

            if (publishAzimuth) {
                stage.currentAzimuthDeg = Math.toDegrees(phaseRad).toFloat()
            }
        } finally {
            buffer.order(originalOrder)
        }
    }

    /** Pure-Kotlin array entry point for unit tests. */
    internal fun processInterleaved(samples: FloatArray, sampleRate: Int, publishAzimuth: Boolean = false) {
        if (samples.size < 2 || sampleRate <= 0) return
        val cfg = stage.config.value
        val targetWet = if (cfg.enabled) cfg.intensity.coerceIn(0f, 1f) else 0f
        if (targetWet <= 0f && currentWet <= 1e-5f) {
            currentWet = 0f
            return
        }
        ensureSampleRate(sampleRate)
        val speedHz = cfg.speedHz.coerceIn(0.02f, 0.80f).toDouble()
        val roomMix = cfg.roomMix.coerceIn(0f, 1f)
        val phaseStep = 2.0 * PI * speedHz / sampleRate
        val rampStep = 1f / (0.020f * sampleRate).coerceAtLeast(1f)
        val frames = samples.size / 2
        for (f in 0 until frames) {
            if (currentWet < targetWet) {
                currentWet = (currentWet + rampStep).coerceAtMost(targetWet)
            } else if (currentWet > targetWet) {
                currentWet = (currentWet - rampStep).coerceAtLeast(targetWet)
            }
            phaseRad = BinauralMath.normalizeAzimuth(phaseRad + phaseStep)
            val (outL, outR) = processStereoFrame(samples[f * 2], samples[f * 2 + 1], sampleRate, roomMix, currentWet)
            samples[f * 2] = outL
            samples[f * 2 + 1] = outR
        }
        if (publishAzimuth) {
            stage.currentAzimuthDeg = Math.toDegrees(phaseRad).toFloat()
        }
    }

    private fun processStereoFrame(
        inL: Float,
        inR: Float,
        sampleRate: Int,
        roomMix: Float,
        wet: Float,
    ): Pair<Float, Float> {
        // Store dry stereo inputs in circular delay lines.
        delayL[delayWriteIdx] = inL
        delayR[delayWriteIdx] = inR

        val (delaySamplesL, delaySamplesR) = BinauralMath.earDelaysSamples(phaseRad, sampleRate)
        val (ildL, ildR) = BinauralMath.ildGains(phaseRad)
        val alphaFar = BinauralMath.lowpassAlpha(BinauralMath.farEarCutoffHz(phaseRad), sampleRate)

        // Blend a touch of opposite channel so mono-like or hard-panned stems stay cohesive.
        val rawDelayedL = readInterpolated(delayL, delaySamplesL)
        val rawDelayedR = readInterpolated(delayR, delaySamplesR)
        val cross = 0.18 * (1.0 - abs(sin(phaseRad)))
        val earL = (rawDelayedL * (1.0 - cross) + rawDelayedR * cross) * ildL
        val earR = (rawDelayedR * (1.0 - cross) + rawDelayedL * cross) * ildR

        val alphaL = if (delaySamplesL > 0.0) alphaFar else 1.0
        val alphaR = if (delaySamplesR > 0.0) alphaFar else 1.0
        lpL += alphaL * (earL - lpL)
        lpR += alphaR * (earR - lpR)

        // Lightweight Schroeder room ambience fed by mid signal.
        val monoIn = (inL + inR) * 0.5f * 0.22f
        val (revL, revR) = processReverb(monoIn)

        val spatialGain = 1.08f
        val roomGain = roomMix * 0.48f
        val wetL = (lpL.toFloat() * spatialGain) + (revL * roomGain)
        val wetR = (lpR.toFloat() * spatialGain) + (revR * roomGain)

        val dryMix = 1f - wet
        val mixedL = inL * dryMix + wetL * wet
        val mixedR = inR * dryMix + wetR * wet

        delayWriteIdx = (delayWriteIdx + 1) and delayMask
        return softClip(mixedL) to softClip(mixedR)
    }

    private fun readInterpolated(buf: FloatArray, delaySamples: Double): Float {
        val clamped = delaySamples.coerceIn(0.0, (delaySize - 2).toDouble())
        val intPart = clamped.toInt()
        val frac = (clamped - intPart).toFloat()
        val idx0 = (delayWriteIdx - intPart) and delayMask
        val idx1 = (idx0 - 1) and delayMask
        return buf[idx0] * (1f - frac) + buf[idx1] * frac
    }

    private fun processReverb(input: Float): Pair<Float, Float> {
        var sumL = 0f
        var sumR = 0f
        val feedback = 0.78f
        val damp = 0.35f
        for (i in 0 until 4) {
            val bufL = combBufL[i]
            val idxL = combIdxL[i]
            val outL = bufL[idxL]
            combLpL[i] = outL * (1f - damp) + combLpL[i] * damp
            bufL[idxL] = input + combLpL[i] * feedback
            combIdxL[i] = if (idxL + 1 >= bufL.size) 0 else idxL + 1
            sumL += outL

            val bufR = combBufR[i]
            val idxR = combIdxR[i]
            val outR = bufR[idxR]
            combLpR[i] = outR * (1f - damp) + combLpR[i] * damp
            bufR[idxR] = input + combLpR[i] * feedback
            combIdxR[i] = if (idxR + 1 >= bufR.size) 0 else idxR + 1
            sumR += outR
        }

        var yL = sumL * 0.25f
        var yR = sumR * 0.25f
        val apGain = 0.5f
        for (i in 0 until 2) {
            val bufL = apBufL[i]
            val idxL = apIdxL[i]
            val bufOutL = bufL[idxL]
            val newL = yL + bufOutL * apGain
            bufL[idxL] = newL
            yL = bufOutL - newL * apGain
            apIdxL[i] = if (idxL + 1 >= bufL.size) 0 else idxL + 1

            val bufR = apBufR[i]
            val idxR = apIdxR[i]
            val bufOutR = bufR[idxR]
            val newR = yR + bufOutR * apGain
            bufR[idxR] = newR
            yR = bufOutR - newR * apGain
            apIdxR[i] = if (idxR + 1 >= bufR.size) 0 else idxR + 1
        }
        return yL to yR
    }

    private fun ensureSampleRate(sampleRate: Int) {
        if (configuredRate == sampleRate && combBufL.isNotEmpty()) return
        configuredRate = sampleRate
        val scale = sampleRate / 44100.0
        val baseCombsL = intArrayOf(1116, 1188, 1277, 1356)
        val baseCombsR = intArrayOf(1139, 1211, 1300, 1379)
        val baseApL = intArrayOf(556, 441)
        val baseApR = intArrayOf(579, 464)
        combBufL = Array(4) { i -> FloatArray((baseCombsL[i] * scale).toInt().coerceAtLeast(32)) }
        combBufR = Array(4) { i -> FloatArray((baseCombsR[i] * scale).toInt().coerceAtLeast(32)) }
        apBufL = Array(2) { i -> FloatArray((baseApL[i] * scale).toInt().coerceAtLeast(16)) }
        apBufR = Array(2) { i -> FloatArray((baseApR[i] * scale).toInt().coerceAtLeast(16)) }
        reset()
    }

    private fun softClip(x: Float): Float =
        if (x in -0.95f..0.95f) x else tanh(x.toDouble()).toFloat()
}
