package com.lastwave.app.data.download

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.nio.ByteOrder
import java.security.MessageDigest
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

enum class FlacVerdict {
    VERIFIED_LOSSLESS,
    SUSPECTED_FAKE_LOSSLESS,
    INCONCLUSIVE,
}

data class FlacStreamInfo(
    val sampleRateHz: Int,
    val channels: Int,
    val bitsPerSample: Int,
    val totalSamples: Long,
    val md5Hex: String,
    val hasNonZeroMd5: Boolean,
)

data class FlacQualityReport(
    val trackKey: String,
    val verdict: FlacVerdict,
    val cutoffKhz: Float?,
    val sampleRateHz: Int,
    val bitsPerSample: Int,
    val hasValidStreamInfo: Boolean,
    val hasMd5: Boolean,
    val fileSha256: String,
    val checkedAtMillis: Long = System.currentTimeMillis(),
) {
    fun badgeLabel(): String = when (verdict) {
        FlacVerdict.VERIFIED_LOSSLESS -> "Verified lossless"
        FlacVerdict.SUSPECTED_FAKE_LOSSLESS -> {
            val khz = cutoffKhz?.roundToInt() ?: 16
            "Suspected fake lossless (~$khz kHz cutoff)"
        }
        FlacVerdict.INCONCLUSIVE -> "Inconclusive"
    }
}

object FlacQualityChecker {

    private const val FFT_SIZE = 2048
    private const val HOP_SIZE = 1024

    fun parseFlacStreamInfo(input: InputStream): FlacStreamInfo? {
        val header = ByteArray(4)
        if (readFully(input, header) != 4) return null
        if (header[0] != 'f'.code.toByte() ||
            header[1] != 'L'.code.toByte() ||
            header[2] != 'a'.code.toByte() ||
            header[3] != 'C'.code.toByte()
        ) {
            return null
        }

        val blockHeader = ByteArray(4)
        if (readFully(input, blockHeader) != 4) return null
        val blockType = blockHeader[0].toInt() and 0x7F
        val blockLen = ((blockHeader[1].toInt() and 0xFF) shl 16) or
            ((blockHeader[2].toInt() and 0xFF) shl 8) or
            (blockHeader[3].toInt() and 0xFF)
        if (blockType != 0 || blockLen < 34) return null

        val info = ByteArray(34)
        if (readFully(input, info) != 34) return null

        val b10 = info[10].toInt() and 0xFF
        val b11 = info[11].toInt() and 0xFF
        val b12 = info[12].toInt() and 0xFF
        val b13 = info[13].toInt() and 0xFF
        val b14 = info[14].toInt() and 0xFF
        val b15 = info[15].toInt() and 0xFF
        val b16 = info[16].toInt() and 0xFF
        val b17 = info[17].toInt() and 0xFF

        val sampleRateHz = (b10 shl 12) or (b11 shl 4) or (b12 ushr 4)
        val channels = ((b12 ushr 1) and 0x07) + 1
        val bitsPerSample = (((b12 and 0x01) shl 4) or (b13 ushr 4)) + 1
        val totalSamples = ((b13.toLong() and 0x0F) shl 32) or
            (b14.toLong() shl 24) or
            (b15.toLong() shl 16) or
            (b16.toLong() shl 8) or
            b17.toLong()

        val md5Bytes = info.copyOfRange(18, 34)
        val hasNonZeroMd5 = md5Bytes.any { it != 0.toByte() }
        val md5Hex = md5Bytes.joinToString("") { "%02x".format(it.toInt() and 0xFF) }

        return FlacStreamInfo(
            sampleRateHz = sampleRateHz,
            channels = channels,
            bitsPerSample = bitsPerSample,
            totalSamples = totalSamples,
            md5Hex = md5Hex,
            hasNonZeroMd5 = hasNonZeroMd5,
        )
    }

