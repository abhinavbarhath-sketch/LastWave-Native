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
    val purityScore: Int? = null,
    val verdictDetail: String? = null,
    val slopeDropDb: Float? = null,
    val isFake24: Boolean = false,
    val audioMd5: String? = null,
    val acoustiQVerdict: String? = null,
    /** Transient 96x96 spectrogram matrix for UI preview; never persisted to DataStore. */
    val spectrogramMatrix: List<List<Float>> = emptyList(),
    val displayMaxKhz: Double = 24.0,
) {
    fun badgeLabel(): String = when (verdict) {
        FlacVerdict.VERIFIED_LOSSLESS ->
            purityScore?.let { "Verified lossless ($it%)" } ?: "Verified lossless"
        FlacVerdict.SUSPECTED_FAKE_LOSSLESS -> {
            val khz = cutoffKhz?.roundToInt() ?: 16
            val scoreSuffix = purityScore?.let { " · $it%" }.orEmpty()
            if (isFake24) "Zero-padded 24-bit (~$khz kHz$scoreSuffix)"
            else if (acoustiQVerdict == AcoustiQVerdictKind.SUSPICIOUS.name) "Suspect upscale (~$khz kHz$scoreSuffix)"
            else "Fake lossless (~$khz kHz$scoreSuffix)"
        }
        FlacVerdict.INCONCLUSIVE -> "Inconclusive"
    }
}

object FlacQualityChecker {

    private const val FFT_SIZE = 2048
    private const val HOP_SIZE = 1024
    private const val ENCODING_PCM_FLOAT = 4
    private const val ENCODING_PCM_24BIT_PACKED = 21
    private const val ENCODING_PCM_32BIT = 22
    private const val SAMPLES_PER_SECTION = 65_536 // 32 x 2048 FFT windows per region (25/50/75%)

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
                AcoustiQForensics.cooleyTukeyFft(real, imag, FFT_SIZE)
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
        fun bandPowerDb(lowHz: Double, highHz: Double): Double {
            val start = (lowHz / binHz).toInt().coerceIn(1, halfBins - 1)
            val end = (highHz / binHz).toInt().coerceIn(start, halfBins - 1)
            var sum = 0.0
            for (k in start..end) sum += psd[k] / frameCount
            val meanPower = (sum / (end - start + 1)).coerceAtLeast(1e-24)
            return 10.0 * log10(meanPower)
        }

        val midDb = bandPowerDb(1_000.0, 8_000.0)
        val highAirDb = bandPowerDb(20_500.0, minOf(22_000.0, sampleRateHz * 0.49))

        // Clear full-band content above 20.5 kHz
        if (highAirDb > midDb - 36.0) {
            return FlacVerdict.VERIFIED_LOSSLESS to null
        }

        // Scan 14 kHz .. 20.5 kHz in 500 Hz steps for a steep brick-wall shelf
        var bestCutoffKhz: Float? = null
        var steepestDropDb = 0.0
        var freqHz = 14_000.0
        while (freqHz <= 20_000.0) {
            val belowDb = bandPowerDb(freqHz - 1_500.0, freqHz - 300.0)
            val aboveDb = bandPowerDb(freqHz + 300.0, freqHz + 1_800.0)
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
        val upperMidDb = bandPowerDb(16_000.0, 19_500.0)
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

        val decoded = decodeRepresentativePcm(
            context = context,
            file = file,
            uri = uri,
            fallbackSampleRate = streamInfo.sampleRateHz,
            statedBitDepth = streamInfo.bitsPerSample,
        )
        if (decoded == null) {
            return FlacQualityReport(
                trackKey = trackKey,
                verdict = FlacVerdict.INCONCLUSIVE,
                cutoffKhz = null,
                sampleRateHz = streamInfo.sampleRateHz,
                bitsPerSample = streamInfo.bitsPerSample,
                hasValidStreamInfo = true,
                hasMd5 = streamInfo.hasNonZeroMd5,
                fileSha256 = sha256,
                audioMd5 = streamInfo.md5Hex.takeIf { streamInfo.hasNonZeroMd5 },
            )
        }

        val analysis = AcoustiQForensics.analyzePcm(
            rawSamples = decoded.samples,
            sampleRate = decoded.sampleRateHz,
            statedBitDepth = streamInfo.bitsPerSample,
            isFake24 = decoded.isPaddedFake24,
        )
        val verdict = when (analysis.status) {
            AcoustiQVerdictKind.GENUINE -> FlacVerdict.VERIFIED_LOSSLESS
            AcoustiQVerdictKind.FAKE, AcoustiQVerdictKind.SUSPICIOUS -> FlacVerdict.SUSPECTED_FAKE_LOSSLESS
            AcoustiQVerdictKind.UNCLEAR, AcoustiQVerdictKind.ERROR -> FlacVerdict.INCONCLUSIVE
        }

        return FlacQualityReport(
            trackKey = trackKey,
            verdict = verdict,
            cutoffKhz = analysis.cutoffKhz.toFloat(),
            sampleRateHz = streamInfo.sampleRateHz,
            bitsPerSample = streamInfo.bitsPerSample,
            hasValidStreamInfo = true,
            hasMd5 = streamInfo.hasNonZeroMd5,
            fileSha256 = sha256,
            purityScore = analysis.purityScore,
            verdictDetail = analysis.verdict,
            slopeDropDb = analysis.slopeDropDb.toFloat(),
            isFake24 = analysis.isFake24,
            audioMd5 = streamInfo.md5Hex.takeIf { streamInfo.hasNonZeroMd5 },
            acoustiQVerdict = analysis.status.name,
            spectrogramMatrix = analysis.spectrogramMatrix,
            displayMaxKhz = analysis.displayMaxKhz,
        )
    }

