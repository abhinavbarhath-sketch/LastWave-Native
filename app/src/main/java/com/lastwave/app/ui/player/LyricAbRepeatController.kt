package com.lastwave.app.ui.player

import androidx.compose.runtime.Immutable

/**
 * Musicolet-inspired lyric-line A-B repeat state.
 * Loop is active only when both [startMs] and [endMs] are set and `endMs > startMs + 500`.
 */
@Immutable
data class LyricAbRepeatState(
    val trackKey: String = "",
    val startMs: Long? = null,
    val endMs: Long? = null,
) {
    val isActive: Boolean
        get() = startMs != null && endMs != null && endMs > startMs + 500L

    fun withStart(newTrackKey: String, timeMs: Long): LyricAbRepeatState =
        if (trackKey != newTrackKey) {
            LyricAbRepeatState(trackKey = newTrackKey, startMs = timeMs, endMs = null)
        } else {
            copy(startMs = timeMs, endMs = endMs?.takeIf { it > timeMs + 500L })
        }

    fun withEnd(newTrackKey: String, timeMs: Long): LyricAbRepeatState =
        if (trackKey != newTrackKey || startMs == null || timeMs <= startMs + 500L) {
            copy(trackKey = newTrackKey, startMs = timeMs, endMs = null)
        } else {
            copy(endMs = timeMs)
        }

    fun seekTargetIfPastEnd(currentTrackKey: String, positionMs: Long): Long? {
        if (currentTrackKey != trackKey || !isActive) return null
        val a = startMs ?: return null
        val b = endMs ?: return null
        return if (positionMs >= b) a else null
    }
}
