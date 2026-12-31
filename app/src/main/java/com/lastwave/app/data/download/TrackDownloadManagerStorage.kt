package com.lastwave.app.data.download

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.lastwave.app.MainActivity
import com.lastwave.app.R
import com.lastwave.app.data.local.db.DownloadedTrackDao
import com.lastwave.app.data.local.db.DownloadedTrackEntity
import com.lastwave.app.data.lyrics.LyricsRepository
import com.lastwave.app.data.lyrics.LyricsResult
import com.lastwave.app.data.music.InnerTubeMusicApi
import com.lastwave.app.data.music.TextMatch
import com.lastwave.app.data.music.YouTubeMusicTrack
import com.lastwave.app.data.lossless.LosslessAudioStream
import com.lastwave.app.data.lossless.LosslessMusicApi
import android.media.AudioManager
import android.media.MediaCodecList
import com.lastwave.app.data.plugin.ModuleManager
import com.lastwave.app.data.plugin.ModuleOfflineLicense
import com.lastwave.app.data.plugin.ModulePlaybackResolver
import com.lastwave.app.data.plugin.OfflineKeys
import com.lastwave.app.data.plugin.OfflineSidecar
import com.lastwave.app.data.plugin.SegmentedDashBridge
import com.lastwave.app.data.plugin.SegmentedStreamDescriptor
import com.lastwave.app.data.local.DownloadFolderStructure
import com.lastwave.app.data.local.MiscSettings
import com.lastwave.app.data.local.SettingsPreferences
import com.lastwave.app.data.local.sanitizeDownloadFolderName
import com.lastwave.app.data.artwork.ArtworkNormalizer
import com.lastwave.app.data.artwork.ArtworkRepository
import com.lastwave.app.playback.formatDetailedQualityBadge
import com.lastwave.app.util.ArtistHelper
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.EOFException
import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.InterruptedIOException
import java.io.IOException
import java.io.RandomAccessFile
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketException
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException


internal fun TrackDownloadManager.openPublicOutputStream(
        filename: String,
        mimeType: String,
        title: String,
        artist: String,
        album: String?,
        year: String? = null,
        durationMs: Long = 0L,
        dirName: String = PUBLIC_DIR_NAME,
        subpath: String = "",
        treeUri: Uri? = null,
    ): Triple<java.io.OutputStream, Uri?, File?> {
        val resolver = context.contentResolver
        val safeDir = sanitizeDownloadFolderName(dirName)
        val safeSubpath = subpath.split('/').map { sanitizeFilename(it.trim()) }
            .filter { it.isNotBlank() }.joinToString("/")
        val audioRelativePath = if (safeSubpath.isNotBlank()) {
            "${Environment.DIRECTORY_MUSIC}/$safeDir/$safeSubpath"
        } else {
            "${Environment.DIRECTORY_MUSIC}/$safeDir"
        }

        // Custom SAF folder (SD card etc.): write straight into the user's
        // chosen tree, honoring the same artist/album subfolders. Any failure
        // throws so the download surfaces an error instead of silently
        // landing in internal storage.
        if (treeUri != null) {
            val segments = safeSubpath.split('/').filter { it.isNotBlank() }
            val audioMime = when {
                mimeType.contains("mp4") || mimeType.contains("m4a") || mimeType.contains("aac") -> "audio/mp4"
                mimeType.contains("flac") -> "audio/flac"
                mimeType.contains("mp3") || mimeType.contains("mpeg") -> "audio/mpeg"
                mimeType.contains("webm") -> "audio/webm"
                mimeType.contains("ogg") || mimeType.contains("opus") -> "audio/ogg"
                mimeType.contains("wav") -> "audio/x-wav"
                else -> "audio/mp4"
            }
            val safUri = SafTreeFiles.createFile(context, treeUri, segments, filename, audioMime)
                ?: throw IOException("Custom download folder unavailable — reselect it in Downloads → Download location")
            val stream = SafTreeFiles.openWriteStream(context, safUri)
                ?: throw IOException("Could not write to the custom download folder")
            return Triple(stream, safUri, null)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            // Android MediaStore Audio only accepts standard audio MIME types
            val audioMime = when {
                mimeType.contains("mp4") || mimeType.contains("m4a") || mimeType.contains("aac") -> "audio/mp4"
                mimeType.contains("flac") -> "audio/flac"
                mimeType.contains("mp3") || mimeType.contains("mpeg") -> "audio/mpeg"
                mimeType.contains("webm") -> "audio/webm"
                mimeType.contains("ogg") || mimeType.contains("opus") -> "audio/ogg"
                mimeType.contains("wav") -> "audio/x-wav"
                else -> "audio/mp4"
            }

            // Remove any pre-existing entry with the same filename IN THE SAME
            // FOLDER to avoid Android appending (1), (2), etc. Scoped to the
            // relative path so identically-named tracks in other album folders survive.
            runCatching {
                resolver.query(
                    MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                    arrayOf(MediaStore.Audio.Media._ID),
                    "${MediaStore.Audio.Media.DISPLAY_NAME} = ? AND ${MediaStore.Audio.Media.RELATIVE_PATH} = ?",
                    arrayOf(filename, "$audioRelativePath/"),
                    null,
                )?.use { cursor ->
                    val idCol = cursor.getColumnIndex(MediaStore.Audio.Media._ID)
                    while (cursor.moveToNext()) {
                        val id = cursor.getLong(idCol)
                        val oldUri = Uri.withAppendedPath(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id.toString())
                        runCatching { resolver.delete(oldUri, null, null) }
                    }
                }
            }

            val audioContentValues = ContentValues().apply {
                put(MediaStore.Audio.Media.DISPLAY_NAME, filename)
                put(MediaStore.Audio.Media.MIME_TYPE, audioMime)
                put(MediaStore.Audio.Media.RELATIVE_PATH, audioRelativePath)
                put(MediaStore.Audio.Media.TITLE, title)
                put(MediaStore.Audio.Media.ARTIST, artist)
                put(MediaStore.Audio.Media.ALBUM_ARTIST, artist)
                if (!album.isNullOrBlank()) put(MediaStore.Audio.Media.ALBUM, album)
                val yearInt = year?.filter { it.isDigit() }?.take(4)?.toIntOrNull()
                if (yearInt != null && yearInt > 0) {
                    put(MediaStore.Audio.Media.YEAR, yearInt)
                }
                if (durationMs > 0) put(MediaStore.Audio.Media.DURATION, durationMs)
                put(MediaStore.Audio.Media.IS_PENDING, 1)
            }

            val audioUri = runCatching { resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, audioContentValues) }.getOrNull()
            if (audioUri != null) {
                val stream = resolver.openOutputStream(audioUri, "wt")
                    ?: resolver.openOutputStream(audioUri)
                if (stream != null) return Triple(stream, audioUri, null)
            }

            // Fallback 1: MediaStore.Downloads (pure download columns only)
            val downloadsRelativePath = if (safeSubpath.isNotBlank()) {
                "${Environment.DIRECTORY_DOWNLOADS}/$safeDir/Music/$safeSubpath"
            } else {
                "${Environment.DIRECTORY_DOWNLOADS}/$safeDir/Music"
            }
            val downloadContentValues = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, filename)
                put(MediaStore.Downloads.MIME_TYPE, if (mimeType.isNotBlank()) mimeType else "application/octet-stream")
                put(MediaStore.Downloads.RELATIVE_PATH, downloadsRelativePath)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }

            val downloadUri = runCatching { resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, downloadContentValues) }.getOrNull()
            if (downloadUri != null) {
                val stream = resolver.openOutputStream(downloadUri, "wt")
                    ?: resolver.openOutputStream(downloadUri)
                if (stream != null) return Triple(stream, downloadUri, null)
            }

            // Fallback 2: Direct public / external app music directory
            val fallbackBase = context.getExternalFilesDir(Environment.DIRECTORY_MUSIC)
                ?: File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), safeDir).apply { if (!exists()) mkdirs() }
            val fallbackDir = if (safeSubpath.isNotBlank()) File(fallbackBase, safeSubpath) else fallbackBase
            if (!fallbackDir.exists()) fallbackDir.mkdirs()
            val fallbackFile = File(fallbackDir, filename)
            val stream = FileOutputStream(fallbackFile)
            return Triple(stream, null, fallbackFile)
        } else {
            // Android 9 and below
            val musicBase = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), safeDir)
            val musicDir = if (safeSubpath.isNotBlank()) File(musicBase, safeSubpath) else musicBase
            if (!musicDir.exists()) musicDir.mkdirs()
            val file = File(musicDir, filename)
            val stream = FileOutputStream(file)
            return Triple(stream, null, file)
        }
    }


