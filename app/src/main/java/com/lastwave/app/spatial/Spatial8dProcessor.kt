package com.lastwave.app.spatial

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tanh

/** User-facing configuration for the real-time 8D binaural audio processor. */
data class Spatial8dConfig(
    val enabled: Boolean = false,
    /** Orbit speed in rotations per second (Hz). 0.15 Hz ≈ 6.7s per full 360° orbit. */
    val speedHz: Float = 0.15f,
    /** Spatial depth / wet blend (0f = dry, 1f = full 8D orbit). */
    val intensity: Float = 0.80f,
    /** Room ambience / space wet mix (0f = dry, 1f = spacious). Product default 0.20. */
    val roomMix: Float = 0.35f,
    /** Trajectory shape for the automated orbits (ignored in [SpatialTrajectoryMode.MANUAL]). */
    val trajectoryMode: SpatialTrajectoryMode = SpatialTrajectoryMode.CIRCLE,
    /** Base elevation in degrees (-45..90); figure-8 adds its own weave around it. */
    val elevationDeg: Float = 0f,
    /** Source distance in meters (0.5..10); 1.5 m is the unity-gain reference. */
    val distanceM: Float = SpatialTrajectory.REFERENCE_DISTANCE_M,
    /** Mid orbit factor 0..1 (0 = vocals locked front, 1 = legacy full orbit). */
    val vocalLock: Float = 0.30f,
    /** True: mono-sum sub-bass below [bassCutoffHz] and bypass rotation for lows. */
    val bassAnchorEnabled: Boolean = true,
    /** Linkwitz-Riley anchor crossover in Hz (60..200 in UI, default 120). */
    val bassCutoffHz: Float = 120f,
    val roomPreset: SpatialRoomPreset = SpatialRoomPreset.STUDIO,
    /** Extra opposite-ear bleed 0..1 (binaural crossfeed inside the 8D render). */
    val crossfeed: Float = 0f,
    val bpm: Float = 120f,
    val bpmSyncEnabled: Boolean = false,
    val beatsPerOrbit: Float = 4f,
    /** Pendulum half-arc in degrees (10..180). */
    val arcDeg: Float = 90f,
    /** Manual-mode azimuth in degrees (-180..180, 0 = front). */
    val manualAzimuthDeg: Float = 0f,
    /** True: render through the HRIR FIR backend when a grid is loaded (native only). */
    val hrtfBackendEnabled: Boolean = false,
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

    /** Current source elevation in degrees (-45..90), published with the azimuth. */
    @Volatile
    var currentElevationDeg: Float = 0f
        internal set

    /** Current source distance in meters, published with the azimuth. */
    @Volatile
    var currentDistanceM: Float = SpatialTrajectory.REFERENCE_DISTANCE_M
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
 * This is the fallback renderer used only when the native engine is
 * unavailable (see NativeProcessingAudioSink); it mirrors the native
 * `Spatial8DNode` math: LR4 bass anchor (mono-summed lows bypass rotation),
 * Mid/Side vocal lock, spherical trajectories, elevation/distance shading,
 * early reflections + preset-tuned Schroeder hall, and the legacy soft-clip
 * ceiling. The HRIR FIR backend is native-only; the fallback stays
 * analytical, which keeps one spatializer authoritative per route.
 */
class Spatial8dProcessor(
    private val stage: Spatial8dStage,
) {
    private class Biquad {
        var b0 = 1.0
        var b1 = 0.0
        var b2 = 0.0
        var a1 = 0.0
        var a2 = 0.0
        var z1 = 0.0
        var z2 = 0.0

        fun tick(x: Double): Double {
            val y = b0 * x + z1
            z1 = b1 * x - a1 * y + z2
            z2 = b2 * x - a2 * y
            return y
        }

        fun clear() {
            z1 = 0.0
            z2 = 0.0
        }
    }

    private data class Coeffs(
        val delayL: Double,
        val delayR: Double,
        val gainL: Double,
        val gainR: Double,
        val alphaFarL: Double,
        val alphaFarR: Double,
        val cross: Double,
    )

    private var configuredRate: Int = 0
    private var builtCutoffHz: Float = -1f
    private var phaseRad: Double = 0.0
    private var currentWet: Float = 0f
    private var smoothAzimuthRad: Double = 0.0
    private var smoothElevationRad: Double = 0.0

    // Circular delay lines for fractional Woodworth ITD (512 samples supports up to 384 kHz).
    private val delaySize = 512
    private val delayMask = delaySize - 1
    private val delayMid = FloatArray(delaySize)
    private val delaySide = FloatArray(delaySize)
    private var delayWriteIdx = 0

    // LR4 crossover: [channel][stage] per band. True LR4 = Butterworth-2
    // cascaded with itself (Q = 0.7071 twice), matching the native node.
    private val lpBand: Array<Array<Biquad>> = Array(2) { Array(2) { Biquad() } }
    private val hpBand: Array<Array<Biquad>> = Array(2) { Array(2) { Biquad() } }

    // One-pole head-shadow states per component, plus air-absorption states.
    private var lpMidL = 0.0
    private var lpMidR = 0.0
    private var lpSideL = 0.0
    private var lpSideR = 0.0
    private var lpDistL = 0.0
    private var lpDistR = 0.0

    // Early-reflection mono buffer (8 taps, preset-scaled delays).
    private val earlySize = 4096
    private val earlyBuf = FloatArray(earlySize)
    private var earlyWriteIdx = 0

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

    /** Publishes the full spherical position rendered by the native node. */
    fun publishTelemetry(azimuthDeg: Float, elevationDeg: Float, distanceM: Float) {
        stage.currentAzimuthDeg = azimuthDeg
        stage.currentElevationDeg = elevationDeg
        stage.currentDistanceM = distanceM
    }

    fun reset() {
        delayMid.fill(0f)
        delaySide.fill(0f)
        delayWriteIdx = 0
        for (band in lpBand) for (bq in band) bq.clear()
        for (band in hpBand) for (bq in band) bq.clear()
        lpMidL = 0.0; lpMidR = 0.0; lpSideL = 0.0; lpSideR = 0.0; lpDistL = 0.0; lpDistR = 0.0
        earlyBuf.fill(0f)
        earlyWriteIdx = 0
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

        ensureSampleRate(sampleRate, cfg)
        val originalOrder = buffer.order()
        buffer.order(ByteOrder.LITTLE_ENDIAN)
        try {
            val startPos = buffer.position()
            val endPos = buffer.limit()
            val frameCount = (endPos - startPos) / (Float.SIZE_BYTES * 2)
            if (frameCount <= 0) return

            val effSpeed = SpatialTrajectory.effectiveSpeedHz(
                cfg.speedHz, cfg.bpmSyncEnabled, cfg.bpm, cfg.beatsPerOrbit,
            ).toDouble()
            val phaseStep = 2.0 * PI * effSpeed / sampleRate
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

                val (outL, outR) = processStereoFrame(inL, inR, sampleRate, cfg, currentWet)
                buffer.putFloat(pos, outL)
                buffer.putFloat(pos + 4, outR)
                pos += 8
            }

            if (publishAzimuth) publishStagePosition(cfg)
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
        ensureSampleRate(sampleRate, cfg)
        val effSpeed = SpatialTrajectory.effectiveSpeedHz(
            cfg.speedHz, cfg.bpmSyncEnabled, cfg.bpm, cfg.beatsPerOrbit,
        ).toDouble()
        val phaseStep = 2.0 * PI * effSpeed / sampleRate
        val rampStep = 1f / (0.020f * sampleRate).coerceAtLeast(1f)
        val frames = samples.size / 2
        for (f in 0 until frames) {
            if (currentWet < targetWet) {
                currentWet = (currentWet + rampStep).coerceAtMost(targetWet)
            } else if (currentWet > targetWet) {
                currentWet = (currentWet - rampStep).coerceAtLeast(targetWet)
            }
            phaseRad = BinauralMath.normalizeAzimuth(phaseRad + phaseStep)
            val (outL, outR) = processStereoFrame(samples[f * 2], samples[f * 2 + 1], sampleRate, cfg, currentWet)
            samples[f * 2] = outL
            samples[f * 2 + 1] = outR
        }
        if (publishAzimuth) publishStagePosition(cfg)
    }

    private fun publishStagePosition(cfg: Spatial8dConfig) {
        val pos = currentPosition(cfg)
        stage.currentAzimuthDeg = pos.azimuthDeg
        stage.currentElevationDeg = pos.elevationDeg
        stage.currentDistanceM = cfg.distanceM
    }

    private fun currentPosition(cfg: Spatial8dConfig): SpatialTrajectory.Position =
        SpatialTrajectory.positionAt(
            mode = cfg.trajectoryMode,
            phaseRad = phaseRad,
            baseElevationDeg = cfg.elevationDeg,
            arcDeg = cfg.arcDeg,
            manualAzimuthDeg = cfg.manualAzimuthDeg,
        )

    private fun processStereoFrame(
        inL: Float,
        inR: Float,
        sampleRate: Int,
        cfg: Spatial8dConfig,
        wet: Float,
    ): Pair<Float, Float> {
        // LR4 split: lows recombine diotically (mono when anchored) and
        // bypass every spatial transform below.
        val lpL = lpBand[0][0].tick(lpBand[0][1].tick(inL.toDouble())).toFloat()
        val lpR = lpBand[1][0].tick(lpBand[1][1].tick(inR.toDouble())).toFloat()
        val hfL = hpBand[0][0].tick(hpBand[0][1].tick(inL.toDouble())).toFloat()
        val hfR = hpBand[1][0].tick(hpBand[1][1].tick(inR.toDouble())).toFloat()
        val lpMono = (lpL + lpR) * 0.5f
        val hfMid = (hfL + hfR) * 0.5f
        val hfSide = (hfL - hfR) * 0.5f

        delayMid[delayWriteIdx] = hfMid
        delaySide[delayWriteIdx] = hfSide
        earlyBuf[earlyWriteIdx] = hfMid * 0.7f + lpMono * 0.3f

        val pos = currentPosition(cfg)
        val azRad: Double
        val elRad: Double
        if (cfg.trajectoryMode == SpatialTrajectoryMode.MANUAL) {
            // 50 ms smoothing toward the manual target, as in native.
            val alpha = 1.0 - exp(-1.0 / maxOf(1.0, 0.050 * sampleRate))
            val targetAz = Math.toRadians(pos.azimuthDeg.toDouble())
            val targetEl = Math.toRadians(pos.elevationDeg.toDouble())
            val diff = BinauralMath.normalizeAzimuth(targetAz - smoothAzimuthRad)
            smoothAzimuthRad = BinauralMath.normalizeAzimuth(smoothAzimuthRad + diff * alpha)
            smoothElevationRad += (targetEl - smoothElevationRad) * alpha
            azRad = smoothAzimuthRad
            elRad = smoothElevationRad
        } else {
            azRad = Math.toRadians(pos.azimuthDeg.toDouble())
            elRad = Math.toRadians(pos.elevationDeg.toDouble())
            smoothAzimuthRad = azRad
            smoothElevationRad = elRad
        }
        val vocalLock = cfg.vocalLock.coerceIn(0f, 1f).toDouble()
        val sideCoeffs = coeffsFor(azRad, elRad, sampleRate)
        val midCoeffs = coeffsFor(azRad * vocalLock, elRad, sampleRate)

        fun renderComponent(
            mid: Boolean,
            coeffs: Coeffs,
        ): Pair<Float, Float> {
            val buf = if (mid) delayMid else delaySide
            val rawL = readInterpolated(buf, coeffs.delayL)
            val rawR = readInterpolated(buf, coeffs.delayR)
            val earL = rawL * coeffs.gainL
            val earR = rawR * coeffs.gainR
            return if (mid) {
                lpMidL += coeffs.alphaFarL * (earL - lpMidL)
                lpMidR += coeffs.alphaFarR * (earR - lpMidR)
                lpMidL.toFloat() to lpMidR.toFloat()
            } else {
                lpSideL += coeffs.alphaFarL * (earL - lpSideL)
                lpSideR += coeffs.alphaFarR * (earR - lpSideR)
                lpSideL.toFloat() to lpSideR.toFloat()
            }
        }

        val (midL, midR) = renderComponent(mid = true, coeffs = midCoeffs)
        val (sideL, sideR) = renderComponent(mid = false, coeffs = sideCoeffs)
        val preL = midL + sideL
        val preR = midR + sideR

        // Air absorption + distance law (shared with native via solver).
        val distAlpha = 1.0 - exp(-2.0 * PI * SpatialTrajectory.airCutoffHz(cfg.distanceM) / sampleRate)
        lpDistL += distAlpha * (preL - lpDistL)
        lpDistR += distAlpha * (preR - lpDistR)
        val distGain = SpatialTrajectory.distanceGain(cfg.distanceM)
        val spatialL = (lpDistL * distGain).toFloat()
        val spatialR = (lpDistR * distGain).toFloat()

        val crossfeed = cfg.crossfeed.coerceIn(0f, 1f).toDouble()
        val cross = (sideCoeffs.cross + crossfeed * 0.22).coerceIn(0.0, 0.55)
        val earL = (spatialL * (1.0 - cross) + spatialR * cross).toFloat()
        val earR = (spatialR * (1.0 - cross) + spatialL * cross).toFloat()

        // Early reflections (preset-scaled), then preset-tuned hall tail.
        val (earlyL, earlyR) = earlyReflections(cfg, sampleRate)
        val (revL, revR) = processReverb((earL + earR) * 0.25f * 0.44f + lpMono * 0.11f, cfg)
        val roomGain = cfg.roomMix.coerceIn(0f, 1f) * 0.48f * presetWetScale(cfg.roomPreset) / 0.30f
        val wetL = earL + (revL + earlyL) * roomGain
        val wetR = earR + (revR + earlyR) * roomGain

        val dryMix = 1f - wet
        val anchorL = if (cfg.bassAnchorEnabled) lpMono else lpL
        val anchorR = if (cfg.bassAnchorEnabled) lpMono else lpR
        val mixedL = anchorL + hfL * dryMix + wetL * wet
        val mixedR = anchorR + hfR * dryMix + wetR * wet

        delayWriteIdx = (delayWriteIdx + 1) and delayMask
        earlyWriteIdx = (earlyWriteIdx + 1) and (earlySize - 1)
        return softClip(mixedL) to softClip(mixedR)
    }

    private fun coeffsFor(azimuthRad: Double, elevationRad: Double, sampleRate: Int): Coeffs {
        val a = BinauralMath.normalizeAzimuth(azimuthRad)
        val el = elevationRad.coerceIn(Math.toRadians(-45.0), Math.toRadians(90.0))
        val cosEl = cos(el).coerceAtLeast(0.0)
        val sideBase = abs(sin(a))
        val side = sideBase * cosEl
        val itd = BinauralMath.itdSeconds(a) * sampleRate * cosEl
        val delayL = if (itd > 0) itd else 0.0
        val delayR = if (itd < 0) -itd else 0.0
        val farGain = 1.0 - 0.62 * side.pow(1.5)
        var gL = if (a >= 0) farGain else 1.0
        var gR = if (a >= 0) 1.0 else farGain
        val power = kotlin.math.sqrt(maxOf(1e-12, gL * gL + gR * gR))
        val norm = kotlin.math.sqrt(2.0) / power
        gL *= norm
        gR *= norm
        val pinnaDarken = 1.0 - 0.30 * maxOf(0.0, sin(el))
        val cutoffHz = maxOf(800.0, (5200.0 - 3800.0 * sideBase) * pinnaDarken)
        val alphaFar = 1.0 - exp(-2.0 * PI * cutoffHz / sampleRate)
        return Coeffs(
            delayL = delayL,
            delayR = delayR,
            gainL = gL,
            gainR = gR,
            alphaFarL = if (delayL > 0) alphaFar else 1.0,
            alphaFarR = if (delayR > 0) alphaFar else 1.0,
            cross = 0.18 * (1.0 - side),
        )
    }

    private fun presetWetScale(preset: SpatialRoomPreset): Float = when (preset) {
        SpatialRoomPreset.STUDIO -> 0.30f
        SpatialRoomPreset.HALL -> 0.48f
        SpatialRoomPreset.OPEN_AIR -> 0.14f
    }

    private fun earlyReflections(cfg: Spatial8dConfig, sampleRate: Int): Pair<Float, Float> {
        val earlyMs = doubleArrayOf(2.5, 5.0, 9.0, 14.0, 21.0, 30.0, 42.0, 57.0)
        val earlyGain = floatArrayOf(0.30f, 0.22f, 0.16f, 0.11f, 0.07f, 0.045f, 0.03f, 0.018f)
        val scale = when (cfg.roomPreset) {
            SpatialRoomPreset.STUDIO -> 1.0
            SpatialRoomPreset.HALL -> 1.6
            SpatialRoomPreset.OPEN_AIR -> 0.4
        }
        var sumL = 0f
        var sumR = 0f
        for (i in earlyMs.indices) {
            val tap = (earlyMs[i] * scale * sampleRate / 1000.0).roundToInt()
                .coerceIn(1, earlySize - 1)
            val value = earlyBuf[(earlyWriteIdx - tap) and (earlySize - 1)]
            val g = earlyGain[i] * scale.toFloat()
            if (i % 2 == 0) {
                sumL += value * g * 0.85f
                sumR += value * g * 0.15f
            } else {
                sumL += value * g * 0.15f
                sumR += value * g * 0.85f
            }
        }
        return sumL to sumR
    }

    private fun readInterpolated(buf: FloatArray, delaySamples: Double): Float {
        val clamped = delaySamples.coerceIn(0.0, (delaySize - 2).toDouble())
        val intPart = clamped.toInt()
        val frac = (clamped - intPart).toFloat()
        val idx0 = (delayWriteIdx - intPart) and delayMask
        val idx1 = (idx0 - 1) and delayMask
        return buf[idx0] * (1f - frac) + buf[idx1] * frac
    }

    private fun processReverb(input: Float, cfg: Spatial8dConfig): Pair<Float, Float> {
        var sumL = 0f
        var sumR = 0f
        val (feedback, damp) = when (cfg.roomPreset) {
            SpatialRoomPreset.STUDIO -> 0.62f to 0.45f
            SpatialRoomPreset.HALL -> 0.84f to 0.28f
            SpatialRoomPreset.OPEN_AIR -> 0.45f to 0.60f
        }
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

    private fun ensureSampleRate(sampleRate: Int, cfg: Spatial8dConfig) {
        val cutoff = cfg.bassCutoffHz.coerceIn(60f, 200f)
        val rateChanged = configuredRate != sampleRate
        val cutoffChanged = abs(cutoff - builtCutoffHz) > 0.5f
        if (rateChanged) {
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
        if (rateChanged || cutoffChanged) {
            rebuildCrossover(sampleRate, cutoff)
            builtCutoffHz = cutoff
        }
    }

    private fun rebuildCrossover(sampleRate: Int, cutoffHz: Float) {
        // Butterworth-2 twice (Q = 1/sqrt(2) each) = Linkwitz-Riley 4.
        // Coefficients only: DF-II state survives a cutoff drag.
        for (ch in 0..1) {
            for (stage in 0..1) {
                setLowPass(lpBand[ch][stage], sampleRate, cutoffHz.toDouble())
                setHighPass(hpBand[ch][stage], sampleRate, cutoffHz.toDouble())
            }
        }
    }

    private fun setLowPass(bq: Biquad, sampleRate: Int, freqHz: Double) {
        val w = 2.0 * PI * minOf(freqHz, sampleRate * 0.45) / sampleRate
        val cosW = cos(w)
        val alpha = sin(w) / (2.0 * 0.7071067811865476)
        val a0 = 1.0 + alpha
        bq.b0 = ((1.0 - cosW) * 0.5) / a0
        bq.b1 = (1.0 - cosW) / a0
        bq.b2 = ((1.0 - cosW) * 0.5) / a0
        bq.a1 = (-2.0 * cosW) / a0
        bq.a2 = (1.0 - alpha) / a0
    }

    private fun setHighPass(bq: Biquad, sampleRate: Int, freqHz: Double) {
        val w = 2.0 * PI * minOf(freqHz, sampleRate * 0.45) / sampleRate
        val cosW = cos(w)
        val alpha = sin(w) / (2.0 * 0.7071067811865476)
        val a0 = 1.0 + alpha
        bq.b0 = ((1.0 + cosW) * 0.5) / a0
        bq.b1 = (-(1.0 + cosW)) / a0
        bq.b2 = ((1.0 + cosW) * 0.5) / a0
        bq.a1 = (-2.0 * cosW) / a0
        bq.a2 = (1.0 - alpha) / a0
    }

    private fun softClip(x: Float): Float =
        if (x in -0.95f..0.95f) x else tanh(x.toDouble()).toFloat()
}
