package com.lastwave.app.ui.playlist

import com.google.common.truth.Truth.assertThat
import com.lastwave.app.data.generate.GeneratedTrack
import com.lastwave.app.data.playlist.indexOfNthSameSong
import org.junit.Test

class PlaylistIdentityRegressionTest {

    private fun track(name: String, artist: String, id: String) = GeneratedTrack(
        name = name,
        artist = artist,
        url = id, // bare videoId: sameSongAs matches on id even after enrichment
    )

    @Test
    fun indexOfNthSameSong_resolvesOccurrenceNotRawIndex() {
        val first = track("Song", "Artist", "aaaaaaaaaaa")
        val other = track("Different", "Artist", "bbbbbbbbbbb")
        val duplicate = track("Song", "Artist", "ccccccccccc")
        val tracks = listOf(first, other, duplicate)

        // A like/reorder prepended a row: the UI's old index 0 now points at a
        // different song, while the identity+occurrence still names the first.
        assertThat(indexOfNthSameSong(tracks, first, occurrence = 0)).isEqualTo(0)
        assertThat(indexOfNthSameSong(tracks, duplicate, occurrence = 1)).isEqualTo(2)
        // No second "Different" row exists, so no occurrence resolves.
        assertThat(indexOfNthSameSong(tracks, other, occurrence = 1)).isEqualTo(-1)
    }

    @Test
    fun removeMovedTracks_removesEnrichedCopyByIdentity() {
        val selected = track("Song", "Artist", "ddddddddddd")
        val stored = selected.copy(name = "Song (Official Video)", artworkUrl = "https://art")
        val other = track("Other", "Artist", "eeeeeeeeeee")

        // Data-class equality fails here: the old `remove(it)` kept the song
        // in the source while the UI reported a successful move.
        assertThat(stored == selected).isFalse()
        assertThat(removeMovedTracks(listOf(stored, other), listOf(selected)))
            .containsExactly(other)
    }

    @Test
    fun removeMovedTracks_removesOneCopyPerSelectedOccurrence() {
        val a = track("Song", "Artist", "fffffffffff")
        val b = track("Song", "Artist", "ggggggggggg")
        val other = track("Other", "Artist", "hhhhhhhhhhh")

        assertThat(removeMovedTracks(listOf(a, other, b), listOf(a)))
            .containsExactly(other, b)
    }
}
