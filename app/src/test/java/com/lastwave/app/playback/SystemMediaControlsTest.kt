package com.lastwave.app.playback

import android.content.Intent
import android.view.KeyEvent
import android.support.v4.media.session.PlaybackStateCompat
import androidx.media3.common.Player
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], manifest = Config.NONE)
class SystemMediaControlsTest {

    @Test
    fun resolveMediaKeyCommand_mapsTransportKeyDownEvents() {
        assertThat(resolveMediaKeyCommand(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY)))
            .isEqualTo(MediaKeyCommand.PLAY)
        assertThat(resolveMediaKeyCommand(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PAUSE)))
            .isEqualTo(MediaKeyCommand.PAUSE)
        assertThat(resolveMediaKeyCommand(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_STOP)))
            .isEqualTo(MediaKeyCommand.PAUSE)
        assertThat(resolveMediaKeyCommand(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)))
            .isEqualTo(MediaKeyCommand.TOGGLE)
        assertThat(resolveMediaKeyCommand(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_HEADSETHOOK)))
            .isEqualTo(MediaKeyCommand.TOGGLE)
        assertThat(resolveMediaKeyCommand(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_NEXT)))
            .isEqualTo(MediaKeyCommand.NEXT)
        assertThat(resolveMediaKeyCommand(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PREVIOUS)))
            .isEqualTo(MediaKeyCommand.PREVIOUS)
        // Headset/assistant FF & RW must reach the session, not be swallowed.
        assertThat(resolveMediaKeyCommand(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD)))
            .isEqualTo(MediaKeyCommand.FAST_FORWARD)
        assertThat(resolveMediaKeyCommand(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_REWIND)))
            .isEqualTo(MediaKeyCommand.REWIND)
    }

    @Test
    fun resolveMediaKeyCommand_ignoresKeyUpAndRepeatsWhileStillMarkingMediaKeyHandled() {
        val upEvent = KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
        assertThat(resolveMediaKeyCommand(upEvent)).isNull()
        assertThat(isHandledMediaKeyCode(upEvent.keyCode)).isTrue()

        val repeatEvent = KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, 1)
        assertThat(resolveMediaKeyCommand(repeatEvent)).isNull()
        assertThat(isHandledMediaKeyCode(repeatEvent.keyCode)).isTrue()
    }

    @Test
    fun isHandledMediaKeyCode_doesNotSwallowVolumeKeys() {
        assertThat(isHandledMediaKeyCode(KeyEvent.KEYCODE_VOLUME_UP)).isFalse()
        assertThat(resolveMediaKeyCommand(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_UP))).isNull()
    }

    @Test
    fun legacyPlaybackActions_advertiseSeekAndStopToSystemUi() {
        // SystemUI/Bluetooth only render controls the compat session advertises.
        assertThat(legacyPlaybackActions and PlaybackStateCompat.ACTION_FAST_FORWARD).isNotEqualTo(0L)
        assertThat(legacyPlaybackActions and PlaybackStateCompat.ACTION_REWIND).isNotEqualTo(0L)
        assertThat(legacyPlaybackActions and PlaybackStateCompat.ACTION_PLAY_PAUSE).isNotEqualTo(0L)
        assertThat(legacyPlaybackActions and PlaybackStateCompat.ACTION_STOP).isNotEqualTo(0L)
    }

    @Test
    fun playbackSessionPlayerCommands_advertisesBackgroundTransportControls() {
        val commands = playbackSessionPlayerCommands(includeDeviceVolumeCommands = false)

        assertThat(commands.contains(Player.COMMAND_PLAY_PAUSE)).isTrue()
        assertThat(commands.contains(Player.COMMAND_PREPARE)).isTrue()
        assertThat(commands.contains(Player.COMMAND_STOP)).isTrue()
        assertThat(commands.contains(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM)).isTrue()
        assertThat(commands.contains(Player.COMMAND_SEEK_TO_MEDIA_ITEM)).isTrue()
        assertThat(commands.contains(Player.COMMAND_SEEK_TO_NEXT)).isTrue()
        assertThat(commands.contains(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)).isTrue()
        assertThat(commands.contains(Player.COMMAND_SEEK_TO_PREVIOUS)).isTrue()
        assertThat(commands.contains(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)).isTrue()
        assertThat(commands.contains(Player.COMMAND_SET_REPEAT_MODE)).isTrue()
        assertThat(commands.contains(Player.COMMAND_SET_SHUFFLE_MODE)).isTrue()
        assertThat(commands.contains(Player.COMMAND_SET_DEVICE_VOLUME_WITH_FLAGS)).isFalse()
        assertThat(commands.contains(Player.COMMAND_ADJUST_DEVICE_VOLUME_WITH_FLAGS)).isFalse()
    }

    @Test
    fun playbackSessionPlayerCommands_castingIncludesDeviceVolumeCommands() {
        val commands = playbackSessionPlayerCommands(includeDeviceVolumeCommands = true)

        assertThat(commands.contains(Player.COMMAND_SET_DEVICE_VOLUME_WITH_FLAGS)).isTrue()
        assertThat(commands.contains(Player.COMMAND_ADJUST_DEVICE_VOLUME_WITH_FLAGS)).isTrue()
    }

    @Test
    fun extractMediaKeyEvent_readsParcelableExtraOnApi33() {
        val keyEvent = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PAUSE)
        val intent = Intent(Intent.ACTION_MEDIA_BUTTON).putExtra(Intent.EXTRA_KEY_EVENT, keyEvent)

        val extracted = extractMediaKeyEvent(intent)
        assertThat(extracted?.keyCode).isEqualTo(KeyEvent.KEYCODE_MEDIA_PAUSE)
        assertThat(extracted?.action).isEqualTo(KeyEvent.ACTION_DOWN)
        assertThat(extractMediaKeyEvent(Intent(Intent.ACTION_MEDIA_BUTTON))).isNull()
    }
}
