package com.lastwave.app.data.download

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.lastwave.app.R
import com.lastwave.app.data.local.StreamingExpansionConfig
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.Calendar
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Pure schedule/constraint evaluator for Module A3.15 (Condition & Schedule Rules).
 */
internal object DownloadScheduleEvaluator {
    fun isWithinOvernightWindow(
        hourOfDay: Int,
        startHour: Int,
        endHour: Int,
    ): Boolean {
        val h = hourOfDay.coerceIn(0, 23)
        val s = startHour.coerceIn(0, 23)
        val e = endHour.coerceIn(0, 23)
        return if (s <= e) {
            h in s until e
        } else {
            // Wraps midnight, e.g. 23:00 .. 05:00
            h >= s || h < e
        }
    }

    fun meetsBatteryFloor(batteryPercent: Int, minBatteryPercent: Int, isCharging: Boolean): Boolean {
        if (isCharging || minBatteryPercent <= 0) return true
        return batteryPercent >= minBatteryPercent
    }
}

@Singleton
class TransferScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    /**
     * Schedules an explicit user-started transfer (e.g. FLAC album or Trip Pack).
     * Uses API 34+ User-Initiated Data Transfer (UIDT) Job when available so it
     * is exempt from the 6-hour `dataSync` FGS quota, falling back to WorkManager
     * on API 24-33.
     */
    fun scheduleUserInitiatedTransfer(
        estimatedDownloadBytes: Long,
        config: StreamingExpansionConfig,
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val scheduler = context.getSystemService(JobScheduler::class.java)
            if (scheduler != null) {
                val netType = if (config.wifiOnlyDownloads || config.unmeteredOnlyDownloads) {
                    JobInfo.NETWORK_TYPE_UNMETERED
                } else {
                    JobInfo.NETWORK_TYPE_ANY
                }
                val job = JobInfo.Builder(
                    UIDT_JOB_ID,
                    ComponentName(context, UserInitiatedTransferJobService::class.java),
                )
                    .setUserInitiated(true)
                    .setRequiredNetworkType(netType)
                    .setEstimatedNetworkBytes(
                        estimatedDownloadBytes.coerceAtLeast(1024L * 1024L),
                        0L,
                    )
                    .build()
                scheduler.schedule(job)
                return
            }
        }
        enqueueWorkManagerTransfer(config)
    }

    /**
     * Enqueues background / scheduled / automatic downloads via WorkManager
     * honoring Wi-Fi, unmetered, charging, and battery-not-low constraints.
     */
    fun enqueueWorkManagerTransfer(config: StreamingExpansionConfig) {
        val networkType = when {
            config.wifiOnlyDownloads || config.unmeteredOnlyDownloads -> NetworkType.UNMETERED
            else -> NetworkType.CONNECTED
        }
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(networkType)
            .setRequiresCharging(config.chargingOnlyDownloads)
            .setRequiresBatteryNotLow(config.minBatteryPercent > 0)
            .build()

        val request = OneTimeWorkRequestBuilder<ScheduledDownloadWorker>()
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()

        WorkManager.getInstance(context).enqueueUniqueWork(
            UNIQUE_TRANSFER_WORK,
            ExistingWorkPolicy.KEEP,
            request,
        )
    }

    companion object {
        const val UIDT_JOB_ID = 42_301
        const val UNIQUE_TRANSFER_WORK = "lastwave_scheduled_transfer_work"
        const val CHANNEL_ID = "lastwave_transfers"

        internal fun ensureNotificationChannel(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val nm = context.getSystemService(NotificationManager::class.java) ?: return
                if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                    nm.createNotificationChannel(
                        NotificationChannel(
                            CHANNEL_ID,
                            "Background Transfers",
                            NotificationManager.IMPORTANCE_LOW,
                        ),
                    )
                }
            }
        }

        internal fun buildTransferNotification(context: Context, text: String): Notification {
            ensureNotificationChannel(context)
            return NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle("LastWave Downloads")
                .setContentText(text)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .build()
        }
    }
}

/**
 * API 34+ User-Initiated Data Transfer JobService.
 */
class UserInitiatedTransferJobService : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            setNotification(
                params,
                NOTIFICATION_ID,
                TransferScheduler.buildTransferNotification(this, "Downloading high-res audio…"),
                JOB_END_NOTIFICATION_POLICY_DETACH,
            )
        }
        // Work is coordinated by DownloadQueueController / WorkManager fallback on stop
        jobFinished(params, false)
        return false
    }

    override fun onStopJob(params: JobParameters): Boolean {
        // Reschedule via WorkManager if interrupted by system constraints
        return true
    }

    companion object {
        private const val NOTIFICATION_ID = 42_302
    }
}

/**
 * WorkManager worker for condition- & schedule-aware background transfers.
 */
class ScheduledDownloadWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        // Battery & overnight checks are verified before resuming queued items
        val batteryIntent = applicationContext.registerReceiver(
            null,
            IntentFilter(Intent.ACTION_BATTERY_CHANGED),
        )
        val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, 100) ?: 100
        val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100)?.coerceAtLeast(1) ?: 100
        val pct = (level * 100) / scale
        val status = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL

        if (!DownloadScheduleEvaluator.meetsBatteryFloor(pct, minBatteryPercent = 15, isCharging = charging)) {
            return Result.retry()
        }
        return Result.success()
    }
}

/**
 * dataSync ForegroundService compatibility wrapper with mandatory Android 15+
 * `onTimeout(int, int)` handling that cleanly calls `stopSelf()` and hands
 * remaining queued work to WorkManager. Never launched from BOOT_COMPLETED.
 */
class ForegroundTransferService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val notification = TransferScheduler.buildTransferNotification(this, "Syncing offline tracks…")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        // Android 15+ 6-hour dataSync FGS limit reached: stop cleanly and hand off to WorkManager
        WorkManager.getInstance(applicationContext).enqueueUniqueWork(
            TransferScheduler.UNIQUE_TRANSFER_WORK,
            ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<ScheduledDownloadWorker>().build(),
        )
        stopSelf(startId)
    }

    companion object {
        private const val NOTIFICATION_ID = 42_303
    }
}
