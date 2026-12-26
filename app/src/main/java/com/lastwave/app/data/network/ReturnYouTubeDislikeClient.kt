package com.lastwave.app.data.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class RydStats(
    val likes: Long,
    val dislikes: Long,
    val rating: Double,
    val viewCount: Long,
) {
    val likePercent: Int
        get() {
            val total = likes + dislikes
            return if (total > 0L) ((likes * 100.0) / total).toInt().coerceIn(0, 100) else 0
        }
}

/**
 * Tubular-inspired Return YouTube Dislike (RYD) API client.
 */
object ReturnYouTubeDislikeClient {
    private const val BASE_URL = "https://returnyoutubedislikeapi.com/votes"
    private val client = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(6, TimeUnit.SECONDS)
        .build()

    private val cache = ConcurrentHashMap<String, RydStats>()

    suspend fun fetchStats(videoId: String): RydStats? {
        if (videoId.isBlank()) return null
        cache[videoId]?.let { return it }

        return withContext(Dispatchers.IO) {
            runCatching {
                val url = "$BASE_URL?videoId=${URLEncoder.encode(videoId, "UTF-8")}"
                val req = Request.Builder().url(url).get().build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val body = resp.body?.string().orEmpty()
                    if (body.isBlank()) return@use null
                    val json = JSONObject(body)
                    RydStats(
                        likes = json.optLong("likes", 0L),
                        dislikes = json.optLong("dislikes", 0L),
                        rating = json.optDouble("rating", 0.0),
                        viewCount = json.optLong("viewCount", 0L),
                    )
                }
            }.getOrNull()?.also {
                if (cache.size > 128) cache.clear()
                cache[videoId] = it
            }
        }
    }
}
