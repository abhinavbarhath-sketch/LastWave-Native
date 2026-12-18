package com.lastwave.app.dsp

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Off-thread Match EQ spectral analyzer: compares reference vs target PCM spectra
 * across 15 ISO 2/3-octave bands and produces a safe ±12 dB correction curve.
 */
object MatchEqAnalyzer {
    private val BAND_FREQS_HZ = floatArrayOf(
        25f, 40f, 63f, 100f, 160f,
        250f, 400f, 630f, 1000f, 1600f,
        2500f, 4000f, 6300f, 10000f, 16000f,
    )

    fun computeCorrectionDb(
        referenceMono: FloatArray,
        targetMono: FloatArray,
        sampleRate: Int,
    ): FloatArray {
        val refSpec = bandEnergiesDb(referenceMono, sampleRate)
        val tgtSpec = bandEnergiesDb(targetMono, sampleRate)
        return FloatArray(BAND_FREQS_HZ.size) { i ->
            (refSpec[i] - tgtSpec[i]).coerceIn(-12f, 12f)
        }
    }

    private fun bandEnergiesDb(samples: FloatArray, sampleRate: Int): FloatArray {
        val out = FloatArray(BAND_FREQS_HZ.size)
        if (samples.isEmpty() || sampleRate <= 0) return out
        val n = samples.size.coerceAtMost(16384)
        for (b in BAND_FREQS_HZ.indices) {
            val freq = BAND_FREQS_HZ[b].toDouble()
            if (freq >= sampleRate * 0.45) {
                out[b] = -60f
                continue
            }
            // Goertzel power estimate at band center
            val omega = 2.0 * PI * freq / sampleRate
            val coeff = 2.0 * cos(omega)
            var s1 = 0.0
            var s2 = 0.0
            for (i in 0 until n) {
                val win = 0.5 * (1.0 - cos(2.0 * PI * i / n))
                val s0 = samples[i] * win + coeff * s1 - s2
                s2 = s1
                s1 = s0
            }
            val power = (s1 * s1 + s2 * s2 - coeff * s1 * s2).coerceAtLeast(1e-12)
            out[b] = (10.0 * log10(power / (n * n))).toFloat()
        }
        return out
    }
}
