package com.lastwave.app.playback.auto

import com.google.common.truth.Truth.assertThat
import com.lastwave.app.data.lyrics.LyricLine
import com.lastwave.app.playback.carSubtitle
import com.lastwave.app.playback.lyricLineAt
import org.junit.Test

/** Car now-playing subtitle: which lyric line is shown over the 500 ms car tick (#996). */
class CarLyricLineTest {

    private val lines = listOf(
        LyricLine(timeMs = 1_000, text = "First line"),
        // LRC instrumental rows are timed but empty.
        LyricLine(timeMs = 5_000, text = ""),
        LyricLine(timeMs = 9_000, text = "Second line"),
    )

    @Test
    fun beforeTheFirstLineThereIsNoLyric() {
        assertThat(lyricLineAt(lines, 0)).isNull()
        assertThat(lyricLineAt(emptyList(), 10_000)).isNull()
    }

    @Test
    fun theLineStaysUntilTheNextOneIsSung() {
        assertThat(lyricLineAt(lines, 1_000)).isEqualTo("First line")
        assertThat(lyricLineAt(lines, 4_999)).isEqualTo("First line")
    }

    @Test
    fun aBlankTimedRowHoldsThePreviousLineInsteadOfBlanking() {
        // Fails before the fix: the blank row was the last row at/before the
        // position, so the subtitle flipped to the badge for the whole gap.
        assertThat(lyricLineAt(lines, 5_000)).isEqualTo("First line")
        assertThat(lyricLineAt(lines, 8_999)).isEqualTo("First line")
        assertThat(lyricLineAt(lines, 9_000)).isEqualTo("Second line")
    }

    @Test
    fun subtitleFallsBackToArtistAndBadgeWithoutALyric() {
        assertThat(carSubtitle("Artist", "LOSSLESS", lyric = null)).isEqualTo("Artist · LOSSLESS")
        assertThat(carSubtitle("Artist", "AUDIO", lyric = null)).isEqualTo("Artist")
        assertThat(carSubtitle("Artist", "LOSSLESS", lyric = "First line")).isEqualTo("First line")
    }
}
