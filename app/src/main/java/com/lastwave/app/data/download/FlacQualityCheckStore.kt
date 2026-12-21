package com.lastwave.app.data.download

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
data class StoredFlacCheck(
    val verdict: String,
    val cutoffKhz: Float? = null,
    val sampleRateHz: Int = 0,
    val bitsPerSample: Int = 0,
    val hasValidStreamInfo: Boolean = false,
    val hasMd5: Boolean = false,
    val fileSha256: String = "",
    val checkedAtMillis: Long = 0L,
    val redownloadAttemptedForHash: String? = null,
) {
    fun toVerdict(): FlacVerdict = runCatching { FlacVerdict.valueOf(verdict) }
        .getOrDefault(FlacVerdict.INCONCLUSIVE)

    fun badgeLabel(): String = when (toVerdict()) {
        FlacVerdict.VERIFIED_LOSSLESS -> "Verified lossless"
        FlacVerdict.SUSPECTED_FAKE_LOSSLESS -> {
            val khz = cutoffKhz?.let { kotlin.math.round(it).toInt() } ?: 16
            "Suspected fake lossless (~$khz kHz cutoff)"
        }
        FlacVerdict.INCONCLUSIVE -> "Inconclusive"
    }
}

internal val Context.flacQualityCheckDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "flac_quality_checks",
)

@Singleton
class FlacQualityCheckStore @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val mapSerializer = MapSerializer(String.serializer(), StoredFlacCheck.serializer())
    private val key = stringPreferencesKey("flac_checks_json")
    private val store get() = context.applicationContext.flacQualityCheckDataStore

    val checks: Flow<Map<String, StoredFlacCheck>> = store.data
        .catch { emit(emptyPreferences()) }
        .map { prefs ->
            prefs[key]?.let { raw ->
                runCatching { json.decodeFromString(mapSerializer, raw) }.getOrNull()
            } ?: emptyMap()
        }

    suspend fun getCheck(trackKey: String): StoredFlacCheck? = checks.first()[trackKey]

    suspend fun saveReport(report: FlacQualityReport, previousRedownloadHash: String? = null) {
        val entry = StoredFlacCheck(
            verdict = report.verdict.name,
            cutoffKhz = report.cutoffKhz,
            sampleRateHz = report.sampleRateHz,
            bitsPerSample = report.bitsPerSample,
            hasValidStreamInfo = report.hasValidStreamInfo,
            hasMd5 = report.hasMd5,
            fileSha256 = report.fileSha256,
            checkedAtMillis = report.checkedAtMillis,
            redownloadAttemptedForHash = previousRedownloadHash,
        )
        store.edit { prefs ->
            val current = prefs[key]?.let { raw ->
                runCatching { json.decodeFromString(mapSerializer, raw) }.getOrNull()
            } ?: emptyMap()
            prefs[key] = json.encodeToString(mapSerializer, current + (report.trackKey to entry))
        }
    }

    suspend fun markRedownloadAttempt(trackKey: String, previousHash: String) {
        store.edit { prefs ->
            val current = prefs[key]?.let { raw ->
                runCatching { json.decodeFromString(mapSerializer, raw) }.getOrNull()
            } ?: emptyMap()
            val existing = current[trackKey] ?: return@edit
            val updated = existing.copy(redownloadAttemptedForHash = previousHash)
            prefs[key] = json.encodeToString(mapSerializer, current + (trackKey to updated))
        }
    }
}

object RedownloadLoopGuard {
    /**
     * Returns true if the newly downloaded file has the exact same SHA-256 hash
     * (or identical fake-lossless cutoff when hash is unavailable) as the previous
     * suspicious file, meaning the configured source only provides the same file.
     */
    fun isSameSourceFileAfterRedownload(
        previousHash: String?,
        previousCutoffKhz: Float?,
        newReport: FlacQualityReport,
    ): Boolean {
        if (!previousHash.isNullOrBlank() && newReport.fileSha256.isNotBlank()) {
            return previousHash == newReport.fileSha256
        }
        return previousCutoffKhz != null &&
            newReport.verdict == FlacVerdict.SUSPECTED_FAKE_LOSSLESS &&
            newReport.cutoffKhz != null &&
            kotlin.math.abs(previousCutoffKhz - newReport.cutoffKhz) < 0.5f
    }
}
