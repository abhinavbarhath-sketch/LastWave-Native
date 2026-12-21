package com.lastwave.app.data.quality

/** Sample-exact audible range of a decoded stream. */
data class TrimRange(
    val startSample: Long,
    val endSampleExclusive: Long,
) {
    val durationSamples: Long get() = (endSampleExclusive - startSample).coerceAtLeast(0L)
    fun durationMs(sampleRateHz: Int): Double =
        if (sampleRateHz <= 0) 0.0 else durationSamples * 1000.0 / sampleRateHz
}

/**
 * Gapless metadata maths (feature 16): encoder delay + padding (Opus
 * pre-skip, AAC priming) and MP4 edit lists decide which decoded samples are
 * actually the song. Remuxers that ignore them bake ~10-25 ms of silence
 * silence into every file edge and transition.
 */
object GaplessTrim {

    /**
     * Opus: decoded samples include [encoderDelaySamples] of priming at the
     * head (the OpusHead pre-skip) and [paddingSamples] of trailing pad.
     * Audible audio is what remains between them.
     */
    fun opusTrim(totalDecodedSamples: Long, encoderDelaySamples: Long, paddingSamples: Long): TrimRange {
        val total = totalDecodedSamples.coerceAtLeast(0L)
        val start = encoderDelaySamples.coerceIn(0L, total)
        val end = (total - paddingSamples.coerceAtLeast(0L)).coerceIn(start, total)
        return TrimRange(start, end)
    }

    /**
     * Padding implied by a declared granule/duration: Opus granule positions
     * count from the first *decodable* sample, so
     * pure = granuleEnd - preSkip, and pad = decoded - encoderDelay - pure.
     */
    fun opusPaddingFromGranule(
        totalDecodedSamples: Long,
        encoderDelaySamples: Long,
        endGranulePosition: Long,
    ): Long {
        val pure = (endGranulePosition - encoderDelaySamples).coerceAtLeast(0L)
        return (totalDecodedSamples - encoderDelaySamples - pure).coerceAtLeast(0L)
    }

    /**
     * MP4 edit list (feature 16): an empty edit (media_time = -1) starts at a
     * presentation offset; a normal edit selects
     * [mediaTime, mediaTime + segmentDuration) of the media timeline.
     * [editMediaTime] < 0 means "no edit / start at 0".
     */
    fun mp4EditListTrim(
        totalMediaSamples: Long,
        editMediaTime: Long,
        editSegmentDurationSamples: Long,
    ): TrimRange {
        val total = totalMediaSamples.coerceAtLeast(0L)
        val start = if (editMediaTime < 0L) 0L else editMediaTime.coerceAtMost(total)
        val end = if (editSegmentDurationSamples <= 0L) total
        else (start + editSegmentDurationSamples).coerceIn(start, total)
        return TrimRange(start, end)
    }

    /**
     * Combined trim for remuxers that only know some of the pieces: Opus
     * delay/padding first, then an MP4 edit list window if one is present.
     * Unknown pieces (0 / -1) are no-ops.
     */
    fun combinedTrim(
        totalDecodedSamples: Long,
        encoderDelaySamples: Long = 0L,
        paddingSamples: Long = 0L,
        editMediaTime: Long = -1L,
        editSegmentDurationSamples: Long = 0L,
    ): TrimRange {
        val base = opusTrim(totalDecodedSamples, encoderDelaySamples, paddingSamples)
        if (editMediaTime < 0L && editSegmentDurationSamples <= 0L) return base
        val edited = mp4EditListTrim(base.durationSamples, editMediaTime, editSegmentDurationSamples)
        return TrimRange(base.startSample + edited.startSample, base.startSample + edited.endSampleExclusive)
    }

    fun msToSamples(ms: Double, sampleRateHz: Int): Long =
        (ms * sampleRateHz / 1000.0).toLong()
}
