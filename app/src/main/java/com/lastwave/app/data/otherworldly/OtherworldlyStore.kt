package com.lastwave.app.data.otherworldly

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Persisted Otherworldly state. One JSON blob, mirroring AutoEqController. */
@Serializable
data class OtherworldlyPrefs(
    val voiceHostDj: Boolean = false,
    val djPersona: String = "late_night",
    val physiology: Boolean = false,
    val restingBpm: Int = 62,
    val deafFirst: Boolean = false,
    val infrasound: Boolean = false,
    val transparency: Boolean = false,
    val roomReplayBuffer: Boolean = false,
    val cabinConcert: Boolean = false,
    val voiceRescue: Boolean = false,
    val masterFixPreset: String = "off",
    val hearingCompensation: Boolean = false,
    val precognitiveSkip: Boolean = false,
    val precognitiveCache: Boolean = false,
    val placeCapsules: Boolean = false,
    val citySoundtrack: Boolean = false,
    val breathFocus: Boolean = false,
    val sleepDescent: Boolean = false,
    val synesthesiaHueOffset: Float = 0f,
    // JSON maps
    val storiesJson: String = "{}",
    val peopleJson: String = "{}",
    val capsulesJson: String = "[]",
    val hearingJson: String = "",
    val skipEventsJson: String = "[]",
)

@Serializable
data class StoredCapsule(
    val id: String,
    val label: String,
    val latitude: Double,
    val longitude: Double,
    val radiusMeters: Float = 150f,
    val startHour: Int = -1,
    val endHour: Int = -1,
    val trackKey: String = "",
    val title: String = "",
    val artist: String = "",
)

@Serializable
data class StoredHearing(
    val leftDbByFreq: Map<String, Double?> = emptyMap(),
    val rightDbByFreq: Map<String, Double?> = emptyMap(),
    /** Relative seal measurements 0..1 (higher = better sealed). -1 = untested. */
    val sealLeft: Float = -1f,
    val sealRight: Float = -1f,
)

internal val Context.otherworldlyDataStore: DataStore<Preferences> by preferencesDataStore(name = "otherworldly_prefs")

class OtherworldlyStore(private val context: Context) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val store get() = context.applicationContext.otherworldlyDataStore
    private val key = stringPreferencesKey("prefs_json")

    val prefs: Flow<OtherworldlyPrefs> = store.data.catch { emit(emptyPreferences()) }.map { p ->
        p[key]?.let { runCatching { json.decodeFromString(OtherworldlyPrefs.serializer(), it) }.getOrNull() }
            ?: OtherworldlyPrefs()
    }

    suspend fun update(transform: (OtherworldlyPrefs) -> OtherworldlyPrefs) {
        val current = prefs.first()
        val next = transform(current)
        store.edit { it[key] = json.encodeToString(OtherworldlyPrefs.serializer(), next) }
    }

    companion object {
        val json: Json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    }
}
