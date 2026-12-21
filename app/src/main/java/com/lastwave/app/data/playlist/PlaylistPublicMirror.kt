package com.lastwave.app.data.playlist

import android.util.Log
import androidx.room.withTransaction
import com.lastwave.app.data.generate.StoredTrack
import com.lastwave.app.data.local.db.AppDatabase
import com.lastwave.app.data.local.db.SavedPlaylistDao
import com.lastwave.app.data.local.db.SavedPlaylistEntity
import com.lastwave.app.util.FileExportHelper
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

private const val MIRROR_TYPE = "lastwave-playlists"
private const val MIRROR_SCHEMA = 4
private const val TAG = "PlaylistPublicMirror"

@Serializable
data class PlaylistMirrorEntry(
    val id: Long,
    val title: String,
    val subtitle: String,
    val mode: String,
    val tracks: List<StoredTrack>,
    val createdAtMillis: Long,
    val discoverSignature: String? = null,
    val customCoverUri: String? = null,
    val isPinned: Boolean = false,
    val companionId: String? = null,
)

@Serializable
data class PlaylistMirrorFile(
    val type: String = MIRROR_TYPE,
    val schemaVersion: Int = MIRROR_SCHEMA,
    val updatedAtMillis: Long,
    val playlists: List<PlaylistMirrorEntry>,
)

/** Public Downloads/LastWave JSON mirror. Room remains the fast runtime
 * source; this file is the uninstall and destructive-migration recovery. */
