/*
 * Based on NetherFlow by Volodya.rua - https://github.com/volodya-rua/NetherFlow
 * GNU GPL v3 only, with additional terms (credit, name and logo): see NOTICE.
 */
package com.lastwave.app.ui.player.netherlyrics

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import com.lastwave.app.data.lyrics.LyricLine
import com.lastwave.app.data.lyrics.isRtlText
import kotlin.math.max

/** Controls how NetherFlow's `Mixed` mode selects from calm vs loud look pools. */
enum class MixedMood(val id: String, val label: String) {
    BY_SONG("by_song", "By song"),
    CALM_ONLY("calm", "Calm"),
    LOUD_ONLY("loud", "Loud"),
    ;

    companion object {
        fun fromId(id: String?): MixedMood = entries.firstOrNull { it.id == id } ?: BY_SONG
    }
}

/** Controls how often `Mixed` switches to a different Extreme look. */
enum class MixedChangeMode(val id: String, val label: String) {
    EVERY_FEW_WORDS("words", "Every shot"),
    EVERY_LINE("line", "Every line"),
    EVERY_PART("part", "Every part"),
    ;

    companion object {
        fun fromId(id: String?): MixedChangeMode = entries.firstOrNull { it.id == id } ?: EVERY_FEW_WORDS
    }
}

/** Color palette mode matching NetherFlow `Lyrics colours` / `Extreme colours`. */
enum class NfColorMode(val id: String, val label: String) {
    LASTWAVE("lastwave", "LastWave"),
    WHITE("white", "White"),
    ORIGINAL("original", "Original"),
    ;

    companion object {
        fun fromId(id: String?): NfColorMode = entries.firstOrNull { it.id == id } ?: LASTWAVE
    }
}

/** Surrounding context lines shown around the sung line (`Lines around the sung one`). */
enum class NfLinesAround(val id: String, val label: String) {
    BOTH("both", "Both"),
    NEXT_ONLY("next", "Next"),
    PREV_ONLY("prev", "Prev"),
    NONE("none", "None"),
    ;

    val showPrev: Boolean get() = this == BOTH || this == PREV_ONLY
    val showNext: Boolean get() = this == BOTH || this == NEXT_ONLY

    companion object {
        fun fromId(id: String?): NfLinesAround = entries.firstOrNull { it.id == id } ?: BOTH
    }
}

/** Capitalization rule matching NetherFlow `Lyrics capitals`. */
enum class NfCapsMode(val id: String, val label: String) {
    LOOK("look", "As look"),
    ALWAYS("always", "Always"),
    NEVER("never", "Never"),
    ;

    companion object {
        fun fromId(id: String?): NfCapsMode = entries.firstOrNull { it.id == id } ?: LOOK
    }
}

