package com.lastwave.app.ui.player

import android.animation.ValueAnimator
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.lastwave.app.playback.edgelight.EdgeAudioSnapshot
import com.lastwave.app.playback.edgelight.NetherFlowAudioEngine
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

enum class VisualizerStyle(val id: String, val label: String) {
    OFF("off", "Off"),
    SPECTRUM_BARS("spectrum", "Spectrum Bars"),
    WAVEFORM("waveform", "Wave"),
    HALO_RING("halo", "Halo Ring");

    companion object {
        fun fromId(id: String?): VisualizerStyle =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: OFF
    }
}

@Immutable
data class LiquidGlassTuning(
    val blurScale: Float = 1.0f,
    val alphaScale: Float = 1.0f,
    val flatFallback: Boolean = false,
)

/**
 * Pure policy for Now Playing looping background video: automatically falls
 * back to static artwork on low-RAM devices, battery saver, or backgrounded UI.
 */
object VideoBackgroundPolicy {
    fun shouldPlayVideo(
        optInEnabled: Boolean,
        isLowRamDevice: Boolean,
        isBatterySaver: Boolean,
        isForeground: Boolean,
    ): Boolean = optInEnabled && !isLowRamDevice && !isBatterySaver && isForeground
}

private const val CROWN_SAMPLES = 96
private const val SPECTRUM_TOP_FRACTION = 0.88f

/**
 * Preallocated state & gradient cache for zero-allocation 60–120 Hz DrawScope rendering.
 * Driven by [NetherFlowAudioEngine]'s latency-aligned 1024-pt Radix-2 FFT.
 */
internal class SpectrumRenderBuffers(val count: Int = NetherFlowAudioEngine.BAND_COUNT) {
    val display = FloatArray(count)
    val smoothDisplay = FloatArray(count)
    val echo = FloatArray(count)
    val smoothEcho = FloatArray(count)
    val peak = FloatArray(count)
    val peakVel = FloatArray(count)
    val peakHold = FloatArray(count)

    val primaryPath = Path()
    val echoPath = Path()
    val fillPath = Path()
    val tmpPos = FloatArray(2)
    val tmpNorm = FloatArray(2)
    val crownX = FloatArray(CROWN_SAMPLES)
    val crownY = FloatArray(CROWN_SAMPLES)

    // Cached brushes prevent per-frame Brush + List allocations inside 90–120 Hz DrawScope.
    private var mirrorBrush: Brush? = null
    private var mirrorKey = BrushKey()

    private var studioBrush: Brush? = null
    private var studioKey = BrushKey()

    private var ribbonFillBrush: Brush? = null
    private var ribbonFillKey = BrushKey()

    private var ribbonStrokeBrush: Brush? = null
    private var ribbonStrokeKey = BrushKey()

    private var crownStrokeBrush: Brush? = null
    private var crownStrokeKey = BrushKey()

    private var crownGlowBrush: Brush? = null
    private var crownGlowKey = BrushKey()

    private data class BrushKey(
        var a: Float = Float.NaN,
        var b: Float = Float.NaN,
        var c: Float = Float.NaN,
        var d: Float = Float.NaN,
        var primaryArgb: Int = 0,
        var secondaryArgb: Int = 0,
        var flag: Boolean = false,
    ) {
        fun matches(
            a: Float,
            b: Float,
            c: Float,
            d: Float,
            primaryArgb: Int,
            secondaryArgb: Int,
            flag: Boolean = false,
        ): Boolean =
            this.a == a && this.b == b && this.c == c && this.d == d &&
                this.primaryArgb == primaryArgb && this.secondaryArgb == secondaryArgb &&
                this.flag == flag

        fun set(
            a: Float,
            b: Float,
            c: Float,
            d: Float,
            primaryArgb: Int,
            secondaryArgb: Int,
            flag: Boolean = false,
        ) {
            this.a = a
            this.b = b
            this.c = c
            this.d = d
            this.primaryArgb = primaryArgb
            this.secondaryArgb = secondaryArgb
            this.flag = flag
        }
    }

    fun clear() {
        display.fill(0f)
        smoothDisplay.fill(0f)
        echo.fill(0f)
        smoothEcho.fill(0f)
        peak.fill(0f)
        peakVel.fill(0f)
        peakHold.fill(0f)
        primaryPath.reset()
        echoPath.reset()
        fillPath.reset()
    }

    fun mirrorGradient(top: Float, bottom: Float, primary: Color, secondary: Color): Brush {
        val pArgb = primary.toArgb()
        val sArgb = secondary.toArgb()
        val existing = mirrorBrush
        if (existing != null && mirrorKey.matches(top, bottom, 0f, 0f, pArgb, sArgb)) return existing
        val created = Brush.verticalGradient(
            colors = listOf(secondary.copy(alpha = 0.94f), primary.copy(alpha = 0.62f), secondary.copy(alpha = 0.94f)),
            startY = top,
            endY = bottom,
        )
        mirrorKey.set(top, bottom, 0f, 0f, pArgb, sArgb)
        mirrorBrush = created
        return created
    }

    fun studioGradient(top: Float, bottom: Float, primary: Color, secondary: Color, bottomFade: Boolean): Brush {
        val pArgb = primary.toArgb()
        val sArgb = secondary.toArgb()
        val existing = studioBrush
        if (existing != null && studioKey.matches(top, bottom, 0f, 0f, pArgb, sArgb, bottomFade)) return existing
        val created = Brush.verticalGradient(
            colors = listOf(
                secondary.copy(alpha = 0.96f),
                primary.copy(alpha = if (bottomFade) 0.48f else 0.80f),
                primary.copy(alpha = if (bottomFade) 0.08f else 0.48f),
            ),
            startY = top,
            endY = bottom,
        )
        studioKey.set(top, bottom, 0f, 0f, pArgb, sArgb, bottomFade)
        studioBrush = created
        return created
    }

