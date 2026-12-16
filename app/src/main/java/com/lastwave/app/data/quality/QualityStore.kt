package com.lastwave.app.data.quality

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Persisted "honest quality" switches (features 1-18). One JSON blob like
 * OtherworldlyStore. Defaults favour truth (badges, anti-fraud, manifests)
 * and never spend metered data behind the user's back (deep preload off).
 */
@Serializable
data class QualityPrefs(
    /** Measure streamed hi-res and step fake tiers down (1). */
    val spectralTruthStreaming: Boolean = true,
    /** Badges show the measured codec/bitrate, not the requested tier (2). */
    val codecTruthBadges: Boolean = true,
    /** Reject a "320" rendition measuring under 240 kbps and cascade (2). */
    val antiFraud320: Boolean = true,
    /** Cap streamed tier to what Bluetooth/USB output can carry (3). */
    val outputCeiling: Boolean = true,
    /** Prefer the rendition matching the output sample rate (4). */
    val sampleRateMatch: Boolean = true,
    /** True-peak-safe loudness ceiling before the sink (5). */
    val truePeakLimiter: Boolean = true,
    /** Hedge mirror resolution: start the next source instead of waiting (6). */
    val hedgedRacing: Boolean = true,
    /** Preload 2-3 queue items on Wi-Fi/charging (7). Off = next track only. */
    val deepPreload: Boolean = false,
    /** Larger ranges + reused connections on non-YouTube CDNs (8). */
    val adaptiveRanges: Boolean = true,
    /** Per-part SHA-256 manifest for repair of partial downloads (9). */
    val partManifest: Boolean = true,
    /** Bandwidth/thermal-aware download parallelism (10). */
    val autoParallelism: Boolean = true,
    /** Collapse same-recording downloads by PCM fingerprint (11). */
    val fingerprintDedupe: Boolean = true,
    /** Wi-Fi backfill of missing tags/artwork/lyrics (14). */
    val autoHealDownloads: Boolean = true,
    /** Queue better-tier upgrades on Wi-Fi when they appear (15). */
    val upgradeRadar: Boolean = true,
    /** Honour per-playlist quality ceilings/floors (18). */
    val playlistPolicy: Boolean = true,
    /** Lossless Lock: never silently fall back below CD quality in the resolver (Sharpest #4). */
    val losslessLock: Boolean = false,
    /** Verify racing sources and play the best measured one, not the first (Sharpest #1). */
    val verificationAuction: Boolean = true,
    /** `playlistId -> PlaylistQualityPolicy` encoded by [DownloadTruth]. */
    val playlistPoliciesJson: String = "",
) {
    fun playlistPolicies(): Map<String, PlaylistQualityPolicy> =
        DownloadTruth.decodePlaylistPolicies(playlistPoliciesJson)

    fun policyFor(playlistId: String?): PlaylistQualityPolicy? =
        if (!playlistPolicy || playlistId.isNullOrBlank()) null else playlistPolicies()[playlistId]
}

internal val Context.qualityDataStore: DataStore<Preferences> by preferencesDataStore(name = "quality_prefs")

class QualityStore(private val context: Context) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val store get() = context.applicationContext.qualityDataStore
    private val key = stringPreferencesKey("prefs_json")

    val prefs: Flow<QualityPrefs> = store.data.catch { emit(emptyPreferences()) }.map { p ->
        p[key]?.let { runCatching { json.decodeFromString(QualityPrefs.serializer(), it) }.getOrNull() }
            ?: QualityPrefs()
    }

    suspend fun update(transform: (QualityPrefs) -> QualityPrefs) {
        val next = transform(prefs.first())
        store.edit { it[key] = json.encodeToString(QualityPrefs.serializer(), next) }
    }

    suspend fun current(): QualityPrefs = prefs.first()
}

/**
 * Synchronous snapshot for hot paths (player tier choice, download ranges)
 * that cannot suspend to read DataStore. Started once from
 * `LastWaveApplication`; defaults apply until the first emission lands.
 */
object QualityRuntime {
    @Volatile
    var current: QualityPrefs = QualityPrefs()
        private set

    fun start(scope: CoroutineScope, store: QualityStore) {
        scope.launch(Dispatchers.IO) {
            store.prefs.collect { current = it }
        }
    }

}
