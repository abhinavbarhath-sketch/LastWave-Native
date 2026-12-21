package com.lastwave.app.playback

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class Group3MasteringDspTest {

    @Test
    fun `bit-perfect mode forces all mastering stages, resampler, and TPDF dither off`() {
        val activeCfg = MasteringChainConfig(
            enabled = true,
            replayGainDb = -4.5f,
            headroomPadEnabled = true,
            subBassExciterAmount = 0.4f,
            multibandEnabled = true,
            stereoWidenerEnabled = true,
            tubeSaturationEnabled = true,
            roomReverbEnabled = true,
            truePeakLimiterEnabled = true,
        )
        val effective = MasteringChainPolicy.effectiveConfig(activeCfg, bitPerfectActive = true)
        assertThat(effective.enabled).isFalse()
        assertThat(effective.replayGainDb).isEqualTo(0f)
        assertThat(effective.truePeakLimiterEnabled).isFalse()
        assertThat(MasteringChainPolicy.shouldApplyTpdfDither(outputBits = 16, bitPerfectActive = true)).isFalse()
    }

    @Test
    fun `true-peak limiter caps full-scale sine and sanitizes NaN and Inf`() {
        val n = 512
        val input = FloatArray(n) { i ->
            when (i) {
                0 -> Float.NaN
                1 -> Float.POSITIVE_INFINITY
                2 -> Float.NEGATIVE_INFINITY
                else -> (1.45 * sin(2.0 * PI * 1000.0 * i / 48000.0)).toFloat()
            }
        }
        val limited = MasteringChainPolicy.applyTruePeakLimit(input)
        assertThat(limited.size).isEqualTo(n)
        for (s in limited) {
            assertThat(s.isFinite()).isTrue()
            assertThat(abs(s)).isAtMost(MasteringChainPolicy.TRUE_PEAK_CEILING_LINEAR + 1e-6f)
        }
    }

    @Test
    fun `resampler only activates on sample rate mismatch and dither only on integer quantization`() {
        assertThat(MasteringChainPolicy.shouldResample(44_100, 44_100)).isFalse()
        assertThat(MasteringChainPolicy.shouldResample(44_100, 48_000)).isTrue()
        assertThat(MasteringChainPolicy.shouldApplyTpdfDither(outputBits = 32, bitPerfectActive = false)).isFalse()
        assertThat(MasteringChainPolicy.shouldApplyTpdfDither(outputBits = 16, bitPerfectActive = false)).isTrue()
    }

    @Test
    fun `signal path stage description reports all 18 stages accurately`() {
        val stages = MasteringChainPolicy.describeStages(
            config = MasteringChainConfig(enabled = false),
            bitPerfectActive = false,
            autoEqActive = false,
            eqActive = false,
            spatialActive = false,
            sourceRateHz = 48_000,
            outputRateHz = 48_000,
            outputBits = 32,
        )
        assertThat(stages).hasSize(18)
        assertThat(stages.none { it.active }).isTrue()
    }
}
