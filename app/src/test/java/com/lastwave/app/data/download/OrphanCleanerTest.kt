package com.lastwave.app.data.download

import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class OrphanCleanerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `scanDirectories flags old part and unreferenced lrc while sparing active and tracked`() {
        val cacheDir = tempFolder.newFolder("cache")
        val filesDir = tempFolder.newFolder("files")
        val downloadsDir = File(filesDir, "downloads").apply { mkdirs() }

        val now = 1_000_000_000L
        val oldTime = now - (10L * 60 * 60 * 1000)

        val oldPart = File(cacheDir, "dl_raw_123.tmp").apply {
            writeBytes(ByteArray(128))
            setLastModified(oldTime)
        }
        val freshPart = File(cacheDir, "dl_raw_fresh.part").apply {
            writeBytes(ByteArray(256))
            setLastModified(now - 1_000L)
        }
        val orphanLrc = File(downloadsDir, "orphan.lrc").apply {
            writeText("[00:01.00]orphan")
            setLastModified(oldTime)
        }
        val trackedLrc = File(downloadsDir, "tracked.lrc").apply {
            writeText("[00:01.00]tracked")
            setLastModified(oldTime)
        }

        val report = OrphanCleaner.scanDirectories(
            cacheDir = cacheDir,
            filesDir = filesDir,
            trackedAudioPaths = emptySet(),
            trackedLrcPaths = setOf(trackedLrc.absolutePath),
            nowMillis = now,
        )

        val flaggedFiles = report.candidates.map { it.file.absolutePath }
        assertThat(flaggedFiles).containsExactly(oldPart.absolutePath, orphanLrc.absolutePath)
        assertThat(flaggedFiles).doesNotContain(freshPart.absolutePath)
        assertThat(flaggedFiles).doesNotContain(trackedLrc.absolutePath)
        assertThat(report.totalReclaimableBytes).isEqualTo(128L + orphanLrc.length())
    }
}
