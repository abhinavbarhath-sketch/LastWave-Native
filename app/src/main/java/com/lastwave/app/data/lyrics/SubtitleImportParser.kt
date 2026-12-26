package com.lastwave.app.data.lyrics

import org.json.JSONArray
import org.json.JSONObject

/**
 * Unified Bring-Your-Own-Words (BYOW) subtitle parser and exporter supporting
 * all 6 VoxelVerse formats: `.LRC`, `.SRT`, `.TTML`, `.YRC` (NetEase word-sync),
 * `.VTT`, and VoxelVerse `.JSON`. Reuses [LyricsRepository.parseLrc],
 * [TtmlParser.parse], and [List.toLrc] for single-source-of-truth compatibility.
 */
object SubtitleImportParser {

    private val SRT_TIME_RANGE = Regex(
        """(\d{1,2}):(\d{2}):(\d{2})[,.](\d{3})\s*-->\s*(\d{1,2}):(\d{2}):(\d{2})[,.](\d{3})"""
    )
    private val VTT_TIME_RANGE = Regex(
        """(?:(\d{1,2}):)?(\d{2}):(\d{2})\.(\d{3})\s*-->\s*(?:(\d{1,2}):)?(\d{2}):(\d{2})\.(\d{3})"""
    )
    private val YRC_LINE = Regex("""^\[(\d+),(\d+)](.*)$""")
    private val YRC_WORD = Regex("""\((\d+),(\d+),\d+\)([^(\[]*)""")
    private val HTML_TAG = Regex("""<[^>]+>""")

    fun parse(content: String, fileName: String? = null): List<LyricLine> {
        val ext = fileName?.substringAfterLast('.', "")?.lowercase().orEmpty()
        val trimmed = content.trimStart('\uFEFF', ' ', '\n', '\r', '\t')
        if (trimmed.isEmpty()) return emptyList()
        return when {
            ext == "srt" -> parseSrt(trimmed)
            ext == "vtt" || trimmed.startsWith("WEBVTT", ignoreCase = true) -> parseVtt(trimmed)
            ext == "yrc" || looksLikeYrc(trimmed) -> parseYrc(trimmed)
            ext == "json" || trimmed.startsWith("{") || trimmed.startsWith("[") -> parseVoxelVerseJson(trimmed)
            ext == "ttml" || ext == "xml" || trimmed.startsWith("<") -> TtmlParser.parse(trimmed)
            else -> LyricsRepository.parseLrc(trimmed)
        }
    }

    fun parseSrt(raw: String): List<LyricLine> = parseCueBlocks(raw, SRT_TIME_RANGE)

    fun parseVtt(raw: String): List<LyricLine> {
        val body = raw.replaceFirst(Regex("""^WEBVTT[^\n]*\n?""", RegexOption.IGNORE_CASE), "")
        return parseCueBlocks(body, VTT_TIME_RANGE)
    }

