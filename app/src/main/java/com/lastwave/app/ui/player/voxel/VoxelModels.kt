package com.lastwave.app.ui.player.voxel

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.lastwave.app.data.lyrics.LyricLine
import com.lastwave.app.data.lyrics.LyricSyllable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject

/**
 * VoxelWall world/scene collections mirroring the desktop catalog.
 */
enum class VoxelCollection(val label: String) {
    CORE("Core"),
    AFTERGLOW("Afterglow"),
    ATMOSPHERE("Atmosphere"),
}

/**
 * 14 handcrafted real-time audio-reactive scenes across Core, Afterglow, and
 * Atmosphere collections. Rendered with pure Android [android.graphics.Canvas]
 * so the exact same code powers the in-app player, Studio preview, Home/Lock
 * Live Wallpaper, and MP4 loop exporter on API 24+.
 */
enum class VoxelScene(
    val id: String,
    val displayName: String,
    val subtitle: String,
    val collection: VoxelCollection,
    val defaultPrimary: Int,
    val defaultSecondary: Int,
    val defaultGlow: Int,
    val defaultBackground: Int,
) {
    // ── Core (6) ────────────────────────────────────────────────────────────
    INFINITE_TUNNEL(
        id = "infinite_tunnel",
        displayName = "Infinite Tunnel",
        subtitle = "Rotating perspective frames synced to kick & bass",
        collection = VoxelCollection.CORE,
        defaultPrimary = 0xFF7C5CFF.toInt(),
        defaultSecondary = 0xFF00D4FF.toInt(),
        defaultGlow = 0xFFB09BFF.toInt(),
        defaultBackground = 0xFF070712.toInt(),
    ),
    SPIKE_FIELD(
        id = "spike_field",
        displayName = "Spike Field",
        subtitle = "Harmonic audio spikes driven by bass & mid energy",
        collection = VoxelCollection.CORE,
        defaultPrimary = 0xFFFF4F8B.toInt(),
        defaultSecondary = 0xFFFF9A3C.toInt(),
        defaultGlow = 0xFFFF82B2.toInt(),
        defaultBackground = 0xFF0B0610.toInt(),
    ),
    ORBITAL_HALO(
        id = "orbital_halo",
        displayName = "Orbital Halo",
        subtitle = "Deforming harmonic rings pulsing around the core",
        collection = VoxelCollection.CORE,
        defaultPrimary = 0xFF00D4FF.toInt(),
        defaultSecondary = 0xFF6366F1.toInt(),
        defaultGlow = 0xFF7CE8FF.toInt(),
        defaultBackground = 0xFF040914.toInt(),
    ),
    VOXEL_CITY(
        id = "voxel_city",
        displayName = "Voxel City",
        subtitle = "Neon skyline towers rising and glowing with the beat",
        collection = VoxelCollection.CORE,
        defaultPrimary = 0xFF38EF7D.toInt(),
        defaultSecondary = 0xFF11998E.toInt(),
        defaultGlow = 0xFF8EF7B2.toInt(),
        defaultBackground = 0xFF050E0B.toInt(),
    ),
    CRYSTAL_RESONANCE(
        id = "crystal_resonance",
        displayName = "Crystal Resonance",
        subtitle = "Concentric rotating prismatic shells radiating shockwaves",
        collection = VoxelCollection.CORE,
        defaultPrimary = 0xFFA78BFA.toInt(),
        defaultSecondary = 0xFFF472B6.toInt(),
        defaultGlow = 0xFFD8CBFF.toInt(),
        defaultBackground = 0xFF090612.toInt(),
    ),
    STORM_EYE(
        id = "storm_eye",
        displayName = "Storm Eye",
        subtitle = "Swirling vortex particles accelerated by low frequencies",
        collection = VoxelCollection.CORE,
        defaultPrimary = 0xFFF59E0B.toInt(),
        defaultSecondary = 0xFFEF4444.toInt(),
        defaultGlow = 0xFFFCD34D.toInt(),
        defaultBackground = 0xFF100804.toInt(),
    ),

    // ── Afterglow collection (5) ────────────────────────────────────────────
    NEON_BACKLIGHT(
        id = "neon_backlight",
        displayName = "Neon Backlight",
        subtitle = "Dual backlit synth horizon bars glowing against mist",
        collection = VoxelCollection.AFTERGLOW,
        defaultPrimary = 0xFFFF2E93.toInt(),
        defaultSecondary = 0xFF00F0FF.toInt(),
        defaultGlow = 0xFFFF8EC6.toInt(),
        defaultBackground = 0xFF080414.toInt(),
    ),
    REDLINE_BURNOUT(
        id = "redline_burnout",
        displayName = "Redline Burnout",
        subtitle = "High-speed streak trails & crimson tachometer arcs",
        collection = VoxelCollection.AFTERGLOW,
        defaultPrimary = 0xFFFF3B30.toInt(),
        defaultSecondary = 0xFFFF9500.toInt(),
        defaultGlow = 0xFFFFB4A9.toInt(),
        defaultBackground = 0xFF140504.toInt(),
    ),
    JET_VAPOR(
        id = "jet_vapor",
        displayName = "Jet Vapor",
        subtitle = "Supersonic condensation ribbons carving through clouds",
        collection = VoxelCollection.AFTERGLOW,
        defaultPrimary = 0xFF38BDF8.toInt(),
        defaultSecondary = 0xFFE2E8F0.toInt(),
        defaultGlow = 0xFFBAE6FD.toInt(),
        defaultBackground = 0xFF07111F.toInt(),
    ),
    CINDER_RIDER(
        id = "cinder_rider",
        displayName = "Cinder Rider",
        subtitle = "Rising ember drift waves fanned by sub-bass kicks",
        collection = VoxelCollection.AFTERGLOW,
        defaultPrimary = 0xFFFF6B35.toInt(),
        defaultSecondary = 0xFFB91C1C.toInt(),
        defaultGlow = 0xFFFDBA74.toInt(),
        defaultBackground = 0xFF120605.toInt(),
    ),
    SNOW_GLOBE(
        id = "snow_globe",
        displayName = "Christmas Snow Globe",
        subtitle = "Shimmering drifting snow dome pulsing warmly on beats",
        collection = VoxelCollection.AFTERGLOW,
        defaultPrimary = 0xFF93C5FD.toInt(),
        defaultSecondary = 0xFFFDE68A.toInt(),
        defaultGlow = 0xFFFFFFFF.toInt(),
        defaultBackground = 0xFF061322.toInt(),
    ),

    // ── Atmosphere (3) ──────────────────────────────────────────────────────
    AURORA_DRIFT(
        id = "aurora_drift",
        displayName = "Aurora Drift",
        subtitle = "Layered polar curtains rippling slowly to mids & highs",
        collection = VoxelCollection.ATMOSPHERE,
        defaultPrimary = 0xFF34D399.toInt(),
        defaultSecondary = 0xFF818CF8.toInt(),
        defaultGlow = 0xFFA7F3D0.toInt(),
        defaultBackground = 0xFF030B14.toInt(),
    ),
    SOLAR_LATTICE(
        id = "solar_lattice",
        displayName = "Solar Lattice",
        subtitle = "Glowing isometric mesh rippling outward from bass hits",
        collection = VoxelCollection.ATMOSPHERE,
        defaultPrimary = 0xFFFBBF24.toInt(),
        defaultSecondary = 0xFFF97316.toInt(),
        defaultGlow = 0xFFFEF08A.toInt(),
        defaultBackground = 0xFF120902.toInt(),
    ),
    DEEP_PULSE(
        id = "deep_pulse",
        displayName = "Deep Pulse",
        subtitle = "Minimal expanding sonar ripples for calm focus listening",
        collection = VoxelCollection.ATMOSPHERE,
        defaultPrimary = 0xFF60A5FA.toInt(),
        defaultSecondary = 0xFF2DD4BF.toInt(),
        defaultGlow = 0xFFBFDBFE.toInt(),
        defaultBackground = 0xFF020812.toInt(),
    );

    fun defaultPalette(): VoxelPalette = VoxelPalette(
        primary = defaultPrimary,
        secondary = defaultSecondary,
        glow = defaultGlow,
        background = defaultBackground,
    )

    companion object {
        fun fromId(id: String?): VoxelScene =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: INFINITE_TUNNEL
    }
}

