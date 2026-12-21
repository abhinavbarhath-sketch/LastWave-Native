package com.lastwave.app.ui.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lastwave.app.data.download.AlternateDownloadFile
import com.lastwave.app.data.download.CleanupCandidates
import com.lastwave.app.data.download.TrackDownloadManager
import com.lastwave.app.data.download.UnwantedFileDeleteResult
import com.lastwave.app.data.download.canDowngradeTrack
import com.lastwave.app.data.download.canUpgradeTrack
import com.lastwave.app.data.download.hasStoragePermission
import com.lastwave.app.data.local.db.DownloadedTrackDao
import com.lastwave.app.data.local.db.DownloadedTrackEntity
import com.lastwave.app.data.network.NetworkMonitor
import com.lastwave.app.playback.MusicPlayer
import com.lastwave.app.playback.PlayableTrack
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

private fun <T> Flow<T>.withDownloadsFallback(fallback: T): Flow<T> =
    catch { error ->
        android.util.Log.e("DownloadsViewModel", "Downloads storage unavailable", error)
        emit(fallback)
    }

fun DownloadedTrackEntity.toPlayableTrack(): PlayableTrack {
    val bestUrl = when {
        filePath.startsWith("/") && java.io.File(filePath).exists() -> filePath
        !mediaStoreUri.isNullOrBlank() -> mediaStoreUri
        else -> filePath
    }
    val mime = when {
        filePath.endsWith(".flac", ignoreCase = true) || formatBadge.contains("FLAC") -> "audio/flac"
        filePath.endsWith(".m4a", ignoreCase = true) || filePath.endsWith(".mp4", ignoreCase = true) || formatBadge.contains("M4A") -> "audio/mp4"
        filePath.endsWith(".opus", ignoreCase = true) || formatBadge.contains("OPUS") -> "audio/ogg"
        filePath.endsWith(".mp3", ignoreCase = true) || formatBadge.contains("MP3") -> "audio/mpeg"
        else -> "audio/flac"
    }
    return PlayableTrack(
        title = title,
        artist = artist,
        album = album.takeIf { it.isNotBlank() },
        artworkUrl = artworkUrl,
        playbackUrl = bestUrl,
        playbackMimeType = mime,
        durationMs = durationMs.takeIf { it > 0L },
    )
}

data class DownloadedArtist(
    val name: String,
    val tracks: List<DownloadedTrackEntity>,
    val albumCount: Int,
    val artworkUrl: String?,
    val totalSizeBytes: Long,
)

data class DownloadedAlbum(
    val title: String,
    val artist: String,
    val tracks: List<DownloadedTrackEntity>,
    val artworkUrl: String?,
    val totalSizeBytes: Long,
    val totalDurationMs: Long,
)

enum class SongSortOption(val id: String, val label: String) {
    RECENT("recent", "Recently Added"),
    OLDEST("oldest", "Oldest First"),
    TITLE_AZ("title_az", "Title (A-Z)"),
    ARTIST_AZ("artist_az", "Artist (A-Z)"),
    SIZE_DESC("size_desc", "File Size");

    companion object {
        fun fromId(id: String?): SongSortOption = entries.firstOrNull { it.id == id } ?: RECENT
    }
}

enum class ArtistSortOption(val id: String, val label: String) {
    NAME_AZ("name_az", "Name (A-Z)"),
    MOST_SONGS("most_songs", "Most Songs"),
    STORAGE_SIZE("storage_size", "Storage Size");

    companion object {
        fun fromId(id: String?): ArtistSortOption = entries.firstOrNull { it.id == id } ?: NAME_AZ
    }
}

enum class AlbumSortOption(val id: String, val label: String) {
    TITLE_AZ("title_az", "Title (A-Z)"),
    ARTIST_AZ("artist_az", "Artist (A-Z)"),
    MOST_TRACKS("most_tracks", "Most Tracks"),
    RECENT("recent", "Recently Added");

    companion object {
        fun fromId(id: String?): AlbumSortOption = entries.firstOrNull { it.id == id } ?: TITLE_AZ
    }
}

