package com.lastwave.app.playback

import com.google.common.truth.Truth.assertThat
import com.lastwave.app.data.backup.BackupFile
import com.lastwave.app.data.backup.BackupPrefsSnapshot
import com.lastwave.app.data.backup.BackupRecommendationExclusionSnapshot
import com.lastwave.app.data.backup.BackupRepository
import com.lastwave.app.data.generate.GeneratedTrack
import com.lastwave.app.data.local.MiscSettings
import com.lastwave.app.data.playlist.PlaylistSyncUndoStore
import com.lastwave.app.data.repository.AccountConnectionHealth
import com.lastwave.app.data.scrobbler.ScrobbleLogStore
import com.lastwave.app.data.search.SearchResultItem
import io.mockk.mockk
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Before
import org.junit.Test

class TrustAndDailyDriverTest {

    @Before
    fun setUp() {
        PlaylistSyncUndoStore.clear()
        ScrobbleLogStore.clear()
    }

    @Test
    fun errorTaxonomy_explainsEveryCriticalFailureCategory() {
        val offline = ErrorTaxonomy.explain("failed", isOfflineMode = true)
        assertThat(offline.category).isEqualTo("OFFLINE_MODE")
        assertThat(offline.actionKind).isEqualTo(ErrorTaxonomy.ActionKind.TURN_OFF_OFFLINE_MODE)

        val age = ErrorTaxonomy.explain("Sign in to confirm your age restricted playback")
        assertThat(age.category).isEqualTo("AGE_RESTRICTED")
        assertThat(age.actionKind).isEqualTo(ErrorTaxonomy.ActionKind.RE_AUTH_YOUTUBE)

        val forbidden = ErrorTaxonomy.explain("HTTP 403 Forbidden from googlevideo")
        assertThat(forbidden.category).isEqualTo("STREAM_FORBIDDEN")
        assertThat(forbidden.actionKind).isEqualTo(ErrorTaxonomy.ActionKind.RETRY_PLAYBACK)

        val corrupt = ErrorTaxonomy.explain("Detected fake lossless header corruption")
        assertThat(corrupt.category).isEqualTo("CORRUPT_FILE")
        assertThat(corrupt.actionKind).isEqualTo(ErrorTaxonomy.ActionKind.REPAIR_DOWNLOAD)
    }

    @Test
    fun playlistSyncUndoStore_recordsOnlyRemovalsAndRestoresOnce() {
        val trackA = GeneratedTrack(name = "Song A", artist = "Artist 1", url = "https://music.youtube.com/watch?v=aaa")
        val trackB = GeneratedTrack(name = "Song B", artist = "Artist 2", url = "https://music.youtube.com/watch?v=bbb")

        val noRemoval = PlaylistSyncUndoStore.recordIfRemoved(
            playlistId = 10L,
            before = listOf(trackA),
            after = listOf(trackA, trackB),
        )
        assertThat(noRemoval).isNull()

        val recorded = PlaylistSyncUndoStore.recordIfRemoved(
            playlistId = 10L,
            before = listOf(trackA, trackB),
            after = listOf(trackA),
        )
        assertThat(recorded).isNotNull()
        assertThat(recorded!!.removedCount).isEqualTo(1)
        assertThat(recorded.previousTracks).hasSize(2)

        val consumed = PlaylistSyncUndoStore.consume(10L)
        assertThat(consumed?.previousTracks).containsExactly(trackA, trackB).inOrder()
        assertThat(PlaylistSyncUndoStore.peek(10L)).isNull()
    }

    @Test
    fun scrobbleLogStore_boundsEntriesAndPreservesNewestFirstOrder() {
        repeat(70) { i ->
            ScrobbleLogStore.record(
                service = "Last.fm",
                artist = "Artist $i",
                track = "Track $i",
                outcome = if (i % 2 == 0) ScrobbleLogStore.Outcome.SENT else ScrobbleLogStore.Outcome.QUEUED_RETRY,
                detail = "event $i",
            )
        }
        val entries = ScrobbleLogStore.snapshot()
        assertThat(entries).hasSize(60)
        assertThat(entries.first().track).isEqualTo("Track 69")
        assertThat(entries.last().track).isEqualTo("Track 10")
    }

