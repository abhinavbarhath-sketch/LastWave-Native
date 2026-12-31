package com.lastwave.app.playback

import com.lastwave.app.data.lyrics.LyricLine

/**
 * Synced lyric line being sung at [positionMs], or null before the first line.
 *
 * Blank timed rows (LRC writes them for instrumental breaks) must not blank
 * the subtitle: the car then flipped to the quality badge for the length of
 * every gap and back to the next lyric (#996). The last non-blank line is held
 * instead, so the line stays until the next one is actually sung.
 */
internal fun lyricLineAt(lines: List<LyricLine>, positionMs: Long): String? =
    lines.lastOrNull { it.timeMs <= positionMs && it.text.isNotBlank() }?.text?.trim()?.ifBlank { null }

/** The car draws a new line a moment after it gets it, so it is sent that much early. */
internal const val CAR_LYRIC_LEAD_MS = 250L

/** Second line of the car's now-playing screen: the lyric when one is sung, else artist · quality badge. */
internal fun carSubtitle(artist: String, badge: String?, lyric: String?): String =
    lyric ?: listOfNotNull(artist.ifBlank { null }, badge?.takeUnless { it.isBlank() || it == "AUDIO" })
        .joinToString(" · ")