enum class VoxelVerseCategory(val label: String) {
    EDITORIAL("Editorial"),
    MOTION("Motion"),
    GEOMETRIC("Geometric"),
    ATMOSPHERIC("Atmospheric"),
}

/**
 * All 23 reusable VoxelVerse animated typography templates.
 */
enum class VoxelVerseTemplate(
    val id: String,
    val displayName: String,
    val subtitle: String,
    val category: VoxelVerseCategory,
) {
    // Featured / Editorial (6)
    HIGHLIGHTER("highlighter", "Highlighter", "Word-by-word highlighter sweep across printed text", VoxelVerseCategory.EDITORIAL),
    STORYBOARD("storyboard", "Storyboard", "Cinema-panel captions with crisp framing", VoxelVerseCategory.EDITORIAL),
    TYPEWRITER("typewriter", "Typewriter", "Progressive character reveal with blinking cursor", VoxelVerseCategory.EDITORIAL),
    MINIMAL_FLOAT("minimal_float", "Minimal Float", "Clean airy typography floating without chrome", VoxelVerseCategory.EDITORIAL),
    FILMSTRIP("filmstrip", "Filmstrip", "Perforated cinema strip carrying each verse", VoxelVerseCategory.EDITORIAL),
    MONOLITH("monolith", "Monolith", "Heavy slab display title anchored for maximum punch", VoxelVerseCategory.EDITORIAL),

    // Motion (6)
    ELASTIC_TYPE("elastic_type", "Elastic Type", "Springy bass-synced scale bounce on active words", VoxelVerseCategory.MOTION),
    BOLD_CLUSTER("bold_cluster", "Bold Cluster", "Stacked punchy word blocks bursting on the beat", VoxelVerseCategory.MOTION),
    WAVE_RIBBON("wave_ribbon", "Wave Ribbon", "Rolling sinusoidal offset sweeping across words", VoxelVerseCategory.MOTION),
    PULSE_BANNER("pulse_banner", "Pulse Banner", "Full-width ticker glow pulsing with kick energy", VoxelVerseCategory.MOTION),
    ECHO_CHAMBER("echo_chamber", "Echo Chamber", "Trailing faded duplicate lines receding behind focus", VoxelVerseCategory.MOTION),
    LAYERED_ECHO("layered_echo", "Layered Echo", "Chromatic offset ghost layers behind main text", VoxelVerseCategory.MOTION),

    // Geometric (5)
    KINETIC_GRID("kinetic_grid", "Kinetic Grid", "Words snapped inside a living matrix grid", VoxelVerseCategory.GEOMETRIC),
    SPLIT_HORIZON("split_horizon", "Split Horizon", "Symmetrical divider splitting lead and next lines", VoxelVerseCategory.GEOMETRIC),
    PRISM_STACK("prism_stack", "Prism Stack", "Angled translucent cards stepped in depth", VoxelVerseCategory.GEOMETRIC),
    GLASS_CAPTION("glass_caption", "Glass Caption", "Frosted glass pill with thin luminous rim", VoxelVerseCategory.GEOMETRIC),
    VINYL_SPIN("vinyl_spin", "Vinyl Spin", "Spinning micro-disc emblem synced beside lyrics", VoxelVerseCategory.GEOMETRIC),

    // Atmospheric (6)
    IRIS("iris", "Iris", "Soft aperture ring focusing on the current line", VoxelVerseCategory.ATMOSPHERIC),
    CONSTELLATION("constellation", "Constellation", "Rotating celestial eye, starfield & lyric arc", VoxelVerseCategory.ATMOSPHERIC),
    NEON_RIBBON("neon_ribbon", "Neon Ribbon", "Glowing underline bar sliding with line progress", VoxelVerseCategory.ATMOSPHERIC),
    SPOTLIGHT("spotlight", "Spotlight", "Focused radial beam illuminating active words", VoxelVerseCategory.ATMOSPHERIC),
    HORIZON_GLOW("horizon_glow", "Horizon Glow", "Warm diffused horizon bloom beneath the verse", VoxelVerseCategory.ATMOSPHERIC),
    AURORA_SCRIPT("aurora_script", "Aurora Script", "Flowing italic script tinted in shifting spectrum", VoxelVerseCategory.ATMOSPHERIC);

    companion object {
        fun fromId(id: String?): VoxelVerseTemplate =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: HIGHLIGHTER
    }
}