/** Persistent customization options for ported NetherFlow lyrics styles & emojis. */
@Immutable
data class NetherLyricsOptions(
    /** Default true: adapt look colors & grounds to LastWave's artwork palette & player backdrop. */
    val followLastWaveTheme: Boolean = true,
    /** Explicit color mode (`LastWave`, `White`, or `Original` look colors & grounds). */
    val colorMode: NfColorMode = NfColorMode.LASTWAVE,
    /** Show popping Microsoft 3D Fluent Emojis on matching words & inline emojis. */
    val emojiEnabled: Boolean = true,
    /** Subtle dark scrim behind lyrics (`Extreme darkening`: 0..0.8) for sharp readability over any cover. */
    val scrimDarkening: Float = 0.36f,
    /** Pinned readable subtitle line beneath 2D/3D/Extreme styles so lyrics are always effortless to read. */
    val showReadableCaption: Boolean = true,
    /** Which surrounding lines appear (`Scroll`, `DNA` second strand, `Tunnel`, `Cube`). */
    val linesAround: NfLinesAround = NfLinesAround.BOTH,
    /** Make each line's longest word bigger & emphasized (`Bigger accent word`). */
    val biggerAccentWord: Boolean = true,
    /** Letter casing override (`Lyrics capitals`). */
    val capsMode: NfCapsMode = NfCapsMode.LOOK,
    /** Opacity of not-yet-sung words (`Words still to sing`: 0.10..0.70). */
    val upcomingWordAlpha: Float = 0.34f,
    /** Softness multiplier for word sweep edge (`0.4` Sharp, `1.0` Soft, `1.8` Very soft). */
    val sweepEdgeSoftness: Float = 1.0f,
    /** Scale multiplier for Extreme shot words (0.8 / 1.0 / 1.2 / 1.45). */
    val wordSizeScale: Float = 1.0f,
    /** Maximum words grouped into one Extreme kinetic shot (2 / 3 / 5). */
    val wordsPerShot: Int = 3,
    /** Safe margin around Extreme shots as fraction of min viewport dimension. */
    val marginFraction: Float = 0.06f,
    /** Pool selection for `Mixed` mode. */
    val mixedMood: MixedMood = MixedMood.BY_SONG,
    /** How frequently `Mixed` rotates looks. */
    val mixedChangeMode: MixedChangeMode = MixedChangeMode.EVERY_FEW_WORDS,
    /** Glow intensity multiplier (0 = Off, 0.5 = Soft, 1.0 = Full). */
    val glowLevel: Float = 0.80f,
    /** Audio beat kick & cut-zoom multiplier (0 = Off, 0.5 = Gentle, 1.0 = Normal, 1.5 = Strong). */
    val kickIntensity: Float = 0.85f,
    /** Allow strobe/cut flashes (always WCAG 2.3.1 limited to <= 1 per 500 ms). */
    val flashesEnabled: Boolean = true,
    /** Force LastWave's lyric typeface across every Extreme look instead of each look's own font. */
    val usePlayerFont: Boolean = false,
) {
    val usesLastWaveTheme: Boolean get() = followLastWaveTheme && colorMode != NfColorMode.ORIGINAL
}

internal val LocalNetherLyricsOptions = compositionLocalOf { NetherLyricsOptions() }

/** A single word with exact start/end timing (ms), emoji code, and accent flag. */
@Immutable
internal data class NfWord(
    val text: String,
    val rawText: String,
    val startMs: Long,
    val endMs: Long,
    val emojiCode: String? = null,
    val isAccent: Boolean = false,
)

/** A staged lyric line adapted from LastWave's [LyricLine] with guaranteed word timings. */
@Immutable
internal data class NfLine(
    val sourceIndex: Int,
    val text: String,
    val startMs: Long,
    val endMs: Long,
    val words: List<NfWord>,
    val accentWordIndex: Int,
    val isRtl: Boolean,
    val isWordSynced: Boolean,
    val isLoud: Boolean,
    val songPartIndex: Int,
) {
    fun progressAt(posMs: Long, wordIdx: Int): Float {
        val w = words.getOrNull(wordIdx) ?: return 0f
        val span = max(50L, w.endMs - w.startMs).toFloat()
        return ((posMs - w.startMs) / span).coerceIn(0f, 1f)
    }

    fun activeWordIndex(posMs: Long): Int {
        var last = -1
        for (i in words.indices) {
            if (posMs >= words[i].startMs) last = i else break
        }
        return last
    }
}

/**
 * Adapts LastWave's [LyricLine] list into timed [NfLine]s.
 * Synthesizes smooth proportional word timings for line-synced tracks so every
 * NetherFlow animation and Extreme look stays fluid regardless of lyrics source.
 */
