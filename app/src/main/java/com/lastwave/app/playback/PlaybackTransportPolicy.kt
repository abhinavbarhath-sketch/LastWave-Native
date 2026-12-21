package com.lastwave.app.playback

import android.support.v4.media.session.PlaybackStateCompat
import androidx.media3.common.Player

internal enum class TransportToggleAction {
    PLAY,
    PAUSE,
}

/**
 * Pure transport/focus state decisions for [MusicPlayer] and [MusicPlaybackService].
 */
internal object PlaybackTransportPolicy {

    fun shouldAutoResumeAfterAudioFocus(
        stateIsPlaying: Boolean,
        playerPlayWhenReady: Boolean,
        playerHasItems: Boolean,
        playbackState: Int,
        hasError: Boolean,
    ): Boolean {
        if (!playerHasItems || hasError || playbackState == Player.STATE_ENDED) return false
        return stateIsPlaying || playerPlayWhenReady
    }

    fun shouldHandleNaturalTrackEnd(
        playWhenReady: Boolean,
        playbackState: Int,
        hasActivePlayRequest: Boolean,
        hasActiveSkipJob: Boolean,
    ): Boolean {
        if (!playWhenReady) return false
        if (hasActivePlayRequest || hasActiveSkipJob) return false
        return playbackState != Player.STATE_IDLE
    }

    fun shouldAutoPlayOnQueueAppend(
        wasEmpty: Boolean,
        wasEnded: Boolean,
        wasPlayWhenReady: Boolean,
    ): Boolean = wasEmpty || (wasEnded && wasPlayWhenReady)

    fun resolveSystemPlaybackState(
        hasTrack: Boolean,
        isPlaying: Boolean,
        isBuffering: Boolean,
    ): Int = when {
        !hasTrack -> PlaybackStateCompat.STATE_NONE
        isPlaying && isBuffering -> PlaybackStateCompat.STATE_BUFFERING
        isPlaying -> PlaybackStateCompat.STATE_PLAYING
        else -> PlaybackStateCompat.STATE_PAUSED
    }

    fun resolveToggleAction(
        isCasting: Boolean,
        stateIsPlaying: Boolean,
        stateIsBuffering: Boolean,
        hasError: Boolean,
        playRequestActive: Boolean,
        recoveryJobActive: Boolean,
        isPlayerActive: Boolean,
        holdingUsb: Boolean,
    ): TransportToggleAction {
        if (isCasting) {
            return if (stateIsPlaying || stateIsBuffering) TransportToggleAction.PAUSE else TransportToggleAction.PLAY
        }
        val activePlayback = (stateIsPlaying && !hasError) ||
            isPlayerActive ||
            holdingUsb ||
            (playRequestActive && stateIsBuffering) ||
            (recoveryJobActive && stateIsBuffering && (stateIsPlaying || isPlayerActive))
        return if (activePlayback) TransportToggleAction.PAUSE else TransportToggleAction.PLAY
    }

    /**
     * Detects when an active deck's volume stays muted or mismatched outside
     * any transition/fade, leaving playback silently advancing the timeline.
     */
    fun shouldRestoreMutedPlayerVolume(
        isCasting: Boolean,
        isPlaying: Boolean,
        hotSwapActive: Boolean,
        inPlaceFadeActive: Boolean,
        isCrossfading: Boolean,
        isAutoMixBlending: Boolean,
        appVolume: Float,
        playerVolume: Float,
    ): Boolean = !isCasting &&
        isPlaying &&
        !hotSwapActive &&
        !inPlaceFadeActive &&
        !isCrossfading &&
        !isAutoMixBlending &&
        appVolume > 0.01f &&
        kotlin.math.abs(playerVolume - appVolume) > 1e-3f

    /** How long a playing deck may sit at exactly zero volume before the watchdog restores it. */
    const val ZERO_VOLUME_RESTORE_SUSTAIN_MS = 1_000L

    /**
     * Last-resort heal for a deck stranded at exactly zero volume: the flag-based
     * guard above stays blocked while any transition flag is stuck true after an
     * interrupted fade, which left downloaded tracks silently advancing the
     * timeline (and external play/pause doing nothing audible) until the next
     * transition cleared the flag. Keyed on actually-running fade jobs instead
     * of flags, and requiring the zero to be sustained, so a legitimate blend
     * start (incoming deck at zero for a few frames) is never fought.
     */
    fun shouldRestoreZeroedPlayerVolume(
        isCasting: Boolean,
        isPlaying: Boolean,
        fadeJobActive: Boolean,
        appVolume: Float,
        playerVolume: Float,
        sustainedZeroMs: Long,
    ): Boolean = !isCasting &&
        isPlaying &&
        !fadeJobActive &&
        appVolume > 0.01f &&
        playerVolume == 0f &&
        sustainedZeroMs >= ZERO_VOLUME_RESTORE_SUSTAIN_MS

    /**
     * Returns true when an advancing, unpaused stream produces no audible
     * audio downstream (dead direct endpoint, gated platform track, stalled
     * sink writes, or prolonged mid-track digital-zero PCM).
     */
    fun isMidTrackOutputInaudible(
        usbExclusiveActive: Boolean,
        internalDirectActive: Boolean,
        internalDirectAlive: Boolean,
        systemMusicActive: Boolean,
        sinkWriteStalled: Boolean,
        sinkDigitalSilenceMidTrack: Boolean,
        appVolume: Float,
        positionMs: Long,
        durationMs: Long,
    ): Boolean {
        if (usbExclusiveActive) return false
        if (internalDirectActive && !internalDirectAlive) return true
        if (!internalDirectActive && !systemMusicActive) return true
        if (sinkWriteStalled) return true
        if (appVolume >= 0.05f &&
            sinkDigitalSilenceMidTrack &&
            positionMs > 3_000L &&
            (durationMs <= 0L || positionMs < durationMs - 15_000L)
        ) {
            return true
        }
        return false
    }
}
