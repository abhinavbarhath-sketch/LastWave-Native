package com.lastwave.app.data.mornye

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Pure parsing for music links coming from Mornye (and other apps): URL
 * classification for Tidal / Deezer / Qobuz / Apple Music / Amazon, plus the
 * public metadata payloads used to resolve them to LastWave tracks.
 *
 * Everything here is side-effect free so it can be unit-tested on the JVM.
 * Networking lives in LinkPlaybackResolver.
 */

enum class ExternalSource { TIDAL, DEEZER, QOBUZ, APPLE, AMAZON }

enum class ExternalKind { TRACK, ALBUM }

data class ExternalLink(
    val source: ExternalSource,
    val kind: ExternalKind,
    val id: String,
)

data class ExternalTrackMeta(
    val title: String,
    val artist: String = "",
    val album: String? = null,
    val durationMs: Long? = null,
    val artworkUrl: String? = null,
)

data class ExternalAlbumMeta(
    val title: String,
    val artist: String = "",
    val artworkUrl: String? = null,
    val tracks: List<ExternalTrackMeta> = emptyList(),
)

object ExternalMusicLinkParser {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /**
     * Public web token Tidal's web player sends. Mornye's tidal-web extension
     * ships the same value as its default `publicToken` setting
     * (mornyeapp/Mornye-Extension `sources/tidal-web/manifest.json`).
     */
    const val TIDAL_PUBLIC_TOKEN = "CzET4vdadNUFQ5JU"

    private val TIDAL_HOSTS = setOf("tidal.com", "www.tidal.com", "listen.tidal.com")
    private val DEEZER_HOSTS = setOf("deezer.com", "www.deezer.com")
    private val QOBUZ_HOSTS = setOf("open.qobuz.com", "play.qobuz.com", "www.qobuz.com")
    private val APPLE_HOSTS = setOf("music.apple.com")
    private val AMAZON_HOSTS = setOf(
        "music.amazon.com", "music.amazon.co.uk", "music.amazon.de", "music.amazon.fr",
        "music.amazon.it", "music.amazon.es", "music.amazon.in", "music.amazon.co.jp",
        "music.amazon.com.au", "music.amazon.com.br", "music.amazon.co", "music.amazon.com.mx",
        "music.amazon.ca",
    )

    fun classify(rawUrl: String): ExternalLink? {
        val url = rawUrl.trim()
        val lower = url.lowercase()
        val host = Regex("""^https?://([^/?#]+)""").find(lower)?.groupValues?.get(1)?.substringAfter('@').orEmpty()
        val path = Regex("""^https?://[^/]+([^?#]*)""").find(lower)?.groupValues?.get(1).orEmpty()
        val segments = path.split('/').filter { it.isNotBlank() }

        // Tidal: /track/{id}, /album/{id}, /browse/track/{id}, /browse/album/{id}
        if (host in TIDAL_HOSTS) {
            val kindIndex = segments.indexOfFirst { it == "track" || it == "album" }
            if (kindIndex >= 0) {
                val id = segments.getOrNull(kindIndex + 1)?.takeIf { it.isNotBlank() } ?: return null
                val kind = if (segments[kindIndex] == "album") ExternalKind.ALBUM else ExternalKind.TRACK
                return ExternalLink(ExternalSource.TIDAL, kind, id)
            }
            return null
        }

        // Deezer: /track/{id}, /album/{id}, optionally /{locale}/track/{id}
        if (host in DEEZER_HOSTS) {
            val kindIndex = segments.indexOfFirst { it == "track" || it == "album" }
            if (kindIndex >= 0) {
                val id = segments.getOrNull(kindIndex + 1)?.takeIf { it.isNotBlank() } ?: return null
                val kind = if (segments[kindIndex] == "album") ExternalKind.ALBUM else ExternalKind.TRACK
                return ExternalLink(ExternalSource.DEEZER, kind, id)
            }
            return null
        }

        // Qobuz: /track/{id}, /album/{id} (www.qobuz.com may nest under a locale)
        if (host in QOBUZ_HOSTS) {
            val kindIndex = segments.indexOfFirst { it == "track" || it == "album" }
            if (kindIndex >= 0) {
                val id = segments.getOrNull(kindIndex + 1)?.takeIf { it.isNotBlank() } ?: return null
                val kind = if (segments[kindIndex] == "album") ExternalKind.ALBUM else ExternalKind.TRACK
                return ExternalLink(ExternalSource.QOBUZ, kind, id)
            }
            return null
        }

        // Apple Music: /{cc}/album/{slug}/{id}, /album/{id}, /song/{slug}/{id};
        // an album URL carrying ?i={trackId} is a track link.
        if (host in APPLE_HOSTS) {
            queryParam(url, "i")?.takeIf { it.isNotBlank() }?.let { trackId ->
                return ExternalLink(ExternalSource.APPLE, ExternalKind.TRACK, trackId)
            }
            val kindIndex = segments.indexOfFirst { it == "album" || it == "song" }
            if (kindIndex < 0) return null
            val id = segments.lastOrNull()?.takeIf { it.all(Char::isDigit) } ?: return null
            val kind = if (segments[kindIndex] == "song") ExternalKind.TRACK else ExternalKind.ALBUM
            return ExternalLink(ExternalSource.APPLE, kind, id)
        }

        // Amazon: /albums/{asin}, /albums/{asin}/tracks/{asin} (track),
        // /tracks/{asin}, or ?trackAsin={asin} on an album link.
        if (host in AMAZON_HOSTS) {
            val tracksIndex = segments.indexOf("tracks")
            if (tracksIndex >= 0) {
                val id = segments.getOrNull(tracksIndex + 1)?.takeIf { it.isNotBlank() }
                if (id != null) return ExternalLink(ExternalSource.AMAZON, ExternalKind.TRACK, id)
            }
            queryParam(url, "trackAsin")?.takeIf { it.isNotBlank() }?.let { trackAsin ->
                return ExternalLink(ExternalSource.AMAZON, ExternalKind.TRACK, trackAsin)
            }
            val albumsIndex = segments.indexOf("albums")
            if (albumsIndex >= 0) {
                val id = segments.getOrNull(albumsIndex + 1)?.takeIf { it.isNotBlank() }
                if (id != null) return ExternalLink(ExternalSource.AMAZON, ExternalKind.ALBUM, id)
            }
            return null
        }

        return null
    }

