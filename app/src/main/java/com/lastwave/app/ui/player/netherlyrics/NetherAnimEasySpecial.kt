/*
 * Based on NetherFlow by Volodya.rua - https://github.com/volodya-rua/NetherFlow
 * GNU GPL v3 only, with additional terms (credit, name and logo): see NOTICE.
 */
package com.lastwave.app.ui.player.netherlyrics

import android.content.Context
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Renders the 10 Easy-to-Read & Special NetherFlow lyrics animations:
 * `nff` (Soul), `scroll`, `lens`, `pop`, `drift`, `wall`, `echo`, `smear`, `glitch`, `stretch`.
 */
internal class NetherAnimEasySpecial {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val shapePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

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
        val prevLine = lines.getOrNull(activeIdx - 1)
        val cx = width * 0.5f
        val cy = height * 0.46f
        val activeWordIdx = line.activeWordIndex(posMs).coerceAtLeast(0)
        val lineAgeSec = ((posMs - line.startMs) / 1000f).coerceAtLeast(0f)
        val timeSec = nowMs / 1000.0

        paint.typeface = playerTypeface
        glowPaint.typeface = playerTypeface
        paint.textSkewX = 0f
        paint.textScaleX = 1f

        when (key) {
            "nff" -> renderSoul(canvas, context, width, height, cx, cy, line, activeWordIdx, posMs, nowMs, kick, opts, primary, secondary, foreground)
            "scroll" -> renderScroll(canvas, context, width, height, lines, activeIdx, posMs, nowMs, kick, opts, primary, foreground)
            "lens" -> renderLens(canvas, width, cx, cy, line, activeWordIdx, posMs, kick, opts, primary, foreground)
            "pop" -> renderPop(canvas, context, width, cx, cy, line, activeWordIdx, posMs, nowMs, kick, opts, primary, foreground)
            "drift" -> renderDrift(canvas, width, cx, cy, line, activeWordIdx, posMs, timeSec, kick, opts, primary, secondary, foreground)
            "wall" -> renderWall(canvas, width, height, cx, cy, line, prevLine, lineAgeSec, activeWordIdx, posMs, kick, opts, primary, foreground)
            "echo" -> renderEcho(canvas, context, width, height, cx, cy, line, activeWordIdx, posMs, nowMs, kick, opts, primary, secondary, foreground, playerTypeface)
            "smear" -> renderSmear(canvas, width, cx, cy, line, activeWordIdx, posMs, kick, opts, primary, secondary, foreground)
            "glitch" -> renderGlitch(canvas, width, cx, cy, line, activeWordIdx, posMs, nowMs, kick, opts, primary, secondary, foreground)
            "stretch" -> renderStretch(canvas, width, height, cx, cy, line, activeWordIdx, posMs, kick, opts, primary, foreground)
            else -> return false
        }
        return true
    }

    private fun renderSoul(
        canvas: Canvas,
        context: Context,
        w: Float,
        h: Float,
        cx: Float,
        cy: Float,
        line: NfLine,
        activeWordIdx: Int,
        posMs: Long,
        nowMs: Double,
        kick: Float,
        opts: NetherLyricsOptions,
        primary: Color,
        secondary: Color,
        foreground: Color,
    ) {
        val word = line.words.getOrNull(activeWordIdx) ?: return
        val ageSec = ((posMs - word.startMs) / 1000f).coerceAtLeast(0f)
        val p = line.progressAt(posMs, activeWordIdx)
        val orbR = min(w, h) * (0.42f + kick * 0.08f)
        shapePaint.shader = RadialGradient(
            cx, cy, orbR,
            intArrayOf(
                primary.toArgbWithAlpha(0.32f * (0.7f + opts.glowLevel * 0.4f)),
                secondary.toArgbWithAlpha(0.14f),
                AndroidColor.TRANSPARENT,
            ),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawCircle(cx, cy, orbR, shapePaint)
        shapePaint.shader = null

        val fs = fitTextSize(word.text, w * 0.80f, min(w, h) * 0.16f * opts.wordSizeScale)
        paint.textSize = fs
        glowPaint.textSize = fs
        val baseY = cy - (paint.descent() + paint.ascent()) * 0.5f + (1f - eOut(ageSec / 0.35f)) * 22f
        val sc = mixFloat(0.88f, 1.04f, eBack(ageSec / 0.38f)) + kick * 0.04f
        canvas.save()
        canvas.translate(cx, baseY)
        canvas.scale(sc, sc)
        if (opts.glowLevel > 0.05f) {
            glowPaint.maskFilter = BlurMaskFilter(22f * opts.glowLevel, BlurMaskFilter.Blur.NORMAL)
            glowPaint.color = primary.toArgbWithAlpha(0.65f * opts.glowLevel)
            canvas.drawText(word.text, 0f, 0f, glowPaint)
            glowPaint.maskFilter = null
        }
        paint.color = mixColor(foreground, primary, p * 0.25f).toArgb()
        canvas.drawText(word.text, 0f, 0f, paint)
        canvas.restore()

        // Previous & next words whisper softly above/below.
        val subFs = min(w, h) * 0.044f
        paint.textSize = subFs
        line.words.getOrNull(activeWordIdx - 1)?.let {
            paint.color = foreground.toArgbWithAlpha(0.30f)
            canvas.drawText(it.text, cx, cy - fs * 0.92f, paint)
        }
        line.words.getOrNull(activeWordIdx + 1)?.let {
            paint.color = foreground.toArgbWithAlpha(0.40f)
            canvas.drawText(it.text, cx, cy + fs * 0.96f, paint)
        }

        if (opts.emojiEnabled && word.emojiCode != null) {
            NetherEmojiEngine.drawReaction(
                canvas, context, word.emojiCode, cx, cy - fs * 0.95f,
                min(w, h) * 0.16f, ageSec, nowMs, kick, activeWordIdx,
            )
        }
    }

    private fun renderScroll(
        canvas: Canvas,
        context: Context,
        w: Float,
        h: Float,
        lines: List<NfLine>,
        activeIdx: Int,
        posMs: Long,
        nowMs: Double,
        kick: Float,
        opts: NetherLyricsOptions,
        primary: Color,
        foreground: Color,
    ) {
        val anchorY = h * 0.36f
        val lineGap = min(w, h) * 0.135f * opts.wordSizeScale.coerceIn(0.8f, 1.3f)
        val frac = run {
            val cur = lines[activeIdx]
            val p = ((posMs - cur.startMs) / max(300L, cur.endMs - cur.startMs).toFloat()).coerceIn(0f, 1f)
            if (p > 0.85f) (p - 0.85f) / 0.15f else 0f
        }
        val baseFs = min(w, h) * 0.072f * opts.wordSizeScale.coerceIn(0.8f, 1.25f)
        for (offset in -3..4) {
            val idx = activeIdx + offset
            if (idx !in lines.indices) continue
            val ln = lines[idx]
            val y = anchorY + (offset - frac) * lineGap
            if (y < -lineGap || y > h + lineGap) continue
            val dist = abs(offset - frac)
            val isAct = offset == 0
            val alpha = when {
                isAct -> 1f
                dist < 1.5f -> 0.50f
                dist < 2.5f -> 0.28f
                else -> 0.14f
            }
            val sc = if (isAct) 1.0f + kick * 0.025f else (0.94f - dist * 0.04f).coerceAtLeast(0.76f)
            val fs = fitTextSize(ln.text, w * 0.84f, baseFs) * sc
            paint.textSize = fs
            glowPaint.textSize = fs
            val baseY = y - (paint.descent() + paint.ascent()) * 0.5f
            if (isAct && opts.glowLevel > 0.05f) {
                glowPaint.maskFilter = BlurMaskFilter(16f * opts.glowLevel, BlurMaskFilter.Blur.NORMAL)
                glowPaint.color = primary.toArgbWithAlpha(0.55f * opts.glowLevel)
                canvas.drawText(ln.text, w * 0.5f, baseY, glowPaint)
                glowPaint.maskFilter = null
            }
            paint.color = foreground.toArgbWithAlpha(alpha)
            canvas.drawText(ln.text, w * 0.5f, baseY, paint)
            if (isAct && opts.emojiEnabled) {
                val activeWIdx = ln.activeWordIndex(posMs).coerceAtLeast(0)
                val code = ln.words.getOrNull(activeWIdx)?.emojiCode
                if (code != null) {
                    val age = ((posMs - ln.words[activeWIdx].startMs) / 1000f).coerceAtLeast(0f)
                    NetherEmojiEngine.drawReaction(
                        canvas, context, code, w * 0.5f, y - fs * 1.1f,
                        min(w, h) * 0.11f, age, nowMs, kick, activeWIdx,
                    )
                }
            }
        }
    }

    private fun renderLens(
        canvas: Canvas,
        w: Float,
        cx: Float,
        cy: Float,
        line: NfLine,
        activeWordIdx: Int,
        posMs: Long,
        kick: Float,
        opts: NetherLyricsOptions,
        primary: Color,
        foreground: Color,
    ) {
        val count = line.words.size
        val baseFs = min(w * 0.088f, 68f) * opts.wordSizeScale.coerceIn(0.8f, 1.3f)
        val p = line.progressAt(posMs, activeWordIdx)
        val smoothFocus = activeWordIdx + p * 0.18f
        val spacing = w * 0.25f
        for (i in 0 until count) {
            val d = i - smoothFocus
            if (abs(d) > 3.2f) continue
            val mag = 1f / (1f + d * d * 0.65f)
            val x = cx + d * spacing * (0.72f + 0.28f * mag)
            val y = cy + abs(d) * 14f
            val fs = baseFs * (0.55f + 0.85f * mag) * (1f + if (i == activeWordIdx) kick * 0.05f else 0f)
            paint.textSize = fs
            val baseY = y - (paint.descent() + paint.ascent()) * 0.5f
            paint.color = mixColor(foreground, primary, if (i == activeWordIdx) 0.22f else 0f)
                .toArgbWithAlpha((0.20f + 0.80f * mag).coerceIn(0.15f, 1f))
            canvas.drawText(line.words[i].text, x, baseY, paint)
        }
    }

    private fun renderPop(
        canvas: Canvas,
        context: Context,
        w: Float,
        cx: Float,
        cy: Float,
        line: NfLine,
        activeWordIdx: Int,
        posMs: Long,
        nowMs: Double,
        kick: Float,
        opts: NetherLyricsOptions,
        primary: Color,
        foreground: Color,
    ) {
        val words = line.words
        val baseFs = fitTextSize(line.text, w * 0.82f, min(w * 0.095f, 76f) * opts.wordSizeScale.coerceIn(0.8f, 1.25f))
        paint.textSize = baseFs
        val space = paint.measureText(" ")
        val rowW = words.sumOf { paint.measureText(it.text).toDouble() }.toFloat() + space * (words.size - 1)
        val linesNeeded = if (rowW > w * 0.88f && words.size > 2) 2 else 1
        val mid = if (linesNeeded == 2) (words.size + 1) / 2 else words.size
        val rows = if (linesNeeded == 2) listOf(0 until mid, mid until words.size) else listOf(words.indices)

        val lh = baseFs * 1.48f
        var y = cy - (rows.size - 1) * lh * 0.5f
        for (range in rows) {
            val subW = range.sumOf { paint.measureText(words[it].text).toDouble() }.toFloat() + space * (range.count() - 1)
            var x = cx - subW * 0.5f
            for (i in range) {
                val word = words[i]
                val tw = paint.measureText(word.text)
                val wx = x + tw * 0.5f
                val isAct = i == activeWordIdx
                val sung = posMs >= word.startMs
                val age = ((posMs - word.startMs) / 1000f).coerceAtLeast(0f)
                val pop = if (isAct) eBack(age / 0.25f) + kick * 0.06f else 1f
                canvas.save()
                canvas.translate(wx, y)
                canvas.scale(pop, pop)
                if (isAct) {
                    rect.set(-tw * 0.5f - 14f, -baseFs * 0.62f, tw * 0.5f + 14f, baseFs * 0.56f)
                    shapePaint.color = primary.toArgbWithAlpha(0.92f)
                    canvas.drawRoundRect(rect, 18f, 18f, shapePaint)
                    paint.color = if (luma(primary) > 0.55f) AndroidColor.BLACK else AndroidColor.WHITE
                } else {
                    paint.color = foreground.toArgbWithAlpha(if (sung) 0.90f else 0.34f)
                }
                canvas.drawText(word.text, 0f, -(paint.descent() + paint.ascent()) * 0.5f, paint)
                canvas.restore()
                if (isAct && opts.emojiEnabled && word.emojiCode != null) {
                    NetherEmojiEngine.drawReaction(
                        canvas, context, word.emojiCode, wx, y - baseFs * 1.0f,
                        baseFs * 1.05f, age, nowMs, kick, i,
                    )
                }
                x += tw + space
            }
            y += lh
        }
    }

    private fun renderDrift(
        canvas: Canvas,
        w: Float,
        cx: Float,
        cy: Float,
        line: NfLine,
        activeWordIdx: Int,
        posMs: Long,
        timeSec: Double,
        kick: Float,
        opts: NetherLyricsOptions,
        primary: Color,
        secondary: Color,
        foreground: Color,
    ) {
        val baseFs = fitTextSize(line.text, w * 0.78f, min(w * 0.092f, 70f) * opts.wordSizeScale)
        paint.textSize = baseFs
        val count = line.words.size
        for (i in 0 until count) {
            val word = line.words[i]
            val age = ((posMs - word.startMs) / 1000f).coerceAtLeast(0f)
            val sung = posMs >= word.startMs
            val colIdx = i % 3
            val wx = cx + (colIdx - 1) * w * 0.24f + sin(timeSec * 0.9 + i * 1.7).toFloat() * 18f
            val wy = cy + (i / 3 - (count / 6f)) * baseFs * 1.4f + cos(timeSec * 0.7 + i * 1.3).toFloat() * 12f
            val alpha = if (!sung) 0.18f else if (i == activeWordIdx) 1f else 0.52f
            val driftX = if (sung) (1f - eOut(age / 0.55f)) * -40f else 30f
            paint.color = (if (i == activeWordIdx) mixColor(foreground, primary, 0.3f) else mixColor(foreground, secondary, 0.15f))
                .toArgbWithAlpha(alpha)
            canvas.save()
            canvas.translate(wx + driftX, wy)
            val s = if (i == activeWordIdx) 1.08f + kick * 0.04f else 0.96f
            canvas.scale(s, s)
            canvas.drawText(word.text, 0f, -(paint.descent() + paint.ascent()) * 0.5f, paint)
            canvas.restore()
        }
    }

    private fun renderWall(
        canvas: Canvas,
        w: Float,
        h: Float,
        cx: Float,
        cy: Float,
        line: NfLine,
        prevLine: NfLine?,
        lineAgeSec: Float,
        activeWordIdx: Int,
        posMs: Long,
        kick: Float,
        opts: NetherLyricsOptions,
        primary: Color,
        foreground: Color,
    ) {
        if (prevLine != null && lineAgeSec < 0.35f) {
            val outT = lineAgeSec / 0.35f
            paint.textSize = fitTextSize(prevLine.text, w * 0.88f, h * 0.11f)
            paint.color = foreground.toArgbWithAlpha((1f - outT) * 0.32f)
            canvas.drawText(prevLine.text.uppercase(), cx, cy - outT * h * 0.28f, paint)
        }
        val words = line.words
        val rows = max(1, (words.size + 1) / 2)
        val rowH = min(h * 0.65f / rows, h * 0.17f) * opts.wordSizeScale.coerceIn(0.8f, 1.25f)
        var y = cy - (rows - 1) * rowH * 0.5f
        var idx = 0
        while (idx < words.size) {
            val rowWords = words.subList(idx, min(idx + 2, words.size))
            val txt = rowWords.joinToString(" ") { it.text.uppercase() }
            val fs = fitTextSize(txt, w * 0.90f, rowH * 0.86f)
            paint.textSize = fs
            val anySung = rowWords.any { posMs >= it.startMs }
            val isAct = activeWordIdx in idx until min(idx + 2, words.size)
            val enter = eOut(lineAgeSec / 0.32f)
            paint.color = (if (isAct) mixColor(foreground, primary, 0.28f) else foreground)
                .toArgbWithAlpha(if (anySung) 1f else 0.26f)
            canvas.save()
            canvas.translate(cx, y + (1f - enter) * 32f)
            val sc = if (isAct) 1f + kick * 0.03f else 0.96f
            canvas.scale(sc, sc)
            canvas.drawText(txt, 0f, -(paint.descent() + paint.ascent()) * 0.5f, paint)
            canvas.restore()
            y += rowH
            idx += 2
        }
    }

    private fun renderEcho(
        canvas: Canvas,
        context: Context,
        w: Float,
        h: Float,
        cx: Float,
        cy: Float,
        line: NfLine,
        activeWordIdx: Int,
        posMs: Long,
        nowMs: Double,
        kick: Float,
        opts: NetherLyricsOptions,
        primary: Color,
        secondary: Color,
        foreground: Color,
        playerTypeface: Typeface,
    ) {
        val word = line.words.getOrNull(activeWordIdx) ?: return
        val age = ((posMs - word.startMs) / 1000f).coerceAtLeast(0f)
        val txt = word.text.uppercase()
        val bigFs = fitTextSize(txt, w * 1.45f, min(w, h) * 0.34f * opts.wordSizeScale)
        paint.typeface = playerTypeface
        paint.textSize = bigFs
        paint.color = (if (activeWordIdx % 2 == 0) primary else secondary).toArgbWithAlpha(0.18f + kick * 0.08f)
        canvas.drawText(txt, cx, cy - (paint.descent() + paint.ascent()) * 0.5f, paint)

        val fgFs = fitTextSize(txt, w * 0.86f, min(w, h) * 0.16f * opts.wordSizeScale)
        paint.textSize = fgFs
        val pop = eBack(age / 0.28f) + kick * 0.04f
        canvas.save()
        canvas.translate(cx, cy)
        canvas.scale(pop, pop)
        paint.color = foreground.toArgb()
        canvas.drawText(txt, 0f, -(paint.descent() + paint.ascent()) * 0.5f, paint)
        canvas.restore()

        if (opts.emojiEnabled && word.emojiCode != null) {
            NetherEmojiEngine.drawReaction(canvas, context, word.emojiCode, cx, cy - fgFs * 0.95f, min(w, h) * 0.14f, age, nowMs, kick, activeWordIdx)
        }
    }

    private fun renderSmear(
        canvas: Canvas,
        w: Float,
        cx: Float,
        cy: Float,
        line: NfLine,
        activeWordIdx: Int,
        posMs: Long,
        kick: Float,
        opts: NetherLyricsOptions,
        primary: Color,
        secondary: Color,
        foreground: Color,
    ) {
        val word = line.words.getOrNull(activeWordIdx) ?: return
        val age = ((posMs - word.startMs) / 1000f).coerceAtLeast(0f)
        val smearT = 1f - eOut(age / 0.28f)
        val fs = fitTextSize(word.text.uppercase(), w * 0.84f, w * 0.14f * opts.wordSizeScale)
        paint.textSize = fs
        val baseY = cy - (paint.descent() + paint.ascent()) * 0.5f
        val dir = if (activeWordIdx % 2 == 0) 1f else -1f
        for (k in 5 downTo 1) {
            paint.color = (if (k % 2 == 0) primary else secondary).toArgbWithAlpha((0.18f / k) * (0.4f + smearT * 1.4f + kick * 0.4f))
            canvas.drawText(word.text.uppercase(), cx + dir * k * (10f + smearT * 36f), baseY, paint)
        }
        paint.color = foreground.toArgb()
        canvas.drawText(word.text.uppercase(), cx + dir * smearT * 42f, baseY, paint)
    }

    private fun renderGlitch(
        canvas: Canvas,
        w: Float,
        cx: Float,
        cy: Float,
        line: NfLine,
        activeWordIdx: Int,
        posMs: Long,
        nowMs: Double,
        kick: Float,
        opts: NetherLyricsOptions,
        primary: Color,
        secondary: Color,
        foreground: Color,
    ) {
        val word = line.words.getOrNull(activeWordIdx) ?: return
        val age = ((posMs - word.startMs) / 1000f).coerceAtLeast(0f)
        val step = (nowMs / 33.3).toInt() // 30 fps digital glitch cadence
        val txt = word.text.uppercase()
        val fs = fitTextSize(txt, w * 0.82f, w * 0.14f * opts.wordSizeScale)
        paint.textSize = fs
        val baseY = cy - (paint.descent() + paint.ascent()) * 0.5f
        val energy = if (age < 0.16f) 1f else 0.18f + kick * 0.4f

        // RGB fringe split
        paint.color = AndroidColor.argb((170 * energy).toInt().coerceIn(0, 255), 255, 48, 88)
        canvas.drawText(txt, cx - 10f * energy, baseY, paint)
        paint.color = AndroidColor.argb((170 * energy).toInt().coerceIn(0, 255), 48, 224, 255)
        canvas.drawText(txt, cx + 10f * energy, baseY, paint)

        // Sliced horizontal strips
        val slices = 5
        val sliceH = (fs * 1.2f) / slices
        for (s in 0 until slices) {
            val shift = (hash2(s, step) - 0.5f) * 44f * energy
            val top = cy - fs * 0.6f + s * sliceH
            canvas.save()
            canvas.clipRect(0f, top, w, top + sliceH)
            paint.color = foreground.toArgb()
            canvas.drawText(txt, cx + shift, baseY, paint)
            canvas.restore()
        }
        // Flickering digital bars
        if (energy > 0.25f) {
            shapePaint.color = (if (step % 2 == 0) primary else secondary).toArgbWithAlpha(0.5f * energy)
            val by = cy + (hash2(step, 7) - 0.5f) * fs
            canvas.drawRect(cx - w * 0.35f, by, cx + w * 0.35f, by + 5f, shapePaint)
        }
    }

    private fun renderStretch(
        canvas: Canvas,
        w: Float,
        h: Float,
        cx: Float,
        cy: Float,
        line: NfLine,
        activeWordIdx: Int,
        posMs: Long,
        kick: Float,
        opts: NetherLyricsOptions,
        primary: Color,
        foreground: Color,
    ) {
        val word = line.words.getOrNull(activeWordIdx) ?: return
        val txt = word.text.uppercase()
        val p = line.progressAt(posMs, activeWordIdx)
        val rubber = sin(p * PI_F) * 0.42f + kick * 0.08f
        val fs = fitTextSize(txt, w * 0.72f, min(w, h) * 0.14f * opts.wordSizeScale)
        paint.textSize = fs
        canvas.save()
        canvas.translate(cx, cy)
        paint.textSkewX = -0.14f
        canvas.scale(1f + rubber, 1f / (1f + rubber * 0.5f))
        paint.color = mixColor(foreground, primary, p * 0.3f).toArgb()
        canvas.drawText(txt, 0f, -(paint.descent() + paint.ascent()) * 0.5f, paint)
        canvas.restore()
        paint.textSkewX = 0f
    }

    private fun fitTextSize(text: String, maxWidth: Float, maxSize: Float): Float {
        paint.textSize = maxSize
        val measured = max(1f, paint.measureText(text))
        return if (measured > maxWidth) maxSize * (maxWidth / measured) else maxSize
    }
}