internal fun TrackDownloadManager.finalizePublicFile(uri: Uri?) {
        // IS_PENDING only exists on MediaStore Uris — SAF document Uris are
        // already visible once the stream closes.
        if (uri != null && uri.authority == MediaStore.AUTHORITY && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val contentValues = ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }
            runCatching { context.contentResolver.update(uri, contentValues, null, null) }
        }
    }

internal fun TrackDownloadManager.writePublicCompanionFile(
        filename: String,
        content: String,
        mimeType: String,
        dirName: String = PUBLIC_DIR_NAME,
        subpath: String = "",
        treeUri: Uri? = null,
    ): String? {
        val safeDir = sanitizeDownloadFolderName(dirName)
        val safeSubpath = subpath.split('/').map { sanitizeFilename(it.trim()) }
            .filter { it.isNotBlank() }.joinToString("/")
        // Custom SAF folder: keep the .lrc next to its track in the same
        // tree. Lyrics are optional, so failures degrade to null.
        if (treeUri != null) {
            return runCatching {
                val segments = safeSubpath.split('/').filter { it.isNotBlank() }
                val fileUri = SafTreeFiles.createFile(context, treeUri, segments, filename, mimeType)
                    ?: return@runCatching null
                val stream = context.contentResolver.openOutputStream(fileUri, "wt")
                    ?: return@runCatching null
                stream.use { os ->
                    os.write(content.toByteArray(Charsets.UTF_8))
                    os.flush()
                }
                fileUri.toString()
            }.getOrNull()
        }
        // Mirror the audio subfolder so .lrc sits next to its track. Note the
        // audio lives under Music/ while companions live under Downloads/.
        val lrcRelativePath = if (safeSubpath.isNotBlank()) {
            "${Environment.DIRECTORY_DOWNLOADS}/$safeDir/Music/$safeSubpath"
        } else {
            "${Environment.DIRECTORY_DOWNLOADS}/$safeDir/Music"
        }
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val resolver = context.contentResolver

                // Remove pre-existing companion file with the same name IN THE
                // SAME FOLDER to prevent (1).lrc duplicates.
                runCatching {
                    resolver.query(
                        MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                        arrayOf(MediaStore.Downloads._ID),
                        "${MediaStore.Downloads.DISPLAY_NAME} = ? AND ${MediaStore.Downloads.RELATIVE_PATH} = ?",
                        arrayOf(filename, "$lrcRelativePath/"),
                        null,
                    )?.use { cursor ->
                        val idCol = cursor.getColumnIndex(MediaStore.Downloads._ID)
                        while (cursor.moveToNext()) {
                            val id = cursor.getLong(idCol)
                            val oldUri = Uri.withAppendedPath(MediaStore.Downloads.EXTERNAL_CONTENT_URI, id.toString())
                            runCatching { resolver.delete(oldUri, null, null) }
                        }
                    }
                }

                val contentValues = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, filename)
                    put(MediaStore.Downloads.MIME_TYPE, mimeType)
                    put(MediaStore.Downloads.RELATIVE_PATH, lrcRelativePath)
                    put(MediaStore.Downloads.IS_PENDING, 0)
                }
                val uri = runCatching { resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, contentValues) }.getOrNull()
                if (uri != null) {
                    resolver.openOutputStream(uri, "wt")?.use { os ->
                        os.write(content.toByteArray(Charsets.UTF_8))
                        os.flush()
                    }
                    uri.toString()
                } else {
                    val fallbackBase = context.getExternalFilesDir(Environment.DIRECTORY_MUSIC)
                        ?: File(context.filesDir, "lyrics").apply { if (!exists()) mkdirs() }
                    val fallbackDir = if (safeSubpath.isNotBlank()) File(fallbackBase, safeSubpath) else fallbackBase
                    if (!fallbackDir.exists()) fallbackDir.mkdirs()
                    val file = File(fallbackDir, filename)
                    file.writeText(content, Charsets.UTF_8)
                    file.absolutePath
                }
            } else {
                val musicBase = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), safeDir)
                val musicDir = if (safeSubpath.isNotBlank()) File(musicBase, safeSubpath) else musicBase
                if (!musicDir.exists()) musicDir.mkdirs()
                val file = File(musicDir, filename)
                file.writeText(content, Charsets.UTF_8)
                file.absolutePath
            }
        } catch (e: Exception) {
            null
        }
    }


    /**
     * One-time self-heal for libraries corrupted before counter-string
     * hardening ("15 ml listens", "Track 16", ... as artist, one album fanned
     * out into N single-track albums). Runs offline-first inside
     * [syncDownloadsFromStorage]: groups by album to restore the dominant real
     * artist without network, then best-effort re-resolves leftovers via
     * InnerTube. Never deletes user files, only fixes DB rows (and best-effort
     * file tags). Safe to run on every sync; no-ops when clean.
     */
suspend fun TrackDownloadManager.repairCorruptedDownloadMetadata() = withContext(Dispatchers.IO) {
        val all = runCatching { downloadedTrackDao.getAllList() }.getOrNull().orEmpty()
        if (all.isEmpty()) return@withContext
        val corrupted = all.filter { ArtistHelper.isPlayCountOrStat(it.artist) }
        if (corrupted.isEmpty()) return@withContext

        // Offline pass: within each album, adopt the dominant non-stat artist.
        // This reunites "one album -> N artists/albums" without any network.
        val byAlbum = all.groupBy { it.album.trim().lowercase() }
        var fixedOffline = 0
        for (corrupt in corrupted.toList()) {
            val albumKey = corrupt.album.trim().lowercase()
            if (albumKey.isBlank() || albumKey == "singles") continue
            val siblings = byAlbum[albumKey].orEmpty()
            val dominant = siblings.map { it.artist.trim() }
                .filter { it.isNotBlank() && !ArtistHelper.isPlayCountOrStat(it) }
                .groupBy { it.lowercase() }
                .maxByOrNull { it.value.size }
                ?.value?.firstOrNull()
            if (dominant.isNullOrBlank()) continue
            val newKey = makeDownloadKey(corrupt.title, dominant)
            val clash = runCatching { downloadedTrackDao.findByTrackKey(newKey) }.getOrNull()
            try {
                if (clash != null && clash.id != corrupt.id) {
                    // Good row already holds the correct key; drop the dupe.
                    runCatching { downloadedTrackDao.delete(corrupt) }
                } else {
                    runCatching {
                        downloadedTrackDao.insert(
                            corrupt.copy(artist = dominant, trackKey = newKey),
                        )
                    }
                    // Best-effort file retag so external players / re-imports
                    // don't resurrect the counter string.
                    runCatching {
                        val f = File(corrupt.filePath)
                        if (f.exists() && f.isFile) {
                            audioTagWriter.embedMetadata(
                                audioFile = f,
                                title = corrupt.title,
                                artist = dominant,
                                album = corrupt.album.takeIf { it.isNotBlank() },
                                artworkUrl = corrupt.artworkUrl,
                                artworkFallbackUrl = null,
                                lyrics = corrupt.syncedLyrics ?: corrupt.plainLyrics,
                                year = null,
                            )
                        }
                    }
                }
                fixedOffline++
            } catch (_: Exception) { }
        }

        // Network pass for leftovers (no dominant sibling, or Singles/blank album).
        val remaining = runCatching { downloadedTrackDao.getAllList() }.getOrNull().orEmpty()
            .filter { ArtistHelper.isPlayCountOrStat(it.artist) }
            .take(25)
        for (corrupt in remaining) {
            try {
                val albumHint = corrupt.album.trim()
                    .takeUnless { ArtistHelper.isPlayCountOrStat(it) }.orEmpty()
                val match = runCatching {
                    if (albumHint.isNotBlank()) {
                        innerTube.findBestMatchOrNull(corrupt.title, albumHint, prefetchStreams = false)
                    } else {
                        innerTube.findBestMatchOrNull(corrupt.title, "", prefetchStreams = false)
                    }
                }.getOrNull() ?: continue
                val cleanArtist = match.artist.trim()
                    .takeUnless { ArtistHelper.isPlayCountOrStat(it) }
                    ?.takeIf { it.isNotBlank() } ?: continue
                val cleanAlbum = match.album?.trim()
                    ?.takeUnless { ArtistHelper.isPlayCountOrStat(it) }
                    ?.takeIf { it.isNotBlank() } ?: corrupt.album
                // Don't adopt a different song's metadata: title must still match.
                if (!match.title.equals(corrupt.title, ignoreCase = true) &&
                    match.title.lowercase().none { it in corrupt.title.lowercase() } &&
                    corrupt.title.lowercase().none { it in match.title.lowercase() }
                ) continue
                val newKey = makeDownloadKey(corrupt.title, cleanArtist)
                val clash = runCatching { downloadedTrackDao.findByTrackKey(newKey) }.getOrNull()
                if (clash != null && clash.id != corrupt.id) {
                    runCatching { downloadedTrackDao.delete(corrupt) }
                } else {
                    runCatching {
                        downloadedTrackDao.insert(
                            corrupt.copy(artist = cleanArtist, album = cleanAlbum, trackKey = newKey),
                        )
                    }
                    runCatching {
                        val f = File(corrupt.filePath)
                        if (f.exists() && f.isFile) {
                            audioTagWriter.embedMetadata(
                                audioFile = f,
                                title = corrupt.title,
                                artist = cleanArtist,
                                album = cleanAlbum.takeIf { it.isNotBlank() },
                                artworkUrl = corrupt.artworkUrl,
                                artworkFallbackUrl = match.artworkUrl,
                                lyrics = corrupt.syncedLyrics ?: corrupt.plainLyrics,
                                year = null,
                            )
                        }
                    }
                }
            } catch (_: Exception) { }
        }
    }

