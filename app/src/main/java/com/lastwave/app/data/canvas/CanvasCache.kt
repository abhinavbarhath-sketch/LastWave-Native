package com.lastwave.app.data.canvas

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.common.C
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Disk cache for canvas clips — looping video clips played over cover art.
 *
 * A 5-second clip behind a 4-minute track loops ~50 times. Without caching,
 * ExoPlayer consumes each buffer and re-requests bytes from the network at position 0,
 * causing 50 downloads of the same file.
 *
 * Wrapping the upstream in [CacheDataSource] ensures only the first loop reaches the network;
 * all subsequent loops and re-plays stream directly from disk. The cache lives in
 * app files rather than the disposable cache directory, so a previously viewed
 * live background remains available while offline.
 */
@OptIn(UnstableApi::class)
object CanvasCache {

    private const val CACHE_LIMIT_BYTES = 150L * 1024 * 1024 // 150 MB

    @Volatile
    private var cache: SimpleCache? = null

    /**
     * Initializes the cache directory and database provider once per process.
     */
    @Synchronized
    fun init(context: Context) {
        if (cache != null) return
        // Canvas is an offline companion to downloaded/previously viewed music.
        // Keep it outside cacheDir so Android's cache cleanup does not remove it.
        val cacheDir = File(context.filesDir, "canvas")
        val evictor = LeastRecentlyUsedCacheEvictor(CACHE_LIMIT_BYTES)
        val dbProvider = StandaloneDatabaseProvider(context)
        cache = SimpleCache(cacheDir, evictor, dbProvider)
    }

    /**
     * Wraps an [upstream] DataSource.Factory in a caching data source.
     */
    fun dataSourceFactory(context: Context, upstream: DataSource.Factory): DataSource.Factory {
        init(context)
        val activeCache = cache ?: return upstream
        return CacheDataSource.Factory()
            .setCache(activeCache)
            .setUpstreamDataSourceFactory(upstream)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
    }

    /** Downloads a motion-art clip into the same persistent cache used by the player. */
    suspend fun prefetch(context: Context, url: String) = withContext(Dispatchers.IO) {
        if (url.isBlank()) return@withContext
        val upstream = DefaultDataSource.Factory(
            context,
            DefaultHttpDataSource.Factory().setUserAgent(CANVAS_UA).setAllowCrossProtocolRedirects(true),
        )
        val source = dataSourceFactory(context, upstream).createDataSource()
        try {
            source.open(DataSpec(android.net.Uri.parse(url)))
            val buffer = ByteArray(32 * 1024)
            while (source.read(buffer, 0, buffer.size) != C.RESULT_END_OF_INPUT) Unit
        } finally {
            runCatching { source.close() }
        }
    }
}
