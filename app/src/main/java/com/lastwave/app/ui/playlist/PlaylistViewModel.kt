package com.lastwave.app.ui.playlist

import com.lastwave.app.data.localmusic.LocalOfflineRepository
import com.lastwave.app.playback.PlayableTrack
import com.lastwave.app.playback.toPlayableTrack
import com.lastwave.app.ui.settings.toPlayableTrack
import android.net.Uri
import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lastwave.app.data.artwork.ArtworkRepository
import com.lastwave.app.data.generate.GeneratedTrack
import com.lastwave.app.data.generate.sameSongAs
import com.lastwave.app.data.naming.PlaylistNamer
import com.lastwave.app.data.playlist.NetherFlowPlaylistExporter
import com.lastwave.app.data.playlist.PlaylistRepository
import com.lastwave.app.data.playlist.PlaylistExportEvents
import com.lastwave.app.data.playlist.SavedPlaylist
import com.lastwave.app.data.playlist.LIKED_SONGS_MODE
import com.lastwave.app.data.playlist.isYouTubeOnly
import com.lastwave.app.data.repository.AuthRepository
import com.lastwave.app.util.FileExportHelper
import com.lastwave.app.util.PlaylistExportFormat
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.catch
import com.lastwave.app.data.playlist.SpotifyUserPlaylist
import com.lastwave.app.data.playlist.SpotifyPlaylistImporter
import com.lastwave.app.data.spotify.SpotifyPreferences
import com.lastwave.app.data.local.SettingsPreferences

enum class ExportFormat { CSV, M3U, M3U8, NETHERFLOW }
enum class PlaylistSortMode { DATE_DESC, DATE_ASC, NAME, TRACK_COUNT }

/**
 * [source] minus [moved], matched by [sameSongAs] identity rather than
 * data-class equality: a track pinned/enriched after the UI snapshot was
 * taken no longer equals its stored row, and equality-removal then silently
 * kept the song in the source while reporting a successful move.
 */
internal fun removeMovedTracks(
    source: List<GeneratedTrack>,
    moved: List<GeneratedTrack>,
): List<GeneratedTrack> {
    val left = source.toMutableList()
    for (track in moved) {
        val index = left.indexOfFirst { it.sameSongAs(track) }
        if (index >= 0) left.removeAt(index)
    }
    return left
}

/** One-shot request for the UI to open the system document picker for an
 *  M3U8 export. [playlistId] identifies the source until the picked Uri comes
 *  back; [suggestedFilename] seeds the CreateDocument dialog. */
data class PendingM3u8Export(val playlistId: Long, val suggestedFilename: String)

@Immutable
data class PlaylistUiState(
    val isLoading: Boolean = true,
    val playlists: List<SavedPlaylist> = emptyList(),
    val spotifyPlaylists: List<SpotifyUserPlaylist> = emptyList(),
    val isSpotifySyncEnabled: Boolean = false,
    val isSpotifyLoading: Boolean = false,
    val sortMode: PlaylistSortMode = PlaylistSortMode.DATE_DESC,
    val expandedIds: Set<Long> = emptySet(),
    val newestId: Long? = null,
    val justSavedBannerVisible: Boolean = false,
    val exportSheetForPlaylistId: Long? = null,
    val pendingM3u8Export: PendingM3u8Export? = null,
    val deleteConfirmForPlaylistId: Long? = null,
    val toastMessage: String? = null,
    val deleteScrobbleAuthRequired: Boolean = false,
    val createDialogVisible: Boolean = false,
    val renamePlaylistId: Long? = null,
    val detailPlaylist: SavedPlaylist? = null,
    val isDetailLoading: Boolean = false,
)

/**
 * Full port of playlist.js's saved-playlist screen state: list + expand/
 * collapse + export (§4.6) + delete. Reads/writes through PlaylistRepository
 * (Room), so a playlist saved anywhere else shows up here automatically
 * on next load() — this ViewModel calls load() from init and whenever the
 * screen becomes visible again (the Composable re-triggers it via a
 * lifecycle-aware LaunchedEffect key, not polling).
 */
