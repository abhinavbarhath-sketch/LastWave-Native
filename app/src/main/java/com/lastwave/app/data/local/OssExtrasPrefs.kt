package com.lastwave.app.data.local

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.ossExtrasDataStore by preferencesDataStore(name = "oss_extras_prefs")

data class OssExtrasSettings(
    // OuterTune
    val skipSilenceEnabled: Boolean = false,
    val pitchSpeedEnabled: Boolean = false,
    val playbackSpeed: Float = 1f,
    val playbackPitch: Float = 1f,
    // Namida
    val miniplayerPartyGlow: Boolean = false,
    // LibreTube / Tubular
    val sponsorBlockEnabled: Boolean = false,
    val sponsorBlockCategories: Set<String> = DEFAULT_SB_CATEGORIES,
    val rydEnabled: Boolean = false,
    // BoomingMusic
    val folderFilterEnabled: Boolean = false,
    val folderExcludePatterns: Set<String> = DEFAULT_EXCLUDED_FOLDERS,
    // RiMusic
    val autoRadioExplicitAllowed: Boolean = true,
    val autoRadioMaxDurationMin: Int = 0,
    // Tempo (OpenSubsonic / Navidrome)
    val subsonicServerUrl: String = "",
    val subsonicUsername: String = "",
    val subsonicToken: String = "",
    val subsonicSalt: String = "",
) {
    val hasSubsonicServer: Boolean
        get() = subsonicServerUrl.isNotBlank() && subsonicUsername.isNotBlank() && subsonicToken.isNotBlank()

    companion object {
        val DEFAULT_SB_CATEGORIES = setOf(
            "music_offtopic",
            "intro",
            "outro",
            "sponsor",
            "selfpromo",
            "interaction",
        )
        val DEFAULT_EXCLUDED_FOLDERS = setOf(
            "ringtones",
            "alarms",
            "notifications",
            "whatsapp audio",
            "voice notes",
            "recordings",
        )
    }
}

object OssExtrasPrefs {
    private val KEY_SKIP_SILENCE = booleanPreferencesKey("skip_silence_enabled")
    private val KEY_PITCH_SPEED = booleanPreferencesKey("pitch_speed_enabled")
    private val KEY_SPEED = floatPreferencesKey("playback_speed")
    private val KEY_PITCH = floatPreferencesKey("playback_pitch")
    private val KEY_MINI_GLOW = booleanPreferencesKey("miniplayer_party_glow")
    private val KEY_SB_ENABLED = booleanPreferencesKey("sponsorblock_enabled")
    private val KEY_SB_CATS = stringSetPreferencesKey("sponsorblock_categories")
    private val KEY_RYD_ENABLED = booleanPreferencesKey("ryd_enabled")
    private val KEY_FOLDER_FILTER = booleanPreferencesKey("folder_filter_enabled")
    private val KEY_FOLDER_EXCLUDES = stringSetPreferencesKey("folder_exclude_patterns")
    private val KEY_RADIO_EXPLICIT = booleanPreferencesKey("radio_explicit_allowed")
    private val KEY_RADIO_MAX_MIN = intPreferencesKey("radio_max_duration_min")
    private val KEY_SUB_URL = stringPreferencesKey("subsonic_server_url")
    private val KEY_SUB_USER = stringPreferencesKey("subsonic_username")
    private val KEY_SUB_TOKEN = stringPreferencesKey("subsonic_token")
    private val KEY_SUB_SALT = stringPreferencesKey("subsonic_salt")

