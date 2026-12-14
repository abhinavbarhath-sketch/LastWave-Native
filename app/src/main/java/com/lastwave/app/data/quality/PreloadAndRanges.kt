package com.lastwave.app.data.quality

data class PreloadPlan(
    val depth: Int,
    val targetTier: Int,
    val reason: String,
)

/**
 * Context-depth preload (7), adaptive ranges (8) and auto-tuned download
 * parallelism (10). All pure policy: callers pass facts, policies decide.
 */
object PreloadPolicy {

    /**
     * How many upcoming queue items to prepare. Deeper preloads are earned:
     * unmetered connection plus (charging or a measured fast link), never on
     * metered data, never while battery saver would queue drains.
     */
    fun plan(
        queueAhead: Int,
        requestedTier: Int,
        outputCeilingTier: Int? = null,
        isUnmetered: Boolean,
        isCharging: Boolean,
        batterySaver: Boolean,
        measuredKbps: Int?,
    ): PreloadPlan {
        val tier = outputCeilingTier?.let { QualityTiers.capTo(requestedTier, it) } ?: requestedTier
        if (queueAhead <= 1) return PreloadPlan(queueAhead.coerceAtLeast(0), tier, "Next track only — nothing behind it.")
        if (batterySaver) return PreloadPlan(1, tier, "Battery saver is on — only the next track is prepared.")
        if (!isUnmetered) return PreloadPlan(1, tier, "Metered connection — deeper preload would spend your data.")
        val fastLink = (measuredKbps ?: 0) >= 10_000
        if (!isCharging && !fastLink) {
            return PreloadPlan(1, tier, "Link not measured fast yet — only the next track is prepared.")
        }
        val depth = when {
            queueAhead >= 3 -> 3
            else -> 2
        }
        return PreloadPlan(
            depth = minOf(depth, queueAhead),
            targetTier = tier,
            reason = if (isCharging) "Charging on an unmetered connection — next $depth tracks prepared."
            else "Fast measured link — next $depth tracks prepared.",
        )
    }
}

object RangePolicy {

    /** googlevideo tokens die on open-ended ranges; 512 KB is a server limit, not a target. */
    const val GOOGLEVIDEO_RANGE_BYTES = 512L * 1024L

    /**
     * Fetch size for one range request. YouTube CDN stays at 512 KB; addon/CDN
     * sources have no such limit, so bigger ranges sized by the measured link
     * cut round trips and radio wakeups.
     */
    fun rangeBytes(isGoogleVideo: Boolean, measuredKbps: Int?, fileSizeBytes: Long): Long {
        if (isGoogleVideo) return GOOGLEVIDEO_RANGE_BYTES
        val sized = when {
            (measuredKbps ?: 0) >= 20_000 -> 4L * 1024 * 1024
            (measuredKbps ?: 0) >= 5_000 -> 2L * 1024 * 1024
            (measuredKbps ?: 0) >= 1_000 -> 1L * 1024 * 1024
            else -> GOOGLEVIDEO_RANGE_BYTES
        }
        return if (fileSizeBytes > 0L) minOf(sized, fileSizeBytes) else sized
    }
}

object ParallelPolicy {

    /**
     * Download parallelism replacing the fixed 4 parts. Small files do not
     * repay connection setup; large FLAC on a fast link earns more; battery
     * saver and thermal pressure shed parts instead of killing the download.
     * YouTube keeps the token-paced 4.
     */
    fun partCount(
        fileSizeBytes: Long,
        isGoogleVideo: Boolean,
        measuredKbps: Int?,
        batterySaver: Boolean,
        thermalThrottled: Boolean,
        maxCores: Int = 8,
    ): Int {
        if (isGoogleVideo) return if (batterySaver || thermalThrottled) 2 else 4
        var parts = when {
            fileSizeBytes in 1..(2L * 1024 * 1024) -> 2
            fileSizeBytes in 1..(8L * 1024 * 1024) -> 3
            fileSizeBytes >= 50L * 1024 * 1024 && (measuredKbps ?: 0) >= 20_000 -> 8
            fileSizeBytes >= 20L * 1024 * 1024 && (measuredKbps ?: 0) >= 8_000 -> 6
            fileSizeBytes >= 8L * 1024 * 1024 -> 4
            else -> 2
        }
        if (measuredKbps != null && measuredKbps < 1_000 && fileSizeBytes >= 8L * 1024 * 1024) {
            parts = minOf(parts, 3)
        }
        if (thermalThrottled) parts = minOf(parts, 2)
        if (batterySaver) parts = minOf(parts, 2)
        return parts.coerceIn(1, maxCores.coerceAtLeast(1))
    }
}
