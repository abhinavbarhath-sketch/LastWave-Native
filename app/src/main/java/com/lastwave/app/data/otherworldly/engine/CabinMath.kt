package com.lastwave.app.data.otherworldly.engine

import kotlin.math.max
import kotlin.math.pow

/**
 * Cabin Concert (1.3): live road/wind noise spectrum in, inverse EQ out.
 * Gains are the mirror of measured noise energy per band, capped and heavily
 * smoothed — the car gets louder at speed, the curve follows slowly instead
 * of pumping with every passing truck.
 */
class CabinCompensator(
    private val maxGainDb: Double = 6.0,
    private val attack: Double = 0.08,
    private val release: Double = 0.02,
) {
    private var smoothed: Map<Double, Double> = emptyMap()

    /** [noiseDbByFreqHz] measured band levels; returns smoothed inverse gains. */
    fun update(noiseDbByFreqHz: Map<Double, Double>): List<EqBand> {
        if (noiseDbByFreqHz.isEmpty()) return emptyList()
        val median = median(noiseDbByFreqHz.values)
        val frames = mutableListOf<EqBand>()
        val next = HashMap<Double, Double>()
        for ((freq, level) in noiseDbByFreqHz) {
            val target = (-(level - median) * 0.55).coerceIn(-maxGainDb, maxGainDb)
            val prev = smoothed[freq] ?: 0.0
            val rate = if (target > prev) attack else release
            val value = prev + (target - prev) * rate
            next[freq] = value
            val gain = value.coerceIn(-maxGainDb, maxGainDb)
            if (kotlin.math.abs(gain) >= 0.3) frames += EqBand(freq, gain, q = 0.8)
        }
        smoothed = next
        return frames
    }

    fun reset() { smoothed = emptyMap() }

    private fun median(values: Collection<Double>): Double {
        val sorted = values.sorted()
        if (sorted.isEmpty()) return 0.0
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 0) (sorted[mid - 1] + sorted[mid]) / 2.0 else sorted[mid]
    }
}

/** Goertzel band levels for a mono frame — the cabin mic's spectrum meter. */
object BandMeter {
    val CABIN_FREQUENCIES = listOf(100.0, 250.0, 500.0, 1000.0, 2000.0, 4000.0, 8000.0)

    /** Band power converted to a dB-like level per requested frequency. */
    fun levelsDb(samples: FloatArray, sampleRate: Int, frequencies: List<Double> = CABIN_FREQUENCIES): Map<Double, Double> {
        val out = LinkedHashMap<Double, Double>()
        val n = samples.size
        if (n < 64) return out
        // Hann window keeps a loud tone from splashing level into neighbours.
        val windowed = FloatArray(n) { i ->
            val w = 0.5f - 0.5f * kotlin.math.cos(2.0 * Math.PI * i / (n - 1)).toFloat()
            samples[i] * w
        }
        for (freq in frequencies) {
            val coeff = 2.0 * kotlin.math.cos(2.0 * Math.PI * freq / sampleRate)
            var s0 = 0.0; var s1 = 0.0; var s2 = 0.0
            for (x in windowed) {
                s0 = x + coeff * s1 - s2
                s2 = s1; s1 = s0
            }
            val power = s1 * s1 + s2 * s2 - coeff * s1 * s2
            val db = 10.0 * kotlin.math.log10(max(power, 1e-12)) - 40.0
            out[freq] = db.coerceIn(-90.0, 0.0)
        }
        return out
    }

    fun rmsDb(samples: FloatArray): Float {
        if (samples.isEmpty()) return -120f
        var sum = 0.0
        for (s in samples) sum += s * s
        val rms = kotlin.math.sqrt(sum / samples.size)
        if (rms <= 1e-7) return -120f
        return (20.0 * kotlin.math.log10(rms)).toFloat().coerceIn(-120f, 0f)
    }

    /** Share of energy in the voice band, for transparency voice presence. */
    fun voiceBandRatio(samples: FloatArray, sampleRate: Int): Float {
        val levels = levelsDb(samples, sampleRate, listOf(250.0, 500.0, 1000.0, 2000.0, 4000.0))
        if (levels.isEmpty()) return 0f
        fun dbToPower(db: Double) = 10.0.pow(db / 10.0)
        val total = levels.values.sumOf { dbToPower(it) }
        val voice = listOf(500.0, 1000.0, 2000.0).sumOf { dbToPower(levels[it] ?: -90.0) }
        return if (total <= 0.0) 0f else (voice / total).toFloat().coerceIn(0f, 1f)
    }
}
