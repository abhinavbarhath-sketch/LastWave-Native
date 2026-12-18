package com.lastwave.app.data.download

import javax.inject.Inject
import javax.inject.Singleton

data class TripPackCandidate(
    val trackId: String,
    val title: String,
    val artist: String,
    val durationMs: Long,
    val estimatedBytes: Long,
    val priorityScore: Int, // higher = favorite / queued / unplayed
)

data class TripPackPlan(
    val selectedTracks: List<TripPackCandidate>,
    val totalDurationMs: Long,
    val totalBytes: Long,
)

/**
 * Offline Trip Pack Builder (Module A5.23):
 * Greedily selects tracks within target trip duration & storage budget,
 * and supports one-tap "Clear Trip Pack" cleanup.
 */
@Singleton
class TripPackBuilder @Inject constructor() {

    fun buildPlan(
        candidates: List<TripPackCandidate>,
        targetDurationHours: Float,
        storageBudgetGb: Float,
    ): TripPackPlan {
        val maxDurationMs = (targetDurationHours.coerceIn(0.5f, 72f) * 3_600_000L).toLong()
        val maxBytes = (storageBudgetGb.coerceIn(0.1f, 64f) * 1_000_000_000L).toLong()

        val sorted = candidates.sortedByDescending { it.priorityScore }
        val selected = mutableListOf<TripPackCandidate>()
        var accDuration = 0L
        var accBytes = 0L

        for (c in sorted) {
            if (accDuration >= maxDurationMs) break
            if (accBytes + c.estimatedBytes > maxBytes) continue
            selected += c
            accDuration += c.durationMs.coerceAtLeast(180_000L)
            accBytes += c.estimatedBytes.coerceAtLeast(0L)
        }
        return TripPackPlan(
            selectedTracks = selected,
            totalDurationMs = accDuration,
            totalBytes = accBytes,
        )
    }
}
