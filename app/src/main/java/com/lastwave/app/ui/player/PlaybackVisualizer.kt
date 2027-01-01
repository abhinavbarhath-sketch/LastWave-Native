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
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.lastwave.app.playback.edgelight.EdgeAudioSnapshot
import com.lastwave.app.playback.edgelight.NetherFlowAudioEngine
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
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

/**
 * Preallocated state for zero-allocation 60–120 Hz DrawScope rendering.
 * Driven by [NetherFlowAudioEngine]'s latency-aligned 1024-pt Radix-2 FFT.
 */
internal class SpectrumRenderBuffers(val count: Int = NetherFlowAudioEngine.BAND_COUNT) {
    val display = FloatArray(count)
    val echo = FloatArray(count)
    val peak = FloatArray(count)
    val peakVel = FloatArray(count)
    val peakHold = FloatArray(count)
    val primaryPath = Path()
    val echoPath = Path()
    val fillPath = Path()
    val glowPath = Path()

    fun update(snapshot: EdgeAudioSnapshot, dtSec: Float, peakHoldEnabled: Boolean): Float {
        val dt = dtSec.coerceIn(0.001f, 0.08f)
        val attack = 1f - exp(-dt / 0.042f)
        val release = 1f - exp(-dt / 0.165f)
        val echoAttack = 1f - exp(-dt / 0.11f)
        val echoRelease = 1f - exp(-dt / 0.34f)
        var maxEnergy = snapshot.kick
        for (i in 0 until count) {
            val target = snapshot.bands[i].coerceIn(0f, 1f)
            val cur = display[i]
            val next = cur + (target - cur) * if (target > cur) attack else release
            display[i] = next
            if (next > maxEnergy) maxEnergy = next

            val eCur = echo[i]
            val eTarget = snapshot.slow[i].coerceIn(0f, 1f)
            echo[i] = eCur + (eTarget - eCur) * if (eTarget > eCur) echoAttack else echoRelease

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
            } else {
                peak[i] = 0f
                peakVel[i] = 0f
                peakHold[i] = 0f
            }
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
    coverCornerRadius: Dp = 22.dp,
    heroBottomPx: () -> Float = { 0f },
    allowArtworkPlacement: Boolean = true,
) {
    if (!settings.enabled) return

    val lifecycleOwner = LocalLifecycleOwner.current
    var isResumed by remember { mutableStateOf(true) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> isResumed = true
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> isResumed = false
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val animatorsEnabled = remember { ValueAnimator.areAnimatorsEnabled() }
    val active = isPlaying && isResumed && animatorsEnabled
    DisposableEffect(sourceId, active) {
        NetherFlowAudioEngine.setSourceActive(sourceId, active)
        onDispose { NetherFlowAudioEngine.setSourceActive(sourceId, false) }
    }

    val hearing = remember(sourceId) { NetherFlowAudioEngine.HearingState() }
    val snapshot = remember(sourceId) { EdgeAudioSnapshot() }
    val buffers = remember(sourceId) { SpectrumRenderBuffers() }
    var frameTick by remember { mutableLongStateOf(0L) }

    LaunchedEffect(active, settings.beatPulse, settings.peakHold) {
        if (!animatorsEnabled) return@LaunchedEffect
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
            // Stop the frame callback loop once bars have settled to rest after pausing.
            if (!active && quietFrames > 8) break
        }
    }

    val secondaryColor = remember(primaryColor, isLightSurface) {
        Color(NetherFlowAudioEngine.harmonizeSecondaryArgb(primaryColor.toArgb(), isLightSurface = isLightSurface))
    }

    Canvas(modifier = modifier) {
        if (frameTick < 0L) return@Canvas
        val effectivePlacement = if (
            settings.placement == PlayerSpectrumPlacement.AROUND_ARTWORK &&
            (!allowArtworkPlacement || coverBounds?.invoke() == null)
        ) {
            PlayerSpectrumPlacement.BOTTOM
        } else {
            settings.placement
        }

        val rawRect = coverBounds?.invoke()
        val scaledCoverRect = if (rawRect != null && effectivePlacement == PlayerSpectrumPlacement.AROUND_ARTWORK) {
            val s = coverScale().coerceIn(0.5f, 1.3f)
            val tx = coverTranslationX()
            val halfW = rawRect.width * 0.5f * s
            val halfH = rawRect.height * 0.5f * s
            val cx = rawRect.center.x + tx
            val cy = rawRect.center.y
            Rect(cx - halfW, cy - halfH, cx + halfW, cy + halfH)
        } else null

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
            coverCornerPx = coverCornerRadius.toPx() * coverScale().coerceIn(0.5f, 1.3f),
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
    sleeveBottomPx: Float = 0f,
    isPreview: Boolean = false,
) {
    val alphaBase = (if (isLightSurface) 0.72f else 0.90f) * intensity
    val kickBoost = 1f + kick * 0.14f

    if (placement == PlayerSpectrumPlacement.AROUND_ARTWORK && coverRect != null && !coverRect.isEmpty) {
        if (style == PlayerSpectrumStyle.HALO_RING || style == PlayerSpectrumStyle.FLUID_RIBBON) {
            drawRoundedRectCrown(
                rect = coverRect,
                cornerPx = coverCornerPx,
                buffers = buffers,
                kick = kick,
                intensity = intensity,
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
                kick = kick,
                intensity = intensity,
                peakHold = peakHold,
                glowEnabled = glowEnabled,
                primary = primaryColor,
                secondary = secondaryColor,
                alphaBase = alphaBase,
                mirrored = style == PlayerSpectrumStyle.MIRROR_CAPSULES,
            )
        }
        return
    }

    val bandTop: Float
    val bandHeight: Float
    val padX: Float
    when {
        isPreview -> {
            bandHeight = size.height * 0.78f
            bandTop = (size.height - bandHeight) * 0.5f
            padX = size.width * 0.06f
        }
        placement == PlayerSpectrumPlacement.CENTER_BAND -> {
            bandHeight = (88.dp.toPx() * intensity).coerceIn(40.dp.toPx(), 108.dp.toPx())
            val anchorBottom = if (sleeveBottomPx > 0f) sleeveBottomPx else size.height * 0.54f
            bandTop = (anchorBottom - bandHeight * 0.55f).coerceIn(24.dp.toPx(), size.height - bandHeight - 16.dp.toPx())
            padX = 24.dp.toPx()
        }
        else -> {
            bandHeight = (196.dp.toPx() * intensity).coerceIn(96.dp.toPx(), 230.dp.toPx())
            bandTop = size.height - bandHeight
            padX = 0f
        }
    }

    val usableW = (size.width - padX * 2f).coerceAtLeast(1f)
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
            alphaBase = alphaBase,
            barCount = if (isPreview) 28 else 44,
        )
        PlayerSpectrumStyle.FLUID_RIBBON -> drawFluidRibbon(
            left = padX,
            top = bandTop,
            width = usableW,
            height = bandHeight,
            buffers = buffers,
            kick = kick,
            glowEnabled = glowEnabled,
            primary = primaryColor,
            secondary = secondaryColor,
            alphaBase = alphaBase,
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
            alphaBase = alphaBase,
            barCount = if (isPreview) 24 else 40,
            bottomFade = placement == PlayerSpectrumPlacement.BOTTOM && !isPreview,
        )
        PlayerSpectrumStyle.HALO_RING -> {
            val radius = if (isPreview) size.minDimension * 0.25f else min(usableW, bandHeight) * 0.30f
            val cx = size.width * 0.5f
            val cy = if (isPreview) size.height * 0.5f else bandTop + bandHeight * 0.52f
            drawCircularCrown(
                center = Offset(cx, cy),
                baseRadius = radius,
                maxSpike = if (isPreview) size.minDimension * 0.19f * intensity else radius * 0.58f * intensity,
                buffers = buffers,
                kick = kick,
                glowEnabled = glowEnabled,
                primary = primaryColor,
                secondary = secondaryColor,
                alphaBase = alphaBase,
                barCount = if (isPreview) 40 else 64,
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
    val maxHalf = height * 0.44f
    val step = width / barCount
    val barW = (step * 0.54f).coerceAtLeast(2f)
    val radius = CornerRadius(barW * 0.5f, barW * 0.5f)
    val halfCount = barCount / 2
    val srcCount = buffers.count
    val barBrush = Brush.verticalGradient(
        colors = listOf(
            secondary.copy(alpha = alphaBase * 0.92f),
            primary.copy(alpha = alphaBase * 0.58f),
            secondary.copy(alpha = alphaBase * 0.92f),
        ),
        startY = top,
        endY = top + height,
    )

    // Hairline center rail anchors the floating capsules cleanly.
    drawLine(
        color = primary.copy(alpha = alphaBase * 0.22f),
        start = Offset(left, midY),
        end = Offset(left + width, midY),
        strokeWidth = 1.dp.toPx(),
    )

    for (i in 0 until barCount) {
        // Bass at center, highs fanning symmetrically outward.
        val distNorm = kotlin.math.abs(i - (barCount - 1) * 0.5f) / max(1f, halfCount.toFloat())
        val bandIdx = (distNorm * (srcCount * 0.85f)).toInt().coerceIn(0, srcCount - 1)
        val valAmp = (buffers.display[bandIdx] * kickBoost).coerceIn(0f, 1f)
        val halfH = max(barW * 0.65f, valAmp * maxHalf)
        val x = left + i * step + (step - barW) * 0.5f

        if (glowEnabled && valAmp > 0.12f) {
            drawRoundRect(
                color = primary.copy(alpha = alphaBase * 0.18f * valAmp),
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
        )
        if (peakHold) {
            val pAmp = buffers.peak[bandIdx].coerceIn(0f, 1f)
            val pHalf = pAmp * maxHalf + barW * 0.8f
            if (pAmp > 0.08f) {
                val dotR = (barW * 0.42f).coerceAtLeast(1.4f)
                val dotColor = secondary.copy(alpha = alphaBase * (0.45f + 0.5f * pAmp))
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
    val samples = 49
    val baseY = if (bottomAnchored) top + height else top + height * 0.86f
    val maxAmp = height * (if (bottomAnchored) 0.78f else 0.72f)
    val srcCount = buffers.count
    val dx = width / (samples - 1)

    val pPath = buffers.primaryPath.apply { reset() }
    val ePath = buffers.echoPath.apply { reset() }
    val fPath = buffers.fillPath.apply { reset() }

    var prevPx = left
    var prevPy = baseY
    var prevEx = left
    var prevEy = baseY
    for (i in 0 until samples) {
        val x = left + i * dx
        val distNorm = kotlin.math.abs(i - (samples - 1) * 0.5f) / ((samples - 1) * 0.5f)
        // Edge window tapers smoothly into the bezel so the ribbon never clips hard.
        val taper = 1f - distNorm * distNorm * 0.32f
        val bandIdx = (distNorm * (srcCount * 0.86f)).toInt().coerceIn(0, srcCount - 1)
        val pAmp = (buffers.display[bandIdx] * taper * (1f + kick * 0.14f)).coerceIn(0f, 1f)
        val eAmp = (buffers.echo[bandIdx] * taper * (1f + kick * 0.08f)).coerceIn(0f, 1f)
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

    // Velvet primary fill gradient fading seamlessly into the background.
    drawPath(
        path = fPath,
        brush = Brush.verticalGradient(
            colors = listOf(
                primary.copy(alpha = alphaBase * (0.44f + kick * 0.14f)),
                secondary.copy(alpha = alphaBase * 0.20f),
                Color.Transparent,
            ),
            startY = top,
            endY = baseY,
        ),
    )

    // Soft echo stroke beneath the main crest.
    drawPath(
        path = ePath,
        color = secondary.copy(alpha = alphaBase * 0.34f),
        style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round),
    )

    if (glowEnabled) {
        drawPath(
            path = pPath,
            color = primary.copy(alpha = alphaBase * (0.28f + kick * 0.18f)),
            style = Stroke(width = 7.dp.toPx(), cap = StrokeCap.Round),
        )
    }

    drawPath(
        path = pPath,
        brush = Brush.horizontalGradient(
            colors = listOf(
                secondary.copy(alpha = alphaBase * 0.55f),
                primary.copy(alpha = alphaBase),
                secondary.copy(alpha = alphaBase * 0.55f),
            ),
            startX = left,
            endX = left + width,
        ),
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
    val srcCount = buffers.count
    val fillBrush = Brush.verticalGradient(
        colors = listOf(
            secondary.copy(alpha = alphaBase * 0.96f),
            primary.copy(alpha = alphaBase * if (bottomFade) 0.42f else 0.78f),
            primary.copy(alpha = if (bottomFade) 0.05f else alphaBase * 0.45f),
        ),
        startY = top,
        endY = baseY,
    )

    for (i in 0 until barCount) {
        val bandIdx = ((i.toFloat() / barCount) * (srcCount - 1)).toInt().coerceIn(0, srcCount - 1)
        val amp = (buffers.display[bandIdx] * kickBoost).coerceIn(0f, 1f)
        val h = max(3f, amp * maxH)
        val x = left + i * step + (step - barW) * 0.5f
        val y = baseY - h

        if (glowEnabled && amp > 0.14f) {
            drawRoundRect(
                color = primary.copy(alpha = alphaBase * 0.18f * amp),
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
        )
        if (peakHold) {
            val pAmp = buffers.peak[bandIdx].coerceIn(0f, 1f)
            if (pAmp > 0.06f) {
                val capY = (baseY - pAmp * maxH - 3.dp.toPx()).coerceAtLeast(top)
                drawRoundRect(
                    color = secondary.copy(alpha = alphaBase * 0.95f),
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
    glowEnabled: Boolean,
    primary: Color,
    secondary: Color,
    alphaBase: Float,
    barCount: Int,
) {
    val pulsedR = baseRadius * (1f + kick * 0.06f)
    if (glowEnabled) {
        drawCircle(
            color = primary.copy(alpha = alphaBase * (0.14f + kick * 0.16f)),
            radius = pulsedR + maxSpike * 0.22f,
            center = center,
            style = Stroke(width = 8.dp.toPx()),
        )
    }
    drawCircle(
        color = primary.copy(alpha = alphaBase * 0.28f),
        radius = pulsedR,
        center = center,
        style = Stroke(width = 1.2.dp.toPx()),
    )
    val srcCount = buffers.count
    val strokeW = (2f * PI.toFloat() * pulsedR / barCount * 0.50f).coerceIn(2f, 5.dp.toPx())
    for (i in 0 until barCount) {
        // Mirror around top so the crown stays balanced visually.
        val t = (i.toFloat() / barCount)
        val folded = if (t <= 0.5f) t * 2f else (1f - t) * 2f
        val bandIdx = (folded * (srcCount * 0.85f)).toInt().coerceIn(0, srcCount - 1)
        val amp = (buffers.display[bandIdx] * (1f + kick * 0.14f)).coerceIn(0f, 1f)
        val len = max(2.dp.toPx(), amp * maxSpike)
        val angle = t * 2.0 * PI - PI * 0.5
        val ca = cos(angle).toFloat()
        val sa = sin(angle).toFloat()
        val sx = center.x + ca * (pulsedR + 2.dp.toPx())
        val sy = center.y + sa * (pulsedR + 2.dp.toPx())
        val ex = center.x + ca * (pulsedR + 2.dp.toPx() + len)
        val ey = center.y + sa * (pulsedR + 2.dp.toPx() + len)
        val tint = androidx.compose.ui.graphics.lerp(primary, secondary, folded)
        drawLine(
            color = tint.copy(alpha = alphaBase * (0.45f + 0.55f * amp)),
            start = Offset(sx, sy),
            end = Offset(ex, ey),
            strokeWidth = strokeW,
            cap = StrokeCap.Round,
        )
    }
}

/**
 * Samples a point + outward unit normal along a rounded rectangle perimeter at normalized
 * distance [u] in [0, 1). Used to wrap the spectrum cleanly around LastWave's 22 dp sleeve.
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
    val perim = 2f * straightW + 2f * straightH + 4f * arc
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
    val a = PI + (if (arc > 0f) d / arc else 0f) * PI * 0.5
    val ca = cos(a).toFloat(); val sa = sin(a).toFloat()
    outPos[0] = rect.left + r + ca * r; outPos[1] = rect.top + r + sa * r
    outNorm[0] = ca; outNorm[1] = sa
}

private val tmpPos = FloatArray(2)
private val tmpNorm = FloatArray(2)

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
    val srcCount = buffers.count
    for (i in 0 until barCount) {
        val u = i.toFloat() / barCount
        val folded = if (u <= 0.5f) u * 2f else (1f - u) * 2f
        val bandIdx = (folded * (srcCount * 0.85f)).toInt().coerceIn(0, srcCount - 1)
        val amp = (buffers.display[bandIdx] * (1f + kick * 0.14f)).coerceIn(0f, 1f)
        val len = max(2.dp.toPx(), amp * maxSpike)
        sampleRoundedRect(rect, cornerPx, u, tmpPos, tmpNorm)
        val innerOff = if (mirrored) gapPx - len * 0.25f else gapPx
        val sx = tmpPos[0] + tmpNorm[0] * innerOff
        val sy = tmpPos[1] + tmpNorm[1] * innerOff
        val ex = tmpPos[0] + tmpNorm[0] * (gapPx + len)
        val ey = tmpPos[1] + tmpNorm[1] * (gapPx + len)
        val tint = androidx.compose.ui.graphics.lerp(primary, secondary, folded)
        if (glowEnabled && amp > 0.18f) {
            drawLine(
                color = tint.copy(alpha = alphaBase * 0.22f * amp),
                start = Offset(sx, sy),
                end = Offset(ex, ey),
                strokeWidth = strokeW * 2.1f,
                cap = StrokeCap.Round,
            )
        }
        drawLine(
            color = tint.copy(alpha = alphaBase * (0.45f + 0.55f * amp)),
            start = Offset(sx, sy),
            end = Offset(ex, ey),
            strokeWidth = strokeW,
            cap = StrokeCap.Round,
        )
        if (peakHold) {
            val pAmp = buffers.peak[bandIdx].coerceIn(0f, 1f)
            if (pAmp > 0.12f) {
                val pDist = gapPx + pAmp * maxSpike + 3.dp.toPx()
                drawCircle(
                    color = secondary.copy(alpha = alphaBase * 0.90f),
                    radius = strokeW * 0.45f,
                    center = Offset(tmpPos[0] + tmpNorm[0] * pDist, tmpPos[1] + tmpNorm[1] * pDist),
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
    val samples = 96
    val gapPx = 4.dp.toPx()
    val maxSpike = 34.dp.toPx() * intensity
    val srcCount = buffers.count
    val pPath = buffers.primaryPath.apply { reset() }
    val gPath = buffers.glowPath.apply { reset() }

    for (i in 0..samples) {
        val u = (i % samples).toFloat() / samples
        val folded = if (u <= 0.5f) u * 2f else (1f - u) * 2f
        val bandIdx = (folded * (srcCount * 0.85f)).toInt().coerceIn(0, srcCount - 1)
        val rawAmp = if (smoothCurve) buffers.display[bandIdx] else buffers.echo[bandIdx]
        val amp = (rawAmp * (1f + kick * 0.15f)).coerceIn(0f, 1f)
        sampleRoundedRect(rect, cornerPx, u, tmpPos, tmpNorm)
        val dist = gapPx + 2.dp.toPx() + amp * maxSpike
        val px = tmpPos[0] + tmpNorm[0] * dist
        val py = tmpPos[1] + tmpNorm[1] * dist
        if (i == 0) {
            pPath.moveTo(px, py)
            gPath.moveTo(px, py)
        } else {
            pPath.lineTo(px, py)
            gPath.lineTo(px, py)
        }
    }
    pPath.close()
    gPath.close()

    if (glowEnabled) {
        drawPath(
            path = gPath,
            brush = Brush.linearGradient(
                colors = listOf(primary.copy(alpha = alphaBase * 0.24f), secondary.copy(alpha = alphaBase * 0.24f)),
                start = rect.topLeft,
                end = rect.bottomRight,
            ),
            style = Stroke(width = 8.dp.toPx(), cap = StrokeCap.Round),
        )
    }
    drawPath(
        path = pPath,
        brush = Brush.linearGradient(
            colors = listOf(primary.copy(alpha = alphaBase), secondary.copy(alpha = alphaBase)),
            start = rect.topLeft,
            end = rect.bottomRight,
        ),
        style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round),
    )
}