    fun flow(context: Context): Flow<OssExtrasSettings> =
        context.applicationContext.ossExtrasDataStore.data.map { p ->
            OssExtrasSettings(
                skipSilenceEnabled = p[KEY_SKIP_SILENCE] ?: false,
                pitchSpeedEnabled = p[KEY_PITCH_SPEED] ?: false,
                playbackSpeed = (p[KEY_SPEED] ?: 1f).coerceIn(0.5f, 2.0f),
                playbackPitch = (p[KEY_PITCH] ?: 1f).coerceIn(0.5f, 1.5f),
                miniplayerPartyGlow = p[KEY_MINI_GLOW] ?: false,
                sponsorBlockEnabled = p[KEY_SB_ENABLED] ?: false,
                sponsorBlockCategories = p[KEY_SB_CATS] ?: OssExtrasSettings.DEFAULT_SB_CATEGORIES,
                rydEnabled = p[KEY_RYD_ENABLED] ?: false,
                folderFilterEnabled = p[KEY_FOLDER_FILTER] ?: false,
                folderExcludePatterns = p[KEY_FOLDER_EXCLUDES] ?: OssExtrasSettings.DEFAULT_EXCLUDED_FOLDERS,
                autoRadioExplicitAllowed = p[KEY_RADIO_EXPLICIT] ?: true,
                autoRadioMaxDurationMin = (p[KEY_RADIO_MAX_MIN] ?: 0).coerceIn(0, 60),
                subsonicServerUrl = p[KEY_SUB_URL].orEmpty(),
                subsonicUsername = p[KEY_SUB_USER].orEmpty(),
                subsonicToken = p[KEY_SUB_TOKEN].orEmpty(),
                subsonicSalt = p[KEY_SUB_SALT].orEmpty(),
            )
        }

    suspend fun setSkipSilence(context: Context, enabled: Boolean) {
        context.applicationContext.ossExtrasDataStore.edit { it[KEY_SKIP_SILENCE] = enabled }
    }

    suspend fun setPitchSpeed(context: Context, enabled: Boolean, speed: Float, pitch: Float) {
        context.applicationContext.ossExtrasDataStore.edit {
            it[KEY_PITCH_SPEED] = enabled
            it[KEY_SPEED] = speed.coerceIn(0.5f, 2.0f)
            it[KEY_PITCH] = pitch.coerceIn(0.5f, 1.5f)
        }
    }

    suspend fun setMiniplayerPartyGlow(context: Context, enabled: Boolean) {
        context.applicationContext.ossExtrasDataStore.edit { it[KEY_MINI_GLOW] = enabled }
    }

    suspend fun setSponsorBlock(context: Context, enabled: Boolean) {
        context.applicationContext.ossExtrasDataStore.edit { it[KEY_SB_ENABLED] = enabled }
    }

    suspend fun toggleSponsorBlockCategory(context: Context, category: String) {
        context.applicationContext.ossExtrasDataStore.edit { prefs ->
            val current = (prefs[KEY_SB_CATS] ?: OssExtrasSettings.DEFAULT_SB_CATEGORIES).toMutableSet()
            if (!current.add(category)) current.remove(category)
            prefs[KEY_SB_CATS] = current
        }
    }

    suspend fun setRydEnabled(context: Context, enabled: Boolean) {
        context.applicationContext.ossExtrasDataStore.edit { it[KEY_RYD_ENABLED] = enabled }
    }

    suspend fun setFolderFilterEnabled(context: Context, enabled: Boolean) {
        context.applicationContext.ossExtrasDataStore.edit { it[KEY_FOLDER_FILTER] = enabled }
    }

    suspend fun setFolderExcludePatterns(context: Context, patterns: Set<String>) {
        context.applicationContext.ossExtrasDataStore.edit {
            it[KEY_FOLDER_EXCLUDES] = patterns.map { s -> s.trim().lowercase() }.filter { s -> s.isNotEmpty() }.toSet()
        }
    }

    suspend fun setAutoRadioFilters(context: Context, explicitAllowed: Boolean, maxDurationMin: Int) {
        context.applicationContext.ossExtrasDataStore.edit {
            it[KEY_RADIO_EXPLICIT] = explicitAllowed
            it[KEY_RADIO_MAX_MIN] = maxDurationMin.coerceIn(0, 60)
        }
    }

    suspend fun saveSubsonicAuth(context: Context, url: String, username: String, token: String, salt: String) {
        context.applicationContext.ossExtrasDataStore.edit {
            it[KEY_SUB_URL] = url.trim().trimEnd('/')
            it[KEY_SUB_USER] = username.trim()
            it[KEY_SUB_TOKEN] = token
            it[KEY_SUB_SALT] = salt
        }
    }

    suspend fun clearSubsonicAuth(context: Context) {
        context.applicationContext.ossExtrasDataStore.edit {
            it.remove(KEY_SUB_URL)
            it.remove(KEY_SUB_USER)
            it.remove(KEY_SUB_TOKEN)
            it.remove(KEY_SUB_SALT)
        }
    }
}
