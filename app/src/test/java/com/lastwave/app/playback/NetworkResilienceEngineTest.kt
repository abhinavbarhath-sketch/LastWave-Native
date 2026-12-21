package com.lastwave.app.playback

import com.google.common.truth.Truth.assertThat
import com.lastwave.app.data.local.StreamingExpansionConfig
import com.lastwave.app.data.local.WaterfallSource
import com.lastwave.app.data.lossless.LosslessMusicApi
import io.mockk.mockk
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
    fun `executeWaterfall walks the configured chain and records the fallback origin`() = runBlocking {
        val engine = NetworkResilienceEngine(
            mockk(relaxed = true),
            ProxyCredentialStore(mockk(relaxed = true)),
        )
        val attempted = mutableListOf<WaterfallSource>()
        val order = StreamingExpansionConfig.DEFAULT_WATERFALL_ORDER

        val (streamUrl, attempt) = engine.executeWaterfall(order) { source ->
            attempted += source
            if (source == WaterfallSource.YOUTUBE_OPUS) "stream-url" else null
        }

        assertThat(attempted).containsExactlyElementsIn(order).inOrder()
        assertThat(streamUrl).isEqualTo("stream-url")
        assertThat(attempt.selectedSource).isEqualTo(WaterfallSource.YOUTUBE_OPUS)
        assertThat(attempt.fellBackFrom).isEqualTo(WaterfallSource.LOCAL_DOWNLOAD)
        assertThat(engine.diagnostics.value.activeSource).isEqualTo(WaterfallSource.YOUTUBE_OPUS)
    }

    @Test
    fun `route ceiling honors bit-perfect purity and opt-in ceiling`() {
        val engine = NetworkResilienceEngine(
            mockk(relaxed = true),
            ProxyCredentialStore(mockk(relaxed = true)),
        )
        val max = LosslessMusicApi.QUALITY_MAX_HI_RES
        val off = StreamingExpansionConfig.FACTORY_DEFAULT
        assertThat(engine.resolveRouteCeiling(AudioRouteKind.SPEAKER, off, isBitPerfectActive = true))
            .isEqualTo(max)
        assertThat(engine.resolveRouteCeiling(AudioRouteKind.SPEAKER, off, isBitPerfectActive = false))
            .isEqualTo(max)
        val on = off.copy(routeQualityCeilingEnabled = true, speakerMaxTier = 5)
        assertThat(engine.resolveRouteCeiling(AudioRouteKind.SPEAKER, on, isBitPerfectActive = true))
            .isEqualTo(5)
    }

    @Test
    fun `expansion caps only ever lower and nulls are no-ops`() {
        val max = LosslessMusicApi.QUALITY_MAX_HI_RES
        val mp3 = LosslessMusicApi.QUALITY_MP3_320
        val cd = LosslessMusicApi.QUALITY_CD_LOSSLESS

        // All features off: tier passes through untouched.
        assertThat(ExpansionQualityCaps.apply(max, null, null, null)).isEqualTo(max)
        // A cap above the base never raises it.
        assertThat(ExpansionQualityCaps.apply(mp3, max, null, null)).isEqualTo(mp3)
        // The tightest cap wins regardless of order.
        assertThat(ExpansionQualityCaps.apply(max, cd, mp3, null)).isEqualTo(mp3)
        assertThat(ExpansionQualityCaps.apply(max, null, mp3, cd)).isEqualTo(mp3)
        assertThat(ExpansionQualityCaps.apply(max, null, null, cd)).isEqualTo(cd)
    }
}
