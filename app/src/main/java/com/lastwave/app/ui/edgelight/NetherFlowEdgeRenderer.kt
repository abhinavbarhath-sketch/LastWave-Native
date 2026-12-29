/*
 * Ported from NetherFlow by Volodya.rua - https://github.com/volodya-rua/NetherFlow
 * Source: pc/src/edges.rs & pc/src/edges/looks.rs (v1.6.10)
 * GNU GPL v3 only, with additional terms (credit, name and logo): see NOTICE.
 */
package com.lastwave.app.ui.edgelight

import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.os.Build
import android.view.RoundedCorner
import androidx.compose.foundation.Canvas as ComposeCanvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.lastwave.app.playback.edgelight.EdgeAudioSnapshot
import com.lastwave.app.playback.edgelight.NetherFlowAudioEngine
import com.lastwave.app.ui.theme.LocalIsDarkTheme
import kotlin.math.max
import kotlin.math.min

/** Hardware rounded screen corner radii in pixels (API 31+, null otherwise). */
@Immutable
data class DeviceCornerRadii(
    val topLeftPx: Float,
    val topRightPx: Float,
    val bottomRightPx: Float,
    val bottomLeftPx: Float,
) {
    val averagePx: Float get() = (topLeftPx + topRightPx + bottomRightPx + bottomLeftPx) * 0.25f
}

@Composable
fun rememberDeviceCornerRadii(): DeviceCornerRadii? {
    val view = LocalView.current
    return remember(view) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return@remember null
        val insets = view.rootWindowInsets ?: return@remember null
        val tl = insets.getRoundedCorner(RoundedCorner.POSITION_TOP_LEFT)?.radius?.toFloat() ?: 0f
        val tr = insets.getRoundedCorner(RoundedCorner.POSITION_TOP_RIGHT)?.radius?.toFloat() ?: 0f
        val br = insets.getRoundedCorner(RoundedCorner.POSITION_BOTTOM_RIGHT)?.radius?.toFloat() ?: 0f
        val bl = insets.getRoundedCorner(RoundedCorner.POSITION_BOTTOM_LEFT)?.radius?.toFloat() ?: 0f
        if (max(max(tl, tr), max(br, bl)) <= 0f) null else DeviceCornerRadii(tl, tr, br, bl)
    }
}

private fun createNormalPaint(): Paint = Paint(Paint.ANTI_ALIAS_FLAG)

private fun createAdditivePaint(): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        blendMode = BlendMode.PLUS
    } else {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.ADD)
    }
}

private fun Canvas.drawFrameMesh(
    mesh: NetherFlowLooks.FrameMesh,
    normalPaint: Paint,
    addPaint: Paint,
    scale: Float,
) {
    val n = mesh.normal
    val a = mesh.add
    if (n.idxCount == 0 && a.idxCount == 0) return

    val save = save()
    scale(scale, scale)
    if (n.idxCount > 0 && n.vertCount > 0) {
        drawVertices(
            Canvas.VertexMode.TRIANGLES,
            n.vertCount * 2,
            n.pos,
            0,
            null,
            0,
            n.colors,
            0,
            n.indices,
            0,
            n.idxCount,
            normalPaint,
        )
    }
    if (a.idxCount > 0 && a.vertCount > 0) {
        drawVertices(
            Canvas.VertexMode.TRIANGLES,
            a.vertCount * 2,
            a.pos,
            0,
            null,
            0,
            a.colors,
            0,
            a.indices,
            0,
            a.idxCount,
            addPaint,
        )
    }
    restoreToCount(save)
}

/**
 * Exact NetherFlow `pc/src/edges/looks.rs` overlay rendered with `Canvas.drawVertices`.
 */