    fun ribbonFillGradient(top: Float, bottom: Float, primary: Color, secondary: Color): Brush {
        val pArgb = primary.toArgb()
        val sArgb = secondary.toArgb()
        val existing = ribbonFillBrush
        if (existing != null && ribbonFillKey.matches(top, bottom, 0f, 0f, pArgb, sArgb)) return existing
        val created = Brush.verticalGradient(
            colors = listOf(primary.copy(alpha = 0.54f), secondary.copy(alpha = 0.22f), Color.Transparent),
            startY = top,
            endY = bottom,
        )
        ribbonFillKey.set(top, bottom, 0f, 0f, pArgb, sArgb)
        ribbonFillBrush = created
        return created
    }

    fun ribbonStrokeGradient(left: Float, right: Float, primary: Color, secondary: Color): Brush {
        val pArgb = primary.toArgb()
        val sArgb = secondary.toArgb()
        val existing = ribbonStrokeBrush
        if (existing != null && ribbonStrokeKey.matches(left, right, 0f, 0f, pArgb, sArgb)) return existing
        val created = Brush.horizontalGradient(
            colors = listOf(secondary.copy(alpha = 0.56f), primary, secondary.copy(alpha = 0.56f)),
            startX = left,
            endX = right,
        )
        ribbonStrokeKey.set(left, right, 0f, 0f, pArgb, sArgb)
        ribbonStrokeBrush = created
        return created
    }

    fun crownStrokeGradient(rect: Rect, primary: Color, secondary: Color): Brush {
        val pArgb = primary.toArgb()
        val sArgb = secondary.toArgb()
        val existing = crownStrokeBrush
        if (existing != null && crownStrokeKey.matches(rect.left, rect.top, rect.right, rect.bottom, pArgb, sArgb)) {
            return existing
        }
        val created = Brush.linearGradient(
            colors = listOf(primary, secondary),
            start = rect.topLeft,
            end = rect.bottomRight,
        )
        crownStrokeKey.set(rect.left, rect.top, rect.right, rect.bottom, pArgb, sArgb)
        crownStrokeBrush = created
        return created
    }

    fun crownGlowGradient(rect: Rect, primary: Color, secondary: Color): Brush {
        val pArgb = primary.toArgb()
        val sArgb = secondary.toArgb()
        val existing = crownGlowBrush
        if (existing != null && crownGlowKey.matches(rect.left, rect.top, rect.right, rect.bottom, pArgb, sArgb)) {
            return existing
        }
        val created = Brush.linearGradient(
            colors = listOf(primary.copy(alpha = 0.30f), secondary.copy(alpha = 0.30f)),
            start = rect.topLeft,
            end = rect.bottomRight,
        )
        crownGlowKey.set(rect.left, rect.top, rect.right, rect.bottom, pArgb, sArgb)
        crownGlowBrush = created
        return created
    }

    /** Linearly interpolates [source] at normalized position [norm] in [0, 1] across the active spectrum span. */
    fun sampleLinear(source: FloatArray, norm: Float, topFraction: Float = SPECTRUM_TOP_FRACTION): Float {
        if (count <= 0) return 0f
        if (count == 1) return source[0].takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0f
        val safeNorm = if (norm.isFinite()) norm.coerceIn(0f, 1f) else 0f
        val maxIdx = (count - 1) * topFraction.coerceIn(0.1f, 1f)
        val pos = (safeNorm * maxIdx).coerceIn(0f, (count - 1).toFloat())
        val i0 = floor(pos).toInt().coerceIn(0, count - 1)
        val i1 = min(count - 1, i0 + 1)
        val frac = pos - i0
        val v0 = if (source[i0].isFinite()) source[i0] else 0f
        val v1 = if (source[i1].isFinite()) source[i1] else 0f
        return (v0 + (v1 - v0) * frac).coerceIn(0f, 1f)
    }

    fun sampleDisplay(norm: Float, topFraction: Float = SPECTRUM_TOP_FRACTION): Float =
        sampleLinear(display, norm, topFraction)

    fun sampleSmoothDisplay(norm: Float, topFraction: Float = SPECTRUM_TOP_FRACTION): Float =
        sampleLinear(smoothDisplay, norm, topFraction)

    fun sampleSmoothEcho(norm: Float, topFraction: Float = SPECTRUM_TOP_FRACTION): Float =
        sampleLinear(smoothEcho, norm, topFraction)

    fun samplePeak(norm: Float, topFraction: Float = SPECTRUM_TOP_FRACTION): Float =
        sampleLinear(peak, norm, topFraction)

    fun update(snapshot: EdgeAudioSnapshot, dtSec: Float, peakHoldEnabled: Boolean): Float {
        val dt = if (dtSec.isFinite()) dtSec.coerceIn(0.001f, 0.08f) else 1f / 60f
        val attack = 1f - exp(-dt / 0.040f)
        val release = 1f - exp(-dt / 0.160f)
        val echoAttack = 1f - exp(-dt / 0.11f)
        val echoRelease = 1f - exp(-dt / 0.34f)
        var maxEnergy = if (snapshot.kick.isFinite()) snapshot.kick.coerceIn(0f, 1f) else 0f
        for (i in 0 until count) {
            val rawTarget = snapshot.bands[i]
            val target = if (rawTarget.isFinite()) rawTarget.coerceIn(0f, 1f) else 0f
            val cur = display[i]
            val next = (cur + (target - cur) * if (target > cur) attack else release).coerceIn(0f, 1f)
            display[i] = next
            if (next > maxEnergy) maxEnergy = next

            val rawEcho = snapshot.slow[i]
            val eTarget = if (rawEcho.isFinite()) rawEcho.coerceIn(0f, 1f) else 0f
            val eCur = echo[i]
            echo[i] = (eCur + (eTarget - eCur) * if (eTarget > eCur) echoAttack else echoRelease).coerceIn(0f, 1f)

            if (peakHoldEnabled) {
                if (next >= peak[i]) {
                    peak[i] = next
                    peakVel[i] = 0f
                    peakHold[i] = 0.22f
                } else if (peakHold[i] > 0f) {
                    peakHold[i] -= dt
                } else {
                    peakVel[i] += 0.92f * dt
                    peak[i] = max(next, peak[i] - peakVel[i] * dt)
                }
                // Include peak markers so pause settling finishes dropping dots instead of freezing them.
                if (peak[i] > maxEnergy) maxEnergy = peak[i]
            } else {
                peak[i] = 0f
                peakVel[i] = 0f
                peakHold[i] = 0f
            }
        }
        // 3-tap Gaussian spatial pass (0.25 / 0.50 / 0.25) gives silky curves with zero lag.
        for (i in 0 until count) {
            val l = if (i > 0) i - 1 else 0
            val r = if (i < count - 1) i + 1 else count - 1
            smoothDisplay[i] = display[l] * 0.25f + display[i] * 0.50f + display[r] * 0.25f
            smoothEcho[i] = echo[l] * 0.25f + echo[i] * 0.50f + echo[r] * 0.25f
        }
        return maxEnergy
    }
}