    private data class DecodedPcm(
        val sampleRateHz: Int,
        val samples: FloatArray,
        val isPaddedFake24: Boolean,
    )

    /**
     * Decodes 3 representative windows (25%, 50%, 75%) supporting 16/24/32-bit and float PCM,
     * tracking 24-bit LSB entropy so zero-padded 24-bit fakes are flagged just like AcoustiQ.
     */
    private fun decodeRepresentativePcm(
        context: Context,
        file: File?,
        uri: Uri?,
        fallbackSampleRate: Int,
        statedBitDepth: Int,
    ): DecodedPcm? {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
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

            codec = MediaCodec.createDecoderByType(mime).apply {
                configure(format, null, null, 0)
                start()
            }
            val dec = codec ?: return null
            val sections = if (durationUs > 8_000_000L) listOf(0.25, 0.50, 0.75) else listOf(0.0)
            val collected = ArrayList<Float>(SAMPLES_PER_SECTION * sections.size)
            val lsbCounts = IntArray(256)
            var lsbObserved = 0
            val info = MediaCodec.BufferInfo()

            for (pct in sections) {
                if (durationUs > 8_000_000L) {
                    runCatching {
                        extractor.seekTo((durationUs * pct).toLong(), MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                        dec.flush()
                    }
                }
                val sectionTarget = collected.size + SAMPLES_PER_SECTION
                var inputDone = false
                var outputDone = false
                var iterations = 0

                while (!outputDone && collected.size < sectionTarget && iterations < 350) {
                    iterations++
                    if (!inputDone) {
                        val inIdx = dec.dequeueInputBuffer(8_000L)
                        if (inIdx >= 0) {
                            val buf = dec.getInputBuffer(inIdx) ?: break
                            val read = extractor.readSampleData(buf, 0)
                            if (read < 0) {
                                dec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                dec.queueInputBuffer(inIdx, 0, read, extractor.sampleTime, 0)
                                extractor.advance()
                            }
                        }
                    }
                    var outIdx = dec.dequeueOutputBuffer(info, 8_000L)
                    while (outIdx >= 0 && collected.size < sectionTarget) {
                        val outBuf = dec.getOutputBuffer(outIdx)
                        if (outBuf != null && info.size > 0) {
                            outBuf.position(info.offset)
                            outBuf.limit(info.offset + info.size)
                            outBuf.order(ByteOrder.LITTLE_ENDIAN)
                            val pcmEncoding = runCatching {
                                dec.outputFormat.getInteger(MediaFormat.KEY_PCM_ENCODING)
                            }.getOrDefault(android.media.AudioFormat.ENCODING_PCM_16BIT)

                            when (pcmEncoding) {
                                ENCODING_PCM_FLOAT -> {
                                    val fb = outBuf.asFloatBuffer()
                                    while (fb.remaining() >= channels && collected.size < sectionTarget) {
                                        val s = fb.get()
                                        for (c in 1 until channels) fb.get()
                                        collected.add(s.coerceIn(-1f, 1f))
                                    }
                                }
                                ENCODING_PCM_24BIT_PACKED -> {
                                    val bytesPerFrame = 3 * channels
                                    while (outBuf.remaining() >= bytesPerFrame && collected.size < sectionTarget) {
                                        val b0 = outBuf.get().toInt() and 0xFF
                                        val b1 = outBuf.get().toInt() and 0xFF
                                        val b2 = outBuf.get().toInt()
                                        if (statedBitDepth >= 24) {
                                            lsbCounts[b0]++
                                            lsbObserved++
                                        }
                                        val s24 = (b2 shl 16) or (b1 shl 8) or b0
                                        collected.add((s24.toFloat() / 8_388_608f).coerceIn(-1f, 1f))
                                        if (channels > 1) outBuf.position(outBuf.position() + 3 * (channels - 1))
                                    }
                                }
                                ENCODING_PCM_32BIT -> {
                                    val ib = outBuf.asIntBuffer()
                                    while (ib.remaining() >= channels && collected.size < sectionTarget) {
                                        val s = ib.get()
                                        if (statedBitDepth >= 24) {
                                            lsbCounts[(s ushr 8) and 0xFF]++
                                            lsbObserved++
                                        }
                                        for (c in 1 until channels) ib.get()
                                        collected.add((s.toFloat() / 2_147_483_648f).coerceIn(-1f, 1f))
                                    }
                                }
                                else -> {
                                    val sb = outBuf.asShortBuffer()
                                    while (sb.remaining() >= channels && collected.size < sectionTarget) {
                                        val s = sb.get()
                                        for (c in 1 until channels) sb.get()
                                        collected.add(s.toFloat() / 32_768f)
                                    }
                                }
                            }
                        }
                        dec.releaseOutputBuffer(outIdx, false)
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputDone = true
                            break
                        }
                        outIdx = dec.dequeueOutputBuffer(info, 0L)
                    }
                }
            }

            if (collected.size < FFT_SIZE * 2) return null
            DecodedPcm(
                sampleRateHz = sampleRate,
                samples = collected.toFloatArray(),
                isPaddedFake24 = AcoustiQForensics.isLowByteEntropyPadded(statedBitDepth, lsbCounts, lsbObserved),
            )
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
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
