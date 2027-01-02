/*
 * Based on NetherFlow by Volodya.rua - https://github.com/volodya-rua/NetherFlow
 * GNU GPL v3 only, with additional terms (credit, name and logo): see NOTICE.
 */
package com.lastwave.app.ui.player.netherlyrics

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import com.lastwave.app.data.lyrics.LyricLine
import com.lastwave.app.data.lyrics.LyricSyllable
import com.lastwave.app.data.lyrics.VocalRole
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
    CUSTOM("custom", "Yours"),
    ;

    companion object {
        fun fromId(id: String?): NfColorMode = entries.firstOrNull { it.id == id } ?: LASTWAVE
    }
}

/** Separate ground switch matching NetherFlow `Extreme grounds` (`App's background` vs `Look's own`). */
enum class NfGroundsMode(val id: String, val label: String) {
    APP_BG("app_bg", "App backdrop"),
    LOOK_OWN("look_own", "Look's own"),
    ;

    companion object {
        fun fromId(id: String?): NfGroundsMode = entries.firstOrNull { it.id == id } ?: APP_BG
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

/** Sung word vertical lift matching NetherFlow `Sung word lift`. */
enum class NfWordLift(val id: String, val label: String, val factor: Float) {
    OFF("off", "Off", 0f),
    SMALL("small", "Small", 1f),
    BIG("big", "Big", 2f),
    ;

    companion object {
        fun fromId(id: String?): NfWordLift = entries.firstOrNull { it.id == id } ?: SMALL
    }
}

/** Word entrance rise/energy matching NetherFlow `Word entrance`. */
enum class NfWordEntrance(val id: String, val label: String, val factor: Float) {
    GENTLE("gentle", "Gentle", 0.5f),
    NORMAL("normal", "Normal", 1f),
    STRONG("strong", "Strong", 1.6f),
    ;

    companion object {
        fun fromId(id: String?): NfWordEntrance = entries.firstOrNull { it.id == id } ?: NORMAL
    }
}

/** Reactive shader scene drawn behind lyrics (AGSL RuntimeShader on API 33+, Canvas fallback API 29-32). */
enum class NfShaderBackdrop(val id: String, val label: String) {
    AUTO("auto", "Auto"),
    OFF("off", "Off"),
    SOUL("soul", "Soul"),
    AURORA("aurora", "Aurora"),
    BEAMS("beams", "Beams"),
    BLACK_HOLE("black_hole", "Black Hole"),
    PRISM("prism", "Prism"),
    GALAXY("galaxy", "Galaxy"),
    ;

    companion object {
        fun fromId(id: String?): NfShaderBackdrop = entries.firstOrNull { it.id == id } ?: OFF
    }
}

/** Subtle visual pre-cue lead (~3 frames @ 60fps) so words arrive smoothly on-beat. */
internal const val LYRIC_PRECUE_LEAD_MS = 45L

/** Persistent customization options for ported NetherFlow lyrics styles, shaders & 3D Fluent Emojis. */
@Immutable
data class NetherLyricsOptions(
    /** Legacy flag kept in sync with `colorMode != ORIGINAL` for backward compatibility. */
    val followLastWaveTheme: Boolean = true,
    /** Explicit word/accent color mode (`LastWave`, `White`, `Original`, or `Yours`). */
    val colorMode: NfColorMode = NfColorMode.LASTWAVE,
    /** Separate ground mode: defaults to `APP_BG` (LastWave theme + dark scrim), or `LOOK_OWN` for Paper/Blood/Y2K/Lime/Mesh. */
    val groundsMode: NfGroundsMode = NfGroundsMode.APP_BG,
    /** User custom primary ARGB for `NfColorMode.CUSTOM` (`Yours`). */
    val customPrimaryArgb: Int = 0xFFFF5F6D.toInt(),
    /** User custom secondary ARGB for `NfColorMode.CUSTOM` (`Yours`). */
    val customSecondaryArgb: Int = 0xFF7C9CFF.toInt(),
    /** Show popping Microsoft 3D Fluent Emojis on matching words & inline emojis. */
    val emojiEnabled: Boolean = true,
    /** Show 3D Fluent Emojis across EVERY style (including 2D/3D shapes, all Easy styles & typographic Extreme looks). */
    val emojiOnAllStyles: Boolean = true,
    /** Reactive NetherFlow-style shader backdrop (defaults to `Off` so LastWave's blurred/fluid backdrop shines cleanly). */
    val shaderBackdrop: NfShaderBackdrop = NfShaderBackdrop.OFF,
    /** Allow LastWave's music video backdrop to shine cleanly under Extreme lyrics when `groundsMode == APP_BG`. */
    val showMusicVideoBg: Boolean = true,
    /** Optional darkening behind lyrics (`0..0.8`); defaults to `0f` so LastWave's backdrop stays pure & vivid. */
    val scrimDarkening: Float = 0f,
    /** Legacy flag retained off by default (bottom UnderLineOverlay caption bar removed). */
    val showReadableCaption: Boolean = false,
    /** Legacy flag retained off by default (bottom UnderLineOverlay caption bar removed). */
    val showBackingVocals: Boolean = false,
    /** Legacy flag retained off by default (bottom UnderLineOverlay caption bar removed). */
    val showTranslationLine: Boolean = false,
    /** Which surrounding lines appear (`Scroll`, `DNA` second strand, `Tunnel`, `Cube`). */
    val linesAround: NfLinesAround = NfLinesAround.BOTH,
    /** Make each line's longest word bigger & emphasized (`Bigger accent word`). */
    val biggerAccentWord: Boolean = true,
    /** Letter casing override (`Lyrics capitals`). */
    val capsMode: NfCapsMode = NfCapsMode.LOOK,
    /** Sung word vertical lift (`Off`, `Small`, `Big`). */
    val wordLift: NfWordLift = NfWordLift.SMALL,
    /** Word entrance energy (`Gentle`, `Normal`, `Strong`). */
    val wordEntrance: NfWordEntrance = NfWordEntrance.NORMAL,
    /** Opacity of not-yet-sung words (`Words still to sing`: 0.10..0.70). */
    val upcomingWordAlpha: Float = 0.38f,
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
    /** Disabled look keys for `Mixed` mode (`emptySet()` = all 59 looks enabled). */
    val disabledMixedLooks: Set<String> = emptySet(),
    /** Glow intensity multiplier (0 = Off, 0.5 = Soft, 1.0 = Full). */
    val glowLevel: Float = 0.62f,
    /** Audio beat kick & cut-zoom multiplier (0 = Off, 0.5 = Gentle, 1.0 = Normal, 1.5 = Strong). */
    val kickIntensity: Float = 1.0f,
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

/** A staged lyric line adapted from LastWave's [LyricLine] with guaranteed word timings & optional backing vocals/translation. */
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
    val backingWords: List<NfWord> = emptyList(),
    val translation: String? = null,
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

    fun activeBackingWordIndex(posMs: Long): Int {
        var last = -1
        for (i in backingWords.indices) {
            if (posMs >= backingWords[i].startMs) last = i else break
        }
        return last
    }
}

/**
 * Adapts LastWave's [LyricLine] list into timed [NfLine]s.
 * - Properly separates word-synced tokens across trimmed API providers (`AppleMusicLyricsApi`,
 *   `LastWaveLyricsApi`, `TtmlParser`) using `appendToPrevious`, NOT trailing whitespace!
 * - Separates `isBackground = true` syllables into [NfLine.backingWords] so backing vocals
 *   never corrupt the lead word stream.
 * - Attaches optional translations from [subLines].
 */
internal fun buildNetherLines(
    lines: List<LyricLine>,
    subLines: List<String?>? = null,
): List<NfLine> {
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
        val leadSyls = line.syllables.filter { !it.isBackground }
        val backSyls = line.syllables.filter { it.isBackground }
        val isBgOnly = line.role == VocalRole.BACKGROUND_SUBLINE || (line.hasSyllables && leadSyls.isEmpty())

        // Attach background-only lines as backing words of the previous line when close in time.
        if (isBgOnly && result.isNotEmpty() && backSyls.isNotEmpty()) {
            val prev = result.last()
            if (line.timeMs <= prev.endMs + 2_200L) {
                val extra = buildWordsFromSyllables(backSyls, lineEnd)
                if (extra.isNotEmpty()) {
                    result[result.lastIndex] = prev.copy(
                        backingWords = prev.backingWords + extra,
                        endMs = max(prev.endMs, extra.last().endMs),
                    )
                    continue
                }
            }
        }

        val words = when {
            leadSyls.isNotEmpty() -> buildWordsFromSyllables(leadSyls, lineEnd)
            backSyls.isNotEmpty() -> buildWordsFromSyllables(backSyls, lineEnd)
            else -> buildWordsFromLine(raw, line.timeMs, lineEnd)
        }
        if (words.isEmpty()) continue

        val backingWords = if (leadSyls.isNotEmpty() && backSyls.isNotEmpty()) {
            buildWordsFromSyllables(backSyls, lineEnd)
        } else emptyList()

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
        val hasEnergyPunct = raw.contains('!') || (raw == raw.uppercase() && raw.any { it.isLetter() })
        val isLoud = isRepeated || hasEnergyPunct || (partIdx % 2 == 1 && markedWords.size <= 7)
        val translation = subLines?.getOrNull(i)?.trim()?.takeIf { it.isNotEmpty() && it != raw }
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
            backingWords = backingWords,
            translation = translation,
        )
    }
    return result
}

