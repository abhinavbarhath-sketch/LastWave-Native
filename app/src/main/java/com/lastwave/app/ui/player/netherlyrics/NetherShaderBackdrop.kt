/*
 * Based on NetherFlow by Volodya.rua - https://github.com/volodya-rua/NetherFlow
 * GNU GPL v3 only, with additional terms (credit, name and logo): see NOTICE.
 */
package com.lastwave.app.ui.player.netherlyrics

import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.ui.graphics.Color
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Reactive NetherFlow-inspired atmospheric shader backdrops blended beneath the lyrics stage.
 * - API 33+ (Android 13+): real GPU **AGSL `RuntimeShader`** (`Soul`, `Aurora`, `Beams`,
 *   `Black Hole`, `Prism`, `Galaxy`) driven live by audio `kick`, `bass`, `energy`, and theme hues.
 * - API 29–32 fallback (and `minSdk 24` build safety): smooth multi-layer Canvas gradients,
 *   rotating light shafts, starfield, and accretion disk glow.
 */
internal class NetherShaderBackdrop {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val agslCache = HashMap<NfShaderBackdrop, Any?>()

    fun resolveEffective(mode: NfShaderBackdrop, lookKey: String, isExtreme: Boolean): NfShaderBackdrop {
        if (mode != NfShaderBackdrop.AUTO) return mode
        return when (lookKey) {
            "nff" -> NfShaderBackdrop.SOUL
            "black_hole", "tornado" -> NfShaderBackdrop.BLACK_HOLE
            "globe", "orbit", "atom", "dust", "spiral", "swirl" -> NfShaderBackdrop.GALAXY
            "prism", "holo", "chrome", "neon", "speed", "mirror", "laser" -> NfShaderBackdrop.PRISM
            "spotlight", "strobe", "ring", "tunnel", "depth", "extrude", "slam", "drop" -> NfShaderBackdrop.BEAMS
            else -> if (isExtreme) NfShaderBackdrop.BEAMS else NfShaderBackdrop.AURORA
        }
    }

    fun render(
        canvas: Canvas,
        width: Float,
        height: Float,
        scene: NfShaderBackdrop,
        timeSec: Float,
        kick: Float,
        bass: Float,
        energy: Float,
        colorA: Color,
        colorB: Color,
        intensity: Float,
    ) {
        if (scene == NfShaderBackdrop.OFF || scene == NfShaderBackdrop.AUTO || intensity <= 0.01f) return
        if (width < 8f || height < 8f) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val drawn = runCatching {
                drawAgsl(canvas, width, height, scene, timeSec, kick, bass, energy, colorA, colorB, intensity)
            }.getOrDefault(false)
            if (drawn) return
        }
        drawCanvasFallback(canvas, width, height, scene, timeSec, kick, bass, energy, colorA, colorB, intensity)
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun drawAgsl(
        canvas: Canvas,
        w: Float,
        h: Float,
        scene: NfShaderBackdrop,
        timeSec: Float,
        kick: Float,
        bass: Float,
        energy: Float,
        a: Color,
        b: Color,
        intensity: Float,
    ): Boolean {
        val shader = (agslCache.getOrPut(scene) {
            val src = agslSource(scene) ?: return@getOrPut null
            RuntimeShader(src)
        } as? RuntimeShader) ?: return false

        shader.setFloatUniform("uRes", w, h)
        shader.setFloatUniform("uTime", timeSec)
        shader.setFloatUniform("uKick", kick.coerceIn(0f, 1.5f))
        shader.setFloatUniform("uBass", bass.coerceIn(0f, 1.5f))
        shader.setFloatUniform("uEnergy", energy.coerceIn(0f, 1.5f))
        shader.setFloatUniform("uColA", a.red, a.green, a.blue)
        shader.setFloatUniform("uColB", b.red, b.green, b.blue)
        shader.setFloatUniform("uIntensity", intensity.coerceIn(0f, 1f))
        paint.shader = shader
        paint.alpha = 255
        canvas.drawRect(0f, 0f, w, h, paint)
        paint.shader = null
        return true
    }

    private fun agslSource(scene: NfShaderBackdrop): String? = when (scene) {
        NfShaderBackdrop.AURORA -> AGSL_AURORA
        NfShaderBackdrop.BEAMS -> AGSL_BEAMS
        NfShaderBackdrop.BLACK_HOLE -> AGSL_BLACK_HOLE
        NfShaderBackdrop.PRISM -> AGSL_PRISM
        NfShaderBackdrop.GALAXY -> AGSL_GALAXY
        NfShaderBackdrop.SOUL -> AGSL_SOUL
        NfShaderBackdrop.AUTO, NfShaderBackdrop.OFF -> null
    }

