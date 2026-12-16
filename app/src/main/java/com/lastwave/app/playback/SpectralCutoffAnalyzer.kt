package com.lastwave.app.playback

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.io.File
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.sqrt

data class SpectralCutoffReport(
    val midBandDb: Float,
    val high16kDb: Float,
    val ultra20kDb: Float,
    val estimatedCutoffHz: Int,
    val isLikelyUpsampledTranscode: Boolean,
    /** Measured effective depth of the decoded probe; null = unmeasured/silence. */
    val effectiveBits: Int? = null,
)

/**
 * Pure Goertzel energy-band verifier + MediaCodec sampler for detecting
 * upsampled lossy transcodes (e.g., 128 kbps MP3 re-encoded into a 44.1/48 kHz FLAC).
 */
object SpectralCutoffAnalyzer {

    private val REF_FREQS = doubleArrayOf(1500.0, 3000.0, 5000.0, 7500.0)
    private val BAND_16K_FREQS = doubleArrayOf(15200.0, 16200.0, 17400.0)
    private val BAND_20K_FREQS = doubleArrayOf(19200.0, 20300.0, 21200.0)

    /**
     * Evaluates a mono Float32 PCM buffer (`[-1, 1]`) for brick-wall ultrasonic
     * shelving characteristic of lossy transcodes.
     */
    fun analyzeMonoPcm(samples: FloatArray, sampleRateHz: Int): SpectralCutoffReport? {
        if (samples.size < 1024 || sampleRateHz < 44_100) return null
        val midDb = averageBandDb(samples, sampleRateHz, REF_FREQS)
        val high16Db = averageBandDb(samples, sampleRateHz, BAND_16K_FREQS)
        val ultra20Db = averageBandDb(samples, sampleRateHz, BAND_20K_FREQS)

        val effectiveBits = com.lastwave.app.data.quality.EffectiveBits.fromFloats(samples)
        // Quiet silence / ambient outro cannot diagnose codec shelf safely.
        if (midDb < -52f) {
            return SpectralCutoffReport(
                midDb, high16Db, ultra20Db, sampleRateHz / 2,
                isLikelyUpsampledTranscode = false, effectiveBits = effectiveBits,
            )
        }

        val dropAt16k = midDb - high16Db
        val dropAt20k = midDb - ultra20Db
        val cutoffHz = when {
            dropAt16k >= 44f -> 16_000
            dropAt20k >= 46f -> 19_000
            else -> sampleRateHz / 2
        }
        return SpectralCutoffReport(
            midBandDb = midDb,
            high16kDb = high16Db,
            ultra20kDb = ultra20Db,
            estimatedCutoffHz = cutoffHz,
            isLikelyUpsampledTranscode = cutoffHz <= 16_000,
            effectiveBits = effectiveBits,
        )
    }

    private fun averageBandDb(samples: FloatArray, sampleRateHz: Int, freqs: DoubleArray): Float {
        var maxEnergyDb = -120.0
        for (freq in freqs) {
            if (freq >= sampleRateHz * 0.48) continue
            val mag = goertzelMagnitude(samples, sampleRateHz, freq)
            val db = 20.0 * log10(maxOf(mag, 1.0e-6))
            if (db > maxEnergyDb) maxEnergyDb = db
        }
        return maxEnergyDb.toFloat()
    }

    internal fun goertzelMagnitude(samples: FloatArray, sampleRateHz: Int, targetFreqHz: Double): Double {
        val n = samples.size
        val omega = 2.0 * PI * targetFreqHz / sampleRateHz.toDouble()
        val coeff = 2.0 * cos(omega)
        var sPrev = 0.0
        var sPrev2 = 0.0
        for (i in 0 until n) {
            // Hann window reduces spectral leakage into ultrasonic bins.
            val w = 0.5 * (1.0 - cos(2.0 * PI * i / (n - 1).coerceAtLeast(1)))
            val s = samples[i].toDouble() * w + coeff * sPrev - sPrev2
            sPrev2 = sPrev
            sPrev = s
        }
        val power = (sPrev2 * sPrev2 + sPrev * sPrev - coeff * sPrev * sPrev2).coerceAtLeast(0.0)
        return (2.0 * sqrt(power)) / n.toDouble()
    }

    /**
     * Decodes a ~2s slice near ~35% into [targetUrl] using [MediaExtractor] + [MediaCodec]
     * and checks for an ultrasonic MP3-style brick-wall shelf. Returns null on probe failure.
     */
    fun probeTrackFile(context: Context, targetUrl: String): SpectralCutoffReport? {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        return runCatching {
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
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    audioTrack = i
                    format = fmt
                    break
                }
            }
            if (audioTrack < 0 || format == null) return null
            val mime = format.getString(MediaFormat.KEY_MIME) ?: return null
            val sampleRate = format.getIntegerOrDefault(MediaFormat.KEY_SAMPLE_RATE, 44_100)
            if (sampleRate < 44_100) return null
            val durationUs = format.getLongOrDefault(MediaFormat.KEY_DURATION, 0L)

            extractor.selectTrack(audioTrack)
            if (durationUs > 15_000_000L) {
                extractor.seekTo((durationUs * 35L) / 100L, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
            }

            codec = MediaCodec.createDecoderByType(mime).apply {
                configure(format, null, null, 0)
                start()
            }
            val dec = codec ?: return null
            val channels = format.getIntegerOrDefault(MediaFormat.KEY_CHANNEL_COUNT, 2).coerceIn(1, 8)
            val collected = FloatArray(16_384)
            var collectedCount = 0
            val info = MediaCodec.BufferInfo()
            var eos = false
            var iterations = 0
            while (collectedCount < collected.size && iterations++ < 250) {
                if (!eos) {
                    val inIdx = dec.dequeueInputBuffer(5_000L)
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
                val outIdx = dec.dequeueOutputBuffer(info, 5_000L)
                if (outIdx >= 0) {
                    val outBuf = dec.getOutputBuffer(outIdx)
                    if (outBuf != null && info.size > 0) {
                        outBuf.position(info.offset)
                        outBuf.limit(info.offset + info.size)
                        val shorts = outBuf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                        while (shorts.remaining() >= channels && collectedCount < collected.size) {
                            var mono = 0f
                            for (c in 0 until channels) {
                                mono += shorts.get() / 32768f
                            }
                            collected[collectedCount++] = mono / channels
                        }
                    }
                    dec.releaseOutputBuffer(outIdx, false)
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                }
            }
            if (collectedCount < 4096) return null
            analyzeMonoPcm(collected.copyOf(collectedCount), sampleRate)
        }.getOrNull().also {
            runCatching { codec?.stop(); codec?.release() }
            runCatching { extractor.release() }
        }
    }

    private fun MediaFormat.getIntegerOrDefault(key: String, default: Int): Int =
        if (containsKey(key)) getInteger(key) else default

    private fun MediaFormat.getLongOrDefault(key: String, default: Long): Long =
        if (containsKey(key)) getLong(key) else default
}
