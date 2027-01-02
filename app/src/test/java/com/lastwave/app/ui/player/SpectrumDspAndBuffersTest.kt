package com.lastwave.app.ui.player

import androidx.media3.common.C
import androidx.media3.common.Format
import com.lastwave.app.playback.edgelight.EdgeAudioSnapshot
import com.lastwave.app.playback.edgelight.NetherFlowAudioEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin

class SpectrumDspAndBuffersTest {

    @Test
    fun sampleLinearInterpolatesSmoothlyAndHandlesBoundsAndNaN() {
        val buffers = SpectrumRenderBuffers(count = 5)
        buffers.display[0] = 0.0f
        buffers.display[1] = 1.0f
        buffers.display[2] = 0.5f
        buffers.display[3] = 0.25f
        buffers.display[4] = 0.0f

        assertEquals(0.0f, buffers.sampleDisplay(0f, topFraction = 1f), 0.0001f)
        assertEquals(0.5f, buffers.sampleDisplay(0.125f, topFraction = 1f), 0.0001f)
        assertEquals(1.0f, buffers.sampleDisplay(0.25f, topFraction = 1f), 0.0001f)
        assertEquals(0.75f, buffers.sampleDisplay(0.375f, topFraction = 1f), 0.0001f)
        assertEquals(0.0f, buffers.sampleDisplay(-2f, topFraction = 1f), 0.0001f)
        assertEquals(0.0f, buffers.sampleDisplay(5f, topFraction = 1f), 0.0001f)
        assertEquals(0.0f, buffers.sampleDisplay(Float.NaN, topFraction = 1f), 0.0001f)
    }

    @Test
    fun bufferUpdateSanitizesNaNAndTracksPeakHoldUntilSettled() {
        val buffers = SpectrumRenderBuffers(count = 8)
        val snap = EdgeAudioSnapshot()
        snap.bands[2] = 0.9f
        snap.bands[3] = Float.NaN
        snap.slow[3] = Float.POSITIVE_INFINITY
        snap.kick = Float.NaN

        val energyAfterHit = buffers.update(snap, dtSec = 0.05f, peakHoldEnabled = true)
        assertTrue(energyAfterHit.isFinite() && energyAfterHit > 0.4f)
        assertTrue(buffers.display[3].isFinite() && buffers.display[3] == 0f)
        assertTrue(buffers.echo[3].isFinite() && buffers.echo[3] == 0f)
        assertTrue(buffers.smoothDisplay[2] > 0f && buffers.smoothDisplay[1] > 0f)

        val peakAtHit = buffers.peak[2]
        assertTrue(peakAtHit > 0.4f)

        // Immediately after dropping signal to zero, peakHold must keep maxEnergy elevated
        // so LivePlayerSpectrumOverlay does not break out while peak dots float mid-air.
        snap.bands.fill(0f)
        snap.slow.fill(0f)
        var maxEnergyAfterQuietDisplay = 0f
        repeat(15) {
            maxEnergyAfterQuietDisplay = buffers.update(snap, dtSec = 0.04f, peakHoldEnabled = true)
        }
        assertTrue(maxEnergyAfterQuietDisplay >= buffers.peak[2] - 0.0001f)

        // Disabling peak hold clears peaks immediately.
        buffers.update(snap, dtSec = 0.016f, peakHoldEnabled = false)
        assertEquals(0f, buffers.peak[2], 0.0001f)
        assertEquals(0f, buffers.peakHold[2], 0.0001f)

        buffers.clear()
        assertEquals(0f, buffers.display[2], 0.0001f)
        assertEquals(0f, buffers.smoothDisplay[2], 0.0001f)
    }

