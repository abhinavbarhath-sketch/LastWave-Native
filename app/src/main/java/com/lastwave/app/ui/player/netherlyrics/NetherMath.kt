/*
 * Based on NetherFlow by Volodya.rua - https://github.com/volodya-rua/NetherFlow
 * GNU GPL v3 only, with additional terms (credit, name and logo): see NOTICE.
 */
package com.lastwave.app.ui.player.netherlyrics

import android.graphics.Color as AndroidColor
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** Deterministic seeded PRNG matching NetherFlow's `Rand` (`extreme.rs`). */
internal class NetherRand(private var state: Int) {
    fun nextFloat(): Float {
        var s = state
        s = (s xor (s ushr 15)) * 2246822507L.toInt() xor ((s xor (s ushr 13)) * 3266489909L.toInt())
        state = s
        val u = s.toLong() and 0xFFFFFFFFL
        return min(u.toFloat() / 4294967296f, 0.99999994f)
    }

    fun nextRange(minVal: Float, maxVal: Float): Float = minVal + (maxVal - minVal) * nextFloat()

    fun <T> pick(items: List<T>): T {
        val idx = (nextFloat() * items.size).toInt().coerceIn(0, items.lastIndex)
        return items[idx]
    }

    fun pickInt(count: Int): Int = (nextFloat() * count).toInt().coerceIn(0, (count - 1).coerceAtLeast(0))
}

internal fun c01(x: Float): Float = x.coerceIn(0f, 1f)

internal fun eOut(x: Float): Float {
    val t = 1f - c01(x)
    return 1f - t * t * t
}

internal fun eInOut(x: Float): Float {
    val t = c01(x)
    return if (t < 0.5f) 4f * t * t * t else 1f - (-2f * t + 2f).pow(3) / 2f
}

internal fun eBack(x: Float): Float {
    val t = c01(x) - 1f
    return 1f + 2.9f * t * t * t + 1.9f * t * t
}

internal fun eBounce(x: Float): Float {
    val n = 7.5625f
    val d = 2.75f
    val t = c01(x)
    return when {
        t < 1f / d -> n * t * t
        t < 2f / d -> {
            val u = t - 1.5f / d
            n * u * u + 0.75f
        }
        t < 2.5f / d -> {
            val u = t - 2.25f / d
            n * u * u + 0.9375f
        }
        else -> {
            val u = t - 2.625f / d
            n * u * u + 0.984375f
        }
    }
}

internal fun eElastic(x: Float): Float {
    val t = c01(x)
    return if (t == 0f || t == 1f) t
    else 2f.pow(-10f * t) * sin((t * 10f - 0.75f) * 2.094395f) + 1f
}

/** Smooth pseudo-noise in roughly [-0.5, 0.5] matching NetherFlow `n1`. */
internal fun n1(x: Double): Float =
    ((sin(x * 1.7) + sin(x * 2.9 + 1.3) * 0.6 + sin(x * 4.3 + 2.1) * 0.3) / 3.8).toFloat()

/** Deterministic 2D hash noise in [0, 1] matching `extreme.wgsl` `h1`/`n2`. */
internal fun hash2(ix: Int, iy: Int): Float {
    var x = (ix * 1597334677L.toInt()) xor (iy * 3812015801L.toInt())
    x = (x xor (x ushr 16)) * 2246822519L.toInt()
    x = (x xor (x ushr 13)) * 3266489917L.toInt()
    x = x xor (x ushr 16)
    return (x ushr 8).toFloat() / 16777216f
}

internal fun noise2(px: Float, py: Float): Float {
    val ix = floor(px).toInt()
    val iy = floor(py).toInt()
    var fx = px - ix
    var fy = py - iy
    fx = fx * fx * (3f - 2f * fx)
    fy = fy * fy * (3f - 2f * fy)
    val a = hash2(ix, iy)
    val b = hash2(ix + 1, iy)
    val c = hash2(ix, iy + 1)
    val d = hash2(ix + 1, iy + 1)
    return (a + (b - a) * fx) + ((c + (d - c) * fx) - (a + (b - a) * fx)) * fy
}

