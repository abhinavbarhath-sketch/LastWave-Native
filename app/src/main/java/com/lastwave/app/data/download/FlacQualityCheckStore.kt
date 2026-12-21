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
    val purityScore: Int? = null,
    val verdictDetail: String? = null,
    val slopeDropDb: Float? = null,
    val isFake24: Boolean = false,
    val audioMd5: String? = null,
    val acoustiQVerdict: String? = null,
    val source: String = "lastwave",
) {
    fun toVerdict(): FlacVerdict = runCatching { FlacVerdict.valueOf(verdict) }
        .getOrDefault(FlacVerdict.INCONCLUSIVE)

    fun badgeLabel(): String = when (toVerdict()) {
        FlacVerdict.VERIFIED_LOSSLESS ->
            purityScore?.let { "Verified lossless ($it%)" } ?: "Verified lossless"
        FlacVerdict.SUSPECTED_FAKE_LOSSLESS -> {
            val khz = cutoffKhz?.let { kotlin.math.round(it).toInt() } ?: 16
            val scoreSuffix = purityScore?.let { " · $it%" }.orEmpty()
            val prefix = when {
                isFake24 -> "Zero-padded 24-bit"
                acoustiQVerdict == AcoustiQVerdictKind.SUSPICIOUS.name -> "Suspect upscale"
                source == "acoustiq" -> "AcoustiQ fake"
                else -> "Fake lossless"
            }
            "$prefix (~$khz kHz$scoreSuffix)"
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
            purityScore = report.purityScore,
            verdictDetail = report.verdictDetail,
            slopeDropDb = report.slopeDropDb,
            isFake24 = report.isFake24,
            audioMd5 = report.audioMd5,
            acoustiQVerdict = report.acoustiQVerdict,
            source = "lastwave",
        )
        saveStoredCheck(report.trackKey, entry)
    }

    suspend fun saveStoredChecks(entries: Map<String, StoredFlacCheck>) {
        if (entries.isEmpty()) return
        store.edit { prefs ->
            val current = prefs[key]?.let { raw ->
                runCatching { json.decodeFromString(mapSerializer, raw) }.getOrNull()
            } ?: emptyMap()
            prefs[key] = json.encodeToString(mapSerializer, current + entries)
        }
    }

    private suspend fun saveStoredCheck(trackKey: String, entry: StoredFlacCheck) {
        store.edit { prefs ->
            val current = prefs[key]?.let { raw ->
                runCatching { json.decodeFromString(mapSerializer, raw) }.getOrNull()
            } ?: emptyMap()
            prefs[key] = json.encodeToString(mapSerializer, current + (trackKey to entry))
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
