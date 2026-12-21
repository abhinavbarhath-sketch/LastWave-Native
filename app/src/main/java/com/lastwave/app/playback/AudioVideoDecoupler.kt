package com.lastwave.app.playback

import com.lastwave.app.data.local.StreamingExpansionConfig

enum class MediaDeliveryMode {
    AUDIO_ONLY,
    SYNCED_VIDEO,
}

data class DecouplingDecision(
    val mode: MediaDeliveryMode,
    val preservePositionMs: Long,
    val reason: String,
)

/**
 * Audio-Only vs. Video Stream Decoupling policy (Module A3.17):
 * Switches to audio-only when backgrounded or on cellular data, and resumes
 * synced video when foregrounded on Wi-Fi while preserving exact playback position.
 */
object AudioVideoDecoupler {
    fun evaluate(
        config: StreamingExpansionConfig,
        userRequestedVideo: Boolean,
        isAppInForeground: Boolean,
        isOnWifi: Boolean,
        currentPositionMs: Long,
    ): DecouplingDecision {
        if (!userRequestedVideo) {
            return DecouplingDecision(MediaDeliveryMode.AUDIO_ONLY, currentPositionMs, "Audio mode")
        }
        if (!config.decoupleVideoInBackgroundOrCellular) {
            return DecouplingDecision(MediaDeliveryMode.SYNCED_VIDEO, currentPositionMs, "Decoupling off")
        }
        if (!isAppInForeground) {
            return DecouplingDecision(
                MediaDeliveryMode.AUDIO_ONLY,
                currentPositionMs,
                "Switched to audio-only in background",
            )
        }
        if (!isOnWifi) {
            return DecouplingDecision(
                MediaDeliveryMode.AUDIO_ONLY,
                currentPositionMs,
                "Switched to audio-only on cellular",
            )
        }
        return DecouplingDecision(
            MediaDeliveryMode.SYNCED_VIDEO,
            currentPositionMs,
            "Synced video active on Wi-Fi",
        )
    }
}