/**
 * Live latency-aligned audio spectrum for LastWave's OG Now Playing player.
 * Uses [NetherFlowAudioEngine]'s zero-permission 1024-pt FFT (64 perceptual log bands,
 * adaptive AGC, kick transient detector) and adapts to the artwork palette + light/dark mode.
 */
@Composable
internal fun LivePlayerSpectrumOverlay(
    settings: PlayerSpectrumSettings,
    isPlaying: Boolean,
    primaryColor: Color,
    isLightSurface: Boolean,
    modifier: Modifier = Modifier,
    sourceId: String = "og_player_spectrum",
    coverBounds: (() -> Rect?)? = null,
    coverScale: () -> Float = { 1f },
    coverTranslationX: () -> Float = { 0f },
    coverRotationDeg: () -> Float = { 0f },
    coverAlpha: () -> Float = { 1f },
    coverCornerRadius: Dp = 22.dp,
    coverCornerPx: ((Size) -> Float)? = null,
    heroBottomPx: () -> Float = { 0f },
    allowArtworkPlacement: () -> Boolean = { true },
) {
    if (!settings.enabled) return

    val lifecycleOwner = LocalLifecycleOwner.current
    var isResumed by remember(lifecycleOwner) {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }
    var animatorsEnabled by remember { mutableStateOf(ValueAnimator.areAnimatorsEnabled()) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    isResumed = true
                    animatorsEnabled = ValueAnimator.areAnimatorsEnabled()
                }
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> isResumed = false
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val active = isPlaying && isResumed && animatorsEnabled
    DisposableEffect(sourceId, active) {
        NetherFlowAudioEngine.setSourceActive(sourceId, active)
        onDispose { NetherFlowAudioEngine.setSourceActive(sourceId, false) }
    }

    val hearing = remember(sourceId) { NetherFlowAudioEngine.HearingState() }
    val snapshot = remember(sourceId) { EdgeAudioSnapshot() }
    val buffers = remember(sourceId) { SpectrumRenderBuffers() }
    var frameTick by remember { mutableLongStateOf(0L) }

    LaunchedEffect(active, animatorsEnabled, settings.beatPulse, settings.peakHold) {
        if (!animatorsEnabled) {
            buffers.clear()
            frameTick++
            return@LaunchedEffect
        }
        var lastNanos = 0L
        var quietFrames = 0
        while (true) {
            withFrameNanos { now ->
                val dt = if (lastNanos == 0L) 1f / 60f else ((now - lastNanos) / 1_000_000_000f).coerceIn(0.001f, 0.08f)
                lastNanos = now
                NetherFlowAudioEngine.step(
                    state = hearing,
                    out = snapshot,
                    dtSec = dt,
                    isPlaying = active,
                    reactiveBeatPulse = settings.beatPulse,
                    simulatePulse = false,
                )
                val peakEnergy = buffers.update(snapshot, dt, settings.peakHold)
                frameTick++
                if (!active && peakEnergy < 0.004f) quietFrames++ else quietFrames = 0
            }
            // Snap tiny tail cleanly to zero once settled after pausing, then stop frame callbacks.
            if (!active && quietFrames > 8) {
                buffers.clear()
                snapshot.kick = 0f
                frameTick++
                break
            }
        }
    }

    val secondaryColor = remember(primaryColor, isLightSurface) {
        Color(NetherFlowAudioEngine.harmonizeSecondaryArgb(primaryColor.toArgb(), isLightSurface = isLightSurface))
    }

    Canvas(modifier = modifier) {
        if (frameTick < 0L) return@Canvas
        val wantsArtwork = settings.placement == PlayerSpectrumPlacement.AROUND_ARTWORK
        val rawRect = if (wantsArtwork) coverBounds?.invoke() else null
        val canAttachArt = wantsArtwork && allowArtworkPlacement() && rawRect != null && !rawRect.isEmpty
        val effectivePlacement = if (wantsArtwork && !canAttachArt) {
            PlayerSpectrumPlacement.BOTTOM
        } else {
            settings.placement
        }

        val artAlpha = if (effectivePlacement == PlayerSpectrumPlacement.AROUND_ARTWORK) {
            coverAlpha().coerceIn(0f, 1f)
        } else 1f
        if (effectivePlacement == PlayerSpectrumPlacement.AROUND_ARTWORK && artAlpha <= 0.01f) {
            return@Canvas
        }

        val scale = coverScale().coerceIn(0.5f, 1.3f)
        val scaledCoverRect = if (rawRect != null && effectivePlacement == PlayerSpectrumPlacement.AROUND_ARTWORK) {
            val tx = coverTranslationX()
            val halfW = rawRect.width * 0.5f * scale
            val halfH = rawRect.height * 0.5f * scale
            val cx = rawRect.center.x + tx
            val cy = rawRect.center.y
            Rect(cx - halfW, cy - halfH, cx + halfW, cy + halfH)
        } else null
        val baseCornerPx = if (rawRect != null) {
            coverCornerPx?.invoke(rawRect.size) ?: coverCornerRadius.toPx()
        } else {
            coverCornerRadius.toPx()
        }
        val rotDeg = if (effectivePlacement == PlayerSpectrumPlacement.AROUND_ARTWORK) {
            val r = coverRotationDeg()
            if (r.isFinite()) r else 0f
        } else 0f

        drawLiveSpectrum(
            style = settings.style,
            placement = effectivePlacement,
            buffers = buffers,
            kick = if (settings.beatPulse) snapshot.kick else 0f,
            intensity = settings.intensity.coerceIn(0.35f, 1f),
            peakHold = settings.peakHold,
            glowEnabled = settings.glowEnabled,
            primaryColor = primaryColor,
            secondaryColor = secondaryColor,
            isLightSurface = isLightSurface,
            coverRect = scaledCoverRect,
            coverCornerPx = baseCornerPx * scale,
            coverRotationDeg = rotDeg,
            alphaMultiplier = artAlpha,
            sleeveBottomPx = heroBottomPx(),
        )
    }
}

