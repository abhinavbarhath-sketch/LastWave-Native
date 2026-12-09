package com.lastwave.app.data.playlist

import com.google.common.truth.Truth.assertThat
import com.lastwave.app.data.generate.GeneratedTrack
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.Base64
import java.util.zip.Inflater
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

class NetherFlowPlaylistExporterTest {

    private fun inflateRaw(bytes: ByteArray): String {
        val inflater = Inflater(true)
        return try {
            inflater.setInput(bytes)
            val out = ByteArrayOutputStream()
            val buf = ByteArray(1024)
            while (!inflater.finished()) {
                val count = inflater.inflate(buf)
                if (count == 0 && inflater.needsInput()) break
                out.write(buf, 0, count)
            }
            out.toString(Charsets.UTF_8.name())
        } finally {
            inflater.end()
        }
    }

    private fun decodeBase64Url(s: String): ByteArray =
        Base64.getUrlDecoder().decode(s)

    private fun playlist(title: String, tracks: List<GeneratedTrack>, remoteId: String? = null) = SavedPlaylist(
        id = 1L,
        title = title,
        subtitle = "",
        mode = "custom",
        tracks = tracks,
        createdAtMillis = 0L,
        remotePlaylistId = remoteId,
    )

    @Test
    fun `extractYoutubeVideoId parses standard, shorts, youtu_be, bare ids and rejects non-youtube`() {
        assertThat(NetherFlowPlaylistExporter.extractYoutubeVideoId("https://music.youtube.com/watch?v=dQw4w9WgXcQ&list=RD1"))
            .isEqualTo("dQw4w9WgXcQ")
        assertThat(NetherFlowPlaylistExporter.extractYoutubeVideoId("https://youtu.be/abcdefghijk?si=123"))
            .isEqualTo("abcdefghijk")
        assertThat(NetherFlowPlaylistExporter.extractYoutubeVideoId("https://www.youtube.com/shorts/12345678901"))
            .isEqualTo("12345678901")
        assertThat(NetherFlowPlaylistExporter.extractYoutubeVideoId("lmnopqrstuv"))
            .isEqualTo("lmnopqrstuv")
        assertThat(NetherFlowPlaylistExporter.extractYoutubeVideoId("/storage/emulated/0/Music/song.flac"))
            .isNull()
        assertThat(NetherFlowPlaylistExporter.extractYoutubeVideoId("https://www.last.fm/music/Artist/_/Song"))
            .isNull()
    }

    @Test
    fun `inline share link encodes deflated NetherFlow JSON payload for small playlists`() = runTest {
        val tracks = listOf(
            GeneratedTrack(
                name = "Song One",
                artist = "Artist A",
                url = "https://music.youtube.com/watch?v=dQw4w9WgXcQ",
                durationMs = 213_400L,
            ),
            GeneratedTrack(
                name = "Local Or LastFm Song",
                artist = "Artist B",
                url = "/storage/emulated/0/Music/track.mp3",
                durationMs = 180_000L,
            ),
        )
        var relayCalled = false
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            relayCalled = true
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(500)
                .message("unexpected")
                .body("".toResponseBody("text/plain".toMediaType()))
                .build()
        }.build()

        val longTitle = "A".repeat(100)
        val result = NetherFlowPlaylistExporter(client).createShareLink(playlist(longTitle, tracks))
        assertThat(relayCalled).isFalse()
        assertThat(result).isInstanceOf(NetherFlowPlaylistExporter.ExportResult.Ready::class.java)

        val ready = result as NetherFlowPlaylistExporter.ExportResult.Ready
        assertThat(ready.fitsAndroidShare).isTrue()
        assertThat(ready.usedRelay).isFalse()
        assertThat(ready.url).startsWith(NetherFlowPlaylistExporter.NETHERFLOW_SHARE_BASE_URL)
        assertThat(ready.url).matches("^https://volodya-rua\\.github\\.io/NetherFlow/p/#[A-Za-z0-9_-]+$")

        val encoded = ready.url.substringAfter("#")
        val json = Json.parseToJsonElement(inflateRaw(decodeBase64Url(encoded))).jsonObject
        assertThat(json["n"]!!.jsonPrimitive.content).hasLength(80)
        val decodedTracks = json["t"]!!.jsonArray
        assertThat(decodedTracks).hasSize(2)

        val first = decodedTracks[0].jsonArray
        assertThat(first[0].jsonPrimitive.content).isEqualTo("dQw4w9WgXcQ")
        assertThat(first[1].jsonPrimitive.content).isEqualTo("Song One")
        assertThat(first[2].jsonPrimitive.content).isEqualTo("Artist A")
        assertThat(first[3].jsonPrimitive.int).isEqualTo(213)

