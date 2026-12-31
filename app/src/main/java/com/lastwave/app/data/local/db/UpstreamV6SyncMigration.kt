package com.lastwave.app.data.local.db

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Reconciles the fork's v20 schema with upstream v6.0.0's v18/v19 additions
 * without reusing Room migration keys (17->18 and 18->19 are already owned by
 * the fork's downloaded_tracks and dsp_chain_presets migrations).
 */
val UPSTREAM_V6_SYNC_V21_MIGRATION = object : Migration(20, 21) {
    override fun migrate(db: SupportSQLiteDatabase) {
        val hasVideoId = db.query("PRAGMA table_info(`listening_history`)").use { cursor ->
            val nameIdx = cursor.getColumnIndexOrThrow("name")
            var found = false
            while (cursor.moveToNext()) {
                if (cursor.getString(nameIdx) == "videoId") {
                    found = true
                    break
                }
            }
            found
        }
        if (!hasVideoId) {
            db.execSQL("ALTER TABLE `listening_history` ADD COLUMN `videoId` TEXT")
        }
        db.execSQL(
            """CREATE INDEX IF NOT EXISTS `index_listening_history_trackKey_listenedAtMillis`
            ON `listening_history` (`trackKey`, `listenedAtMillis`)""",
        )
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS `listening_history_import_matches` (
            `eventId` TEXT NOT NULL, `canonicalEventId` TEXT NOT NULL, `source` TEXT NOT NULL,
            `sourceAccount` TEXT NOT NULL, `listenedAtMillis` INTEGER NOT NULL,
            PRIMARY KEY(`eventId`),
            FOREIGN KEY(`canonicalEventId`) REFERENCES `listening_history`(`eventId`)
                ON UPDATE NO ACTION ON DELETE CASCADE)""",
        )
        db.execSQL(
            """CREATE UNIQUE INDEX IF NOT EXISTS
            `index_listening_history_import_matches_canonicalEventId_source`
            ON `listening_history_import_matches` (`canonicalEventId`, `source`)""",
        )
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS `pending_scrobbles` (
            `id` TEXT NOT NULL, `service` TEXT NOT NULL, `account` TEXT NOT NULL,
            `artist` TEXT NOT NULL, `track` TEXT NOT NULL, `album` TEXT NOT NULL,
            `startedAtSec` INTEGER NOT NULL, `durationMs` INTEGER NOT NULL,
            PRIMARY KEY(`id`))""",
        )
        db.execSQL(
            """CREATE INDEX IF NOT EXISTS `index_pending_scrobbles_service_account_startedAtSec`
            ON `pending_scrobbles` (`service`, `account`, `startedAtSec`)""",
        )
    }
}
