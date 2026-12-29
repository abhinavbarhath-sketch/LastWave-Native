/*
 * Based on NetherFlow by Volodya.rua - https://github.com/volodya-rua/NetherFlow
 * GNU GPL v3 only, with additional terms (credit, name and logo): see NOTICE.
 */
package com.lastwave.app.ui.edgelight

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map

private val Context.edgeLightDataStore by preferencesDataStore(name = "netherflow_edge_prefs")

/** All 8 authentic NetherFlow edge & corner ambient lighting styles. */
enum class EdgeLightLook(val label: String, val tagline: String) {
    RIM("Rim", "Corner-hugging Gaussian rim"),
    TRACE("Trace", "Comet tracer orbiting corners"),
    AURORA("Aurora", "Swaying curtains of light"),
    GLOW("Glow", "Deep bass side wash"),
    WAVE("Wave", "Layered spectrum crest"),
    BARS("Bars", "Centered glow capsules"),
    NEON("Neon", "Electric multi-pass line"),
    SPIKES("Spikes", "Sharp gradient peaks");

    companion object {
        fun fromStorage(raw: String?): EdgeLightLook =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: RIM
    }
}

enum class EdgeLightScope(val label: String) {
    PLAYER_ONLY("Player only"),
    APP_WIDE("App-wide");

    companion object {
        fun fromStorage(raw: String?): EdgeLightScope =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: PLAYER_ONLY
    }
}

enum class EdgeLightSize(val label: String, val factor: Float) {
    SMALL("Small", 0.6f),
    MEDIUM("Medium", 1.0f),
    LARGE("Large", 1.5f),
    HUGE("Huge", 2.2f);

    companion object {
        fun fromStorage(raw: String?): EdgeLightSize =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: MEDIUM
    }
}

enum class EdgeColorMode(val label: String) {
    ARTWORK("Artwork"),
    THEME("Theme"),
    CUSTOM("Custom");

    companion object {
        fun fromStorage(raw: String?): EdgeColorMode =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: ARTWORK
    }
}

enum class RimMotion(val label: String) {
    MUSIC("Music"),
    STILL("Still");

    companion object {
        fun fromStorage(raw: String?): RimMotion =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: MUSIC
    }
}

/** Exact NetherFlow GLOWS constants: (reach, washStrength, coreStrength). */
enum class RimGlow(val label: String, val reach: Float, val wash: Float, val core: Float) {
    SOFT("Soft", 0.65f, 0.22f, 0.80f),
    MEDIUM("Medium", 1.0f, 0.40f, 0.90f),
    BRIGHT("Bright", 1.45f, 0.62f, 1.0f);

    companion object {
        fun fromStorage(raw: String?): RimGlow =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: MEDIUM
    }
}

enum class RimMix(val label: String, val primaryShare: Float) {
    BALANCED("50/50", 0.50f),
    PRIMARY_HEAVY("70/30", 0.70f),
    SIGNATURE("85/15", 0.85f);

    companion object {
        fun fromStorage(raw: String?): RimMix =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: BALANCED
    }
}

@Immutable
data class EdgeLightingSettings(
    val enabled: Boolean = false,
    val scope: EdgeLightScope = EdgeLightScope.PLAYER_ONLY,
    val look: EdgeLightLook = EdgeLightLook.RIM,
    val size: EdgeLightSize = EdgeLightSize.MEDIUM,
    val intensity: Float = 0.88f,
    val colorMode: EdgeColorMode = EdgeColorMode.ARTWORK,
    val customPrimaryHex: String = "#7C4DFF",
    val customSecondaryHex: String = "#00E5FF",
    val rimMotion: RimMotion = RimMotion.MUSIC,
    val rimGlow: RimGlow = RimGlow.MEDIUM,
    val rimMix: RimMix = RimMix.BALANCED,
    val matchDeviceCorners: Boolean = true,
    val cutoutGlint: Boolean = true,
    val softerInLyrics: Boolean = true,
    val reactiveBeatPulse: Boolean = true,
) {
    fun customPrimaryColor(fallback: Color): Color = parseHexColor(customPrimaryHex) ?: fallback
    fun customSecondaryColor(fallback: Color): Color = parseHexColor(customSecondaryHex) ?: fallback
}

