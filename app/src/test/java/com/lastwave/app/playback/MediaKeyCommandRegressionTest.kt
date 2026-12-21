package com.lastwave.app.playback

import android.support.v4.media.session.PlaybackStateCompat
import android.view.KeyEvent
import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** Pure-JVM checks for the transport surface SystemUI/headsets/assistants drive. */
class MediaKeyCommandRegressionTest {

    @Test
    fun allPlayTransportKeysMapToCommands() {
        assertThat(resolveMediaKeyCommand(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY, 0))
            .isEqualTo(MediaKeyCommand.PLAY)
        assertThat(resolveMediaKeyCommand(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PAUSE, 0))
            .isEqualTo(MediaKeyCommand.PAUSE)
        assertThat(resolveMediaKeyCommand(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, 0))
            .isEqualTo(MediaKeyCommand.TOGGLE)
        assertThat(resolveMediaKeyCommand(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_HEADSETHOOK, 0))
            .isEqualTo(MediaKeyCommand.TOGGLE)
        assertThat(resolveMediaKeyCommand(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_NEXT, 0))
            .isEqualTo(MediaKeyCommand.NEXT)
        assertThat(resolveMediaKeyCommand(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PREVIOUS, 0))
            .isEqualTo(MediaKeyCommand.PREVIOUS)
        assertThat(resolveMediaKeyCommand(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, 0))
            .isEqualTo(MediaKeyCommand.FAST_FORWARD)
        assertThat(resolveMediaKeyCommand(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_REWIND, 0))
            .isEqualTo(MediaKeyCommand.REWIND)
    }

    @Test
    fun keyUpAndRepeatsAreIgnoredButStillOwned() {
        assertThat(resolveMediaKeyCommand(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, 0))
            .isNull()
        assertThat(isHandledMediaKeyCode(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)).isTrue()
        assertThat(resolveMediaKeyCommand(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, 1))
            .isNull()
        // Volume keys must stay with the system even while music plays.
        assertThat(isHandledMediaKeyCode(KeyEvent.KEYCODE_VOLUME_UP)).isFalse()
        assertThat(resolveMediaKeyCommand(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_UP, 0))
            .isNull()
    }

    @Test
    fun legacySessionAdvertisesEveryTransportAction() {
        // SystemUI and Bluetooth only show controls the compat session advertises.
        val required = listOf(
            PlaybackStateCompat.ACTION_PLAY,
            PlaybackStateCompat.ACTION_PAUSE,
            PlaybackStateCompat.ACTION_PLAY_PAUSE,
            PlaybackStateCompat.ACTION_STOP,
            PlaybackStateCompat.ACTION_SEEK_TO,
            PlaybackStateCompat.ACTION_SKIP_TO_NEXT,
            PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS,
            PlaybackStateCompat.ACTION_SKIP_TO_QUEUE_ITEM,
            PlaybackStateCompat.ACTION_PLAY_FROM_SEARCH,
            PlaybackStateCompat.ACTION_PLAY_FROM_MEDIA_ID,
            PlaybackStateCompat.ACTION_FAST_FORWARD,
            PlaybackStateCompat.ACTION_REWIND,
        )
        required.forEach { action ->
            assertThat(legacyPlaybackActions and action).isNotEqualTo(0L)
        }
    }
}
