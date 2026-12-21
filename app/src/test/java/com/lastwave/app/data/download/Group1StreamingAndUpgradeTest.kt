package com.lastwave.app.data.download

import com.google.common.truth.Truth.assertThat
import com.lastwave.app.data.local.db.DownloadedTrackEntity
import com.lastwave.app.data.lossless.LosslessMusicApi
import com.lastwave.app.playback.AdaptiveNetworkProfile
import com.lastwave.app.playback.AdaptiveProfileSelector
import org.junit.Test
import java.io.File

class Group1StreamingAndUpgradeTest {

    @Test
    fun `adaptive profile selector picks anti-drop cellular weak on low bandwidth`() {
        val profile = AdaptiveProfileSelector.selectProfile(
            isConnected = true,
            isCellular = true,
            isUnmetered = false,
            bandwidthKbps = 800,
            batterySaver = false,
        )
        assertThat(profile).isEqualTo(AdaptiveNetworkProfile.CELLULAR_WEAK)
        val buffer = AdaptiveProfileSelector.bufferProfileFor(profile)
        assertThat(buffer.minBufferMs).isAtLeast(60_000)
        assertThat(buffer.bufferForPlaybackAfterRebufferMs).isAtLeast(4_000)
    }

    @Test
    fun `adaptive profile selector picks offline restricted when disconnected`() {
        val profile = AdaptiveProfileSelector.selectProfile(
            isConnected = false,
            isCellular = false,
            isUnmetered = false,
            bandwidthKbps = null,
            batterySaver = false,
        )
        assertThat(profile).isEqualTo(AdaptiveNetworkProfile.ROAMING_OR_OFFLINE)
    }

    @Test
    fun `upgrade planner skips already lossless tracks and enforces retry cap and cooldown`() {
        val lossyReady = DownloadedTrackEntity(
            trackKey = "k_ready",
            title = "Song A",
            artist = "Artist A",
            filePath = "/tmp/a.m4a",
            formatBadge = "M4A",
            bitrateKbps = 256,
            isLossless = false,
        )
        val lossyMaxedOut = lossyReady.copy(trackKey = "k_maxed", title = "Song B")
        val lossyCooldown = lossyReady.copy(trackKey = "k_cool", title = "Song C")
        val alreadyLossless = lossyReady.copy(trackKey = "k_flac", title = "Song D", isLossless = true, formatBadge = "FLAC")

        val now = 1_000_000_000L
        val attempts = mapOf(
            "k_maxed" to UpgradeAttemptRecord(attempts = DownloadUpgradePlanner.MAX_ATTEMPTS_PER_TRACK, lastAttemptAtMs = 0L),
            "k_cool" to UpgradeAttemptRecord(attempts = 1, lastAttemptAtMs = now - 60_000L),
        )

        val candidates = DownloadUpgradePlanner.selectCandidates(
            tracks = listOf(lossyReady, lossyMaxedOut, lossyCooldown, alreadyLossless),
            targetTier = LosslessMusicApi.QUALITY_CD_LOSSLESS,
            attempts = attempts,
            nowMs = now,
        )
        assertThat(candidates.map { it.track.trackKey }).containsExactly("k_ready")
    }

    @Test
    fun `safe backup and restore preserves original file on failed upgrade`() {
        val tempDir = java.nio.file.Files.createTempDirectory("lw_upgrade_test").toFile()
        try {
            val original = File(tempDir, "song.m4a").apply { writeText("original-audio") }
            val backup = DownloadUpgradePlanner.createBackupCopy(original)
            assertThat(backup).isNotNull()
            original.writeText("corrupted-partial")
            val restored = DownloadUpgradePlanner.restoreFromBackup(backup, original)
            assertThat(restored).isTrue()
            assertThat(original.readText()).isEqualTo("original-audio")
            assertThat(backup!!.exists()).isFalse()
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