    /**
     * Pure-JVM Welch PSD spectral roll-off heuristic.
     * Detects sharp artificial brick-wall shelves (~15–20.5 kHz) characteristic of
     * lossy transcodes masquerading as 44.1 kHz+ FLAC, while treating gradual
     * natural acoustic roll-offs as INCONCLUSIVE rather than false positives.
     */
    fun analyzePcmSamples(
        samples: FloatArray,
        sampleRateHz: Int,
    ): Pair<FlacVerdict, Float?> {
        if (sampleRateHz < 44_100 || samples.size < FFT_SIZE * 2) {
            return FlacVerdict.INCONCLUSIVE to null
        }

        val hann = FloatArray(FFT_SIZE) { i ->
            (0.5 * (1.0 - cos(2.0 * PI * i / (FFT_SIZE - 1)))).toFloat()
        }
        val halfBins = FFT_SIZE / 2
        val psd = DoubleArray(halfBins)
        var frameCount = 0

        val real = DoubleArray(FFT_SIZE)
        val imag = DoubleArray(FFT_SIZE)

        var offset = 0
        while (offset + FFT_SIZE <= samples.size) {
            var frameEnergy = 0.0
            for (i in 0 until FFT_SIZE) {
                val v = samples[offset + i].toDouble()
                frameEnergy += v * v
                real[i] = v * hann[i]
                imag[i] = 0.0
            }
            val rms = sqrt(frameEnergy / FFT_SIZE)
            if (rms > 0.005) { // Skip silent frames
                fftInPlace(real, imag)
                for (k in 0 until halfBins) {
                    psd[k] += real[k] * real[k] + imag[k] * imag[k]
                }
                frameCount++
            }
            offset += HOP_SIZE
        }

        if (frameCount < 4) {
            return FlacVerdict.INCONCLUSIVE to null
        }

        val binHz = sampleRateHz.toDouble() / FFT_SIZE
        val dbSpectrum = DoubleArray(halfBins) { k ->
            val avg = (psd[k] / frameCount).coerceAtLeast(1e-24)
            10.0 * log10(avg)
        }

        fun bandMeanDb(lowHz: Double, highHz: Double): Double {
            val start = (lowHz / binHz).toInt().coerceIn(1, halfBins - 1)
            val end = (highHz / binHz).toInt().coerceIn(start, halfBins - 1)
            var sum = 0.0
            for (k in start..end) sum += dbSpectrum[k]
            return sum / (end - start + 1)
        }

        val midDb = bandMeanDb(1_000.0, 8_000.0)
        val highAirDb = bandMeanDb(20_500.0, minOf(22_000.0, sampleRateHz * 0.49))

        // Clear full-band content above 20.5 kHz
        if (highAirDb > midDb - 36.0) {
            return FlacVerdict.VERIFIED_LOSSLESS to null
        }

        // Scan 14 kHz .. 20.5 kHz in 500 Hz steps for a steep brick-wall shelf
        var bestCutoffKhz: Float? = null
        var steepestDropDb = 0.0
        var freqHz = 14_000.0
        while (freqHz <= 20_000.0) {
            val belowDb = bandMeanDb(freqHz - 1_500.0, freqHz - 300.0)
            val aboveDb = bandMeanDb(freqHz + 300.0, freqHz + 1_800.0)
            val drop = belowDb - aboveDb
            // Brick-wall lossy encoder shelf: strong energy just below, steep drop, flat floor above
            if (belowDb > midDb - 32.0 && drop >= 22.0 && aboveDb < midDb - 45.0) {
                if (drop > steepestDropDb) {
                    steepestDropDb = drop
                    bestCutoffKhz = (freqHz / 1_000.0).toFloat()
                }
            }
            freqHz += 500.0
        }

        if (bestCutoffKhz != null) {
            return FlacVerdict.SUSPECTED_FAKE_LOSSLESS to bestCutoffKhz
        }

        // Check if there is still reasonable energy up to 19 kHz without a cliff
        val upperMidDb = bandMeanDb(16_000.0, 19_500.0)
        return if (upperMidDb > midDb - 42.0) {
            FlacVerdict.VERIFIED_LOSSLESS to null
        } else {
            // Gradual natural roll-off (vintage / acoustic / softly mastered)
            FlacVerdict.INCONCLUSIVE to null
        }
    }

    fun analyzeFile(
        context: Context,
        trackKey: String,
        filePath: String,
        mediaStoreUri: String? = null,
    ): FlacQualityReport {
        val file = filePath.takeIf { it.startsWith("/") }?.let(::File)?.takeIf { it.exists() }
        val uri = mediaStoreUri?.takeIf { it.isNotBlank() }?.let(Uri::parse)

        val streamInfo = runCatching {
            when {
                file != null -> FileInputStream(file).use { parseFlacStreamInfo(it) }
                uri != null -> context.contentResolver.openInputStream(uri)?.use { parseFlacStreamInfo(it) }
                else -> null
            }
        }.getOrNull()

        val sha256 = runCatching {
            when {
                file != null -> FileInputStream(file).use { sha256Hex(it) }
                uri != null -> context.contentResolver.openInputStream(uri)?.use { sha256Hex(it) }
                else -> ""
            }
        }.getOrNull().orEmpty()

        if (streamInfo == null) {
            return FlacQualityReport(
                trackKey = trackKey,
                verdict = FlacVerdict.INCONCLUSIVE,
                cutoffKhz = null,
                sampleRateHz = 0,
                bitsPerSample = 0,
                hasValidStreamInfo = false,
                hasMd5 = false,
                fileSha256 = sha256,
            )
        }

        val pcm = decodeNonSilentWindow(context, file, uri, streamInfo.sampleRateHz)
        val (verdict, cutoff) = if (pcm != null) {
            analyzePcmSamples(pcm, streamInfo.sampleRateHz)
        } else {
            FlacVerdict.INCONCLUSIVE to null
        }

        return FlacQualityReport(
            trackKey = trackKey,
            verdict = verdict,
            cutoffKhz = cutoff,
            sampleRateHz = streamInfo.sampleRateHz,
            bitsPerSample = streamInfo.bitsPerSample,
            hasValidStreamInfo = true,
            hasMd5 = streamInfo.hasNonZeroMd5,
            fileSha256 = sha256,
        )
    }

