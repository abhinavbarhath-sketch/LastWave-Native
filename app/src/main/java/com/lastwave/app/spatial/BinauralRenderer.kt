package com.lastwave.app.spatial

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin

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
