package com.lastwave.app.data.scrobbler

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Bounded transparency log of scrobble deliveries, retry-queue entries, and failures
 * so listeners can inspect what was sent, to which service, and why an item waited for retry.
 */
object ScrobbleLogStore {

    enum class Outcome {
        SENT,
        QUEUED_RETRY,
        FAILED,
    }

    data class Entry(
        val id: Long,
        val service: String,
        val artist: String,
        val track: String,
        val outcome: Outcome,
        val detail: String,
        val timestampMs: Long,
    )

    private const val MAX_ENTRIES = 60
    private val entries = CopyOnWriteArrayList<Entry>()
    private val _entriesFlow = MutableStateFlow<List<Entry>>(emptyList())
    val entriesFlow: StateFlow<List<Entry>> = _entriesFlow.asStateFlow()
    private var nextId = 1L

    @Synchronized
    fun record(
        service: String,
        artist: String,
        track: String,
        outcome: Outcome,
        detail: String = "",
        timestampMs: Long = System.currentTimeMillis(),
    ) {
        val entry = Entry(
            id = nextId++,
            service = service,
            artist = artist,
            track = track,
            outcome = outcome,
            detail = detail,
            timestampMs = timestampMs,
        )
        entries.add(0, entry)
        while (entries.size > MAX_ENTRIES) {
            entries.removeAt(entries.lastIndex)
        }
        _entriesFlow.value = entries.toList()
    }

    fun snapshot(): List<Entry> = _entriesFlow.value

    @Synchronized
    fun clear() {
        entries.clear()
        _entriesFlow.value = emptyList()
    }
}
