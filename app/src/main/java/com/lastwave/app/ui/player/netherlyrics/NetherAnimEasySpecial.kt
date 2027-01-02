/*
 * Based on NetherFlow by Volodya.rua - https://github.com/volodya-rua/NetherFlow
 * GNU GPL v3 only, with additional terms (credit, name and logo): see NOTICE.
 * Easy-to-Read & Special NetherFlow lyrics animations: delegates the 5 signature looks
 * (`nff`, `echo`, `glitch`, `smear`, `stretch`) to [NetherSignatureLooks] and faithfully
 * renders `scroll`, `lens`, `pop`, `drift`, `wall` with spring tilt, golden-ratio depth,
 * poster-brick packing, prev/next context lines, and persistent word-anchored 3D Emojis.
 */
package com.lastwave.app.ui.player.netherlyrics

import android.content.Context
import android.graphics.BlurMaskFilter
import android.graphics.Camera
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.compose.ui.graphics.Color
import com.lastwave.app.ui.player.hasNonLatinScript
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

internal class NetherAnimEasySpecial {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        letterSpacing = -0.014f
        setShadowLayer(8f, 0f, 2f, AndroidColor.argb(115, 0, 0, 0))
    }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        letterSpacing = -0.014f
    }
    private val shapePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val camera = Camera()
    private val camMatrix = Matrix()
    private val signatures = NetherSignatureLooks()
    private val scrollBlur1 = BlurMaskFilter(1.4f, BlurMaskFilter.Blur.NORMAL)
    private val scrollBlur2 = BlurMaskFilter(2.4f, BlurMaskFilter.Blur.NORMAL)
    private val scrollBlur3 = BlurMaskFilter(3.4f, BlurMaskFilter.Blur.NORMAL)

    // Critically damped spring state + cached absolute layout for `scroll` (matching NetherFlow `scroll.rs` k = 7.5).
    private var scrollY = 0f
    private var scrollV = 0f
    private var scrollInit = false
    private var lastScrollLineIdx = -1
    private var lastNowMs = 0.0
    private var cachedScrollKey = 0L
    private var cachedScrollRows: List<List<List<Int>>> = emptyList()
    private var cachedScrollWidths: List<FloatArray> = emptyList()
    private var cachedScrollHeights = FloatArray(0)
    private var cachedScrollTops = FloatArray(0)
    private var cachedScrollSpaceW = 0f

    private data class PlacedPop(val i: Int, val word: NfWord, val wx: Float, val wy: Float, val tw: Float, val isAct: Boolean, val endOfRow: Boolean)
    private data class DriftItem(
        val i: Int, val word: NfWord, val x: Float, val y: Float, val z: Float,
        val tw: Float, val sc: Float, val alpha: Float, val isAct: Boolean, val sung: Boolean,
    )

    // Smooth horizontal gliding state for `lens`.
    private var lensFocus = 0f
    private var lensRowOffset = 0f
    private var lastLensLineIdx = -1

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
        val dt = if (lastNowMs == 0.0) 0.016f else ((nowMs - lastNowMs) / 1000.0).toFloat().coerceIn(0.001f, 0.08f)
        lastNowMs = nowMs

        val line = lines[activeIdx]
        val prevLine = lines.getOrNull(activeIdx - 1)
        val nextLine = lines.getOrNull(activeIdx + 1)
        val cx = width * 0.5f
        val cy = height * 0.47f
        val activeWordIdx = line.activeWordIndex(posMs).coerceAtLeast(0)
        val lineAgeSec = ((posMs - line.startMs) / 1000f).coerceAtLeast(0f)
        val timeSec = nowMs / 1000.0

        val (ink, accent, secCol) = when (opts.colorMode) {
            NfColorMode.WHITE -> Triple(Color.White, Color.White, Color.White)
            NfColorMode.CUSTOM -> Triple(foreground, Color(opts.customPrimaryArgb), Color(opts.customSecondaryArgb))
            NfColorMode.LASTWAVE, NfColorMode.ORIGINAL -> Triple(foreground, primary, secondary)
        }

        val track = if (line.text.hasNonLatinScript()) 0f else -0.014f
        paint.typeface = playerTypeface
        glowPaint.typeface = playerTypeface
        paint.letterSpacing = track
        glowPaint.letterSpacing = track
        paint.textSkewX = 0f
        paint.textScaleX = 1f

        when (key) {
            "nff" -> signatures.renderSoul(canvas, context, width, height, cx, cy, lines, activeIdx, posMs, nowMs, kick, opts, accent, secCol, ink, playerTypeface)
            "echo" -> signatures.renderEcho(canvas, context, width, height, cx, cy, lines, activeIdx, posMs, nowMs, kick, opts, accent, secCol, ink, playerTypeface)
            "glitch" -> signatures.renderGlitch(canvas, context, width, height, cx, cy, line, posMs, nowMs, kick, opts, accent, secCol, ink, playerTypeface)
            "smear" -> signatures.renderSmear(canvas, context, width, height, cx, cy, line, posMs, nowMs, kick, opts, accent, secCol, ink, playerTypeface)
            "stretch" -> signatures.renderStretch(canvas, context, width, height, cx, cy, line, posMs, nowMs, kick, opts, accent, secCol, ink, playerTypeface)
            "scroll" -> renderScroll(canvas, context, width, height, lines, activeIdx, posMs, nowMs, dt, kick, opts, accent, ink)
            "lens" -> renderLens(canvas, context, width, height, cx, cy, line, prevLine, nextLine, activeIdx, activeWordIdx, posMs, nowMs, dt, kick, opts, accent, ink)
            "pop" -> renderPop(canvas, context, width, height, cx, cy, line, prevLine, nextLine, activeWordIdx, posMs, nowMs, kick, opts, accent, ink)
            "drift" -> renderDrift(canvas, context, width, height, cx, cy, line, prevLine, nextLine, lineAgeSec, activeWordIdx, posMs, nowMs, timeSec, kick, opts, accent, secCol, ink)
            "wall" -> renderWall(canvas, context, width, height, cx, cy, line, prevLine, lineAgeSec, activeWordIdx, posMs, nowMs, kick, opts, accent, ink)
            else -> return false
        }
        return true
    }

    /** Subtle prev/next context lines matching NetherFlow `beside()`, returning rects so emojis avoid them. */
    private fun drawContextLines(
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
    ): List<RectF> {
        val obstacles = ArrayList<RectF>(2)
        val ctxMax = min(w * 0.044f, 26f)
        if (prevLine != null && opts.linesAround.showPrev && prevY > 18f) {
            val fs = fitTextSize(prevLine.text, w * 0.80f, ctxMax)
            paint.textSize = fs
            val tw = paint.measureText(prevLine.text)
            paint.color = ink.toArgbWithAlpha(0.32f)
            canvas.drawText(prevLine.text, cx, prevY - (paint.descent() + paint.ascent()) * 0.5f, paint)
            obstacles.add(RectF(cx - tw * 0.5f, prevY - fs * 0.7f, cx + tw * 0.5f, prevY + fs * 0.7f))
        }
        if (nextLine != null && opts.linesAround.showNext) {
            val fs = fitTextSize(nextLine.text, w * 0.80f, ctxMax)
            paint.textSize = fs
            val tw = paint.measureText(nextLine.text)
            paint.color = mixColor(ink, accent, 0.34f).toArgbWithAlpha(0.42f)
            canvas.drawText(nextLine.text, cx, nextY - (paint.descent() + paint.ascent()) * 0.5f, paint)
            obstacles.add(RectF(cx - tw * 0.5f, nextY - fs * 0.7f, cx + tw * 0.5f, nextY + fs * 0.7f))
        }
        return obstacles
    }

    /** Scroll: Apple Music / NetherFlow optical 32% anchor, wrapped balanced lines, DoF blur & per-word soft bloom. */
    private fun renderScroll(
        canvas: Canvas, context: Context, w: Float, h: Float,
        lines: List<NfLine>, activeIdx: Int, posMs: Long, nowMs: Double, dt: Float, kick: Float,
        opts: NetherLyricsOptions, accent: Color, ink: Color,
    ) {
        val anchorY = h * 0.32f
        val baseFs = min(w * 0.068f, 44f) * opts.wordSizeScale.coerceIn(0.8f, 1.25f)
        val maxColW = min(w * 0.84f, baseFs * 22f)
        val rowLh = baseFs * 1.34f
        val liftMul = opts.wordLift.factor

        // Cache absolute wrapped layout for the whole song once per width/font change so `scrollY` never shifts across window edges.
        val lineGap = baseFs * 0.90f
        val scrollKey = ((lines.size.toLong() shl 48) xor
            (lines.firstOrNull()?.text.hashCode().toLong() and 0xFFFFL shl 32) xor
            (baseFs.toBits().toLong() and 0xFFFFL shl 16) xor
            (maxColW.toInt().toLong() and 0xFFFFL) xor
            paint.typeface.hashCode().toLong())
        if (scrollKey != cachedScrollKey || cachedScrollTops.size != lines.size) {
            paint.textSize = baseFs
            val spaceW = paint.measureText(" ")
            val rowsList = ArrayList<List<List<Int>>>(lines.size)
            val widthsList = ArrayList<FloatArray>(lines.size)
            val heights = FloatArray(lines.size)
            val tops = FloatArray(lines.size)
            var accY = 0f
            for (idx in lines.indices) {
                val ln = lines[idx]
                paint.letterSpacing = if (ln.text.hasNonLatinScript()) 0f else -0.014f
                val ws = FloatArray(ln.words.size) { wi -> paint.measureText(ln.words[wi].text) }
                val rows = wrapScrollRows(ws, spaceW, maxColW)
                rowsList.add(rows)
                widthsList.add(ws)
                val lh = max(1, rows.size) * rowLh
                heights[idx] = lh
                tops[idx] = accY
                accY += lh + lineGap
            }
            cachedScrollRows = rowsList
            cachedScrollWidths = widthsList
            cachedScrollHeights = heights
            cachedScrollTops = tops
            cachedScrollSpaceW = spaceW
            cachedScrollKey = scrollKey
            scrollInit = false
        }
        val spaceW = cachedScrollSpaceW
        val targetY = cachedScrollTops[activeIdx]
        if (!scrollInit || abs(activeIdx - lastScrollLineIdx) > 4) {
            scrollY = targetY
            scrollV = 0f
            scrollInit = true
        } else {
            val k = 7.5f
            val far = h * 1.5f
            scrollY = scrollY.coerceIn(targetY - far, targetY + far)
            val x = scrollY - targetY
            val e = exp(-k * dt)
            scrollY = targetY + (x + (scrollV + k * x) * dt) * e
            scrollV = (scrollV - k * (scrollV + k * x) * dt) * e
        }
        lastScrollLineIdx = activeIdx

        val edgeZone = h * 0.20f
        val activeWIdx = lines[activeIdx].activeWordIndex(posMs).coerceAtLeast(0)
        val windowStart = (activeIdx - 4).coerceAtLeast(0)
        val windowEnd = (activeIdx + 5).coerceAtMost(lines.lastIndex)

        for (idx in windowStart..windowEnd) {
            val offset = idx - activeIdx
            if (offset < 0 && !opts.linesAround.showPrev) continue
            if (offset > 0 && !opts.linesAround.showNext) continue
            val ln = lines[idx]
            val rows = cachedScrollRows[idx]
            val ws = cachedScrollWidths[idx]
            val lineH = cachedScrollHeights[idx]
            val lineTopY = anchorY + (cachedScrollTops[idx] - scrollY)
            if (lineTopY + lineH < -rowLh || lineTopY > h + rowLh) continue

            val midY = lineTopY + lineH * 0.5f
            val topFade = c01(midY / edgeZone).let { it * it * (3f - 2f * it) }
            val botFade = c01((h - midY) / edgeZone).let { it * it * (3f - 2f * it) }
            val edgeAlpha = topFade * botFade
            if (edgeAlpha <= 0.02f) continue

            val isAct = idx == activeIdx
            val dist = abs(offset)
            val baseAlpha = when {
                isAct -> 1f
                offset < 0 -> (0.36f - (dist - 1) * 0.08f).coerceAtLeast(0.18f)
                else -> (0.56f - (dist - 1) * 0.14f).coerceAtLeast(0.18f)
            } * edgeAlpha
            val scaleFactor = if (isAct) 1.02f + kick * 0.016f else (0.95f - (dist - 1) * 0.025f).coerceAtLeast(0.90f)
            val fs = baseFs * scaleFactor
            val track = if (ln.text.hasNonLatinScript()) 0f else -0.014f
            paint.letterSpacing = track
            glowPaint.letterSpacing = track
            paint.textSize = fs
            glowPaint.textSize = fs
            val rowSpace = spaceW * scaleFactor
            val scrollBlur = when {
                isAct -> null
                dist == 1 -> scrollBlur1
                dist == 2 -> scrollBlur2
                else -> scrollBlur3
            }

            if (isAct) {
                val softPx = max(8f, fs * 0.18f * opts.sweepEdgeSoftness)
                val wordRects = ArrayList<RectF>(ln.words.size)
                val anchors = ArrayList<NetherEmojiEngine.WordAnchor>(3)
                var ry = lineTopY + rowLh * 0.5f
                for (row in rows) {
                    val rowW = row.sumOf { (ws[it] * scaleFactor).toDouble() }.toFloat() + rowSpace * max(0, row.size - 1)
                    var x = w * 0.5f - rowW * 0.5f
                    val baseY = ry - (paint.descent() + paint.ascent()) * 0.5f
                    for (wi in row) {
                        val word = ln.words[wi]
                        val tw = ws[wi] * scaleFactor
                        val wx = x + tw * 0.5f
                        val p = ln.progressAt(posMs, wi)
                        val wLift = if (wi == activeWIdx && p > 0f && p < 1f) -fs * 0.05f * liftMul else 0f
                        val wr = RectF(x, ry - fs * 0.56f + wLift, x + tw, ry + fs * 0.52f + wLift)
                        wordRects.add(wr)
                        if (word.emojiCode != null) {
                            anchors.add(NetherEmojiEngine.WordAnchor(wi, word.emojiCode, word.startMs, wr, wi == ln.words.lastIndex))
                        }
                        // Soft per-word bloom only on active/sung syllables — no full-line neon glare.
                        if (p > 0.02f && opts.glowLevel > 0.05f) {
                            val bloomStrength = (0.15f + 0.85f * p) * opts.glowLevel * edgeAlpha
                            val rad = max(3f, fs * 0.24f * opts.glowLevel).coerceAtMost(20f)
                            glowPaint.maskFilter = BlurMaskFilter(rad, BlurMaskFilter.Blur.NORMAL)
                            glowPaint.color = mixColor(ink, accent, 0.35f).toArgbWithAlpha(0.28f * bloomStrength)
                            canvas.drawText(word.text, wx, baseY + wLift, glowPaint)
                            glowPaint.maskFilter = null
                        }
                        when {
                            p >= 1f -> {
                                paint.color = ink.toArgbWithAlpha(edgeAlpha)
                                canvas.drawText(word.text, wx, baseY, paint)
                            }
                            p <= 0f -> {
                                paint.color = ink.toArgbWithAlpha(opts.upcomingWordAlpha * edgeAlpha)
                                canvas.drawText(word.text, wx, baseY, paint)
                            }
                            else -> {
                                val cutX = x + p * (tw + softPx) - softPx * 0.5f
                                paint.shader = LinearGradient(
                                    cutX - softPx * 0.5f, baseY + wLift, cutX + softPx * 0.5f, baseY + wLift,
                                    intArrayOf(ink.toArgbWithAlpha(edgeAlpha), ink.toArgbWithAlpha(opts.upcomingWordAlpha * edgeAlpha)),
                                    null, Shader.TileMode.CLAMP,
                                )
                                canvas.drawText(word.text, wx, baseY + wLift, paint)
                                paint.shader = null
                            }
                        }
                        x += tw + rowSpace
                    }
                    ry += rowLh
                }
                NetherEmojiEngine.drawWordAnchoredReactions(
                    canvas = canvas,
                    context = context,
                    anchors = anchors,
                    posMs = posMs,
                    nowMs = nowMs,
                    kick = kick,
                    sizePx = (fs * 1.15f).coerceIn(42f, 92f),
                    stageWidth = w,
                    stageHeight = h,
                    opts = opts,
                    wordObstacles = wordRects,
                    alpha = edgeAlpha,
                )
            } else {
                paint.color = (if (offset > 0) mixColor(ink, accent, 0.24f) else ink).toArgbWithAlpha(baseAlpha)
                paint.maskFilter = scrollBlur
                var ry = lineTopY + rowLh * 0.5f
                for (row in rows) {
                    val rowText = row.joinToString(" ") { ln.words[it].text }
                    val baseY = ry - (paint.descent() + paint.ascent()) * 0.5f
                    canvas.drawText(rowText, w * 0.5f, baseY, paint)
                    ry += rowLh
                }
                paint.maskFilter = null
            }
        }
    }

    /** Lens: magnifying word zoom (`1.72 - d*0.30`) gliding smoothly on a poster block with context lines & 3D Emojis! */
    private fun renderLens(
        canvas: Canvas, context: Context, w: Float, h: Float, cx: Float, cy: Float,
        line: NfLine, prevLine: NfLine?, nextLine: NfLine?, lineIdx: Int, activeWordIdx: Int,
        posMs: Long, nowMs: Double, dt: Float, kick: Float,
        opts: NetherLyricsOptions, accent: Color, ink: Color,
    ) {
        val count = line.words.size
        if (count == 0) return
        val baseFs = min(w * 0.078f, 52f) * opts.wordSizeScale.coerceIn(0.75f, 1.25f)
        val ease = 1f - 0.84f.pow((dt * 60f).coerceIn(0.1f, 4f))
        val isNewLine = lineIdx != lastLensLineIdx
        if (isNewLine) {
            lensFocus = activeWordIdx.toFloat()
            lastLensLineIdx = lineIdx
        } else {
            lensFocus += (activeWordIdx - lensFocus) * ease
        }
        val scales = FloatArray(count) { i ->
            val d = abs(i - lensFocus).coerceAtMost(3f)
            (1.66f - d * 0.30f).coerceAtLeast(0.56f)
        }
        paint.textSize = baseFs
        val gap = baseFs * 0.40f
        val widths = FloatArray(count) { i -> paint.measureText(line.words[i].text) * scales[i] }
        val targetFocusX = run {
            var x = 0f
            val whole = lensFocus.toInt().coerceIn(0, count - 1)
            val frac = (lensFocus - whole).coerceIn(0f, 1f)
            for (i in 0 until whole) x += widths[i] + gap
            val cur = x + widths[whole] * 0.5f
            val nxt = if (whole + 1 < count) x + widths[whole] + gap + widths[whole + 1] * 0.5f else cur
            cur + (nxt - cur) * frac
        }
        if (isNewLine || abs(targetFocusX - lensRowOffset) > w * 1.4f) {
            lensRowOffset = targetFocusX
        } else {
            lensRowOffset += (targetFocusX - lensRowOffset) * ease
        }

        val ctxObs = drawContextLines(
            canvas, w, cx,
            prevY = cy - baseFs * 2.1f,
            nextY = cy + baseFs * 2.1f,
            prevLine = prevLine,
            nextLine = nextLine,
            accent = accent,
            ink = ink,
            opts = opts,
        )

        val liftMul = opts.wordLift.factor
        val wordRects = ArrayList<RectF>(count)
        val anchors = ArrayList<NetherEmojiEngine.WordAnchor>(3)
        var x = 0f
        for (i in 0 until count) {
            val wx = cx + (x + widths[i] * 0.5f) - lensRowOffset
            val d = abs(i - lensFocus)
            val edgeFade = c01((w * 0.5f - abs(wx - cx)) / (w * 0.14f))
            val isAct = i == activeWordIdx
            val fs = baseFs * scales[i] * (if (isAct) 1f + kick * 0.045f else 1f)
            val wLift = if (isAct) -baseFs * 0.07f * liftMul else 0f
            paint.textSize = fs
            val tw = paint.measureText(line.words[i].text)
            val wr = RectF(wx - tw * 0.5f, cy + wLift - fs * 0.62f, wx + tw * 0.5f, cy + wLift + fs * 0.54f)
            wordRects.add(wr)
            if (line.words[i].emojiCode != null && edgeFade > 0.25f) {
                anchors.add(NetherEmojiEngine.WordAnchor(i, line.words[i].emojiCode!!, line.words[i].startMs, wr, i == count - 1))
            }
            if (edgeFade > 0.02f && d <= 3.6f) {
                if (isAct) {
                    val age = ((posMs - line.words[i].startMs) / 1000f).coerceAtLeast(0f)
                    val pop = NetherEmojiEngine.popSpring(age).coerceIn(0.85f, 1.15f)
                    canvas.save()
                    canvas.translate(wx, cy + wLift)
                    canvas.scale(pop, pop)
                    if (opts.glowLevel > 0.05f) {
                        glowPaint.maskFilter = BlurMaskFilter(max(4f, 14f * opts.glowLevel), BlurMaskFilter.Blur.NORMAL)
                        glowPaint.color = accent.toArgbWithAlpha(0.34f * opts.glowLevel * edgeFade)
                        rect.set(-tw * 0.5f - 18f, -fs * 0.62f, tw * 0.5f + 18f, fs * 0.56f)
                        canvas.drawRoundRect(rect, 18f, 18f, glowPaint)
                        glowPaint.maskFilter = null
                    }
                    rect.set(-tw * 0.5f - 16f, -fs * 0.60f, tw * 0.5f + 16f, fs * 0.54f)
                    shapePaint.color = accent.toArgbWithAlpha(0.95f * edgeFade)
                    canvas.drawRoundRect(rect, 18f, 18f, shapePaint)
                    paint.color = (if (luma(accent) > 0.56f) Color.Black else Color.White).toArgbWithAlpha(edgeFade)
                    canvas.drawText(line.words[i].text, 0f, -(paint.descent() + paint.ascent()) * 0.5f, paint)
                    canvas.restore()
                } else {
                    val alpha = ((1f - min(d, 3f) * 0.22f) * edgeFade).coerceIn(0.18f, 0.86f)
                    paint.color = ink.toArgbWithAlpha(alpha)
                    canvas.drawText(line.words[i].text, wx, cy + wLift - (paint.descent() + paint.ascent()) * 0.5f, paint)
                }
            }
            x += widths[i] + gap
        }
        NetherEmojiEngine.drawWordAnchoredReactions(
            canvas = canvas,
            context = context,
            anchors = anchors,
            posMs = posMs,
            nowMs = nowMs,
            kick = kick,
            sizePx = (baseFs * 1.18f).coerceIn(48f, 108f),
            stageWidth = w,
            stageHeight = h,
            opts = opts,
            wordObstacles = wordRects,
            extraObstacles = ctxObs,
        )
    }

    /** Pop: real NetherFlow `pop_spring` (`0.86 -> 1.08` tilted `-2.5°` -> `1.0`), context lines & persistent 5-spot 3D Emojis! */
    private fun renderPop(
        canvas: Canvas, context: Context, w: Float, h: Float, cx: Float, cy: Float,
        line: NfLine, prevLine: NfLine?, nextLine: NfLine?, activeWordIdx: Int,
        posMs: Long, nowMs: Double, kick: Float,
        opts: NetherLyricsOptions, accent: Color, ink: Color,
    ) {
        val (fs, rows) = wrapWords(line.words, w * 0.84f, min(w * 0.09f, h * 0.095f) * opts.wordSizeScale.coerceIn(0.8f, 1.25f))
        paint.textSize = fs
        val space = paint.measureText(" ")
        val lh = fs * 1.50f
        val liftMul = opts.wordLift.factor
        val blockHalfH = (rows.size - 1) * lh * 0.5f

        val ctxObs = drawContextLines(
            canvas, w, cx,
            prevY = cy - blockHalfH - fs * 1.65f,
            nextY = cy + blockHalfH + fs * 1.75f,
            prevLine = prevLine,
            nextLine = nextLine,
            accent = accent,
            ink = ink,
            opts = opts,
        )

        val wordRects = ArrayList<RectF>(line.words.size)
        val anchors = ArrayList<NetherEmojiEngine.WordAnchor>(3)
        // Draw inactive words first so the popped tilted tile always sits cleanly in front.
        var y = cy - blockHalfH
        val placed = ArrayList<PlacedPop>(line.words.size)
        for (row in rows) {
            val rowW = row.sumOf { paint.measureText(it.second.text).toDouble() }.toFloat() + space * (row.size - 1)
            var x = cx - rowW * 0.5f
            for ((ri, pair) in row.withIndex()) {
                val (i, word) = pair
                val tw = paint.measureText(word.text)
                val wx = x + tw * 0.5f
                val isAct = i == activeWordIdx
                val wr = RectF(x - 6f, y - fs * 0.62f, x + tw + 6f, y + fs * 0.56f)
                wordRects.add(wr)
                if (word.emojiCode != null) {
                    anchors.add(NetherEmojiEngine.WordAnchor(i, word.emojiCode, word.startMs, wr, ri == row.lastIndex))
                }
                placed.add(PlacedPop(i, word, wx, y, tw, isAct, ri == row.lastIndex))
                x += tw + space
            }
            y += lh
        }

        for (pItem in placed.sortedBy { if (it.isAct) 1 else 0 }) {
            val (i, word, wx, wy, tw, isAct, _) = pItem
            val sung = posMs >= word.startMs
            val ageIn = ((posMs - word.startMs) / 1000f).coerceAtLeast(0f)
            val ageOut = ((posMs - max(word.endMs, word.startMs + 50L)) / 1000f).coerceAtLeast(0f)
            val a = if (sung) NetherEmojiEngine.popSpring(ageIn) else 0f
            val b = if (posMs >= max(word.endMs, word.startMs + 50L)) NetherEmojiEngine.popSpring(ageOut) else 0f
            val sc = (0.88f + 0.20f * a - 0.08f * b) + (if (isAct) kick * 0.045f else 0f)
            val tiltDeg = -2.6f * (a - b)
            val wLift = if (isAct) -fs * 0.07f * liftMul else 0f

            canvas.save()
            canvas.translate(wx, wy + wLift)
            canvas.rotate(tiltDeg)
            canvas.scale(sc, sc)
            if (isAct) {
                if (opts.glowLevel > 0.05f) {
                    glowPaint.maskFilter = BlurMaskFilter(max(4f, 14f * opts.glowLevel), BlurMaskFilter.Blur.NORMAL)
                    glowPaint.color = accent.toArgbWithAlpha(0.36f * opts.glowLevel)
                    rect.set(-tw * 0.5f - 16f, -fs * 0.62f, tw * 0.5f + 16f, fs * 0.56f)
                    canvas.drawRoundRect(rect, 18f, 18f, glowPaint)
                    glowPaint.maskFilter = null
                }
                rect.set(-tw * 0.5f - 14f, -fs * 0.60f, tw * 0.5f + 14f, fs * 0.54f)
                shapePaint.color = accent.toArgbWithAlpha(0.96f)
                canvas.drawRoundRect(rect, 18f, 18f, shapePaint)
                paint.color = if (luma(accent) > 0.56f) AndroidColor.BLACK else AndroidColor.WHITE
            } else {
                paint.color = ink.toArgbWithAlpha(if (sung) 0.92f else opts.upcomingWordAlpha)
            }
            canvas.drawText(word.text, 0f, -(paint.descent() + paint.ascent()) * 0.5f, paint)
            canvas.restore()
        }

        // Persistent 5-spot collision-free 3D Fluent Emojis for ALL matched words on the line!
        NetherEmojiEngine.drawWordAnchoredReactions(
            canvas = canvas,
            context = context,
            anchors = anchors,
            posMs = posMs,
            nowMs = nowMs,
            kick = kick,
            sizePx = (fs * 1.18f).coerceIn(48f, 114f),
            stageWidth = w,
            stageHeight = h,
            opts = opts,
            wordObstacles = wordRects,
            extraObstacles = ctxObs,
        )
    }

    /** Drift: golden-ratio Z-depth parallax (`0.86..1.06`), depth-sorted flying entry, active poster block & 3D Emojis! */
    private fun renderDrift(
        canvas: Canvas, context: Context, w: Float, h: Float, cx: Float, cy: Float,
        line: NfLine, prevLine: NfLine?, nextLine: NfLine?, lineAgeSec: Float, activeWordIdx: Int,
        posMs: Long, nowMs: Double, timeSec: Double, kick: Float,
        opts: NetherLyricsOptions, accent: Color, secondary: Color, ink: Color,
    ) {
        val (fs, rows) = wrapWords(line.words, w * 0.80f, min(w * 0.088f, h * 0.092f) * opts.wordSizeScale.coerceIn(0.8f, 1.25f))
        paint.textSize = fs
        glowPaint.textSize = fs
        val space = paint.measureText(" ") * 1.22f
        val lh = fs * 1.48f
        val blockHalfH = (rows.size - 1) * lh * 0.5f

        val ctxObs = drawContextLines(
            canvas, w, cx,
            prevY = cy - blockHalfH - fs * 1.6f,
            nextY = cy + blockHalfH + fs * 1.7f,
            prevLine = prevLine,
            nextLine = nextLine,
            accent = accent,
            ink = ink,
            opts = opts,
        )

        val u0 = NetherRand(line.sourceIndex * 197 + 13).nextFloat()
        val dPersp = 7.0f * fs
        val parX = sin(timeSec * (6.283 / 26.0)).toFloat() * fs * 0.16f
        val parY = sin(timeSec * (6.283 / 19.0) + 1.3).toFloat() * fs * 0.09f

        val items = ArrayList<DriftItem>(line.words.size)
        val wordRects = ArrayList<RectF>(line.words.size)
        val anchors = ArrayList<NetherEmojiEngine.WordAnchor>(3)

        var y = cy - blockHalfH
        for (row in rows) {
            val rowW = row.sumOf { paint.measureText(it.second.text).toDouble() }.toFloat() + space * (row.size - 1)
            var x = cx - rowW * 0.5f
            for ((ri, pair) in row.withIndex()) {
                val (i, word) = pair
                val tw = paint.measureText(word.text)
                val baseCx = x + tw * 0.5f
                val isAct = i == activeWordIdx
                val sung = posMs >= word.startMs
                val rawDepth = ((u0 + i * 0.618034f) % 1f)
                val kDepth = 0.86f + rawDepth * 0.22f
                val zBase = dPersp * (1f - 1f / kDepth)
                val enter = eOut((lineAgeSec - i * 0.04f) / 0.55f)
                val activeBoost = if (isAct) NetherEmojiEngine.popSpring(((posMs - word.startMs) / 1000f).coerceAtLeast(0f)) else 0f
                val zTarget = zBase + (if (isAct) dPersp * 0.12f * activeBoost else 0f) - 1.8f * fs * (1f - enter)
                val sc = (dPersp / max(fs, dPersp - zTarget)) * (1f + if (isAct) kick * 0.04f else 0f)
                val px = baseCx + (parX * kDepth + sin(timeSec * 0.62 + i * 1.9).toFloat() * fs * 0.04f)
                val py = y + (parY * kDepth + cos(timeSec * 0.78 + i * 1.3).toFloat() * fs * 0.04f) + fs * 0.35f * (1f - enter)
                val al = ((0.64f + (kDepth - 0.86f) / 0.22f * 0.36f).coerceIn(0.55f, 1f).let { if (isAct) 1f else if (sung) it else min(it, opts.upcomingWordAlpha + 0.16f) }) * enter
                val wr = RectF(px - tw * 0.5f * sc, py - fs * 0.58f * sc, px + tw * 0.5f * sc, py + fs * 0.52f * sc)
                wordRects.add(wr)
                if (word.emojiCode != null) {
                    anchors.add(NetherEmojiEngine.WordAnchor(i, word.emojiCode, word.startMs, wr, ri == row.lastIndex))
                }
                items.add(DriftItem(i, word, px, py, zTarget, tw, sc, al, isAct, sung))
                x += tw + space
            }
            y += lh
        }

        // Far-to-near depth sort so the active block cleanly pops in front of siblings.
        items.sortBy { it.z }
        val baseY = -(paint.descent() + paint.ascent()) * 0.5f
        for (it in items) {
            canvas.save()
            canvas.translate(it.x, it.y)
            canvas.scale(it.sc, it.sc)
            if (it.isAct) {
                if (opts.glowLevel > 0.05f) {
                    glowPaint.maskFilter = BlurMaskFilter(max(4f, 14f * opts.glowLevel), BlurMaskFilter.Blur.NORMAL)
                    glowPaint.color = accent.toArgbWithAlpha(0.34f * opts.glowLevel * it.alpha)
                    rect.set(-it.tw * 0.5f - 16f, -fs * 0.58f, it.tw * 0.5f + 16f, fs * 0.52f)
                    canvas.drawRoundRect(rect, 14f, 14f, glowPaint)
                    glowPaint.maskFilter = null
                }
                rect.set(-it.tw * 0.5f - 14f, -fs * 0.56f, it.tw * 0.5f + 14f, fs * 0.50f)
                shapePaint.color = accent.toArgbWithAlpha(0.95f * it.alpha)
                canvas.drawRoundRect(rect, 14f, 14f, shapePaint)
                paint.color = (if (luma(accent) > 0.56f) Color.Black else Color.White).toArgbWithAlpha(it.alpha)
            } else {
                paint.color = (if (it.sung) ink else mixColor(ink, secondary, 0.25f)).toArgbWithAlpha(it.alpha)
            }
            canvas.drawText(it.word.text, 0f, baseY, paint)
            canvas.restore()
        }

        NetherEmojiEngine.drawWordAnchoredReactions(
            canvas = canvas,
            context = context,
            anchors = anchors,
            posMs = posMs,
            nowMs = nowMs,
            kick = kick,
            sizePx = (fs * 1.15f).coerceIn(48f, 110f),
            stageWidth = w,
            stageHeight = h,
            opts = opts,
            wordObstacles = wordRects,
            extraObstacles = ctxObs,
        )
    }

    /** Wall: dynamic poster-brick packing, subtle 3D perspective tilt, shooting accent tile & persistent 3D Emojis! */
    private fun renderWall(
        canvas: Canvas, context: Context, w: Float, h: Float, cx: Float, cy: Float,
        line: NfLine, prevLine: NfLine?, lineAgeSec: Float, activeWordIdx: Int,
        posMs: Long, nowMs: Double, kick: Float,
        opts: NetherLyricsOptions, accent: Color, ink: Color,
    ) {
        val entMul = opts.wordEntrance.factor
        if (prevLine != null && opts.linesAround.showPrev && lineAgeSec < 0.34f) {
            val outT = lineAgeSec / 0.34f
            val prevTxt = if (opts.capsMode == NfCapsMode.NEVER) prevLine.text else prevLine.text.uppercase()
            paint.textSize = fitTextSize(prevTxt, w * 0.86f, h * 0.088f)
            paint.color = ink.toArgbWithAlpha((1f - outT) * 0.28f)
            canvas.drawText(prevTxt, cx, cy - outT * h * 0.26f, paint)
        }
        val words = line.words
        if (words.isEmpty()) return
        val texts = words.map { if (opts.capsMode == NfCapsMode.NEVER) it.text else it.text.uppercase() }
        val rowIndices = packWallRows(texts, wide = w > h * 1.1f)
        val rows = rowIndices.size
        val baseRowH = min(h * 0.62f / rows, h * 0.145f) * opts.wordSizeScale.coerceIn(0.8f, 1.25f)
        val timeSec = nowMs / 1000.0
        val rotY = sin(timeSec * (6.283 / 17.0)).toFloat() * 8.5f
        val rotX = cos(timeSec * (6.283 / 11.0)).toFloat() * 4.5f

        canvas.save()
        canvas.translate(cx, cy)
        camera.save()
        camera.rotateX(rotX)
        camera.rotateY(rotY)
        camera.getMatrix(camMatrix)
        camera.restore()
        canvas.concat(camMatrix)
        canvas.translate(-cx, -cy)

        val wordRects = ArrayList<RectF>(words.size)
        val anchors = ArrayList<NetherEmojiEngine.WordAnchor>(3)
        var y = cy - (rows - 1) * baseRowH * 0.5f
        val staggers = floatArrayOf(0f, 0.24f, -0.18f)

        for ((ri, rIdxs) in rowIndices.withIndex()) {
            val rowText = rIdxs.joinToString(" ") { texts[it] }
            val fs = fitTextSize(rowText, w * 0.84f, baseRowH * 0.84f)
            paint.textSize = fs
            glowPaint.textSize = fs
            val space = paint.measureText(" ")
            val totalW = rIdxs.sumOf { paint.measureText(texts[it]).toDouble() }.toFloat() + space * (rIdxs.size - 1)
            val staggerX = staggers[ri % staggers.size] * fs * 0.55f
            var x = cx - totalW * 0.5f + staggerX
            val enter = eOut((lineAgeSec - ri * 0.045f) / 0.34f)
            val baseY = -(paint.descent() + paint.ascent()) * 0.5f

            for ((localPos, wi) in rIdxs.withIndex()) {
                val word = words[wi]
                val label = texts[wi]
                val tw = paint.measureText(label)
                val wx = x + tw * 0.5f
                val isAct = wi == activeWordIdx
                val sung = posMs >= word.startMs
                val endMs = max(word.endMs, word.startMs + 80L)
                val tileGrow = if (sung && posMs < endMs) {
                    eOut(((posMs - word.startMs) / 120f).coerceIn(0f, 1f))
                } else if (posMs >= endMs && posMs < endMs + 200L) {
                    1f - eOut((posMs - endMs) / 200f)
                } else 0f
                val yDraw = y + (1f - enter) * 28f * entMul
                val wr = RectF(x - 6f, yDraw - fs * 0.58f, x + tw + 6f, yDraw + fs * 0.52f)
                wordRects.add(wr)
                if (word.emojiCode != null) {
                    anchors.add(NetherEmojiEngine.WordAnchor(wi, word.emojiCode, word.startMs, wr, localPos == rIdxs.lastIndex))
                }

                canvas.save()
                canvas.translate(wx, yDraw)
                val sc = if (isAct) 1.03f + kick * 0.04f else 0.98f
                canvas.scale(sc, sc)
                if (tileGrow > 0.01f) {
                    val leftB = -tw * 0.5f - fs * 0.14f
                    val rightB = tw * 0.5f + fs * 0.14f
                    val span = (rightB - leftB) * tileGrow
                    val tileLeft = if (posMs < endMs) leftB else rightB - span
                    rect.set(tileLeft, -fs * 0.54f, tileLeft + span, fs * 0.48f)
                    if (opts.glowLevel > 0.05f) {
                        glowPaint.maskFilter = BlurMaskFilter(max(4f, 12f * opts.glowLevel), BlurMaskFilter.Blur.NORMAL)
                        glowPaint.color = accent.toArgbWithAlpha(0.32f * opts.glowLevel * tileGrow)
                        canvas.drawRoundRect(rect, 10f, 10f, glowPaint)
                        glowPaint.maskFilter = null
                    }
                    shapePaint.color = accent.toArgbWithAlpha(0.95f)
                    canvas.drawRoundRect(rect, 10f, 10f, shapePaint)
                }
                val txtCol = when {
                    tileGrow > 0.55f -> if (luma(accent) > 0.56f) Color.Black else Color.White
                    sung -> ink
                    else -> ink.copy(alpha = opts.upcomingWordAlpha)
                }
                paint.color = txtCol.toArgbWithAlpha(txtCol.alpha * enter)
                canvas.drawText(label, 0f, baseY, paint)
                canvas.restore()

                x += tw + space
            }
            y += baseRowH
        }
        canvas.restore()

        NetherEmojiEngine.drawWordAnchoredReactions(
            canvas = canvas,
            context = context,
            anchors = anchors,
            posMs = posMs,
            nowMs = nowMs,
            kick = kick,
            sizePx = (baseRowH * 0.95f).coerceIn(48f, 108f),
            stageWidth = w,
            stageHeight = h,
            opts = opts,
            wordObstacles = wordRects,
        )
    }

    private fun wrapWords(words: List<NfWord>, maxW: Float, maxFs: Float): Pair<Float, List<List<Pair<Int, NfWord>>>> {
        var fs = maxFs
        var rows: List<List<Pair<Int, NfWord>>> = emptyList()
        for (attempt in 0 until 8) {
            paint.textSize = fs
            val space = paint.measureText(" ")
            val list = ArrayList<MutableList<Pair<Int, NfWord>>>()
            list.add(mutableListOf())
            var x = 0f
            words.forEachIndexed { idx, word ->
                val tw = paint.measureText(word.text)
                if (x > 0f && x + tw > maxW) {
                    list.add(mutableListOf(idx to word))
                    x = tw + space
                } else {
                    list.last().add(idx to word)
                    x += tw + space
                }
            }
            rows = list
            if (rows.size <= 3 || fs <= 20f) break
            fs *= 0.88f
        }
        return fs to rows
    }

    private fun fitTextSize(text: String, maxWidth: Float, maxSize: Float): Float {
        paint.textSize = maxSize
        val measured = max(1f, paint.measureText(text))
        return if (measured > maxWidth) maxSize * (maxWidth / measured) else maxSize
    }

    companion object {
        /**
         * Wraps word indices into comfortable multi-line rows capped at [maxWidth]
         * so long lines wrap cleanly like Apple Music / NetherFlow `scroll.rs` instead
         * of shrinking onto one tiny horizontal line.
         */
        internal fun wrapScrollRows(
            wordWidths: FloatArray,
            spaceWidth: Float,
            maxWidth: Float,
        ): List<List<Int>> {
            if (wordWidths.isEmpty()) return listOf(emptyList())
            val rows = ArrayList<MutableList<Int>>()
            rows.add(mutableListOf())
            var x = 0f
            for (i in wordWidths.indices) {
                val tw = wordWidths[i]
                if (x > 0f && x + tw > maxWidth) {
                    rows.add(mutableListOf(i))
                    x = tw + spaceWidth
                } else {
                    rows.last().add(i)
                    x += tw + spaceWidth
                }
            }
            return rows
        }

        /**
         * Dynamic poster-brick packing matching NetherFlow `easy.rs:488-498`:
         * pairs short words together (`<= 9` chars, or `12` in long lines) and keeps long words solo.
         */
        internal fun packWallRows(words: List<String>, wide: Boolean = false): List<List<Int>> {
            val room = if (wide) 18 else if (words.size > 8) 12 else 9
            val most = if (wide) 4 else 2
            val rows = ArrayList<MutableList<Int>>()
            for (i in words.indices) {
                val last = rows.lastOrNull()
                if (last != null && last.size < most && last.sumOf { words[it].length } + words[i].length <= room) {
                    last.add(i)
                } else {
                    rows.add(mutableListOf(i))
                }
            }
            return rows
        }
    }
}
