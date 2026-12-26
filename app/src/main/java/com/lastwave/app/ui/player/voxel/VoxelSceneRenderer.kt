package com.lastwave.app.ui.player.voxel

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.os.PowerManager
import androidx.compose.foundation.Canvas as ComposeCanvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import com.lastwave.app.playback.rhythm.FluidRhythmEngine
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

data class VoxelAudioFrame(
    val bass: Float = 0f,
    val mid: Float = 0f,
    val kick: Float = 0f,
    val energy: Float = 0f,
)

/**
 * Pure Android [Canvas] renderer for all 14 VoxelWall scenes across Core,
 * Afterglow, and Atmosphere collections. Works identically on API 24+ in Compose,
 * [VoxelWallpaperService], and [VoxelVideoExporter].
 */
class VoxelSceneRenderer {
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val path = Path()

    private var cachedBgW = -1
    private var cachedBgH = -1
    private var cachedBgPrimary = 0
    private var cachedBgBase = 0

    fun draw(
        canvas: Canvas,
        width: Int,
        height: Int,
        scene: VoxelScene,
        palette: VoxelPalette,
        reactivity: VoxelReactivity,
        audio: VoxelAudioFrame,
        timeSeconds: Double,
        forceEnergySaver: Boolean = false,
    ) {
        if (width <= 0 || height <= 0) return

        val w = width.toFloat()
        val h = height.toFloat()
        val cx = w * 0.5f
        val cy = h * 0.5f
        val minDim = min(w, h)
        val maxDim = max(w, h)

        val bass = (audio.bass * reactivity.bassGain).coerceIn(0f, 1.5f)
        val kick = (audio.kick * reactivity.beatPunch).coerceIn(0f, 1.5f)
        val energy = (audio.energy * reactivity.volumeScale).coerceIn(0f, 1.5f)
        val mid = (audio.mid * reactivity.volumeScale).coerceIn(0f, 1.5f)
        val eco = reactivity.energySaver || forceEnergySaver
        val t = timeSeconds * reactivity.speed

        if (cachedBgW != width || cachedBgH != height ||
            cachedBgPrimary != palette.primary || cachedBgBase != palette.background
        ) {
            cachedBgW = width
            cachedBgH = height
            cachedBgPrimary = palette.primary
            cachedBgBase = palette.background
            bgPaint.shader = RadialGradient(
                cx,
                cy,
                maxDim * 0.72f,
                withAlpha(palette.primary, if (eco) 48 else 78),
                palette.background,
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, 0f, w, h, bgPaint)

        when (scene) {
            VoxelScene.INFINITE_TUNNEL -> drawInfiniteTunnel(canvas, cx, cy, maxDim, t, bass, kick, palette, eco)
            VoxelScene.SPIKE_FIELD -> drawSpikeField(canvas, w, h, t, bass, mid, energy, palette, eco)
            VoxelScene.ORBITAL_HALO -> drawOrbitalHalo(canvas, cx, cy, minDim, t, bass, mid, kick, palette, eco)
            VoxelScene.VOXEL_CITY -> drawVoxelCity(canvas, w, h, t, bass, kick, energy, palette, eco)
            VoxelScene.CRYSTAL_RESONANCE -> drawCrystalResonance(canvas, cx, cy, minDim, t, bass, kick, mid, palette, eco)
            VoxelScene.STORM_EYE -> drawStormEye(canvas, cx, cy, minDim, t, bass, kick, energy, palette, eco)
            VoxelScene.NEON_BACKLIGHT -> drawNeonBacklight(canvas, w, h, cx, cy, t, bass, mid, kick, palette, eco)
            VoxelScene.REDLINE_BURNOUT -> drawRedlineBurnout(canvas, w, h, cx, cy, minDim, t, bass, kick, energy, palette, eco)
            VoxelScene.JET_VAPOR -> drawJetVapor(canvas, w, h, t, bass, mid, energy, palette, eco)
            VoxelScene.CINDER_RIDER -> drawCinderRider(canvas, w, h, t, bass, kick, energy, palette, eco)
            VoxelScene.SNOW_GLOBE -> drawSnowGlobe(canvas, cx, cy, minDim, t, bass, mid, kick, palette, eco)
            VoxelScene.AURORA_DRIFT -> drawAuroraDrift(canvas, w, h, t, bass, mid, energy, palette, eco)
            VoxelScene.SOLAR_LATTICE -> drawSolarLattice(canvas, w, h, cx, cy, t, bass, kick, mid, palette, eco)
            VoxelScene.DEEP_PULSE -> drawDeepPulse(canvas, cx, cy, minDim, t, bass, kick, energy, palette, eco)
        }
    }

    private fun drawInfiniteTunnel(canvas: Canvas, cx: Float, cy: Float, maxDim: Float, t: Double, bass: Float, kick: Float, palette: VoxelPalette, eco: Boolean) {
        val count = if (eco) 8 else 16
        for (i in 0 until count) {
            val phase = ((t * 0.36 + i.toDouble() / count) % 1.0).toFloat()
            val eased = phase * phase
            val size = eased * maxDim * (0.95f + bass * 0.16f + kick * 0.12f)
            val half = size * 0.5f
            val alpha = ((1f - phase) * (175 + kick * 60)).toInt().coerceIn(0, 255)
            strokePaint.color = withAlpha(if (i % 2 == 0) palette.primary else palette.secondary, alpha)
            strokePaint.strokeWidth = 1.5f + phase * (3.2f + bass * 1.4f)
            canvas.save()
            canvas.translate(cx, cy)
            canvas.rotate(((t * 14.0) + phase * 78.0).toFloat())
            canvas.drawRect(-half, -half, half, half, strokePaint)
            canvas.restore()
        }
    }

    private fun drawSpikeField(canvas: Canvas, w: Float, h: Float, t: Double, bass: Float, mid: Float, energy: Float, palette: VoxelPalette, eco: Boolean) {
        val count = if (eco) 22 else 42
        val step = w / count
        val barW = step * 0.62f
        val baseY = h * 0.86f
        for (i in 0 until count) {
            val norm = i.toFloat() / count
            val centerBias = 1f - abs(norm * 2f - 1f)
            val wave = abs(sin(t * 2.4 + i * 0.38)).toFloat()
            val band = bass * centerBias + mid * (1f - centerBias) + energy * 0.35f
            val spikeH = h * (0.08f + wave * (0.28f + band * 0.38f)).coerceAtMost(0.76f)
            val x = i * step + (step - barW) * 0.5f
            val alpha = (95 + (wave * 110 + band * 45)).toInt().coerceIn(40, 240)
            fillPaint.color = withAlpha(if (i % 3 == 0) palette.glow else palette.primary, alpha)
            canvas.drawRoundRect(x, baseY - spikeH, x + barW, baseY, barW * 0.4f, barW * 0.4f, fillPaint)
            fillPaint.color = withAlpha(palette.secondary, (alpha * 0.32f).toInt())
            canvas.drawRoundRect(x, baseY + 4f, x + barW, baseY + 4f + spikeH * 0.24f, barW * 0.3f, barW * 0.3f, fillPaint)
        }
    }

    private fun drawOrbitalHalo(canvas: Canvas, cx: Float, cy: Float, minDim: Float, t: Double, bass: Float, mid: Float, kick: Float, palette: VoxelPalette, eco: Boolean) {
        val rings = if (eco) 3 else 5
        val stepAngle = if (eco) 0.20 else 0.11
        for (r in 0 until rings) {
            val baseR = minDim * (0.17f + r * 0.07f) + bass * minDim * 0.045f + kick * minDim * 0.025f
            path.reset()
            var a = 0.0
            var first = true
            while (a <= PI * 2.0 + stepAngle) {
                val wobble = sin(a * (5 + r) + t * (1.8 + r * 0.25)).toFloat() * (6f + mid * 14f + bass * 8f)
                val rad = baseR + wobble
                val x = cx + cos(a).toFloat() * rad
                val y = cy + sin(a).toFloat() * rad * 0.72f
                if (first) { path.moveTo(x, y); first = false } else path.lineTo(x, y)
                a += stepAngle
            }
            path.close()
            val alpha = (200 - r * 30).coerceIn(55, 220)
            strokePaint.color = withAlpha(if (r == 0) palette.glow else if (r % 2 == 0) palette.primary else palette.secondary, alpha)
            strokePaint.strokeWidth = max(1.6f, (4.2f - r * 0.55f) + kick * 1.2f)
            canvas.drawPath(path, strokePaint)
        }
    }

    private fun drawVoxelCity(canvas: Canvas, w: Float, h: Float, t: Double, bass: Float, kick: Float, energy: Float, palette: VoxelPalette, eco: Boolean) {
        val cols = if (eco) 12 else 22
        val bw = w / cols
        val horizonY = h * 0.92f
        for (i in 0 until cols) {
            val seed = abs(sin(i * 1.91 + 0.7)).toFloat()
            val pulse = abs(sin(t * 1.6 + i * 0.45)).toFloat()
            val towerH = h * (0.14f + seed * 0.34f + pulse * (0.08f + bass * 0.20f + energy * 0.10f)).coerceAtMost(0.78f)
            val left = i * bw + 2f
            val right = left + bw - 4f
            val top = horizonY - towerH
            val alpha = (85 + (seed * 95 + kick * 40)).toInt().coerceIn(50, 220)
            fillPaint.color = withAlpha(if (i % 2 == 0) palette.primary else palette.secondary, alpha)
            canvas.drawRect(left, top, right, horizonY, fillPaint)
            fillPaint.color = withAlpha(palette.glow, (140 + kick * 90).toInt().coerceIn(100, 255))
            canvas.drawRect(left, top, right, top + max(3f, h * 0.01f), fillPaint)
        }
    }

    private fun drawCrystalResonance(canvas: Canvas, cx: Float, cy: Float, minDim: Float, t: Double, bass: Float, kick: Float, mid: Float, palette: VoxelPalette, eco: Boolean) {
        val shells = if (eco) 4 else 7
        val sides = 6
        for (s in 0 until shells) {
            val radius = minDim * (0.09f + s * 0.065f) + bass * minDim * 0.055f + kick * minDim * 0.028f
            val rot = t * (if (s % 2 == 0) 0.42 else -0.34) + s * 0.24
            path.reset()
            for (v in 0 until sides) {
                val angle = rot + (v.toDouble() / sides) * PI * 2.0
                val x = cx + cos(angle).toFloat() * radius
                val y = cy + sin(angle).toFloat() * radius
                if (v == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            path.close()
            strokePaint.color = withAlpha(if (s % 2 == 0) palette.primary else palette.secondary, (210 - s * 22).coerceIn(55, 220))
            strokePaint.strokeWidth = 2.0f + mid * 2.2f + (if (s == 0) kick * 2f else 0f)
            canvas.drawPath(path, strokePaint)
        }
    }

    private fun drawStormEye(canvas: Canvas, cx: Float, cy: Float, minDim: Float, t: Double, bass: Float, kick: Float, energy: Float, palette: VoxelPalette, eco: Boolean) {
        val count = if (eco) 26 else 56
        for (i in 0 until count) {
            val frac = i.toFloat() / count
            val angle = i * 0.46 + t * (1.85 + bass * 0.9)
            val rad = minDim * (0.06f + frac * 0.44f) + kick * minDim * 0.04f
            val x = cx + cos(angle).toFloat() * rad
            val y = cy + sin(angle).toFloat() * rad * 0.62f
            val dotR = 2.0f + (1f - frac) * 3.8f + energy * 2.6f
            val alpha = ((1f - frac * 0.7f) * (170 + bass * 70)).toInt().coerceIn(30, 245)
            fillPaint.color = withAlpha(if (i % 3 == 0) palette.glow else if (i % 2 == 0) palette.primary else palette.secondary, alpha)
            canvas.drawCircle(x, y, dotR, fillPaint)
        }
    }

    private fun drawNeonBacklight(canvas: Canvas, w: Float, h: Float, cx: Float, cy: Float, t: Double, bass: Float, mid: Float, kick: Float, palette: VoxelPalette, eco: Boolean) {
        val bars = if (eco) 5 else 9
        val spread = h * 0.68f
        for (i in 0 until bars) {
            val norm = (i.toFloat() / (bars - 1)) - 0.5f
            val y = cy + norm * spread + sin(t * 1.5 + i).toFloat() * (8f + mid * 14f)
            val thickness = max(2f, (6f - abs(norm) * 5f) + kick * 5f)
            val alpha = ((1f - abs(norm)) * (165 + bass * 75)).toInt().coerceIn(40, 245)
            fillPaint.color = withAlpha(if (i % 2 == 0) palette.primary else palette.secondary, alpha)
            val halfW = w * (0.36f + (1f - abs(norm)) * 0.14f)
            canvas.drawRoundRect(cx - halfW, y - thickness, cx + halfW, y + thickness, thickness, thickness, fillPaint)
        }
        strokePaint.color = withAlpha(palette.glow, (95 + kick * 120).toInt().coerceIn(40, 230))
        strokePaint.strokeWidth = 2f + bass * 3f
        canvas.drawCircle(cx, cy, min(w, h) * (0.18f + bass * 0.08f), strokePaint)
    }

    private fun drawRedlineBurnout(canvas: Canvas, w: Float, h: Float, cx: Float, cy: Float, minDim: Float, t: Double, bass: Float, kick: Float, energy: Float, palette: VoxelPalette, eco: Boolean) {
        val arcs = if (eco) 4 else 8
        for (i in 0 until arcs) {
            val r = minDim * (0.18f + i * 0.048f)
            val sweep = 110f + (bass * 95f + kick * 55f)
            val start = ((t * (70 + i * 18)) + i * 45).toFloat() % 360f
            strokePaint.color = withAlpha(if (i % 2 == 0) palette.primary else palette.secondary, (185 - i * 14).coerceIn(60, 230))
            strokePaint.strokeWidth = 3f + energy * 2.5f
            canvas.drawArc(cx - r, cy - r, cx + r, cy + r, start, sweep, false, strokePaint)
        }
        val streaks = if (eco) 8 else 16
        for (s in 0 until streaks) {
            val progress = ((t * 1.4 + s * 0.19) % 1.0).toFloat()
            val y = h * ((s * 0.618f) % 1f)
            val x = progress * (w + 180f) - 180f
            fillPaint.color = withAlpha(palette.glow, ((1f - progress) * 145).toInt().coerceIn(20, 180))
            canvas.drawRect(x, y, x + 70f + bass * 110f, y + 2.5f, fillPaint)
        }
    }

    private fun drawJetVapor(canvas: Canvas, w: Float, h: Float, t: Double, bass: Float, mid: Float, energy: Float, palette: VoxelPalette, eco: Boolean) {
        val ribbons = if (eco) 4 else 7
        val stepX = if (eco) 36f else 18f
        for (r in 0 until ribbons) {
            val baseY = h * (0.18f + r * 0.11f)
            path.reset()
            var x = 0f
            var first = true
            while (x <= w + stepX) {
                val y = baseY + sin(x * 0.012 + t * (1.8 + r * 0.25) + r).toFloat() * (18f + mid * 28f + bass * 16f)
                if (first) { path.moveTo(x, y); first = false } else path.lineTo(x, y)
                x += stepX
            }
            strokePaint.color = withAlpha(if (r % 2 == 0) palette.primary else palette.secondary, (125 + energy * 75).toInt().coerceIn(45, 220))
            strokePaint.strokeWidth = 2.5f + (r % 3) * 1.4f + bass * 2f
            canvas.drawPath(path, strokePaint)
        }
    }

    private fun drawCinderRider(canvas: Canvas, w: Float, h: Float, t: Double, bass: Float, kick: Float, energy: Float, palette: VoxelPalette, eco: Boolean) {
        val count = if (eco) 22 else 48
        for (i in 0 until count) {
            val life = ((t * (0.28 + (i % 5) * 0.07) + i * 0.13) % 1.0).toFloat()
            val x = (w * ((i * 0.37f) % 1f)) + sin(t * 2.1 + i).toFloat() * (22f + bass * 24f)
            val y = h * (1f - life)
            val r = (2f + (1f - life) * 5f + kick * 3.5f)
            val alpha = ((1f - life) * (175 + energy * 65)).toInt().coerceIn(25, 245)
            fillPaint.color = withAlpha(if (i % 3 == 0) palette.glow else if (i % 2 == 0) palette.primary else palette.secondary, alpha)
            canvas.drawCircle(x, y, r, fillPaint)
        }
    }

    private fun drawSnowGlobe(canvas: Canvas, cx: Float, cy: Float, minDim: Float, t: Double, bass: Float, mid: Float, kick: Float, palette: VoxelPalette, eco: Boolean) {
        val domeR = minDim * (0.37f + bass * 0.035f)
        strokePaint.color = withAlpha(palette.glow, (120 + kick * 100).toInt().coerceIn(80, 240))
        strokePaint.strokeWidth = 3f
        canvas.drawCircle(cx, cy, domeR, strokePaint)
        val flakes = if (eco) 24 else 56
        for (i in 0 until flakes) {
            val fy = ((t * (0.14 + (i % 4) * 0.04) + i * 0.21) % 1.0).toFloat()
            val angle = i * 1.37 + sin(t + i) * 0.25
            val dist = domeR * (0.2f + ((i * 0.19f) % 0.72f))
            val x = cx + cos(angle).toFloat() * dist
            val y = cy - domeR * 0.85f + fy * domeR * 1.7f
            if ((x - cx) * (x - cx) + (y - cy) * (y - cy) <= domeR * domeR * 0.94f) {
                fillPaint.color = withAlpha(if (i % 4 == 0) palette.secondary else palette.glow, (150 + mid * 75).toInt().coerceIn(80, 245))
                canvas.drawCircle(x, y, 2f + (i % 3) * 1.1f + kick * 1.2f, fillPaint)
            }
        }
    }

    private fun drawAuroraDrift(canvas: Canvas, w: Float, h: Float, t: Double, bass: Float, mid: Float, energy: Float, palette: VoxelPalette, eco: Boolean) {
        val layers = if (eco) 2 else 4
        val stepX = if (eco) 40f else 22f
        for (l in 0 until layers) {
            path.reset()
            val topBase = h * (0.16f + l * 0.14f)
            path.moveTo(0f, h)
            var x = 0f
            while (x <= w + stepX) {
                val wave = sin(x * 0.008 + t * (0.7 + l * 0.18) + l * 1.4).toFloat()
                val y = topBase + wave * (34f + mid * 38f + bass * 20f)
                path.lineTo(x, y)
                x += stepX
            }
            path.lineTo(w, h)
            path.close()
            fillPaint.shader = LinearGradient(
                0f, topBase - 40f, 0f, h * 0.92f,
                withAlpha(if (l % 2 == 0) palette.primary else palette.secondary, (70 + energy * 45).toInt().coerceIn(35, 130)),
                Color.TRANSPARENT,
                Shader.TileMode.CLAMP,
            )
            canvas.drawPath(path, fillPaint)
            fillPaint.shader = null
        }
    }

    private fun drawSolarLattice(canvas: Canvas, w: Float, h: Float, cx: Float, cy: Float, t: Double, bass: Float, kick: Float, mid: Float, palette: VoxelPalette, eco: Boolean) {
        val step = if (eco) 68f else 42f
        var y = 0f
        while (y <= h + step) {
            var x = 0f
            while (x <= w + step) {
                val dx = x - cx
                val dy = y - cy
                val dist = kotlin.math.sqrt(dx * dx + dy * dy)
                val pulse = abs(sin(dist * 0.02 - t * 2.2)).toFloat()
                val r = 2.2f + pulse * (4.5f + bass * 4.5f + kick * 2.5f)
                fillPaint.color = withAlpha(if (pulse > 0.65f) palette.glow else palette.primary, (65 + pulse * 145 + mid * 35).toInt().coerceIn(30, 235))
                canvas.drawCircle(x, y, r, fillPaint)
                x += step
            }
            y += step
        }
    }

    private fun drawDeepPulse(canvas: Canvas, cx: Float, cy: Float, minDim: Float, t: Double, bass: Float, kick: Float, energy: Float, palette: VoxelPalette, eco: Boolean) {
        val ripples = if (eco) 3 else 6
        for (i in 0 until ripples) {
            val p = ((t * 0.25 + i.toDouble() / ripples) % 1.0).toFloat()
            val rad = minDim * (0.06f + p * 0.56f + bass * 0.04f)
            val alpha = ((1f - p) * (155 + energy * 60)).toInt().coerceIn(10, 220)
            strokePaint.color = withAlpha(if (i % 2 == 0) palette.primary else palette.secondary, alpha)
            strokePaint.strokeWidth = 2f + (1f - p) * (4f + kick * 3f)
            canvas.drawCircle(cx, cy, rad, strokePaint)
        }
    }

    private fun withAlpha(color: Int, alpha: Int): Int =
        Color.argb(alpha.coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))
}

@Composable
fun VoxelWallBackdrop(
    state: VoxelStudioState,
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val renderer = remember { VoxelSceneRenderer() }
    var elapsed by remember { mutableDoubleStateOf(0.0) }
    val palette = state.effectivePalette()
    val powerSaverActive = remember(context, state.autoBatterySaver) {
        if (!state.autoBatterySaver) false
        else runCatching {
            (context.getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isPowerSaveMode == true
        }.getOrDefault(false)
    }
    val effectiveEco = state.reactivity.energySaver || powerSaverActive

    DisposableEffect(isPlaying) {
        FluidRhythmEngine.setSourceEnabled("voxel_wall", isPlaying)
        onDispose { FluidRhythmEngine.setSourceEnabled("voxel_wall", false) }
    }

    LaunchedEffect(isPlaying, effectiveEco) {
        var lastNanos = withFrameNanos { it }
        val minStepMs = if (effectiveEco) 50L else 16L
        while (true) {
            val now = withFrameNanos { it }
            val dtMs = (now - lastNanos) / 1_000_000L
            if (dtMs >= minStepMs) {
                val dtSec = (dtMs / 1000f).coerceIn(0.001f, 0.1f)
                lastNanos = now
                if (isPlaying) {
                    FluidRhythmEngine.tick(dtSec, true)
                }
                elapsed += dtSec * if (isPlaying) 1.0 else 0.35
            }
        }
    }

    ComposeCanvas(modifier = modifier) {
        val frame = VoxelAudioFrame(
            bass = if (isPlaying) max(FluidRhythmEngine.bassEnergy, FluidRhythmEngine.currentRhythmValue * 0.85f) else 0.18f,
            mid = if (isPlaying) max(FluidRhythmEngine.vocalEnergy, FluidRhythmEngine.currentRhythmValue * 0.65f) else 0.14f,
            kick = if (isPlaying) FluidRhythmEngine.kickPulse else 0f,
            energy = if (isPlaying) max(FluidRhythmEngine.overallEnergy, FluidRhythmEngine.currentRhythmValue) else 0.15f,
        )
        drawIntoCanvas { canvas ->
            renderer.draw(
                canvas = canvas.nativeCanvas,
                width = size.width.toInt(),
                height = size.height.toInt(),
                scene = state.scene,
                palette = palette,
                reactivity = state.reactivity,
                audio = frame,
                timeSeconds = elapsed,
                forceEnergySaver = powerSaverActive,
            )
        }
    }
}
