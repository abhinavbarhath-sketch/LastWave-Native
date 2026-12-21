package com.lastwave.app.playback

import com.google.common.truth.Truth.assertThat
import com.lastwave.app.data.local.RoamingPolicy
import com.lastwave.app.data.local.StreamingExpansionConfig
import com.lastwave.app.data.lossless.LosslessMusicApi
import org.junit.Test

class NetworkTierProfileTest {

    @Test
    fun `classifyCapabilities distinguishes wifi, hotspot, 5g, 4g, roaming, offline`() {
        assertThat(
            NetworkTierClassifier.classifyCapabilities(false, true, false, true, true, 100_000),
        ).isEqualTo(NetworkTier.OFFLINE)

        assertThat(
            NetworkTierClassifier.classifyCapabilities(true, true, false, true, true, 100_000),
        ).isEqualTo(NetworkTier.WIFI)

        assertThat(
            NetworkTierClassifier.classifyCapabilities(true, true, false, false, true, 100_000),
        ).isEqualTo(NetworkTier.METERED_HOTSPOT)

        assertThat(
            NetworkTierClassifier.classifyCapabilities(true, false, true, false, false, 100_000),
        ).isEqualTo(NetworkTier.ROAMING)

        assertThat(
            NetworkTierClassifier.classifyCapabilities(true, false, true, false, true, 120_000),
        ).isEqualTo(NetworkTier.FIVE_G)

        assertThat(
            NetworkTierClassifier.classifyCapabilities(true, false, true, false, true, 25_000),
        ).isEqualTo(NetworkTier.FOUR_G)
    }

    @Test
    fun `resolveDecision honors roaming cached-only when enabled and falls back when disabled`() {
        val disabled = StreamingExpansionConfig(networkTierProfilesEnabled = false)
        val fallback = NetworkTierClassifier.resolveDecision(
            tier = NetworkTier.ROAMING,
            config = disabled,
            fallbackWifiQuality = 27,
            fallbackCellularQuality = 5,
        )
        assertThat(fallback.qualityTier).isEqualTo(5)
        assertThat(fallback.cachedOnly).isFalse()

        val enabled = StreamingExpansionConfig(
            networkTierProfilesEnabled = true,
            roamingPolicy = RoamingPolicy.CACHED_ONLY,
        )
        val roaming = NetworkTierClassifier.resolveDecision(
            tier = NetworkTier.ROAMING,
            config = enabled,
            fallbackWifiQuality = 27,
            fallbackCellularQuality = 5,
        )
        assertThat(roaming.cachedOnly).isTrue()
        assertThat(roaming.qualityTier).isEqualTo(LosslessMusicApi.QUALITY_DATA_SAVER)
    }
}
