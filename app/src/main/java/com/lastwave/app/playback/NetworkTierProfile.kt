package com.lastwave.app.playback

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.lastwave.app.data.local.RoamingPolicy
import com.lastwave.app.data.local.StreamingExpansionConfig
import com.lastwave.app.data.lossless.LosslessMusicApi

enum class NetworkTier {
    OFFLINE,
    WIFI,
    FIVE_G,
    FOUR_G,
    METERED_HOTSPOT,
    ROAMING,
}

data class NetworkTierDecision(
    val tier: NetworkTier,
    val qualityTier: Int,
    val cachedOnly: Boolean,
    val isMetered: Boolean,
)

object NetworkTierClassifier {

    /**
     * Classifies the active network via [NetworkCapabilities] without deprecated
     * NetworkInfo APIs or READ_PHONE_STATE permissions.
     */
    fun detectTier(context: Context): NetworkTier {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return NetworkTier.OFFLINE
        val network = cm.activeNetwork ?: return NetworkTier.OFFLINE
        val caps = cm.getNetworkCapabilities(network) ?: return NetworkTier.OFFLINE
        return classifyCapabilities(
            hasInternet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET),
            isWifiOrEthernet = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET),
            isCellular = caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR),
            isNotMetered = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED),
            isNotRoaming = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_ROAMING),
            downstreamKbps = caps.linkDownstreamBandwidthKbps,
        )
    }

    internal fun classifyCapabilities(
        hasInternet: Boolean,
        isWifiOrEthernet: Boolean,
        isCellular: Boolean,
        isNotMetered: Boolean,
        isNotRoaming: Boolean,
        downstreamKbps: Int,
    ): NetworkTier {
        if (!hasInternet) return NetworkTier.OFFLINE
        if (!isNotRoaming && isCellular) return NetworkTier.ROAMING
        if (isWifiOrEthernet) {
            return if (isNotMetered) NetworkTier.WIFI else NetworkTier.METERED_HOTSPOT
        }
        if (isCellular) {
            return if (downstreamKbps >= FIVE_G_THRESHOLD_KBPS) NetworkTier.FIVE_G else NetworkTier.FOUR_G
        }
        return if (isNotMetered) NetworkTier.WIFI else NetworkTier.METERED_HOTSPOT
    }

    fun resolveDecision(
        tier: NetworkTier,
        config: StreamingExpansionConfig,
        fallbackWifiQuality: Int,
        fallbackCellularQuality: Int,
    ): NetworkTierDecision {
        val isMetered = tier != NetworkTier.WIFI
        if (!config.networkTierProfilesEnabled) {
            val baseTier = if (tier == NetworkTier.WIFI) fallbackWifiQuality else fallbackCellularQuality
            return NetworkTierDecision(
                tier = tier,
                qualityTier = baseTier,
                cachedOnly = tier == NetworkTier.OFFLINE,
                isMetered = isMetered,
            )
        }
        return when (tier) {
            NetworkTier.OFFLINE -> NetworkTierDecision(
                tier = tier,
                qualityTier = LosslessMusicApi.QUALITY_DATA_SAVER,
                cachedOnly = true,
                isMetered = false,
            )
            NetworkTier.WIFI -> NetworkTierDecision(
                tier = tier,
                qualityTier = config.wifiQualityTier,
                cachedOnly = false,
                isMetered = false,
            )
            NetworkTier.FIVE_G -> NetworkTierDecision(
                tier = tier,
                qualityTier = config.fiveGQualityTier,
                cachedOnly = false,
                isMetered = true,
            )
            NetworkTier.FOUR_G -> NetworkTierDecision(
                tier = tier,
                qualityTier = config.fourGQualityTier,
                cachedOnly = false,
                isMetered = true,
            )
            NetworkTier.METERED_HOTSPOT -> NetworkTierDecision(
                tier = tier,
                qualityTier = config.hotspotQualityTier,
                cachedOnly = false,
                isMetered = true,
            )
            NetworkTier.ROAMING -> when (config.roamingPolicy) {
                RoamingPolicy.CACHED_ONLY -> NetworkTierDecision(
                    tier = tier,
                    qualityTier = LosslessMusicApi.QUALITY_DATA_SAVER,
                    cachedOnly = true,
                    isMetered = true,
                )
                RoamingPolicy.DATA_SAVER_ONLY -> NetworkTierDecision(
                    tier = tier,
                    qualityTier = LosslessMusicApi.QUALITY_DATA_SAVER,
                    cachedOnly = false,
                    isMetered = true,
                )
                RoamingPolicy.ALLOW_NORMAL -> NetworkTierDecision(
                    tier = tier,
                    qualityTier = config.fourGQualityTier,
                    cachedOnly = false,
                    isMetered = true,
                )
            }
        }
    }

    private const val FIVE_G_THRESHOLD_KBPS = 80_000
}