/**
 * Shared drawing routine used by both [LivePlayerSpectrumOverlay] (live FFT) and
 * [LiveSpectrumDialog] (animated 118 BPM preview cards).
 */
internal fun DrawScope.drawLiveSpectrum(
    style: PlayerSpectrumStyle,
    placement: PlayerSpectrumPlacement,
    buffers: SpectrumRenderBuffers,
    kick: Float,
    intensity: Float,
    peakHold: Boolean,
    glowEnabled: Boolean,
    primaryColor: Color,
    secondaryColor: Color,
    isLightSurface: Boolean,
    coverRect: Rect? = null,
    coverCornerPx: Float = 0f,
    coverRotationDeg: Float = 0f,
    alphaMultiplier: Float = 1f,
    sleeveBottomPx: Float = 0f,
    isPreview: Boolean = false,
) {
    val safeKick = if (kick.isFinite()) kick.coerceIn(0f, 1f) else 0f
    val safeIntensity = if (intensity.isFinite()) intensity.coerceIn(0.35f, 1f) else 0.82f
    val alphaBase = ((if (isLightSurface) 0.72f else 0.90f) * safeIntensity * alphaMultiplier).coerceIn(0f, 1f)
    if (alphaBase <= 0.005f) return
    val kickBoost = 1f + safeKick * 0.14f

    if (placement == PlayerSpectrumPlacement.AROUND_ARTWORK && coverRect != null && !coverRect.isEmpty) {
        val drawBlock: DrawScope.() -> Unit = {
            if (style == PlayerSpectrumStyle.HALO_RING || style == PlayerSpectrumStyle.FLUID_RIBBON) {
                drawRoundedRectCrown(
                    rect = coverRect,
                    cornerPx = coverCornerPx,
                    buffers = buffers,
                    kick = safeKick,
                    intensity = safeIntensity,
                    glowEnabled = glowEnabled,
                    primary = primaryColor,
                    secondary = secondaryColor,
                    alphaBase = alphaBase,
                    smoothCurve = style == PlayerSpectrumStyle.FLUID_RIBBON,
                )
            } else {
                drawRoundedRectBars(
                    rect = coverRect,
                    cornerPx = coverCornerPx,
                    buffers = buffers,
                    kick = safeKick,
                    intensity = safeIntensity,
                    peakHold = peakHold,
                    glowEnabled = glowEnabled,
                    primary = primaryColor,
                    secondary = secondaryColor,
                    alphaBase = alphaBase,
                    mirrored = style == PlayerSpectrumStyle.MIRROR_CAPSULES,
                )
            }
        }
        if (abs(coverRotationDeg) > 0.05f) {
            rotate(degrees = coverRotationDeg, pivot = coverRect.center, block = drawBlock)
        } else {
            drawBlock()
        }
        return
    }

    val bandTop: Float
    val bandHeight: Float
    val padX: Float
    val usableW: Float
    val wide = !isPreview && size.width > size.height * 1.15f
    val effectiveAlphaBase = if (wide && placement != PlayerSpectrumPlacement.AROUND_ARTWORK) alphaBase * 0.84f else alphaBase
    when {
        isPreview -> {
            bandHeight = size.height * 0.78f
            bandTop = (size.height - bandHeight) * 0.5f
            padX = size.width * 0.06f
            usableW = (size.width - padX * 2f).coerceAtLeast(1f)
        }
        wide && placement == PlayerSpectrumPlacement.CENTER_BAND -> {
            // In landscape, tuck cleanly under the left artwork pane so it never cuts across right controls.
            bandHeight = (54.dp.toPx() * safeIntensity).coerceIn(28.dp.toPx(), 72.dp.toPx())
            bandTop = (size.height - bandHeight - 18.dp.toPx()).coerceAtLeast(16.dp.toPx())
            padX = 24.dp.toPx()
            usableW = (size.width * 0.42f).coerceAtLeast(120.dp.toPx())
        }
        wide -> {
            // Compact lower landscape stage so the spectrum frames controls instead of covering half the screen.
            bandHeight = (min(size.height * 0.25f, 108.dp.toPx()) * safeIntensity).coerceIn(48.dp.toPx(), 108.dp.toPx())
            bandTop = size.height - bandHeight
            padX = 24.dp.toPx()
            usableW = (size.width - padX * 2f).coerceAtLeast(1f)
        }
        placement == PlayerSpectrumPlacement.CENTER_BAND -> {
            bandHeight = (68.dp.toPx() * safeIntensity).coerceIn(32.dp.toPx(), 84.dp.toPx())
            val anchorBottom = if (sleeveBottomPx > 0f) sleeveBottomPx else size.height * 0.54f
            // Keep strip tucked just above the hero bottom edge so it never overlaps title/artist text.
            bandTop = (anchorBottom - bandHeight - 8.dp.toPx())
                .coerceIn(24.dp.toPx(), (size.height - bandHeight - 16.dp.toPx()).coerceAtLeast(24.dp.toPx()))
            padX = 28.dp.toPx()
            usableW = (size.width - padX * 2f).coerceAtLeast(1f)
        }
        else -> {
            bandHeight = (min(size.height * 0.20f, 168.dp.toPx()) * safeIntensity).coerceIn(82.dp.toPx(), 176.dp.toPx())
            bandTop = size.height - bandHeight
            padX = 0f
            usableW = (size.width - padX * 2f).coerceAtLeast(1f)
        }
    }

    when (style) {
        PlayerSpectrumStyle.MIRROR_CAPSULES -> drawMirrorCapsules(
            left = padX,
            top = bandTop,
            width = usableW,
            height = bandHeight,
            buffers = buffers,
            kickBoost = kickBoost,
            peakHold = peakHold,
            glowEnabled = glowEnabled,
            primary = primaryColor,
            secondary = secondaryColor,
            alphaBase = effectiveAlphaBase,
            barCount = if (isPreview) 28 else if (wide) 64 else 52,
        )
        PlayerSpectrumStyle.FLUID_RIBBON -> drawFluidRibbon(
            left = padX,
            top = bandTop,
            width = usableW,
            height = bandHeight,
            buffers = buffers,
            kick = safeKick,
            glowEnabled = glowEnabled,
            primary = primaryColor,
            secondary = secondaryColor,
            alphaBase = effectiveAlphaBase,
            bottomAnchored = placement == PlayerSpectrumPlacement.BOTTOM && !isPreview,
        )
        PlayerSpectrumStyle.STUDIO_BARS -> drawStudioBars(
            left = padX,
            top = bandTop,
            width = usableW,
            height = bandHeight,
            buffers = buffers,
            kickBoost = kickBoost,
            peakHold = peakHold,
            glowEnabled = glowEnabled,
            primary = primaryColor,
            secondary = secondaryColor,
            alphaBase = effectiveAlphaBase,
            barCount = if (isPreview) 24 else if (wide) 60 else 48,
            bottomFade = placement == PlayerSpectrumPlacement.BOTTOM && !isPreview,
        )
        PlayerSpectrumStyle.HALO_RING -> {
            val radius = if (isPreview) size.minDimension * 0.25f else min(usableW, bandHeight) * (if (wide) 0.34f else 0.31f)
            val cx = if (wide && placement == PlayerSpectrumPlacement.CENTER_BAND) padX + usableW * 0.5f else size.width * 0.5f
            val cy = if (isPreview) size.height * 0.5f else (bandTop + bandHeight * 0.50f).coerceIn(radius + 16.dp.toPx(), size.height - radius - 16.dp.toPx())
            drawCircularCrown(
                center = Offset(cx, cy),
                baseRadius = radius,
                maxSpike = if (isPreview) size.minDimension * 0.19f * safeIntensity else radius * (if (wide) 0.46f else 0.56f) * safeIntensity,
                buffers = buffers,
                kick = safeKick,
                peakHold = peakHold,
                glowEnabled = glowEnabled,
                primary = primaryColor,
                secondary = secondaryColor,
                alphaBase = effectiveAlphaBase,
                barCount = if (isPreview) 40 else 72,
            )
        }
    }
}

