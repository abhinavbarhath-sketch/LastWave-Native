package com.lastwave.app.data.quality

/** One-tier-up audition plan (feature 17): same 10 seconds, both tiers. */
data class AuditionPlan(
    val currentTier: Int,
    val compareTier: Int,
    val windowSeconds: Int = 10,
    /** Data multiplier the better tier costs, e.g. 5.0 means five times more data. */
    val dataMultiplier: Float,
    val suggestion: String,
)

/**
 * Quality audition policy. The A/B switching itself reuses the player's
 * existing loudness-matched bypass/quality-swap machinery; this object only
 * decides what to compare and how to word the verdict.
 */
object Audition {

    fun plan(currentTier: Int, windowSeconds: Int = 10): AuditionPlan? {
        val compare = QualityTiers.stepUp(currentTier) ?: return null
        val from = QualityTiers.typicalBitrateKbps(currentTier).toFloat()
        val to = QualityTiers.typicalBitrateKbps(compare).toFloat()
        val multiplier = if (from <= 0f) 1f else to / from
        return AuditionPlan(
            currentTier = currentTier,
            compareTier = compare,
            windowSeconds = windowSeconds,
            dataMultiplier = multiplier,
            suggestion = "Listen to the same ${windowSeconds} seconds at your current quality and one step up. " +
                "If you cannot tell them apart, keep ${QualityTiers.plainLabel(currentTier)} and save the data.",
        )
    }

    fun verdict(heardDifference: Boolean, plan: AuditionPlan): String {
        val current = QualityTiers.plainLabel(plan.currentTier)
        val compare = QualityTiers.plainLabel(plan.compareTier)
        return if (heardDifference) {
            "You heard a difference — $compare is worth about ${formatMultiplier(plan.dataMultiplier)}× the data on this track. " +
                "Switch in Settings → Streaming quality."
        } else {
            "No audible difference in ${plan.windowSeconds} seconds — keep $current and save about " +
                "${QualityTiers.savingPercent(plan.compareTier, plan.currentTier)}% data."
        }
    }

    private fun formatMultiplier(m: Float): String =
        if (m % 1f == 0f) m.toInt().toString() else String.format(java.util.Locale.ROOT, "%.1f", m)
}
