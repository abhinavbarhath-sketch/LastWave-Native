/*
 * Based on NetherFlow by Volodya.rua - https://github.com/volodya-rua/NetherFlow
 * GNU GPL v3 only, with additional terms (credit, name and logo): see NOTICE.
 */
package com.lastwave.app.ui.player.netherlyrics

import androidx.compose.ui.graphics.Color

/** Material shader / surface style applied to a word's fill & outline. */
internal enum class NfMaterial {
    INK,
    CHROME,
    NEON,
    COVER_FILL,
    HOLO,
    HALFTONE_DOTS,
    OUTLINE,
    LIQUID,
}

/**
 * Specification for one of NetherFlow's 59 Extreme kinetic lyrics looks
 * (52 core + 7 theme looks with `isThemeLook = true`).
 */
internal data class ExtremeLookSpec(
    val key: String,
    val displayName: String,
    val pool: NfPool = NfPool.BOTH,
    val rows: NfRows = NfRows.STACK,
    val font: NfFont = NfFont.PAIR,
    val kicker: NfFont? = null,
    val caps: Boolean = false,
    val cap: Float = 0.40f,
    val wide: Float = 0.90f,
    val tilt: Float = 0f,
    val wear: Float = 0f,
    val lineHeight: Float = 0.95f,
    val gap: Float = 1.0f,
    val room: Float = 0.88f,
    val raise: Float = 0f,
    val lowAnchor: Boolean = false,
    val left: Boolean = false,
    val glow: Float = 0.5f,
    val ground: NfGround = NfGround.NIGHT,
    val altGround: NfGround? = null,
    val altGroundProb: Float = 0.5f,
    val material: NfMaterial = NfMaterial.INK,
    val isThemeLook: Boolean = false,
    val isFlashing: Boolean = false,
    val colors: (rand: NetherRand, primary: Color, secondary: Color) -> NfLookColors,
)

internal data class NfLookColors(
    val fill: Color,
    val line: Color,
    val echo: Color,
    val highlight: Color = echo,
)

internal object NetherExtremeLooks {
    private val W = NfColors.WHITE
    private val Y = NfColors.YEL
    private val R = NfColors.RED
    private val O = NfColors.ORG
    private val K = NfColors.INK
    private val D = NfColors.DRED
    private val P = Color.White
    private val N = Color.Transparent