/** Symmetric bass-centered vertical capsules with gravity-falling peak dots. */
private fun DrawScope.drawMirrorCapsules(
    left: Float,
    top: Float,
    width: Float,
    height: Float,
    buffers: SpectrumRenderBuffers,
    kickBoost: Float,
    peakHold: Boolean,
    glowEnabled: Boolean,
    primary: Color,
    secondary: Color,
    alphaBase: Float,
    barCount: Int,
) {
    val midY = top + height * 0.5f
    val maxHalf = height * 0.42f
    val step = width / barCount
    val barW = (step * 0.50f).coerceAtLeast(2f)
    val radius = CornerRadius(barW * 0.5f, barW * 0.5f)
    val centerIdx = (barCount - 1) * 0.5f
    val normDenom = max(1f, centerIdx)
    val barBrush = buffers.mirrorGradient(top, top + height, primary, secondary)

    // Hairline center rail anchors the floating capsules cleanly.
    drawLine(
        color = primary.copy(alpha = (alphaBase * 0.22f).coerceIn(0f, 1f)),
        start = Offset(left, midY),
        end = Offset(left + width, midY),
        strokeWidth = 1.dp.toPx(),
    )

    for (i in 0 until barCount) {
        // Bass at center, highs fanning symmetrically outward with linear interpolation.
        val distNorm = abs(i - centerIdx) / normDenom
        val valAmp = (buffers.sampleDisplay(distNorm) * kickBoost).coerceIn(0f, 1f)
        val halfH = max(barW * 0.65f, valAmp * maxHalf)
        val x = left + i * step + (step - barW) * 0.5f

        if (glowEnabled && valAmp > 0.12f) {
            drawRoundRect(
                color = primary.copy(alpha = (alphaBase * 0.18f * valAmp).coerceIn(0f, 1f)),
                topLeft = Offset(x - barW * 0.45f, midY - halfH - 2.dp.toPx()),
                size = Size(barW * 1.9f, (halfH + 2.dp.toPx()) * 2f),
                cornerRadius = CornerRadius(barW, barW),
            )
        }
        drawRoundRect(
            brush = barBrush,
            topLeft = Offset(x, midY - halfH),
            size = Size(barW, halfH * 2f),
            cornerRadius = radius,
            alpha = alphaBase,
        )
        if (peakHold) {
            val pAmp = buffers.samplePeak(distNorm)
            if (pAmp > 0.08f) {
                val pHalf = max(halfH, pAmp * maxHalf) + barW * 0.72f
                val dotR = (barW * 0.40f).coerceAtLeast(1.4f)
                val dotColor = secondary.copy(alpha = (alphaBase * (0.45f + 0.50f * pAmp)).coerceIn(0f, 1f))
                drawCircle(dotColor, radius = dotR, center = Offset(x + barW * 0.5f, midY - pHalf))
                drawCircle(dotColor, radius = dotR, center = Offset(x + barW * 0.5f, midY + pHalf))
            }
        }
    }
}