    @Test
    fun computeLeadMsHandlesUnsetNegativeSpeedAndCeiling() {
        assertEquals(0L, NetherFlowAudioEngine.computeLeadMs(C.TIME_UNSET, 100_000L, 1f, 500_000L))
        assertEquals(0L, NetherFlowAudioEngine.computeLeadMs(500_000L, Long.MIN_VALUE, 1f, 500_000L))
        assertEquals(0L, NetherFlowAudioEngine.computeLeadMs(100_000L, 500_000L, 1f, 500_000L))
        assertEquals(400L, NetherFlowAudioEngine.computeLeadMs(900_000L, 500_000L, 1f, 1_500_000L))
        assertEquals(200L, NetherFlowAudioEngine.computeLeadMs(900_000L, 500_000L, 2f, 1_500_000L))
        assertEquals(400L, NetherFlowAudioEngine.computeLeadMs(900_000L, 500_000L, Float.NaN, 1_500_000L))
        assertEquals(1_000L, NetherFlowAudioEngine.computeLeadMs(5_000_000L, 0L, 1f, 1_000_000L))
        assertEquals(2_000L, NetherFlowAudioEngine.computeLeadMs(5_000_000L, 0L, 1f, C.TIME_UNSET))
    }

    @Test
    fun audioEngineSurvivesNaNPcmSmallChunksAndFlushEpoch() {
        val sourceId = "unit_test_spectrum"
        try {
            NetherFlowAudioEngine.setSourceActive(sourceId, true)
            NetherFlowAudioEngine.flush()
            val startEpoch = NetherFlowAudioEngine.currentFlushGeneration()

            val fmt = Format.Builder()
                .setSampleRate(48_000)
                .setChannelCount(2)
                .setPcmEncoding(C.ENCODING_PCM_FLOAT)
                .build()

            // First chunk contains NaN/Infinity mixed with a clean 1 kHz tone; second chunk is small (256 frames).
            val buf = ByteBuffer.allocate(256 * 2 * 4).order(ByteOrder.LITTLE_ENDIAN)
            for (i in 0 until 256) {
                val sample = if (i % 32 == 0) Float.NaN else if (i % 32 == 1) Float.POSITIVE_INFINITY else
                    (0.5 * sin(2.0 * PI * 1000.0 * i / 48_000.0)).toFloat()
                buf.putFloat(sample)
                buf.putFloat(sample)
            }
            buf.flip()
            NetherFlowAudioEngine.feed(buf, fmt, bufferLeadMs = 0L)

            val hearing = NetherFlowAudioEngine.HearingState()
            val snap = EdgeAudioSnapshot()
            repeat(5) {
                NetherFlowAudioEngine.step(
                    state = hearing,
                    out = snap,
                    dtSec = 0.016f,
                    isPlaying = true,
                    reactiveBeatPulse = true,
                    simulatePulse = false,
                )
            }
            assertTrue(snap.bass.isFinite() && snap.mids.isFinite() && snap.high.isFinite() && snap.energy.isFinite())
            for (b in snap.bands) {
                assertTrue("Expected finite band in 0..1, got $b", b.isFinite() && b in 0f..1f)
            }

            // DC offset test: constant +0.6 should not pin band 0 after flushing.
            NetherFlowAudioEngine.flush()
            assertTrue(NetherFlowAudioEngine.currentFlushGeneration() > startEpoch)
            val dcBuf = ByteBuffer.allocate(1024 * 2 * 4).order(ByteOrder.LITTLE_ENDIAN)
            repeat(1024) {
                dcBuf.putFloat(0.6f)
                dcBuf.putFloat(0.6f)
            }
            dcBuf.flip()
            NetherFlowAudioEngine.feed(dcBuf, fmt, bufferLeadMs = 0L)
            NetherFlowAudioEngine.step(hearing, snap, dtSec = 0.05f, isPlaying = true, reactiveBeatPulse = true)
            assertTrue("Flush generation should advance on HearingState", hearing.lastFlushGen == NetherFlowAudioEngine.currentFlushGeneration())
            assertTrue("DC bias must not pin sub-bass band 0, got ${snap.bands[0]}", snap.bands[0] < 0.15f)
        } finally {
            NetherFlowAudioEngine.setSourceActive(sourceId, false)
        }
    }
}
