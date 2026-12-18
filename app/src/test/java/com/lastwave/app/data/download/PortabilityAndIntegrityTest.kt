package com.lastwave.app.data.download

import com.google.common.truth.Truth.assertThat
import com.lastwave.app.data.companion.LanPeerTransferServer
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class PortabilityAndIntegrityTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `folderTemplateSanitizer blocks traversal and scrubs illegal exFAT chars`() {
        val path = FolderTemplateSanitizer.formatRelativePath(
            template = "{artist}/{album}/{track:02d} - {title}.{ext}",
            artist = "../../etc/passwd",
            album = "Live: 2026 <Deluxe>?",
            title = "Track*Name|Test...",
            trackNumber = 3,
            ext = "FLAC",
        )
        assertThat(path).doesNotContain("..")
        assertThat(path).doesNotContain(":")
        assertThat(path).doesNotContain("<")
        assertThat(path).doesNotContain(">")
        assertThat(path).doesNotContain("?")
        assertThat(path).doesNotContain("*")
        assertThat(path).doesNotContain("|")
        assertThat(path).endsWith(".flac")
    }

    @Test
    fun `tripPackBuilder respects budget and duration limits`() {
        val builder = TripPackBuilder()
        val candidates = listOf(
            TripPackCandidate("1", "A", "Art", 3_600_000L, 400_000_000L, priorityScore = 10),
            TripPackCandidate("2", "B", "Art", 3_600_000L, 400_000_000L, priorityScore = 9),
            TripPackCandidate("3", "C", "Art", 3_600_000L, 400_000_000L, priorityScore = 8),
        )
        val plan = builder.buildPlan(candidates, targetDurationHours = 4f, storageBudgetGb = 0.9f)
        assertThat(plan.selectedTracks.map { it.trackId }).containsExactly("1", "2")
        assertThat(plan.totalBytes).isAtMost(900_000_000L)
    }

    @Test
    fun `integrityScanner detects valid flac vs bad header and truncated`() {
        val dir = tempFolder.newFolder("integrity")
        val validFlac = File(dir, "valid.flac").apply {
            val bytes = ByteArray(16_384) { 0x42 }
            bytes[0] = 'f'.code.toByte()
            bytes[1] = 'L'.code.toByte()
            bytes[2] = 'a'.code.toByte()
            bytes[3] = 'C'.code.toByte()
            writeBytes(bytes)
        }
        val badHeader = File(dir, "bad.flac").apply {
            writeBytes(ByteArray(16_384) { 0x11 })
        }
        val truncated = File(dir, "tiny.flac").apply {
            writeBytes(ByteArray(100))
        }

        assertThat(OfflineIntegrityScanner.inspectFile(validFlac, 16_384L).first)
            .isEqualTo(IntegrityStatus.OK)
        assertThat(OfflineIntegrityScanner.inspectFile(badHeader, 16_384L).first)
            .isEqualTo(IntegrityStatus.BAD_HEADER)
        assertThat(OfflineIntegrityScanner.inspectFile(truncated, 16_384L).first)
            .isEqualTo(IntegrityStatus.TRUNCATED)
    }

    @Test
    fun `lanPeerTransferServer enforces pin auth and blocks path traversal`() {
        val root = tempFolder.newFolder("lan")
        val inside = File(root, "album/song.flac").apply {
            parentFile?.mkdirs()
            writeText("audio")
        }
        val server = LanPeerTransferServer(root)

        assertThat(server.issueTokenForPin("000000").takeIf { server.pairingPin != "000000" }).isNull()
        assertThat(server.issueTokenForPin(server.pairingPin)).isNotNull()

        assertThat(LanPeerTransferServer.resolveContainedFile(root, "album/song.flac"))
            .isEqualTo(inside.canonicalFile)
        assertThat(LanPeerTransferServer.resolveContainedFile(root, "../../etc/passwd"))
            .isNull()
    }
}
