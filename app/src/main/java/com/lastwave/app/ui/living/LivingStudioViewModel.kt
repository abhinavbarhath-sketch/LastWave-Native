package com.lastwave.app.ui.living

import android.app.Application
import android.content.Context
import android.location.Location
import android.location.LocationManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.lastwave.app.data.generate.GeneratedTrack
import com.lastwave.app.data.living.AquariumEngine
import com.lastwave.app.data.living.AquariumState
import com.lastwave.app.data.living.ArCoreCapabilityStatus
import com.lastwave.app.data.living.ArchivistDestination
import com.lastwave.app.data.living.CellarBottle
import com.lastwave.app.data.living.ConstellationEngine
import com.lastwave.app.data.living.CoverFrameStyle
import com.lastwave.app.data.living.CoverPalette
import com.lastwave.app.data.living.CoverPaletteMath
import com.lastwave.app.data.living.EnergyRibbonEngine
import com.lastwave.app.data.living.FermentationEngine
import com.lastwave.app.data.living.JanitorAuditEngine
import com.lastwave.app.data.living.JanitorAuditReport
import com.lastwave.app.data.living.LivingController
import com.lastwave.app.data.living.LivingPrefs
import com.lastwave.app.data.living.ParticleKind
import com.lastwave.app.data.living.PlaylistGraphEdge
import com.lastwave.app.data.living.PlaylistGraphEngine
import com.lastwave.app.data.living.PlaylistGraphNode
import com.lastwave.app.data.living.TasteSky
import com.lastwave.app.data.living.TimeRiverBucket
import com.lastwave.app.data.living.TimeRiverEngine
import com.lastwave.app.data.local.db.DownloadedTrackEntity
import com.lastwave.app.data.otherworldly.OtherworldlyController
import com.lastwave.app.data.otherworldly.StoredCapsule
import com.lastwave.app.data.otherworldly.TasteSnapshot
import com.lastwave.app.data.otherworldly.engine.TrackStat
import com.lastwave.app.data.playlist.SavedPlaylist
import com.lastwave.app.playback.MusicPlayer
import com.lastwave.app.playback.PlayableTrack
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

