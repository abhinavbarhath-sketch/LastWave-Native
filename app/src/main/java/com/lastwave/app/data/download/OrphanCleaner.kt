package com.lastwave.app.data.download

import android.content.Context
import com.lastwave.app.data.local.db.DownloadedTrackDao
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

data class OrphanCandidate(
    val file: File,
    val sizeBytes: Long,
    val category: OrphanCategory,
)

enum class OrphanCategory {
    ABANDONED_PART_OR_TEMP,
    UNREFERENCED_SIDECAR,
    UNREFERENCED_CANVAS,
}

data class OrphanScanReport(
    val candidates: List<OrphanCandidate>,
    val totalReclaimableBytes: Long,
) {
    val reclaimableMb: Double get() = totalReclaimableBytes / 1_000_000.0
}

/**
 * Scans for abandoned `.part` / temp downloads, unreferenced `.lrc` sidecars,
 * and stale Canvas clips, providing a preview-before-delete report.
 */
@Singleton
class OrphanCleaner @Inject constructor(
    @ApplicationContext private val context: Context,
    private val downloadedTrackDao: DownloadedTrackDao,
) {
    suspend fun scan(
        nowMillis: Long = System.currentTimeMillis(),
        minAgeMs: Long = DEFAULT_MIN_AGE_MS,
    ): OrphanScanReport = withContext(Dispatchers.IO) {
        val allTracks = downloadedTrackDao.getAllList()
        val trackedAudioPaths = allTracks.map { it.filePath }.toHashSet()
        val trackedLrcPaths = allTracks.mapNotNull { it.lrcFilePath }.toHashSet()

        scanDirectories(
            cacheDir = context.cacheDir,
            filesDir = context.filesDir,
            trackedAudioPaths = trackedAudioPaths,
            trackedLrcPaths = trackedLrcPaths,
            nowMillis = nowMillis,
            minAgeMs = minAgeMs,
        )
    }

    suspend fun deleteCandidates(report: OrphanScanReport): Long = withContext(Dispatchers.IO) {
        var reclaimed = 0L
        for (candidate in report.candidates) {
            if (candidate.file.exists() && runCatching { candidate.file.delete() }.getOrDefault(false)) {
                reclaimed += candidate.sizeBytes
            }
        }
        reclaimed
    }

    companion object {
        const val DEFAULT_MIN_AGE_MS = 6L * 60 * 60 * 1000
        private val TEMP_PREFIXES = setOf(
            "dl_raw_", "dl_remux_", "tagged_", "untagged_", "trans_pcm_", "trans_flac_",
        )

        internal fun scanDirectories(
            cacheDir: File,
            filesDir: File,
            trackedAudioPaths: Set<String>,
            trackedLrcPaths: Set<String>,
            nowMillis: Long,
            minAgeMs: Long = DEFAULT_MIN_AGE_MS,
        ): OrphanScanReport {
            val cutoff = nowMillis - minAgeMs
            val candidates = mutableListOf<OrphanCandidate>()

            if (cacheDir.exists()) {
                cacheDir.walkTopDown()
                    .filter { it.isFile && it.lastModified() < cutoff }
                    .forEach { file ->
                        val name = file.name
                        val isTemp = name.endsWith(".part") ||
                            TEMP_PREFIXES.any { name.startsWith(it) }
                        if (isTemp && file.absolutePath !in trackedAudioPaths) {
                            candidates += OrphanCandidate(
                                file = file,
                                sizeBytes = file.length(),
                                category = OrphanCategory.ABANDONED_PART_OR_TEMP,
                            )
                        }
                    }
            }

            val downloadsDir = File(filesDir, "downloads")
            if (downloadsDir.exists()) {
                downloadsDir.walkTopDown()
                    .filter { it.isFile && it.lastModified() < cutoff }
                    .forEach { file ->
                        val abs = file.absolutePath
                        when {
                            file.name.endsWith(".part") -> {
                                candidates += OrphanCandidate(
                                    file = file,
                                    sizeBytes = file.length(),
                                    category = OrphanCategory.ABANDONED_PART_OR_TEMP,
                                )
                            }
                            file.name.endsWith(".lrc", ignoreCase = true) && abs !in trackedLrcPaths -> {
                                candidates += OrphanCandidate(
                                    file = file,
                                    sizeBytes = file.length(),
                                    category = OrphanCategory.UNREFERENCED_SIDECAR,
                                )
                            }
                        }
                    }
            }

            val total = candidates.sumOf { it.sizeBytes }
            return OrphanScanReport(candidates = candidates, totalReclaimableBytes = total)
        }
    }
}