fun TrackDownloadManager.isDownloadsScanned(): Boolean = TrackDownloadManager.isDownloadsScanned(context)

internal fun TrackDownloadManager.markDownloadsScanned() {
        runCatching {
            context.getSharedPreferences(SCAN_PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_DOWNLOADS_SCANNED, true)
                .apply()
        }
        runCatching {
            val marker = File(context.noBackupFilesDir, SCAN_MARKER_FILE)
            if (!marker.exists()) {
                marker.parentFile?.mkdirs()
                marker.createNewFile()
            }
        }
    }

fun TrackDownloadManager.getRequiredAudioPermission(): String = TrackDownloadManager.getRequiredAudioPermission()

fun TrackDownloadManager.hasStoragePermission(): Boolean =
        ContextCompat.checkSelfPermission(context, getRequiredAudioPermission()) == PackageManager.PERMISSION_GRANTED

internal suspend fun TrackDownloadManager.restoreDownloadsAfterReinstallImpl(): Boolean =
        restoreDownloadsAfterReinstallWithCount().first

private suspend fun TrackDownloadManager.restoreDownloadsAfterReinstallWithCount(): Pair<Boolean, Int> = withContext(Dispatchers.IO) {
        if (isDownloadsScanned()) return@withContext true to 0

        restoreMutex.withLock {
            if (isDownloadsScanned()) return@withContext true to 0

            val dirName = currentDownloadDirName()
            val hasPermission = hasStoragePermission()
            if (!hasPermission) {
                // Leave the scanned flag unset when full audio permission isn't
                // granted yet so another LastWave install's files in Music/ can
                // still be discovered once the user grants READ_MEDIA_AUDIO.
                val canDirectlyRead = runCatching {
                    downloadSearchDirs(dirName).any { dir ->
                        dir.exists() && dir.canRead() && dir.listFiles()?.any {
                            it.isFile && it.extension.lowercase() in AUDIO_EXTENSIONS
                        } == true
                    }
                }.getOrDefault(false)
                if (!canDirectlyRead) {
                    return@withContext false to 0
                }
            }

            val imported = syncMutex.withLock {
                scanStorageDownloadsLocked(dirName = dirName, respectHiddenHistory = false)
            }

            // Only mark as completely scanned when storage permission is granted
            // so cross-app public Music/ entries aren't permanently skipped.
            if (hasPermission) {
                markDownloadsScanned()
            }
            hasPermission to imported
        }
    }

internal suspend fun TrackDownloadManager.syncDownloadsFromStorageImpl() {
        syncDownloadsFromStorageWithCountImpl()
    }

internal suspend fun TrackDownloadManager.syncDownloadsFromStorageWithCountImpl(): Int = withContext(Dispatchers.IO) {
        val restoreImported = runCatching { restoreDownloadsAfterReinstallWithCount().second }.getOrDefault(0)
        runCatching { repairCorruptedDownloadMetadata() }
        val syncImported = syncMutex.withLock {
            val existingEntities = downloadedTrackDao.getAllList()
            // Reconcile rows whose files were removed outside LastWave.
            val missingTracks = existingEntities.filter { recordedAudioAvailability(it) == false }
            for (track in missingTracks) {
                runCatching { deleteFileIfRecorded(track.lrcFilePath) }
                forgetOfflineSidecar(track)
                downloadedTrackDao.delete(track)
            }
            val dirName = currentDownloadDirName()
            scanStorageDownloadsLocked(dirName = dirName, respectHiddenHistory = true)
        }
        val postSyncTracks = runCatching { downloadedTrackDao.getAllList() }.getOrDefault(emptyList())
        scheduleAutoRepairScan(postSyncTracks)
        restoreImported + syncImported
    }

/**
 * Shared public-storage scanner used by both initial reinstall restore and ongoing
 * storage/cross-app sync. Caller must hold [syncMutex]. Returns the number of newly
 * imported tracks.
 */
