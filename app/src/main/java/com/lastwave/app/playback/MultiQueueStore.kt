package com.lastwave.app.playback

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

@Serializable
data class SavedQueueSlot(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val tracks: List<PlayableTrack> = emptyList(),
    val currentIndex: Int = 0,
    val positionMs: Long = 0L,
    val updatedAtMs: Long = System.currentTimeMillis(),
)

/**
 * Musicolet-inspired independent multi-queue manager (up to [MAX_QUEUES] = 20 queues).
 * Each slot keeps its own track list, active index, and playback position on disk.
 */
object MultiQueueStore {
    const val MAX_QUEUES = 20
    private const val FILE_NAME = "multi_queues.json"

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val _slots = MutableStateFlow<List<SavedQueueSlot>>(emptyList())
    val slots: StateFlow<List<SavedQueueSlot>> = _slots.asStateFlow()

    @Volatile
    private var loaded = false

    suspend fun ensureLoaded(context: Context) {
        if (loaded) return
        withContext(Dispatchers.IO) {
            val file = File(context.filesDir, FILE_NAME)
            val parsed = if (file.exists()) {
                runCatching { json.decodeFromString<List<SavedQueueSlot>>(file.readText()) }
                    .getOrDefault(emptyList())
            } else {
                emptyList()
            }
            _slots.value = parsed.take(MAX_QUEUES)
            loaded = true
        }
    }

    suspend fun saveCurrentQueue(
        context: Context,
        name: String,
        tracks: List<PlayableTrack>,
        currentIndex: Int,
        positionMs: Long,
        existingId: String? = null,
    ): SavedQueueSlot? {
        ensureLoaded(context)
        if (tracks.isEmpty()) return null
        val trimmedName = name.trim().ifBlank { "Queue ${_slots.value.size + 1}" }
        val current = _slots.value.toMutableList()
        val now = System.currentTimeMillis()
        val slot = SavedQueueSlot(
            id = existingId ?: UUID.randomUUID().toString(),
            name = trimmedName,
            tracks = tracks,
            currentIndex = currentIndex.coerceIn(0, tracks.lastIndex),
            positionMs = positionMs.coerceAtLeast(0L),
            updatedAtMs = now,
        )
        val idx = current.indexOfFirst { it.id == slot.id }
        if (idx >= 0) {
            current[idx] = slot
        } else {
            if (current.size >= MAX_QUEUES) return null
            current.add(0, slot)
        }
        persist(context, current)
        return slot
    }

    suspend fun renameQueue(context: Context, id: String, newName: String) {
        ensureLoaded(context)
        val clean = newName.trim()
        if (clean.isEmpty()) return
        val next = _slots.value.map {
            if (it.id == id) it.copy(name = clean, updatedAtMs = System.currentTimeMillis()) else it
        }
        persist(context, next)
    }

    suspend fun deleteQueue(context: Context, id: String) {
        ensureLoaded(context)
        persist(context, _slots.value.filterNot { it.id == id })
    }

    private suspend fun persist(context: Context, next: List<SavedQueueSlot>) {
        val capped = next.take(MAX_QUEUES)
        _slots.value = capped
        withContext(Dispatchers.IO) {
            runCatching {
                val file = File(context.filesDir, FILE_NAME)
                val tmp = File(context.filesDir, "$FILE_NAME.tmp")
                tmp.writeText(json.encodeToString(capped))
                tmp.renameTo(file)
            }
        }
    }
}
