package com.lastwave.app.data.usage

import com.lastwave.app.data.local.StreamingConfigStore
import com.lastwave.app.data.local.StreamingExpansionConfig
import com.lastwave.app.data.local.db.DataUsageDao
import com.lastwave.app.data.local.db.DataUsageRecordEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import javax.inject.Singleton

enum class UsageSource(val storageKey: String) {
    YTM("YTM"),
    FLAC_ADDON("FLAC_ADDON"),
    CANVAS_VIDEO("CANVAS_VIDEO"),
    LYRICS_ART("LYRICS_ART"),
}

enum class DataCapStatus { OK, SOFT_WARNING, HARD_CAP_REACHED }

data class DataUsageSummary(
    val todayWifiBytes: Long = 0L,
    val todayMobileBytes: Long = 0L,
    val monthWifiBytes: Long = 0L,
    val monthMobileBytes: Long = 0L,
    val monthSavedBytes: Long = 0L,
    val bySourceMonthBytes: Map<UsageSource, Long> = emptyMap(),
    val capStatus: DataCapStatus = DataCapStatus.OK,
) {
    val monthMobileMb: Double get() = monthMobileBytes / 1_000_000.0
    val monthTotalMb: Double get() = (monthWifiBytes + monthMobileBytes) / 1_000_000.0
    val monthSavedMb: Double get() = monthSavedBytes / 1_000_000.0

    companion object {
        fun compute(
            records: List<DataUsageRecordEntity>,
            todayKey: String,
            config: StreamingExpansionConfig,
        ): DataUsageSummary {
            var todayWifi = 0L
            var todayMobile = 0L
            var monthWifi = 0L
            var monthMobile = 0L
            var monthSaved = 0L
            val bySource = mutableMapOf<UsageSource, Long>()

            for (r in records) {
                if (r.dateKey == todayKey) {
                    todayWifi += r.wifiBytes
                    todayMobile += r.mobileBytes
                }
                monthWifi += r.wifiBytes
                monthMobile += r.mobileBytes
                monthSaved += r.savedBytes
                val src = UsageSource.entries.firstOrNull { it.storageKey == r.source }
                if (src != null) {
                    bySource[src] = (bySource[src] ?: 0L) + r.wifiBytes + r.mobileBytes
                }
            }

            val mobileMb = monthMobile / 1_000_000L
            val capStatus = when {
                config.dataUsageHardCapMb > 0 && mobileMb >= config.dataUsageHardCapMb ->
                    DataCapStatus.HARD_CAP_REACHED
                config.dataUsageSoftWarningMb > 0 && mobileMb >= config.dataUsageSoftWarningMb ->
                    DataCapStatus.SOFT_WARNING
                else -> DataCapStatus.OK
            }
            return DataUsageSummary(
                todayWifiBytes = todayWifi,
                todayMobileBytes = todayMobile,
                monthWifiBytes = monthWifi,
                monthMobileBytes = monthMobile,
                monthSavedBytes = monthSaved,
                bySourceMonthBytes = bySource,
                capStatus = capStatus,
            )
        }
    }
}

@Singleton
class DataUsageLedger @Inject constructor(
    private val dao: DataUsageDao,
    private val configStore: StreamingConfigStore,
) {
    private val writeMutex = Mutex()
    private val dateFmt = DateTimeFormatter.ISO_LOCAL_DATE

    fun observeMonthlySummary(): Flow<DataUsageSummary> {
        val monthStart = LocalDate.now().withDayOfMonth(1).format(dateFmt)
        return combine(dao.observeSince(monthStart), configStore.config) { records, config ->
            val today = LocalDate.now().format(dateFmt)
            DataUsageSummary.compute(records, today, config)
        }
    }

    suspend fun recordTransfer(
        source: UsageSource,
        bytes: Long,
        isMeteredOrMobile: Boolean,
        nowMillis: Long = System.currentTimeMillis(),
    ) {
        if (bytes <= 0L) return
        val today = LocalDate.now().format(dateFmt)
        writeMutex.withLock {
            val existing = dao.get(today, source.storageKey)
                ?: DataUsageRecordEntity(dateKey = today, source = source.storageKey)
            val updated = existing.copy(
                wifiBytes = existing.wifiBytes + if (!isMeteredOrMobile) bytes else 0L,
                mobileBytes = existing.mobileBytes + if (isMeteredOrMobile) bytes else 0L,
                updatedAtMillis = nowMillis,
            )
            dao.upsert(updated)
        }
    }

    suspend fun recordCacheSaved(
        source: UsageSource,
        bytesSaved: Long,
        nowMillis: Long = System.currentTimeMillis(),
    ) {
        if (bytesSaved <= 0L) return
        val today = LocalDate.now().format(dateFmt)
        writeMutex.withLock {
            val existing = dao.get(today, source.storageKey)
                ?: DataUsageRecordEntity(dateKey = today, source = source.storageKey)
            dao.upsert(
                existing.copy(
                    savedBytes = existing.savedBytes + bytesSaved,
                    updatedAtMillis = nowMillis,
                ),
            )
        }
    }

    suspend fun isHardCapReached(isMobile: Boolean): Boolean {
        if (!isMobile) return false
        val capMb = configStore.config.first().dataUsageHardCapMb
        if (capMb <= 0) return false
        val monthStart = LocalDate.now().withDayOfMonth(1).format(dateFmt)
        val mobileBytes = dao.listSince(monthStart).sumOf { it.mobileBytes }
        return (mobileBytes / 1_000_000L) >= capMb
    }

    suspend fun clearAll() {
        writeMutex.withLock { dao.clearAll() }
    }
}
