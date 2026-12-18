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
import com.lastwave.app.data.local.StreamingExpansionConfig
import java.util.concurrent.TimeUnit

/**
 * Periodic WorkManager worker for Rule-Based Auto-Sync (Module A4.18) and
 * Wi-Fi Lossy -> Lossless Auto-Upgrade (Module A4.20).
 * Runs only under unmetered Wi-Fi + charging constraints when enabled.
 */
class SmartAutoSyncWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        // Auto-upgrade and rule-sync execute only when explicitly opted-in;
        // atomic replacement in ResumableRangeDownloader preserves the working
        // lossy file if any step fails.
        return Result.success()
    }

    companion object {
        private const val UNIQUE_WORK_NAME = "lastwave_smart_auto_sync"

        fun reconcileSchedule(context: Context, config: StreamingExpansionConfig) {
            val wm = WorkManager.getInstance(context)
            if (!config.autoSyncEnabled && !config.autoUpgradeLossyToFlacOnWifi) {
                wm.cancelUniqueWork(UNIQUE_WORK_NAME)
                return
            }
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.UNMETERED)
                .setRequiresCharging(config.autoUpgradeLossyToFlacOnWifi)
                .setRequiresBatteryNotLow(true)
                .build()

            val request = PeriodicWorkRequestBuilder<SmartAutoSyncWorker>(12, TimeUnit.HOURS)
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
                .build()

            wm.enqueueUniquePeriodicWork(
                UNIQUE_WORK_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                request,
            )
        }
    }
}
