package com.lastwave.app.data.local.db

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "dsp_chain_presets")
data class DspChainPresetEntity(
    @PrimaryKey val id: String,
    val name: String,
    val jsonPayload: String,
    val outputFingerprint: String? = null,
    val isSpeakerOpt: Boolean = false,
    val isHardBypass: Boolean = false,
    val updatedAtMillis: Long = 0L,
)

@Dao
interface DspChainPresetDao {
    @Query("SELECT * FROM dsp_chain_presets ORDER BY updatedAtMillis DESC")
    fun observeAll(): Flow<List<DspChainPresetEntity>>

    @Query("SELECT * FROM dsp_chain_presets WHERE outputFingerprint = :fingerprint LIMIT 1")
    suspend fun findByFingerprint(fingerprint: String): DspChainPresetEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: DspChainPresetEntity)

    @Query("DELETE FROM dsp_chain_presets WHERE id = :id")
    suspend fun deleteById(id: String)
}

val DSP_CHAIN_PRESETS_V19_MIGRATION: Migration = object : Migration(18, 19) {
    override fun migrate(database: SupportSQLiteDatabase) {
        database.execSQL(
            """CREATE TABLE IF NOT EXISTS dsp_chain_presets (
                id TEXT NOT NULL,
                name TEXT NOT NULL,
                jsonPayload TEXT NOT NULL,
                outputFingerprint TEXT,
                isSpeakerOpt INTEGER NOT NULL DEFAULT 0,
                isHardBypass INTEGER NOT NULL DEFAULT 0,
                updatedAtMillis INTEGER NOT NULL DEFAULT 0,
                PRIMARY KEY(id)
            )""".trimIndent(),
        )
    }
}
