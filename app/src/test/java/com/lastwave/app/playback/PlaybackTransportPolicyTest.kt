package com.lastwave.app.playback

import android.support.v4.media.session.PlaybackStateCompat
import androidx.media3.common.Player
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class PlaybackTransportPolicyTest {

    @Test
    fun `audio focus loss on ended, empty, errored, or paused player never arms auto-resume`() {
        assertThat(
            PlaybackTransportPolicy.shouldAutoResumeAfterAudioFocus(
                stateIsPlaying = false,
                playerPlayWhenReady = true,
                playerHasItems = false,
                playbackState = Player.STATE_IDLE,
                hasError = false,
            ),
        ).isFalse()

        assertThat(
            PlaybackTransportPolicy.shouldAutoResumeAfterAudioFocus(
                stateIsPlaying = false,
                playerPlayWhenReady = true,
                playerHasItems = true,
                playbackState = Player.STATE_ENDED,
                hasError = false,
            ),
        ).isFalse()

        assertThat(
            PlaybackTransportPolicy.shouldAutoResumeAfterAudioFocus(
                stateIsPlaying = true,
                playerPlayWhenReady = true,
                playerHasItems = true,
                playbackState = Player.STATE_READY,
                hasError = true,
            ),
        ).isFalse()

        assertThat(
            PlaybackTransportPolicy.shouldAutoResumeAfterAudioFocus(
                stateIsPlaying = false,
                playerPlayWhenReady = false,
                playerHasItems = true,
                playbackState = Player.STATE_READY,
                hasError = false,
            ),
        ).isFalse()
    }

    @Test
    fun `audio focus loss while actively playing arms auto-resume`() {
        assertThat(
            PlaybackTransportPolicy.shouldAutoResumeAfterAudioFocus(
                stateIsPlaying = true,
                playerPlayWhenReady = true,
                playerHasItems = true,
                playbackState = Player.STATE_READY,
                hasError = false,
            ),
        ).isTrue()
    }

    @Test
    fun `natural track end never advances or restarts when paused`() {
        assertThat(
            PlaybackTransportPolicy.shouldHandleNaturalTrackEnd(
                playWhenReady = false,
                playbackState = Player.STATE_ENDED,
                hasActivePlayRequest = false,
                hasActiveSkipJob = false,
            ),
        ).isFalse()

        assertThat(
            PlaybackTransportPolicy.shouldHandleNaturalTrackEnd(
                playWhenReady = true,
                playbackState = Player.STATE_ENDED,
                hasActivePlayRequest = true,
                hasActiveSkipJob = false,
            ),
        ).isFalse()

        assertThat(
            PlaybackTransportPolicy.shouldHandleNaturalTrackEnd(
                playWhenReady = true,
                playbackState = Player.STATE_ENDED,
                hasActivePlayRequest = false,
                hasActiveSkipJob = false,
            ),
        ).isTrue()
    }

    @Test
    fun `appending to ended paused queue does not spontaneously start playback`() {
        assertThat(
            PlaybackTransportPolicy.shouldAutoPlayOnQueueAppend(
                wasEmpty = false,
                wasEnded = true,
                wasPlayWhenReady = false,
            ),
        ).isFalse()

        assertThat(
            PlaybackTransportPolicy.shouldAutoPlayOnQueueAppend(
                wasEmpty = true,
                wasEnded = false,
                wasPlayWhenReady = false,
            ),
        ).isTrue()
    }

    @Test
    fun `system playback state never reports buffering while paused`() {
        assertThat(
            PlaybackTransportPolicy.resolveSystemPlaybackState(
                hasTrack = true,
                isPlaying = false,
                isBuffering = true,
            ),
        ).isEqualTo(PlaybackStateCompat.STATE_PAUSED)

        assertThat(
            PlaybackTransportPolicy.resolveSystemPlaybackState(
                hasTrack = true,
                isPlaying = true,
                isBuffering = true,
            ),
        ).isEqualTo(PlaybackStateCompat.STATE_BUFFERING)

        assertThat(
            PlaybackTransportPolicy.resolveSystemPlaybackState(
                hasTrack = false,
                isPlaying = false,
                isBuffering = false,
            ),
        ).isEqualTo(PlaybackStateCompat.STATE_NONE)
    }

    @Test
    fun `toggle action pauses during buffering recovery instead of force-resuming`() {
        assertThat(
            PlaybackTransportPolicy.resolveToggleAction(
                isCasting = false,
                stateIsPlaying = true,
                stateIsBuffering = true,
                hasError = false,
                playRequestActive = false,
                recoveryJobActive = true,
                isPlayerActive = true,
                holdingUsb = false,
            ),
        ).isEqualTo(TransportToggleAction.PAUSE)

        assertThat(
            PlaybackTransportPolicy.resolveToggleAction(
                isCasting = false,
                stateIsPlaying = false,
                stateIsBuffering = false,
                hasError = false,
                playRequestActive = false,
                recoveryJobActive = false,
                isPlayerActive = false,
                holdingUsb = false,
            ),
        ).isEqualTo(TransportToggleAction.PLAY)

        assertThat(
            PlaybackTransportPolicy.resolveToggleAction(
                isCasting = false,
                stateIsPlaying = false,
                stateIsBuffering = false,
                hasError = true,
                playRequestActive = false,
                recoveryJobActive = false,
                isPlayerActive = false,
                holdingUsb = false,
            ),
        ).isEqualTo(TransportToggleAction.PLAY)
    }
}
