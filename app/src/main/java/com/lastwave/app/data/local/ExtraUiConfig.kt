package com.lastwave.app.data.local

import kotlinx.serialization.Serializable

/**
 * Versioned, opt-in configuration for Track B (10 Extra UI & Appearance Options).
 * Extends LastWave's existing ThemePrefs & HomeSection without duplicating them.
 * Factory defaults keep the app 100% identical to v5.4.0.35.
 */
@Serializable
data class ExtraUiConfig(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,

    // --- B1: Home Screen Widget Studio ---
    val widgetOpacity: Float = 0.92f, // 0.1..1.0
    val widgetBlurTint: Boolean = true,
    val widgetCornerRadiusDp: Int = 24, // 0..36
    val widgetFontStyle: WidgetFontStyle = WidgetFontStyle.SYSTEM,
    val widgetFontWeightBold: Boolean = false,
    val widgetShadowDepth: Float = 0.4f, // 0.0..1.0
    val widgetIconStyle: WidgetIconStyle = WidgetIconStyle.FILLED,
    val widgetLayoutPreset: WidgetLayoutPreset = WidgetLayoutPreset.DEFAULT_4X2,

    // --- B2: List / Library Background Tuning ---
    val listBackgroundMode: ListBackgroundMode = ListBackgroundMode.NONE,
    val listBackgroundCustomUri: String? = null,
    val listBackgroundBlur: Float = 0.65f, // 0.0..1.0
    val listBackgroundDetails: Float = 0.5f, // 0.0..1.0 (scrim/contrast preservation)
    val listBackgroundIntensity: Float = 0.35f, // 0.0..0.85
    val listBackgroundSaturation: Float = 1.0f, // 0.0..1.5

    // --- B3: Favorite Playlists Pinning (Issue #426) ---
    val favoritePlaylistIds: List<String> = emptyList(),
    val showFavoritePlaylistsSection: Boolean = false,

    // --- B4: Full-Screen Custom Lockscreen Player ---
    val customLockscreenPlayerEnabled: Boolean = false,
    val lockscreenLandscapeFriendly: Boolean = true,
    val lockscreenShowControls: Boolean = true,

    // --- B5: Unified 6-Button Action Slot Picker ---
    val actionSlotsEnabled: Boolean = false,
    val actionSlots: List<PlayerActionSlot> = DEFAULT_ACTION_SLOTS,

    // --- B6: Album Artwork Shape Masks & Fit Mode ---
    val artworkShapeMask: ArtworkShapeMask = ArtworkShapeMask.DEFAULT,
    val artworkFitMode: ArtworkFitMode = ArtworkFitMode.CROP,

    // --- B7: Per-Playlist & Per-Artist Visual Overrides ---
    val entityVisualOverridesEnabled: Boolean = false,

    // --- B8: Active Track-Row & Queue State Visuals ---
    val activeTrackIndicator: ActiveTrackIndicator = ActiveTrackIndicator.NONE,
    val dimPlayedQueueItems: Boolean = false,
    val dimUnavailableTracks: Boolean = true,

    // --- B9: Codec & Status Badge Styling ---
    val badgeStyle: BadgeVisualStyle = BadgeVisualStyle.COLOR_CODED,
    val badgePlacement: BadgePlacement = BadgePlacement.SUBTITLE_INLINE,

    // --- B10: Header Collapse, System Bars, Scrollbars & TV/Keyboard Focus ---
    val headerCollapseMode: HeaderCollapseMode = HeaderCollapseMode.COLLAPSING,
    val nowPlayingStatusBarMode: NowPlayingStatusBarMode = NowPlayingStatusBarMode.TRANSPARENT,
    val customScrollbarStyle: ScrollbarStyle = ScrollbarStyle.DEFAULT,
    val highContrastFocusRingsEnabled: Boolean = false,
) {
    /** Clamps numeric sliders and enforces slot caps on decode. */
    fun clamped(): ExtraUiConfig = copy(
        schemaVersion = CURRENT_SCHEMA_VERSION,
        widgetOpacity = widgetOpacity.coerceIn(0.1f, 1.0f),
        widgetCornerRadiusDp = widgetCornerRadiusDp.coerceIn(0, 36),
        widgetShadowDepth = widgetShadowDepth.coerceIn(0.0f, 1.0f),
        listBackgroundBlur = listBackgroundBlur.coerceIn(0.0f, 1.0f),
        listBackgroundDetails = listBackgroundDetails.coerceIn(0.0f, 1.0f),
        listBackgroundIntensity = listBackgroundIntensity.coerceIn(0.0f, 0.85f),
        listBackgroundSaturation = listBackgroundSaturation.coerceIn(0.0f, 1.5f),
        favoritePlaylistIds = favoritePlaylistIds.distinct().take(MAX_FAVORITE_PLAYLISTS),
        actionSlots = actionSlots.distinct().take(MAX_ACTION_SLOTS).ifEmpty { DEFAULT_ACTION_SLOTS },
    )

    /** Returns a safe slice of [actionSlots] for constrained surfaces like Android Auto. */
    fun slotsForSurface(maxSlots: Int): List<PlayerActionSlot> =
        actionSlots.take(maxSlots.coerceIn(0, MAX_ACTION_SLOTS))

    companion object {
        const val CURRENT_SCHEMA_VERSION = 1
        const val MAX_ACTION_SLOTS = 6
        const val ANDROID_AUTO_MAX_CUSTOM_SLOTS = 4
        const val MAX_FAVORITE_PLAYLISTS = 24

        val DEFAULT_ACTION_SLOTS = listOf(
            PlayerActionSlot.LIKE,
            PlayerActionSlot.LYRICS,
            PlayerActionSlot.QUEUE,
            PlayerActionSlot.ADD_TO_PLAYLIST,
            PlayerActionSlot.EQ,
            PlayerActionSlot.DOWNLOAD,
        )

        val FACTORY_DEFAULT = ExtraUiConfig()
    }
}

