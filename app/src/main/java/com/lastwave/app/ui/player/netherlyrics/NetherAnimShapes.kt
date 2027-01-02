/*
 * Based on NetherFlow by Volodya.rua - https://github.com/volodya-rua/NetherFlow
 * GNU GPL v3 only, with additional terms (credit, name and logo): see NOTICE.
 * Faithful port of pc/src/lyrics/anim/shape.rs + 2D/3D readability rules:
 * every shape smoothly turns to bring the word/letter being sung dead-front!
 */
package com.lastwave.app.ui.player.netherlyrics

import android.content.Context
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.compose.ui.graphics.Color
import com.lastwave.app.ui.player.hasNonLatinScript
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Renders all 4 NetherFlow 2D shapes (`wave`, `spiral`, `shatter`, `fireworks`) and
 * all 12 NetherFlow 3D shapes (`swarm`, `black_hole`, `cylinder`, `globe`, `helix`,
 * `dna`, `tornado`, `ribbon`, `orbit`, `atom`, `tunnel`, `cube`).
 *
 * Key refinement vs naive spinning text:
 * - Every curved/3D shape tracks `sungTo` with exponential smoothing so the currently
 *   sung word/letter stays FRONT, UPRIGHT, FULL-BRIGHT, and crystal clear.
 * - `Cylinder` places WHOLE words on the drum and hides the back half (`cos <= 0`).
 * - `Globe` renders a lit translucent glass sphere and dims/mirrors backside letters.
 * - `Orbit` and `Atom` showcase the currently sung word huge in the center.
 * - `Swarm` and `Fireworks` settle words into a crisp readable 1–3 row lyric block.
 * - Soft 24 px edge fade prevents any harsh clipping against viewport bounds.
 */
