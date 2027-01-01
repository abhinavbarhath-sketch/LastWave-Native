package com.lastwave.app.ui.player

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.playerSpectrumDataStore by preferencesDataStore(name = "player_spectrum_prefs")

enum class PlayerSpectrumStyle(val id: String, val label: String, val description: String) {
    MIRROR_CAPSULES(
        id = "mirror_capsules",
        label = "Mirror Capsules",
        description = "Symmetric bass-centered bars with floating peak dots",
    ),
    FLUID_RIBBON(
        id = "fluid_ribbon",
        label = "Fluid Ribbon",
        description = "Dual-layer silky wave with velvet echo and soft glow",
    ),
    STUDIO_BARS(
        id = "studio_bars",
        label = "Studio Bars",
        description = "40 Hz–16 kHz equalizer bars with gravity peak caps",
    ),
    HALO_RING(
        id = "halo_ring",
        label = "Halo Crown",
        description = "Radial frequency crown hugging your album cover",
    );

    companion object {
        fun fromStorage(raw: String?): PlayerSpectrumStyle =
            entries.firstOrNull { it.id.equals(raw, ignoreCase = true) || it.name.equals(raw, ignoreCase = true) }
                ?: FLUID_RIBBON
    }
}

enum class PlayerSpectrumPlacement(val id: String, val label: String, val description: String) {
    BOTTOM(
        id = "bottom",
        label = "Bottom Stage",
        description = "Full-width behind controls, fading cleanly upward",
    ),
    AROUND_ARTWORK(
        id = "around_artwork",
        label = "Around Art",
        description = "Wraps seamlessly around your rounded album cover",
    ),
    CENTER_BAND(
        id = "center_band",
        label = "Sleeve Edge",
        description = "Floating live strip tucked right below the artwork",
    );

    companion object {
        fun fromStorage(raw: String?): PlayerSpectrumPlacement =
            entries.firstOrNull { it.id.equals(raw, ignoreCase = true) || it.name.equals(raw, ignoreCase = true) }
                ?: BOTTOM
    }
}

@Immutable
data class PlayerSpectrumSettings(
    val enabled: Boolean = false,
    val style: PlayerSpectrumStyle = PlayerSpectrumStyle.FLUID_RIBBON,
    val placement: PlayerSpectrumPlacement = PlayerSpectrumPlacement.BOTTOM,
    val intensity: Float = 0.82f,
    val peakHold: Boolean = true,
    val beatPulse: Boolean = true,
    val glowEnabled: Boolean = true,
)

object PlayerSpectrumPrefs {
    const val MIN_INTENSITY = 0.35f
    const val MAX_INTENSITY = 1.0f

    private val ENABLED = booleanPreferencesKey("enabled")
    private val STYLE = stringPreferencesKey("style")
    private val PLACEMENT = stringPreferencesKey("placement")
    private val INTENSITY = floatPreferencesKey("intensity")
    private val PEAK_HOLD = booleanPreferencesKey("peak_hold")
    private val BEAT_PULSE = booleanPreferencesKey("beat_pulse")
    private val GLOW = booleanPreferencesKey("glow")

    fun clampIntensity(value: Float): Float =
        if (value.isFinite()) value.coerceIn(MIN_INTENSITY, MAX_INTENSITY) else 0.82f

    fun flow(context: Context): Flow<PlayerSpectrumSettings> =
        context.applicationContext.playerSpectrumDataStore.data.map { p ->
            PlayerSpectrumSettings(
                enabled = p[ENABLED] ?: false,
                style = PlayerSpectrumStyle.fromStorage(p[STYLE]),
                placement = PlayerSpectrumPlacement.fromStorage(p[PLACEMENT]),
                intensity = clampIntensity(p[INTENSITY] ?: 0.82f),
                peakHold = p[PEAK_HOLD] ?: true,
                beatPulse = p[BEAT_PULSE] ?: true,
                glowEnabled = p[GLOW] ?: true,
            )
        }

    suspend fun setEnabled(context: Context, enabled: Boolean) {
        context.applicationContext.playerSpectrumDataStore.edit { it[ENABLED] = enabled }
    }

    suspend fun setStyle(context: Context, style: PlayerSpectrumStyle) {
        context.applicationContext.playerSpectrumDataStore.edit { it[STYLE] = style.id }
    }

    suspend fun setPlacement(context: Context, placement: PlayerSpectrumPlacement) {
        context.applicationContext.playerSpectrumDataStore.edit { it[PLACEMENT] = placement.id }
    }

    suspend fun setIntensity(context: Context, value: Float) {
        context.applicationContext.playerSpectrumDataStore.edit { it[INTENSITY] = clampIntensity(value) }
    }

    suspend fun setPeakHold(context: Context, enabled: Boolean) {
        context.applicationContext.playerSpectrumDataStore.edit { it[PEAK_HOLD] = enabled }
    }

    suspend fun setBeatPulse(context: Context, enabled: Boolean) {
        context.applicationContext.playerSpectrumDataStore.edit { it[BEAT_PULSE] = enabled }
    }

    suspend fun setGlowEnabled(context: Context, enabled: Boolean) {
        context.applicationContext.playerSpectrumDataStore.edit { it[GLOW] = enabled }
    }
}

@Composable
fun rememberPlayerSpectrumSettings(): PlayerSpectrumSettings {
    val context = LocalContext.current
    val flow = remember(context) { PlayerSpectrumPrefs.flow(context) }
    val settings by flow.collectAsStateWithLifecycle(initialValue = PlayerSpectrumSettings())
    return settings
}
