package com.lastwave.app.data.local.db

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Entity(
    tableName = "data_usage_records",
    primaryKeys = ["dateKey", "source"],
)
data class DataUsageRecordEntity(
    val dateKey: String, // YYYY-MM-DD
    val source: String, // YTM, FLAC_ADDON, CANVAS_VIDEO, LYRICS_ART
    val wifiBytes: Long = 0L,
    val mobileBytes: Long = 0L,
    val savedBytes: Long = 0L,
    val updatedAtMillis: Long = 0L,
)

@Dao
interface DataUsageDao {
    @Query("SELECT * FROM data_usage_records WHERE dateKey >= :fromDateKey ORDER BY dateKey DESC")
    fun observeSince(fromDateKey: String): Flow<List<DataUsageRecordEntity>>

    @Query("SELECT * FROM data_usage_records WHERE dateKey = :dateKey AND source = :source LIMIT 1")
    suspend fun get(dateKey: String, source: String): DataUsageRecordEntity?

    @Query("SELECT * FROM data_usage_records WHERE dateKey >= :fromDateKey")
    suspend fun listSince(fromDateKey: String): List<DataUsageRecordEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: DataUsageRecordEntity)

    @Query("DELETE FROM data_usage_records WHERE dateKey < :beforeDateKey")
    suspend fun pruneOlderThan(beforeDateKey: String)

    @Query("DELETE FROM data_usage_records")
    suspend fun clearAll()
}

@Entity(
    tableName = "download_queue_ledger",
    indices = [Index(value = ["status", "sortOrder"])],
)
data class DownloadQueueLedgerEntity(
    @PrimaryKey val trackId: String,
    val title: String,
    val artist: String,
    val album: String = "",
    val status: String, // QUEUED, RUNNING, PAUSED, FAILED, COMPLETED
    val sortOrder: Int = 0,
    val bytesDownloaded: Long = 0L,
    val totalBytes: Long = -1L,
    val eTag: String? = null,
    val tempPath: String? = null,
    val sourceLabel: String = "",
    val errorReason: String? = null,
    val bundleJson: String = "{}",
    val updatedAtMillis: Long = 0L,
)

@Dao
interface DownloadQueueLedgerDao {
    @Query("SELECT * FROM download_queue_ledger ORDER BY sortOrder ASC, updatedAtMillis ASC")
    fun observeQueue(): Flow<List<DownloadQueueLedgerEntity>>

    @Query("SELECT * FROM download_queue_ledger WHERE trackId = :trackId LIMIT 1")
    suspend fun findById(trackId: String): DownloadQueueLedgerEntity?

    @Query("SELECT * FROM download_queue_ledger WHERE status IN ('QUEUED', 'RUNNING', 'PAUSED') ORDER BY sortOrder ASC")
    suspend fun getPending(): List<DownloadQueueLedgerEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: DownloadQueueLedgerEntity)

    @Query("UPDATE download_queue_ledger SET status = :status, errorReason = :errorReason, updatedAtMillis = :nowMillis WHERE trackId = :trackId")
    suspend fun updateStatus(trackId: String, status: String, errorReason: String?, nowMillis: Long)

    @Query("DELETE FROM download_queue_ledger WHERE trackId = :trackId")
    suspend fun deleteById(trackId: String)

    @Query("DELETE FROM download_queue_ledger WHERE status = 'COMPLETED'")
    suspend fun clearCompleted()
}

@Entity(tableName = "integrity_scan_results")
data class IntegrityScanResultEntity(
    @PrimaryKey val trackKey: String,
    val filePath: String,
    val status: String, // OK, TRUNCATED, BAD_HEADER, DURATION_MISMATCH, SILENCE_WINDOW, MISSING
    val details: String = "",
    val scannedAtMillis: Long = 0L,
)

@Dao
interface IntegrityScanResultDao {
    @Query("SELECT * FROM integrity_scan_results ORDER BY scannedAtMillis DESC")
    fun observeAll(): Flow<List<IntegrityScanResultEntity>>

