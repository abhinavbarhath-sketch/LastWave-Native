/*
 * Based on NetherFlow by Volodya.rua - https://github.com/volodya-rua/NetherFlow
 * GNU GPL v3 only, with additional terms (credit, name and logo): see NOTICE.
 * Faithful Kotlin/Canvas ports of NetherFlow's 5 signature lyrics engines:
 * soul.rs (12-row letter-foot light pour), echo.rs (March/Centre split+script/Build + Heart),
 * glitch.rs (3-row stack + strip/smear/30fps bands/noise + dual bloom),
 * smear.rs (hero-row stack + 16-step directional streak + idle patches),
 * stretch.rs (flush justified block + side word + 3D Camera yaw/tilt + rubber spring).
 */
package com.lastwave.app.ui.player.netherlyrics

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Camera
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.lastwave.app.ui.player.hasNonLatinScript
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

internal class NetherSignatureLooks {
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
    private val path = Path()
    private val camera = Camera()
    private val matrix3d = Matrix()

    // Cached per-row volumetric light-pour profiles for Soul (`soul.rs` 12-level letter-foot pour).
    private class SoulRowPour(
        val columns: FloatArray,
        val minX: Float,
        val maxX: Float,
        val footY: Float,
        val startMs: Long,
        val endMs: Long,
    )

