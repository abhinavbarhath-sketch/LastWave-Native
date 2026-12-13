package com.lastwave.app.data.download

import com.lastwave.app.data.jiosaavn.JioSaavnService
import com.lastwave.app.data.local.SettingsPreferences
import com.lastwave.app.data.lossless.LosslessAudioStream
import com.lastwave.app.data.lossless.LosslessMusicApi
import com.lastwave.app.data.lossless.ProbedAddonProvider
import com.lastwave.app.data.mornye.MornyeEndpointResolver
import com.lastwave.app.data.music.InnerTubeMusicApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton

enum class DownloadSourceGroup {
    LASTWAVE,
    PLUGINS,
}

data class ProbedQualityOption(
    val id: String,
    val qualityTier: Int,
    val label: String,
    val subtitle: String? = null,
    val strictLossless: Boolean,
    val preResolvedStream: LosslessAudioStream? = null,
)

data class ProbedProviderOption(
    val providerId: String,
    val displayName: String,
    val subtitle: String,
    val group: DownloadSourceGroup,
    val qualities: List<ProbedQualityOption>,
)

/**
 * Probes available providers for a specific song and returns only providers that
 * matched the track, each with the exact quality options that resolved.
 */
@Singleton
class DownloadProviderProber @Inject constructor(
    private val losslessMusicApi: LosslessMusicApi,
    private val mornyeEndpointResolver: MornyeEndpointResolver,
    private val jioSaavnService: JioSaavnService,
    private val innerTube: InnerTubeMusicApi,
    private val settingsPreferences: SettingsPreferences,
) {
    suspend fun probeProviders(
        group: DownloadSourceGroup,
        title: String,
        artist: String,
        album: String? = null,
        videoId: String? = null,
        durationMs: Long? = null,
    ): List<ProbedProviderOption> = withContext(Dispatchers.IO) {
        val expectedDurationSec = durationMs?.takeIf { it > 0L }?.let { (it / 1000L).toInt() }
        when (group) {
            DownloadSourceGroup.LASTWAVE -> probeLastWave(
                title = title,
                artist = artist,
                album = album,
                videoId = videoId,
                expectedDurationSec = expectedDurationSec,
            )
            DownloadSourceGroup.PLUGINS -> probePlugins(
                title = title,
                artist = artist,
                album = album,
                expectedDurationSec = expectedDurationSec,
            )
        }
    }

    private suspend fun probeLastWave(
        title: String,
        artist: String,
        album: String?,
        videoId: String?,
        expectedDurationSec: Int?,
    ): List<ProbedProviderOption> = coroutineScope {
        val settings = runCatching { settingsPreferences.settings.first() }.getOrNull()
        val addonsJob = async {
            losslessMusicApi.probeEnabledAddons(
                title = title,
                artist = artist,
                expectedDurationSeconds = expectedDurationSec,
                expectedAlbum = album,
            ).map { it.toProbedOption(DownloadSourceGroup.LASTWAVE) }
        }
        val saavnJob = async {
            if (settings?.jioSaavnEnabled != true) return@async null
            withTimeoutOrNull(8_000L) {
                val saavn = jioSaavnService.resolveStream(
                    title = title,
                    artist = artist,
                    expectedDurationSeconds = expectedDurationSec,
                    expectedAlbum = album,
                ) ?: return@withTimeoutOrNull null
                val saavnBitrate = (saavn.bitrateKbps ?: 0).takeIf { it > 0 } ?: 320
                val stream = LosslessAudioStream(
                    url = saavn.url,
                    mimeType = "audio/mp4",
                    bitDepth = 0,
                    samplingRate = 44.1,
                    formatId = LosslessMusicApi.QUALITY_MP3_320,
                    bitrateKbps = saavnBitrate,
                    durationSeconds = saavn.durationSeconds ?: 0,
                    sourceName = "JioSaavn",
                    audioCodecOverride = "$saavnBitrate kbps AAC",
                )
                ProbedProviderOption(
                    providerId = "lw_jiosaavn",
                    displayName = "JioSaavn",
                    subtitle = "${stream.bitrateKbps ?: 320} kbps AAC",
                    group = DownloadSourceGroup.LASTWAVE,
                    qualities = listOf(
                        ProbedQualityOption(
                            id = "saavn_${stream.bitrateKbps ?: 320}",
                            qualityTier = LosslessMusicApi.QUALITY_MP3_320,
                            label = "${stream.bitrateKbps ?: 320} kbps AAC",
                            subtitle = "JioSaavn • M4A",
                            strictLossless = false,
                            preResolvedStream = stream,
                        ),
                    ),
                )
            }
        }
        val youtubeJob = async {
            if (title.isBlank()) return@async null
            val hasDirectId = !videoId.isNullOrBlank()
            val match = if (hasDirectId) {
                null
            } else {
                withTimeoutOrNull(8_000L) {
                    runCatching {
                        innerTube.findBestMatchOrNull(title, artist, prefetchStreams = false)
                    }.getOrNull()
                }
            }
            ProbedProviderOption(
                providerId = "lw_youtube",
                displayName = "YouTube Music",
                subtitle = if (hasDirectId || match != null) {
                    "Matched • AAC / Opus"
                } else {
                    "Search & download • AAC / Opus"
                },
                group = DownloadSourceGroup.LASTWAVE,
                qualities = listOf(
                    ProbedQualityOption(
                        id = "yt_best",
                        qualityTier = LosslessMusicApi.QUALITY_YOUTUBE,
                        label = "YouTube Audio (Best Available)",
                        subtitle = "M4A AAC / WebM Opus",
                        strictLossless = false,
                        preResolvedStream = null,
                    ),
                ),
            )
        }
        addonsJob.await() + listOfNotNull(saavnJob.await(), youtubeJob.await())
    }

    private suspend fun probePlugins(
        title: String,
        artist: String,
        album: String?,
        expectedDurationSec: Int?,
    ): List<ProbedProviderOption> = mornyeEndpointResolver.probePluginsAndEndpoints(
        title = title,
        artist = artist,
        expectedDurationSeconds = expectedDurationSec,
        expectedAlbum = album,
    ).map { it.toProbedOption(DownloadSourceGroup.PLUGINS) }

    private fun ProbedAddonProvider.toProbedOption(group: DownloadSourceGroup): ProbedProviderOption {
        val options = streamsByQuality.map { (tier, stream) ->
            val strict = tier in setOf(
                LosslessMusicApi.QUALITY_DOLBY_ATMOS,
                LosslessMusicApi.QUALITY_MAX_HI_RES,
                LosslessMusicApi.QUALITY_HI_RES_96,
                LosslessMusicApi.QUALITY_CD_LOSSLESS,
            )
            ProbedQualityOption(
                id = "${providerId}_$tier",
                qualityTier = tier,
                label = formatQualityLabel(tier, stream),
                subtitle = formatQualitySubtitle(stream),
                strictLossless = strict,
                preResolvedStream = stream,
            )
        }
        val summary = options.joinToString(" • ") { shortTierTag(it.qualityTier, it.preResolvedStream) }
        return ProbedProviderOption(
            providerId = providerId,
            displayName = displayName,
            subtitle = summary,
            group = group,
            qualities = options,
        )
    }

    private fun formatQualityLabel(tier: Int, stream: LosslessAudioStream): String {
        val depth = stream.bitDepth.takeIf { it > 0 }
        val rate = stream.samplingRate.takeIf { it > 0.0 }
        val rateLabel = rate?.let { if (it % 1.0 == 0.0) "${it.toInt()} kHz" else "$it kHz" }
        return when (tier) {
            LosslessMusicApi.QUALITY_DOLBY_ATMOS -> "Dolby Atmos (E-AC-3)"
            LosslessMusicApi.QUALITY_MAX_HI_RES, LosslessMusicApi.QUALITY_HI_RES_96 -> {
                if (depth != null && rateLabel != null) "Hi-Res FLAC ($depth-bit / $rateLabel)"
                else "Hi-Res FLAC"
            }
            LosslessMusicApi.QUALITY_CD_LOSSLESS -> {
                if (depth != null && rateLabel != null) "CD Lossless ($depth-bit / $rateLabel)"
                else "CD Lossless (16-bit / 44.1 kHz)"
            }
            LosslessMusicApi.QUALITY_MP3_320 -> {
                val kbps = stream.bitrateKbps?.takeIf { it > 0 } ?: 320
                "High ($kbps kbps)"
            }
            LosslessMusicApi.QUALITY_DATA_SAVER -> {
                val kbps = stream.bitrateKbps?.takeIf { it > 0 } ?: 96
                "Data Saver ($kbps kbps)"
            }
            else -> stream.audioCodecOverride?.takeIf { it.isNotBlank() } ?: "Audio"
        }
    }

    private fun formatQualitySubtitle(stream: LosslessAudioStream): String? {
        val parts = mutableListOf<String>()
        stream.audioCodecOverride?.takeIf { it.isNotBlank() }?.let { parts += it }
        val mime = stream.mimeType.lowercase()
        when {
            mime.contains("flac") -> parts += "FLAC"
            mime.contains("dash") -> parts += "DASH"
            mime.contains("mp4") || mime.contains("m4a") -> parts += "M4A"
            mime.contains("mpeg") || mime.contains("mp3") -> parts += "MP3"
            mime.contains("opus") || mime.contains("ogg") -> parts += "OPUS"
        }
        return parts.distinct().joinToString(" • ").takeIf { it.isNotBlank() }
    }

    private fun shortTierTag(tier: Int, stream: LosslessAudioStream?): String = when (tier) {
        LosslessMusicApi.QUALITY_DOLBY_ATMOS -> "Atmos"
        LosslessMusicApi.QUALITY_MAX_HI_RES, LosslessMusicApi.QUALITY_HI_RES_96 -> {
            val depth = stream?.bitDepth?.takeIf { it > 0 }
            val rate = stream?.samplingRate?.takeIf { it > 0.0 }
            if (depth != null && rate != null) "${depth}/${rate.toInt()}" else "Hi-Res"
        }
        LosslessMusicApi.QUALITY_CD_LOSSLESS -> "16/44.1"
        LosslessMusicApi.QUALITY_MP3_320 -> "${stream?.bitrateKbps ?: 320}k"
        LosslessMusicApi.QUALITY_DATA_SAVER -> "${stream?.bitrateKbps ?: 96}k"
        else -> "Audio"
    }
}
