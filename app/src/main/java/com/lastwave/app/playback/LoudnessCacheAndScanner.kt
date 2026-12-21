package com.lastwave.app.playback

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.lastwave.app.data.local.db.DownloadedTrackEntity
import java.io.File
import java.nio.ByteOrder
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

internal val Context.loudnessCacheDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "loudness_scan_cache_prefs",
)

@Serializable
data class CachedLoudness(
    val integratedLufs: Float,
    val truePeakLinear: Float,
    val scannedAtMs: Long,
    /** Measured dynamic-range estimate from the same decode (Sharpest #5); null = unscanned/unmeasured. */
    val drDb: Int? = null,
    val crestDb: Float? = null,
)

/**
 * Offline integrated-LUFS & peak cache for downloaded files that lack embedded
 * ReplayGain / R128 metadata, preventing initial playback volume jumps.
 */
object LoudnessCacheStore {
    private val KEY_MAP = stringPreferencesKey("loudness_cache_json")
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val serializer = MapSerializer(String.serializer(), CachedLoudness.serializer())

    fun cacheKey(trackKey: String, fileSizeBytes: Long): String =
        "${trackKey.lowercase()}|$fileSizeBytes"

    fun decode(raw: String?): Map<String, CachedLoudness> =
        raw?.takeIf { it.isNotBlank() }?.let {
            runCatching { json.decodeFromString(serializer, it) }.getOrNull()
        } ?: emptyMap()

    fun encode(map: Map<String, CachedLoudness>): String = json.encodeToString(serializer, map)

    fun entriesFlow(context: Context): Flow<Map<String, CachedLoudness>> =
        context.applicationContext.loudnessCacheDataStore.data
            .catch { emit(emptyPreferences()) }
            .map { decode(it[KEY_MAP]) }
            .distinctUntilChanged()

    suspend fun getAll(context: Context): Map<String, CachedLoudness> =
        decode(
            context.applicationContext.loudnessCacheDataStore.data
                .catch { emit(emptyPreferences()) }
                .first()[KEY_MAP],
        )

    suspend fun put(context: Context, key: String, entry: CachedLoudness) {
        runCatching {
            context.applicationContext.loudnessCacheDataStore.edit { prefs ->
                val map = decode(prefs[KEY_MAP]).toMutableMap()
                if (map.size > 2000) {
                    val oldest = map.entries.sortedBy { it.value.scannedAtMs }.take(400).map { it.key }
                    oldest.forEach { map.remove(it) }
                }
                map[key] = entry
                prefs[KEY_MAP] = encode(map)
            }
        }
    }
}

/**
 * Sequential low-overhead MediaExtractor + MediaCodec loudness scanner backed
 * by [LoudnessMeter] (BS.1770 K-weighted R128 gating).
 */
object OfflineLoudnessScanner {
    suspend fun scanMissingDownloads(
        context: Context,
        tracks: List<DownloadedTrackEntity>,
        onProgress: (scanned: Int, total: Int) -> Unit = { _, _ -> },
    ): Int {
        val existing = LoudnessCacheStore.getAll(context)
        val pending = tracks.filter { t ->
            LoudnessCacheStore.cacheKey(t.trackKey, t.fileSizeBytes) !in existing
        }
        var scannedCount = 0
        pending.forEachIndexed { idx, track ->
            onProgress(idx, pending.size)
            val target = track.mediaStoreUri?.takeIf(String::isNotBlank) ?: track.filePath
            val measured = measureFile(context, target)
            if (measured != null) {
                val (lufs, peak, dr) = measured
                LoudnessCacheStore.put(
                    context,
                    LoudnessCacheStore.cacheKey(track.trackKey, track.fileSizeBytes),
                    CachedLoudness(
                        lufs, peak, System.currentTimeMillis(),
                        drDb = dr?.drEstimateDb, crestDb = dr?.crestDb?.toFloat(),
                    ),
                )
                scannedCount++
            }
        }
        onProgress(pending.size, pending.size)
        return scannedCount
    }

