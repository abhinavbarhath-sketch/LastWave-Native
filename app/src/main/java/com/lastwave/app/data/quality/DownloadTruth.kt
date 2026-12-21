package com.lastwave.app.data.quality

/** Truthful storage plan for a finished download (feature 12). */
data class StoragePlan(
    val extension: String,
    val badge: String,
    val truthfulLossless: Boolean,
    val warning: String?,
)

/** Snapshot of one downloaded track for heal/radar policy (entity-free). */
data class HealSnapshot(
    val trackKey: String,
    val title: String,
    val artist: String,
    val hasTags: Boolean,
    val hasArtwork: Boolean,
    val hasLyrics: Boolean,
)

data class HealCandidate(
    val trackKey: String,
    val title: String,
    val artist: String,
    val needsTags: Boolean,
    val needsArtwork: Boolean,
    val needsLyrics: Boolean,
)

data class RadarSnapshot(
    val trackKey: String,
    val title: String,
    val artist: String,
    val durationMs: Long,
    val currentFileSizeBytes: Long,
    val currentTier: Int,
    /** Measured bandwidth when known (Sharpest ranking); null = unmeasured. */
    val cutoffHz: Int? = null,
    val drDb: Int? = null,
)

data class RadarCandidate(
    val trackKey: String,
    val title: String,
    val artist: String,
    val currentTier: Int,
    val targetTier: Int,
    /** Estimated size at the better tier; null when duration is unknown. */
    val estimatedSizeBytes: Long?,
    /** estimatedSize - current size (usually positive: better usually bigger). */
    val estimatedDeltaBytes: Long?,
    /** Sharpness of the *current* copy (measured); the more urgent upgrades rank first. */
    val currentSharpness: Int = 0,
)

/**
 * Per-playlist quality policy (feature 18): one ceiling (and optional hi-res
 * floor) applied identically to streaming choice and to downloads.
 */
data class PlaylistQualityPolicy(
    val ceilingTier: Int? = null,
    val hiResOnly: Boolean = false,
) {
    fun applyTo(requestedTier: Int): Int {
        var tier = requestedTier
        ceilingTier?.let { tier = QualityTiers.capTo(tier, it) }
        if (hiResOnly) tier = QualityTiers.atLeast(tier, QualityTiers.HI_RES_96)
        return tier
    }

    fun encodeValue(): String =
        "${ceilingTier ?: -999}:${if (hiResOnly) 1 else 0}"

    companion object {
        fun decodeValue(raw: String?): PlaylistQualityPolicy? {
            val parts = raw?.split(':') ?: return null
            val ceiling = parts.getOrNull(0)?.toIntOrNull()?.takeIf { it != -999 }
            val hiRes = parts.getOrNull(1) == "1"
            if (ceiling == null && !hiRes) return null
            return PlaylistQualityPolicy(ceiling, hiRes)
        }
    }
}

/**
 * Download-time truth, self-heal candidacy, upgrade radar and playlist
 * policy (features 12, 14, 15, 18). Pure snapshots in, decisions out; the
 * manager/worker layers do the Android work.
 */
object DownloadTruth {

    /** Extension that honestly matches a lossy codec (never .flac). */
    fun honestExtensionForLossy(codecLabel: String?, mimeType: String?): String {
        val hay = "$codecLabel $mimeType".lowercase()
        return when {
            "opus" in hay -> "opus"
            "mp3" in hay || "mpeg" in hay -> "mp3"
            "aac" in hay || "mp4a" in hay || "m4a" in hay -> "m4a"
            "vorbis" in hay -> "ogg"
            "webm" in hay -> "webm"
            else -> "m4a"
        }
    }

