/*
 * Based on NetherFlow by Volodya.rua - https://github.com/volodya-rua/NetherFlow
 * GNU GPL v3 only, with additional terms (credit, name and logo): see NOTICE.
 *
 * Ports all 8 song-synced corner & edge ambient lighting styles (Rim, Trace, Aurora,
 * Glow, Wave, Bars, Neon, Spikes) to Android: GPU AGSL RuntimeShader for Rim (API 33+)
 * and zero-recomposition Compose Canvas drawing for every style across API 24–37.
 */
package com.lastwave.app.ui.edgelight

import android.animation.ValueAnimator
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.os.Build
import android.view.RoundedCorner
import androidx.annotation.RequiresApi
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.lastwave.app.playback.edgelight.EdgeAudioSnapshot
import com.lastwave.app.playback.edgelight.NetherFlowAudioEngine
import com.lastwave.app.ui.theme.LocalIsDarkTheme
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

private const val TAU = (2.0 * PI).toFloat()

/**
 * Real GPU AGSL port of NetherFlow's `Rim` look (analytical Gaussian rounded-rect edge light
 * using Abramowitz–Stegun `erf` / `phi` CDF + spinning conic two-color gradient + bezel hairline).
 * Evaluates smoothly at native OLED resolution (60–120 fps) with zero mesh allocation.
 */
private const val NETHERFLOW_RIM_AGSL = """
uniform float2 uResolution;
uniform float4 uRadii;        // TL, TR, BR, BL in pixels
uniform float uSigmaCore;
uniform float uSigmaWash;
uniform float uCoreGain;
uniform float uWashGain;
uniform float uBezelAlpha;
uniform float uBezelWidth;
uniform float uRot;           // rotation in turns [0..1]
uniform float uMixShare;      // primary color share (0.5 / 0.7 / 0.85)
uniform float4 uColorA;       // RGB primary
uniform float4 uColorB;       // RGB secondary

float nfErf(float x) {
    float ax = abs(x);
    float t = 1.0 / (1.0 + 0.3275911 * ax);
    float p = (((((1.061405429 * t - 1.453152027) * t) + 1.421413741) * t - 0.284496736) * t + 0.254829592) * t;
    float y = 1.0 - p * exp(-ax * ax);
    return x < 0.0 ? -y : y;
}

float nfPhi(float x) {
    return 0.5 * (1.0 + nfErf(x * 0.70710677));
}

// Signed distance to rounded box (negative inside, 0 on border).
float sdRoundedBox(float2 p, float2 halfSize, float4 r) {
    float rad = p.x > 0.0 ? (p.y > 0.0 ? r.z : r.y) : (p.y > 0.0 ? r.w : r.x);
    rad = clamp(rad, 0.0, min(halfSize.x, halfSize.y));
    float2 q = abs(p) - halfSize + float2(rad);
    return min(max(q.x, q.y), 0.0) + length(max(q, float2(0.0))) - rad;
}

float edgeLight(float sdfInward, float sigma) {
    float s = max(sigma, 1.0);
    // Exact half-space Gaussian falloff across the rounded corner contour.
    float inside = nfPhi(sdfInward / s);
    return clamp(2.0 * (1.0 - inside), 0.0, 1.0);
}

half3 flowColor(float turn) {
    float t = mod(turn - uRot, 1.0);
    if (t < 0.0) t += 1.0;
    float p = clamp(uMixShare, 0.15, 0.90);
    float q = p * 0.5;
    float sm = min(p, 1.0 - p) * 0.45;
    float s1 = max(0.001, q - sm);
    float s2 = q + sm;
    float s3 = 1.0 - q - sm;
    float s4 = min(0.999, 1.0 - q + sm);
    half3 a = half3(uColorA.rgb);
    half3 b = half3(uColorB.rgb);
    if (t <= s1) return a;
    if (t <= s2) return mix(a, b, half((t - s1) / max(0.001, s2 - s1)));
    if (t <= s3) return b;
    if (t <= s4) return mix(b, a, half((t - s3) / max(0.001, s4 - s3)));
    return a;
}

half4 main(float2 fragCoord) {
    float2 halfSize = uResolution * 0.5;
    float2 p = fragCoord - halfSize;
    float sdf = -sdRoundedBox(p, halfSize, uRadii);
    if (sdf < -2.0) return half4(0.0);

    float coreL = edgeLight(sdf, uSigmaCore);
    float washL = edgeLight(sdf, uSigmaWash);
    float lum = clamp(coreL * uCoreGain + washL * uWashGain, 0.0, 1.0);

    // Crisp bezel hairline hugging the exact rounded OLED glass contour.
    float bezel = (1.0 - smoothstep(0.0, max(uBezelWidth, 0.8), abs(sdf - 0.5))) * uBezelAlpha;
    float alpha = clamp(max(lum, bezel), 0.0, 1.0);
    if (alpha < 0.002) return half4(0.0);

    float angle = atan(p.y, p.x);
    float turn = mod(angle / 6.2831853, 1.0);
    if (turn < 0.0) turn += 1.0;
    half3 col = flowColor(turn);
    // Subtle hot highlight on the bezel line itself.
    col = mix(col, half3(1.0), half(bezel * 0.35));
    return half4(col * half(alpha), half(alpha));
}
"""

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private class RimShaderHandle {
    private val shader = runCatching { RuntimeShader(NETHERFLOW_RIM_AGSL) }.getOrNull()
    private val paint = Paint().apply {
        isAntiAlias = true
        this@RimShaderHandle.shader?.let { shader = it }
    }

    val isReady: Boolean get() = shader != null

    fun draw(
        canvas: android.graphics.Canvas,
        width: Float,
        height: Float,
        rTL: Float,
        rTR: Float,
        rBR: Float,
        rBL: Float,
        sigmaCore: Float,
        sigmaWash: Float,
        coreGain: Float,
        washGain: Float,
        bezelAlpha: Float,
        bezelWidth: Float,
        rotTurns: Float,
        mixShare: Float,
        colorA: Color,
        colorB: Color,
    ) {
        val sh = shader ?: return
        sh.setFloatUniform("uResolution", width, height)
        sh.setFloatUniform("uRadii", rTL, rTR, rBR, rBL)
        sh.setFloatUniform("uSigmaCore", sigmaCore)
        sh.setFloatUniform("uSigmaWash", sigmaWash)
        sh.setFloatUniform("uCoreGain", coreGain)
        sh.setFloatUniform("uWashGain", washGain)
        sh.setFloatUniform("uBezelAlpha", bezelAlpha)
        sh.setFloatUniform("uBezelWidth", bezelWidth)
        sh.setFloatUniform("uRot", rotTurns)
        sh.setFloatUniform("uMixShare", mixShare)
        sh.setFloatUniform("uColorA", colorA.red, colorA.green, colorA.blue, 1f)
        sh.setFloatUniform("uColorB", colorB.red, colorB.green, colorB.blue, 1f)
        canvas.drawRect(0f, 0f, width, height, paint)
    }
}

