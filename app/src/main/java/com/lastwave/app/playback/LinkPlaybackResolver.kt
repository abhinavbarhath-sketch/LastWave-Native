package com.lastwave.app.playback

import android.content.Intent
import android.net.Uri
import android.util.Log
import com.lastwave.app.data.generate.isLocalAudioPath
import com.lastwave.app.data.localmusic.LocalMusicLibrary
import com.lastwave.app.data.mornye.ExternalAlbumMeta
import com.lastwave.app.data.mornye.ExternalKind
import com.lastwave.app.data.mornye.ExternalMusicLinkParser
import com.lastwave.app.data.mornye.ExternalSource
import com.lastwave.app.data.mornye.ExternalTrackMeta
import com.lastwave.app.data.music.InnerTubeMusicApi
import com.lastwave.app.data.music.YouTubeMusicTrack
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import javax.inject.Inject
import javax.inject.Singleton

private const val TAG = "LinkPlaybackResolver"

/** Bound on per-track searches when queueing an external album link. */
private const val MAX_EXTERNAL_ALBUM_TRACKS = 25

@Singleton
class LinkPlaybackResolver @Inject constructor(
    private val musicPlayer: MusicPlayer,
    private val innerTube: InnerTubeMusicApi,
    private val http: OkHttpClient,
    private val localMusicLibrary: LocalMusicLibrary,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = Json { ignoreUnknownKeys = true }

    fun handleIntent(intent: Intent?): Boolean {
        if (intent == null) return false

        val action = intent.action
        val dataUri = intent.data ?: intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri
        val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)

        val rawTarget = when {
            action == Intent.ACTION_VIEW && dataUri != null -> dataUri.toString()
            action == Intent.ACTION_SEND && !sharedText.isNullOrBlank() -> extractUrlOrText(sharedText)
            dataUri != null -> dataUri.toString()
            else -> null
        } ?: return false

        scope.launch {
            resolveAndPlay(rawTarget)
        }
        return true
    }

    private fun extractUrlOrText(text: String): String {
        val trimmed = text.trim()
        val urlRegex = Regex("(https?://[^\\s]+)")
        val match = urlRegex.find(trimmed)
        return match?.value ?: trimmed
    }

    suspend fun resolveAndPlay(target: String) = withContext(Dispatchers.IO) {
        val clean = target.trim()
        Log.d(TAG, "Resolving incoming target for direct playback: $clean")

        try {
            when {
                // 0. Device-local audio files ("Open With" content:// or file://)
                isLocalAudioPath(clean) -> resolveLocalAudio(clean)

                // 1. YouTube & YouTube Music URLs
                isYouTubeUrl(clean) -> resolveYouTube(clean)

                // 2. Spotify URLs
                isSpotifyUrl(clean) -> resolveSpotify(clean)

                // 2b. Mornye-service URLs (Tidal/Deezer/Qobuz/Apple/Amazon),
                // e.g. a track shared out of Mornye back into LastWave.
                ExternalMusicLinkParser.classify(clean) != null -> resolveExternalLink(clean)

                // 3. Plain search query shared to app
                clean.isNotBlank() -> resolveGenericQuery(clean)

                else -> Unit
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            // Never eat cancellation — it would keep a cancelled resolve
            // "running" and mask structured shutdown.
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Failed to resolve link for playback: $clean", e)
        }
    }

    private suspend fun resolveLocalAudio(target: String) {
        val uri = if (target.startsWith("/")) Uri.fromFile(java.io.File(target)) else Uri.parse(target)
        val generated = localMusicLibrary.inspectAudioUri(uri)
        val playable = generated.toPlayableTrack()
        withContext(Dispatchers.Main) {
            musicPlayer.play(playable, sourceLabel = "Device Audio", startRadio = false)
        }
    }

    private fun isYouTubeUrl(url: String): Boolean {
        val lower = url.lowercase()
        return lower.contains("youtube.com") || lower.contains("youtu.be") || lower.contains("music.youtube")
    }

    private fun isSpotifyUrl(url: String): Boolean {
        val lower = url.lowercase()
        return lower.contains("spotify.com") || lower.contains("spotify.link")
    }

    private suspend fun resolveYouTube(url: String) {
        // A) Playlist URL
        if (url.contains("list=")) {
            val playlist = innerTube.fetchPlaylist(url)
            if (playlist != null && playlist.tracks.isNotEmpty()) {
                val playableList = playlist.tracks.map { it.toPlayable() }
                withContext(Dispatchers.Main) {
                    musicPlayer.playQueue(playableList, startIndex = 0, sourceLabel = playlist.title)
                }
                return
            }
        }

        // B) Direct Song / Video URL
        val videoId = extractYouTubeVideoId(url)
        if (!videoId.isNullOrBlank()) {
            val songDetails = innerTube.fetchSongDetails(videoId)
            val playable = if (songDetails != null) {
                songDetails.toPlayable()
            } else {
                val tracks = innerTube.searchSongs(videoId, limit = 1)
                val matched = tracks.firstOrNull { it.videoId == videoId }
                    ?: innerTube.searchSongs(url, limit = 1).firstOrNull()

                if (matched != null) {
                    matched.toPlayable()
                } else {
                    PlayableTrack(
                        title = "YouTube Stream",
                        artist = "YouTube Music",
                        artworkUrl = "https://i.ytimg.com/vi/$videoId/hqdefault.jpg",
                        videoId = videoId,
                    )
                }
            }

            withContext(Dispatchers.Main) {
                musicPlayer.play(playable, sourceLabel = "YouTube Music", startRadio = true)
            }
        }
    }

    private fun extractYouTubeVideoId(url: String): String? {
        val clean = url.trim()
        if (clean.contains("youtu.be/")) {
            return clean.substringAfter("youtu.be/").substringBefore('?').substringBefore('&').substringBefore('/')
        }
        if (clean.contains("v=")) {
            return clean.substringAfter("v=").substringBefore('&').substringBefore('#')
        }
        if (clean.contains("/watch/")) {
            return clean.substringAfter("/watch/").substringBefore('?').substringBefore('&')
        }
        if (clean.contains("/shorts/")) {
            return clean.substringAfter("/shorts/").substringBefore('?').substringBefore('&')
        }
        return null
    }

    private suspend fun resolveSpotify(url: String) {
        // Fetch metadata via Spotify's public oEmbed service
        val oembedUrl = "https://open.spotify.com/oembed?url=${Uri.encode(url)}"
        val request = Request.Builder()
            .url(oembedUrl)
            .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64)")
            .build()

        val response = runCatching { http.newCall(request).execute() }.getOrNull()
        // use{} guarantees the connection returns to the pool even when the
        // body is abandoned; without it a failed parse leaked the socket.
        val jsonString = response?.use { it.body?.string().orEmpty() } ?: ""

        var title = ""
        var artist = ""
        var artworkUrl: String? = null

        if (jsonString.isNotBlank()) {
            runCatching {
                val obj = json.parseToJsonElement(jsonString).jsonObject
                val rawTitle = obj["title"]?.jsonPrimitive?.content.orEmpty()
                artworkUrl = obj["thumbnail_url"]?.jsonPrimitive?.content

                if (rawTitle.contains(" - ")) {
                    title = rawTitle.substringBefore(" - ").trim()
                    artist = rawTitle.substringAfter(" - ").trim()
                } else if (rawTitle.contains(" by ")) {
                    title = rawTitle.substringBefore(" by ").trim()
                    artist = rawTitle.substringAfter(" by ").trim()
                } else {
                    title = rawTitle
                    artist = obj["author_name"]?.jsonPrimitive?.content.orEmpty()
                }
            }
        }

        if (title.isBlank()) {
            title = url.substringAfterLast('/').substringBefore('?')
        }

        // Match the song with exact high quality audio
        val match = runCatching { innerTube.findBestMatch(title, artist) }.getOrNull()
        val playable = if (match != null) {
            PlayableTrack(
                title = title.ifBlank { match.title },
                artist = artist.ifBlank { match.artist },
                album = match.album,
                artworkUrl = artworkUrl ?: match.artworkUrl,
                videoId = match.videoId,
                durationMs = match.durationSeconds?.takeIf { it > 0 }?.times(1_000L),
            )
        } else {
            PlayableTrack(
                title = title,
                artist = artist.ifBlank { "Spotify" },
                artworkUrl = artworkUrl,
            )
        }

        withContext(Dispatchers.Main) {
            musicPlayer.play(playable, sourceLabel = "Spotify Link", startRadio = true)
        }
    }

    private suspend fun resolveExternalLink(url: String) {
        val link = ExternalMusicLinkParser.classify(url) ?: return resolveGenericQuery(url)
        when (link.kind) {
            ExternalKind.TRACK -> {
                val meta = fetchExternalTrack(link) ?: fetchOpenGraphTrack(url)
                if (meta != null) {
                    playExternalTrack(meta, link.source)
                } else {
                    resolveGenericQuery(url)
                }
            }
            ExternalKind.ALBUM -> {
                val album = fetchExternalAlbum(link)
                if (album != null && album.tracks.isNotEmpty()) {
                    playExternalAlbum(album, link.source)
                } else {
                    val meta = fetchOpenGraphTrack(url)
                    if (meta != null) playExternalTrack(meta, link.source) else resolveGenericQuery(url)
                }
            }
        }
    }

    private suspend fun fetchExternalTrack(
        link: com.lastwave.app.data.mornye.ExternalLink,
    ): ExternalTrackMeta? {
        currentCoroutineContext().ensureActive()
        val body = when (link.source) {
            ExternalSource.TIDAL -> fetchText(
                ExternalMusicLinkParser.tidalTrackUrl(link.id),
                mapOf("X-Tidal-Token" to ExternalMusicLinkParser.TIDAL_PUBLIC_TOKEN),
            )
            ExternalSource.DEEZER -> fetchText(ExternalMusicLinkParser.deezerTrackUrl(link.id))
            ExternalSource.APPLE -> fetchText(ExternalMusicLinkParser.appleLookupUrl(link.id, album = false))
            ExternalSource.QOBUZ, ExternalSource.AMAZON -> null
        } ?: return null
        currentCoroutineContext().ensureActive()
        return when (link.source) {
            ExternalSource.TIDAL -> ExternalMusicLinkParser.parseTidalTrack(body)
            ExternalSource.DEEZER -> ExternalMusicLinkParser.parseDeezerTrack(body)
            ExternalSource.APPLE -> ExternalMusicLinkParser.parseAppleTrack(body)
            ExternalSource.QOBUZ, ExternalSource.AMAZON -> null
        }
    }

    private suspend fun fetchExternalAlbum(
        link: com.lastwave.app.data.mornye.ExternalLink,
    ): ExternalAlbumMeta? {
        currentCoroutineContext().ensureActive()
        return when (link.source) {
            ExternalSource.DEEZER -> fetchText(ExternalMusicLinkParser.deezerAlbumUrl(link.id))
                ?.let { ExternalMusicLinkParser.parseDeezerAlbum(it) }
            ExternalSource.APPLE -> fetchText(ExternalMusicLinkParser.appleLookupUrl(link.id, album = true))
                ?.let { ExternalMusicLinkParser.parseAppleAlbum(it) }
            ExternalSource.TIDAL -> {
                val albumBody = fetchText(
                    ExternalMusicLinkParser.tidalAlbumUrl(link.id),
                    mapOf("X-Tidal-Token" to ExternalMusicLinkParser.TIDAL_PUBLIC_TOKEN),
                ) ?: return null
                val album = ExternalMusicLinkParser.parseTidalAlbum(albumBody) ?: return null
                val tracksBody = fetchText(
                    ExternalMusicLinkParser.tidalAlbumTracksUrl(link.id),
                    mapOf("X-Tidal-Token" to ExternalMusicLinkParser.TIDAL_PUBLIC_TOKEN),
                )
                val tracks = tracksBody?.let {
                    ExternalMusicLinkParser.parseTidalAlbumTracks(it, album.title, album.artist, album.artworkUrl)
                }.orEmpty()
                album.copy(tracks = tracks)
            }
            ExternalSource.QOBUZ, ExternalSource.AMAZON -> null
        }
    }

    private suspend fun fetchOpenGraphTrack(url: String): ExternalTrackMeta? {
        currentCoroutineContext().ensureActive()
        val html = fetchText(url) ?: return null
        currentCoroutineContext().ensureActive()
        return ExternalMusicLinkParser.parseOpenGraph(html)
    }

    private suspend fun fetchText(url: String, headers: Map<String, String> = emptyMap()): String? {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64)")
            .apply { headers.forEach { (name, value) -> header(name, value) } }
            .build()
        return try {
            http.newCall(request).execute().use { response ->
                if (response.isSuccessful) response.body?.string() else null
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "External metadata fetch failed for $url: ${e.javaClass.simpleName}")
            null
        }
    }

    private suspend fun matchExternalTrack(meta: ExternalTrackMeta): PlayableTrack {
        val match = try {
            if (meta.artist.isNotBlank()) {
                innerTube.findBestMatch(meta.title, meta.artist)
            } else {
                innerTube.searchSongs(meta.title, limit = 1).firstOrNull()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "External match failed for '${meta.title}': ${e.javaClass.simpleName}")
            null
        }
        return PlayableTrack(
            title = meta.title.ifBlank { match?.title.orEmpty() },
            artist = meta.artist.ifBlank { match?.artist.orEmpty() },
            album = meta.album ?: match?.album,
            artworkUrl = meta.artworkUrl ?: match?.artworkUrl,
            videoId = match?.videoId,
            durationMs = meta.durationMs ?: match?.durationSeconds?.takeIf { it > 0 }?.times(1_000L),
        )
    }

    private fun externalSourceLabel(source: ExternalSource): String = when (source) {
        ExternalSource.TIDAL -> "TIDAL Link"
        ExternalSource.DEEZER -> "Deezer Link"
        ExternalSource.QOBUZ -> "Qobuz Link"
        ExternalSource.APPLE -> "Apple Music Link"
        ExternalSource.AMAZON -> "Amazon Music Link"
    }

    private suspend fun playExternalTrack(meta: ExternalTrackMeta, source: ExternalSource) {
        val playable = matchExternalTrack(meta)
        withContext(Dispatchers.Main) {
            musicPlayer.play(playable, sourceLabel = externalSourceLabel(source), startRadio = true)
        }
    }

    private suspend fun playExternalAlbum(album: ExternalAlbumMeta, source: ExternalSource) {
        val playables = album.tracks.take(MAX_EXTERNAL_ALBUM_TRACKS).mapNotNull { meta ->
            currentCoroutineContext().ensureActive()
            val playable = matchExternalTrack(meta)
            playable.takeIf { !it.videoId.isNullOrBlank() }
        }
        if (playables.isEmpty()) {
            Log.w(TAG, "External album '${album.title}' resolved no playable tracks")
            return
        }
        withContext(Dispatchers.Main) {
            musicPlayer.playQueue(playables, startIndex = 0, sourceLabel = album.title.ifBlank { externalSourceLabel(source) })
        }
    }

    private suspend fun resolveGenericQuery(query: String) {
        val tracks = innerTube.searchSongs(query, limit = 1)
        val first = tracks.firstOrNull() ?: return
        withContext(Dispatchers.Main) {
            musicPlayer.play(first.toPlayable(), sourceLabel = "Shared Song", startRadio = true)
        }
    }

    private fun YouTubeMusicTrack.toPlayable(): PlayableTrack = PlayableTrack(
        title = title,
        artist = artist,
        album = album,
        artworkUrl = artworkUrl,
        videoId = videoId,
        durationMs = durationSeconds?.takeIf { it > 0 }?.times(1_000L),
    )
}
