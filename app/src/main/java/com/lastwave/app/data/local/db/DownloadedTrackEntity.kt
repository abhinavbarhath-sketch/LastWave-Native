package com.lastwave.app.data.local.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/** v17 -> v18: measured-truth columns (spectral cutoff, PCM fingerprint). */
internal val DOWNLOADED_TRACKS_V18_MIGRATION = object : Migration(17, 18) {
    override fun migrate(database: SupportSQLiteDatabase) {
        database.execSQL("ALTER TABLE downloaded_tracks ADD COLUMN spectralCutoffHz INTEGER")
        database.execSQL("ALTER TABLE downloaded_tracks ADD COLUMN pcmFingerprint TEXT")
    }
}

/** v20 -> v21: forensic lossless provenance & measured audio metadata columns. */
internal val DOWNLOADED_TRACKS_V21_MIGRATION = object : Migration(20, 21) {
    override fun migrate(database: SupportSQLiteDatabase) {
        database.execSQL("ALTER TABLE downloaded_tracks ADD COLUMN sourceId TEXT")
        database.execSQL("ALTER TABLE downloaded_tracks ADD COLUMN providerName TEXT")
        database.execSQL("ALTER TABLE downloaded_tracks ADD COLUMN expectedBitDepth INTEGER")
        database.execSQL("ALTER TABLE downloaded_tracks ADD COLUMN expectedSampleRate INTEGER")
        database.execSQL("ALTER TABLE downloaded_tracks ADD COLUMN expectedDurationMs INTEGER")
        database.execSQL("ALTER TABLE downloaded_tracks ADD COLUMN forensicVerdict TEXT")
        database.execSQL("ALTER TABLE downloaded_tracks ADD COLUMN contentCeilingHz INTEGER")
        database.execSQL("ALTER TABLE downloaded_tracks ADD COLUMN effectiveBits INTEGER")
        database.execSQL("ALTER TABLE downloaded_tracks ADD COLUMN lufs REAL")
        database.execSQL("ALTER TABLE downloaded_tracks ADD COLUMN truePeakDbtp REAL")
    }
}

@Entity(
    tableName = "downloaded_tracks",
    indices = [Index(value = ["trackKey"], unique = true)],
)
data class DownloadedTrackEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    // Normalized "${artist}_${title}" (see TrackDownloadManager.makeDownloadKey).
    // Enforced unique so a duplicate download REPLACEs the existing row
    // instead of creating a second one.
    val trackKey: String = "",
    val title: String,
    val artist: String,
    val album: String = "",
    val artworkUrl: String? = null,
    val filePath: String,
    val mediaStoreUri: String? = null,
    val fileSizeBytes: Long = 0L,
    val formatBadge: String = "AUDIO",
    val durationMs: Long = 0L,
    val bitrateKbps: Int? = null,
    val isLossless: Boolean = false,
    val hasLyrics: Boolean = false,
    val syncedLyrics: String? = null,
    val plainLyrics: String? = null,
    val lrcFilePath: String? = null,
    val downloadedAtMillis: Long = System.currentTimeMillis(),
    /** Measured spectral cutoff in Hz (feature 12); null = never measured. */
    val spectralCutoffHz: Int? = null,
    /** Encoded PCM loudness-envelope fingerprint (feature 11); null = not computed. */
    val pcmFingerprint: String? = null,
    val sourceId: String? = null,
    val providerName: String? = null,
    val expectedBitDepth: Int? = null,
    val expectedSampleRate: Int? = null,
    val expectedDurationMs: Long? = null,
    val forensicVerdict: String? = null,
    val contentCeilingHz: Int? = null,
    val effectiveBits: Int? = null,
    val lufs: Float? = null,
    val truePeakDbtp: Float? = null,
)

