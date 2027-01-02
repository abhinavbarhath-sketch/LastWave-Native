package com.lastwave.app.ui.player

import com.lastwave.app.ui.theme.LocalIosTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp

/** Visual category used by the categorized lyrics style picker. */
enum class LyricsStyleCategory(val label: String) {
    LASTWAVE("LastWave"),
    NF_EASY("Easy"),
    NF_2D("2D"),
    NF_3D("3D"),
    NF_EXTREME("Extreme"),
    NF_THEME("Theme FX"),
}

enum class LyricsStyle(
    val id: String,
    val displayName: String,
    val category: LyricsStyleCategory = LyricsStyleCategory.LASTWAVE,
    val nfKey: String = "",
    val isFlashing: Boolean = false,
    val supportsEmoji: Boolean = false,
    val showInPicker: Boolean = true,
) {
    // Keep the stored IDs so existing selections stay intact.
    WAVE("default", "Wave"),
    OLD("old", "Old"),
    FLOW("flow", "Flow"),
    HALO("halo", "Halo"),
    SPRING_ELASTIC("spring_elastic", "Elastic Spring"),
    SILK_GLIDE("silk_glide", "Silk Glide"),

    // ── NetherFlow Lyrics Animations: Easy to Read (10) ────────────────────
    NF_ANIM_NFF("nf_anim_nff", "Soul (NFF)", LyricsStyleCategory.NF_EASY, "nff", supportsEmoji = true),
    NF_ANIM_SCROLL("nf_anim_scroll", "Scroll", LyricsStyleCategory.NF_EASY, "scroll", supportsEmoji = true),
    NF_ANIM_LENS("nf_anim_lens", "Lens", LyricsStyleCategory.NF_EASY, "lens"),
    NF_ANIM_POP("nf_anim_pop", "Pop", LyricsStyleCategory.NF_EASY, "pop", supportsEmoji = true),
    NF_ANIM_DRIFT("nf_anim_drift", "Drift", LyricsStyleCategory.NF_EASY, "drift"),
    NF_ANIM_WALL("nf_anim_wall", "Wall", LyricsStyleCategory.NF_EASY, "wall"),
    NF_ANIM_ECHO("nf_anim_echo", "Echo", LyricsStyleCategory.NF_EASY, "echo", supportsEmoji = true),
    NF_ANIM_SMEAR("nf_anim_smear", "Smear", LyricsStyleCategory.NF_EASY, "smear"),
    NF_ANIM_GLITCH("nf_anim_glitch", "Glitch", LyricsStyleCategory.NF_EASY, "glitch"),
    NF_ANIM_STRETCH("nf_anim_stretch", "Stretch", LyricsStyleCategory.NF_EASY, "stretch"),

    // ── NetherFlow Lyrics Animations: 2D Shapes (4) ────────────────────────
    NF_ANIM_WAVE("nf_anim_wave", "Sine Wave", LyricsStyleCategory.NF_2D, "wave"),
    NF_ANIM_SPIRAL("nf_anim_spiral", "Spiral", LyricsStyleCategory.NF_2D, "spiral"),
    NF_ANIM_SHATTER("nf_anim_shatter", "Shatter", LyricsStyleCategory.NF_2D, "shatter"),
    NF_ANIM_FIREWORKS("nf_anim_fireworks", "Fireworks", LyricsStyleCategory.NF_2D, "fireworks"),

    // ── NetherFlow Lyrics Animations: 3D Shapes (12) ───────────────────────
    NF_ANIM_SWARM("nf_anim_swarm", "Swarm", LyricsStyleCategory.NF_3D, "swarm"),
    NF_ANIM_BLACK_HOLE("nf_anim_black_hole", "Black Hole", LyricsStyleCategory.NF_3D, "black_hole"),
    NF_ANIM_CYLINDER("nf_anim_cylinder", "Cylinder", LyricsStyleCategory.NF_3D, "cylinder"),
    NF_ANIM_GLOBE("nf_anim_globe", "Globe", LyricsStyleCategory.NF_3D, "globe"),
    NF_ANIM_HELIX("nf_anim_helix", "Helix", LyricsStyleCategory.NF_3D, "helix"),
    NF_ANIM_DNA("nf_anim_dna", "DNA", LyricsStyleCategory.NF_3D, "dna"),
    NF_ANIM_TORNADO("nf_anim_tornado", "Tornado", LyricsStyleCategory.NF_3D, "tornado"),
    NF_ANIM_RIBBON("nf_anim_ribbon", "Ribbon", LyricsStyleCategory.NF_3D, "ribbon"),
    NF_ANIM_ORBIT("nf_anim_orbit", "Orbit", LyricsStyleCategory.NF_3D, "orbit"),
    NF_ANIM_ATOM("nf_anim_atom", "Atom", LyricsStyleCategory.NF_3D, "atom"),
    NF_ANIM_TUNNEL("nf_anim_tunnel", "Tunnel", LyricsStyleCategory.NF_3D, "tunnel"),
    NF_ANIM_CUBE("nf_anim_cube", "Cube", LyricsStyleCategory.NF_3D, "cube"),

    // ── NetherFlow Extreme Kinetic Looks: Mixed + 52 Core + 7 Theme ────────
    NF_EXT_MIXED("nf_ext_mixed", "Mixed", LyricsStyleCategory.NF_EXTREME, "mixed", supportsEmoji = true),
    NF_EXT_SLAM("nf_ext_slam", "Slam", LyricsStyleCategory.NF_EXTREME, "slam", supportsEmoji = true),
    NF_EXT_ECHO("nf_ext_echo", "Echo", LyricsStyleCategory.NF_EXTREME, "echo", supportsEmoji = true, showInPicker = false),
    NF_EXT_SKETCH("nf_ext_sketch", "Sketch", LyricsStyleCategory.NF_EXTREME, "sketch", supportsEmoji = true),
    NF_EXT_MARKER("nf_ext_marker", "Marker", LyricsStyleCategory.NF_EXTREME, "marker", supportsEmoji = true),
    NF_EXT_FLOOR("nf_ext_floor", "Floor", LyricsStyleCategory.NF_EXTREME, "floor", supportsEmoji = true),
    NF_EXT_TRACK("nf_ext_track", "VHS", LyricsStyleCategory.NF_EXTREME, "track", supportsEmoji = true),
    NF_EXT_TYPEWRITER("nf_ext_typewriter", "Typewriter", LyricsStyleCategory.NF_EXTREME, "typewriter"),
    NF_EXT_DROP("nf_ext_drop", "Drop", LyricsStyleCategory.NF_EXTREME, "drop", supportsEmoji = true),
    NF_EXT_DECODE("nf_ext_decode", "Decode", LyricsStyleCategory.NF_EXTREME, "decode"),
    NF_EXT_DEPTH("nf_ext_depth", "Depth", LyricsStyleCategory.NF_EXTREME, "depth", supportsEmoji = true),
    NF_EXT_EXTRUDE("nf_ext_extrude", "3D", LyricsStyleCategory.NF_EXTREME, "extrude", supportsEmoji = true),
    NF_EXT_SPLIT("nf_ext_split", "Split", LyricsStyleCategory.NF_EXTREME, "split", supportsEmoji = true),
    NF_EXT_CHROME("nf_ext_chrome", "Chrome", LyricsStyleCategory.NF_EXTREME, "chrome", supportsEmoji = true),
    NF_EXT_NEON("nf_ext_neon", "Neon", LyricsStyleCategory.NF_EXTREME, "neon", supportsEmoji = true),
    NF_EXT_STACK("nf_ext_stack", "Editorial", LyricsStyleCategory.NF_EXTREME, "stack"),
    NF_EXT_HIGHLIGHTER("nf_ext_highlighter", "Highlighter", LyricsStyleCategory.NF_EXTREME, "highlighter"),
    NF_EXT_RIPPLE("nf_ext_ripple", "Ripple", LyricsStyleCategory.NF_EXTREME, "ripple", supportsEmoji = true),
    NF_EXT_STROBE("nf_ext_strobe", "Strobe", LyricsStyleCategory.NF_EXTREME, "strobe", isFlashing = true, supportsEmoji = true),
    NF_EXT_CUBE("nf_ext_cube", "Cube", LyricsStyleCategory.NF_EXTREME, "cube", supportsEmoji = true, showInPicker = false),
    NF_EXT_FLAP("nf_ext_flap", "Split-flap", LyricsStyleCategory.NF_EXTREME, "flap"),
    NF_EXT_FLIP("nf_ext_flip", "Flip", LyricsStyleCategory.NF_EXTREME, "flip", supportsEmoji = true),
    NF_EXT_TUNNEL("nf_ext_tunnel", "Tunnel", LyricsStyleCategory.NF_EXTREME, "tunnel", supportsEmoji = true, showInPicker = false),
    NF_EXT_SCRIPT("nf_ext_script", "Handwriting", LyricsStyleCategory.NF_EXTREME, "script", supportsEmoji = true),
    NF_EXT_STICKER("nf_ext_sticker", "Sticker", LyricsStyleCategory.NF_EXTREME, "sticker", supportsEmoji = true),
    NF_EXT_ARCADE("nf_ext_arcade", "Arcade", LyricsStyleCategory.NF_EXTREME, "arcade", supportsEmoji = true),
    NF_EXT_GRAFFITI("nf_ext_graffiti", "Graffiti", LyricsStyleCategory.NF_EXTREME, "graffiti", supportsEmoji = true),
    NF_EXT_COLLAGE("nf_ext_collage", "Collage", LyricsStyleCategory.NF_EXTREME, "collage", supportsEmoji = true),
    NF_EXT_RING("nf_ext_ring", "Ring", LyricsStyleCategory.NF_EXTREME, "ring", supportsEmoji = true),
    NF_EXT_SLICE("nf_ext_slice", "Slice", LyricsStyleCategory.NF_EXTREME, "slice", supportsEmoji = true),
    NF_EXT_FOCUS("nf_ext_focus", "Focus", LyricsStyleCategory.NF_EXTREME, "focus", supportsEmoji = true),
    NF_EXT_KARAOKE("nf_ext_karaoke", "Karaoke", LyricsStyleCategory.NF_EXTREME, "karaoke", supportsEmoji = true),
    NF_EXT_SPOTLIGHT("nf_ext_spotlight", "Spotlight", LyricsStyleCategory.NF_EXTREME, "spotlight", supportsEmoji = true),
    NF_EXT_MIRROR("nf_ext_mirror", "Mirror", LyricsStyleCategory.NF_EXTREME, "mirror", supportsEmoji = true),
    NF_EXT_JELLY("nf_ext_jelly", "Jelly", LyricsStyleCategory.NF_EXTREME, "jelly", supportsEmoji = true),
    NF_EXT_CAPTIONS("nf_ext_captions", "Captions", LyricsStyleCategory.NF_EXTREME, "captions", supportsEmoji = true),
    NF_EXT_GLASS("nf_ext_glass", "Music app", LyricsStyleCategory.NF_EXTREME, "glass"),
    NF_EXT_COVERFILL("nf_ext_coverfill", "Cover cut-out", LyricsStyleCategory.NF_EXTREME, "coverfill", supportsEmoji = true),
    NF_EXT_OUTLINE("nf_ext_outline", "Outline", LyricsStyleCategory.NF_EXTREME, "outline", supportsEmoji = true),
    NF_EXT_DREAMY("nf_ext_dreamy", "Dreamy", LyricsStyleCategory.NF_EXTREME, "dreamy", supportsEmoji = true),
    NF_EXT_VELOCITY("nf_ext_velocity", "Velocity", LyricsStyleCategory.NF_EXTREME, "velocity", supportsEmoji = true),
    NF_EXT_SHATTER("nf_ext_shatter", "Shatter", LyricsStyleCategory.NF_EXTREME, "shatter", supportsEmoji = true, showInPicker = false),
    NF_EXT_DUST("nf_ext_dust", "Particles", LyricsStyleCategory.NF_EXTREME, "dust", supportsEmoji = true),
    NF_EXT_FONTMIX("nf_ext_fontmix", "Font mix", LyricsStyleCategory.NF_EXTREME, "fontmix", supportsEmoji = true),
    NF_EXT_CINEMA("nf_ext_cinema", "Cinematic", LyricsStyleCategory.NF_EXTREME, "cinema"),
    NF_EXT_SLOT("nf_ext_slot", "Slot machine", LyricsStyleCategory.NF_EXTREME, "slot", supportsEmoji = true),
    NF_EXT_TEXTS("nf_ext_texts", "Texts", LyricsStyleCategory.NF_EXTREME, "texts", supportsEmoji = true),
    NF_EXT_LABEL("nf_ext_label", "Label maker", LyricsStyleCategory.NF_EXTREME, "label", supportsEmoji = true),
    NF_EXT_HOLO("nf_ext_holo", "Holographic", LyricsStyleCategory.NF_EXTREME, "holo", supportsEmoji = true),
    NF_EXT_LIQUID("nf_ext_liquid", "Liquid", LyricsStyleCategory.NF_EXTREME, "liquid", supportsEmoji = true),
    NF_EXT_SWIRL("nf_ext_swirl", "Swirl", LyricsStyleCategory.NF_EXTREME, "swirl", supportsEmoji = true),
    NF_EXT_STORY("nf_ext_story", "Story text", LyricsStyleCategory.NF_EXTREME, "story", supportsEmoji = true),
    NF_EXT_ACID("nf_ext_acid", "Acid green", LyricsStyleCategory.NF_EXTREME, "acid"),

    // ── NetherFlow Theme Looks (7) ─────────────────────────────────────────
    NF_THEME_DOODLE("nf_theme_doodle", "Doodle", LyricsStyleCategory.NF_THEME, "doodle", supportsEmoji = true),
    NF_THEME_COMIC("nf_theme_comic", "Comic", LyricsStyleCategory.NF_THEME, "comic", supportsEmoji = true),
    NF_THEME_BLOCKS("nf_theme_blocks", "Blocks", LyricsStyleCategory.NF_THEME, "blocks", supportsEmoji = true),
    NF_THEME_TACTICAL("nf_theme_tactical", "Tactical", LyricsStyleCategory.NF_THEME, "tactical"),
    NF_THEME_KILLFEED("nf_theme_killfeed", "Kill feed", LyricsStyleCategory.NF_THEME, "killfeed"),
    NF_THEME_SPEED("nf_theme_speed", "Speed", LyricsStyleCategory.NF_THEME, "speed", supportsEmoji = true),
    NF_THEME_PRISM("nf_theme_prism", "Prism", LyricsStyleCategory.NF_THEME, "prism", supportsEmoji = true),
    ;

    val isExtreme: Boolean
        get() = category == LyricsStyleCategory.NF_EXTREME || category == LyricsStyleCategory.NF_THEME

    val isNetherAnim: Boolean
        get() = category == LyricsStyleCategory.NF_EASY || category == LyricsStyleCategory.NF_2D || category == LyricsStyleCategory.NF_3D

    val isNetherFlow: Boolean
        get() = isExtreme || isNetherAnim

    companion object {
        /** Deduplicated list displayed in the style picker (88 unique styles; legacy duplicate IDs still resolve via [fromId]). */
        val pickerEntries: List<LyricsStyle> by lazy { entries.filter { it.showInPicker } }

        fun fromId(id: String?): LyricsStyle {
            val match = entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: return WAVE
            // Redirect legacy duplicate Extreme IDs to their canonical refined style so pickers stay unified.
            return when (match) {
                NF_EXT_ECHO -> NF_ANIM_ECHO
                NF_EXT_SHATTER -> NF_ANIM_SHATTER
                NF_EXT_TUNNEL -> NF_ANIM_TUNNEL
                NF_EXT_CUBE -> NF_ANIM_CUBE
                else -> match
            }
        }
    }
}