@HiltViewModel
class DownloadsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val downloadedTrackDao: DownloadedTrackDao,
    private val downloadManager: TrackDownloadManager,
    private val musicPlayer: MusicPlayer,
    private val settingsPreferences: com.lastwave.app.data.local.SettingsPreferences,
    private val networkMonitor: NetworkMonitor,
    private val flacQualityCheckStore: com.lastwave.app.data.download.FlacQualityCheckStore,
    private val acoustiQRepairBus: com.lastwave.app.data.download.AcoustiQRepairBus,
) : ViewModel() {

    val isOnline: StateFlow<Boolean> = networkMonitor.isOnline

    sealed interface DeleteEvent {
        /** Android needs the user to approve deleting a file the app doesn't own. */
        class NeedsConsent(val track: DownloadedTrackEntity, val request: android.content.IntentSender) : DeleteEvent

        /** Android needs the user to approve deleting a batch of unowned files. */
        class NeedsBulkConsent(val tracks: List<DownloadedTrackEntity>, val request: android.content.IntentSender) : DeleteEvent

        object Failed : DeleteEvent
    }

    private val _deleteEvents = MutableSharedFlow<DeleteEvent>(extraBufferCapacity = 4)
    val deleteEvents: SharedFlow<DeleteEvent> = _deleteEvents.asSharedFlow()

    private val _localNotices = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val qualityNotices: Flow<String> = kotlinx.coroutines.flow.merge(downloadManager.qualityNotices, _localNotices)

    val flacQualityChecks: StateFlow<Map<String, com.lastwave.app.data.download.StoredFlacCheck>> =
        flacQualityCheckStore.checks.stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            emptyMap(),
        )

    fun checkFlacQuality(track: DownloadedTrackEntity) {
        viewModelScope.launch {
            val report = downloadManager.checkFlacQuality(track)
            _localNotices.tryEmit("${track.title}: ${report.badgeLabel()}")
        }
    }

    val pendingAcoustiQImport: StateFlow<com.lastwave.app.data.download.PendingAcoustiQImport?> =
        acoustiQRepairBus.pending

    private val _acoustiQItems = MutableStateFlow<List<com.lastwave.app.data.download.AcoustiQMatchedItem>>(emptyList())
    val acoustiQItems: StateFlow<List<com.lastwave.app.data.download.AcoustiQMatchedItem>> = _acoustiQItems.asStateFlow()

    private val _acoustiQReportLabel = MutableStateFlow<String?>(null)
    val acoustiQReportLabel: StateFlow<String?> = _acoustiQReportLabel.asStateFlow()

    private val _acoustiQAvailableReports = MutableStateFlow<List<java.io.File>>(emptyList())
    val acoustiQAvailableReports: StateFlow<List<java.io.File>> = _acoustiQAvailableReports.asStateFlow()

    private val _acoustiQScanning = MutableStateFlow(false)
    val acoustiQScanning: StateFlow<Boolean> = _acoustiQScanning.asStateFlow()

    private val _spectrogramState = MutableStateFlow<SpectrogramPreviewState?>(null)
    val spectrogramState: StateFlow<SpectrogramPreviewState?> = _spectrogramState.asStateFlow()

    data class SpectrogramPreviewState(
        val title: String,
        val artist: String,
        val report: com.lastwave.app.data.download.FlacQualityReport? = null,
        val isLoading: Boolean = true,
        val matchedTrack: DownloadedTrackEntity? = null,
        val entryForRepair: com.lastwave.app.data.download.AcoustiQAuditEntry? = null,
    )

    fun refreshAcoustiQReports() {
        viewModelScope.launch(Dispatchers.IO) {
            _acoustiQAvailableReports.value = com.lastwave.app.data.download.AcoustiQBridge.findExportedReports()
        }
    }

    fun consumePendingAcoustiQImport(): com.lastwave.app.data.download.PendingAcoustiQImport? =
        acoustiQRepairBus.consume()

    fun importAcoustiQCsvUri(uri: Uri, label: String = "AcoustiQ CSV") {
        launchDownloadAction("import AcoustiQ CSV") {
            val text = kotlinx.coroutines.withContext(Dispatchers.IO) {
                context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
            }
            if (text.isNullOrBlank()) {
                _localNotices.tryEmit("Could not read CSV file")
                return@launchDownloadAction
            }
            applyAcoustiQEntries(com.lastwave.app.data.download.AcoustiQCsvParser.parse(text), label)
        }
    }

    fun importAcoustiQReportFile(file: java.io.File) {
        launchDownloadAction("import AcoustiQ report file") {
            val text = kotlinx.coroutines.withContext(Dispatchers.IO) {
                runCatching { file.readText(Charsets.UTF_8) }.getOrNull()
            }
            if (text.isNullOrBlank()) {
                _localNotices.tryEmit("Could not read ${file.name}")
                return@launchDownloadAction
            }
            applyAcoustiQEntries(com.lastwave.app.data.download.AcoustiQCsvParser.parse(text), file.name)
        }
    }

    fun applyAcoustiQEntries(
        entries: List<com.lastwave.app.data.download.AcoustiQAuditEntry>,
        label: String,
    ) {
        if (entries.isEmpty()) {
            _localNotices.tryEmit("No audit rows found in $label")
            return
        }
        launchDownloadAction("match AcoustiQ entries") {
            val downloads = kotlinx.coroutines.withContext(Dispatchers.IO) {
                runCatching { downloadedTrackDao.getAllList() }.getOrDefault(emptyList())
            }
            val checks = flacQualityChecks.value
            val matched = com.lastwave.app.data.download.AcoustiQMatcher.matchEntries(entries, downloads, checks)
            // Persist AcoustiQ verdicts on matched tracks so badges update immediately.
            val toSave = LinkedHashMap<String, com.lastwave.app.data.download.StoredFlacCheck>()
            for (item in matched) {
                val track = item.matchedTrack ?: continue
                toSave[track.trackKey] = item.entry.toStoredFlacCheck()
            }
            if (toSave.isNotEmpty()) {
                flacQualityCheckStore.saveStoredChecks(toSave)
            }
            _acoustiQReportLabel.value = label
            _acoustiQItems.value = matched
            _localNotices.tryEmit("Loaded ${matched.size} AcoustiQ track(s)")
        }
    }

    fun runAcoustiQLibraryScan(includeSuspicious: Boolean = false) {
        if (_acoustiQScanning.value) return
        launchDownloadAction("AcoustiQ library STFT scan") {
            _acoustiQScanning.value = true
            try {
                val results = kotlinx.coroutines.withContext(Dispatchers.IO) {
                    val tracks = runCatching { downloadedTrackDao.getAllList() }.getOrDefault(emptyList())
                        .filter { it.isLossless }
                    val out = ArrayList<com.lastwave.app.data.download.AcoustiQMatchedItem>(tracks.size)
                    for (track in tracks) {
                        val report = com.lastwave.app.data.download.FlacQualityChecker.analyzeFile(
                            context, track.trackKey, track.filePath, track.mediaStoreUri,
                        )
                        val existing = flacQualityCheckStore.getCheck(track.trackKey)
                        flacQualityCheckStore.saveReport(report, previousRedownloadHash = existing?.redownloadAttemptedForHash)
                        val verdictKind = report.acoustiQVerdict
                            ?.let { runCatching { com.lastwave.app.data.download.AcoustiQVerdictKind.valueOf(it) }.getOrNull() }
                            ?: when (report.verdict) {
                                com.lastwave.app.data.download.FlacVerdict.VERIFIED_LOSSLESS -> com.lastwave.app.data.download.AcoustiQVerdictKind.GENUINE
                                com.lastwave.app.data.download.FlacVerdict.SUSPECTED_FAKE_LOSSLESS -> com.lastwave.app.data.download.AcoustiQVerdictKind.FAKE
                                com.lastwave.app.data.download.FlacVerdict.INCONCLUSIVE -> com.lastwave.app.data.download.AcoustiQVerdictKind.UNCLEAR
                            }
                        val entry = com.lastwave.app.data.download.AcoustiQAuditEntry(
                            title = track.title,
                            artist = track.artist,
                            album = track.album,
                            formatLabel = track.formatBadge,
                            sampleRateHz = report.sampleRateHz,
                            statedBitDepth = report.bitsPerSample,
                            effectiveBitDepth = if (report.isFake24) 16 else report.bitsPerSample,
                            purityScore = report.purityScore ?: 0,
                            verdictKind = verdictKind,
                            cutoffKhz = report.cutoffKhz,
                            scanMode = "LastWave STFT",
                            audioMd5 = report.audioMd5,
                            filePath = track.filePath,
                        )
                        out += com.lastwave.app.data.download.AcoustiQMatchedItem(
                            entry = entry,
                            matchedTrack = track,
                            matchMethod = com.lastwave.app.data.download.AcoustiQMatchMethod.PATH,
                        )
                    }
                    out
                }
                _acoustiQReportLabel.value = "LastWave STFT Scan"
                _acoustiQItems.value = results
                val flagged = results.count {
                    it.entry.isDefaultRepairTarget || (includeSuspicious && it.entry.isSuspicious)
                }
                _localNotices.tryEmit("STFT scan finished: $flagged flagged of ${results.size}")
            } finally {
                _acoustiQScanning.value = false
            }
        }
    }

    fun inspectTrackSpectrogram(track: DownloadedTrackEntity) {
        _spectrogramState.value = SpectrogramPreviewState(
            title = track.title,
            artist = track.artist,
            isLoading = true,
            matchedTrack = track,
        )
        launchDownloadAction("compute spectrogram") {
            val report = downloadManager.checkFlacQuality(track)
            _spectrogramState.value = SpectrogramPreviewState(
                title = track.title,
                artist = track.artist,
                report = report,
                isLoading = false,
                matchedTrack = track,
            )
        }
    }

    fun inspectAcoustiQItemSpectrogram(item: com.lastwave.app.data.download.AcoustiQMatchedItem) {
        val targetPath = item.matchedTrack?.filePath?.takeIf { it.isNotBlank() } ?: item.entry.filePath
        val targetUri = item.matchedTrack?.mediaStoreUri
        val targetKey = item.matchedTrack?.trackKey ?: item.entry.stableKey
        _spectrogramState.value = SpectrogramPreviewState(
            title = item.entry.title,
            artist = item.entry.artist,
            isLoading = true,
            matchedTrack = item.matchedTrack,
            entryForRepair = item.entry,
        )
        launchDownloadAction("compute AcoustiQ spectrogram") {
            val report = kotlinx.coroutines.withContext(Dispatchers.IO) {
                com.lastwave.app.data.download.FlacQualityChecker.analyzeFile(
                    context = context,
                    trackKey = targetKey,
                    filePath = targetPath,
                    mediaStoreUri = targetUri,
                )
            }
            _spectrogramState.value = SpectrogramPreviewState(
                title = item.entry.title,
                artist = item.entry.artist,
                report = report,
                isLoading = false,
                matchedTrack = item.matchedTrack,
                entryForRepair = item.entry,
            )
        }
    }

    fun dismissSpectrogram() {
        _spectrogramState.value = null
    }

    fun repairAcoustiQItems(items: List<com.lastwave.app.data.download.AcoustiQMatchedItem>) {
        if (items.isEmpty()) return
        launchDownloadAction("repair AcoustiQ flagged tracks") {
            var replaced = 0
            var fresh = 0
            for (item in items) {
                val track = item.matchedTrack
                val issue = "ACOUSTIQ_${item.entry.verdictKind.name}"
                if (track != null) {
                    downloadManager.redownloadFlacTrack(track)
                    replaced++
                    com.lastwave.app.data.download.RepairHistoryStore.record(
                        context = context,
                        title = track.title,
                        artist = track.artist,
                        issue = issue,
                        action = "Repair queued (${item.matchMethod?.label ?: "matched"})",
                    )
                } else {
                    downloadManager.downloadFreshLosslessFromAcoustiQ(item.entry)
                    fresh++
                    com.lastwave.app.data.download.RepairHistoryStore.record(
                        context = context,
                        title = item.entry.title,
                        artist = item.entry.artist,
                        issue = issue,
                        action = "Fresh lossless download queued",
                    )
                }
            }
            _localNotices.tryEmit("Queued $replaced repair(s), $fresh fresh lossless download(s)")
        }
    }

    fun openOrGetAcoustiQ() {
        if (!com.lastwave.app.data.download.AcoustiQBridge.launchAcoustiQ(context)) {
            runCatching {
                val intent = Intent(
                    Intent.ACTION_VIEW,
                    Uri.parse(com.lastwave.app.data.download.AcoustiQBridge.ACOUSTIQ_GITHUB_URL),
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
            }
        }
    }

    fun redownloadFlacTrack(track: DownloadedTrackEntity) {
        viewModelScope.launch {
            downloadManager.redownloadFlacTrack(track)
            _localNotices.tryEmit("Redownloading ${track.title}…")
        }
    }

    suspend fun findLosslessUpgradeCandidates(): List<com.lastwave.app.data.download.UpgradeCandidate> =
        downloadManager.findLosslessUpgradeCandidates()

    fun queueLosslessUpgrades(candidates: List<com.lastwave.app.data.download.UpgradeCandidate>) {
        if (candidates.isEmpty()) return
        viewModelScope.launch {
            var queued = 0
            for (candidate in candidates) {
                if (downloadManager.upgradeTrackWithBackup(candidate)) {
                    queued++
                }
            }
            _localNotices.tryEmit("Queued $queued lossless upgrade(s)")
        }
    }

    private val _hasAudioPermission = MutableStateFlow(downloadManager.hasStoragePermission())
    val hasAudioPermission: StateFlow<Boolean> = _hasAudioPermission.asStateFlow()

    private val _syncEvents = MutableSharedFlow<Int>(extraBufferCapacity = 4)
    val syncEvents: SharedFlow<Int> = _syncEvents.asSharedFlow()

    private val _upgradeEvents = MutableSharedFlow<Int>(extraBufferCapacity = 4)
    val upgradeEvents: SharedFlow<Int> = _upgradeEvents.asSharedFlow()

    private val _downgradeEvents = MutableSharedFlow<Int>(extraBufferCapacity = 4)
    val downgradeEvents: SharedFlow<Int> = _downgradeEvents.asSharedFlow()

    private val _fileSwitchEvents = MutableSharedFlow<Boolean>(extraBufferCapacity = 4)
    val fileSwitchEvents: SharedFlow<Boolean> = _fileSwitchEvents.asSharedFlow()

    private val _fileDeleteEvents = MutableSharedFlow<UnwantedFileDeleteResult>(extraBufferCapacity = 4)
    val fileDeleteEvents: SharedFlow<UnwantedFileDeleteResult> = _fileDeleteEvents.asSharedFlow()

    private val _repairScanEvents = MutableSharedFlow<Int>(extraBufferCapacity = 4)
    val repairScanEvents: SharedFlow<Int> = _repairScanEvents.asSharedFlow()

    private val _spectralScanRunning = MutableStateFlow(false)
    val spectralScanRunning: StateFlow<Boolean> = _spectralScanRunning.asStateFlow()

    private val _spectralScanEvents = MutableSharedFlow<Int>(extraBufferCapacity = 4)
    val spectralScanEvents: SharedFlow<Int> = _spectralScanEvents.asSharedFlow()

    private val _loudnessScanProgress = MutableStateFlow<Pair<Int, Int>?>(null)
    val loudnessScanProgress: StateFlow<Pair<Int, Int>?> = _loudnessScanProgress.asStateFlow()

    private val _loudnessScanEvents = MutableSharedFlow<Int>(extraBufferCapacity = 4)
    val loudnessScanEvents: SharedFlow<Int> = _loudnessScanEvents.asSharedFlow()

    val repairHistory: StateFlow<List<com.lastwave.app.data.download.RepairHistoryEntry>> =
        com.lastwave.app.data.download.RepairHistoryStore.entriesFlow(context)
            .withDownloadsFallback(emptyList())
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val loudnessCacheCount: StateFlow<Int> =
        com.lastwave.app.playback.LoudnessCacheStore.entriesFlow(context)
            .withDownloadsFallback(emptyMap())
            .map { it.size }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    private val _cleanupCandidates = MutableStateFlow<CleanupCandidates?>(null)
    val cleanupCandidates: StateFlow<CleanupCandidates?> = _cleanupCandidates.asStateFlow()

    val downloadedTracks: StateFlow<List<DownloadedTrackEntity>> =
        downloadedTrackDao.getAll().withDownloadsFallback(emptyList()).stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            emptyList(),
        )

    // Counter strings ("15 ml listens", "Track 16", ...) must never surface as
    // artists/albums. They collapse to "Unknown Artist" so one corrupted album
    // can't fan out into N artists / N single-track albums in the UI.
    private fun displayArtist(raw: String): String {
        val trimmed = raw.trim()
        return if (trimmed.isBlank() ||
            com.lastwave.app.util.ArtistHelper.isPlayCountOrStat(trimmed)
        ) {
            "Unknown Artist"
        } else {
            trimmed
        }
    }

    private fun isUsableAlbum(raw: String): Boolean {
        val trimmed = raw.trim()
        return trimmed.isNotBlank() &&
            !trimmed.equals("Singles", ignoreCase = true) &&
            !com.lastwave.app.util.ArtistHelper.isPlayCountOrStat(trimmed)
    }

    val downloadedArtists: StateFlow<List<DownloadedArtist>> = downloadedTracks.map { tracks ->
        tracks.groupBy { displayArtist(it.artist) }
            .map { (artistName, artistTracks) ->
                val uniqueAlbums = artistTracks.map { it.album.trim() }
                    .filter { isUsableAlbum(it) }
                    .map { it.lowercase() }
                    .distinct()
                val latestArtwork = artistTracks.firstOrNull { !it.artworkUrl.isNullOrBlank() }?.artworkUrl
                val totalSize = artistTracks.sumOf { it.fileSizeBytes }
                DownloadedArtist(
                    name = artistName,
                    tracks = artistTracks,
                    albumCount = uniqueAlbums.size,
                    artworkUrl = latestArtwork,
                    totalSizeBytes = totalSize,
                )
            }
            .sortedBy { it.name.lowercase() }
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val downloadedAlbums: StateFlow<List<DownloadedAlbum>> = downloadedTracks.map { tracks ->
        val albumsList = mutableListOf<DownloadedAlbum>()
        val tracksWithAlbum = tracks.filter { isUsableAlbum(it.album) }
        val byTitle = tracksWithAlbum.groupBy { it.album.trim().lowercase() }
        for ((_, sameTitleTracks) in byTitle) {
            val artistClusters = mutableListOf<MutableList<DownloadedTrackEntity>>()
            for (track in sameTitleTracks) {
                // Stat artists all normalize to the same bucket so they never
                // split one album into N single-track albums.
                val normArtist = displayArtist(track.artist).lowercase()
                val cluster = artistClusters.firstOrNull { cluster ->
                    cluster.any { existing ->
                        val existingNorm = displayArtist(existing.artist).lowercase()
                        if (normArtist == "unknown artist" || existingNorm == "unknown artist") {
                            true
                        } else {
                            existingNorm == normArtist ||
                                existingNorm.contains(normArtist) ||
                                normArtist.contains(existingNorm)
                        }
                    }
                }
                if (cluster != null) {
                    cluster.add(track)
                } else {
                    artistClusters.add(mutableListOf(track))
                }
            }
            for (clusterTracks in artistClusters) {
                val albumTitle = clusterTracks.first().album.trim()
                val dominantArtist = clusterTracks.groupBy { displayArtist(it.artist) }
                    .maxByOrNull { it.value.size }?.key ?: displayArtist(clusterTracks.first().artist)
                val latestArtwork = clusterTracks.firstOrNull { !it.artworkUrl.isNullOrBlank() }?.artworkUrl
                val totalSize = clusterTracks.sumOf { it.fileSizeBytes }
                val totalDuration = clusterTracks.sumOf { it.durationMs }
                albumsList.add(
                    DownloadedAlbum(
                        title = albumTitle,
                        artist = dominantArtist,
                        tracks = clusterTracks,
                        artworkUrl = latestArtwork,
                        totalSizeBytes = totalSize,
                        totalDurationMs = totalDuration,
                    ),
                )
            }
        }
        albumsList.sortedBy { it.title.lowercase() }
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val totalBytes: StateFlow<Long?> =
        downloadedTrackDao.totalBytes().withDownloadsFallback(0L).stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            0L,
        )

    val activeDownloads: StateFlow<Map<String, com.lastwave.app.data.download.DownloadProgress>> =
        downloadManager.downloads

    val downloadLyrics: StateFlow<Boolean> =
        settingsPreferences.settings
            .map { it.downloadLyrics }
            .withDownloadsFallback(true)
            .stateIn(
                viewModelScope,
                SharingStarted.WhileSubscribed(5_000),
                true,
            )

    val songSort: StateFlow<SongSortOption> =
        settingsPreferences.settings
            .map { SongSortOption.fromId(it.downloadSongSort) }
            .withDownloadsFallback(SongSortOption.RECENT)
            .stateIn(
                viewModelScope,
                SharingStarted.WhileSubscribed(5_000),
                SongSortOption.RECENT,
            )

    val artistSort: StateFlow<ArtistSortOption> =
        settingsPreferences.settings
            .map { ArtistSortOption.fromId(it.downloadArtistSort) }
            .withDownloadsFallback(ArtistSortOption.NAME_AZ)
            .stateIn(
                viewModelScope,
                SharingStarted.WhileSubscribed(5_000),
                ArtistSortOption.NAME_AZ,
            )

    val albumSort: StateFlow<AlbumSortOption> =
        settingsPreferences.settings
            .map { AlbumSortOption.fromId(it.downloadAlbumSort) }
            .withDownloadsFallback(AlbumSortOption.TITLE_AZ)
            .stateIn(
                viewModelScope,
                SharingStarted.WhileSubscribed(5_000),
                AlbumSortOption.TITLE_AZ,
            )

    val downloadFolder: StateFlow<String> =
        settingsPreferences.settings
            .map { it.downloadFolder }
            .withDownloadsFallback(com.lastwave.app.data.local.DEFAULT_DOWNLOAD_FOLDER)
            .stateIn(
                viewModelScope,
                SharingStarted.WhileSubscribed(5_000),
                com.lastwave.app.data.local.DEFAULT_DOWNLOAD_FOLDER,
            )

    fun setDownloadFolder(name: String) {
        launchDownloadAction("update download folder") {
            settingsPreferences.setDownloadFolder(name)
        }
    }

    /** Persisted SAF tree Uri for the custom download location
     *  (e.g. a folder on the SD card). Blank = default Music/<folder>. */
    val downloadTreeUri: StateFlow<String> =
        settingsPreferences.settings
            .map { it.downloadTreeUri }
            .withDownloadsFallback("")
            .stateIn(
                viewModelScope,
                SharingStarted.WhileSubscribed(5_000),
                "",
            )

    fun setDownloadTreeUri(uriString: String) {
        launchDownloadAction("update download location") {
            settingsPreferences.setDownloadTreeUri(uriString)
        }
    }

    fun clearDownloadTreeUri() {
        launchDownloadAction("reset download location") {
            com.lastwave.app.data.download.SafTreeFiles.releasePersistedAccess(
                context,
                downloadTreeUri.value,
            )
            settingsPreferences.setDownloadTreeUri("")
        }
    }

    /** Synchronous persisted-grant check for the custom location. */
    fun isCustomLocationUsableNow(): Boolean =
        com.lastwave.app.data.download.SafTreeFiles.hasPersistedAccess(
            context,
            downloadTreeUri.value,
        )

    /** Human-readable label ("SD card › Music/LastWave"), or null when the
     *  default location is active or the grant was lost. */
    fun describeCustomLocation(): String? =
        com.lastwave.app.data.download.SafTreeFiles.describeLocation(
            context,
            downloadTreeUri.value,
        )

    val downloadStructure: StateFlow<com.lastwave.app.data.local.DownloadFolderStructure> =
        settingsPreferences.settings
            .map { it.downloadStructure }
            .withDownloadsFallback(com.lastwave.app.data.local.DownloadFolderStructure.FLAT)
            .stateIn(
                viewModelScope,
                SharingStarted.WhileSubscribed(5_000),
                com.lastwave.app.data.local.DownloadFolderStructure.FLAT,
            )

    val useAlbumArtistForFolders: StateFlow<Boolean> =
        settingsPreferences.settings
            .map { it.useAlbumArtistForFolders }
            .withDownloadsFallback(true)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    val primaryArtistOnly: StateFlow<Boolean> =
        settingsPreferences.settings
            .map { it.primaryArtistOnly }
            .withDownloadsFallback(true)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    fun setDownloadStructure(structure: com.lastwave.app.data.local.DownloadFolderStructure) {
        launchDownloadAction("update folder structure") {
            settingsPreferences.setDownloadStructure(structure)
        }
    }

    fun setUseAlbumArtistForFolders(enabled: Boolean) {
        launchDownloadAction("update album-artist folders") {
            settingsPreferences.setUseAlbumArtistForFolders(enabled)
        }
    }

    fun setPrimaryArtistOnly(enabled: Boolean) {
        launchDownloadAction("update primary-artist filter") {
            settingsPreferences.setPrimaryArtistOnly(enabled)
        }
    }

    val downloadQuality: StateFlow<Int> =
        settingsPreferences.settings
            .map { it.downloadQuality }
            .withDownloadsFallback(com.lastwave.app.data.lossless.LosslessMusicApi.QUALITY_MAX_HI_RES)
            .stateIn(
                viewModelScope,
                SharingStarted.WhileSubscribed(5_000),
                com.lastwave.app.data.lossless.LosslessMusicApi.QUALITY_MAX_HI_RES,
            )

    init {
        syncStorageDownloads(notifyResult = false)
        viewModelScope.launch {
            downloadManager.upgradeConsentEvents.collect { (oldTrack, sender) ->
                _deleteEvents.emit(DeleteEvent.NeedsConsent(oldTrack, sender))
            }
        }
    }

    fun upgradeTrack(
        track: DownloadedTrackEntity,
        targetQuality: Int?,
        strictQuality: Boolean = false,
    ) {
        downloadManager.upgradeTrack(
            track = track,
            targetQuality = targetQuality,
            strictQuality = strictQuality,
        )
    }

    fun repairTrack(
        track: DownloadedTrackEntity,
        targetQuality: Int? = null,
        strictQuality: Boolean = false,
    ) {
        downloadManager.repairDownloadedTrack(
            track = track,
            qualityOverride = targetQuality,
            strictQuality = strictQuality,
        )
    }

    fun upgradeAllDownloads(targetQuality: Int, nonLosslessOnly: Boolean) {
        val currentTracks = downloadedTracks.value
        val count = downloadManager.upgradeDownloads(currentTracks, targetQuality, nonLosslessOnly)
        _upgradeEvents.tryEmit(count)
    }

    fun downgradeTrack(track: DownloadedTrackEntity, targetQuality: Int) {
        downloadManager.downgradeTrack(track, targetQuality)
    }

    fun downgradeAllDownloads(targetQuality: Int) {
        val count = downloadManager.downgradeDownloads(downloadedTracks.value, targetQuality)
        _downgradeEvents.tryEmit(count)
    }

    /** One quality picker for a single song: routes to the upgrade or shrink
     *  replacement pass depending on which side of the current tier it is. */
    fun changeTrackQuality(track: DownloadedTrackEntity, targetQuality: Int) {
        when {
            canDowngradeTrack(track, targetQuality) -> downgradeTrack(track, targetQuality)
            canUpgradeTrack(track, targetQuality) -> upgradeTrack(track, targetQuality)
        }
    }

    suspend fun alternateFiles(track: DownloadedTrackEntity): List<AlternateDownloadFile> =
        downloadManager.alternateFilesForTrack(track)

    fun switchTrackFile(track: DownloadedTrackEntity, path: String) {
        viewModelScope.launch {
            val ok = runCatching { downloadManager.switchTrackToFile(track, path) }
                .getOrDefault(false)
            _fileSwitchEvents.tryEmit(ok)
        }
    }

    fun deleteAlternateFile(path: String) {
        viewModelScope.launch {
            val result = runCatching { downloadManager.deleteAlternateFile(path) }
                .getOrDefault(UnwantedFileDeleteResult.Failed)
            _fileDeleteEvents.tryEmit(result)
        }
    }

    fun loadCleanupCandidates() {
        viewModelScope.launch {
            _cleanupCandidates.value = runCatching { downloadManager.cleanupCandidates() }.getOrNull()
        }
    }

    fun deleteCleanup(tracksToDelete: List<DownloadedTrackEntity>, orphanPaths: List<String>) {
        _cleanupCandidates.value = null
        launchDownloadAction("delete leftover download files") {
            val pendingConsent = mutableListOf<DownloadedTrackEntity>()
            var anyHardFailure = false
            for (track in tracksToDelete) {
                when (downloadManager.deleteDownloadedTrack(track)) {
                    TrackDownloadManager.DeleteDownloadResult.Deleted -> Unit
                    is TrackDownloadManager.DeleteDownloadResult.NeedsUserConsent -> pendingConsent += track
                    TrackDownloadManager.DeleteDownloadResult.Failed -> anyHardFailure = true
                }
            }
            for (path in orphanPaths.distinct()) {
                if (!downloadManager.deleteFileDirectly(path)) {
                    pendingConsent += DownloadedTrackEntity(
                        id = -1L,
                        trackKey = "",
                        title = java.io.File(path).nameWithoutExtension,
                        artist = "",
                        filePath = path,
                    )
                }
            }
            if (pendingConsent.isNotEmpty()) {
                val request = downloadManager.consentDeleteRequestFor(pendingConsent)
                if (request != null) {
                    _deleteEvents.emit(DeleteEvent.NeedsBulkConsent(pendingConsent, request))
                } else {
                    _deleteEvents.emit(DeleteEvent.Failed)
                }
            } else if (anyHardFailure) {
                _deleteEvents.emit(DeleteEvent.Failed)
            }
        }
    }

    fun refreshAudioPermission() {
        _hasAudioPermission.value = downloadManager.hasStoragePermission()
    }

    fun syncStorageDownloads(notifyResult: Boolean = false) {
        _hasAudioPermission.value = downloadManager.hasStoragePermission()
        launchDownloadAction("sync downloads from storage") {
            downloadManager.restoreDownloadsAfterReinstall()
            val imported = downloadManager.syncDownloadsFromStorageWithCount()
            if (notifyResult) {
                _syncEvents.emit(imported)
            }
        }
    }

    fun scanAndRepairCorruptDownloads() {
        launchDownloadAction("scan and repair corrupt downloads") {
            val queued = downloadManager.scanAndRepairCorruptDownloads()
            _repairScanEvents.emit(queued)
        }
    }

    fun scanLibrarySpectralFakeLossless(autoRepair: Boolean = true) {
        if (_spectralScanRunning.value) return
        launchDownloadAction("spectral fake-lossless scan") {
            _spectralScanRunning.value = true
            try {
                val flagged = downloadManager.scanLibrarySpectralFakeLossless(autoRepair = autoRepair)
                _spectralScanEvents.emit(flagged)
            } finally {
                _spectralScanRunning.value = false
            }
        }
    }

    fun scanLibraryLoudness() {
        if (_loudnessScanProgress.value != null) return
        launchDownloadAction("offline library LUFS scan") {
            try {
                val scanned = downloadManager.scanLibraryLoudness { done, total ->
                    _loudnessScanProgress.value = done to total
                }
                _loudnessScanEvents.emit(scanned)
            } finally {
                _loudnessScanProgress.value = null
            }
        }
    }

    fun clearRepairHistory() {
        launchDownloadAction("clear repair history") {
            com.lastwave.app.data.download.RepairHistoryStore.clear(context)
        }
    }

    fun setDownloadLyrics(enabled: Boolean) {
        launchDownloadAction("toggle download lyrics") {
            settingsPreferences.setDownloadLyrics(enabled)
        }
    }

    fun setSongSort(option: SongSortOption) {
        launchDownloadAction("update song sort") {
            settingsPreferences.setDownloadSongSort(option.id)
        }
    }

    fun setArtistSort(option: ArtistSortOption) {
        launchDownloadAction("update artist sort") {
            settingsPreferences.setDownloadArtistSort(option.id)
        }
    }

    fun setAlbumSort(option: AlbumSortOption) {
        launchDownloadAction("update album sort") {
            settingsPreferences.setDownloadAlbumSort(option.id)
        }
    }

    private fun launchDownloadAction(action: String, block: suspend () -> Unit) =
        viewModelScope.launch {
            try {
                block()
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Exception) {
                android.util.Log.e("DownloadsViewModel", "Failed to $action", error)
            } catch (error: LinkageError) {
                android.util.Log.e("DownloadsViewModel", "Unsupported platform action: $action", error)
            }
        }

    fun cancelDownload(key: String) {
        try {
            downloadManager.cancelDownload(key)
        } catch (error: Exception) {
            android.util.Log.e("DownloadsViewModel", "Failed to cancel download", error)
        } catch (error: LinkageError) {
            android.util.Log.e("DownloadsViewModel", "Download cancellation unsupported", error)
        }
    }

    fun cancelAllDownloads() {
        try {
            downloadManager.cancelAllDownloads()
        } catch (error: Exception) {
            android.util.Log.e("DownloadsViewModel", "Failed to cancel all downloads", error)
        } catch (error: LinkageError) {
            android.util.Log.e("DownloadsViewModel", "Download cancellation unsupported", error)
        }
    }

    fun deleteTrack(track: DownloadedTrackEntity) {
        launchDownloadAction("delete download") {
            when (val result = downloadManager.deleteDownloadedTrack(track)) {
                TrackDownloadManager.DeleteDownloadResult.Deleted -> Unit
                is TrackDownloadManager.DeleteDownloadResult.NeedsUserConsent ->
                    _deleteEvents.emit(DeleteEvent.NeedsConsent(track, result.request))
                TrackDownloadManager.DeleteDownloadResult.Failed -> _deleteEvents.emit(DeleteEvent.Failed)
            }
        }
    }

    fun onDeleteConsentResult(track: DownloadedTrackEntity, approved: Boolean) {
        if (!approved) return
        launchDownloadAction("finish delete") {
            if (!downloadManager.finishConsentedDelete(track)) _deleteEvents.emit(DeleteEvent.Failed)
        }
    }

    fun onBulkDeleteConsentResult(tracks: List<DownloadedTrackEntity>, approved: Boolean) {
        if (!approved) return
        launchDownloadAction("finish bulk delete") {
            val allOk = if (tracks.all { it.id > 0L }) {
                downloadManager.finishConsentedClearAllDownloads(tracks)
            } else {
                var ok = true
                for (t in tracks) {
                    if (!downloadManager.finishConsentedDelete(t)) ok = false
                }
                ok
            }
            if (!allOk) _deleteEvents.emit(DeleteEvent.Failed)
        }
    }

    fun deleteHistoryRecordOnly(track: DownloadedTrackEntity) {
        launchDownloadAction("delete download history") {
            downloadManager.removeFromHistoryOnly(track)
        }
    }

    fun clearAll() {
        launchDownloadAction("clear downloads") {
            when (val result = downloadManager.clearAllDownloadsWithConsent()) {
                TrackDownloadManager.ClearAllDownloadsResult.Cleared -> Unit
                is TrackDownloadManager.ClearAllDownloadsResult.NeedsUserConsent ->
                    _deleteEvents.emit(DeleteEvent.NeedsBulkConsent(result.tracks, result.request))
                TrackDownloadManager.ClearAllDownloadsResult.Failed ->
                    _deleteEvents.emit(DeleteEvent.Failed)
            }
        }
    }

    fun clearHistoryOnly() {
        launchDownloadAction("clear download history") {
            downloadManager.clearHistoryOnly()
        }
    }

    fun playTrack(track: DownloadedTrackEntity, queue: List<DownloadedTrackEntity>? = null) {
        val currentTracks = queue ?: downloadedTracks.value
        val playables = currentTracks.map { it.toPlayableTrack() }
        val startIndex = currentTracks.indexOfFirst { it.id == track.id }
            .takeIf { it >= 0 }
            ?: currentTracks.indexOfFirst {
                it.title.equals(track.title, ignoreCase = true) &&
                it.artist.equals(track.artist, ignoreCase = true)
            }.coerceAtLeast(0)

        try {
            if (playables.isNotEmpty()) {
                musicPlayer.playQueue(
                    tracks = playables,
                    startIndex = startIndex,
                    sourceLabel = "Downloads",
                )
            } else {
                musicPlayer.play(track.toPlayableTrack(), sourceLabel = "Downloads")
            }
        } catch (error: Exception) {
            android.util.Log.e("DownloadsViewModel", "Could not play download", error)
        } catch (error: LinkageError) {
            android.util.Log.e("DownloadsViewModel", "Playback unsupported on this device", error)
        }
    }

    fun playTracks(tracks: List<DownloadedTrackEntity>, startIndex: Int = 0, startShuffled: Boolean = false) {
        if (tracks.isEmpty()) return
        val playables = tracks.map { it.toPlayableTrack() }
        val actualStartIndex = if (startShuffled) playables.indices.random() else startIndex.coerceIn(0, playables.size - 1)
        try {
            musicPlayer.playQueue(
                tracks = playables,
                startIndex = actualStartIndex,
                sourceLabel = "Downloads",
                startShuffled = startShuffled,
            )
        } catch (error: Exception) {
            android.util.Log.e("DownloadsViewModel", "Could not play tracks queue", error)
        } catch (error: LinkageError) {
            android.util.Log.e("DownloadsViewModel", "Playback unsupported on this device", error)
        }
    }

    fun playNext(track: DownloadedTrackEntity) {
        try {
            musicPlayer.playNext(track.toPlayableTrack())
        } catch (error: Exception) {
            android.util.Log.e("DownloadsViewModel", "Could not add to play next", error)
        } catch (error: LinkageError) {
            android.util.Log.e("DownloadsViewModel", "Playback unsupported on this device", error)
        }
    }

    fun addToQueue(track: DownloadedTrackEntity) {
        try {
            musicPlayer.addToQueue(track.toPlayableTrack())
        } catch (error: Exception) {
            android.util.Log.e("DownloadsViewModel", "Could not add to queue", error)
        } catch (error: LinkageError) {
            android.util.Log.e("DownloadsViewModel", "Playback unsupported on this device", error)
        }
    }

    fun playAll(startShuffled: Boolean = false) {
        val currentTracks = downloadedTracks.value
        if (currentTracks.isEmpty()) return
        playTracks(currentTracks, startIndex = 0, startShuffled = startShuffled)
    }

    fun openInFileManager() {
        // Custom SAF location: hand its tree Uri to a file manager instead
        // of the default Music/<folder> path.
        val tree = downloadTreeUri.value
        if (tree.isNotBlank() &&
            com.lastwave.app.data.download.SafTreeFiles.hasPersistedAccess(context, tree)
        ) {
            try {
                val treeUri = Uri.parse(tree)
                val label = describeCustomLocation() ?: tree
                val intent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(treeUri, android.provider.DocumentsContract.Document.MIME_TYPE_DIR)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(
                    Intent.createChooser(intent, context.getString(com.lastwave.app.R.string.dl_open_location, label))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            } catch (e: Exception) {
                // No handler installed — stay put rather than opening the
                // wrong (default) folder.
            } catch (error: LinkageError) {
                // Some custom ROMs omit the expected storage activity.
            }
            return
        }
        try {
            val folder = com.lastwave.app.data.local.sanitizeDownloadFolderName(downloadFolder.value)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(Uri.parse(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC).path + "/$folder"), "resource/folder")
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            context.startActivity(Intent.createChooser(intent, context.getString(com.lastwave.app.R.string.dl_open_folder, folder)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            // Fallback
        } catch (error: LinkageError) {
            // Some custom ROMs omit the expected storage activity.
        }
    }
}
