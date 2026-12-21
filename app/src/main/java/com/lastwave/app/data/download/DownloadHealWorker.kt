package com.lastwave.app.data.download

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.lastwave.app.data.local.SettingsPreferences
import com.lastwave.app.data.local.db.DownloadedTrackDao
import com.lastwave.app.data.quality.DownloadTruth
import com.lastwave.app.data.quality.QualityStore
import com.lastwave.app.data.quality.QualityTiers
import com.lastwave.app.data.quality.RadarSnapshot
import com.lastwave.app.diagnostics.AppLog
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit

/**
 * Wi-Fi-only self-healing for the download library (features 14 + 15):
 * backfills missing tags/artwork/lyrics and queues better-tier upgrades
 * opportunistically. Runs unmetered-only, battery-not-low, at most daily —
 * it can never spend metered data or surprise the user with a big sync.
 */
object DownloadHeal {

    fun schedule(context: Context) {
        val request = PeriodicWorkRequestBuilder<DownloadHealWorker>(24, TimeUnit.HOURS)
            .setInitialDelay(15, TimeUnit.MINUTES)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.MINUTES)
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.UNMETERED)
                    .setRequiresBatteryNotLow(true)
                    .build(),
            )
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            "download_heal", ExistingPeriodicWorkPolicy.KEEP, request,
        )
    }
}

@EntryPoint
@InstallIn(SingletonComponent::class)
interface DownloadHealDependencies {
    fun trackDownloadManager(): TrackDownloadManager
    fun downloadedTrackDao(): DownloadedTrackDao
    fun settingsPreferences(): SettingsPreferences
}

class DownloadHealWorker(context: Context, parameters: WorkerParameters) :
    CoroutineWorker(context, parameters) {

    override suspend fun doWork(): Result {
        return try {
            val dependencies = EntryPointAccessors.fromApplication(
                applicationContext, DownloadHealDependencies::class.java,
            )
            val prefs = QualityStore(applicationContext).current()
            val manager = dependencies.trackDownloadManager()

            if (prefs.autoHealDownloads) {
                val healed = manager.healMissingTagsLyrics(maxTracks = 25)
                if (healed > 0) {
                    AppLog.i("DownloadHeal", "Healed tags/artwork/lyrics for $healed downloads")
                }
            }
            currentCoroutineContext().ensureActive()

            if (prefs.upgradeRadar) {
                queueUpgrades(dependencies, prefs)
            }
            Result.success()
        } catch (error: Exception) {
            currentCoroutineContext().ensureActive()
            AppLog.w("DownloadHeal", "Heal pass will retry", error)
            if (runAttemptCount < 2) Result.retry() else Result.success()
        }
    }

    /** Radar (feature 15): better tier available -> queue at most 3 upgrades. */
    private suspend fun queueUpgrades(
        dependencies: DownloadHealDependencies,
        @Suppress("UNUSED_PARAMETER") prefs: com.lastwave.app.data.quality.QualityPrefs,
    ) {
        val manager = dependencies.trackDownloadManager()
        val targetTier = runCatching { dependencies.settingsPreferences().settings.first() }
            .getOrNull()?.downloadQuality
            ?.takeIf { it in VALID_TARGET_TIERS }
            ?: QualityTiers.MAX_HI_RES
        val rows = runCatching { dependencies.downloadedTrackDao().getAllList() }.getOrDefault(emptyList())
        if (rows.isEmpty()) return
        val snapshots = rows.map { row ->
            RadarSnapshot(
                trackKey = row.trackKey,
                title = row.title,
                artist = row.artist,
                durationMs = row.durationMs,
                currentFileSizeBytes = row.fileSizeBytes,
                currentTier = tierIdForRank(qualityRankOf(row)),
            )
        }
        val candidates = DownloadTruth.radarCandidates(snapshots, targetTier).take(3)
        if (candidates.isEmpty()) return
        val entities = rows.filter { row -> candidates.any { it.trackKey == row.trackKey } }
        if (entities.isNotEmpty()) {
            val queued = manager.upgradeDownloads(entities, targetTier, nonLosslessOnly = false)
            AppLog.i("DownloadHeal", "Upgrade radar queued $queued downloads toward tier $targetTier")
        }
    }

    private fun tierIdForRank(rank: Int): Int = when (rank) {
        QUALITY_RANK_DATA_SAVER -> QualityTiers.DATA_SAVER
        QUALITY_RANK_YOUTUBE -> QualityTiers.YOUTUBE
        QUALITY_RANK_CD_LOSSLESS -> QualityTiers.CD_LOSSLESS
        QUALITY_RANK_HI_RES_96 -> QualityTiers.HI_RES_96
        QUALITY_RANK_MAX_HI_RES -> QualityTiers.MAX_HI_RES
        QUALITY_RANK_DOLBY_ATMOS -> QualityTiers.DOLBY_ATMOS
        else -> QualityTiers.MP3_320 // STANDARD_320 and UNKNOWN both upgrade toward the target
    }

    private companion object {
        val VALID_TARGET_TIERS = setOf(-1, 4, 5, 6, 7, 27, 28)
    }
}