/**
 * Declarative visual specification for a lyrics theme.
 * All style-specific presentation logic lives here.
 */
data class LyricsThemeSpec(
    // ── Opacity hierarchy ──────────────────────────────────────────────────
    /** Alpha of the currently active line (1.0 = fully opaque). */
    val activeLineAlpha: Float = 1.0f,
    /** Alpha of lines BEFORE the active line (previous lines). */
    val previousLineAlpha: Float = 0.5f,
    /** Alpha of lines AFTER the active line (future lines). */
    val futureLineAlpha: Float = 0.65f,
    /** Per-distance alpha falloff for future lines (index 0 = distance 1). */
    val futureAlphaFalloff: List<Float> = listOf(0.65f, 0.45f, 0.30f),

    // ── Blur ───────────────────────────────────────────────────────────────
    /** Apply Gaussian blur to previous lines. */
    val blurPreviousLines: Boolean = false,
    /** Blur radius in pixels for previous lines. */
    val blurRadiusPx: Float = 18f,
    /** Apply blur to future lines. */
    val blurFutureLines: Boolean = false,
    /** Per-distance blur falloff for future lines (index 0 = distance 1). */
    val futureBlurFalloffPx: List<Float> = emptyList(),

    // ── Scale ──────────────────────────────────────────────────────────────
    /** Scale factor for the active line. 1.0 = no scale change. */
    val activeLineScale: Float = 1.0f,
    /** Scale factor per-distance falloff (index 0 = distance 1). */
    val inactiveScaleFalloff: List<Float> = listOf(0.97f, 0.94f, 0.92f),
    /** Use spring physics for scale transitions instead of tween. */
    val useSpringForScale: Boolean = true,
    /** Whether to scale vertical layout height with animatedScale to eliminate empty gaps on shrunk lines. */
    val collapseInactiveLineHeight: Boolean = false,

    // ── Typography ─────────────────────────────────────────────────────────
    /** Font family. If null, uses app/system default. */
    val fontFamily: FontFamily? = null,
    /** Font weight for the active line. */
    val activeFontWeight: FontWeight = FontWeight.Bold,
    /** Font weight for inactive lines. */
    val inactiveFontWeight: FontWeight = FontWeight.Bold,
    /** Line height multiplier (relative to fontSize). */
    val lineHeightMultiplier: Float = 1.20f,
    /** Font size multiplier to scale text for specific themes. */
    val fontSizeMultiplier: Float = 1.0f,
    /** Font size multiplier for sub-lines (translation/romanization) relative to parent line font size. */
    val subLineScaleMultiplier: Float? = null,
    /** Custom letter spacing override for lyrics text in this theme. If null, default spacing (-0.6.sp) is used. */
    val letterSpacing: TextUnit? = null,

    // ── Word sync ──────────────────────────────────────────────────────────
    /** Enable soft glow on the currently active word. */
    val glowActiveWord: Boolean = false,
    /** Glow radius in px when glowActiveWord = true. */
    val wordGlowRadiusPx: Float = 16f,
    /** Active line blur glow radius in px. Set to 0f to completely disable line-level glow. */
    val activeLineGlowRadiusPx: Float = 0f,
    /** Alpha of future (not-yet-sung) words within the active line. */
    val futureWordAlpha: Float = 0.35f,
    /** Alpha of past (already-sung) words within the active line. */
    val passedWordAlpha: Float = 1.0f,
    /** Use the expressive accent color for the active word's glow instead of white. */
    val useAccentForWordGlow: Boolean = false,
    /** Base alpha for the active word glow. */
    val activeWordGlowAlpha: Float = 0.75f,
    /** Theme-specific accent color override. If null, default accent is used. */
    val themeAccentColor: Color? = null,
    /** Whether the line immediately after the active line should be tinted with accent color. */
    val tintNextLineWithAccent: Boolean = false,
    /** Whether the active line should use a left-to-right progress fill animation. */
    val activeLineProgressFill: Boolean = false,
    /** Enable Apple Music-style vertical word lift effect on active words. */
    val wordLiftEffect: Boolean = false,
    /** Enable wobble transform animation on active words (Flow style). */
    val wordWobbleEffect: Boolean = false,
    /** Enable vertical word glide animation on active words (Halo style). */
    val wordGlideEffect: Boolean = false,
    /** Selective glow bloom: full white glow for words >= 5 chars, faint for shorter (Flow style). */
    val selectiveLongWordGlow: Boolean = false,
    /** Apply subtle dark drop shadow on inactive/dim text runs (Flow style). */
    val inactiveTextDropShadow: Boolean = false,
    /** Render translated lyrics at smaller font size (Halo style). */
    val smallerTranslatedSize: Boolean = false,

    // ── Romanized / Translated ─────────────────────────────────────────────
    /** Font style for the romanized/translated text. If null, uses default. */
    val romanizedFontStyle: FontStyle? = null,
    /** Alpha for the romanized text. */
    val romanizedTextAlpha: Float = 0.5f,
    /** Background container alpha for romanized text. 0.0f = no background. */
    val romanizedBackgroundAlpha: Float = 0.0f,
    /** Alpha for the translated text. */
    val translatedTextAlpha: Float = 0.5f,

    // ── Loader ─────────────────────────────────────────────────────────────
    /** Enable vertical floating animation for the music note loader. */
    val loaderUseFloatAnim: Boolean = false,
    /** Enable scale breathing animation for the music note loader. */
    val loaderUseScaleAnim: Boolean = false,
    /** Enable opacity breathing animation for the music note loader. */
    val loaderUseOpacityPulse: Boolean = false,
    /** Enable 3000ms breathing pulse animation for the music note loader (Flow style). */
    val loaderUseBreathingPulse: Boolean = false,
    /** Base glow radius for the music note loader in pixels. */
    val loaderGlowRadiusPx: Float = 0f,
    /** Theme-specific accent color override for the loader's glow. */
    val loaderGlowColorOverride: Color? = null,
    /** Whether to draw the loader as a hollow outline instead of a filled shape. */
    val loaderDrawOutline: Boolean = false,

    // ── Scroll ─────────────────────────────────────────────────────────────
    /** Lookahead (ms) added to currentPositionMs for the auto-scroll target
     *  index. The horizontal syllable sweep still uses the real position. */
    val scrollLookaheadMs: Long = 0L,
    /** Vertical anchor fraction: active line sits this far from the top of
     *  the viewport (0.0 = very top, 0.5 = center). Null = use default. */
    val scrollAnchorFraction: Float? = null,
    /** Auto-scroll animation duration (ms). Null = use default band. */
    val scrollDurationMs: Float? = null,
    /** Auto-scroll easing. Null = use default LYRIC_EASE. */
    val scrollEasing: Easing? = null,

    // ── Transitions ────────────────────────────────────────────────────────
    /** Duration (ms) for opacity/blur transitions on inactive lines. */
    val transitionDurationMs: Int = 420,
    /** Duration (ms) for alpha transition when a line becomes previous. */
    val previousAlphaDurationMs: Int? = null,
    /** Duration (ms) for blur transition when a line becomes previous. */
    val previousBlurDurationMs: Int? = null,
    /** Duration (ms) for scale transition. */
    val scaleDurationMs: Int? = null,
    /** Custom easing for scale transitions. Null = use transitionEasing. */
    val scaleEasing: Easing? = null,
    /** Delay (ms) before blur/opacity transition starts. */
    val transitionDelayMs: Int = 0,
    /** Easing for blur/alpha transitions. */
    val transitionEasing: Easing = FastOutSlowInEasing,
)

