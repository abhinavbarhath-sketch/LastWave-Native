package com.lastwave.app.data.download

import com.lastwave.app.data.local.StreamingConfigStore
import com.lastwave.app.data.local.db.DownloadQueueLedgerDao
import com.lastwave.app.data.local.db.DownloadQueueLedgerEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import javax.inject.Inject
import javax.inject.Singleton

data class QueueItemLiveStats(
    val trackId: String,
    val bytesPerSec: Long = 0L,
    val etaSeconds: Long = -1L,
)

/**
 * Granular Download Queue Controller (Module A3.12-A3.13):
 * Pause, resume, drag-reorder, Download Next, cancel, and single/batch retry,
 * backed by [DownloadQueueLedgerDao] so state survives process death or FGS timeout.
 */
@Singleton
class DownloadQueueController @Inject constructor(
    private val ledgerDao: DownloadQueueLedgerDao,
    private val configStore: StreamingConfigStore,
    private val transferScheduler: TransferScheduler,
) {
    val queueFlow: Flow<List<DownloadQueueLedgerEntity>> = ledgerDao.observeQueue()

    private val _liveStats = MutableStateFlow<Map<String, QueueItemLiveStats>>(emptyMap())
    val liveStats: StateFlow<Map<String, QueueItemLiveStats>> = _liveStats.asStateFlow()

    suspend fun enqueue(
        trackId: String,
        title: String,
        artist: String,
        album: String = "",
        sourceLabel: String = "",
        bundleJson: String = "{}",
        downloadNext: Boolean = false,
    ) {
        val existing = ledgerDao.getPending()
        val sortOrder = if (downloadNext) {
            (existing.minOfOrNull { it.sortOrder } ?: 0) - 1
        } else {
            (existing.maxOfOrNull { it.sortOrder } ?: 0) + 1
        }
        ledgerDao.upsert(
            DownloadQueueLedgerEntity(
                trackId = trackId,
                title = title,
                artist = artist,
                album = album,
                status = STATUS_QUEUED,
                sortOrder = sortOrder,
                sourceLabel = sourceLabel,
                bundleJson = bundleJson,
                updatedAtMillis = System.currentTimeMillis(),
            ),
        )
        val cfg = configStore.config.first()
        transferScheduler.scheduleUserInitiatedTransfer(10_000_000L, cfg)
    }

    suspend fun pause(trackId: String) {
        ledgerDao.updateStatus(trackId, STATUS_PAUSED, null, System.currentTimeMillis())
    }

    suspend fun resume(trackId: String) {
        ledgerDao.updateStatus(trackId, STATUS_QUEUED, null, System.currentTimeMillis())
        val cfg = configStore.config.first()
        transferScheduler.enqueueWorkManagerTransfer(cfg)
    }

    suspend fun retry(trackId: String) = resume(trackId)

    suspend fun retryAllFailed(items: List<DownloadQueueLedgerEntity>) {
        val now = System.currentTimeMillis()
        for (item in items) {
            if (item.status == STATUS_FAILED) {
                ledgerDao.updateStatus(item.trackId, STATUS_QUEUED, null, now)
            }
        }
        val cfg = configStore.config.first()
        transferScheduler.enqueueWorkManagerTransfer(cfg)
    }

    suspend fun cancel(trackId: String) {
        ledgerDao.deleteById(trackId)
        _liveStats.update { it - trackId }
    }

    suspend fun moveItem(orderedIds: List<String>) {
        val now = System.currentTimeMillis()
        orderedIds.forEachIndexed { index, id ->
            val entity = ledgerDao.findById(id) ?: return@forEachIndexed
            ledgerDao.upsert(entity.copy(sortOrder = index, updatedAtMillis = now))
        }
    }

    fun updateLiveSpeed(trackId: String, bytesPerSec: Long, remainingBytes: Long) {
        val eta = if (bytesPerSec > 0L && remainingBytes > 0L) remainingBytes / bytesPerSec else -1L
        _liveStats.update {
            it + (trackId to QueueItemLiveStats(trackId, bytesPerSec, eta))
        }
    }

    companion object {
        const val STATUS_QUEUED = "QUEUED"
        const val STATUS_RUNNING = "RUNNING"
        const val STATUS_PAUSED = "PAUSED"
        const val STATUS_FAILED = "FAILED"
        const val STATUS_COMPLETED = "COMPLETED"
    }
}