enum class VoxelLockScreenMode(val id: String, val label: String) {
    MIRROR("mirror", "Mirror Scene"),
    ENERGY_SAVER("eco", "Energy Saver"),
    PAUSE("pause", "Pause on Lock");

    companion object {
        fun fromId(id: String?): VoxelLockScreenMode =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: ENERGY_SAVER
    }
}

enum class VoxelColorMode(val id: String, val label: String) {
    WALLPAPER_SYNC("wallpaper", "VoxelWall Sync"),
    ALBUM_ART("album", "Album Art"),
    MANUAL("manual", "Manual Palette");

    companion object {
        fun fromId(id: String?): VoxelColorMode =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: WALLPAPER_SYNC
    }
}

enum class VoxelRotationScope(val id: String, val label: String) {
    PINNED_ONLY("pinned", "Pinned Only"),
    ALL_STYLES("all", "All 23 Styles");

    companion object {
        fun fromId(id: String?): VoxelRotationScope =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: ALL_STYLES
    }
}

enum class VoxelRotationTrigger(val id: String, val label: String) {
    INTERVAL("interval", "By Interval"),
    ON_TRACK_CHANGE("track", "On Track Change");

    companion object {
        fun fromId(id: String?): VoxelRotationTrigger =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: INTERVAL
    }
}

enum class VoxelFontFamily(val id: String, val label: String) {
    SANS("sans", "Sans"),
    SERIF("serif", "Serif"),
    MONO("mono", "Mono"),
    CURSIVE("cursive", "Script");

    companion object {
        fun fromId(id: String?): VoxelFontFamily =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: SANS
    }
}

enum class VoxelHorizontalAlign(val id: String, val label: String) {
    LEFT("left", "Left"),
    CENTER("center", "Center"),
    RIGHT("right", "Right");

    companion object {
        fun fromId(id: String?): VoxelHorizontalAlign =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: CENTER
    }
}

enum class VoxelLyricsNetwork(val id: String, val label: String) {
    AUTO("auto", "Auto"),
    LRCLIB("lrclib", "LRCLIB"),
    BETTER_LYRICS("better", "BetterLyrics"),
    APPLE_MUSIC("apple", "Apple Music"),
    SPOTIFY("spotify", "Spotify"),
    LYRICS_PLUS("lyricsplus", "LyricsPlus"),
    NETEASE("netease", "NetEase"),
    KUGOU("kugou", "Kugou"),
    GENIUS("genius", "Genius"),
    YOUTUBE("youtube", "YouTube");

    companion object {
        fun fromId(id: String?): VoxelLyricsNetwork =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: AUTO
    }
}

