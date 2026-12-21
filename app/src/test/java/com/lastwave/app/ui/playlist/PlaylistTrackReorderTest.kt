package com.lastwave.app.ui.playlist

import com.google.common.truth.Truth.assertThat
import com.lastwave.app.data.generate.GeneratedTrack
import org.junit.Test

class PlaylistTrackReorderTest {
    private val songA = GeneratedTrack("Song A", "Artist 1", url = "https://music.youtube.com/watch?v=aaaaaaaaaaa")
    private val songB = GeneratedTrack("Song B", "Artist 2", url = "https://music.youtube.com/watch?v=bbbbbbbbbbb")
    private val songC = GeneratedTrack("Song C", "Artist 3", url = "https://music.youtube.com/watch?v=ccccccccccc")

    @Test
    fun displayKeysRemainStableForMovedTracksAndDuplicates() {
        val initial = listOf(songA, songB, songA, songC)
        val initialKeys = playlistTrackDisplayKeys(initial)

        // Move first Song A (index 0) down past Song B (to index 1) and then past second Song A.
        val movedList = listOf(songB, songC, songA, songA)
        val movedKeys = playlistTrackDisplayKeys(movedList)

        assertThat(initialKeys).hasSize(4)
        assertThat(initialKeys.toSet()).hasSize(4)
        // Keys contain no source index prefix, so moving B or C preserves their exact keys.
        assertThat(movedKeys[0]).isEqualTo(initialKeys[1])
        assertThat(movedKeys[1]).isEqualTo(initialKeys[3])
    }

    @Test
    fun findSwapTargetIgnoresHeadersAndRequiresMidpointCross() {
        val tracks = listOf(songA, songB, songC)
        val keys = playlistTrackDisplayKeys(tracks)
        val keyToIdx = keys.withIndex().associate { it.value to it.index }
        val visible = listOf(
            PlaylistLayoutItemSlot("hero_section", offset = 0, size = 400),
            PlaylistLayoutItemSlot("reorder_sort_hint", offset = 400, size = 60),
            PlaylistLayoutItemSlot(keys[0], offset = 460, size = 100),
            PlaylistLayoutItemSlot(keys[1], offset = 560, size = 100),
            PlaylistLayoutItemSlot(keys[2], offset = 660, size = 100),
        )

        // Dragging row 0 downward: still before row 1 midpoint (560 + 50 = 610) -> no swap yet.
        assertThat(findPlaylistDragSwapTarget(visible, keyToIdx, sourceTrackIndex = 0, draggedCenterPx = 605f)).isNull()
        // Crossed row 1 midpoint (610) -> swaps to 1.
        assertThat(findPlaylistDragSwapTarget(visible, keyToIdx, sourceTrackIndex = 0, draggedCenterPx = 615f)).isEqualTo(1)
        // Dragging row 2 upward into header / row 1: before row 1 midpoint (610) -> swaps to 1.
        assertThat(findPlaylistDragSwapTarget(visible, keyToIdx, sourceTrackIndex = 2, draggedCenterPx = 605f)).isEqualTo(1)
        // Far above tracks inside hero header -> ignores non-track header slots cleanly.
        assertThat(findPlaylistDragSwapTarget(visible, keyToIdx, sourceTrackIndex = 1, draggedCenterPx = 200f)).isNull()
    }
}