@HiltViewModel
class PlaylistViewModel @Inject constructor(
    private val playlistRepository: PlaylistRepository,
    private val artworkRepository: ArtworkRepository,
    private val authRepository: AuthRepository,
    private val fileExportHelper: FileExportHelper,
    private val exportEvents: PlaylistExportEvents,
    private val ytMusicPreferences: com.lastwave.app.data.ytmusic.YtMusicPreferences,
    private val ytMusicSyncManager: com.lastwave.app.data.ytmusic.YtMusicSyncManager,
    private val ytMusicLibraryManager: com.lastwave.app.data.ytmusic.YtMusicLibraryManager,
    private val trackDownloadManager: com.lastwave.app.data.download.TrackDownloadManager,
    private val routeNavigator: com.lastwave.app.ui.navigation.AppRouteNavigator,
    private val localMusicLibrary: com.lastwave.app.data.localmusic.LocalMusicLibrary,
    private val localOfflineRepository: com.lastwave.app.data.localmusic.LocalOfflineRepository,
    private val spotifyPlaylistImporter: SpotifyPlaylistImporter,
    private val spotifyPreferences: SpotifyPreferences,
    private val settingsPreferences: SettingsPreferences,
    private val likedSongsManager: com.lastwave.app.data.playlist.LikedSongsManager,
    private val savedLibraryCollections: com.lastwave.app.data.playlist.SavedLibraryCollections,
    private val innerTubeMusicApi: com.lastwave.app.data.music.InnerTubeMusicApi,
    private val ytMusicAuthManager: com.lastwave.app.data.ytmusic.YtMusicAuthManager,
    private val artistAlbumNavigator: com.lastwave.app.ui.navigation.ArtistAlbumNavigator,
    private val savedStateHandle: SavedStateHandle,
) : ViewModel() {

    val savedAlbums: StateFlow<List<com.lastwave.app.data.playlist.SavedLibraryCollections.SavedLibraryAlbum>> =
        savedLibraryCollections.albums
    val savedArtists: StateFlow<List<com.lastwave.app.data.playlist.SavedLibraryCollections.SavedLibraryArtist>> =
        savedLibraryCollections.artists

    fun openSavedAlbum(album: com.lastwave.app.data.playlist.SavedLibraryCollections.SavedLibraryAlbum) {
        artistAlbumNavigator.openAlbum(album.title, album.artist, album.browseId)
    }

    fun openSavedArtist(artist: com.lastwave.app.data.playlist.SavedLibraryCollections.SavedLibraryArtist) {
        artistAlbumNavigator.openArtist(artist.name, artist.browseId)
    }

    fun removeSavedAlbum(album: com.lastwave.app.data.playlist.SavedLibraryCollections.SavedLibraryAlbum) {
        viewModelScope.launch {
            savedLibraryCollections.removeAlbum(album.id)
            if (album.fromYouTube && ytMusicAuthManager.connection.value.isConnected) {
                val playlistId = album.playlistId
                    ?: album.browseId?.let { runCatching { innerTubeMusicApi.fetchAlbumPlaylistId(it) }.getOrNull() }
                if (!playlistId.isNullOrBlank()) {
                    runCatching { innerTubeMusicApi.setAlbumSaved(playlistId, saved = false) }
                }
            }
        }
    }

    fun removeSavedArtist(artist: com.lastwave.app.data.playlist.SavedLibraryCollections.SavedLibraryArtist) {
        viewModelScope.launch {
            savedLibraryCollections.removeArtist(artist.id)
            val browseId = artist.browseId
            if (artist.fromYouTube && ytMusicAuthManager.connection.value.isConnected && browseId?.startsWith("UC") == true) {
                runCatching { innerTubeMusicApi.setArtistSubscribed(browseId, subscribed = false) }
            }
        }
    }

    private fun refreshYouTubeCollections() {
        val account = ytMusicAuthManager.connection.value
        if (!account.isConnected) return
        viewModelScope.launch {
            val albumsResult = runCatching { innerTubeMusicApi.fetchLibraryAlbumsResult(account) }.getOrNull()
            when (albumsResult) {
                is com.lastwave.app.data.music.YtFetchResult.Success -> {
                    val mapped = albumsResult.data.map { item ->
                        com.lastwave.app.data.playlist.SavedLibraryCollections.SavedLibraryAlbum(
                            id = com.lastwave.app.data.playlist.SavedLibraryCollections.albumKey(item.title, item.type.orEmpty(), item.browseId),
                            title = item.title,
                            artist = item.type.orEmpty(),
                            artworkUrl = item.artworkUrl,
                            browseId = item.browseId,
                            year = item.year,
                            fromYouTube = true,
                        )
                    }
                    savedLibraryCollections.replaceYouTubeAlbums(mapped)
                }
                is com.lastwave.app.data.music.YtFetchResult.Empty -> {
                    savedLibraryCollections.replaceYouTubeAlbums(emptyList())
                }
                else -> Unit
            }
        }
        viewModelScope.launch {
            val artistsResult = runCatching { innerTubeMusicApi.fetchLibraryArtistsResult(account) }.getOrNull()
            when (artistsResult) {
                is com.lastwave.app.data.music.YtFetchResult.Success -> {
                    val mapped = artistsResult.data.map { item ->
                        com.lastwave.app.data.playlist.SavedLibraryCollections.SavedLibraryArtist(
                            id = com.lastwave.app.data.playlist.SavedLibraryCollections.artistKey(item.name, item.browseId),
                            name = item.name,
                            artworkUrl = item.artworkUrl,
                            browseId = item.browseId,
                            fromYouTube = true,
                        )
                    }
                    savedLibraryCollections.replaceYouTubeArtists(mapped)
                }
                is com.lastwave.app.data.music.YtFetchResult.Empty -> {
                    savedLibraryCollections.replaceYouTubeArtists(emptyList())
                }
                else -> Unit
            }
        }
    }

    private val _uiState = MutableStateFlow(PlaylistUiState())
    val uiState: StateFlow<PlaylistUiState> = _uiState.asStateFlow()

    /** Songs saved for offline, for Library's Downloads card. */
    private val downloads = trackDownloadManager.downloadedTrackDao.getAll()
        .catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val downloadedCount: StateFlow<Int> = downloads
        .map { it.orEmpty().size }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    /** Offline-only playlists created from local/downloaded audio files. */
    val offlinePlaylists: StateFlow<List<com.lastwave.app.data.localmusic.LocalOfflineRepository.OfflinePlaylist>> =
        localOfflineRepository.playlists

    fun openOfflinePlaylist(localSongsPlaylistId: Long, offlinePlaylistId: String) {
        routeNavigator.navigateTo(
            com.lastwave.app.ui.navigation.Screen.PlaylistDetail.createRoute(localSongsPlaylistId, offlinePlaylistId),
        )
    }

    fun renameOfflinePlaylist(playlistId: String, newName: String) {
        viewModelScope.launch { localOfflineRepository.renamePlaylist(playlistId, newName) }
    }

    fun deleteOfflinePlaylist(playlistId: String) {
        viewModelScope.launch { localOfflineRepository.deletePlaylist(playlistId) }
    }

    private val shuffle = LibraryShuffle(viewModelScope)
    private val spotifyShuffle = java.util.concurrent.ConcurrentHashMap<String, List<PlayableTrack>>()
    @Volatile private var warming: kotlinx.coroutines.Job? = null

    fun shuffleLibrary(
        context: android.content.Context,
        player: com.lastwave.app.playback.MusicPlayer,
        localTracks: Map<String, GeneratedTrack>,
    ) {
        shuffle.start(load = {
            try {
                withContext(kotlinx.coroutines.Dispatchers.IO) { librarySongs(context, localTracks) }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                android.util.Log.w("PlaylistViewModel", "Cannot load library shuffle", error)
                emptyList()
            }
        }) { tracks ->
            val index = libraryStartIndex(tracks, player.state.value.current)
            if (index < 0) {
                _uiState.update { it.copy(toastMessage = context.getString(com.lastwave.app.R.string.library_shuffle_empty)) }
            } else {
                player.playQueue(tracks, index, sourceLabel = context.getString(com.lastwave.app.R.string.library_shuffle_all),
                    startShuffled = true, enableRadioContinuation = false)
            }
        }
    }

    private suspend fun librarySongs(context: android.content.Context, localTracks: Map<String, GeneratedTrack>): List<PlayableTrack> {
        val network = context.getSystemService(android.net.ConnectivityManager::class.java)
        val online = network?.getNetworkCapabilities(network.activeNetwork)
            ?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
        val snapshot = _uiState.value
        val pool = LibraryPool()
        val saved = downloads.value ?: trackDownloadManager.downloadedTrackDao.getAll().first()
        pool.add(saved.size) { saved[it].toPlayableTrack().copy(libraryOrigin = DOWNLOAD_ORIGIN) }
        // Reuse the Library cover index. Resolve only sampled URLs and skip stale files.
        for (offline in offlinePlaylists.value) {
            pool.add(offline.trackUrls.size) {
                localTracks[LocalOfflineRepository.normalizeUrl(offline.trackUrls[it])]
                    ?.toPlayableTrack()?.copy(libraryOrigin = "offline:${offline.id}")
            }
        }
        val local = if (snapshot.isLoading && snapshot.playlists.isEmpty()) playlistRepository.getAll()
            else snapshot.playlists
        for (playlist in local) {
            if (!playlist.isYouTubeOnly) pool.add(playlist.tracks.size) { playlist.tracks[it].toPlayableTrack().copy(libraryOrigin = playlist.originKey) }
        }
        val cold = mutableListOf<suspend () -> List<PlayableTrack>>()
        if (online) {
            for (playlist in ytMusicLibraryManager.playlists.value) {
                currentCoroutineContext().ensureActive()
                val tracks = ytMusicLibraryManager.cachedShuffleDetail(playlist.id)?.tracks ?: playlist.tracks
                pool.add(tracks.size) { tracks[it].toPlayableTrack().copy(libraryOrigin = playlist.originKey) }
                if (tracks.isEmpty()) cold.add {
                    ytMusicLibraryManager.loadDetail(playlist.id)?.tracks.orEmpty().map { it.toPlayableTrack().copy(libraryOrigin = playlist.originKey) }
                }
            }
            if (snapshot.isSpotifySyncEnabled) for (playlist in snapshot.spotifyPlaylists) {
                val cached = spotifyShuffle[playlist.id]
                if (cached != null) pool.add(cached.size, cached::get)
                else cold.add {
                    val result = if (playlist.id == "liked") spotifyPlaylistImporter.fetchLikedSongs()
                        else spotifyPlaylistImporter.fetchPlaylist(playlist.id)
                    currentCoroutineContext().ensureActive()
                    result.rows.map { PlayableTrack(it.title, it.artist, it.album, libraryOrigin = "spotify:${playlist.id}") }.also {
                        if (it.isNotEmpty() && _uiState.value.isSpotifySyncEnabled) spotifyShuffle[playlist.id] = it
                    }
                }
            }
        }
        val job = currentCoroutineContext()
        val sampled = libraryCandidates(pool, online) { url ->
            job.ensureActive()
            when {
                url.startsWith("/") -> java.io.File(url).canRead()
                url.startsWith("file://") -> Uri.parse(url).path?.let { java.io.File(it).canRead() } == true
                else -> runCatching {
                    context.contentResolver.openFileDescriptor(Uri.parse(url), "r")?.use { true } == true
                }.getOrDefault(false)
            }
        }
        // No account-wide sync on tap. Warm one random uncached source for future taps.
        // A cloud-only library needs the first playable response before it can start.
        if (cold.isEmpty()) return sampled
        suspend fun fetch(load: suspend () -> List<PlayableTrack>) = try {
            load()
        } catch (error: Exception) {
            currentCoroutineContext().ensureActive()
            emptyList<PlayableTrack>()
        }
        if (sampled.isNotEmpty()) {
            if (warming?.isActive != true) warming = viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                fetch(cold.random())
            }
            return sampled
        }
        for (load in cold.shuffled()) {
            currentCoroutineContext().ensureActive()
            val tracks = fetch(load)
            val remote = LibraryPool().apply { add(tracks.size, tracks::get) }
            val sample = libraryCandidates(remote, online = true) { false }
            if (sample.isNotEmpty()) return sample
        }
        return emptyList()
    }

    // The detail screen's single source of truth: a Room flow collected for
    // the open playlist (see loadDetail). No optimistic copies, version
    // counters or pending markers — those fought each other and snapped
    // dragged orders back on reload.
    private var detailJob: kotlinx.coroutines.Job? = null
    private var loadJob: kotlinx.coroutines.Job? = null

    /** Compact order fingerprint for drag-save diagnostics logging. */
    private fun orderTag(tracks: List<GeneratedTrack>): String =
        tracks.take(3).joinToString("|") { it.name }

    val syncedPlaylistIds: StateFlow<Set<Long>?> = ytMusicPreferences.syncedPlaylistIds
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun toggleYtSync(playlistId: Long) {
        viewModelScope.launch {
            // A failed read must abort the toggle: an empty fallback here
            // would rewrite the sync selection from a partial list.
            val allIds = try {
                playlistRepository.getAll().map { it.id }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (e: Exception) {
                android.util.Log.e("PlaylistViewModel", "Couldn't read playlists for sync toggle", e)
                _uiState.update { it.copy(toastMessage = "Couldn't read playlists. Try again.") }
                return@launch
            }
            val current = ytMusicPreferences.syncedPlaylistIds.first() ?: allIds.toSet()
            val isSynced = playlistId in current
            ytMusicPreferences.togglePlaylistSync(allIds, playlistId, !isSynced)
            if (ytMusicPreferences.syncEnabled.first()) {
                runCatching { ytMusicSyncManager.syncNow("selection_change") }
            }
            _uiState.update {
                it.copy(toastMessage = if (!isSynced) "Playlist added to YouTube Music sync" else "Playlist removed from YouTube Music sync")
            }
        }
    }

    init {
        savedPendingM3u8()?.let { pending -> _uiState.update { it.copy(pendingM3u8Export = pending) } }
        load()
        viewModelScope.launch {
            settingsPreferences.settings
                .map { raw -> PlaylistSortMode.entries.firstOrNull { it.name == raw.playlistSortMode } ?: PlaylistSortMode.DATE_DESC }
                .distinctUntilChanged()
                .collect { savedMode ->
                    _uiState.update { current ->
                        if (current.sortMode == savedMode) current
                        else current.copy(sortMode = savedMode, playlists = sortPlaylists(current.playlists, savedMode))
                    }
                }
        }
        viewModelScope.launch {
            combine(
                settingsPreferences.settings.map { it.spotifyPlaylistsSyncEnabled },
                spotifyPreferences.isConnected,
            ) { enabled, connected ->
                enabled && connected
            }.distinctUntilChanged().collect { active ->
                _uiState.update { it.copy(isSpotifySyncEnabled = active) }
                if (active) {
                    loadSpotifyPlaylists()
                } else {
                    warming?.cancel()
                    spotifyShuffle.clear()
                    _uiState.update { it.copy(spotifyPlaylists = emptyList(), isSpotifyLoading = false) }
                }
            }
        }
        viewModelScope.launch {
            exportEvents.failures.collect { message ->
                _uiState.update { it.copy(toastMessage = message) }
            }
        }
        viewModelScope.launch {
            // List-screen refresh only; the detail screen renders its own
            // Room flow (see loadDetail) and is never rewritten here.
            playlistRepository.changes.debounce(750L).collect { load() }
        }
        viewModelScope.launch {
            ytMusicLibraryManager.playlists.collect { remote ->
                val openRemoteId = _uiState.value.detailPlaylist
                    ?.takeIf { it.isYouTubeOnly }
                    ?.id
                _uiState.update { current ->
                    val local = current.playlists.filterNot { it.isYouTubeOnly }
                    current.copy(playlists = mergeAndDeduplicatePlaylists(local, remote, current.sortMode))
                }
                if (openRemoteId != null && remote.any { it.id == openRemoteId }) {
                    ytMusicLibraryManager.loadDetail(openRemoteId)?.let { refreshed ->
                        _uiState.update { current ->
                            current.copy(
                                detailPlaylist = refreshed,
                                playlists = current.playlists.map { playlist ->
                                    if (playlist.id == refreshed.id) refreshed else playlist
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    fun loadSpotifyPlaylists() {
        viewModelScope.launch {
            _uiState.update { it.copy(isSpotifyLoading = true) }
            val (raw, likedCount) = coroutineScope {
                val playlistsDeferred = async {
                    try {
                        spotifyPlaylistImporter.fetchUserPlaylists()
                    } catch (e: Exception) {
                        currentCoroutineContext().ensureActive()
                        emptyList()
                    }
                }
                val likedCountDeferred = async {
                    try {
                        spotifyPlaylistImporter.fetchLikedSongsCount()
                    } catch (e: Exception) {
                        currentCoroutineContext().ensureActive()
                        null
                    }
                }
                playlistsDeferred.await() to likedCountDeferred.await()
            }
            val likedSummary = SpotifyUserPlaylist(
                id = "liked",
                name = "Liked Songs",
                description = "Your Spotify likes",
                artworkUrl = null,
                trackCount = likedCount,
            )
            val fullList = listOf(likedSummary) + raw
            _uiState.update { it.copy(spotifyPlaylists = fullList, isSpotifyLoading = false) }
        }
    }

    /** Re-reads from Room. Called on first composition and again whenever
     *  the Playlist tab regains visibility — see PlaylistScreen. */
    fun load(justSavedId: Long? = null) {
        if (_uiState.value.isSpotifySyncEnabled) {
            loadSpotifyPlaylists()
        }
        // Cancel the previous load: concurrent loads completed out of order
        // and a stale list overwrote post-delete state.
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            // Only the empty list shows a loader. Flipping it on every tab resume re-emitted
            // the state twice and rebuilt every visible card each time Home came back.
            if (_uiState.value.playlists.isEmpty()) _uiState.update { it.copy(isLoading = true) }
            val localOrNull = try {
                // The built-in "Local songs" playlist is always present.
                playlistRepository.getAll().let { all ->
                    if (all.any { it.mode == com.lastwave.app.data.playlist.LOCAL_SONGS_MODE }) all
                    else runCatching { playlistRepository.ensureLocalSongs() }
                        .map { playlistRepository.getAll() }
                        .getOrDefault(all)
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (e: Exception) {
                android.util.Log.e("PlaylistViewModel", "Error reading local playlists", e)
                null
            }
            // A failed read keeps the last good list on screen instead of
            // substituting empty (which also briefly un-links every remote
            // mirror in the combined projection).
            val local = localOrNull ?: run {
                _uiState.update { it.copy(isLoading = false) }
                return@launch
            }
            val remote = runCatching { ytMusicLibraryManager.playlists.value }.getOrDefault(emptyList())
            val all = mergeAndDeduplicatePlaylists(local, remote, _uiState.value.sortMode)
            val newest = justSavedId ?: all.maxByOrNull { it.createdAtMillis }?.id
            _uiState.update { current ->
                // List only: the detail screen renders its Room flow
                // (loadDetail), never this snapshot.
                current.copy(
                    isLoading = false,
                    playlists = all,
                    newestId = newest,
                    expandedIds = if (justSavedId != null) setOf(justSavedId) else current.expandedIds,
                    justSavedBannerVisible = justSavedId != null,
                )
            }
            if (justSavedId != null) {
                all.firstOrNull { it.id == justSavedId }?.let { pl ->
                    try {
                        artworkRepository.enrichBatch(pl.tracks.take(6).map { it.name to it.artist })
                    } catch (cancellation: CancellationException) {
                        throw cancellation
                    } catch (e: Exception) {
                        android.util.Log.e("PlaylistViewModel", "Error pre-warming artwork", e)
                    }
                }
            }
            refreshYouTubeCollections()
            try {
                ytMusicLibraryManager.refresh()
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (e: Exception) {
                android.util.Log.e("PlaylistViewModel", "Error refreshing YT library", e)
            }
            runCatching { ytMusicSyncManager.syncNow("playlist_open") }
        }
    }

    /**
     * Opens a playlist's detail. Local playlists render straight from their
     * Room flow — every committed write (drag saves included) re-emits here,
     * so the UI order is always the DB order with no second copy to fight.
     * Remote (negative-id) playlists keep the library-manager callback path.
     */
    fun loadDetail(playlistId: Long) {
        detailJob?.cancel()
        if (playlistId < 0L) {
            detailJob = viewModelScope.launch {
                _uiState.update { it.copy(isDetailLoading = true) }
                ytMusicLibraryManager.loadDetail(playlistId) { updated ->
                    _uiState.update { current ->
                        // Background refreshes for a previously opened playlist
                        // must not overwrite the detail now on screen.
                        val openId = current.detailPlaylist?.id
                        if (openId != null && openId != updated.id) {
                            current
                        } else {
                            current.copy(
                                isDetailLoading = updated.tracks.isEmpty() && current.isDetailLoading,
                                detailPlaylist = updated,
                                playlists = current.playlists.map { existing ->
                                    if (existing.id == updated.id) updated else existing
                                },
                            )
                        }
                    }
                    if (updated.tracks.isNotEmpty()) {
                        viewModelScope.launch {
                            try {
                                artworkRepository.enrichBatch(updated.tracks.take(10).map { t -> t.name to t.artist })
                            } catch (cancellation: CancellationException) {
                                throw cancellation
                            } catch (e: Exception) {
                                android.util.Log.e("PlaylistViewModel", "Error pre-warming artwork", e)
                            }
                        }
                    }
                }
                _uiState.update { it.copy(isDetailLoading = false) }
            }
            return
        }
        detailJob = viewModelScope.launch {
            _uiState.update { it.copy(isDetailLoading = true) }
            var enriched = false
            playlistRepository.observePlaylist(playlistId).collect { pl ->
                _uiState.update { current ->
                    if (pl == null || pl == current.detailPlaylist) {
                        current.copy(isDetailLoading = false)
                    } else {
                        current.copy(
                            isDetailLoading = false,
                            detailPlaylist = pl,
                            playlists = if (current.playlists.any { it.id == pl.id }) {
                                current.playlists.map { existing -> if (existing.id == pl.id) pl else existing }
                            } else current.playlists + pl,
                        )
                    }
                }
                if (pl != null && pl.tracks.isNotEmpty() && !enriched) {
                    enriched = true
                    try {
                        artworkRepository.enrichBatch(pl.tracks.take(10).map { it.name to it.artist })
                    } catch (cancellation: CancellationException) {
                        throw cancellation
                    } catch (e: Exception) {
                        android.util.Log.e("PlaylistViewModel", "Error pre-warming artwork", e)
                    }
                }
            }
        }
    }

    fun setSortMode(mode: PlaylistSortMode) {
        _uiState.update { s ->
            val sorted = sortPlaylists(s.playlists, mode)
            s.copy(sortMode = mode, playlists = sorted)
        }
        viewModelScope.launch {
            runCatching { settingsPreferences.setPlaylistSortMode(mode.name) }
        }
    }

    private fun sortPlaylists(playlists: List<SavedPlaylist>, mode: PlaylistSortMode): List<SavedPlaylist> {
        val collator = java.text.Collator.getInstance().apply { strength = java.text.Collator.PRIMARY }
        val byName = Comparator<SavedPlaylist> { a, b ->
            val ta = a.title.trim()
            val tb = b.title.trim()
            val c = collator.compare(ta, tb)
            if (c != 0) c else ta.compareTo(tb, ignoreCase = true).let { if (it != 0) it else ta.compareTo(tb) }
        }
        val pinOrder = compareByDescending<SavedPlaylist> { it.mode == LIKED_SONGS_MODE && it.isPinned }
            .thenByDescending { it.isPinned }
        val comparator = when (mode) {
            PlaylistSortMode.DATE_DESC -> pinOrder
                .thenByDescending { it.createdAtMillis }
                .thenComparing(byName)
            PlaylistSortMode.DATE_ASC -> pinOrder
                // Remote YT-only playlists lack a creation timestamp (0L); keep them after dated local ones.
                .thenBy { it.createdAtMillis <= 0L }
                .thenBy { it.createdAtMillis }
                .thenComparing(byName)
            PlaylistSortMode.NAME -> pinOrder.thenComparing(byName)
            PlaylistSortMode.TRACK_COUNT -> pinOrder
                .thenByDescending { it.remoteTrackCount ?: it.tracks.size }
                .thenComparing(byName)
        }
        return playlists.sortedWith(comparator)
    }

    private fun mergeAndDeduplicatePlaylists(
        local: List<SavedPlaylist>,
        remote: List<SavedPlaylist>,
        mode: PlaylistSortMode,
    ): List<SavedPlaylist> {
        val dedupedRemote = remote.filterNot { r ->
            local.any { l ->
                (l.remotePlaylistId != null && l.remotePlaylistId == r.remotePlaylistId) ||
                l.title.equals(r.title, ignoreCase = true)
            }
        }
        return sortPlaylists(local + dedupedRemote, mode).distinctBy { it.id }
    }

    fun dismissJustSavedBanner() = _uiState.update { it.copy(justSavedBannerVisible = false) }

    fun toggleExpanded(id: Long) {
        _uiState.update { s ->
            val next = s.expandedIds.toMutableSet()
            if (id in next) next.remove(id) else next.add(id)
            s.copy(expandedIds = next)
        }
    }

    fun openCreateDialog() = _uiState.update { it.copy(createDialogVisible = true) }
    fun dismissCreateDialog() = _uiState.update { it.copy(createDialogVisible = false) }

    fun createCustomPlaylist(title: String) {
        if (title.isBlank()) return
        viewModelScope.launch {
            val playlist = try {
                playlistRepository.createCustom(title)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (e: Exception) {
                android.util.Log.e("PlaylistViewModel", "Create playlist failed", e)
                _uiState.update { it.copy(toastMessage = "Couldn't create playlist") }
                return@launch
            }
            _uiState.update {
                it.copy(
                    createDialogVisible = false,
                    expandedIds = it.expandedIds + playlist.id,
                    toastMessage = "Created ${playlist.title}",
                )
            }
            load()
        }
    }

    fun requestRename(id: Long) = _uiState.update { it.copy(renamePlaylistId = id) }
    fun dismissRename() = _uiState.update { it.copy(renamePlaylistId = null) }

    fun renamePlaylist(title: String) {
        val id = _uiState.value.renamePlaylistId ?: return
        if (title.isBlank()) return
        viewModelScope.launch {
            val renamed = try {
                playlistRepository.rename(id, title)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (e: Exception) {
                android.util.Log.e("PlaylistViewModel", "Rename playlist failed", e)
                _uiState.update { it.copy(renamePlaylistId = null, toastMessage = "Couldn't rename playlist") }
                return@launch
            }
            // rename() returns null for a deleted id and the unchanged row
            // for Liked Songs: neither is a successful rename.
            val succeeded = renamed != null && renamed.title.equals(title.trim(), ignoreCase = true)
            _uiState.update {
                it.copy(
                    renamePlaylistId = null,
                    toastMessage = if (succeeded) "Playlist renamed" else "Couldn't rename playlist",
                )
            }
            load()
        }
    }

    fun makeLocal(id: Long) {
        viewModelScope.launch {
            val saved = try {
                ytMusicLibraryManager.makeLocal(id)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (e: Exception) {
                android.util.Log.e("PlaylistViewModel", "Make-local failed for $id", e)
                null
            }
            _uiState.update {
                it.copy(
                    toastMessage = if (saved != null) "${saved.title} is now available locally" else "Couldn't make playlist local",
                    detailPlaylist = saved ?: it.detailPlaylist,
                )
            }
            if (saved != null) load(justSavedId = saved.id)
        }
    }

    fun setCustomCover(id: Long, uri: String?) {
        viewModelScope.launch {
            val updated = try {
                playlistRepository.setCustomCover(id, uri)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (e: Exception) {
                android.util.Log.e("PlaylistViewModel", "Set playlist cover failed", e)
                _uiState.update { it.copy(toastMessage = "Couldn't update playlist cover") }
                return@launch
            }
            _uiState.update {
                it.copy(
                    toastMessage = when {
                        updated == null -> "Couldn't update playlist cover"
                        uri.isNullOrBlank() -> "Using automatic playlist cover"
                        else -> "Playlist cover updated"
                    },
                )
            }
            load()
        }
    }

    fun togglePinned(id: Long) {
        val playlist = _uiState.value.playlists.firstOrNull { it.id == id }
            ?: _uiState.value.detailPlaylist?.takeIf { it.id == id }
            ?: return
        viewModelScope.launch {
            // Re-read inside the launch: a double-tap raced the stale snapshot
            // above and pinned/unpinned twice to the same state.
            val fresh = playlistRepository.getById(id) ?: playlist
            val willBePinned = !fresh.isPinned
            val applied = try {
                if (id < 0L) {
                    ytMusicLibraryManager.togglePinned(id, willBePinned)
                    willBePinned
                } else {
                    playlistRepository.setPinned(id, willBePinned)?.isPinned
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (e: Exception) {
                android.util.Log.e("PlaylistViewModel", "Toggle pin failed for $id", e)
                null
            }
            if (applied == null) {
                _uiState.update { it.copy(toastMessage = "Couldn't update pinned state") }
                return@launch
            }
            _uiState.update { current ->
                val updatedPlaylists = current.playlists.map { if (it.id == id) it.copy(isPinned = applied) else it }
                val sorted = sortPlaylists(updatedPlaylists, current.sortMode)
                current.copy(
                    playlists = sorted,
                    detailPlaylist = if (current.detailPlaylist?.id == id) current.detailPlaylist?.copy(isPinned = applied) else current.detailPlaylist,
                    toastMessage = if (applied) "Playlist pinned to top" else "Playlist unpinned",
                )
            }
            if (id >= 0L) load()
        }
    }

    fun removeTrack(playlistId: Long, index: Int) {
        val before = _uiState.value.detailPlaylist?.takeIf { it.id == playlistId }
        if (playlistId < 0L && before != null && index in before.tracks.indices) {
            _uiState.update { current ->
                current.copy(
                    detailPlaylist = before.copy(
                        tracks = before.tracks.filterIndexed { trackIndex, _ -> trackIndex != index },
                        remoteTrackCount = before.remoteTrackCount?.let { maxOf(0, it - 1) },
                    ),
                )
            }
        }
        viewModelScope.launch {
            val updated = if (playlistId < 0L) {
                ytMusicLibraryManager.removeTrack(playlistId, index)
            } else {
                // Resolve by identity + occurrence from the snapshot taken
                // above, not the raw index: a concurrent prepend/shift
                // between tap and write would otherwise delete a stranger.
                val target = before?.tracks?.getOrNull(index)
                if (target != null) {
                    val occurrence = before.tracks.take(index).count { it.sameSongAs(target) }
                    playlistRepository.removeTrack(playlistId, target, occurrence)
                } else {
                    playlistRepository.removeTrack(playlistId, index)
                }
            }
            _uiState.update { current ->
                val removed = before != null && updated != null && updated.tracks.size < before.tracks.size
                current.copy(
                    detailPlaylist = if (current.detailPlaylist?.id == playlistId) updated ?: before else current.detailPlaylist,
                    toastMessage = if (removed || (before == null && updated != null)) {
                        "Song removed from playlist"
                    } else {
                        "Couldn't remove song"
                    },
                )
            }
            if (playlistId >= 0L) {
                load()
                localMusicLibrary.cleanupOrphansAsync()
            }
        }
    }

    /**
     * Persists a completed drag's final order in one write. The drag itself
     * previews in composable-local state (see PlaylistDetailScreen); this is
     * the only writer of track order for a drag, and the detail screen
     * renders the Room flow, so there is no optimistic copy for a reload to
     * fight. YouTube-only playlists have no remote move API, so they stay locked.
     */
    fun moveTrack(playlistId: Long, fromIndex: Int, toIndex: Int) {
        if (fromIndex == toIndex) return
        if (playlistId < 0L) {
            _uiState.update { it.copy(toastMessage = "Reorder works for local playlists") }
            return
        }
        val current = _uiState.value.detailPlaylist?.takeIf { it.id == playlistId } ?: return
        if (fromIndex !in current.tracks.indices || toIndex !in current.tracks.indices) return
        val reordered = current.tracks.toMutableList().apply {
            add(toIndex, removeAt(fromIndex))
        }
        persistOrder(playlistId, reordered)
    }

    fun persistOrder(playlistId: Long, orderedTracks: List<GeneratedTrack>) {
        if (playlistId < 0L) {
            _uiState.update { it.copy(toastMessage = "Reorder works for local playlists") }
            return
        }
        // Synchronously update UI state so Compose never recomposes with the stale
        // pre-drag order on drop while Room writes asynchronously.
        _uiState.update { current ->
            val updatedDetail = current.detailPlaylist?.takeIf { it.id == playlistId }?.copy(tracks = orderedTracks)
            current.copy(
                detailPlaylist = updatedDetail ?: current.detailPlaylist,
                playlists = current.playlists.map { if (it.id == playlistId) it.copy(tracks = orderedTracks) else it },
            )
        }
        viewModelScope.launch {
            withContext(NonCancellable) {
                try {
                    val persisted = playlistRepository.replaceTrackOrder(playlistId, orderedTracks)
                    if (persisted == null) {
                        android.util.Log.w(
                            "PlaylistViewModel",
                            "replaceTrackOrder refused id=$playlistId tracks=${orderedTracks.size} first3=${orderTag(orderedTracks)}",
                        )
                        _uiState.update { it.copy(toastMessage = "Couldn't save new order") }
                    } else {
                        android.util.Log.w(
                            "PlaylistViewModel",
                            "Persisted drag order id=$playlistId first3=${orderTag(orderedTracks)}",
                        )
                    }
                } catch (error: Exception) {
                    currentCoroutineContext().ensureActive()
                    _uiState.update { it.copy(toastMessage = "Couldn't save new order") }
                }
            }
        }
    }

    /**
     * Moves songs from one local playlist to another. They are added to the
     * target first and only then removed here, so a failure in between leaves
     * a copy instead of losing songs. Liked Songs goes through
     * [com.lastwave.app.data.playlist.LikedSongsManager] so the hearts follow.
     */
    fun moveTracks(sourceId: Long, targetId: Long, tracks: List<GeneratedTrack>) {
        if (tracks.isEmpty() || sourceId < 0L || targetId < 0L) return
        // Same-playlist move: appendMissing is a no-op for it, so falling
        // through would delete the picked songs from the only copy.
        if (sourceId == targetId) return
        // NonCancellable: leaving the screen mid-move must not stop between the add and the remove.
        viewModelScope.launch(NonCancellable) {
            try {
                val target = playlistRepository.getById(targetId) ?: return@launch
                if (target.mode == LIKED_SONGS_MODE) {
                    likedSongsManager.mergeTracks(tracks)
                } else if (!appendMissing(targetId, tracks)) {
                    _uiState.update { it.copy(toastMessage = "Couldn't move songs") }
                    return@launch
                }
                // CAS retry, like LikedSongsManager.mergeTracks: a concurrent
                // edit of the source makes the write fail instead of being lost.
                var removed = false
                var nothingMatched = false
                repeat(3) {
                    if (removed || nothingMatched) return@repeat
                    val source = playlistRepository.getById(sourceId) ?: return@repeat
                    val left = removeMovedTracks(source.tracks, tracks)
                    if (left.size == source.tracks.size) {
                        // No picked song matches the stored row any more:
                        // writing `left` would only re-toast a copy as a move.
                        nothingMatched = true
                        return@repeat
                    }
                    removed = playlistRepository.replaceTracksForSync(sourceId, left, source.tracks) != null
                }
                _uiState.update {
                    it.copy(
                        toastMessage = if (removed) {
                            "${tracks.size} songs moved to ${target.title}"
                        } else {
                            "Copied to ${target.title}, but couldn't remove them here"
                        },
                    )
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (e: Exception) {
                android.util.Log.e("PlaylistViewModel", "Error moving songs", e)
                _uiState.update { it.copy(toastMessage = "Couldn't move songs") }
            }
            loadDetail(sourceId)
            load()
        }
    }

    /** Appends the songs [targetId] lacks in one compare-and-swap write, retried on a concurrent edit. */
    private suspend fun appendMissing(targetId: Long, tracks: List<GeneratedTrack>): Boolean {
        repeat(3) {
            val target = playlistRepository.getById(targetId) ?: return false
            val fresh = tracks.fold(emptyList<GeneratedTrack>()) { kept, track ->
                if ((target.tracks + kept).any { it.sameSongAs(track) }) kept else kept + track
            }
            if (fresh.isEmpty()) return true
            if (playlistRepository.replaceTracksForSync(targetId, target.tracks + fresh, target.tracks) != null) return true
        }
        return false
    }

    fun requestDelete(id: Long) = _uiState.update { it.copy(deleteConfirmForPlaylistId = id) }
    fun dismissDeleteConfirm() = _uiState.update { it.copy(deleteConfirmForPlaylistId = null) }

    fun confirmDelete() {
        val id = _uiState.value.deleteConfirmForPlaylistId ?: return
        viewModelScope.launch {
            val deleted = withContext(NonCancellable) { deletePlaylist(id) }
            if (id >= 0L) localMusicLibrary.cleanupOrphansAsync()

            if (deleted) {
                _uiState.update { state ->
                    state.copy(
                        deleteConfirmForPlaylistId = null,
                        playlists = state.playlists.filterNot { it.id == id },
                        detailPlaylist = state.detailPlaylist?.takeUnless { it.id == id },
                        toastMessage = "Playlist deleted",
                    )
                }
                if (id >= 0L) load()
            } else {
                _uiState.update {
                    it.copy(
                        deleteConfirmForPlaylistId = null,
                        toastMessage = "Couldn't delete playlist. Try again.",
                    )
                }
            }
        }
    }

    /**
     * Local playlists are deleted from Room (their YouTube mirror follows via
     * the sync's orphan sweep); connected-account playlists (negative ids) via
     * the library manager. Returns whether it is gone.
     *
     * Callers run this under NonCancellable: the detail screen calls
     * confirmDelete() and pops itself at once, clearing this ViewModel, while
     * the delete still waits on the repository's startup sync and the network.
     */
    private suspend fun deletePlaylist(id: Long): Boolean = try {
        if (id < 0L) ytMusicLibraryManager.deleteLibraryPlaylist(id) else playlistRepository.delete(id)
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (error: Exception) {
        android.util.Log.e("PlaylistViewModel", "Couldn't delete playlist $id", error)
        false
    }

    fun deleteMultiple(ids: Set<Long>) {
        viewModelScope.launch {
            val deletedIds = withContext(NonCancellable) { ids.filterTo(mutableSetOf()) { deletePlaylist(it) } }
            val failed = ids.size - deletedIds.size
            localMusicLibrary.cleanupOrphansAsync()
            _uiState.update { state ->
                state.copy(
                    playlists = state.playlists.filterNot { it.id in deletedIds },
                    detailPlaylist = state.detailPlaylist?.takeUnless { it.id in deletedIds },
                    toastMessage = when {
                        failed > 0 -> "Couldn't delete $failed playlist${if (failed == 1) "" else "s"}. Try again."
                        deletedIds.isNotEmpty() -> "Deleted ${deletedIds.size} playlist${if (deletedIds.size == 1) "" else "s"}"
                        else -> state.toastMessage
                    },
                )
            }
            load()
        }
    }

    fun openExportSheet(id: Long) = _uiState.update { it.copy(exportSheetForPlaylistId = id) }
    fun dismissExportSheet() = _uiState.update { it.copy(exportSheetForPlaylistId = null) }

    fun exportSave(id: Long, format: ExportFormat) {
        if (format == ExportFormat.NETHERFLOW) {
            copyNetherFlowLink(id)
            return
        }
        // M3U8 writes through the system document picker so the file lands where
        // the user chose; see prepareM3u8Export().
        if (format == ExportFormat.M3U8) return
        val playlist = playlistForExport(id) ?: return
        val filename = exportFilename(playlist, format)
        val content = exportContent(playlist, format)
        fileExportHelper.saveToDocuments(filename, content)
        _uiState.update { it.copy(exportSheetForPlaylistId = null, toastMessage = "Saved $filename") }
    }

    /**
     * Prepares an M3U8 export of playlist [id] and returns the suggested
     * filename for the system document picker (CreateDocument), or null when
     * there is nothing local to export. M3U8 references only files already on
     * this device, so a playlist with no local tracks is explained instead of
     * opening a picker for an empty file. The screen launches the picker when
     * this returns a filename; its result comes back through [completeM3u8Export].
     */
    fun prepareM3u8Export(id: Long): String? {
        val playlist = playlistForExport(id) ?: return null
        val export = PlaylistExportFormat.toM3u8(playlist.title, playlist.tracks)
        if (export.exportedCount == 0) {
            storePendingM3u8(null)
            _uiState.update {
                it.copy(
                    exportSheetForPlaylistId = null,
                    pendingM3u8Export = null,
                    toastMessage = m3u8NothingLocalMessage(export.skippedStreamingCount),
                )
            }
            return null
        }
        val pending = PendingM3u8Export(id, exportFilename(playlist, ExportFormat.M3U8))
        storePendingM3u8(pending)
        _uiState.update { it.copy(exportSheetForPlaylistId = null, pendingM3u8Export = pending) }
        return pending.suggestedFilename
    }

    /** Clears a prepared M3U8 export when the document picker could not open. */
    fun cancelPendingM3u8Export() {
        storePendingM3u8(null)
        _uiState.update { it.copy(pendingM3u8Export = null) }
    }

    /**
     * Finishes an M3U8 export once the document picker returns [uri] (null when
     * the user backed out). The content is written as UTF-8 through SAF, so it
     * lands wherever the user chose instead of the app-external Documents copy
     * CSV and M3U save to.
     */
    fun completeM3u8Export(uri: Uri?) {
        // The pending request lives in SavedStateHandle: the picker can outlive
        // the process, and the recreated ViewModel still has to find it.
        val pending = _uiState.value.pendingM3u8Export ?: savedPendingM3u8() ?: return
        storePendingM3u8(null)
        _uiState.update { it.copy(pendingM3u8Export = null) }
        if (uri == null) return
        // NonCancellable: the picker already created the document, so leaving
        // the screen while the write runs must not leave that file empty.
        viewModelScope.launch(NonCancellable) {
            val playlist = playlistForExport(pending.playlistId) ?: reloadPlaylistForExport(pending.playlistId)
            if (playlist == null) {
                _uiState.update { it.copy(toastMessage = "Playlist could not be loaded") }
                return@launch
            }
            val export = PlaylistExportFormat.toM3u8(playlist.title, playlist.tracks)
            try {
                fileExportHelper.writeTextToUri(uri, export.content)
                _uiState.update { it.copy(toastMessage = m3u8SavedMessage(pending.suggestedFilename, export)) }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (e: Exception) {
                _uiState.update { it.copy(toastMessage = "Couldn't save ${pending.suggestedFilename}. Try again.") }
            }
        }
    }

    private fun savedPendingM3u8(): PendingM3u8Export? {
        val playlistId = savedStateHandle.get<Long>(KEY_M3U8_PLAYLIST_ID) ?: return null
        val filename = savedStateHandle.get<String>(KEY_M3U8_FILENAME) ?: return null
        return PendingM3u8Export(playlistId, filename)
    }

    private fun storePendingM3u8(pending: PendingM3u8Export?) {
        if (pending == null) {
            savedStateHandle.remove<Long>(KEY_M3U8_PLAYLIST_ID)
            savedStateHandle.remove<String>(KEY_M3U8_FILENAME)
        } else {
            savedStateHandle[KEY_M3U8_PLAYLIST_ID] = pending.playlistId
            savedStateHandle[KEY_M3U8_FILENAME] = pending.suggestedFilename
        }
    }

    /** After process recreation the list has not loaded yet, so read the playlist directly. */
    private suspend fun reloadPlaylistForExport(id: Long): SavedPlaylist? {
        val playlist = try {
            if (id < 0L) ytMusicLibraryManager.loadDetail(id) else playlistRepository.getById(id)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (e: Exception) {
            android.util.Log.e("PlaylistViewModel", "Couldn't reload playlist $id for M3U8 export", e)
            null
        } ?: return null
        _uiState.update { current ->
            current.copy(
                playlists = if (current.playlists.any { it.id == playlist.id }) {
                    current.playlists.map { if (it.id == playlist.id) playlist else it }
                } else {
                    current.playlists + playlist
                },
                detailPlaylist = if (current.detailPlaylist?.id == playlist.id) playlist else current.detailPlaylist,
            )
        }
        return playlist
    }

    fun exportShare(id: Long, format: ExportFormat) {
        if (format == ExportFormat.NETHERFLOW) {
            exportToNetherFlow(id)
            return
        }
        val playlist = playlistForExport(id) ?: return
        if (format == ExportFormat.M3U8) {
            val export = PlaylistExportFormat.toM3u8(playlist.title, playlist.tracks)
            if (export.exportedCount == 0) {
                _uiState.update {
                    it.copy(
                        exportSheetForPlaylistId = null,
                        toastMessage = m3u8NothingLocalMessage(export.skippedStreamingCount),
                    )
                }
                return
            }
            fileExportHelper.shareFile(exportFilename(playlist, ExportFormat.M3U8), export.content, "audio/x-mpegurl")
            _uiState.update {
                it.copy(
                    exportSheetForPlaylistId = null,
                    toastMessage = if (export.skippedStreamingCount > 0) {
                        "Shared ${exportFilename(playlist, ExportFormat.M3U8)}. Skipped ${streamingTrackCount(export.skippedStreamingCount)}."
                    } else it.toastMessage,
                )
            }
            return
        }
        val filename = exportFilename(playlist, format)
        val content = exportContent(playlist, format)
        val mime = if (format == ExportFormat.CSV) "text/csv" else "audio/x-mpegurl"
        fileExportHelper.shareFile(filename, content, mime)
        _uiState.update { it.copy(exportSheetForPlaylistId = null) }
    }

    fun exportToNetherFlow(id: Long) {
        launchNetherFlowExport(id, emptyMessage = "No songs to send in this playlist") { playlist, result ->
            if (result.fitsAndroidShare) {
                runCatching {
                    fileExportHelper.shareToPackageOrChooser(
                        text = result.url,
                        subject = playlist.title,
                        targetPackage = NetherFlowPlaylistExporter.NETHERFLOW_PACKAGE,
                        chooserTitle = "Add to NetherFlow",
                    )
                }.onFailure {
                    fileExportHelper.copyTextToClipboard(playlist.title, result.url)
                    _uiState.update { it.copy(toastMessage = "NetherFlow link copied to clipboard") }
                }
            } else {
                fileExportHelper.copyTextToClipboard(playlist.title, result.url)
                _uiState.update {
                    it.copy(toastMessage = "NetherFlow link copied — paste it in NetherFlow Search")
                }
            }
        }
    }

    fun copyNetherFlowLink(id: Long) {
        launchNetherFlowExport(id, emptyMessage = "No songs in this playlist") { playlist, result ->
            val copied = fileExportHelper.copyTextToClipboard(playlist.title, result.url)
            _uiState.update {
                it.copy(
                    toastMessage = if (copied) "NetherFlow link copied" else "Couldn't copy NetherFlow link",
                )
            }
        }
    }

    private fun launchNetherFlowExport(
        id: Long,
        emptyMessage: String,
        onReady: (SavedPlaylist, NetherFlowPlaylistExporter.ExportResult.Ready) -> Unit,
    ) {
        _uiState.update { it.copy(exportSheetForPlaylistId = null) }
        viewModelScope.launch {
            val playlist = resolvePlaylistWithTracks(id)
            if (playlist == null) {
                _uiState.update { it.copy(toastMessage = "Playlist could not be loaded") }
                return@launch
            }
            val exporter = NetherFlowPlaylistExporter(fileExportHelper.resolveOkHttpClient())
            when (val result = exporter.createShareLink(playlist, allowRelay = true)) {
                is NetherFlowPlaylistExporter.ExportResult.Empty -> {
                    _uiState.update { it.copy(toastMessage = emptyMessage) }
                }
                is NetherFlowPlaylistExporter.ExportResult.Ready -> onReady(playlist, result)
            }
        }
    }
    private fun playlistForExport(id: Long): SavedPlaylist? =
        _uiState.value.playlists.firstOrNull { it.id == id }
            ?: _uiState.value.detailPlaylist?.takeIf { it.id == id }

    private fun exportFilename(playlist: SavedPlaylist, format: ExportFormat): String {
        val safeTitle = fileExportHelper.sanitizeFilename(playlist.title)
        return when (format) {
            ExportFormat.CSV -> "$safeTitle.csv"
            ExportFormat.M3U -> "$safeTitle(${PlaylistExportFormat.templateLabelFor(playlist.mode)}).m3u"
            ExportFormat.NETHERFLOW -> "$safeTitle.txt"
            ExportFormat.M3U8 -> "$safeTitle.m3u8"
        }
    }

    private fun exportContent(playlist: SavedPlaylist, format: ExportFormat): String = when (format) {
        ExportFormat.CSV -> PlaylistExportFormat.toCsv(playlist.tracks)
        ExportFormat.M3U -> PlaylistExportFormat.toM3u(playlist.title, playlist.tracks)
        ExportFormat.NETHERFLOW -> ""
        ExportFormat.M3U8 -> PlaylistExportFormat.toM3u8(playlist.title, playlist.tracks).content
    }

    private suspend fun resolvePlaylistWithTracks(playlistId: Long): SavedPlaylist? {
        var playlist = _uiState.value.playlists.firstOrNull { it.id == playlistId }
            ?: _uiState.value.detailPlaylist?.takeIf { it.id == playlistId }
            ?: runCatching { playlistRepository.getById(playlistId) }.getOrNull()
        if (playlist == null && playlistId < 0L) {
            playlist = runCatching { ytMusicLibraryManager.loadDetail(playlistId) }.getOrNull()
        }
        if (playlist != null && playlist.tracks.isEmpty() && playlist.isYouTubeOnly) {
            val refreshed = runCatching { ytMusicLibraryManager.loadDetail(playlistId) }.getOrNull()
            if (refreshed != null && refreshed.tracks.isNotEmpty()) {
                playlist = refreshed
                _uiState.update { current ->
                    current.copy(
                        detailPlaylist = if (current.detailPlaylist?.id == playlistId) refreshed else current.detailPlaylist,
                        playlists = current.playlists.map { existing ->
                            if (existing.id == refreshed.id) refreshed else existing
                        },
                    )
                }
            }
        }
        return playlist
    }

    private fun m3u8NothingLocalMessage(skipped: Int): String =
        if (skipped > 0) "M3U8 export includes only files stored on this device. Skipped ${streamingTrackCount(skipped)}."
        else "No local files to export as M3U8."

    private fun m3u8SavedMessage(filename: String, export: PlaylistExportFormat.M3u8Export): String =
        if (export.skippedStreamingCount == 0) "Saved $filename"
        else "Saved $filename. Skipped ${streamingTrackCount(export.skippedStreamingCount)}."

    private fun streamingTrackCount(count: Int): String =
        "$count streaming-only track${if (count == 1) "" else "s"}"

    fun dismissToast() = _uiState.update { it.copy(toastMessage = null) }

    /** Queues a download for every playlist track that is not already on
     *  disk in Music/LastWave. Already-downloaded (or already-queued)
     *  tracks are skipped so tapping this twice never duplicates files. */
    fun downloadPlaylist(playlistId: Long) {
        viewModelScope.launch {
            val playlist = resolvePlaylistWithTracks(playlistId)
            if (playlist == null) {
                _uiState.update { it.copy(toastMessage = "Playlist could not be loaded") }
                return@launch
            }
            val tracks = playlist.tracks
            if (tracks.isEmpty()) {
                _uiState.update { it.copy(toastMessage = "No songs to download in this playlist") }
                return@launch
            }
            // Per-playlist quality policy (feature 18): one ceiling/floor for
            // every download in this playlist, applied the same way streaming is.
            val playlistPolicy = com.lastwave.app.data.quality.QualityRuntime.current
                .policyFor(playlistId.toString())
            val qualityOverride = playlistPolicy?.let { policy ->
                val global = runCatching {
                    trackDownloadManager.settingsPreferences.settings.first().downloadQuality
                }.getOrNull()?.takeIf { it in setOf(-1, 4, 5, 6, 7, 27, 28) }
                    ?: com.lastwave.app.data.quality.QualityTiers.MAX_HI_RES
                policy.applyTo(global)
            }
            var queued = 0
            var skipped = 0
            for (track in tracks) {
                // Imported files are already on the device.
                if (track.name.isBlank() || com.lastwave.app.data.generate.isLocalAudioPath(track.url)) {
                    skipped++
                    continue
                }
                if (trackDownloadManager.isDownloading(track.name, track.artist)) {
                    skipped++
                    continue
                }
                val alreadyDownloaded = runCatching {
                    trackDownloadManager.isTrackDownloaded(track.name, track.artist)
                }.getOrDefault(false)
                if (alreadyDownloaded) {
                    skipped++
                    continue
                }
                trackDownloadManager.downloadTrack(
                    track.name, track.artist, track.album, track.artworkUrl,
                    qualityOverride = qualityOverride,
                )
                queued++
            }
            _uiState.update {
                it.copy(
                    toastMessage = when {
                        queued > 0 && skipped > 0 -> "Downloading $queued songs ($skipped already saved)"
                        queued > 0 -> if (queued == 1) "Downloading 1 song" else "Downloading $queued songs"
                        else -> "All songs already downloaded"
                    },
                )
            }
            if (queued > 0) {
                routeNavigator.navigateTo(com.lastwave.app.ui.navigation.Screen.Downloads.route)
            }
        }
    }

    fun cancelPlaylistDownloads(playlistId: Long) {
        viewModelScope.launch {
            val playlist = _uiState.value.playlists.firstOrNull { it.id == playlistId }
                ?: _uiState.value.detailPlaylist?.takeIf { it.id == playlistId }
                ?: runCatching { playlistRepository.getById(playlistId) }.getOrNull()
            val tracks = playlist?.tracks.orEmpty()
            var cancelled = 0
            for (track in tracks) {
                if (trackDownloadManager.isDownloading(track.name, track.artist)) {
                    trackDownloadManager.cancelDownload(track.name, track.artist)
                    cancelled++
                }
            }
            _uiState.update {
                it.copy(
                    toastMessage = if (cancelled > 0) "Cancelled $cancelled downloads" else "No active downloads in playlist",
                )
            }
        }
    }

    fun deleteScrobble(trackName: String, artistName: String) {
        viewModelScope.launch {
            when (val result = authRepository.deleteScrobble(trackName, artistName, timestampMillis = null)) {
                is AuthRepository.DeleteScrobbleResult.Success -> {
                    _uiState.update { it.copy(toastMessage = "Scrobble deleted") }
                }
                is AuthRepository.DeleteScrobbleResult.AuthorizationRequired -> {
                    _uiState.update { it.copy(deleteScrobbleAuthRequired = true) }
                }
                is AuthRepository.DeleteScrobbleResult.NoTimestamp -> {
                    _uiState.update { it.copy(toastMessage = "Cannot delete \u2014 scrobble has no timestamp") }
                }
                is AuthRepository.DeleteScrobbleResult.Failed -> {
                    _uiState.update { it.copy(toastMessage = result.message) }
                }
            }
        }
    }

    fun dismissDeleteScrobbleAuthRequired() = _uiState.update { it.copy(deleteScrobbleAuthRequired = false) }

    fun refreshArtwork(name: String, artist: String) {
        viewModelScope.launch {
            artworkRepository.forceRefresh(name, artist)
            load()
        }
    }

    private companion object {
        const val KEY_M3U8_PLAYLIST_ID = "playlist_m3u8_export_playlist_id"
        const val KEY_M3U8_FILENAME = "playlist_m3u8_export_filename"
    }
}