@Serializable
enum class WidgetFontStyle { SYSTEM, APP_SANS, SERIF, MONOSPACE }

@Serializable
enum class WidgetIconStyle { FILLED, OUTLINED, MINIMAL }

@Serializable
enum class WidgetLayoutPreset { COMPACT_4X1, DEFAULT_4X2, SQUARE_2X2, LARGE_4X4, COVER_SCREEN }

@Serializable
enum class ListBackgroundMode { NONE, CURRENT_ALBUM_ART, CUSTOM_PHOTO }

@Serializable
enum class PlayerActionSlot {
    LIKE,
    RATING,
    LYRICS,
    QUEUE,
    ADD_TO_PLAYLIST,
    EQ,
    SLEEP_TIMER,
    DOWNLOAD,
}

@Serializable
enum class ArtworkShapeMask {
    DEFAULT,
    SHARP_SQUARE,
    ROUNDED_SQUARE,
    CIRCLE,
    SQUIRCLE,
    VINYL_CUTOUT,
    EXPRESSIVE_M3,
}

@Serializable
enum class ArtworkFitMode { CROP, FIT }

@Serializable
enum class ActiveTrackIndicator { NONE, MINI_EQUALIZER, ACCENT_DOT, ACCENT_BORDER }

@Serializable
enum class BadgeVisualStyle { COLOR_CODED, MONOCHROME, HIDDEN }

@Serializable
enum class BadgePlacement { SUBTITLE_INLINE, TRAILING_RIGHT }

@Serializable
enum class HeaderCollapseMode { COLLAPSING, SLIM_STATIC }

@Serializable
enum class NowPlayingStatusBarMode { TRANSPARENT, SCRIMMED, HIDDEN }

@Serializable
enum class ScrollbarStyle { DEFAULT, PILL_ACCENT, MINIMAL_THIN }