private val FlowEasing = CubicBezierEasing(0.25f, 0.1f, 0.25f, 1.0f)
private val FlowScaleEasing = CubicBezierEasing(0.0f, 0.0f, 0.2f, 1.0f)

@Composable
internal fun LyricsStyle.rememberPlayerSpec(): LyricsThemeSpec {
    val ios = LocalIosTheme.current
    return remember(this, ios) {
        val base = toThemeSpec()
        if (!ios || this != LyricsStyle.WAVE) base else base.copy(
            previousLineAlpha = 0.44f,
            futureLineAlpha = 0.52f,
            futureAlphaFalloff = listOf(0.52f, 0.40f, 0.30f, 0.22f),
            blurPreviousLines = true,
            blurRadiusPx = 3.2f,
            blurFutureLines = true,
            futureBlurFalloffPx = listOf(0.6f, 1.6f, 2.6f, 3.6f),
            inactiveScaleFalloff = listOf(0.97f, 0.94f, 0.92f),
            fontSizeMultiplier = 0.84f,
            lineHeightMultiplier = 1.32f,
            letterSpacing = 0.sp,
            glowActiveWord = false,
            activeLineGlowRadiusPx = 0f,
            scrollAnchorFraction = 0.32f,
        )
    }
}

fun LyricsStyle.toThemeSpec(): LyricsThemeSpec = when (this) {
    LyricsStyle.WAVE -> LyricsThemeSpec(
        activeLineAlpha = 1.0f,
        previousLineAlpha = 0.36f,
        futureLineAlpha = 0.44f,
        futureAlphaFalloff = listOf(0.44f, 0.32f, 0.22f, 0.14f),
        blurPreviousLines = true,
        blurRadiusPx = 5.0f,
        blurFutureLines = true,
        futureBlurFalloffPx = listOf(0.8f, 2.0f, 3.4f, 4.8f),
        activeLineScale = 1.02f,
        inactiveScaleFalloff = listOf(0.95f, 0.92f, 0.90f),
        useSpringForScale = true,
        fontFamily = null,
        activeFontWeight = FontWeight.Bold,
        inactiveFontWeight = FontWeight.SemiBold,
        lineHeightMultiplier = 1.32f,
        fontSizeMultiplier = 1.0f,
        glowActiveWord = true,
        wordGlowRadiusPx = 11f,
        activeLineGlowRadiusPx = 10f,
        futureWordAlpha = 0.36f,
        activeWordGlowAlpha = 0.48f,
        wordLiftEffect = true,
        loaderDrawOutline = false,
        scrollAnchorFraction = 0.32f,
        transitionDurationMs = 420,
        transitionEasing = FastOutSlowInEasing,
    )

    LyricsStyle.SPRING_ELASTIC -> LyricsThemeSpec(
        activeLineAlpha = 1.0f,
        previousLineAlpha = 0.38f,
        futureLineAlpha = 0.46f,
        futureAlphaFalloff = listOf(0.46f, 0.34f, 0.24f, 0.16f),
        blurPreviousLines = true,
        blurRadiusPx = 4.0f,
        blurFutureLines = true,
        futureBlurFalloffPx = listOf(0.6f, 1.8f, 3.0f, 4.2f),
        activeLineScale = 1.05f,
        inactiveScaleFalloff = listOf(0.94f, 0.91f, 0.89f),
        useSpringForScale = true,
        fontFamily = null,
        activeFontWeight = FontWeight.ExtraBold,
        inactiveFontWeight = FontWeight.SemiBold,
        lineHeightMultiplier = 1.34f,
        fontSizeMultiplier = 1.0f,
        glowActiveWord = true,
        wordGlowRadiusPx = 12f,
        activeLineGlowRadiusPx = 12f,
        futureWordAlpha = 0.36f,
        activeWordGlowAlpha = 0.50f,
        wordLiftEffect = true,
        loaderDrawOutline = false,
        scrollAnchorFraction = 0.32f,
        transitionDurationMs = 480,
        transitionEasing = FastOutSlowInEasing,
    )

    LyricsStyle.SILK_GLIDE -> LyricsThemeSpec(
        activeLineAlpha = 1.0f,
        previousLineAlpha = 0.36f,
        futureLineAlpha = 0.46f,
        futureAlphaFalloff = listOf(0.46f, 0.33f, 0.22f, 0.14f),
        blurPreviousLines = true,
        blurRadiusPx = 3.5f,
        blurFutureLines = true,
        futureBlurFalloffPx = listOf(0.8f, 1.8f, 2.8f, 4.0f),
        activeLineScale = 1.02f,
        inactiveScaleFalloff = listOf(0.96f, 0.94f, 0.92f),
        useSpringForScale = false,
        fontFamily = null,
        activeFontWeight = FontWeight.Bold,
        inactiveFontWeight = FontWeight.Medium,
        lineHeightMultiplier = 1.34f,
        fontSizeMultiplier = 1.0f,
        glowActiveWord = false,
        activeLineGlowRadiusPx = 0f,
        futureWordAlpha = 0.36f,
        wordLiftEffect = false,
        loaderDrawOutline = false,
        scrollAnchorFraction = 0.34f,
        transitionDurationMs = 520,
        transitionEasing = FlowEasing,
    )

    LyricsStyle.OLD -> com.lastwave.app.ui.player.oldlyrics.oldLyricsTypography()

    LyricsStyle.FLOW -> LyricsThemeSpec(
        activeLineAlpha = 1.0f,
        previousLineAlpha = 0.32f,
        futureLineAlpha = 0.48f,
        futureAlphaFalloff = listOf(0.48f, 0.36f, 0.26f),
        blurPreviousLines = true,
        blurRadiusPx = 6.0f,
        blurFutureLines = false,
        activeLineScale = 1.0f,
        inactiveScaleFalloff = listOf(0.86f, 0.82f, 0.78f),
        useSpringForScale = false,
        scaleDurationMs = 300,
        scaleEasing = FlowScaleEasing,
        collapseInactiveLineHeight = true,
        activeFontWeight = FontWeight.Bold,
        inactiveFontWeight = FontWeight.SemiBold,
        lineHeightMultiplier = 1.36f,
        fontSizeMultiplier = 1.0f,
        subLineScaleMultiplier = 0.60f,
        glowActiveWord = false,
        selectiveLongWordGlow = false,
        activeLineGlowRadiusPx = 10f,
        wordWobbleEffect = true,
        futureWordAlpha = 0.38f,
        passedWordAlpha = 1.0f,
        useAccentForWordGlow = false,
        activeWordGlowAlpha = 0.46f,
        inactiveTextDropShadow = true,
        romanizedTextAlpha = 0.5f,
        romanizedBackgroundAlpha = 0.0f,
        translatedTextAlpha = 0.5f,
        themeAccentColor = null,
        loaderUseBreathingPulse = true,
        loaderUseFloatAnim = false,
        loaderUseOpacityPulse = false,
        loaderGlowRadiusPx = 0f,
        scrollLookaheadMs = 600L,
        scrollAnchorFraction = 0.36f,
        scrollDurationMs = 400f,
        scrollEasing = FastOutSlowInEasing,
        transitionDurationMs = 300,
        transitionDelayMs = 0,
        transitionEasing = FlowEasing,
    )

    LyricsStyle.HALO -> LyricsThemeSpec(
        activeLineAlpha = 1.0f,
        previousLineAlpha = 0.22f,
        futureLineAlpha = 0.28f,
        futureAlphaFalloff = listOf(0.28f, 0.20f, 0.14f),
        blurPreviousLines = true,
        blurRadiusPx = 4.6f,
        blurFutureLines = true,
        futureBlurFalloffPx = listOf(1.6f, 2.8f, 4.2f, 5.6f, 7.0f, 8.2f),
        activeLineScale = 1.02f,
        inactiveScaleFalloff = listOf(0.93f, 0.90f),
        useSpringForScale = false,
        scaleDurationMs = 600,
        fontFamily = null,
        activeFontWeight = FontWeight.Bold,
        inactiveFontWeight = FontWeight.SemiBold,
        lineHeightMultiplier = 1.38f,
        fontSizeMultiplier = 1.04f,
        letterSpacing = (-0.5).sp,
        glowActiveWord = false,
        wordGlowRadiusPx = 0f,
        activeLineGlowRadiusPx = 10f,
        futureWordAlpha = 0.30f,
        passedWordAlpha = 1.0f,
        useAccentForWordGlow = false,
        wordLiftEffect = false,
        wordGlideEffect = true,
        romanizedTextAlpha = 0.32f,
        romanizedBackgroundAlpha = 0.0f,
        translatedTextAlpha = 0.32f,
        smallerTranslatedSize = true,
        themeAccentColor = null,
        tintNextLineWithAccent = false,
        activeLineProgressFill = false,
        loaderUseScaleAnim = true,
        loaderGlowRadiusPx = 0f,
        scrollLookaheadMs = 600L,
        scrollAnchorFraction = 0.36f,
        scrollDurationMs = 400f,
        scrollEasing = FastOutSlowInEasing,
        transitionDurationMs = 500,
        previousAlphaDurationMs = 900,
        previousBlurDurationMs = 250,
        transitionDelayMs = 0,
        transitionEasing = FastOutSlowInEasing,
    )

    else -> LyricsThemeSpec()
}
