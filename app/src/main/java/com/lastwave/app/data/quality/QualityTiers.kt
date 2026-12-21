package com.lastwave.app.data.quality

/**
 * Tier ids mirror `LosslessMusicApi` / `StreamingQualityPolicy` exactly, so this
 * pure package never has to import the Android playback graph. Keep in sync:
 * DATA_SAVER 4, YOUTUBE -1, MP3_320 5, CD_LOSSLESS 6, HI_RES_96 7,
 * MAX_HI_RES 27, DOLBY_ATMOS 28.
 */
object QualityTiers {
    const val DATA_SAVER = 4
    const val YOUTUBE = -1
    const val MP3_320 = 5
    const val CD_LOSSLESS = 6
    const val HI_RES_96 = 7
    const val MAX_HI_RES = 27
    const val DOLBY_ATMOS = 28

    /** Ladder low -> high; the single source for "one tier up/down". */
    val LADDER = listOf(DATA_SAVER, YOUTUBE, MP3_320, CD_LOSSLESS, HI_RES_96, MAX_HI_RES, DOLBY_ATMOS)

    fun rank(tier: Int): Int = LADDER.indexOf(tier).takeIf { it >= 0 } ?: -1

    fun tierAtRank(rank: Int): Int? = LADDER.getOrNull(rank)

    fun stepUp(tier: Int): Int? = tierAtRank(rank(tier) + 1)

    fun stepDown(tier: Int): Int? = tierAtRank(rank(tier) - 1)

    /** Highest tier not above [ceiling]; [tier] itself when it already fits. */
    fun capTo(tier: Int, ceiling: Int): Int =
        if (rank(tier) > rank(ceiling) && rank(ceiling) >= 0) ceiling else tier

    fun atLeast(tier: Int, floor: Int): Int =
        if (rank(tier) < rank(floor) && rank(floor) >= 0) floor else tier

    /**
     * Typical sustained bitrate (kbps) behind each tier label. FLAC tiers are
     * contents-dependent; these are honest middle estimates used only for
     * size/saving arithmetic and auditions, never shown as measured facts.
     */
    fun typicalBitrateKbps(tier: Int): Int = when (tier) {
        DATA_SAVER -> 96
        YOUTUBE -> 160
        MP3_320 -> 320
        CD_LOSSLESS -> 1_000
        HI_RES_96 -> 3_000
        MAX_HI_RES, DOLBY_ATMOS -> 5_500
        else -> 320
    }

    fun estimateSizeBytes(durationMs: Long, tier: Int): Long? {
        if (durationMs <= 0L) return null
        return durationMs * typicalBitrateKbps(tier) / 8L
    }

    /** Percent of data saved moving from [fromTier] down to [toTier] (0 when not a step down). */
    fun savingPercent(fromTier: Int, toTier: Int): Int {
        val from = typicalBitrateKbps(fromTier)
        val to = typicalBitrateKbps(toTier)
        if (from <= to) return 0
        return ((from - to) * 100 / from).coerceIn(0, 100)
    }

    fun plainLabel(tier: Int): String = when (tier) {
        DATA_SAVER -> "Data saver · about 96 kbps"
        YOUTUBE -> "YouTube · about 160 kbps"
        MP3_320 -> "High · 320 kbps"
        CD_LOSSLESS -> "CD quality · 16-bit / 44.1 kHz FLAC"
        HI_RES_96 -> "Hi-res · up to 24-bit / 96 kHz"
        MAX_HI_RES -> "Hi-res max · up to 24-bit / 192 kHz"
        DOLBY_ATMOS -> "Dolby Atmos"
        else -> "High · 320 kbps"
    }

    /**
     * The tier a measured spectral cutoff can honestly support: content brick-
     * walled at ~16 kHz cannot be more than a good lossy encode; ~19 kHz tops
     * out at CD. Full-band content supports any tier.
     */
    fun maxTierForCutoff(cutoffHz: Int?): Int? = when {
        cutoffHz == null || cutoffHz <= 0 -> null
        cutoffHz <= 16_000 -> MP3_320
        cutoffHz <= 19_000 -> CD_LOSSLESS
        else -> null
    }
}
