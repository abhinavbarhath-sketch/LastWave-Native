package com.lastwave.app.data.otherworldly

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import com.lastwave.app.data.otherworldly.engine.BandMeter
import com.lastwave.app.data.otherworldly.engine.DspRepair
import com.lastwave.app.data.otherworldly.engine.HearingCurve
import com.lastwave.app.data.otherworldly.engine.HumPitch
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin

/**
 * Capture-side actions: hearing sweep tones + seal chirp, hum contour,
 * vinyl capture, loop-station take, concert WAV rebuilding, and playing the
 * 30 s room buffer back voice-emphasised. All audio stays on-device; files
 * land in the app cache and are shared only when the user taps share.
 */
class OtherworldlyCapture(
    private val context: Context,
    private val mic: MicPipeline,
    private val scope: CoroutineScope,
) {
    private var loopSamples: FloatArray = FloatArray(0)
    private var loopJob: kotlinx.coroutines.Job? = null

    // region hearing sweep + seal

    /** Plays one pure tone (1 s) at [freqHz] for the audiometric sweep. */
    fun playTone(freqHz: Double, seconds: Float = 0.9f) {
        scope.launch(Dispatchers.IO) { playSine(freqHz, seconds) }
    }

    private fun playSine(freqHz: Double, seconds: Float, fromHz: Double = freqHz) {
        val rate = 44100
        val frames = (rate * seconds).toInt().coerceAtLeast(1)
        val buffer = ShortArray(frames)
        for (i in 0 until frames) {
            val t = i.toDouble() / rate
            val freq = if (fromHz == freqHz) freqHz else fromHz + (freqHz - fromHz) * (i.toDouble() / frames)
            val envelope = minOf(1.0, minOf(i.toDouble() / (rate * 0.05), (frames - i).toDouble() / (rate * 0.05)))
            buffer[i] = (sin(2.0 * PI * freq * t) * 0.5 * envelope * Short.MAX_VALUE).toInt().toShort()
        }
        val track = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
            .setBufferSizeInBytes(buffer.size * 2)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()
        track.write(buffer, 0, buffer.size)
        track.play()
        Thread.sleep((seconds * 1000).toLong() + 150L)
        runCatching { track.stop(); track.release() }
    }

    /**
     * Seal check: plays a 150 Hz..4 kHz chirp while the mic listens, then
     * scores the mid/low response ratio. Relative measurement — the UI says
     * exactly that. Returns 0..1 (higher = better sealed) or -1 on failure.
     */
    suspend fun measureSeal(): Float {
        if (mic.isRunning) mic.stop()
        // Record concurrently with the chirp; captureMono owns the mic while it runs.
        val recorder = scope.async(Dispatchers.IO) { mic.captureMono(2.2f, 16000) }
        kotlinx.coroutines.delay(250L)
        withContext(Dispatchers.IO) { playSine(4000.0, 1.8f, fromHz = 150.0) }
        val captured = recorder.await()
        if (captured.isEmpty()) return -1f
        val levels = BandMeter.levelsDb(captured, 16000, listOf(200.0, 500.0, 1000.0, 2000.0, 4000.0))
        val low = levels[200.0] ?: return -1f
        val mid = listOf(1000.0, 2000.0).mapNotNull { levels[it] }.average()
        if (mid.isNaN()) return -1f
        return HearingCurve.sealScore(low, mid).toFloat()
    }

    // endregion

    // region hum / vinyl / loop

    /** Records [seconds] of humming and returns the smoothed pitch contour. */
    suspend fun captureHumContour(seconds: Float = 6f): List<Float> {
        val samples = mic.captureMono(seconds, MicPipeline.SAMPLE_RATE)
        if (samples.isEmpty()) return emptyList()
        val frameSize = 2048
        val hop = 1024
        val frames = ArrayList<Float>()
        var start = 0
        while (start + frameSize <= samples.size) {
            val frame = samples.copyOfRange(start, start + frameSize)
            frames += HumPitch.estimate(frame, MicPipeline.SAMPLE_RATE)
            start += hop
        }
        return HumPitch.smoothContour(frames)
    }

    /** Guided vinyl capture: records, decrackles, DC-blocks, finds splits. */
    suspend fun captureVinyl(seconds: Float = 60f): VinylResult? {
        val samples = mic.captureMono(seconds, 44_100)
        if (samples.isEmpty()) return null
        val cleaned = DspRepair.dcBlock(DspRepair.decrackle(samples))
        val splits = DspRepair.silenceSplits(cleaned, 44_100)
        val file = File(context.cacheDir, "vinyl-${System.currentTimeMillis()}.wav")
        writeWavMono(file, cleaned, 44_100)
        return VinylResult(file, splits, "WAV 44.1 kHz mono (decrackled)")
    }

    /** Loop Station (10.3): capture a take to loop back over playback. */
    suspend fun captureLoopTake(seconds: Float = 8f) {
        loopSamples = mic.captureMono(seconds, MicPipeline.SAMPLE_RATE)
    }

    fun loopTakeSeconds(): Float = if (MicPipeline.SAMPLE_RATE > 0) loopSamples.size.toFloat() / MicPipeline.SAMPLE_RATE else 0f

    fun playLoopTake() {
        stopLoopTake()
        if (loopSamples.isEmpty()) return
        loopJob = scope.launch(Dispatchers.IO) {
            val rate = MicPipeline.SAMPLE_RATE
            val track = AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                .setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).setEncoding(AudioFormat.ENCODING_PCM_FLOAT).build())
                .setBufferSizeInBytes(loopSamples.size * 4)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()
            track.write(loopSamples, 0, loopSamples.size, AudioTrack.WRITE_BLOCKING)
            track.play()
            while (kotlin.coroutines.coroutineContext.isActive) {
                kotlinx.coroutines.delay(500L)
                if (track.playState != AudioTrack.PLAYSTATE_PLAYING) break
            }
            runCatching { track.stop(); track.release() }
        }
    }

    fun stopLoopTake() {
        loopJob?.cancel()
        loopJob = null
    }

    // endregion

    // region room replay + concert WAV

    /** Plays the 30 s room buffer back, voice-emphasised. Memory only. */
    fun playRoomReplay() {
        val room = mic.replayLast30()
        if (room.isEmpty()) return
        val emphasised = DspRepair.voiceEmphasis(room)
        scope.launch(Dispatchers.IO) {
            val rate = MicPipeline.SAMPLE_RATE
            val track = AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                .setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).setEncoding(AudioFormat.ENCODING_PCM_FLOAT).build())
                .setBufferSizeInBytes(emphasised.size * 4)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()
            val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            val prevMode = am?.mode
            track.write(emphasised, 0, emphasised.size, AudioTrack.WRITE_BLOCKING)
            track.play()
            Thread.sleep((emphasised.size * 1000L / rate) + 200L)
            runCatching { track.stop(); track.release() }
            if (prevMode != null) am?.mode = prevMode
        }
    }

    /**
     * Concert Memory Enhancer (10.4) for WAV recordings: de-rumble + gentle
     * gate rebuild. Returns WAV bytes ready to save/share. PCM16 only.
     */
    fun enhanceConcertWav(wavBytes: ByteArray): ByteArray? {
        val parsed = parseWavPcm16(wavBytes) ?: return null
        val (samples, rate, channels) = parsed
        val mono = if (channels == 1) samples else FloatArray(samples.size / channels) { i ->
            (0 until channels).sumOf { samples[i * channels + it].toDouble() }.toFloat() / channels
        }
        val rebuilt = DspRepair.noiseGate(DspRepair.dcBlock(mono), threshold = 0.012f, ratio = 0.3f)
        val out = ByteArrayOutputStream()
        writeWavMono(out, rebuilt, rate)
        return out.toByteArray()
    }

    // endregion

    // region WAV io

    private fun writeWavMono(file: File, samples: FloatArray, rate: Int) {
        file.outputStream().use { writeWavMono(it, samples, rate) }
    }

    private fun writeWavMono(out: java.io.OutputStream, samples: FloatArray, rate: Int) {
        val dataBytes = samples.size * 2
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray(Charsets.US_ASCII))
        header.putInt(36 + dataBytes)
        header.put("WAVE".toByteArray(Charsets.US_ASCII))
        header.put("fmt ".toByteArray(Charsets.US_ASCII))
        header.putInt(16); header.putShort(1); header.putShort(1)
        header.putInt(rate); header.putInt(rate * 2); header.putShort(2); header.putShort(16)
        header.put("data".toByteArray(Charsets.US_ASCII))
        header.putInt(dataBytes)
        out.write(header.array())
        val buf = ByteBuffer.allocate(samples.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (s in samples) buf.putShort((s.coerceIn(-1f, 1f) * Short.MAX_VALUE).toInt().toShort())
        out.write(buf.array())
    }

    private fun parseWavPcm16(bytes: ByteArray): Triple<FloatArray, Int, Int>? {
        if (bytes.size < 44) return null
        fun u16(off: Int) = (bytes[off].toInt() and 0xFF) or ((bytes[off + 1].toInt() and 0xFF) shl 8)
        fun u32(off: Int) = (bytes[off].toInt() and 0xFF) or ((bytes[off + 1].toInt() and 0xFF) shl 8) or
            ((bytes[off + 2].toInt() and 0xFF) shl 16) or ((bytes[off + 3].toInt() and 0xFF) shl 24)
        if (String(bytes, 0, 4, Charsets.US_ASCII) != "RIFF") return null
        if (u16(20) != 1) return null // PCM only
        val channels = u16(22).coerceIn(1, 2)
        val rate = u32(24)
        if (rate <= 0) return null
        // Walk chunks to the data chunk (fmt may be extended).
        var offset = 12
        var dataStart = -1; var dataSize = 0
        while (offset + 8 <= bytes.size) {
            val id = String(bytes, offset, 4, Charsets.US_ASCII)
            val size = u32(offset + 4)
            if (id == "data") { dataStart = offset + 8; dataSize = size; break }
            offset += 8 + size + (size % 2)
        }
        if (dataStart < 0) return null
        val frames = dataSize / (2 * channels)
        val samples = FloatArray(frames * channels)
        val bb = ByteBuffer.wrap(bytes, dataStart, minOf(dataSize, bytes.size - dataStart)).order(ByteOrder.LITTLE_ENDIAN)
        for (i in samples.indices) {
            if (!bb.hasRemaining()) break
            samples[i] = bb.short / 32768f
        }
        return Triple(samples, rate, channels)
    }

    // endregion
}
