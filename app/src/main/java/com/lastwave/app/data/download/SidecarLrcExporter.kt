package com.lastwave.app.data.download

import java.io.File
import java.io.FileOutputStream

/**
 * Exports sidecar `.lrc` files alongside downloaded audio tracks (Module A5.25)
 * using atomic temp-write + rename so external DAPs never read partial lyrics.
 */
object SidecarLrcExporter {
    fun writeSidecarLrc(audioFile: File, syncedLyrics: String): File? {
        if (syncedLyrics.isBlank()) return null
        val parent = audioFile.parentFile ?: return null
        val baseName = audioFile.nameWithoutExtension
        val target = File(parent, "$baseName.lrc")
        val temp = File(parent, "$baseName.lrc.tmp")
        return runCatching {
            FileOutputStream(temp).use { out ->
                out.write(syncedLyrics.toByteArray(Charsets.UTF_8))
                out.fd.sync()
            }
            if (target.exists()) target.delete()
            if (temp.renameTo(target)) target else null
        }.getOrNull()
    }
}