    /** All 59 Extreme looks in exact NetherFlow order (`extreme.rs` `NAMES`). */
    val ALL: List<ExtremeLookSpec> = listOf(
        ExtremeLookSpec("slam", "Slam", NfPool.LOUD, NfRows.STACK, NfFont.PAIR, caps = true, wear = 0.55f, glow = 0f, tilt = 0.08f, ground = NfGround.BLOOD, altGround = NfGround.NIGHT) { r, a, _ ->
            NfLookColors(r.pick(listOf(W, W, Y, a)), K, D, a)
        },
        ExtremeLookSpec("echo", "Echo", NfPool.LOUD, NfRows.LINE, NfFont.PAIR, caps = true, wear = 0.30f, glow = 0f, ground = NfGround.BLOOD) { r, a, b ->
            NfLookColors(W, W, if (r.nextFloat() < 0.5f) a else b, a)
        },
        ExtremeLookSpec("sketch", "Sketch", NfPool.CALM, NfRows.PAIRS, NfFont.PAIR, caps = true, wear = 0.15f, glow = 0.25f, tilt = 0.06f, ground = NfGround.PAPER) { r, a, _ ->
            NfLookColors(W, K, if (r.nextFloat() < 0.5f) R else a, R)
        },
        ExtremeLookSpec("marker", "Marker", NfPool.CALM, NfRows.STACK, NfFont.MARKER, caps = true, wear = 0.55f, glow = 0.30f, tilt = 0.10f, ground = NfGround.PAPER) { r, a, _ ->
            NfLookColors(r.pick(listOf(R, Y, O, a)), Color(0.12f, 0.10f, 0.10f), K, a)
        },
        ExtremeLookSpec("floor", "Floor", NfPool.CALM, NfRows.STACK, NfFont.PAIR, caps = true, wear = 0.20f, glow = 1.2f, ground = NfGround.NIGHT) { r, a, b ->
            NfLookColors(if (r.nextFloat() < 0.7f) W else a, Color(0.4f, 0.4f, 0.45f), b, a)
        },
        ExtremeLookSpec("track", "VHS", NfPool.LOUD, NfRows.LINE, NfFont.PAIR, caps = true, wear = 0.20f, glow = 0f, ground = NfGround.BLOOD) { _, _, _ ->
            NfLookColors(W, W, Color(0.25f, 0.45f, 1f), Color(1f, 0.22f, 0.28f))
        },
        ExtremeLookSpec("typewriter", "Typewriter", NfPool.CALM, NfRows.TYPE, NfFont.TYPE, caps = false, wear = 0.45f, glow = 0.15f, lineHeight = 1.2f, ground = NfGround.WHITE, altGround = NfGround.PAPER, altGroundProb = 0.4f) { _, a, _ ->
            NfLookColors(K, K, a, a)
        },
        ExtremeLookSpec("drop", "Drop", NfPool.LOUD, NfRows.STACK, NfFont.WIDE, caps = true, wear = 0.20f, glow = 1.2f, ground = NfGround.NIGHT, altGround = NfGround.BLOOD) { r, a, _ ->
            NfLookColors(r.pick(listOf(W, Y, a)), D, a, Y)
        },
        ExtremeLookSpec("decode", "Decode", NfPool.CALM, NfRows.PAIRS, NfFont.CRT, caps = true, glow = 1.4f, ground = NfGround.INK) { r, a, _ ->
            val g = if (r.nextFloat() < 0.5f) Color(0.55f, 1f, 0.70f) else mixColor(a, P, 0.45f)
            NfLookColors(g, g, a, g)
        },
        ExtremeLookSpec("depth", "Depth", NfPool.BOTH, NfRows.STACK, NfFont.ORBIT, caps = true, glow = 1.6f, ground = NfGround.NIGHT) { r, a, b ->
            NfLookColors(if (r.nextFloat() < 0.5f) W else a, mixColor(a, P, 0.4f), b, a)
        },
        ExtremeLookSpec("extrude", "3D", NfPool.LOUD, NfRows.STACK, NfFont.PAIR, caps = true, wear = 0.30f, glow = 1.0f, ground = NfGround.BLOOD, altGround = NfGround.NIGHT) { r, a, _ ->
            NfLookColors(r.pick(listOf(W, Y, a)), D, a, D)
        },
        ExtremeLookSpec("split", "Split", NfPool.LOUD, NfRows.STACK, NfFont.WIDE, caps = true, wear = 0.15f, glow = 0.9f, ground = NfGround.INK, altGround = NfGround.BLOOD) { r, a, b ->
            NfLookColors(if (r.nextFloat() < 0.6f) W else a, D, b, a)
        },
        ExtremeLookSpec("chrome", "Chrome", NfPool.LOUD, NfRows.STACK, NfFont.WIDE, caps = true, glow = 0.9f, ground = NfGround.Y2K, material = NfMaterial.CHROME) { r, a, b ->
            NfLookColors(if (r.nextFloat() < 0.5f) Color(0.60f, 0.72f, 1f) else a, P, b, P)
        },
        ExtremeLookSpec("neon", "Neon", NfPool.CALM, NfRows.STACK, NfFont.NEON, caps = false, glow = 0.9f, ground = NfGround.INK, material = NfMaterial.NEON) { _, a, b ->
            NfLookColors(mixColor(a, P, 0.75f), a, b, a)
        },
        ExtremeLookSpec("stack", "Editorial", NfPool.CALM, NfRows.JUSTIFY, NfFont.PAIR, caps = true, wear = 0.10f, glow = 0.2f, ground = NfGround.WHITE, altGround = NfGround.PAPER) { _, a, _ ->
            NfLookColors(K, K, R, a)
        },
        ExtremeLookSpec("highlighter", "Highlighter", NfPool.CALM, NfRows.PAIRS, NfFont.DISPLAY, caps = false, wear = 0.10f, glow = 0.1f, lineHeight = 1.15f, ground = NfGround.WHITE) { r, a, _ ->
            val hl = r.pick(listOf(Color(1f, 0.88f, 0.2f), Color(0.55f, 1f, 0.55f), Color(1f, 0.58f, 0.78f), a.copy(alpha = 0.85f)))
            NfLookColors(K, K, hl, hl)
        },
        ExtremeLookSpec("ripple", "Ripple", NfPool.BOTH, NfRows.LINE, NfFont.PAIR, caps = true, wear = 0.15f, glow = 1.4f, ground = NfGround.NIGHT) { _, a, b ->
            NfLookColors(a, D, b, a)
        },
        ExtremeLookSpec("strobe", "Strobe", NfPool.LOUD, NfRows.ONE, NfFont.STENCIL, caps = true, wear = 0.10f, glow = 0.4f, ground = NfGround.WHITE, isFlashing = true) { _, _, _ ->
            NfLookColors(K, K, R, R)
        },
        ExtremeLookSpec("cube", "Cube", NfPool.LOUD, NfRows.ONE, NfFont.PAIR, caps = true, wear = 0.15f, glow = 1.1f, ground = NfGround.INK, altGround = NfGround.NIGHT) { r, a, b ->
            NfLookColors(if (r.nextFloat() < 0.5f) W else a, D, b, a)
        },
        ExtremeLookSpec("flap", "Split-flap", NfPool.CALM, NfRows.TYPE, NfFont.MONO, caps = true, glow = 0.7f, lineHeight = 1.35f, ground = NfGround.INK) { r, _, _ ->
            NfLookColors(if (r.nextFloat() < 0.6f) Color(0.98f, 0.93f, 0.78f) else Color(1f, 0.75f, 0.28f), K, Color(0.16f, 0.16f, 0.18f), Color(1f, 0.75f, 0.28f))
        },
        ExtremeLookSpec("flip", "Flip", NfPool.LOUD, NfRows.STACK, NfFont.PAIR, caps = true, wear = 0.25f, glow = 1.0f, ground = NfGround.BLOOD, altGround = NfGround.INK) { r, a, b ->
            NfLookColors(r.pick(listOf(W, Y, a)), D, b, a)
        },
        ExtremeLookSpec("tunnel", "Tunnel", NfPool.LOUD, NfRows.ONE, NfFont.ORBIT, caps = true, glow = 1.5f, ground = NfGround.NIGHT) { _, a, _ ->
            NfLookColors(W, mixColor(a, Color.Black, 0.5f), a, a)
        },
        ExtremeLookSpec("script", "Handwriting", NfPool.CALM, NfRows.PAIRS, NfFont.SCRIPT, caps = false, glow = 0.8f, lineHeight = 1.15f, ground = NfGround.PAPER, altGround = NfGround.NIGHT) { _, _, _ ->
            val gold = Color(1f, 0.80f, 0.45f)
            NfLookColors(gold, gold, W, gold)
        },
        ExtremeLookSpec("sticker", "Sticker", NfPool.BOTH, NfRows.STACK, NfFont.PAIR, caps = true, glow = 0.2f, tilt = 0.14f, gap = 1.25f, ground = NfGround.PAPER, altGround = NfGround.WHITE) { _, a, b ->
            NfLookColors(a, P, b, P)
        },
        ExtremeLookSpec("arcade", "Arcade", NfPool.LOUD, NfRows.PAIRS, NfFont.PIXEL, caps = true, glow = 0.9f, lineHeight = 1.45f, wide = 0.82f, ground = NfGround.INK) { _, _, _ ->
            NfLookColors(P, Color(0.12f, 0.95f, 1f), Color(1f, 0.28f, 0.78f), Color(1f, 0.92f, 0.22f))
        },
        ExtremeLookSpec("graffiti", "Graffiti", NfPool.LOUD, NfRows.STACK, NfFont.GRAFFITI, caps = false, glow = 0.4f, tilt = 0.12f, wear = 0.35f, ground = NfGround.PAPER) { r, a, _ ->
            NfLookColors(r.pick(listOf(Color(0.6f, 1f, 0.25f), Color(1f, 0.3f, 0.7f), Color(0.3f, 0.9f, 1f), a)), K, K, Y)
        },
        ExtremeLookSpec("collage", "Collage", NfPool.BOTH, NfRows.STACK, NfFont.PAIR, caps = true, wear = 0.10f, glow = 0.25f, tilt = 0.16f, gap = 1.2f, ground = NfGround.PAPER, altGround = NfGround.BLOOD, altGroundProb = 0.4f) { _, a, _ ->
            NfLookColors(K, K, a, R)
        },
        ExtremeLookSpec("ring", "Ring", NfPool.CALM, NfRows.ONE, NfFont.PAIR, caps = true, wear = 0.10f, glow = 1.2f, ground = NfGround.NIGHT) { _, a, _ ->
            NfLookColors(W, D, a, a)
        },
        ExtremeLookSpec("slice", "Slice", NfPool.LOUD, NfRows.STACK, NfFont.PAIR, caps = true, wear = 0.20f, glow = 0.9f, ground = NfGround.INK, altGround = NfGround.BLOOD) { r, a, _ ->
            NfLookColors(W, D, if (r.nextFloat() < 0.5f) Color(0.25f, 0.95f, 1f) else a, a)
        },
        ExtremeLookSpec("focus", "Focus", NfPool.CALM, NfRows.STACK, NfFont.DISPLAY, caps = true, glow = 1.0f, ground = NfGround.NIGHT, altGround = NfGround.INK, altGroundProb = 0.4f) { r, a, _ ->
            NfLookColors(if (r.nextFloat() < 0.6f) W else a, W, a, a)
        },
        ExtremeLookSpec("karaoke", "Karaoke", NfPool.CALM, NfRows.PAIRS, NfFont.WIDE, caps = true, glow = 0.8f, ground = NfGround.INK, altGround = NfGround.BLOOD) { _, a, _ ->
            NfLookColors(a, N, Color(0.35f, 0.35f, 0.38f), a)
        },
        ExtremeLookSpec("spotlight", "Spotlight", NfPool.LOUD, NfRows.ONE, NfFont.PAIR, caps = true, wear = 0.30f, glow = 1.1f, ground = NfGround.BLOOD, altGround = NfGround.NIGHT) { _, a, _ ->
            NfLookColors(W, D, a, a)
        },
        ExtremeLookSpec("mirror", "Mirror", NfPool.CALM, NfRows.LINE, NfFont.DISPLAY, caps = true, glow = 1.1f, ground = NfGround.NIGHT) { r, a, _ ->
            NfLookColors(if (r.nextFloat() < 0.5f) W else a, W, a, a)
        },
        ExtremeLookSpec("jelly", "Jelly", NfPool.LOUD, NfRows.STACK, NfFont.PAIR, caps = true, glow = 1.0f, ground = NfGround.INK) { _, a, b ->
            NfLookColors(a, N, b, a)
        },
        ExtremeLookSpec("captions", "Captions", NfPool.BOTH, NfRows.TYPE, NfFont.WIDE, caps = true, glow = 0.2f, lineHeight = 1.32f, ground = NfGround.NIGHT) { r, a, _ ->
            NfLookColors(P, N, if (r.nextFloat() < 0.5f) Color(1f, 0.86f, 0.20f) else a, Y)
        },
        ExtremeLookSpec("glass", "Music app", NfPool.CALM, NfRows.TYPE, NfFont.UI, caps = false, glow = 0.55f, lineHeight = 1.25f, ground = NfGround.MESH) { _, a, _ ->
            NfLookColors(P, P, a, P)
        },
        ExtremeLookSpec("coverfill", "Cover cut-out", NfPool.LOUD, NfRows.STACK, NfFont.ANTON, caps = true, glow = 0.5f, ground = NfGround.INK, material = NfMaterial.COVER_FILL) { _, a, _ ->
            NfLookColors(P, P, a, a)
        },
        ExtremeLookSpec("outline", "Outline", NfPool.LOUD, NfRows.STACK, NfFont.PAIR, caps = true, wear = 0.15f, glow = 1.0f, ground = NfGround.BLOOD, altGround = NfGround.INK, material = NfMaterial.OUTLINE) { r, a, b ->
            NfLookColors(W, D, if (r.nextFloat() < 0.5f) a else b, a)
        },
        ExtremeLookSpec("dreamy", "Dreamy", NfPool.CALM, NfRows.PAIRS, NfFont.SERIF, caps = false, glow = 1.4f, lineHeight = 1.15f, ground = NfGround.NIGHT) { _, a, b ->
            NfLookColors(mixColor(a, P, 0.6f), P, b, a)
        },
        ExtremeLookSpec("velocity", "Velocity", NfPool.LOUD, NfRows.ONE, NfFont.PAIR, caps = true, wear = 0.20f, glow = 0.8f, ground = NfGround.INK) { _, a, _ ->
            NfLookColors(W, D, a, a)
        },
        ExtremeLookSpec("shatter", "Shatter", NfPool.LOUD, NfRows.ONE, NfFont.ANTON, caps = true, wear = 0.15f, glow = 1.0f, ground = NfGround.BLOOD, altGround = NfGround.INK) { r, a, _ ->
            NfLookColors(if (r.nextFloat() < 0.6f) W else a, D, a, Y)
        },
        ExtremeLookSpec("dust", "Particles", NfPool.CALM, NfRows.STACK, NfFont.TECH, caps = true, glow = 1.6f, ground = NfGround.NIGHT) { r, a, _ ->
            NfLookColors(if (r.nextFloat() < 0.5f) W else mixColor(a, P, 0.35f), P, a, a)
        },
        ExtremeLookSpec("fontmix", "Font mix", NfPool.BOTH, NfRows.STACK, NfFont.PAIR, caps = false, glow = 0.7f, ground = NfGround.INK, altGround = NfGround.NIGHT, altGroundProb = 0.4f) { _, a, _ ->
            NfLookColors(W, W, a, a)
        },
        ExtremeLookSpec("cinema", "Cinematic", NfPool.CALM, NfRows.STACK, NfFont.GARAMOND, caps = true, glow = 1.3f, cap = 0.18f, lineHeight = 1.35f, lowAnchor = true, ground = NfGround.NIGHT) { r, _, _ ->
            val c = if (r.nextFloat() < 0.5f) Color(1f, 0.94f, 0.84f) else Color(1f, 0.84f, 0.52f)
            NfLookColors(c, c, c, c)
        },
        ExtremeLookSpec("slot", "Slot machine", NfPool.LOUD, NfRows.TYPE, NfFont.PAIR, caps = true, glow = 1.1f, lineHeight = 1.25f, ground = NfGround.BLOOD, altGround = NfGround.INK) { r, a, _ ->
            NfLookColors(if (r.nextFloat() < 0.5f) Color(1f, 0.84f, 0.30f) else W, D, a, Y)
        },
        ExtremeLookSpec("texts", "Texts", NfPool.CALM, NfRows.TYPE, NfFont.UI, caps = false, glow = 0.25f, lineHeight = 1.35f, ground = NfGround.INK) { _, a, _ ->
            NfLookColors(P, P, a, a)
        },
        ExtremeLookSpec("label", "Label maker", NfPool.BOTH, NfRows.STACK, NfFont.ANTON, caps = true, wear = 0.08f, glow = 0.15f, tilt = 0.08f, lineHeight = 1.35f, ground = NfGround.PAPER, altGround = NfGround.WHITE) { _, a, _ ->
            NfLookColors(Color(0.97f, 0.96f, 0.93f), N, K, a)
        },
        ExtremeLookSpec("holo", "Holographic", NfPool.LOUD, NfRows.STACK, NfFont.WIDE, caps = true, glow = 0.8f, ground = NfGround.INK, altGround = NfGround.NIGHT, material = NfMaterial.HOLO) { _, _, _ ->
            NfLookColors(P, P, Color(0.65f, 0.85f, 1f), P)
        },
        ExtremeLookSpec("liquid", "Liquid", NfPool.BOTH, NfRows.STACK, NfFont.ANTON, caps = true, glow = 1.2f, ground = NfGround.NIGHT, altGround = NfGround.INK, material = NfMaterial.LIQUID) { _, a, b ->
            NfLookColors(mixColor(a, P, 0.15f), mixColor(a, P, 0.45f), b, a)
        },
        ExtremeLookSpec("swirl", "Swirl", NfPool.CALM, NfRows.STACK, NfFont.DISPLAY, caps = false, glow = 1.2f, ground = NfGround.NIGHT) { _, a, b ->
            NfLookColors(mixColor(a, P, 0.55f), P, b, a)
        },
        ExtremeLookSpec("story", "Story text", NfPool.BOTH, NfRows.TYPE, NfFont.UI, caps = false, glow = 0.12f, lineHeight = 1.26f, ground = NfGround.MESH, altGround = NfGround.Y2K) { _, a, _ ->
            NfLookColors(K, P, P, a)
        },
        ExtremeLookSpec("acid", "Acid green", NfPool.BOTH, NfRows.PAIRS, NfFont.PLAIN, caps = false, glow = 0f, lineHeight = 1.08f, ground = NfGround.LIME) { _, _, _ ->
            NfLookColors(Color.Black, Color.Black, NfColors.LIME, Color.Black)
        },
        // ── 7 Theme Looks (`skin: true` in NetherFlow) ─────────────────────────
        ExtremeLookSpec("doodle", "Doodle", NfPool.BOTH, NfRows.PAIRS, NfFont.MARKER, caps = false, wear = 0.20f, glow = 0f, tilt = 0.10f, ground = NfGround.PAPER, altGround = NfGround.WHITE, altGroundProb = 0.3f, isThemeLook = true) { _, a, _ ->
            NfLookColors(K, K, R, a)
        },
        ExtremeLookSpec("comic", "Comic", NfPool.BOTH, NfRows.STACK, NfFont.ANTON, caps = true, wear = 0.12f, glow = 0.4f, tilt = 0.12f, ground = NfGround.NIGHT, material = NfMaterial.HALFTONE_DOTS, isThemeLook = true) { _, _, _ ->
            NfLookColors(K, N, Color(1f, 0.88f, 0.30f), Color(1f, 0.28f, 0.22f))
        },
        ExtremeLookSpec("blocks", "Blocks", NfPool.BOTH, NfRows.PAIRS, NfFont.PIXEL, caps = true, glow = 0.6f, lineHeight = 1.45f, wide = 0.82f, ground = NfGround.NIGHT, isThemeLook = true) { r, _, _ ->
            NfLookColors(r.pick(listOf(P, Color(1f, 1f, 0.33f), Color(0.50f, 1f, 0.13f))), K, Color(0.28f, 0.20f, 0.12f), Y)
        },
        ExtremeLookSpec("tactical", "Tactical", NfPool.BOTH, NfRows.STACK, NfFont.ANTON, caps = true, glow = 0.5f, ground = NfGround.NIGHT, isThemeLook = true) { _, _, _ ->
            val hud = Color(0.93f, 0.91f, 0.88f)
            val tac = Color(0.32f, 1f, 0.52f)
            NfLookColors(hud, hud, tac, tac)
        },
        ExtremeLookSpec("killfeed", "Kill feed", NfPool.BOTH, NfRows.STACK, NfFont.TECH, caps = true, glow = 0.3f, ground = NfGround.NIGHT, isThemeLook = true) { _, _, _ ->
            NfLookColors(Color(0.95f, 0.96f, 0.97f), N, Color(0.86f, 0.24f, 0.22f), Color(0.86f, 0.24f, 0.22f))
        },
        ExtremeLookSpec("speed", "Speed", NfPool.BOTH, NfRows.STACK, NfFont.WIDE, caps = true, glow = 0.8f, tilt = -0.06f, ground = NfGround.NIGHT, isThemeLook = true) { _, _, _ ->
            NfLookColors(P, N, Color(1f, 0.12f, 0.18f), Color(1f, 0.12f, 0.18f))
        },
        ExtremeLookSpec("prism", "Prism", NfPool.BOTH, NfRows.STACK, NfFont.BODONI, caps = true, glow = 1.2f, ground = NfGround.NIGHT, isThemeLook = true) { _, a, b ->
            NfLookColors(Color(0.97f, 0.98f, 1f), N, a, b)
        },
    )

