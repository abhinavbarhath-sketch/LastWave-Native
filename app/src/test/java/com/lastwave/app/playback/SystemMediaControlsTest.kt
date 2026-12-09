package com.lastwave.app.playback

import android.content.Intent
import android.view.KeyEvent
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
    fun extractMediaKeyEvent_readsParcelableExtraOnApi33() {
        val keyEvent = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PAUSE)
        val intent = Intent(Intent.ACTION_MEDIA_BUTTON).putExtra(Intent.EXTRA_KEY_EVENT, keyEvent)

        val extracted = extractMediaKeyEvent(intent)
        assertThat(extracted?.keyCode).isEqualTo(KeyEvent.KEYCODE_MEDIA_PAUSE)
        assertThat(extracted?.action).isEqualTo(KeyEvent.ACTION_DOWN)
        assertThat(extractMediaKeyEvent(Intent(Intent.ACTION_MEDIA_BUTTON))).isNull()
    }
}
