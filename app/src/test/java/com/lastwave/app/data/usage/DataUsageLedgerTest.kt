package com.lastwave.app.data.usage

import com.google.common.truth.Truth.assertThat
import com.lastwave.app.data.local.StreamingExpansionConfig
import com.lastwave.app.data.local.db.DataUsageRecordEntity
import org.junit.Test

class DataUsageLedgerTest {

    @Test
    fun `compute aggregates wifi mobile saved bytes and triggers thresholds`() {
        val records = listOf(
            DataUsageRecordEntity(
                dateKey = "2026-12-18",
                source = UsageSource.YTM.storageKey,
                wifiBytes = 50_000_000L,
                mobileBytes = 120_000_000L,
                savedBytes = 30_000_000L,
            ),
            DataUsageRecordEntity(
                dateKey = "2026-12-17",
                source = UsageSource.FLAC_ADDON.storageKey,
                wifiBytes = 200_000_000L,
                mobileBytes = 90_000_000L,
                savedBytes = 10_000_000L,
            ),
        )

        val okSummary = DataUsageSummary.compute(
            records = records,
            todayKey = "2026-12-18",
            config = StreamingExpansionConfig(dataUsageSoftWarningMb = 300, dataUsageHardCapMb = 500),
        )
        assertThat(okSummary.todayWifiBytes).isEqualTo(50_000_000L)
        assertThat(okSummary.todayMobileBytes).isEqualTo(120_000_000L)
        assertThat(okSummary.monthMobileBytes).isEqualTo(210_000_000L)
        assertThat(okSummary.monthSavedBytes).isEqualTo(40_000_000L)
        assertThat(okSummary.capStatus).isEqualTo(DataCapStatus.OK)

        val warnSummary = DataUsageSummary.compute(
            records = records,
            todayKey = "2026-12-18",
            config = StreamingExpansionConfig(dataUsageSoftWarningMb = 200, dataUsageHardCapMb = 500),
        )
        assertThat(warnSummary.capStatus).isEqualTo(DataCapStatus.SOFT_WARNING)

        val hardSummary = DataUsageSummary.compute(
            records = records,
            todayKey = "2026-12-18",
            config = StreamingExpansionConfig(dataUsageSoftWarningMb = 100, dataUsageHardCapMb = 200),
        )
        assertThat(hardSummary.capStatus).isEqualTo(DataCapStatus.HARD_CAP_REACHED)
    }
}
