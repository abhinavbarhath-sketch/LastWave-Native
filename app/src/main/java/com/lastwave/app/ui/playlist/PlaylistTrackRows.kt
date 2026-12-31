package com.lastwave.app.ui.playlist

import com.lastwave.app.data.generate.GeneratedTrack
import java.text.Collator

// Keep source indices through sorting/filtering: a song may occur more than once.
internal fun playlistTrackDisplayIndices(
    tracks: List<GeneratedTrack>,
    folderTracks: List<GeneratedTrack>,
    sort: PlaylistTrackSort,
    ascending: Boolean,
    query: String,
    // YouTube's Liked Music arrives newest-first; every other playlist appends new songs.
    newestFirst: Boolean = false,
): List<Int> {
    val visible = folderTracks.toHashSet()
    val indices = tracks.indices.filter { tracks[it] in visible }
    // Locale collation so "Émile" sorts with "E", like YouTube Music; unknowns always last.
    val collator = Collator.getInstance().apply { strength = Collator.PRIMARY }
    fun by(text: (GeneratedTrack) -> String): Comparator<Int> =
        Comparator { a, b ->
            val sa = text(tracks[a]).trim()
            val sb = text(tracks[b]).trim()
            val c = collator.compare(sa, sb)
            if (c != 0) c else sa.compareTo(sb, ignoreCase = true).let { if (it != 0) it else sa.compareTo(sb) }
        }
    val sorted = when (sort) {
        PlaylistTrackSort.CUSTOM -> if (ascending) indices else indices.reversed()
        PlaylistTrackSort.DATE_ADDED -> if (ascending != newestFirst) indices else indices.reversed()
        PlaylistTrackSort.NAME -> indices.sortedWith(
            (by { it.name }.thenComparing(by { it.artist })).let { if (ascending) it else it.reversed() }
        )
        PlaylistTrackSort.ARTIST -> indices.sortedWith(
            (by { it.artist }.thenComparing(by { it.name })).let { if (ascending) it else it.reversed() }
        )
        PlaylistTrackSort.PLAY_TIME -> indices.sortedWith(
            compareBy<Int> { (tracks[it].durationMs ?: 0L) <= 0L }
                .then(compareBy<Int> { tracks[it].durationMs ?: 0L }.let { if (ascending) it else it.reversed() })
                .thenComparing(by { it.name }),
        )
    }
    if (query.isBlank()) return sorted
    val clean = query.lowercase()
    return sorted.filter { tracks[it].name.lowercase().contains(clean) || tracks[it].artist.lowercase().contains(clean) }
}

/** One stable, unique key per row; repeats of a song get an occurrence number. */
internal fun playlistTrackKeys(tracks: List<GeneratedTrack>): List<String> {
    val counts = HashMap<String, Int>(tracks.size)
    return tracks.map { track ->
        val base = if (track.url.isNotBlank()) {
            "url:${track.url}"
        } else {
            "t:${track.name.lowercase()}|${track.artist.lowercase()}|${track.album?.lowercase().orEmpty()}"
        }
        val n = counts.getOrDefault(base, 0)
        counts[base] = n + 1
        "$base#$n"
    }
}

/** Alias kept for fork callers/tests expecting display-order key helper. */
internal fun playlistTrackDisplayKeys(tracks: List<GeneratedTrack>): List<String> =
    playlistTrackKeys(tracks)

internal data class PlaylistLayoutItemSlot(
    val key: Any,
    val offset: Int,
    val size: Int,
)

/**
 * Resolves the target index inside `displayKeys` when [draggedCenterPx] crosses
 * the midpoint of another visible track row. Key-based matching ignores any
 * headers, search bars, or hint banners in the LazyColumn.
 */
internal fun findPlaylistDragSwapTarget(
    visibleSlots: List<PlaylistLayoutItemSlot>,
    keyToTrackIndex: Map<String, Int>,
    sourceTrackIndex: Int,
    draggedCenterPx: Float,
): Int? {
    for (slot in visibleSlots) {
        val trackIndex = (slot.key as? String)?.let(keyToTrackIndex::get) ?: continue
        if (trackIndex == sourceTrackIndex) continue
        val slotStart = slot.offset.toFloat()
        val slotEnd = (slot.offset + slot.size).toFloat()
        if (draggedCenterPx < slotStart || draggedCenterPx > slotEnd) continue
        val midpoint = slotStart + slot.size / 2f
        val crossed = if (trackIndex > sourceTrackIndex) draggedCenterPx > midpoint else draggedCenterPx < midpoint
        if (crossed) return trackIndex
    }
    return null
}
internal fun selectedPlaylistTrackIndex(tracks: List<GeneratedTrack>, sourceIndex: Int, selected: GeneratedTrack): Int? {
    fun GeneratedTrack.matchesSelected() = this == selected || (selected.url.isNotBlank() && url == selected.url)
    if (tracks.getOrNull(sourceIndex)?.matchesSelected() == true) return sourceIndex
    return tracks.indexOf(selected).takeIf { it >= 0 }
        ?: tracks.indexOfFirst { it.matchesSelected() }.takeIf { it >= 0 }
}