@Immutable
data class VoxelPalette(
    val primary: Int,
    val secondary: Int,
    val glow: Int,
    val background: Int,
    val text: Int = 0xFFFFFFFF.toInt(),
) {
    val primaryColor: Color get() = Color(primary)
    val secondaryColor: Color get() = Color(secondary)
    val glowColor: Color get() = Color(glow)
    val backgroundColor: Color get() = Color(background)
    val textColor: Color get() = Color(text)

    companion object {
        fun fromAlbumAccent(accent: Color, base: VoxelPalette): VoxelPalette {
            val argb = accent.toArgb()
            val blendedGlow = android.graphics.Color.rgb(
                ((android.graphics.Color.red(argb) * 0.7f + 255 * 0.3f).toInt()).coerceIn(0, 255),
                ((android.graphics.Color.green(argb) * 0.7f + 255 * 0.3f).toInt()).coerceIn(0, 255),
                ((android.graphics.Color.blue(argb) * 0.7f + 255 * 0.3f).toInt()).coerceIn(0, 255),
            )
            return base.copy(primary = argb, glow = blendedGlow)
        }
    }
}

@Immutable
data class VoxelSavedPalette(
    val id: Int,
    val name: String,
    val text: Int,
    val highlight: Int,
    val supporting: Int,
    val background: Int,
) {
    fun toVoxelPalette(): VoxelPalette = VoxelPalette(
        primary = highlight,
        secondary = supporting,
        glow = highlight,
        background = background,
        text = text,
    )

    companion object {
        fun defaults(): List<VoxelSavedPalette> = listOf(
            VoxelSavedPalette(0, "Violet Pulse", 0xFFFFFFFF.toInt(), 0xFF7C5CFF.toInt(), 0xFF00D4FF.toInt(), 0xFF090714.toInt()),
            VoxelSavedPalette(1, "Sunset Flare", 0xFFFFF7ED.toInt(), 0xFFFF5E62.toInt(), 0xFFFF9966.toInt(), 0xFF160708.toInt()),
            VoxelSavedPalette(2, "Emerald Mist", 0xFFECFDF5.toInt(), 0xFF34D399.toInt(), 0xFF0EA5E9.toInt(), 0xFF04100D.toInt()),
            VoxelSavedPalette(3, "Amber Vinyl", 0xFFFFFBEB.toInt(), 0xFFF59E0B.toInt(), 0xFFEA580C.toInt(), 0xFF140C03.toInt()),
            VoxelSavedPalette(4, "Arctic Glass", 0xFFF0F9FF.toInt(), 0xFF38BDF8.toInt(), 0xFFA5B4FC.toInt(), 0xFF060E18.toInt()),
            VoxelSavedPalette(5, "Rose Noir", 0xFFFFF1F2.toInt(), 0xFFF43F5E.toInt(), 0xFFC084FC.toInt(), 0xFF12060B.toInt()),
        )
    }
}

@Immutable
data class VoxelReactivity(
    val bassGain: Float = 0.85f,
    val beatPunch: Float = 0.75f,
    val volumeScale: Float = 0.80f,
    val speed: Float = 1.0f,
    val energySaver: Boolean = false,
    val shareColorsWithVerse: Boolean = true,
    val albumGlow: Boolean = true,
)

@Immutable
data class VoxelVerseTypography(
    val fontFamily: VoxelFontFamily = VoxelFontFamily.SANS,
    val fontWeightLevel: Int = 700, // 400, 500, 600, 700, 800
    val fontSizeSp: Float = 19f,
    val horizontalAlign: VoxelHorizontalAlign = VoxelHorizontalAlign.CENTER,
    val horizontalOffsetDp: Float = 0f,
    val verticalOffsetDp: Float = 0f,
    val motionIntensity: Float = 1.0f,
    val readabilityScrim: Float = 0.35f,
)

@Immutable
data class VoxelTrackTiming(
    val offsetMs: Long = 0L,
    val wordSpeed: Float = 1.0f,
)

@Immutable
data class VoxelExportConfig(
    val durationSeconds: Int = 6,
    val highRes1080p: Boolean = false,
    val folderName: String = "LastWave",
    val recordLive: Boolean = false,
)

