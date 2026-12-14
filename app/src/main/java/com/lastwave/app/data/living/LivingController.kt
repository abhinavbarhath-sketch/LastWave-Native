package com.lastwave.app.data.living

import android.content.Context
import android.content.pm.PackageManager
import com.lastwave.app.data.download.RepairHistoryStore
import com.lastwave.app.data.download.TrackDownloadManager
import com.lastwave.app.data.local.db.DownloadedTrackDao
import com.lastwave.app.data.local.db.DownloadedTrackEntity
import com.lastwave.app.data.local.db.ListeningHistoryDao
import com.lastwave.app.data.local.db.RelatedGraphDao
import com.lastwave.app.data.local.db.RelatedGraphEdgeEntity
import com.lastwave.app.data.local.db.listeningTrackKey
import com.lastwave.app.data.otherworldly.OtherworldlyController
import com.lastwave.app.data.otherworldly.StoredCapsule
import com.lastwave.app.data.otherworldly.TasteSnapshot
import com.lastwave.app.data.otherworldly.engine.TrackStat
import com.lastwave.app.data.playlist.PlaylistRepository
import com.lastwave.app.data.playlist.SavedPlaylist
import com.lastwave.app.data.repository.NowPlayingPaletteExtractor
import com.lastwave.app.data.repository.LivingWeatherTint
import com.lastwave.app.data.repository.ThemeRepository
import com.lastwave.app.data.generate.GeneratedTrack
import com.lastwave.app.data.generate.sameSongAs
import com.lastwave.app.playback.MusicPlayer
import com.lastwave.app.playback.PlayableTrack
import com.lastwave.app.playback.otherworldly.DeafBandController
import com.lastwave.app.playback.rhythm.FluidRhythmEngine
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.Calendar
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs

data class TransitionVisualEvent(
    val id: Long,
    val trackKey: String,
    val isSeek: Boolean,
    val isAutomix: Boolean,
)

data class ParticleBurstRequest(
    val id: Long,
    val kind: ParticleKind,
    val xFraction: Float = 0.5f,
    val yFraction: Float = 0.5f,
)

data class ArCoreCapabilityStatus(
    val supported: Boolean,
    val reason: String,
)

object ArCoreCapability {
    fun check(context: Context): ArCoreCapabilityStatus {
        val hasCameraAr = context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_AR)
        val hasArCoreApk = runCatching {
            context.packageManager.getPackageInfo("com.google.ar.core", 0)
            true
        }.getOrDefault(false)
        val hasSdkClass = runCatching {
            Class.forName("com.google.ar.core.Session")
            true
        }.getOrDefault(false)
        val reason = when {
            !hasCameraAr -> "Device lacks hardware AR camera feature flag (FEATURE_CAMERA_AR)."
            !hasSdkClass -> "ARCore SDK runtime is not bundled in this build (NEXT horizon gate)."
            !hasArCoreApk -> "Google Play Services for AR is not installed."
            else -> "ARCore ready."
        }
        return ArCoreCapabilityStatus(supported = hasCameraAr && hasSdkClass && hasArCoreApk, reason = reason)
    }
}

