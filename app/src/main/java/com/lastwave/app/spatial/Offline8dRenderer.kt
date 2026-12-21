package com.lastwave.app.spatial

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import com.lastwave.app.playback.SpatialEngineBridge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Faster-than-real-time offline "Render 8D Master" exporter reusing the exact
 * same C++ `LastWaveDspEngine` (`SpatialEngineBridge`) to render local tracks
 * into TPDF-dithered 24-bit WAV or 32-bit IEEE Float WAV.
 */
object Offline8dRenderer {

    enum class OutputFormat {
        WAV_24BIT_TPDF,
        WAV_32BIT_FLOAT,
    }

    data class RenderResult(
        val outputFile: File,
        val sampleRateHz: Int,
        val framesWritten: Long,
    )

    suspend fun renderToWav(
        context: Context,
        inputFile: File,
        outputFile: File,
        config: Spatial8dConfig,
        outputFormat: OutputFormat = OutputFormat.WAV_24BIT_TPDF,
        onProgress: (Float) -> Unit = {},
    ): Result<RenderResult> = withContext(Dispatchers.IO) {
        runCatching {
            val extractor = MediaExtractor()
            extractor.setDataSource(inputFile.absolutePath)
            var trackIdx = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    trackIdx = i
                    format = f
                    break
                }
            }
            require(trackIdx >= 0 && format != null) { "No audio track in ${inputFile.name}" }
            extractor.selectTrack(trackIdx)

