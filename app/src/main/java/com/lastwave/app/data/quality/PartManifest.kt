package com.lastwave.app.data.quality

import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest

data class PartEntry(
    val index: Int,
    val offset: Long,
    val length: Long,
    val sha256Hex: String,
)

/**
 * Per-part integrity manifest (feature 9). SHA-256 of every range part is
 * recorded when a download starts/finishes, so a resumed or repaired file can
 * re-fetch only the corrupt ranges instead of failing whole-file checks.
 */
data class PartManifest(
    val totalLength: Long,
    val parts: List<PartEntry>,
) {
    fun serialize(): String = buildString {
        append("lastwave-parts-v1 total=").append(totalLength)
        for (p in parts) {
            append('\n').append(p.index).append(' ').append(p.offset).append(' ')
                .append(p.length).append(' ').append(p.sha256Hex)
        }
    }

    /** Indices whose bytes no longer match the recorded hash (or are unreadable). */
    fun verify(readRange: (offset: Long, length: Int) -> ByteArray?): List<Int> =
        parts.filter { entry ->
            val longLen = entry.length
            if (longLen < 0L || longLen > Int.MAX_VALUE) {
                true
            } else {
                val bytes = readRange(entry.offset, longLen.toInt())
                bytes == null || bytes.size.toLong() != longLen ||
                    !sha256Hex(bytes).equals(entry.sha256Hex, ignoreCase = true)
            }
        }.map { it.index }

    companion object {
        fun build(data: ByteArray, partSize: Long): PartManifest {
            require(partSize > 0L)
            val entries = mutableListOf<PartEntry>()
            var index = 0
            var offset = 0L
            while (offset < data.size) {
                val len = minOf(partSize, data.size - offset).toInt()
                entries += PartEntry(index, offset, len.toLong(), sha256Hex(data, offset.toInt(), len))
                offset += len
                index++
            }
            return PartManifest(data.size.toLong(), entries)
        }

        /** Streaming build from a file on disk (never loads a whole download into memory). */
        fun buildFromFile(file: File, partSize: Long): PartManifest? {
            if (!file.isFile || partSize <= 0L) return null
            return runCatching {
                RandomAccessFile(file, "r").use { raf ->
                    val total = raf.length()
                    val entries = mutableListOf<PartEntry>()
                    val buf = ByteArray(64 * 1024)
                    var index = 0
                    var offset = 0L
                    while (offset < total) {
                        val len = minOf(partSize, total - offset)
                        val digest = MessageDigest.getInstance("SHA-256")
                        raf.seek(offset)
                        var remaining = len
                        while (remaining > 0L) {
                            val read = raf.read(buf, 0, minOf(buf.size.toLong(), remaining).toInt())
                            if (read < 0) break
                            digest.update(buf, 0, read)
                            remaining -= read
                        }
                        entries += PartEntry(index, offset, len, digest.digest().joinToString("") { "%02x".format(it) })
                        offset += len
                        index++
                    }
                    PartManifest(total, entries)
                }
            }.getOrNull()
        }

        fun parse(text: String): PartManifest? {
            val lines = text.lines().filter { it.isNotBlank() }
            val head = lines.firstOrNull() ?: return null
            if (!head.startsWith("lastwave-parts-v1")) return null
            val total = head.substringAfter("total=", "").trim().toLongOrNull() ?: return null
            val entries = lines.drop(1).mapNotNull { line ->
                val cols = line.trim().split(Regex("\\s+"))
                if (cols.size != 4) return@mapNotNull null
                val idx = cols[0].toIntOrNull() ?: return@mapNotNull null
                val off = cols[1].toLongOrNull() ?: return@mapNotNull null
                val len = cols[2].toLongOrNull() ?: return@mapNotNull null
                PartEntry(idx, off, len, cols[3].trim())
            }
            if (entries.isEmpty() && total > 0L) return null
            return PartManifest(total, entries)
        }

        fun sha256Hex(bytes: ByteArray, offset: Int = 0, length: Int = bytes.size): String {
            val digest = MessageDigest.getInstance("SHA-256")
            digest.update(bytes, offset, length)
            return digest.digest().joinToString("") { "%02x".format(it) }
        }

        fun readSidecar(target: File): PartManifest? = runCatching {
            val file = File(target.parentFile, target.name + ".parts.sha256")
            if (!file.isFile) null else parse(file.readText())
        }.getOrNull()
    }

    /** Sidecar `.parts.sha256` next to the partial/final file. */
    fun sidecarFile(target: File): File = File(target.parentFile, target.name + ".parts.sha256")

    fun writeSidecar(target: File): File? = runCatching {
        val file = sidecarFile(target)
        file.writeText(serialize())
        file
    }.getOrNull()

    /** Corrupt range indices of [file] against this manifest; null when the file is unreadable. */
    fun corruptRangesInFile(file: File): List<Int>? {
        if (!file.isFile) return null
        return RandomAccessFile(file, "r").use { raf ->
            verify { offset, length ->
                if (offset + length > raf.length()) {
                    null
                } else {
                    val buf = ByteArray(length)
                    raf.seek(offset)
                    raf.readFully(buf)
                    buf
                }
            }
        }
    }
}