/** Organic shake matching NetherFlow `jig`. */
internal fun jigX(nowMs: Double, amt: Float, k: Double = 0.0): Float = n1(nowMs / 37.0 + k) * amt
internal fun jigY(nowMs: Double, amt: Float, k: Double = 0.0): Float = n1(nowMs / 41.0 + k + 9.0) * amt

internal fun mixFloat(a: Float, b: Float, t: Float): Float = a + (b - a) * t

internal fun mixColor(a: Color, b: Color, t: Float): Color {
    val u = c01(t)
    return Color(
        red = a.red + (b.red - a.red) * u,
        green = a.green + (b.green - a.green) * u,
        blue = a.blue + (b.blue - a.blue) * u,
        alpha = a.alpha + (b.alpha - a.alpha) * u,
    )
}

internal fun rgb(r: Float, g: Float, b: Float, a: Float = 1f): Color =
    Color(r.coerceIn(0f, 1f), g.coerceIn(0f, 1f), b.coerceIn(0f, 1f), a.coerceIn(0f, 1f))

internal fun luma(c: Color): Float = 0.2126f * c.red + 0.7152f * c.green + 0.0722f * c.blue

internal fun Color.withAlphaMul(alphaMul: Float): Color =
    copy(alpha = (alpha * alphaMul).coerceIn(0f, 1f))

internal fun Color.darkenToLuma(targetLuma: Float = 0.12f): Color {
    val l = luma(this)
    return if (l > targetLuma && l > 1e-4f) {
        val k = targetLuma / l
        Color(red * k, green * k, blue * k, alpha)
    } else this
}

internal fun Color.ensureReadableOn(isLightGround: Boolean, fallbackWhite: Color = NfColors.WHITE): Color = when {
    isLightGround && luma(this) > 0.30f -> darkenToLuma(0.14f)
    !isLightGround && luma(this) < 0.16f -> fallbackWhite
    else -> this
}

internal fun Color.toArgbWithAlpha(alphaOverride: Float): Int {
    val base = toArgb()
    val a = (alphaOverride.coerceIn(0f, 1f) * 255f).toInt().coerceIn(0, 255)
    return AndroidColor.argb(a, AndroidColor.red(base), AndroidColor.green(base), AndroidColor.blue(base))
}

internal fun cubicBezierAt(x1: Float, y1: Float, x2: Float, y2: Float, x: Float): Float {
    val t = c01(x)
    if (t <= 0f || t >= 1f) return t
    var u = t
    repeat(6) {
        val inv = 1f - u
        val bx = 3f * inv * inv * u * x1 + 3f * inv * u * u * x2 + u * u * u
        val dx = 3f * inv * inv * x1 + 6f * inv * u * (x2 - x1) + 3f * u * u * (1f - x2)
        if (abs(dx) < 1e-5f) return@repeat
        u = (u - (bx - t) / dx).coerceIn(0f, 1f)
    }
    val inv = 1f - u
    return (3f * inv * inv * u * y1 + 3f * inv * u * u * y2 + u * u * u).coerceIn(0f, 1.4f)
}

/** WCAG 2.3.1 flash rate limiter matching NetherFlow `flash_ok`: at most 1 flash per 500 ms. */
internal class NetherFlashLimiter {
    private var lastFlashMs: Double = -1e9
    private val decided = HashMap<Long, Boolean>()

    fun reset() {
        decided.clear()
    }

    fun allow(key: Long, nowMs: Double, flashesEnabled: Boolean, reducedMotion: Boolean = false): Boolean {
        if (decided.size > 64) decided.clear()
        decided[key]?.let { return it }
        val ok = flashesEnabled && !reducedMotion && (nowMs - lastFlashMs) >= 500.0
        if (ok) lastFlashMs = nowMs
        decided[key] = ok
        return ok
    }
}