internal fun buildNetherLines(lines: List<LyricLine>): List<NfLine> {
    if (lines.isEmpty()) return emptyList()
    val result = ArrayList<NfLine>(lines.size)
    // Detect chorus-like repeated lines so `Mixed` naturally energizes choruses.
    val normalizedCounts = HashMap<String, Int>()
    for (line in lines) {
        val norm = line.text.trim().lowercase()
        if (norm.length >= 6) normalizedCounts[norm] = (normalizedCounts[norm] ?: 0) + 1
    }
    var partIdx = 0
    for (i in lines.indices) {
        val line = lines[i]
        val raw = line.text.trim()
        if (raw.isEmpty() || raw == "♪") continue
        val nextStart = lines.getOrNull(i + 1)?.timeMs ?: (line.timeMs + 4_000L)
        val lineEnd = line.durationMs.takeIf { it > 0L }?.let { line.timeMs + it } ?: max(line.timeMs + 800L, nextStart)
        if (i > 0 && line.timeMs - lines[i - 1].timeMs > 4_800L) {
            partIdx++
        }
        val words = if (line.syllables.isNotEmpty() && line.hasSyllables) {
            buildWordsFromSyllables(line, lineEnd)
        } else {
            buildWordsFromLine(raw, line.timeMs, lineEnd)
        }
        if (words.isEmpty()) continue
        // Pick the longest meaningful word as the accent word (matching NetherFlow `accent`).
        var accentIdx = 0
        var bestLen = -1
        words.forEachIndexed { idx, w ->
            val len = w.text.count { it.isLetterOrDigit() }
            if (len > bestLen) {
                bestLen = len
                accentIdx = idx
            }
        }
        val markedWords = words.mapIndexed { idx, w ->
            if (idx == accentIdx) w.copy(isAccent = true) else w
        }
        val norm = raw.lowercase()
        val isRepeated = (normalizedCounts[norm] ?: 0) >= 2
        val hasEnergyPunct = raw.contains('!') || raw == raw.uppercase() && raw.any { it.isLetter() }
        val isLoud = isRepeated || hasEnergyPunct || (partIdx % 2 == 1 && markedWords.size <= 7)
        result += NfLine(
            sourceIndex = i,
            text = raw,
            startMs = line.timeMs,
            endMs = lineEnd,
            words = markedWords,
            accentWordIndex = accentIdx,
            isRtl = isRtlText(raw),
            isWordSynced = line.hasSyllables && line.syllables.isNotEmpty(),
            isLoud = isLoud,
            songPartIndex = partIdx,
        )
    }
    return result
}

private fun buildWordsFromSyllables(line: LyricLine, lineEnd: Long): List<NfWord> {
    val grouped = ArrayList<NfWord>()
    val curText = StringBuilder()
    var curStart = -1L
    var curEnd = -1L
    val syllables = line.syllables
    for (i in syllables.indices) {
        val syl = syllables[i]
        val part = syl.text
        if (part.isEmpty()) continue
        val nextStart = syllables.getOrNull(i + 1)?.timeMs ?: lineEnd
        val sylEnd = syl.durationMs.takeIf { it > 0L }?.let { syl.timeMs + it } ?: max(syl.timeMs + 80L, nextStart)
        if (curStart < 0L) curStart = syl.timeMs
        curText.append(part.trimEnd())
        curEnd = max(curEnd, sylEnd)
        val nextContinues = syllables.getOrNull(i + 1)?.appendToPrevious == true
        val endsWord = (!nextContinues && part.lastOrNull()?.isWhitespace() == true) || i == syllables.lastIndex
        if (endsWord) {
            val rawWord = curText.toString().trim()
            if (rawWord.isNotEmpty()) {
                val (code, cleaned) = NetherEmojiEngine.resolveForWord(rawWord)
                val display = cleaned.ifBlank { rawWord }
                grouped += NfWord(display, rawWord, curStart, max(curStart + 60L, curEnd), code)
            }
            curText.setLength(0)
            curStart = -1L
            curEnd = -1L
        }
    }
    return grouped
}

private fun buildWordsFromLine(raw: String, startMs: Long, endMs: Long): List<NfWord> {
    val tokens = raw.split(Regex("\\s+")).filter { it.isNotBlank() }
    if (tokens.isEmpty()) return emptyList()
    val totalChars = tokens.sumOf { max(1, it.length) }.toFloat()
    val span = max(400L, endMs - startMs).toFloat()
    var cursor = startMs.toFloat()
    return tokens.mapIndexed { idx, token ->
        val weight = max(1, token.length) / totalChars
        val wStart = cursor.toLong()
        val wDur = (span * weight).coerceAtLeast(90f)
        val wEnd = if (idx == tokens.lastIndex) endMs else (cursor + wDur).toLong()
        cursor += wDur
        val (code, cleaned) = NetherEmojiEngine.resolveForWord(token)
        val display = cleaned.ifBlank { token }
        NfWord(display, token, wStart, max(wStart + 60L, wEnd), code)
    }
}

/** Finds the active [NfLine] index at [posMs] using binary search. */
internal fun findActiveNfLineIndex(lines: List<NfLine>, posMs: Long): Int {
    if (lines.isEmpty()) return -1
    var lo = 0
    var hi = lines.size
    while (lo < hi) {
        val mid = (lo + hi) ushr 1
        if (lines[mid].startMs <= posMs) lo = mid + 1 else hi = mid
    }
    return (lo - 1).coerceAtLeast(-1)
}
