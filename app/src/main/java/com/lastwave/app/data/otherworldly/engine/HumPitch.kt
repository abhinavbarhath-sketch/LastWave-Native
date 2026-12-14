package com.lastwave.app.data.otherworldly.engine

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.sqrt

/**
 * Hum-to-Reality contour capture (3.3, capture half): autocorrelation pitch
 * tracking on mono frames. Classic DSP, no model needed. Song identification
 * from the contour needs a melody database LastWave does not carry — the
 * catalog says so instead of pretending the hum named a song.
 */
object HumPitch {

    /** Dominant pitch in Hz for one frame, or 0 when unvoiced/too quiet. */
    fun estimate(samples: FloatArray, sampleRate: Int, minHz: Float = 60f, maxHz: Float = 1000f): Float {
        val n = samples.size
        if (n < 256) return 0f
        var energy = 0.0
        for (s in samples) energy += s * s
        val rms = sqrt(energy / n).toFloat()
        if (rms < 0.01f) return 0f
        val minLag = (sampleRate / maxHz).toInt().coerceAtLeast(1)
        val maxLag = (sampleRate / minHz).toInt().coerceAtMost(n - 1)
        if (maxLag <= minLag) return 0f
        var bestLag = -1
        var bestVal = -Double.MAX_VALUE
        var zero = 0.0
        for (lag in 0..maxLag) {
            var sum = 0.0
            for (i in 0 until n - lag) sum += samples[i] * samples[i + lag]
            if (lag == 0) zero = sum
            if (lag in minLag..maxLag && sum > bestVal) { bestVal = sum; bestLag = lag }
        }
        if (bestLag < 0 || zero <= 0.0) return 0f
        // Require a convincing peak: hum through a quiet room reads as noise.
        if (bestVal / zero < 0.35) return 0f
        // Parabolic interpolation for sub-sample period.
        fun corr(lag: Int): Double {
            var sum = 0.0
            for (i in 0 until n - lag) sum += samples[i] * samples[i + lag]
            return sum
        }
        val left = if (bestLag > 0) corr(bestLag - 1) else bestVal
        val right = corr(bestLag + 1)
        val denom = (left - 2 * bestVal + right)
        val shift = if (abs(denom) > 1e-9) 0.5 * (left - right) / denom else 0.0
        return sampleRate / (bestLag + shift.toFloat())
    }

    /** Median-smooth a contour so single-frame octave jumps read as melody. */
    fun smoothContour(frames: List<Float>): List<Float> {
        if (frames.size < 3) return frames
        return frames.indices.map { i ->
            val window = listOfNotNull(
                frames.getOrNull(i - 1)?.takeIf { it > 0f },
                frames[i].takeIf { it > 0f },
                frames.getOrNull(i + 1)?.takeIf { it > 0f },
            ).sorted()
            if (window.isEmpty()) 0f else window[window.size / 2]
        }
    }

    /** Semitone steps between consecutive voiced frames (melody shape). */
    fun semitoneSteps(contour: List<Float>): List<Float> {
        val voiced = contour.filter { it > 0f }
        return voiced.zipWithNext { a, b -> (12.0 * (ln(b / a) / ln(2.0))).toFloat() }
    }
}
