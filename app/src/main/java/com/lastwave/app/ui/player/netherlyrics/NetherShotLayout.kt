/*
 * Based on NetherFlow by Volodya.rua - https://github.com/volodya-rua/NetherFlow
 * GNU GPL v3 only, with additional terms (credit, name and logo): see NOTICE.
 */
package com.lastwave.app.ui.player.netherlyrics

import android.graphics.Paint
import android.icu.text.BreakIterator
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/** Layout mode matching NetherFlow `extreme.rs` (`Rows`). */
internal enum class NfRows {
    STACK,
    LINE,
    PAIRS,
    JUSTIFY,
    TYPE,
    ONE,
}

/** Look energy pool matching NetherFlow `extreme.rs` (`Pool`). */
internal enum class NfPool {
    LOUD,
    CALM,
    BOTH,
}

/** Ground style matching NetherFlow `extreme.rs` constants. */
internal enum class NfGround(val isLight: Boolean) {
    NIGHT(false),
    BLOOD(false),
    PAPER(true),
    WHITE(true),
    Y2K(false),
    INK(false),
    MESH(false),
    LIME(true),
    CLEAR(false),
}

/** Safe area bounding box. */
internal data class NfBox(val x0: Float, val y0: Float, val x1: Float, val y1: Float) {
    val width: Float get() = max(1f, x1 - x0)
    val height: Float get() = max(1f, y1 - y0)
    val cx: Float get() = (x0 + x1) * 0.5f
    val cy: Float get() = (y0 + y1) * 0.5f
}

/** A single positioned grapheme cluster inside a laid-out word. */
internal data class NfGlyph(
    val ch: String,
    val dx: Float,
    val advance: Float,
    val j: Float,
    val k: Float,
)

/** A positioned word within a kinetic shot. */
internal data class NfLayoutWord(
    val text: String,
    val wordIndex: Int,
    val emojiCode: String?,
    val startMs: Long,
    val endMs: Long,
    val font: NfFont,
    val fontSize: Float,
    val x: Float,
    val y: Float,
    val width: Float,
    val rowIndex: Int,
    val isSmall: Boolean,
    val rotRad: Float,
    val asc: Float,
    val desc: Float,
    val glyphs: List<NfGlyph>,
)

/** A complete laid-out Extreme shot guaranteed to fit inside [box]. */
internal data class NfShotLayout(
    val words: List<NfLayoutWord>,
    val rows: List<List<Int>>,
    val box: NfBox,
    val cx: Float,
    val cy: Float,
)

internal object NetherShotLayout {
    private val SMALL_WORDS = setOf(
        "a", "an", "the", "in", "on", "at", "of", "to", "for", "and",
        "or", "but", "by", "as", "is", "it", "so", "if", "my", "with",
        "from", "into",
    )

    fun isSmallWord(w: String): Boolean = w.lowercase(Locale.ROOT) in SMALL_WORDS

    /** Strips surrounding non-alphanumeric punctuation except `!` and `?` (matching `lay.rs`). */
    fun cleanWord(w: String): String {
        val start = w.indexOfFirst { it.isLetterOrDigit() }
        if (start < 0) return w
        var end = w.length - 1
        while (end > start) {
            val c = w[end]
            val type = Character.getType(c)
            if (c.isLetterOrDigit() || c == '!' || c == '?' ||
                type == Character.NON_SPACING_MARK.toInt() ||
                type == Character.COMBINING_SPACING_MARK.toInt() ||
                type == Character.ENCLOSING_MARK.toInt()
            ) break
            end--
        }
        return w.substring(start, end + 1).ifEmpty { w }
    }

    /**
     * Groups a line's words into kinetic shots of at most [maxWords] words (~5 chars/word budget),
     * breaking at major punctuation (`, . ; : ! ?`), matching NetherFlow `lay::chunks`.
     */
    fun chunks(words: List<String>, maxWords: Int = 3): List<IntRange> {
        if (words.isEmpty()) return emptyList()
        val limit = maxWords.coerceIn(1, 6)
        val out = ArrayList<IntRange>()
        var start = 0
        var len = 0
        for (i in words.indices) {
            val w = words[i]
            len += w.length + if (i > start) 1 else 0
            val nextLen = words.getOrNull(i + 1)?.length ?: 0
            val endsPunct = w.isNotEmpty() && w.last() in charArrayOf(',', '.', ';', ':', '!', '?')
            if (i == words.lastIndex || i - start + 1 >= limit || len + 1 + nextLen > limit * 5 || endsPunct) {
                out.add(start..i)
                start = i + 1
                len = 0
            }
        }
        return out
    }