    private fun decodeNonSilentWindow(
        context: Context,
        file: File?,
        uri: Uri?,
        fallbackSampleRate: Int,
    ): FloatArray? {
        val extractor = MediaExtractor()
        return try {
            when {
                file != null -> extractor.setDataSource(file.absolutePath)
                uri != null -> extractor.setDataSource(context, uri, null)
                else -> return null
            }
            var audioTrack = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    audioTrack = i
                    format = f
                    break
                }
            }
            if (audioTrack < 0 || format == null) return null
            extractor.selectTrack(audioTrack)

            val durationUs = if (format.containsKey(MediaFormat.KEY_DURATION)) {
                format.getLong(MediaFormat.KEY_DURATION)
            } else 0L
            val mime = format.getString(MediaFormat.KEY_MIME) ?: return null
            val sampleRate = if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            } else fallbackSampleRate
            val channels = if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                format.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
            } else 2

            // Seek past potential intro silence (25% into track)
            if (durationUs > 8_000_000L) {
                extractor.seekTo(durationUs / 4L, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
            }

            val codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()

            val targetSamples = (sampleRate * 3).coerceIn(FFT_SIZE * 4, 192_000)
            val collected = FloatArray(targetSamples)
            var collectedCount = 0
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var iterations = 0

            try {
                while (!outputDone && collectedCount < targetSamples && iterations < 400) {
                    iterations++
                    if (!inputDone) {
                        val inIdx = codec.dequeueInputBuffer(10_000L)
                        if (inIdx >= 0) {
                            val buf = codec.getInputBuffer(inIdx) ?: break
                            val read = extractor.readSampleData(buf, 0)
                            if (read < 0) {
                                codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                codec.queueInputBuffer(inIdx, 0, read, extractor.sampleTime, 0)
                                extractor.advance()
                            }
                        }
                    }
                    val outIdx = codec.dequeueOutputBuffer(info, 10_000L)
                    if (outIdx >= 0) {
                        val outBuf = codec.getOutputBuffer(outIdx)
                        if (outBuf != null && info.size > 0) {
                            outBuf.position(info.offset)
                            outBuf.limit(info.offset + info.size)
                            val shortBuf = outBuf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                            val totalShorts = shortBuf.remaining()
                            val frames = totalShorts / channels
                            for (fIdx in 0 until frames) {
                                if (collectedCount >= targetSamples) break
                                var mono = 0f
                                for (c in 0 until channels) {
                                    mono += shortBuf.get().toFloat() / 32768f
                                }
                                collected[collectedCount++] = mono / channels
                            }
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputDone = true
                        }
                    }
                }
            } finally {
                runCatching { codec.stop() }
                runCatching { codec.release() }
            }

            if (collectedCount < FFT_SIZE * 2) null else collected.copyOf(collectedCount)
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { extractor.release() }
        }
    }

    private fun fftInPlace(real: DoubleArray, imag: DoubleArray) {
        val n = real.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while ((j and bit) != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                val tr = real[i]; real[i] = real[j]; real[j] = tr
                val ti = imag[i]; imag[i] = imag[j]; imag[j] = ti
            }
        }
        var len = 2
        while (len <= n) {
            val angle = -2.0 * PI / len
            val wLenR = cos(angle)
            val wLenI = sin(angle)
            var i = 0
            while (i < n) {
                var wR = 1.0
                var wI = 0.0
                val half = len shr 1
                for (k in 0 until half) {
                    val uR = real[i + k]
                    val uI = imag[i + k]
                    val vR = real[i + k + half] * wR - imag[i + k + half] * wI
                    val vI = real[i + k + half] * wI + imag[i + k + half] * wR
                    real[i + k] = uR + vR
                    imag[i + k] = uI + vI
                    real[i + k + half] = uR - vR
                    imag[i + k + half] = uI - vI
                    val nextWR = wR * wLenR - wI * wLenI
                    wI = wR * wLenI + wI * wLenR
                    wR = nextWR
                }
                i += len
            }
            len = len shl 1
        }
    }

    private fun readFully(input: InputStream, dest: ByteArray): Int {
        var total = 0
        while (total < dest.size) {
            val read = input.read(dest, total, dest.size - total)
            if (read <= 0) break
            total += read
        }
        return total
    }

    fun sha256Hex(input: InputStream): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(8192)
        while (true) {
            val read = input.read(buf)
            if (read <= 0) break
            digest.update(buf, 0, read)
        }
        return digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xFF) }
    }
}