private suspend fun TrackDownloadManager.scanStorageDownloadsLocked(
    dirName: String,
    respectHiddenHistory: Boolean,
): Int {
    val existingEntities = runCatching { downloadedTrackDao.getAllList() }.getOrDefault(emptyList())
    val existingByKey = existingEntities.associateByTo(HashMap()) { it.trackKey }
    val existingPaths = existingEntities.map { it.filePath }.toMutableSet()
    val existingUris = existingEntities.mapNotNull { it.mediaStoreUri }.toMutableSet()
    val existingSongIds = mutableSetOf<String>()

    for (entity in existingEntities) {
        extractSongId(File(entity.filePath).nameWithoutExtension)?.let { existingSongIds.add(it) }
        extractYouTubeIdFromUrlOrPath(entity.artworkUrl)?.let { existingSongIds.add(it) }
    }

    val hidden = if (respectHiddenHistory) hiddenHistory() else null
    var importedCount = 0

    fun knownKeyFor(title: String, artist: String): DownloadedTrackEntity? {
        val exact = makeDownloadKey(title, artist)
        existingByKey[exact]?.let { return it }
        return findMatchingDownloadedTrack(existingByKey.values.toList(), title, artist)
    }

    // 1. Scan public download directories on device (Music/<dir>, Music/LastWave,
    //    and Downloads/<dir>/Music fallbacks, including subfolders).
    val musicDirs = allSyncAudioSearchDirs(dirName)
        .filter { it.exists() && it.isDirectory }
        .distinctBy { it.absolutePath }
    val seenDirs = mutableSetOf<String>()
    val rootDirNames = setOf(dirName, LEGACY_PUBLIC_DIR_NAME)
    for (musicDir in musicDirs) {
        if (!seenDirs.add(musicDir.absolutePath)) continue
        val audioFiles = runCatching {
            musicDir.walkTopDown().maxDepth(6)
                .filter { file ->
                    file.isFile &&
                        file.extension.lowercase() in AUDIO_EXTENSIONS &&
                        !file.name.lowercase().endsWith(".part") &&
                        !file.name.lowercase().endsWith(".tmp") &&
                        !file.name.lowercase().endsWith(".crdownload") &&
                        !file.name.lowercase().endsWith(".download") &&
                        !file.name.lowercase().contains(".part.") &&
                        file.length() >= MIN_VALID_AUDIO_BYTES
                }
                .toList()
        }.getOrNull().orEmpty()

        for (file in audioFiles) {
            if (file.absolutePath in existingPaths) continue
            if (hidden != null && file.absolutePath in hidden.refs) continue
            if (activeFiles.values.any { it.absolutePath == file.absolutePath }) continue

            val songId = extractSongId(file.nameWithoutExtension)
            val existingById = songId?.takeIf { it in existingSongIds }?.let { sid ->
                existingByKey.values.firstOrNull {
                    extractYouTubeIdFromUrlOrPath(it.filePath) == sid ||
                        extractYouTubeIdFromUrlOrPath(it.artworkUrl) == sid
                }
            }

            try {
                var metaTitle: String? = null
                var metaArtist: String? = null
                var metaAlbum = ""
                var durMs = 0L
                var bitrateKbps: Int? = null
                var embeddedPicture: ByteArray? = null

                val retriever = android.media.MediaMetadataRetriever()
                try {
                    retriever.setDataSource(file.absolutePath)
                    metaTitle = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_TITLE)
                        ?.trim()?.takeIf { it.isNotBlank() }
                    metaArtist = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_ARTIST)
                        ?.trim()?.takeIf { it.isNotBlank() && !it.equals("<unknown>", ignoreCase = true) }
                    metaAlbum = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_ALBUM)
                        ?.trim().orEmpty()
                    durMs = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)
                        ?.toLongOrNull() ?: 0L
                    bitrateKbps = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_BITRATE)
                        ?.toIntOrNull()?.let { it / 1000 }
                    embeddedPicture = runCatching { retriever.embeddedPicture }.getOrNull()
                } catch (_: Exception) {
                    // Fall back to filename / folder / companion files when MediaMetadataRetriever rejects a file.
                } finally {
                    runCatching { retriever.release() }
                }

                val relSegments = runCatching {
                    file.parentFile?.relativeToOrNull(musicDir)?.path
                        ?.replace('\\', '/')?.split('/')?.filter { it.isNotBlank() && it != "." }
                }.getOrNull().orEmpty()
                val (inferredArtist, inferredAlbum) = inferArtistAlbumFromSubpathSegments(relSegments, rootDirNames)

                val (parsedArtist, parsedTitle) = parseArtistAndTitleFromFilename(file.nameWithoutExtension, songId)
                val rawTitle = metaTitle ?: parsedTitle
                val title = cleanSongTitle(rawTitle, songId).ifBlank { file.nameWithoutExtension }

                val artist = (
                    metaArtist?.takeUnless { ArtistHelper.isPlayCountOrStat(it) }
                        ?: inferredArtist
                        ?: parsedArtist.takeUnless { ArtistHelper.isPlayCountOrStat(it) }
                        ?: "Unknown Artist"
                    ).trim().ifBlank { "Unknown Artist" }

                val trackKey = makeDownloadKey(title, artist)
                if (hidden != null && (trackKey in hidden.keys || makeDownloadKey(rawTitle, artist) in hidden.keys)) continue
                if (activeKeys.contains(trackKey)) continue

                val ext = file.extension.lowercase()
                val isFlac = ext == "flac" || ext == "wav"
                val badge = if (ext == "m4a" || ext == "mp4" || ext == "aac") m4aBadge(context, Uri.fromFile(file)) else formatBadgeForExtension(ext, bitrateKbps)

                val existingMatch = existingByKey[trackKey] ?: existingById ?: knownKeyFor(title, artist)
                if (existingMatch != null) {
                    if (songId != null && songId in existingSongIds && existingMatch == existingById &&
                        !shouldReplaceExistingScanEntry(existingMatch, isFlac, file.length(), bitrateKbps, file.absolutePath, badge)
                    ) {
                        continue
                    }
                    if (!shouldReplaceExistingScanEntry(existingMatch, isFlac, file.length(), bitrateKbps, file.absolutePath, badge)) {
                        continue
                    }
                }

                val album = (metaAlbum.takeUnless { ArtistHelper.isPlayCountOrStat(it) }?.takeIf { it.isNotBlank() }
                    ?: inferredAlbum).orEmpty()

                var artworkUrl = persistEmbeddedCover(embeddedPicture, trackKey)
                if (artworkUrl == null && !songId.isNullOrBlank()) {
                    artworkUrl = "https://i.ytimg.com/vi/$songId/hqdefault.jpg"
                }
                if (artworkUrl == null) {
                    val companionCover = File(file.parentFile ?: musicDir, "${file.nameWithoutExtension}.jpg")
                        .takeIf { it.exists() && it.length() > 0 }
                        ?: File(file.parentFile ?: musicDir, "cover.jpg").takeIf { it.exists() && it.length() > 0 }
                    if (companionCover != null) {
                        artworkUrl = Uri.fromFile(companionCover).toString()
                    }
                }
                if (artworkUrl == null) artworkUrl = existingMatch?.artworkUrl

                val effectiveLrc = findCompanionLrcFile(file, musicDir, dirName, artist, title)
                val hasLyrics = effectiveLrc != null || existingMatch?.hasLyrics == true
                val lrcText = effectiveLrc?.let { runCatching { it.readText() }.getOrNull() }

                val effectiveKey = existingMatch?.trackKey ?: trackKey
                val entity = DownloadedTrackEntity(
                    trackKey = effectiveKey,
                    title = title,
                    artist = artist,
                    album = album,
                    artworkUrl = artworkUrl,
                    filePath = file.absolutePath,
                    mediaStoreUri = existingMatch?.mediaStoreUri?.takeIf { existingMatch.filePath == file.absolutePath },
                    fileSizeBytes = file.length(),
                    formatBadge = badge,
                    durationMs = durMs.takeIf { it > 0L } ?: existingMatch?.durationMs ?: 0L,
                    bitrateKbps = bitrateKbps,
                    isLossless = isFlac,
                    hasLyrics = hasLyrics,
                    syncedLyrics = (if (lrcText?.contains("[") == true) lrcText else null) ?: existingMatch?.syncedLyrics,
                    plainLyrics = (if (lrcText?.contains("[") != true) lrcText else null) ?: existingMatch?.plainLyrics,
                    lrcFilePath = effectiveLrc?.absolutePath ?: existingMatch?.lrcFilePath,
                    downloadedAtMillis = file.lastModified().takeIf { it > 0 } ?: System.currentTimeMillis(),
                )
                downloadedTrackDao.insert(entity)
                existingByKey[effectiveKey] = entity
                existingPaths.add(file.absolutePath)
                if (songId != null) existingSongIds.add(songId)
                if (existingMatch == null) importedCount++
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (oom: OutOfMemoryError) {
                android.util.Log.e("TrackDownloadManager", "Skipping file after OOM: ${file.name}", oom)
            } catch (e: Exception) {
                android.util.Log.e("TrackDownloadManager", "Failed to sync file: ${file.name}", e)
            }
        }
    }

    // 2. Scan persisted custom SAF download folder (e.g. SD card or shared folder picked by user)
    val customTreeUri = runCatching {
        SafTreeFiles.parseTreeUri(settingsPreferences.settings.first().downloadTreeUri)
    }.getOrNull()
    if (customTreeUri != null && SafTreeFiles.hasPersistedAccess(context, customTreeUri.toString())) {
        val safEntries = SafTreeFiles.walkAudioFiles(context, customTreeUri, AUDIO_EXTENSIONS, MIN_VALID_AUDIO_BYTES)
        for (entry in safEntries) {
            val uriStr = entry.uri.toString()
            if (uriStr in existingUris || uriStr in existingPaths) continue
            if (hidden != null && uriStr in hidden.refs) continue
            if (activeUris.values.any { it.toString() == uriStr }) continue

            val baseName = entry.name.substringBeforeLast('.')
            val ext = entry.name.substringAfterLast('.', "").lowercase()
            val songId = extractSongId(baseName)
            var metaTitle: String? = null
            var metaArtist: String? = null
            var metaAlbum = ""
            var durMs = 0L
            var bitrateKbps: Int? = null
            var embeddedPicture: ByteArray? = null

            val retriever = android.media.MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, entry.uri)
                metaTitle = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_TITLE)
                    ?.trim()?.takeIf { it.isNotBlank() }
                metaArtist = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_ARTIST)
                    ?.trim()?.takeIf { it.isNotBlank() && !it.equals("<unknown>", ignoreCase = true) }
                metaAlbum = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_ALBUM)
                    ?.trim().orEmpty()
                durMs = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)
                    ?.toLongOrNull() ?: 0L
                bitrateKbps = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_BITRATE)
                    ?.toIntOrNull()?.let { it / 1000 }
                embeddedPicture = runCatching { retriever.embeddedPicture }.getOrNull()
            } catch (_: Exception) {
            } finally {
                runCatching { retriever.release() }
            }

            val (inferredArtist, inferredAlbum) = inferArtistAlbumFromSubpathSegments(entry.relativeDirs, rootDirNames)
            val (parsedArtist, parsedTitle) = parseArtistAndTitleFromFilename(baseName, songId)
            val rawTitle = metaTitle ?: parsedTitle
            val title = cleanSongTitle(rawTitle, songId).ifBlank { baseName }
            val artist = (
                metaArtist?.takeUnless { ArtistHelper.isPlayCountOrStat(it) }
                    ?: inferredArtist
                    ?: parsedArtist.takeUnless { ArtistHelper.isPlayCountOrStat(it) }
                    ?: "Unknown Artist"
                ).trim().ifBlank { "Unknown Artist" }
            val trackKey = makeDownloadKey(title, artist)
            if (hidden != null && (trackKey in hidden.keys || makeDownloadKey(rawTitle, artist) in hidden.keys)) continue
            if (activeKeys.contains(trackKey)) continue

            val isFlac = ext == "flac" || ext == "wav" || entry.mimeType.contains("flac", ignoreCase = true)
            val badge = if (ext == "m4a" || ext == "mp4" || ext == "aac") m4aBadge(context, entry.uri) else formatBadgeForExtension(ext, bitrateKbps)
            val existingMatch = existingByKey[trackKey] ?: knownKeyFor(title, artist)
            if (existingMatch != null && !shouldReplaceExistingScanEntry(existingMatch, isFlac, entry.sizeBytes, bitrateKbps, entry.name, badge)) {
                continue
            }
            val artworkUrl = persistEmbeddedCover(embeddedPicture, trackKey)
                ?: songId?.let { "https://i.ytimg.com/vi/$it/hqdefault.jpg" }
                ?: existingMatch?.artworkUrl
            val effectiveKey = existingMatch?.trackKey ?: trackKey
            val entity = DownloadedTrackEntity(
                trackKey = effectiveKey,
                title = title,
                artist = artist,
                album = (metaAlbum.takeUnless { ArtistHelper.isPlayCountOrStat(it) }?.takeIf { it.isNotBlank() } ?: inferredAlbum).orEmpty(),
                artworkUrl = artworkUrl,
                filePath = uriStr,
                mediaStoreUri = uriStr,
                fileSizeBytes = entry.sizeBytes,
                formatBadge = badge,
                durationMs = durMs.takeIf { it > 0L } ?: existingMatch?.durationMs ?: 0L,
                bitrateKbps = bitrateKbps,
                isLossless = isFlac,
                hasLyrics = existingMatch?.hasLyrics ?: false,
                syncedLyrics = existingMatch?.syncedLyrics,
                plainLyrics = existingMatch?.plainLyrics,
                lrcFilePath = existingMatch?.lrcFilePath,
                downloadedAtMillis = entry.lastModifiedMs.takeIf { it > 0 } ?: System.currentTimeMillis(),
            )
            downloadedTrackDao.insert(entity)
            existingByKey[effectiveKey] = entity
            existingUris.add(uriStr)
            if (songId != null) existingSongIds.add(songId)
            if (existingMatch == null) importedCount++
        }
    }

    // 3. Query MediaStore (Audio + Downloads fallback) for items in download folders
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        data class MediaStoreTarget(
            val contentUri: Uri,
            val selection: String,
            val selectionArgs: Array<String>,
        )

        val audioRel = if (dirName != LEGACY_PUBLIC_DIR_NAME) {
            "(${MediaStore.Audio.Media.RELATIVE_PATH} LIKE ? OR ${MediaStore.Audio.Media.RELATIVE_PATH} LIKE ?)" to
                arrayOf("Music/$dirName%", "Music/$LEGACY_PUBLIC_DIR_NAME%")
        } else {
            "${MediaStore.Audio.Media.RELATIVE_PATH} LIKE ?" to arrayOf("Music/$dirName%")
        }
        val dlRel = if (dirName != LEGACY_PUBLIC_DIR_NAME) {
            "(${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ? OR ${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?)" to
                arrayOf("Download/$dirName/Music%", "Download/$LEGACY_PUBLIC_DIR_NAME/Music%")
        } else {
            "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?" to arrayOf("Download/$dirName/Music%")
        }

        val targets = listOf(
            MediaStoreTarget(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, audioRel.first, audioRel.second),
            MediaStoreTarget(MediaStore.Downloads.EXTERNAL_CONTENT_URI, dlRel.first, dlRel.second),
        )
        val projection = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.TITLE,
            MediaStore.MediaColumns.ARTIST,
            MediaStore.MediaColumns.ALBUM,
            MediaStore.MediaColumns.DURATION,
            MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.MIME_TYPE,
            MediaStore.MediaColumns.RELATIVE_PATH,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.DATE_ADDED,
        )

        for (target in targets) {
            runCatching {
                context.contentResolver.query(
                    target.contentUri,
                    projection,
                    target.selection,
                    target.selectionArgs,
                    null,
                )?.use { cursor ->
                    val idCol = cursor.getColumnIndex(MediaStore.MediaColumns._ID)
                    val titleCol = cursor.getColumnIndex(MediaStore.MediaColumns.TITLE)
                    val artistCol = cursor.getColumnIndex(MediaStore.MediaColumns.ARTIST)
                    val albumCol = cursor.getColumnIndex(MediaStore.MediaColumns.ALBUM)
                    val durCol = cursor.getColumnIndex(MediaStore.MediaColumns.DURATION)
                    val sizeCol = cursor.getColumnIndex(MediaStore.MediaColumns.SIZE)
                    val mimeCol = cursor.getColumnIndex(MediaStore.MediaColumns.MIME_TYPE)
                    val relPathCol = cursor.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH)
                    val nameCol = cursor.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                    val dateCol = cursor.getColumnIndex(MediaStore.MediaColumns.DATE_ADDED)
                    if (idCol < 0 || nameCol < 0) return@use

                    while (cursor.moveToNext()) {
                        val id = cursor.getLong(idCol)
                        val uri = Uri.withAppendedPath(target.contentUri, id.toString())
                        val uriStr = uri.toString()
                        if (uriStr in existingUris) continue
                        if (hidden != null && uriStr in hidden.refs) continue
                        if (activeUris.values.any { it.toString() == uriStr }) continue

                        val displayName = cursor.getString(nameCol).orEmpty()
                        val ext = displayName.substringAfterLast('.', "").lowercase()
                        val mime = if (mimeCol >= 0) cursor.getString(mimeCol).orEmpty().lowercase() else ""
                        if (ext.isNotBlank() && ext !in AUDIO_EXTENSIONS && !mime.startsWith("audio/")) continue

                        val size = if (sizeCol >= 0) cursor.getLong(sizeCol) else 0L
                        if (size < MIN_VALID_AUDIO_BYTES) continue

                        val baseName = displayName.substringBeforeLast('.')
                        val songId = extractSongId(baseName)
                        val existingById = songId?.takeIf { it in existingSongIds }?.let { sid ->
                            existingByKey.values.firstOrNull {
                                extractYouTubeIdFromUrlOrPath(it.filePath) == sid ||
                                    extractYouTubeIdFromUrlOrPath(it.artworkUrl) == sid
                            }
                        }

                        var metaTitle = if (titleCol >= 0) cursor.getString(titleCol)?.trim()?.takeIf { it.isNotBlank() } else null
                        var metaArtist = if (artistCol >= 0) {
                            cursor.getString(artistCol)?.trim()
                                ?.takeIf { it.isNotBlank() && !it.equals("<unknown>", ignoreCase = true) }
                        } else null
                        var metaAlbum = if (albumCol >= 0) {
                            cursor.getString(albumCol).orEmpty().trim().takeUnless { ArtistHelper.isPlayCountOrStat(it) }.orEmpty()
                        } else ""
                        var durMs = if (durCol >= 0) cursor.getLong(durCol) else 0L
                        val relPath = if (relPathCol >= 0) cursor.getString(relPathCol).orEmpty() else ""
                        val date = if (dateCol >= 0) cursor.getLong(dateCol) * 1000L else 0L
                        var bitrateKbps: Int? = null
                        var artworkUrl: String? = null

                        val retriever = android.media.MediaMetadataRetriever()
                        try {
                            retriever.setDataSource(context, uri)
                            if (metaTitle.isNullOrBlank()) {
                                metaTitle = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_TITLE)
                                    ?.trim()?.takeIf { it.isNotBlank() }
                            }
                            if (metaArtist.isNullOrBlank()) {
                                metaArtist = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_ARTIST)
                                    ?.trim()?.takeIf { it.isNotBlank() && !it.equals("<unknown>", ignoreCase = true) }
                            }
                            if (metaAlbum.isBlank()) {
                                metaAlbum = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_ALBUM)
                                    ?.trim()?.takeUnless { ArtistHelper.isPlayCountOrStat(it) }.orEmpty()
                            }
                            if (durMs <= 0L) {
                                durMs = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)
                                    ?.toLongOrNull() ?: 0L
                            }
                            bitrateKbps = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_BITRATE)
                                ?.toIntOrNull()?.let { it / 1000 }
                            artworkUrl = persistEmbeddedCover(retriever.embeddedPicture, makeDownloadKey(metaTitle ?: baseName, metaArtist ?: "Unknown Artist"))
                        } catch (_: Exception) {
                        } finally {
                            runCatching { retriever.release() }
                        }

                        val cleanRel = relPath.replace('\\', '/').trim('/')
                            .removePrefix("Music/$dirName")
                            .removePrefix("Music/$LEGACY_PUBLIC_DIR_NAME")
                            .removePrefix("Download/$dirName/Music")
                            .removePrefix("Download/$LEGACY_PUBLIC_DIR_NAME/Music")
                            .trim('/')
                        val (inferredArtist, inferredAlbum) = inferArtistAlbumFromSubpathSegments(
                            cleanRel.split('/').filter { it.isNotBlank() },
                            rootDirNames,
                        )
                        val (parsedArtist, parsedTitle) = parseArtistAndTitleFromFilename(baseName, songId)
                        val rawTitle = metaTitle ?: parsedTitle.ifBlank { "Unknown Track" }
                        val title = cleanSongTitle(rawTitle, songId).ifBlank { "Unknown Track" }
                        val artist = (
                            metaArtist?.takeUnless { ArtistHelper.isPlayCountOrStat(it) }
                                ?: inferredArtist
                                ?: parsedArtist.takeUnless { ArtistHelper.isPlayCountOrStat(it) }
                                ?: "Unknown Artist"
                            ).trim().ifBlank { "Unknown Artist" }
                        val trackKey = makeDownloadKey(title, artist)
                        if (hidden != null && (trackKey in hidden.keys || makeDownloadKey(rawTitle, artist) in hidden.keys)) continue
                        if (activeKeys.contains(trackKey)) continue

                        val isFlac = mime.contains("flac") || ext == "flac" || ext == "wav"
                        val badge = when {
                            ext == "m4a" || ext == "mp4" || ext == "aac" ||
                                (ext.isBlank() && (mime.contains("mp4") || mime.contains("m4a") || mime.contains("aac"))) -> m4aBadge(context, uri)
                            ext.isNotBlank() -> formatBadgeForExtension(ext, bitrateKbps)
                            else -> formatBadgeForMime(mime)
                        }
                        val existingMatch = existingByKey[trackKey] ?: existingById ?: knownKeyFor(title, artist)
                        if (existingMatch != null) {
                            if (existingMatch.filePath == uriStr || existingMatch.mediaStoreUri == uriStr) continue
                            if (!shouldReplaceExistingScanEntry(existingMatch, isFlac, size, bitrateKbps, displayName, badge)) {
                                continue
                            }
                        }

                        if (artworkUrl == null && !songId.isNullOrBlank()) {
                            artworkUrl = "https://i.ytimg.com/vi/$songId/hqdefault.jpg"
                        }
                        if (artworkUrl == null) artworkUrl = existingMatch?.artworkUrl

                        val effectiveLrc = findCompanionLrcFromRelativePath(relPath, baseName, dirName, artist, title)
                        val hasLyrics = effectiveLrc != null || existingMatch?.hasLyrics == true
                        val lrcText = effectiveLrc?.let { runCatching { it.readText() }.getOrNull() }
                        val effectiveKey = existingMatch?.trackKey ?: trackKey

                        val entity = DownloadedTrackEntity(
                            trackKey = effectiveKey,
                            title = title,
                            artist = artist,
                            album = metaAlbum.ifBlank { inferredAlbum.orEmpty() },
                            artworkUrl = artworkUrl,
                            filePath = uriStr,
                            mediaStoreUri = uriStr,
                            fileSizeBytes = size,
                            formatBadge = badge,
                            durationMs = durMs.takeIf { it > 0L } ?: existingMatch?.durationMs ?: 0L,
                            bitrateKbps = bitrateKbps,
                            isLossless = isFlac,
                            hasLyrics = hasLyrics,
                            syncedLyrics = (if (lrcText?.contains("[") == true) lrcText else null) ?: existingMatch?.syncedLyrics,
                            plainLyrics = (if (lrcText?.contains("[") != true) lrcText else null) ?: existingMatch?.plainLyrics,
                            lrcFilePath = effectiveLrc?.absolutePath ?: existingMatch?.lrcFilePath,
                            downloadedAtMillis = if (date > 0) date else System.currentTimeMillis(),
                        )
                        downloadedTrackDao.insert(entity)
                        existingByKey[effectiveKey] = entity
                        existingUris.add(uriStr)
                        if (songId != null) existingSongIds.add(songId)
                        if (existingMatch == null) importedCount++
                    }
                }
            }
        }
    }

    return importedCount
}