@Singleton
class PlaylistPublicMirror @Inject constructor(
    private val dao: SavedPlaylistDao,
    private val db: AppDatabase,
    private val fileExportHelper: FileExportHelper,
) {
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true; encodeDefaults = true }
    private val mutex = Mutex()

    fun playlistCount(content: String): Int? = decode(content)?.playlists?.size

    suspend fun restoreIfDatabaseEmpty(): Int = mutex.withLock {
        val local = dao.getAll()
        if (local.isNotEmpty()) {
            return@withLock 0
        }

        val primaryRead = fileExportHelper.readPublicPlaylistMirror()
        primaryRead.exceptionOrNull()?.let { Log.w(TAG, "Primary playlist JSON read failed", it) }
        val primaryContent = primaryRead.getOrNull()
        val primaryMirror = primaryContent?.let(::decode)

        val recoveryRead = fileExportHelper.readPublicPlaylistRecovery()
        recoveryRead.exceptionOrNull()?.let { Log.w(TAG, "Recovery playlist JSON read failed", it) }
        val recoveryContent = recoveryRead.getOrNull()
        val recoveryMirror = recoveryContent?.let(::decode)
        val mirror = listOfNotNull(primaryMirror, recoveryMirror).maxByOrNull { it.updatedAtMillis }

        if (mirror == null && primaryContent == null && recoveryContent == null && primaryRead.isSuccess && recoveryRead.isSuccess) {
            return@withLock 0
        }
        if (mirror == null) {
            Log.e(TAG, "No valid playlist JSON snapshot was readable; Room was left unchanged")
            return@withLock 0
        }

        dao.upsertAll(mirror.playlists.map { it.toEntity() })
        mirror.playlists.size
    }

    suspend fun writeFromDatabase(): Result<Unit> = mutex.withLock {
        writeLocked(dao.getAll())
    }

    suspend fun importAndMerge(content: String): Result<Int> = mutex.withLock {
        val mirror = decode(content)
            ?: return@withLock Result.failure(IllegalArgumentException("Invalid LastWave playlist JSON"))
        try {
            // Merge by id instead of blind-upserting the file's rows: an
            // older snapshot must not overwrite newer local renames/orders/
            // likes, resurrect deleted playlists, or wipe companionId (the
            // wear/phone identity) on rows that already exist. Existing rows
            // only gain tracks they lack (same union rule as the external
            // mirror merge); new ids insert as-is.
            db.withTransaction {
                val byId = dao.getAll().associateBy { it.id }
                val merged = mirror.playlists.mapNotNull { entry ->
                    val current = byId[entry.id] ?: return@mapNotNull entry.toEntity()
                    val currentTracks = runCatching {
                        json.decodeFromString<List<StoredTrack>>(current.tracksJson)
                    }.getOrDefault(emptyList())
                    val seen = currentTracks.mapTo(HashSet()) {
                        "${it.name.orEmpty().trim().lowercase()}|${it.artist.orEmpty().trim().lowercase()}"
                    }
                    val extra = entry.tracks.filter {
                        seen.add("${it.name.orEmpty().trim().lowercase()}|${it.artist.orEmpty().trim().lowercase()}")
                    }
                    if (extra.isEmpty()) null
                    else current.copy(tracksJson = json.encodeToString(currentTracks + extra))
                }
                if (merged.isNotEmpty()) dao.upsertAll(merged)
            }
            writeLocked(dao.getAll()).onFailure { error ->
                Log.e(TAG, "Imported playlists but couldn't refresh public JSON", error)
            }
            Result.success(mirror.playlists.size)
        } catch (error: kotlinx.coroutines.CancellationException) {
            throw error
        } catch (error: Exception) {
            Result.failure(error)
        }
    }

    private fun decode(content: String): PlaylistMirrorFile? = try {
        json.decodeFromString<PlaylistMirrorFile>(content)
            .takeIf { it.type == MIRROR_TYPE && it.schemaVersion <= MIRROR_SCHEMA }
    } catch (e: Exception) {
        null
    }

    suspend fun mergeExternalMirrorIfNewer(): Result<Int> = mutex.withLock {
        val readResult = fileExportHelper.readExternalPublicPlaylistMirror()
        val content = readResult.getOrNull() ?: return@withLock Result.success(0)
        val mirror = decode(content) ?: return@withLock Result.success(0)
        if (mirror.updatedAtMillis <= fileExportHelper.lastExternalMirrorMergedAt()) {
            return@withLock Result.success(0)
        }
        // Atomic read-merge-write: without the transaction this ran as
        // read-snapshot … compute … upsert, and a drag flush landing between
        // the read and the upsert was overwritten by the stale snapshot
        // (order snapped back seconds after a successful flush).
        val mergedCount = db.withTransaction {
            val existing = dao.getAll()
            val byId = existing.associateBy { it.id }
            val byTitle = existing.associateBy { it.title.trim().lowercase() }
            val merged = mutableListOf<SavedPlaylistEntity>()
            for (entry in mirror.playlists) {
                val current = byId[entry.id] ?: byTitle[entry.title.trim().lowercase()]
                if (current == null) {
                    merged += entry.toEntity()
                } else {
                    val currentTracks = runCatching {
                        json.decodeFromString<List<StoredTrack>>(current.tracksJson)
                    }.getOrDefault(emptyList())
                    val seen = currentTracks.mapTo(HashSet()) {
                        "${it.name.orEmpty().trim().lowercase()}|${it.artist.orEmpty().trim().lowercase()}"
                    }
                    val extra = entry.tracks.filter {
                        seen.add("${it.name.orEmpty().trim().lowercase()}|${it.artist.orEmpty().trim().lowercase()}")
                    }
                    if (extra.isNotEmpty()) {
                        merged += current.copy(tracksJson = json.encodeToString(currentTracks + extra))
                    }
                }
            }
            if (merged.isNotEmpty()) {
                dao.upsertAll(merged)
            }
            merged.size
        }
        fileExportHelper.markExternalMirrorMergedAt(mirror.updatedAtMillis)
        Result.success(mergedCount)
    }

    /** User-initiated only (Export backup): also copies the library to Download/LastWave. */
    suspend fun exportToDownloads(): Result<Unit> = mutex.withLock {
        writeLocked(dao.getAll(), toDownloads = true)
    }

    private suspend fun writeLocked(entities: List<SavedPlaylistEntity>, toDownloads: Boolean = false): Result<Unit> {
        // A row whose tracksJson cannot be decoded at all must abort the
        // write: encoding it as an empty track list poisons the recovery
        // mirror, and a later restoreIfDatabaseEmpty() would resurrect the
        // playlist with every song gone. Partially decodable rows use the
        // same resilient element decode as PlaylistRepository.toDomain().
        val decodedTracks = mutableMapOf<Long, List<StoredTrack>>()
        for (entity in entities) {
            val tracks = try {
                json.decodeFromString<List<StoredTrack>>(entity.tracksJson)
            } catch (error: Exception) {
                try {
                    val element = json.parseToJsonElement(entity.tracksJson)
                    if (element !is kotlinx.serialization.json.JsonArray) {
                        return Result.failure(IllegalStateException("Corrupt tracksJson for playlist ${entity.id}; mirror left unchanged"))
                    }
                    element.mapNotNull { trackElement ->
                        runCatching {
                            json.decodeFromJsonElement(StoredTrack.serializer(), trackElement)
                        }.getOrNull()
                    }
                } catch (fallbackError: Exception) {
                    Log.e(TAG, "Mirror write aborted: playlist ${entity.id} tracks undecodable", fallbackError)
                    return Result.failure(IllegalStateException("Corrupt tracksJson for playlist ${entity.id}; mirror left unchanged", fallbackError))
                }
            }
            decodedTracks[entity.id] = tracks
        }
        val mirror = PlaylistMirrorFile(
            updatedAtMillis = System.currentTimeMillis(),
            playlists = entities.map { entity ->
                PlaylistMirrorEntry(
                    id = entity.id,
                    title = entity.title,
                    subtitle = entity.subtitle,
                    mode = entity.mode,
                    tracks = decodedTracks.getValue(entity.id),
                    createdAtMillis = entity.createdAtMillis,
                    discoverSignature = entity.discoverSignature,
                    customCoverUri = entity.customCoverUri,
                    isPinned = entity.isPinned,
                    companionId = entity.companionId,
                )
            },
        )
        val content = json.encodeToString(mirror)
        return if (toDownloads) fileExportHelper.writePublicPlaylistMirrorToDownloads(content)
        else fileExportHelper.writePublicPlaylistMirror(content)
    }

    private fun PlaylistMirrorEntry.toEntity() = SavedPlaylistEntity(
        id = id,
        title = title,
        subtitle = subtitle,
        mode = mode,
        tracksJson = json.encodeToString(tracks),
        createdAtMillis = createdAtMillis,
        discoverSignature = discoverSignature,
        customCoverUri = customCoverUri,
        isPinned = isPinned,
        companionId = companionId,
    )
}