@Immutable
data class VoxelStudioState(
    val enabledInPlayer: Boolean = false,
    val scene: VoxelScene = VoxelScene.INFINITE_TUNNEL,
    val sceneReactivityMap: Map<String, VoxelReactivity> = emptyMap(),
    val globalReactivity: VoxelReactivity = VoxelReactivity(),
    val autoBatterySaver: Boolean = true,
    val lockScreenMode: VoxelLockScreenMode = VoxelLockScreenMode.ENERGY_SAVER,
    val pinnedSceneIds: List<String> = listOf(VoxelScene.INFINITE_TUNNEL.id, VoxelScene.ORBITAL_HALO.id),

    val verseTemplate: VoxelVerseTemplate = VoxelVerseTemplate.HIGHLIGHTER,
    val pinnedVerseStyleIds: List<String> = listOf(
        VoxelVerseTemplate.HIGHLIGHTER.id,
        VoxelVerseTemplate.STORYBOARD.id,
        VoxelVerseTemplate.IRIS.id,
        VoxelVerseTemplate.CONSTELLATION.id,
    ),
    val autoRotateVerseStyles: Boolean = false,
    val rotateIntervalSeconds: Int = 25,
    val rotationScope: VoxelRotationScope = VoxelRotationScope.PINNED_ONLY,
    val rotationTrigger: VoxelRotationTrigger = VoxelRotationTrigger.INTERVAL,
    val colorMode: VoxelColorMode = VoxelColorMode.WALLPAPER_SYNC,
    val savedPalettes: List<VoxelSavedPalette> = VoxelSavedPalette.defaults(),
    val selectedPaletteId: Int = 0,
    val typography: VoxelVerseTypography = VoxelVerseTypography(),
    val lyricsNetwork: VoxelLyricsNetwork = VoxelLyricsNetwork.AUTO,

    val exportConfig: VoxelExportConfig = VoxelExportConfig(),
    val floatingOverlayEnabled: Boolean = false,
    val trackTitle: String = "",
    val trackArtist: String = "",
    val trackKey: String = "",
    val isPlaying: Boolean = false,
    val livePositionMs: Long = 0L,
    val activeLyricLine: String = "",
    val previousLyricLine: String = "",
    val nextLyricLine: String = "",
    val activeLineProgress: Float = 0.5f,
    val activeWords: List<LyricSyllable> = emptyList(),
    val customAlbumAccentArgb: Int? = null,

    val importedSubtitleLabel: String? = null,
    val importedLines: List<LyricLine> = emptyList(),
    val trackTimings: Map<String, VoxelTrackTiming> = emptyMap(),
) {
    val reactivity: VoxelReactivity
        get() = sceneReactivityMap[scene.id] ?: globalReactivity

    val activeTrackTiming: VoxelTrackTiming
        get() = trackTimings[trackKey] ?: VoxelTrackTiming()

    val selectedManualPalette: VoxelSavedPalette
        get() = savedPalettes.firstOrNull { it.id == selectedPaletteId } ?: savedPalettes.first()

    val importedSubtitleCount: Int get() = importedLines.size

    fun effectivePalette(): VoxelPalette {
        val scenePalette = scene.defaultPalette()
        val accent = customAlbumAccentArgb
        return when (colorMode) {
            VoxelColorMode.MANUAL -> selectedManualPalette.toVoxelPalette()
            VoxelColorMode.ALBUM_ART -> if (accent != null) {
                VoxelPalette.fromAlbumAccent(Color(accent), scenePalette)
            } else {
                scenePalette
            }
            VoxelColorMode.WALLPAPER_SYNC -> {
                if (reactivity.albumGlow && accent != null) {
                    VoxelPalette.fromAlbumAccent(Color(accent), scenePalette)
                } else {
                    scenePalette
                }
            }
        }
    }

    fun rotationPool(): List<VoxelVerseTemplate> {
        if (rotationScope == VoxelRotationScope.ALL_STYLES) return VoxelVerseTemplate.entries
        val pinned = pinnedVerseStyleIds.mapNotNull { id ->
            VoxelVerseTemplate.entries.firstOrNull { it.id == id }
        }
        return pinned.ifEmpty { VoxelVerseTemplate.entries }
    }
}

/**
 * Shared real-time store bridging Compose UI, [VoxelWallpaperService],
 * [VoxelVerseFloatingService], and [VoxelVideoExporter].
 */
object VoxelStudioStore {
    private const val PREFS_NAME = "voxel_studio_prefs"
    private const val KEY_STATE_JSON = "voxel_state_v2"

    private val _state = MutableStateFlow(VoxelStudioState())
    val state: StateFlow<VoxelStudioState> = _state.asStateFlow()

    @Volatile
    private var prefs: SharedPreferences? = null

    fun init(context: Context) {
        if (prefs != null) return
        val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs = sp
        val raw = sp.getString(KEY_STATE_JSON, null)
        if (!raw.isNullOrBlank()) {
            runCatching { decodePersistedState(raw) }.onSuccess { restored ->
                _state.value = restored
            }
        }
    }

    private fun persist() {
        val json = encodePersistedState(_state.value)
        prefs?.edit()?.putString(KEY_STATE_JSON, json)?.apply()
    }

    fun setEnabledInPlayer(enabled: Boolean) {
        _state.update { it.copy(enabledInPlayer = enabled) }
        persist()
    }

    fun selectScene(scene: VoxelScene) {
        _state.update { it.copy(scene = scene) }
        persist()
    }

    fun togglePinScene(scene: VoxelScene) {
        _state.update { st ->
            val next = if (st.pinnedSceneIds.contains(scene.id)) {
                st.pinnedSceneIds - scene.id
            } else {
                st.pinnedSceneIds + scene.id
            }
            st.copy(pinnedSceneIds = next)
        }
        persist()
    }

    fun movePinnedScene(sceneId: String, delta: Int) {
        _state.update { st ->
            val list = st.pinnedSceneIds.toMutableList()
            val idx = list.indexOf(sceneId)
            val target = idx + delta
            if (idx < 0 || target !in list.indices) return@update st
            val item = list.removeAt(idx)
            list.add(target, item)
            st.copy(pinnedSceneIds = list)
        }
        persist()
    }

    fun updateReactivity(transform: (VoxelReactivity) -> VoxelReactivity) {
        _state.update { st ->
            val updated = transform(st.reactivity).let { r ->
                r.copy(
                    bassGain = r.bassGain.coerceIn(0f, 1.5f),
                    beatPunch = r.beatPunch.coerceIn(0f, 1.5f),
                    volumeScale = r.volumeScale.coerceIn(0f, 1.5f),
                    speed = r.speed.coerceIn(0.25f, 2.5f),
                )
            }
            st.copy(
                globalReactivity = updated,
                sceneReactivityMap = st.sceneReactivityMap + (st.scene.id to updated),
            )
        }
        persist()
    }

