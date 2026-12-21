package com.lastwave.app.data.playlist

import com.lastwave.app.data.generate.GeneratedTrack
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.ByteArrayOutputStream
import java.net.URI
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.TimeUnit
import java.util.zip.Deflater
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Exports a LastWave playlist in NetherFlow's native share-link format
 * (`https://volodya-rua.github.io/NetherFlow/p/#...`) so it can be handed
 * directly to stock NetherFlow (`io.github.volodya_rua.netherflow`) via Android
 * `ACTION_SEND` or pasted into NetherFlow Search / Library Import.
 *
 * Inline links carry the deflated track payload after `#`. Because
 * NetherFlow's Android `SharingPlugin` truncates `EXTRA_TEXT` at 2000 chars,
 * longer playlists are AES-GCM encrypted and uploaded to NetherFlow's relay
 * (keeping the decryption key solely in the `#s.<id>.<key>` fragment) and fall
 * back to the full inline link if the relay is unreachable.
 */
class NetherFlowPlaylistExporter(
    private val okHttpClient: OkHttpClient,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val relayBaseUrl: String = NETHERFLOW_RELAY_BASE_URL,
) {
    sealed interface ExportResult {
        data class Ready(
            val url: String,
            val fitsAndroidShare: Boolean,
            val usedRelay: Boolean,
        ) : ExportResult

        data object Empty : ExportResult
    }

    suspend fun createShareLink(
        playlist: SavedPlaylist,
        allowRelay: Boolean = true,
    ): ExportResult {
        if (playlist.tracks.isEmpty()) {
            val remoteId = playlist.remotePlaylistId?.trim()?.removePrefix("VL")?.takeIf { it.isNotEmpty() }
            if (remoteId != null) {
                return ExportResult.Ready(
                    url = "https://music.youtube.com/playlist?list=$remoteId",
                    fitsAndroidShare = true,
                    usedRelay = false,
                )
            }
            return ExportResult.Empty
        }

        val inline = withContext(ioDispatcher) {
            buildInlineShareLink(playlist.title, playlist.tracks)
        } ?: return ExportResult.Empty
        if (inline.url.length <= ANDROID_SHARE_TEXT_MAX_CHARS || !allowRelay || inline.compressedBytes.size > RELAY_MAX_BYTES) {
            return ExportResult.Ready(
                url = inline.url,
                fitsAndroidShare = inline.url.length <= ANDROID_SHARE_TEXT_MAX_CHARS,
                usedRelay = false,
            )
        }

        val shortUrl = uploadShortLink(inline.compressedBytes)
        return if (shortUrl != null) {
            ExportResult.Ready(
                url = shortUrl,
                fitsAndroidShare = true,
                usedRelay = true,
            )
        } else {
            ExportResult.Ready(
                url = inline.url,
                fitsAndroidShare = false,
                usedRelay = false,
            )
        }
    }

    private suspend fun uploadShortLink(compressedBytes: ByteArray): String? = withContext(ioDispatcher) {
        val id = randomAlphanumeric(12)
        val rawKey = ByteArray(16).also(SECURE_RANDOM::nextBytes)
        val iv = ByteArray(12).also(SECURE_RANDOM::nextBytes)
        val delToken = base64UrlEncodeNoPadding(ByteArray(16).also(SECURE_RANDOM::nextBytes))
        val delHash = sha256Hex(delToken.toByteArray(Charsets.UTF_8))

        val cipherText = runCatching {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(rawKey, "AES"), GCMParameterSpec(128, iv))
            cipher.doFinal(compressedBytes)
        }.getOrNull() ?: return@withContext null

        val bodyBytes = ByteArray(iv.size + cipherText.size)
        System.arraycopy(iv, 0, bodyBytes, 0, iv.size)
        System.arraycopy(cipherText, 0, bodyBytes, iv.size, cipherText.size)

        val request = Request.Builder()
            .url("${relayBaseUrl.trimEnd('/')}/$id")
            .put(bodyBytes.toRequestBody(OCTET_STREAM_MEDIA_TYPE))
            .header("Content-Type", "application/octet-stream")
            .header("X-Delete-Hash", delHash)
            .build()

        val client = okHttpClient.newBuilder()
            .callTimeout(RELAY_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .build()

        try {
            client.newCall(request).execute().use { response ->
                if (response.code == 201) {
                    "${NETHERFLOW_SHARE_BASE_URL}s.$id.${base64UrlEncodeNoPadding(rawKey)}"
                } else {
                    null
                }
            }
        } catch (cancellation: CancellationException) {
            currentCoroutineContext().ensureActive()
            null
        } catch (_: Exception) {
            null
        }
    }

    internal data class InlineSharePayload(
        val url: String,
        val compressedBytes: ByteArray,
    )

    companion object {
        const val NETHERFLOW_PACKAGE = "io.github.volodya_rua.netherflow"
        const val NETHERFLOW_SHARE_BASE_URL = "https://volodya-rua.github.io/NetherFlow/p/#"
        const val NETHERFLOW_RELAY_BASE_URL = "https://netherflow-relay.netherflow.workers.dev/s/"
        const val ANDROID_SHARE_TEXT_MAX_CHARS = 2000
        const val RELAY_MAX_BYTES = 256 * 1024 - 64

        private const val RELAY_TIMEOUT_SECONDS = 8L
        private const val ALPHANUMERIC = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789"
        private const val BASE64_URL = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
        private val YT_ID_REGEX = Regex("^[A-Za-z0-9_-]{11}$")
        private val OCTET_STREAM_MEDIA_TYPE = "application/octet-stream".toMediaType()
        private val SECURE_RANDOM = SecureRandom()

        internal fun buildInlineShareLink(title: String, tracks: List<GeneratedTrack>): InlineSharePayload? {
            val json = buildPayloadJson(title, tracks) ?: return null
            val compressed = deflateRaw(json.toByteArray(Charsets.UTF_8))
            val url = NETHERFLOW_SHARE_BASE_URL + base64UrlEncodeNoPadding(compressed)
            return InlineSharePayload(url = url, compressedBytes = compressed)
        }

        internal fun buildPayloadJson(title: String, tracks: List<GeneratedTrack>): String? {
            val entries = tracks.mapNotNull { track ->
                val ytId = extractYoutubeVideoId(track.url).orEmpty()
                val name = track.name.trim().take(300)
                if (ytId.isEmpty() && name.isEmpty()) return@mapNotNull null
                val artist = track.artist.trim().take(300)
                val durationSec = ((track.durationMs ?: 0L).coerceAtLeast(0L) + 500L) / 1000L
                Triple(ytId, name, artist) to durationSec
            }
            if (entries.isEmpty()) return null

            val safeTitle = title.trim().ifBlank { "LastWave Playlist" }.take(80)
            return buildJsonObject {
                put("n", safeTitle)
                putJsonArray("t") {
                    for ((meta, durationSec) in entries) {
                        add(
                            buildJsonArray {
                                add(JsonPrimitive(meta.first))
                                add(JsonPrimitive(meta.second))
                                add(JsonPrimitive(meta.third))
                                add(JsonPrimitive(durationSec))
                            },
                        )
                    }
                }
            }.toString()
        }

        /** Pure JVM + Android safe YouTube video ID parser (never relies on android.net.Uri). */
        internal fun extractYoutubeVideoId(url: String): String? {
            val value = url.trim()
            if (value.isEmpty()) return null
            if (YT_ID_REGEX.matches(value)) return value

            val uri = runCatching { URI(value) }.getOrNull() ?: return null
            val host = uri.host?.lowercase() ?: return null
            val pathSegments = uri.rawPath.orEmpty().split('/').filter { it.isNotEmpty() }

            val candidate = when {
                host == "youtu.be" -> pathSegments.firstOrNull()
                host == "youtube.com" || host.endsWith(".youtube.com") -> {
                    queryParam(uri.rawQuery, "v")
                        ?: pathSegments.takeIf { it.firstOrNull() in setOf("embed", "shorts", "live") }?.getOrNull(1)
                }
                else -> null
            }
            return candidate?.takeIf(YT_ID_REGEX::matches)
        }

        private fun queryParam(rawQuery: String?, key: String): String? {
            if (rawQuery.isNullOrEmpty()) return null
            for (pair in rawQuery.split('&')) {
                val eq = pair.indexOf('=')
                if (eq > 0 && pair.substring(0, eq) == key) {
                    return pair.substring(eq + 1)
                }
            }
            return null
        }

        internal fun deflateRaw(input: ByteArray): ByteArray {
            val deflater = Deflater(Deflater.DEFAULT_COMPRESSION, true)
            return try {
                deflater.setInput(input)
                deflater.finish()
                val out = ByteArrayOutputStream(input.size)
                val buf = ByteArray(1024)
                while (!deflater.finished()) {
                    val count = deflater.deflate(buf)
                    if (count == 0 && deflater.needsInput()) break
                    out.write(buf, 0, count)
                }
                out.toByteArray()
            } finally {
                deflater.end()
            }
        }

        internal fun base64UrlEncodeNoPadding(bytes: ByteArray): String {
            if (bytes.isEmpty()) return ""
            val sb = StringBuilder(((bytes.size + 2) / 3) * 4)
            var i = 0
            while (i < bytes.size) {
                val b0 = bytes[i].toInt() and 0xFF
                val hasB1 = i + 1 < bytes.size
                val hasB2 = i + 2 < bytes.size
                val b1 = if (hasB1) bytes[i + 1].toInt() and 0xFF else 0
                val b2 = if (hasB2) bytes[i + 2].toInt() and 0xFF else 0

                sb.append(BASE64_URL[b0 ushr 2])
                sb.append(BASE64_URL[((b0 and 0x03) shl 4) or (b1 ushr 4)])
                if (hasB1) sb.append(BASE64_URL[((b1 and 0x0F) shl 2) or (b2 ushr 6)])
                if (hasB2) sb.append(BASE64_URL[b2 and 0x3F])
                i += 3
            }
            return sb.toString()
        }

        private fun randomAlphanumeric(length: Int): String = buildString(length) {
            repeat(length) {
                append(ALPHANUMERIC[SECURE_RANDOM.nextInt(ALPHANUMERIC.length)])
            }
        }

        private fun sha256Hex(bytes: ByteArray): String =
            MessageDigest.getInstance("SHA-256")
                .digest(bytes)
                .joinToString("") { "%02x".format(it) }
    }
}