private fun TrackDownloadManager.persistEmbeddedCover(pictureBytes: ByteArray?, trackKey: String): String? {
    if (pictureBytes == null || pictureBytes.isEmpty()) return null
    return runCatching {
        val coversDir = File(context.filesDir, "download_covers").apply { mkdirs() }
        val coverFile = File(coversDir, "${trackKey.hashCode().toUInt().toString(16)}.jpg")
        if (!coverFile.exists() || coverFile.length() == 0L) {
            coverFile.writeBytes(pictureBytes)
        }
        Uri.fromFile(coverFile).toString()
    }.getOrNull()
}

private fun formatBadgeForExtension(ext: String, bitrateKbps: Int?): String = when (ext) {
    "flac" -> "FLAC"
    "m4a", "mp4", "aac" -> "M4A AAC"
    "mp3" -> if (bitrateKbps != null && bitrateKbps >= 300) "320k MP3" else "MP3"
    "opus", "ogg" -> "OPUS"
    "wav" -> "WAV"
    else -> "AUDIO"
}

private fun formatBadgeForMime(mime: String): String = when {
    mime.contains("flac") -> "FLAC"
    mime.contains("mp4") || mime.contains("m4a") || mime.contains("aac") -> "M4A AAC"
    mime.contains("mp3") || mime.contains("mpeg") -> "320k MP3"
    mime.contains("opus") || mime.contains("ogg") -> "OPUS"
    mime.contains("wav") -> "WAV"
    else -> "AUDIO"
}

