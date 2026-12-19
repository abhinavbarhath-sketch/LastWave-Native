package com.lastwave.app.playback

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.lastwave.app.data.local.DohProvider
import com.lastwave.app.data.local.ProxyProtocol
import com.lastwave.app.data.local.StreamingExpansionConfig
import com.lastwave.app.data.local.WaterfallSource
import com.lastwave.app.data.lossless.LosslessMusicApi
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import okhttp3.Credentials
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.security.KeyStore
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.min
import kotlin.random.Random

/**
 * Pure hysteresis state machine for Anti-Stall Dynamic Stepping.
 * Prevents flapping between lossless and lossy tiers by requiring sustained
 * starvation ([starveWindowMs]) before stepping down and sustained headroom
 * ([recoveryWindowMs]) before stepping back up.
 */
internal class AntiStallHysteresis(
    private val starveWindowMs: Long = 8_000L,
    private val recoveryWindowMs: Long = 20_000L,
    private val emaAlpha: Double = 0.25,
) {
    data class State(
        val currentTier: Int,
        val maxAllowedTier: Int,
        val emaThroughputKbps: Double = 0.0,
        val starvedSinceMs: Long? = null,
        val recoveredSinceMs: Long? = null,
        val stepDownCount: Int = 0,
    )

    fun onThroughputSample(
        state: State,
        sampleKbps: Double,
        requiredBitrateKbps: Double,
        nowMillis: Long,
    ): State {
        val nextEma = if (state.emaThroughputKbps <= 0.0) {
            sampleKbps
        } else {
            emaAlpha * sampleKbps + (1.0 - emaAlpha) * state.emaThroughputKbps
        }

        // Starved when EMA drops below 90% of required bitrate
        if (nextEma < requiredBitrateKbps * 0.90) {
            val starveStart = state.starvedSinceMs ?: nowMillis
            val elapsed = nowMillis - starveStart
            if (elapsed >= starveWindowMs) {
                val stepped = StreamingQualityPolicy.stepDown(state.currentTier)
                if (stepped != null && stepped != state.currentTier) {
                    return state.copy(
                        currentTier = stepped,
                        emaThroughputKbps = nextEma,
                        starvedSinceMs = null,
                        recoveredSinceMs = null,
                        stepDownCount = state.stepDownCount + 1,
                    )
                }
            }
            return state.copy(
                emaThroughputKbps = nextEma,
                starvedSinceMs = starveStart,
                recoveredSinceMs = null,
            )
        }

        // Headroom available: require 1.5x required bitrate to step back up
        if (state.currentTier != state.maxAllowedTier && nextEma >= requiredBitrateKbps * 1.5) {
            val recStart = state.recoveredSinceMs ?: nowMillis
            val elapsed = nowMillis - recStart
            if (elapsed >= recoveryWindowMs) {
                return state.copy(
                    currentTier = state.maxAllowedTier,
                    emaThroughputKbps = nextEma,
                    starvedSinceMs = null,
                    recoveredSinceMs = null,
                )
            }
            return state.copy(
                emaThroughputKbps = nextEma,
                starvedSinceMs = null,
                recoveredSinceMs = recStart,
            )
        }

        return state.copy(
            emaThroughputKbps = nextEma,
            starvedSinceMs = null,
            recoveredSinceMs = null,
        )
    }
}

/**
 * Pure composition of the opt-in quality caps (network tier, audio-route
 * ceiling, anti-stall tier) over a base tier. Each cap only lowers (never
 * raises), and a null cap means that feature is off. Kept separate from
 * MusicPlayer so the composition itself is unit-testable.
 */
internal object ExpansionQualityCaps {
    fun apply(
        baseTier: Int,
        networkTierCap: Int?,
        routeCeiling: Int?,
        antiStallTier: Int?,
    ): Int {
        var capped = baseTier
        networkTierCap?.let { capped = StreamingQualityPolicy.capTo(capped, it) }
        routeCeiling?.let { capped = StreamingQualityPolicy.capTo(capped, it) }
        antiStallTier?.let { capped = StreamingQualityPolicy.capTo(capped, it) }
        return capped
    }
}

enum class AudioRouteKind {
    SPEAKER,
    BLUETOOTH_SBC,
    BLUETOOTH_HD,
    WIRED_HEADSET,
    USB_DAC,
}