    fun deezerTrackUrl(id: String): String = "https://api.deezer.com/track/$id"
    fun deezerAlbumUrl(id: String): String = "https://api.deezer.com/album/$id"
    fun tidalTrackUrl(id: String, countryCode: String = "US"): String =
        "https://listen.tidal.com/v1/tracks/$id?countryCode=$countryCode"
    fun tidalAlbumTracksUrl(id: String, countryCode: String = "US"): String =
        "https://listen.tidal.com/v1/albums/$id/tracks?countryCode=$countryCode&limit=100"
    fun tidalAlbumUrl(id: String, countryCode: String = "US"): String =
        "https://listen.tidal.com/v1/albums/$id?countryCode=$countryCode"
    fun appleLookupUrl(id: String, album: Boolean): String =
        if (album) "https://itunes.apple.com/lookup?id=$id&entity=song&limit=200"
        else "https://itunes.apple.com/lookup?id=$id"

    // --- Metadata payload parsing (public APIs, no account needed) ---

    fun parseDeezerTrack(body: String): ExternalTrackMeta? {
        val root = parseObject(body) ?: return null
        val title = root.str("title") ?: return null
        val album = root["album"] as? JsonObject
        return ExternalTrackMeta(
            title = title,
            artist = (root["artist"] as? JsonObject)?.str("name").orEmpty(),
            album = album?.str("title"),
            durationMs = root.longSeconds("duration")?.times(1_000L),
            artworkUrl = album?.str("cover_xl") ?: album?.str("cover_big"),
        )
    }

    fun parseDeezerAlbum(body: String): ExternalAlbumMeta? {
        val root = parseObject(body) ?: return null
        val title = root.str("title") ?: return null
        val albumArtist = (root["artist"] as? JsonObject)?.str("name").orEmpty()
        val tracks = runCatching {
            (root["tracks"] as? JsonObject)?.get("data")?.jsonArray.orEmpty()
        }.getOrDefault(emptyList()).mapNotNull { element ->
            val track = element as? JsonObject ?: return@mapNotNull null
            val trackTitle = track.str("title") ?: return@mapNotNull null
            ExternalTrackMeta(
                title = trackTitle,
                artist = (track["artist"] as? JsonObject)?.str("name")?.takeIf { it.isNotBlank() } ?: albumArtist,
                album = title,
                durationMs = track.longSeconds("duration")?.times(1_000L),
                artworkUrl = root.str("cover_xl") ?: root.str("cover_big"),
            )
        }
        return ExternalAlbumMeta(
            title = title,
            artist = albumArtist,
            artworkUrl = root.str("cover_xl") ?: root.str("cover_big"),
            tracks = tracks,
        )
    }