@Composable
fun NetherFlowEdgeOverlay(
    settings: EdgeLightingSettings,
    isPlaying: Boolean,
    primaryColor: Color,
    sourceId: String,
    modifier: Modifier = Modifier,
    inLyrics: Boolean = false,
    simulatePulse: Boolean = false,
    overrideCornerRadius: Dp? = null,
    useDeviceCutout: Boolean = true,
) {
    if (!settings.enabled) return

    val isDark = LocalIsDarkTheme.current
    val density = LocalDensity.current.density.coerceAtLeast(1f)
    val deviceCorners = if (settings.matchDeviceCorners && overrideCornerRadius == null) {
        rememberDeviceCornerRadii()
    } else {
        null
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    var resumed by remember(lifecycleOwner) {
        mutableLongStateOf(if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) 1L else 0L)
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, _ ->
            resumed = if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) 1L else 0L
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val hearing = remember(sourceId) { NetherFlowAudioEngine.HearingState() }
    val audioSnap = remember(sourceId) { EdgeAudioSnapshot() }
    val fx = remember(sourceId) { NetherFlowLooks.Fx() }
    val frameMesh = remember(sourceId) { NetherFlowLooks.FrameMesh() }
    val normalPaint = remember { createNormalPaint() }
    val addPaint = remember { createAdditivePaint() }
    var frameTick by remember(sourceId) { mutableLongStateOf(0L) }
    val lastNanosRef = remember(sourceId) { LongArray(1) }
    val lastDtRef = remember(sourceId) { floatArrayOf(1f / 60f) }

    val active = resumed == 1L && (isPlaying || simulatePulse || settings.look == EdgeLightLook.RIM)
    DisposableEffect(sourceId, resumed, isPlaying) {
        val listening = resumed == 1L && isPlaying
        NetherFlowAudioEngine.setSourceActive(sourceId, listening)
        onDispose {
            NetherFlowAudioEngine.setSourceActive(sourceId, false)
        }
    }
    LaunchedEffect(active, settings.look, settings.reactiveBeatPulse, simulatePulse) {
        if (!active) return@LaunchedEffect
        lastNanosRef[0] = 0L
        while (true) {
            withFrameNanos { nanos ->
                val prev = lastNanosRef[0]
                lastNanosRef[0] = nanos
                val dt = if (prev == 0L) 1f / 60f else ((nanos - prev) / 1_000_000_000f).coerceIn(0.001f, 0.1f)
                lastDtRef[0] = dt
                NetherFlowAudioEngine.step(
                    state = hearing,
                    out = audioSnap,
                    dtSec = dt,
                    isPlaying = isPlaying,
                    reactiveBeatPulse = settings.reactiveBeatPulse,
                    simulatePulse = simulatePulse,
                )
                frameTick = nanos
            }
        }
    }

    val primaryCol = remember(settings.colorMode, primaryColor, settings.customPrimaryHex) {
        val c = when (settings.colorMode) {
            EdgeColorMode.CUSTOM -> settings.customPrimaryColor(primaryColor)
            else -> primaryColor
        }
        NetherFlowLooks.Col.fromArgb(c.toArgb())
    }
    val secondaryCol = remember(settings.colorMode, primaryColor, settings.customSecondaryHex, isDark) {
        val argb = when (settings.colorMode) {
            EdgeColorMode.CUSTOM -> settings.customSecondaryColor(primaryColor).toArgb()
            else -> NetherFlowAudioEngine.harmonizeSecondaryArgb(primaryColor.toArgb(), isLightSurface = !isDark)
        }
        NetherFlowLooks.Col.fromArgb(argb)
    }
    val inkCol = if (isDark) NetherFlowLooks.Col.WHITE else NetherFlowLooks.Col.fromRgb(20, 20, 26)
    val bgCol = if (isDark) NetherFlowLooks.Col.BLACK else NetherFlowLooks.Col.WHITE
    val theme = remember(bgCol, primaryCol, secondaryCol, inkCol) {
        NetherFlowLooks.Theme(bg = bgCol, a = primaryCol, b = secondaryCol, ink = inkCol)
    }
    val rimSet = remember(settings.rimMotion, settings.rimGlow, primaryCol, secondaryCol, settings.colorMode, settings.rimMix) {
        NetherFlowLooks.RimSet(
            still = settings.rimMotion == RimMotion.STILL,
            glow = settings.rimGlow.ordinal.coerceIn(0, 2),
            a = primaryCol,
            b = secondaryCol,
            mix = if (settings.colorMode == EdgeColorMode.CUSTOM) settings.rimMix.primaryShare else 0.5f,
        )
    }

    val radOverrideDp: Float? = remember(overrideCornerRadius, deviceCorners, density) {
        when {
            overrideCornerRadius != null -> overrideCornerRadius.value
            deviceCorners != null -> deviceCorners.averagePx / density
            else -> null
        }
    }

    // Read unused flag cleanly to preserve API compatibility with existing call sites.
    @Suppress("UNUSED_VARIABLE")
    val cutoutIgnored = useDeviceCutout

    val lyricsDim = if (inLyrics && settings.softerInLyrics) 0.72f else 1f
    val alphaScale = (settings.intensity * lyricsDim).coerceIn(0.15f, 1f)

    ComposeCanvas(modifier = modifier.fillMaxSize()) {
        // Trigger redraw from frame clock without recomposing.
        val nowNanos = frameTick
        val wDp = size.width / density
        val hDp = size.height / density
        if (wDp <= 2f || hDp <= 2f) return@ComposeCanvas

        val heard = NetherFlowLooks.Heard(
            bands = audioSnap.bands,
            slow = audioSnap.slow,
            beat = audioSnap.beatFired,
            kick = audioSnap.kick,
            nowMs = (nowNanos / 1_000_000.0),
            dt = lastDtRef[0].coerceIn(0.001f, 0.1f),
        )
        NetherFlowLooks.draw(
            fx = fx,
            look = settings.look.label,
            r = NetherFlowLooks.RectF(0f, 0f, wDp, hDp),
            th = theme,
            size = settings.size.factor,
            rim = rimSet,
            o = heard,
            aa = 1f / density,
            out = frameMesh,
            cornerRadiusOverride = radOverrideDp,
        )

        if (alphaScale < 0.999f) {
            scaleMeshAlpha(frameMesh.normal, alphaScale)
            scaleMeshAlpha(frameMesh.add, alphaScale)
        }

        drawIntoCanvas { canvas ->
            canvas.nativeCanvas.drawFrameMesh(frameMesh, normalPaint, addPaint, density)
        }
    }
}

