package com.lastwave.app.data.mornye

import android.content.ContentUris
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.lastwave.app.data.download.normalizeTrackMatchText
import com.lastwave.app.data.download.primaryArtistCandidates
import java.io.File
import java.util.Locale

/** A Mornye-downloaded file found in the shared library folder. */
data class MornyeFileHit(
    /** Playable target: a `content://` MediaStore uri, or a file path when known. */
    val target: String,
    val extension: String,
    val sizeBytes: Long,
    val title: String,
    val artist: String,
)

/**
 * Matches a streaming track against files Mornye downloaded into the shared
 * `Music/<leaf>` folder, so playback can use Mornye's best-quality file
 * instead of a network stream.
 *
 * Matching reuses the download library's normalization (feat./punctuation
 * insensitive titles, primary-artist overlap) and the lossless tracker's
 * ±5 s duration veto, which keeps same-title different-language recordings
 * (e.g. Telugu vs Hindi versions of one soundtrack song) from cross-matching.
 */
object MornyeTrackMatcher {
    /** Same tolerance the lossless resolver applies to addon candidates. */
    const val MAX_DURATION_DIFFERENCE_MS = 5_000L

    fun matches(
        trackTitle: String,
        trackArtist: String,
        trackDurationMs: Long?,
        candidateTitle: String,
        candidateArtist: String,
        candidateDurationMs: Long?,
    ): Boolean {
        val normTitle = normalizeTrackMatchText(trackTitle)
        if (normTitle.isBlank()) return false
        if (normalizeTrackMatchText(candidateTitle) != normTitle) return false

        val trackMs = trackDurationMs?.takeIf { it > 0 }
        val candidateMs = candidateDurationMs?.takeIf { it > 0 }
        if (trackMs != null && candidateMs != null &&
            kotlin.math.abs(trackMs - candidateMs) > MAX_DURATION_DIFFERENCE_MS
        ) {
            return false
        }

        val cleanCandidateArtist = candidateArtist.trim()
        if (cleanCandidateArtist.isBlank() ||
            cleanCandidateArtist.equals("unknown", ignoreCase = true) ||
            cleanCandidateArtist.equals("unknown artist", ignoreCase = true)
        ) {
            return true
        }
        val trackArtists = primaryArtistCandidates(trackArtist)
        val candidateArtists = primaryArtistCandidates(cleanCandidateArtist)
        return candidateArtists.any { candidate ->
            trackArtists.any { track -> candidate == track || candidate.contains(track) || track.contains(candidate) }
        }
    }
}

/** MediaStore lookup of Mornye downloads. Returns null when nothing matches. */
object MornyeLibrary {
    fun findMatchingFile(
        context: Context,
        folderLeaf: String,
        title: String,
        artist: String,
        durationMs: Long?,
        minBytes: Long,
    ): MornyeFileHit? {
        val leaf = folderLeaf.trim().trim('/').takeIf { it.isNotBlank() } ?: MornyeBridge.DEFAULT_FOLDER_LEAF
        val resolver = context.contentResolver
        val uri = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.MIME_TYPE,
            MediaStore.MediaColumns.DATA,
            MediaStore.MediaColumns.SIZE,
        )
        // RELATIVE_PATH needs API 29; on the legacy minSdk 24 build fall back
        // to the DATA column path prefix.
        val selection: String
        val selectionArgs: Array<String>
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            selection = "${MediaStore.Audio.Media.RELATIVE_PATH} LIKE ?"
            selectionArgs = arrayOf("Music/$leaf/%")
        } else {
            selection = "${MediaStore.MediaColumns.DATA} LIKE ?"
            val musicDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC)
            selectionArgs = arrayOf(File(musicDir, leaf).absolutePath + File.separator + "%")
        }
        // Largest first: when the same song exists as MP3 and FLAC, the FLAC wins.
        val sortOrder = "${MediaStore.MediaColumns.SIZE} DESC"
        return runCatching {
            resolver.query(uri, projection, selection, selectionArgs, sortOrder)?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                val durationCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.MIME_TYPE)
                val dataCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATA)
                val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
                while (cursor.moveToNext()) {
                    val size = cursor.getLong(sizeCol)
                    if (size < minBytes) continue
                    val candidateDuration = cursor.getLong(durationCol).takeIf { it > 0 }
                    val candidateTitle = cursor.getString(titleCol).orEmpty()
                    val candidateArtist = cursor.getString(artistCol).orEmpty()
                    if (!MornyeTrackMatcher.matches(title, artist, durationMs, candidateTitle, candidateArtist, candidateDuration)) {
                        continue
                    }
                    val dataPath = cursor.getString(dataCol)?.takeIf { it.isNotBlank() }
                    val mime = cursor.getString(mimeCol).orEmpty()
                    val extension = extensionOf(dataPath, mime)
                    val target = dataPath?.takeIf { File(it).canRead() }
                        ?: ContentUris.withAppendedId(uri, cursor.getLong(idCol)).toString()
                    return@use MornyeFileHit(
                        target = target,
                        extension = extension,
                        sizeBytes = size,
                        title = candidateTitle,
                        artist = candidateArtist,
                    )
                }
                null
            }
        }.getOrNull()
    }

    private fun extensionOf(path: String?, mime: String): String {
        val fromPath = path?.substringAfterLast('.', "")?.lowercase(Locale.ROOT)?.takeIf { it.isNotBlank() }
        if (fromPath != null) return fromPath
        return when (mime.lowercase(Locale.ROOT)) {
            "audio/flac", "audio/x-flac" -> "flac"
            "audio/mpeg" -> "mp3"
            "audio/mp4", "audio/x-m4a" -> "m4a"
            "audio/ogg", "audio/opus" -> "ogg"
            "audio/wav", "audio/x-wav" -> "wav"
            "audio/aac" -> "aac"
            else -> mime.substringAfter('/', "").lowercase(Locale.ROOT)
        }
    }
}
