package com.lastwave.app.data.download

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

internal val Context.repairHistoryDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "download_repair_history_prefs",
)

@Serializable
data class RepairHistoryEntry(
    val title: String,
    val artist: String,
    val issue: String,
    val action: String,
    val timestampMs: Long,
)

/**
 * Lightweight bounded DataStore log of auto-repaired and manually verified files
 * shown inside Downloads -> Library Integrity & Repair Log.
 */
object RepairHistoryStore {
    private val KEY_ENTRIES = stringPreferencesKey("repair_history_json")
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val listSerializer = ListSerializer(RepairHistoryEntry.serializer())
    private const val MAX_ENTRIES = 50

    fun entriesFlow(context: Context): Flow<List<RepairHistoryEntry>> =
        context.applicationContext.repairHistoryDataStore.data
            .catch { emit(emptyPreferences()) }
            .map { decode(it[KEY_ENTRIES]) }
            .distinctUntilChanged()

    internal fun decode(raw: String?): List<RepairHistoryEntry> =
        raw?.takeIf { it.isNotBlank() }?.let {
            runCatching { json.decodeFromString(listSerializer, it) }.getOrNull()
        } ?: emptyList()

    internal fun encode(list: List<RepairHistoryEntry>): String =
        json.encodeToString(listSerializer, list.take(MAX_ENTRIES))

    suspend fun record(
        context: Context,
        title: String,
        artist: String,
        issue: String,
        action: String,
    ) {
        val entry = RepairHistoryEntry(
            title = title,
            artist = artist,
            issue = issue,
            action = action,
            timestampMs = System.currentTimeMillis(),
        )
        runCatching {
            context.applicationContext.repairHistoryDataStore.edit { prefs ->
                val updated = listOf(entry) + decode(prefs[KEY_ENTRIES])
                prefs[KEY_ENTRIES] = encode(updated.take(MAX_ENTRIES))
            }
        }
    }

    suspend fun clear(context: Context) {
        runCatching {
            context.applicationContext.repairHistoryDataStore.edit { it.remove(KEY_ENTRIES) }
        }
    }
}
