package com.lastwave.app.data.quality

/** One candidate rendition of the same track (feature 2 + 4 inputs). */
data class RenditionCandidate(
    /** opus | aac/mp4a | mp3 | flac | vorbis | other, case-insensitive. */
    val codec: String,
    val bitrateKbps: Int,
    val sampleRateHz: Int? = null,
    /** Real average measured over the candidate, when known (VBR honesty check). */
    val measuredVbrKbps: Int? = null,
    val isDrc: Boolean = false,
    val source: String = "",
)

data class RenditionDecision(
    val chosen: RenditionCandidate?,
    /** Candidate -> plain reason it was not picked. */
    val rejected: List<Pair<RenditionCandidate, String>>,
    /** Measured badge for the winner, e.g. "Opus · 160 kbps · 48 kHz". */
    val badge: String?,
)

/**
 * Codec-aware rendition choice (feature 2) + sample-rate matching (feature 4).
 * Complements the existing YouTube sorter (Opus rank 0 there): this adds the
 * anti-fraud VBR check and output-rate matching the sorter does not do.
 */
object RenditionChoice {

    /** A "320" floor: below this measured average the label is a lie. */
    const val FAKE_320_MEASURED_FLOOR_KBPS = 240

    /** Perceived-quality-per-bit bonus for Opus over AAC at equal bitrate. */
    private const val OPUS_EQUAL_BITRATE_BONUS = 1.12f

    /** Bonus when the rendition already matches the output device's rate. */
    private const val RATE_MATCH_BONUS = 1.08f

    fun isFake320(candidate: RenditionCandidate): Boolean {
        val measured = candidate.measuredVbrKbps ?: return false
        return candidate.bitrateKbps >= 300 && measured in 1 until FAKE_320_MEASURED_FLOOR_KBPS
    }

    fun choose(
        candidates: List<RenditionCandidate>,
        maxBitrateKbps: Int? = null,
        outputSampleRateHz: Int? = null,
        preferOpus: Boolean = true,
        antiFraud: Boolean = true,
        excludeDrc: Boolean = true,
    ): RenditionDecision {
        val rejected = mutableListOf<Pair<RenditionCandidate, String>>()
        val survivors = candidates.filter { c ->
            val reason = when {
                c.bitrateKbps <= 0 -> "No bitrate reported"
                excludeDrc && c.isDrc -> "DRC variant (quietened master)"
                maxBitrateKbps != null && c.bitrateKbps > maxBitrateKbps ->
                    "Above your ${maxBitrateKbps} kbps cap"
                antiFraud && isFake320(c) ->
                    "Labelled ${c.bitrateKbps} kbps but measures ${c.measuredVbrKbps} kbps on average"
                else -> null
            }
            if (reason != null) rejected += c to reason
            reason == null
        }
        fun score(c: RenditionCandidate): Float {
            var s = c.bitrateKbps.toFloat()
            if (preferOpus && c.codec.equals("opus", true)) s *= OPUS_EQUAL_BITRATE_BONUS
            if (outputSampleRateHz != null && c.sampleRateHz == outputSampleRateHz) s *= RATE_MATCH_BONUS
            return s
        }
        val chosen = survivors.maxWithOrNull(
            compareBy<RenditionCandidate> { score(it) }.thenBy { it.bitrateKbps }
        )
        survivors.filter { it !== chosen }.forEach { c ->
            val reason = when {
                chosen == null -> "Not picked"
                isOpus(c) != isOpus(chosen) && isOpus(chosen) && preferOpus ->
                    "Opus sounds better than AAC at this bitrate"
                outputSampleRateHz != null && c.sampleRateHz != null &&
                    c.sampleRateHz != outputSampleRateHz ->
                    "Different sample rate than your output (${outputSampleRateHz} Hz)"
                else -> "Lower effective quality than the chosen rendition"
            }
            rejected += c to reason
        }
        return RenditionDecision(
            chosen = chosen,
            rejected = rejected,
            badge = chosen?.let { measuredBadge(it.codec, it.measuredVbrKbps ?: it.bitrateKbps, it.sampleRateHz) },
        )
    }

    private fun isOpus(c: RenditionCandidate) = c.codec.equals("opus", true)

    /** Honest badge from measured facts, never from the requested tier name. */
    fun measuredBadge(codec: String?, bitrateKbps: Int?, sampleRateHz: Int?): String {
        val name = when (codec?.lowercase()) {
            "opus" -> "Opus"
            "aac", "mp4a" -> "AAC"
            "mp3", "mpeg" -> "MP3"
            "flac" -> "FLAC"
            "vorbis" -> "Vorbis"
            null, "", "unknown" -> null
            else -> codec.replaceFirstChar { it.uppercase() }
        }
        val parts = listOfNotNull(
            name,
            bitrateKbps?.takeIf { it > 0 }?.let { "$it kbps" },
            sampleRateHz?.takeIf { it > 0 }?.let { "${formatRate(it)} kHz" },
        )
        return if (parts.isEmpty()) "Audio" else parts.joinToString(" · ")
    }

    private fun formatRate(hz: Int): String {
        val khz = hz / 1000.0
        return if (khz % 1.0 == 0.0) khz.toInt().toString() else String.format(java.util.Locale.ROOT, "%.1f", khz)
    }
}