private fun scaleMeshAlpha(mesh: NetherFlowLooks.MeshBuf, scale: Float) {
    val colors = mesh.colors
    for (i in 0 until mesh.vertCount) {
        val c = colors[i]
        val a = ((c ushr 24) * scale).toInt().coerceIn(0, 255)
        colors[i] = (a shl 24) or (c and 0x00FFFFFF)
    }
}

/** Mini preview tile rendered with the exact same `NetherFlowLooks.draw(...)` engine. */
@Composable
fun EdgeLookGlyph(
    look: EdgeLightLook,
    primary: Color,
    secondary: Color,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current.density.coerceAtLeast(1f)
    val isDark = LocalIsDarkTheme.current
    val mesh = remember(look) { NetherFlowLooks.FrameMesh() }
    val normalPaint = remember { createNormalPaint() }
    val addPaint = remember { createAdditivePaint() }
    val demoBands = remember {
        FloatArray(64) { i ->
            val u = i / 63f
            (0.28f + 0.62f * kotlin.math.exp(-((u - 0.15f) * (u - 0.15f)) / 0.08f) +
                0.22f * kotlin.math.sin(u * 14f)).coerceIn(0.08f, 1f)
        }
    }

    ComposeCanvas(modifier = modifier) {
        val wDp = max(8f, size.width / density)
        val hDp = max(8f, size.height / density)
        val fx = NetherFlowLooks.Fx()
        val th = NetherFlowLooks.Theme(
            bg = if (isDark) NetherFlowLooks.Col.BLACK else NetherFlowLooks.Col.WHITE,
            a = NetherFlowLooks.Col.fromArgb(primary.toArgb()),
            b = NetherFlowLooks.Col.fromArgb(secondary.toArgb()),
            ink = if (isDark) NetherFlowLooks.Col.WHITE else NetherFlowLooks.Col.BLACK,
        )
        val rim = NetherFlowLooks.RimSet(still = true, glow = 1, a = th.a, b = th.b, mix = 0.5f)
        val steps = if (look == EdgeLightLook.TRACE) 18 else 1
        repeat(steps) { step ->
            NetherFlowLooks.draw(
                fx = fx,
                look = look.label,
                r = NetherFlowLooks.RectF(0f, 0f, wDp, hDp),
                th = th,
                size = 1.6f,
                rim = rim,
                o = NetherFlowLooks.Heard(demoBands, demoBands, step == 6, 0.4f, step * 40.0, 0.04f),
                aa = 1f / density,
                out = mesh,
                cornerRadiusOverride = min(wDp, hDp) * 0.22f,
            )
        }
        drawIntoCanvas { canvas ->
            canvas.nativeCanvas.drawFrameMesh(mesh, normalPaint, addPaint, density)
        }
    }
}
