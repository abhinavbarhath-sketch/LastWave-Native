package com.lastwave.app.playback

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.io.File
import java.nio.ByteOrder

/**
 * Shared bounded decode-to-mono-PCM probe (features 1 + 11). One decode loop
 * feeds both the spectral-truth verdict and the PCM fingerprint, for local
 * files and for progressive http(s) streams (DASH manifests are skipped by
 * callers — there is no single media file to decode).
 */
object PcmProbe {

    data class DecodedPcm(val samples: FloatArray, val sampleRateHz: Int)

    /**
     * Decodes up to [maxSeconds] of mono audio from the start (or from
     * ~35% in for longer files when [seekNearMiddle] is set, matching the
     * spectral sampler). Returns null on any probe failure.
     */
    fun decodeMonoPcm(
        context: Context,
        target: String,
        maxSeconds: Int = 30,
        seekNearMiddle: Boolean = false,
        headers: Map<String, String>? = null,
    ): DecodedPcm? {
        // Only local files / content URIs / http(s) URLs are probed.
        val isHttp = target.startsWith("http://") || target.startsWith("https://")
        if (!isHttp && !target.startsWith("content://")) {
            val path = target.removePrefix("file://")
            if (!File(path).isFile) return null
        }
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        return runCatching {
            if (target.startsWith("content://")) {
                extractor.setDataSource(context, Uri.parse(target), null)
            } else if (isHttp && !headers.isNullOrEmpty()) {
                runCatching { extractor.setDataSource(target, headers) }
                    .getOrElse { extractor.setDataSource(target) }
            } else {
                extractor.setDataSource(target.removePrefix("file://"))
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
            if (sampleRate <= 0) return null
            val durationUs = format.getLongOrDefault(MediaFormat.KEY_DURATION, 0L)
            val channels = format.getIntegerOrDefault(MediaFormat.KEY_CHANNEL_COUNT, 2).coerceIn(1, 8)
            val isFloatPcm = format.getIntegerOrDefault(
                MediaFormat.KEY_PCM_ENCODING,
                AudioFormat.ENCODING_PCM_16BIT,
            ) == AudioFormat.ENCODING_PCM_FLOAT

            extractor.selectTrack(audioTrack)
            if (seekNearMiddle && durationUs > 15_000_000L) {
                extractor.seekTo((durationUs * 35L) / 100L, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
            }
            val dec = MediaCodec.createDecoderByType(mime).apply {
                configure(format, null, null, 0)
                start()
            }
            codec = dec
            val maxSamples = (sampleRate * maxSeconds).coerceAtLeast(4096)
            val collected = FloatArray(maxSamples)
            var collectedCount = 0
            val info = MediaCodec.BufferInfo()
            var eos = false
            var iterations = 0
            while (collectedCount < maxSamples && iterations++ < 20_000) {
                if (!eos) {
                    val inIdx = dec.dequeueInputBuffer(10_000L)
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
                val outIdx = dec.dequeueOutputBuffer(info, 10_000L)
                if (outIdx >= 0) {
                    val outBuf = dec.getOutputBuffer(outIdx)
                    if (outBuf != null && info.size > 0) {
                        outBuf.position(info.offset)
                        outBuf.limit(info.offset + info.size)
                        if (isFloatPcm) {
                            val floats = outBuf.order(ByteOrder.nativeOrder()).asFloatBuffer()
                            while (floats.remaining() >= channels && collectedCount < maxSamples) {
                                var mono = 0f
                                repeat(channels) { mono += floats.get() }
                                collected[collectedCount++] = mono / channels
                            }
                        } else {
                            val shorts = outBuf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                            while (shorts.remaining() >= channels && collectedCount < maxSamples) {
                                var mono = 0f
                                repeat(channels) { mono += shorts.get() / 32768f }
                                collected[collectedCount++] = mono / channels
                            }
                        }
                    }
                    dec.releaseOutputBuffer(outIdx, false)
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                }
            }
            if (collectedCount < 1024) null
            else DecodedPcm(collected.copyOf(collectedCount), sampleRate)
        }.getOrNull().also {
            runCatching { codec?.stop(); codec?.release() }
            runCatching { extractor.release() }
        }
    }

    /** Spectral verdict inputs for a stream/file: decoded PCM at the 35% sampler position. */
    fun decodeForSpectralCheck(context: Context, target: String, headers: Map<String, String>? = null): DecodedPcm? =
        decodeMonoPcm(context, target, maxSeconds = 4, seekNearMiddle = true, headers = headers)

    private fun MediaFormat.getIntegerOrDefault(key: String, default: Int): Int =
        if (containsKey(key)) getInteger(key) else default

    private fun MediaFormat.getLongOrDefault(key: String, default: Long): Long =
        if (containsKey(key)) getLong(key) else default
}
