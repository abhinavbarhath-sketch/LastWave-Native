package com.lastwave.app.data.otherworldly.engine

import kotlin.math.abs

/** One compensation band an EQ overlay can apply. */
data class EqBand(val frequencyHz: Double, val gainDb: Double, val q: Double = 1.0)

/**
 * Your-Ears-Only hearing math (1.1): thresholds measured by the audiometric
 * sweep become a compensation curve. Gains lift frequencies the ear hears
 * worse, relative to the ear's best frequency, capped so the curve can never
 * shout over the music or clip the headroom the preamp protects.
 */
object HearingCurve {

    val SWEEP_FREQUENCIES = listOf(250.0, 500.0, 1000.0, 2000.0, 4000.0, 8000.0, 12000.0)

    /** Levels (dB SPL-ish relative) tried loud-to-quiet by the sweep UI. */
    val SWEEP_LEVELS_DB = listOf(55.0, 42.0, 30.0, 18.0, 6.0)

    const val MAX_COMPENSATION_DB = 12.0
    const val COMPENSATION_STRENGTH = 0.7

    /**
     * [thresholdDbByFreq] maps frequency -> quietest heard level, or null when
     * nothing was heard even at the loudest step (treated as the loudest+6).
     */
    fun compensationBands(thresholdDbByFreq: Map<Double, Double?>, enabled: Boolean = true): List<EqBand> {
        if (!enabled || thresholdDbByFreq.isEmpty()) return emptyList()
        // Only measured frequencies get bands: untested != unheard.
        val resolved = SWEEP_FREQUENCIES.mapNotNull { f ->
            thresholdDbByFreq[f]?.let { f to it }
        }
        if (resolved.isEmpty()) return emptyList()
        val best = resolved.minOf { it.second }
        return resolved.mapNotNull { (freq, threshold) ->
            // Higher threshold = heard worse = needs lift. Capped so the curve
            // can never shout over the music.
            val gain = ((threshold - best) * COMPENSATION_STRENGTH).coerceIn(0.0, MAX_COMPENSATION_DB)
            if (abs(gain) < 0.25) null else EqBand(freq, gain, q = 0.9)
        }
    }

    /** Next sweep step after a Heard/Not answer; null when the sweep is done. */
    fun nextLevel(currentIndex: Int, heard: Boolean): Int? = when {
        heard -> null // threshold found at currentIndex
        currentIndex + 1 >= SWEEP_LEVELS_DB.size -> SWEEP_LEVELS_DB.lastIndex // never heard: loudest stays the bound
        else -> currentIndex + 1
    }

    fun thresholdFor(levelsTried: Int, heardAtIndex: Int?): Double? {
        if (heardAtIndex == null) return if (levelsTried >= SWEEP_LEVELS_DB.size) null else SWEEP_LEVELS_DB.first()
        return SWEEP_LEVELS_DB.getOrNull(heardAtIndex)
    }

    /**
     * Seal score from a chirp: response energy around 1-4 kHz relative to the
     * 150-300 Hz reference the mic hears through the earbud body. A well-sealed
     * bud leaks little, so the ratio sits high; a broken seal vents the lows
     * and the ratio collapses. Relative measurement only — labelled as such.
     */
    fun sealScore(lowBandDb: Double, midBandDb: Double): Double {
        val ratioDb = midBandDb - lowBandDb
        return ((ratioDb + 18.0) / 36.0).coerceIn(0.0, 1.0)
    }
}