    fun resetActiveSceneReactivity() {
        _state.update { st ->
            st.copy(sceneReactivityMap = st.sceneReactivityMap - st.scene.id)
        }
        persist()
    }

    fun setAutoBatterySaver(enabled: Boolean) {
        _state.update { it.copy(autoBatterySaver = enabled) }
        persist()
    }

    fun setLockScreenMode(mode: VoxelLockScreenMode) {
        _state.update { it.copy(lockScreenMode = mode) }
        persist()
    }

    fun selectVerseTemplate(template: VoxelVerseTemplate) {
        _state.update { it.copy(verseTemplate = template) }
        persist()
    }

    fun stepVerseTemplate(delta: Int) {
        _state.update { st ->
            val pool = st.rotationPool()
            val idx = pool.indexOf(st.verseTemplate).coerceAtLeast(0)
            val nextIdx = (idx + delta + pool.size) % pool.size
            st.copy(verseTemplate = pool[nextIdx])
        }
        persist()
    }

    fun togglePinVerseStyle(template: VoxelVerseTemplate) {
        _state.update { st ->
            val next = if (st.pinnedVerseStyleIds.contains(template.id)) {
                st.pinnedVerseStyleIds - template.id
            } else {
                st.pinnedVerseStyleIds + template.id
            }
            st.copy(pinnedVerseStyleIds = next)
        }
        persist()
    }

    fun setAutoRotate(
        enabled: Boolean,
        intervalSeconds: Int = _state.value.rotateIntervalSeconds,
        scope: VoxelRotationScope = _state.value.rotationScope,
        trigger: VoxelRotationTrigger = _state.value.rotationTrigger,
    ) {
        _state.update {
            it.copy(
                autoRotateVerseStyles = enabled,
                rotateIntervalSeconds = intervalSeconds.coerceIn(5, 180),
                rotationScope = scope,
                rotationTrigger = trigger,
            )
        }
        persist()
    }

    fun setColorMode(mode: VoxelColorMode) {
        _state.update { it.copy(colorMode = mode) }
        persist()
    }

    fun selectManualPalette(id: Int) {
        _state.update { it.copy(selectedPaletteId = id, colorMode = VoxelColorMode.MANUAL) }
        persist()
    }

    fun updateSavedPalette(palette: VoxelSavedPalette) {
        _state.update { st ->
            st.copy(savedPalettes = st.savedPalettes.map { if (it.id == palette.id) palette else it })
        }
        persist()
    }

    fun updateTypography(transform: (VoxelVerseTypography) -> VoxelVerseTypography) {
        _state.update { st ->
            val t = transform(st.typography)
            st.copy(
                typography = t.copy(
                    fontSizeSp = t.fontSizeSp.coerceIn(12f, 34f),
                    horizontalOffsetDp = t.horizontalOffsetDp.coerceIn(-120f, 120f),
                    verticalOffsetDp = t.verticalOffsetDp.coerceIn(-140f, 140f),
                    motionIntensity = t.motionIntensity.coerceIn(0f, 1.5f),
                    readabilityScrim = t.readabilityScrim.coerceIn(0f, 1f),
                ),
            )
        }
        persist()
    }

    fun setLyricsNetwork(network: VoxelLyricsNetwork) {
        _state.update { it.copy(lyricsNetwork = network) }
        persist()
    }

    fun updateExportConfig(transform: (VoxelExportConfig) -> VoxelExportConfig) {
        _state.update { st ->
            val next = transform(st.exportConfig)
            st.copy(
                exportConfig = next.copy(
                    durationSeconds = next.durationSeconds.coerceIn(3, 30),
                    folderName = next.folderName.trim().ifEmpty { "LastWave" }.take(32),
                ),
            )
        }
        persist()
    }

    fun setFloatingOverlayEnabled(enabled: Boolean) {
        _state.update { it.copy(floatingOverlayEnabled = enabled) }
    }

    fun updateNowPlaying(
        title: String,
        artist: String,
        isPlaying: Boolean,
        albumAccentArgb: Int? = _state.value.customAlbumAccentArgb,
    ) {
        val key = trackKeyFor(title, artist)
        _state.update { st ->
            val trackChanged = key.isNotBlank() && st.trackKey.isNotBlank() && key != st.trackKey
            val nextTemplate = if (
                trackChanged &&
                st.autoRotateVerseStyles &&
                st.rotationTrigger == VoxelRotationTrigger.ON_TRACK_CHANGE
            ) {
                val pool = st.rotationPool()
                val idx = pool.indexOf(st.verseTemplate).coerceAtLeast(0)
                pool[(idx + 1) % pool.size]
            } else {
                st.verseTemplate
            }
            st.copy(
                trackTitle = title,
                trackArtist = artist,
                trackKey = key,
                isPlaying = isPlaying,
                customAlbumAccentArgb = albumAccentArgb,
                verseTemplate = nextTemplate,
            )
        }
    }

    fun updateLiveLyrics(
        previous: String,
        current: String,
        next: String,
        lineProgress: Float = 0.5f,
        positionMs: Long = _state.value.livePositionMs,
        words: List<LyricSyllable> = emptyList(),
    ) {
        _state.update {
            it.copy(
                previousLyricLine = previous,
                activeLyricLine = current,
                nextLyricLine = next,
                activeLineProgress = lineProgress.coerceIn(0f, 1f),
                livePositionMs = positionMs,
                activeWords = words,
            )
        }
    }