    /**
     * Parses NetEase `.YRC` word-synced lyrics: `[lineStart,lineDur](wordStart,wordDur,0)word...`
     */
    fun parseYrc(raw: String): List<LyricLine> {
        val result = ArrayList<LyricLine>()
        for (line in raw.replace("\r\n", "\n").replace("\r", "\n").lineSequence()) {
            val trimmed = line.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("{")) continue
            val m = YRC_LINE.find(trimmed) ?: continue
            val lineStart = m.groupValues[1].toLongOrNull() ?: continue
            val lineDur = m.groupValues[2].toLongOrNull() ?: 0L
            val body = m.groupValues[3]
            val syllables = ArrayList<LyricSyllable>()
            val textBuilder = StringBuilder()
            for (wm in YRC_WORD.findAll(body)) {
                val wStart = wm.groupValues[1].toLongOrNull() ?: lineStart
                val wDur = wm.groupValues[2].toLongOrNull() ?: 0L
                val rawToken = wm.groupValues[3]
                val clean = rawToken.trim()
                if (clean.isEmpty()) {
                    if (rawToken.contains(' ') && textBuilder.isNotEmpty() && !textBuilder.endsWith(' ')) {
                        textBuilder.append(' ')
                    }
                    continue
                }
                val startsWithSpace = rawToken.first().isWhitespace()
                val appendToPrev = textBuilder.isNotEmpty() && !startsWithSpace && !textBuilder.endsWith(' ')
                if (textBuilder.isNotEmpty() && !appendToPrev && !textBuilder.endsWith(' ')) {
                    textBuilder.append(' ')
                }
                textBuilder.append(clean)
                syllables.add(
                    LyricSyllable(
                        timeMs = wStart,
                        durationMs = wDur,
                        text = clean,
                        appendToPrevious = appendToPrev,
                    ),
                )
                if (rawToken.last().isWhitespace() && !textBuilder.endsWith(' ')) {
                    textBuilder.append(' ')
                }
            }
            val fullText = textBuilder.toString().trim()
            if (fullText.isNotEmpty()) {
                result.add(
                    LyricLine(
                        timeMs = lineStart,
                        durationMs = lineDur,
                        text = fullText,
                        syllables = syllables,
                    ),
                )
            }
        }
        return result.sortedBy { it.timeMs }
    }

    /**
     * Parses VoxelVerse JSON format (accepts either `{ "lines": [...] }` or a bare `[...]` array).
     */
    fun parseVoxelVerseJson(raw: String): List<LyricLine> {
        val arr = runCatching {
            val trimmed = raw.trim()
            if (trimmed.startsWith("[")) JSONArray(trimmed)
            else JSONObject(trimmed).optJSONArray("lines") ?: JSONArray()
        }.getOrNull() ?: return emptyList()

        val result = ArrayList<LyricLine>(arr.length())
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val text = obj.optString("text", "").trim()
            if (text.isEmpty()) continue
            val timeMs = obj.optLong("timeMs", obj.optLong("startMs", 0L)).coerceAtLeast(0L)
            val durationMs = obj.optLong("durationMs", obj.optLong("endMs", timeMs) - timeMs).coerceAtLeast(0L)
            val wordsArr = obj.optJSONArray("words") ?: obj.optJSONArray("syllables")
            val syllables = if (wordsArr != null) {
                buildList {
                    for (j in 0 until wordsArr.length()) {
                        val w = wordsArr.optJSONObject(j) ?: continue
                        val wt = w.optString("text", "").trim()
                        if (wt.isEmpty()) continue
                        add(
                            LyricSyllable(
                                timeMs = w.optLong("timeMs", w.optLong("startMs", timeMs)).coerceAtLeast(0L),
                                durationMs = w.optLong("durationMs", 0L).coerceAtLeast(0L),
                                text = wt,
                                isBackground = w.optBoolean("isBackground", false),
                                appendToPrevious = w.optBoolean("appendToPrevious", false),
                            ),
                        )
                    }
                }
            } else {
                emptyList()
            }
            val translit = obj.optString("transliteration", "").takeIf { it.isNotBlank() }
            result.add(
                LyricLine(
                    timeMs = timeMs,
                    durationMs = durationMs,
                    text = text,
                    syllables = syllables,
                    transliteration = translit,
                ),
            )
        }
        return result.sortedBy { it.timeMs }
    }

    /**
     * Serializes lyrics into VoxelVerse JSON with optional track metadata and word timings.
     */
    fun toVoxelVerseJson(
        lines: List<LyricLine>,
        title: String = "",
        artist: String = "",
    ): String {
        val root = JSONObject()
        root.put("format", "voxelverse-json")
        root.put("version", 1)
        if (title.isNotBlank()) root.put("title", title)
        if (artist.isNotBlank()) root.put("artist", artist)
        val arr = JSONArray()
        for (line in lines) {
            val obj = JSONObject()
            obj.put("timeMs", line.timeMs)
            obj.put("durationMs", line.durationMs)
            obj.put("text", line.text)
            line.transliteration?.let { obj.put("transliteration", it) }
            if (line.syllables.isNotEmpty()) {
                val words = JSONArray()
                for (syl in line.syllables) {
                    words.put(
                        JSONObject()
                            .put("timeMs", syl.timeMs)
                            .put("durationMs", syl.durationMs)
                            .put("text", syl.text)
                            .put("isBackground", syl.isBackground)
                            .put("appendToPrevious", syl.appendToPrevious),
                    )
                }
                obj.put("words", words)
            }
            arr.put(obj)
        }
        root.put("lines", arr)
        return root.toString(2)
    }

    private fun looksLikeYrc(text: String): Boolean {
        val firstNonEmpty = text.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() && !it.startsWith("{") }
            ?: return false
        return YRC_LINE.matches(firstNonEmpty) && YRC_WORD.containsMatchIn(firstNonEmpty)
    }

    private fun parseCueBlocks(raw: String, timeRegex: Regex): List<LyricLine> {
        val blocks = raw.replace("\r\n", "\n").replace("\r", "\n").split(Regex("""\n{2,}"""))
        val lines = ArrayList<LyricLine>(blocks.size)
        for (block in blocks) {
            val rows = block.lines().map { it.trim() }.filter { it.isNotEmpty() }
            if (rows.isEmpty()) continue
            val timeIdx = rows.indexOfFirst { timeRegex.containsMatchIn(it) }
            if (timeIdx < 0) continue
            val match = timeRegex.find(rows[timeIdx]) ?: continue
            val startMs = toMillis(
                hours = match.groupValues.getOrNull(1),
                minutes = match.groupValues.getOrNull(2),
                seconds = match.groupValues.getOrNull(3),
                millis = match.groupValues.getOrNull(4),
            )
            val endMs = toMillis(
                hours = match.groupValues.getOrNull(5),
                minutes = match.groupValues.getOrNull(6),
                seconds = match.groupValues.getOrNull(7),
                millis = match.groupValues.getOrNull(8),
            )
            val text = rows.drop(timeIdx + 1)
                .joinToString(" ")
                .replace(HTML_TAG, "")
                .trim()
            if (text.isNotEmpty()) {
                lines.add(
                    LyricLine(
                        timeMs = startMs,
                        durationMs = (endMs - startMs).coerceAtLeast(0L),
                        text = text,
                    ),
                )
            }
        }
        return lines.sortedBy { it.timeMs }
    }

    private fun toMillis(hours: String?, minutes: String?, seconds: String?, millis: String?): Long {
        val h = hours?.toLongOrNull() ?: 0L
        val m = minutes?.toLongOrNull() ?: 0L
        val s = seconds?.toLongOrNull() ?: 0L
        val ms = millis?.toLongOrNull() ?: 0L
        return h * 3_600_000L + m * 60_000L + s * 1_000L + ms
    }
}
