package com.lastwave.app.data.playlist

import com.lastwave.app.data.generate.GeneratedTrack
import com.lastwave.app.data.generate.sameSongAs
import java.util.concurrent.ConcurrentHashMap

/**
 * Bounded in-memory undo ring capturing pre-sync playlist snapshots whenever a cloud sync
 * removes tracks, so unintended remote sync removals can be undone in one tap.
 */
object PlaylistSyncUndoStore {

    data class SyncSnapshot(
        val playlistId: Long,
        val previousTracks: List<GeneratedTrack>,
        val removedCount: Int,
        val capturedAtMs: Long,
    )

    private const val MAX_SNAPSHOTS = 20
    private val snapshots = ConcurrentHashMap<Long, SyncSnapshot>()

    fun recordIfRemoved(
        playlistId: Long,
        before: List<GeneratedTrack>,
        after: List<GeneratedTrack>,
        nowMs: Long = System.currentTimeMillis(),
    ): SyncSnapshot? {
        if (before.isEmpty()) return null
        val removedCount = before.count { old -> after.none { it.sameSongAs(old) } }
        if (removedCount <= 0) return null

        if (snapshots.size >= MAX_SNAPSHOTS && !snapshots.containsKey(playlistId)) {
            val oldest = snapshots.entries.minByOrNull { it.value.capturedAtMs }?.key
            if (oldest != null) snapshots.remove(oldest)
        }
        val snapshot = SyncSnapshot(
            playlistId = playlistId,
            previousTracks = before.toList(),
            removedCount = removedCount,
            capturedAtMs = nowMs,
        )
        snapshots[playlistId] = snapshot
        return snapshot
    }

    fun peek(playlistId: Long): SyncSnapshot? = snapshots[playlistId]

    fun consume(playlistId: Long): SyncSnapshot? = snapshots.remove(playlistId)

    fun allSnapshots(): List<SyncSnapshot> =
        snapshots.values.sortedByDescending { it.capturedAtMs }

    fun clear() {
        snapshots.clear()
    }
}