    fun parseTidalTrack(body: String): ExternalTrackMeta? {
        val root = parseObject(body) ?: return null
        return tidalTrackMeta(root)
    }

    fun parseTidalAlbumTracks(body: String, albumTitle: String, albumArtist: String, artworkUrl: String?): List<ExternalTrackMeta> {
        val root = parseObject(body) ?: return emptyList()
        val items = runCatching { root["items"]?.jsonArray }.getOrNull() ?: return emptyList()
        return items.mapNotNull { element ->
            val track = element as? JsonObject ?: return@mapNotNull null
            tidalTrackMeta(track)?.copy(
                album = albumTitle,
                artworkUrl = trackArtwork(track) ?: artworkUrl,
            )
        }
    }

    fun parseTidalAlbum(body: String): ExternalAlbumMeta? {
        val root = parseObject(body) ?: return null
        val title = root.str("title") ?: return null
        return ExternalAlbumMeta(
            title = title,
            artist = tidalArtists(root),
            artworkUrl = tidalCoverUrl(root.str("cover")),
        )
    }

    fun parseAppleTrack(body: String): ExternalTrackMeta? {
        val results = appleResults(body)
        val track = results.firstOrNull { it.str("wrapperType") == "track" } ?: results.firstOrNull() ?: return null
        return appleTrackMeta(track)
    }

    fun parseAppleAlbum(body: String): ExternalAlbumMeta? {
        val results = appleResults(body)
        val collection = results.firstOrNull { it.str("wrapperType") == "collection" } ?: return null
        val title = collection.str("collectionName") ?: return null
        val tracks = results
            .filter { it.str("wrapperType") == "track" }
            .sortedWith(compareBy({ it.intValue("discNumber") ?: 1 }, { it.intValue("trackNumber") ?: Int.MAX_VALUE }))
            .mapNotNull { appleTrackMeta(it) }
        return ExternalAlbumMeta(
            title = title,
            artist = collection.str("artistName").orEmpty(),
            artworkUrl = appleArtwork(collection),
            tracks = tracks,
        )
    }

    /** OpenGraph fallback for stores without a usable public API (Qobuz, Amazon). */
    fun parseOpenGraph(html: String): ExternalTrackMeta? {
        val ogTitle = openGraphValue(html, "og:title")?.let(::decodeHtmlEntities)?.trim()
        val ogDescription = openGraphValue(html, "og:description")?.let(::decodeHtmlEntities)?.trim()
        val ogImage = openGraphValue(html, "og:image")?.let(::decodeHtmlEntities)?.trim()
        val cleaned = ogTitle
            ?.replace(Regex("""\s*[-|·–—]\s*(Qobuz|Amazon Music|Apple Music|TIDAL|Deezer|Spotify)\s*$""", RegexOption.IGNORE_CASE), "")
            ?.trim()
            .orEmpty()
        if (cleaned.isBlank()) return null

        // "Song Title by Artist" (Amazon/Qobuz pages) or "Title - Artist".
        val byMatch = Regex("""^(.+?)\s+by\s+(.+)$""", RegexOption.IGNORE_CASE).find(cleaned)
        if (byMatch != null) {
            return ExternalTrackMeta(
                title = byMatch.groupValues[1].trim(),
                artist = byMatch.groupValues[2].trim(),
                artworkUrl = ogImage,
            )
        }
        val dashMatch = Regex("""^(.+?)\s*[-–—·|]\s*(.+)$""").find(cleaned)
        if (dashMatch != null) {
            return ExternalTrackMeta(
                title = dashMatch.groupValues[1].trim(),
                artist = dashMatch.groupValues[2].trim(),
                artworkUrl = ogImage,
            )
        }
        val descByMatch = ogDescription?.let { Regex("""^(.+?)\s+by\s+(.+)$""", RegexOption.IGNORE_CASE).find(it) }
        return ExternalTrackMeta(
            title = cleaned,
            artist = descByMatch?.groupValues?.getOrNull(2)?.trim().orEmpty(),
            artworkUrl = ogImage,
        )
    }

    // --- Internals ---

