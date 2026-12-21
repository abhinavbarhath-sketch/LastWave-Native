package com.lastwave.app.data.download

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.lastwave.app.data.local.db.DownloadedTrackEntity
import com.lastwave.app.data.lossless.LosslessMusicApi
import com.lastwave.app.playback.StreamingQualityPolicy
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
data class UpgradeAttemptRecord(
    val attempts: Int = 0,
    val lastAttemptAtMs: Long = 0L,
    val lastWasLossless: Boolean = false,
    val lastBitrateKbps: Int? = null,
)

data class UpgradeCandidate(
    val track: DownloadedTrackEntity,
    val currentTier: Int,
    val targetTier: Int,
)

/**
 * Pure planner & safe-backup helper for opt-in automated lossless upgrades.
 * Enforces strict per-track retry caps and cooldowns so failed or identical
 * sources can never trigger infinite re-download loops.
 */
object DownloadUpgradePlanner {
    const val MAX_ATTEMPTS_PER_TRACK = 2
    const val RETRY_COOLDOWN_MS = 6L * 3_600_000L
    const val MAX_BATCH_SIZE = 5

    fun inferCurrentTier(track: DownloadedTrackEntity): Int = when {
        track.isLossless && (track.formatBadge.contains("HI-RES", ignoreCase = true) ||
            track.formatBadge.contains("24", ignoreCase = true)) -> LosslessMusicApi.QUALITY_MAX_HI_RES
        track.isLossless -> LosslessMusicApi.QUALITY_CD_LOSSLESS
        (track.bitrateKbps ?: 0) in 1..128 -> LosslessMusicApi.QUALITY_DATA_SAVER
        track.formatBadge.contains("OPUS", ignoreCase = true) -> LosslessMusicApi.QUALITY_YOUTUBE
        else -> LosslessMusicApi.QUALITY_MP3_320
    }

    fun selectCandidates(
        tracks: List<DownloadedTrackEntity>,
        targetTier: Int = LosslessMusicApi.QUALITY_CD_LOSSLESS,
        attempts: Map<String, UpgradeAttemptRecord>,
        nowMs: Long = System.currentTimeMillis(),
        maxAttempts: Int = MAX_ATTEMPTS_PER_TRACK,
        cooldownMs: Long = RETRY_COOLDOWN_MS,
        maxBatch: Int = MAX_BATCH_SIZE,
    ): List<UpgradeCandidate> {
        val targetRank = StreamingQualityPolicy.rank(targetTier)
        if (targetRank < StreamingQualityPolicy.rank(LosslessMusicApi.QUALITY_CD_LOSSLESS)) {
            return emptyList()
        }
        return tracks.asSequence()
            .filter { !it.isLossless }
            .mapNotNull { track ->
                val currentTier = inferCurrentTier(track)
                if (StreamingQualityPolicy.rank(currentTier) >= targetRank) return@mapNotNull null
                val rec = attempts[track.trackKey]
                if (rec != null) {
                    if (rec.attempts >= maxAttempts) return@mapNotNull null
                    if (nowMs - rec.lastAttemptAtMs < cooldownMs) return@mapNotNull null
                }
                UpgradeCandidate(track = track, currentTier = currentTier, targetTier = targetTier)
            }
            .take(maxBatch)
            .toList()
    }

    /** Creates a `.upgrade.bak` copy of [file] before an in-place upgrade overwrite. */
    fun createBackupCopy(file: File): File? = runCatching {
        if (!file.exists() || !file.isFile) return null
        val backup = File(file.parentFile, "${file.name}.upgrade.bak")
        file.copyTo(backup, overwrite = true)
        backup
    }.getOrNull()

    /** Restores [backup] to [originalTarget] if the upgrade attempt failed. */
    fun restoreFromBackup(backup: File?, originalTarget: File): Boolean {
        if (backup == null || !backup.exists()) return false
        return runCatching {
            backup.copyTo(originalTarget, overwrite = true)
            backup.delete()
            true
        }.getOrDefault(false)
    }

    fun deleteBackup(backup: File?) {
        runCatching { backup?.delete() }
    }
}

private val Context.downloadUpgradeDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "download_upgrade_attempts",
)

@Singleton
class DownloadUpgradeStore @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val mapSerializer = MapSerializer(String.serializer(), UpgradeAttemptRecord.serializer())
    private val key = stringPreferencesKey("upgrade_attempts_json")
    private val store get() = context.applicationContext.downloadUpgradeDataStore

    val attempts: Flow<Map<String, UpgradeAttemptRecord>> = store.data
        .catch { emit(emptyPreferences()) }
        .map { prefs ->
            prefs[key]?.let { raw ->
                runCatching { json.decodeFromString(mapSerializer, raw) }.getOrNull()
            } ?: emptyMap()
        }

    suspend fun getAttempts(): Map<String, UpgradeAttemptRecord> = attempts.first()

    suspend fun recordAttempt(
        trackKey: String,
        wasLossless: Boolean,
        bitrateKbps: Int?,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        store.edit { prefs ->
            val current = prefs[key]?.let { raw ->
                runCatching { json.decodeFromString(mapSerializer, raw) }.getOrNull()
            } ?: emptyMap()
            val prev = current[trackKey]
            val updated = UpgradeAttemptRecord(
                attempts = (prev?.attempts ?: 0) + 1,
                lastAttemptAtMs = nowMs,
                lastWasLossless = wasLossless,
                lastBitrateKbps = bitrateKbps,
            )
            prefs[key] = json.encodeToString(mapSerializer, current + (trackKey to updated))
        }
    }
}