    /**
     * No-lossy-into-FLAC rule (feature 12): lossy sources are saved as-is with
     * a truthful badge; lossless containers keep their extension but a measured
     * brick-wall cutoff is labelled, not hidden.
     */
    fun planStorage(
        sourceCodecLabel: String?,
        sourceMimeType: String?,
        sourceIsLossless: Boolean,
        requestedExtension: String,
        measuredBitrateKbps: Int?,
        measuredCutoffHz: Int?,
    ): StoragePlan {
        val reqExt = requestedExtension.lowercase().trimStart('.')
        if (!sourceIsLossless && reqExt == "flac") {
            val ext = honestExtensionForLossy(sourceCodecLabel, sourceMimeType)
            return StoragePlan(
                extension = ext,
                badge = RenditionChoice.measuredBadge(sourceCodecLabel, measuredBitrateKbps, null),
                truthfulLossless = false,
                warning = "This source is lossy, so the file is saved as .$ext instead of pretending to be FLAC.",
            )
        }
        if (sourceIsLossless && QualityTiers.maxTierForCutoff(measuredCutoffHz) ==
            QualityTiers.MP3_320 && (measuredCutoffHz ?: 1) <= 16_000
        ) {
            return StoragePlan(
                extension = reqExt.ifBlank { "flac" },
                badge = "Upsampled · ~${SpectralTruth.formatKHz(measuredCutoffHz ?: 16_000)}",
                truthfulLossless = false,
                warning = "Measured sound stops at about ${SpectralTruth.formatKHz(measuredCutoffHz ?: 16_000)} — " +
                    "this FLAC is an upsampled recording, labelled honestly.",
            )
        }
        return StoragePlan(
            extension = reqExt,
            badge = RenditionChoice.measuredBadge(sourceCodecLabel, measuredBitrateKbps, null),
            truthfulLossless = sourceIsLossless,
            warning = null,
        )
    }

    /** Measured-average anti-fraud for downloads: claimed 320 tier, real <240 kbps average. */
    fun isFake320Download(claimedTier: Int, fileSizeBytes: Long, durationMs: Long): Boolean {
        if (claimedTier != QualityTiers.MP3_320 || fileSizeBytes <= 0L || durationMs <= 0L) return false
        val measuredKbps = fileSizeBytes * 8L * 1000L / durationMs / 1000L
        return measuredKbps in 1 until RenditionChoice.FAKE_320_MEASURED_FLOOR_KBPS.toLong()
    }

    fun measuredKbps(fileSizeBytes: Long, durationMs: Long): Int? {
        if (fileSizeBytes <= 0L || durationMs <= 0L) return null
        // kbps = bytes*8 bits / seconds / 1000, seconds = durationMs/1000.
        return (fileSizeBytes * 8L * 1000L / durationMs / 1000L).toInt().takeIf { it > 0 }
    }

    /** Auto-heal candidacy (feature 14): missing tags, artwork or lyrics. */
    fun healCandidates(snapshots: List<HealSnapshot>): List<HealCandidate> =
        snapshots.mapNotNull { s ->
            if (s.hasTags && s.hasArtwork && s.hasLyrics) {
                null
            } else {
                HealCandidate(s.trackKey, s.title, s.artist, !s.hasTags, !s.hasArtwork, !s.hasLyrics)
            }
        }

    /** Upgrade radar (feature 15): existing downloads with a better tier available. */
    fun radarCandidates(snapshots: List<RadarSnapshot>, targetTier: Int): List<RadarCandidate> =
        snapshots.filter { QualityTiers.rank(it.currentTier) in 0 until QualityTiers.rank(targetTier) }
            .map { s ->
                val estimate = QualityTiers.estimateSizeBytes(s.durationMs, targetTier)
                RadarCandidate(
                    trackKey = s.trackKey,
                    title = s.title,
                    artist = s.artist,
                    currentTier = s.currentTier,
                    targetTier = targetTier,
                    estimatedSizeBytes = estimate,
                    estimatedDeltaBytes = estimate?.let { it - s.currentFileSizeBytes },
                    // Sharpest first: the dullest measured copies need the upgrade most.
                    currentSharpness = SharpnessRank.score(s.currentTier, cutoffHz = s.cutoffHz, drDb = s.drDb),
                )
            }
            .sortedBy { it.currentSharpness }

    /** Compact `playlistId=value;...` encoding for one DataStore string. */
    fun encodePlaylistPolicies(policies: Map<String, PlaylistQualityPolicy>): String =
        policies.entries.joinToString(";") { "${it.key}=${it.value.encodeValue()}" }

    fun decodePlaylistPolicies(raw: String?): Map<String, PlaylistQualityPolicy> {
        if (raw.isNullOrBlank()) return emptyMap()
        return raw.split(';').mapNotNull { entry ->
            val id = entry.substringBefore('=', "").trim()
            val policy = PlaylistQualityPolicy.decodeValue(entry.substringAfter('=', ""))
            if (id.isBlank() || policy == null) null else id to policy
        }.toMap()
    }
}
