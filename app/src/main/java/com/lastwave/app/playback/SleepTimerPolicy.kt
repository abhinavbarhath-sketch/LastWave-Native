package com.lastwave.app.playback

/**
 * Sleep-timer deadline evaluation shared across ExoPlayer, Cast, exclusive USB
 * DAC, and idle playback states so countdown ticks and expiry behave identically
 * regardless of the active audio output path.
 */
object SleepTimerPolicy {
    data class TickResult(
        val remainingMs: Long?,
        val shouldStop: Boolean,
    )

    fun deadlineForMinutes(minutes: Int, elapsedRealtimeMs: Long): Long? =
        minutes.takeIf { it > 0 }?.let { elapsedRealtimeMs + it * 60_000L }

    fun evaluate(deadlineMs: Long?, elapsedRealtimeMs: Long): TickResult {
        if (deadlineMs == null) return TickResult(remainingMs = null, shouldStop = false)
        val remaining = deadlineMs - elapsedRealtimeMs
        return if (remaining <= 0L) {
            TickResult(remainingMs = null, shouldStop = true)
        } else {
            TickResult(remainingMs = remaining, shouldStop = false)
        }
    }

    data class TrackCountResult(
        val remainingTracks: Int?,
        val shouldStop: Boolean,
    )

    /**
     * Decrements a track-count sleep timer when a track completes.
     * Passing `null` or `<= 0` disables the counter cleanly.
     */
    fun onTrackFinished(remainingTracks: Int?): TrackCountResult {
        if (remainingTracks == null || remainingTracks <= 0) {
            return TrackCountResult(remainingTracks = null, shouldStop = false)
        }
        val next = remainingTracks - 1
        return if (next <= 0) {
            TrackCountResult(remainingTracks = null, shouldStop = true)
        } else {
            TrackCountResult(remainingTracks = next, shouldStop = false)
        }
    }
}