/** Smooth per-corner pixel radii read from real hardware WindowInsets (API 31+). */
internal data class DeviceCornerRadii(
    val topLeft: Float,
    val topRight: Float,
    val bottomRight: Float,
    val bottomLeft: Float,
) {
    val averagePx: Float get() = (topLeft + topRight + bottomRight + bottomLeft) * 0.25f
}

/** Returns the real physical OLED rounded-corner radii on API 31+, or null if unavailable. */
@Composable
internal fun rememberDeviceCornerRadii(): DeviceCornerRadii? {
    val view = LocalView.current
    val radii = remember(view) {
        androidx.compose.runtime.mutableStateOf<DeviceCornerRadii?>(readHardwareCorners(view))
    }
    DisposableEffect(view) {
        val listener = android.view.View.OnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
            val measured = readHardwareCorners(v)
            if (measured != null && measured != radii.value) {
                radii.value = measured
            }
        }
        view.addOnLayoutChangeListener(listener)
        onDispose { view.removeOnLayoutChangeListener(listener) }
    }
    return radii.value
}

private fun readHardwareCorners(view: android.view.View): DeviceCornerRadii? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
    val insets = view.rootWindowInsets ?: return null
    val tl = insets.getRoundedCorner(RoundedCorner.POSITION_TOP_LEFT)?.radius?.toFloat() ?: 0f
    val tr = insets.getRoundedCorner(RoundedCorner.POSITION_TOP_RIGHT)?.radius?.toFloat() ?: 0f
    val br = insets.getRoundedCorner(RoundedCorner.POSITION_BOTTOM_RIGHT)?.radius?.toFloat() ?: 0f
    val bl = insets.getRoundedCorner(RoundedCorner.POSITION_BOTTOM_LEFT)?.radius?.toFloat() ?: 0f
    return if (max(max(tl, tr), max(br, bl)) > 2f) {
        DeviceCornerRadii(tl, tr, br, bl)
    } else null
}

/** Horizontal center X & width of top display cutout (camera punch-hole / notch) on API 28+. */
@Composable
private fun rememberTopCutoutCenterPx(): Float? {
    val view = LocalView.current
    return remember(view) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val rect = view.rootWindowInsets?.displayCutout?.boundingRects?.firstOrNull { it.top <= 16 }
            rect?.exactCenterX()
        } else null
    }
}

/** Frame-persistent visual state for NetherFlow's `Rim` and `Trace` looks (zero GC per frame). */
private class EdgeFxState {
    // Rim
    var rimRot = 0f
    var rimSwell = 0f
    var rimPulse = 0f

    // Trace
    var traceAt = 0.62f
    var traceWent = 0.0
    var traceClock = 0.0
    var tracePace = 0.85f
    var traceLvl = 0.45f
    var traceTail = 0.9f
    var traceSwell = 0f
    var traceFlare = 0f
    // Fixed-capacity trail samples (ring buffer: lap, clockSec, level)
    private val cap = 240
    private val trailWent = DoubleArray(cap)
    private val trailClock = DoubleArray(cap)
    private val trailLvl = FloatArray(cap)
    private var tHead = 0
    private var tCount = 0

    // Visibility fade (400 ms smooth ease matching NetherFlow)
    var visibility = 0f

    // Reusable paths & scratch arrays for Wave / Neon / Spikes / Aurora
    val pathA = Path()
    val pathB = Path()
    val wavePtsX = FloatArray(68)
    val wavePtsY = FloatArray(68)
    val tracePtsX = FloatArray(140)
    val tracePtsY = FloatArray(140)
    val tracePtsL = FloatArray(140)
    val tracePtsAge = FloatArray(140)

    fun pushTrace(went: Double, clock: Double, lvl: Float) {
        val tailIdx = (tHead + tCount) % cap
        if (tCount == cap) {
            tHead = (tHead + 1) % cap
            tCount--
        }
        trailWent[tailIdx] = went
        trailClock[tailIdx] = clock
        trailLvl[tailIdx] = lvl
        tCount++
        while (tCount > 2) {
            val second = (tHead + 1) % cap
            if (clock - trailClock[second] > 4.0) {
                tHead = second
                tCount--
            } else break
        }
    }

    /** Sample laid light at distance ratio `dRatio` behind the head (`0` = head, `>0` = behind). */
    fun sampleTrace(dRatio: Float, frontRatio: Float): Pair<Float, Float>? {
        if (dRatio <= 0f) {
            val f = smoothStep(-frontRatio, 0f, dRatio)
            return (traceLvl * f) to 0f
        }
        if (tCount < 2) return null
        val want = traceWent - dRatio.toDouble()
        val firstIdx = tHead
        if (want < trailWent[firstIdx]) return null
        var lo = 0
        var hi = tCount - 1
        while (lo + 1 < hi) {
            val mid = (lo + hi) ushr 1
            val idx = (tHead + mid) % cap
            if (trailWent[idx] <= want) lo = mid else hi = mid
        }
        val i0 = (tHead + lo) % cap
        val i1 = (tHead + hi) % cap
        val w0 = trailWent[i0]
        val w1 = trailWent[i1]
        val k = ((want - w0) / max(1e-9, w1 - w0)).toFloat().coerceIn(0f, 1f)
        val tSample = trailClock[i0] + (trailClock[i1] - trailClock[i0]) * k
        val age = ((traceClock - tSample).toFloat() / max(0.25f, traceTail)).coerceIn(0f, 1f)
        val lvl = trailLvl[i0] + (trailLvl[i1] - trailLvl[i0]) * k
        val fade = lvl * (1f - age) * (1f - age) * (1f - smoothStep(0.80f, 0.95f, dRatio))
        return fade to age
    }
}