    @Test
    fun accountConnectionHealth_reportsOfflineAndRetryAttentionAccurately() {
        val entries = AccountConnectionHealth.evaluate(
            AccountConnectionHealth.SnapshotInput(
                youtubeSignedIn = true,
                youtubeAccountLabel = "alex@example.com",
                lastFmUsername = "alex_lfm",
                listenBrainzConnected = true,
                libreFmUsername = null,
                spotifyLinked = false,
                pendingScrobbleCount = 3,
                offlineModeEnabled = true,
            ),
        )
        val yt = entries.first { it.service == "YouTube Music" }
        val lfm = entries.first { it.service == "Last.fm" }
        val lb = entries.first { it.service == "ListenBrainz" }
        assertThat(yt.status).isEqualTo(AccountConnectionHealth.Status.GUEST_OR_OPTIONAL)
        assertThat(yt.summary).contains("Offline Mode")
        assertThat(lfm.status).isEqualTo(AccountConnectionHealth.Status.ATTENTION_NEEDED)
        assertThat(lfm.summary).contains("3 queued for retry")
        assertThat(lb.status).isEqualTo(AccountConnectionHealth.Status.CONNECTED)
    }

    @Test
    fun backupDryRunRestore_validatesCountsAndWarningsWithoutMutatingData() {
        val repo = BackupRepository(
            context = mockk(relaxed = true),
            dataStore = mockk(relaxed = true),
            playlistDao = mockk(relaxed = true),
            recommendationExclusionDao = mockk(relaxed = true),
            playlistPublicMirror = mockk(relaxed = true),
            playlistRepository = mockk(relaxed = true),
        )
        val json = Json { encodeDefaults = true }
        val payload = json.encodeToString(
            BackupFile(
                createdAt = 123456L,
                appVersion = "5.4.0",
                prefs = BackupPrefsSnapshot(),
                playlists = emptyList(),
                recommendationExclusions = listOf(
                    BackupRecommendationExclusionSnapshot(
                        trackKey = "bad_band",
                        excludedAtMillis = 123L,
                        trackName = "Song",
                        artistName = "Bad Band",
                    ),
                ),
                extraStores = mapOf(
                    "autoeq_prefs" to BackupPrefsSnapshot(booleans = mapOf("enabled" to true)),
                    "unknown_store" to BackupPrefsSnapshot(strings = mapOf("foo" to "bar")),
                ),
            ),
        )
        val result = repo.dryRunRestore(payload)
        assertThat(result.valid).isTrue()
        assertThat(result.excludedArtistsCount).isEqualTo(1)
        assertThat(result.extraStoresCount).isEqualTo(1)
        assertThat(result.warnings.any { it.contains("unrecognized extra setting store") }).isTrue()

        val invalid = repo.dryRunRestore("{not-json")
        assertThat(invalid.valid).isFalse()
    }

    @Test
    fun miscSettingsAndSearchBadges_haveSafeDefaults() {
        val defaults = MiscSettings()
        assertThat(defaults.offlineModeEnabled).isFalse()
        assertThat(defaults.pauseOnHeadphoneDisconnect).isTrue()
        assertThat(defaults.resumeOnBluetoothReconnect).isFalse()
        assertThat(defaults.audioFocusPolicy).isEqualTo(0)

        val playerState = MusicPlayerState(isPlayingLocalCopy = true)
        assertThat(playerState.isPlayingLocalCopy).isTrue()

        val item = SearchResultItem(name = "Track", sourceBadge = "YouTube")
        assertThat(item.sourceBadge).isEqualTo("YouTube")
    }
}
