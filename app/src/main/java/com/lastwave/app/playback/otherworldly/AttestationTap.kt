package com.lastwave.app.playback.otherworldly

import com.lastwave.app.data.otherworldly.engine.AttestationChain
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.nio.ByteBuffer
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Bit-Perfect Attestation tap (8.1). The sink feeds every routed buffer here
 * exactly once (first presentation only — Media3 retries are guarded by
 * buffer identity in the sink). Recording is opt-in per session: hashing on
 * the renderer thread costs real CPU, so it never runs unasked.
 *
 * Tap point, stated on every certificate: blocks as handed to output routing
 * (`prepareRoutedBuffer` output — after DirectPcmEq on direct routes, the
 * decoded source block on the processed route). Combined with the signal
 * path's own bit-perfect verdict at unity gain, that makes routed == written.
 */
@Singleton
class AttestationTap @Inject constructor() {

    val chain = AttestationChain()

    @Volatile var isRecording: Boolean = false
        private set

    private val _blockCount = MutableStateFlow(0L)
    val blockCount: StateFlow<Long> = _blockCount.asStateFlow()

    private val _headHash = MutableStateFlow("")
    val headHash: StateFlow<String> = _headHash.asStateFlow()

    @Volatile private var lastSampleRateHz = 0
    @Volatile private var lastChannels = 0
    @Volatile private var lastEncoding = ""

    fun start(nowMs: Long = System.currentTimeMillis()) {
        chain.begin(nowMs)
        lastSampleRateHz = 0; lastChannels = 0; lastEncoding = ""
        _blockCount.value = 0L
        _headHash.value = chain.headHashHex
        isRecording = true
    }

    /** Stops and mints the certificate for the finished session. */
    fun stop(
        routeNote: String,
        nowMs: Long = System.currentTimeMillis(),
    ): AttestationChain.Certificate {
        isRecording = false
        return chain.certificate(
            endedAtMs = nowMs,
            tapPoint = "sink routed buffer (post prepareRoutedBuffer, first presentation)",
            sampleRateHz = lastSampleRateHz,
            channelCount = lastChannels,
            encodingLabel = lastEncoding,
            routeNote = routeNote,
        )
    }

    fun observe(
        buffer: ByteBuffer,
        presentationTimeUs: Long,
        sampleRateHz: Int,
        channelCount: Int,
        bytesPerFrame: Int,
        encodingLabel: String,
    ) {
        if (!isRecording || !buffer.hasRemaining()) return
        lastSampleRateHz = sampleRateHz
        lastChannels = channelCount
        lastEncoding = encodingLabel
        runCatching {
            chain.observeBuffer(buffer, presentationTimeUs, bytesPerFrame)
            _blockCount.value = chain.blockCount
            _headHash.value = chain.headHashHex
        }
    }
}