/**
 * Joins syllable fragments into whole words properly for ALL LastWave lyrics providers:
 * - Apple Music / LastWave / TTML trim trailing spaces and set `appendToPrevious = true`
 *   only when a fragment continues the previous word ("with" + "drawals").
 * - Raw untrimmed LRC providers may keep trailing whitespace inside `syllable.text`.
 */
internal fun buildWordsFromSyllables(syllables: List<LyricSyllable>, lineEnd: Long): List<NfWord> {
    if (syllables.isEmpty()) return emptyList()
    val grouped = ArrayList<NfWord>(syllables.size)
    val curText = StringBuilder()
    var curStart = -1L
    var curEnd = -1L
    for (i in syllables.indices) {
        val syl = syllables[i]
        val part = syl.text
        if (part.isEmpty()) continue
        val trimmed = part.trim()
        if (trimmed.isEmpty()) continue
        val next = syllables.getOrNull(i + 1)
        val nextStart = next?.timeMs ?: lineEnd
        val sylEnd = syl.durationMs.takeIf { it > 0L }?.let { syl.timeMs + it } ?: max(syl.timeMs + 80L, nextStart)

        if (curStart < 0L) curStart = syl.timeMs
        curText.append(trimmed)
        curEnd = max(curEnd, sylEnd)

        val nextContinues = next?.appendToPrevious == true
        // Split when next syllable starts a new word (trimmed providers set appendToPrevious = false),
        // OR when this fragment itself ended with whitespace, OR at end of line.
        val endsWord = next == null || !nextContinues || part.last().isWhitespace()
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
    if (curText.isNotEmpty() && curStart >= 0L) {
        val rawWord = curText.toString().trim()
        if (rawWord.isNotEmpty()) {
            val (code, cleaned) = NetherEmojiEngine.resolveForWord(rawWord)
            val display = cleaned.ifBlank { rawWord }
            grouped += NfWord(display, rawWord, curStart, max(curStart + 60L, curEnd), code)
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
