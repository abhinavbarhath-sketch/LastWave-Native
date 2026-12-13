package com.lastwave.app.data.mornye

import android.content.Context
import android.util.Log
import com.lastwave.app.data.local.MiscSettings
import com.lastwave.app.data.local.SettingsPreferences
import com.lastwave.app.data.lossless.LosslessAudioStream
import com.lastwave.app.data.lossless.LosslessMusicApi
import com.lastwave.app.playback.AudioHeaderInspector
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.File
import okhttp3.Credentials
import okhttp3.FormBody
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
 * In-LastWave "Mornye extensions" download resolver:
 *  1. Installed `.sflx` JavaScript plugins (`MornyeSflxRuntime`), skipping
 *     `signedSession` plugins unless a `customEndpoint` is configured.
 *  2. Configured `hifi-api` (Tidal) and `qobuz-rest-api` (Qobuz) endpoints
 *     (supports multiple comma/newline-separated mirrors). Tidal search uses
 *     Tidal's OAuth client_credentials visitor token so search works cleanly.
 *
 * Strictly matches the recording (same matcher as Mornye-library playback)
 * and enforces strict lossless checks when a lossless tier is requested.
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
        .readTimeout(12, TimeUnit.SECONDS)
        .callTimeout(15, TimeUnit.SECONDS)
        .build()

    private val sflxRuntime by lazy { MornyeSflxRuntime(okHttpClient) }

    private val tidalAuthLock = Any()
    @Volatile private var cachedTidalBearer: String? = null
    @Volatile private var cachedTidalBearerExpiresAtMs: Long = 0L

    suspend fun resolve(
        title: String,
        artist: String,
        expectedDurationSeconds: Int?,
        expectedAlbum: String?,
        preferredQuality: Int,
        preferredProviderId: String? = null,
        strictLossless: Boolean = preferredQuality in LOSSLESS_QUALITIES,
        includeSflxPlugins: Boolean = true,
    ): LosslessAudioStream? = withContext(Dispatchers.IO) {
        val settings = try {
            settingsPreferences.settings.first()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            MiscSettings()
        }

        val providerFilter = preferredProviderId?.trim()?.takeIf { it.isNotEmpty() }
        if (includeSflxPlugins && (providerFilter == null || (providerFilter != PROVIDER_TIDAL && providerFilter != PROVIDER_QOBUZ))) {
            resolveWithInstalledSflxPlugins(
                settings = settings,
                title = title,
                artist = artist,
                expectedDurationSeconds = expectedDurationSeconds,
                expectedAlbum = expectedAlbum,
                preferredQuality = preferredQuality,
                strictLossless = strictLossless,
                onlyPluginId = providerFilter,
            )?.let { return@withContext it }
            if (providerFilter != null) return@withContext null
        }

        val tidalMirrors = parseMirrors(settings.mornyeTidalEndpoint)
        val qobuzMirrors = parseMirrors(settings.mornyeQobuzEndpoint)
        val wantTidal = (providerFilter == null || providerFilter == PROVIDER_TIDAL) && tidalMirrors.isNotEmpty()
        val wantQobuz = (providerFilter == null || providerFilter == PROVIDER_QOBUZ) && qobuzMirrors.isNotEmpty()
        if (!wantTidal && !wantQobuz) {
            Log.i(TAG, "No configured Mornye hifi-api/qobuz-rest-api mirror for '$title' by '$artist'")
            return@withContext null
        }

        val query = "$title $artist".trim().replace(Regex("""\s+"""), " ")
        if (query.isBlank()) return@withContext null
        val expectedDurationMs = expectedDurationSeconds?.takeIf { it > 0 }?.times(1_000L)

        val candidates = mutableListOf<EndpointCandidate>()
        if (wantQobuz) {
            fetchText(qobuzSearchUrl(query), mapOf("X-App-Id" to QOBUZ_WIDGET_APP_ID))?.let { body ->
                candidates += MornyeEndpointParser.parseQobuzSearch(body)
            }
        }
        currentCoroutineContext().ensureActive()
        if (wantTidal) {
            searchTidalTracks(query)?.let { candidates += it }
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
                MornyeEndpointProvider.QOBUZ -> {
                    qobuzMirrors.firstNotNullOfOrNull { base ->
                        mintQobuz(base, settings.mornyeQobuzApiKey, candidate, preferredQuality)
                    }
                }
                MornyeEndpointProvider.TIDAL -> {
                    tidalMirrors.firstNotNullOfOrNull { base ->
                        mintTidal(base, candidate, preferredQuality, strictLossless)
                    }
                }
            }
            if (stream != null) {
                Log.i(TAG, "[MORNYE-ENDPOINT] '${candidate.title}' via ${candidate.provider} for '$title' by '$artist'")
                return@withContext stream
            }
        }
        null
    }

    /**
     * Probes every enabled `.sflx` plugin and configured Mornye extension
     * endpoint (Tidal / Qobuz) in parallel for [title] by [artist], returning
     * only providers that matched the track along with the distinct quality
     * tiers that actually resolved.
     */
    suspend fun probePluginsAndEndpoints(
        title: String,
        artist: String,
        expectedDurationSeconds: Int?,
        expectedAlbum: String?,
    ): List<com.lastwave.app.data.lossless.ProbedAddonProvider> = withContext(Dispatchers.IO) {
        if (title.isBlank()) return@withContext emptyList()
        val settings = try {
            settingsPreferences.settings.first()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            MiscSettings()
        }
        val query = "$title $artist".trim().replace(Regex("""\s+"""), " ")
        val expectedDurationMs = expectedDurationSeconds?.takeIf { it > 0 }?.times(1_000L)
        val plugins = sflxRepository?.installedPlugins?.value.orEmpty().filter { it.enabled && it.isDownloadProvider }
        val tidalMirrors = parseMirrors(settings.mornyeTidalEndpoint)
        val qobuzMirrors = parseMirrors(settings.mornyeQobuzEndpoint)

        coroutineScope {
            val pluginJobs = plugins.map { plugin ->
                async {
                    kotlinx.coroutines.withTimeoutOrNull(10_000L) {
                        val tiers = listOf(
                            LosslessMusicApi.QUALITY_MAX_HI_RES,
                            LosslessMusicApi.QUALITY_HI_RES_96,
                            LosslessMusicApi.QUALITY_CD_LOSSLESS,
                            LosslessMusicApi.QUALITY_MP3_320,
                            LosslessMusicApi.QUALITY_DATA_SAVER,
                        )
                        val resolved = tiers.map { tier ->
                            async {
                                val stream = runCatching {
                                    resolveWithInstalledSflxPlugins(
                                        settings = settings,
                                        title = title,
                                        artist = artist,
                                        expectedDurationSeconds = expectedDurationSeconds,
                                        expectedAlbum = expectedAlbum,
                                        preferredQuality = tier,
                                        strictLossless = tier in LOSSLESS_QUALITIES,
                                        onlyPluginId = plugin.id,
                                    )
                                }.getOrNull()
                                stream?.takeIf { it.url.isNotBlank() }?.let { tier to it }
                            }
                        }.awaitAll().filterNotNull()
                        if (resolved.isEmpty()) return@withTimeoutOrNull null
                        val seen = HashSet<String>()
                        val distinct = resolved.filter { (_, s) -> seen.add(s.url) }
                        com.lastwave.app.data.lossless.ProbedAddonProvider(
                            providerId = plugin.id,
                            displayName = "${plugin.displayName} (.sflx)",
                            streamsByQuality = distinct,
                        )
                    }
                }
            }

            val tidalJob = if (tidalMirrors.isEmpty()) null else async {
                kotlinx.coroutines.withTimeoutOrNull(10_000L) {
                    val matched = searchTidalTracks(query).orEmpty().filter { c ->
                        MornyeTrackMatcher.matches(
                            trackTitle = title,
                            trackArtist = artist,
                            trackDurationMs = expectedDurationMs,
                            candidateTitle = c.title,
                            candidateArtist = c.artist,
                            candidateDurationMs = c.durationMs,
                        )
                    }.sortedByDescending { it.bitDepth ?: 0 }
                    val candidate = matched.firstOrNull() ?: return@withTimeoutOrNull null
                    val tiers = listOf(
                        LosslessMusicApi.QUALITY_DOLBY_ATMOS,
                        LosslessMusicApi.QUALITY_MAX_HI_RES,
                        LosslessMusicApi.QUALITY_CD_LOSSLESS,
                        LosslessMusicApi.QUALITY_MP3_320,
                        LosslessMusicApi.QUALITY_DATA_SAVER,
                    )
                    val resolved = tiers.map { tier ->
                        async {
                            val stream = tidalMirrors.firstNotNullOfOrNull { base ->
                                runCatching {
                                    mintTidal(base, candidate, tier, tier in LOSSLESS_QUALITIES)
                                }.getOrNull()
                            }
                            stream?.takeIf { it.url.isNotBlank() }?.let { tier to it }
                        }
                    }.awaitAll().filterNotNull()
                    if (resolved.isEmpty()) return@withTimeoutOrNull null
                    val seen = HashSet<String>()
                    val distinct = resolved.filter { (_, s) -> seen.add(s.url) }
                    com.lastwave.app.data.lossless.ProbedAddonProvider(
                        providerId = PROVIDER_TIDAL,
                        displayName = "Tidal (Mornye)",
                        streamsByQuality = distinct,
                    )
                }
            }

            val qobuzJob = if (qobuzMirrors.isEmpty()) null else async {
                kotlinx.coroutines.withTimeoutOrNull(10_000L) {
                    val body = fetchText(qobuzSearchUrl(query), mapOf("X-App-Id" to QOBUZ_WIDGET_APP_ID))
                        ?: return@withTimeoutOrNull null
                    val matched = MornyeEndpointParser.parseQobuzSearch(body).filter { c ->
                        MornyeTrackMatcher.matches(
                            trackTitle = title,
                            trackArtist = artist,
                            trackDurationMs = expectedDurationMs,
                            candidateTitle = c.title,
                            candidateArtist = c.artist,
                            candidateDurationMs = c.durationMs,
                        )
                    }.sortedByDescending { it.bitDepth ?: 0 }
                    val candidate = matched.firstOrNull() ?: return@withTimeoutOrNull null
                    val tiers = listOf(
                        LosslessMusicApi.QUALITY_MAX_HI_RES,
                        LosslessMusicApi.QUALITY_HI_RES_96,
                        LosslessMusicApi.QUALITY_CD_LOSSLESS,
                    )
                    val resolved = tiers.map { tier ->
                        async {
                            val stream = qobuzMirrors.firstNotNullOfOrNull { base ->
                                runCatching {
                                    mintQobuz(base, settings.mornyeQobuzApiKey, candidate, tier)
                                }.getOrNull()
                            }
                            stream?.takeIf { it.url.isNotBlank() }?.let { tier to it }
                        }
                    }.awaitAll().filterNotNull()
                    if (resolved.isEmpty()) return@withTimeoutOrNull null
                    val seen = HashSet<String>()
                    val distinct = resolved.filter { (_, s) -> seen.add(s.url) }
                    com.lastwave.app.data.lossless.ProbedAddonProvider(
                        providerId = PROVIDER_QOBUZ,
                        displayName = "Qobuz (Mornye)",
                        streamsByQuality = distinct,
                    )
                }
            }

            (pluginJobs + listOfNotNull(tidalJob, qobuzJob)).awaitAll().filterNotNull()
        }
    }

    private suspend fun searchTidalTracks(query: String): List<EndpointCandidate>? {
        val url = tidalSearchUrl(query)
        val bearer = getTidalBearerToken(forceRefresh = false)
        if (bearer != null) {
            val res = fetchTextWithStatus(url, mapOf("Authorization" to "Bearer $bearer"))
            if (res.first == 200 && res.second != null) {
                return MornyeEndpointParser.parseTidalSearch(res.second!!)
            }
            if (res.first == 401) {
                val refreshed = getTidalBearerToken(forceRefresh = true)
                if (refreshed != null) {
                    val retry = fetchTextWithStatus(url, mapOf("Authorization" to "Bearer $refreshed"))
                    if (retry.first == 200 && retry.second != null) {
                        return MornyeEndpointParser.parseTidalSearch(retry.second!!)
                    }
                }
            }
        }
        val legacy = fetchText(url, mapOf("X-Tidal-Token" to ExternalMusicLinkLinkTokenFallback))
        return legacy?.let(MornyeEndpointParser::parseTidalSearch)
    }

    private fun getTidalBearerToken(forceRefresh: Boolean): String? {
        val now = System.currentTimeMillis()
        if (!forceRefresh) {
            val cached = cachedTidalBearer
            if (!cached.isNullOrBlank() && now < cachedTidalBearerExpiresAtMs) return cached
        }
        synchronized(tidalAuthLock) {
            val nowInner = System.currentTimeMillis()
            if (!forceRefresh) {
                val cached = cachedTidalBearer
                if (!cached.isNullOrBlank() && nowInner < cachedTidalBearerExpiresAtMs) return cached
            }
            val request = Request.Builder()
                .url(TIDAL_AUTH_TOKEN_URL)
                .header("Authorization", Credentials.basic(TIDAL_WEB_CLIENT_ID, TIDAL_WEB_CLIENT_SECRET))
                .header("Accept", "application/json")
                .header("User-Agent", USER_AGENT)
                .post(FormBody.Builder().add("grant_type", "client_credentials").build())
                .build()
            return runCatching {
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@use null
                    val body = response.body?.string().orEmpty()
                    val obj = runCatching { Json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return@use null
                    val token = (obj["access_token"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
                        ?: return@use null
                    val expiresSec = (obj["expires_in"] as? JsonPrimitive)?.doubleOrNull?.toLong() ?: 3600L
                    cachedTidalBearer = token
                    cachedTidalBearerExpiresAtMs = nowInner + (expiresSec - 60L).coerceAtLeast(60L) * 1000L
                    token
                }
            }.getOrNull()
        }
    }

    private suspend fun mintTidal(
        base: String,
        candidate: EndpointCandidate,
        preferredQuality: Int,
        strictLossless: Boolean,
    ): LosslessAudioStream? {
        val quality = MornyeEndpointParser.tidalQualityParam(preferredQuality) ?: return null
        if (strictLossless && quality != "DOLBY_ATMOS" && quality != "HI_RES_LOSSLESS" && quality != "LOSSLESS") {
            return null
        }
        val url = "$base/track/?id=${URLEncoder.encode(candidate.id, "UTF-8")}" +
            "&quality=${URLEncoder.encode(quality, "UTF-8")}"
        val body = fetchText(
            url,
            mapOf(
                "X-Tidal-Token" to TIDAL_PUBLIC_TOKEN,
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

    private suspend fun resolveWithInstalledSflxPlugins(
        settings: MiscSettings,
        title: String,
        artist: String,
        expectedDurationSeconds: Int?,
        expectedAlbum: String?,
        preferredQuality: Int,
        strictLossless: Boolean,
        onlyPluginId: String? = null,
    ): LosslessAudioStream? {
        val repo = sflxRepository ?: return null
        val context = appContext ?: return null
        val enabledPlugins = repo.installedPlugins.value.filter {
            it.enabled && it.isDownloadProvider && (onlyPluginId == null || it.id == onlyPluginId)
        }
        if (enabledPlugins.isEmpty()) return null

        val durationMs = expectedDurationSeconds?.takeIf { it > 0 }?.let { it * 1000L }
        val tempDir = File(context.cacheDir, "mornye_dl")
        val callerContext = currentCoroutineContext()

        val globalTidalEndpoint = parseMirrors(settings.mornyeTidalEndpoint).firstOrNull().orEmpty()
        val globalQobuzEndpoint = parseMirrors(settings.mornyeQobuzEndpoint).firstOrNull().orEmpty()

        for (plugin in enabledPlugins) {
            callerContext.ensureActive()
            val overrides = buildMap<String, String> {
                if (plugin.id.contains("tidal", ignoreCase = true) && globalTidalEndpoint.isNotBlank()) {
                    put("customEndpoint", globalTidalEndpoint)
                } else if (plugin.id.contains("qobuz", ignoreCase = true) && globalQobuzEndpoint.isNotBlank()) {
                    put("customEndpoint", globalQobuzEndpoint)
                    if (settings.mornyeQobuzApiKey.isNotBlank()) {
                        put("customEndpointApiKey", settings.mornyeQobuzApiKey)
                    }
                }
            }
            val effectiveCustomEndpoint = plugin.settingsValues["customEndpoint"].orEmpty().ifBlank {
                overrides["customEndpoint"].orEmpty()
            }
            val effectiveApiBase = plugin.settingsValues["apiBaseUrl"].orEmpty().trim()
            val hasEffectiveEndpoint = effectiveCustomEndpoint.isNotBlank() ||
                (effectiveApiBase.isNotBlank() && !effectiveApiBase.contains("api.zarz.moe", ignoreCase = true))

            if (plugin.needsCustomEndpointOrMornyeApp && !hasEffectiveEndpoint) {
                Log.i(
                    TAG,
                    "[MORNYE-PLUGIN] Skipping '${plugin.id}' (requires Mornye app signedSession or a customEndpoint)",
                )
                continue
            }
            val code = repo.readPluginCode(plugin.id) ?: continue
            val qualityArg = pluginQualityArg(plugin.id, preferredQuality)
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
                allowFallback = !strictLossless,
                settingsOverrides = overrides,
                isCancelled = { !callerContext.isActive },
            )
            if (result.failureReason != null || !result.file.isFile || result.file.length() <= 0L) {
                continue
            }

            // Probe actual audio bytes so a lossy plugin output never passes a strict lossless gate.
            val inspected = AudioHeaderInspector.inspectLocalTrackQuality(
                context = context,
                targetUrl = result.file.absolutePath,
                knownDurationMs = durationMs,
            )
            if (strictLossless && !inspected.isLossless) {
                Log.w(
                    TAG,
                    "[MORNYE-PLUGIN] Rejecting '${plugin.id}' output (${inspected.badge}): strict lossless requested",
                )
                result.file.delete()
                continue
            }

            Log.i(
                TAG,
                "[MORNYE-PLUGIN] '$title' resolved via ${plugin.id} (${inspected.badge}, ${result.file.length()} bytes)",
            )
            val bitDepth = inspected.bitDepth ?: result.bitDepth
            val samplingRate = inspected.samplingRateKHz ?: result.sampleRate
            val durationSec = ((inspected.durationMs ?: durationMs ?: 0L) / 1000L).toInt()
            val resolvedFormatId = when {
                !inspected.isLossless && inspected.mimeType.contains("mpeg", ignoreCase = true) -> LosslessMusicApi.QUALITY_MP3_320
                !inspected.isLossless -> LosslessMusicApi.QUALITY_MP3_320
                (bitDepth > 16) && samplingRate > 96.0 -> LosslessMusicApi.QUALITY_MAX_HI_RES
                bitDepth > 16 || samplingRate > 48.0 -> LosslessMusicApi.QUALITY_HI_RES_96
                else -> LosslessMusicApi.QUALITY_CD_LOSSLESS
            }
            return LosslessAudioStream(
                url = result.file.toURI().toString(),
                mimeType = inspected.mimeType,
                bitDepth = bitDepth,
                samplingRate = samplingRate,
                formatId = resolvedFormatId,
                bitrateKbps = inspected.bitrateKbps,
                durationSeconds = durationSec,
                sourceName = result.sourceName,
                audioCodecOverride = inspected.badge.takeIf { it.isNotBlank() },
            )
        }
        return null
    }

    private fun pluginQualityArg(pluginId: String, preferredQuality: Int): String = when {
        pluginId.contains("qobuz", ignoreCase = true) -> when (preferredQuality) {
            LosslessMusicApi.QUALITY_MAX_HI_RES -> "27"
            LosslessMusicApi.QUALITY_HI_RES_96 -> "7"
            else -> "6"
        }
        pluginId.contains("tidal", ignoreCase = true) ->
            MornyeEndpointParser.tidalQualityParam(preferredQuality) ?: "LOSSLESS"
        preferredQuality == LosslessMusicApi.QUALITY_MP3_320 ||
            preferredQuality == LosslessMusicApi.QUALITY_DATA_SAVER -> "mp3"
        else -> "flac"
    }

    private fun parseMirrors(raw: String): List<String> =
        raw.split(',', '\n', ';', ' ')
            .map { it.trim().trimEnd('/') }
            .filter {
                it.startsWith("http://", ignoreCase = true) ||
                    it.startsWith("https://", ignoreCase = true)
            }
            .distinct()

    private fun tidalSearchUrl(query: String): String =
        "https://tidal.com/v1/search/tracks?query=${URLEncoder.encode(query, "UTF-8")}" +
            "&limit=10&offset=0&countryCode=US"

    private fun qobuzSearchUrl(query: String): String =
        "https://www.qobuz.com/api.json/0.2/track/search?query=${URLEncoder.encode(query, "UTF-8")}" +
            "&limit=10&offset=0"

    private suspend fun fetchText(url: String, headers: Map<String, String> = emptyMap()): String? =
        fetchTextWithStatus(url, headers).second

    private suspend fun fetchTextWithStatus(
        url: String,
        headers: Map<String, String> = emptyMap(),
    ): Pair<Int, String?> {
        currentCoroutineContext().ensureActive()
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .apply { headers.forEach { (name, value) -> header(name, value) } }
            .build()
        return try {
            client.newCall(request).execute().use { response ->
                val code = response.code
                code to (if (response.isSuccessful) response.body?.string() else null)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            Log.w(TAG, "Mornye endpoint fetch failed (${e.javaClass.simpleName})")
            0 to null
        }
    }

    companion object {
        const val TAG = "MornyeEndpointResolver"
        const val PROVIDER_TIDAL = "builtin:tidal"
        const val PROVIDER_QOBUZ = "builtin:qobuz"

        /** Public widget app id Mornye's qobuz-web extension sends for search. */
        const val QOBUZ_WIDGET_APP_ID = "735532640"

        private const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
        private const val TIDAL_AUTH_TOKEN_URL = "https://auth.tidal.com/v1/oauth2/token"
        private const val TIDAL_WEB_CLIENT_ID = "txNoH4kkV41MfH25"
        private const val TIDAL_WEB_CLIENT_SECRET = "dQjy0MinCEvxi1O4UmxvxWnDjt4cgHBPw8ll6nYBk98="
        private const val TIDAL_PUBLIC_TOKEN = "CzET4vdadNUFQ5JU"
        private const val ExternalMusicLinkLinkTokenFallback = TIDAL_PUBLIC_TOKEN

        private val LOSSLESS_QUALITIES = setOf(
            LosslessMusicApi.QUALITY_DOLBY_ATMOS,
            LosslessMusicApi.QUALITY_MAX_HI_RES,
            LosslessMusicApi.QUALITY_HI_RES_96,
            LosslessMusicApi.QUALITY_CD_LOSSLESS,
        )
    }
}

object MornyeTrackMatcher {
    const val MAX_DURATION_DIFFERENCE_MS = 5_000L

    fun matches(
        trackTitle: String,
        trackArtist: String,
        trackDurationMs: Long?,
        candidateTitle: String,
        candidateArtist: String,
        candidateDurationMs: Long?,
    ): Boolean {
        val normTitle = com.lastwave.app.data.download.normalizeTrackMatchText(trackTitle)
        if (normTitle.isBlank()) return false
        if (com.lastwave.app.data.download.normalizeTrackMatchText(candidateTitle) != normTitle) return false

        val trackMs = trackDurationMs?.takeIf { it > 0 }
        val candidateMs = candidateDurationMs?.takeIf { it > 0 }
        if (trackMs != null && candidateMs != null &&
            kotlin.math.abs(trackMs - candidateMs) > MAX_DURATION_DIFFERENCE_MS
        ) {
            return false
        }

        val cleanCandidateArtist = candidateArtist.trim()
        if (cleanCandidateArtist.isBlank() ||
            cleanCandidateArtist.equals("unknown", ignoreCase = true) ||
            cleanCandidateArtist.equals("unknown artist", ignoreCase = true)
        ) {
            return true
        }
        val trackArtists = com.lastwave.app.data.download.primaryArtistCandidates(trackArtist)
        val candidateArtists = com.lastwave.app.data.download.primaryArtistCandidates(cleanCandidateArtist)
        return candidateArtists.any { candidate ->
            trackArtists.any { track -> candidate == track || candidate.contains(track) || track.contains(candidate) }
        }
    }
}