            val mime = format.getString(MediaFormat.KEY_MIME)!!
            val durationUs = if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) else 0L
            var sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)

            val codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()

            val bridge = SpatialEngineBridge()
            require(bridge.isAvailable) { "Native DSP engine unavailable" }
            bridge.prepare(sampleRate.toDouble(), 4096)
            bridge.applyConfig(config = config.copy(enabled = true))

            outputFile.parentFile?.mkdirs()
            val raf = RandomAccessFile(outputFile, "rw")
            raf.setLength(0L)
            // Write placeholder 44-byte RIFF/WAVE header
            raf.write(ByteArray(44))

            var framesWritten = 0L
            var inputDone = false
            var outputDone = false
            val info = MediaCodec.BufferInfo()
            var floatDirect = ByteBuffer.allocateDirect(4096 * 2 * 4).order(ByteOrder.nativeOrder())
            var int24Direct = ByteBuffer.allocateDirect(4096 * 2 * 3).order(ByteOrder.nativeOrder())
            var copyBytes = ByteArray(4096 * 2 * 4)

            try {
                while (!outputDone) {
                    if (!inputDone) {
                        val inIdx = codec.dequeueInputBuffer(5_000L)
                        if (inIdx >= 0) {
                            val inBuf = codec.getInputBuffer(inIdx)!!
                            val sampleSize = extractor.readSampleData(inBuf, 0)
                            if (sampleSize < 0) {
                                codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                codec.queueInputBuffer(inIdx, 0, sampleSize, extractor.sampleTime, 0)
                                extractor.advance()
                            }
                        }
                    }

                    val outIdx = codec.dequeueOutputBuffer(info, 5_000L)
                    when {
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            val nf = codec.outputFormat
                            sampleRate = nf.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                            channels = nf.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                            bridge.prepare(sampleRate.toDouble(), 4096)
                            bridge.applyConfig(config = config.copy(enabled = true))
                        }
                        outIdx >= 0 -> {
                            val outBuf = codec.getOutputBuffer(outIdx)
                            if (outBuf != null && info.size > 0) {
                                outBuf.position(info.offset)
                                outBuf.limit(info.offset + info.size)
                                val frames = info.size / (channels.coerceIn(1, 2) * 2)
                                if (frames > 0) {
                                    val neededFloatBytes = frames * 2 * 4
                                    if (floatDirect.capacity() < neededFloatBytes) {
                                        floatDirect = ByteBuffer.allocateDirect(neededFloatBytes).order(ByteOrder.nativeOrder())
                                    }
                                    val srcDirect = if (outBuf.isDirect) outBuf else {
                                        val tmp = ByteBuffer.allocateDirect(info.size).order(ByteOrder.nativeOrder())
                                        tmp.put(outBuf)
                                        tmp.flip()
                                        tmp
                                    }
                                    floatDirect.clear()
                                    bridge.processDirect(
                                        srcDirect = srcDirect,
                                        srcOffsetBytes = if (outBuf.isDirect) info.offset else 0,
                                        srcFormat = SpatialEngineBridge.FORMAT_INT16,
                                        srcChannels = channels,
                                        frameCount = frames,
                                        dstDirect = floatDirect,
                                        dstOffsetBytes = 0,
                                    )
                                    if (outputFormat == OutputFormat.WAV_24BIT_TPDF) {
                                        val needed24 = frames * 2 * 3
                                        if (int24Direct.capacity() < needed24) {
                                            int24Direct = ByteBuffer.allocateDirect(needed24).order(ByteOrder.nativeOrder())
                                        }
                                        int24Direct.clear()
                                        bridge.encodeInt24WavChunk(floatDirect, frames, int24Direct)
                                        if (copyBytes.size < needed24) copyBytes = ByteArray(needed24)
                                        int24Direct.position(0)
                                        int24Direct.get(copyBytes, 0, needed24)
                                        raf.write(copyBytes, 0, needed24)
                                    } else {
                                        if (copyBytes.size < neededFloatBytes) copyBytes = ByteArray(neededFloatBytes)
                                        floatDirect.position(0)
                                        floatDirect.get(copyBytes, 0, neededFloatBytes)
                                        raf.write(copyBytes, 0, neededFloatBytes)
                                    }
                                    framesWritten += frames
                                }
                                if (durationUs > 0L) {
                                    onProgress((info.presentationTimeUs.toFloat() / durationUs).coerceIn(0f, 1f))
                                }
                            }
                            codec.releaseOutputBuffer(outIdx, false)
                            if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                outputDone = true
                            }
                        }
                    }
                }

                val bitsPerSample = if (outputFormat == OutputFormat.WAV_24BIT_TPDF) 24 else 32
                val audioFormatTag = if (outputFormat == OutputFormat.WAV_24BIT_TPDF) 1 else 3 // PCM vs IEEE_FLOAT
                val dataBytes = framesWritten * 2L * (bitsPerSample / 8L)
                raf.seek(0L)
                raf.write(buildWavHeader(sampleRate, 2, bitsPerSample, audioFormatTag, dataBytes))
            } finally {
                runCatching { raf.close() }
                runCatching { codec.stop() }
                runCatching { codec.release() }
                runCatching { extractor.release() }
                bridge.close()
            }

            onProgress(1f)
            RenderResult(outputFile, sampleRate, framesWritten)
        }
    }

    private fun buildWavHeader(
        sampleRate: Int,
        channels: Int,
        bitsPerSample: Int,
        audioFormat: Int,
        dataBytes: Long,
    ): ByteArray {
        val byteRate = sampleRate * channels * (bitsPerSample / 8)
        val blockAlign = channels * (bitsPerSample / 8)
        val buf = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        buf.put("RIFF".toByteArray(Charsets.US_ASCII))
        buf.putInt((36L + dataBytes).toInt())
        buf.put("WAVE".toByteArray(Charsets.US_ASCII))
        buf.put("fmt ".toByteArray(Charsets.US_ASCII))
        buf.putInt(16)
        buf.putShort(audioFormat.toShort())
        buf.putShort(channels.toShort())
        buf.putInt(sampleRate)
        buf.putInt(byteRate)
        buf.putShort(blockAlign.toShort())
        buf.putShort(bitsPerSample.toShort())
        buf.put("data".toByteArray(Charsets.US_ASCII))
        buf.putInt(dataBytes.toInt())
        return buf.array()
    }
}
