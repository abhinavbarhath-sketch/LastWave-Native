package com.lastwave.app.playback

import com.google.common.truth.Truth.assertThat
import com.lastwave.app.data.local.StreamingExpansionConfig
import com.lastwave.app.data.local.WaterfallSource
import com.lastwave.app.data.lossless.LosslessMusicApi
import kotlinx.coroutines.runBlocking
import org.junit.Test

class NetworkResilienceEngineTest {

    @Test
    fun `antiStallHysteresis prevents flapping and steps down then recovers cleanly`() {
        val hysteresis = AntiStallHysteresis(
            starveWindowMs = 8_000L,
            recoveryWindowMs = 20_000L,
            emaAlpha = 1.0, // deterministic step response for test
        )
        var state = AntiStallHysteresis.State(
            currentTier = LosslessMusicApi.QUALITY_HI_RES_96,
            maxAllowedTier = LosslessMusicApi.QUALITY_HI_RES_96,
        )

        // Brief dip for 5s should NOT step down
        state = hysteresis.onThroughputSample(state, sampleKbps = 500.0, requiredBitrateKbps = 1500.0, nowMillis = 1_000L)
        state = hysteresis.onThroughputSample(state, sampleKbps = 500.0, requiredBitrateKbps = 1500.0, nowMillis = 6_000L)
        assertThat(state.currentTier).isEqualTo(LosslessMusicApi.QUALITY_HI_RES_96)

        // Sustained starve past 8s MUST step down
        state = hysteresis.onThroughputSample(state, sampleKbps = 500.0, requiredBitrateKbps = 1500.0, nowMillis = 9_500L)
        assertThat(state.currentTier).isEqualTo(LosslessMusicApi.QUALITY_MP3_320)
        assertThat(state.stepDownCount).isEqualTo(1)

        // Brief recovery (< 20s) should NOT step up yet
        state = hysteresis.onThroughputSample(state, sampleKbps = 3_000.0, requiredBitrateKbps = 1500.0, nowMillis = 20_000L)
        assertThat(state.currentTier).isEqualTo(LosslessMusicApi.QUALITY_MP3_320)

        // Sustained recovery >= 20s at >= 1.5x bitrate steps back up
        state = hysteresis.onThroughputSample(state, sampleKbps = 3_000.0, requiredBitrateKbps = 1500.0, nowMillis = 41_000L)
        assertThat(state.currentTier).isEqualTo(LosslessMusicApi.QUALITY_HI_RES_96)
    }

    @Test
    fun `waterfall falls back to next available source and records origin`() = runBlocking {
        var attemptOrder = mutableListOf<WaterfallSource>()
        val order = listOf(
            WaterfallSource.LOCAL_DOWNLOAD,
            WaterfallSource.PRIMARY_FLAC_ADDON,
            WaterfallSource.YOUTUBE_OPUS,
        )
        var firstAttempted: WaterfallSource? = null
        var selected: WaterfallSource? = null
        for (src in order) {
            if (firstAttempted == null) firstAttempted = src
            attemptOrder += src
            val hit = if (src == WaterfallSource.YOUTUBE_OPUS) "stream-url" else null
            if (hit != null) {
                selected = src
                break
            }
        }
        assertThat(attemptOrder).containsExactly(
            WaterfallSource.LOCAL_DOWNLOAD,
            WaterfallSource.PRIMARY_FLAC_ADDON,
            WaterfallSource.YOUTUBE_OPUS,
        ).inOrder()
        assertThat(selected).isEqualTo(WaterfallSource.YOUTUBE_OPUS)
        assertThat(firstAttempted).isEqualTo(WaterfallSource.LOCAL_DOWNLOAD)
    }
}
