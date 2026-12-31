package com.lastwave.app.ui.playlist

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.google.common.truth.Truth.assertThat
import com.lastwave.app.data.generate.GeneratedTrack
import com.lastwave.app.data.local.MiscSettings
import com.lastwave.app.data.local.SettingsPreferences
import com.lastwave.app.data.playlist.LOCAL_SONGS_MODE
import com.lastwave.app.data.playlist.PlaylistExportEvents
import com.lastwave.app.data.playlist.PlaylistRepository
import com.lastwave.app.data.playlist.SavedPlaylist
import com.lastwave.app.data.spotify.SpotifyPreferences
import com.lastwave.app.data.ytmusic.YtMusicLibraryManager
import com.lastwave.app.data.ytmusic.YtMusicPreferences
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.unmockkAll
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test

/**
 * The rebuilt drag-persist contract: the detail screen renders the Room
 * flow (single source of truth) and a completed drag writes its final
 * order exactly once via [PlaylistViewModel.persistOrder]. There are no
 * optimistic copies or version guards left to snap the order back.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PlaylistReorderRequestsTest {
    private val dispatcher = StandardTestDispatcher()
    private val repository = mockk<PlaylistRepository>(relaxed = true)
    private val ytPreferences = mockk<YtMusicPreferences>()
    private val library = mockk<YtMusicLibraryManager>()
    private val spotify = mockk<SpotifyPreferences>()
    private val settings = mockk<SettingsPreferences>()
    private val exportEvents = mockk<PlaylistExportEvents>()
    private lateinit var viewModel: PlaylistViewModel
    private val a = GeneratedTrack("A", "Artist")
    private val b = GeneratedTrack("B", "Artist")
    private val c = GeneratedTrack("C", "Artist")
    private val playlist = SavedPlaylist(1, "Playlist", "", "custom", listOf(a, b, c), 1)
    private val writes = mutableListOf<CompletableDeferred<SavedPlaylist?>>()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        coEvery { repository.getAll() } returns listOf(playlist, playlist.copy(id = 2, mode = LOCAL_SONGS_MODE))
        coEvery { repository.getById(playlist.id) } returns playlist
        every { repository.observePlaylist(playlist.id) } returns flowOf(playlist)
        coEvery { repository.replaceTrackOrder(playlist.id, any()) } coAnswers {
            val d = CompletableDeferred<SavedPlaylist?>()
            writes += d
            d.await()
        }
        every { repository.changes } returns MutableSharedFlow()
        every { ytPreferences.syncedPlaylistIds } returns MutableStateFlow(null)
        every { library.playlists } returns MutableStateFlow(emptyList())
        coEvery { library.refresh() } returns Unit
        every { spotify.isConnected } returns MutableStateFlow(false)
        every { settings.settings } returns MutableStateFlow(MiscSettings())
        every { exportEvents.failures } returns MutableSharedFlow()
        viewModel = PlaylistViewModel(
            repository, mockk(relaxed = true), mockk(relaxed = true),
            mockk(relaxed = true), exportEvents, ytPreferences,
            mockk(relaxed = true), library, mockk(relaxed = true), mockk(relaxed = true),
            mockk(relaxed = true), mockk(relaxed = true), mockk(relaxed = true), spotify, settings, mockk(relaxed = true),
            mockk(relaxed = true) {
                every { albums } returns MutableStateFlow(emptyList())
                every { artists } returns MutableStateFlow(emptyList())
            },
            mockk(relaxed = true),
            mockk(relaxed = true) {
                every { connection } returns MutableStateFlow(com.lastwave.app.data.ytmusic.YtConnection.DISCONNECTED)
            },
            mockk(relaxed = true),
            SavedStateHandle(),
        )
    }

    @After
    fun tearDown() {
        viewModel.viewModelScope.cancel()
        Dispatchers.resetMain()
        unmockkAll()
    }

    @Test
    fun detailFollowsDbFlowEmissions() = runTest(dispatcher) {
        val reordered = playlist.copy(tracks = listOf(b, c, a))
        every { repository.observePlaylist(playlist.id) } returns flowOf(playlist, reordered)
        runCurrent()
        viewModel.loadDetail(playlist.id)
        runCurrent()
        assertThat(viewModel.uiState.value.detailPlaylist?.tracks).isEqualTo(listOf(b, c, a))
        assertThat(viewModel.uiState.value.playlists.first { it.id == playlist.id }.tracks)
            .isEqualTo(listOf(b, c, a))
    }

    @Test
    fun persistOrderWritesFinalOrderOnce() = runTest(dispatcher) {
        runCurrent()
        viewModel.loadDetail(playlist.id)
        runCurrent()
        val latestOrder = listOf(b, c, a)
        viewModel.persistOrder(playlist.id, latestOrder)
        runCurrent()
        coVerify(exactly = 1) { repository.replaceTrackOrder(playlist.id, latestOrder) }
        writes[0].complete(playlist.copy(tracks = latestOrder))
        runCurrent()
        assertThat(viewModel.uiState.value.toastMessage).isNull()
    }

    @Test
    fun persistOrderRefusalToastsAndLeavesFlowToCorrectUi() = runTest(dispatcher) {
        runCurrent()
        viewModel.loadDetail(playlist.id)
        runCurrent()
        viewModel.persistOrder(playlist.id, listOf(b, c, a))
        runCurrent()
        writes[0].complete(null)
        runCurrent()
        assertThat(viewModel.uiState.value.toastMessage).isEqualTo("Couldn't save new order")
    }

    @Test
    fun leavingScreenDoesNotCancelAnAlreadyRequestedWrite() = runTest(dispatcher) {
        runCurrent()
        viewModel.loadDetail(playlist.id)
        runCurrent()
        viewModel.persistOrder(playlist.id, listOf(b, a, c))
        runCurrent()
        viewModel.viewModelScope.cancel()
        writes[0].complete(playlist.copy(tracks = listOf(b, a, c)))
        runCurrent()
        coVerify(exactly = 1) { repository.replaceTrackOrder(playlist.id, listOf(b, a, c)) }
    }
}