    private var cachedSoulKey: Long = Long.MIN_VALUE
    private var cachedSoulPours: List<SoulRowPour> = emptyList()
    private var soulMaskBmp: Bitmap? = null
    private var soulMaskCanvas: Canvas? = null
    private val soulMaskPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = AndroidColor.WHITE
        textAlign = Paint.Align.CENTER
    }
    private val fallingPours = ArrayList<SoulRowPour>(6)
    private var lastSoulLineIdx = -1

    // ───────────────────────────── SOUL (`soul.rs`) ─────────────────────────────
    fun renderSoul(
        canvas: Canvas,
        context: Context,
        w: Float,
        h: Float,
        cx: Float,
        cy: Float,
        lines: List<NfLine>,
        activeIdx: Int,
        posMs: Long,
        nowMs: Double,
        kick: Float,
        opts: NetherLyricsOptions,
        accent: Color,
        secondary: Color,
        ink: Color,
        playerTypeface: Typeface,
    ) {
        val line = lines[activeIdx]
        val track = if (line.text.hasNonLatinScript()) 0f else -0.014f
        paint.letterSpacing = track
        glowPaint.letterSpacing = track
        val italicFace = Typeface.create(playerTypeface, Typeface.BOLD_ITALIC)
        val maxW = min(w * 0.84f, 920f)
        val maxFs = min(w, h) * 0.112f * opts.wordSizeScale.coerceIn(0.8f, 1.3f)

        // Balanced even rows (binary search width matching `soul.rs:even`).
        val (fs, rows) = layoutBalancedSoulRows(line, maxW, maxFs, opts, playerTypeface, italicFace)
        val lh = fs * 1.36f
        val startY = cy - (rows.size - 1) * lh * 0.5f - h * 0.04f

        // Compute per-row horizontal layout + row timing spans.
        data class PlacedWord(val idx: Int, val word: NfWord, val x: Float, val y: Float, val w: Float, val fs: Float, val em: Boolean, val rowIdx: Int)
        val placed = ArrayList<PlacedWord>(line.words.size)
        val rowSpans = ArrayList<Pair<Long, Long>>(rows.size)
        val rowPlaced = ArrayList<List<PlacedWord>>(rows.size)

        for ((ri, row) in rows.withIndex()) {
            val ry = startY + ri * lh
            paint.typeface = playerTypeface
            paint.textSize = fs
            val space = paint.measureText(" ")
            val widths = FloatArray(row.size) { j ->
                val word = row[j].second
                val em = opts.biggerAccentWord && word.isAccent
                paint.typeface = if (em) italicFace else playerTypeface
                paint.textSize = if (em) fs * 1.10f else fs
                paint.measureText(word.text)
            }
            val totalW = widths.sum() + space * (row.size - 1)
            var x = cx - totalW * 0.5f
            val rWords = ArrayList<PlacedWord>(row.size)
            var rStart = Long.MAX_VALUE
            var rEnd = Long.MIN_VALUE
            for ((j, iw) in row.withIndex()) {
                val (wi, word) = iw
                val em = opts.biggerAccentWord && word.isAccent
                val wFs = if (em) fs * 1.10f else fs
                val pw = PlacedWord(wi, word, x + widths[j] * 0.5f, ry, widths[j], wFs, em, ri)
                placed.add(pw)
                rWords.add(pw)
                rStart = min(rStart, word.startMs)
                rEnd = max(rEnd, word.endMs)
                x += widths[j] + space
            }
            rowPlaced.add(rWords)
            rowSpans.add(rStart to max(rStart + 120L, rEnd))
        }

        // Cache per-row 12-level letter-foot intensity profiles sampled from real glyph bitmaps!
        val soulKey = (activeIdx.toLong() shl 24) xor (w.toInt().toLong() shl 12) xor (fs.toInt().toLong() shl 4) xor (if (opts.biggerAccentWord) 1L else 0L)
        if (activeIdx != lastSoulLineIdx) {
            // Keep just-ended row pours falling downward over 1.3 s like `soul.rs:FALL`!
            for (p in cachedSoulPours) {
                if (posMs >= p.startMs && fallingPours.size < 6) {
                    fallingPours.add(SoulRowPour(p.columns, p.minX, p.maxX, p.footY, p.startMs, min(p.endMs, posMs)))
                }
            }
            lastSoulLineIdx = activeIdx
        }
        if (soulKey != cachedSoulKey) {
            cachedSoulKey = soulKey
            cachedSoulPours = rowPlaced.mapIndexed { ri, rWords ->
                buildSoulRowPour(
                    rowWords = rWords.map { Triple(it.word.text, it.x, it.fs to it.em) },
                    rowY = startY + ri * lh,
                    fs = fs,
                    startMs = rowSpans[ri].first,
                    endMs = rowSpans[ri].second,
                    baseFace = playerTypeface,
                    italicFace = italicFace,
                )
            }
        }
        fallingPours.removeAll { posMs - it.endMs > 1300L }

        // Draw falling previous-line light pours + active row pours (12 fanning depth slices!).
        val glowMul = (0.45f + opts.glowLevel * 0.75f) * (1f + kick * 0.25f)
        for (pour in fallingPours) {
            val fallAge = ((posMs - pour.endMs) / 1300f).coerceIn(0f, 1f)
            drawSoulPour(canvas, pour, h, (1f - fallAge) * (1f - fallAge) * 0.65f * glowMul, fallAge * h * 0.26f, accent, secondary)
        }
        for (pour in cachedSoulPours) {
            if (posMs < pour.startMs - 80L) continue
            val rampIn = c01((posMs - (pour.startMs - 80L)) / 260f)
            val afterEnd = if (posMs > pour.endMs) c01((posMs - pour.endMs) / 1300f) else 0f
            val life = rampIn * (1f - afterEnd * afterEnd)
            if (life <= 0.01f) continue
            drawSoulPour(canvas, pour, h, life * glowMul, afterEnd * h * 0.20f, accent, secondary)
        }

        // Draw words with `soul.rs` row-wide white-hot sweep + settle-back + wordLift + dual bloom!
        val liftMul = opts.wordLift.factor
        val entMul = opts.wordEntrance.factor
        val lineAgeSec = ((posMs - line.startMs) / 1000f).coerceAtLeast(0f)
        val apart = min(0.025f, 0.20f / max(1, line.words.size))
        for ((ri, rWords) in rowPlaced.withIndex()) {
            val (rStart, rEnd) = rowSpans[ri]
            val rAgeSec = (posMs - rStart) / 1000f
            for ((posInRow, pw) in rWords.withIndex()) {
                val e = cubicBezierAt(0.16f, 1f, 0.3f, 1f, (lineAgeSec - pw.idx * apart) / 0.40f)
                val riseY = (1f - e) * 0.22f * fs * entMul
                val prog = if (rAgeSec.isFinite() && posMs >= rStart) {
                    c01((rAgeSec / 0.30f) * rWords.size - posInRow)
                } else 0f
                val wProg = line.progressAt(posMs, pw.idx)
                val litActive = max(prog, wProg)
                val isAct = posMs in pw.word.startMs..pw.word.endMs
                val afterWord = if (posMs > pw.word.endMs) c01((posMs - pw.word.endMs) / 900f) else 0f
                val afterRow = if (posMs > rEnd) c01((posMs - rEnd) / 1100f) else 0f
                val hot = mixColor(mixColor(ink, Color.White, 0.55f + 0.45f * (if (isAct) 1f else 0f)), ink.copy(alpha = 0.55f), afterWord * 0.7f)
                val litCol = mixColor(hot, ink.copy(alpha = 0.34f), afterRow * 0.65f)
                val dimCol = (if (pw.em) accent else ink).copy(alpha = opts.upcomingWordAlpha)
                val liftY = if (isAct) -fs * 0.06f * liftMul else 0f

                paint.typeface = if (pw.em) italicFace else playerTypeface
                glowPaint.typeface = paint.typeface
                paint.textSize = pw.fs
                glowPaint.textSize = pw.fs
                val baseY = pw.y + riseY + liftY - (paint.descent() + paint.ascent()) * 0.5f

                // Soft dual-pass volumetric bloom around active/lit words without whiteout glare.
                if (litActive > 0.05f && opts.glowLevel > 0.05f) {
                    val gA = litActive * (1f - afterWord * 0.55f) * opts.glowLevel * e
                    glowPaint.maskFilter = BlurMaskFilter(max(4f, 22f * opts.glowLevel), BlurMaskFilter.Blur.NORMAL)
                    glowPaint.color = accent.toArgbWithAlpha(0.36f * gA)
                    canvas.drawText(pw.word.text, pw.x, baseY, glowPaint)
                    glowPaint.maskFilter = BlurMaskFilter(max(2f, 9f * opts.glowLevel), BlurMaskFilter.Blur.NORMAL)
                    glowPaint.color = Color.White.toArgbWithAlpha(0.26f * gA)
                    canvas.drawText(pw.word.text, pw.x, baseY, glowPaint)
                    glowPaint.maskFilter = null
                }

                when {
                    litActive >= 1f -> {
                        paint.color = (if (pw.em && isAct) mixColor(accent, Color.White, 0.35f) else litCol).toArgbWithAlpha(e * litCol.alpha)
                        canvas.drawText(pw.word.text, pw.x, baseY, paint)
                    }
                    litActive <= 0f -> {
                        paint.color = dimCol.toArgbWithAlpha(e * dimCol.alpha)
                        canvas.drawText(pw.word.text, pw.x, baseY, paint)
                    }
                    else -> {
                        val softPx = max(8f, pw.fs * 0.20f * opts.sweepEdgeSoftness)
                        val leftX = pw.x - pw.w * 0.5f
                        val cutX = leftX + litActive * (pw.w + softPx) - softPx * 0.5f
                        paint.shader = LinearGradient(
                            cutX - softPx * 0.5f, baseY, cutX + softPx * 0.5f, baseY,
                            intArrayOf(litCol.toArgbWithAlpha(e * litCol.alpha), dimCol.toArgbWithAlpha(e * dimCol.alpha)),
                            null, Shader.TileMode.CLAMP,
                        )
                        canvas.drawText(pw.word.text, pw.x, baseY, paint)
                        paint.shader = null
                    }
                }
            }
        }
        paint.typeface = playerTypeface
        NetherEmojiEngine.drawLineReactions(canvas, context, line, posMs, nowMs, kick, w, h, opts)
    }

    private fun buildSoulRowPour(
        rowWords: List<Triple<String, Float, Pair<Float, Boolean>>>,
        rowY: Float,
        fs: Float,
        startMs: Long,
        endMs: Long,
        baseFace: Typeface,
        italicFace: Typeface,
    ): SoulRowPour {
        if (rowWords.isEmpty()) return SoulRowPour(FloatArray(0), 0f, 0f, rowY, startMs, endMs)
        var minX = Float.MAX_VALUE
        var maxX = Float.MIN_VALUE
        for ((txt, x, spec) in rowWords) {
            soulMaskPaint.typeface = if (spec.second) italicFace else baseFace
            soulMaskPaint.textSize = spec.first
            val hw = soulMaskPaint.measureText(txt) * 0.5f
            minX = min(minX, x - hw)
            maxX = max(maxX, x + hw)
        }
        val pad = max(12f, fs * 0.25f)
        minX -= pad
        maxX += pad
        val bins = 64
        val maskH = 24
        val bmp = soulMaskBmp?.takeIf { it.width == bins && it.height == maskH }
            ?: Bitmap.createBitmap(bins, maskH, Bitmap.Config.ARGB_8888).also {
                soulMaskBmp = it
                soulMaskCanvas = Canvas(it)
            }
        val mc = soulMaskCanvas!!
        mc.drawColor(AndroidColor.TRANSPARENT, PorterDuff.Mode.CLEAR)
        val spanW = max(1f, maxX - minX)
        val scaleX = bins / spanW
        val scaleY = maskH / max(1f, fs * 1.2f)
        mc.save()
        mc.scale(scaleX, scaleY)
        for ((txt, x, spec) in rowWords) {
            soulMaskPaint.typeface = if (spec.second) italicFace else baseFace
            soulMaskPaint.textSize = spec.first
            mc.drawText(txt, x - minX, fs * 0.92f, soulMaskPaint)
        }
        mc.restore()

        val px = IntArray(bins * maskH)
        bmp.getPixels(px, 0, bins, 0, 0, bins, maskH)
        // Sum lower half of each letter column (matching `soul.rs`: counters stay dark, lower bowls pour light!).
        val cols = FloatArray(bins)
        var peak = 0.001f
        for (x in 0 until bins) {
            var sum = 0f
            for (y in (maskH / 2) until maskH) {
                val u = (y - maskH / 2).toFloat() / (maskH / 2)
                val k = u * u * (3f - 2f * u)
                val a = ((px[y * bins + x] ushr 24) and 0xFF) / 255f
                sum += a * k
            }
            cols[x] = sum
            if (sum > peak) peak = sum
        }
        for (x in 0 until bins) cols[x] = (cols[x] / peak).coerceIn(0f, 1f)
        return SoulRowPour(cols, minX, maxX, rowY + fs * 0.28f, startMs, endMs)
    }

    private fun drawSoulPour(
        canvas: Canvas,
        pour: SoulRowPour,
        viewH: Float,
        life: Float,
        dropOffset: Float,
        accent: Color,
        secondary: Color,
    ) {
        if (pour.columns.isEmpty() || life <= 0.01f) return
        val n = pour.columns.size
        val stepW = (pour.maxX - pour.minX) / n
        val levels = 12
        val maxDepth = viewH * 0.56f
        val topY = pour.footY + dropOffset
        val colA = mixColor(accent, Color.White, 0.42f)
        for (lv in 0 until levels) {
            val d = lv.toFloat() / (levels - 1)
            val y0 = topY + d * d * maxDepth * 0.85f
            val y1 = y0 + maxDepth * (0.14f + d * 0.22f)
            val spread = 1f + d * 0.48f
            val midX = (pour.minX + pour.maxX) * 0.5f
            val alphaSlice = (1f - d).pow(1.45f) * 0.20f * life
            if (alphaSlice <= 0.008f) continue
            val col = mixColor(colA, secondary, d * 0.72f)
            shapePaint.shader = LinearGradient(
                0f, y0, 0f, y1,
                intArrayOf(col.toArgbWithAlpha(alphaSlice), AndroidColor.TRANSPARENT),
                null, Shader.TileMode.CLAMP,
            )
            // Soft horizontal smoothing kernel widens with depth slice!
            val rad = (lv / 3).coerceIn(0, 3)
            for (i in 0 until n) {
                var sum = 0f
                var cnt = 0f
                for (k in (i - rad)..(i + rad)) {
                    if (k in 0 until n) { sum += pour.columns[k]; cnt += 1f }
                }
                val v = sum / max(1f, cnt)
                if (v < 0.08f) continue
                val bx = midX + ((pour.minX + (i + 0.5f) * stepW) - midX) * spread
                val half = stepW * spread * (0.72f + d * 0.55f)
                shapePaint.alpha = (v * 255f).toInt().coerceIn(0, 255)
                canvas.drawRect(bx - half, y0, bx + half, y1, shapePaint)
            }
        }
        shapePaint.shader = null
        shapePaint.alpha = 255
    }

    private fun layoutBalancedSoulRows(
        line: NfLine,
        maxW: Float,
        maxFs: Float,
        opts: NetherLyricsOptions,
        baseFace: Typeface,
        italicFace: Typeface,
    ): Pair<Float, List<List<Pair<Int, NfWord>>>> {
        var fs = maxFs
        var bestRows: List<List<Pair<Int, NfWord>>> = listOf(line.words.mapIndexed { i, w -> i to w })
        for (attempt in 0 until 8) {
            paint.typeface = baseFace
            paint.textSize = fs
            val space = paint.measureText(" ")
            val ws = FloatArray(line.words.size) { i ->
                val word = line.words[i]
                val em = opts.biggerAccentWord && word.isAccent
                paint.typeface = if (em) italicFace else baseFace
                paint.textSize = if (em) fs * 1.10f else fs
                paint.measureText(word.text)
            }
            val greedy = packRows(line.words, ws, space, maxW)
            bestRows = greedy
            if (greedy.size <= 3 || fs <= 20f) {
                // Binary search narrowest width keeping same row count -> balanced 2+2 instead of 3+1!
                if (greedy.size > 1) {
                    var lo = ws.maxOrNull() ?: 1f
                    var hi = maxW
                    repeat(10) {
                        val m = (lo + hi) * 0.5f
                        if (packRows(line.words, ws, space, m).size <= greedy.size) hi = m else lo = m
                    }
                    bestRows = packRows(line.words, ws, space, hi + 1f)
                }
                break
            }
            fs *= 0.88f
        }
        return fs to bestRows
    }

    private fun packRows(words: List<NfWord>, ws: FloatArray, space: Float, limit: Float): List<List<Pair<Int, NfWord>>> {
        val out = ArrayList<MutableList<Pair<Int, NfWord>>>()
        out.add(mutableListOf())
        var x = 0f
        for (i in words.indices) {
            val w = ws[i]
            if (x > 0f && x + w > limit) {
                out.add(mutableListOf(i to words[i]))
                x = w + space
            } else {
                out.last().add(i to words[i])
                x += w + space
            }
        }
        return out
    }

    // ───────────────────────────── ECHO (`echo.rs`) ─────────────────────────────
    fun renderEcho(
        canvas: Canvas,
        context: Context,
        w: Float,
        h: Float,
        cx: Float,
        cy: Float,
        lines: List<NfLine>,
        activeIdx: Int,
        posMs: Long,
        nowMs: Double,
        kick: Float,
        opts: NetherLyricsOptions,
        accent: Color,
        secondary: Color,
        ink: Color,
        playerTypeface: Typeface,
    ) {
        val line = lines[activeIdx]
        val n = line.words.size
        if (n == 0) return

        // Expanding multi-ring heart on long gap breaks (matching `echo.rs:heart`).
        val nextStart = lines.getOrNull(activeIdx + 1)?.startMs ?: (line.endMs + 1000L)
        if (posMs > line.endMs + 120L && nextStart - line.endMs >= 1400L) {
            val u = c01((posMs - (line.endMs + 120L)) / 1800f)
            if (u in 0.01f..0.99f) {
                drawEchoHeart(canvas, cx, cy, min(w, h), u, accent, ink)
                return
            }
        }

        // Cycle 3 real Echo modes: 0=March, 1=Centre (+split/script!), 2=Build!
        val mode = if (n <= 1) 1 else activeIdx % 3
        val posterFace = NetherFonts.resolve(context, NfFont.ANTON, line.text, opts.usePlayerFont, playerTypeface)
        val scriptFace = NetherFonts.resolve(context, NfFont.SCRIPT, line.text, false, Typeface.create(playerTypeface, Typeface.ITALIC))
        val bubbleFace = NetherFonts.resolve(context, NfFont.DISPLAY, line.text, opts.usePlayerFont, playerTypeface)

        val activeW = line.activeWordIndex(posMs).coerceAtLeast(0)
        val word = line.words[activeW]
        val age = ((posMs - word.startMs) / 1000f).coerceAtLeast(0f)
        val col = if ((activeIdx + activeW) % 2 == 0) ink else accent
        val longestIdx = (0 until n).maxByOrNull { line.words[it].text.length } ?: 0
        val fmt: (String) -> String = { s -> if (opts.capsMode == NfCapsMode.NEVER) s else s.uppercase() }

        if (mode == 2) {
            // BUILD: round display words popping in faint -> full, centered rows!
            paint.typeface = bubbleFace
            val fs0 = min(h * 0.12f, w * 0.11f) * opts.wordSizeScale.coerceIn(0.8f, 1.25f)
            val rows = packSimpleWords(line.words.map { fmt(it.text) }, w * 0.84f, fs0)
            val fs = rows.first
            val lh = fs * 1.22f
            val y0 = cy - (rows.second.size - 1) * lh * 0.5f
            paint.textSize = fs
            val space = paint.measureText(" ")
            val backDim = if (posMs > line.endMs - 200L) 0.55f else 1f
            for ((ri, r) in rows.second.withIndex()) {
                val rw = r.sumOf { paint.measureText(it.second).toDouble() }.toFloat() + space * (r.size - 1)
                var x = cx - rw * 0.5f
                for ((wi, txt) in r) {
                    val tw = paint.measureText(txt)
                    val wx = x + tw * 0.5f
                    if (posMs >= line.words[wi].startMs) {
                        val wa = (posMs - line.words[wi].startMs) / 1000f
                        val al = (0.42f + 0.58f * eOut(wa / 0.22f)) * backDim
                        val c = if ((activeIdx + wi) % 2 == 0) ink else accent
                        paint.color = c.toArgbWithAlpha(al)
                        val baseY = y0 + ri * lh - (paint.descent() + paint.ascent()) * 0.5f
                        canvas.drawText(txt, wx, baseY, paint)
                        drawWornChips(canvas, wx, y0 + ri * lh, tw, fs, wi + activeIdx * 17, al * 0.7f)
                    }
                    x += tw + space
                }
            }
            paint.typeface = playerTypeface
            NetherEmojiEngine.drawLineReactions(canvas, context, line, posMs, nowMs, kick, w, h, opts)
            return
        }

        // CENTRE: Split longest word in two with the next short word written in italic script inside the gap!
        if (mode == 1 && activeW == longestIdx + 1 && word.text.length <= 8 && n > 1) {
            val bigTxt = fmt(line.words[longestIdx].text)
            paint.typeface = posterFace
            val bigFs = fitText(bigTxt, w * 0.86f, h * 0.28f * opts.wordSizeScale.coerceIn(0.8f, 1.25f))
            paint.textSize = bigFs
            val bigW = paint.measureText(bigTxt)
            val open = cubicBezierAt(0.16f, 1f, 0.3f, 1f, age / 0.32f)
            val gap = bigFs * (0.68f * open + min(0.32f, age * 0.12f))
            val baseY = -(paint.descent() + paint.ascent()) * 0.5f

            paint.color = col.toArgbWithAlpha(0.95f)
            // Top half
            canvas.save()
            canvas.clipRect(0f, 0f, w, cy)
            canvas.drawText(bigTxt, cx, cy - gap * 0.5f + baseY, paint)
            canvas.restore()
            // Bottom half
            canvas.save()
            canvas.clipRect(0f, cy, w, h)
            canvas.drawText(bigTxt, cx, cy + gap * 0.5f + baseY, paint)
            canvas.restore()
            drawWornChips(canvas, cx, cy, bigW, bigFs * 1.4f, longestIdx + activeIdx * 13, 0.55f)

            // Italic script word revealed left-to-right right inside the split gap!
            paint.typeface = scriptFace
            val sTxt = word.text
            val sFs = fitText(sTxt, max(bigW * 0.78f, w * 0.45f), gap * 0.85f).coerceIn(24f, bigFs * 0.85f)
            paint.textSize = sFs
            val sW = paint.measureText(sTxt)
            val reveal = cubicBezierAt(0.16f, 1f, 0.3f, 1f, age / 0.42f)
            canvas.save()
            canvas.clipRect(cx - sW * 0.6f, cy - sFs, cx - sW * 0.55f + sW * 1.15f * reveal, cy + sFs)
            paint.color = (if (col == ink) accent else ink).toArgb()
            canvas.drawText(sTxt, cx, cy - (paint.descent() + paint.ascent()) * 0.5f, paint)
            canvas.restore()
            paint.typeface = playerTypeface
            NetherEmojiEngine.drawLineReactions(canvas, context, line, posMs, nowMs, kick, w, h, opts)
            return
        }

        // MARCH (across stage) or CENTRE (giant echo + dashed print slip).
        val txt = fmt(word.text)
        paint.typeface = posterFace
        val isEchoHero = mode == 1 && activeW == longestIdx && word.text.length >= 3
        val fs = fitText(txt, w * (if (mode == 0) 0.78f else 0.86f), h * (if (mode == 0) 0.22f else 0.29f) * opts.wordSizeScale.coerceIn(0.8f, 1.25f))
        paint.textSize = fs
        val tw = paint.measureText(txt)
        val u = cubicBezierAt(0.16f, 1f, 0.3f, 1f, age / 0.55f)
        val x = if (mode == 0) {
            val frac = if (n > 1) activeW.toFloat() / (n - 1) else 0.5f
            val pad = max(tw * 0.5f + 18f, w * 0.08f)
            mixFloat(pad, max(pad, w - pad), if (line.isRtl) 1f - frac else frac)
        } else cx
        val sc = (if (isEchoHero) 0.76f + 0.24f * u else 0.92f + 0.08f * u) * (1f + kick * 0.05f)
        val baseY = -(paint.descent() + paint.ascent()) * 0.5f

        if (isEchoHero) {
            canvas.save()
            canvas.translate(x, cy)
            canvas.scale(sc * (1.32f + 0.28f * u), sc * (1.32f + 0.28f * u))
            paint.color = col.toArgbWithAlpha(0.24f)
            canvas.drawText(txt, 0f, baseY, paint)
            canvas.restore()
            // Dashed print-slip cut line across hero word.
            if (age in 0.12f..0.60f) {
                val slipY = cy + fs * (if (((age / 0.12f).toInt() % 2) == 0) 0.16f else -0.22f)
                shapePaint.color = col.toArgbWithAlpha(0.55f)
                var sx = (cx - tw * 0.65f).coerceAtLeast(16f) + (age * 160f) % 28f
                val maxSx = (cx + tw * 0.65f).coerceAtMost(w - 16f)
                while (sx < maxSx) {
                    canvas.drawRect(sx, slipY, min(sx + 18f, maxSx), slipY + 4f, shapePaint)
                    sx += 28f
                }
            }
        }

        canvas.save()
        canvas.translate(x, cy)
        canvas.scale(sc, sc)
        paint.color = col.toArgb()
        canvas.drawText(txt, 0f, baseY, paint)
        canvas.restore()
        drawWornChips(canvas, x, cy, tw * sc, fs * sc, activeW + activeIdx * 19, 0.75f)
        paint.typeface = playerTypeface
        NetherEmojiEngine.drawLineReactions(canvas, context, line, posMs, nowMs, kick, w, h, opts)
    }

    private fun drawEchoHeart(canvas: Canvas, cx: Float, cy: Float, mm: Float, u: Float, accent: Color, ink: Color) {
        val zoom = mm * 1.4f / (0.4f * 32f) * exp(5.8f * (u - 1f))
        val alpha = c01(u / 0.05f) * (1f - c01((u - 0.72f) / 0.28f))
        val light = mixColor(accent, ink, 0.35f)
        val deep = mixColor(accent, Color.Black, 0.62f)
        for (b in 0 until 6) {
            val k = 1f - b * 0.12f
            path.reset()
            for (j in 0..48) {
                val t = j.toFloat() / 48f * TWO_PI_F
                val st = sin(t)
                val hx = 16f * st * st * st
                val hy = -(13f * cos(t) - 5f * cos(2f * t) - 2f * cos(3f * t) - cos(4f * t)) - 2.5f
                val px = cx + hx * zoom * k
                val py = cy + hy * zoom * k
                if (j == 0) path.moveTo(px, py) else path.lineTo(px, py)
            }
            path.close()
            shapePaint.color = mixColor(light, deep, b / 5f).toArgbWithAlpha(alpha)
            canvas.drawPath(path, shapePaint)
        }
    }

    private fun drawWornChips(canvas: Canvas, cx: Float, cy: Float, w: Float, h: Float, seed: Int, alpha: Float) {
        shapePaint.color = AndroidColor.argb((alpha * 115f).toInt().coerceIn(0, 255), 14, 12, 16)
        val rand = NetherRand(seed * 7919 + 31)
        for (i in 0 until 20) {
            val x = cx + (rand.nextFloat() - 0.5f) * w * 0.90f
            val y = cy + (rand.nextFloat() - 0.5f) * h * 0.68f
            val r = 1.6f + rand.nextFloat().pow(2) * 5.2f
            canvas.drawCircle(x, y, r, shapePaint)
        }
    }

    // ───────────────────────────── GLITCH (`glitch.rs`) ─────────────────────────────
    fun renderGlitch(
        canvas: Canvas,
        context: Context,
        w: Float,
        h: Float,
        cx: Float,
        cy: Float,
        line: NfLine,
        posMs: Long,
        nowMs: Double,
        kick: Float,
        opts: NetherLyricsOptions,
        accent: Color,
        secondary: Color,
        ink: Color,
        playerTypeface: Typeface,
    ) {
        val n = line.words.size
        if (n == 0) return
        val groups = groupGlitchWords(line.words)
        val activeW = line.activeWordIndex(posMs).coerceAtLeast(0)
        val gIdx = groups.indexOfFirst { activeW in it }.coerceAtLeast(0)
        val range = groups[gIdx]
        val heroIdx = range.maxByOrNull { i ->
            line.words[i].text.length + ((line.words[i].endMs - line.words[i].startMs).coerceIn(0L, 1500L) / 500L).toInt()
        } ?: range.first

        val smallBefore = (range.first until heroIdx).toList()
        val smallAfter = ((heroIdx + 1)..range.last).toList()
        val baseFs = min(h * 0.165f, w * 0.22f) * opts.wordSizeScale.coerceIn(0.8f, 1.25f)
        val smallFs = baseFs * 0.42f
        val fmt: (String) -> String = { s -> if (opts.capsMode == NfCapsMode.NEVER) s else s.uppercase() }
        val step = (nowMs / 33.3).toInt()
        val slotRand = NetherRand(step * 4099 + gIdx * 131 + line.sourceIndex)
        val groupStartMs = line.words[range.first].startMs
        val groupEndMs = line.words[range.last].endMs
        val lifeSec = ((posMs - groupStartMs) / 1000f).coerceIn(0f, 1.5f)
        val exiting = posMs > groupEndMs - 140L
        val exT = if (exiting) c01((posMs - (groupEndMs - 140L)) / 140f) else 0f
        val microGlitch = slotRand.nextFloat() < 0.20f

        val driftX = (slotRand.nextFloat() - 0.5f) * (if (exiting) 24f else 0f) + sin(lifeSec * 1.4f) * 8f
        val driftY = sin(lifeSec * 1.1f) * 6f + exT * 42f
        val gCx = cx + driftX
        val gCy = cy + driftY
        val litCol = mixColor(accent, Color.White, 0.32f)

        val rowsSpec = listOf(
            Triple(smallBefore, smallFs, -baseFs * 0.72f),
            Triple(listOf(heroIdx), baseFs, 0f),
            Triple(smallAfter, smallFs, baseFs * 0.72f),
        )
        for ((idxs, rFs, yOff) in rowsSpec) {
            if (idxs.isEmpty()) continue
            val visible = idxs.filter { posMs >= line.words[it].startMs }
            if (visible.isEmpty()) continue
            val rowText = visible.joinToString(" ") { fmt(line.words[it].text) }
            val fitFs = fitText(rowText, w * 0.88f, rFs)
            paint.typeface = playerTypeface
            glowPaint.typeface = playerTypeface
            paint.textSize = fitFs
            glowPaint.textSize = fitFs
            val isHero = idxs.size == 1 && idxs[0] == heroIdx
            val wordAgeSec = if (isHero) ((posMs - line.words[heroIdx].startMs) / 1000f).coerceAtLeast(0f) else ((posMs - line.words[visible.last()].startMs) / 1000f).coerceAtLeast(0f)
            val baseY = gCy + yOff - (paint.descent() + paint.ascent()) * 0.5f
            val alpha = if (exiting) (1f - exT * 0.72f) else 1f
            val frameN = (wordAgeSec * 30f).toInt()
            val sc = if (isHero) mixFloat(0.88f, 1.0f, cubicBezierAt(0.2f, 0.9f, 0.3f, 1f, wordAgeSec / 0.20f)) * (1f + kick * 0.05f) else 1f

            // Dual bloom (tight neon + wide atmospheric halo) matching `glitch.rs`.
            if (opts.glowLevel > 0.05f) {
                glowPaint.maskFilter = BlurMaskFilter(max(4f, fitFs * 0.22f * opts.glowLevel), BlurMaskFilter.Blur.NORMAL)
                glowPaint.color = accent.toArgbWithAlpha(0.48f * opts.glowLevel * alpha)
                canvas.drawText(rowText, gCx, baseY, glowPaint)
                glowPaint.maskFilter = BlurMaskFilter(max(2f, fitFs * 0.07f * opts.glowLevel), BlurMaskFilter.Blur.NORMAL)
                glowPaint.color = secondary.toArgbWithAlpha(0.40f * opts.glowLevel * alpha)
                canvas.drawText(rowText, gCx, baseY, glowPaint)
                glowPaint.maskFilter = null
            }

            canvas.save()
            canvas.translate(gCx, gCy + yOff)
            canvas.scale(sc, sc)
            canvas.translate(-gCx, -(gCy + yOff))

            if (isHero && frameN < 2) {
                // Hero entrance: 7-copy sideways motion smear!
                val tw = paint.measureText(rowText)
                for (j in 0 until 7) {
                    val dx = ((j / 6f) - 0.5f) * (if (frameN == 0) 0.9f else 0.45f) * tw
                    paint.color = litCol.toArgbWithAlpha(0.30f * alpha)
                    canvas.drawText(rowText, gCx + dx, baseY, paint)
                }
            } else if (!isHero && frameN == 0) {
                // Small row frame 0: vertical thin-strip slice-in!
                val tw = paint.measureText(rowText)
                var sx = gCx - tw * 0.5f
                val endX = gCx + tw * 0.5f
                while (sx < endX) {
                    canvas.save()
                    canvas.clipRect(sx, gCy + yOff - fitFs * 0.7f, sx + fitFs * 0.09f, gCy + yOff + fitFs * 0.7f)
                    paint.color = litCol.toArgbWithAlpha(0.92f * alpha)
                    canvas.drawText(rowText, gCx, baseY, paint)
                    canvas.restore()
                    sx += fitFs * 0.16f
                }
            } else {
                // Slight chromatic RGB ghost + sliced horizontal glitch bands on cuts/micro-glitches.
                val cutEnergy = if (frameN < 3 || exiting) 1f else if (microGlitch) 0.65f else 0.14f + kick * 0.25f
                paint.color = AndroidColor.argb((140 * cutEnergy).toInt().coerceIn(0, 255), 255, 48, 88)
                canvas.drawText(rowText, gCx - 6f * cutEnergy, baseY, paint)
                paint.color = AndroidColor.argb((140 * cutEnergy).toInt().coerceIn(0, 255), 48, 224, 255)
                canvas.drawText(rowText, gCx + 6f * cutEnergy, baseY, paint)

                val slices = 5
                val sliceH = (fitFs * 1.24f) / slices
                for (s in 0 until slices) {
                    val shift = if (cutEnergy > 0.35f) (hash2(s, step) - 0.5f) * 32f * cutEnergy else 0f
                    val top = gCy + yOff - fitFs * 0.62f + s * sliceH
                    canvas.save()
                    canvas.clipRect(0f, top, w, top + sliceH)
                    paint.color = (if (isHero) litCol else ink).toArgbWithAlpha(alpha)
                    canvas.drawText(rowText, gCx + shift, baseY, paint)
                    canvas.restore()
                }
            }
            canvas.restore()
        }

        // Hatched noise blocks, rows of short dashes & thin bars around cuts (matching `glitch.rs:noise`).
        val cutNow = exiting || (posMs - groupStartMs) < 150L || (posMs - line.words[heroIdx].startMs) in 0L..140L
        if (cutNow || microGlitch) {
            val count = if (cutNow) 3 else 1
            for (k in 0 until count) {
                val bx = w * (0.12f + slotRand.nextFloat() * 0.62f)
                val by = h * (0.18f + slotRand.nextFloat() * 0.58f)
                val bw = baseFs * (0.4f + slotRand.nextFloat() * 1.1f)
                val bh = baseFs * (0.16f + slotRand.nextFloat() * 0.55f)
                shapePaint.color = accent.toArgbWithAlpha(0.08f)
                canvas.drawRect(bx, by, bx + bw, by + bh, shapePaint)
                shapePaint.color = litCol.toArgbWithAlpha(0.24f)
                var hy = by
                while (hy < by + bh) {
                    canvas.drawRect(bx, hy, bx + bw, hy + 2f, shapePaint)
                    hy += 6f
                }
                // Dashed row
                val dy = h * (0.20f + slotRand.nextFloat() * 0.60f)
                var dx = w * (0.08f + slotRand.nextFloat() * 0.5f)
                shapePaint.color = litCol.toArgbWithAlpha(0.50f)
                repeat(5) {
                    canvas.drawRect(dx, dy, dx + 10f, dy + 3f, shapePaint)
                    dx += 16f
                }
            }
        }
        NetherEmojiEngine.drawLineReactions(canvas, context, line, posMs, nowMs, kick, w, h, opts)
    }

    private fun groupGlitchWords(words: List<NfWord>): List<IntRange> {
        val out = ArrayList<IntRange>()
        var s = 0
        while (s < words.size) {
            var e = min(s + 5, words.size)
            for (i in s until e - 1) {
                val last = words[i].rawText.lastOrNull() ?: continue
                if (last in charArrayOf(',', '.', '!', '?', ';', ':') && i - s >= 1) {
                    e = i + 1
                    break
                }
            }
            out.add(s until e)
            s = e
        }
        return out
    }

    // ───────────────────────────── SMEAR (`smear.rs`) ─────────────────────────────
    fun renderSmear(
        canvas: Canvas,
        context: Context,
        w: Float,
        h: Float,
        cx: Float,
        cy: Float,
        line: NfLine,
        posMs: Long,
        nowMs: Double,
        kick: Float,
        opts: NetherLyricsOptions,
        accent: Color,
        secondary: Color,
        ink: Color,
        playerTypeface: Typeface,
    ) {
        val n = line.words.size
        if (n == 0) return
        // Group up to 3 words (or split if > 20 chars or > 0.6s gap).
        val groups = ArrayList<IntRange>()
        var a = 0
        for (i in 1..n) {
            val gap = i < n && (line.words[i].startMs - line.words[i - 1].endMs) > 600L
            val tooLong = (i - a) >= 3 || (a until i).sumOf { line.words[it].text.length } > 20
            if (i == n || gap || tooLong) {
                groups.add(a until i)
                a = i
            }
        }
        val activeW = line.activeWordIndex(posMs).coerceAtLeast(0)
        val range = groups.firstOrNull { activeW in it } ?: groups.first()
        val heroIdx = range.maxByOrNull { line.words[it].text.length } ?: range.first
        val rowSpec = listOf(
            (range.first until heroIdx).toList() to 0.58f,
            listOf(heroIdx) to 1.0f,
            ((heroIdx + 1)..range.last).toList() to 0.58f,
        ).filter { it.first.isNotEmpty() }

        val heroFs = min(w * 0.21f, h * 0.19f) * opts.wordSizeScale.coerceIn(0.8f, 1.25f)
        val groupEnd = line.words[range.last].endMs
        val ko = if (posMs > groupEnd - 130L) c01((posMs - (groupEnd - 130L)) / 130f) else 0f
        val sideOut = if ((range.first + line.sourceIndex) % 2 == 0) 1f else -1f
        val lh = heroFs * 0.86f
        val y0 = cy - (rowSpec.size - 1) * lh * 0.5f

        for ((ri, pair) in rowSpec.withIndex()) {
            val (idxs, kRel) = pair
            val visible = idxs.filter { posMs >= line.words[it].startMs }
            if (visible.isEmpty()) continue
            val ry = y0 + ri * lh
            val rFs = fitText(visible.joinToString(" ") { line.words[it].text }, w * 0.86f, heroFs * kRel)
            paint.typeface = playerTypeface
            glowPaint.typeface = playerTypeface
            paint.textSize = rFs
            glowPaint.textSize = rFs
            val space = paint.measureText(" ")
            val totalW = visible.sumOf { paint.measureText(line.words[it].text).toDouble() }.toFloat() + space * (visible.size - 1)
            var x = cx - totalW * 0.5f
            for (wi in visible) {
                val word = line.words[wi]
                val tw = paint.measureText(word.text)
                val wx = x + tw * 0.5f
                val since = ((posMs - word.startMs) / 1000f).coerceAtLeast(0f)
                val u = c01(since / 0.13f)
                val wRand = NetherRand(wi * 997 + line.sourceIndex * 31)
                val pick = wRand.nextFloat()
                val dirX = if (ko > 0f) sideOut else when {
                    pick < 0.34f -> 1f
                    pick < 0.64f -> -1f
                    else -> 0f
                }
                val dirY = if (ko > 0f) 0f else when {
                    pick < 0.64f -> 0f
                    pick < 0.82f -> -1f
                    else -> 1f
                }
                val smearLen = if (ko > 0f) (tw * 0.9f + rFs * 0.3f) * ko else (tw * 0.7f + rFs * 0.3f) * (1f - u) * (1f - u)
                val fromOff = if (ko > 0f) tw * 0.25f * ko * ko else smearLen * 0.25f
                val alpha = if (ko > 0f) (1f - ko).pow(1.3f) else (0.62f + 0.38f * u)
                val col = if (wi == activeW) mixColor(ink, accent, 0.14f) else mixColor(ink, secondary, 0.28f)
                val baseY = ry - (paint.descent() + paint.ascent()) * 0.5f

                // Bloom behind the smeared word.
                if (opts.glowLevel > 0.05f) {
                    glowPaint.maskFilter = BlurMaskFilter(max(4f, rFs * 0.18f * opts.glowLevel), BlurMaskFilter.Blur.NORMAL)
                    glowPaint.color = accent.toArgbWithAlpha(0.36f * alpha * opts.glowLevel)
                    canvas.drawText(word.text, wx + dirX * fromOff, baseY + dirY * fromOff, glowPaint)
                    glowPaint.maskFilter = null
                }

                // 16-step directional motion-smear streak!
                if (smearLen > 2f) {
                    val steps = 16
                    val sa = (2.4f / steps).coerceAtMost(1f) * alpha
                    for (j in 0 until steps) {
                        val o = fromOff + smearLen * (j.toFloat() / steps)
                        paint.color = col.toArgbWithAlpha(sa)
                        canvas.drawText(word.text, wx + dirX * o, baseY + dirY * o, paint)
                    }
                } else {
                    paint.color = col.toArgbWithAlpha(alpha)
                    canvas.drawText(word.text, wx, baseY, paint)
                    // Idle patch-smear shimmer (1 letter smeared for a moment, matching `smear.rs`).
                    val slot = (since / 0.085f).toInt()
                    val pr = NetherRand(wi * 1237 + slot * 7 + line.sourceIndex)
                    if (pr.nextFloat() < (if (since < 0.4f) 0.72f else 0.35f)) {
                        val pw = min(tw * 0.45f, rFs * 0.75f)
                        val px = wx - tw * 0.5f + pr.nextFloat() * max(1f, tw - pw)
                        val blurW = rFs * (0.08f + pr.nextFloat() * 0.14f)
                        canvas.save()
                        canvas.clipRect(px, ry - rFs * 0.65f, px + pw, ry + rFs * 0.65f)
                        for (j in 0 until 6) {
                            paint.color = col.toArgbWithAlpha(0.28f * alpha)
                            canvas.drawText(word.text, wx + (j / 5f - 0.5f) * blurW * (1f + kick * 0.4f), baseY, paint)
                        }
                        canvas.restore()
                    }
                }
                x += tw + space
            }
        }
        NetherEmojiEngine.drawLineReactions(canvas, context, line, posMs, nowMs, kick, w, h, opts)
    }

    // ───────────────────────────── STRETCH (`stretch.rs`) ─────────────────────────────
    fun renderStretch(
        canvas: Canvas,
        context: Context,
        w: Float,
        h: Float,
        cx: Float,
        cy: Float,
        line: NfLine,
        posMs: Long,
        nowMs: Double,
        kick: Float,
        opts: NetherLyricsOptions,
        accent: Color,
        secondary: Color,
        ink: Color,
        playerTypeface: Typeface,
    ) {
        val n = line.words.size
        if (n == 0) return
        val wideFace = NetherFonts.resolve(context, NfFont.WIDE, line.text, opts.usePlayerFont, playerTypeface)
        paint.typeface = wideFace
        val up = line.words.map { if (opts.capsMode == NfCapsMode.NEVER) it.text else it.text.uppercase() }
        val base100 = 100f
        paint.textSize = base100
        val w100 = FloatArray(n) { i -> max(12f, paint.measureText(up[i]) * 0.80f) }
        val sideAllowed = n >= 3 && up[0].count { it.isLetterOrDigit() } <= 3
        val from = if (sideAllowed) 1 else 0
        val remCount = n - from
        val targetRowCount = when {
            remCount <= 2 -> 1
            remCount <= 5 -> 2
            else -> 3
        }
        val blockRows = ArrayList<MutableList<Int>>()
        repeat(targetRowCount) { blockRows.add(mutableListOf()) }
        val totalLen = (from until n).sumOf { w100[it].toDouble() }.toFloat().coerceAtLeast(1f)
        var acc = 0f
        for (i in from until n) {
            val rIdx = (((acc + w100[i] * 0.5f) / totalLen) * targetRowCount).toInt().coerceIn(0, targetRowCount - 1)
            blockRows[rIdx].add(i)
            acc += w100[i]
        }
        val rows = blockRows.filter { it.isNotEmpty() }
        val maxBoxW = w * 0.84f * opts.wordSizeScale.coerceIn(0.8f, 1.25f)
        val maxBoxH = h * 0.42f * opts.wordSizeScale.coerceIn(0.8f, 1.25f)
        val rowGapFrac = 0.14f
        val sideW = if (sideAllowed) maxBoxW * 0.19f else 0f
        val rowBoxW = if (sideAllowed) maxBoxW - sideW - 14f else maxBoxW

        val ks = rows.map { r ->
            val rw = r.sumOf { w100[it].toDouble() }.toFloat() + 18f * (r.size - 1)
            rowBoxW / max(1f, rw)
        }.toFloatArray()
        var blockH = ks.sumOf { (it * 74f).toDouble() }.toFloat() + rowGapFrac * 74f * max(0, rows.size - 1) * (ks.minOrNull() ?: 1f)
        val scaleDown = if (blockH > maxBoxH) maxBoxH / blockH else 1f
        for (i in ks.indices) ks[i] *= scaleDown
        blockH *= scaleDown
        val finalRowW = rowBoxW * scaleDown
        val fullW = if (sideAllowed) sideW + 14f + finalRowW else finalRowW

        // 3D perspective yaw/tilt/twist matching `stretch.rs`!
        val tSec = nowMs / 1000.0
        val activeW = line.activeWordIndex(posMs).coerceAtLeast(0)
        val pullPulse = sin(line.progressAt(posMs, activeW) * PI_F) * 0.85f + kick * 0.25f
        val yaw = 11f + sin(tSec * 0.95).toFloat() * 5f + pullPulse * 6f
        val pitch = sin(tSec * 1.45).toFloat() * 4f
        val roll = -2.5f * pullPulse
        val exitP = if (posMs > line.endMs - 220L) c01((posMs - (line.endMs - 220L)) / 220f) else 0f

        canvas.save()
        camera.save()
        camera.setLocation(0f, 0f, -14f)
        camera.rotateY(if (line.isRtl) yaw else -yaw)
        camera.rotateX(pitch)
        camera.rotateZ(roll)
        camera.getMatrix(matrix3d)
        camera.restore()
        matrix3d.preTranslate(-cx, -cy)
        matrix3d.postTranslate(cx, cy)
        canvas.concat(matrix3d)
        if (exitP > 0.01f) {
            canvas.translate(cx, cy + blockH * 0.5f)
            canvas.scale(1f, (1f - exitP * 0.92f).coerceAtLeast(0.05f))
            canvas.translate(-cx, -(cy + blockH * 0.5f))
        }

        val litC = if (luma(secondary) > luma(accent)) secondary else accent
        val dimC = litC.copy(alpha = opts.upcomingWordAlpha.coerceIn(0.24f, 0.7f))
        val bx = cx - fullW * 0.5f
        val by = cy - blockH * 0.5f

        // Optional tall narrow first word standing sideways (matching `stretch.rs` `side`).
        if (sideAllowed) {
            val s0 = rubberStretch((posMs - line.words[0].startMs) / 1000f, (line.words[0].endMs - line.words[0].startMs) / 1000f)
            paint.textSize = base100
            val sideRawW = max(1f, paint.measureText(up[0]))
            paint.textSize = blockH * 1.15f
            paint.textScaleX = (sideW / sideRawW) * (100f / (blockH * 1.15f)).coerceAtMost(0.65f)
            paint.color = (if (posMs >= line.words[0].startMs) litC else dimC).toArgb()
            canvas.save()
            canvas.translate(bx + sideW * 0.5f, by + blockH * 0.5f)
            canvas.scale(1f, 1f + s0 * 0.35f)
            canvas.drawText(up[0], 0f, -(paint.descent() + paint.ascent()) * 0.5f, paint)
            canvas.restore()
            paint.textScaleX = 1f
        }

        var ry = by
        val rx0 = if (sideAllowed) bx + sideW + 14f else bx
        for ((ri, r) in rows.withIndex()) {
            val fs = ks[ri] * 100f
            val rowH = ks[ri] * 74f
            paint.textSize = fs
            paint.textScaleX = 0.80f
            val gap = 18f * ks[ri]
            var x = rx0
            for (wi in r) {
                val word = line.words[wi]
                val tw = w100[wi] * ks[ri]
                val age = ((posMs - word.startMs) / 1000f).coerceAtLeast(-1f)
                val dur = max(0.35f, (word.endMs - word.startMs) / 1000f)
                val stretch = rubberStretch(age, dur)
                val neighborPull = if (abs(wi - activeW) == 1) rubberStretch((posMs - line.words[activeW].startMs) / 1000f, 0.45f) * 0.42f else 0f
                val sy = 1f + (stretch + neighborPull).coerceIn(-0.14f, 0.92f) + kick * 0.05f
                val lit = posMs >= word.startMs
                paint.color = (if (lit) mixColor(litC, ink, 0.38f) else dimC).toArgb()
                canvas.save()
                val anchorY = if (rows.size == 1) ry + rowH * 0.5f else if (ri < rows.size / 2) ry + rowH else ry
                canvas.translate(x + tw * 0.5f, anchorY)
                canvas.scale(1f, sy)
                val yOff = ry + rowH * 0.5f - anchorY
                canvas.drawText(up[wi], 0f, yOff - (paint.descent() + paint.ascent()) * 0.5f, paint)
                canvas.restore()
                x += tw + gap
            }
            ry += rowH + rowGapFrac * 74f * (ks.minOrNull() ?: 1f)
        }
        paint.textScaleX = 1f
        canvas.restore()
        NetherEmojiEngine.drawLineReactions(canvas, context, line, posMs, nowMs, kick, w, h, opts)
    }

    /** Damped rubber spring matching `stretch.rs:spr` (`z = 0.3`, `w = 12`). */
    private fun rubberStretch(ageSec: Float, durSec: Float): Float {
        if (ageSec <= 0f) return 0f
        fun spr(t: Float): Float {
            if (t <= 0f) return 0f
            val z = 0.3f
            val w = 12f
            val wd = w * sqrt(1f - z * z)
            return 1f - exp(-z * w * t) * (cos(wd * t) + (z * w / wd) * sin(wd * t))
        }
        val raw = spr(ageSec) - spr(ageSec - max(0.28f, durSec))
        return if (raw < 0f) raw * 0.2f else raw * 0.72f
    }

    private fun packSimpleWords(words: List<String>, maxW: Float, maxFs: Float): Pair<Float, List<List<Pair<Int, String>>>> {
        var fs = maxFs
        var rows: List<List<Pair<Int, String>>> = emptyList()
        repeat(8) {
            paint.textSize = fs
            val space = paint.measureText(" ")
            val list = ArrayList<MutableList<Pair<Int, String>>>()
            list.add(mutableListOf())
            var x = 0f
            words.forEachIndexed { idx, s ->
                val tw = paint.measureText(s)
                if (x > 0f && x + tw > maxW) {
                    list.add(mutableListOf(idx to s))
                    x = tw + space
                } else {
                    list.last().add(idx to s)
                    x += tw + space
                }
            }
            rows = list
            if (rows.size <= 3 || fs <= 18f) return@repeat
            fs *= 0.88f
        }
        return fs to rows
    }

    private fun fitText(text: String, maxWidth: Float, maxSize: Float): Float {
        paint.textSize = maxSize
        val measured = max(1f, paint.measureText(text))
        return if (measured > maxWidth) maxSize * (maxWidth / measured) else maxSize
    }
}