    fun setImportedLyrics(label: String, lines: List<LyricLine>) {
        val first = lines.getOrNull(0)
        val second = lines.getOrNull(1)
        _state.update {
            it.copy(
                importedSubtitleLabel = label,
                importedLines = lines,
                previousLyricLine = "",
                activeLyricLine = first?.text.orEmpty(),
                nextLyricLine = second?.text.orEmpty(),
                activeWords = first?.syllables.orEmpty(),
            )
        }
    }

    fun clearImportedLyrics() {
        _state.update { it.copy(importedSubtitleLabel = null, importedLines = emptyList()) }
    }

    fun setTrackTiming(offsetMs: Long, wordSpeed: Float) {
        val key = _state.value.trackKey.ifBlank { "__default__" }
        _state.update { st ->
            st.copy(
                trackTimings = st.trackTimings + (
                    key to VoxelTrackTiming(
                        offsetMs = offsetMs.coerceIn(-5_000L, 5_000L),
                        wordSpeed = wordSpeed.coerceIn(0.5f, 2.0f),
                    )
                ),
            )
        }
        persist()
    }

    fun trackKeyFor(title: String, artist: String): String =
        if (title.isBlank() && artist.isBlank()) "" else "${title.trim().lowercase()}|${artist.trim().lowercase()}"

    internal fun encodePersistedState(st: VoxelStudioState): String {
        val root = JSONObject()
        root.put("enabledInPlayer", st.enabledInPlayer)
        root.put("scene", st.scene.id)
        root.put("autoBatterySaver", st.autoBatterySaver)
        root.put("lockScreenMode", st.lockScreenMode.id)
        root.put("pinnedScenes", JSONArray(st.pinnedSceneIds))
        root.put("verseTemplate", st.verseTemplate.id)
        root.put("pinnedVerse", JSONArray(st.pinnedVerseStyleIds))
        root.put("autoRotate", st.autoRotateVerseStyles)
        root.put("rotateInterval", st.rotateIntervalSeconds)
        root.put("rotationScope", st.rotationScope.id)
        root.put("rotationTrigger", st.rotationTrigger.id)
        root.put("colorMode", st.colorMode.id)
        root.put("selectedPaletteId", st.selectedPaletteId)
        root.put("lyricsNetwork", st.lyricsNetwork.id)

        root.put("globalReactivity", encodeReactivity(st.globalReactivity))
        val mapObj = JSONObject()
        st.sceneReactivityMap.forEach { (k, v) -> mapObj.put(k, encodeReactivity(v)) }
        root.put("sceneReactivity", mapObj)

        val typo = JSONObject()
            .put("fontFamily", st.typography.fontFamily.id)
            .put("fontWeightLevel", st.typography.fontWeightLevel)
            .put("fontSizeSp", st.typography.fontSizeSp.toDouble())
            .put("horizontalAlign", st.typography.horizontalAlign.id)
            .put("horizontalOffsetDp", st.typography.horizontalOffsetDp.toDouble())
            .put("verticalOffsetDp", st.typography.verticalOffsetDp.toDouble())
            .put("motionIntensity", st.typography.motionIntensity.toDouble())
            .put("readabilityScrim", st.typography.readabilityScrim.toDouble())
        root.put("typography", typo)

        val exp = JSONObject()
            .put("durationSeconds", st.exportConfig.durationSeconds)
            .put("highRes1080p", st.exportConfig.highRes1080p)
            .put("folderName", st.exportConfig.folderName)
            .put("recordLive", st.exportConfig.recordLive)
        root.put("exportConfig", exp)

        val palArr = JSONArray()
        st.savedPalettes.forEach { p ->
            palArr.put(
                JSONObject()
                    .put("id", p.id)
                    .put("name", p.name)
                    .put("text", p.text)
                    .put("highlight", p.highlight)
                    .put("supporting", p.supporting)
                    .put("background", p.background),
            )
        }
        root.put("palettes", palArr)

        val timingObj = JSONObject()
        st.trackTimings.forEach { (k, v) ->
            timingObj.put(
                k,
                JSONObject().put("offsetMs", v.offsetMs).put("wordSpeed", v.wordSpeed.toDouble()),
            )
        }
        root.put("trackTimings", timingObj)
        return root.toString()
    }

