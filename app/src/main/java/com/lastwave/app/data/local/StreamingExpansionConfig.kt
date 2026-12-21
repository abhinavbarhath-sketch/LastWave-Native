package com.lastwave.app.data.local

import kotlinx.serialization.Serializable

/**
 * Versioned, opt-in configuration for Track A (Streaming & Downloads Engine).
 * With factory defaults, LastWave behaves identically to the v5.4.0.35 baseline.
 */
@Serializable
data class StreamingExpansionConfig(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,

    // --- A1: Adaptive Streaming & Quality Intelligence ---
    val networkTierProfilesEnabled: Boolean = false,
    val wifiQualityTier: Int = 27,
    val fiveGQualityTier: Int = 27,
    val fourGQualityTier: Int = 5,
    val hotspotQualityTier: Int = 5,
    val roamingPolicy: RoamingPolicy = RoamingPolicy.CACHED_ONLY,

    val routeQualityCeilingEnabled: Boolean = false,
    val speakerMaxTier: Int = 5,
    val bluetoothSbcMaxTier: Int = 5,
    val bluetoothHdMaxTier: Int = 6,
    val wiredHeadsetMaxTier: Int = 27,
    val usbDacMaxTier: Int = 27,

    val waterfallEnabled: Boolean = false,
    val waterfallOrder: List<WaterfallSource> = DEFAULT_WATERFALL_ORDER,
    val showFallbackPill: Boolean = true,
    val preferOpusOnSlowCellular: Boolean = true,
    val flagSuspectedLossyTranscodes: Boolean = false,

    val antiStallSteppingEnabled: Boolean = false,
    val antiStallStarveWindowSec: Int = 8,
    val antiStallRecoveryWindowSec: Int = 20,

    // --- A2: Buffering, Pre-Fetching & Network Resilience ---
    val customLoadControlEnabled: Boolean = false,
    val minBufferMs: Int = 15_000,
    val maxBufferMs: Int = 50_000,
    val bufferForPlaybackMs: Int = 2_500,
    val bufferForPlaybackAfterRebufferMs: Int = 5_000,
    val fullTrackBufferOnWifi: Boolean = false,

    val preloadNextNCount: Int = 0, // 0 = baseline (disabled), 1..5 = DefaultPreloadManager window
    val prefetchMetadataAndLyrics: Boolean = false,
    val streamToCacheCaptureEnabled: Boolean = true,
    val signedUrlAutoRefreshEnabled: Boolean = true,
    val maxUrlRefreshRetries: Int = 3,

    val proxyEnabled: Boolean = false,
    val proxyType: ProxyProtocol = ProxyProtocol.HTTP,
    val proxyHost: String = "",
    val proxyPort: Int = 8080,
    val dohProvider: DohProvider = DohProvider.SYSTEM,
    val customDohUrl: String = "",
    val connectTimeoutSec: Int = 15,
    val readTimeoutSec: Int = 30,

    // --- A3: Power-User Download Manager & Queue ---
    val maxConcurrentDownloads: Int = 2, // 1..6
    val bandwidthCapMbps: Float = 0f, // 0 = unlimited, 0.5..50.0 MB/s
    val resumableDownloadsEnabled: Boolean = true,
    val wifiOnlyDownloads: Boolean = false,
    val unmeteredOnlyDownloads: Boolean = false,
    val chargingOnlyDownloads: Boolean = false,
    val minBatteryPercent: Int = 15, // 0..50
    val overnightScheduleEnabled: Boolean = false,
    val overnightStartHour: Int = 1, // 0..23
    val overnightEndHour: Int = 5, // 0..23

    // Download Bundles & Audio/Video Decoupling
    val bundleEmbedLyrics: Boolean = true,
    val bundleSidecarLrc: Boolean = false,
    val bundleRomanization: Boolean = false,
    val bundleCoverSizePx: Int = 1400, // 600, 1400, 0 (= original)
    val bundleCanvasLoop: Boolean = false,
    val bundleVideoCap: VideoDownloadCap = VideoDownloadCap.AUDIO_ONLY,
    val decoupleVideoInBackgroundOrCellular: Boolean = false,

    // --- A4: Smart Offline Sync & Rolling Cache ---
    val autoSyncEnabled: Boolean = false,
    val autoSyncLastNLiked: Int = 0, // 0 = off, 1..200
    val autoSyncTopNMonthly: Int = 0, // 0 = off, 1..100
    val autoSyncFavPlaylistsFlac: Boolean = false,
    val autoSyncFollowedSingles: Boolean = false,

    val rollingCacheLimitMb: Int = 320, // 128..4000 (mirrors CacheStoragePolicy)
    val pinnedCacheUnlimited: Boolean = true,
    val autoUpgradeLossyToFlacOnWifi: Boolean = false,
    val travelTranscodeTarget: TravelTranscodeTarget = TravelTranscodeTarget.OFF,

    // --- A5: Travel Packs, Portability & LAN ---
    val folderTemplate: String = "{artist}/{album}/{track:02d} - {title}.{ext}",
    val exportReplayGainTags: Boolean = true,
    val integrityScanOnIdleWifi: Boolean = false,

    // --- A6: Data-Usage Ledger & Thresholds ---
    val dataUsageSoftWarningMb: Int = 0, // 0 = disabled
    val dataUsageHardCapMb: Int = 0, // 0 = disabled
) {
    /** Clamps all numeric values and sanitizes lists to safe bounds on decode. */
    fun clamped(): StreamingExpansionConfig = copy(
        schemaVersion = CURRENT_SCHEMA_VERSION,
        waterfallOrder = waterfallOrder.distinct().ifEmpty { DEFAULT_WATERFALL_ORDER },
        antiStallStarveWindowSec = antiStallStarveWindowSec.coerceIn(3, 30),
        antiStallRecoveryWindowSec = antiStallRecoveryWindowSec.coerceIn(10, 120),
        minBufferMs = minBufferMs.coerceIn(2_500, 60_000),
        maxBufferMs = maxBufferMs.coerceIn(minBufferMs.coerceIn(2_500, 60_000), 180_000),
        bufferForPlaybackMs = bufferForPlaybackMs.coerceIn(500, 15_000),
        bufferForPlaybackAfterRebufferMs = bufferForPlaybackAfterRebufferMs.coerceIn(1_000, 30_000),
        preloadNextNCount = preloadNextNCount.coerceIn(0, 5),
        maxUrlRefreshRetries = maxUrlRefreshRetries.coerceIn(1, 6),
        proxyPort = proxyPort.coerceIn(1, 65535),
        connectTimeoutSec = connectTimeoutSec.coerceIn(5, 60),
        readTimeoutSec = readTimeoutSec.coerceIn(5, 120),
        maxConcurrentDownloads = maxConcurrentDownloads.coerceIn(1, 6),
        bandwidthCapMbps = bandwidthCapMbps.coerceIn(0f, 100f),
        minBatteryPercent = minBatteryPercent.coerceIn(0, 50),
        overnightStartHour = overnightStartHour.coerceIn(0, 23),
        overnightEndHour = overnightEndHour.coerceIn(0, 23),
        bundleCoverSizePx = when (bundleCoverSizePx) {
            600, 1400, 0 -> bundleCoverSizePx
            else -> 1400
        },
        autoSyncLastNLiked = autoSyncLastNLiked.coerceIn(0, 200),
        autoSyncTopNMonthly = autoSyncTopNMonthly.coerceIn(0, 100),
        rollingCacheLimitMb = rollingCacheLimitMb.coerceIn(
            CacheStoragePolicy.MIN_LIMIT_MB,
            CacheStoragePolicy.MAX_LIMIT_MB,
        ),
        folderTemplate = folderTemplate.ifBlank { "{artist}/{album}/{track:02d} - {title}.{ext}" },
        dataUsageSoftWarningMb = dataUsageSoftWarningMb.coerceIn(0, 1_000_000),
        dataUsageHardCapMb = dataUsageHardCapMb.coerceIn(0, 1_000_000),
    )

    companion object {
        const val CURRENT_SCHEMA_VERSION = 1

        val DEFAULT_WATERFALL_ORDER = listOf(
            WaterfallSource.LOCAL_DOWNLOAD,
            WaterfallSource.PRIMARY_FLAC_ADDON,
            WaterfallSource.SECONDARY_FLAC_ADDON,
            WaterfallSource.YOUTUBE_OPUS,
        )

        val FACTORY_DEFAULT = StreamingExpansionConfig()
    }
}

@Serializable
enum class RoamingPolicy { ALLOW_NORMAL, DATA_SAVER_ONLY, CACHED_ONLY }

@Serializable
enum class WaterfallSource {
    LOCAL_DOWNLOAD,
    PRIMARY_FLAC_ADDON,
    SECONDARY_FLAC_ADDON,
    YOUTUBE_OPUS,
}

@Serializable
enum class ProxyProtocol { HTTP, SOCKS5 }

@Serializable
enum class DohProvider { SYSTEM, CLOUDFLARE, GOOGLE, QUAD9, CUSTOM }

@Serializable
enum class VideoDownloadCap { AUDIO_ONLY, P480, P720, P1080 }

@Serializable
enum class TravelTranscodeTarget { OFF, FLAC_16_44, OPUS_256, OPUS_160 }
