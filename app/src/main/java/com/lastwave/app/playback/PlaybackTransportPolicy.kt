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
}