    internal fun decodePersistedState(raw: String): VoxelStudioState {
        val o = JSONObject(raw)
        val base = VoxelStudioState()
        val pinnedScenes = o.optJSONArray("pinnedScenes")?.let { arr ->
            List(arr.length()) { arr.optString(it) }.filter { it.isNotBlank() }
        } ?: base.pinnedSceneIds
        val pinnedVerse = o.optJSONArray("pinnedVerse")?.let { arr ->
            List(arr.length()) { arr.optString(it) }.filter { it.isNotBlank() }
        } ?: base.pinnedVerseStyleIds
        val globalR = o.optJSONObject("globalReactivity")?.let(::decodeReactivity) ?: base.globalReactivity
        val mapR = buildMap {
            val obj = o.optJSONObject("sceneReactivity") ?: return@buildMap
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                obj.optJSONObject(k)?.let { put(k, decodeReactivity(it)) }
            }
        }
        val typo = o.optJSONObject("typography")?.let { t ->
            VoxelVerseTypography(
                fontFamily = VoxelFontFamily.fromId(t.optString("fontFamily")),
                fontWeightLevel = t.optInt("fontWeightLevel", 700),
                fontSizeSp = t.optDouble("fontSizeSp", 19.0).toFloat().coerceIn(12f, 34f),
                horizontalAlign = VoxelHorizontalAlign.fromId(t.optString("horizontalAlign")),
                horizontalOffsetDp = t.optDouble("horizontalOffsetDp", 0.0).toFloat().coerceIn(-120f, 120f),
                verticalOffsetDp = t.optDouble("verticalOffsetDp", 0.0).toFloat().coerceIn(-140f, 140f),
                motionIntensity = t.optDouble("motionIntensity", 1.0).toFloat().coerceIn(0f, 1.5f),
                readabilityScrim = t.optDouble("readabilityScrim", 0.35).toFloat().coerceIn(0f, 1f),
            )
        } ?: base.typography
        val exp = o.optJSONObject("exportConfig")?.let { e ->
            VoxelExportConfig(
                durationSeconds = e.optInt("durationSeconds", 6).coerceIn(3, 30),
                highRes1080p = e.optBoolean("highRes1080p", false),
                folderName = e.optString("folderName", "LastWave").ifBlank { "LastWave" },
                recordLive = e.optBoolean("recordLive", false),
            )
        } ?: base.exportConfig
        val palettes = o.optJSONArray("palettes")?.takeIf { it.length() > 0 }?.let { arr ->
            List(arr.length()) { idx ->
                val p = arr.getJSONObject(idx)
                VoxelSavedPalette(
                    id = p.optInt("id", idx),
                    name = p.optString("name", "Palette ${idx + 1}"),
                    text = p.optInt("text", 0xFFFFFFFF.toInt()),
                    highlight = p.optInt("highlight", 0xFF7C5CFF.toInt()),
                    supporting = p.optInt("supporting", 0xFF00D4FF.toInt()),
                    background = p.optInt("background", 0xFF090714.toInt()),
                )
            }
        } ?: base.savedPalettes
        val timings = buildMap {
            val obj = o.optJSONObject("trackTimings") ?: return@buildMap
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = obj.optJSONObject(k) ?: continue
                put(
                    k,
                    VoxelTrackTiming(
                        offsetMs = v.optLong("offsetMs", 0L).coerceIn(-5_000L, 5_000L),
                        wordSpeed = v.optDouble("wordSpeed", 1.0).toFloat().coerceIn(0.5f, 2.0f),
                    ),
                )
            }
        }
        return base.copy(
            enabledInPlayer = o.optBoolean("enabledInPlayer", false),
            scene = VoxelScene.fromId(o.optString("scene")),
            sceneReactivityMap = mapR,
            globalReactivity = globalR,
            autoBatterySaver = o.optBoolean("autoBatterySaver", true),
            lockScreenMode = VoxelLockScreenMode.fromId(o.optString("lockScreenMode")),
            pinnedSceneIds = pinnedScenes,
            verseTemplate = VoxelVerseTemplate.fromId(o.optString("verseTemplate")),
            pinnedVerseStyleIds = pinnedVerse,
            autoRotateVerseStyles = o.optBoolean("autoRotate", false),
            rotateIntervalSeconds = o.optInt("rotateInterval", 25).coerceIn(5, 180),
            rotationScope = VoxelRotationScope.fromId(o.optString("rotationScope")),
            rotationTrigger = VoxelRotationTrigger.fromId(o.optString("rotationTrigger")),
            colorMode = VoxelColorMode.fromId(o.optString("colorMode")),
            savedPalettes = palettes,
            selectedPaletteId = o.optInt("selectedPaletteId", 0),
            typography = typo,
            lyricsNetwork = VoxelLyricsNetwork.fromId(o.optString("lyricsNetwork")),
            exportConfig = exp,
            trackTimings = timings,
        )
    }

    private fun encodeReactivity(r: VoxelReactivity): JSONObject = JSONObject()
        .put("bassGain", r.bassGain.toDouble())
        .put("beatPunch", r.beatPunch.toDouble())
        .put("volumeScale", r.volumeScale.toDouble())
        .put("speed", r.speed.toDouble())
        .put("energySaver", r.energySaver)
        .put("shareColors", r.shareColorsWithVerse)
        .put("albumGlow", r.albumGlow)

    private fun decodeReactivity(o: JSONObject): VoxelReactivity = VoxelReactivity(
        bassGain = o.optDouble("bassGain", 0.85).toFloat().coerceIn(0f, 1.5f),
        beatPunch = o.optDouble("beatPunch", 0.75).toFloat().coerceIn(0f, 1.5f),
        volumeScale = o.optDouble("volumeScale", 0.80).toFloat().coerceIn(0f, 1.5f),
        speed = o.optDouble("speed", 1.0).toFloat().coerceIn(0.25f, 2.5f),
        energySaver = o.optBoolean("energySaver", false),
        shareColorsWithVerse = o.optBoolean("shareColors", true),
        albumGlow = o.optBoolean("albumGlow", true),
    )
}
