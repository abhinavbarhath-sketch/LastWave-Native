package com.lastwave.app.spatial

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class Spatial8dProcessorTest {

    @Test
    fun disabledProcessorIsBitExactBypass() {
        val stage = Spatial8dStage()
        val processor = stage.createProcessor()
        val samples = FloatArray(1024) { i ->
            val t = (i / 2) / 48000.0
            (0.4 * sin(2 * PI * 440.0 * t)).toFloat()
        }
        val expected = samples.copyOf()

        processor.processInterleaved(samples, 48000)

        assertThat(samples).isEqualTo(expected)
    }

    @Test
    fun enabledProcessorOrbitsAndStaysBounded() {
        val stage = Spatial8dStage()
        stage.setConfig(Spatial8dConfig(enabled = true, speedHz = 0.50f, intensity = 1.0f, roomMix = 0.35f))
        val processor = stage.createProcessor()

        // 0.6s at 48kHz -> 0.3 full orbits (~108 degrees), crossing right ear (+90 deg)
        val frames = 28_800
        val samples = FloatArray(frames * 2) { i ->
            val t = (i / 2) / 48000.0
            (0.5 * sin(2 * PI * 440.0 * t)).toFloat()
        }

        processor.processInterleaved(samples, 48000, publishAzimuth = true)

        assertThat(stage.currentAzimuthDeg).isGreaterThan(10f)
        var maxSample = 0f
        var maxChannelDiff = 0f
        for (f in 0 until frames) {
            val l = samples[f * 2]
            val r = samples[f * 2 + 1]
            assertThat(l.isFinite()).isTrue()
            assertThat(r.isFinite()).isTrue()
            maxSample = maxOf(maxSample, abs(l), abs(r))
            maxChannelDiff = maxOf(maxChannelDiff, abs(l - r))
        }
        assertThat(maxSample).isAtMost(1.0f)
        assertThat(maxChannelDiff).isGreaterThan(0.05f)
    }

    @Test
    fun resetClearsReverbTail() {
        val stage = Spatial8dStage()
        stage.setConfig(Spatial8dConfig(enabled = true, speedHz = 0.25f, intensity = 1.0f, roomMix = 0.8f))
        val processor = stage.createProcessor()

        val impulse = FloatArray(4096)
        impulse[0] = 0.8f
        impulse[1] = 0.8f
        processor.processInterleaved(impulse, 48000)

        processor.reset()
        val silence = FloatArray(2048)
        processor.processInterleaved(silence, 48000)

        for (s in silence) {
            assertThat(s).isEqualTo(0f)
        }
    }
}
