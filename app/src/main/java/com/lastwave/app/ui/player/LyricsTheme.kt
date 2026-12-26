package com.lastwave.app.ui.player

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp

enum class LyricsStyle(val id: String, val displayName: String) {
    // Keep the stored ID so existing Default selections become Wave.
    WAVE("default", "Wave"),
    OLD("old", "Old"),
    FLOW("flow", "Flow"),
    HALO("halo", "Halo"),
    SPRING_ELASTIC("spring_elastic", "Elastic Spring"),
    SILK_GLIDE("silk_glide", "Silk Glide"),
    HIGHLIGHTER("highlighter", "Highlighter (VoxelVerse)"),
    STORYBOARD("storyboard", "Storyboard (VoxelVerse)"),
    TYPEWRITER("typewriter", "Typewriter (VoxelVerse)"),
    MINIMAL_FLOAT("minimal_float", "Minimal Float (VoxelVerse)"),
    FILMSTRIP("filmstrip", "Filmstrip (VoxelVerse)"),
    MONOLITH("monolith", "Monolith (VoxelVerse)"),
    ELASTIC_TYPE("elastic_type", "Elastic Type (VoxelVerse)"),
    BOLD_CLUSTER("bold_cluster", "Bold Cluster (VoxelVerse)"),
    WAVE_RIBBON("wave_ribbon", "Wave Ribbon (VoxelVerse)"),
    PULSE_BANNER("pulse_banner", "Pulse Banner (VoxelVerse)"),
    ECHO_CHAMBER("echo_chamber", "Echo Chamber (VoxelVerse)"),
    LAYERED_ECHO("layered_echo", "Layered Echo (VoxelVerse)"),
    KINETIC_GRID("kinetic_grid", "Kinetic Grid (VoxelVerse)"),
    SPLIT_HORIZON("split_horizon", "Split Horizon (VoxelVerse)"),
    PRISM_STACK("prism_stack", "Prism Stack (VoxelVerse)"),
    GLASS_CAPTION("glass_caption", "Glass Caption (VoxelVerse)"),
    VINYL_SPIN("vinyl_spin", "Vinyl Spin (VoxelVerse)"),
    IRIS("iris", "Iris (VoxelVerse)"),
    CONSTELLATION("constellation", "Constellation (VoxelVerse)"),
    NEON_RIBBON("neon_ribbon", "Neon Ribbon (VoxelVerse)"),
    SPOTLIGHT("spotlight", "Spotlight (VoxelVerse)"),
    HORIZON_GLOW("horizon_glow", "Horizon Glow (VoxelVerse)"),
    AURORA_SCRIPT("aurora_script", "Aurora Script (VoxelVerse)");

