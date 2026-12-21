package com.lastwave.app.data.quality

/**
 * CUE sheet parsing for single-file disc images (one FLAC/APE/WAV with an
 * index). CD frames run at 75/sec; `INDEX 01` is the track start and
 * `INDEX 00`, when present, is the pregap start before it.
 */
data class CueTrack(
    val number: Int,
    val title: String,
    val performer: String,
    val file: String,
    /** INDEX 01 position in the source file. */
    val startMs: Long,
    /** INDEX 00 (pregap) position, null when the cue declares none. */
    val pregapStartMs: Long? = null,
) {
    /** Playable length once the next track's start is known; null for the last track. */
    fun lengthMs(nextStartMs: Long?): Long? =
        nextStartMs?.let { (it - startMs).coerceAtLeast(0) }
}

object CueSheet {

    private val fileRe = Regex("""FILE\s+"([^"]+)"|FILE\s+(\S+)""")
    private val titleRe = Regex("""TITLE\s+"([^"]*)"""")
    private val performerRe = Regex("""PERFORMER\s+"([^"]*)"""")
    private val trackRe = Regex("""TRACK\s+(\d+)""")
    private val indexRe = Regex("""INDEX\s+(\d+)\s+(\d+):(\d+):(\d+)""")

    fun parse(text: String): List<CueTrack> {
        var currentFile = ""
        var pendingTitle = ""
        var pendingPerformer = ""
        var number = 0
        var title = ""
        var performer = ""
        var startFrame = -1L
        var pregapFrame = -1L
        val tracks = ArrayList<CueTrack>()

        fun flush() {
            if (number > 0 && startFrame >= 0) {
                tracks += CueTrack(
                    number = number,
                    title = title.ifBlank { pendingTitle },
                    performer = performer.ifBlank { pendingPerformer },
                    file = currentFile,
                    startMs = frameToMs(startFrame),
                    pregapStartMs = pregapFrame.takeIf { it >= 0 }?.let(::frameToMs),
                )
            }
        }

        for (raw in text.lineSequence()) {
            val line = raw.trim()
            when {
                line.startsWith("FILE", true) -> {
                    flush()
                    currentFile = fileRe.find(line)?.let { it.groupValues[1].ifBlank { it.groupValues[2] } }.orEmpty()
                    pendingTitle = ""
                    pendingPerformer = ""
                }
                line.startsWith("PERFORMER", true) && number == 0 ->
                    performerRe.find(line)?.let { pendingPerformer = it.groupValues[1] }
                line.startsWith("TITLE", true) && number == 0 ->
                    titleRe.find(line)?.let { pendingTitle = it.groupValues[1] }
                line.startsWith("TRACK", true) -> {
                    flush()
                    number = trackRe.find(line)?.groupValues?.get(1)?.toIntOrNull() ?: 0
                    title = ""
                    performer = ""
                    startFrame = -1
                    pregapFrame = -1
                }
                line.startsWith("TITLE", true) && number > 0 ->
                    titleRe.find(line)?.let { title = it.groupValues[1] }
                line.startsWith("PERFORMER", true) && number > 0 ->
                    performerRe.find(line)?.let { performer = it.groupValues[1] }
                line.startsWith("INDEX", true) -> {
                    val m = indexRe.find(line) ?: continue
                    val idx = m.groupValues[1].toIntOrNull() ?: continue
                    val frame = m.groupValues[2].toLong() * 60 * 75 +
                        m.groupValues[3].toLong() * 75 + m.groupValues[4].toLong()
                    if (idx == 0) pregapFrame = frame
                    if (idx == 1) startFrame = frame
                }
            }
        }
        flush()
        return tracks.sortedBy { it.number }
    }

    /** CD frame (75/sec) to milliseconds. */
    fun frameToMs(frame: Long): Long = frame * 1000 / 75

    /** Sample-accurate per-track ranges for gapless splitting of one disc image. */
    fun ranges(tracks: List<CueTrack>, totalMs: Long): List<Pair<Long, Long>> =
        tracks.mapIndexed { i, t ->
            val end = tracks.getOrNull(i + 1)?.startMs ?: totalMs
            t.startMs to end.coerceAtLeast(t.startMs)
        }
}