    private fun measureFile(context: Context, targetUrl: String): Triple<Float, Float, com.lastwave.app.data.quality.DrResult?>? {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        return try {
            if (targetUrl.startsWith("content://")) {
                extractor.setDataSource(context, Uri.parse(targetUrl), null)
            } else {
                val path = targetUrl.removePrefix("file://")
                if (!File(path).isFile) return null
                extractor.setDataSource(path)
            }
            var audioTrack = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                if (fmt.getString(MediaFormat.KEY_MIME).orEmpty().startsWith("audio/")) {
                    audioTrack = i
                    format = fmt
                    break
                }
            }
            if (audioTrack < 0 || format == null) return null
            val mime = format.getString(MediaFormat.KEY_MIME) ?: return null
            val sampleRate = if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) format.getInteger(MediaFormat.KEY_SAMPLE_RATE) else 44_100
            val channels = (if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) format.getInteger(MediaFormat.KEY_CHANNEL_COUNT) else 2).coerceIn(1, 2)
            extractor.selectTrack(audioTrack)
            val dec = MediaCodec.createDecoderByType(mime).apply {
                configure(format, null, null, 0)
                start()
            }
            codec = dec
            val meter = LoudnessMeter()
            val info = MediaCodec.BufferInfo()
            val floatScratch = FloatArray(16_384)
            var truePeak = 0f
            var eos = false
            var steps = 0
            // Cap decode frames (~45s of audio) per file to stay fast on big albums while covering chorus/verse energy.
            val maxFrames = sampleRate * 45
            var totalFrames = 0
            // Mono copy for the DR estimate: collect during the same single decode.
            val drSamples = FloatArray(maxFrames)
            var drCount = 0
            while (totalFrames < maxFrames && steps++ < 4_000) {
                if (!eos) {
                    val inIdx = dec.dequeueInputBuffer(3_000L)
                    if (inIdx >= 0) {
                        val inBuf = dec.getInputBuffer(inIdx)
                        if (inBuf != null) {
                            val read = extractor.readSampleData(inBuf, 0)
                            if (read < 0) {
                                dec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                eos = true
                            } else {
                                dec.queueInputBuffer(inIdx, 0, read, extractor.sampleTime, 0)
                                extractor.advance()
                            }
                        }
                    }
                }
                val outIdx = dec.dequeueOutputBuffer(info, 3_000L)
                if (outIdx >= 0) {
                    val outBuf = dec.getOutputBuffer(outIdx)
                    if (outBuf != null && info.size > 0) {
                        outBuf.position(info.offset)
                        outBuf.limit(info.offset + info.size)
                        val shorts = outBuf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                        while (shorts.hasRemaining()) {
                            var count = 0
                            while (shorts.hasRemaining() && count < floatScratch.size) {
                                floatScratch[count++] = shorts.get() / 32768f
                            }
                            val frames = count / channels
                            if (frames > 0) {
                                // Oversampled true peak per channel (feature 5):
                                // sample peaks under-read what the DAC will see.
                                for (ch in 0 until channels) {
                                    val mono = FloatArray(frames) { floatScratch[it * channels + ch] }
                                    val tp = com.lastwave.app.data.quality.TruePeak.estimateTruePeakLinear(mono)
                                    if (tp > truePeak) truePeak = tp
                                }
                                val fb = java.nio.FloatBuffer.wrap(floatScratch, 0, frames * channels)
                                meter.measure(fb, channels, sampleRate)
                                for (f in 0 until frames) {
                                    if (drCount >= drSamples.size) break
                                    var mono = 0f
                                    for (ch in 0 until channels) mono += floatScratch[f * channels + ch]
                                    drSamples[drCount++] = mono / channels
                                }
                                totalFrames += frames
                            }
                        }
                    }
                    dec.releaseOutputBuffer(outIdx, false)
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                }
            }
            val lufs = meter.integratedLufs ?: return null
            val dr = if (drCount >= 4096) {
                com.lastwave.app.data.quality.DynamicRange.analyze(drSamples.copyOf(drCount), sampleRate)
            } else null
            Triple(lufs, truePeak.coerceIn(0.001f, 2.0f), dr)
        } catch (_: Exception) {
            null
        } finally {
            runCatching { codec?.stop(); codec?.release() }
            runCatching { extractor.release() }
        }
    }
}
