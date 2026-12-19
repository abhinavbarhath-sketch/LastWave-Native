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

    private fun sineStereo(frames: Int, freqHz: Double, amp: Float): FloatArray =
        FloatArray(frames * 2) { i ->
            val t = (i / 2) / 48000.0
            (amp * sin(2 * PI * freqHz * t)).toFloat()
        }

    private fun maxChannelDiffAfterSettle(samples: FloatArray): Float {
        var diff = 0f
        for (f in samples.size / 2 - 4800 until samples.size / 2) {
            diff = maxOf(diff, abs(samples[f * 2] - samples[f * 2 + 1]))
        }
        return diff
    }

    @Test
    fun vocalLockZeroKeepsCentreImageCentred() {
        fun measure(vocalLock: Float): Float {
            val stage = Spatial8dStage()
            stage.setConfig(
                Spatial8dConfig(
                    enabled = true,
                    intensity = 1.0f,
                    roomMix = 0f,
                    trajectoryMode = SpatialTrajectoryMode.MANUAL,
                    manualAzimuthDeg = 90f,
                    vocalLock = vocalLock,
                    bassAnchorEnabled = false,
                ),
            )
            val processor = stage.createProcessor()
            val samples = sineStereo(28_800, 300.0, 0.5f) // pure Mid (L = R)
            processor.processInterleaved(samples, 48000)
            return maxChannelDiffAfterSettle(samples)
        }
        assertThat(measure(0f)).isLessThan(0.02f)
        assertThat(measure(1f)).isGreaterThan(0.2f)
    }

    @Test
    fun bassAnchorMonoSumsLows() {
        val stage = Spatial8dStage()
        stage.setConfig(
            Spatial8dConfig(
                enabled = true,
                intensity = 1.0f,
                roomMix = 0f,
                trajectoryMode = SpatialTrajectoryMode.MANUAL,
                manualAzimuthDeg = 90f,
                bassAnchorEnabled = true,
                bassCutoffHz = 120f,
            ),
        )
        val processor = stage.createProcessor()
        val frames = 28_800
        val samples = FloatArray(frames * 2) { i ->
            val t = (i / 2) / 48000.0
            val s = (0.5 * sin(2 * PI * 40.0 * t)).toFloat()
            if (i % 2 == 0) s else s * 0.5f
        }
        processor.processInterleaved(samples, 48000)
        assertThat(maxChannelDiffAfterSettle(samples)).isLessThan(0.02f)
    }

    @Test
    fun rapidManualSweepsStayFinite() {
        val stage = Spatial8dStage()
        val processor = stage.createProcessor()
        var seed = 12345
        fun nextRandom(): Float {
            seed = (seed * 1664525 + 1013904223.toInt()).toInt()
            return ((seed ushr 8) and 0xFFFFFF).toFloat() / 16777216f
        }
        repeat(60) {
            stage.setConfig(
                Spatial8dConfig(
                    enabled = true,
                    intensity = 1.0f,
                    roomMix = nextRandom() * 0.5f,
                    trajectoryMode = SpatialTrajectoryMode.MANUAL,
                    manualAzimuthDeg = (nextRandom() - 0.5f) * 360f,
                    elevationDeg = (nextRandom() - 0.5f) * 135f,
                    distanceM = 0.5f + nextRandom() * 9.5f,
                    vocalLock = nextRandom(),
                    bassCutoffHz = 60f + nextRandom() * 140f,
                ),
            )
            val samples = FloatArray(1024 * 2) { (nextRandom() - 0.5f) * 1.6f }
            processor.processInterleaved(samples, 48000)
            for (s in samples) {
                assertThat(s.isFinite()).isTrue()
                assertThat(abs(s)).isAtMost(1.0f)
            }
        }
    }
}