    @Query("SELECT * FROM integrity_scan_results WHERE status != 'OK'")
    suspend fun getIssues(): List<IntegrityScanResultEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: IntegrityScanResultEntity)

    @Query("DELETE FROM integrity_scan_results WHERE trackKey = :trackKey")
    suspend fun deleteByKey(trackKey: String)

    @Query("DELETE FROM integrity_scan_results")
    suspend fun clearAll()
}

@Entity(tableName = "entity_ui_overrides")
data class EntityUiOverrideEntity(
    @PrimaryKey val entityId: String,
    val entityType: String, // PLAYLIST, ARTIST
    val accentHex: String? = null,
    val headerStyle: String? = null,
    val bgTintIntensity: Float? = null,
    val updatedAtMillis: Long = 0L,
)

@Dao
interface EntityUiOverrideDao {
    @Query("SELECT * FROM entity_ui_overrides WHERE entityId = :entityId LIMIT 1")
    fun observeById(entityId: String): Flow<EntityUiOverrideEntity?>

    @Query("SELECT * FROM entity_ui_overrides ORDER BY updatedAtMillis DESC")
    fun observeAll(): Flow<List<EntityUiOverrideEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: EntityUiOverrideEntity)

    @Query("DELETE FROM entity_ui_overrides WHERE entityId = :entityId")
    suspend fun deleteById(entityId: String)

    @Query("DELETE FROM entity_ui_overrides")
    suspend fun clearAll()
}

val EXPANSION_V20_MIGRATION: Migration = object : Migration(19, 20) {
    override fun migrate(database: SupportSQLiteDatabase) {
        database.execSQL(
            """CREATE TABLE IF NOT EXISTS data_usage_records (
                dateKey TEXT NOT NULL,
                source TEXT NOT NULL,
                wifiBytes INTEGER NOT NULL DEFAULT 0,
                mobileBytes INTEGER NOT NULL DEFAULT 0,
                savedBytes INTEGER NOT NULL DEFAULT 0,
                updatedAtMillis INTEGER NOT NULL DEFAULT 0,
                PRIMARY KEY(dateKey, source)
            )""".trimIndent(),
        )
        database.execSQL(
            """CREATE TABLE IF NOT EXISTS download_queue_ledger (
                trackId TEXT NOT NULL,
                title TEXT NOT NULL,
                artist TEXT NOT NULL,
                album TEXT NOT NULL DEFAULT '',
                status TEXT NOT NULL,
                sortOrder INTEGER NOT NULL DEFAULT 0,
                bytesDownloaded INTEGER NOT NULL DEFAULT 0,
                totalBytes INTEGER NOT NULL DEFAULT -1,
                eTag TEXT,
                tempPath TEXT,
                sourceLabel TEXT NOT NULL DEFAULT '',
                errorReason TEXT,
                bundleJson TEXT NOT NULL DEFAULT '{}',
                updatedAtMillis INTEGER NOT NULL DEFAULT 0,
                PRIMARY KEY(trackId)
            )""".trimIndent(),
        )
        database.execSQL(
            "CREATE INDEX IF NOT EXISTS index_download_queue_ledger_status_sortOrder " +
                "ON download_queue_ledger (status, sortOrder)",
        )
        database.execSQL(
            """CREATE TABLE IF NOT EXISTS integrity_scan_results (
                trackKey TEXT NOT NULL,
                filePath TEXT NOT NULL,
                status TEXT NOT NULL,
                details TEXT NOT NULL DEFAULT '',
                scannedAtMillis INTEGER NOT NULL DEFAULT 0,
                PRIMARY KEY(trackKey)
            )""".trimIndent(),
        )
        database.execSQL(
            """CREATE TABLE IF NOT EXISTS entity_ui_overrides (
                entityId TEXT NOT NULL,
                entityType TEXT NOT NULL,
                accentHex TEXT,
                headerStyle TEXT,
                bgTintIntensity REAL,
                updatedAtMillis INTEGER NOT NULL DEFAULT 0,
                PRIMARY KEY(entityId)
            )""".trimIndent(),
        )
    }
}