/** Dual-layer silky frequency wave with folded bass center and trailing slow velvet echo. */
private fun DrawScope.drawFluidRibbon(
    left: Float,
    top: Float,
    width: Float,
    height: Float,
    buffers: SpectrumRenderBuffers,
    kick: Float,
    glowEnabled: Boolean,
    primary: Color,
    secondary: Color,
    alphaBase: Float,
    bottomAnchored: Boolean,
) {
    val samples = 65
    // Lift the resting baseline slightly when anchored at screen bottom so the stroke never halves.
    val baseY = if (bottomAnchored) top + height - 2.dp.toPx() else top + height * 0.86f
    val maxAmp = height * (if (bottomAnchored) 0.78f else 0.72f)
    val dx = width / (samples - 1)
    val centerIdx = (samples - 1) * 0.5f

    val pPath = buffers.primaryPath.apply { reset() }
    val ePath = buffers.echoPath.apply { reset() }
    val fPath = buffers.fillPath.apply { reset() }

    var prevPx = left
    var prevPy = baseY
    var prevEx = left
    var prevEy = baseY
    for (i in 0 until samples) {
        val x = left + i * dx
        val distNorm = abs(i - centerIdx) / centerIdx
        // Edge window tapers smoothly into the bezel so the ribbon never clips hard.
        val taper = 1f - distNorm * distNorm * 0.30f
        val pAmp = (buffers.sampleSmoothDisplay(distNorm) * taper * (1f + kick * 0.14f)).coerceIn(0f, 1f)
        val eAmp = (buffers.sampleSmoothEcho(distNorm) * taper * (1f + kick * 0.08f)).coerceIn(0f, 1f)
        val py = baseY - pAmp * maxAmp
        val ey = baseY - eAmp * maxAmp * 0.78f
        if (i == 0) {
            pPath.moveTo(x, py)
            ePath.moveTo(x, ey)
            fPath.moveTo(x, baseY)
            fPath.lineTo(x, py)
        } else {
            val midPx = (prevPx + x) * 0.5f
            val midPy = (prevPy + py) * 0.5f
            pPath.quadraticTo(prevPx, prevPy, midPx, midPy)
            fPath.quadraticTo(prevPx, prevPy, midPx, midPy)
            val midEx = (prevEx + x) * 0.5f
            val midEy = (prevEy + ey) * 0.5f
            ePath.quadraticTo(prevEx, prevEy, midEx, midEy)
        }
        prevPx = x; prevPy = py
        prevEx = x; prevEy = ey
    }
    pPath.lineTo(left + width, prevPy)
    ePath.lineTo(left + width, prevEy)
    fPath.lineTo(left + width, prevPy)
    fPath.lineTo(left + width, baseY)
    fPath.close()

    val fillBrush = buffers.ribbonFillGradient(top, baseY, primary, secondary)
    val strokeBrush = buffers.ribbonStrokeGradient(left, left + width, primary, secondary)

    // Velvet primary fill gradient fading seamlessly into the background.
    drawPath(
        path = fPath,
        brush = fillBrush,
        alpha = (alphaBase * (0.82f + kick * 0.18f)).coerceIn(0f, 1f),
    )

    // Soft echo stroke beneath the main crest.
    drawPath(
        path = ePath,
        color = secondary.copy(alpha = (alphaBase * 0.34f).coerceIn(0f, 1f)),
        style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round),
    )

    if (glowEnabled) {
        drawPath(
            path = pPath,
            color = primary.copy(alpha = (alphaBase * (0.28f + kick * 0.18f)).coerceIn(0f, 1f)),
            style = Stroke(width = 7.dp.toPx(), cap = StrokeCap.Round),
        )
    }

    drawPath(
        path = pPath,
        brush = strokeBrush,
        alpha = alphaBase,
        style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round),
    )
}

/** Crisp left-to-right 40 Hz–16 kHz equalizer bars with gravity peak caps. */
private fun DrawScope.drawStudioBars(
    left: Float,
    top: Float,
    width: Float,
    height: Float,
    buffers: SpectrumRenderBuffers,
    kickBoost: Float,
    peakHold: Boolean,
    glowEnabled: Boolean,
    primary: Color,
    secondary: Color,
    alphaBase: Float,
    barCount: Int,
    bottomFade: Boolean,
) {
    val step = width / barCount
    val barW = (step * 0.62f).coerceAtLeast(2f)
    val baseY = top + height
    val maxH = height * 0.86f
    val fillBrush = buffers.studioGradient(top, baseY, primary, secondary, bottomFade)
    val denom = max(1, barCount - 1).toFloat()

    // Subtle baseline floor anchors Studio Bars cleanly on both portrait & landscape stages.
    drawLine(
        color = primary.copy(alpha = (alphaBase * 0.18f).coerceIn(0f, 1f)),
        start = Offset(left, baseY - 1.dp.toPx()),
        end = Offset(left + width, baseY - 1.dp.toPx()),
        strokeWidth = 1.dp.toPx(),
    )

    for (i in 0 until barCount) {
        val norm = i.toFloat() / denom
        val amp = (buffers.sampleDisplay(norm, topFraction = 0.92f) * kickBoost).coerceIn(0f, 1f)
        val h = max(3f, amp * maxH)
        val x = left + i * step + (step - barW) * 0.5f
        val y = baseY - h

        if (glowEnabled && amp > 0.14f) {
            drawRoundRect(
                color = primary.copy(alpha = (alphaBase * 0.18f * amp).coerceIn(0f, 1f)),
                topLeft = Offset(x - 1.5.dp.toPx(), y - 2.dp.toPx()),
                size = Size(barW + 3.dp.toPx(), h + 2.dp.toPx()),
                cornerRadius = CornerRadius(barW * 0.7f, barW * 0.7f),
            )
        }
        drawRoundRect(
            brush = fillBrush,
            topLeft = Offset(x, y),
            size = Size(barW, h),
            cornerRadius = CornerRadius(barW * 0.42f, barW * 0.42f),
            alpha = alphaBase,
        )
        if (peakHold) {
            val pAmp = buffers.samplePeak(norm, topFraction = 0.92f)
            if (pAmp > 0.06f) {
                val capY = (baseY - pAmp * maxH - 3.dp.toPx()).coerceAtLeast(top)
                drawRoundRect(
                    color = secondary.copy(alpha = (alphaBase * 0.95f).coerceIn(0f, 1f)),
                    topLeft = Offset(x, capY),
                    size = Size(barW, 2.2.dp.toPx()),
                    cornerRadius = CornerRadius(1.dp.toPx(), 1.dp.toPx()),
                )
            }
        }
    }
}

