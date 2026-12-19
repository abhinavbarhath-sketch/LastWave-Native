package com.lastwave.app.data.usage

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.lastwave.app.data.local.StreamingConfigStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Single write bridge for the data-usage ledger. Downloaded bytes are recorded
 * on the real download path so the per-source ledger and hard cap have data.
 * Metered state is read from the active network, never from a stale preference.
 */
@Singleton
class DataUsageRecorder @Inject constructor(
    @ApplicationContext private val context: Context,
    private val ledger: DataUsageLedger,
    private val configStore: StreamingConfigStore,
) {
    suspend fun recordDownloadedBytes(
        bytes: Long,
        source: UsageSource = UsageSource.FLAC_ADDON,
    ) {
        if (bytes <= 0L) return
        // A zero cap means the user has not opted into accounting; keep the
        // ledger empty rather than writing rows nobody asked for.
        if (!accountingEnabled()) return
        ledger.recordTransfer(source, bytes, isMeteredOrMobile = isMeteredNetwork())
    }

    suspend fun recordCacheSaved(source: UsageSource, bytesSaved: Long) {
        if (bytesSaved <= 0L) return
        if (!accountingEnabled()) return
        ledger.recordCacheSaved(source, bytesSaved)
    }

    private suspend fun accountingEnabled(): Boolean {
        val config = configStore.config.first()
        return config.dataUsageHardCapMb > 0 || config.dataUsageSoftWarningMb > 0
    }

    private fun isMeteredNetwork(): Boolean {
        val manager = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val network = manager.activeNetwork ?: return false
        val capabilities = manager.getNetworkCapabilities(network) ?: return false
        return !capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }
}
