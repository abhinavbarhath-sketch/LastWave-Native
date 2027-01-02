/*
 * Based on NetherFlow by Volodya.rua - https://github.com/volodya-rua/NetherFlow
 * GNU GPL v3 only, with additional terms (credit, name and logo): see NOTICE.
 * Easy-to-Read & Special NetherFlow lyrics animations: delegates the 5 signature looks
 * (`nff`, `echo`, `glitch`, `smear`, `stretch`) to [NetherSignatureLooks] and renders
 * `scroll`, `lens`, `pop`, `drift`, `wall` with wordLift, wordEntrance & 3D Fluent Emojis.
 */
package com.lastwave.app.ui.player.netherlyrics

import android.content.Context
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

internal class NetherAnimEasySpecial {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        setShadowLayer(10f, 0f, 3f, AndroidColor.argb(160, 0, 0, 0))
    }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val shapePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val signatures = NetherSignatureLooks()

    // Critically damped spring state for `scroll` (matching NetherFlow `scroll.rs` k = 7.5).
    private var scrollY = 0f
    private var scrollV = 0f
    private var scrollInit = false
    private var lastScrollLineIdx = -1
    private var lastNowMs = 0.0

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
        val cx = width * 0.5f
        val cy = if (opts.showReadableCaption && key !in SELF_READABLE_KEYS) height * 0.43f else height * 0.47f
        val activeWordIdx = line.activeWordIndex(posMs).coerceAtLeast(0)
        val lineAgeSec = ((posMs - line.startMs) / 1000f).coerceAtLeast(0f)
        val timeSec = nowMs / 1000.0

        val (ink, accent, secCol) = when (opts.colorMode) {
            NfColorMode.WHITE -> Triple(Color.White, Color.White, Color.White)
            NfColorMode.CUSTOM -> Triple(foreground, Color(opts.customPrimaryArgb), Color(opts.customSecondaryArgb))
            NfColorMode.LASTWAVE, NfColorMode.ORIGINAL -> Triple(foreground, primary, secondary)
        }

        paint.typeface = playerTypeface
        glowPaint.typeface = playerTypeface
        paint.textSkewX = 0f
        paint.textScaleX = 1f

        when (key) {
            "nff" -> signatures.renderSoul(canvas, context, width, height, cx, cy, lines, activeIdx, posMs, nowMs, kick, opts, accent, secCol, ink, playerTypeface)
            "echo" -> signatures.renderEcho(canvas, context, width, height, cx, cy, lines, activeIdx, posMs, nowMs, kick, opts, accent, secCol, ink, playerTypeface)
            "glitch" -> signatures.renderGlitch(canvas, context, width, height, cx, cy, line, posMs, nowMs, kick, opts, accent, secCol, ink, playerTypeface)
            "smear" -> signatures.renderSmear(canvas, context, width, height, cx, cy, line, posMs, nowMs, kick, opts, accent, secCol, ink, playerTypeface)
            "stretch" -> signatures.renderStretch(canvas, context, width, height, cx, cy, line, posMs, nowMs, kick, opts, accent, secCol, ink, playerTypeface)
            "scroll" -> renderScroll(canvas, context, width, height, lines, activeIdx, posMs, nowMs, dt, kick, opts, accent, ink)
            "lens" -> renderLens(canvas, context, width, height, cx, cy, line, activeWordIdx, posMs, nowMs, kick, opts, accent, ink)
            "pop" -> renderPop(canvas, context, width, height, cx, cy, line, activeWordIdx, posMs, nowMs, kick, opts, accent, ink)
            "drift" -> renderDrift(canvas, context, width, height, cx, cy, line, activeWordIdx, posMs, nowMs, timeSec, kick, opts, accent, secCol, ink)
            "wall" -> renderWall(canvas, context, width, height, cx, cy, line, prevLine, lineAgeSec, activeWordIdx, posMs, nowMs, kick, opts, accent, ink)
            else -> return false
        }
        return true
    }

    /** Scroll: critically damped spring (`k=7.5`), soft word sweep, `wordLift`, `Lines around`, and 3D Fluent Emojis! */
    private fun renderScroll(
        canvas: Canvas, context: Context, w: Float, h: Float,
        lines: List<NfLine>, activeIdx: Int, posMs: Long, nowMs: Double, dt: Float, kick: Float,
        opts: NetherLyricsOptions, accent: Color, ink: Color,
    ) {
        val anchorY = h * 0.34f
        val baseFs = min(w * 0.068f, 44f) * opts.wordSizeScale.coerceIn(0.8f, 1.25f)
        val lineGap = baseFs * 2.15f
        val targetY = activeIdx * lineGap
        if (!scrollInit || abs(activeIdx - lastScrollLineIdx) > 4) {
            scrollY = targetY
            scrollV = 0f
            scrollInit = true
        } else {
            val k = 7.5f
            val x = scrollY - targetY
            val e = exp(-k * dt)
            scrollY = targetY + (x + (scrollV + k * x) * dt) * e
            scrollV = (scrollV - k * (scrollV + k * x) * dt) * e
        }
        lastScrollLineIdx = activeIdx

        val edgeZone = h * 0.18f
        val activeWIdx = lines[activeIdx].activeWordIndex(posMs).coerceAtLeast(0)
        val liftMul = opts.wordLift.factor

        for (offset in -4..5) {
            val idx = activeIdx + offset
            if (idx !in lines.indices) continue
            if (offset < 0 && !opts.linesAround.showPrev) continue
            if (offset > 0 && !opts.linesAround.showNext) continue
            val ln = lines[idx]
            val y = anchorY + (idx * lineGap - scrollY)
            if (y < -lineGap || y > h + lineGap) continue
            val topFade = c01(y / edgeZone).let { it * it * (3f - 2f * it) }
            val botFade = c01((h - y) / edgeZone).let { it * it * (3f - 2f * it) }
            val edgeAlpha = topFade * botFade
            if (edgeAlpha <= 0.02f) continue

            val isAct = idx == activeIdx
            val baseAlpha = when {
                isAct -> 1f
                offset < 0 -> 0.30f
                else -> (0.58f - (offset - 1) * 0.12f).coerceAtLeast(0.22f)
            } * edgeAlpha
            val fs = fitTextSize(ln.text, w * 0.86f, baseFs) * (if (isAct) 1.0f + kick * 0.025f else 0.94f)
            paint.textSize = fs
            glowPaint.textSize = fs
            val baseY = y - (paint.descent() + paint.ascent()) * 0.5f

            if (isAct) {
                if (opts.glowLevel > 0.05f) {
                    glowPaint.maskFilter = BlurMaskFilter(max(4f, 18f * opts.glowLevel), BlurMaskFilter.Blur.NORMAL)
                    glowPaint.color = accent.toArgbWithAlpha(0.58f * opts.glowLevel * edgeAlpha)
                    canvas.drawText(ln.text, w * 0.5f, baseY, glowPaint)
                    glowPaint.maskFilter = null
                }
                val space = paint.measureText(" ")
                val totalW = ln.words.sumOf { paint.measureText(it.text).toDouble() }.toFloat() + space * (ln.words.size - 1)
                var x = w * 0.5f - totalW * 0.5f
                val softPx = max(8f, fs * 0.18f * opts.sweepEdgeSoftness)
                for (wi in ln.words.indices) {
                    val word = ln.words[wi]
                    val tw = paint.measureText(word.text)
                    val wx = x + tw * 0.5f
                    val p = ln.progressAt(posMs, wi)
                    val wLift = if (wi == activeWIdx && p > 0f && p < 1f) -fs * 0.06f * liftMul else 0f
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
                    x += tw + space
                }
                if (opts.emojiEnabled) {
                    val code = ln.words.getOrNull(activeWIdx)?.emojiCode
                    if (code != null) {
                        val age = ((posMs - ln.words[activeWIdx].startMs) / 1000f).coerceAtLeast(0f)
                        NetherEmojiEngine.drawReaction(canvas, context, code, w * 0.5f, y - fs * 1.18f, min(w, h) * 0.12f, age, nowMs, kick, activeWIdx, edgeAlpha)
                    }
                }
            } else {
                paint.color = (if (offset > 0) mixColor(ink, accent, 0.32f) else ink).toArgbWithAlpha(baseAlpha)
                canvas.drawText(ln.text, w * 0.5f, baseY, paint)
            }
        }
    }

    /** Lens: magnifying word zoom (`1.52 - d*0.28`) with vibrant rounded accent block + 3D Emojis! */
    private fun renderLens(
        canvas: Canvas, context: Context, w: Float, h: Float, cx: Float, cy: Float,
        line: NfLine, activeWordIdx: Int, posMs: Long, nowMs: Double, kick: Float,
        opts: NetherLyricsOptions, accent: Color, ink: Color,
    ) {
        val count = line.words.size
        if (count == 0) return
        val baseFs = min(w * 0.082f, 54f) * opts.wordSizeScale.coerceIn(0.75f, 1.25f)
        val p = line.progressAt(posMs, activeWordIdx)
        val smoothFocus = activeWordIdx + p * 0.15f
        val scales = FloatArray(count) { i ->
            val d = abs(i - smoothFocus).coerceAtMost(3f)
            (1.52f - d * 0.28f).coerceAtLeast(0.62f)
        }
        paint.textSize = baseFs
        val gap = baseFs * 0.42f
        val widths = FloatArray(count) { i -> paint.measureText(line.words[i].text) * scales[i] }
        val focusX = run {
            var x = 0f
            for (i in 0 until activeWordIdx) x += widths[i] + gap
            x + widths[activeWordIdx] * 0.5f
        }
        val liftMul = opts.wordLift.factor
        var x = 0f
        for (i in 0 until count) {
            val wx = cx + (x + widths[i] * 0.5f) - focusX
            val d = abs(i - smoothFocus)
            val edgeFade = c01((w * 0.5f - abs(wx)) / (w * 0.12f))
            if (edgeFade > 0.02f && d <= 3.6f) {
                val isAct = i == activeWordIdx
                val fs = baseFs * scales[i] * (if (isAct) 1f + kick * 0.05f else 1f)
                val wLift = if (isAct) -baseFs * 0.07f * liftMul else 0f
                paint.textSize = fs
                val tw = paint.measureText(line.words[i].text)
                if (isAct) {
                    rect.set(wx - tw * 0.5f - 18f, cy + wLift - fs * 0.64f, wx + tw * 0.5f + 18f, cy + wLift + fs * 0.58f)
                    shapePaint.color = accent.toArgbWithAlpha(0.95f * edgeFade)
                    canvas.drawRoundRect(rect, 18f, 18f, shapePaint)
                    paint.color = (if (luma(accent) > 0.56f) Color.Black else Color.White).toArgbWithAlpha(edgeFade)
                } else {
                    val alpha = ((1f - min(d, 3f) * 0.22f) * edgeFade).coerceIn(0.18f, 0.85f)
                    paint.color = ink.toArgbWithAlpha(alpha)
                }
                canvas.drawText(line.words[i].text, wx, cy + wLift - (paint.descent() + paint.ascent()) * 0.5f, paint)
            }
            x += widths[i] + gap
        }
        NetherEmojiEngine.drawLineReactions(canvas, context, line, posMs, nowMs, kick, w, h, opts)
    }

    /** Pop: multi-row balanced line where the active word pops on a glowing accent pill + 3D Emojis! */
    private fun renderPop(
        canvas: Canvas, context: Context, w: Float, h: Float, cx: Float, cy: Float,
        line: NfLine, activeWordIdx: Int, posMs: Long, nowMs: Double, kick: Float,
        opts: NetherLyricsOptions, accent: Color, ink: Color,
    ) {
        val (fs, rows) = wrapWords(line.words, w * 0.84f, min(w * 0.09f, h * 0.095f) * opts.wordSizeScale.coerceIn(0.8f, 1.25f))
        paint.textSize = fs
        val space = paint.measureText(" ")
        val lh = fs * 1.48f
        val entMul = opts.wordEntrance.factor
        val liftMul = opts.wordLift.factor
        var y = cy - (rows.size - 1) * lh * 0.5f
        for (row in rows) {
            val rowW = row.sumOf { paint.measureText(it.second.text).toDouble() }.toFloat() + space * (row.size - 1)
            var x = cx - rowW * 0.5f
            for ((i, word) in row) {
                val tw = paint.measureText(word.text)
                val wx = x + tw * 0.5f
                val isAct = i == activeWordIdx
                val sung = posMs >= word.startMs
                val age = ((posMs - word.startMs) / 1000f).coerceAtLeast(0f)
                val pop = if (isAct) 1f + (eBack(age / 0.24f) - 1f) * entMul + kick * 0.06f else 1f
                val wLift = if (isAct) -fs * 0.08f * liftMul else 0f
                canvas.save()
                canvas.translate(wx, y + wLift)
                canvas.scale(pop, pop)
                if (isAct) {
                    if (opts.glowLevel > 0.05f) {
                        glowPaint.maskFilter = BlurMaskFilter(max(4f, 18f * opts.glowLevel), BlurMaskFilter.Blur.NORMAL)
                        glowPaint.color = accent.toArgbWithAlpha(0.55f * opts.glowLevel)
                        rect.set(-tw * 0.5f - 16f, -fs * 0.64f, tw * 0.5f + 16f, fs * 0.58f)
                        canvas.drawRoundRect(rect, 18f, 18f, glowPaint)
                        glowPaint.maskFilter = null
                    }
                    rect.set(-tw * 0.5f - 14f, -fs * 0.62f, tw * 0.5f + 14f, fs * 0.56f)
                    shapePaint.color = accent.toArgbWithAlpha(0.95f)
                    canvas.drawRoundRect(rect, 18f, 18f, shapePaint)
                    paint.color = if (luma(accent) > 0.56f) AndroidColor.BLACK else AndroidColor.WHITE
                } else {
                    paint.color = ink.toArgbWithAlpha(if (sung) 0.90f else opts.upcomingWordAlpha)
                }
                canvas.drawText(word.text, 0f, -(paint.descent() + paint.ascent()) * 0.5f, paint)
                canvas.restore()
                if (isAct && opts.emojiEnabled && word.emojiCode != null) {
                    NetherEmojiEngine.drawReaction(canvas, context, word.emojiCode, wx, y - fs * 1.12f, fs * 1.05f, age, nowMs, kick, i)
                }
                x += tw + space
            }
            y += lh
        }
    }

    /** Drift: readable centered wrapped rows gently drifting and glowing + 3D Emojis! */
    private fun renderDrift(
        canvas: Canvas, context: Context, w: Float, h: Float, cx: Float, cy: Float,
        line: NfLine, activeWordIdx: Int, posMs: Long, nowMs: Double, timeSec: Double, kick: Float,
        opts: NetherLyricsOptions, accent: Color, secondary: Color, ink: Color,
    ) {
        val (fs, rows) = wrapWords(line.words, w * 0.84f, min(w * 0.088f, h * 0.092f) * opts.wordSizeScale.coerceIn(0.8f, 1.25f))
        paint.textSize = fs
        glowPaint.textSize = fs
        val space = paint.measureText(" ")
        val lh = fs * 1.42f
        val liftMul = opts.wordLift.factor
        var y = cy - (rows.size - 1) * lh * 0.5f
        for ((ri, row) in rows.withIndex()) {
            val rowW = row.sumOf { paint.measureText(it.second.text).toDouble() }.toFloat() + space * (row.size - 1)
            var x = cx - rowW * 0.5f
            val rowDrift = sin(timeSec * 0.75 + ri * 1.2).toFloat() * 14f
            for ((i, word) in row) {
                val tw = paint.measureText(word.text)
                val wx = x + tw * 0.5f + rowDrift
                val wy = y + cos(timeSec * 0.9 + i * 0.9).toFloat() * 6f
                val isAct = i == activeWordIdx
                val sung = posMs >= word.startMs
                val wLift = if (isAct) -fs * 0.07f * liftMul else 0f
                val baseY = -(paint.descent() + paint.ascent()) * 0.5f
                canvas.save()
                canvas.translate(wx, wy + wLift)
                val sc = if (isAct) 1.08f + kick * 0.05f else 0.96f
                canvas.scale(sc, sc)
                if (isAct && opts.glowLevel > 0.05f) {
                    glowPaint.maskFilter = BlurMaskFilter(max(4f, 16f * opts.glowLevel), BlurMaskFilter.Blur.NORMAL)
                    glowPaint.color = accent.toArgbWithAlpha(0.55f * opts.glowLevel)
                    canvas.drawText(word.text, 0f, baseY, glowPaint)
                    glowPaint.maskFilter = null
                }
                paint.color = (if (isAct) mixColor(ink, accent, 0.34f) else if (sung) ink else mixColor(ink, secondary, 0.25f))
                    .toArgbWithAlpha(if (isAct) 1f else if (sung) 0.80f else opts.upcomingWordAlpha)
                canvas.drawText(word.text, 0f, baseY, paint)
                canvas.restore()
                x += tw + space
            }
            y += lh
        }
        NetherEmojiEngine.drawLineReactions(canvas, context, line, posMs, nowMs, kick, w, h, opts)
    }

    private fun renderWall(
        canvas: Canvas, context: Context, w: Float, h: Float, cx: Float, cy: Float,
        line: NfLine, prevLine: NfLine?, lineAgeSec: Float, activeWordIdx: Int, posMs: Long, nowMs: Double, kick: Float,
        opts: NetherLyricsOptions, accent: Color, ink: Color,
    ) {
        val entMul = opts.wordEntrance.factor
        if (prevLine != null && opts.linesAround.showPrev && lineAgeSec < 0.32f) {
            val outT = lineAgeSec / 0.32f
            val prevTxt = if (opts.capsMode == NfCapsMode.NEVER) prevLine.text else prevLine.text.uppercase()
            paint.textSize = fitTextSize(prevTxt, w * 0.86f, h * 0.095f)
            paint.color = ink.toArgbWithAlpha((1f - outT) * 0.28f)
            canvas.drawText(prevTxt, cx, cy - outT * h * 0.25f, paint)
        }
        val words = line.words
        val rows = max(1, (words.size + 1) / 2)
        val rowH = min(h * 0.58f / rows, h * 0.145f) * opts.wordSizeScale.coerceIn(0.8f, 1.25f)
        var y = cy - (rows - 1) * rowH * 0.5f
        var idx = 0
        while (idx < words.size) {
            val rowWords = words.subList(idx, min(idx + 2, words.size))
            val txt = rowWords.joinToString(" ") { if (opts.capsMode == NfCapsMode.NEVER) it.text else it.text.uppercase() }
            val fs = fitTextSize(txt, w * 0.86f, rowH * 0.82f)
            paint.textSize = fs
            glowPaint.textSize = fs
            val anySung = rowWords.any { posMs >= it.startMs }
            val isAct = activeWordIdx in idx until min(idx + 2, words.size)
            val enter = eOut(lineAgeSec / 0.28f)
            val baseY = -(paint.descent() + paint.ascent()) * 0.5f
            canvas.save()
            canvas.translate(cx, y + (1f - enter) * 28f * entMul)
            val sc = if (isAct) 1f + kick * 0.045f else 0.96f
            canvas.scale(sc, sc)
            if (isAct && opts.glowLevel > 0.05f) {
                glowPaint.maskFilter = BlurMaskFilter(max(4f, 18f * opts.glowLevel), BlurMaskFilter.Blur.NORMAL)
                glowPaint.color = accent.toArgbWithAlpha(0.55f * opts.glowLevel)
                canvas.drawText(txt, 0f, baseY, glowPaint)
                glowPaint.maskFilter = null
            }
            paint.color = (if (isAct) mixColor(ink, accent, 0.30f) else ink)
                .toArgbWithAlpha(if (anySung) 1f else opts.upcomingWordAlpha)
            canvas.drawText(txt, 0f, baseY, paint)
            canvas.restore()
            y += rowH
            idx += 2
        }
        NetherEmojiEngine.drawLineReactions(canvas, context, line, posMs, nowMs, kick, w, h, opts)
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
        private val SELF_READABLE_KEYS = setOf("scroll", "nff", "pop", "drift")
    }
}