@Singleton
class LivingController @Inject constructor(
    @ApplicationContext private val context: Context,
    private val playerProvider: dagger.Lazy<MusicPlayer>,
    private val playlistRepository: PlaylistRepository,
    private val downloadedTrackDao: DownloadedTrackDao,
    private val downloadManagerProvider: dagger.Lazy<TrackDownloadManager>,
    private val historyDao: ListeningHistoryDao,
    private val relatedGraphDao: RelatedGraphDao,
    private val otherworldlyController: OtherworldlyController,
    private val themeRepository: ThemeRepository,
    private val paletteExtractor: NowPlayingPaletteExtractor,
    private val deafBandController: DeafBandController,
) {
    private val player get() = playerProvider.get()
    private val downloadManager get() = downloadManagerProvider.get()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val store = LivingStore(context)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val storeMutex = Mutex()

    private val _prefs = MutableStateFlow(LivingPrefs())
    val prefs: StateFlow<LivingPrefs> = _prefs.asStateFlow()

    private val _transitionEvents = MutableSharedFlow<TransitionVisualEvent>(extraBufferCapacity = 8)
    val transitionEvents: SharedFlow<TransitionVisualEvent> = _transitionEvents.asSharedFlow()

    private val _particleBursts = MutableSharedFlow<ParticleBurstRequest>(extraBufferCapacity = 16)
    val particleBursts: SharedFlow<ParticleBurstRequest> = _particleBursts.asSharedFlow()

    val bandLevels = deafBandController.levels
    val playerState get() = player.state
    val signalPath get() = player.signalPath
    val otherworldlyPrefs get() = otherworldlyController.prefs

    init {
        scope.launch {
            store.prefs.collect { p ->
                _prefs.value = p
                syncAnalyzers(p)
            }
        }
        scope.launch { observeLivingThemeClock() }
        scope.launch { observePlaybackTransitions() }
        scope.launch { observeParticleEvents() }
    }

    fun updatePrefs(transform: (LivingPrefs) -> LivingPrefs) {
        scope.launch { storeMutex.withLock { store.update(transform) } }
    }

    private fun syncAnalyzers(p: LivingPrefs) {
        val needsBands = p.acousticGlass || p.breathingShell || p.singingTypography ||
            p.vinylRitualForLocal || p.vinylRitualAlways || p.playerHardwareSkin != "off"
        deafBandController.setSourceEnabled("living", needsBands)
        FluidRhythmEngine.setSourceEnabled("living_shell", p.breathingShell)
    }

    private suspend fun observeLivingThemeClock() {
        val ticker = kotlinx.coroutines.flow.flow {
            while (true) {
                emit(Calendar.getInstance().get(Calendar.HOUR_OF_DAY))
                delay(60_000L)
            }
        }
        combine(
            prefs.map { it.livingThemes }.distinctUntilChanged(),
            otherworldlyController.prefs.map { it.sleepDescent }.distinctUntilChanged(),
            ticker,
        ) { enabled, sleepDescent, hour ->
            LivingWeatherTint(enabled = enabled, hourOfDay = hour, sleepDescentActive = sleepDescent)
        }.collect { tint ->
            themeRepository.setLivingWeather(tint)
        }
    }

    private suspend fun observePlaybackTransitions() {
        var prevKey: String? = null
        var prevPos = 0L
        var seq = 0L
        player.state.collect { state ->
            val track = state.current
            val key = track?.let { it.videoId ?: "${it.title}|${it.artist}" }
            val isAutomix = state.deckBlendTelemetry.isBlendingActive || state.isCrossfading
            if (key != null && prevKey != null && key != prevKey) {
                _transitionEvents.tryEmit(TransitionVisualEvent(++seq, key, isSeek = false, isAutomix = isAutomix))
            } else if (key != null && key == prevKey && abs(state.positionMs - prevPos) > 2_500L && state.isPlaying) {
                _transitionEvents.tryEmit(TransitionVisualEvent(++seq, key, isSeek = true, isAutomix = false))
            }
            prevKey = key
            prevPos = state.positionMs
        }
    }

    private suspend fun observeParticleEvents() {
        // Download completions -> rising bubbles
        scope.launch {
            val finishedKeys = HashSet<String>()
            downloadManager.downloads.collect { map ->
                if (!prefs.value.particleGrammar) return@collect
                for ((k, prog) in map) {
                    if (prog.isFinished && prog.error == null && finishedKeys.add(k)) {
                        emitBurst(ParticleKind.DOWNLOAD_BUBBLE, 0.8f, 0.85f)
                    }
                }
            }
        }
        // Playlist creations/updates -> sleeve into rack
        var skipFirst = true
        playlistRepository.changes.collect {
            if (skipFirst) {
                skipFirst = false
                return@collect
            }
            if (prefs.value.particleGrammar) {
                emitBurst(ParticleKind.SLEEVE_RACK, 0.5f, 0.82f)
            }
        }
    }

    fun emitBurst(kind: ParticleKind, xFraction: Float = 0.5f, yFraction: Float = 0.5f) {
        if (!prefs.value.particleGrammar) return
        _particleBursts.tryEmit(ParticleBurstRequest(System.nanoTime(), kind, xFraction, yFraction))
    }

    // region Theme Alchemy Lab (#8)
    suspend fun extractPaletteHex(artworkUrl: String): String? =
        paletteExtractor.extractAccent(artworkUrl)?.seed

    fun setAlchemyPreviewHex(hex: String?) = themeRepository.setAlchemyPreviewHex(hex)

    suspend fun saveAlchemyPreset(name: String, hex: String) {
        themeRepository.saveAccentPreset(com.lastwave.app.data.local.SavedAccentPreset(name.trim(), hex))
    }

    suspend fun applyManualAccent(hex: String) {
        themeRepository.setAlchemyPreviewHex(null)
        val rgb = runCatching { android.graphics.Color.parseColor(hex) }.getOrNull() ?: return
        themeRepository.setManualAccent(androidx.compose.ui.graphics.Color(rgb))
    }
    // endregion

    // region Data loaders for Worlds B-E
    suspend fun loadTaste(): TasteSnapshot = otherworldlyController.loadTaste()

    suspend fun loadPlaylists(): List<SavedPlaylist> = playlistRepository.getAll()

    suspend fun loadDownloads(): List<DownloadedTrackEntity> =
        runCatching { downloadedTrackDao.getAllList() }.getOrDefault(emptyList())

    suspend fun loadRelatedEdges(limit: Int = 500): List<RelatedGraphEdgeEntity> {
        val playlists = loadPlaylists()
        val ids = playlists.flatMap { it.tracks }.mapNotNull { it.url.takeIf(String::isNotBlank) }.distinct().take(120)
        if (ids.isEmpty()) return emptyList()
        return runCatching { relatedGraphDao.snapshotsFor(ids).take(limit) }.getOrDefault(emptyList())
    }

    suspend fun createPlaylistFromTracks(title: String, subtitle: String, tracks: List<TrackStat>): SavedPlaylist {
        val gen = tracks.map {
            GeneratedTrack(
                name = it.title,
                artist = it.artist,
                album = it.album,
                url = "",
            )
        }
        return playlistRepository.save(title = title.trim().ifBlank { "Gravity Cluster" }, subtitle = subtitle, mode = "custom", tracks = gen)
    }

    suspend fun mergePlaylists(a: SavedPlaylist, b: SavedPlaylist, newTitle: String): SavedPlaylist {
        val merged = PlaylistGraphEngine.mergeUniqueTracks(a, b)
        return playlistRepository.save(
            title = newTitle.trim().ifBlank { "${a.title} × ${b.title}" },
            subtitle = "Merged from ${a.title} & ${b.title}",
            mode = "custom",
            tracks = merged,
        )
    }

    suspend fun splitSharedPlaylist(a: SavedPlaylist, b: SavedPlaylist): SavedPlaylist? {
        val shared = PlaylistGraphEngine.splitSharedTracks(a, b)
        if (shared.isEmpty()) return null
        return playlistRepository.save(
            title = "${a.title} ∩ ${b.title}",
            subtitle = "Shared overlap (${shared.size} tracks)",
            mode = "custom",
            tracks = shared,
        )
    }

    suspend fun polishPlaylist(id: Long, newTitle: String, togglePin: Boolean = false) {
        val current = playlistRepository.getById(id) ?: return
        if (newTitle.isNotBlank() && newTitle != current.title) {
            playlistRepository.rename(id, newTitle)
        }
        if (togglePin) {
            playlistRepository.setPinned(id, !current.isPinned)
        }
    }

    /** #19 Janitor's Sweep: executes real deduplication + corrupt download repair + orphan cleanup. */
    suspend fun executeJanitorSweep(): Int {
        val downloads = loadDownloads()
        val playlists = loadPlaylists()
        val report = JanitorAuditEngine.audit(downloads, playlists) { d ->
            val f = File(d.filePath)
            (f.isFile && f.length() > 0L) || !d.mediaStoreUri.isNullOrBlank()
        }
        var fixed = 0
        for ((plId, _) in report.duplicatePlaylistTracks) {
            val pl = playlistRepository.getById(plId) ?: continue
            val deduped = JanitorAuditEngine.deduplicateTracks(pl.tracks)
            if (deduped.size < pl.tracks.size) {
                playlistRepository.replaceTracksForSync(plId, deduped, pl.tracks)
                fixed += pl.tracks.size - deduped.size
            }
        }
        for (dup in report.duplicateDownloads) {
            runCatching { downloadManager.removeFromHistoryOnly(dup) }
            fixed++
        }
        for (orphan in report.orphanDownloads) {
            runCatching { downloadManager.removeFromHistoryOnly(orphan) }
            RepairHistoryStore.record(context, orphan.title, orphan.artist, "ORPHAN_ENTRY", "Removed orphan record")
            fixed++
        }
        if (report.brokenTagDownloads.isNotEmpty()) {
            val repaired = runCatching { downloadManager.scanAndRepairCorruptDownloads() }.getOrDefault(0)
            fixed += repaired + report.brokenTagDownloads.size
            for (broken in report.brokenTagDownloads) {
                RepairHistoryStore.record(context, broken.title, broken.artist, "BROKEN_TAG", "Queued metadata/tag heal")
            }
        }
        return fixed
    }

    fun reDateTrack(trackKey: String, year: Int) {
        updatePrefs { p ->
            val map = decodeIntMap(p.reDatedYearsJson).toMutableMap()
            map[trackKey] = year
            p.copy(reDatedYearsJson = json.encodeToString(map))
        }
    }

    fun decodeReDatedYears(raw: String): Map<String, Int> = decodeIntMap(raw)

    private fun decodeIntMap(raw: String): Map<String, Int> =
        runCatching { json.decodeFromString<Map<String, Int>>(raw) }.getOrDefault(emptyMap())

    fun setTrackMoodTag(trackKey: String, mood: String) {
        updatePrefs { p ->
            val map = runCatching { json.decodeFromString<Map<String, String>>(p.trackMoodTagsJson) }
                .getOrDefault(emptyMap()).toMutableMap()
            map[trackKey] = mood
            p.copy(trackMoodTagsJson = json.encodeToString(map))
        }
    }

    suspend fun archiveToVault(track: PlayableTrack) {
        val existing = playlistRepository.findByTitle("Vault Archive", mode = "custom")
            ?: playlistRepository.createCustom("Vault Archive")
        playlistRepository.addTrack(
            existing.id,
            GeneratedTrack(
                name = track.title,
                artist = track.artist,
                album = track.album ?: "",
                url = track.videoId.orEmpty(),
                artworkUrl = track.artworkUrl,
            ),
        )
    }

    suspend fun fileViaRadialArchivist(
        dest: ArchivistDestination,
        track: PlayableTrack,
        detailLabel: String = "",
    ): String {
        val key = listeningTrackKey(track.title, track.artist)
        return when (dest) {
            ArchivistDestination.PERSON -> {
                val person = detailLabel.ifBlank { "Shared" }
                otherworldlyController.addPersonTrack(person, key)
                "Filed to People Graph: $person"
            }
            ArchivistDestination.PLACE -> {
                val label = detailLabel.ifBlank { "Pinned Spot" }
                otherworldlyController.addCapsule(
                    StoredCapsule(
                        id = "cap_${System.currentTimeMillis()}",
                        label = label,
                        latitude = 0.0,
                        longitude = 0.0,
                        radiusMeters = 250f,
                        startHour = 18,
                        endHour = 22,
                        trackKey = key,
                        title = track.title,
                        artist = track.artist,
                    ),
                )
                "Sealed in Place Capsule: $label"
            }
            ArchivistDestination.MOOD -> {
                val mood = detailLabel.ifBlank { "Late Night" }
                setTrackMoodTag(key, mood)
                "Tagged mood: $mood"
            }
            ArchivistDestination.PLAYLIST -> {
                val targetName = detailLabel.ifBlank { "Archivist Picks" }
                val pl = playlistRepository.findByTitle(targetName, mode = "custom")
                    ?: playlistRepository.createCustom(targetName)
                playlistRepository.addTrack(
                    pl.id,
                    GeneratedTrack(
                        name = track.title,
                        artist = track.artist,
                        album = track.album ?: "",
                        url = track.videoId.orEmpty(),
                        artworkUrl = track.artworkUrl,
                    ),
                )
                "Added to playlist: ${pl.title}"
            }
            ArchivistDestination.VAULT -> {
                archiveToVault(track)
                "Locked in Vault Archive"
            }
        }
    }

    fun playTracks(tracks: List<TrackStat>, label: String) = otherworldlyController.playStats(tracks, label)

    fun playGeneratedTracks(tracks: List<GeneratedTrack>, label: String) {
        if (tracks.isEmpty()) return
        val playables = tracks.map {
            PlayableTrack(
                title = it.name,
                artist = it.artist,
                album = it.album?.takeIf(String::isNotBlank),
                artworkUrl = it.artworkUrl,
                videoId = it.url.takeIf(String::isNotBlank),
            )
        }
        player.playQueue(playables, 0, sourceLabel = label)
    }

    fun playDownload(track: DownloadedTrackEntity, all: List<DownloadedTrackEntity>) {
        val playables = all.map {
            val bestUrl = when {
                it.filePath.startsWith("/") && File(it.filePath).exists() -> it.filePath
                !it.mediaStoreUri.isNullOrBlank() -> it.mediaStoreUri
                else -> it.filePath
            }
            PlayableTrack(
                title = it.title,
                artist = it.artist,
                album = it.album?.takeIf(String::isNotBlank),
                artworkUrl = it.artworkUrl,
                playbackUrl = bestUrl,
                durationMs = it.durationMs.takeIf { d -> d > 0L },
            )
        }
        val idx = all.indexOfFirst { it.id == track.id }.coerceAtLeast(0)
        if (playables.isNotEmpty()) player.playQueue(playables, idx, sourceLabel = "Download Aquarium")
    }

    fun unlockVaultCapsule(capsule: StoredCapsule) {
        updatePrefs { p ->
            val set = runCatching { json.decodeFromString<Set<String>>(p.vaultUnlockedIdsJson) }.getOrDefault(emptySet()) + capsule.id
            p.copy(vaultUnlockedIdsJson = json.encodeToString(set))
        }
        if (capsule.title.isNotBlank()) {
            player.playNext(listOf(PlayableTrack(title = capsule.title, artist = capsule.artist, album = null)))
        }
    }

    fun arCoreStatus(): ArCoreCapabilityStatus = ArCoreCapability.check(context)
    // endregion
}
