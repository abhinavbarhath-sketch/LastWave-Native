package com.lastwave.app.data.local

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class ExpansionConfigTest {

    @Test
    fun `factory defaults preserve baseline opt-in behavior`() {
        val streaming = StreamingExpansionConfig.FACTORY_DEFAULT
        assertThat(streaming.networkTierProfilesEnabled).isFalse()
        assertThat(streaming.routeQualityCeilingEnabled).isFalse()
        assertThat(streaming.waterfallEnabled).isFalse()
        assertThat(streaming.antiStallSteppingEnabled).isFalse()
        assertThat(streaming.customLoadControlEnabled).isFalse()
        assertThat(streaming.preloadNextNCount).isEqualTo(0)
        assertThat(streaming.proxyEnabled).isFalse()
        assertThat(streaming.autoSyncEnabled).isFalse()
        assertThat(streaming.autoUpgradeLossyToFlacOnWifi).isFalse()

        val ui = ExtraUiConfig.FACTORY_DEFAULT
        assertThat(ui.listBackgroundMode).isEqualTo(ListBackgroundMode.NONE)
        assertThat(ui.showFavoritePlaylistsSection).isFalse()
        assertThat(ui.customLockscreenPlayerEnabled).isFalse()
        assertThat(ui.actionSlotsEnabled).isFalse()
        assertThat(ui.artworkShapeMask).isEqualTo(ArtworkShapeMask.DEFAULT)
        assertThat(ui.entityVisualOverridesEnabled).isFalse()
        assertThat(ui.activeTrackIndicator).isEqualTo(ActiveTrackIndicator.NONE)
        assertThat(ui.highContrastFocusRingsEnabled).isFalse()
    }

    @Test
    fun `decodeStreamingConfig clamps out-of-range numbers and handles corrupt json`() {
        val corrupt = decodeStreamingConfig("{not valid json")
        assertThat(corrupt).isEqualTo(StreamingExpansionConfig.FACTORY_DEFAULT)

        val outOfBounds = decodeStreamingConfig(
            """
            {
              "preloadNextNCount": 99,
              "maxConcurrentDownloads": 0,
              "minBufferMs": 100,
              "maxBufferMs": 999999,
              "proxyPort": 99999,
              "rollingCacheLimitMb": 50
            }
            """.trimIndent(),
        )
        assertThat(outOfBounds.preloadNextNCount).isEqualTo(5)
        assertThat(outOfBounds.maxConcurrentDownloads).isEqualTo(1)
        assertThat(outOfBounds.minBufferMs).isEqualTo(2_500)
        assertThat(outOfBounds.maxBufferMs).isEqualTo(180_000)
        assertThat(outOfBounds.proxyPort).isEqualTo(65535)
        assertThat(outOfBounds.rollingCacheLimitMb).isEqualTo(CacheStoragePolicy.MIN_LIMIT_MB)
    }

    @Test
    fun `decodeExtraUiConfig enforces 6-slot cap and Auto surface slicing`() {
        val allSlots = PlayerActionSlot.entries
        val cfg = ExtraUiConfig(actionSlots = allSlots).clamped()
        assertThat(cfg.actionSlots).hasSize(ExtraUiConfig.MAX_ACTION_SLOTS)
        assertThat(cfg.slotsForSurface(ExtraUiConfig.ANDROID_AUTO_MAX_CUSTOM_SLOTS))
            .hasSize(ExtraUiConfig.ANDROID_AUTO_MAX_CUSTOM_SLOTS)
    }
}