private fun TrackDownloadManager.findCompanionLrcFile(
    audioFile: File,
    musicDir: File,
    dirName: String,
    artist: String,
    title: String,
): File? {
    val parent = audioFile.parentFile ?: musicDir
    val subpath = runCatching {
        val rel = parent.relativeToOrNull(musicDir)?.path?.replace('\\', '/')?.trim('/')
        if (rel.isNullOrBlank() || rel == ".") "" else rel
    }.getOrDefault("")
    return findLrcInCandidateDirs(
        candidateDirs = buildLrcCandidateDirs(parent, dirName, subpath),
        baseName = audioFile.nameWithoutExtension,
        artist = artist,
        title = title,
    )
}

private fun TrackDownloadManager.findCompanionLrcFromRelativePath(
    relativePath: String,
    baseName: String,
    dirName: String,
    artist: String,
    title: String,
): File? {
    val cleanRel = relativePath.replace('\\', '/').trim('/')
    val subpath = cleanRel.removePrefix("Music/$dirName")
        .removePrefix("Music/$LEGACY_PUBLIC_DIR_NAME")
        .trim('/')
    val musicDir = runCatching {
        if (cleanRel.isNotBlank()) {
            File(Environment.getExternalStorageDirectory(), cleanRel)
        } else null
    }.getOrNull()
    return findLrcInCandidateDirs(
        candidateDirs = buildLrcCandidateDirs(musicDir, dirName, subpath),
        baseName = baseName,
        artist = artist,
        title = title,
    )
}

