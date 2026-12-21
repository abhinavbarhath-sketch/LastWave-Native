package com.lastwave.app.ui.theme

import com.lastwave.app.spatial.BinauralMath
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import kotlin.math.PI

class BinauralMathTest {

    @Test
    fun frontSoundHasNoInterauralDifference() {
        val (leftDelay, rightDelay) = BinauralMath.earDelaysSamples(0.0, 48000)
        assertThat(leftDelay).isEqualTo(rightDelay)
        val (leftGain, rightGain) = BinauralMath.ildGains(0.0)
        assertThat(leftGain).isEqualTo(rightGain)
        assertThat(leftGain).isEqualTo(1.0)
    }

    @Test
    fun rightSoundReachesRightEarFirstAndLouder() {
        val itdMs = BinauralMath.itdSeconds(PI / 2) * 1000.0
        assertThat(itdMs).isWithin(0.05).of(0.656)
        val (leftDelay, rightDelay) = BinauralMath.earDelaysSamples(PI / 2, 48000)
        assertThat(leftDelay).isGreaterThan(rightDelay)
        assertThat(rightDelay).isEqualTo(0.0)
        val (leftGain, rightGain) = BinauralMath.ildGains(PI / 2)
        assertThat(leftGain).isLessThan(rightGain)
        assertThat(rightGain).isEqualTo(1.0)
    }

    @Test
    fun leftSoundMirrorsRightSound() {
        val (leftDelay, rightDelay) = BinauralMath.earDelaysSamples(-PI / 2, 48000)
        assertThat(rightDelay).isGreaterThan(leftDelay)
        val (leftGain, rightGain) = BinauralMath.ildGains(-PI / 2)
        assertThat(rightGain).isLessThan(leftGain)
        assertThat(BinauralMath.itdSeconds(-PI / 2)).isEqualTo(-BinauralMath.itdSeconds(PI / 2))
    }

    @Test
    fun backSoundReturnsToZeroInterauralDifference() {
        assertThat(BinauralMath.itdSeconds(PI)).isWithin(1e-9).of(0.0)
        val (leftGain, rightGain) = BinauralMath.ildGains(PI)
        assertThat(leftGain).isWithin(1e-9).of(rightGain)
    }
}
