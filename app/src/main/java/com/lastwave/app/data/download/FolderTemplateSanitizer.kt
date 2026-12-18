package com.lastwave.app.data.download

import java.util.Locale

/**
 * Sanitizes user-configured folder templates (Module A5.24), e.g.
 * `{artist}/{album}/{track:02d} - {title}.{ext}`:
 *  - Blocks `..` path traversal segments
 *  - Scrubs FAT32/exFAT illegal characters (`<>:"/\|?*` & control chars)
 *  - Trims trailing dots/spaces and caps segment length
 */
object FolderTemplateSanitizer {

    private val ILLEGAL_SEGMENT_CHARS = Regex("[<>:\"/\\\\|?*\\x00-\\x1F]")
    private const val MAX_SEGMENT_LEN = 120

    fun formatRelativePath(
        template: String,
        artist: String,
        album: String,
        title: String,
        trackNumber: Int,
        ext: String,
    ): String {
        val safeExt = sanitizeSegment(ext.lowercase(Locale.ROOT).ifBlank { "flac" })
            .replace(".", "")
            .ifBlank { "flac" }
        val trackFormatted = "%02d".format(Locale.ROOT, trackNumber.coerceIn(0, 999))

        val raw = template
            .replace("{artist}", sanitizeSegment(artist.ifBlank { "Unknown Artist" }))
            .replace("{album}", sanitizeSegment(album.ifBlank { "Unknown Album" }))
            .replace("{title}", sanitizeSegment(title.ifBlank { "Unknown Track" }))
            .replace("{track:02d}", trackFormatted)
            .replace("{track}", trackNumber.coerceAtLeast(0).toString())
            .replace("{ext}", safeExt)

        val segments = raw.split('/', '\\')
            .map { it.trim() }
            .filter { it.isNotEmpty() && it != "." && it != ".." }
            .mapIndexed { idx, seg ->
                if (idx == raw.split('/', '\\').lastIndex) {
                    sanitizeSegment(seg)
                } else {
                    sanitizeSegment(seg)
                }
            }
            .filter { it.isNotEmpty() && it != "." && it != ".." }

        return if (segments.isEmpty()) {
            "${sanitizeSegment(artist)} - ${sanitizeSegment(title)}.$safeExt"
        } else {
            segments.joinToString("/")
        }
    }

    fun sanitizeSegment(input: String): String {
        val cleaned = input
            .replace("..", "_")
            .replace(ILLEGAL_SEGMENT_CHARS, "_")
            .trim()
            .trimEnd('.', ' ')
        return cleaned.take(MAX_SEGMENT_LEN).ifBlank { "_" }
    }
}
