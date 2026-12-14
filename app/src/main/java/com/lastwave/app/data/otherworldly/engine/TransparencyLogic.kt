package com.lastwave.app.data.otherworldly.engine

import kotlin.math.max

/**
 * Transparency Intelligence (1.2), signal half. Without an audio-event model
 * the phone can still hear LEVEL events honestly: sudden loudness over the
 * room floor, sustained loud sound, voice-band presence. Duck + caption now;
 * named classifiers ("doorbell", "your name") sit behind the model gate in
 * the catalog rather than being guessed from volume.
 */
enum class RoomEventKind { NONE, SUDDEN_LOUD, SUSTAINED_LOUD, VOICE_PRESENT }

data class RoomEvent(
    val kind: RoomEventKind,
    val caption: String,
    val duckFactor: Float, // 1 = untouched, 0 = silent
)

class TransparencyLogic {
    private var floorDb = -60f
    private var loudSinceMs = 0L
    private var lastEventAtMs = -10_000L

    /**
     * @param levelDb recent mic level, dBFS-ish (0 = clipping, -60 = quiet)
     * @param voiceBandRatio 0..1 share of energy in the 300 Hz-3 kHz band
     */
    fun update(levelDb: Float, voiceBandRatio: Float, nowMs: Long): RoomEvent {
        // Rolling floor: follows quiet slowly, drops fast toward silence.
        floorDb = if (levelDb < floorDb) floorDb * 0.9f + levelDb * 0.1f
        else floorDb * 0.999f + levelDb * 0.001f
        val aboveFloor = levelDb - floorDb
        val isLoud = levelDb > -28f && aboveFloor > 10f
        if (isLoud) { if (loudSinceMs == 0L) loudSinceMs = nowMs } else loudSinceMs = 0L

        val cooldownOk = nowMs - lastEventAtMs > 2_500L
        val event = when {
            !cooldownOk -> RoomEvent(RoomEventKind.NONE, "", 1f)
            loudSinceMs > 0L && nowMs - loudSinceMs > 12_000L -> {
                lastEventAtMs = nowMs
                RoomEvent(RoomEventKind.SUSTAINED_LOUD, "Loud sound around you — music ducked", 0.35f)
            }
            isLoud && aboveFloor > 16f -> {
                lastEventAtMs = nowMs
                RoomEvent(RoomEventKind.SUDDEN_LOUD, "Sudden loud sound — music ducked", 0.2f)
            }
            voiceBandRatio > 0.55f && levelDb > -34f -> {
                lastEventAtMs = nowMs
                RoomEvent(RoomEventKind.VOICE_PRESENT, "Voices nearby — music softened", 0.55f)
            }
            else -> RoomEvent(RoomEventKind.NONE, "", 1f)
        }
        return event
    }

    fun reset() { floorDb = -60f; loudSinceMs = 0L; lastEventAtMs = -10_000L }

    companion object {
        /** Duck envelope: attack fast, release slowly back to exact level. */
        fun releaseFactor(elapsedMs: Long, from: Float): Float {
            val t = (elapsedMs / 2_500f).coerceIn(0f, 1f)
            return from + (1f - from) * t * t
        }
        fun floorDbOf(levels: List<Float>): Float = levels.maxOrNull() ?: -60f
        fun peakOf(levels: List<Float>): Float = levels.maxOrNull() ?: -60f
        fun clampDuck(f: Float): Float = max(0f, f.coerceAtMost(1f))
    }
}