private fun smoothStep(edge0: Float, edge1: Float, x: Float): Float {
    val span = (edge1 - edge0).takeIf { abs(it) > 1e-6f } ?: 1f
    val t = ((x - edge0) / span).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

/** Closed rounded-rectangle perimeter helper (matches NetherFlow's `Loop` for `Trace`). */
private class RoundedRectLoop {
    var w = 0f
    var h = 0f
    var rad = 0f
    private var topLen = 0f
    private var rightLen = 0f
    private var botLen = 0f
    private var leftLen = 0f
    private var arcLen = 0f
    var totalLen = 1f
        private set

    fun configure(width: Float, height: Float, cornerRadius: Float) {
        w = width
        h = height
        rad = cornerRadius.coerceIn(0f, min(width, height) * 0.5f)
        topLen = max(0f, width - 2f * rad)
        rightLen = max(0f, height - 2f * rad)
        botLen = topLen
        leftLen = rightLen
        arcLen = (PI.toFloat() * 0.5f) * rad
        totalLen = max(1f, 2f * (topLen + rightLen) + 4f * arcLen)
    }

    /** Writes perimeter point (x, y) & inward unit normal (nx, ny) for normalized fraction [frac] in 0..1 (clockwise from top-left after corner). */
    fun sample(frac: Float, out: FloatArray) {
        var d = ((frac % 1f) + 1f) % 1f * totalLen
        // 1. Top edge
        if (d <= topLen) {
            out[0] = rad + d; out[1] = 0f; out[2] = 0f; out[3] = 1f; return
        }
        d -= topLen
        // 2. Top-right arc (-PI/2 .. 0)
        if (d <= arcLen && rad > 0.01f) {
            val a = -PI.toFloat() * 0.5f + (d / arcLen) * (PI.toFloat() * 0.5f)
            val c = cos(a); val s = sin(a)
            out[0] = w - rad + c * rad; out[1] = rad + s * rad; out[2] = -c; out[3] = -s; return
        }
        d -= arcLen
        // 3. Right edge
        if (d <= rightLen) {
            out[0] = w; out[1] = rad + d; out[2] = -1f; out[3] = 0f; return
        }
        d -= rightLen
        // 4. Bottom-right arc (0 .. PI/2)
        if (d <= arcLen && rad > 0.01f) {
            val a = (d / arcLen) * (PI.toFloat() * 0.5f)
            val c = cos(a); val s = sin(a)
            out[0] = w - rad + c * rad; out[1] = h - rad + s * rad; out[2] = -c; out[3] = -s; return
        }
        d -= arcLen
        // 5. Bottom edge (right to left)
        if (d <= botLen) {
            out[0] = w - rad - d; out[1] = h; out[2] = 0f; out[3] = -1f; return
        }
        d -= botLen
        // 6. Bottom-left arc (PI/2 .. PI)
        if (d <= arcLen && rad > 0.01f) {
            val a = PI.toFloat() * 0.5f + (d / arcLen) * (PI.toFloat() * 0.5f)
            val c = cos(a); val s = sin(a)
            out[0] = rad + c * rad; out[1] = h - rad + s * rad; out[2] = -c; out[3] = -s; return
        }
        d -= arcLen
        // 7. Left edge (bottom to top)
        if (d <= leftLen) {
            out[0] = 0f; out[1] = h - rad - d; out[2] = 1f; out[3] = 0f; return
        }
        d -= leftLen
        // 8. Top-left arc (PI .. 3PI/2)
        val a = PI.toFloat() + if (arcLen > 0.01f) (d / arcLen) * (PI.toFloat() * 0.5f) else 0f
        val c = cos(a); val s = sin(a)
        out[0] = rad + c * rad; out[1] = rad + s * rad; out[2] = -c; out[3] = -s
    }

    /** Normalized position of the top-center pixel on this loop. */
    fun topCenterFrac(): Float = (topLen * 0.5f) / totalLen
}

/**
 * Song-synced corner & edge ambient lighting overlay ported from `volodya-rua/NetherFlow` (GPL-3.0).
 *
 * - Pass-through visual layer: zero touch interception.
 * - Zero Compose recomposition per frame: animation tick is read strictly inside `Canvas` draw scope.
 * - Lifecycle-gated: burns 0% CPU/GPU when backgrounded, paused, or screen-off.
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
    val isDark = LocalIsDarkTheme.current
    val density = LocalDensity.current
    val fallbackSecondary = remember(primaryColor, isDark) {
        Color(NetherFlowAudioEngine.harmonizeSecondaryArgb(primaryColor.toArgb(), isLightSurface = !isDark))
    }
    val targetA = when (settings.colorMode) {
        EdgeColorMode.ARTWORK, EdgeColorMode.THEME -> primaryColor
        EdgeColorMode.CUSTOM -> settings.customPrimaryColor(primaryColor)
    }
    val targetB = when (settings.colorMode) {
        EdgeColorMode.ARTWORK, EdgeColorMode.THEME -> fallbackSecondary
        EdgeColorMode.CUSTOM -> settings.customSecondaryColor(fallbackSecondary)
    }
    val colorA by animateColorAsState(targetA, tween(650), label = "edgeColorA")
    val colorB by animateColorAsState(targetB, tween(650), label = "edgeColorB")
    val inkColor = if (isDark) Color.White else Color(0xFFF5F7FF)

    val deviceCorners = if (settings.matchDeviceCorners && overrideCornerRadius == null) rememberDeviceCornerRadii() else null
    val cutoutCenterX = if (settings.cutoutGlint && useDeviceCutout) rememberTopCutoutCenterPx() else null

    val reducedMotion = remember { !ValueAnimator.areAnimatorsEnabled() }
    val activeAudio = settings.enabled && isPlaying && !reducedMotion
    DisposableEffect(sourceId, activeAudio) {
        NetherFlowAudioEngine.setSourceActive(sourceId, activeAudio)
        onDispose { NetherFlowAudioEngine.setSourceActive(sourceId, false) }
    }

    val hearing = remember { NetherFlowAudioEngine.HearingState() }
    val snapshot = remember { EdgeAudioSnapshot() }
    val fx = remember { EdgeFxState() }
    val loop = remember { RoundedRectLoop() }
    val ptBuf = remember { FloatArray(4) }
    val rimShader = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) RimShaderHandle() else null
    }

    val frameTick = remember { mutableLongStateOf(0L) }
    val latestSettings by rememberUpdatedState(settings)
    val latestPlaying by rememberUpdatedState(isPlaying)
    val latestSimulate by rememberUpdatedState(simulatePulse)
    val lifecycleOwner = LocalLifecycleOwner.current

    val shouldTick = settings.enabled && (isPlaying || simulatePulse || (settings.look == EdgeLightLook.RIM && settings.rimMotion == RimMotion.STILL))
    LaunchedEffect(shouldTick, reducedMotion, lifecycleOwner) {
        if (!shouldTick) {
            fx.visibility = if (settings.enabled && settings.look == EdgeLightLook.RIM) 0.55f else 0f
            frameTick.longValue++
            return@LaunchedEffect
        }
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            var prevNs = withFrameNanos { it }
            while (true) {
                val nowNs = withFrameNanos { it }
                val dt = ((nowNs - prevNs) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                prevNs = nowNs
                val cfg = latestSettings
                val animate = !reducedMotion && (latestPlaying || latestSimulate)
                NetherFlowAudioEngine.step(
                    state = hearing,
                    out = snapshot,
                    dtSec = dt,
                    isPlaying = latestPlaying && !reducedMotion,
                    reactiveBeatPulse = cfg.reactiveBeatPulse,
                    simulatePulse = latestSimulate && !latestPlaying && !reducedMotion,
                )
                val targetVis = if (cfg.enabled) 1f else 0f
                val stepVis = dt / 0.35f
                fx.visibility = if (targetVis > fx.visibility) min(1f, fx.visibility + stepVis) else max(0f, fx.visibility - stepVis)
                updateEdgeFx(fx, cfg, snapshot, dt, animate)
                frameTick.longValue = nowNs
            }
        }
    }

    if (!settings.enabled) return

    Canvas(modifier = modifier) {
        // Read animation counter strictly inside draw phase -> zero Compose recomposition.
        frameTick.longValue
        val w = size.width
        val h = size.height
        if (w < 4f || h < 4f) return@Canvas

        val cfg = settings
        val lyricsAtten = if (inLyrics && cfg.softerInLyrics) 0.68f else 1.0f
        val masterAlpha = (fx.visibility.coerceAtLeast(if (reducedMotion || !shouldTick) 0.65f else 0f)) *
            cfg.intensity * lyricsAtten
        if (masterAlpha < 0.005f) return@Canvas

        val dd = min(w, h) * (if (w <= with(density) { 480.dp.toPx() }) 0.10f else 0.07f) * cfg.size.factor
        val fallbackRad = overrideCornerRadius?.toPx()
            ?: min(with(density) { 28.dp.toPx() }, min(w, h) * 0.06f)
        val rTL = deviceCorners?.topLeft ?: fallbackRad
        val rTR = deviceCorners?.topRight ?: fallbackRad
        val rBR = deviceCorners?.bottomRight ?: fallbackRad
        val rBL = deviceCorners?.bottomLeft ?: fallbackRad
        val avgRad = (rTL + rTR + rBR + rBL) * 0.25f

        when (cfg.look) {
            EdgeLightLook.RIM -> drawRimLook(
                rimShader = rimShader,
                fx = fx,
                o = snapshot,
                cfg = cfg,
                w = w,
                h = h,
                dd = dd,
                rTL = rTL,
                rTR = rTR,
                rBR = rBR,
                rBL = rBL,
                colorA = colorA,
                colorB = colorB,
                masterAlpha = masterAlpha,
            )
            EdgeLightLook.TRACE -> drawTraceLook(
                fx = fx,
                loop = loop,
                ptBuf = ptBuf,
                w = w,
                h = h,
                dd = dd,
                rad = avgRad,
                colorA = colorA,
                colorB = colorB,
                ink = inkColor,
                masterAlpha = masterAlpha,
                cutoutCenterX = if (cfg.cutoutGlint) cutoutCenterX else null,
            )
            EdgeLightLook.GLOW -> drawGlowLook(snapshot, w, h, dd, colorA, colorB, masterAlpha)
            EdgeLightLook.AURORA -> drawAuroraLook(fx, snapshot, w, h, dd, colorA, colorB, inkColor, masterAlpha)
            EdgeLightLook.WAVE -> drawWaveLook(fx, snapshot, w, h, dd, colorA, colorB, inkColor, masterAlpha)
            EdgeLightLook.BARS -> drawBarsLook(snapshot, w, h, dd, colorA, colorB, inkColor, masterAlpha)
            EdgeLightLook.NEON -> drawNeonLook(fx, snapshot, w, h, dd, colorA, colorB, inkColor, masterAlpha)
            EdgeLightLook.SPIKES -> drawSpikesLook(fx, snapshot, w, h, dd, colorA, colorB, inkColor, masterAlpha)
        }
    }
}

private fun updateEdgeFx(
    fx: EdgeFxState,
    cfg: EdgeLightingSettings,
    o: EdgeAudioSnapshot,
    dt: Float,
    animate: Boolean,
) {
    // Rim dynamics (exact NetherFlow constants)
    val still = cfg.rimMotion == RimMotion.STILL || !animate
    fx.rimSwell = if (still) 0f else {
        val hit = if (o.beatFired) 0.50f + o.kick * 0.30f else 0f
        max(hit, fx.rimSwell * exp(-dt / 0.35f))
    }
    fx.rimPulse += (fx.rimSwell - fx.rimPulse) * NetherFlowAudioEngine.easeTau(dt, 0.08f)
    val rotSpeed = if (still) 0.035f else 0.08f + o.bass * 0.30f + fx.rimPulse * 0.60f
    fx.rimRot = (fx.rimRot + dt * rotSpeed / TAU) % 1f

    // Trace dynamics (exact NetherFlow constants)
    val e = min(1f, o.bass * 1.2f)
    fx.traceSwell = if (o.beatFired && animate) 1f else fx.traceSwell * exp(-dt / 0.30f)
    fx.traceFlare += (fx.traceSwell - fx.traceFlare) * NetherFlowAudioEngine.easeTau(dt, 0.08f)
    fx.tracePace += ((0.85f + e * 0.30f + o.mids * 0.12f + fx.traceFlare * 0.12f) - fx.tracePace) *
        NetherFlowAudioEngine.easeTau(dt, if (e > 0.25f) 0.3f else 0.8f)
    val targetLvl = min(1.5f, 0.45f + e * 0.60f + o.mids * 0.30f + fx.traceFlare * 0.45f)
    fx.traceLvl += (targetLvl - fx.traceLvl) * NetherFlowAudioEngine.easeTau(dt, if (targetLvl > fx.traceLvl) 0.05f else 0.30f)
    val targetTail = 0.90f + o.mids * 0.90f + e * 0.30f
    fx.traceTail += (targetTail - fx.traceTail) * NetherFlowAudioEngine.easeTau(dt, if (targetTail > fx.traceTail) 0.50f else 1.0f)

    if (animate) {
        val step = dt * fx.tracePace / 2.4f
        fx.traceAt = ((fx.traceAt - step) % 1f + 1f) % 1f
        fx.traceWent += step.toDouble()
        fx.traceClock += dt.toDouble()
        fx.pushTrace(fx.traceWent, fx.traceClock, fx.traceLvl)
    }
}

private fun DrawScope.drawRimLook(
    rimShader: RimShaderHandle?,
    fx: EdgeFxState,
    o: EdgeAudioSnapshot,
    cfg: EdgeLightingSettings,
    w: Float,
    h: Float,
    dd: Float,
    rTL: Float,
    rTR: Float,
    rBR: Float,
    rBL: Float,
    colorA: Color,
    colorB: Color,
    masterAlpha: Float,
) {
    val glow = cfg.rimGlow
    val still = cfg.rimMotion == RimMotion.STILL
    val lift = if (still) {
        0.80f + 0.12f * sin(o.timeSec * 0.8).toFloat()
    } else {
        0.58f + o.bass * 0.20f + o.kick * 0.20f + fx.rimPulse * 0.30f
    }
    val coreGain = (min(1f, glow.core * lift) + fx.rimPulse * 0.6f) * masterAlpha
    val washGain = (min(1f, glow.wash * lift * (1f + fx.rimPulse * 0.7f)) / max(0.8f, cfg.size.factor * 0.75f)) * masterAlpha
    val bezelAlpha = min(1f, 0.35f + lift * 0.50f) * masterAlpha
    val bezelWidth = 1.4f + fx.rimPulse * 1.8f

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && rimShader?.isReady == true) {
        drawIntoCanvas { canvas ->
            rimShader.draw(
                canvas = canvas.nativeCanvas,
                width = w,
                height = h,
                rTL = rTL,
                rTR = rTR,
                rBR = rBR,
                rBL = rBL,
                sigmaCore = dd * 0.14f,
                sigmaWash = dd * 0.60f * glow.reach,
                coreGain = coreGain,
                washGain = washGain,
                bezelAlpha = bezelAlpha,
                bezelWidth = bezelWidth,
                rotTurns = fx.rimRot,
                mixShare = cfg.rimMix.primaryShare,
                colorA = colorA,
                colorB = colorB,
            )
        }
    } else {
        // Crisp rounded-corner SweepGradient fallback for Android 7–12.
        val avgRad = (rTL + rTR + rBR + rBL) * 0.25f
        val brush = Brush.sweepGradient(
            0f to colorA,
            cfg.rimMix.primaryShare * 0.5f to colorB,
            cfg.rimMix.primaryShare to colorB,
            1f to colorA,
            center = Offset(w * 0.5f, h * 0.5f),
        )
        rotate(degrees = fx.rimRot * 360f, pivot = Offset(w * 0.5f, h * 0.5f)) {
            drawRoundRect(
                brush = brush,
                cornerRadius = CornerRadius(avgRad, avgRad),
                style = Stroke(width = dd * 0.55f * glow.reach),
                alpha = washGain * 0.55f,
            )
            drawRoundRect(
                brush = brush,
                cornerRadius = CornerRadius(avgRad, avgRad),
                style = Stroke(width = dd * 0.18f),
                alpha = coreGain * 0.72f,
            )
            drawRoundRect(
                brush = brush,
                cornerRadius = CornerRadius(avgRad, avgRad),
                style = Stroke(width = bezelWidth),
                alpha = bezelAlpha,
            )
        }
    }
}

private fun DrawScope.drawTraceLook(
    fx: EdgeFxState,
    loop: RoundedRectLoop,
    ptBuf: FloatArray,
    w: Float,
    h: Float,
    dd: Float,
    rad: Float,
    colorA: Color,
    colorB: Color,
    ink: Color,
    masterAlpha: Float,
    cutoutCenterX: Float?,
) {
    loop.configure(w, h, rad)
    // Faint hairline bezel round the entire rounded screen frame.
    drawRoundRect(
        color = colorA.copy(alpha = ((0.05f + fx.traceLvl * 0.05f) * masterAlpha).coerceIn(0f, 1f)),
        topLeft = Offset(1f, 1f),
        size = Size(max(1f, w - 2f), max(1f, h - 2f)),
        cornerRadius = CornerRadius(rad, rad),
        style = Stroke(width = 1.4f),
    )

    val frontRatio = (dd * 0.30f) / loop.totalLen
    val hot = lerp(colorA, ink, 0.65f)
    val count = 110
    var actualCount = 0
    for (i in 0 until count) {
        val u = i.toFloat() / (count - 1)
        // Denser near the head, wider down the fading tail.
        val dRatio = -frontRatio + (u * u) * 0.88f
        val sample = fx.sampleTrace(dRatio, frontRatio) ?: break
        val (lvl, age) = sample
        if (lvl < 0.008f && i > 8) break
        loop.sample(fx.traceAt + dRatio, ptBuf)
        fx.tracePtsX[actualCount] = ptBuf[0]
        fx.tracePtsY[actualCount] = ptBuf[1]
        fx.tracePtsL[actualCount] = lvl
        fx.tracePtsAge[actualCount] = age
        actualCount++
    }

    // Draw segmented comet ribbon from tail to head so the hot tip sits crisp on top.
    for (i in actualCount - 2 downTo 0) {
        val x0 = fx.tracePtsX[i]; val y0 = fx.tracePtsY[i]
        val x1 = fx.tracePtsX[i + 1]; val y1 = fx.tracePtsY[i + 1]
        val l = (fx.tracePtsL[i] + fx.tracePtsL[i + 1]) * 0.5f
        val age = (fx.tracePtsAge[i] + fx.tracePtsAge[i + 1]) * 0.5f
        if (l <= 0.005f) continue
        val cool = when {
            age < 0.18f -> lerp(ink, hot, age / 0.18f)
            age < 0.50f -> lerp(hot, colorA, (age - 0.18f) / 0.32f)
            else -> lerp(colorA, colorB, (age - 0.50f) / 0.50f)
        }
        val haze = lerp(colorA, colorB, 0.35f + 0.65f * age)
        val segScale = 0.45f + 0.55f * min(1f, l)
        drawLine(
            color = haze.copy(alpha = (0.20f * l * masterAlpha).coerceIn(0f, 1f)),
            start = Offset(x0, y0),
            end = Offset(x1, y1),
            strokeWidth = dd * 0.72f * segScale,
            cap = StrokeCap.Round,
            blendMode = BlendMode.Plus,
        )
        drawLine(
            color = cool.copy(alpha = (0.48f * l * masterAlpha).coerceIn(0f, 1f)),
            start = Offset(x0, y0),
            end = Offset(x1, y1),
            strokeWidth = dd * 0.18f * segScale,
            cap = StrokeCap.Round,
            blendMode = BlendMode.Plus,
        )
        drawLine(
            color = cool.copy(alpha = (0.95f * l * masterAlpha).coerceIn(0f, 1f)),
            start = Offset(x0, y0),
            end = Offset(x1, y1),
            strokeWidth = max(2f, dd * 0.045f * segScale),
            cap = StrokeCap.Round,
            blendMode = BlendMode.Plus,
        )
    }

    // Top-center / camera cutout glint as the comet passes over the top edge.
    val topFrac = cutoutCenterX?.let { cx ->
        ((cx - rad).coerceIn(0f, max(0f, w - 2f * rad))) / loop.totalLen
    } ?: loop.topCenterFrac()
    val distToTop = ((topFrac - fx.traceAt) % 1f + 1f) % 1f
    val topSample = fx.sampleTrace(distToTop, frontRatio)
    if (topSample != null && topSample.first > 0.02f) {
        val glintX = cutoutCenterX ?: (w * 0.5f)
        val glintAlpha = (topSample.first * 0.65f * masterAlpha).coerceIn(0f, 1f)
        val glintR = dd * (1.1f + fx.traceFlare * 0.5f)
        drawCircle(
            brush = Brush.radialGradient(
                0f to hot.copy(alpha = glintAlpha),
                0.45f to colorA.copy(alpha = glintAlpha * 0.45f),
                1f to Color.Transparent,
                center = Offset(glintX, 0f),
                radius = glintR,
            ),
            radius = glintR,
            center = Offset(glintX, 0f),
            blendMode = BlendMode.Plus,
        )
    }

    // Head bloom flare.
    loop.sample(fx.traceAt, ptBuf)
    val headCenter = Offset(ptBuf[0], ptBuf[1])
    val headRadius = dd * (0.92f + 0.42f * fx.traceFlare)
    val headAlpha = (0.68f * min(1.25f, fx.traceLvl) * masterAlpha).coerceIn(0f, 1f)
    drawCircle(
        brush = Brush.radialGradient(
            0f to ink.copy(alpha = headAlpha),
            0.30f to hot.copy(alpha = headAlpha * 0.65f),
            0.65f to colorA.copy(alpha = headAlpha * 0.25f),
            1f to Color.Transparent,
            center = headCenter,
            radius = headRadius,
        ),
        radius = headRadius,
        center = headCenter,
        blendMode = BlendMode.Plus,
    )
}

private fun DrawScope.drawGlowLook(
    o: EdgeAudioSnapshot,
    w: Float,
    h: Float,
    dd: Float,
    colorA: Color,
    colorB: Color,
    masterAlpha: Float,
) {
    val slowAvg = o.mids * 0.5f + o.bass * 0.5f
    val deep = dd * (0.55f + o.bass * 1.55f + o.kick * 0.35f)
    val hi = ((0.18f + o.bass * 0.42f + o.kick * 0.14f) * masterAlpha).coerceIn(0f, 1f)
    val lo = ((0.05f + slowAvg * 0.12f) * masterAlpha).coerceIn(0f, 1f)
    val midCol = lerp(colorA, colorB, 0.6f)

    // Top wash
    drawRect(
        brush = Brush.verticalGradient(
            0f to colorA.copy(alpha = hi),
            0.18f to colorA.copy(alpha = hi * 0.6f),
            0.42f to midCol.copy(alpha = hi * 0.26f + lo * 0.5f),
            0.72f to colorB.copy(alpha = lo * 0.45f),
            1f to Color.Transparent,
            startY = 0f,
            endY = deep,
        ),
        size = Size(w, deep),
        blendMode = BlendMode.Plus,
    )
    // Bottom wash
    drawRect(
        brush = Brush.verticalGradient(
            0f to colorA.copy(alpha = hi),
            0.18f to colorA.copy(alpha = hi * 0.6f),
            0.42f to midCol.copy(alpha = hi * 0.26f + lo * 0.5f),
            0.72f to colorB.copy(alpha = lo * 0.45f),
            1f to Color.Transparent,
            startY = h,
            endY = h - deep,
        ),
        topLeft = Offset(0f, h - deep),
        size = Size(w, deep),
        blendMode = BlendMode.Plus,
    )
    // Left wash
    drawRect(
        brush = Brush.horizontalGradient(
            0f to colorA.copy(alpha = hi),
            0.22f to colorA.copy(alpha = hi * 0.55f),
            0.52f to midCol.copy(alpha = hi * 0.22f + lo * 0.45f),
            1f to Color.Transparent,
            startX = 0f,
            endX = deep,
        ),
        size = Size(deep, h),
        blendMode = BlendMode.Plus,
    )
    // Right wash
    drawRect(
        brush = Brush.horizontalGradient(
            0f to colorA.copy(alpha = hi),
            0.22f to colorA.copy(alpha = hi * 0.55f),
            0.52f to midCol.copy(alpha = hi * 0.22f + lo * 0.45f),
            1f to Color.Transparent,
            startX = w,
            endX = w - deep,
        ),
        topLeft = Offset(w - deep, 0f),
        size = Size(deep, h),
        blendMode = BlendMode.Plus,
    )
}

private fun DrawScope.drawAuroraLook(
    fx: EdgeFxState,
    o: EdgeAudioSnapshot,
    w: Float,
    h: Float,
    dd: Float,
    colorA: Color,
    colorB: Color,
    ink: Color,
    masterAlpha: Float,
) {
    val t = o.timeSec.toFloat()
    val swell = 0.45f + o.mids * 1.1f + o.bass * 0.5f + o.kick * 0.25f
    val layers = arrayOf(colorA, colorB, ink)
    val speeds = floatArrayOf(0.5f, 0.8f, 1.3f)
    val baseAlphas = floatArrayOf(0.24f, 0.22f, 0.10f)
    val steps = 32
    val path = fx.pathA

    for (side in 0 until 4) {
        val len = if (side < 2) w else h
        for (k in 0 until 3) {
            val alpha = (baseAlphas[k] * swell * masterAlpha).coerceIn(0f, 0.85f)
            val col = layers[k].copy(alpha = alpha)
            path.reset()
            when (side) {
                0 -> path.moveTo(0f, 0f)
                1 -> path.moveTo(0f, h)
                2 -> path.moveTo(0f, 0f)
                else -> path.moveTo(w, 0f)
            }
            for (i in 0..steps) {
                val u = i.toFloat() / steps
                val s = u * len
                val sway = 0.5f + 0.4f * sin(u * 9f + t * speeds[k] + k * 2.1f) * sin(u * 3.3f - t * speeds[k] * 0.6f + k)
                val d = dd * sway * (0.72f + o.mids * 1.0f + o.bass * 0.5f) * (0.18f + 0.82f * sin(PI.toFloat() * u))
                when (side) {
                    0 -> path.lineTo(s, d)
                    1 -> path.lineTo(s, h - d)
                    2 -> path.lineTo(d, s)
                    else -> path.lineTo(w - d, s)
                }
            }
            when (side) {
                0 -> path.lineTo(w, 0f)
                1 -> path.lineTo(w, h)
                2 -> path.lineTo(0f, h)
                else -> path.lineTo(w, h)
            }
            path.close()
            val brush = when (side) {
                0 -> Brush.verticalGradient(listOf(col, Color.Transparent), 0f, dd * 1.7f)
                1 -> Brush.verticalGradient(listOf(col, Color.Transparent), h, h - dd * 1.7f)
                2 -> Brush.horizontalGradient(listOf(col, Color.Transparent), 0f, dd * 1.7f)
                else -> Brush.horizontalGradient(listOf(col, Color.Transparent), w, w - dd * 1.7f)
            }
            drawPath(path = path, brush = brush, blendMode = BlendMode.Plus)
        }
    }
}

private fun DrawScope.drawWaveLook(
    fx: EdgeFxState,
    o: EdgeAudioSnapshot,
    w: Float,
    h: Float,
    dd: Float,
    colorA: Color,
    colorB: Color,
    ink: Color,
    masterAlpha: Float,
) {
    val samples = 48
    for (side in 0 until 4) {
        val len = if (side < 2) w else h
        buildEdgeWavePath(fx.pathB, side, w, h, len, samples) { bandIdx ->
            dd * (0.04f + o.slow[bandIdx] * 0.96f) * 1.25f
        }
        drawPath(fx.pathB, colorB.copy(alpha = (0.14f * masterAlpha).coerceIn(0f, 1f)), blendMode = BlendMode.Plus)

        buildEdgeWavePath(fx.pathA, side, w, h, len, samples) { bandIdx ->
            dd * (0.04f + o.bands[bandIdx] * 0.96f)
        }
        drawPath(fx.pathA, colorA.copy(alpha = (0.24f * masterAlpha).coerceIn(0f, 1f)), blendMode = BlendMode.Plus)
        drawPath(
            fx.pathA,
            colorA.copy(alpha = (0.26f * masterAlpha).coerceIn(0f, 1f)),
            style = Stroke(width = 12f, join = StrokeJoin.Round),
            blendMode = BlendMode.Plus,
        )
        drawPath(
            fx.pathA,
            colorA.copy(alpha = (0.92f * masterAlpha).coerceIn(0f, 1f)),
            style = Stroke(width = 3f, join = StrokeJoin.Round),
            blendMode = BlendMode.Plus,
        )
        buildEdgeWavePath(fx.pathB, side, w, h, len, samples) { bandIdx ->
            dd * (0.04f + o.bands[bandIdx] * 0.96f) * 0.52f
        }
        drawPath(
            fx.pathB,
            ink.copy(alpha = (0.42f * masterAlpha).coerceIn(0f, 1f)),
            style = Stroke(width = 1.6f, join = StrokeJoin.Round),
            blendMode = BlendMode.Plus,
        )
    }
}

private fun DrawScope.drawNeonLook(
    fx: EdgeFxState,
    o: EdgeAudioSnapshot,
    w: Float,
    h: Float,
    dd: Float,
    colorA: Color,
    colorB: Color,
    ink: Color,
    masterAlpha: Float,
) {
    val samples = 48
    for (side in 0 until 4) {
        val len = if (side < 2) w else h
        buildEdgeWavePath(fx.pathA, side, w, h, len, samples, closeToEdge = false) { bandIdx ->
            dd * (0.04f + o.bands[bandIdx] * 0.96f)
        }
        drawPath(fx.pathA, colorA.copy(alpha = (0.14f * masterAlpha).coerceIn(0f, 1f)), style = Stroke(width = 22f, cap = StrokeCap.Round, join = StrokeJoin.Round), blendMode = BlendMode.Plus)
        drawPath(fx.pathA, colorA.copy(alpha = (0.42f * masterAlpha).coerceIn(0f, 1f)), style = Stroke(width = 8f, cap = StrokeCap.Round, join = StrokeJoin.Round), blendMode = BlendMode.Plus)
        drawPath(fx.pathA, ink.copy(alpha = (0.95f * masterAlpha).coerceIn(0f, 1f)), style = Stroke(width = 2.4f, cap = StrokeCap.Round, join = StrokeJoin.Round), blendMode = BlendMode.Plus)

        buildEdgeWavePath(fx.pathB, side, w, h, len, samples, closeToEdge = false) { bandIdx ->
            dd * (0.04f + o.slow[bandIdx] * 0.96f) * 0.72f
        }
        drawPath(fx.pathB, colorB.copy(alpha = (0.55f * masterAlpha).coerceIn(0f, 1f)), style = Stroke(width = 2.6f, cap = StrokeCap.Round, join = StrokeJoin.Round), blendMode = BlendMode.Plus)
    }
}

private fun DrawScope.drawBarsLook(
    o: EdgeAudioSnapshot,
    w: Float,
    h: Float,
    dd: Float,
    colorA: Color,
    colorB: Color,
    ink: Color,
    masterAlpha: Float,
) {
    for (side in 0 until 4) {
        val len = if (side < 2) w else h
        val count = max(20, (len / 28f).roundToInt())
        val bw = max(3f, (len / count) * 0.34f)
        for (i in 0 until count) {
            val s = (i + 0.5f) / count * len
            val bandIdx = edgeBand(i, count)
            val tall = dd * (0.05f + o.bands[bandIdx] * 0.95f)
            val start: Offset
            val end: Offset
            when (side) {
                0 -> { start = Offset(s, 0f); end = Offset(s, tall) }
                1 -> { start = Offset(s, h); end = Offset(s, h - tall) }
                2 -> { start = Offset(0f, s); end = Offset(tall, s) }
                else -> { start = Offset(w, s); end = Offset(w - tall, s) }
            }
            drawLine(colorB.copy(alpha = (0.14f * masterAlpha).coerceIn(0f, 1f)), start, end, bw * 2.6f, StrokeCap.Round, blendMode = BlendMode.Plus)
            drawLine(colorA.copy(alpha = (0.34f * masterAlpha).coerceIn(0f, 1f)), start, end, bw * 1.9f, StrokeCap.Round, blendMode = BlendMode.Plus)
            drawLine(colorA.copy(alpha = (0.95f * masterAlpha).coerceIn(0f, 1f)), start, end, bw, StrokeCap.Round, blendMode = BlendMode.Plus)
            drawLine(ink.copy(alpha = (0.58f * masterAlpha).coerceIn(0f, 1f)), start, end, max(1.4f, bw * 0.30f), StrokeCap.Round, blendMode = BlendMode.Plus)
        }
    }
}

private fun DrawScope.drawSpikesLook(
    fx: EdgeFxState,
    o: EdgeAudioSnapshot,
    w: Float,
    h: Float,
    dd: Float,
    colorA: Color,
    colorB: Color,
    ink: Color,
    masterAlpha: Float,
) {
    val path = fx.pathA
    for (side in 0 until 4) {
        val len = if (side < 2) w else h
        val count = max(20, (len / 34f).roundToInt())
        val step = len / count
        path.reset()
        when (side) {
            0 -> path.moveTo(0f, 0f)
            1 -> path.moveTo(0f, h)
            2 -> path.moveTo(0f, 0f)
            else -> path.moveTo(w, 0f)
        }
        for (i in 0 until count) {
            val mid = (i + 0.5f) * step
            val end = (i + 1) * step
            val tip = dd * (0.04f + o.bands[edgeBand(i, count)] * 0.96f) * 1.28f
            when (side) {
                0 -> { path.lineTo(mid, tip); path.lineTo(end, 0f) }
                1 -> { path.lineTo(mid, h - tip); path.lineTo(end, h) }
                2 -> { path.lineTo(tip, mid); path.lineTo(0f, end) }
                else -> { path.lineTo(w - tip, mid); path.lineTo(w, end) }
            }
        }
        path.close()
        val grad = when (side) {
            0 -> Brush.verticalGradient(listOf(colorA.copy(alpha = (0.82f * masterAlpha).coerceIn(0f, 1f)), colorB.copy(alpha = (0.08f * masterAlpha).coerceIn(0f, 1f))), 0f, dd * 1.3f)
            1 -> Brush.verticalGradient(listOf(colorA.copy(alpha = (0.82f * masterAlpha).coerceIn(0f, 1f)), colorB.copy(alpha = (0.08f * masterAlpha).coerceIn(0f, 1f))), h, h - dd * 1.3f)
            2 -> Brush.horizontalGradient(listOf(colorA.copy(alpha = (0.82f * masterAlpha).coerceIn(0f, 1f)), colorB.copy(alpha = (0.08f * masterAlpha).coerceIn(0f, 1f))), 0f, dd * 1.3f)
            else -> Brush.horizontalGradient(listOf(colorA.copy(alpha = (0.82f * masterAlpha).coerceIn(0f, 1f)), colorB.copy(alpha = (0.08f * masterAlpha).coerceIn(0f, 1f))), w, w - dd * 1.3f)
        }
        drawPath(path, grad, blendMode = BlendMode.Plus)
        drawPath(path, ink.copy(alpha = (0.45f * masterAlpha).coerceIn(0f, 1f)), style = Stroke(width = 1.4f, join = StrokeJoin.Round), blendMode = BlendMode.Plus)
    }
}

/** Bass in the middle of each edge, treble fading out symmetrically toward both corners. */
private fun edgeBand(i: Int, n: Int): Int {
    val u = (i + 0.5f) / max(1, n)
    return (abs(u - 0.5f) * 126f).roundToInt().coerceIn(0, 63)
}

private fun buildEdgeWavePath(
    path: Path,
    side: Int,
    w: Float,
    h: Float,
    len: Float,
    samples: Int,
    closeToEdge: Boolean = true,
    reach: (Int) -> Float,
) {
    path.reset()
    val startPtX = if (side == 3) w else 0f
    val startPtY = if (side == 1) h else 0f
    if (closeToEdge) {
        path.moveTo(startPtX, startPtY)
    }
    var prevX = 0f
    var prevY = 0f
    for (i in 0..samples) {
        val u = i.toFloat() / samples
        val s = u * len
        val d = reach(edgeBand(i, samples + 1))
        val px: Float
        val py: Float
        when (side) {
            0 -> { px = s; py = d }
            1 -> { px = s; py = h - d }
            2 -> { px = d; py = s }
            else -> { px = w - d; py = s }
        }
        if (i == 0) {
            if (closeToEdge) path.lineTo(px, py) else path.moveTo(px, py)
        } else {
            val midX = (prevX + px) * 0.5f
            val midY = (prevY + py) * 0.5f
            path.quadraticTo(prevX, prevY, midX, midY)
        }
        prevX = px
        prevY = py
    }
    path.lineTo(prevX, prevY)
    if (closeToEdge) {
        when (side) {
            0 -> path.lineTo(w, 0f)
            1 -> path.lineTo(w, h)
            2 -> path.lineTo(0f, h)
            else -> path.lineTo(w, h)
        }
        path.close()
    }
}

/** Crisp geometric thumbnail drawn inside each of the 8 style-picker cards in the Studio. */
@Composable
fun EdgeLookGlyph(
    look: EdgeLightLook,
    primary: Color,
    secondary: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val r = min(w, h) * 0.24f
        when (look) {
            EdgeLightLook.RIM -> {
                drawRoundRect(
                    brush = Brush.sweepGradient(listOf(primary, secondary, primary), Offset(w / 2f, h / 2f)),
                    cornerRadius = CornerRadius(r, r),
                    style = Stroke(width = 6f),
                    alpha = 0.45f,
                )
                drawRoundRect(
                    brush = Brush.sweepGradient(listOf(primary, secondary, primary), Offset(w / 2f, h / 2f)),
                    cornerRadius = CornerRadius(r, r),
                    style = Stroke(width = 2.4f),
                )
            }
            EdgeLightLook.TRACE -> {
                drawRoundRect(primary.copy(alpha = 0.2f), cornerRadius = CornerRadius(r, r), style = Stroke(1.5f))
                drawLine(secondary, Offset(r, 1f), Offset(w * 0.65f, 1f), 3.5f, StrokeCap.Round)
                drawLine(primary, Offset(w * 0.55f, 1f), Offset(w - r, 1f), 4f, StrokeCap.Round)
                drawCircle(Color.White, 3.6f, Offset(w - r, 1.5f))
            }
            EdgeLightLook.AURORA -> {
                val p = Path().apply {
                    moveTo(0f, h)
                    quadraticTo(w * 0.28f, h * 0.35f, w * 0.55f, h * 0.62f)
                    quadraticTo(w * 0.80f, h * 0.82f, w, h * 0.42f)
                    lineTo(w, h); close()
                }
                drawPath(p, Brush.verticalGradient(listOf(primary.copy(alpha = 0.8f), secondary.copy(alpha = 0.15f))))
            }
            EdgeLightLook.GLOW -> {
                drawRect(Brush.verticalGradient(listOf(primary.copy(alpha = 0.72f), Color.Transparent), 0f, h * 0.55f))
                drawRect(Brush.verticalGradient(listOf(secondary.copy(alpha = 0.55f), Color.Transparent), h, h * 0.5f))
            }
            EdgeLightLook.WAVE -> {
                val p = Path().apply {
                    moveTo(0f, h)
                    quadraticTo(w * 0.25f, h * 0.48f, w * 0.5f, h * 0.25f)
                    quadraticTo(w * 0.75f, h * 0.48f, w, h * 0.82f)
                    lineTo(w, h); close()
                }
                drawPath(p, primary.copy(alpha = 0.35f))
                drawPath(p, primary, style = Stroke(2.4f, join = StrokeJoin.Round))
            }
            EdgeLightLook.BARS -> {
                val heights = floatArrayOf(0.28f, 0.50f, 0.78f, 0.92f, 0.72f, 0.46f, 0.26f)
                val step = w / heights.size
                heights.forEachIndexed { idx, f ->
                    val x = (idx + 0.5f) * step
                    drawLine(
                        color = if (idx % 2 == 0) primary else secondary,
                        start = Offset(x, h),
                        end = Offset(x, h * (1f - f * 0.72f)),
                        strokeWidth = max(2.5f, step * 0.4f),
                        cap = StrokeCap.Round,
                    )
                }
            }
            EdgeLightLook.NEON -> {
                val p = Path().apply {
                    moveTo(0f, h * 0.65f)
                    quadraticTo(w * 0.28f, h * 0.22f, w * 0.52f, h * 0.56f)
                    quadraticTo(w * 0.76f, h * 0.88f, w, h * 0.32f)
                }
                drawPath(p, primary.copy(alpha = 0.35f), style = Stroke(width = 6.5f, cap = StrokeCap.Round))
                drawPath(p, Color.White, style = Stroke(width = 1.8f, cap = StrokeCap.Round))
            }
            EdgeLightLook.SPIKES -> {
                val p = Path().apply {
                    moveTo(0f, h)
                    lineTo(w * 0.16f, h * 0.62f); lineTo(w * 0.32f, h)
                    lineTo(w * 0.50f, h * 0.20f); lineTo(w * 0.68f, h)
                    lineTo(w * 0.84f, h * 0.56f); lineTo(w, h); close()
                }
                drawPath(p, Brush.verticalGradient(listOf(primary, secondary.copy(alpha = 0.25f))))
            }
        }
    }
}
