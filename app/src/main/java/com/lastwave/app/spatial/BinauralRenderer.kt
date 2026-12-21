package com.lastwave.app.spatial

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToLong
import kotlin.math.sin

/** One instrument fixed on the circle. Azimuth 0 = front, +90 = right, ±180 = back. */
data class CircleInstrument(
    val name: String,
    val azimuthDeg: Double,
    val freqHz: Double,
    /** (partialMultiple, amplitude) pairs, relative to [freqHz]. */
    val partials: List<Pair<Double, Double>>,
    val decaySec: Double,
)

data class CircleUiState(
    val playing: Boolean = false,
    val malletAzimuthDeg: Double = 0.0,
    val activeInstrument: Int = -1,
    val hitSerial: Long = 0,
    val lastHitAtMs: Long = 0,
    val malletHitAtMs: Long = 0,
    val malletEnabled: Boolean = true,
)

/**
 * Simple head model for binaural placement: Woodworth ITD (head diffraction
 * path), frequency-weighted ILD gain on the far ear, and a one-pole low-pass
 * on the far ear. No pinna spectral cues / elevation — horizontal plane only,
 * which is enough to follow a sound around the head.
 */
object BinauralMath {
    private const val HEAD_RADIUS_M = 0.0875
    private const val SPEED_OF_SOUND = 343.0

    /** Normalize to [-PI, PI]. */
    fun normalizeAzimuth(rad: Double): Double {
        var a = rad % (2 * PI)
        if (a > PI) a -= 2 * PI
        if (a < -PI) a += 2 * PI
        return a
    }

    /** Interaural time difference in seconds, signed: + means right ear first. */
    fun itdSeconds(azimuthRad: Double): Double {
        val a = abs(normalizeAzimuth(azimuthRad))
        val folded = if (a <= PI / 2) a else PI - a
        val magnitude = (HEAD_RADIUS_M / SPEED_OF_SOUND) * (folded + sin(folded))
        return if (normalizeAzimuth(azimuthRad) < 0) -magnitude else magnitude
    }

    /** (leftGain, rightGain). The ipsilateral ear stays at 1.0. */
    fun ildGains(azimuthRad: Double): Pair<Double, Double> {
        val side = abs(sin(normalizeAzimuth(azimuthRad)))
        val farGain = 1.0 - 0.62 * side
        return if (normalizeAzimuth(azimuthRad) >= 0) {
            // Sound from the right: right ear near, left ear far.
            farGain to 1.0
        } else {
            1.0 to farGain
        }
    }

    /** Far-ear low-pass cutoff (Hz) for one-pole coefficient at [sampleRate]. */
    fun farEarCutoffHz(azimuthRad: Double): Double {
        val side = abs(sin(normalizeAzimuth(azimuthRad)))
        return 5200.0 - 3800.0 * side
    }

    fun lowpassAlpha(cutoffHz: Double, sampleRate: Int): Double =
        1.0 - exp(-2.0 * PI * cutoffHz / sampleRate)

    /** Per-ear delays in samples (left, right). The near ear is never delayed. */
    fun earDelaysSamples(azimuthRad: Double, sampleRate: Int): Pair<Double, Double> {
        val itd = itdSeconds(azimuthRad) * sampleRate
        return if (itd >= 0) itd to 0.0 else 0.0 to -itd
    }
}

private val MALLET_PARTIALS = listOf(1.0 to 1.0, 3.91 to 0.28, 8.36 to 0.08)

val CIRCLE_INSTRUMENTS: List<CircleInstrument> = listOf(
    CircleInstrument("Kalimba", 0.0, 523.25, listOf(1.0 to 1.0, 2.0 to 0.30, 2.99 to 0.10), 0.22),
    CircleInstrument("Marimba", 51.4, 587.33, listOf(1.0 to 1.0, 2.02 to 0.38, 3.9 to 0.12), 0.30),
    CircleInstrument("Bell", 102.9, 659.25, listOf(1.0 to 1.0, 2.74 to 0.42, 5.43 to 0.16), 0.45),
    CircleInstrument("Chime", 154.3, 783.99, listOf(1.0 to 1.0, 2.99 to 0.35, 6.79 to 0.10), 0.40),
    CircleInstrument("Drum", -154.3, 392.00, listOf(1.0 to 1.0, 2.01 to 0.45), 0.28),
    CircleInstrument("Pluck", -102.9, 440.00, listOf(1.0 to 1.0, 2.0 to 0.25, 3.02 to 0.08), 0.20),
    CircleInstrument("Shaker", -51.4, 880.00, listOf(1.0 to 1.0, 4.07 to 0.30), 0.12),
)

/** 16-step patterns per instrument (see [CIRCLE_INSTRUMENTS] order). */
private val INSTRUMENT_STEPS: List<Set<Int>> = listOf(
    setOf(0, 8),
    setOf(4, 12),
    setOf(2, 10),
    setOf(14),
    setOf(0, 4, 8, 12),
    setOf(7, 15),
    setOf(15),
)

/**
 * Generates the demo live: synthesized instrument/mallet hits spatialized with
 * [BinauralMath] and streamed to an [AudioTrack]. The demo plays only while
 * its screen is open; the engine owns no playback-service state.
 */
class BinauralCircleEngine {

    private val _state = MutableStateFlow(CircleUiState())
    val state: StateFlow<CircleUiState> = _state

    @Volatile private var playing = false
    private var thread: Thread? = null
    private var track: AudioTrack? = null

    fun setPlaying(value: Boolean) {
        if (value == playing) return
        if (value) start() else stop()
    }

    fun setMalletEnabled(enabled: Boolean) {
        _state.value = _state.value.copy(malletEnabled = enabled)
    }

