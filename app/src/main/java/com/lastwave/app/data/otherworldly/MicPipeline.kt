package com.lastwave.app.data.otherworldly

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import com.lastwave.app.data.otherworldly.engine.BandMeter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * One shared microphone pipeline for the sensory features. A single
 * AudioRecord loop feeds level metering (transparency), cabin band levels,
 * and — only when the replay feature is enabled — a memory-only 30 s ring
 * buffer that is never written to disk. Foreground capture only: Android
 * requires a microphone foreground service for background recording, and
 * this app does not run one; the features degrade honestly when backgrounded.
 */
class MicPipeline(
    private val context: Context,
    private val scope: CoroutineScope,
) {
    @Volatile var ringEnabled: Boolean = false

    private val _levelDb = MutableStateFlow(-120f)
    val levelDb: StateFlow<Float> = _levelDb.asStateFlow()

    private val _voiceRatio = MutableStateFlow(0f)
    val voiceRatio: StateFlow<Float> = _voiceRatio.asStateFlow()

    private val _cabinLevels = MutableStateFlow<Map<Double, Double>>(emptyMap())
    val cabinLevels: StateFlow<Map<Double, Double>> = _cabinLevels.asStateFlow()

    private var job: Job? = null
    private var recorder: AudioRecord? = null

    // 30 s at 16 kHz mono Float — memory only, wiped on stop.
    private val ring = FloatArray(SAMPLE_RATE * RING_SECONDS)
    private var ringWrite = 0
    private var ringFilled = false

    val isRunning: Boolean get() = job?.isActive == true

    fun start() {
        if (job?.isActive == true) return
        job = scope.launch(Dispatchers.IO) { runLoop() }
    }

    fun stop() {
        job?.cancel()
        job = null
        runCatching { recorder?.stop() }
        runCatching { recorder?.release() }
        recorder = null
        ring.fill(0f)
        ringWrite = 0; ringFilled = false
        _levelDb.value = -120f
        _voiceRatio.value = 0f
        _cabinLevels.value = emptyMap()
    }

    /** Oldest-to-newest copy of the rolling room buffer (empty = not kept). */
    fun replayLast30(): FloatArray {
        if (!ringEnabled) return FloatArray(0)
        synchronized(ring) {
            if (!ringFilled && ringWrite == 0) return FloatArray(0)
            val out = FloatArray(ring.size)
            if (ringFilled) {
                System.arraycopy(ring, ringWrite, out, 0, ring.size - ringWrite)
                System.arraycopy(ring, 0, out, ring.size - ringWrite, ringWrite)
            } else {
                System.arraycopy(ring, 0, out, 0, ringWrite)
                return out.copyOf(ringWrite)
            }
            return out
        }
    }

    /**
     * One-shot mono capture for hum/vinyl/loop takes. Pauses the shared loop
     * while recording so the mic is never opened twice.
     */
    @SuppressLint("MissingPermission")
    suspend fun captureMono(seconds: Float, sampleRate: Int = SAMPLE_RATE): FloatArray {
        val wasRunning = isRunning
        if (wasRunning) stop()
        val result = withContext(Dispatchers.IO) {
            val minBuf = AudioRecord.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT)
            val rec = AudioRecord(
                MediaRecorder.AudioSource.MIC, sampleRate,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT, maxOf(minBuf, sampleRate),
            )
            if (rec.state != AudioRecord.STATE_INITIALIZED) { rec.release(); return@withContext FloatArray(0) }
            val capacity = (seconds * sampleRate).toInt().coerceIn(1, sampleRate * 600)
            val out = FloatArray(capacity)
            var filled = 0
            val chunk = FloatArray(1024)
            rec.startRecording()
            try {
                while (filled < capacity) {
                    val read = rec.read(chunk, 0, minOf(chunk.size, capacity - filled), AudioRecord.READ_BLOCKING)
                    if (read <= 0) break
                    System.arraycopy(chunk, 0, out, filled, read)
                    filled += read
                }
            } finally {
                runCatching { rec.stop() }; rec.release()
            }
            if (filled == capacity) out else out.copyOf(filled)
        }
        if (wasRunning) start()
        return result
    }

    @SuppressLint("MissingPermission")
    private suspend fun runLoop() {
        val minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT)
        val rec = AudioRecord(
            MediaRecorder.AudioSource.MIC, SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT, maxOf(minBuf, SAMPLE_RATE / 2),
        )
        recorder = rec
        if (rec.state != AudioRecord.STATE_INITIALIZED) { rec.release(); recorder = null; return }
        rec.startRecording()
        val chunk = FloatArray(1024)
        try {
            while (kotlin.coroutines.coroutineContext.isActive) {
                val read = rec.read(chunk, 0, chunk.size, AudioRecord.READ_BLOCKING)
                if (read <= 0) continue
                val frame = if (read == chunk.size) chunk else chunk.copyOf(read)
                _levelDb.value = BandMeter.rmsDb(frame)
                _voiceRatio.value = BandMeter.voiceBandRatio(frame, SAMPLE_RATE)
                _cabinLevels.value = BandMeter.levelsDb(frame, SAMPLE_RATE)
                if (ringEnabled) appendRing(frame)
            }
        } finally {
            runCatching { rec.stop() }; rec.release()
            if (recorder === rec) recorder = null
        }
    }

    private fun appendRing(frame: FloatArray) {
        synchronized(ring) {
            for (s in frame) {
                ring[ringWrite] = s
                ringWrite++
                if (ringWrite >= ring.size) { ringWrite = 0; ringFilled = true }
            }
        }
    }

    companion object {
        const val SAMPLE_RATE = 16_000
        const val RING_SECONDS = 30
    }
}
