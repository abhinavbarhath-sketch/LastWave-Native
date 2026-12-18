package com.lastwave.app.data.download

import com.lastwave.app.data.local.db.DownloadedTrackDao
import com.lastwave.app.data.local.db.IntegrityScanResultDao
import com.lastwave.app.data.local.db.IntegrityScanResultEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import javax.inject.Inject
import javax.inject.Singleton

enum class IntegrityStatus {
    OK,
    MISSING,
    TRUNCATED,
    BAD_HEADER,
    SILENCE_WINDOW,
}

@Singleton
class OfflineIntegrityScanner @Inject constructor(
    private val downloadedTrackDao: DownloadedTrackDao,
    private val integrityDao: IntegrityScanResultDao,
) {
    suspend fun scanAll(nowMillis: Long = System.currentTimeMillis()): List<IntegrityScanResultEntity> =
        withContext(Dispatchers.IO) {
            val tracks = downloadedTrackDao.getAllList()
            val results = mutableListOf<IntegrityScanResultEntity>()
            for (track in tracks) {
                val file = File(track.filePath)
                val (status, details) = inspectFile(file, track.fileSizeBytes)
                val entity = IntegrityScanResultEntity(
                    trackKey = track.trackKey,
                    filePath = track.filePath,
                    status = status.name,
                    details = details,
                    scannedAtMillis = nowMillis,
                )
                integrityDao.upsert(entity)
                results += entity
            }
            results
        }

    companion object {
        private const val MIN_AUDIO_BYTES = 8 * 1024L

        internal fun inspectFile(file: File, expectedSizeBytes: Long): Pair<IntegrityStatus, String> {
            if (!file.exists() || !file.isFile) {
                return IntegrityStatus.MISSING to "File missing on disk"
            }
            val actualSize = file.length()
            if (actualSize < MIN_AUDIO_BYTES) {
                return IntegrityStatus.TRUNCATED to "File too small ($actualSize bytes)"
            }
            if (expectedSizeBytes > 0L && actualSize < (expectedSizeBytes * 90L) / 100L) {
                return IntegrityStatus.TRUNCATED to "Truncated ($actualSize < $expectedSizeBytes)"
            }

            val header = ByteArray(16)
            val tail = ByteArray(4096)
            runCatching {
                FileInputStream(file).use { input ->
                    val hRead = input.read(header)
                    if (hRead < 4) return IntegrityStatus.BAD_HEADER to "Header < 4 bytes"
                    if (!hasRecognizedContainerMagic(header)) {
                        return IntegrityStatus.BAD_HEADER to "Unrecognized container header"
                    }
                    val skip = (actualSize - tail.size).coerceAtLeast(0L)
                    if (skip > hRead) {
                        input.skip(skip - hRead)
                    }
                    val tRead = input.read(tail)
                    if (tRead > 512 && tail.take(tRead).all { it == 0.toByte() }) {
                        return IntegrityStatus.SILENCE_WINDOW to "Trailing zero-filled block"
                    }
                }
            }.onFailure { e ->
                return IntegrityStatus.BAD_HEADER to (e.message ?: "Read error")
            }

            return IntegrityStatus.OK to "Verified"
        }

        private fun hasRecognizedContainerMagic(h: ByteArray): Boolean {
            val s4 = String(h, 0, 4, Charsets.US_ASCII)
            if (s4 == "fLaC" || s4 == "OggS" || s4 == "RIFF") return true
            if (s4.startsWith("ID3")) return true
            // MP4/M4A ftyp box at offset 4
            if (h.size >= 8 && String(h, 4, 4, Charsets.US_ASCII) == "ftyp") return true
            // WebM/EBML
            if (h[0] == 0x1A.toByte() && h[1] == 0x45.toByte() && h[2] == 0xDF.toByte() && h[3] == 0xA3.toByte()) return true
            // MPEG ADTS/MP3 frame sync 0xFF 0xE0..0xFF
            if (h[0] == 0xFF.toByte() && (h[1].toInt() and 0xE0) == 0xE0) return true
            return false
        }
    }
}
