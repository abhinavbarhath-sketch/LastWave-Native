package com.lastwave.app.data.download

import com.lastwave.app.data.local.db.DownloadedTrackEntity
import com.lastwave.app.data.lossless.LosslessMusicApi
import com.lastwave.app.util.ArtistHelper

internal const val QUALITY_RANK_UNKNOWN = 0
internal const val QUALITY_RANK_DATA_SAVER = 1
internal const val QUALITY_RANK_YOUTUBE = 2
internal const val QUALITY_RANK_STANDARD_320 = 3
internal const val QUALITY_RANK_CD_LOSSLESS = 4
internal const val QUALITY_RANK_HI_RES_96 = 5
internal const val QUALITY_RANK_MAX_HI_RES = 6
internal const val QUALITY_RANK_DOLBY_ATMOS = 7

internal fun qualityRankForTarget(qualityId: Int): Int = when (qualityId) {
    LosslessMusicApi.QUALITY_DOLBY_ATMOS -> QUALITY_RANK_DOLBY_ATMOS
    LosslessMusicApi.QUALITY_MAX_HI_RES -> QUALITY_RANK_MAX_HI_RES
    LosslessMusicApi.QUALITY_HI_RES_96 -> QUALITY_RANK_HI_RES_96
    LosslessMusicApi.QUALITY_CD_LOSSLESS -> QUALITY_RANK_CD_LOSSLESS
    LosslessMusicApi.QUALITY_MP3_320 -> QUALITY_RANK_STANDARD_320
    LosslessMusicApi.QUALITY_YOUTUBE -> QUALITY_RANK_YOUTUBE
    LosslessMusicApi.QUALITY_DATA_SAVER -> QUALITY_RANK_DATA_SAVER
    else -> QUALITY_RANK_MAX_HI_RES
}

internal fun qualityRankForTrack(
    formatBadge: String,
    isLossless: Boolean,
    bitrateKbps: Int? = null,
    filePath: String = "",
): Int {
    val badge = formatBadge.uppercase()
    val ext = filePath.substringAfterLast('.', "").lowercase()
    return when {
        "ATMOS" in badge -> QUALITY_RANK_DOLBY_ATMOS
        ("192" in badge || "176.4" in badge || "176" in badge) && ("24" in badge || isLossless || ext == "flac") ->
            QUALITY_RANK_MAX_HI_RES
        ("24-BIT" in badge || "24BIT" in badge || "24/" in badge || "96" in badge || "88.2" in badge) &&
            (isLossless || ext == "flac") -> QUALITY_RANK_HI_RES_96
        isLossless || "FLAC" in badge || "WAV" in badge || "ALAC" in badge || ext == "flac" || ext == "wav" ->
            QUALITY_RANK_CD_LOSSLESS
        "DATA SAVER" in badge || (bitrateKbps != null && bitrateKbps in 1..112) -> QUALITY_RANK_DATA_SAVER
        "OPUS" in badge || "WEBM" in badge || "YT" in badge || "YOUTUBE" in badge ||
            ext == "opus" || ext == "webm" -> QUALITY_RANK_YOUTUBE
        "320" in badge || "M4A" in badge || "AAC" in badge || "MP3" in badge ||
            ext == "m4a" || ext == "mp3" || ext == "aac" -> QUALITY_RANK_STANDARD_320
        else -> QUALITY_RANK_UNKNOWN
    }
}

internal fun qualityRankOf(track: DownloadedTrackEntity): Int =
    qualityRankForTrack(track.formatBadge, track.isLossless, track.bitrateKbps, track.filePath)

internal fun canUpgradeTrack(track: DownloadedTrackEntity, targetQuality: Int): Boolean {
    val currentRank = qualityRankOf(track)
    val targetRank = qualityRankForTarget(targetQuality)
    return currentRank < targetRank
}

internal fun selectUpgradeCandidates(
    tracks: List<DownloadedTrackEntity>,
    targetQuality: Int,
    nonLosslessOnly: Boolean,
): List<DownloadedTrackEntity> {
    val targetRank = qualityRankForTarget(targetQuality)
    return tracks.filter { track ->
        if (nonLosslessOnly && track.isLossless) return@filter false
        val rank = qualityRankOf(track)
        if (nonLosslessOnly) !track.isLossless || rank < targetRank else rank < targetRank
    }
}

internal fun canDowngradeTrack(track: DownloadedTrackEntity, targetQuality: Int): Boolean =
    qualityRankForTarget(targetQuality) < qualityRankOf(track)

internal fun downgradeTargetsForTrack(track: DownloadedTrackEntity): List<Int> =
    listOf(
        LosslessMusicApi.QUALITY_MP3_320,
        LosslessMusicApi.QUALITY_YOUTUBE,
        LosslessMusicApi.QUALITY_DATA_SAVER,
    ).filter { canDowngradeTrack(track, it) }

internal fun selectDowngradeCandidates(
    tracks: List<DownloadedTrackEntity>,
    targetQuality: Int,
): List<DownloadedTrackEntity> = tracks.filter { canDowngradeTrack(it, targetQuality) }

