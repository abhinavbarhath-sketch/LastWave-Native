package com.lastwave.app.ui.edgelight

import com.google.common.truth.Truth.assertThat
import com.lastwave.app.playback.edgelight.EdgeAudioSnapshot
import com.lastwave.app.playback.edgelight.NetherFlowAudioEngine
import org.junit.Test
import kotlin.math.abs

class NetherFlowEdgeMathTest {

    @Test
    fun bandHz_matchesNetherFlow40To16kHzLogScale() {
        assertThat(abs(NetherFlowAudioEngine.bandHz(0) - 40f)).isLessThan(0.01f)
        assertThat(abs(NetherFlowAudioEngine.bandHz(64) - 16_000f)).isLessThan(1f)
        // Monotonic across all 64 bands
        for (k in 0 until 64) {
            assertThat(NetherFlowAudioEngine.bandHz(k + 1)).isGreaterThan(NetherFlowAudioEngine.bandHz(k))
        }
    }

    @Test
    fun phiAndErf_matchAbramowitzStegunReference() {
        assertThat(abs(NetherFlowAudioEngine.phi(0f) - 0.5f)).isLessThan(1e-5f)
        assertThat(abs(NetherFlowAudioEngine.phi(1f) - 0.8413447f)).isLessThan(1e-4f)
        assertThat(abs(NetherFlowAudioEngine.phi(-1f) - 0.1586553f)).isLessThan(1e-4f)
        assertThat(abs(NetherFlowAudioEngine.erf(0f))).isLessThan(1e-6f)
    }

    @Test
    fun harmonizeSecondary_producesValidOpaqueDifferentColor() {
        val primary = 0xFF7C4DFF.toInt()
        val secondary = NetherFlowAudioEngine.harmonizeSecondaryArgb(primary, isLightSurface = false)
        assertThat((secondary ushr 24) and 0xFF).isEqualTo(0xFF)
        assertThat(secondary).isNotEqualTo(primary)
    }

    @Test
    fun hearingStep_simulatePulseProducesFiniteEnergyAndBeats() {
        val state = NetherFlowAudioEngine.HearingState()
        val out = EdgeAudioSnapshot()
        var sawBeat = false
        repeat(80) {
            NetherFlowAudioEngine.step(
                state = state,
                out = out,
                dtSec = 1f / 60f,
                isPlaying = false,
                reactiveBeatPulse = true,
                simulatePulse = true,
            )
            if (out.beatFired) sawBeat = true
            assertThat(out.bass.isFinite()).isTrue()
            assertThat(out.energy in 0f..1f).isTrue()
        }
        assertThat(sawBeat).isTrue()
        assertThat(out.energy).isGreaterThan(0.05f)
    }
}