internal class NetherAnimShapes {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        letterSpacing = -0.014f
        setShadowLayer(8f, 0f, 2f, AndroidColor.argb(120, 0, 0, 0))
    }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        letterSpacing = -0.014f
    }
    private val shapePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shardPath = Path()
    private val drawList = ArrayList<DrawPiece>(160)
    private var cachedShardKey = 0L
    private var cachedWordShards: List<List<WordShard>> = emptyList()

    /** Radial glass polygon shard normalized to `[0, 1] × [0, 1]` inside a word box. */
    internal class WordShard(
        val wordIdx: Int,
        val polyX: FloatArray,
        val polyY: FloatArray,
        val cx: Float,
        val cy: Float,
        val dirX: Float,
        val dirY: Float,
        val dist: Float,
        val r0: Float,
        val r1: Float,
        val r2: Float,
        val r3: Float,
        val r4: Float,
        val r5: Float,
    )

    private var lastLineIdx = -1
    private var lastLookKey = ""
    private var lastFrameNowMs = 0.0
    private var easedOff = 0f
    private var easedRot = 0f
    private var lineBornMs = 0.0
    private var orbitBigWordIdx = -1
    private var orbitBigBornMs = 0.0

    private class DrawPiece(
        val z: Int,
        val text: String,
        val x: Float,
        val y: Float,
        val fs: Float,
        val sx: Float,
        val sy: Float,
        val rotRad: Float,
        val colorArgb: Int,
        val glowArgb: Int,
        val glowRadius: Float,
        val italic: Boolean = false,
    )

    private class PlacedCh(
        val s: String,
        val wordIdx: Int,
        val charIdx: Int,
        val charCount: Int,
        val isAccent: Boolean,
        val half: Float,
        val at: Float,
        val homeX: Float,
        val homeY: Float,
        val r0: Float,
        val r1: Float,
        val r2: Float,
        val r3: Float,
        val r4: Float,
        val r5: Float,
    )

    private fun easeK(baseAt60: Float, dtSec: Float): Float =
        1f - (1f - baseAt60).pow((dtSec * 60f).coerceIn(0.05f, 4f))

    private fun softEdge(x: Float, y: Float, halfW: Float, halfH: Float, reach: Float): Float {
        val fx = (halfW - abs(x) - reach) / 28f
        val fy = (halfH - abs(y) - reach) / 28f
        return min(fx, fy).coerceIn(0f, 1f)
    }

    private fun backOut(x: Float): Float {
        val t = c01(x) - 1f
        return 1f + 2.7f * t * t * t + 1.7f * t * t
    }

    private fun isCharLit(line: NfLine, posMs: Long, c: PlacedCh): Boolean {
        val w = line.words.getOrNull(c.wordIdx) ?: return false
        if (posMs < w.startMs) return false
        val span = max(50L, w.endMs - w.startMs).toFloat()
        val litAt = w.startMs + span * ((c.charIdx + 0.5f) / max(1, c.charCount))
        return posMs >= litAt
    }

    private fun wordStartEnd(line: NfLine, fs: Float, opts: NetherLyricsOptions, measure: (String, Float, Boolean) -> Float, accentEnabled: Boolean): Triple<List<PlacedCh>, List<FloatArray>, Float> {
        val chs = ArrayList<PlacedCh>()
        val spans = ArrayList<FloatArray>(line.words.size)
        var at = 0f
        val rand = NetherRand(line.sourceIndex * 7919 + 17)
        for (wi in line.words.indices) {
            if (wi > 0) at += fs * 0.34f
            val word = line.words[wi]
            val em = accentEnabled && word.isAccent
            val s0 = at
            val display = formatWord(word.text, em, opts)
            val glyphs = NetherShotLayout.splitGraphemes(display)
            for (k in glyphs.indices) {
                val g = glyphs[k]
                val w = max(fs * 0.18f, measure(g, if (em) fs * 1.12f else fs, em))
                chs.add(
                    PlacedCh(
                        s = g,
                        wordIdx = wi,
                        charIdx = k,
                        charCount = max(1, glyphs.size),
                        isAccent = em,
                        half = w * 0.5f,
                        at = at + w * 0.5f,
                        homeX = 0f,
                        homeY = 0f,
                        r0 = rand.nextFloat(),
                        r1 = rand.nextFloat(),
                        r2 = rand.nextFloat(),
                        r3 = rand.nextFloat(),
                        r4 = rand.nextFloat(),
                        r5 = rand.nextFloat(),
                    ),
                )
                at += w
            }
            spans.add(floatArrayOf(s0, at))
        }
        return Triple(chs, spans, max(1f, at))
    }

    private fun layoutReadableBlock(
        line: NfLine,
        maxW: Float,
        maxH: Float,
        opts: NetherLyricsOptions,
        measure: (String, Float, Boolean) -> Float,
    ): Pair<Float, List<PlacedCh>> {
        val ls = opts.wordSizeScale.coerceIn(0.75f, 1.35f)
        var fs = (maxH * 0.16f).coerceIn(24f, 82f) * ls
        var rows: List<List<Int>> = emptyList()
        var spans: List<FloatArray> = emptyList()
        var chs: List<PlacedCh> = emptyList()
        for (attempt in 0 until 10) {
            val res = wordStartEnd(line, fs, opts, measure, opts.biggerAccentWord)
            chs = res.first
            spans = res.second
            val rowList = ArrayList<MutableList<Int>>()
            rowList.add(mutableListOf())
            for (wi in spans.indices) {
                val cur = rowList.last()
                val firstS = if (cur.isEmpty()) spans[wi][0] else spans[cur.first()][0]
                if (cur.isNotEmpty() && (spans[wi][1] - firstS) > maxW * 0.86f) {
                    rowList.add(mutableListOf(wi))
                } else {
                    cur.add(wi)
                }
            }
            rows = rowList
            if ((rows.size <= 3 && rows.size * fs * 1.36f <= maxH * 0.68f) || fs <= 18f) break
            fs *= 0.88f
        }
        val rowCount = rows.size
        val positioned = ArrayList<PlacedCh>(chs.size)
        val lh = fs * 1.36f
        for (ri in rows.indices) {
            val r = rows[ri]
            if (r.isEmpty()) continue
            val a = spans[r.first()][0]
            val b = spans[r.last()][1]
            val x0 = -(b - a) * 0.5f - a
            val y = (ri - (rowCount - 1) * 0.5f) * lh
            for (c in chs) {
                if (c.wordIdx in r) {
                    positioned.add(
                        PlacedCh(
                            c.s, c.wordIdx, c.charIdx, c.charCount, c.isAccent,
                            c.half, c.at, x0 + c.at, y, c.r0, c.r1, c.r2, c.r3, c.r4, c.r5,
                        ),
                    )
                }
            }
        }
        return fs to positioned
    }

    private fun sungTo(line: NfLine, spans: List<FloatArray>, posMs: Long): Float {
        val wi = line.activeWordIndex(posMs)
        if (wi < 0) return 0f
        val sp = spans.getOrNull(wi) ?: return 0f
        val p = line.progressAt(posMs, wi)
        return sp[0] + (sp[1] - sp[0]) * p
    }

    private fun formatWord(raw: String, isAccent: Boolean, opts: NetherLyricsOptions): String = when (opts.capsMode) {
        NfCapsMode.ALWAYS -> raw.uppercase()
        NfCapsMode.NEVER -> raw
        NfCapsMode.LOOK -> raw // Keep natural word casing in 3D/2D so word shapes read cleanly at a glance.
    }

    fun render(
        canvas: Canvas,
        context: Context,
        key: String,
        width: Float,
        height: Float,
        lines: List<NfLine>,
        activeIdx: Int,
        posMs: Long,
        nowMs: Double,
        kick: Float,
        opts: NetherLyricsOptions,
        primary: Color,
        secondary: Color,
        foreground: Color,
        playerTypeface: Typeface,
    ): Boolean {
        if (activeIdx !in lines.indices) return false
        val line = lines[activeIdx]
        val dtSec = if (lastFrameNowMs == 0.0) 0.016f else ((nowMs - lastFrameNowMs) / 1000.0).toFloat().coerceIn(0.001f, 0.08f)
        lastFrameNowMs = nowMs

        if (activeIdx != lastLineIdx || key != lastLookKey) {
            lastLineIdx = activeIdx
            lastLookKey = key
            lineBornMs = nowMs
            // Reset smoothly into entrance position like NetherFlow `shape.rs`.
            easedOff = when (key) {
                "spiral" -> -width * 0.6f
                "helix", "dna", "tornado" -> -width * 0.45f
                "globe" -> -min(width, height) * 0.35f
                "black_hole" -> -min(width, height) * 0.5f
                else -> 0f
            }
            easedRot = 0f
            orbitBigWordIdx = -1
            orbitBigBornMs = nowMs
        }

        val cx = width * 0.5f
        val cy = height * 0.48f
        val halfW = width * 0.5f
        val halfH = height * 0.5f
        val lineAgeSec = ((nowMs - lineBornMs) / 1000.0).toFloat().coerceAtLeast(0f)
        val lineSpan = max(400L, line.endMs - line.startMs).toFloat()
        val lineP = ((posMs - line.startMs) / lineSpan).coerceIn(0f, 1f)
        val exitP = if (posMs > line.endMs - 260L) c01((posMs - (line.endMs - 260L)) / 260f) else 0f
        val lp = exitP * exitP
        val t = (nowMs / 1000.0).toFloat()
        val unlitAlpha = opts.upcomingWordAlpha.coerceIn(0.14f, 0.72f)
        val (inkColor, accentColor, secColor) = when (opts.colorMode) {
            NfColorMode.WHITE -> Triple(Color.White, Color.White, Color.White)
            NfColorMode.CUSTOM -> Triple(foreground, Color(opts.customPrimaryArgb), Color(opts.customSecondaryArgb))
            NfColorMode.LASTWAVE, NfColorMode.ORIGINAL -> Triple(foreground, primary, secondary)
        }

        val track = if (line.text.hasNonLatinScript()) 0f else -0.014f
        paint.letterSpacing = track
        glowPaint.letterSpacing = track
        val italicFace = Typeface.create(playerTypeface, Typeface.BOLD_ITALIC)
        val measure: (String, Float, Boolean) -> Float = { s, f, em ->
            paint.typeface = if (em) italicFace else playerTypeface
            paint.textSize = f
            paint.measureText(s)
        }
        drawList.clear()

        val selfHandledEmoji = key == "wave" || key == "shatter" || key == "fireworks"
        when (key) {
            "cylinder" -> renderCylinder(line, width, height, posMs, dtSec, lp, opts, measure, inkColor, accentColor, unlitAlpha)
            "globe" -> renderGlobe(canvas, cx, cy, line, width, height, posMs, nowMs, dtSec, lp, kick, opts, measure, inkColor, accentColor, unlitAlpha)
            "helix" -> renderHelix(canvas, cx, cy, line, lines, activeIdx, width, height, posMs, nowMs, dtSec, lp, kick, false, opts, measure, inkColor, accentColor, secColor, unlitAlpha)
            "dna" -> renderHelix(canvas, cx, cy, line, lines, activeIdx, width, height, posMs, nowMs, dtSec, lp, kick, true, opts, measure, inkColor, accentColor, secColor, unlitAlpha)
            "tornado" -> renderTornado(line, width, height, posMs, lineAgeSec, dtSec, lp, kick, opts, measure, inkColor, accentColor, unlitAlpha)
            "black_hole" -> renderBlackHole(canvas, cx, cy, line, width, height, posMs, nowMs, dtSec, lp, kick, opts, measure, inkColor, accentColor, secColor, unlitAlpha)
            "orbit" -> renderOrbit(canvas, cx, cy, line, width, height, posMs, nowMs, dtSec, lp, kick, opts, measure, inkColor, accentColor, unlitAlpha)
            "atom" -> renderAtom(canvas, cx, cy, line, width, height, posMs, nowMs, lineAgeSec, lp, kick, opts, measure, inkColor, accentColor, secColor, unlitAlpha)
            "swarm" -> renderSwarm(line, width, height, posMs, nowMs, lp, kick, opts, measure, inkColor, accentColor, unlitAlpha)
            "fireworks" -> renderFireworks(canvas, context, cx, cy, line, lines.getOrNull(activeIdx - 1), lines.getOrNull(activeIdx + 1), width, height, posMs, nowMs, lp, kick, opts, measure, playerTypeface, italicFace, inkColor, accentColor, secColor, unlitAlpha)
            "spiral" -> renderSpiral(canvas, cx, cy, line, width, height, posMs, dtSec, lp, kick, opts, measure, inkColor, accentColor, unlitAlpha)
            "ribbon" -> renderRibbon(line, width, height, posMs, t, dtSec, kick, opts, measure, inkColor, accentColor, secColor, unlitAlpha)
            "wave" -> renderWave(canvas, context, cx, cy, line, lines.getOrNull(activeIdx - 1), lines.getOrNull(activeIdx + 1), width, height, posMs, nowMs, lineAgeSec, t, kick, opts, measure, playerTypeface, italicFace, inkColor, accentColor, unlitAlpha)
            "shatter" -> renderShatter(canvas, context, cx, cy, line, lines.getOrNull(activeIdx - 1), lines.getOrNull(activeIdx + 1), width, height, posMs, nowMs, lineAgeSec, lp, kick, opts, measure, playerTypeface, italicFace, inkColor, accentColor, secColor, unlitAlpha)
            "tunnel" -> renderTunnel(canvas, cx, cy, lines, activeIdx, width, height, lineP, kick, opts, playerTypeface, inkColor, accentColor)
            "cube" -> renderCube(canvas, cx, cy, lines, activeIdx, width, height, lineAgeSec, kick, opts, playerTypeface, inkColor, accentColor)
            else -> return false
        }

        // Depth-sort back to front & draw with crisp readable shadows + controlled glow.
        if (drawList.isNotEmpty()) {
            drawList.sortBy { it.z }
            for (p in drawList) {
                if (p.fs < 4f) continue
                val face = if (p.italic) italicFace else playerTypeface
                if (p.glowRadius > 0.5f && opts.glowLevel > 0.05f) {
                    glowPaint.typeface = face
                    glowPaint.textSize = p.fs
                    val liftY = if (p.glowRadius >= 12f) -p.fs * 0.05f * opts.wordLift.factor else 0f
                    canvas.save()
                    canvas.translate(cx + p.x, cy + p.y + liftY)
                    if (p.rotRad != 0f) canvas.rotate(p.rotRad * 57.2958f)
                    if (p.sx != 1f || p.sy != 1f) canvas.scale(p.sx, p.sy)
                    glowPaint.maskFilter = BlurMaskFilter(max(3f, p.glowRadius * 1.10f * opts.glowLevel).coerceAtMost(26f), BlurMaskFilter.Blur.NORMAL)
                    glowPaint.color = p.glowArgb
                    canvas.drawText(p.text, 0f, -(glowPaint.descent() + glowPaint.ascent()) * 0.5f, glowPaint)
                    glowPaint.maskFilter = BlurMaskFilter(max(2f, p.glowRadius * 0.45f * opts.glowLevel).coerceAtMost(12f), BlurMaskFilter.Blur.NORMAL)
                    glowPaint.color = Color.White.toArgbWithAlpha(0.20f * opts.glowLevel)
                    canvas.drawText(p.text, 0f, -(glowPaint.descent() + glowPaint.ascent()) * 0.5f, glowPaint)
                    canvas.restore()
                    glowPaint.maskFilter = null
                }
                val liftY = if (p.glowRadius >= 12f) -p.fs * 0.05f * opts.wordLift.factor else 0f
                paint.typeface = face
                paint.textSize = p.fs
                paint.color = p.colorArgb
                canvas.save()
                canvas.translate(cx + p.x, cy + p.y + liftY)
                if (p.rotRad != 0f) canvas.rotate(p.rotRad * 57.2958f)
                if (p.sx != 1f || p.sy != 1f) canvas.scale(p.sx, p.sy)
                canvas.drawText(p.text, 0f, -(paint.descent() + paint.ascent()) * 0.5f, paint)
                canvas.restore()
            }
        }
        // Orbital 3D Fluent Emojis for swirling 3D shapes (2D shapes anchor emojis directly to their words!).
        if (!selfHandledEmoji) {
            NetherEmojiEngine.drawLineReactions(canvas, context, line, posMs, nowMs, kick, width, height, opts)
        }
        return true
    }

    /** Cylinder: WHOLE WORDS wrapped around a drum that turns to bring each sung word DEAD CENTER! Back half hidden. */
    private fun renderCylinder(
        line: NfLine, w: Float, h: Float, posMs: Long, dt: Float, lp: Float,
        opts: NetherLyricsOptions, measure: (String, Float, Boolean) -> Float,
        ink: Color, accent: Color, unlitA: Float,
    ) {
        val n = line.words.size
        if (n == 0) return
        val ls = opts.wordSizeScale.coerceIn(0.75f, 1.35f)
        val fs0 = min(h * 0.16f, 118f) * ls
        val w0 = FloatArray(n) { i -> max(1f, measure(formatWord(line.words[i].text, line.words[i].isAccent && opts.biggerAccentWord, opts), fs0, line.words[i].isAccent && opts.biggerAccentWord)) }
        val maxW0 = w0.maxOrNull() ?: 1f
        var fs = fs0 * min(1f, (w * 0.72f) / maxW0)
        var r = 100f
        var ws = w0
        for (step in 0 until 8) {
            ws = FloatArray(n) { i -> w0[i] * fs / fs0 }
            r = max(fs * 1.65f, (ws.sum() + fs * 0.52f * n) / TWO_PI_F)
            if (r < min(w * 0.46f, h * 0.95f) || fs < 18f) break
            fs *= 0.86f
        }
        var acc = 0f
        val angles = FloatArray(n)
        for (i in 0 until n) {
            val span = (ws[i] + fs * 0.52f) / r
            angles[i] = acc + span * 0.5f
            acc += span
        }
        val activeW = line.activeWordIndex(posMs).coerceAtLeast(0)
        val ai = angles[activeW]
        val nextA = angles.getOrNull(activeW + 1)
        val targetRot = -(ai + (if (nextA != null) (nextA - ai) * line.progressAt(posMs, activeW) * 0.45f else 0f)) - lp * 2.2f
        easedRot += (targetRot - easedRot) * easeK(if (lp > 0f) 0.2f else 0.14f, dt)

        for (j in 0 until n) {
            val a = angles[j] + easedRot
            val c = cos(a)
            if (c <= 0.08f) continue // Hide back half so cylinder reads cleanly!
            val depth = (1f - c) * r
            val k = 1050f / (1050f + depth)
            val px = sin(a) * r * k
            val py = -depth * 0.12f * k
            val isAct = j == activeW
            val sung = posMs >= line.words[j].startMs
            val op = (0.14f + 0.86f * c.pow(1.4f)) * (1f - lp) * softEdge(px, py, w * 0.5f, h * 0.5f, ws[j] * 0.35f * c * k)
            if (op <= 0.02f) continue
            val em = opts.biggerAccentWord && line.words[j].isAccent
            val wordText = formatWord(line.words[j].text, em, opts)
            val col = when {
                isAct && em -> accent
                isAct -> ink
                sung -> ink.copy(alpha = 0.72f)
                else -> ink.copy(alpha = unlitA)
            }
            val lift = if (isAct) -fs * 0.04f else 0f
            drawList.add(
                DrawPiece(
                    z = (c * 20f).roundToInt(),
                    text = wordText,
                    x = px,
                    y = py + lift,
                    fs = if (em) fs * 1.12f else fs,
                    sx = max(0.05f, c * k),
                    sy = k,
                    rotRad = 0f,
                    colorArgb = col.toArgbWithAlpha(op * col.alpha),
                    glowArgb = accent.toArgbWithAlpha(op * 0.58f),
                    glowRadius = if (isAct) 18f else 0f,
                    italic = em,
                ),
            )
        }
    }

    /** Globe: lit translucent glass sphere turning to bring the sung letter straight toward you! */
    private fun renderGlobe(
        canvas: Canvas, cx: Float, cy: Float, line: NfLine, w: Float, h: Float,
        posMs: Long, nowMs: Double, dt: Float, lp: Float, kick: Float,
        opts: NetherLyricsOptions, measure: (String, Float, Boolean) -> Float,
        ink: Color, accent: Color, unlitA: Float,
    ) {
        val r = min(w * 0.39f, h * 0.42f) * (1f - lp * 0.3f)
        val fs = min(r * 0.27f, 64f) * opts.wordSizeScale.coerceIn(0.75f, 1.3f)
        val (chs, spans, len) = wordStartEnd(line, fs, opts, measure, opts.biggerAccentWord)
        val drop = (fs * 1.25f) / (TWO_PI_F * r * r)
        val top = min(0.9f, len * drop * 0.5f)
        val target = sungTo(line, spans, posMs) + lp * r * 3.5f
        easedOff += (target - easedOff) * easeK(0.11f, dt)
        val rr = r * (1f + kick * 0.04f)
        val wob = (sin(nowMs / 1700.0) * 0.08).toFloat()

        // Lit glass globe shell (upper-left highlight, dark shade lower-right, subtle rim).
        shapePaint.shader = RadialGradient(
            cx - rr * 0.32f, cy - rr * 0.38f, rr * 1.35f,
            intArrayOf(accent.toArgbWithAlpha(0.24f * (1f - lp)), accent.toArgbWithAlpha(0.06f * (1f - lp)), AndroidColor.argb((85 * (1f - lp)).toInt(), 0, 0, 0)),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawCircle(cx, cy, rr, shapePaint)
        shapePaint.shader = null
        shapePaint.style = Paint.Style.STROKE
        shapePaint.strokeWidth = 2f + kick * 2f
        shapePaint.color = ink.toArgbWithAlpha(0.20f * (1f - lp))
        canvas.drawCircle(cx, cy, rr, shapePaint)
        shapePaint.style = Paint.Style.FILL

        val lat0 = top - easedOff * drop
        val lon0 = easedOff / (rr * cos(lat0).coerceAtLeast(0.25f)) - wob
        val sa = sin(lat0); val ca = cos(lat0)

        for (c in chs) {
            val lat = top - c.at * drop
            val sl = sin(lat); val cl = cos(lat)
            val dLon = c.at / (rr * cl.coerceAtLeast(0.25f)) - lon0
            val so = sin(dLon); val co = cos(dLon)
            val gx = cl * so
            val gy = sl * ca - cl * co * sa
            val gz = sl * sa + cl * co * ca
            val k = 1250f / (1250f - gz * rr)
            val px = gx * rr * k
            val py = -gy * rr * k
            val lit = isCharLit(line, posMs, c)
            val op = (if (gz > 0f) 0.34f + 0.66f * gz else 0.02f - 0.06f * gz) * (1f - lp)
            if (op <= 0.02f) continue
            val col = if (lit && c.isAccent) accent else if (lit) ink else ink.copy(alpha = unlitA)
            val sx = (if (gz < 0f) -1f else 1f) * max(0.08f, abs(co)) * k
            drawList.add(
                DrawPiece(
                    z = (gz * 20f).roundToInt(),
                    text = c.s,
                    x = px,
                    y = py,
                    fs = if (c.isAccent) fs * 1.12f else fs,
                    sx = sx,
                    sy = k,
                    rotRad = 0f,
                    colorArgb = col.toArgbWithAlpha(op * col.alpha),
                    glowArgb = accent.toArgbWithAlpha(op * 0.55f),
                    glowRadius = if (lit && gz > 0.45f) 12f else 0f,
                    italic = c.isAccent,
                ),
            )
        }
    }

    /** Helix & DNA: wound down a leaning column turning to bring the singing straight to front! DNA adds second strand + 26 glowing rungs. */
    private fun renderHelix(
        canvas: Canvas, cx: Float, cy: Float, line: NfLine, lines: List<NfLine>, activeIdx: Int,
        w: Float, h: Float, posMs: Long, nowMs: Double, dt: Float, lp: Float, kick: Float, isDna: Boolean,
        opts: NetherLyricsOptions, measure: (String, Float, Boolean) -> Float,
        ink: Color, accent: Color, secondary: Color, unlitA: Float,
    ) {
        val fs = min(h * (if (isDna) 0.115f else 0.14f), w * 0.105f).coerceIn(22f, 82f) * opts.wordSizeScale.coerceIn(0.75f, 1.3f)
        val (chs, spans, len) = wordStartEnd(line, fs, opts, measure, opts.biggerAccentWord)
        val r = min(w * (if (isDna) 0.28f else 0.34f), fs * (if (isDna) 2.5f else 2.8f)) * (1f + kick * 0.04f)
        val pitch = fs * (if (isDna) 2.2f else 1.45f)
        val target = sungTo(line, spans, posMs) + lp * r * 6f
        easedOff += (target - easedOff) * easeK(0.12f, dt)
        val tilt = if (isDna) -0.22f + sin(nowMs / 2100.0).toFloat() * 0.04f else -0.18f
        val st = sin(tilt); val ct = cos(tilt)
        val slope = atan2(pitch, TWO_PI_F * r)

        fun helixAt(u: Float, shift: Float): FloatArray {
            val d = u - easedOff
            val th = d / r + shift
            val cz = cos(th)
            val k = 1100f / (1100f + (1f - cz) * r)
            val rx = sin(th) * r * k
            val ry = (d / (TWO_PI_F * r)) * pitch * k
            val rot = tilt + if (cz < 0f) -slope else slope
            return floatArrayOf(rx * ct - ry * st, rx * st + ry * ct, cz, k, rot)
        }

        // DNA glowing base-pair rungs spanning strictly along the letters.
        if (isDna) {
            val ghostLine = when {
                opts.linesAround.showNext && activeIdx + 1 < lines.size -> lines[activeIdx + 1]
                opts.linesAround.showPrev && activeIdx > 0 -> lines[activeIdx - 1]
                else -> null
            }
            val gap = fs * 1.15f
            val u0 = (easedOff / gap).roundToInt() * gap
            for (j in 0 until 24) {
                val u = u0 + (j - 12) * gap
                val a = helixAt(u, 0f)
                val b = helixAt(u, PI_F)
                val on = c01(min(u, len - u) / gap + 1f)
                val op = 0.45f * on * max(0f, 1f - abs(a[1] + b[1]) / h) * (1f - lp)
                if (op > 0.02f) {
                    shapePaint.strokeWidth = 3f
                    shapePaint.shader = LinearGradient(
                        cx + a[0], cy + a[1], cx + b[0], cy + b[1],
                        intArrayOf(accent.toArgbWithAlpha(op), secondary.toArgbWithAlpha(op)),
                        null, Shader.TileMode.CLAMP,
                    )
                    canvas.drawLine(cx + a[0], cy + a[1], cx + b[0], cy + b[1], shapePaint)
                }
            }
            shapePaint.shader = null
            if (ghostLine != null) {
                val (gChs, _, _) = wordStartEnd(ghostLine, fs * 0.78f, opts, measure, false)
                for (c in gChs) {
                    val a = helixAt(c.at, PI_F)
                    val op = (if (a[2] > 0f) 0.22f + 0.42f * a[2] else 0.02f - 0.06f * a[2]) * max(0f, 1f - abs(a[1]) / (h * 0.52f)) * (1f - lp)
                    if (op <= 0.02f) continue
                    drawList.add(
                        DrawPiece(
                            z = (a[2] * 20f).roundToInt(),
                            text = c.s,
                            x = a[0], y = a[1],
                            fs = fs * 0.78f,
                            sx = (if (a[2] < 0f) -1f else 1f) * max(0.06f, abs(a[2])) * a[3],
                            sy = a[3],
                            rotRad = a[4],
                            colorArgb = secondary.toArgbWithAlpha(op),
                            glowArgb = 0,
                            glowRadius = 0f,
                        ),
                    )
                }
            }
        }

        for (c in chs) {
            val a = helixAt(c.at, 0f)
            val op = (if (a[2] > 0f) 0.36f + 0.64f * a[2] else 0.02f - 0.06f * a[2]) * max(0f, 1f - abs(a[1]) / (h * 0.52f)) * (1f - lp)
            if (op <= 0.02f) continue
            val lit = isCharLit(line, posMs, c)
            val col = if (lit && c.isAccent) accent else if (lit) ink else ink.copy(alpha = unlitA)
            drawList.add(
                DrawPiece(
                    z = (a[2] * 20f).roundToInt() + 1,
                    text = c.s,
                    x = a[0], y = a[1],
                    fs = if (c.isAccent) fs * 1.12f else fs,
                    sx = (if (a[2] < 0f) -1f else 1f) * max(0.06f, abs(a[2])) * a[3],
                    sy = a[3],
                    rotRad = a[4],
                    colorArgb = col.toArgbWithAlpha(op * col.alpha),
                    glowArgb = accent.toArgbWithAlpha(op * 0.52f),
                    glowRadius = if (lit && a[2] > 0.35f) 14f else 0f,
                    italic = c.isAccent,
                ),
            )
        }
    }

    /** Tornado: funnel narrowing downward keeping the sung word straight in front! */
    private fun renderTornado(
        line: NfLine, w: Float, h: Float, posMs: Long, lineAgeSec: Float, dt: Float, lp: Float, kick: Float,
        opts: NetherLyricsOptions, measure: (String, Float, Boolean) -> Float,
        ink: Color, accent: Color, unlitA: Float,
    ) {
        val fs = min(h * 0.135f, w * 0.115f).coerceIn(22f, 82f) * opts.wordSizeScale.coerceIn(0.75f, 1.3f)
        val (chs, spans, _) = wordStartEnd(line, fs, opts, measure, opts.biggerAccentWord)
        val r0 = min(w * 0.24f, fs * 2.0f) * (1f + kick * 0.05f)
        val pitch = fs * 1.32f
        val target = sungTo(line, spans, posMs) + lp * r0 * 8f
        easedOff += (target - easedOff) * easeK(0.12f, dt)
        val sway = sin(lineAgeSec * 0.8f) * 0.10f
        val sw = sin(sway); val cw = cos(sway)

        for (c in chs) {
            val turns = (c.at - easedOff) / (TWO_PI_F * r0)
            val th = (TWO_PI_F / 0.45f) * (exp(turns * 0.45f) - 1f) + (if (turns >= 0f) 1f else -1f) * lineAgeSec * 1.4f * (1f - exp(-abs(turns) * 1.4f))
            val r = r0 * exp(-turns * 0.45f)
            val cz = cos(th)
            val k = 1000f / max(100f, 1000f + (1f - cz) * r)
            val rx = sin(th) * r * k
            val ry = (turns * pitch + cz * r * 0.24f) * k - lp * h * 0.45f
            val px = rx * cw - ry * sw
            val py = rx * sw + ry * cw
            val g = sqrt((r / r0).coerceIn(0.05f, 2.2f))
            val op = (if (cz > 0f) 0.34f + 0.66f * cz else 0.02f - 0.06f * cz) * max(0f, 1f - abs(py) / (h * 0.56f)) * (1f - lp)
            if (op <= 0.02f) continue
            val lit = isCharLit(line, posMs, c)
            val col = if (lit && c.isAccent) accent else if (lit) ink else ink.copy(alpha = unlitA)
            drawList.add(
                DrawPiece(
                    z = (cz * 20f).roundToInt(),
                    text = c.s,
                    x = px, y = py,
                    fs = if (c.isAccent) fs * 1.12f else fs,
                    sx = (if (cz < 0f) -1f else 1f) * max(0.06f, abs(cz)) * k * g,
                    sy = k * g,
                    rotRad = sway + if (cz < 0f) -0.10f else 0.10f,
                    colorArgb = col.toArgbWithAlpha(op * col.alpha),
                    glowArgb = accent.toArgbWithAlpha(op * 0.5f),
                    glowRadius = if (lit && cz > 0.35f) 14f else 0f,
                    italic = c.isAccent,
                ),
            )
        }
    }

    /** Black Hole: log spiral round a glowing event horizon with turning accretion disk spokes! */
    private fun renderBlackHole(
        canvas: Canvas, cx: Float, cy: Float, line: NfLine, w: Float, h: Float,
        posMs: Long, nowMs: Double, dt: Float, lp: Float, kick: Float,
        opts: NetherLyricsOptions, measure: (String, Float, Boolean) -> Float,
        ink: Color, accent: Color, secondary: Color, unlitA: Float,
    ) {
        val fs = min(h * 0.11f, w * 0.088f).coerceIn(20f, 68f) * opts.wordSizeScale.coerceIn(0.75f, 1.3f)
        val (chs, spans, _) = wordStartEnd(line, fs, opts, measure, opts.biggerAccentWord)
        val rBig = min(w * 0.38f, h * 0.55f)
        val target = sungTo(line, spans, posMs) + lp * rBig * 5f
        easedOff += (target - easedOff) * easeK(0.11f, dt)
        val se = 0.38f
        val ce = sqrt(1f - se * se)
        val rh = rBig * 0.19f * (1f + kick * 0.06f)
        val bhCy = -h * 0.04f

        // Accretion disk glow & faint turning spokes
        canvas.save()
        canvas.translate(cx, cy + bhCy)
        canvas.scale(1f, se)
        shapePaint.shader = RadialGradient(
            0f, 0f, rBig * 1.15f,
            intArrayOf(
                mixColor(accent, Color.White, 0.25f).toArgbWithAlpha(0.55f * (1f - lp)),
                accent.toArgbWithAlpha(0.30f * (1f - lp)),
                secondary.toArgbWithAlpha(0.12f * (1f - lp)),
                AndroidColor.TRANSPARENT,
            ),
            floatArrayOf(0.12f, 0.28f, 0.58f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawCircle(0f, 0f, rBig * 1.15f, shapePaint)
        shapePaint.shader = null
        canvas.restore()

        // Event horizon core + luminous rim
        shapePaint.color = AndroidColor.argb((240 * (1f - lp)).toInt(), 4, 2, 8)
        canvas.drawCircle(cx, cy + bhCy, rh, shapePaint)
        shapePaint.style = Paint.Style.STROKE
        shapePaint.strokeWidth = 3f + kick * 2f
        shapePaint.color = mixColor(accent, Color.White, 0.25f).toArgbWithAlpha(0.92f * (1f - lp))
        canvas.drawCircle(cx, cy + bhCy, rh, shapePaint)
        shapePaint.style = Paint.Style.FILL

        for (c in chs) {
            val ph = (c.at - easedOff) / rBig
            val r = rBig * exp(0.24f * ph)
            val sn = sin(ph); val cs = cos(ph)
            val z = cs * r
            val k = 1200f / max(80f, 1200f - z * ce)
            val px = sn * r * k
            val py = z * se * k + bhCy
            val sc = min(1.4f, r / rBig)
            val fall = c01((r - rh * 1.1f) / (rh * 0.9f))
            val far = if (ph > 2.6f) max(0f, 1f - (ph - 2.6f) / 1.4f) else 1f
            val op = (if (cs > 0f) 1f else 0.42f) * fall * far * (1f - lp)
            if (op <= 0.02f) continue
            val lit = isCharLit(line, posMs, c)
            val col = if (lit && c.isAccent) accent else if (lit) ink else ink.copy(alpha = unlitA)
            drawList.add(
                DrawPiece(
                    z = if (cs > 0f) 100 + (cs * 10f).roundToInt() else (cs * 10f).roundToInt(),
                    text = c.s,
                    x = px, y = py,
                    fs = if (c.isAccent) fs * 1.12f else fs,
                    sx = max(0.15f, abs(cs)) * k * sc,
                    sy = k * sc,
                    rotRad = 0f,
                    colorArgb = col.toArgbWithAlpha(op * col.alpha),
                    glowArgb = accent.toArgbWithAlpha(op * 0.55f),
                    glowRadius = if (lit && cs > 0f) 12f else 0f,
                    italic = c.isAccent,
                ),
            )
        }
    }

    /** Orbit: THE SUNG WORD HUGE IN THE CENTER (the orb!), full line orbiting on a tilted front-facing ring! */
    private fun renderOrbit(
        canvas: Canvas, cx: Float, cy: Float, line: NfLine, w: Float, h: Float,
        posMs: Long, nowMs: Double, dt: Float, lp: Float, kick: Float,
        opts: NetherLyricsOptions, measure: (String, Float, Boolean) -> Float,
        ink: Color, accent: Color, unlitA: Float,
    ) {
        val activeW = line.activeWordIndex(posMs).coerceAtLeast(0)
        if (activeW != orbitBigWordIdx) {
            orbitBigWordIdx = activeW
            orbitBigBornMs = nowMs
        }
        val r = min(w * 0.44f, h * 0.72f)
        val room = TWO_PI_F * r * 0.92f
        var fs = min(h * 0.085f, 48f) * opts.wordSizeScale.coerceIn(0.75f, 1.25f)
        var res = wordStartEnd(line, fs, opts, measure, opts.biggerAccentWord)
        if (res.third > room) {
            fs *= room / res.third
            res = wordStartEnd(line, fs, opts, measure, opts.biggerAccentWord)
        }
        val (chs, spans, len) = res
        val stretch = (room * 0.60f / len).coerceIn(1f, 1.7f)
        val sp = spans.getOrNull(activeW)
        val here = if (sp != null) (sp[0] + sp[1]) * 0.5f else 0f
        val nextSp = spans.getOrNull(activeW + 1)
        val target = -(here + if (nextSp != null) ((nextSp[0] + nextSp[1]) * 0.5f - here) * line.progressAt(posMs, activeW) * 0.45f else 0f)
        easedOff += (target - easedOff) * easeK(0.12f, dt)

        // Subtle tilted ring path framed below the big center hero word.
        val rx = r * (1f + kick * 0.03f)
        val ry = r * 0.40f
        val ringShiftY = h * 0.04f
        shapePaint.style = Paint.Style.STROKE
        shapePaint.strokeWidth = 2f
        shapePaint.color = accent.toArgbWithAlpha(0.30f * (1f - lp))
        canvas.save()
        canvas.translate(cx, cy + ringShiftY)
        canvas.rotate(-9f)
        canvas.drawOval(-rx, -ry, rx, ry, shapePaint)
        canvas.restore()
        shapePaint.style = Paint.Style.FILL

        // Center orb: crystal-clear sung word elevated cleanly above the front orbiting arc!
        val bigMax = min(h * 0.21f, 122f) * opts.wordSizeScale.coerceIn(0.8f, 1.25f)
        line.words.getOrNull(activeW)?.let { wObj ->
            val pop = backOut(((nowMs - orbitBigBornMs) / 380.0).toFloat())
            val em = opts.biggerAccentWord && wObj.isAccent
            val wordTxt = formatWord(wObj.text, em, opts)
            val mw = max(1f, measure(wordTxt, bigMax, em))
            val bigFs = if (mw > w * 0.72f) bigMax * (w * 0.72f / mw) else bigMax
            drawList.add(
                DrawPiece(
                    z = 150,
                    text = wordTxt,
                    x = 0f, y = -h * 0.03f,
                    fs = bigFs,
                    sx = pop * (1f + kick * 0.04f),
                    sy = pop * (1f + kick * 0.04f),
                    rotRad = 0f,
                    colorArgb = (if (em) accent else ink).toArgbWithAlpha(1f - lp),
                    glowArgb = accent.toArgbWithAlpha(0.55f * (1f - lp)),
                    glowRadius = 18f,
                    italic = em,
                ),
            )
        }

        // Orbiting line letters: only front arc (< 90°) shown, zero reversed letters, cleanly framing below center word!
        for (c in chs) {
            val th = (c.at + easedOff) * stretch / r
            if (abs(th) >= PI_F * 0.48f) continue
            val cs = cos(th)
            val op = c01((cs - 0.10f) / 0.45f) * (1f - lp)
            if (op <= 0.02f) continue
            val px = sin(th) * rx
            val py = cs * ry + bigMax * 0.36f + ringShiftY
            val k = 1100f / (1100f + rx - cs * rx * 0.8f)
            val lit = isCharLit(line, posMs, c)
            val col = if (lit) accent else ink.copy(alpha = unlitA)
            drawList.add(
                DrawPiece(
                    z = 200 + (cs * 10f).roundToInt(),
                    text = c.s,
                    x = px * k, y = py * k + fs * 0.4f,
                    fs = fs,
                    sx = max(0.1f, cs) * k,
                    sy = k,
                    rotRad = -0.15f,
                    colorArgb = col.toArgbWithAlpha(op * col.alpha),
                    glowArgb = accent.toArgbWithAlpha(op * 0.4f),
                    glowRadius = if (lit) 10f else 0f,
                ),
            )
        }
    }

    /** Atom: 3 crossing tilted electron orbits; each word flies INTO center as the huge nucleus when sung! */
    private fun renderAtom(
        canvas: Canvas, cx: Float, cy: Float, line: NfLine, w: Float, h: Float,
        posMs: Long, nowMs: Double, lineAgeSec: Float, lp: Float, kick: Float,
        opts: NetherLyricsOptions, measure: (String, Float, Boolean) -> Float,
        ink: Color, accent: Color, secondary: Color, unlitA: Float,
    ) {
        val ax = min(w * 0.41f, h * 0.62f)
        val ay = h * 0.24f
        val show = eOut(lineAgeSec / 0.55f)
        val rolls = floatArrayOf(0f, 60f, -60f)
        shapePaint.style = Paint.Style.STROKE
        shapePaint.strokeWidth = 2f
        for (j in 0 until min(3, max(1, line.words.size))) {
            shapePaint.color = (if (j == 1) secondary else accent).toArgbWithAlpha(0.28f * show * (1f - lp))
            canvas.save()
            canvas.translate(cx, cy)
            canvas.rotate(rolls[j] + sin(nowMs / 4000.0 + j * 2.1).toFloat() * 7f)
            canvas.drawOval(-ax, -ay, ax, ay, shapePaint)
            canvas.restore()
        }
        shapePaint.style = Paint.Style.FILL

        val n = line.words.size
        val activeW = line.activeWordIndex(posMs).coerceAtLeast(0)
        val bigMax = min(h * 0.20f, 114f) * opts.wordSizeScale.coerceIn(0.8f, 1.25f)
        val smallFs = min(h * 0.056f, 32f)
        val tSec = nowMs / 1000.0

        for (i in 0 until n) {
            val wObj = line.words[i]
            val em = opts.biggerAccentWord && wObj.isAccent
            val wordTxt = formatWord(wObj.text, em, opts)
            val isAct = i == activeW
            val nextStart = line.words.getOrNull(i + 1)?.startMs ?: Long.MAX_VALUE
            val cIn = if (posMs < wObj.startMs) 0f else backOut((posMs - wObj.startMs) / 380f)
            val cOut = if (posMs < nextStart) 0f else eOut((posMs - nextStart) / 380f)
            val centerFactor = (cIn * (1f - cOut)).coerceIn(0f, 1.15f)

            val shell = i % 3
            val dir = if (shell == 1) -1f else 1f
            val countInShell = max(1, (n + 2) / 3)
            val ang = dir * ((i / 3).toFloat() / countInShell * TWO_PI_F + (tSec * (0.34 + shell * 0.05)).toFloat()) + shell * 0.9f
            val rollRad = rolls[shell] * PI_F / 180f
            val ox = cos(ang) * ax
            val oy = sin(ang) * ay
            val rx = ox * cos(rollRad) - oy * sin(rollRad)
            val ry = ox * sin(rollRad) + oy * cos(rollRad)

            val px = rx * (1f - centerFactor.coerceIn(0f, 1f))
            val py = ry * (1f - centerFactor.coerceIn(0f, 1f))
            val fitBig = bigMax * min(1f, (w * 0.72f) / max(1f, measure(wordTxt, bigMax, em)))
            val fsNow = smallFs + (fitBig - smallFs) * centerFactor.coerceIn(0f, 1f)
            val col = if (isAct || em) accent else if (posMs >= wObj.startMs) ink else ink.copy(alpha = unlitA)
            val op = (if (isAct) 1f else 0.55f + 0.35f * sin01(ang)) * (1f - lp) * show
            drawList.add(
                DrawPiece(
                    z = if (centerFactor > 0.4f) 250 else 100 + (sin(ang) * 10f).roundToInt(),
                    text = wordTxt,
                    x = px, y = py,
                    fs = fsNow,
                    sx = 1f + if (isAct) kick * 0.04f else 0f,
                    sy = 1f + if (isAct) kick * 0.04f else 0f,
                    rotRad = 0f,
                    colorArgb = col.toArgbWithAlpha(op * col.alpha),
                    glowArgb = accent.toArgbWithAlpha(op * 0.55f),
                    glowRadius = if (isAct) 16f else 0f,
                    italic = em,
                ),
            )
        }
    }

    /** Swarm: letters orbit organically UNTIL sung, then FLY HOME into a crisp readable 1–3 row block! */
    private fun renderSwarm(
        line: NfLine, w: Float, h: Float, posMs: Long, nowMs: Double, lp: Float, kick: Float,
        opts: NetherLyricsOptions, measure: (String, Float, Boolean) -> Float,
        ink: Color, accent: Color, unlitA: Float,
    ) {
        val (fs, chs) = layoutReadableBlock(line, w * 0.90f, h * 0.80f, opts, measure)
        val tSec = nowMs / 1000.0
        val mm = min(w, h)
        for (c in chs) {
            val wObj = line.words[c.wordIdx]
            val lit = isCharLit(line, posMs, c)
            val g = if (!lit) 0f else backOut(((posMs - wObj.startMs) / 480f).coerceIn(0f, 1f))
            val orbitR = (0.18f + c.r0 * 0.28f) * mm * (1f + kick * 0.14f)
            val ang = (c.r2 * TWO_PI_F + tSec * (if (c.r1 < 0.5f) -1.0 else 1.0) * (0.45 + c.r3 * 0.6)).toFloat()
            val fx = cos(ang) * orbitR
            val fy = sin(ang) * orbitR * 0.7f
            var px = fx + (c.homeX - fx) * g
            var py = fy + (c.homeY - fy) * g
            var rot = (1f - g) * (c.r4 - 0.5f) * 3.0f
            var sc = 0.65f + 0.35f * g
            var op = (0.35f + 0.65f * g) * (1f - lp)
            if (lp > 0f) {
                val len = max(1f, hypot(c.homeX, c.homeY))
                px += (c.homeX / len) * lp * w * 0.5f
                py += (c.homeY / len) * lp * h * 0.4f
                rot += lp * 2.5f * (c.r5 - 0.5f)
                sc *= 1f + lp * 1.4f
            }
            val col = if (lit && c.isAccent) accent else if (lit) ink else ink.copy(alpha = unlitA)
            drawList.add(
                DrawPiece(
                    z = (g * 60f).roundToInt(),
                    text = c.s,
                    x = px, y = py,
                    fs = if (c.isAccent) fs * 1.12f else fs,
                    sx = sc, sy = sc,
                    rotRad = rot,
                    colorArgb = col.toArgbWithAlpha(op * col.alpha),
                    glowArgb = accent.toArgbWithAlpha(op * 0.52f),
                    glowRadius = if (lit) 12f else 0f,
                    italic = c.isAccent,
                ),
            )
        }
    }

    /** Subtle prev/next context lines for 2D shapes, returning obstacle rects for emoji collision avoidance. */
    private fun drawShapeContextLines(
        canvas: Canvas,
        w: Float,
        cx: Float,
        prevY: Float,
        nextY: Float,
        prevLine: NfLine?,
        nextLine: NfLine?,
        accent: Color,
        ink: Color,
        opts: NetherLyricsOptions,
        typeface: Typeface,
    ): List<RectF> {
        val obs = ArrayList<RectF>(2)
        paint.typeface = typeface
        val maxFs = min(w * 0.044f, 26f)
        if (prevLine != null && opts.linesAround.showPrev && prevY > 20f) {
            paint.textSize = maxFs
            val mw = max(1f, paint.measureText(prevLine.text))
            val fs = if (mw > w * 0.80f) maxFs * (w * 0.80f / mw) else maxFs
            paint.textSize = fs
            val tw = paint.measureText(prevLine.text)
            paint.color = ink.toArgbWithAlpha(0.32f)
            canvas.drawText(prevLine.text, cx, prevY - (paint.descent() + paint.ascent()) * 0.5f, paint)
            obs.add(RectF(cx - tw * 0.5f, prevY - fs * 0.7f, cx + tw * 0.5f, prevY + fs * 0.7f))
        }
        if (nextLine != null && opts.linesAround.showNext) {
            paint.textSize = maxFs
            val mw = max(1f, paint.measureText(nextLine.text))
            val fs = if (mw > w * 0.80f) maxFs * (w * 0.80f / mw) else maxFs
            paint.textSize = fs
            val tw = paint.measureText(nextLine.text)
            paint.color = mixColor(ink, accent, 0.34f).toArgbWithAlpha(0.42f)
            canvas.drawText(nextLine.text, cx, nextY - (paint.descent() + paint.ascent()) * 0.5f, paint)
            obs.add(RectF(cx - tw * 0.5f, nextY - fs * 0.7f, cx + tw * 0.5f, nextY + fs * 0.7f))
        }
        return obs
    }

    /** Computes screen-space bounding boxes + word-anchored emoji triggers from a readable block layout. */
    private fun collectWordAnchors(
        line: NfLine,
        chs: List<PlacedCh>,
        cx: Float,
        cy: Float,
        fs: Float,
    ): Pair<List<RectF>, List<NetherEmojiEngine.WordAnchor>> {
        val rects = ArrayList<RectF>(line.words.size)
        val anchors = ArrayList<NetherEmojiEngine.WordAnchor>(3)
        for (wi in line.words.indices) {
            var minX = Float.MAX_VALUE
            var maxX = -Float.MAX_VALUE
            var minY = Float.MAX_VALUE
            var maxY = -Float.MAX_VALUE
            var found = false
            for (c in chs) {
                if (c.wordIdx == wi) {
                    minX = min(minX, cx + c.homeX - c.half)
                    maxX = max(maxX, cx + c.homeX + c.half)
                    minY = min(minY, cy + c.homeY - fs * 0.58f)
                    maxY = max(maxY, cy + c.homeY + fs * 0.54f)
                    found = true
                }
            }
            val r = if (found) RectF(minX, minY, maxX, maxY) else RectF()
            rects.add(r)
            val code = line.words[wi].emojiCode
            if (found && code != null) {
                anchors.add(NetherEmojiEngine.WordAnchor(wi, code, line.words[wi].startMs, r, wi == line.words.lastIndex))
            }
        }
        return rects to anchors
    }

    /** Faithful Fireworks (`shape.rs:602-722`): 9-seg rocket trail, shed sparks, dual burst flash, 48 streaked cooling stars + crackle! */
    private fun renderFireworks(
        canvas: Canvas, context: Context, cx: Float, cy: Float, line: NfLine,
        prevLine: NfLine?, nextLine: NfLine?, w: Float, h: Float,
        posMs: Long, nowMs: Double, lp: Float, kick: Float,
        opts: NetherLyricsOptions, measure: (String, Float, Boolean) -> Float,
        playerTypeface: Typeface, italicFace: Typeface,
        ink: Color, accent: Color, secondary: Color, unlitA: Float,
    ) {
        val (fs, chs) = layoutReadableBlock(line, w * 0.90f, h * 0.72f, opts, measure)
        val mm = min(w, h)
        val minY = chs.minOfOrNull { cy + it.homeY } ?: cy
        val maxY = chs.maxOfOrNull { cy + it.homeY } ?: cy
        val ctxObs = drawShapeContextLines(canvas, w, cx, minY - fs * 1.65f, maxY + fs * 1.75f, prevLine, nextLine, accent, ink, opts, playerTypeface)
        val (wordRects, anchors) = collectWordAnchors(line, chs, cx, cy, fs)

        shapePaint.style = Paint.Style.FILL
        shapePaint.strokeCap = Paint.Cap.ROUND

        for (wi in line.words.indices) {
            val wObj = line.words[wi]
            val dtSec = (posMs - wObj.startMs) / 1000f
            val wordChs = chs.filter { it.wordIdx == wi }
            if (wordChs.isEmpty()) continue
            val wcx = wordChs.map { it.homeX }.average().toFloat()
            val wcy = wordChs.map { it.homeY }.average().toFloat()
            val g = if (dtSec < 0f) 0f else ((1f - exp(-6f * dtSec.coerceAtMost(1f) / 0.55f)) / (1f - exp(-6f)))

            // Rising comet shell (9-segment tapered hot trail + 10 shed falling sparks).
            if (dtSec in -0.58f..-0.01f && lp == 0f) {
                val u = -dtSec / 0.58f
                val sway = sin(wi * 2.3f) * 8f
                val y0 = cy + h * 0.52f
                fun shellAt(uu: Float): Pair<Float, Float> {
                    val sx = cx + wcx + sway * uu * uu + sin(uu * 11f + wi) * 2f * uu
                    val sy = y0 + (cy + wcy - y0) * (1f - uu * uu)
                    return sx to sy
                }
                for (j in 0 until 9) {
                    val ua = min(1f, u + j * 0.036f)
                    val ub = min(1f, u + (j + 1) * 0.036f)
                    val k = 1f - j / 9f
                    val (ax, ay) = shellAt(ua)
                    val (bx, by) = shellAt(ub)
                    shapePaint.strokeWidth = max(1f, 5.5f * k)
                    shapePaint.color = mixColor(accent, Color(1f, 0.92f, 0.78f), k).toArgbWithAlpha(k * k * 0.92f)
                    canvas.drawLine(ax, ay, bx, by, shapePaint)
                }
                val sRand = NetherRand(wi * 7919 + 1)
                for (j in 0 until 10) {
                    val us = (j + sRand.nextFloat()) / 10f
                    val dx = sRand.nextRange(-18f, 18f)
                    val life = sRand.nextRange(0.24f, 0.44f)
                    val age = (us - u) * 0.58f
                    if (age !in 0f..life) continue
                    val (px, py) = shellAt(us)
                    val sk = 1f - age / life
                    shapePaint.color = Color(1f, 0.89f, 0.70f).toArgbWithAlpha(sk * 0.85f)
                    canvas.drawCircle(px + dx * age, py + 0.55f * h * age * age, 1.8f + sk * 1.4f, shapePaint)
                }
                val (hx, hy) = shellAt(u)
                shapePaint.color = accent.toArgbWithAlpha(0.45f)
                canvas.drawCircle(hx, hy, 11f, shapePaint)
                shapePaint.color = AndroidColor.WHITE
                canvas.drawCircle(hx, hy, 3.2f, shapePaint)
            }

            // Starburst flash + 48 cooling stars with motion-blur streak tails & crackle glints.
            if (dtSec in 0f..2.0f && lp == 0f) {
                val bx = cx + wcx
                val by = cy + wcy
                val fl = max(0f, 1f - dtSec / 0.65f).pow(2)
                if (fl > 0.01f) {
                    shapePaint.shader = RadialGradient(
                        bx, by, max(12f, h * 0.34f),
                        intArrayOf(accent.toArgbWithAlpha(0.32f * fl), AndroidColor.TRANSPARENT),
                        null, Shader.TileMode.CLAMP,
                    )
                    canvas.drawCircle(bx, by, max(12f, h * 0.34f), shapePaint)
                    val f2 = max(0f, 1f - dtSec / 0.28f).pow(2)
                    if (f2 > 0.01f) {
                        val cr = max(8f, h * 0.055f * (1f + 4f * dtSec))
                        shapePaint.shader = RadialGradient(
                            bx, by, cr,
                            intArrayOf(AndroidColor.argb((175 * f2).toInt(), 255, 250, 240), AndroidColor.TRANSPARENT),
                            null, Shader.TileMode.CLAMP,
                        )
                        canvas.drawCircle(bx, by, cr, shapePaint)
                    }
                    shapePaint.shader = null
                }

                val k = 2.6f
                val grav = 0.52f * h
                val hot = (1f - dtSec / 0.35f).coerceIn(0f, 1f)
                val rand = NetherRand(wi * 3571 + 99)
                for (s in 0 until 48) {
                    val ang = rand.nextFloat() * TWO_PI_F
                    val spd = mm * (0.28f + rand.nextFloat() * 0.34f)
                    val vx = cos(ang) * spd
                    val vy = sin(ang) * spd
                    val isSec = rand.nextFloat() < 0.32f
                    val life = 0.72f + rand.nextFloat() * 0.78f
                    val crackle = rand.nextFloat() < 0.36f
                    val ph = rand.nextFloat()
                    if (dtSec > life + if (crackle) 0.28f else 0f) continue
                    val col = if (isSec) secondary else accent
                    val tCur = min(dtSec, life)
                    val d = (1f - exp(-k * tCur)) / k
                    val px = bx + vx * d
                    val py = by + (grav / k) * tCur + (vy - grav / k) * d
                    if (dtSec <= life) {
                        val al = (1f - (dtSec / life).pow(3)).coerceIn(0f, 1f)
                        val tTail = max(0f, tCur - 0.11f)
                        val dtTail = (1f - exp(-k * tTail)) / k
                        val tx = bx + vx * dtTail
                        val ty = by + (grav / k) * tTail + (vy - grav / k) * dtTail
                        val strokeW = (1.8f + 1.8f * ph) * (0.55f + 0.45f * al)
                        val headCol = mixColor(col, Color.White, 0.28f + 0.72f * hot)
                        shapePaint.strokeWidth = strokeW
                        shapePaint.color = headCol.toArgbWithAlpha(al)
                        canvas.drawLine(tx, ty, px, py, shapePaint)
                        shapePaint.color = col.toArgbWithAlpha(0.32f * al)
                        canvas.drawCircle(px, py, strokeW * 2.4f, shapePaint)
                        shapePaint.color = headCol.toArgbWithAlpha(al)
                        canvas.drawCircle(px, py, strokeW * 0.65f, shapePaint)
                    }
                    // Crackle strobing glints near end of star lifetime.
                    if (crackle && dtSec > life * 0.62f) {
                        val step = ((dtSec * 24f + ph * 7f).toInt())
                        val r = abs(sin(step * 12.9898f + ph * 78.233f) * 43758.547f) % 1f
                        if (r > 0.46f) {
                            val fall = max(0f, dtSec - life)
                            val qy = py + 0.5f * grav * fall * fall
                            val ck = (1f - fall / 0.28f).coerceIn(0f, 1f)
                            val ca = r * TWO_PI_F * 3f
                            shapePaint.strokeWidth = 1.4f
                            shapePaint.color = AndroidColor.argb((230 * ck).toInt(), 255, 255, 255)
                            for (m in 0 until 3) {
                                val dx = cos(ca + m * 2.1f) * (3f + 5f * r)
                                val dy = sin(ca + m * 2.1f) * (3f + 5f * r)
                                canvas.drawLine(px + dx * 0.35f, qy + dy * 0.35f, px + dx, qy + dy, shapePaint)
                            }
                        }
                    }
                }
            }

            for (c in wordChs) {
                val spin = (c.r4 - 0.5f) * 4.2f
                val xx = if (dtSec < 0f) c.homeX else wcx + (c.homeX - wcx) * g + (c.r0 - 0.5f) * lp * fs * 2.2f
                val yy = if (dtSec < 0f) c.homeY else wcy + (c.homeY - wcy) * g + lp * lp * h * (0.62f + c.r1 * 0.3f)
                val sc = if (dtSec < 0f) 0.94f else 0.35f + 0.65f * g
                val rot = (if (dtSec < 0f) 0f else spin * (1f - g)) + lp * spin * 1.4f
                val op = (if (dtSec < 0f) max(0.32f, unlitA) else min(1f, 0.55f + dtSec * 4f)) * (1f - lp).pow(2)
                val col = if (dtSec >= 0f && c.isAccent) accent else if (dtSec >= 0f) ink else ink.copy(alpha = max(0.32f, unlitA))
                drawList.add(
                    DrawPiece(
                        z = 10,
                        text = c.s,
                        x = xx, y = yy,
                        fs = if (c.isAccent) fs * 1.12f else fs,
                        sx = sc, sy = sc,
                        rotRad = rot,
                        colorArgb = col.toArgbWithAlpha(op * col.alpha),
                        glowArgb = accent.toArgbWithAlpha(op * 0.62f),
                        glowRadius = if (dtSec in 0f..0.9f) 16f else 0f,
                        italic = c.isAccent,
                    ),
                )
            }
        }
        // Persistent word-anchored 3D Fluent Emojis.
        NetherEmojiEngine.drawWordAnchoredReactions(
            canvas, context, anchors, posMs, nowMs, kick,
            sizePx = (fs * 1.18f).coerceIn(46f, 110f),
            stageWidth = w, stageHeight = h, opts = opts,
            wordObstacles = wordRects, extraObstacles = ctxObs,
            alpha = (1f - lp * 1.5f).coerceIn(0f, 1f),
        )
    }

    /** Spiral: logarithmic whirlpool (`e^(-0.2 * a)`) with subtle guide arc & focal halo ring at 12 o'clock! */
    private fun renderSpiral(
        canvas: Canvas, cx: Float, cy: Float, line: NfLine, w: Float, h: Float,
        posMs: Long, dt: Float, lp: Float, kick: Float,
        opts: NetherLyricsOptions, measure: (String, Float, Boolean) -> Float,
        ink: Color, accent: Color, unlitA: Float,
    ) {
        val m = min(w * 0.85f, h)
        val r = m * 0.34f * (1f + kick * 0.04f)
        val spiralCy = h * 0.09f
        val b = 0.20f
        val k = r * sqrt(1f + b * b)
        val fs = min(m * 0.14f, 88f) * opts.wordSizeScale.coerceIn(0.75f, 1.3f)
        val (chs, spans, _) = wordStartEnd(line, fs, opts, measure, opts.biggerAccentWord)
        val target = sungTo(line, spans, posMs) + lp * k * 5f
        easedOff += (target - easedOff) * easeK(0.11f, dt)

        // Subtle logarithmic spiral guide arc + focal bloom ring at 12 o'clock.
        shardPath.reset()
        for (step in 0..72) {
            val a = -0.8f + step * 0.14f
            val sc = exp(-b * a)
            val gx = cx + sin(a) * r * sc
            val gy = cy + spiralCy - cos(a) * r * sc
            if (step == 0) shardPath.moveTo(gx, gy) else shardPath.lineTo(gx, gy)
        }
        shapePaint.style = Paint.Style.STROKE
        shapePaint.strokeWidth = 2f
        shapePaint.color = accent.toArgbWithAlpha(0.18f * (1f - lp))
        canvas.drawPath(shardPath, shapePaint)
        shapePaint.style = Paint.Style.FILL
        val fx = cx
        val fy = cy + spiralCy - r
        shapePaint.shader = RadialGradient(
            fx, fy, max(12f, fs * 1.15f),
            intArrayOf(accent.toArgbWithAlpha((0.26f + kick * 0.12f) * (1f - lp)), AndroidColor.TRANSPARENT),
            null, Shader.TileMode.CLAMP,
        )
        canvas.drawCircle(fx, fy, max(12f, fs * 1.15f), shapePaint)
        shapePaint.shader = null

        for (c in chs) {
            val a = (c.at - easedOff) / k
            val sc = exp(-b * a)
            val px = sin(a) * r * sc
            val py = spiralCy - cos(a) * r * sc
            val op = (if (a < 0f) 1f + a / 2.6f else (sc - 0.04f) / 0.16f) * (1f - lp) * softEdge(px, py, w * 0.5f, h * 0.5f, fs * 0.5f * sc)
            if (op <= 0.02f || sc > 2.2f) continue
            val lit = isCharLit(line, posMs, c)
            val col = if (lit && c.isAccent) accent else if (lit) ink else ink.copy(alpha = unlitA)
            drawList.add(
                DrawPiece(
                    z = (sc * 20f).roundToInt(),
                    text = c.s,
                    x = px, y = py,
                    fs = if (c.isAccent) fs * 1.12f else fs,
                    sx = sc, sy = sc,
                    rotRad = a + atan(b),
                    colorArgb = col.toArgbWithAlpha(op * col.alpha),
                    glowArgb = accent.toArgbWithAlpha(op * 0.56f),
                    glowRadius = if (lit && abs(a) < 1.2f) 16f else 0f,
                    italic = c.isAccent,
                ),
            )
        }
    }

    /** Ribbon: smooth flowing 3D wave ribbon centered on the sung letter! */
    private fun renderRibbon(
        line: NfLine, w: Float, h: Float, posMs: Long, t: Float, dt: Float, kick: Float,
        opts: NetherLyricsOptions, measure: (String, Float, Boolean) -> Float,
        ink: Color, accent: Color, secondary: Color, unlitA: Float,
    ) {
        val fs = min(h * 0.125f, w * 0.095f).coerceIn(26f, 72f) * opts.wordSizeScale.coerceIn(0.75f, 1.3f)
        val (chs, spans, _) = wordStartEnd(line, fs, opts, measure, opts.biggerAccentWord)
        val target = sungTo(line, spans, posMs)
        easedOff += (target - easedOff) * easeK(0.14f, dt)
        for (c in chs) {
            val dx = c.at - easedOff
            if (abs(dx) > w * 0.65f) continue
            val u = dx / (w * 0.35f)
            val py = sin(u * 2.1f + t * 1.6f) * h * 0.11f
            val pz = cos(u * 1.8f + t * 1.2f) * 200f
            val k = 1000f / (1000f + pz)
            val lit = isCharLit(line, posMs, c)
            val op = (1f - (abs(dx) / (w * 0.62f)).pow(2)).coerceIn(0f, 1f) * (0.4f + 0.6f * k.coerceIn(0f, 1.2f))
            if (op <= 0.02f) continue
            val col = if (lit && c.isAccent) accent else if (lit) ink else secondary.copy(alpha = unlitA + 0.15f)
            drawList.add(
                DrawPiece(
                    z = (-pz).roundToInt(),
                    text = c.s,
                    x = dx * k, y = py * k,
                    fs = if (c.isAccent) fs * 1.12f else fs,
                    sx = k * (1f + if (lit) kick * 0.03f else 0f), sy = k,
                    rotRad = cos(u * 2.1f + t * 1.6f) * 0.24f,
                    colorArgb = col.toArgbWithAlpha(op * col.alpha),
                    glowArgb = accent.toArgbWithAlpha(op * 0.45f),
                    glowRadius = if (lit) 12f else 0f,
                    italic = c.isAccent,
                ),
            )
        }
    }

    /** Faithful Wave (`easy.rs:659-705`): bezier word entrance, sung lift, smooth 0.15s per-letter fade, context lines & 3D Emojis! */
    private fun renderWave(
        canvas: Canvas, context: Context, cx: Float, cy: Float, line: NfLine,
        prevLine: NfLine?, nextLine: NfLine?, w: Float, h: Float,
        posMs: Long, nowMs: Double, lineAgeSec: Float, t: Float, kick: Float,
        opts: NetherLyricsOptions, measure: (String, Float, Boolean) -> Float,
        playerTypeface: Typeface, italicFace: Typeface,
        ink: Color, accent: Color, unlitA: Float,
    ) {
        val (fs, chs) = layoutReadableBlock(line, w * 0.90f, h * 0.72f, opts, measure)
        val minY = chs.minOfOrNull { cy + it.homeY } ?: cy
        val maxY = chs.maxOfOrNull { cy + it.homeY } ?: cy
        val ctxObs = drawShapeContextLines(canvas, w, cx, minY - fs * 1.65f, maxY + fs * 1.75f, prevLine, nextLine, accent, ink, opts, playerTypeface)
        val (wordRects, anchors) = collectWordAnchors(line, chs, cx, cy, fs)

        val activeW = line.activeWordIndex(posMs).coerceAtLeast(0)
        val liftMul = opts.wordLift.factor
        val riseMul = opts.wordEntrance.factor

        for ((idx, c) in chs.withIndex()) {
            val wObj = line.words.getOrNull(c.wordIdx) ?: continue
            val span = max(50L, wObj.endMs - wObj.startMs).toFloat()
            val litAtMs = wObj.startMs + span * ((c.charIdx + 0.5f) / max(1, c.charCount))
            val litFade = ((posMs - litAtMs) / 150f).coerceIn(0f, 1f)
            val enter = cubicBezierAt(0.2f, 0.9f, 0.3f, 1.0f, (lineAgeSec - c.wordIdx * 0.018f) / 0.40f)
            val isActWord = c.wordIdx == activeW
            val v = sin(lineAgeSec * 4.4f + idx * 0.46f)
            val size = if (c.isAccent) fs * 1.12f else fs
            val dy = -size * 0.16f * v + (1f - enter) * 0.32f * fs * riseMul + if (isActWord) -size * 0.06f * liftMul else 0f
            val rot = -0.072f * v
            val litColor = if (c.isAccent) accent else ink
            val unlitColor = ink.copy(alpha = unlitA)
            val col = mixColor(unlitColor, litColor, litFade)
            val sc = (if (isActWord) 1.05f + kick * 0.04f else 0.98f)
            drawList.add(
                DrawPiece(
                    z = if (isActWord) 12 else 0,
                    text = c.s,
                    x = c.homeX, y = c.homeY + dy,
                    fs = size,
                    sx = sc, sy = sc,
                    rotRad = rot,
                    colorArgb = col.toArgbWithAlpha(col.alpha * enter),
                    glowArgb = accent.toArgbWithAlpha(0.58f * litFade * enter),
                    glowRadius = if (isActWord && litFade > 0.1f) 16f else if (litFade > 0.6f) 8f else 0f,
                    italic = c.isAccent,
                ),
            )
        }
        NetherEmojiEngine.drawWordAnchoredReactions(
            canvas, context, anchors, posMs, nowMs, kick,
            sizePx = (fs * 1.18f).coerceIn(46f, 110f),
            stageWidth = w, stageHeight = h, opts = opts,
            wordObstacles = wordRects, extraObstacles = ctxObs,
        )
    }

    /**
     * Faithful Shatter 2D (`easy.rs:712-985`):
     * cracks every word into glass polygon shards flying in from 3D depth, renders translucent
     * specular-beveled glass facets + `clipPath`-sliced text + RGB chromatic split + white crack
     * flashes as letters snap home, then fires 13 jagged forking lightning cracks on exit!
     */
    private fun renderShatter(
        canvas: Canvas, context: Context, cx: Float, cy: Float, line: NfLine,
        prevLine: NfLine?, nextLine: NfLine?, w: Float, h: Float,
        posMs: Long, nowMs: Double, lineAgeSec: Float, lp: Float, kick: Float,
        opts: NetherLyricsOptions, measure: (String, Float, Boolean) -> Float,
        playerTypeface: Typeface, italicFace: Typeface,
        ink: Color, accent: Color, secondary: Color, unlitA: Float,
    ) {
        val (fs, chs) = layoutReadableBlock(line, w * 0.88f, h * 0.72f, opts, measure)
        val minY = chs.minOfOrNull { cy + it.homeY } ?: cy
        val maxY = chs.maxOfOrNull { cy + it.homeY } ?: cy
        val ctxObs = if (lp < 0.05f) {
            drawShapeContextLines(canvas, w, cx, minY - fs * 1.65f, maxY + fs * 1.75f, prevLine, nextLine, accent, ink, opts, playerTypeface)
        } else emptyList()
        val (wordRects, anchors) = collectWordAnchors(line, chs, cx, cy, fs)

        // Build & cache deterministic radial glass shards for each word on this line.
        val key = (line.sourceIndex.toLong() shl 20) xor (line.words.size.toLong() shl 8) xor fs.toInt().toLong()
        if (cachedShardKey != key) {
            cachedShardKey = key
            cachedWordShards = line.words.indices.map { wi ->
                val wr = wordRects[wi]
                val aspect = (wr.width() / max(1f, wr.height())).coerceIn(0.6f, 8f)
                buildWordShards(seed = line.sourceIndex * 997 + wi * 31, wordIdx = wi, aspect = aspect)
            }
        }

        // Exit lightning cracks shooting outward across the stage from the last word.
        if (lp > 0.005f) {
            val hitRect = wordRects.lastOrNull() ?: RectF(cx - 20f, cy - 20f, cx + 20f, cy + 20f)
            drawShatterCracks(canvas, hitRect.centerX(), hitRect.centerY(), w, lp, line.sourceIndex * 4099 + 17, accent)
        }

        val vis = (1f - lp * lp).coerceIn(0f, 1f)
        val tSec = (nowMs / 1000.0).toFloat()

        for (wi in line.words.indices) {
            val wObj = line.words[wi]
            val wr = wordRects[wi]
            if (wr.isEmpty) continue
            val em = opts.biggerAccentWord && wObj.isAccent
            val wordText = formatWord(wObj.text, em, opts)
            val wordFs = if (em) fs * 1.12f else fs
            val face = if (em) italicFace else playerTypeface
            paint.typeface = face
            paint.textSize = wordFs
            val textBaseY = wr.centerY() - (paint.descent() + paint.ascent()) * 0.5f

            val sung = posMs >= wObj.startMs
            val ageSince = (posMs - wObj.startMs) / 1000f
            val snap = if (sung) backOut((ageSince / 0.40f).coerceIn(0f, 1f)) else 0f
            val drawBack = if (!sung && ageSince > -0.35f) eOut((ageSince + 0.35f) / 0.35f) else 0f
            val enter = eOut((lineAgeSec - wi * 0.05f) / 0.42f)
            val shards = cachedWordShards.getOrNull(wi) ?: continue

            for (sh in shards) {
                val sway = sin(tSec * 0.9f + sh.r4 * 6f)
                val shake = sin(tSec * 47f + sh.r5 * 9f) * drawBack * fs * 0.04f
                val apart = ((1f - snap) * (1f + 0.5f * drawBack + 0.4f * kick)).coerceIn(0f, 1.5f)
                val come = 1f - enter
                var ox = (sh.r0 * 0.14f * fs + shake) * apart + sh.r0 * fs * 1.4f * come
                var oy = (sh.r1 * 0.10f * fs + sway * fs * 0.03f) * apart + sh.r1 * fs * 1.0f * come
                var rotDeg = (sh.r2 * 18f + sway * 5f) * apart + sh.r2 * 95f * come
                var sc = 1f - come * 0.25f

                if (lp > 0f) {
                    val fly = lp * lp
                    val spd = (0.35f + sh.r3 * 0.55f) * w * 0.65f
                    ox += sh.dirX * spd * fly
                    oy += sh.dirY * spd * 0.72f * fly + fly * h * 0.38f
                    rotDeg += sh.r2 * 220f * lp
                    sc *= 1f + lp * 0.55f
                }

                // Construct shard polygon in screen coordinates.
                val scx = wr.left + sh.cx * wr.width()
                val scy = wr.top + sh.cy * wr.height()
                shardPath.reset()
                for (pi in sh.polyX.indices) {
                    val px = wr.left + sh.polyX[pi] * wr.width()
                    val py = wr.top + sh.polyY[pi] * wr.height()
                    if (pi == 0) shardPath.moveTo(px, py) else shardPath.lineTo(px, py)
                }
                shardPath.close()

                val crackFlash = if (sung && ageSince in 0.02f..0.28f && lp == 0f) {
                    exp(-(ageSince - 0.02f) / 0.11f)
                } else 0f
                val litCol = if (sung && em) accent else if (sung) ink else ink.copy(alpha = max(0.30f, unlitA))

                canvas.save()
                canvas.translate(ox, oy)
                canvas.rotate(rotDeg, scx, scy)
                canvas.scale(sc, sc, scx, scy)

                // Translucent tinted glass body while apart or shattering.
                val glassAlpha = (apart * 0.20f + lp * 0.22f).coerceIn(0f, 0.38f) * vis
                if (glassAlpha > 0.01f) {
                    shapePaint.style = Paint.Style.FILL
                    shapePaint.color = mixColor(if (sh.r4 > 0.5f) accent else secondary, Color.White, 0.35f + crackFlash * 0.5f)
                        .toArgbWithAlpha(glassAlpha)
                    canvas.drawPath(shardPath, shapePaint)
                }

                // Real glass-clipped glyphs + subtle chromatic RGB split when displaced.
                canvas.save()
                canvas.clipPath(shardPath)
                val split = (apart * 0.045f + lp * 0.08f) * fs
                if (split > 0.8f) {
                    paint.color = accent.toArgbWithAlpha(0.42f * vis)
                    canvas.drawText(wordText, wr.centerX() + split, textBaseY + split * 0.3f, paint)
                    paint.color = secondary.toArgbWithAlpha(0.42f * vis)
                    canvas.drawText(wordText, wr.centerX() - split, textBaseY - split * 0.3f, paint)
                }
                paint.color = litCol.toArgbWithAlpha(vis * litCol.alpha)
                canvas.drawText(wordText, wr.centerX(), textBaseY, paint)
                canvas.restore()

                // Specular beveled edge catching upper-left light + bright white crack flash.
                val edgeAlpha = (apart * 0.55f + crackFlash * 0.90f + lp * 0.72f).coerceIn(0f, 1f) * vis
                if (edgeAlpha > 0.03f) {
                    shapePaint.style = Paint.Style.STROKE
                    shapePaint.strokeWidth = 1.4f + crackFlash * 1.6f
                    shapePaint.color = mixColor(accent, Color.White, 0.45f + crackFlash * 0.55f)
                        .toArgbWithAlpha(edgeAlpha)
                    canvas.drawPath(shardPath, shapePaint)
                    shapePaint.style = Paint.Style.FILL
                }
                canvas.restore()
            }
        }
        NetherEmojiEngine.drawWordAnchoredReactions(
            canvas, context, anchors, posMs, nowMs, kick,
            sizePx = (fs * 1.18f).coerceIn(46f, 110f),
            stageWidth = w, stageHeight = h, opts = opts,
            wordObstacles = wordRects, extraObstacles = ctxObs,
            alpha = (1f - lp * 2.0f).coerceIn(0f, 1f),
        )
    }

    /** 13 jagged forking lightning cracks radiating outward on Shatter exit (`easy.rs:920-950`). */
    private fun drawShatterCracks(
        canvas: Canvas,
        hitX: Float,
        hitY: Float,
        stageW: Float,
        lp: Float,
        seed: Int,
        accent: Color,
    ) {
        val k = (1f - lp / 0.65f).coerceIn(0f, 1f).pow(1.3f)
        if (k <= 0.02f) return
        val rand = NetherRand(seed)
        val front = lp * 3.4f * stageW
        shapePaint.style = Paint.Style.STROKE
        shapePaint.strokeCap = Paint.Cap.ROUND
        for (j in 0 until 13) {
            var a = (j + rand.nextRange(-0.32f, 0.32f)) / 13f * TWO_PI_F
            val len = stageW * rand.nextRange(0.22f, 0.68f)
            var px = hitX
            var py = hitY
            var gone = 0f
            for (step in 0 until 7) {
                val seg = len / 7f * rand.nextRange(0.65f, 1.35f)
                if (gone > front) break
                a += rand.nextRange(-0.38f, 0.38f)
                val qx = px + cos(a) * seg
                val qy = py + sin(a) * seg * 0.78f
                val u = 1f - step / 7f
                shapePaint.strokeWidth = 0.8f + 2.4f * u
                shapePaint.color = mixColor(accent, Color.White, u).toArgbWithAlpha(k * u.pow(0.6f))
                canvas.drawLine(px, py, qx, qy, shapePaint)
                if (rand.nextFloat() < 0.32f) {
                    val fa = a + rand.nextRange(0.5f, 1.0f) * if (rand.nextFloat() < 0.5f) 1f else -1f
                    shapePaint.strokeWidth = 0.9f + u
                    shapePaint.color = accent.toArgbWithAlpha(k * u * 0.65f)
                    canvas.drawLine(px, py, px + cos(fa) * seg * 0.9f, py + sin(fa) * seg * 0.72f, shapePaint)
                }
                px = qx; py = qy; gone += seg
            }
        }
        shapePaint.style = Paint.Style.FILL
    }

    /** Tunnel 3D: crisp receding perspective lyric frames respecting `Lines around`! */
    private fun renderTunnel(
        canvas: Canvas, cx: Float, cy: Float, lines: List<NfLine>, activeIdx: Int,
        w: Float, h: Float, lineP: Float, kick: Float,
        opts: NetherLyricsOptions, typeface: Typeface, ink: Color, accent: Color,
    ) {
        paint.typeface = typeface
        val range = when (opts.linesAround) {
            NfLinesAround.NONE -> listOf(0)
            NfLinesAround.PREV_ONLY -> listOf(-2, -1, 0)
            NfLinesAround.NEXT_ONLY -> listOf(0, 1, 2)
            NfLinesAround.BOTH -> listOf(-2, -1, 0, 1, 2)
        }
        for (k in range.sortedByDescending { abs(it) }) {
            val targetIdx = activeIdx + k
            if (targetIdx !in lines.indices) continue
            val ln = lines[targetIdx]
            val dist = abs(k).toFloat()
            val sc = (1f - dist * 0.24f) + (if (k == 0) kick * 0.04f else 0f)
            val dy = k * h * 0.145f - (if (k > 0) lineP * 14f else 0f)
            val op = when (k) {
                0 -> 1f
                -1, 1 -> 0.46f
                else -> 0.20f
            }
            val baseFs = min(h * 0.088f, 64f) * sc * opts.wordSizeScale.coerceIn(0.8f, 1.25f)
            paint.textSize = baseFs
            val mw = max(1f, paint.measureText(ln.text))
            paint.textSize = if (mw > w * 0.88f) baseFs * (w * 0.88f / mw) else baseFs
            paint.color = (if (k == 0) ink else accent).toArgbWithAlpha(op)
            canvas.drawText(ln.text, cx, cy + dy - (paint.descent() + paint.ascent()) * 0.5f, paint)
        }
    }

    /** Cube 3D: clean tumbling perspective face transition respecting `Lines around`! */
    private fun renderCube(
        canvas: Canvas, cx: Float, cy: Float, lines: List<NfLine>, activeIdx: Int,
        w: Float, h: Float, lineAgeSec: Float, kick: Float,
        opts: NetherLyricsOptions, typeface: Typeface, ink: Color, accent: Color,
    ) {
        paint.typeface = typeface
        val rot = eInOut(c01(lineAgeSec / 0.36f))
        val prev = lines.getOrNull(activeIdx - 1)?.takeIf { opts.linesAround.showPrev }
        val cur = lines[activeIdx]
        val next = lines.getOrNull(activeIdx + 1)?.takeIf { opts.linesAround.showNext }
        val maxFs = min(h * 0.095f, 68f) * opts.wordSizeScale.coerceIn(0.8f, 1.25f)

        fun drawFace(text: String, yOff: Float, scaleY: Float, colorArgb: Int) {
            if (scaleY <= 0.06f) return
            paint.textSize = maxFs
            val mw = max(1f, paint.measureText(text))
            paint.textSize = if (mw > w * 0.86f) maxFs * (w * 0.86f / mw) else maxFs
            paint.color = colorArgb
            canvas.save()
            canvas.translate(cx, cy + yOff)
            canvas.scale(1f, scaleY)
            canvas.drawText(text, 0f, -(paint.descent() + paint.ascent()) * 0.5f, paint)
            canvas.restore()
        }

        if (prev != null && rot < 0.99f) {
            val c = cos(rot * PI_F * 0.5f)
            drawFace(prev.text, -sin(rot * PI_F * 0.5f) * h * 0.22f, c, ink.toArgbWithAlpha(c * 0.65f))
        }
        val s = sin(rot * PI_F * 0.5f)
        drawFace(cur.text, cos(rot * PI_F * 0.5f) * h * 0.20f, max(0.14f, s * (1f + kick * 0.03f)), ink.toArgbWithAlpha(max(0.32f, s)))
        if (next != null) {
            drawFace(next.text, h * 0.22f, 0.72f, accent.toArgbWithAlpha(0.32f))
        }
    }

    companion object {
        /**
         * Splits a word's normalized box `[0, 1] × [0, 1]` into radial angular glass polygon
         * shards radiating from an impact point (faithful to NetherFlow `easy.rs:954-985`).
         */
        internal fun buildWordShards(seed: Int, wordIdx: Int, aspect: Float): List<WordShard> {
            val rand = NetherRand(seed)
            val a = aspect.coerceIn(0.6f, 8f)
            val ox = rand.nextRange(0.32f, 0.68f)
            val oy = rand.nextRange(0.30f, 0.70f)
            val sectors = (6 + (a * 1.4f).toInt()).coerceIn(6, 12)
            val baseAng = rand.nextFloat() * TWO_PI_F
            val angles = FloatArray(sectors) { k -> baseAng + (k + rand.nextRange(-0.28f, 0.28f)) / sectors * TWO_PI_F }
            val innerR = FloatArray(sectors) { 0.34f * rand.nextRange(0.75f, 1.25f) }
            val outerR = 1.65f
            val shards = ArrayList<WordShard>(sectors * 2)

            fun pt(k: Int, rad: Float): Pair<Float, Float> {
                val ang = angles[k % sectors]
                return (ox + cos(ang) * rad).coerceIn(-0.12f, 1.12f) to (oy + sin(ang) * rad).coerceIn(-0.12f, 1.12f)
            }

            for (k in 0 until sectors) {
                // Inner triangle radiating from impact point.
                val (p1x, p1y) = pt(k, innerR[k])
                val (p2x, p2y) = pt(k + 1, innerR[(k + 1) % sectors])
                val tx = floatArrayOf(ox, p1x, p2x)
                val ty = floatArrayOf(oy, p1y, p2y)
                val tcx = (tx[0] + tx[1] + tx[2]) / 3f
                val tcy = (ty[0] + ty[1] + ty[2]) / 3f
                val td = max(0.01f, hypot(tcx - ox, tcy - oy))
                shards.add(
                    WordShard(
                        wordIdx = wordIdx, polyX = tx, polyY = ty, cx = tcx, cy = tcy,
                        dirX = (tcx - ox) / td, dirY = (tcy - oy) / td, dist = td,
                        r0 = rand.nextRange(-1f, 1f), r1 = rand.nextRange(-1f, 1f), r2 = rand.nextRange(-1f, 1f),
                        r3 = rand.nextFloat(), r4 = rand.nextFloat(), r5 = rand.nextFloat(),
                    ),
                )
                // Outer quad reaching beyond the word edge so every glyph is covered.
                val (q1x, q1y) = pt(k + 1, outerR)
                val (q0x, q0y) = pt(k, outerR)
                val qx = floatArrayOf(p1x, p2x, q1x, q0x)
                val qy = floatArrayOf(p1y, p2y, q1y, q0y)
                val qcx = (qx[0] + qx[1] + qx[2] + qx[3]) * 0.25f
                val qcy = (qy[0] + qy[1] + qy[2] + qy[3]) * 0.25f
                val qd = max(0.01f, hypot(qcx - ox, qcy - oy))
                shards.add(
                    WordShard(
                        wordIdx = wordIdx, polyX = qx, polyY = qy, cx = qcx, cy = qcy,
                        dirX = (qcx - ox) / qd, dirY = (qcy - oy) / qd, dist = qd,
                        r0 = rand.nextRange(-1f, 1f), r1 = rand.nextRange(-1f, 1f), r2 = rand.nextRange(-1f, 1f),
                        r3 = rand.nextFloat(), r4 = rand.nextFloat(), r5 = rand.nextFloat(),
                    ),
                )
            }
            return shards
        }
    }
}