/** Circular radial capsule crown for Bottom/Center/Preview placement of HALO_RING. */
private fun DrawScope.drawCircularCrown(
    center: Offset,
    baseRadius: Float,
    maxSpike: Float,
    buffers: SpectrumRenderBuffers,
    kick: Float,
    peakHold: Boolean,
    glowEnabled: Boolean,
    primary: Color,
    secondary: Color,
    alphaBase: Float,
    barCount: Int,
) {
    val pulsedR = baseRadius * (1f + kick * 0.06f)
    if (glowEnabled) {
        drawCircle(
            color = primary.copy(alpha = (alphaBase * (0.14f + kick * 0.16f)).coerceIn(0f, 1f)),
            radius = pulsedR + maxSpike * 0.22f,
            center = center,
            style = Stroke(width = 8.dp.toPx()),
        )
    }
    drawCircle(
        color = primary.copy(alpha = (alphaBase * 0.28f).coerceIn(0f, 1f)),
        radius = pulsedR,
        center = center,
        style = Stroke(width = 1.2.dp.toPx()),
    )
    val gapPx = 2.dp.toPx()
    val strokeW = (2f * PI.toFloat() * pulsedR / barCount * 0.50f).coerceIn(2f, 5.dp.toPx())
    for (i in 0 until barCount) {
        // Mirror around top so the crown stays visually balanced with zero seam.
        val t = i.toFloat() / barCount
        val folded = if (t <= 0.5f) t * 2f else (1f - t) * 2f
        val amp = (buffers.sampleDisplay(folded) * (1f + kick * 0.14f)).coerceIn(0f, 1f)
        val len = max(2.dp.toPx(), amp * maxSpike)
        val angle = t * 2.0 * PI - PI * 0.5
        val ca = cos(angle).toFloat()
        val sa = sin(angle).toFloat()
        val sx = center.x + ca * (pulsedR + gapPx)
        val sy = center.y + sa * (pulsedR + gapPx)
        val ex = center.x + ca * (pulsedR + gapPx + len)
        val ey = center.y + sa * (pulsedR + gapPx + len)
        val tint = lerp(primary, secondary, folded)
        drawLine(
            color = tint.copy(alpha = (alphaBase * (0.45f + 0.55f * amp)).coerceIn(0f, 1f)),
            start = Offset(sx, sy),
            end = Offset(ex, ey),
            strokeWidth = strokeW,
            cap = StrokeCap.Round,
        )
        if (peakHold) {
            val pAmp = buffers.samplePeak(folded)
            if (pAmp > 0.10f) {
                val pDist = pulsedR + gapPx + max(len, pAmp * maxSpike) + 3.dp.toPx()
                drawCircle(
                    color = secondary.copy(alpha = (alphaBase * 0.90f).coerceIn(0f, 1f)),
                    radius = strokeW * 0.42f,
                    center = Offset(center.x + ca * pDist, center.y + sa * pDist),
                )
            }
        }
    }
}

/**
 * Samples a point + outward unit normal along a rounded rectangle perimeter at normalized
 * distance [u] in [0, 1). Used to wrap the spectrum cleanly around LastWave's album sleeve.
 */
private fun sampleRoundedRect(
    rect: Rect,
    corner: Float,
    u: Float,
    outPos: FloatArray,
    outNorm: FloatArray,
) {
    val r = corner.coerceIn(0f, min(rect.width, rect.height) * 0.5f)
    val straightW = (rect.width - 2f * r).coerceAtLeast(0f)
    val straightH = (rect.height - 2f * r).coerceAtLeast(0f)
    val arc = (PI * 0.5 * r).toFloat()
    val perim = (2f * straightW + 2f * straightH + 4f * arc).coerceAtLeast(1e-3f)
    var d = ((u % 1f) + 1f) % 1f * perim

    // Top edge (L → R)
    if (d <= straightW) {
        outPos[0] = rect.left + r + d; outPos[1] = rect.top
        outNorm[0] = 0f; outNorm[1] = -1f
        return
    }
    d -= straightW
    // Top-right corner
    if (d <= arc && r > 0f) {
        val a = -PI * 0.5 + (d / arc) * PI * 0.5
        val ca = cos(a).toFloat(); val sa = sin(a).toFloat()
        outPos[0] = rect.right - r + ca * r; outPos[1] = rect.top + r + sa * r
        outNorm[0] = ca; outNorm[1] = sa
        return
    }
    d -= arc
    // Right edge (T → B)
    if (d <= straightH) {
        outPos[0] = rect.right; outPos[1] = rect.top + r + d
        outNorm[0] = 1f; outNorm[1] = 0f
        return
    }
    d -= straightH
    // Bottom-right corner
    if (d <= arc && r > 0f) {
        val a = (d / arc) * PI * 0.5
        val ca = cos(a).toFloat(); val sa = sin(a).toFloat()
        outPos[0] = rect.right - r + ca * r; outPos[1] = rect.bottom - r + sa * r
        outNorm[0] = ca; outNorm[1] = sa
        return
    }
    d -= arc
    // Bottom edge (R → L)
    if (d <= straightW) {
        outPos[0] = rect.right - r - d; outPos[1] = rect.bottom
        outNorm[0] = 0f; outNorm[1] = 1f
        return
    }
    d -= straightW
    // Bottom-left corner
    if (d <= arc && r > 0f) {
        val a = PI * 0.5 + (d / arc) * PI * 0.5
        val ca = cos(a).toFloat(); val sa = sin(a).toFloat()
        outPos[0] = rect.left + r + ca * r; outPos[1] = rect.bottom - r + sa * r
        outNorm[0] = ca; outNorm[1] = sa
        return
    }
    d -= arc
    // Left edge (B → T)
    if (d <= straightH) {
        outPos[0] = rect.left; outPos[1] = rect.bottom - r - d
        outNorm[0] = -1f; outNorm[1] = 0f
        return
    }
    d -= straightH
    // Top-left corner
    val a = PI + (if (arc > 0f) (d / arc).coerceIn(0f, 1f) else 0f) * PI * 0.5
    val ca = cos(a).toFloat(); val sa = sin(a).toFloat()
    outPos[0] = rect.left + r + ca * r; outPos[1] = rect.top + r + sa * r
    outNorm[0] = ca; outNorm[1] = sa
}

