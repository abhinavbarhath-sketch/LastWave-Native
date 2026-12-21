package com.lastwave.app.ui.player.obsidian

import com.lastwave.app.playback.MusicPlayerState
import com.lastwave.app.playback.automix.api.DeckBlendTelemetry

data class VibeProfile(
    val primaryTags: List<String>,
    val summary: String,
    val proBpm: String,
    val proCamelotKey: String,
    val proEnergy: String,
)

/**
 * Translates track telemetry & metadata into beginner-friendly vibe tags
 * (`Smooth Night`, `Medium Pace`, etc.) while keeping exact BPM/Camelot in Pro mode.
 */
object VibeRadioEngine {

    fun analyze(
        state: MusicPlayerState,
        telemetry: DeckBlendTelemetry = state.deckBlendTelemetry,
    ): VibeProfile {
        val bpm = telemetry.syncedBpm ?: telemetry.view?.outgoing?.bpm
        val key = telemetry.harmonicKeyPair ?: telemetry.view?.outgoing?.camelotKey
        val title = state.current?.title.orEmpty().lowercase()

        val paceTag = when {
            bpm == null -> "Medium Pace"
            bpm < 92f -> "Slow & Easy"
            bpm < 118f -> "Medium Pace"
            bpm < 135f -> "Steady Groove"
            else -> "High Energy"
        }

        val moodTag = when {
            title.contains("acoustic") || title.contains("unplugged") -> "Warm Acoustic"
            title.contains("remix") || title.contains("club") -> "Late Night Pulse"
            title.contains("lofi") || title.contains("chill") -> "Smooth Night"
            bpm != null && bpm >= 124f -> "Upbeat Flow"
            else -> "Smooth Night"
        }

        val depthTag = if (state.isLossless) "Rich Studio" else "Clean Mix"

        val energyPct = when {
            bpm == null -> "62%"
            bpm < 90f -> "38%"
            bpm < 115f -> "64%"
            bpm < 135f -> "78%"
            else -> "91%"
        }

        return VibeProfile(
            primaryTags = listOf(moodTag, paceTag, depthTag),
            summary = "Plays songs with a similar feel and tempo without abrupt jumps.",
            proBpm = bpm?.let { "${it.toInt()} BPM" } ?: "~104 BPM (est.)",
            proCamelotKey = key ?: "8A (est.)",
            proEnergy = energyPct,
        )
    }
}