    private fun drawCanvasFallback(
        canvas: Canvas,
        w: Float,
        h: Float,
        scene: NfShaderBackdrop,
        t: Float,
        kick: Float,
        bass: Float,
        energy: Float,
        a: Color,
        b: Color,
        intensity: Float,
    ) {
        val al = intensity.coerceIn(0f, 1f)
        when (scene) {
            NfShaderBackdrop.SOUL -> {
                val glow = 0.24f + kick * 0.14f + energy * 0.10f
                paint.shader = RadialGradient(
                    w * (0.5f + 0.08f * sin(t * 0.45f)), h * 0.38f, max(w, h) * (0.70f + bass * 0.12f),
                    intArrayOf(a.toArgbWithAlpha(glow * al), b.toArgbWithAlpha(glow * 0.45f * al), AndroidColor.TRANSPARENT),
                    floatArrayOf(0f, 0.50f, 1f),
                    Shader.TileMode.CLAMP,
                )
                canvas.drawRect(0f, 0f, w, h, paint)
            }
            NfShaderBackdrop.AURORA -> {
                for (i in 0 until 3) {
                    val px = w * (0.28f + 0.22f * i + 0.14f * sin(t * (0.35f + i * 0.12f) + i * 2.1f))
                    val py = h * (0.30f + 0.18f * cos(t * (0.27f + i * 0.11f) + i * 1.4f))
                    val col = if (i % 2 == 0) a else b
                    paint.shader = RadialGradient(
                        px, py, max(w, h) * (0.48f + kick * 0.08f),
                        intArrayOf(col.toArgbWithAlpha((0.26f + energy * 0.10f) * al), AndroidColor.TRANSPARENT),
                        null, Shader.TileMode.CLAMP,
                    )
                    canvas.drawRect(0f, 0f, w, h, paint)
                }
            }
            NfShaderBackdrop.BEAMS -> {
                val cx = w * 0.5f
                val cy = h * 0.24f
                for (i in 0 until 5) {
                    val ang = -0.9f + i * 0.45f + sin(t * 0.5f + i) * 0.18f
                    val ex = cx + sin(ang) * max(w, h) * 1.15f
                    val ey = cy + cos(ang) * max(w, h) * 1.15f
                    val col = if (i % 2 == 0) a else b
                    paint.shader = LinearGradient(
                        cx, cy, ex, ey,
                        intArrayOf(col.toArgbWithAlpha((0.22f + kick * 0.16f) * al), AndroidColor.TRANSPARENT),
                        null, Shader.TileMode.CLAMP,
                    )
                    paint.strokeWidth = max(w, h) * (0.09f + kick * 0.03f)
                    canvas.drawLine(cx, cy, ex, ey, paint)
                }
            }
            NfShaderBackdrop.BLACK_HOLE -> {
                val cx = w * 0.5f
                val cy = h * 0.44f
                val r = min(w, h) * (0.52f + kick * 0.07f)
                paint.shader = RadialGradient(
                    cx, cy, r,
                    intArrayOf(
                        AndroidColor.argb((135 * al).toInt(), 4, 2, 10),
                        a.toArgbWithAlpha((0.36f + kick * 0.12f) * al),
                        b.toArgbWithAlpha(0.16f * al),
                        AndroidColor.TRANSPARENT,
                    ),
                    floatArrayOf(0.22f, 0.34f, 0.62f, 1f),
                    Shader.TileMode.CLAMP,
                )
                canvas.drawCircle(cx, cy, r, paint)
            }
            NfShaderBackdrop.PRISM -> {
                paint.shader = LinearGradient(
                    0f, 0f, w, h,
                    intArrayOf(
                        hslColor((t * 36f) % 360f, 0.85f, 0.56f).toArgbWithAlpha((0.22f + kick * 0.10f) * al),
                        a.toArgbWithAlpha(0.20f * al),
                        b.toArgbWithAlpha(0.20f * al),
                        hslColor((t * 36f + 160f) % 360f, 0.85f, 0.56f).toArgbWithAlpha(0.18f * al),
                    ),
                    null, Shader.TileMode.CLAMP,
                )
                canvas.drawRect(0f, 0f, w, h, paint)
            }
            NfShaderBackdrop.GALAXY -> {
                paint.shader = RadialGradient(
                    w * 0.5f, h * 0.45f, max(w, h) * 0.68f,
                    intArrayOf(a.toArgbWithAlpha((0.24f + kick * 0.08f) * al), b.toArgbWithAlpha(0.16f * al), AndroidColor.TRANSPARENT),
                    floatArrayOf(0f, 0.45f, 1f),
                    Shader.TileMode.CLAMP,
                )
                canvas.drawRect(0f, 0f, w, h, paint)
                paint.shader = null
                for (i in 0 until 38) {
                    val sx = hash2(i, 7) * w + sin(t * 0.25f + i) * 6f
                    val sy = hash2(i, 19) * h + cos(t * 0.20f + i) * 6f
                    val tw = 0.35f + 0.65f * sin01(t * (1.4f + hash2(i, 3) * 2.5f) + i)
                    paint.color = (if (i % 3 == 0) a else Color.White).toArgbWithAlpha(tw * 0.65f * al * (0.85f + kick * 0.3f))
                    canvas.drawCircle(sx, sy, 1.5f + hash2(i, 13) * 2.8f, paint)
                }
            }
            NfShaderBackdrop.AUTO, NfShaderBackdrop.OFF -> Unit
        }
        paint.shader = null
    }

