package com.lastwave.app.data.local

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

private val expansionJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    coerceInputValues = true
}

internal fun decodeStreamingConfig(raw: String?): StreamingExpansionConfig {
    if (raw.isNullOrBlank()) return StreamingExpansionConfig.FACTORY_DEFAULT
    return runCatching {
        expansionJson.decodeFromString<StreamingExpansionConfig>(raw).clamped()
    }.getOrDefault(StreamingExpansionConfig.FACTORY_DEFAULT)
}

internal fun decodeExtraUiConfig(raw: String?): ExtraUiConfig {
    if (raw.isNullOrBlank()) return ExtraUiConfig.FACTORY_DEFAULT
    return runCatching {
        expansionJson.decodeFromString<ExtraUiConfig>(raw).clamped()
    }.getOrDefault(ExtraUiConfig.FACTORY_DEFAULT)
}

@Singleton
class StreamingConfigStore @Inject constructor(
    private val dataStore: DataStore<Preferences>,
) {
    private object Keys {
        val STREAMING_EXPANSION_JSON = stringPreferencesKey("lw_streaming_expansion_v1")
    }

    val config: Flow<StreamingExpansionConfig> = dataStore.data
        .recoverPreferences("StreamingConfigStore")
        .map { prefs -> decodeStreamingConfig(prefs.readSafely(Keys.STREAMING_EXPANSION_JSON)) }

    suspend fun update(transform: (StreamingExpansionConfig) -> StreamingExpansionConfig) {
        dataStore.edit { prefs ->
            val current = decodeStreamingConfig(prefs.readSafely(Keys.STREAMING_EXPANSION_JSON))
            val updated = transform(current).clamped()
            prefs[Keys.STREAMING_EXPANSION_JSON] = expansionJson.encodeToString(updated)
        }
    }

    suspend fun resetToDefaults() {
        dataStore.edit { prefs ->
            prefs.remove(Keys.STREAMING_EXPANSION_JSON)
        }
    }
}

@Singleton
class ExtraUiConfigStore @Inject constructor(
    private val dataStore: DataStore<Preferences>,
) {
    private object Keys {
        val EXTRA_UI_JSON = stringPreferencesKey("lw_extra_ui_v1")
    }

    val config: Flow<ExtraUiConfig> = dataStore.data
        .recoverPreferences("ExtraUiConfigStore")
        .map { prefs -> decodeExtraUiConfig(prefs.readSafely(Keys.EXTRA_UI_JSON)) }

    suspend fun update(transform: (ExtraUiConfig) -> ExtraUiConfig) {
        dataStore.edit { prefs ->
            val current = decodeExtraUiConfig(prefs.readSafely(Keys.EXTRA_UI_JSON))
            val updated = transform(current).clamped()
            prefs[Keys.EXTRA_UI_JSON] = expansionJson.encodeToString(updated)
        }
    }

    suspend fun resetToDefaults() {
        dataStore.edit { prefs ->
            prefs.remove(Keys.EXTRA_UI_JSON)
        }
    }
}