    private val byKey: Map<String, ExtremeLookSpec> = ALL.associateBy { it.key }

    fun byKey(key: String): ExtremeLookSpec? = byKey[key]

    /**
     * Selects the pool of looks available to `Mixed` mode, respecting song energy,
     * user mood override, theme looks, and WCAG flash safety (`extreme.rs` `mixed_pool`).
     */
    fun mixedPool(
        isLoud: Boolean,
        mood: MixedMood,
        flashesEnabled: Boolean,
        includeThemeLooks: Boolean = true,
        disabledLooks: Set<String> = emptySet(),
    ): List<ExtremeLookSpec> {
        val wantLoud = when (mood) {
            MixedMood.CALM_ONLY -> false
            MixedMood.LOUD_ONLY -> true
            MixedMood.BY_SONG -> isLoud
        }
        val poolCandidates = ALL.filter { spec ->
            (includeThemeLooks || !spec.isThemeLook) &&
                (mood != MixedMood.BY_SONG && ((wantLoud && spec.pool == NfPool.LOUD) || (!wantLoud && spec.pool == NfPool.CALM)) ||
                    mood == MixedMood.BY_SONG && spec.pool != if (wantLoud) NfPool.CALM else NfPool.LOUD)
        }.ifEmpty { ALL }
        val filteredDisabled = if (disabledLooks.isNotEmpty()) {
            poolCandidates.filterNot { it.key in disabledLooks }
        } else poolCandidates
        val candidates = filteredDisabled.ifEmpty {
            ALL.filterNot { it.key in disabledLooks }.ifEmpty { ALL }
        }
        return if (!flashesEnabled && candidates.size > 1) {
            candidates.filterNot { it.isFlashing }.ifEmpty { candidates }
        } else candidates
    }

