package com.lastwave.app.spatial

import android.app.ActivityManager
import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import java.io.File

/**
 * Background hook for optional Cached AI 4-Stem separation on >= 6 GB RAM devices.
 * Audio thread never runs inference; when stem cache files are absent, the DSP
 * engine falls back instantaneously to Zero-Latency Multiband spatialization.
 */
class StemCacheWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        if (!isHighMemoryDevice(applicationContext)) {
            return Result.success()
        }
        val trackId = inputData.getString(KEY_TRACK_ID)?.takeIf { it.isNotBlank() } ?: return Result.failure()
        val cacheDir = stemCacheDir(applicationContext, trackId)
        if (!cacheDir.exists()) cacheDir.mkdirs()
        // Stem cache placeholder ready for installed separation model packs;
        // uncached tracks seamlessly use Zero-Latency Multiband mode.
        return Result.success()
    }

    companion object {
        const val KEY_TRACK_ID = "track_id"
        private const val MIN_RAM_BYTES = 6L * 1024L * 1024L * 1024L

        fun isHighMemoryDevice(context: Context): Boolean {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return false
            val info = ActivityManager.MemoryInfo()
            am.getMemoryInfo(info)
            return info.totalMem >= MIN_RAM_BYTES
        }

        fun stemCacheDir(context: Context, trackId: String): File =
            File(context.filesDir, "spatial_stems/${trackId.hashCode()}")

        fun hasCachedStems(context: Context, trackId: String): Boolean {
            val dir = stemCacheDir(context, trackId)
            return File(dir, "vocals.pcm").exists() &&
                File(dir, "other.pcm").exists() &&
                File(dir, "drums.pcm").exists() &&
                File(dir, "bass.pcm").exists()
        }
    }
}