data class WaterfallAttemptResult(
    val selectedSource: WaterfallSource,
    val fellBackFrom: WaterfallSource? = null,
    val fallbackReason: String? = null,
)

data class NetworkDiagnosticsSnapshot(
    val trackTitle: String = "",
    val throughputEmaKbps: Int = 0,
    val bufferAheadMs: Long = 0L,
    val cacheHitBytes: Long = 0L,
    val networkBytes: Long = 0L,
    val hostLatencyMs: Long = 0L,
    val activeSource: WaterfallSource = WaterfallSource.YOUTUBE_OPUS,
    val fellBackFrom: WaterfallSource? = null,
    val recentRetryCount: Int = 0,
    val lastError: String? = null,
    val activeRoute: AudioRouteKind = AudioRouteKind.SPEAKER,
    val networkTier: NetworkTier = NetworkTier.WIFI,
) {
    val cacheHitRatioPercent: Int
        get() {
            val total = cacheHitBytes + networkBytes
            return if (total <= 0L) 0 else ((cacheHitBytes * 100L) / total).toInt().coerceIn(0, 100)
        }
}

/**
 * Stores optional HTTP/SOCKS5 proxy credentials encrypted via Android Keystore AES-GCM
 * so secrets are never written as plaintext in DataStore/SharedPreferences.
 */
@Singleton
class ProxyCredentialStore @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val prefs by lazy {
        context.getSharedPreferences("lw_proxy_creds", Context.MODE_PRIVATE)
    }

    fun saveCredentials(username: String, password: String) {
        if (username.isBlank() && password.isBlank()) {
            prefs.edit().clear().apply()
            return
        }
        val payload = "$username\n$password".toByteArray(Charsets.UTF_8)
        val encrypted = encrypt(payload) ?: return
        prefs.edit()
            .putString(KEY_IV, Base64.encodeToString(encrypted.first, Base64.NO_WRAP))
            .putString(KEY_CT, Base64.encodeToString(encrypted.second, Base64.NO_WRAP))
            .apply()
    }

    fun loadCredentials(): Pair<String, String>? {
        val ivB64 = prefs.getString(KEY_IV, null) ?: return null
        val ctB64 = prefs.getString(KEY_CT, null) ?: return null
        val iv = runCatching { Base64.decode(ivB64, Base64.NO_WRAP) }.getOrNull() ?: return null
        val ct = runCatching { Base64.decode(ctB64, Base64.NO_WRAP) }.getOrNull() ?: return null
        val plain = decrypt(iv, ct) ?: return null
        val parts = String(plain, Charsets.UTF_8).split('\n', limit = 2)
        return if (parts.size == 2) parts[0] to parts[1] else null
    }

    private fun getOrCreateKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build(),
        )
        return gen.generateKey()
    }

    private fun encrypt(plain: ByteArray): Pair<ByteArray, ByteArray>? = runCatching {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        cipher.iv to cipher.doFinal(plain)
    }.getOrNull()

    private fun decrypt(iv: ByteArray, ct: ByteArray): ByteArray? = runCatching {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
        cipher.doFinal(ct)
    }.getOrNull()

    companion object {
        private const val KEY_ALIAS = "lastwave_proxy_aes_key"
        private const val KEY_IV = "iv"
        private const val KEY_CT = "ct"
    }
}