private fun TrackDownloadManager.buildLrcCandidateDirs(
    primaryDir: File?,
    dirName: String,
    subpath: String,
): List<File> = buildList {
    if (primaryDir != null) add(primaryDir)
    val downloadsRoot = runCatching {
        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
    }.getOrNull()
    if (downloadsRoot != null) {
        val folderNames = listOf(dirName, LEGACY_PUBLIC_DIR_NAME).distinct()
        for (folder in folderNames) {
            val base = File(downloadsRoot, "$folder/Music")
            add(if (subpath.isNotBlank()) File(base, subpath) else base)
        }
    }
}

private fun TrackDownloadManager.findLrcInCandidateDirs(
    candidateDirs: List<File>,
    baseName: String,
    artist: String,
    title: String,
): File? {
    val names = listOf(
        "$baseName.lrc",
        sanitizeFilename("$artist - $title") + ".lrc",
    ).distinct()
    for (dir in candidateDirs) {
        if (!dir.isDirectory) continue
        for (name in names) {
            val f = File(dir, name)
            if (f.exists() && f.isFile && f.length() > 0L) return f
        }
    }
    return null
}

    /**
     * Returns true if any recorded audio reference is still readable, false
     * only when every reference is confirmed missing, and null if access could
     * not be determined (for example a revoked SAF permission).
     */
internal fun TrackDownloadManager.recordedAudioAvailability(track: DownloadedTrackEntity): Boolean? {
        val references = listOfNotNull(
            track.mediaStoreUri?.takeIf { it.isNotBlank() },
            track.filePath.takeIf { it.isNotBlank() },
        ).distinct()
        if (references.isEmpty()) return false

        var accessUnknown = false
        for (reference in references) {
            val presence = if (reference.startsWith("content://")) {
                runCatching { contentUriPresence(Uri.parse(reference)) }.getOrNull()
            } else {
                filePresence(File(reference))
            }
            when (presence) {
                true -> {
                    if (reference.startsWith("content://")) return true
                    val file = File(reference)
                    if (runCatching { detectValidContainer(file) != null }.getOrDefault(false)) return true
                    // Present but unrecognized (WAV/RIFF, an .m4a whose first box
                    // is not ftyp, ...): unknown, not confidently missing. Returning
                    // false here made sync prune the row (and delete its .lrc) and
                    // then re-import the same file, double-counting every sync.
                    accessUnknown = true
                }
                null -> accessUnknown = true
                false -> Unit
            }
        }
        return if (accessUnknown) null else false
    }

    /** Like [contentUriPresence] for plain paths; null while the volume is unmounted or unreadable. */
internal fun TrackDownloadManager.filePresence(file: File): Boolean? = try {
        val volumeState = Environment.getExternalStorageState(file)
        val onUnmountedVolume = volumeState != Environment.MEDIA_UNKNOWN &&
            volumeState != Environment.MEDIA_MOUNTED &&
            volumeState != Environment.MEDIA_MOUNTED_READ_ONLY
        when {
            file.exists() -> true
            // An SD card or USB drive that isn't mounted yet looks like every
            // file on it was deleted; never prune on that.
            onUnmountedVolume -> null
            !hasStoragePermission() &&
                file.absolutePath.startsWith(Environment.getExternalStorageDirectory().absolutePath) -> null
            // A removed card can report MEDIA_UNKNOWN; its /storage/<id> root
            // is then missing or empty.
            storageVolumeRootMissing(file) -> null
            else -> false
        }
    } catch (_: SecurityException) {
        null
    }

internal fun TrackDownloadManager.storageVolumeRootMissing(file: File): Boolean {
        val segments = file.absolutePath.split('/').filter { it.isNotEmpty() }
        if (segments.size < 2 || segments[0] != "storage") return false
        // Primary storage (/storage/emulated, /storage/self) is always present.
        if (segments[1] == "emulated" || segments[1] == "self") return false
        val root = File("/storage/${segments[1]}")
        return !root.isDirectory || root.list().isNullOrEmpty()
    }

internal fun com.lastwave.app.data.music.YouTubeAudioStream.isOpusStream(): Boolean {
        val m = mimeType.orEmpty().lowercase()
        return m.contains("webm") || m.contains("ogg") ||
            codec.orEmpty().contains("opus", ignoreCase = true)
    }

/** Same test the resolver's [probeStream] uses: an .m3u8 manifest is not a downloadable file. */
internal fun com.lastwave.app.data.music.YouTubeAudioStream.isHlsPlaylist(): Boolean =
        mimeType?.contains("mpegurl", ignoreCase = true) == true ||
            url.substringBefore('?').endsWith(".m3u8", ignoreCase = true) ||
            codec?.equals("hls", ignoreCase = true) == true

internal fun TrackDownloadManager.validateDownloadedAudio(file: File): String {
    val container = detectValidContainer(file)
    if (file.length() < MIN_VALID_AUDIO_BYTES || container == null) {
        throw DownloadProtocolException("Downloaded payload is not valid audio (${file.length()} bytes)")
    }
    return container
}

private const val MAX_FILENAME_STEM_BYTES = 180
private const val FILENAME_HASH_SUFFIX_BYTES = 9 // "_" + 8 lowercase hex CRC32 chars

internal fun TrackDownloadManager.sanitizeFilename(title: String): String {
    val cleaned = title.replace(Regex("[\\\\/:*?\"<>|\\u0000-\\u001F]"), "_").trim()
    if (cleaned.isEmpty()) return "track"
    if (cleaned.toByteArray(Charsets.UTF_8).size <= MAX_FILENAME_STEM_BYTES) {
        return cleaned.trimEnd('.', ' ').ifBlank { "track" }
    }
    // Truncate by UTF-8 bytes and keep a deterministic hash suffix so long tracks sharing a prefix never collide.
    val prefixBudget = MAX_FILENAME_STEM_BYTES - FILENAME_HASH_SUFFIX_BYTES
    var byteCount = 0
    var cutIndex = 0
    while (cutIndex < cleaned.length) {
        val codePoint = cleaned.codePointAt(cutIndex)
        val charBytes = when {
            codePoint <= 0x7F -> 1
            codePoint <= 0x7FF -> 2
            codePoint <= 0xFFFF -> 3
            else -> 4
        }
        if (byteCount + charBytes > prefixBudget) break
        byteCount += charBytes
        cutIndex += Character.charCount(codePoint)
    }
    val crc = java.util.zip.CRC32().apply { update(cleaned.toByteArray(Charsets.UTF_8)) }.value
    val suffix = String.format(java.util.Locale.ROOT, "_%08x", crc)
    val prefix = cleaned.substring(0, cutIndex).trimEnd('.', ' ')
    return (if (prefix.isEmpty()) suffix.removePrefix("_") else "$prefix$suffix")
}

/** Every on-disk file that is this song, whichever quality/folder/copy it came
 *  from, best first. The row's current file (if found) is flagged isCurrent. */
