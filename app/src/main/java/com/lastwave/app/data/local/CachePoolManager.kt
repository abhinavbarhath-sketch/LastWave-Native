package com.lastwave.app.data.local

import android.content.Context
import android.os.StatFs
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

data class CacheStorageBreakdown(
    val pinnedOfflineBytes: Long,
    val rollingAudioCacheBytes: Long,
    val rollingLimitBytes: Long,
    val artworkCacheBytes: Long,
    val deviceFreeBytes: Long,
    val deviceTotalBytes: Long,
) {
    val totalAppCacheBytes: Long
        get() = pinnedOfflineBytes + rollingAudioCacheBytes + artworkCacheBytes
}

/**
 * Maintains strict separation between Pinned Offline storage ([NoopCacheEvictor],
 * never auto-evicted) and the Smart Rolling LRU Cache ([AdaptiveCacheEvictor]).
 */
@UnstableApi
@Singleton
class CachePoolManager @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val pinnedDir: File
        get() = File(context.filesDir, "pinned_offline_cache")

    @Volatile
    private var pinnedCache: SimpleCache? = null

    fun getOrCreatePinnedCache(): SimpleCache {
        pinnedCache?.let { return it }
        synchronized(this) {
            pinnedCache?.let { return it }
            pinnedDir.mkdirs()
            val dbProvider = StandaloneDatabaseProvider(context)
            return SimpleCache(pinnedDir, NoOpCacheEvictor(), dbProvider).also {
                pinnedCache = it
            }
        }
    }

    fun computeBreakdown(): CacheStorageBreakdown {
        val pinnedBytes = dirSizeBytes(pinnedDir)
        val rollingAudioBytes = dirSizeBytes(File(context.cacheDir, "player_cache"))
        val artworkBytes = dirSizeBytes(File(context.cacheDir, "image_cache"))
        val stat = runCatching { StatFs(context.filesDir.absolutePath) }.getOrNull()
        val freeBytes = stat?.availableBytes ?: 0L
        val totalBytes = stat?.totalBytes ?: 0L
        return CacheStorageBreakdown(
            pinnedOfflineBytes = pinnedBytes,
            rollingAudioCacheBytes = rollingAudioBytes,
            rollingLimitBytes = CacheStoragePolicy.totalLimitBytes(),
            artworkCacheBytes = artworkBytes,
            deviceFreeBytes = freeBytes,
            deviceTotalBytes = totalBytes,
        )
    }

    private fun dirSizeBytes(dir: File): Long {
        if (!dir.exists()) return 0L
        return dir.walkTopDown()
            .filter { it.isFile }
            .sumOf { it.length() }
    }
}
