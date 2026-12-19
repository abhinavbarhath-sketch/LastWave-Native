package com.lastwave.app.playback

import android.content.Context
import android.os.Looper
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.cache.Cache
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.RenderersFactory
import androidx.media3.exoplayer.source.preload.DefaultPreloadManager
import androidx.media3.exoplayer.source.preload.TargetPreloadStatusControl
import com.lastwave.app.data.local.StreamingExpansionConfig

/**
 * Builds a bounded Media3 [DefaultLoadControl] from [StreamingExpansionConfig].
 * Memory allocator caps prevent OOM even if full-track Wi-Fi buffering is enabled.
 */
@UnstableApi
object SharedMedia3LoadControl {

    private const val MAX_WIFI_FULL_BUFFER_MS = 180_000
    private const val TARGET_BUFFER_BYTES_CAP = 48 * 1024 * 1024

    fun buildLoadControl(
        config: StreamingExpansionConfig,
        isWifi: Boolean,
    ): LoadControl {
        if (!config.customLoadControlEnabled) {
            // Same baseline back buffer as the app player: 15 s, retained
            // across keyframe seeks.
            return DefaultLoadControl.Builder()
                .setBackBuffer(15_000, true)
                .build()
        }
        val minMs = config.minBufferMs.coerceIn(2_500, 60_000)
        val maxMs = if (config.fullTrackBufferOnWifi && isWifi) {
            MAX_WIFI_FULL_BUFFER_MS
        } else {
            config.maxBufferMs.coerceIn(minMs, 180_000)
        }
        val playbackMs = config.bufferForPlaybackMs.coerceIn(500, minMs)
        val rebufferMs = config.bufferForPlaybackAfterRebufferMs.coerceIn(1_000, maxMs)

        return DefaultLoadControl.Builder()
            .setBufferDurationsMs(minMs, maxMs, playbackMs, rebufferMs)
            .setTargetBufferBytes(TARGET_BUFFER_BYTES_CAP)
            .setPrioritizeTimeOverSizeThresholds(true)
            // Match the baseline player's back buffer so enabling custom
            // windows changes forward buffering only, never seek-back reads.
            .setBackBuffer(15_000, true)
            .build()
    }

    /**
     * Instantiates [DefaultPreloadManager] and [ExoPlayer] from a single
     * [DefaultPreloadManager.Builder] so they share BandwidthMeter, LoadControl,
     * TrackSelector, and a single playback [Looper].
     */
    fun createSharedPreloadAndPlayer(
        context: Context,
        renderersFactory: RenderersFactory,
        loadControl: LoadControl,
        cache: Cache,
        playbackLooper: Looper,
        preloadWindowCount: Int,
        currentPlayingIndexProvider: () -> Int,
    ): Pair<DefaultPreloadManager, ExoPlayer> {
        val statusControl = SlidingWindowPreloadControl(
            windowSize = preloadWindowCount.coerceIn(0, 5),
            currentIndexProvider = currentPlayingIndexProvider,
        )
        val builder = DefaultPreloadManager.Builder(context, statusControl)
            .setRenderersFactory(renderersFactory)
            .setLoadControl(loadControl)
            .setCache(cache)
            .setPreloadLooper(playbackLooper)

        val player = builder.buildExoPlayer()
        val preloadManager = builder.build()
        return preloadManager to player
    }
}

@UnstableApi
internal class SlidingWindowPreloadControl(
    private val windowSize: Int,
    private val currentIndexProvider: () -> Int,
) : TargetPreloadStatusControl<Int, DefaultPreloadManager.PreloadStatus> {

    override fun getTargetPreloadStatus(rankingData: Int): DefaultPreloadManager.PreloadStatus {
        if (windowSize <= 0) return DefaultPreloadManager.PreloadStatus.PRELOAD_STATUS_NOT_PRELOADED
        val current = currentIndexProvider()
        val distance = rankingData - current
        return when {
            distance in 1..windowSize ->
                DefaultPreloadManager.PreloadStatus.specifiedRangeLoaded(PRELOAD_DURATION_MS)
            else -> DefaultPreloadManager.PreloadStatus.PRELOAD_STATUS_NOT_PRELOADED
        }
    }

    companion object {
        private const val PRELOAD_DURATION_MS = 12_000L
    }
}
