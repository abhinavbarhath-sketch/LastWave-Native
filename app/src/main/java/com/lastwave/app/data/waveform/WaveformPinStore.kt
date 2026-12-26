package com.lastwave.app.data.waveform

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

/**
 * SoundCloud-inspired timestamped note / bookmark pinned directly to a track's waveform.
 * Stored locally on disk with atomic rename so no account or server is required.
 */
@Serializable
data class WaveformPin(
    val id: String = UUID.randomUUID().toString(),
    val trackKey: String,
    val positionMs: Long,
    val note: String,
    val createdAtMs: Long = System.currentTimeMillis(),
)

object WaveformPinStore {
    private const val FILE_NAME = "waveform_pins.json"
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val _pins = MutableStateFlow<Map<String, List<WaveformPin>>>(emptyMap())
    val pins: StateFlow<Map<String, List<WaveformPin>>> = _pins.asStateFlow()

    @Volatile
    private var loaded = false

    fun trackKey(videoId: String?, title: String, artist: String): String =
        videoId?.takeIf { it.isNotBlank() }
            ?: "${artist.trim().lowercase()}|${title.trim().lowercase()}"

    suspend fun ensureLoaded(context: Context) {
        if (loaded) return
        withContext(Dispatchers.IO) {
            val file = File(context.filesDir, FILE_NAME)
            val parsed = if (file.exists()) {
                runCatching { json.decodeFromString<Map<String, List<WaveformPin>>>(file.readText()) }
                    .getOrDefault(emptyMap())
            } else {
                emptyMap()
            }
            _pins.value = parsed
            loaded = true
        }
    }

    suspend fun addPin(context: Context, trackKey: String, positionMs: Long, note: String) {
        ensureLoaded(context)
        val clean = note.trim()
        if (clean.isEmpty()) return
        val current = _pins.value.toMutableMap()
        val list = (current[trackKey].orEmpty() + WaveformPin(
            trackKey = trackKey,
            positionMs = positionMs.coerceAtLeast(0L),
            note = clean,
        )).sortedBy { it.positionMs }
        current[trackKey] = list
        persist(context, current)
    }

    suspend fun removePin(context: Context, trackKey: String, pinId: String) {
        ensureLoaded(context)
        val current = _pins.value.toMutableMap()
        val next = current[trackKey].orEmpty().filterNot { it.id == pinId }
        if (next.isEmpty()) current.remove(trackKey) else current[trackKey] = next
        persist(context, current)
    }

    private suspend fun persist(context: Context, next: Map<String, List<WaveformPin>>) {
        _pins.value = next
        withContext(Dispatchers.IO) {
            runCatching {
                val file = File(context.filesDir, FILE_NAME)
                val tmp = File(context.filesDir, "$FILE_NAME.tmp")
                tmp.writeText(json.encodeToString(next))
                tmp.renameTo(file)
            }
        }
    }
}