data class EdgeLightPreset(
    val id: String,
    val label: String,
    val look: EdgeLightLook,
    val size: EdgeLightSize = EdgeLightSize.MEDIUM,
    val intensity: Float = 0.88f,
    val colorMode: EdgeColorMode = EdgeColorMode.ARTWORK,
    val rimMotion: RimMotion = RimMotion.MUSIC,
    val rimGlow: RimGlow = RimGlow.MEDIUM,
    val rimMix: RimMix = RimMix.BALANCED,
    val cutoutGlint: Boolean = true,
    val reactiveBeatPulse: Boolean = true,
)

val SHOW_READY_EDGE_PRESETS: List<EdgeLightPreset> = listOf(
    EdgeLightPreset("midnight_rim", "Midnight Rim", EdgeLightLook.RIM, EdgeLightSize.MEDIUM, 0.90f, EdgeColorMode.ARTWORK, RimMotion.MUSIC, RimGlow.MEDIUM, RimMix.BALANCED),
    EdgeLightPreset("comet_trace", "Comet Trace", EdgeLightLook.TRACE, EdgeLightSize.MEDIUM, 0.95f, EdgeColorMode.ARTWORK, cutoutGlint = true),
    EdgeLightPreset("northern_lights", "Aurora Veil", EdgeLightLook.AURORA, EdgeLightSize.LARGE, 0.85f, EdgeColorMode.ARTWORK),
    EdgeLightPreset("oled_halo", "OLED Halo", EdgeLightLook.GLOW, EdgeLightSize.MEDIUM, 0.80f, EdgeColorMode.ARTWORK),
    EdgeLightPreset("studio_bars", "Studio Bars", EdgeLightLook.BARS, EdgeLightSize.MEDIUM, 0.88f, EdgeColorMode.ARTWORK),
    EdgeLightPreset("neon_pulse", "Neon Pulse", EdgeLightLook.NEON, EdgeLightSize.MEDIUM, 0.92f, EdgeColorMode.ARTWORK),
)

/** Live album-artwork accent shared from `FullPlayer` so `APP_WIDE` lighting tracks every song. */
object EdgeLightingPaletteBus {
    private val _primaryColor = MutableStateFlow<Color?>(null)
    val primaryColor: StateFlow<Color?> = _primaryColor.asStateFlow()

    fun publishArtworkPrimary(color: Color?) {
        if (_primaryColor.value != color) {
            _primaryColor.value = color
        }
    }
}

internal fun parseHexColor(raw: String?): Color? {
    val clean = raw?.trim()?.removePrefix("#") ?: return null
    if (clean.length != 6) return null
    val rgb = clean.toLongOrNull(16) ?: return null
    return Color((0xFF000000L or rgb).toInt())
}

@Composable
fun rememberEdgeLightingSettings(): EdgeLightingSettings {
    val context = LocalContext.current.applicationContext
    val flow = remember(context) { EdgeLightingPrefs.flow(context) }
    val value by flow.collectAsStateWithLifecycle(initialValue = EdgeLightingSettings())
    return value
}

object EdgeLightingPrefs {
    private val KEY_ENABLED = booleanPreferencesKey("edge_enabled")
    private val KEY_SCOPE = stringPreferencesKey("edge_scope")
    private val KEY_LOOK = stringPreferencesKey("edge_look")
    private val KEY_SIZE = stringPreferencesKey("edge_size")
    private val KEY_INTENSITY = floatPreferencesKey("edge_intensity")
    private val KEY_COLOR_MODE = stringPreferencesKey("edge_color_mode")
    private val KEY_CUSTOM_A = stringPreferencesKey("edge_custom_a")
    private val KEY_CUSTOM_B = stringPreferencesKey("edge_custom_b")
    private val KEY_RIM_MOTION = stringPreferencesKey("edge_rim_motion")
    private val KEY_RIM_GLOW = stringPreferencesKey("edge_rim_glow")
    private val KEY_RIM_MIX = stringPreferencesKey("edge_rim_mix")
    private val KEY_MATCH_CORNERS = booleanPreferencesKey("edge_match_corners")
    private val KEY_CUTOUT_GLINT = booleanPreferencesKey("edge_cutout_glint")
    private val KEY_SOFTER_LYRICS = booleanPreferencesKey("edge_softer_lyrics")
    private val KEY_BEAT_PULSE = booleanPreferencesKey("edge_beat_pulse")

