package com.lastwave.app.data.living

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

@Serializable
data class LivingPrefs(
    // World A — Interfaces that are alive
    val breathingShell: Boolean = false,
    val acousticGlass: Boolean = false,
    val gravityShelves: Boolean = false,
    val singingTypography: Boolean = false,
    val glitchCutTransitions: Boolean = true,
    // World B — Generative appearance
    val livingThemes: Boolean = false,
    val seasonalSkin: String = "off", // off | auto | winter | spring | monsoon | autumn | festival
    val playerHardwareSkin: String = "auto", // off | auto | receiver70s | boombox90s | walkman
    // World C — Spatial & dimensional
    val pocketUniverseMini: Boolean = false,
    // World E — Ritual & delight
    val particleGrammar: Boolean = true,
    val vinylRitualForLocal: Boolean = true,
    val vinylRitualAlways: Boolean = false,
    // World D / E state
    val storageBudgetMb: Int = 4096,
    val reDatedYearsJson: String = "{}",
    val trackMoodTagsJson: String = "{}",
    val vaultUnlockedIdsJson: String = "[]",
)

internal val Context.livingDataStore: DataStore<Preferences> by preferencesDataStore(name = "living_studio_prefs")

class LivingStore(private val context: Context) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val store get() = context.applicationContext.livingDataStore
    private val key = stringPreferencesKey("living_prefs_json")

    val prefs: Flow<LivingPrefs> = store.data
        .catch { emit(emptyPreferences()) }
        .map { p ->
            p[key]?.let { runCatching { json.decodeFromString(LivingPrefs.serializer(), it) }.getOrNull() }
                ?: LivingPrefs()
        }

    suspend fun update(transform: (LivingPrefs) -> LivingPrefs) {
        val cur = prefs.first()
        val next = transform(cur)
        store.edit { it[key] = json.encodeToString(LivingPrefs.serializer(), next) }
    }
}