    fun release() = stop()

    private class Voice(
        val startFrame: Long,
        val freqHz: Double,
        val partials: List<Pair<Double, Double>>,
        val decaySec: Double,
        val azimuthRad: Double,
        var lpLeft: Double = 0.0,
        var lpRight: Double = 0.0,
    )

    private fun start() {
        val sampleRate = listOf(48000, 44100).firstOrNull { AudioTrack.getMinBufferSize(it, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT) > 0 } ?: return
        val minBuffer = AudioTrack.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT)
        val audioTrack = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .build()
            )
            .setBufferSizeInBytes(minBuffer * 2)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        if (audioTrack.state != AudioTrack.STATE_INITIALIZED) {
            audioTrack.release()
            return
        }
        track = audioTrack
        playing = true
        _state.value = _state.value.copy(playing = true)
        audioTrack.play()
        thread = Thread({ renderLoop(audioTrack, sampleRate) }, "binaural-circle").apply { start() }
    }

    private fun stop() {
        if (!playing && thread == null) return
        playing = false
        thread?.interrupt()
        thread = null
        track?.let {
            runCatching { it.stop() }
            it.release()
        }
        track = null
        _state.value = _state.value.copy(playing = false, activeInstrument = -1)
    }

    private fun renderLoop(audioTrack: AudioTrack, sampleRate: Int) {
        val stepSec = 60.0 / 100.0 / 4.0 // 100 BPM, 16th notes
        val blockFrames = 1024
        val buffer = ShortArray(blockFrames * 2)
        val voices = mutableListOf<Voice>()

        var frame = 0L
        var nextStep = 0
        var nextStepFrame = 0L
        var malletStep = 0
        var malletAzimuth = 0.0
        var hitSerial = 0L

        fun scheduleHits(upToFrame: Long) {
            while (nextStepFrame < upToFrame) {
                val stepInLoop = nextStep % 16
                INSTRUMENT_STEPS.forEachIndexed { index, steps ->
                    if (stepInLoop in steps) {
                        val inst = CIRCLE_INSTRUMENTS[index]
                        voices += Voice(
                            startFrame = nextStepFrame,
                            freqHz = inst.freqHz,
                            partials = inst.partials,
                            decaySec = inst.decaySec,
                            azimuthRad = Math.toRadians(inst.azimuthDeg),
                        )
                        hitSerial++
                        _state.value = _state.value.copy(
                            activeInstrument = index,
                            hitSerial = hitSerial,
                            lastHitAtMs = android.os.SystemClock.elapsedRealtime(),
                        )
                    }
                }
                if (_state.value.malletEnabled && nextStep % 2 == 0) {
                    malletAzimuth = BinauralMath.normalizeAzimuth(Math.toRadians(malletStep * 30.0))
                    voices += Voice(
                        startFrame = nextStepFrame,
                        freqHz = 740.0,
                        partials = MALLET_PARTIALS,
                        decaySec = 0.09,
                        azimuthRad = malletAzimuth,
                    )
                    malletStep++
                    _state.value = _state.value.copy(
                        malletAzimuthDeg = Math.toDegrees(malletAzimuth),
                        malletHitAtMs = android.os.SystemClock.elapsedRealtime(),
                    )
                }
                nextStep++
                nextStepFrame += (stepSec * sampleRate).roundToLong()
            }
        }

        while (playing) {
            scheduleHits(frame + blockFrames)
            val blockStartSec = frame.toDouble() / sampleRate
            for (i in 0 until blockFrames) {
                val t = blockStartSec + i.toDouble() / sampleRate
                var left = 0.0
                var right = 0.0
                val it = voices.iterator()
                while (it.hasNext()) {
                    val v = it.next()
                    val local = t - v.startFrame.toDouble() / sampleRate
                    if (local > v.decaySec * 6) {
                        it.remove()
                        continue
                    }
                    val (delayL, delayR) = BinauralMath.earDelaysSamples(v.azimuthRad, sampleRate)
                    val (gainL, gainR) = BinauralMath.ildGains(v.azimuthRad)
                    val alphaFar = BinauralMath.lowpassAlpha(BinauralMath.farEarCutoffHz(v.azimuthRad), sampleRate)
                    val alphaNear = 1.0
                    val alphaL = if (delayL > 0) alphaFar else alphaNear
                    val alphaR = if (delayR > 0) alphaFar else alphaNear
                    val tl = local - delayL / sampleRate
                    val tr = local - delayR / sampleRate
                    var rawL = 0.0
                    var rawR = 0.0
                    if (tl > 0) {
                        val env = exp(-tl / v.decaySec)
                        for ((mult, amp) in v.partials) {
                            rawL += amp * sin(2 * PI * v.freqHz * mult * tl) * env
                        }
                    }
                    if (tr > 0) {
                        val env = exp(-tr / v.decaySec)
                        for ((mult, amp) in v.partials) {
                            rawR += amp * sin(2 * PI * v.freqHz * mult * tr) * env
                        }
                    }
                    v.lpLeft += alphaL * (rawL * gainL - v.lpLeft)
                    v.lpRight += alphaR * (rawR * gainR - v.lpRight)
                    left += v.lpLeft
                    right += v.lpRight
                }
                val master = 0.55
                buffer[i * 2] = (left * master * Short.MAX_VALUE).coerceIn(-32767.0, 32767.0).toInt().toShort()
                buffer[i * 2 + 1] = (right * master * Short.MAX_VALUE).coerceIn(-32767.0, 32767.0).toInt().toShort()
            }
            val written = audioTrack.write(buffer, 0, buffer.size)
            if (written < 0) break
            frame += blockFrames
            if (Thread.interrupted()) break
        }
    }
}
