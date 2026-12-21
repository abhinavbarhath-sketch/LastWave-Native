package com.lastwave.app.data.download

import com.google.common.truth.Truth.assertThat
import okhttp3.OkHttpClient
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.Closeable
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest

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
    fun `checksum mismatch blocks the swap and preserves the working file`() {
        val dir = tempFolder.newFolder("mismatch")
        val payload = "verified-flac-payload-bytes".toByteArray()
        val existingLossy = File(dir, "track.opus").apply { writeText("working-opus-audio") }
        val partFile = File(dir, "track.flac.part")
        val downloader = ResumableRangeDownloader(OkHttpClient())

        LoopbackFileServer(payload).use { server ->
            val result = downloader.downloadToTempAndAtomicSwap(
                url = server.url,
                partFile = partFile,
                targetFile = existingLossy,
                expectedSha256Hex = "0".repeat(64),
            )
            assertThat(result.success).isFalse()
            assertThat(result.errorReason).isEqualTo("Checksum mismatch")
        }
        // The production gate must never have touched the working copy.
        assertThat(existingLossy.readText()).isEqualTo("working-opus-audio")
    }

    @Test
    fun `checksum match completes the download and atomically replaces the target`() {
        val dir = tempFolder.newFolder("match")
        val payload = "verified-flac-payload-bytes".toByteArray()
        val expectedHash = MessageDigest.getInstance("SHA-256")
            .digest(payload)
            .joinToString("") { "%02x".format(it) }
        val target = File(dir, "track.flac").apply { writeText("stale-lossy") }
        val partFile = File(dir, "track.flac.part")
        val downloader = ResumableRangeDownloader(OkHttpClient())

        val result = LoopbackFileServer(payload).use { server ->
            downloader.downloadToTempAndAtomicSwap(
                url = server.url,
                partFile = partFile,
                targetFile = target,
                expectedSha256Hex = expectedHash,
            )
        }
        assertThat(result.success).isTrue()
        assertThat(target.readBytes()).isEqualTo(payload)
        assertThat(partFile.exists()).isFalse()
    }

    @Test
    fun `atomicSwap replaces the target with the temp file`() {
        val dir = tempFolder.newFolder("swap")
        val existingLossy = File(dir, "track.opus").apply { writeText("working-opus-audio") }
        val upgraded = File(dir, "track.flac.part").apply { writeText("upgraded-flac") }

        val downloader = ResumableRangeDownloader(OkHttpClient())
        assertThat(downloader.atomicSwap(upgraded, existingLossy)).isTrue()
        assertThat(existingLossy.readText()).isEqualTo("upgraded-flac")
        assertThat(upgraded.exists()).isFalse()
    }

    @Test
    fun `overnight schedule evaluator handles midnight wraparound`() {
        assertThat(DownloadScheduleEvaluator.isWithinOvernightWindow(23, 23, 5)).isTrue()
        assertThat(DownloadScheduleEvaluator.isWithinOvernightWindow(2, 23, 5)).isTrue()
        assertThat(DownloadScheduleEvaluator.isWithinOvernightWindow(5, 23, 5)).isFalse()
        assertThat(DownloadScheduleEvaluator.isWithinOvernightWindow(14, 23, 5)).isFalse()
    }

    /**
     * Minimal loopback HTTP/1.1 file server (JDK classes only, no new test
     * dependency). Serves the same payload for every request with 200 OK.
     */
    private class LoopbackFileServer(
        private val payload: ByteArray,
        private val etag: String = "\"v1\"",
    ) : Closeable {
        private val serverSocket = ServerSocket(0, 50, InetAddress.getLoopbackAddress())
        val url: String = "http://127.0.0.1:${serverSocket.localPort}/track.flac"

        @Volatile private var running = true
        private val thread = Thread { serve() }.apply { isDaemon = true; start() }

        private fun serve() {
            serverSocket.soTimeout = 10_000
            while (running) {
                val socket = try {
                    serverSocket.accept()
                } catch (_: Exception) {
                    break
                }
                runCatching { handle(socket) }
            }
        }

        private fun handle(socket: Socket) {
            socket.use {
                it.soTimeout = 5_000
                val input = it.getInputStream()
                val head = StringBuilder()
                while (!head.endsWith("\r\n\r\n")) {
                    val b = input.read()
                    if (b < 0) return
                    head.append(b.toChar())
                    if (head.length > 8192) return
                }
                val headers = "HTTP/1.1 200 OK\r\n" +
                    "Content-Length: ${payload.size}\r\n" +
                    "ETag: $etag\r\n" +
                    "Connection: close\r\n\r\n"
                val out = it.getOutputStream()
                out.write(headers.toByteArray())
                out.write(payload)
                out.flush()
            }
        }

        override fun close() {
            running = false
            runCatching { serverSocket.close() }
            thread.join(2_000)
        }
    }
}