    /**
     * Computes final colors for a shot, supporting LastWave theme, White, Original,
     * and user Custom (`Yours`) palettes while protecting contrast on light grounds.
     */
    fun resolveColors(
        spec: ExtremeLookSpec,
        rand: NetherRand,
        ground: NfGround,
        primary: Color,
        secondary: Color,
        foreground: Color,
        colorMode: NfColorMode,
        customPrimaryArgb: Int = 0xFFFF5F6D.toInt(),
        customSecondaryArgb: Int = 0xFF7C9CFF.toInt(),
    ): NfLookColors {
        val isLight = ground.isLight
        val raw = spec.colors(rand, primary, secondary)
        if (colorMode == NfColorMode.ORIGINAL) return raw
        if (colorMode == NfColorMode.WHITE) {
            val wCol = if (isLight) Color(0.08f, 0.08f, 0.10f) else Color.White
            return NfLookColors(wCol, wCol, if (isLight) primary else Color.White, primary)
        }
        val (palA, palB) = if (colorMode == NfColorMode.CUSTOM) {
            Color(customPrimaryArgb) to Color(customSecondaryArgb)
        } else {
            primary to secondary
        }
        val baseInk = if (isLight) Color(0.09f, 0.08f, 0.10f) else foreground
        val themeFill = when (spec.key) {
            "acid", "comic", "highlighter", "story", "sketch", "marker", "typewriter", "stack", "doodle" ->
                mixColor(baseInk, palA, 0.24f)
            "neon", "decode", "dreamy", "swirl", "liquid" -> mixColor(palA, baseInk, 0.45f)
            "cinema", "script" -> mixColor(baseInk, palB, 0.30f)
            else -> if (!isLight && luma(raw.fill) < 0.25f) baseInk else mixColor(raw.fill, mixColor(palA, baseInk, 0.45f), 0.55f)
        }.ensureReadableOn(isLight, baseInk)
        val themeLine = when (spec.key) {
            "outline", "neon", "sticker", "chrome", "liquid" -> palA
            else -> if (raw.line == Color.Transparent) Color.Transparent else mixColor(palB, baseInk, 0.24f)
        }
        val themeEcho = mixColor(palA, palB, 0.42f).ensureReadableOn(isLight, palA)
        val themeHl = when (spec.key) {
            "highlighter", "karaoke", "captions", "killfeed", "story", "label" -> palA
            else -> mixColor(palB, palA, 0.35f)
        }
        return NfLookColors(themeFill, themeLine, themeEcho, themeHl)
    }

    /** Resolves which ground renders independently of word colors (`APP_BG` vs `LOOK_OWN`). */
    fun resolveGround(spec: ExtremeLookSpec, rand: NetherRand, groundsMode: NfGroundsMode): NfGround {
        if (groundsMode == NfGroundsMode.APP_BG) return NfGround.CLEAR
        val alt = spec.altGround
        return if (alt != null && rand.nextFloat() < spec.altGroundProb) alt else spec.ground
    }
}
