package com.lastwave.app.ui.edgelight

import com.google.common.truth.Truth.assertThat
import com.lastwave.app.playback.edgelight.EdgeAudioSnapshot
import com.lastwave.app.playback.edgelight.NetherFlowAudioEngine
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs

class NetherFlowEdgeMathTest {

    @Test
    fun bandHz_matchesNetherFlow40To16kHzLogScale() {
        assertThat(abs(NetherFlowAudioEngine.bandHz(0) - 40f)).isLessThan(0.01f)
        assertThat(abs(NetherFlowAudioEngine.bandHz(64) - 16_000f)).isLessThan(1f)
        for (k in 0 until 64) {
            assertThat(NetherFlowAudioEngine.bandHz(k + 1)).isGreaterThan(NetherFlowAudioEngine.bandHz(k))
        }
    }

    @Test
    fun phiAndErf_matchAbramowitzStegunReference() {
        assertThat(abs(NetherFlowLooks.phi(0f) - 0.5f)).isLessThan(1e-6f)
        assertThat(abs(NetherFlowLooks.phi(1f) - 0.8413447f)).isLessThan(1e-5f)
        assertThat(abs(NetherFlowLooks.phi(-1f) - 0.1586553f)).isLessThan(1e-4f)
        assertThat(abs(NetherFlowLooks.erf(0f))).isLessThan(1e-6f)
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

    /** Exact port of `pc/src/edges/looks.rs::tests::the_edges_maths`. */
    @Test
    fun netherFlowLooks_exactUpstreamMathParity() {
        // Spectrum mapping along a side: bass in middle, treble at both corners.
        assertThat(NetherFlowLooks.band(0, 24)).isEqualTo(60)
        assertThat(NetherFlowLooks.band(11, 24)).isEqualTo(3)
        assertThat(NetherFlowLooks.band(12, 24)).isEqualTo(3)
        assertThat(NetherFlowLooks.band(23, 24)).isEqualTo(60)

        // Wave curve endpoints, monotonicity, and middle dip.
        val wv = NetherFlowLooks.wave(640f) { it.toFloat() }
        assertThat(wv.first()).isEqualTo(0f to 63f)
        assertThat(wv.last()).isEqualTo(640f to 63f)
        for (i in 0 until wv.size - 1) {
            assertThat(wv[i + 1].first).isAtLeast(wv[i].first)
        }
        assertThat(wv.any { it.second < 1f }).isTrue()

        // Frame rounded rectangle start & perimeter.
        val r = NetherFlowLooks.RectF(0f, 0f, 400f, 300f)
        val f = NetherFlowLooks.frame(r, 2f, 1e4f)
        assertThat((f[0] - NetherFlowLooks.Pos(13.4f, 2f)).length()).isLessThan(1e-4f)
        var len = 0f
        for (i in f.indices) {
            len += (f[(i + 1) % f.size] - f[i]).length()
        }
        val rad = 12f - 0.6f
        val expectedLen = 2f * (396f + 296f) - 8f * rad + (PI * 2.0).toFloat() * rad
        assertThat(abs(len - expectedLen)).isLessThan(0.5f)

        // Loop measurement & wrap-around.
        val sq = listOf(
            NetherFlowLooks.Pos(0f, 0f),
            NetherFlowLooks.Pos(100f, 0f),
            NetherFlowLooks.Pos(100f, 100f),
            NetherFlowLooks.Pos(0f, 100f),
        )
        val lp = NetherFlowLooks.Loop(sq)
        assertThat(lp.total).isEqualTo(400f)
        assertThat(lp.point(250f)).isEqualTo(NetherFlowLooks.Pos(50f, 100f))
        assertThat(lp.point(-25f)).isEqualTo(NetherFlowLooks.Pos(0f, 25f))
        assertThat(lp.point(425f)).isEqualTo(NetherFlowLooks.Pos(25f, 0f))

        // Trace 120-frame steady song simulation.
        val th = NetherFlowLooks.Theme(
            bg = NetherFlowLooks.Col.BLACK,
            a = NetherFlowLooks.Col.fromRgb(120, 140, 255),
            b = NetherFlowLooks.Col.fromRgb(255, 90, 180),
            ink = NetherFlowLooks.Col.WHITE,
        )
        val bands = FloatArray(64) { 0.5f }
        val rimSet = NetherFlowLooks.RimSet(still = false, glow = 1, a = th.a, b = th.b, mix = 0.5f)
        val fx = NetherFlowLooks.Fx()
        val mesh = NetherFlowLooks.FrameMesh()
        for (k in 0 until 120) {
            NetherFlowLooks.draw(
                fx = fx,
                look = "Trace",
                r = r,
                th = th,
                size = 1f,
                rim = rimSet,
                o = NetherFlowLooks.Heard(bands, bands, k % 30 == 0, 0.3f, k * 16.7, 1f / 60f),
                aa = 1f,
                out = mesh,
            )
        }
        assertThat(mesh.totalVertices).isGreaterThan(400)
        for (i in 0 until mesh.normal.vertCount * 2) assertThat(mesh.normal.pos[i].isFinite()).isTrue()
        for (i in 0 until mesh.add.vertCount * 2) assertThat(mesh.add.pos[i].isFinite()).isTrue()
        assertThat(fx.went).isGreaterThan(0.6)
        assertThat(fx.went).isLessThan(1.2)
        assertThat(abs(fx.at - NetherFlowLooks.remEuclid(0.62f - fx.went.toFloat(), 1f))).isLessThan(1e-3f)

        // Rim Gaussian light falloff.
        val cells = NetherFlowLooks.cornerCells(28f)
        fun at(x: Float, y: Float) = NetherFlowLooks.light(x, y, 1280f, 800f, 8f, cells)
        assertThat(abs(at(640f, 0f) - 1f)).isLessThan(1e-3f)
        assertThat(at(640f, 4f)).isGreaterThan(0.6f)
        assertThat(at(640f, 40f)).isLessThan(1e-3f)
        assertThat(at(5f, 5f)).isGreaterThan(at(640f, 5f))

        // Gradient interpolation (colour & alpha linear).
        val g = NetherFlowLooks.grad(
            arrayOf(
                NetherFlowLooks.Stop(0f, NetherFlowLooks.Col.RED, 1f),
                NetherFlowLooks.Stop(1f, NetherFlowLooks.Col.BLUE, 0f),
            ),
            0.5f,
        )
        assertThat(g.r).isEqualTo(128)
        assertThat(g.g).isEqualTo(0)
        assertThat(g.b).isEqualTo(128)
        assertThat(g.a).isEqualTo(128)

        // All 8 NetherFlow looks generate finite non-empty meshes.
        for (look in NetherFlowLooks.LOOKS) {
            val lfx = NetherFlowLooks.Fx()
            val lm = NetherFlowLooks.draw(
                fx = lfx,
                look = look,
                r = r,
                th = th,
                size = 1f,
                rim = rimSet,
                o = NetherFlowLooks.Heard(bands, bands, true, 0.5f, 1000.0, 1f / 60f),
                aa = 1f,
            )
            assertThat(lm.totalVertices).isGreaterThan(0)
            for (i in 0 until lm.normal.vertCount * 2) assertThat(lm.normal.pos[i].isFinite()).isTrue()
            for (i in 0 until lm.add.vertCount * 2) assertThat(lm.add.pos[i].isFinite()).isTrue()
        }
    }
}