    companion object {
        private const val AGSL_COMMON = """
            uniform float2 uRes;
            uniform float uTime;
            uniform float uKick;
            uniform float uBass;
            uniform float uEnergy;
            uniform float3 uColA;
            uniform float3 uColB;
            uniform float uIntensity;
            float hash(float2 p) {
                return fract(sin(dot(p, float2(127.1, 311.7))) * 43758.5453123);
            }
            float vnoise(float2 p) {
                float2 i = floor(p);
                float2 f = fract(p);
                f = f * f * (3.0 - 2.0 * f);
                float a = hash(i);
                float b = hash(i + float2(1.0, 0.0));
                float c = hash(i + float2(0.0, 1.0));
                float d = hash(i + float2(1.0, 1.0));
                return mix(mix(a, b, f.x), mix(c, d, f.x), f.y);
            }
        """

        internal const val AGSL_AURORA = AGSL_COMMON + """
            half4 main(float2 frag) {
                float2 uv = frag / max(uRes, float2(1.0));
                float aspect = uRes.x / max(uRes.y, 1.0);
                float2 p = float2((uv.x - 0.5) * aspect, uv.y - 0.5);
                float t = uTime * 0.30;
                float n1 = vnoise(p * 2.4 + float2(t, -t * 0.6));
                float n2 = vnoise(p * 3.6 + float2(-t * 0.7, t * 0.6) + n1 * 1.2);
                float ribbon = smoothstep(0.20, 0.84, sin((p.y + n2 * 0.40 + t * 0.22) * 4.2) * 0.5 + 0.5);
                float vig = 1.0 - smoothstep(0.25, 1.08, length(p));
                float glow = (0.24 + uEnergy * 0.15 + uKick * 0.18) * vig * ribbon;
                float3 col = clamp(mix(uColA, uColB, clamp(n2 * 1.15 - 0.08, 0.0, 1.0)) * (0.72 + n1 * 0.28), 0.0, 1.0);
                float alpha = clamp((glow + n1 * 0.10 * vig) * uIntensity, 0.0, 0.56);
                return half4(col * alpha, alpha);
            }
        """

        internal const val AGSL_SOUL = AGSL_COMMON + """
            half4 main(float2 frag) {
                float2 uv = frag / max(uRes, float2(1.0));
                float dx = uv.x - (0.5 + 0.05 * sin(uTime * 0.5));
                float haze = exp(-dx * dx * 8.5) * smoothstep(1.05, 0.12, uv.y);
                float rays = 0.5 + 0.5 * sin(uv.x * 26.0 + vnoise(float2(uv.x * 6.0, uTime * 0.3)) * 2.2);
                float d = length(float2(dx * 1.25, (uv.y - 0.42)));
                float core = exp(-d * d * (3.6 - uBass * 0.7));
                float energy = (core * 0.48 + haze * rays * 0.22) * (0.78 + uKick * 0.34);
                float3 col = clamp(mix(uColB, mix(uColA, float3(1.0, 0.96, 0.92), 0.28), clamp(core * 1.25, 0.0, 1.0)), 0.0, 1.0);
                float alpha = clamp(energy * uIntensity, 0.0, 0.56);
                return half4(col * alpha, alpha);
            }
        """

        internal const val AGSL_BEAMS = AGSL_COMMON + """
            half4 main(float2 frag) {
                float2 uv = frag / max(uRes, float2(1.0));
                float aspect = uRes.x / max(uRes.y, 1.0);
                float2 p = float2((uv.x - 0.5) * aspect, uv.y - 0.18);
                float ang = atan(p.x, max(p.y, -0.3));
                float dist = length(p);
                float fan = pow(max(0.0, cos(ang * 5.0 + sin(uTime * 0.42) * 1.0)), 5.0);
                float fan2 = pow(max(0.0, cos(ang * 3.0 - uTime * 0.26)), 4.0);
                float falloff = smoothstep(1.30, 0.06, dist) * (0.62 + uKick * 0.44);
                float mixAmt = fan2 / max(fan + fan2, 0.001);
                float3 col = clamp(mix(uColA, uColB, mixAmt * 0.8), 0.0, 1.0);
                float alpha = clamp((fan * 0.30 + fan2 * 0.18) * falloff * uIntensity, 0.0, 0.48);
                return half4(col * alpha, alpha);
            }
        """

        internal const val AGSL_BLACK_HOLE = AGSL_COMMON + """
            half4 main(float2 frag) {
                float2 uv = frag / max(uRes, float2(1.0));
                float aspect = uRes.x / max(uRes.y, 1.0);
                float2 p = float2((uv.x - 0.5) * aspect, uv.y - 0.44);
                float2 dp = float2(p.x, p.y * 2.45);
                float r = length(dp);
                float ang = atan(dp.y, dp.x);
                float swirl = vnoise(float2(r * 7.0 - uTime * 0.85, ang * 2.4 + r * 3.0));
                float ring = exp(-pow((r - 0.28 - uBass * 0.03) * 9.0, 2.0));
                float disk = exp(-pow((r - 0.34) * 4.2, 2.0)) * (0.45 + swirl * 0.75);
                float hole = 1.0 - smoothstep(0.13, 0.20, length(p));
                float glow = clamp((ring * 0.88 + disk * 0.50) * (0.8 + uKick * 0.35), 0.0, 1.0);
                float3 col = clamp(mix(uColB, uColA, clamp(ring + swirl * 0.4, 0.0, 1.0)) * glow, 0.0, 1.0) * (1.0 - hole * 0.88);
                float alpha = clamp((ring * 0.62 + disk * 0.36 + hole * 0.46) * uIntensity, 0.0, 0.62);
                return half4(col * alpha, alpha);
            }
        """

        internal const val AGSL_PRISM = AGSL_COMMON + """
            half4 main(float2 frag) {
                float2 uv = frag / max(uRes, float2(1.0));
                float t = uTime * 0.45;
                float band = uv.x * 1.3 + uv.y * 0.8 + vnoise(uv * 2.8 + float2(t * 0.3, -t * 0.2)) * 0.30;
                float3 rainbow = 0.5 + 0.5 * cos(6.28318 * (band + t * 0.20 + float3(0.0, 0.33, 0.67)));
                float gleam = pow(max(0.0, sin((uv.x - uv.y * 0.8) * 8.0 + t * 1.2)), 4.0);
                float3 base = mix(mix(uColA, uColB, uv.y), rainbow, 0.42);
                float3 col = clamp(base * (0.66 + gleam * 0.34), 0.0, 1.0);
                float alpha = clamp((0.14 + gleam * 0.16 + uEnergy * 0.10 + uKick * 0.08) * uIntensity, 0.0, 0.46);
                return half4(col * alpha, alpha);
            }
        """

        internal const val AGSL_GALAXY = AGSL_COMMON + """
            half4 main(float2 frag) {
                float2 uv = frag / max(uRes, float2(1.0));
                float aspect = uRes.x / max(uRes.y, 1.0);
                float2 p = float2((uv.x - 0.5) * aspect, uv.y - 0.45);
                float r = length(p);
                float a = atan(p.y, p.x);
                float spiral = sin(a * 2.0 + r * 7.5 - uTime * 0.42) * 0.5 + 0.5;
                float neb = vnoise(p * 3.2 + float2(uTime * 0.1, -uTime * 0.08));
                float arms = exp(-r * 2.1) * (0.35 + spiral * 0.65) * (0.58 + neb * 0.55);
                float2 cell = floor(frag / 26.0);
                float2 local = fract(frag / 26.0) - 0.5;
                float star = step(0.92, hash(cell)) * smoothstep(0.16, 0.0, length(local)) * (0.5 + 0.5 * sin(uTime * 2.8 + hash(cell) * 20.0));
                float3 nebCol = mix(uColB, uColA, neb) * clamp(0.75 + uKick * 0.25, 0.0, 1.0);
                float3 col = clamp(mix(nebCol, float3(1.0), clamp(star * 1.4, 0.0, 1.0)), 0.0, 1.0);
                float alpha = clamp((arms * 0.54 + star * 0.58) * uIntensity, 0.0, 0.58);
                return half4(col * alpha, alpha);
            }
        """
    }
}