internal fun effectiveDurationMs(track: DownloadedTrackEntity): Long {
    if (track.durationMs > 0L) return track.durationMs
    val bitrate = track.bitrateKbps?.takeIf { it > 0 } ?: return 0L
    if (track.fileSizeBytes <= 0L) return 0L
    // ms = bytes*8 bits / (kbps*1000 bps) * 1000 ms/s = bytes*8/kbps.
    return track.fileSizeBytes * 8L / bitrate
}

internal fun estimatedDownloadSizeBytes(durationMs: Long, targetQuality: Int): Long? {
    if (durationMs <= 0L) return null
    val bitrateKbps = when (targetQuality) {
        LosslessMusicApi.QUALITY_MP3_320 -> 320L
        // Conservative for YouTube Opus/AAC: often ~130-160 kbps, and the
        // estimate should not promise more savings than the file can keep.
        LosslessMusicApi.QUALITY_YOUTUBE -> 160L
        LosslessMusicApi.QUALITY_DATA_SAVER -> 96L
        else -> return null
    }
    return durationMs * bitrateKbps / 8L
}

internal fun estimatedDownloadSizeBytesForTrack(
    track: DownloadedTrackEntity,
    targetQuality: Int,
): Long? = estimatedDownloadSizeBytes(effectiveDurationMs(track), targetQuality)

internal fun estimatedStorageSavingBytes(
    track: DownloadedTrackEntity,
    targetQuality: Int,
): Long? {
    val estimated = estimatedDownloadSizeBytesForTrack(track, targetQuality) ?: return null
    val saving = track.fileSizeBytes - estimated
    return saving.takeIf { it > 0L }
}

/** Outcome of deleting one unwanted on-disk file: gone now, waiting on the
 *  system consent prompt, or refused. */
enum class UnwantedFileDeleteResult {
    Deleted,
    NeedsConsent,
    Failed,
}

/** Another on-disk file that is the same song as a downloaded track (same
 *  normalized title/artist, or the exact download filename) in some other
 *  folder/quality. Switching to it is instant: no re-download. */
data class AlternateDownloadFile(
    val path: String,
    val name: String,
    val sizeBytes: Long,
    val formatBadge: String,
    val bitrateKbps: Int? = null,
    val isLossless: Boolean = false,
    val durationMs: Long = 0L,
    val isCurrent: Boolean = false,
)

/** An audio file inside the download folders that no download row points at:
 *  a leftover quality variant, a copy from another install that sync decided
 *  not to promote, or a file whose row was removed. */
data class OrphanDownloadFile(
    val path: String,
    val name: String,
    val sizeBytes: Long,
    val formatBadge: String,
)

/** The same song downloaded more than once (rows), best version first. */
data class DuplicateDownloadGroup(
    val title: String,
    val artist: String,
    val tracks: List<DownloadedTrackEntity>,
) {
    /** Rows beyond the keeper (first/best). */
    val extras: List<DownloadedTrackEntity> get() = tracks.drop(1)
    val reclaimableBytes: Long get() = extras.sumOf { it.fileSizeBytes }
}

data class CleanupCandidates(
    val duplicateGroups: List<DuplicateDownloadGroup> = emptyList(),
    val orphanFiles: List<OrphanDownloadFile> = emptyList(),
) {
    val unwantedCount: Int get() = duplicateGroups.sumOf { it.extras.size } + orphanFiles.size
    val reclaimableBytes: Long
        get() = duplicateGroups.sumOf { it.reclaimableBytes } + orphanFiles.sumOf { it.sizeBytes }
}

/**
 * Groups rows that are the same recording despite metadata drift ("Song" vs
 * "Song (Remastered)", "A feat. B" vs "A") — the trackKey is exact, so these
 * slipped in as separate downloads. Best quality (then largest) first.
 */
internal fun duplicateDownloadGroups(tracks: List<DownloadedTrackEntity>): List<DuplicateDownloadGroup> =
    tracks
        .groupBy { track ->
            val title = normalizeTrackMatchText(track.title)
            val artist = primaryArtistCandidates(track.artist).lastOrNull()
                ?: normalizeTrackMatchText(track.artist)
            "$title|$artist"
        }
        .values
        .filter { it.size > 1 }
        .map { group ->
            val sorted = group.sortedWith(
                compareByDescending<DownloadedTrackEntity> { qualityRankOf(it) }
                    .thenByDescending { it.fileSizeBytes },
            )
            DuplicateDownloadGroup(
                title = sorted.first().title,
                artist = sorted.first().artist,
                tracks = sorted,
            )
        }
        .sortedByDescending { it.reclaimableBytes }

/**
 * When shared storage contains both a legacy/lossy file and a higher-quality
 * copy of the same song, allow sync to promote the row to the better file
 * rather than locking on whichever file was scanned first.
 */