    companion object {
        fun fromId(id: String?): LyricsStyle =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: WAVE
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

fun LyricsStyle.toThemeSpec(): LyricsThemeSpec = when (this) {
    LyricsStyle.WAVE -> LyricsThemeSpec(
        activeLineAlpha = 1.0f,
        previousLineAlpha = 0.40f,
        futureLineAlpha = 0.38f,
        futureAlphaFalloff = listOf(0.38f, 0.28f, 0.20f, 0.14f),
        blurPreviousLines = true,
        blurRadiusPx = 6f,
        blurFutureLines = false,
        activeLineScale = 1.0f,
        inactiveScaleFalloff = listOf(0.94f, 0.91f, 0.88f),
        useSpringForScale = true,
        fontFamily = null,
        activeFontWeight = FontWeight.Bold,
        inactiveFontWeight = FontWeight.Bold,
        lineHeightMultiplier = 1.20f,
        fontSizeMultiplier = 1.0f,
        glowActiveWord = true,
        activeLineGlowRadiusPx = 16f,
        wordLiftEffect = false,
        loaderDrawOutline = false,
        transitionDurationMs = 420,
        transitionEasing = FastOutSlowInEasing,
    )

    LyricsStyle.SPRING_ELASTIC -> LyricsThemeSpec(
        activeLineAlpha = 1.0f,
        previousLineAlpha = 0.42f,
        futureLineAlpha = 0.45f,
        futureAlphaFalloff = listOf(0.45f, 0.32f, 0.22f, 0.15f),
        blurPreviousLines = false,
        blurFutureLines = false,
        activeLineScale = 1.06f,
        inactiveScaleFalloff = listOf(0.93f, 0.89f, 0.86f),
        useSpringForScale = true,
        fontFamily = null,
        activeFontWeight = FontWeight.ExtraBold,
        inactiveFontWeight = FontWeight.SemiBold,
        lineHeightMultiplier = 1.24f,
        fontSizeMultiplier = 1.0f,
        glowActiveWord = true,
        activeLineGlowRadiusPx = 18f,
        wordLiftEffect = true,
        loaderDrawOutline = false,
        transitionDurationMs = 480,
        transitionEasing = FastOutSlowInEasing,
    )

    LyricsStyle.SILK_GLIDE -> LyricsThemeSpec(
        activeLineAlpha = 1.0f,
        previousLineAlpha = 0.36f,
        futureLineAlpha = 0.40f,
        futureAlphaFalloff = listOf(0.40f, 0.28f, 0.18f, 0.12f),
        blurPreviousLines = true,
        blurRadiusPx = 4f,
        blurFutureLines = false,
        activeLineScale = 1.02f,
        inactiveScaleFalloff = listOf(0.96f, 0.94f, 0.92f),
        useSpringForScale = false,
        fontFamily = null,
        activeFontWeight = FontWeight.Bold,
        inactiveFontWeight = FontWeight.Medium,
        lineHeightMultiplier = 1.22f,
        fontSizeMultiplier = 1.0f,
        glowActiveWord = false,
        activeLineGlowRadiusPx = 0f,
        wordLiftEffect = false,
        loaderDrawOutline = false,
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
        inactiveScaleFalloff = listOf(0.58f, 0.54f, 0.50f),
        useSpringForScale = false,
        scaleDurationMs = 300,
        scaleEasing = FlowScaleEasing,
        collapseInactiveLineHeight = true,
        activeFontWeight = FontWeight.Bold,
        inactiveFontWeight = FontWeight.Bold,
        lineHeightMultiplier = 1.33f,
        fontSizeMultiplier = 1.0f,
        subLineScaleMultiplier = 0.60f,
        glowActiveWord = false,
        selectiveLongWordGlow = false,
        activeLineGlowRadiusPx = 16f,
        wordWobbleEffect = true,
        futureWordAlpha = 0.38f,
        passedWordAlpha = 1.0f,
        useAccentForWordGlow = false,
        activeWordGlowAlpha = 0.75f,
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
        scrollAnchorFraction = 0.45f,
        scrollDurationMs = 400f,
        scrollEasing = FastOutSlowInEasing,
        transitionDurationMs = 300,
        transitionDelayMs = 0,
        transitionEasing = FlowEasing,
    )

    LyricsStyle.HALO -> LyricsThemeSpec(
        activeLineAlpha = 1.0f,
        previousLineAlpha = 0.0f,
        futureLineAlpha = 0.20f,
        futureAlphaFalloff = listOf(0.20f),
        blurPreviousLines = true,
        blurRadiusPx = 5.0f,
        blurFutureLines = true,
        futureBlurFalloffPx = listOf(2.0f, 3.5f, 5.0f, 6.5f, 8.0f, 9.5f),
        activeLineScale = 1.0f,
        inactiveScaleFalloff = listOf(0.92f),
        useSpringForScale = false,
        scaleDurationMs = 600,
        fontFamily = null,
        activeFontWeight = FontWeight.Bold,
        inactiveFontWeight = FontWeight.Bold,
        lineHeightMultiplier = 1.38f,
        fontSizeMultiplier = 1.05f,
        letterSpacing = (-0.7).sp,
        glowActiveWord = false,
        wordGlowRadiusPx = 0f,
        activeLineGlowRadiusPx = 16f,
        futureWordAlpha = 0.20f,
        passedWordAlpha = 1.0f,
        useAccentForWordGlow = false,
        wordLiftEffect = false,
        wordGlideEffect = true,
        romanizedTextAlpha = 0.20f,
        romanizedBackgroundAlpha = 0.0f,
        translatedTextAlpha = 0.20f,
        smallerTranslatedSize = true,
        themeAccentColor = null,
        tintNextLineWithAccent = false,
        activeLineProgressFill = false,
        loaderUseScaleAnim = true,
        loaderGlowRadiusPx = 0f,
        scrollLookaheadMs = 600L,
        scrollAnchorFraction = 0.45f,
        scrollDurationMs = 400f,
        scrollEasing = FastOutSlowInEasing,
        transitionDurationMs = 500,
        previousAlphaDurationMs = 900,
        previousBlurDurationMs = 250,
        transitionDelayMs = 0,
        transitionEasing = FastOutSlowInEasing,
    )

    LyricsStyle.HIGHLIGHTER -> LyricsThemeSpec(
        activeLineAlpha = 1.0f,
        previousLineAlpha = 0.44f,
        futureLineAlpha = 0.42f,
        futureAlphaFalloff = listOf(0.42f, 0.30f, 0.20f),
        activeLineScale = 1.04f,
        inactiveScaleFalloff = listOf(0.94f, 0.90f, 0.86f),
        activeFontWeight = FontWeight.ExtraBold,
        inactiveFontWeight = FontWeight.Medium,
        glowActiveWord = true,
        useAccentForWordGlow = true,
        activeWordGlowAlpha = 0.85f,
        activeLineGlowRadiusPx = 20f,
        activeLineProgressFill = true,
        transitionDurationMs = 360,
    )

    LyricsStyle.STORYBOARD -> LyricsThemeSpec(
        activeLineAlpha = 1.0f,
        previousLineAlpha = 0.26f,
        futureLineAlpha = 0.32f,
        futureAlphaFalloff = listOf(0.32f, 0.18f, 0.10f),
        blurPreviousLines = true,
        blurRadiusPx = 8f,
        activeLineScale = 1.0f,
        inactiveScaleFalloff = listOf(0.90f, 0.86f, 0.82f),
        activeFontWeight = FontWeight.SemiBold,
        inactiveFontWeight = FontWeight.Normal,
        letterSpacing = 0.6.sp,
        lineHeightMultiplier = 1.30f,
        transitionDurationMs = 460,
    )

    LyricsStyle.IRIS -> LyricsThemeSpec(
        activeLineAlpha = 1.0f,
        previousLineAlpha = 0.30f,
        futureLineAlpha = 0.34f,
        futureAlphaFalloff = listOf(0.34f, 0.22f, 0.14f),
        blurPreviousLines = true,
        blurRadiusPx = 10f,
        blurFutureLines = true,
        futureBlurFalloffPx = listOf(3f, 6f, 9f),
        activeLineScale = 1.05f,
        fontSizeMultiplier = 1.04f,
        romanizedFontStyle = FontStyle.Italic,
        glowActiveWord = true,
        useAccentForWordGlow = true,
        activeLineGlowRadiusPx = 24f,
        transitionDurationMs = 520,
    )

    LyricsStyle.CONSTELLATION -> LyricsThemeSpec(
        activeLineAlpha = 1.0f,
        previousLineAlpha = 0.22f,
        futureLineAlpha = 0.28f,
        futureAlphaFalloff = listOf(0.28f, 0.18f, 0.12f),
        activeLineScale = 1.02f,
        activeFontWeight = FontWeight.Bold,
        inactiveFontWeight = FontWeight.Light,
        letterSpacing = 1.6.sp,
        lineHeightMultiplier = 1.42f,
        glowActiveWord = true,
        useAccentForWordGlow = true,
        activeWordGlowAlpha = 0.90f,
        activeLineGlowRadiusPx = 22f,
        wordGlideEffect = true,
        transitionDurationMs = 540,
    )

    LyricsStyle.TYPEWRITER -> LyricsThemeSpec(
        fontFamily = FontFamily.Monospace,
        activeLineAlpha = 1.0f,
        previousLineAlpha = 0.36f,
        futureLineAlpha = 0.30f,
        activeLineProgressFill = true,
        transitionDurationMs = 260,
    )

    LyricsStyle.MINIMAL_FLOAT -> LyricsThemeSpec(
        activeLineAlpha = 1.0f,
        previousLineAlpha = 0.24f,
        futureLineAlpha = 0.24f,
        activeFontWeight = FontWeight.Medium,
        inactiveFontWeight = FontWeight.Light,
        transitionDurationMs = 500,
    )

    LyricsStyle.FILMSTRIP -> LyricsThemeSpec(
        activeLineAlpha = 1.0f,
        previousLineAlpha = 0.32f,
        futureLineAlpha = 0.32f,
        blurPreviousLines = true,
        blurRadiusPx = 6f,
        letterSpacing = 0.5.sp,
        transitionDurationMs = 420,
    )

    LyricsStyle.MONOLITH -> LyricsThemeSpec(
        activeLineAlpha = 1.0f,
        previousLineAlpha = 0.25f,
        futureLineAlpha = 0.28f,
        activeLineScale = 1.08f,
        activeFontWeight = FontWeight.Black,
        inactiveFontWeight = FontWeight.SemiBold,
        fontSizeMultiplier = 1.08f,
        transitionDurationMs = 340,
    )

    LyricsStyle.ELASTIC_TYPE -> LyricsThemeSpec(
        activeLineAlpha = 1.0f,
        activeLineScale = 1.08f,
        useSpringForScale = true,
        wordLiftEffect = true,
        glowActiveWord = true,
        useAccentForWordGlow = true,
        transitionDurationMs = 380,
    )

    LyricsStyle.BOLD_CLUSTER -> LyricsThemeSpec(
        activeLineAlpha = 1.0f,
        activeLineScale = 1.06f,
        activeFontWeight = FontWeight.ExtraBold,
        inactiveFontWeight = FontWeight.Medium,
        lineHeightMultiplier = 1.18f,
        transitionDurationMs = 320,
    )

    LyricsStyle.WAVE_RIBBON -> LyricsThemeSpec(
        activeLineAlpha = 1.0f,
        wordWobbleEffect = true,
        glowActiveWord = true,
        activeLineGlowRadiusPx = 16f,
        transitionDurationMs = 420,
    )

    LyricsStyle.PULSE_BANNER -> LyricsThemeSpec(
        activeLineAlpha = 1.0f,
        activeLineProgressFill = true,
        glowActiveWord = true,
        useAccentForWordGlow = true,
        transitionDurationMs = 340,
    )

    LyricsStyle.ECHO_CHAMBER -> LyricsThemeSpec(
        activeLineAlpha = 1.0f,
        previousLineAlpha = 0.48f,
        futureLineAlpha = 0.34f,
        blurPreviousLines = true,
        blurRadiusPx = 12f,
        transitionDurationMs = 560,
    )

    LyricsStyle.LAYERED_ECHO -> LyricsThemeSpec(
        activeLineAlpha = 1.0f,
        glowActiveWord = true,
        activeLineGlowRadiusPx = 24f,
        wordWobbleEffect = true,
        transitionDurationMs = 380,
    )

    LyricsStyle.KINETIC_GRID -> LyricsThemeSpec(
        activeLineAlpha = 1.0f,
        fontFamily = FontFamily.Monospace,
        activeFontWeight = FontWeight.Bold,
        letterSpacing = 0.8.sp,
        transitionDurationMs = 300,
    )

    LyricsStyle.SPLIT_HORIZON -> LyricsThemeSpec(
        activeLineAlpha = 1.0f,
        previousLineAlpha = 0.30f,
        futureLineAlpha = 0.38f,
        tintNextLineWithAccent = true,
        transitionDurationMs = 420,
    )

    LyricsStyle.PRISM_STACK -> LyricsThemeSpec(
        activeLineAlpha = 1.0f,
        activeLineScale = 1.04f,
        glowActiveWord = true,
        useAccentForWordGlow = true,
        wordLiftEffect = true,
        transitionDurationMs = 400,
    )

    LyricsStyle.GLASS_CAPTION -> LyricsThemeSpec(
        activeLineAlpha = 1.0f,
        previousLineAlpha = 0.34f,
        futureLineAlpha = 0.34f,
        blurPreviousLines = true,
        blurRadiusPx = 8f,
        romanizedBackgroundAlpha = 0.25f,
        transitionDurationMs = 440,
    )

    LyricsStyle.VINYL_SPIN -> LyricsThemeSpec(
        activeLineAlpha = 1.0f,
        fontFamily = FontFamily.Serif,
        activeFontWeight = FontWeight.Bold,
        wordGlideEffect = true,
        transitionDurationMs = 480,
    )

    LyricsStyle.NEON_RIBBON -> LyricsThemeSpec(
        activeLineAlpha = 1.0f,
        activeLineProgressFill = true,
        glowActiveWord = true,
        useAccentForWordGlow = true,
        activeLineGlowRadiusPx = 22f,
        transitionDurationMs = 360,
    )

    LyricsStyle.SPOTLIGHT -> LyricsThemeSpec(
        activeLineAlpha = 1.0f,
        previousLineAlpha = 0.16f,
        futureLineAlpha = 0.18f,
        blurPreviousLines = true,
        blurFutureLines = true,
        blurRadiusPx = 10f,
        futureBlurFalloffPx = listOf(4f, 8f, 12f),
        glowActiveWord = true,
        activeLineGlowRadiusPx = 26f,
        transitionDurationMs = 480,
    )

    LyricsStyle.HORIZON_GLOW -> LyricsThemeSpec(
        activeLineAlpha = 1.0f,
        glowActiveWord = true,
        useAccentForWordGlow = true,
        activeWordGlowAlpha = 0.80f,
        transitionDurationMs = 500,
    )

    LyricsStyle.AURORA_SCRIPT -> LyricsThemeSpec(
        activeLineAlpha = 1.0f,
        fontFamily = FontFamily.Cursive,
        romanizedFontStyle = FontStyle.Italic,
        fontSizeMultiplier = 1.12f,
        glowActiveWord = true,
        useAccentForWordGlow = true,
        wordGlideEffect = true,
        transitionDurationMs = 560,
    )

}
