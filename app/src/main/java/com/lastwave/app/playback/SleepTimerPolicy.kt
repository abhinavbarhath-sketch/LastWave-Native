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
}
