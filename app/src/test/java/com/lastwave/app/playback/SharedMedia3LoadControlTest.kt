package com.lastwave.app.playback

import androidx.media3.common.util.UnstableApi
import com.google.common.truth.Truth.assertThat
import com.lastwave.app.data.local.StreamingExpansionConfig
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
class SharedMedia3LoadControlTest {

    @Test
    fun `disabled custom load control keeps baseline back buffer`() {
        val loadControl = SharedMedia3LoadControl.buildLoadControl(
            StreamingExpansionConfig.FACTORY_DEFAULT,
            isWifi = true,
        )
        assertThat(loadControl.backBufferDurationUs).isEqualTo(15_000_000L)
        assertThat(loadControl.retainBackBufferFromKeyframe()).isTrue()
    }

    @Test
    fun `enabled custom load control keeps baseline back buffer`() {
        val config = StreamingExpansionConfig.FACTORY_DEFAULT.copy(
            customLoadControlEnabled = true,
            minBufferMs = 10_000,
            maxBufferMs = 30_000,
            bufferForPlaybackMs = 1_000,
            bufferForPlaybackAfterRebufferMs = 2_500,
        )
        val loadControl = SharedMedia3LoadControl.buildLoadControl(config, isWifi = false)
        assertThat(loadControl.backBufferDurationUs).isEqualTo(15_000_000L)
        assertThat(loadControl.retainBackBufferFromKeyframe()).isTrue()
    }
}