    /** Scales a shot up/down to respect `sizeScale` while keeping every row within 96% of [ww] x [hh]. */
    fun grow(sizeScale: Float, rowWidths: List<Float>, totalHeight: Float, ww: Float, hh: Float): Float {
        if (sizeScale <= 1f) return sizeScale
        var k = min(sizeScale, (hh * 0.96f) / max(1e-3f, totalHeight))
        for (rw in rowWidths) {
            k = min(k, (ww * 0.96f) / max(1e-3f, rw))
        }
        return max(1f, k)
    }

    /** Splits [text] into user-perceived grapheme clusters so Indic/CJK/emoji stay intact. */
    fun splitGraphemes(text: String): List<String> {
        if (text.isEmpty()) return emptyList()
        val bi = BreakIterator.getCharacterInstance(Locale.ROOT)
        bi.setText(text)
        val out = ArrayList<String>(text.length)
        var s = bi.first()
        var e = bi.next()
        while (e != BreakIterator.DONE) {
            out.add(text.substring(s, e))
            s = e
            e = bi.next()
        }
        return out
    }

    /** Computes exact word & glyph placement for a shot inside [area]. */
    fun layout(
        words: List<NfWord>,
        seed: Int,
        look: ExtremeLookSpec,
        area: NfBox,
        opts: NetherLyricsOptions,
        measureText: (NfFont, String, Float) -> Float,
    ): NfShotLayout {
        val m = min(area.width, area.height) * opts.marginFraction.coerceIn(0f, 0.15f)
        val bx = NfBox(area.x0 + m, area.y0 + m, area.x1 - m, area.y1 - m)
        val ww = bx.width
        val hh = bx.height
        val n = words.size
        if (n == 0) return NfShotLayout(emptyList(), emptyList(), bx, bx.cx, bx.cy)

        val font = if (opts.usePlayerFont) NfFont.PAIR else look.font
        val kickerFont = if (opts.usePlayerFont) NfFont.PAIR else (look.kicker ?: font)
        val lh = if (look.lineHeight > 0f) look.lineHeight else 0.96f
        val smallFlags = BooleanArray(n) { i -> n > 1 && isSmallWord(cleanWord(words[i].text)) }

        val rows = ArrayList<List<Int>>()
        when (look.rows) {
            NfRows.LINE -> rows.add((0 until n).toList())
            NfRows.ONE -> for (i in 0 until n) rows.add(listOf(i))
            NfRows.PAIRS -> {
                var i = 0
                while (i < n) {
                    rows.add((i until min(i + 2, n)).toList())
                    i += 2
                }
            }
            NfRows.TYPE -> {
                var cur = ArrayList<Int>()
                var chars = 0
                for (i in 0 until n) {
                    val l = words[i].text.length
                    if (cur.isEmpty() || chars + l <= 14) {
                        cur.add(i)
                        chars += l + 1
                    } else {
                        rows.add(cur)
                        cur = arrayListOf(i)
                        chars = l + 1
                    }
                }
                if (cur.isNotEmpty()) rows.add(cur)
            }
            NfRows.STACK, NfRows.JUSTIFY -> {
                var cur = ArrayList<Int>()
                for (i in 0 until n) {
                    if (cur.isNotEmpty() && smallFlags[cur.last()] && smallFlags[i]) {
                        cur.add(i)
                    } else {
                        if (cur.isNotEmpty()) rows.add(cur)
                        cur = arrayListOf(i)
                    }
                }
                if (cur.isNotEmpty()) rows.add(cur)
            }
        }

        val one = look.rows == NfRows.ONE
        val isKicker = BooleanArray(rows.size) { ri ->
            !one && rows.size > 1 && rows[ri].all { smallFlags[it] }
        }
        val texts = Array(n) { "" }
        val fonts = Array(n) { font }
        for (ri in rows.indices) {
            for (k in rows[ri]) {
                val f = if (isKicker[ri]) kickerFont else font
                fonts[k] = f
                val cleaned = cleanWord(words[k].text)
                val shouldCaps = when (opts.capsMode) {
                    NfCapsMode.ALWAYS -> !f.isScript
                    NfCapsMode.NEVER -> false
                    NfCapsMode.LOOK -> look.caps && !isKicker[ri] && !f.isScript
                }
                texts[k] = if (shouldCaps) cleaned.uppercase(Locale.ROOT) else cleaned
            }
        }

        val wd = FloatArray(n) { k -> max(1f, measureText(fonts[k], texts[k], 100f)) }
        val sp = FloatArray(n) { k -> max(12f, measureText(fonts[k], " ", 100f)) * if (look.gap > 0f) look.gap else 1f }
        // Slightly tighter max width & height cap so stacked shots breathe cleanly instead of touching edges.
        val wide = (if (look.wide > 0f) look.wide else 0.86f).coerceAtMost(0.88f)
        val cap = (if (look.cap > 0f) look.cap else 0.34f).coerceAtMost(0.36f)
        val rowW100: (List<Int>) -> Float = { row ->
            var sum = 0f
            row.forEachIndexed { j, k -> sum += wd[k] + if (j > 0) sp[k] else 0f }
            max(1f, sum)
        }
        val fs = FloatArray(rows.size) { ri ->
            val w100 = rowW100(rows[ri])
            if (look.rows == NfRows.JUSTIFY) {
                min((ww * 0.92f) / w100 * 100f, hh * cap * 1.45f) * if (isKicker[ri]) 0.55f else 1f
            } else {
                min((ww * wide) / w100 * 100f, hh * cap) * if (isKicker[ri]) 0.45f else 1f
            }
        }

        val rand = NetherRand(seed xor 0x5bd1e995)
        val xs = FloatArray(n)
        val ys = FloatArray(n)
        val wWidths = FloatArray(n)
        val wFs = FloatArray(n)
        val wRow = IntArray(n)
        val wSmall = BooleanArray(n)

        if (one) {
            var g = opts.wordSizeScale
            for (ri in rows.indices) {
                val f = fs[ri]
                g = min(g, grow(opts.wordSizeScale, listOf(rowW100(rows[ri]) * f / 100f), f * lh, ww, hh))
            }
            for (ri in rows.indices) {
                val k = rows[ri][0]
                val f = fs[ri] * g
                wFs[k] = f; xs[k] = bx.cx; ys[k] = bx.cy; wWidths[k] = wd[k] * f / 100f; wRow[k] = ri
            }
        } else {
            val total = fs.sum() * lh
            val room = if (look.room > 0f) look.room else 0.88f
            val fit = min(1f, (hh * room) / max(1e-3f, total))
            for (ri in fs.indices) fs[ri] *= fit
            val scaledTotal = total * fit
            val rowWidths = rows.indices.map { ri -> rowW100(rows[ri]) * fs[ri] / 100f }
            val g = grow(opts.wordSizeScale, rowWidths, scaledTotal, ww, hh)
            for (ri in fs.indices) fs[ri] *= g
            val th = scaledTotal * g
            var y = (bx.y0 + if (look.lowAnchor) hh * 0.66f - th else (hh - th) * 0.5f - look.raise * hh)
                .coerceAtLeast(bx.y0)
            for (ri in rows.indices) {
                val row = rows[ri]
                val f = fs[ri]
                val rw = rowW100(row) * f / 100f
                var x = bx.x0 + if (look.left) ww * 0.04f else (ww - rw) * 0.5f
                for (k in row) {
                    val w = wd[k] * f / 100f
                    wFs[k] = f
                    xs[k] = x + w * 0.5f
                    ys[k] = y + f * lh * 0.5f
                    wWidths[k] = w
                    wRow[k] = ri
                    wSmall[k] = isKicker[ri]
                    x += w + sp[k] * f / 100f
                }
                y += f * lh
            }
        }

        val outWords = ArrayList<NfLayoutWord>(n)
        for (k in 0 until n) {
            val rot = if (look.tilt != 0f) (rand.nextFloat() - 0.5f) * look.tilt else 0f
            val f = wFs[k]
            val t = texts[k]
            val graphemes = splitGraphemes(t)
            val totalW = max(1f, measureText(fonts[k], t, f))
            var acc = ""
            val glyphs = ArrayList<NfGlyph>(graphemes.size)
            for (ch in graphemes) {
                val left = if (acc.isEmpty()) 0f else measureText(fonts[k], acc, f)
                acc += ch
                val right = measureText(fonts[k], acc, f)
                val adv = right - left
                glyphs.add(NfGlyph(ch, left + adv * 0.5f - totalW * 0.5f, adv, rand.nextFloat(), rand.nextFloat()))
            }
            outWords.add(
                NfLayoutWord(
                    text = t,
                    wordIndex = k,
                    emojiCode = words[k].emojiCode,
                    startMs = words[k].startMs,
                    endMs = words[k].endMs,
                    font = fonts[k],
                    fontSize = f,
                    x = xs[k],
                    y = ys[k],
                    width = wWidths[k],
                    rowIndex = wRow[k],
                    isSmall = wSmall[k],
                    rotRad = rot,
                    asc = f * 0.44f,
                    desc = f * 0.20f,
                    glyphs = glyphs,
                ),
            )
        }
        return NfShotLayout(outWords, rows, bx, bx.cx, bx.cy)
    }

    /** Convenience Paint-backed text width helper. */
    fun measureWithPaint(paint: Paint, text: String, sizePx: Float): Float {
        paint.textSize = sizePx
        return paint.measureText(text)
    }
}
