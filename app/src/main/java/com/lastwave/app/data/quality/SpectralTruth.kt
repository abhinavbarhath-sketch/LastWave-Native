package com.lastwave.app.data.quality

enum class SpectralVerdict {
    /** Measured content matches the claimed tier. */
    TRUE_TO_CLAIM,

    /** Lossless container, but the audio itself stops well below the claimed rate. */
    UPSAMPLED_SOURCE,

    /** The source is lossy wherever it is wrapped (e.g. MP3 bytes named .flac). */
    LOSSY_SOURCE,

    /** Nothing measured yet; the claim stands unjudged. */
    UNKNOWN,
}

data class SpectralJudgement(
    val verdict: SpectralVerdict,
    val claimedTier: Int,
    val effectiveTier: Int,
    /** Short honest badge, e.g. "Upsampled source · ~16 kHz". Null when UNKNOWN. */
    val badge: String?,
    /** One plain sentence for details screens. */
    val detail: String,
    /** Estimated data saved by honouring [effectiveTier] instead of the claim. */
    val savingPercent: Int,
    /** Measured effective depth from the probe; null = unmeasured (Sharpest #2). */
    val effectiveBits: Int? = null,
) {
    val steppedDown: Boolean get() = QualityTiers.rank(effectiveTier) < QualityTiers.rank(claimedTier)
}

/**
 * Streaming/downloads spectral truth (features 1 + 12). Pure verdict logic;
 * the PCM measurement itself stays in `SpectralCutoffAnalyzer`, whose
 * `estimatedCutoffHz` / `isLikelyUpsampledTranscode` feed [judge].
 */
object SpectralTruth {

    fun judge(
        claimedTier: Int,
        isLosslessContainer: Boolean,
        cutoffHz: Int?,
        claimedSampleRateHz: Int? = null,
        effectiveBits: Int? = null,
    ): SpectralJudgement {
        if (!isLosslessContainer) {
            val effective = QualityTiers.capTo(claimedTier, QualityTiers.MP3_320)
            return SpectralJudgement(
                verdict = SpectralVerdict.LOSSY_SOURCE,
                claimedTier = claimedTier,
                effectiveTier = effective,
                badge = "Lossy source",
                detail = "This recording is a lossy encode, so it is labelled and played as one — no fake lossless badge.",
                savingPercent = QualityTiers.savingPercent(claimedTier, effective),
                effectiveBits = effectiveBits,
            )
        }
        val honestCap = QualityTiers.maxTierForCutoff(cutoffHz)
        if (cutoffHz == null || cutoffHz <= 0 || honestCap == null) {
            return SpectralJudgement(
                verdict = if (cutoffHz == null) SpectralVerdict.UNKNOWN else SpectralVerdict.TRUE_TO_CLAIM,
                claimedTier = claimedTier,
                effectiveTier = claimedTier,
                badge = if (cutoffHz == null) null else "Measured full-band",
                detail = if (cutoffHz == null) {
                    "Not measured yet — the label is the source's claim."
                } else {
                    "Measured content reaches about ${formatKHz(cutoffHz)} — the label matches what is really there."
                },
                savingPercent = 0,
                effectiveBits = effectiveBits,
            )
        }
        val effective = QualityTiers.capTo(claimedTier, honestCap)
        val claimed = claimedSampleRateHz?.let { "“${formatKHz(claimedSampleRateHz * 2)} of audio”" }
        return SpectralJudgement(
            verdict = SpectralVerdict.UPSAMPLED_SOURCE,
            claimedTier = claimedTier,
            effectiveTier = effective,
            badge = "Upsampled source · ~${formatKHz(cutoffHz)}",
            detail = buildString {
                append("Measured sound stops at about ${formatKHz(cutoffHz)}")
                if (claimed != null) append(" — $claimed stretched up. ")
                else append(". ")
                append("Playing ${QualityTiers.plainLabel(effective)} instead sounds the same and saves about " +
                    "${QualityTiers.savingPercent(claimedTier, effective)}% of the data.")
            },
            savingPercent = QualityTiers.savingPercent(claimedTier, effective),
            effectiveBits = effectiveBits,
        )
    }

    /** Bridge from a `SpectralCutoffReport` without importing playback types. */
    fun judgeReport(
        claimedTier: Int,
        isLosslessContainer: Boolean,
        estimatedCutoffHz: Int,
        isLikelyUpsampledTranscode: Boolean,
        claimedSampleRateHz: Int? = null,
        effectiveBits: Int? = null,
    ): SpectralJudgement {
        if (!isLikelyUpsampledTranscode && estimatedCutoffHz > 19_000) {
            // Analyzer reports Nyquist (sr/2) for full-band content.
            return judge(claimedTier, isLosslessContainer, cutoffHz = null, claimedSampleRateHz, effectiveBits)
                .copy(verdict = SpectralVerdict.TRUE_TO_CLAIM, badge = "Measured full-band",
                    detail = "Measured content is full-band — the label matches what is really there.")
        }
        return judge(claimedTier, isLosslessContainer, estimatedCutoffHz, claimedSampleRateHz, effectiveBits)
    }

    fun formatKHz(hz: Int): String {
        val khz = hz / 1000.0
        return if (khz % 1.0 == 0.0) "${khz.toInt()} kHz" else String.format(java.util.Locale.ROOT, "%.1f kHz", khz)
    }
}
