package com.lastwave.app.data.quality

import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow

/**
 * Oversampled true-peak maths (feature 5). Sample peaks under-read the real
 * peak between samples by up to ~3 dB; a 4x Catmull-Rom estimate (the same
 * interpolation the native DSP limiter uses) closes most of that gap so the
 * loudness gain can be guarded against the peak the DAC will actually see.
 */
object TruePeak {

    /** Loudness normalization must never push true peaks past this ceiling. */
    const val CEILING_DBTP = -1f

    /** 4x oversampled peak estimate of a mono block, linear amplitude. */
    fun estimateTruePeakLinear(samples: FloatArray): Float {
        if (samples.isEmpty()) return 0f
        var peak = 0.0
        for (s in samples) peak = max(peak, abs(s.toDouble()))
        for (i in samples.indices) {
            val p0 = samples[(i - 1).coerceAtLeast(0)].toDouble()
            val p1 = samples[i].toDouble()
            val p2 = samples[(i + 1).coerceAtMost(samples.lastIndex)].toDouble()
            val p3 = samples[(i + 2).coerceAtMost(samples.lastIndex)].toDouble()
            for (step in 1..3) {
                val t = step * 0.25
                val t2 = t * t
                val t3 = t2 * t
                // Catmull-Rom spline through p1..p2 with neighbours p0, p3.
                val v = 0.5 * (2.0 * p1 + (-p0 + p2) * t + (2.0 * p0 - 5.0 * p1 + 4.0 * p2 - p3) * t2 +
                    (-p0 + 3.0 * p1 - 3.0 * p2 + p3) * t3)
                peak = max(peak, abs(v))
            }
        }
        return peak.toFloat()
    }

    fun dbTp(linear: Float): Float =
        if (linear <= 0f || !linear.isFinite()) Float.NEGATIVE_INFINITY
        else (20.0 * log10(linear.toDouble())).toFloat()

    fun linearFromDb(db: Float): Float = 10f.pow(db / 20f)

    /** Gain reduction (<= 0 dB) needed to bring [truePeakLinear] to the ceiling. */
    fun gainReductionDb(truePeakLinear: Float, ceilingDbTp: Float = CEILING_DBTP): Float {
        val peakDb = dbTp(truePeakLinear)
        if (!peakDb.isFinite()) return 0f
        return minOf(0f, ceilingDbTp - peakDb)
    }

    /** Highest gain that keeps the true peak at or below the ceiling. */
    fun safeGainDb(requestedGainDb: Float, truePeakLinear: Float, ceilingDbTp: Float = CEILING_DBTP): Float {
        if (!requestedGainDb.isFinite()) return 0f
        val peakDb = dbTp(truePeakLinear)
        if (!peakDb.isFinite()) return requestedGainDb
        return minOf(requestedGainDb, ceilingDbTp - peakDb)
    }

    /** Headroom left after [appliedGainDb], in dBTP. Negative means clipping. */
    fun headroomDb(truePeakLinear: Float, appliedGainDb: Float, ceilingDbTp: Float = CEILING_DBTP): Float {
        val peakDb = dbTp(truePeakLinear)
        if (!peakDb.isFinite()) return ceilingDbTp
        return ceilingDbTp - (peakDb + appliedGainDb)
    }

    /**
     * Scales a whole block down by the exact amount its true peak needs.
     * Block-wise gain avoids the pumping a fast limiter causes on loudness
     * rides; the native DSP limiter still handles inter-sample overs inside
     * its own chain.
     */
    fun limitBlock(samples: FloatArray, ceilingDbTp: Float = CEILING_DBTP): FloatArray {
        val reduction = gainReductionDb(estimateTruePeakLinear(samples), ceilingDbTp)
        if (reduction >= 0f) return samples.copyOf()
        val gain = linearFromDb(reduction)
        return FloatArray(samples.size) { samples[it] * gain }
    }
}
