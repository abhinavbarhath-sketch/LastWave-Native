package com.lastwave.app.spatial

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * User-facing configuration for the native binaural 8D processor.
 *
 * The audio processing itself lives in C++ (`Spatial8DNode` inside
 * `DspProcessor`, see docs/BINAURAL_8D_ENGINE_RFC.md). This file only carries
 * the persisted config into the player and the live azimuth back out to the
 * UI — the previous Kotlin renderer was retired in M2 because it allocated
 * per frame, ran full-band ITD over the bass, and only covered the mixer
 * path. The demo circle engine in BinauralRenderer.kt is unaffected.
 */
data class Spatial8dConfig(
    val enabled: Boolean = false,
    /** 0 = off, 1 = orbit, 2 = static azimuth. Legacy configs with enabled=true and mode=0 resolve to orbit via [effectiveMode]. */
    val mode: Int = 0,
    /** Static-mode azimuth in degrees (-180..180, 0 = front, +90 = right). */
    val azimuthDeg: Float = 0f,
    /** Orbit speed in rotations per second (Hz). 0.15 Hz ≈ 6.7s per full 360° orbit. */
    val speedHz: Float = 0.15f,
    /** Spatial depth / wet blend (0f = dry, 1f = full 8D orbit). */
    val intensity: Float = 0.80f,
    /** Concert-hall / room ambience mix (0f = dry, 1f = spacious hall). */
    val roomMix: Float = 0.35f,
) {
    /** Resolved mode with the legacy boolean folded in. */
    val effectiveMode: Int
        get() = if (!enabled) 0 else if (mode == 0) 1 else mode.coerceIn(1, 2)
}

/**
 * Shared state holder for the 8D stage across playback decks, analogous to
 * [com.lastwave.app.playback.LoudnessStage]. Holds the active [config] and
 * the live orbiting azimuth angle published by the native node, so the UI
 * can animate in sync with audio without touching the audio thread.
 */
class Spatial8dStage {
    private val _config = MutableStateFlow(Spatial8dConfig())
    val config: StateFlow<Spatial8dConfig> = _config.asStateFlow()

    /** Current soundstage azimuth in degrees (-180..180, 0 = front), published by the live deck. */
    @Volatile
    var currentAzimuthDeg: Float = 0f
        internal set

    fun update(transform: (Spatial8dConfig) -> Spatial8dConfig) {
        _config.value = transform(_config.value)
    }

    fun setConfig(newConfig: Spatial8dConfig) {
        _config.value = newConfig
    }

    /** Publishes the azimuth rendered by the native node (live deck only). */
    fun publishAzimuth(azimuthDeg: Float) {
        currentAzimuthDeg = azimuthDeg
    }
}
