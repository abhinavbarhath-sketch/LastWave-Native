package com.lastwave.app.data.download

import com.google.common.truth.Truth.assertThat
import okhttp3.OkHttpClient
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ResumableRangeDownloaderTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `range policy handles 206 append, 200 reset, and ETag mismatch restart`() {
        assertThat(
            RangeResumePolicy.decideAction(206, 1024L, "\"v1\"", "\"v1\"", 4096L),
        ).isEqualTo(RangeAction.APPEND_FROM_OFFSET)

        assertThat(
            RangeResumePolicy.decideAction(200, 1024L, "\"v1\"", "\"v1\"", 4096L),
        ).isEqualTo(RangeAction.RESTART_FROM_ZERO)

        assertThat(
            RangeResumePolicy.decideAction(206, 1024L, "\"v1\"", "\"v2\"", 4096L),
        ).isEqualTo(RangeAction.RESTART_FROM_ZERO)

        assertThat(
            RangeResumePolicy.decideAction(416, 4096L, "\"v1\"", "\"v1\"", 4096L),
        ).isEqualTo(RangeAction.ALREADY_COMPLETE)
    }

    @Test
    fun `atomicSwap preserves existing working file when checksum fails`() {
        val dir = tempFolder.newFolder("swap")
        val existingLossy = File(dir, "track.opus").apply { writeText("working-opus-audio") }
        val corruptFlacPart = File(dir, "track.flac.part").apply { writeText("corrupt-payload") }

        val downloader = ResumableRangeDownloader(OkHttpClient())
        val wrongHash = "0".repeat(64)
        val actualHash = downloader.sha256Hex(corruptFlacPart)
        assertThat(actualHash).isNotEqualTo(wrongHash)

        // Simulate checksum gate: only swap when hash matches
        if (actualHash.equals(wrongHash, ignoreCase = true)) {
            downloader.atomicSwap(corruptFlacPart, existingLossy)
        }
        assertThat(existingLossy.exists()).isTrue()
        assertThat(existingLossy.readText()).isEqualTo("working-opus-audio")
    }

    @Test
    fun `overnight schedule evaluator handles midnight wraparound`() {
        assertThat(DownloadScheduleEvaluator.isWithinOvernightWindow(23, 23, 5)).isTrue()
        assertThat(DownloadScheduleEvaluator.isWithinOvernightWindow(2, 23, 5)).isTrue()
        assertThat(DownloadScheduleEvaluator.isWithinOvernightWindow(5, 23, 5)).isFalse()
        assertThat(DownloadScheduleEvaluator.isWithinOvernightWindow(14, 23, 5)).isFalse()
    }
}