@Singleton
class NetworkResilienceEngine @Inject constructor(
    @ApplicationContext private val context: Context,
    private val proxyCredentialStore: ProxyCredentialStore,
) {
    private val _diagnostics = MutableStateFlow(NetworkDiagnosticsSnapshot())
    val diagnostics: StateFlow<NetworkDiagnosticsSnapshot> = _diagnostics.asStateFlow()

    /**
     * Resolves the max quality tier for the active audio output route.
     * Respects the Bit-Perfect Purity Invariant: when [isBitPerfectActive] is true
     * and [config.routeQualityCeilingEnabled] is false, no ceiling is imposed.
     */
    fun resolveRouteCeiling(
        route: AudioRouteKind,
        config: StreamingExpansionConfig,
        isBitPerfectActive: Boolean,
    ): Int {
        if (isBitPerfectActive && !config.routeQualityCeilingEnabled) {
            return LosslessMusicApi.QUALITY_MAX_HI_RES
        }
        if (!config.routeQualityCeilingEnabled) {
            return LosslessMusicApi.QUALITY_MAX_HI_RES
        }
        return when (route) {
            AudioRouteKind.SPEAKER -> config.speakerMaxTier
            AudioRouteKind.BLUETOOTH_SBC -> config.bluetoothSbcMaxTier
            AudioRouteKind.BLUETOOTH_HD -> config.bluetoothHdMaxTier
            AudioRouteKind.WIRED_HEADSET -> config.wiredHeadsetMaxTier
            AudioRouteKind.USB_DAC -> config.usbDacMaxTier
        }
    }

    fun detectActiveRoute(): AudioRouteKind {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            ?: return AudioRouteKind.SPEAKER
        val devices = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        for (d in devices) {
            when (d.type) {
                AudioDeviceInfo.TYPE_USB_DEVICE,
                AudioDeviceInfo.TYPE_USB_HEADSET,
                AudioDeviceInfo.TYPE_USB_ACCESSORY -> return AudioRouteKind.USB_DAC
                AudioDeviceInfo.TYPE_WIRED_HEADSET,
                AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
                AudioDeviceInfo.TYPE_LINE_ANALOG,
                AudioDeviceInfo.TYPE_LINE_DIGITAL -> return AudioRouteKind.WIRED_HEADSET
                AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> {
                    val highRes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        d.sampleRates.any { it >= 88_200 }
                    } else {
                        false
                    }
                    return if (highRes) AudioRouteKind.BLUETOOTH_HD else AudioRouteKind.BLUETOOTH_SBC
                }
            }
        }
        return AudioRouteKind.SPEAKER
    }

    /**
     * Executes the configured Lossless Source Waterfall in priority order,
     * returning the first successful source and recording any fallback.
     */
    suspend fun <T> executeWaterfall(
        order: List<WaterfallSource>,
        resolver: suspend (WaterfallSource) -> T?,
    ): Pair<T?, WaterfallAttemptResult> {
        var firstAttempted: WaterfallSource? = null
        var lastReason: String? = null
        for (source in order) {
            if (firstAttempted == null) firstAttempted = source
            val result = runCatching { resolver(source) }
            val value = result.getOrNull()
            if (value != null) {
                val fellBackFrom = if (source != firstAttempted) firstAttempted else null
                val attempt = WaterfallAttemptResult(
                    selectedSource = source,
                    fellBackFrom = fellBackFrom,
                    fallbackReason = if (fellBackFrom != null) lastReason else null,
                )
                _diagnostics.update {
                    it.copy(
                        activeSource = source,
                        fellBackFrom = fellBackFrom,
                        lastError = attempt.fallbackReason,
                    )
                }
                return value to attempt
            }
            lastReason = result.exceptionOrNull()?.message ?: "Unavailable"
        }
        return null to WaterfallAttemptResult(
            selectedSource = order.lastOrNull() ?: WaterfallSource.YOUTUBE_OPUS,
            fellBackFrom = firstAttempted,
            fallbackReason = lastReason,
        )
    }

    /** Computes capped jittered exponential backoff delay in milliseconds. */
    fun computeBackoffMs(attemptIndex: Int, baseMs: Long = 500L, maxMs: Long = 12_000L): Long {
        val exp = min(maxMs, baseMs * (1L shl attemptIndex.coerceIn(0, 6)))
        val jitter = Random.nextLong(0L, (exp / 4L).coerceAtLeast(1L))
        return exp + jitter
    }

    /** Builds a dedicated OkHttpClient honoring opt-in proxy, DoH, and timeouts. */
    fun buildConfiguredOkHttpClient(
        baseClient: OkHttpClient,
        config: StreamingExpansionConfig,
    ): OkHttpClient {
        val builder = baseClient.newBuilder()
            .connectTimeout(config.connectTimeoutSec.toLong(), TimeUnit.SECONDS)
            .readTimeout(config.readTimeoutSec.toLong(), TimeUnit.SECONDS)

        if (config.proxyEnabled && config.proxyHost.isNotBlank()) {
            val sanitizedHost = config.proxyHost.trim()
            if (!sanitizedHost.contains("..") && !sanitizedHost.contains('/')) {
                val type = when (config.proxyType) {
                    ProxyProtocol.HTTP -> Proxy.Type.HTTP
                    ProxyProtocol.SOCKS5 -> Proxy.Type.SOCKS
                }
                builder.proxy(Proxy(type, InetSocketAddress(sanitizedHost, config.proxyPort)))
                val creds = proxyCredentialStore.loadCredentials()
                if (creds != null && creds.first.isNotBlank()) {
                    builder.proxyAuthenticator { _, response ->
                        val credential = Credentials.basic(creds.first, creds.second)
                        response.request.newBuilder()
                            .header("Proxy-Authorization", credential)
                            .build()
                    }
                }
            }
        }

        val dohEndpoint = when (config.dohProvider) {
            DohProvider.SYSTEM -> null
            DohProvider.CLOUDFLARE -> "https://cloudflare-dns.com/dns-query"
            DohProvider.GOOGLE -> "https://dns.google/dns-query"
            DohProvider.QUAD9 -> "https://dns.quad9.net/dns-query"
            DohProvider.CUSTOM -> config.customDohUrl.trim()
                .takeIf { it.startsWith("https://") && it.toHttpUrlOrNull() != null }
        }
        if (dohEndpoint != null) {
            // baseClient keeps system DNS for the DoH endpoint itself, preventing
            // a resolution loop through the DoH resolver being configured.
            builder.dns(DohDns(dohEndpoint, baseClient))
        }
        return builder.build()
    }

    fun updateDiagnostics(transform: (NetworkDiagnosticsSnapshot) -> NetworkDiagnosticsSnapshot) {
        _diagnostics.update(transform)
    }

    /**
     * RFC 8484 JSON-api DoH resolver. Queries A and AAAA, merges the answers
     * with system results (system first), and falls back to system DNS for any
     * provider/network failure. The endpoint itself is resolved by [client],
     * which uses system DNS, so no lookup loop is possible.
     */
    private class DohDns(
        private val endpoint: String,
        private val client: OkHttpClient,
    ) : Dns {
        // OkHttp consults Dns on (pooled) connects; without a cache every
        // connection would cost two HTTPS round trips to the DoH provider.
        private val cache = ConcurrentHashMap<String, Pair<Long, List<InetAddress>>>()

        override fun lookup(hostname: String): List<InetAddress> {
            val now = System.currentTimeMillis()
            cache[hostname]?.takeIf { now - it.first < CACHE_TTL_MS }?.let { return it.second }
            val system = runCatching { Dns.SYSTEM.lookup(hostname) }.getOrDefault(emptyList())
            val baseUrl = endpoint.toHttpUrlOrNull() ?: return system
            val resolved = LinkedHashSet<InetAddress>()
            for (type in arrayOf("A", "AAAA")) {
                val url = baseUrl.newBuilder()
                    .addQueryParameter("name", hostname)
                    .addQueryParameter("type", type)
                    .build()
                val request = Request.Builder().url(url).header("Accept", "application/dns-json").build()
                val json = runCatching {
                    client.newCall(request).execute().use { response ->
                        if (response.isSuccessful) response.body?.string() else null
                    }
                }.getOrNull() ?: continue
                resolved += parseDohJsonAnswers(json)
            }
            val merged = (system + resolved).distinct()
            if (merged.isNotEmpty()) cache[hostname] = now to merged
            return merged
        }

        private companion object {
            const val CACHE_TTL_MS = 60_000L
        }
    }
}

/** Parses RFC 8484 JSON answers ("data" holds the literal IP; AAAA may be [ipv6]). */
internal fun parseDohJsonAnswers(json: String): List<InetAddress> {
    val answers = runCatching { JSONObject(json).optJSONArray("Answer") }.getOrNull() ?: return emptyList()
    val resolved = LinkedHashSet<InetAddress>()
    for (index in 0 until answers.length()) {
        val data = answers.optJSONObject(index)?.optString("data")?.trim().orEmpty()
        val literal = data.trim('[', ']')
        if (literal.isBlank()) continue
        runCatching { InetAddress.getByName(literal) }.getOrNull()?.let { resolved += it }
    }
    return resolved.toList()
}
