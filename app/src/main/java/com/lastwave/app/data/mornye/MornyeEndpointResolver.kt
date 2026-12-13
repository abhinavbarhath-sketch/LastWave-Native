package com.lastwave.app.data.mornye

import android.content.Context
import android.util.Log
import com.lastwave.app.data.local.SettingsPreferences
import com.lastwave.app.data.lossless.LosslessAudioStream
import com.lastwave.app.data.lossless.LosslessMusicApi
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Pure parsing for the Mornye-extension-compatible download endpoints:
 *  - Tidal via a self-hosted [hifi-api](https://github.com/binimum/hifi-api)
 *    mirror (`GET /track/?id=…&quality=…`), as used by Mornye's tidal-web
 *    extension `customEndpoint` setting.
 *  - Qobuz via a self-hosted [qobuz-rest-api](https://github.com/BartolomeoRusso9/qobuz-rest-api)
 *    server (`GET /download-url/{id}?quality=…`), as used by Mornye's
 *    qobuz-web extension `customEndpoint` setting.
 *
 * Search uses the same public metadata APIs the extensions use (Tidal web
 * search with the public web token; Qobuz public search with the widget app
 * id). Tidal also works built-in with no server configured: the download
 * manifest is minted directly via Tidal's public playback-info endpoint
 * (PREVIEW assets rejected). Qobuz minting needs the user's own endpoint
 * server because URL signing happens server-side. Everything here is
 * side-effect free for unit tests.
 */
enum class MornyeEndpointProvider { TIDAL, QOBUZ }

data class EndpointCandidate(
    val provider: MornyeEndpointProvider,
    val id: String,
    val title: String,
    val artist: String,
    val album: String? = null,
    val durationMs: Long? = null,
    val bitDepth: Int? = null,
)

data class EndpointStream(
    val url: String,
    val isManifest: Boolean,
    val bitDepth: Int? = null,
    val sampleRateHz: Double? = null,
)

object MornyeEndpointParser {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /** Tidal hifi-api quality ids (Mornye tidal-web `normalizeDownloadQuality`). */
    fun tidalQualityParam(preferredQuality: Int): String? = when (preferredQuality) {
        LosslessMusicApi.QUALITY_DOLBY_ATMOS -> "DOLBY_ATMOS"
        LosslessMusicApi.QUALITY_MAX_HI_RES, LosslessMusicApi.QUALITY_HI_RES_96 -> "HI_RES_LOSSLESS"
        LosslessMusicApi.QUALITY_CD_LOSSLESS -> "LOSSLESS"
        LosslessMusicApi.QUALITY_MP3_320 -> "HIGH"
        LosslessMusicApi.QUALITY_DATA_SAVER -> "LOW"
        else -> null
    }

    /** Qobuz custom-endpoint quality ids (Mornye qobuz-web `mapCustomEndpointQuality`). */
    fun qobuzQualityParam(preferredQuality: Int): String? = when (preferredQuality) {
        LosslessMusicApi.QUALITY_MAX_HI_RES -> "hi96"
        LosslessMusicApi.QUALITY_HI_RES_96 -> "hi24"
        LosslessMusicApi.QUALITY_CD_LOSSLESS -> "flac"
        else -> null
    }

    fun parseTidalSearch(body: String): List<EndpointCandidate> {
        val root = parseObject(body) ?: return emptyList()
        val items = runCatching { root["items"]?.jsonArray }.getOrNull() ?: return emptyList()
        return items.mapNotNull { element ->
            val track = element as? JsonObject ?: return@mapNotNull null
            val id = track.str("id") ?: return@mapNotNull null
            val title = track.str("title") ?: return@mapNotNull null
            val artists = runCatching {
                track["artists"]?.jsonArray.orEmpty()
                    .mapNotNull { (it as? JsonObject)?.str("name") }
            }.getOrDefault(emptyList())
            val artist = artists.joinToString(", ")
                .ifBlank { (track["artist"] as? JsonObject)?.str("name").orEmpty() }
            val album = track["album"] as? JsonObject
            EndpointCandidate(
                provider = MornyeEndpointProvider.TIDAL,
                id = id,
                title = title,
                artist = artist,
                album = album?.str("title"),
                durationMs = track.longValue("duration")?.times(1_000L),
                bitDepth = when (track.str("audioQuality")?.uppercase()) {
                    "HI_RES", "MASTER" -> 24
                    "LOSSLESS" -> 16
                    else -> null
                },
            )
        }
    }

    fun parseQobuzSearch(body: String): List<EndpointCandidate> {
        val root = parseObject(body) ?: return emptyList()
        val items = runCatching {
            (root["tracks"] as? JsonObject)?.get("items")?.jsonArray
        }.getOrNull() ?: return emptyList()
        return items.mapNotNull { element ->
            val track = element as? JsonObject ?: return@mapNotNull null
            val id = track.str("id") ?: return@mapNotNull null
            val title = track.str("title") ?: return@mapNotNull null
            val album = track["album"] as? JsonObject
            val artist = track.str("performer")
                ?: (track["performer"] as? JsonObject)?.str("name")
                ?: album?.let { albumArtist(it) }
                ?: runCatching {
                    track["artists"]?.jsonArray.orEmpty()
                        .mapNotNull { (it as? JsonObject)?.str("name") }
                        .joinToString(", ")
                        .ifBlank { null }
                }.getOrNull()
                ?: ""
            EndpointCandidate(
                provider = MornyeEndpointProvider.QOBUZ,
                id = id,
                title = title,
                artist = artist,
                album = album?.str("title"),
                durationMs = track.longValue("duration")?.times(1_000L),
                bitDepth = track.intValue("maximum_bit_depth")?.takeIf { it > 0 }
                    ?: track.intValue("bit_depth")?.takeIf { it > 0 },
            )
        }
    }

    private fun albumArtist(album: JsonObject): String? =
        (album["artist"] as? JsonObject)?.str("name")
            ?: runCatching {
                album["artists"]?.jsonArray.orEmpty()
                    .mapNotNull { (it as? JsonObject)?.str("name") }
                    .joinToString(", ")
                    .ifBlank { null }
            }.getOrNull()

    /**
     * hifi-api mirror payloads (Mornye tidal-web `fetchMirrorDownloadInfo`):
     * a JSON array with `OriginalTrackUrl` entries (direct file), or
     * `{data: {manifest, ...}}` DASH manifest payloads. PREVIEW assets and
     * payloads without a usable manifest yield null.
     */
    fun parseTidalMirror(body: String): EndpointStream? {
        val root = runCatching { json.parseToJsonElement(body) }.getOrNull() ?: return null
        if (root is kotlinx.serialization.json.JsonArray) {
            for (entry in root) {
                val direct = (entry as? JsonObject)
                    ?.str("OriginalTrackUrl")
                    ?.trim()
                    ?.takeIf { it.isNotBlank() }
                if (direct != null) {
                    return EndpointStream(url = direct, isManifest = false)
                }
            }
            return null
        }
        val obj = root as? JsonObject ?: return null
        val data = obj["data"] as? JsonObject ?: return null
        if (data.str("assetPresentation").equals("PREVIEW", ignoreCase = true)) return null
        val manifest = extractManifestString(data["manifest"]) ?: return null
        return EndpointStream(
            url = manifest,
            isManifest = true,
            bitDepth = data.intValue("bitDepth")?.takeIf { it > 0 },
            sampleRateHz = data.longValue("sampleRate")?.toDouble()?.takeIf { it > 0 },
        )
    }

    /**
     * Built-in Tidal `playbackinfo` payload (the same mint hifi-api mirrors
     * perform server-side): `{manifest: {manifest: "<base64 DASH>", ...}}`.
     * PREVIEW assets are rejected so a built-in download can never silently
     * store a watermark preview.
     */
    fun parseTidalPlaybackInfo(body: String): EndpointStream? {
        val root = parseObject(body) ?: return null
        if (root.str("assetPresentation").equals("PREVIEW", ignoreCase = true)) return null
        val manifestObj = root["manifest"] as? JsonObject ?: return null
        val manifestStr = manifestObj.str("manifest") ?: return null
        val url = extractManifestString(JsonPrimitive(manifestStr)) ?: return null
        return EndpointStream(
            url = url,
            isManifest = true,
            bitDepth = root.intValue("bitDepth")?.takeIf { it > 0 },
            sampleRateHz = root.longValue("sampleRate")?.toDouble()?.takeIf { it > 0 },
        )
    }

    private fun extractManifestString(element: JsonElement?): String? {
        if (element == null) return null
        if (element is JsonPrimitive) {
            val text = element.contentOrNull?.trim()?.takeIf { it.isNotBlank() } ?: return null
            return when {
                text.startsWith("http", ignoreCase = true) -> text
                text.contains("<MPD") -> text
                text.startsWith("data:", ignoreCase = true) -> text
                // Bare base64 DASH manifest (hifi-api returns these): wrap it
                // so the download pipeline parses it like addon manifests.
                text.length > 100 && text.all { it.isLetterOrDigit() || it == '+' || it == '/' || it == '=' || it == '\n' } ->
                    "data:application/dash+xml;base64," + text.replace("\n", "")
                else -> null
            }
        }
        if (element is JsonObject) {
            for (key in listOf("manifest", "url", "manifestUrl", "mpdUrl", "dashUrl", "href")) {
                extractManifestString(element[key])?.let { return it }
            }
            runCatching { element["manifests"]?.jsonArray }.getOrNull()?.forEach { child ->
                extractManifestString(child)?.let { return it }
            }
            return null
        }
        if (element is kotlinx.serialization.json.JsonArray) {
            for (child in element) extractManifestString(child)?.let { return it }
        }
        return null
    }

    /** qobuz-rest-api payloads (Mornye qobuz-web `parseDownloadInfo`). */
    fun parseQobuzDownloadInfo(body: String): EndpointStream? {
        val root = parseObject(body) ?: return null
        if (!root.str("error").isNullOrBlank() || !root.str("detail").isNullOrBlank()) return null
        if ((root["success"] as? JsonPrimitive)?.contentOrNull == "false") return null
        val nested = root["data"] as? JsonObject
        val url = listOfNotNull(
            root.str("download_url"), root.str("url"), root.str("link"),
            nested?.str("download_url"), nested?.str("url"), nested?.str("link"),
        ).firstOrNull()?.takeIf { it.isNotBlank() } ?: return null
        val bitDepth = root.intValue("bit_depth") ?: nested?.intValue("bit_depth")
        var sampleRate = (root.longValue("sampling_rate") ?: nested?.longValue("sampling_rate"))?.toDouble()
        if (sampleRate != null && sampleRate in 1.0..999.0) sampleRate *= 1000.0
        return EndpointStream(
            url = url,
            isManifest = false,
            bitDepth = bitDepth?.takeIf { it > 0 },
            sampleRateHz = sampleRate?.takeIf { it > 0 },
        )
    }

    private fun parseObject(body: String): JsonObject? =
        runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()

    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }

    private fun JsonObject.longValue(key: String): Long? =
        (this[key] as? JsonPrimitive)?.doubleOrNull?.toLong()

    private fun JsonObject.intValue(key: String): Int? =
        (this[key] as? JsonPrimitive)?.doubleOrNull?.toInt()
}

/**
 * In-LastWave "Mornye extensions" download resolver: searches Tidal/Qobuz
 * publicly, strictly matches the recording (same matcher as Mornye-library
 * playback, so a wrong version is never downloaded), then mints a download
 * URL through the user's configured Mornye-extension-compatible endpoint
 * server. The stream is handed back as a normal [LosslessAudioStream], so
 * `TrackDownloadManager` downloads, tags, indexes and notifies exactly like
 * a LastWave download — fully synced.
 */
@Singleton
class MornyeEndpointResolver @Inject constructor(
    private val okHttpClient: OkHttpClient,
    private val settingsPreferences: SettingsPreferences,
    private val sflxRepository: MornyeSflxRepository? = null,
    @ApplicationContext private val appContext: Context? = null,
) {
    private val client = okHttpClient.newBuilder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .callTimeout(12, TimeUnit.SECONDS)
        .build()

    private val sflxRuntime by lazy { MornyeSflxRuntime(okHttpClient) }

    suspend fun resolve(
        title: String,
        artist: String,
        expectedDurationSeconds: Int?,
        expectedAlbum: String?,
        preferredQuality: Int,
        preferredProviderId: String? = null,
    ): LosslessAudioStream? = withContext(Dispatchers.IO) {
        val providerFilter = preferredProviderId?.trim()?.takeIf { it.isNotEmpty() }
        if (providerFilter == null || (providerFilter != PROVIDER_TIDAL && providerFilter != PROVIDER_QOBUZ)) {
            resolveWithInstalledSflxPlugins(
                title = title,
                artist = artist,
                expectedDurationSeconds = expectedDurationSeconds,
                expectedAlbum = expectedAlbum,
                preferredQuality = preferredQuality,
                onlyPluginId = providerFilter,
            )?.let { return@withContext it }
            if (providerFilter != null) return@withContext null
        }

        val settings = try {
            settingsPreferences.settings.first()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        } ?: return@withContext null
        val tidalBase = normalizeBase(settings.mornyeTidalEndpoint)
        val qobuzBase = normalizeBase(settings.mornyeQobuzEndpoint)
        // No early-out when both are blank: Tidal search + built-in playback-info
        // minting below work without any server configured. Qobuz candidates are
        // only searched when its endpoint is configured.

        val query = "$title $artist".trim().replace(Regex("""\s+"""), " ")
        if (query.isBlank()) return@withContext null
        val expectedDurationMs = expectedDurationSeconds?.takeIf { it > 0 }?.times(1_000L)

        val candidates = mutableListOf<EndpointCandidate>()
        if (qobuzBase.isNotBlank() && (providerFilter == null || providerFilter == PROVIDER_QOBUZ)) {
            // Public Qobuz search needs the widget app id header (Mornye
            // qobuz-web getPublicQobuzJSON sends the same value).
            fetchText(qobuzSearchUrl(query), mapOf("X-App-Id" to QOBUZ_WIDGET_APP_ID))?.let { body ->
                candidates += MornyeEndpointParser.parseQobuzSearch(body)
            }
        }
        currentCoroutineContext().ensureActive()
        if (providerFilter == null || providerFilter == PROVIDER_TIDAL) {
            fetchText(
                tidalSearchUrl(query),
                mapOf("X-Tidal-Token" to ExternalMusicLinkParser.TIDAL_PUBLIC_TOKEN),
            )?.let { body ->
                candidates += MornyeEndpointParser.parseTidalSearch(body)
            }
        }
        currentCoroutineContext().ensureActive()

        val matched = candidates
            .filter { candidate ->
                MornyeTrackMatcher.matches(
                    trackTitle = title,
                    trackArtist = artist,
                    trackDurationMs = expectedDurationMs,
                    candidateTitle = candidate.title,
                    candidateArtist = candidate.artist,
                    candidateDurationMs = candidate.durationMs,
                )
            }
            .sortedByDescending { it.bitDepth ?: 0 }
        if (matched.isEmpty()) {
            Log.i(TAG, "No strict Mornye-endpoint match for '$title' by '$artist'")
            return@withContext null
        }

        for (candidate in matched) {
            currentCoroutineContext().ensureActive()
            val stream = when (candidate.provider) {
                MornyeEndpointProvider.QOBUZ -> mintQobuz(qobuzBase, settings.mornyeQobuzApiKey, candidate, preferredQuality)
                MornyeEndpointProvider.TIDAL ->
                    if (tidalBase.isNotBlank()) {
                        mintTidal(tidalBase, candidate, preferredQuality)
                    } else {
                        mintTidalBuiltin(candidate, preferredQuality)
                    }
            }
            if (stream != null) {
                Log.i(TAG, "[MORNYE-ENDPOINT] '${candidate.title}' via ${candidate.provider} for '$title' by '$artist'")
                return@withContext stream
            }
        }
        null
    }

    private suspend fun mintTidal(
        base: String,
        candidate: EndpointCandidate,
        preferredQuality: Int,
    ): LosslessAudioStream? {
        val quality = MornyeEndpointParser.tidalQualityParam(preferredQuality) ?: return null
        val url = "$base/track/?id=${URLEncoder.encode(candidate.id, "UTF-8")}" +
            "&quality=${URLEncoder.encode(quality, "UTF-8")}"
        val body = fetchText(
            url,
            mapOf(
                "X-Tidal-Token" to ExternalMusicLinkParser.TIDAL_PUBLIC_TOKEN,
                "Accept" to "application/json",
            ),
        ) ?: return null
        val parsed = MornyeEndpointParser.parseTidalMirror(body) ?: return null
        val depth = parsed.bitDepth ?: candidate.bitDepth ?: 0
        return LosslessAudioStream(
            url = parsed.url,
            mimeType = if (parsed.isManifest) "application/dash+xml" else "audio/flac",
            bitDepth = depth,
            samplingRate = ((parsed.sampleRateHz ?: 44100.0) / 1000.0).takeIf { it > 0 } ?: 44.1,
            formatId = preferredQuality,
            trackId = candidate.id.toLongOrNull() ?: 0L,
            durationSeconds = (candidate.durationMs?.div(1_000L)?.toInt() ?: 0),
            audioCodecOverride = if (parsed.isManifest) null else "flac",
            sourceName = "Mornye Tidal endpoint",
        )
    }

    /**
     * Built-in Tidal mint (no server configured): public playback-info with
     * the public web token, the same mint hifi-api mirrors perform. Returns
     * null for PREVIEW assets so previews are never stored as downloads.
     */
    private suspend fun mintTidalBuiltin(
        candidate: EndpointCandidate,
        preferredQuality: Int,
    ): LosslessAudioStream? {
        val quality = MornyeEndpointParser.tidalQualityParam(preferredQuality) ?: return null
        val url = "https://listen.tidal.com/v1/tracks/${URLEncoder.encode(candidate.id, "UTF-8")}/playbackinfo" +
            "?countryCode=US&audioquality=${URLEncoder.encode(quality, "UTF-8")}" +
            "&playbackmode=STREAM&assetpresentation=FULL"
        val body = fetchText(
            url,
            mapOf(
                "X-Tidal-Token" to ExternalMusicLinkParser.TIDAL_PUBLIC_TOKEN,
                "Accept" to "application/json",
            ),
        ) ?: return null
        val parsed = MornyeEndpointParser.parseTidalPlaybackInfo(body) ?: return null
        val depth = parsed.bitDepth ?: candidate.bitDepth ?: 0
        return LosslessAudioStream(
            url = parsed.url,
            mimeType = "application/dash+xml",
            bitDepth = depth,
            samplingRate = ((parsed.sampleRateHz ?: 44100.0) / 1000.0).takeIf { it > 0 } ?: 44.1,
            formatId = preferredQuality,
            trackId = candidate.id.toLongOrNull() ?: 0L,
            durationSeconds = (candidate.durationMs?.div(1_000L)?.toInt() ?: 0),
            audioCodecOverride = null,
            sourceName = "Mornye Tidal (built-in)",
        )
    }

    private suspend fun mintQobuz(
        base: String,
        apiKey: String,
        candidate: EndpointCandidate,
        preferredQuality: Int,
    ): LosslessAudioStream? {
        val quality = MornyeEndpointParser.qobuzQualityParam(preferredQuality) ?: return null
        val url = "$base/download-url/${URLEncoder.encode(candidate.id, "UTF-8")}" +
            "?quality=${URLEncoder.encode(quality, "UTF-8")}"
        val headers = buildMap {
            put("Accept", "application/json")
            if (apiKey.isNotBlank()) put("X-API-Key", apiKey)
        }
        val body = fetchText(url, headers) ?: return null
        val parsed = MornyeEndpointParser.parseQobuzDownloadInfo(body) ?: return null
        val depth = parsed.bitDepth ?: candidate.bitDepth ?: 0
        return LosslessAudioStream(
            url = parsed.url,
            mimeType = "audio/flac",
            bitDepth = depth,
            samplingRate = ((parsed.sampleRateHz ?: 44100.0) / 1000.0).takeIf { it > 0 } ?: 44.1,
            formatId = preferredQuality,
            trackId = candidate.id.toLongOrNull() ?: 0L,
            durationSeconds = (candidate.durationMs?.div(1_000L)?.toInt() ?: 0),
            audioCodecOverride = "flac",
            sourceName = "Mornye Qobuz endpoint",
        )
    }

    private fun tidalSearchUrl(query: String): String =
        "https://tidal.com/v1/search/tracks?query=${URLEncoder.encode(query, "UTF-8")}" +
            "&limit=10&offset=0&countryCode=US"

    private fun qobuzSearchUrl(query: String): String =
        "https://www.qobuz.com/api.json/0.2/track/search?query=${URLEncoder.encode(query, "UTF-8")}" +
            "&limit=10&offset=0"

    private fun normalizeBase(raw: String): String {
        val text = raw.trim().trimEnd('/')
        return if (text.startsWith("http://", ignoreCase = true) ||
            text.startsWith("https://", ignoreCase = true)
        ) {
            text
        } else {
            ""
        }
    }

    private suspend fun fetchText(url: String, headers: Map<String, String> = emptyMap()): String? {
        currentCoroutineContext().ensureActive()
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64)")
            .apply { headers.forEach { (name, value) -> header(name, value) } }
            .build()
        return try {
            client.newCall(request).execute().use { response ->
                if (response.isSuccessful) response.body?.string() else null
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            Log.w(TAG, "Mornye endpoint fetch failed (${e.javaClass.simpleName})")
            null
        }
    }

    private suspend fun resolveWithInstalledSflxPlugins(
        title: String,
        artist: String,
        expectedDurationSeconds: Int?,
        expectedAlbum: String?,
        preferredQuality: Int,
        onlyPluginId: String? = null,
    ): LosslessAudioStream? {
        val repo = sflxRepository ?: return null
        val context = appContext ?: return null
        val enabledPlugins = repo.installedPlugins.value.filter {
            it.enabled && it.isDownloadProvider && (onlyPluginId == null || it.id == onlyPluginId)
        }
        if (enabledPlugins.isEmpty()) return null

        val qualityArg = when (preferredQuality) {
            LosslessMusicApi.QUALITY_MP3_320, LosslessMusicApi.QUALITY_DATA_SAVER -> "mp3"
            else -> "flac"
        }
        val durationMs = expectedDurationSeconds?.takeIf { it > 0 }?.let { it * 1000L }
        val tempDir = File(context.cacheDir, "mornye_dl")
        val callerContext = currentCoroutineContext()

        for (plugin in enabledPlugins) {
            callerContext.ensureActive()
            if (plugin.needsCustomEndpointOrMornyeApp && !plugin.hasCustomEndpointConfigured) {
                Log.i(
                    TAG,
                    "[MORNYE-PLUGIN] Skipping '${plugin.id}' (requires Mornye app signedSession or a customEndpoint)",
                )
                continue
            }
            val code = repo.readPluginCode(plugin.id) ?: continue
            val result = sflxRuntime.resolveAndDownload(
                plugin = plugin,
                indexJs = code,
                storagePrefs = repo.pluginSharedPreferences(plugin.id),
                tempDir = tempDir,
                title = title,
                artist = artist,
                album = expectedAlbum,
                durationMs = durationMs,
                quality = qualityArg,
                isCancelled = { !callerContext.isActive },
            ) ?: continue

            Log.i(TAG, "[MORNYE-PLUGIN] '${title}' resolved via ${plugin.id} (${result.file.length()} bytes)")
            val ext = result.file.extension.lowercase()
            val mime = when (ext) {
                "flac" -> "audio/flac"
                "mp3" -> "audio/mpeg"
                "m4a", "mp4", "aac" -> "audio/mp4"
                "ogg", "opus" -> "audio/ogg"
                else -> "audio/flac"
            }
            return LosslessAudioStream(
                url = result.file.toURI().toString(),
                mimeType = mime,
                bitDepth = result.bitDepth,
                samplingRate = result.sampleRate,
                formatId = preferredQuality,
                durationSeconds = expectedDurationSeconds ?: 0,
                sourceName = result.sourceName,
            )
        }
        return null
    }

    companion object {
        const val TAG = "MornyeEndpointResolver"
        const val PROVIDER_TIDAL = "builtin:tidal"
        const val PROVIDER_QOBUZ = "builtin:qobuz"

        /** Public widget app id Mornye's qobuz-web extension sends for search. */
        const val QOBUZ_WIDGET_APP_ID = "735532640"
    }
}