internal suspend fun TrackDownloadManager.alternateFilesForTrackImpl(
    track: DownloadedTrackEntity,
): List<AlternateDownloadFile> = withContext(Dispatchers.IO) {
    val dirName = currentDownloadDirName()
    val currentFile = File(track.filePath).takeIf { it.isFile }
        ?: track.mediaStoreUri?.let { filePathForMediaStoreUri(it) }?.let { File(it) }
    val currentPath = currentFile?.absolutePath
    val sanitizedBase = sanitizeFilename("${track.artist.trim()} - ${track.title.trim()}")
    val normTitle = normalizeTrackMatchText(track.title)
    val artistNorms = primaryArtistCandidates(track.artist)
    val candidateNames = listOf("flac", "m4a", "opus", "mp3", "webm", "wav", "aac")
        .map { "$sanitizedBase.$it" }.toSet()

    fun buildOption(file: File): AlternateDownloadFile {
        var bitrateKbps: Int? = null
        var durationMs = 0L
        val retriever = android.media.MediaMetadataRetriever()
        try {
            retriever.setDataSource(file.absolutePath)
            bitrateKbps = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_BITRATE)
                ?.toIntOrNull()?.let { it / 1000 }
            durationMs = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Filename-matched file the retriever rejects: still offer it with
            // extension-derived badge, the row switch only needs the path.
        } finally {
            runCatching { retriever.release() }
        }
        val ext = file.extension.lowercase()
        return AlternateDownloadFile(
            path = file.absolutePath,
            name = file.name,
            sizeBytes = file.length(),
            formatBadge = formatBadgeForExtension(ext, bitrateKbps),
            bitrateKbps = bitrateKbps,
            isLossless = ext == "flac" || ext == "wav",
            durationMs = durationMs,
            isCurrent = file.absolutePath == currentPath,
        )
    }

    val byPath = linkedMapOf<String, AlternateDownloadFile>()
    val seenDirs = mutableSetOf<String>()
    for (dir in allSyncAudioSearchDirs(dirName)) {
        if (!dir.exists() || !dir.isDirectory || !seenDirs.add(dir.absolutePath)) continue
        val files = runCatching {
            dir.walkTopDown().maxDepth(6)
                .filter { f ->
                    f.isFile &&
                        f.extension.lowercase() in AUDIO_EXTENSIONS &&
                        !f.name.lowercase().endsWith(".part") &&
                        !f.name.lowercase().endsWith(".tmp") &&
                        f.length() >= MIN_VALID_AUDIO_BYTES
                }
                .toList()
        }.getOrNull().orEmpty()
        for (file in files) {
            val matches = if (file.name in candidateNames) {
                true
            } else {
                val sid = extractSongId(file.nameWithoutExtension)
                val (fa, ft) = parseArtistAndTitleFromFilename(file.nameWithoutExtension, sid)
                normalizeTrackMatchText(ft) == normTitle &&
                    (fa == "Unknown Artist" || primaryArtistCandidates(fa).any { ea ->
                        artistNorms.any { ta -> ea == ta || ea.contains(ta) || ta.contains(ea) }
                    })
            }
            if (matches && file.absolutePath !in byPath) {
                byPath[file.absolutePath] = buildOption(file)
            }
        }
    }
    if (currentFile != null && currentFile.absolutePath !in byPath && currentFile.length() >= MIN_VALID_AUDIO_BYTES) {
        byPath[currentFile.absolutePath] = buildOption(currentFile)
    }
    byPath.values.sortedWith(
        compareByDescending<AlternateDownloadFile> { it.isCurrent }
            .thenByDescending { qualityRankForTrack(it.formatBadge, it.isLossless, it.bitrateKbps, it.path) }
            .thenByDescending { it.sizeBytes },
    )
}

/** Points an existing download row at another on-disk copy of the same song.
 *  Instant (no network): only the row's file pointer and measured metadata
 *  change; the previous file stays on disk for the cleanup pass to audit. */
internal suspend fun TrackDownloadManager.switchTrackToFileImpl(
    track: DownloadedTrackEntity,
    path: String,
): Boolean = withContext(Dispatchers.IO) {
    val file = File(path)
    if (!file.isFile || file.length() < MIN_VALID_AUDIO_BYTES) return@withContext false
    if (File(track.filePath).absolutePath == file.absolutePath) return@withContext true
    val rows = runCatching { downloadedTrackDao.getAllList() }.getOrDefault(emptyList())
    if (rows.any { it.id != track.id && File(it.filePath).absolutePath == file.absolutePath }) {
        return@withContext false
    }
    var bitrateKbps: Int? = null
    var durationMs = 0L
    val retriever = android.media.MediaMetadataRetriever()
    try {
        retriever.setDataSource(file.absolutePath)
        bitrateKbps = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_BITRATE)
            ?.toIntOrNull()?.let { it / 1000 }
        durationMs = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)
            ?.toLongOrNull() ?: 0L
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        // Keep the row's known duration; badge falls back to the extension.
    } finally {
        runCatching { retriever.release() }
    }
    val ext = file.extension.lowercase()
    val updated = track.copy(
        filePath = file.absolutePath,
        mediaStoreUri = null,
        fileSizeBytes = file.length(),
        formatBadge = formatBadgeForExtension(ext, bitrateKbps),
        durationMs = durationMs.takeIf { it > 0L } ?: track.durationMs,
        bitrateKbps = bitrateKbps,
        isLossless = ext == "flac" || ext == "wav",
    )
    downloadedTrackDao.insert(updated)
    unhideFromHistory(updated)
    true
}

/** Unwanted-download audit: duplicate rows (same song, drifted metadata) and
 *  audio files in the download folders that no row points at (leftover
 *  quality variants sync chose not to promote, copies whose row was removed).
 *  Files the user removed with "History only" are deliberately kept out. */
internal suspend fun TrackDownloadManager.cleanupCandidatesImpl(
    rowsParam: List<DownloadedTrackEntity>? = null,
): CleanupCandidates = withContext(Dispatchers.IO) {
    val rows = rowsParam ?: runCatching { downloadedTrackDao.getAllList() }.getOrDefault(emptyList())
    val rowPaths = rows.mapNotNull { track ->
        File(track.filePath).takeIf { it.isFile }?.absolutePath
            ?: track.mediaStoreUri?.let { filePathForMediaStoreUri(it) }
    }.toSet()
    val hiddenRefs = hiddenHistory().refs
    val activePaths = activeFiles.values.map { it.absolutePath }.toSet()
    val orphans = mutableListOf<OrphanDownloadFile>()
    val seenDirs = mutableSetOf<String>()
    for (dir in allSyncAudioSearchDirs(currentDownloadDirName())) {
        if (!dir.exists() || !dir.isDirectory || !seenDirs.add(dir.absolutePath)) continue
        val files = runCatching {
            dir.walkTopDown().maxDepth(6)
                .filter { f ->
                    f.isFile &&
                        f.extension.lowercase() in AUDIO_EXTENSIONS &&
                        !f.name.lowercase().endsWith(".part") &&
                        !f.name.lowercase().endsWith(".tmp") &&
                        !f.name.lowercase().endsWith(".crdownload") &&
                        !f.name.lowercase().endsWith(".download") &&
                        !f.name.lowercase().contains(".part.") &&
                        f.length() >= MIN_VALID_AUDIO_BYTES &&
                        f.absolutePath !in rowPaths &&
                        f.absolutePath !in hiddenRefs &&
                        f.absolutePath !in activePaths
                }
                .toList()
        }.getOrNull().orEmpty()
        for (file in files) {
            orphans += OrphanDownloadFile(
                path = file.absolutePath,
                name = file.name,
                sizeBytes = file.length(),
                formatBadge = formatBadgeForExtension(file.extension.lowercase(), null),
            )
        }
    }
    CleanupCandidates(
        duplicateGroups = duplicateDownloadGroups(rows),
        orphanFiles = orphans.sortedByDescending { it.sizeBytes },
    )
}

/** Deletes one unwanted on-disk file (leftover or alternate quality copy).
 *  Direct where Android allows it; files owned by another install go through
 *  the same consent prompt as superseded tracks (synthetic id=-1 row so
 *  approving removes only the file, never a download row). */
internal suspend fun TrackDownloadManager.deleteUnwantedFileImpl(path: String): UnwantedFileDeleteResult =
    withContext(Dispatchers.IO) {
        if (deleteFileIfRecorded(path)) {
            return@withContext UnwantedFileDeleteResult.Deleted
        }
        val synthetic = DownloadedTrackEntity(
            trackKey = "",
            title = File(path).nameWithoutExtension,
            artist = "",
            filePath = path,
        )
        val sender = consentDeleteRequest(synthetic)
        if (sender != null) {
            _upgradeConsentEvents.tryEmit(synthetic.copy(id = -1L) to sender)
            UnwantedFileDeleteResult.NeedsConsent
        } else {
            UnwantedFileDeleteResult.Failed
        }
    }

internal suspend fun TrackDownloadManager.deleteAlternateFileImpl(path: String): UnwantedFileDeleteResult =
    deleteUnwantedFileImpl(path)

/** Deletes leftover files; returns the number deleted without a prompt. */
internal suspend fun TrackDownloadManager.deleteOrphanFilesImpl(paths: List<String>): Int =
    withContext(Dispatchers.IO) {
        paths.distinct().count { path ->
            deleteUnwantedFileImpl(path) == UnwantedFileDeleteResult.Deleted
        }
    }

/** Dolby and AAC share the .m4a extension and MIME type; only the track inside tells them apart. */
private fun m4aBadge(context: Context, uri: Uri): String {
    val mime = com.lastwave.app.playback.AudioHeaderInspector.audioTrackMime(context, uri).orEmpty()
    return if (mime.startsWith("audio/eac3") || mime.startsWith("audio/ac4")) "DOLBY ATMOS" else "M4A AAC"
}