private fun DrawScope.drawRoundedRectBars(
    rect: Rect,
    cornerPx: Float,
    buffers: SpectrumRenderBuffers,
    kick: Float,
    intensity: Float,
    peakHold: Boolean,
    glowEnabled: Boolean,
    primary: Color,
    secondary: Color,
    alphaBase: Float,
    mirrored: Boolean,
) {
    val barCount = 72
    val gapPx = 5.dp.toPx()
    val maxSpike = 32.dp.toPx() * intensity
    val strokeW = ((rect.width + rect.height) * 2f / barCount * 0.44f).coerceIn(2.dp.toPx(), 4.dp.toPx())
    val pos = buffers.tmpPos
    val norm = buffers.tmpNorm
    val minDotLen = 2.dp.toPx()

    // Mirrored bars orbit a virtual baseline strictly outside the artwork so they never pierce inside.
    val mirrorBaseline = gapPx + maxSpike * 0.26f

    for (i in 0 until barCount) {
        val u = i.toFloat() / barCount
        val folded = if (u <= 0.5f) u * 2f else (1f - u) * 2f
        val amp = (buffers.sampleDisplay(folded) * (1f + kick * 0.14f)).coerceIn(0f, 1f)
        sampleRoundedRect(rect, cornerPx, u, pos, norm)

        val innerOff: Float
        val outerOff: Float
        if (mirrored) {
            val innerReach = min(maxSpike * 0.26f, amp * maxSpike * 0.32f)
            val outerReach = max(minDotLen, amp * maxSpike * 0.74f)
            innerOff = mirrorBaseline - innerReach
            outerOff = mirrorBaseline + outerReach
        } else {
            innerOff = gapPx
            outerOff = gapPx + max(minDotLen, amp * maxSpike)
        }
        val sx = pos[0] + norm[0] * innerOff
        val sy = pos[1] + norm[1] * innerOff
        val ex = pos[0] + norm[0] * outerOff
        val ey = pos[1] + norm[1] * outerOff
        val tint = lerp(primary, secondary, folded)
        if (glowEnabled && amp > 0.18f) {
            drawLine(
                color = tint.copy(alpha = (alphaBase * 0.22f * amp).coerceIn(0f, 1f)),
                start = Offset(sx, sy),
                end = Offset(ex, ey),
                strokeWidth = strokeW * 2.1f,
                cap = StrokeCap.Round,
            )
        }
        drawLine(
            color = tint.copy(alpha = (alphaBase * (0.45f + 0.55f * amp)).coerceIn(0f, 1f)),
            start = Offset(sx, sy),
            end = Offset(ex, ey),
            strokeWidth = strokeW,
            cap = StrokeCap.Round,
        )
        if (peakHold) {
            val pAmp = buffers.samplePeak(folded)
            if (pAmp > 0.12f) {
                val pDist = if (mirrored) {
                    max(outerOff, mirrorBaseline + pAmp * maxSpike * 0.74f) + 3.dp.toPx()
                } else {
                    max(outerOff, gapPx + pAmp * maxSpike) + 3.dp.toPx()
                }
                drawCircle(
                    color = secondary.copy(alpha = (alphaBase * 0.90f).coerceIn(0f, 1f)),
                    radius = strokeW * 0.45f,
                    center = Offset(pos[0] + norm[0] * pDist, pos[1] + norm[1] * pDist),
                )
            }
        }
    }
}

private fun DrawScope.drawRoundedRectCrown(
    rect: Rect,
    cornerPx: Float,
    buffers: SpectrumRenderBuffers,
    kick: Float,
    intensity: Float,
    glowEnabled: Boolean,
    primary: Color,
    secondary: Color,
    alphaBase: Float,
    smoothCurve: Boolean,
) {
    val gapPx = 4.dp.toPx()
    val maxSpike = 34.dp.toPx() * intensity
    val pPath = buffers.primaryPath.apply { reset() }
    val pos = buffers.tmpPos
    val norm = buffers.tmpNorm
    val cxArr = buffers.crownX
    val cyArr = buffers.crownY

    for (i in 0 until CROWN_SAMPLES) {
        val u = i.toFloat() / CROWN_SAMPLES
        val folded = if (u <= 0.5f) u * 2f else (1f - u) * 2f
        val rawAmp = if (smoothCurve) buffers.sampleSmoothDisplay(folded) else buffers.sampleSmoothEcho(folded)
        val amp = (rawAmp * (1f + kick * 0.15f)).coerceIn(0f, 1f)
        sampleRoundedRect(rect, cornerPx, u, pos, norm)
        val dist = gapPx + 2.dp.toPx() + amp * maxSpike
        cxArr[i] = pos[0] + norm[0] * dist
        cyArr[i] = pos[1] + norm[1] * dist
    }

    // Closed wrapping midpoint quadratic spline eliminates polygonal vertices and the u=0 seam.
    val lastIdx = CROWN_SAMPLES - 1
    pPath.moveTo((cxArr[lastIdx] + cxArr[0]) * 0.5f, (cyArr[lastIdx] + cyArr[0]) * 0.5f)
    for (i in 0 until CROWN_SAMPLES) {
        val next = if (i == lastIdx) 0 else i + 1
        pPath.quadraticTo(cxArr[i], cyArr[i], (cxArr[i] + cxArr[next]) * 0.5f, (cyArr[i] + cyArr[next]) * 0.5f)
    }
    pPath.close()

    if (glowEnabled) {
        val glowBrush = buffers.crownGlowGradient(rect, primary, secondary)
        drawPath(
            path = pPath,
            brush = glowBrush,
            alpha = (alphaBase * (0.78f + kick * 0.22f)).coerceIn(0f, 1f),
            style = Stroke(width = 8.dp.toPx(), cap = StrokeCap.Round),
        )
    }
    val strokeBrush = buffers.crownStrokeGradient(rect, primary, secondary)
    drawPath(
        path = pPath,
        brush = strokeBrush,
        alpha = alphaBase,
        style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round),
    )
}
