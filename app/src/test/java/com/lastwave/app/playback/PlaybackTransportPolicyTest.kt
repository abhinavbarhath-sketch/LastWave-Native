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

    @Test
    fun `sustained zeroed player volume heals when no fade job is running`() {
        // Stranded at zero while playing, no fade actually running: heal even
        // though a stuck transition flag would block the flag-based guard.
        assertThat(
            PlaybackTransportPolicy.shouldRestoreZeroedPlayerVolume(
                isCasting = false,
                isPlaying = true,
                fadeJobActive = false,
                appVolume = 0.8f,
                playerVolume = 0f,
                sustainedZeroMs = 1_500L,
            ),
        ).isTrue()

        // A fade job is running (blend start / pause fade): never fight it.
        assertThat(
            PlaybackTransportPolicy.shouldRestoreZeroedPlayerVolume(
                isCasting = false,
                isPlaying = true,
                fadeJobActive = true,
                appVolume = 0.8f,
                playerVolume = 0f,
                sustainedZeroMs = 5_000L,
            ),
        ).isFalse()

        // Zero only just started (legitimate blend lead-in): wait for sustain.
        assertThat(
            PlaybackTransportPolicy.shouldRestoreZeroedPlayerVolume(
                isCasting = false,
                isPlaying = true,
                fadeJobActive = false,
                appVolume = 0.8f,
                playerVolume = 0f,
                sustainedZeroMs = 100L,
            ),
        ).isFalse()

        // Paused, casting, intentional mute, or not actually zero: never heal.
        assertThat(
            PlaybackTransportPolicy.shouldRestoreZeroedPlayerVolume(
                isCasting = false,
                isPlaying = false,
                fadeJobActive = false,
                appVolume = 0.8f,
                playerVolume = 0f,
                sustainedZeroMs = 5_000L,
            ),
        ).isFalse()
        assertThat(
            PlaybackTransportPolicy.shouldRestoreZeroedPlayerVolume(
                isCasting = true,
                isPlaying = true,
                fadeJobActive = false,
                appVolume = 0.8f,
                playerVolume = 0f,
                sustainedZeroMs = 5_000L,
            ),
        ).isFalse()
        assertThat(
            PlaybackTransportPolicy.shouldRestoreZeroedPlayerVolume(
                isCasting = false,
                isPlaying = true,
                fadeJobActive = false,
                appVolume = 0f,
                playerVolume = 0f,
                sustainedZeroMs = 5_000L,
            ),
        ).isFalse()
        assertThat(
            PlaybackTransportPolicy.shouldRestoreZeroedPlayerVolume(
                isCasting = false,
                isPlaying = true,
                fadeJobActive = false,
                appVolume = 0.8f,
                playerVolume = 0.4f,
                sustainedZeroMs = 5_000L,
            ),
        ).isFalse()
    }

    @Test
    fun `stranded zero player volume heals only outside transitions and intentional mute`() {
        assertThat(
            PlaybackTransportPolicy.shouldRestoreMutedPlayerVolume(
                isCasting = false,
                isPlaying = true,
                hotSwapActive = false,
                inPlaceFadeActive = false,
                isCrossfading = false,
                isAutoMixBlending = false,
                appVolume = 0.8f,
                playerVolume = 0f,
            ),
        ).isTrue()

        assertThat(
            PlaybackTransportPolicy.shouldRestoreMutedPlayerVolume(
                isCasting = false,
                isPlaying = true,
                hotSwapActive = true,
                inPlaceFadeActive = false,
                isCrossfading = false,
                isAutoMixBlending = false,
                appVolume = 0.8f,
                playerVolume = 0f,
            ),
        ).isFalse()

        assertThat(
            PlaybackTransportPolicy.shouldRestoreMutedPlayerVolume(
                isCasting = false,
                isPlaying = true,
                hotSwapActive = false,
                inPlaceFadeActive = true,
                isCrossfading = false,
                isAutoMixBlending = false,
                appVolume = 0.8f,
                playerVolume = 0f,
            ),
        ).isFalse()

        assertThat(
            PlaybackTransportPolicy.shouldRestoreMutedPlayerVolume(
                isCasting = false,
                isPlaying = true,
                hotSwapActive = false,
                inPlaceFadeActive = false,
                isCrossfading = false,
                isAutoMixBlending = false,
                appVolume = 0f,
                playerVolume = 0f,
            ),
        ).isFalse()
    }

    @Test
    fun `mid-track silence check catches dead direct output, write stall, and digital-zero PCM`() {
        assertThat(
            PlaybackTransportPolicy.isMidTrackOutputInaudible(
                usbExclusiveActive = false,
                internalDirectActive = true,
                internalDirectAlive = false,
                systemMusicActive = true,
                sinkWriteStalled = false,
                sinkDigitalSilenceMidTrack = false,
                appVolume = 1f,
                positionMs = 45_000L,
                durationMs = 180_000L,
            ),
        ).isTrue()

        assertThat(
            PlaybackTransportPolicy.isMidTrackOutputInaudible(
                usbExclusiveActive = false,
                internalDirectActive = false,
                internalDirectAlive = true,
                systemMusicActive = true,
                sinkWriteStalled = true,
                sinkDigitalSilenceMidTrack = false,
                appVolume = 1f,
                positionMs = 45_000L,
                durationMs = 180_000L,
            ),
        ).isTrue()

        assertThat(
            PlaybackTransportPolicy.isMidTrackOutputInaudible(
                usbExclusiveActive = false,
                internalDirectActive = false,
                internalDirectAlive = true,
                systemMusicActive = true,
                sinkWriteStalled = false,
                sinkDigitalSilenceMidTrack = true,
                appVolume = 0.9f,
                positionMs = 60_000L,
                durationMs = 180_000L,
            ),
        ).isTrue()

        // Trailing outro silence near song end is ignored
        assertThat(
            PlaybackTransportPolicy.isMidTrackOutputInaudible(
                usbExclusiveActive = false,
                internalDirectActive = false,
                internalDirectAlive = true,
                systemMusicActive = true,
                sinkWriteStalled = false,
                sinkDigitalSilenceMidTrack = true,
                appVolume = 0.9f,
                positionMs = 170_000L,
                durationMs = 180_000L,
            ),
        ).isFalse()

        // USB exclusive path stays bypassed
        assertThat(
            PlaybackTransportPolicy.isMidTrackOutputInaudible(
                usbExclusiveActive = true,
                internalDirectActive = false,
                internalDirectAlive = false,
                systemMusicActive = false,
                sinkWriteStalled = true,
                sinkDigitalSilenceMidTrack = true,
                appVolume = 1f,
                positionMs = 60_000L,
                durationMs = 180_000L,
            ),
        ).isFalse()
    }
}
