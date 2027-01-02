/*
 * Based on NetherFlow by Volodya.rua - https://github.com/volodya-rua/NetherFlow
 * GNU GPL v3 only, with additional terms (credit, name and logo): see NOTICE.
 */
package com.lastwave.app.ui.player.netherlyrics

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import com.lastwave.app.playback.edgelight.EdgeAudioSnapshot
import com.lastwave.app.playback.edgelight.NetherFlowAudioEngine
import kotlin.math.sin

/**
 * Lightweight frame-synced hook into LastWave's existing zero-permission
 * [NetherFlowAudioEngine]. Supplies live `kick`, `bass`, `mids`, `high`, and `energy`
 * inside draw scope with zero allocations per frame.
 *
 * [frameTick] is read ONLY inside `Canvas` draw scope so shaders, floating emojis, and
 * idle breathing stay smoothly animated even when playback is paused/buffering — without
 * triggering parent recompositions.
 */
internal class NetherAudioBeatState {
    val snapshot = EdgeAudioSnapshot()
    val frameTick = mutableLongStateOf(0L)
    var timeSec: Double = 0.0
    var kick: Float = 0f
    var energy: Float = 0f
    var bass: Float = 0f
    var mids: Float = 0f
    var high: Float = 0f
    var smoothEnergy: Float = 0.35f
}

@Composable
internal fun rememberNetherAudioBeat(active: Boolean, isPlaying: Boolean, sourceKey: Any = "nether_lyrics"): NetherAudioBeatState {
    val sourceId = remember(sourceKey) { "nether_lyrics_${System.identityHashCode(sourceKey)}" }
    val beatState = remember(sourceId) { NetherAudioBeatState() }
    val hearing = remember(sourceId) { NetherFlowAudioEngine.HearingState() }

    DisposableEffect(sourceId, active) {
        NetherFlowAudioEngine.setSourceActive(sourceId, active)
        onDispose { NetherFlowAudioEngine.setSourceActive(sourceId, false) }
    }

    LaunchedEffect(sourceId, active, isPlaying) {
        if (!active) return@LaunchedEffect
        var lastNanos = 0L
        while (true) {
            withFrameNanos { now ->
                val dt = if (lastNanos == 0L) 0.016f else ((now - lastNanos) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                lastNanos = now
                beatState.timeSec += dt
                if (isPlaying) {
                    NetherFlowAudioEngine.step(
                        state = hearing,
                        dtSec = dt,
                        out = beatState.snapshot,
                        isPlaying = true,
                        reactiveBeatPulse = true,
                    )
                    val s = beatState.snapshot
                    beatState.kick = s.kick.coerceIn(0f, 1.5f)
                    beatState.bass = s.bass.coerceIn(0f, 1.5f)
                    beatState.mids = s.mids.coerceIn(0f, 1.5f)
                    beatState.high = s.high.coerceIn(0f, 1.5f)
                    beatState.energy = s.energy.coerceIn(0f, 1.5f)
                    // Organic beat-like breathing when FFT has no signal (muted / cast / emulator).
                    if (beatState.energy < 0.01f && beatState.kick < 0.01f) {
                        val pulse = (sin(beatState.timeSec * 6.2) * 0.5 + 0.5).toFloat()
                        beatState.kick = pulse * pulse * 0.24f
                        beatState.bass = (sin(beatState.timeSec * 3.1) * 0.5 + 0.5).toFloat() * 0.28f
                        beatState.energy = 0.22f + pulse * 0.14f
                    }
                    beatState.smoothEnergy += (beatState.energy.coerceAtLeast(0.18f) - beatState.smoothEnergy) * dt * 2.5f
                } else {
                    beatState.kick *= (1f - dt * 5f).coerceAtLeast(0f)
                    beatState.bass *= (1f - dt * 5f).coerceAtLeast(0f)
                    beatState.mids *= (1f - dt * 5f).coerceAtLeast(0f)
                    beatState.high *= (1f - dt * 5f).coerceAtLeast(0f)
                    beatState.energy *= (1f - dt * 5f).coerceAtLeast(0f)
                    beatState.smoothEnergy += (0.18f - beatState.smoothEnergy) * dt * 2f
                }
                // Advance draw-scope-only invalidation tick.
                beatState.frameTick.longValue = now
            }
        }
    }
    return beatState
}