        val second = decodedTracks[1].jsonArray
        assertThat(second[0].jsonPrimitive.content).isEmpty()
        assertThat(second[1].jsonPrimitive.content).isEqualTo("Local Or LastFm Song")
        assertThat(second[2].jsonPrimitive.content).isEqualTo("Artist B")
        assertThat(second[3].jsonPrimitive.int).isEqualTo(180)
    }

    private fun highEntropyTracks(count: Int): List<GeneratedTrack> {
        val md = MessageDigest.getInstance("SHA-256")
        return (1..count).map { i ->
            val digest = md.digest("track-seed-$i".toByteArray())
                .joinToString("") { "%02x".format(it) }
            GeneratedTrack(
                name = "Song ${digest.substring(0, 18)}",
                artist = "Artist ${digest.substring(18, 34)}",
                url = "https://music.youtube.com/watch?v=${digest.substring(0, 11)}",
                durationMs = 180_000L + i * 1000L,
            )
        }
    }

    @Test
    fun `large playlist encrypts AES-GCM payload to NetherFlow relay and returns short link`() = runTest {
        val tracks = highEntropyTracks(200)
        var uploadedBody: ByteArray? = null
        var deleteHashHeader: String? = null
        var uploadedUrl: String? = null

        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val req = chain.request()
            uploadedUrl = req.url.toString()
            deleteHashHeader = req.header("X-Delete-Hash")
            val buffer = Buffer()
            req.body!!.writeTo(buffer)
            uploadedBody = buffer.readByteArray()
            Response.Builder()
                .request(req)
                .protocol(Protocol.HTTP_1_1)
                .code(201)
                .message("Created")
                .body("".toResponseBody("text/plain".toMediaType()))
                .build()
        }.build()

        val result = NetherFlowPlaylistExporter(client).createShareLink(playlist("Big Mix", tracks))
        val ready = result as NetherFlowPlaylistExporter.ExportResult.Ready
        assertThat(ready.usedRelay).isTrue()
        assertThat(ready.fitsAndroidShare).isTrue()
        assertThat(ready.url).matches("^https://volodya-rua\\.github\\.io/NetherFlow/p/#s\\.[A-Za-z0-9]{12}\\.[A-Za-z0-9_-]{22}$")
        assertThat(ready.url.length).isLessThan(NetherFlowPlaylistExporter.ANDROID_SHARE_TEXT_MAX_CHARS)
        assertThat(deleteHashHeader).matches("^[0-9a-f]{64}$")

        val fragment = ready.url.substringAfter("#s.")
        val id = fragment.substringBefore(".")
        val keyB64 = fragment.substringAfter(".")
        assertThat(uploadedUrl).isEqualTo("${NetherFlowPlaylistExporter.NETHERFLOW_RELAY_BASE_URL}$id")

        val body = uploadedBody!!
        val iv = body.copyOfRange(0, 12)
        val cipherText = body.copyOfRange(12, body.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(decodeBase64Url(keyB64), "AES"), GCMParameterSpec(128, iv))
        val inflated = inflateRaw(cipher.doFinal(cipherText))
        val json = Json.parseToJsonElement(inflated).jsonObject
        assertThat(json["n"]!!.jsonPrimitive.content).isEqualTo("Big Mix")
        assertThat(json["t"]!!.jsonArray).hasSize(200)
    }

    @Test
    fun `large playlist falls back to full inline link when relay is unreachable`() = runTest {
        val tracks = highEntropyTracks(200)
        val failingClient = OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(503)
                .message("Unavailable")
                .body("".toResponseBody("text/plain".toMediaType()))
                .build()
        }.build()

        val result = NetherFlowPlaylistExporter(failingClient).createShareLink(playlist("Offline Big", tracks))
        val ready = result as NetherFlowPlaylistExporter.ExportResult.Ready
        assertThat(ready.usedRelay).isFalse()
        assertThat(ready.fitsAndroidShare).isFalse()
        assertThat(ready.url).startsWith(NetherFlowPlaylistExporter.NETHERFLOW_SHARE_BASE_URL)
        assertThat(ready.url.length).isGreaterThan(NetherFlowPlaylistExporter.ANDROID_SHARE_TEXT_MAX_CHARS)
    }

    @Test
    fun `empty playlist uses YouTube playlist link if remote or returns Empty`() = runTest {
        val client = OkHttpClient()
        val exporter = NetherFlowPlaylistExporter(client)

        val remoteOnly = exporter.createShareLink(playlist("Remote", emptyList(), remoteId = "VLPL12345"))
        val ready = remoteOnly as NetherFlowPlaylistExporter.ExportResult.Ready
        assertThat(ready.url).isEqualTo("https://music.youtube.com/playlist?list=PL12345")
        assertThat(ready.fitsAndroidShare).isTrue()

        val trulyEmpty = exporter.createShareLink(playlist("Empty", emptyList(), remoteId = null))
        assertThat(trulyEmpty).isEqualTo(NetherFlowPlaylistExporter.ExportResult.Empty)
    }
}