    private fun tidalTrackMeta(track: JsonObject): ExternalTrackMeta? {
        val title = track.str("title") ?: return null
        val album = track["album"] as? JsonObject
        return ExternalTrackMeta(
            title = title,
            artist = tidalArtists(track).ifBlank { album?.let { tidalArtists(it) }.orEmpty() },
            album = album?.str("title"),
            durationMs = track.longSeconds("duration")?.times(1_000L),
            artworkUrl = trackArtwork(track),
        )
    }

    private fun trackArtwork(track: JsonObject): String? {
        val album = track["album"] as? JsonObject ?: return null
        return tidalCoverUrl(album.str("cover"))
    }

    private fun tidalArtists(obj: JsonObject): String =
        runCatching {
            obj["artists"]?.jsonArray.orEmpty()
                .mapNotNull { (it as? JsonObject)?.str("name") }
                .joinToString(", ")
        }.getOrDefault("")

    /** Tidal cover ids are uuids served as `images/{g1}/{g2}/{g3}/{size}.jpg`. */
    private fun tidalCoverUrl(coverId: String?): String? {
        if (coverId.isNullOrBlank()) return null
        val parts = coverId.split('-')
        if (parts.size < 3) return null
        return "https://resources.tidal.com/images/${parts[0]}/${parts[1]}/${parts[2]}/640x640.jpg"
    }

    private fun appleResults(body: String): List<JsonObject> {
        val root = parseObject(body) ?: return emptyList()
        return runCatching {
            root["results"]?.jsonArray.orEmpty().mapNotNull { it as? JsonObject }
        }.getOrDefault(emptyList())
    }

    private fun appleTrackMeta(track: JsonObject): ExternalTrackMeta? {
        val title = track.str("trackName") ?: return null
        return ExternalTrackMeta(
            title = title,
            artist = track.str("artistName").orEmpty(),
            album = track.str("collectionName"),
            durationMs = track.longValue("trackTimeMillis"),
            artworkUrl = appleArtwork(track),
        )
    }

    private fun appleArtwork(obj: JsonObject): String? =
        obj.str("artworkUrl100")?.replace("100x100bb", "600x600bb")
            ?: obj.str("artworkUrl60")?.replace("60x60bb", "600x600bb")

    private fun openGraphValue(html: String, property: String): String? {
        val escaped = Regex.escape(property)
        val patterns = listOf(
            Regex("""<meta[^>]+property=["']$escaped["'][^>]*?content=["']([^"']+)["']""", RegexOption.IGNORE_CASE),
            Regex("""<meta[^>]+content=["']([^"']+)["'][^>]*?property=["']$escaped["']""", RegexOption.IGNORE_CASE),
            Regex("""<meta[^>]+name=["']$escaped["'][^>]*?content=["']([^"']+)["']""", RegexOption.IGNORE_CASE),
        )
        return patterns.firstNotNullOfOrNull { it.find(html)?.groupValues?.getOrNull(1) }
    }

    private fun decodeHtmlEntities(text: String): String =
        text.replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace(Regex("""&#x([0-9a-fA-F]+);""")) { match ->
                match.groupValues[1].toIntOrNull(16)?.let { runCatching { String(Character.toChars(it)) }.getOrNull() } ?: match.value
            }
            .replace(Regex("""&#(\d+);""")) { match ->
                match.groupValues[1].toIntOrNull()?.let { runCatching { String(Character.toChars(it)) }.getOrNull() } ?: match.value
            }

    private fun queryParam(url: String, name: String): String? {
        val query = url.substringAfter('?', "").substringBefore('#')
        if (query.isBlank()) return null
        return query.split('&').firstNotNullOfOrNull { part ->
            val key = part.substringBefore('=')
            if (key.equals(name, ignoreCase = true)) part.substringAfter('=', "") else null
        }?.let { runCatching { java.net.URLDecoder.decode(it, "UTF-8") }.getOrDefault(it) }
    }

    private fun parseObject(body: String): JsonObject? =
        runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()

    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonElement)?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }

    private fun JsonObject.longSeconds(key: String): Long? =
        (this[key] as? JsonElement)?.jsonPrimitive?.doubleOrNull?.toLong()

    private fun JsonObject.longValue(key: String): Long? =
        (this[key] as? JsonElement)?.jsonPrimitive?.doubleOrNull?.toLong()

    private fun JsonObject.intValue(key: String): Int? =
        (this[key] as? JsonElement)?.jsonPrimitive?.doubleOrNull?.toInt()
}