/** Palette constants matching NetherFlow `kc` (`looks.rs`). */
internal object NfColors {
    val WHITE = Color(0.93f, 0.90f, 0.85f)
    val PURE_WHITE = Color.White
    val RED = Color(0.80f, 0.12f, 0.10f)
    val YEL = Color(0.96f, 0.80f, 0.24f)
    val ORG = Color(0.94f, 0.42f, 0.12f)
    val INK = Color(0.07f, 0.05f, 0.05f)
    val DRED = Color(0.30f, 0.03f, 0.04f)
    val GREY = Color(0.55f, 0.53f, 0.50f)
    val LIME = Color(0.54f, 0.81f, 0.0f)
    val PAPER = Color(0.47f, 0.455f, 0.44f)
    val PAPER_LIGHT = Color(0.87f, 0.85f, 0.81f)
    val BLOOD_DARK = Color(0.16f, 0.01f, 0.025f)
    val BLOOD_LIGHT = Color(0.50f, 0.045f, 0.06f)
    val Y2K_A = Color(0.07f, 0.11f, 0.55f)
    val Y2K_B = Color(0.86f, 0.24f, 0.70f)
    val NIGHT = Color(0.03f, 0.012f, 0.02f)
    val INK_BG = Color(0.03f, 0.028f, 0.034f)
}

/** Projected 3D point with perspective scale. */
internal data class Proj3D(val x: Float, val y: Float, val z: Float, val scale: Float)

internal fun projectPoint3D(
    x: Float,
    y: Float,
    z: Float,
    cx: Float,
    cy: Float,
    rx: Float = 0f,
    ry: Float = 0f,
    rz: Float = 0f,
    focal: Float = 900f,
): Proj3D {
    var px = x
    var py = y
    var pz = z
    if (rz != 0f) {
        val c = cos(rz); val s = sin(rz)
        val nx = px * c - py * s
        val ny = px * s + py * c
        px = nx; py = ny
    }
    if (ry != 0f) {
        val c = cos(ry); val s = sin(ry)
        val nx = px * c + pz * s
        val nz = -px * s + pz * c
        px = nx; pz = nz
    }
    if (rx != 0f) {
        val c = cos(rx); val s = sin(rx)
        val ny = py * c - pz * s
        val nz = py * s + pz * c
        py = ny; pz = nz
    }
    val denom = max(80f, focal + pz)
    val k = focal / denom
    return Proj3D(cx + px * k, cy + py * k, pz, k)
}

internal fun hslColor(hueDeg: Float, sat: Float, light: Float, alpha: Float = 1f): Color {
    val h = ((hueDeg % 360f) + 360f) % 360f
    val c = (1f - abs(2f * light - 1f)) * sat
    val x = c * (1f - abs((h / 60f) % 2f - 1f))
    val m = light - c / 2f
    val (r, g, b) = when {
        h < 60f -> Triple(c, x, 0f)
        h < 120f -> Triple(x, c, 0f)
        h < 180f -> Triple(0f, c, x)
        h < 240f -> Triple(0f, x, c)
        h < 300f -> Triple(x, 0f, c)
        else -> Triple(c, 0f, x)
    }
    return Color((r + m).coerceIn(0f, 1f), (g + m).coerceIn(0f, 1f), (b + m).coerceIn(0f, 1f), alpha.coerceIn(0f, 1f))
}

internal const val TWO_PI_F = (PI * 2.0).toFloat()
internal const val PI_F = PI.toFloat()

/** Formats seconds as `m:ss` (e.g., for VHS / Tactical / Kill feed overlays). */
internal fun formatClockMMSS(seconds: Double): String {
    if (!seconds.isFinite() || seconds < 0.0) return "00:00"
    val total = seconds.toInt()
    val m = total / 60
    val s = total % 60
    return "%02d:%02d".format(m, s)
}

/** Smooth normalized sine pulse in [0, 1]. */
internal fun sin01(radians: Float): Float = (sin(radians) * 0.5f + 0.5f)

internal fun vecLen(x: Float, y: Float): Float = sqrt(x * x + y * y)
