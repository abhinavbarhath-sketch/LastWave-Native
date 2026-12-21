package com.lastwave.app.ui.player.obsidian

import com.lastwave.app.playback.automix.api.DeckBlendTelemetry

/**
 * Plain-English Song Map section notch for the seekbar.
 */
data class SongSectionNotch(
    val label: String,
    val startFraction: Float,
    val endFraction: Float,
    val startMs: Long,
)

/**
 * Derives Song Map notches (`Intro`, `Verse`, `Chorus`, `Bridge`, `Outro`)
 * using AutoMix cue telemetry when available and falling back to a clean
 * musical structure distribution for tracks >= 30s.
 */
object SongMapEngine {

    fun computeSections(
        durationMs: Long,
        telemetry: DeckBlendTelemetry = DeckBlendTelemetry(),
    ): List<SongSectionNotch> {
        if (durationMs < 30_000L) return emptyList()

        val introEnd = (telemetry.view?.cueInMs?.toFloat()?.div(durationMs.toFloat()))
            ?.takeIf { it in 0.04f..0.18f } ?: 0.09f
        val outroStart = (telemetry.view?.cueOutMs?.toFloat()?.div(durationMs.toFloat()))
            ?.takeIf { it in 0.78f..0.95f } ?: 0.86f

        val span = (outroStart - introEnd).coerceAtLeast(0.40f)
        val verse1End = introEnd + span * 0.28f
        val chorus1End = introEnd + span * 0.56f
        val bridgeEnd = introEnd + span * 0.80f

        val raw = listOf(
            "Intro" to (0f to introEnd),
            "Verse" to (introEnd to verse1End),
            "Chorus" to (verse1End to chorus1End),
            "Bridge" to (chorus1End to bridgeEnd),
            "Outro" to (bridgeEnd to 1f),
        )
        return raw.map { (label, range) ->
            SongSectionNotch(
                label = label,
                startFraction = range.first.coerceIn(0f, 1f),
                endFraction = range.second.coerceIn(0f, 1f),
                startMs = (range.first * durationMs).toLong(),
            )
        }
    }

    fun sectionAt(
        fraction: Float,
        sections: List<SongSectionNotch>,
    ): SongSectionNotch? {
        if (sections.isEmpty()) return null
        val clamped = fraction.coerceIn(0f, 1f)
        return sections.lastOrNull { clamped >= it.startFraction } ?: sections.first()
    }
}
