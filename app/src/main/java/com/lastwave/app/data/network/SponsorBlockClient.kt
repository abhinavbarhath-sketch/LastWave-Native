package com.lastwave.app.data.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class SponsorSegment(
    val startMs: Long,
    val endMs: Long,
    val category: String,
)

/**
 * LibreTube-inspired SponsorBlock client targeting the public SponsorBlock API.
 * Caches fetched segments per videoId in memory to minimize requests.
 */
object SponsorBlockClient {
    private const val BASE_URL = "https://sponsor.ajay.app/api/skipSegments"
    private val client = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(6, TimeUnit.SECONDS)
        .build()

    private val cache = ConcurrentHashMap<String, List<SponsorSegment>>()

    suspend fun fetchSegments(videoId: String, categories: Set<String>): List<SponsorSegment> {
        if (videoId.isBlank() || categories.isEmpty()) return emptyList()
        val key = "$videoId|${categories.sorted().joinToString(",")}"
        cache[key]?.let { return it }

        return withContext(Dispatchers.IO) {
            runCatching {
                val catsJson = JSONArray(categories.toList()).toString()
                val url = "$BASE_URL?videoID=${URLEncoder.encode(videoId, "UTF-8")}" +
                    "&categories=${URLEncoder.encode(catsJson, "UTF-8")}"
                val req = Request.Builder().url(url).get().build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use emptyList()
                    val body = resp.body?.string().orEmpty()
                    if (body.isBlank()) return@use emptyList()
                    val arr = JSONArray(body)
                    val out = ArrayList<SponsorSegment>(arr.length())
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val seg = obj.optJSONArray("segment") ?: continue
                        if (seg.length() < 2) continue
                        val startMs = (seg.optDouble(0, 0.0) * 1000.0).toLong()
                        val endMs = (seg.optDouble(1, 0.0) * 1000.0).toLong()
                        if (endMs > startMs + 500L) {
                            out.add(SponsorSegment(startMs, endMs, obj.optString("category")))
                        }
                    }
                    out.sortedBy { it.startMs }
                }
            }.getOrDefault(emptyList()).also {
                if (cache.size > 128) cache.clear()
                cache[key] = it
            }
        }
    }

    fun skipTargetFor(segments: List<SponsorSegment>, positionMs: Long): Long? {
        for (seg in segments) {
            if (positionMs in seg.startMs until (seg.endMs - 300L)) {
                return seg.endMs
            }
        }
        return null
    }
}
