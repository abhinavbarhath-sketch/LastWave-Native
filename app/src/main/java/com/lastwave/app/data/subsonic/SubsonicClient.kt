package com.lastwave.app.data.subsonic

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.TimeUnit

data class SubsonicAuth(
    val serverUrl: String,
    val username: String,
    val token: String,
    val salt: String,
)

data class SubsonicTrack(
    val id: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationSec: Int,
    val coverArtId: String?,
    val suffix: String,
    val bitRate: Int,
)

/**
 * Tempo-inspired OpenSubsonic / Subsonic / Navidrome REST client (v1.16.1).
 * Uses salted MD5 token auth (`t=md5(password+salt)&s=salt`) so plaintext passwords are never stored.
 */
object SubsonicClient {
    private const val API_VERSION = "1.16.1"
    private const val CLIENT_NAME = "LastWave"

    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .build()

    fun buildAuth(serverUrl: String, username: String, password: String): SubsonicAuth {
        val bytes = ByteArray(8)
        SecureRandom().nextBytes(bytes)
        val salt = bytes.joinToString("") { "%02x".format(it) }
        val md5 = MessageDigest.getInstance("MD5")
            .digest((password + salt).toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        return SubsonicAuth(
            serverUrl = serverUrl.trim().trimEnd('/'),
            username = username.trim(),
            token = md5,
            salt = salt,
        )
    }

    private fun baseUrl(auth: SubsonicAuth, endpoint: String): String =
        "${auth.serverUrl}/rest/$endpoint.view" +
            "?u=${enc(auth.username)}" +
            "&t=${enc(auth.token)}" +
            "&s=${enc(auth.salt)}" +
            "&v=$API_VERSION&c=$CLIENT_NAME&f=json"

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")

    fun streamUrl(auth: SubsonicAuth, songId: String): String =
        "${baseUrl(auth, "stream")}&id=${enc(songId)}"

    fun coverArtUrl(auth: SubsonicAuth, coverArtId: String, size: Int = 512): String =
        "${baseUrl(auth, "getCoverArt")}&id=${enc(coverArtId)}&size=$size"

    suspend fun ping(auth: SubsonicAuth): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder().url(baseUrl(auth, "ping")).get().build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("HTTP ${resp.code}")
                val root = JSONObject(resp.body?.string().orEmpty()).getJSONObject("subsonic-response")
                if (root.optString("status") != "ok") {
                    val err = root.optJSONObject("error")?.optString("message") ?: "Auth failed"
                    error(err)
                }
                val type = root.optString("type", "Subsonic")
                val version = root.optString("serverVersion", root.optString("version", ""))
                "$type $version".trim()
            }
        }
    }

    suspend fun searchSongs(auth: SubsonicAuth, query: String, count: Int = 25): List<SubsonicTrack> =
        withContext(Dispatchers.IO) {
            runCatching {
                val url = "${baseUrl(auth, "search3")}&query=${enc(query)}&songCount=$count&albumCount=0&artistCount=0"
                val req = Request.Builder().url(url).get().build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use emptyList()
                    val root = JSONObject(resp.body?.string().orEmpty()).optJSONObject("subsonic-response")
                        ?: return@use emptyList()
                    val arr = root.optJSONObject("searchResult3")?.optJSONArray("song")
                        ?: return@use emptyList()
                    val out = ArrayList<SubsonicTrack>(arr.length())
                    for (i in 0 until arr.length()) {
                        val s = arr.optJSONObject(i) ?: continue
                        out.add(
                            SubsonicTrack(
                                id = s.optString("id"),
                                title = s.optString("title", "Unknown"),
                                artist = s.optString("artist", "Unknown Artist"),
                                album = s.optString("album", ""),
                                durationSec = s.optInt("duration", 0),
                                coverArtId = s.optString("coverArt").takeIf { it.isNotBlank() },
                                suffix = s.optString("suffix", ""),
                                bitRate = s.optInt("bitRate", 0),
                            ),
                        )
                    }
                    out
                }
            }.getOrDefault(emptyList())
        }

    suspend fun setStarred(auth: SubsonicAuth, songId: String, starred: Boolean): Boolean =
        withContext(Dispatchers.IO) {
            runCatching {
                val ep = if (starred) "star" else "unstar"
                val req = Request.Builder().url("${baseUrl(auth, ep)}&id=${enc(songId)}").get().build()
                client.newCall(req).execute().use { it.isSuccessful }
            }.getOrDefault(false)
        }
}
