package com.lastwave.app.ui.carpelines.lyrics

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lastwave.app.ui.carpelines.effects.BetterLyricsAmbientStyle
import com.lastwave.app.ui.carpelines.effects.SpectrumPlacement
import com.lastwave.app.ui.carpelines.effects.SpectrumStyle
import kotlinx.coroutines.flow.map

private val CARPELINES_FX_IN_PLAYER_KEY = booleanPreferencesKey("carpelines_fx_in_player")
private val CARPELINES_KEEP_SCREEN_ON_KEY = booleanPreferencesKey("carpelines_keep_screen_on")

@Composable
fun rememberCarpeLinesFxInPlayer(): Boolean {
    val context = LocalContext.current.applicationContext
    val flow = remember(context) {
        context.carpeLinesDataStore.data.map { it[CARPELINES_FX_IN_PLAYER_KEY] ?: false }
    }
    val value by flow.collectAsStateWithLifecycle(initialValue = false)
    return value
}

@Composable
fun rememberCarpeLinesKeepScreenOn(): Boolean {
    val context = LocalContext.current.applicationContext
    val flow = remember(context) {
        context.carpeLinesDataStore.data.map { it[CARPELINES_KEEP_SCREEN_ON_KEY] ?: false }
    }
    val value by flow.collectAsStateWithLifecycle(initialValue = false)
    return value
}

object CarpeLinesFxPrefs {
    suspend fun setFxInPlayer(context: Context, enabled: Boolean) {
        context.carpeLinesDataStore.edit { it[CARPELINES_FX_IN_PLAYER_KEY] = enabled }
    }

    suspend fun setKeepScreenOn(context: Context, enabled: Boolean) {
        context.carpeLinesDataStore.edit { it[CARPELINES_KEEP_SCREEN_ON_KEY] = enabled }
    }

    suspend fun setAmbientStyle(context: Context, style: BetterLyricsAmbientStyle) {
        context.carpeLinesDataStore.edit { it[AMBIENT_STYLE_KEY] = style.name }
    }

    suspend fun setSpectrumEnabled(context: Context, enabled: Boolean) {
        context.carpeLinesDataStore.edit { it[SPECTRUM_ENABLED_KEY] = enabled }
    }

    suspend fun setSpectrumStyle(context: Context, style: SpectrumStyle) {
        context.carpeLinesDataStore.edit { it[SPECTRUM_STYLE_KEY] = style.name }
    }

    suspend fun setSpectrumPlacement(context: Context, placement: SpectrumPlacement) {
        context.carpeLinesDataStore.edit { it[SPECTRUM_PLACEMENT_KEY] = placement.name }
    }

    suspend fun setSpectrumBarCount(context: Context, count: Int) {
        context.carpeLinesDataStore.edit { it[SPECTRUM_BAR_COUNT_KEY] = count }
    }

    suspend fun setSpectrumSensitivity(context: Context, value: Float) {
        context.carpeLinesDataStore.edit { it[SPECTRUM_SENSITIVITY_KEY] = value.coerceIn(0.4f, 2.5f) }
    }

    suspend fun setSpectrumOpacity(context: Context, value: Float) {
        context.carpeLinesDataStore.edit { it[SPECTRUM_OPACITY_KEY] = value.coerceIn(0.2f, 1f) }
    }

    suspend fun setSpectrumGlow(context: Context, enabled: Boolean) {
        context.carpeLinesDataStore.edit { it[SPECTRUM_GLOW_KEY] = enabled }
    }

    suspend fun setSpectrumBreathing(context: Context, enabled: Boolean) {
        context.carpeLinesDataStore.edit { it[SPECTRUM_BREATHING_KEY] = enabled }
    }

    suspend fun setImmersiveChromeAutoHide(context: Context, enabled: Boolean) {
        context.carpeLinesDataStore.edit { it[IMMERSIVE_LYRICS_ENABLED_KEY] = enabled }
    }
}