    fun flow(context: Context): Flow<EdgeLightingSettings> =
        context.applicationContext.edgeLightDataStore.data.map { p ->
            EdgeLightingSettings(
                enabled = p[KEY_ENABLED] ?: false,
                scope = EdgeLightScope.fromStorage(p[KEY_SCOPE]),
                look = EdgeLightLook.fromStorage(p[KEY_LOOK]),
                size = EdgeLightSize.fromStorage(p[KEY_SIZE]),
                intensity = (p[KEY_INTENSITY] ?: 0.88f).coerceIn(0.25f, 1.0f),
                colorMode = EdgeColorMode.fromStorage(p[KEY_COLOR_MODE]),
                customPrimaryHex = p[KEY_CUSTOM_A] ?: "#7C4DFF",
                customSecondaryHex = p[KEY_CUSTOM_B] ?: "#00E5FF",
                rimMotion = RimMotion.fromStorage(p[KEY_RIM_MOTION]),
                rimGlow = RimGlow.fromStorage(p[KEY_RIM_GLOW]),
                rimMix = RimMix.fromStorage(p[KEY_RIM_MIX]),
                matchDeviceCorners = p[KEY_MATCH_CORNERS] ?: true,
                cutoutGlint = p[KEY_CUTOUT_GLINT] ?: true,
                softerInLyrics = p[KEY_SOFTER_LYRICS] ?: true,
                reactiveBeatPulse = p[KEY_BEAT_PULSE] ?: true,
            )
        }

    suspend fun update(context: Context, transform: (EdgeLightingSettings) -> EdgeLightingSettings) {
        context.applicationContext.edgeLightDataStore.edit { p ->
            val current = EdgeLightingSettings(
                enabled = p[KEY_ENABLED] ?: false,
                scope = EdgeLightScope.fromStorage(p[KEY_SCOPE]),
                look = EdgeLightLook.fromStorage(p[KEY_LOOK]),
                size = EdgeLightSize.fromStorage(p[KEY_SIZE]),
                intensity = (p[KEY_INTENSITY] ?: 0.88f).coerceIn(0.25f, 1.0f),
                colorMode = EdgeColorMode.fromStorage(p[KEY_COLOR_MODE]),
                customPrimaryHex = p[KEY_CUSTOM_A] ?: "#7C4DFF",
                customSecondaryHex = p[KEY_CUSTOM_B] ?: "#00E5FF",
                rimMotion = RimMotion.fromStorage(p[KEY_RIM_MOTION]),
                rimGlow = RimGlow.fromStorage(p[KEY_RIM_GLOW]),
                rimMix = RimMix.fromStorage(p[KEY_RIM_MIX]),
                matchDeviceCorners = p[KEY_MATCH_CORNERS] ?: true,
                cutoutGlint = p[KEY_CUTOUT_GLINT] ?: true,
                softerInLyrics = p[KEY_SOFTER_LYRICS] ?: true,
                reactiveBeatPulse = p[KEY_BEAT_PULSE] ?: true,
            )
            val next = transform(current)
            p[KEY_ENABLED] = next.enabled
            p[KEY_SCOPE] = next.scope.name
            p[KEY_LOOK] = next.look.name
            p[KEY_SIZE] = next.size.name
            p[KEY_INTENSITY] = next.intensity.coerceIn(0.25f, 1.0f)
            p[KEY_COLOR_MODE] = next.colorMode.name
            p[KEY_CUSTOM_A] = next.customPrimaryHex
            p[KEY_CUSTOM_B] = next.customSecondaryHex
            p[KEY_RIM_MOTION] = next.rimMotion.name
            p[KEY_RIM_GLOW] = next.rimGlow.name
            p[KEY_RIM_MIX] = next.rimMix.name
            p[KEY_MATCH_CORNERS] = next.matchDeviceCorners
            p[KEY_CUTOUT_GLINT] = next.cutoutGlint
            p[KEY_SOFTER_LYRICS] = next.softerInLyrics
            p[KEY_BEAT_PULSE] = next.reactiveBeatPulse
        }
    }

    suspend fun applyPreset(context: Context, preset: EdgeLightPreset) {
        update(context) {
            it.copy(
                enabled = true,
                look = preset.look,
                size = preset.size,
                intensity = preset.intensity,
                colorMode = preset.colorMode,
                rimMotion = preset.rimMotion,
                rimGlow = preset.rimGlow,
                rimMix = preset.rimMix,
                cutoutGlint = preset.cutoutGlint,
                reactiveBeatPulse = preset.reactiveBeatPulse,
            )
        }
    }

    suspend fun reset(context: Context) {
        context.applicationContext.edgeLightDataStore.edit { it.clear() }
    }
}
