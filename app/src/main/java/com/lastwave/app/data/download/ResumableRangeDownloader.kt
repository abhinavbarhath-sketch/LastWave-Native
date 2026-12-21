package com.lastwave.app.data.download

import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.security.MessageDigest
import kotlin.math.min

/**
 * Pure HTTP Range resume decision logic (Module A3.14).
 * Prevents `.part` corruption when a server returns 200 OK instead of 206,
 * or when the ETag changes mid-download.
 */
enum class RangeAction {
    APPEND_FROM_OFFSET,
    RESTART_FROM_ZERO,
    ALREADY_COMPLETE,
}

internal object RangeResumePolicy {
    fun decideAction(
        httpCode: Int,
        existingPartBytes: Long,
        expectedETag: String?,
        responseETag: String?,
        totalExpectedBytes: Long,
    ): RangeAction {
        if (httpCode == 416 && totalExpectedBytes > 0L && existingPartBytes >= totalExpectedBytes) {
            return RangeAction.ALREADY_COMPLETE
        }
        if (httpCode == 200) {
            return RangeAction.RESTART_FROM_ZERO
        }
        if (httpCode == 206) {
            if (!expectedETag.isNullOrBlank() &&
                !responseETag.isNullOrBlank() &&
                expectedETag != responseETag
            ) {
                return RangeAction.RESTART_FROM_ZERO
            }
            return if (existingPartBytes > 0L) {
                RangeAction.APPEND_FROM_OFFSET
            } else {
                RangeAction.RESTART_FROM_ZERO
            }
        }
        return RangeAction.RESTART_FROM_ZERO
    }
}

/**
 * Simple token-bucket rate limiter for download bandwidth capping (Module A3.13).
 */
internal class TokenBucketLimiter(
    private val bytesPerSecond: Long,
) {
    private var availableBytes: Double = bytesPerSecond.toDouble()
    private var lastRefillNs: Long = System.nanoTime()

    fun acquire(requestedBytes: Int) {
        if (bytesPerSecond <= 0L || requestedBytes <= 0) return
        val now = System.nanoTime()
        val elapsedSec = (now - lastRefillNs).coerceAtLeast(0L) / 1_000_000_000.0
        lastRefillNs = now
        availableBytes = min(bytesPerSecond.toDouble(), availableBytes + elapsedSec * bytesPerSecond)
        availableBytes -= requestedBytes
        if (availableBytes < 0.0) {
            val sleepMs = ((-availableBytes / bytesPerSecond) * 1000.0).toLong().coerceAtLeast(1L)
            try {
                Thread.sleep(sleepMs)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
            availableBytes = 0.0
            lastRefillNs = System.nanoTime()
        }
    }
}

data class RangeDownloadResult(
    val success: Boolean,
    val bytesWritten: Long,
    val eTag: String?,
    val errorReason: String? = null,
)

class ResumableRangeDownloader(
    private val okHttpClient: OkHttpClient,
) {
    fun downloadToTempAndAtomicSwap(
        url: String,
        partFile: File,
        targetFile: File,
        expectedETag: String? = null,
        expectedSha256Hex: String? = null,
        maxBandwidthMbps: Float = 0f,
        onProgress: (bytesDone: Long, totalBytes: Long, eTag: String?) -> Unit = { _, _, _ -> },
    ): RangeDownloadResult {
        partFile.parentFile?.mkdirs()
        targetFile.parentFile?.mkdirs()

        val existingBytes = if (partFile.exists()) partFile.length() else 0L
        val reqBuilder = Request.Builder().url(url)
        if (existingBytes > 0L) {
            reqBuilder.header("Range", "bytes=$existingBytes-")
            if (!expectedETag.isNullOrBlank()) {
                reqBuilder.header("If-Range", expectedETag)
            }
        }

        val response = runCatching { okHttpClient.newCall(reqBuilder.build()).execute() }
            .getOrElse { e ->
                return RangeDownloadResult(false, existingBytes, expectedETag, e.message ?: "Network error")
            }

        response.use { resp ->
            val code = resp.code
            if (code !in listOf(200, 206, 416)) {
                return RangeDownloadResult(false, existingBytes, expectedETag, "HTTP $code")
            }
            val respETag = resp.header("ETag") ?: expectedETag
            val contentLength = resp.body?.contentLength() ?: -1L
            val totalBytes = when (code) {
                206 -> if (contentLength > 0L) existingBytes + contentLength else -1L
                200 -> contentLength
                else -> existingBytes
            }

            val action = RangeResumePolicy.decideAction(
                httpCode = code,
                existingPartBytes = existingBytes,
                expectedETag = expectedETag,
                responseETag = respETag,
                totalExpectedBytes = totalBytes,
            )

            if (action == RangeAction.RESTART_FROM_ZERO && partFile.exists()) {
                // Truncate before writing so stale bytes can never corrupt the file
                RandomAccessFile(partFile, "rw").use { it.setLength(0L) }
            }

            if (action != RangeAction.ALREADY_COMPLETE) {
                val bodyStream = resp.body?.byteStream()
                    ?: return RangeDownloadResult(false, existingBytes, respETag, "Empty body")
                val append = action == RangeAction.APPEND_FROM_OFFSET
                var writtenTotal = if (append) existingBytes else 0L
                val capBps = if (maxBandwidthMbps > 0f) (maxBandwidthMbps * 1_000_000f).toLong() else 0L
                val limiter = if (capBps > 0L) TokenBucketLimiter(capBps) else null
                val buffer = ByteArray(16 * 1024)

                FileOutputStream(partFile, append).use { out ->
                    bodyStream.use { input ->
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            limiter?.acquire(read)
                            out.write(buffer, 0, read)
                            writtenTotal += read
                            onProgress(writtenTotal, totalBytes, respETag)
                        }
                        out.fd.sync()
                    }
                }
            }

            if (totalBytes > 0L && partFile.length() != totalBytes) {
                return RangeDownloadResult(
                    false,
                    partFile.length(),
                    respETag,
                    "Size mismatch (${partFile.length()} != $totalBytes)",
                )
            }

            if (!expectedSha256Hex.isNullOrBlank()) {
                val actualHash = sha256Hex(partFile)
                if (!actualHash.equals(expectedSha256Hex, ignoreCase = true)) {
                    return RangeDownloadResult(
                        false,
                        partFile.length(),
                        respETag,
                        "Checksum mismatch",
                    )
                }
            }

            if (!atomicSwap(partFile, targetFile)) {
                return RangeDownloadResult(false, partFile.length(), respETag, "Atomic rename failed")
            }

            return RangeDownloadResult(true, targetFile.length(), respETag, null)
        }
    }

    internal fun atomicSwap(tempFile: File, targetFile: File): Boolean {
        if (tempFile.renameTo(targetFile)) return true
        // Cross-filesystem fallback: copy to sibling temp then rename
        val siblingTmp = File(targetFile.parentFile, "${targetFile.name}.swap.tmp")
        return runCatching {
            tempFile.inputStream().use { input ->
                FileOutputStream(siblingTmp).use { out ->
                    input.copyTo(out)
                    out.fd.sync()
                }
            }
            if (targetFile.exists()) targetFile.delete()
            val ok = siblingTmp.renameTo(targetFile)
            if (ok) tempFile.delete()
            ok
        }.getOrDefault(false)
    }

    internal fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(16 * 1024)
        FileInputStream(file).use { input ->
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                digest.update(buf, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