@HiltViewModel
class LivingStudioViewModel @Inject constructor(
    application: Application,
    val controller: LivingController,
    val otherworldlyController: OtherworldlyController,
    val player: MusicPlayer,
) : AndroidViewModel(application) {

    val prefs: StateFlow<LivingPrefs> = controller.prefs
    val otherworldlyPrefs = otherworldlyController.prefs
    val bandLevels = controller.bandLevels
    val playerState = player.state
    val signalPath = player.signalPath
    val transitionEvents = controller.transitionEvents
    val particleBursts = controller.particleBursts

    private val _taste = MutableStateFlow<TasteSnapshot?>(null)
    val taste: StateFlow<TasteSnapshot?> = _taste.asStateFlow()

    private val _playlists = MutableStateFlow<List<SavedPlaylist>>(emptyList())
    val playlists: StateFlow<List<SavedPlaylist>> = _playlists.asStateFlow()

    private val _downloads = MutableStateFlow<List<DownloadedTrackEntity>>(emptyList())
    val downloads: StateFlow<List<DownloadedTrackEntity>> = _downloads.asStateFlow()

    private val _sky = MutableStateFlow(TasteSky(emptyList(), emptyList()))
    val sky: StateFlow<TasteSky> = _sky.asStateFlow()

    private val _graph = MutableStateFlow<Pair<List<PlaylistGraphNode>, List<PlaylistGraphEdge>>>(emptyList<PlaylistGraphNode>() to emptyList())
    val graph: StateFlow<Pair<List<PlaylistGraphNode>, List<PlaylistGraphEdge>>> = _graph.asStateFlow()

    private val _janitorReport = MutableStateFlow<JanitorAuditReport?>(null)
    val janitorReport: StateFlow<JanitorAuditReport?> = _janitorReport.asStateFlow()

    private val _aquarium = MutableStateFlow<AquariumState?>(null)
    val aquarium: StateFlow<AquariumState?> = _aquarium.asStateFlow()

    private val _timeRiver = MutableStateFlow<List<TimeRiverBucket>>(emptyList())
    val timeRiver: StateFlow<List<TimeRiverBucket>> = _timeRiver.asStateFlow()

    private val _cellar = MutableStateFlow<List<CellarBottle>>(emptyList())
    val cellar: StateFlow<List<CellarBottle>> = _cellar.asStateFlow()

    private val _extractedHex = MutableStateFlow<String?>(null)
    val extractedHex: StateFlow<String?> = _extractedHex.asStateFlow()

    private val _status = MutableStateFlow("")
    val status: StateFlow<String> = _status.asStateFlow()

    val arCoreStatus: ArCoreCapabilityStatus = controller.arCoreStatus()

    init {
        refreshAll()
    }

    fun updatePrefs(transform: (LivingPrefs) -> LivingPrefs) = controller.updatePrefs(transform)

    fun clearStatus() { _status.value = "" }

    fun setStatus(msg: String) { _status.value = msg }

    fun refreshAll() {
        viewModelScope.launch {
            val snap = controller.loadTaste()
            val pls = controller.loadPlaylists()
            val dls = controller.loadDownloads()
            val edges = controller.loadRelatedEdges()
            _taste.value = snap
            _playlists.value = pls
            _downloads.value = dls

            val intensities = snap.features.mapValues { it.value.intensity }
            val plArtists = pls.map { pl -> pl.title to pl.tracks.map { it.artist }.distinct() }
            _sky.value = ConstellationEngine.buildSky(snap.stats, intensities, plArtists)
            _graph.value = PlaylistGraphEngine.buildGraph(pls, edges)
            _janitorReport.value = withContext(Dispatchers.IO) {
                JanitorAuditEngine.audit(dls, pls, ::downloadExists)
            }
            val budgetBytes = prefs.value.storageBudgetMb.toLong().coerceAtLeast(256L) * 1024L * 1024L
            _aquarium.value = withContext(Dispatchers.IO) {
                AquariumEngine.buildTank(dls, budgetBytes, ::downloadExists)
            }
            val reDated = controller.decodeReDatedYears(prefs.value.reDatedYearsJson)
            _timeRiver.value = TimeRiverEngine.buildBuckets(snap.stats, snap.events, snap.features, reDated)
            _cellar.value = FermentationEngine.classify(snap.stats, snap.features, System.currentTimeMillis())
        }
    }

    private fun downloadExists(d: DownloadedTrackEntity): Boolean {
        val f = File(d.filePath)
        return (f.isFile && f.length() > 0L) || !d.mediaStoreUri.isNullOrBlank()
    }

    // #8 Alchemy Lab
    fun extractFromArtwork(url: String) {
        viewModelScope.launch {
            val hex = controller.extractPaletteHex(url)
            if (hex != null) {
                _extractedHex.value = hex
                controller.setAlchemyPreviewHex(hex)
                _status.value = "Extracted $hex — previewing live across app."
            } else {
                _status.value = "Could not extract palette from that cover."
            }
        }
    }

    fun previewAlchemyHex(hex: String?) {
        _extractedHex.value = hex
        controller.setAlchemyPreviewHex(hex)
    }

    fun saveAndApplyAlchemy(name: String, hex: String) {
        viewModelScope.launch {
            controller.saveAlchemyPreset(name, hex)
            controller.applyManualAccent(hex)
            _status.value = "Saved \"$name\" ($hex) and applied."
        }
    }

    // #15 Gravity Playlist Builder
    fun saveGravityCluster(title: String, tracks: List<TrackStat>) {
        if (tracks.isEmpty()) return
        viewModelScope.launch {
            val saved = controller.createPlaylistFromTracks(title, "Gravity cluster (${tracks.size} tracks)", tracks)
            controller.emitBurst(ParticleKind.SLEEVE_RACK, 0.5f, 0.7f)
            _status.value = "Created playlist \"${saved.title}\" (${saved.tracks.size} tracks)."
            refreshAll()
        }
    }

    // #16 Playlist Graph
    fun mergePlaylists(a: SavedPlaylist, b: SavedPlaylist) {
        viewModelScope.launch {
            val merged = controller.mergePlaylists(a, b, "${a.title} × ${b.title}")
            controller.emitBurst(ParticleKind.SLEEVE_RACK, 0.5f, 0.5f)
            _status.value = "Merged into \"${merged.title}\" (${merged.tracks.size} tracks)."
            refreshAll()
        }
    }

    fun splitShared(a: SavedPlaylist, b: SavedPlaylist) {
        viewModelScope.launch {
            val split = controller.splitSharedPlaylist(a, b)
            if (split != null) {
                controller.emitBurst(ParticleKind.SLEEVE_RACK, 0.5f, 0.5f)
                _status.value = "Split shared tracks into \"${split.title}\" (${split.tracks.size} tracks)."
                refreshAll()
            } else {
                _status.value = "No shared tracks between \"${a.title}\" and \"${b.title}\"."
            }
        }
    }

    // #18 Crystal Collections
    fun polishCrystal(playlistId: Long, newTitle: String, togglePin: Boolean) {
        viewModelScope.launch {
            controller.polishPlaylist(playlistId, newTitle, togglePin)
            _status.value = "Polished collection."
            refreshAll()
        }
    }

    // #19 Janitor's Sweep
    fun runJanitorSweep(onDone: (Int) -> Unit = {}) {
        viewModelScope.launch {
            val fixed = controller.executeJanitorSweep()
            _status.value = if (fixed > 0) "Janitor healed $fixed item(s)." else "Library already spotless."
            refreshAll()
            onDone(fixed)
        }
    }

    // #20 Aquarium
    fun setStorageBudgetMb(mb: Int) {
        updatePrefs { it.copy(storageBudgetMb = mb.coerceIn(512, 65_536)) }
        refreshAll()
    }

    fun playDownload(d: DownloadedTrackEntity) {
        controller.playDownload(d, _downloads.value)
    }

    // #21 Time-River
    fun reDateTrack(trackKey: String, year: Int) {
        controller.reDateTrack(trackKey, year)
        _status.value = "Re-dated track to $year."
        refreshAll()
    }

    // #22 Radial Archivist
    fun fileViaArchivist(dest: ArchivistDestination, track: PlayableTrack, detail: String = "") {
        viewModelScope.launch {
            val msg = controller.fileViaRadialArchivist(dest, track, detail)
            controller.emitBurst(ParticleKind.SLEEVE_RACK, 0.5f, 0.5f)
            _status.value = msg
        }
    }

    // #24 Vault Door Capsules
    fun capsules(): List<StoredCapsule> =
        otherworldlyController.decodeCapsules(otherworldlyPrefs.value.capsulesJson)

    fun createVaultCapsule(label: String, startHour: Int, endHour: Int, track: PlayableTrack) {
        val loc = lastKnownLocationOrNull()
        val cap = StoredCapsule(
            id = "vault_${System.currentTimeMillis()}",
            label = label.trim().ifBlank { "Sunset Vault" },
            latitude = loc?.latitude ?: 0.0,
            longitude = loc?.longitude ?: 0.0,
            radiusMeters = 250f,
            startHour = startHour,
            endHour = endHour,
            trackKey = com.lastwave.app.data.local.db.listeningTrackKey(track.title, track.artist),
            title = track.title,
            artist = track.artist,
        )
        otherworldlyController.addCapsule(cap)
        _status.value = "Sealed \"${cap.label}\" behind the vault door."
    }

    fun lastKnownLocationOrNull(): Location? {
        if (!otherworldlyController.hasLocationPermission()) return null
        val lm = getApplication<Application>().getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            ?: return null
        return runCatching {
            lm.getLastKnownLocation(LocationManager.GPS_PROVIDER)
                ?: lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
        }.getOrNull()
    }

    fun openVaultCapsule(capsule: StoredCapsule) {
        controller.unlockVaultCapsule(capsule)
        controller.emitBurst(ParticleKind.SLEEVE_RACK, 0.5f, 0.45f)
        _status.value = "Vault opened — queued ${capsule.title}."
    }

    fun playStats(tracks: List<TrackStat>, label: String) = controller.playTracks(tracks, label)
    fun playGenerated(tracks: List<GeneratedTrack>, label: String) = controller.playGeneratedTracks(tracks, label)

    fun addStatsToQueue(tracks: List<TrackStat>) {
        tracks.forEach { stat ->
            player.addToQueue(
                PlayableTrack(
                    title = stat.title,
                    artist = stat.artist,
                    album = stat.album.takeIf(String::isNotBlank),
                )
            )
        }
        controller.emitBurst(ParticleKind.SLEEVE_RACK, 0.5f, 0.8f)
        _status.value = "Queued ${tracks.size} track(s)."
    }

    fun setCoverFrameStyle(style: CoverFrameStyle) {
        updatePrefs { it.copy(coverFrameStyle = style.id) }
    }

    fun setCoverCornerDp(dp: Int) {
        updatePrefs { it.copy(coverCornerDp = dp.coerceIn(4, 36)) }
    }

    fun setCoverBleedStrength(strength: Float) {
        updatePrefs { it.copy(coverBleedStrength = strength.coerceIn(0f, 1f)) }
    }

    fun setCoverWallSort(sortId: String) {
        updatePrefs { it.copy(coverWallSort = sortId) }
    }

    fun smoothQueueEnergy() {
        val state = player.state.value
        val queue = state.queue
        if (queue.size <= 2) return
        val curIdx = state.currentIndex.coerceIn(0, queue.lastIndex)
        val features = _taste.value?.features.orEmpty()
        val points = EnergyRibbonEngine.analyze(queue.map { it.title to it.artist }, features)
        val desiredOrder = EnergyRibbonEngine.smoothUpcomingIndices(points, curIdx)
        val working = queue.indices.toMutableList()
        var moved = 0
        for (targetSlot in (curIdx + 1)..desiredOrder.lastIndex) {
            val wantedOriginal = desiredOrder[targetSlot]
            val fromSlot = working.indexOf(wantedOriginal)
            if (fromSlot >= 0 && fromSlot != targetSlot) {
                player.moveQueueItem(fromSlot, targetSlot)
                val item = working.removeAt(fromSlot)
                working.add(targetSlot, item)
                moved++
            }
        }
        _status.value = if (moved > 0) "Smoothed $moved queue transition(s)." else "Queue flow already smooth."
    }

    suspend fun resolveCoverPalette(artworkUrl: String?, title: String, artist: String): CoverPalette {
        val seed = artworkUrl?.takeIf(String::isNotBlank)?.let { url ->
            controller.extractPaletteHex(url)
        } ?: CoverPaletteMath.fallbackSeedHex(title, artist)
        return CoverPaletteMath.buildFromSeed(seed)
    }
}