internal fun shouldReplaceExistingScanEntry(
    existing: DownloadedTrackEntity,
    candidateLossless: Boolean,
    candidateSizeBytes: Long,
    candidateBitrate: Int?,
    candidateFilePath: String,
    candidateFormatBadge: String,
): Boolean {
    val existingRank = qualityRankOf(existing)
    val candidateRank = qualityRankForTrack(candidateFormatBadge, candidateLossless, candidateBitrate, candidateFilePath)
    if (candidateRank > existingRank) return true
    if (candidateRank == existingRank && candidateLossless && !existing.isLossless) return true
    if (candidateRank == existingRank && candidateSizeBytes > existing.fileSizeBytes + 512 * 1024) return true
    return false
}

internal fun extractYouTubeIdFromUrlOrPath(value: String?): String? {
    val raw = value?.trim()?.takeIf { it.isNotBlank() } ?: return null
    if (raw.contains("i.ytimg.com/vi/")) {
        val id = raw.substringAfter("i.ytimg.com/vi/").substringBefore('/').substringBefore('?')
        if (id.length == 11) return id
    }
    val vParam = Regex("""[?&]v=([a-zA-Z0-9_-]{11})""").find(raw)?.groupValues?.get(1)
    if (vParam != null) return vParam
    return TrackDownloadManager.extractSongId(raw.substringBeforeLast('.'))
}

internal fun normalizeTrackMatchText(raw: String): String =
    raw.lowercase()
        .replace(Regex("""\[[a-zA-Z0-9_-]{11}\]"""), "")
        .replace(Regex("""(?i)\s*[\[(](feat\.?|ft\.?|featuring|with|official\s+.*|lyric\s+.*|audio|video|remaster(ed)?(\s+\d{4})?)[\])]"""), "")
        .replace(Regex("""(?i)\s+(feat\.?|ft\.?|featuring)\s+.*$"""), "")
        .replace(Regex("""[^\p{L}\p{N}\s]"""), " ")
        .replace(Regex("""\s+"""), " ")
        .trim()

internal fun primaryArtistCandidates(rawArtist: String): List<String> {
    val trimmed = rawArtist.trim()
    if (trimmed.isBlank()) return emptyList()
    val primary = trimmed
        .split(Regex("""(?i)\s+(feat\.?|ft\.?|featuring|with)\s+"""))
        .firstOrNull().orEmpty()
        .split(',', ';', '&', '/', '、', '×')
        .firstOrNull().orEmpty()
        .trim()
    return listOfNotNull(
        normalizeTrackMatchText(trimmed).takeIf { it.isNotBlank() },
        normalizeTrackMatchText(primary).takeIf { it.isNotBlank() },
    ).distinct()
}

internal fun findMatchingDownloadedTrack(
    entities: List<DownloadedTrackEntity>,
    title: String,
    artist: String,
    videoId: String? = null,
): DownloadedTrackEntity? {
    if (entities.isEmpty()) return null
    val normTitle = normalizeTrackMatchText(title)
    val artistCandidates = primaryArtistCandidates(artist)
    val cleanId = videoId?.trim()?.takeIf { it.length == 11 }

    // 1. Exact case-insensitive match or trackKey match
    val key = TrackDownloadManager.makeDownloadKey(title, artist)
    entities.firstOrNull { it.trackKey == key }?.let { return it }
    entities.firstOrNull {
        it.title.trim().equals(title.trim(), ignoreCase = true) &&
            it.artist.trim().equals(artist.trim(), ignoreCase = true)
    }?.let { return it }

    // 2. Normalized title + artist overlap (handles "feat." / "(Official Audio)" / punctuation diffs)
    if (normTitle.isNotBlank() && artistCandidates.isNotEmpty()) {
        entities.firstOrNull { entity ->
            val entityTitle = normalizeTrackMatchText(entity.title)
            if (entityTitle != normTitle) return@firstOrNull false
            val entityArtists = primaryArtistCandidates(entity.artist)
            entityArtists.any { ea ->
                artistCandidates.any { ta -> ea == ta || ea.contains(ta) || ta.contains(ea) }
            }
        }?.let { return it }
    }

    // 3. YouTube videoId match (when metadata title/artist differ slightly between YT and local tags)
    if (cleanId != null) {
        entities.firstOrNull { entity ->
            extractYouTubeIdFromUrlOrPath(entity.filePath) == cleanId ||
                extractYouTubeIdFromUrlOrPath(entity.artworkUrl) == cleanId
        }?.let { return it }
    }

    return null
}

/**
 * Infers `(artist, album)` from relative subfolders under a download root
 * (e.g. `Artist/Album/Track.flac` -> `"Artist" to "Album"`, `Artist/Track.flac` -> `"Artist" to null`).
 */
internal fun inferArtistAlbumFromSubpathSegments(
    relativeDirs: List<String>,
    knownRootDirs: Set<String> = emptySet(),
): Pair<String?, String?> {
    val cleanDirs = relativeDirs.map { it.trim() }.filter { segment ->
        segment.isNotBlank() &&
            segment !in knownRootDirs &&
            !segment.equals("Singles", ignoreCase = true) &&
            !segment.equals("Music", ignoreCase = true) &&
            !ArtistHelper.isPlayCountOrStat(segment)
    }
    return when {
        cleanDirs.size >= 2 -> cleanDirs[0] to cleanDirs[1]
        cleanDirs.size == 1 -> cleanDirs[0] to null
        else -> null to null
    }
}
