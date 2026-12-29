/*
 * Ported line-for-line from NetherFlow by Volodya.rua - https://github.com/volodya-rua/NetherFlow
 * Source: pc/src/edges/looks.rs (v1.6.10)
 * GNU GPL v3 only, with additional terms (credit, name and logo): see NOTICE.
 */
package com.lastwave.app.ui.edgelight

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure Kotlin, line-for-line port of NetherFlow's `pc/src/edges/looks.rs` mesh renderer.
 *
 * Produces two indexed triangle meshes per frame:
 *  - [normal]: drawn with `SRC_OVER` (premultiplied / unpremultiplied equivalent ARGB)
 *  - [add]: drawn with `PLUS` / `ADD` (`dst + src * src_a`)
 *
 * Splitting `egui`'s premultiplied `Color32` into `(normal, add)` reproduces:
 *  - `fade(c, a)` -> `normal` (`SRC_OVER`, argb `(round(a*255), c.r, c.g, c.b)`)
 *  - `lit(c, a, 0)` -> `normal` (`SRC_OVER`, black alpha `a`)
 *  - `lit(c, a, 1)` (`add(c, a)`) -> `add` (`PLUS`, argb `(round(a*255), c.r, c.g, c.b)`)
 *  - `shine(c, a)` -> `normal` black alpha `0.5 * a` + `add` `(round(a*255), c.r, c.g, c.b)`
 */
object NetherFlowLooks {
    private const val PI_F = PI.toFloat()
    private const val TAU_F = (PI * 2.0).toFloat()
    private const val SQRT_2_F = 1.41421356f

    /** NetherFlow's `LOOKS`, in exact upstream order. */
    val LOOKS: List<String> = listOf("Wave", "Bars", "Neon", "Glow", "Aurora", "Spikes", "Rim", "Trace")

    /** NetherFlow's `GLOWS`: (reach, wash, core). */
    data class GlowSpec(val reach: Float, val wash: Float, val core: Float)

    val GLOWS: Array<GlowSpec> = arrayOf(
        GlowSpec(0.65f, 0.22f, 0.8f),
        GlowSpec(1.0f, 0.4f, 0.9f),
        GlowSpec(1.45f, 0.62f, 1.0f),
    )

    data class Pos(val x: Float, val y: Float) {
        operator fun plus(v: Vec) = Pos(x + v.x, y + v.y)
        operator fun minus(v: Vec) = Pos(x - v.x, y - v.y)
        operator fun minus(p: Pos) = Vec(x - p.x, y - p.y)
    }

    data class Vec(val x: Float, val y: Float) {
        operator fun plus(v: Vec) = Vec(x + v.x, y + v.y)
        operator fun times(k: Float) = Vec(x * k, y * k)
        operator fun unaryMinus() = Vec(-x, -y)
        fun lengthSq(): Float = x * x + y * y
        fun length(): Float = sqrt(lengthSq())
        fun normalized(): Vec {
            val l = length()
            return if (l > 0f) Vec(x / l, y / l) else Vec(0f, 0f)
        }

        companion object {
            val ZERO = Vec(0f, 0f)
            fun angled(angle: Float): Vec = Vec(cos(angle), sin(angle))
        }
    }

    data class RectF(val minX: Float, val minY: Float, val maxX: Float, val maxY: Float) {
        val width: Float get() = maxX - minX
        val height: Float get() = maxY - minY
        val center: Pos get() = Pos((minX + maxX) * 0.5f, (minY + maxY) * 0.5f)
        val leftBottom: Pos get() = Pos(minX, maxY)
        val rightTop: Pos get() = Pos(maxX, minY)
        val leftTop: Pos get() = Pos(minX, minY)
    }

    /** Exact RGB color (0..255) paired with alpha (0..255) and blend semantics. */
    data class Col(
        val r: Int,
        val g: Int,
        val b: Int,
        val a: Int = 255,
        val mode: BlendKind = BlendKind.NORMAL,
    ) {
        fun gammaMultiply(k: Float): Col {
            val c = k.coerceIn(0f, 1f)
            return when (mode) {
                BlendKind.NORMAL -> copy(a = (a * c).roundToInt().coerceIn(0, 255))
                BlendKind.ADD -> copy(a = (a * c).roundToInt().coerceIn(0, 255))
                BlendKind.SHINE -> copy(a = (a * c).roundToInt().coerceIn(0, 255))
            }
        }

        fun toArgb(): Int =
            ((a.coerceIn(0, 255) shl 24) or
                (r.coerceIn(0, 255) shl 16) or
                (g.coerceIn(0, 255) shl 8) or
                b.coerceIn(0, 255))

        companion object {
            val TRANSPARENT = Col(0, 0, 0, 0, BlendKind.NORMAL)
            val BLACK = Col(0, 0, 0, 255, BlendKind.NORMAL)
            val WHITE = Col(255, 255, 255, 255, BlendKind.NORMAL)
            val RED = Col(255, 0, 0, 255, BlendKind.NORMAL)
            val BLUE = Col(0, 0, 255, 255, BlendKind.NORMAL)

            fun fromRgb(r: Int, g: Int, b: Int) = Col(r and 0xFF, g and 0xFF, b and 0xFF, 255, BlendKind.NORMAL)

            fun fromArgb(argb: Int) = Col(
                r = (argb ushr 16) and 0xFF,
                g = (argb ushr 8) and 0xFF,
                b = argb and 0xFF,
                a = 255,
                mode = BlendKind.NORMAL,
            )

            fun fromBlackAlpha(a: Int) = Col(0, 0, 0, a.coerceIn(0, 255), BlendKind.NORMAL)
        }
    }

    enum class BlendKind { NORMAL, ADD, SHINE }

    data class Theme(val bg: Col, val a: Col, val b: Col, val ink: Col)

    data class Heard(
        val bands: FloatArray, // length 64
        val slow: FloatArray,  // length 64
        val beat: Boolean,
        val kick: Float,
        val nowMs: Double,
        val dt: Float,
    )

    data class RimSet(
        val still: Boolean,
        val glow: Int,
        val a: Col,
        val b: Col,
        val mix: Float,
    )

    /** Growable primitive vertex/index buffer matching `egui::epaint::Mesh`. */
    class MeshBuf(initialVerts: Int = 512, initialIndices: Int = 1536) {
        var pos = FloatArray(initialVerts * 2)
        var colors = IntArray(initialVerts)
        var indices = ShortArray(initialIndices)
        var vertCount = 0
        var idxCount = 0

        fun clear() {
            vertCount = 0
            idxCount = 0
        }

        fun vertex(x: Float, y: Float, argb: Int): Int {
            val i = vertCount
            if (i * 2 + 2 > pos.size) {
                pos = pos.copyOf(max(pos.size * 2, i * 2 + 128))
            }
            if (i >= colors.size) {
                colors = colors.copyOf(max(colors.size * 2, i + 64))
            }
            pos[i * 2] = x
            pos[i * 2 + 1] = y
            colors[i] = argb
            vertCount = i + 1
            return i
        }

        fun tri(a: Int, b: Int, c: Int) {
            if (idxCount + 3 > indices.size) {
                indices = indices.copyOf(max(indices.size * 2, idxCount + 192))
            }
            indices[idxCount] = a.toShort()
            indices[idxCount + 1] = b.toShort()
            indices[idxCount + 2] = c.toShort()
            idxCount += 3
        }
    }

    /** Output meshes for a single frame. */
    class FrameMesh {
        val normal = MeshBuf(2048, 6144)
        val add = MeshBuf(1024, 3072)

        fun clear() {
            normal.clear()
            add.clear()
        }

        val totalVertices: Int get() = normal.vertCount + add.vertCount
    }

    internal data class TrailSample(val went: Double, val clock: Double, val lvl: Float)

    /** Persistent per-instance animation state (`looks::Fx`). */
    class Fx {
        var at: Float = 0.62f
        var flare: Float = 0f
        var went: Double = 0.0
        var clock: Double = 0.0
        var pace: Float = 0.85f
        var lvl: Float = 0.45f
        var tail: Float = 0.9f
        internal val trail: ArrayDeque<TrailSample> = ArrayDeque()
        var rot: Float = 0f
        var pulse: Float = 0f
        internal var mask: Mask? = null
        val env: FloatArray = FloatArray(64)
        var kick: Float = 0f
        var swell: Float = 0f

        fun reset() {
            at = 0.62f
            flare = 0f
            went = 0.0
            clock = 0.0
            pace = 0.85f
            lvl = 0.45f
            tail = 0.9f
            trail.clear()
            rot = 0f
            pulse = 0f
            mask = null
            env.fill(0f)
            kick = 0f
            swell = 0f
        }
    }

    /**
     * Draw one frame of NetherFlow edge lighting around [r] into [out].
     *
     * @param size Edge size factor (`Small=0.6`, `Medium=1.0`, `Large=1.5`, `Huge=2.2`).
     * @param aa One pixel in logical units (`1f / density`).
     * @param cornerRadiusOverride Optional hardware OLED corner radius in logical units.
     *        When null, uses NetherFlow's exact `min(28, min(w, h) * 0.04)`.
     */
    fun draw(
        fx: Fx,
        look: String,
        r: RectF,
        th: Theme,
        size: Float,
        rim: RimSet,
        o: Heard,
        aa: Float,
        out: FrameMesh = FrameMesh(),
        cornerRadiusOverride: Float? = null,
    ): FrameMesh {
        out.clear()
        val up = ease(o.dt, 0.06f)
        val down = ease(o.dt, 0.35f)
        for (i in 0 until 64) {
            val v = o.bands[i]
            val e = fx.env[i]
            fx.env[i] = e + (v - e) * if (v > e) up else down
        }
        fx.kick += (o.kick - fx.kick) * if (o.kick > fx.kick) up else down
        val env = fx.env
        val eased = Heard(env, o.slow, o.beat, fx.kick, o.nowMs, o.dt)

        val w = r.width
        val h = r.height
        if (w <= 1f || h <= 1f) return out

        val dd = min(w, h) * (if (w <= 720f) 0.1f else 0.07f) * size
        val bass = (eased.bands[0] + eased.bands[1] + eased.bands[2] + eased.bands[3]) / 4f
        var midsSum = 0f
        for (i in 8 until 40) midsSum += eased.slow[i]
        val mids = midsSum / 32f

        val pen = Pen(out, aa.coerceAtLeast(0.25f))
        val a = th.a
        val b = th.b
        val ink = th.ink

        fun reach(src: FloatArray, f: Float): (Int) -> Float = { k ->
            dd * (0.04f + src[k] * 0.96f) * f
        }

        when (look) {
            "Rim" -> rimLook(pen, fx, r, dd, size, bass, rim, eased, cornerRadiusOverride)
            "Trace" -> trace(pen, fx, r, th, dd, bass, mids, eased, cornerRadiusOverride)
            "Glow" -> {
                val gBass = (eased.bands[0] + eased.bands[1] + eased.bands[2]) / 3f
                var slowSum = 0f
                for (i in 0 until 64) slowSum += eased.slow[i]
                val slow = slowSum / 64f
                val deep = dd * (0.5f + gBass * 1.6f)
                val lo = 0.05f + slow * 0.12f
                val hi = 0.16f + gBass * 0.42f
                val stops = arrayOf(
                    Stop(0f, a, hi),
                    Stop(0.16f, a, hi * 0.6f),
                    Stop(0.36f, mix(a, b, 0.6f), hi * 0.26f + lo * 0.6f),
                    Stop(0.62f, b, lo * 0.5f),
                    Stop(0.84f, b, lo * 0.15f),
                    Stop(1f, b, 0f),
                )
                val cut = floatArrayOf(0.08f, 0.16f, 0.26f, 0.36f, 0.48f, 0.62f, 0.8f).map { deep * it }.toFloatArray()
                for (sd in sides(r)) {
                    pen.under(sd, listOf(0f to deep, sd.len to deep), cut) { d -> grad(stops, d / deep) }
                }
            }
            "Aurora" -> {
                val t = (eased.nowMs / 1000.0).toFloat()
                val swell = 0.45f + mids * 1.1f + bass * 0.5f
                val fall = dd * 1.7f
                val cut = floatArrayOf(fall)
                val layers = arrayOf(
                    Triple(0f, a, 0.5f),
                    Triple(1f, b, 0.8f),
                    Triple(2f, ink, 1.3f),
                )
                for (pass in 0..1) {
                    for (sd in sides(r)) {
                        for ((k, col, sp) in layers) {
                            val top = (if (k == 2f) 0.07f else 0.2f) * swell
                            val pts = ArrayList<Pair<Float, Float>>(49)
                            for (i in 0..48) {
                                val u = i / 48f
                                val sway = 0.5f + 0.4f * sin(u * 9f + t * sp + k * 2.1f) * sin(u * 3.3f - t * sp * 0.6f + k)
                                val d = dd * sway * (0.7f + mids * 1.1f + bass * 0.5f) * (0.2f + 0.8f * sin(PI_F * u))
                                pts.add(u * sd.len to d)
                            }
                            pen.under(sd, pts, cut) { d -> lit(col, top * max(0f, 1f - d / fall), pass) }
                        }
                    }
                }
            }
            else -> {
                for (sd in sides(r)) {
                    when (look) {
                        "Spikes" -> {
                            val n = max(24, jsRound(sd.len / 18f).toInt())
                            val wd = sd.len / n
                            val tip = reach(eased.bands, 1.3f)
                            val pts = ArrayList<Pair<Float, Float>>(n * 2 + 1)
                            pts.add(0f to 0f)
                            for (i in 0 until n) {
                                pts.add((i + 0.5f) * wd to tip(band(i, n)))
                                pts.add((i + 1) * wd to 0f)
                            }
                            val span = dd * 1.3f
                            val stops = arrayOf(Stop(0f, a, 0.8f), Stop(1f, b, 0.06f))
                            pen.under(sd, pts, floatArrayOf(span * 0.25f, span * 0.5f, span * 0.75f)) { d -> grad(stops, d / span) }
                            val outline = pts.map { (s, d) -> sd.at(s, d) }
                            pen.line(outline, true, 1f) { fade(ink, 0.45f) }
                        }
                        "Bars" -> {
                            val n = max(24, jsRound(sd.len / 15f).toInt())
                            val bw = max(2f, sd.len / n * 0.34f)
                            val tall = reach(eased.bands, 1f)
                            val bars = List(n) { i -> ((i + 0.5f) / n * sd.len) to tall(band(i, n)) }
                            pen.capsules(sd, bars, bw * 2f, fade(b, 0.1f))
                            val passes = arrayOf(
                                bw * 2f to fade(a, 0.32f),
                                bw to fade(a, 0.95f),
                                max(1f, bw * 0.3f) to fade(ink, 0.55f),
                            )
                            for ((wd, col) in passes) {
                                for ((s, hh) in bars) {
                                    pen.line(listOf(sd.at(s, 0f), sd.at(s, hh)), false, wd) { col }
                                }
                            }
                        }
                        "Neon" -> {
                            val line = sd.pts(wave(sd.len, reach(eased.bands, 1f)))
                            pen.line(line, false, 16f) { fade(a, 0.12f) }
                            pen.line(line, false, 6f) { fade(a, 0.4f) }
                            pen.line(line, false, 1.6f) { fade(ink, 0.95f) }
                            pen.line(sd.pts(wave(sd.len, reach(eased.slow, 0.7f))), false, 2f) { fade(b, 0.55f) }
                        }
                        else -> {
                            // Wave
                            pen.under(sd, wave(sd.len, reach(eased.slow, 1.3f)), EMPTY_CUT) { fade(b, 0.1f) }
                            val crest = wave(sd.len, reach(eased.bands, 1f))
                            pen.under(sd, crest, EMPTY_CUT) { fade(a, 0.22f) }
                            val line = sd.pts(crest)
                            pen.line(line, false, 8f) { fade(a, 0.22f) }
                            pen.line(line, false, 2f) { a }
                            pen.line(sd.pts(wave(sd.len, reach(eased.bands, 0.55f))), false, 1f) { fade(ink, 0.4f) }
                        }
                    }
                }
            }
        }
        return out
    }

    private val EMPTY_CUT = FloatArray(0)

    private fun trace(
        pen: Pen,
        fx: Fx,
        r: RectF,
        th: Theme,
        dd: Float,
        bass: Float,
        mids: Float,
        o: Heard,
        cornerRadiusOverride: Float?,
    ) {
        val path = frame(r, 1.5f, 1e4f, cornerRadiusOverride)
        val lp = Loop(path)
        val per = lp.total
        val e = min(1f, bass * 1.2f)
        fx.swell = if (o.beat) 1f else fx.swell * exp(-o.dt / 0.3f)
        fx.flare += (fx.swell - fx.flare) * ease(o.dt, 0.08f)

        fx.pace = easeTowards(fx.pace, 0.85f + e * 0.3f + mids * 0.12f + fx.flare * 0.12f, o.dt, 0.3f, 0.8f)
        fx.lvl = easeTowards(fx.lvl, min(1.5f, 0.45f + e * 0.6f + mids * 0.3f + fx.flare * 0.45f), o.dt, 0.05f, 0.3f)
        fx.tail = easeTowards(fx.tail, 0.9f + mids * 0.9f + e * 0.3f, o.dt, 0.5f, 1.0f)

        val step = o.dt * fx.pace / 2.4f
        fx.at = remEuclid(fx.at - step, 1f)
        fx.went += step.toDouble()
        fx.clock += o.dt.toDouble()
        fx.trail.addLast(TrailSample(fx.went, fx.clock, fx.lvl))
        while (fx.trail.size > 2 && fx.clock - fx.trail[1].clock > 4.0) {
            fx.trail.removeFirst()
        }

        val head = fx.at * per
        val front = dd * 0.3f
        val hot = mix(th.a, th.ink, 0.65f)

        fun laid(d: Float): Pair<Float, Float>? {
            if (d <= 0f) {
                return (fx.lvl * smooth(-front, 0f, d)) to 0f
            }
            val want = fx.went - (d / per).toDouble()
            val j = partitionPointTrail(fx.trail, want)
            if (j <= 0) return null
            val s0 = fx.trail[j - 1]
            val s1 = if (j < fx.trail.size) fx.trail[j] else s0
            val k = ((want - s0.went) / max(1e-12, s1.went - s0.went)).coerceIn(0.0, 1.0)
            val x = (((fx.clock - (s0.clock + (s1.clock - s0.clock) * k)).toFloat()) / fx.tail).coerceIn(0f, 1f)
            val l = (s0.lvl + (s1.lvl - s0.lvl) * k.toFloat()) * (1f - x) * (1f - x) * (1f - smooth(0.8f, 0.95f, d / per))
            return l to x
        }

        val ds = ArrayList<Float>(512)
        var d = -front
        while (d < per * 0.95f) {
            ds.add(d)
            d += min(per / 400f, 2.5f + abs(d) * 0.012f)
        }
        for (i in 0 until path.size) {
            val c = remEuclid(lp.at[i] - head, per)
            if (c > -front && c < per * 0.95f) ds.add(c)
            val c2 = c - per
            if (c2 > -front && c2 < per * 0.95f) ds.add(c2)
        }
        ds.sort()
        val dedup = ArrayList<Float>(ds.size)
        for (v in ds) {
            if (dedup.isEmpty() || abs(v - dedup[dedup.size - 1]) >= 0.05f) dedup.add(v)
        }

        val pts = ArrayList<TracePt>(dedup.size)
        for (dv in dedup) {
            val lx = laid(dv) ?: break
            pts.add(TracePt(lp.point(head + dv), lx.first, lx.second))
            if (lx.second >= 1f) break
        }

        pen.line(path, true, 1f) { fade(th.a, 0.04f + fx.lvl * 0.04f) }

        val n = pts.size
        val inward = Array(n) { i ->
            val pNext = pts[min(n - 1, i + 1)].p
            val pPrev = pts[max(0, i - 1)].p
            val dir = (pNext - pPrev).normalized()
            Vec(-dir.y, dir.x)
        }
        val cool = arrayOf(
            Stop(0f, th.ink, 1f),
            Stop(0.18f, hot, 1f),
            Stop(0.5f, th.a, 1f),
            Stop(1f, th.b, 1f),
        )

        fun layer(wd: Float, least: Float, al: Float, sh: Float, sl: Float, soft: Boolean, col: (Float) -> Col) {
            val rib = ArrayList<RibPt>(n)
            for (i in 0 until n) {
                val pt = pts[i]
                val v = inward[i]
                val hw = max(least, wd * (0.45f + 0.55f * min(1f, pt.l))) * 0.5f
                rib.add(RibPt(pt.p + v * (sh + sl * min(1.5f, pt.l)), hw, shine(col(pt.x), al * pt.l)))
            }
            pen.ribbon(rib, soft)
        }

        layer(dd * 1.2f, 0f, 0.3f, dd * 0.28f, 0f, true) { x -> mix(th.a, th.b, 0.35f + 0.65f * x) }
        layer(dd * 0.32f, 0f, 0.45f, dd * 0.05f, 0f, true) { x -> mix(th.a, th.b, x * 0.8f) }
        layer(dd * 0.09f, 3f, 0.45f, dd * 0.06f, dd * 0.12f, true) { x -> mix(th.b, th.ink, 0.25f * (1f - x)) }
        layer(dd * 0.09f, 3f, 0.85f, 0f, 0f, true) { x -> grad(cool, 0.18f + x * 0.82f) }

        val top = r.center.x - path[0].x
        val topL = laid(remEuclid(top - head, per))
        if (topL != null && topL.first > 0.004f) {
            val l = topL.first
            val s = per * 0.03f
            fun glint(wd: Float, al: Float, col: Col): List<RibPt> = List(25) { i ->
                val u = i / 12f - 1f
                val k = (1f - u * u) * (1f - u * u)
                RibPt(lp.point(top + u * s), wd * (0.4f + 0.6f * k) * 0.5f, shine(col, al * l * k))
            }
            pen.ribbon(glint(dd * 0.3f, 0.4f, th.a), true)
            pen.ribbon(glint(dd * 0.045f, 0.5f, hot), false)
        }

        layer(dd * 0.026f, 1.3f, 1f, 0f, 0f, false) { x -> grad(cool, x) }
        pen.glow(lp.point(head), dd * (0.9f + 0.4f * fx.flare), mix(th.a, th.ink, 0.4f), 0.6f * min(1.2f, fx.lvl))
    }

    private fun rimLook(
        pen: Pen,
        fx: Fx,
        r: RectF,
        dd: Float,
        size: Float,
        bass: Float,
        set: RimSet,
        o: Heard,
        cornerRadiusOverride: Float?,
    ) {
        val w = r.width
        val h = r.height
        val g = GLOWS[set.glow.coerceIn(0, 2)]
        val key = MaskKey(
            w.roundToInt(),
            h.roundToInt(),
            dd.roundToInt(),
            set.glow.coerceIn(0, 2),
            cornerRadiusOverride?.roundToInt() ?: -1,
        )
        var mask = fx.mask
        if (mask == null || mask.key != key || mask.atX != r.minX || mask.atY != r.minY) {
            mask = Mask.create(r, dd, g.reach, key, cornerRadiusOverride)
            fx.mask = mask
        }

        val still = set.still
        fx.swell = if (still) 0f else max(
            if (o.beat) 0.5f + o.kick * 0.3f else 0f,
            fx.swell * exp(-o.dt / 0.35f),
        )
        fx.pulse += (fx.swell - fx.pulse) * ease(o.dt, 0.08f)
        fx.rot += o.dt * if (still) 0.035f else 0.08f + bass * 0.3f + fx.pulse * 0.6f
        val lift = if (still) {
            0.8f + 0.12f * sin((o.nowMs / 1250.0).toFloat())
        } else {
            0.58f + bass * 0.2f + o.kick * 0.2f + fx.pulse * 0.3f
        }

        val p = set.mix
        val q = p * 0.5f
        val s = min(p, 1f - p) * 0.45f
        val stops = arrayOf(
            0f to set.a,
            (q - s) to set.a,
            (q + s) to set.b,
            (1f - q - s) to set.b,
            (1f - q + s) to set.a,
            1f to set.a,
        )
        val rotTurns = fx.rot / TAU_F
        fun flow(turnVal: Float): Col {
            val t = remEuclid(turnVal - rotTurns, 1f)
            for (i in 0 until stops.size - 1) {
                val (t0, c0) = stops[i]
                val (t1, c1) = stops[i + 1]
                if (t <= t1) {
                    return mix(c0, c1, (t - t0) / max(1e-6f, t1 - t0))
                }
            }
            return set.a
        }

        val core = min(1f, g.core * lift) + fx.pulse * 0.6f
        val wash = min(min(1f, (if (w <= 720f) 0.6f else 1f) / size), g.wash * lift * (1f + fx.pulse * 0.7f))

        val nMesh = pen.out.normal
        val base = nMesh.vertCount
        val count = mask.xs.size
        for (k in 0 until count) {
            val alpha = min(1f, mask.core[k] * core + mask.wash[k] * wash)
            val col = fade(flow(mask.turn[k]), alpha)
            nMesh.vertex(mask.xs[k], mask.ys[k], col.toArgb())
        }
        val tris = mask.tris
        var i = 0
        while (i < tris.size) {
            nMesh.tri(base + tris[i], base + tris[i + 1], base + tris[i + 2])
            i += 3
        }

        val c = r.center
        val al = min(1f, 0.35f + lift * 0.5f)
        pen.line(frame(r, 1f, 16f, cornerRadiusOverride), true, 1.2f + fx.pulse * 1.4f) { at ->
            fade(flow(turn(at - c)), al)
        }
    }

    private data class TracePt(val p: Pos, val l: Float, val x: Float)
    private data class RibPt(val p: Pos, val hw: Float, val c: Col)
    internal data class Stop(val at: Float, val c: Col, val a: Float)

    internal data class MaskKey(val w: Int, val h: Int, val dd: Int, val glow: Int, val radOverride: Int)

    internal class Mask(
        val key: MaskKey,
        val atX: Float,
        val atY: Float,
        val xs: FloatArray,
        val ys: FloatArray,
        val core: FloatArray,
        val wash: FloatArray,
        val turn: FloatArray,
        val tris: IntArray,
    ) {
        companion object {
            fun create(r: RectF, dd: Float, reach: Float, key: MaskKey, radOverride: Float?): Mask {
                val w = r.width
                val h = r.height
                val sc = dd * 0.14f
                val sw = dd * 0.6f * reach
                val rad = radOverride?.coerceIn(4f, min(w, h) * 0.45f) ?: (min(w, h) * 0.04f).coerceIn(4f, 28f)

                fun lines(len: Float): FloatArray {
                    val e = min(len * 0.5f, 4f * max(sw, sc))
                    val list = ArrayList<Float>(96)
                    for (k in 0..24) {
                        val u = k / 24f
                        val off = e * u * u
                        list.add(off)
                        list.add(len - off)
                    }
                    val n = ceil((len - 2f * e) / 32f).toInt()
                    for (k in 1 until n) {
                        list.add(e + (len - 2f * e) * k / n)
                    }
                    list.sort()
                    val dedup = ArrayList<Float>(list.size)
                    for (v in list) {
                        if (dedup.isEmpty() || abs(v - dedup[dedup.size - 1]) >= 0.05f) dedup.add(v)
                    }
                    return dedup.toFloatArray()
                }

                val xsGrid = lines(w)
                val ysGrid = lines(h)
                val cells = cornerCells(rad)
                val total = xsGrid.size * ysGrid.size
                val xs = FloatArray(total)
                val ys = FloatArray(total)
                val core = FloatArray(total)
                val wash = FloatArray(total)
                val turnArr = FloatArray(total)

                var idx = 0
                for (y in ysGrid) {
                    for (x in xsGrid) {
                        xs[idx] = r.minX + x
                        ys[idx] = r.minY + y
                        core[idx] = light(x, y, w, h, sc, cells)
                        wash[idx] = light(x, y, w, h, sw, cells)
                        turnArr[idx] = turn(Vec(x - w * 0.5f, y - h * 0.5f))
                        idx++
                    }
                }

                val nx = xsGrid.size
                val ny = ysGrid.size
                val triList = ArrayList<Int>(total * 6)
                for (j in 0 until ny - 1) {
                    for (i in 0 until nx - 1) {
                        val q0 = j * nx + i
                        val q1 = q0 + 1
                        val q2 = q0 + nx + 1
                        val q3 = q0 + nx
                        if (max(core[q0], wash[q0]) > 0.001f ||
                            max(core[q1], wash[q1]) > 0.001f ||
                            max(core[q2], wash[q2]) > 0.001f ||
                            max(core[q3], wash[q3]) > 0.001f
                        ) {
                            triList.add(q0); triList.add(q1); triList.add(q2)
                            triList.add(q0); triList.add(q2); triList.add(q3)
                        }
                    }
                }
                return Mask(key, r.minX, r.minY, xs, ys, core, wash, turnArr, triList.toIntArray())
            }
        }
    }

    internal data class Cell(val u: Float, val v: Float, val area: Float)

    internal fun cornerCells(rad: Float): List<Cell> {
        val n = 8
        val c = rad / n
        val out = ArrayList<Cell>(n * n)
        for (j in 0 until n) {
            for (i in 0 until n) {
                var hits = 0
                for (v in 0 until 4) {
                    for (u in 0 until 4) {
                        val x = (i + (u + 0.5f) / 4f) * c
                        val y = (j + (v + 0.5f) / 4f) * c
                        if ((x - rad) * (x - rad) + (y - rad) * (y - rad) > rad * rad) hits++
                    }
                }
                if (hits > 0) {
                    out.add(Cell((i + 0.5f) * c, (j + 0.5f) * c, hits / 16f * c * c))
                }
            }
        }
        return out
    }

    internal fun light(x: Float, y: Float, w: Float, h: Float, s: Float, cells: List<Cell>): Float {
        if (s <= 1e-6f) return 0f
        var inside = (phi(x / s) - phi((x - w) / s)) * (phi(y / s) - phi((y - h) / s))
        val k = 1f / (TAU_F * s * s)
        val inv2s2 = 1f / (2f * s * s)
        val reach = 6f * s + 30f
        val corners = floatArrayOf(x, y, w - x, y, x, h - y, w - x, h - y)
        var ci = 0
        while (ci < 8) {
            val cx = corners[ci]
            val cy = corners[ci + 1]
            if (cx < reach && cy < reach) {
                var sum = 0f
                for (cell in cells) {
                    val dx = cx - cell.u
                    val dy = cy - cell.v
                    sum += cell.area * k * exp(-(dx * dx + dy * dy) * inv2s2)
                }
                inside -= sum
            }
            ci += 2
        }
        return (2f * (1f - inside)).coerceIn(0f, 1f)
    }

    internal fun phi(x: Float): Float = 0.5f * (1f + erf(x / SQRT_2_F))

    internal fun erf(x: Float): Float {
        val ax = abs(x)
        val t = 1f / (1f + 0.3275911f * ax)
        val y = 1f - (((((1.061405429f * t - 1.453152027f) * t) + 1.421413741f) * t - 0.284496736f) * t + 0.254829592f) * t * exp(-x * x)
        return if (x < 0f) -y else y
    }

    internal fun ease(dt: Float, tau: Float): Float = 1f - exp(-dt / tau)

    private fun easeTowards(cur: Float, target: Float, dt: Float, up: Float, down: Float): Float =
        cur + (target - cur) * ease(dt, if (target > cur) up else down)

    internal fun smooth(lo: Float, hi: Float, x: Float): Float {
        val k = ((x - lo) / (hi - lo)).coerceIn(0f, 1f)
        return k * k * (3f - 2f * k)
    }

    internal fun turn(v: Vec): Float = remEuclid(atan2(v.y, v.x) / TAU_F, 1f)

    internal fun remEuclid(x: Float, m: Float): Float {
        val r = x % m
        return if (r < 0f) r + m else r
    }

    fun fade(c: Col, k: Float): Col = c.gammaMultiply(k.coerceIn(0f, 1f))

    fun mix(a: Col, b: Col, k: Float): Col {
        val t = k.coerceIn(0f, 1f)
        fun lerp(x: Int, y: Int): Int = (x + (y - x) * t).roundToInt().coerceIn(0, 255)
        return Col(lerp(a.r, b.r), lerp(a.g, b.g), lerp(a.b, b.b), lerp(a.a, b.a), BlendKind.NORMAL)
    }

    fun shine(c: Col, a: Float): Col {
        val cl = a.coerceIn(0f, 1f)
        return Col(c.r, c.g, c.b, (cl * 255f).roundToInt().coerceIn(0, 255), BlendKind.SHINE)
    }

    private fun addCol(c: Col, a: Float): Col {
        val cl = a.coerceIn(0f, 1f)
        return Col(c.r, c.g, c.b, (cl * 255f).roundToInt().coerceIn(0, 255), BlendKind.ADD)
    }

    private fun lit(c: Col, a: Float, pass: Int): Col =
        if (pass == 0) Col.fromBlackAlpha((a.coerceIn(0f, 1f) * 255f).roundToInt()) else addCol(c, a)

    internal fun grad(stops: Array<Stop>, x: Float): Col {
        val first = stops[0]
        val last = stops[stops.size - 1]
        if (x <= first.at) return fade(first.c, first.a)
        for (i in 0 until stops.size - 1) {
            val s0 = stops[i]
            val s1 = stops[i + 1]
            if (x <= s1.at) {
                val f = (x - s0.at) / max(1e-6f, s1.at - s0.at)
                return fade(mix(s0.c, s1.c, f), s0.a + (s1.a - s0.a) * f)
            }
        }
        return fade(last.c, last.a)
    }

    internal fun jsRound(x: Float): Float = floor(x + 0.5f)

    internal fun band(i: Int, n: Int): Int =
        min(63, jsRound(abs(((i + 0.5f) / n) - 0.5f) * 126f).toInt())

    internal class Side(val o: Pos, val s: Vec, val d: Vec, val len: Float) {
        fun at(sv: Float, dv: Float): Pos = o + s * sv + d * dv
        fun pts(sd: List<Pair<Float, Float>>): List<Pos> = sd.map { (sv, dv) -> at(sv, dv) }
    }

    private fun sides(r: RectF): Array<Side> {
        val w = r.width
        val h = r.height
        return arrayOf(
            Side(r.leftBottom, Vec(1f, 0f), Vec(0f, -1f), w),
            Side(r.rightTop, Vec(-1f, 0f), Vec(0f, 1f), w),
            Side(r.leftTop, Vec(0f, 1f), Vec(1f, 0f), h),
            Side(r.rightTop, Vec(0f, 1f), Vec(-1f, 0f), h),
        )
    }

    internal fun wave(len: Float, d: (Int) -> Float): List<Pair<Float, Float>> {
        val n = 64
        fun p(i: Int): Pair<Float, Float> {
            val u = i.toFloat() / n
            val k = min(63, jsRound(abs(u - 0.5f) * 126f).toInt())
            return (u * len) to d(k)
        }
        val out = ArrayList<Pair<Float, Float>>(n * 4 + 2)
        val p0 = p(0)
        out.add(p0)
        var from = p0
        for (i in 1..n) {
            val c = p(i - 1)
            val q = p(i)
            val to = ((c.first + q.first) * 0.5f) to ((c.second + q.second) * 0.5f)
            for (t in floatArrayOf(0.25f, 0.5f, 0.75f, 1f)) {
                val u = 1f - t
                val x = u * u * from.first + 2f * u * t * c.first + t * t * to.first
                val y = u * u * from.second + 2f * u * t * c.second + t * t * to.second
                out.add(x to y)
            }
            from = to
        }
        out.add(p(n))
        return out
    }

    internal fun frame(r: RectF, s: Float, step: Float, radOverride: Float? = null): List<Pos> {
        val w = r.width
        val h = r.height
        val baseRad = radOverride ?: min(28f, min(w, h) * 0.04f)
        val rad = max(4f, baseRad - s * 0.3f)
        return rrect(RectF(r.minX + s, r.minY + s, r.maxX - s, r.maxY - s), rad, step)
    }

    private fun rrect(b: RectF, rawRad: Float, step: Float): List<Pos> {
        val rad = max(0f, min(rawRad, min(b.width * 0.5f, b.height * 0.5f)))
        val out = ArrayList<Pos>(64)
        out.add(Pos(b.minX + rad, b.minY))
        val k = max(2, ceil(rad * PI_F / 2f / 3f).toInt())
        val corners = arrayOf(
            Pos(b.maxX - rad, b.minY + rad) to (-PI_F / 2f),
            Pos(b.maxX - rad, b.maxY - rad) to 0f,
            Pos(b.minX + rad, b.maxY - rad) to (PI_F / 2f),
            Pos(b.minX + rad, b.minY + rad) to PI_F,
        )
        for ((c, a0) in corners) {
            val from = out[out.size - 1]
            val to = c + Vec.angled(a0) * rad
            val n = max(1, ceil((to - from).length() / step).toInt())
            for (j in 1..n) {
                val f = j.toFloat() / n
                out.add(Pos(from.x + (to.x - from.x) * f, from.y + (to.y - from.y) * f))
            }
            for (j in 1..k) {
                out.add(c + Vec.angled(a0 + PI_F / 2f * j / k) * rad)
            }
        }
        if (out.isNotEmpty()) out.removeAt(out.size - 1)
        return out
    }

    internal class Loop(val pts: List<Pos>) {
        val at: FloatArray
        val total: Float

        init {
            val n = pts.size
            at = FloatArray(n + 1)
            for (i in 0 until n) {
                at[i + 1] = at[i] + (pts[(i + 1) % n] - pts[i]).length()
            }
            total = max(1e-3f, at[n])
        }

        fun point(rawX: Float): Pos {
            val n = pts.size
            val x = remEuclid(rawX, total)
            var i = partitionPointFloat(at, x).coerceIn(1, n) - 1
            if (i < 0) i = 0
            val seg = max(1e-6f, at[i + 1] - at[i])
            val f = (x - at[i]) / seg
            val p0 = pts[i]
            val p1 = pts[(i + 1) % n]
            return Pos(p0.x + (p1.x - p0.x) * f, p0.y + (p1.y - p0.y) * f)
        }
    }

    private fun partitionPointFloat(arr: FloatArray, x: Float): Int {
        var lo = 0
        var hi = arr.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (arr[mid] <= x) lo = mid + 1 else hi = mid
        }
        return lo
    }

    private fun partitionPointTrail(arr: ArrayDeque<TrailSample>, x: Double): Int {
        var lo = 0
        var hi = arr.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (arr[mid].went <= x) lo = mid + 1 else hi = mid
        }
        return lo
    }

    private fun clip(poly: List<Pair<Float, Float>>, at: Float, below: Boolean): List<Pair<Float, Float>> {
        val n = poly.size
        val out = ArrayList<Pair<Float, Float>>(n + 2)
        for (i in 0 until n) {
            val p = poly[i]
            val q = poly[(i + 1) % n]
            val pin = if (below) p.second <= at else p.second >= at
            val qin = if (below) q.second <= at else q.second >= at
            if (pin) out.add(p)
            if (pin != qin) {
                val t = (at - p.second) / (q.second - p.second)
                out.add((p.first + (q.first - p.first) * t) to at)
            }
        }
        return out
    }

    private val SOFT_PROFILE = arrayOf(
        -1.0f to 0.0f,
        -0.6f to 0.18f,
        -0.25f to 0.7f,
        0.0f to 1.0f,
        0.25f to 0.7f,
        0.6f to 0.18f,
        1.0f to 0.0f,
    )

    private class Pen(val out: FrameMesh, val aa: Float) {
        private fun emitVertex(p: Pos, c: Col) {
            when (c.mode) {
                BlendKind.NORMAL -> out.normal.vertex(p.x, p.y, c.toArgb())
                BlendKind.ADD -> out.add.vertex(p.x, p.y, c.toArgb())
                BlendKind.SHINE -> {
                    // Exact egui shine(c, a): dst * (1 - 0.5*a) + c * a
                    val dimA = (c.a * 0.5f).roundToInt().coerceIn(0, 255)
                    out.normal.vertex(p.x, p.y, (dimA shl 24))
                    out.add.vertex(p.x, p.y, (c.a shl 24) or (c.r shl 16) or (c.g shl 8) or c.b)
                }
            }
        }

        fun line(pts: List<Pos>, closed: Boolean, w: Float, col: (Pos) -> Col) {
            val p = ArrayList<Pos>(pts.size)
            for (q in pts) {
                if (p.isEmpty() || (q - p[p.size - 1]).lengthSq() > 1e-6f) p.add(q)
            }
            if (closed && p.size > 2 && (p[0] - p[p.size - 1]).lengthSq() <= 1e-6f) {
                p.removeAt(p.size - 1)
            }
            val n = p.size
            if (n < 2 || w <= 0f) return

            val hw: Float
            val k: Float
            if (w < aa) {
                hw = aa * 0.5f
                k = w / aa
            } else {
                hw = w * 0.5f
                k = 1f
            }
            val inn = max(0f, hw - aa * 0.5f)
            val outW = hw + aa * 0.5f

            fun sideVec(a: Pos, b: Pos): Vec {
                val d = (b - a).normalized()
                return Vec(-d.y, d.x)
            }

            val nrm = Array(n) { i ->
                val prev = if (i > 0) sideVec(p[i - 1], p[i]) else if (closed) sideVec(p[n - 1], p[0]) else null
                val next = if (i + 1 < n) sideVec(p[i], p[i + 1]) else if (closed) sideVec(p[n - 1], p[0]) else null
                when {
                    prev != null && next != null -> {
                        val s = prev + next
                        val l2 = s.lengthSq()
                        if (l2 < 1e-4f) {
                            prev
                        } else {
                            val v = s * (2f / l2)
                            if (v.length() > 2f) v.normalized() * 2f else v
                        }
                    }
                    prev != null -> prev
                    next != null -> next
                    else -> Vec.ZERO
                }
            }

            val m = out.normal
            val base = m.vertCount
            val cols = IntArray(n) { i -> col(p[i]).gammaMultiply(k).toArgb() }
            for (i in 0 until n) {
                val q = p[i]
                val v = nrm[i]
                val c = cols[i]
                m.vertex(q.x - v.x * outW, q.y - v.y * outW, 0)
                m.vertex(q.x - v.x * inn, q.y - v.y * inn, c)
                m.vertex(q.x + v.x * inn, q.y + v.y * inn, c)
                m.vertex(q.x + v.x * outW, q.y + v.y * outW, 0)
            }

            fun quads(aIdx: Int, bIdx: Int) {
                for (q in 0 until 3) {
                    m.tri(aIdx + q, aIdx + q + 1, bIdx + q + 1)
                    m.tri(aIdx + q, bIdx + q + 1, bIdx + q)
                }
            }

            for (i in 0 until n - 1) quads(base + 4 * i, base + 4 * (i + 1))
            if (closed) {
                quads(base + 4 * (n - 1), base)
            } else {
                val ends = arrayOf(
                    EndCap(p[0], nrm[0], (p[0] - p[1]).normalized(), cols[0], base),
                    EndCap(p[n - 1], nrm[n - 1], (p[n - 1] - p[n - 2]).normalized(), cols[n - 1], base + 4 * (n - 1)),
                )
                for (end in ends) {
                    val kk = ceil(outW * 1.5f).toInt().coerceIn(3, 24)
                    val mid = m.vertCount
                    m.vertex(end.q.x, end.q.y, end.c)
                    var pi = end.b + 1
                    var po = end.b
                    for (j in 1..kk) {
                        val ni: Int
                        val no: Int
                        if (j == kk) {
                            ni = end.b + 2
                            no = end.b + 3
                        } else {
                            val th = PI_F * j / kk
                            val d = -end.v * cos(th) + end.u * sin(th)
                            val i0 = m.vertCount
                            m.vertex(end.q.x + d.x * inn, end.q.y + d.y * inn, end.c)
                            m.vertex(end.q.x + d.x * outW, end.q.y + d.y * outW, 0)
                            ni = i0
                            no = i0 + 1
                        }
                        m.tri(mid, pi, ni)
                        m.tri(pi, po, no)
                        m.tri(pi, no, ni)
                        pi = ni
                        po = no
                    }
                }
            }
        }

        private class EndCap(val q: Pos, val v: Vec, val u: Vec, val c: Int, val b: Int)

        fun ribbon(pts: List<RibPt>, soft: Boolean) {
            val n = pts.size
            if (n < 2) return
            val k = if (soft) SOFT_PROFILE.size else 4
            val baseN = out.normal.vertCount
            val baseA = out.add.vertCount
            val hasShine = pts[0].c.mode == BlendKind.SHINE
            val hasAdd = pts[0].c.mode == BlendKind.ADD

            for (i in 0 until n) {
                val pt = pts[i]
                val d = (pts[min(n - 1, i + 1)].p - pts[max(0, i - 1)].p).normalized()
                val v = Vec(-d.y, d.x)
                if (soft) {
                    val hw = max(aa, pt.hw)
                    for ((t, f) in SOFT_PROFILE) {
                        emitVertex(pt.p + v * (t * hw), pt.c.gammaMultiply(f))
                    }
                } else {
                    val hw: Float
                    val c: Col
                    if (pt.hw * 2f < aa) {
                        hw = aa * 0.5f
                        c = pt.c.gammaMultiply(pt.hw * 2f / aa)
                    } else {
                        hw = pt.hw
                        c = pt.c
                    }
                    val inn = max(0f, hw - aa * 0.5f)
                    val outW = hw + aa * 0.5f
                    val zero = c.copy(a = 0)
                    emitVertex(pt.p - v * outW, zero)
                    emitVertex(pt.p - v * inn, c)
                    emitVertex(pt.p + v * inn, c)
                    emitVertex(pt.p + v * outW, zero)
                }
            }

            fun connect(mesh: MeshBuf, base: Int) {
                for (i in 0 until n - 1) {
                    val a = base + k * i
                    val b = base + k * (i + 1)
                    for (q in 0 until k - 1) {
                        mesh.tri(a + q, a + q + 1, b + q + 1)
                        mesh.tri(a + q, b + q + 1, b + q)
                    }
                }
            }

            if (hasShine) {
                connect(out.normal, baseN)
                connect(out.add, baseA)
            } else if (hasAdd) {
                connect(out.add, baseA)
            } else {
                connect(out.normal, baseN)
            }
        }

        fun glow(c: Pos, r: Float, col: Col, a: Float) {
            val rings = floatArrayOf(0.12f, 0.26f, 0.42f, 0.6f, 0.8f, 1.0f)
            val n = ceil(r * 0.6f).toInt().coerceIn(24, 64)
            val bN = out.normal.vertCount
            val bA = out.add.vertCount
            emitVertex(c, shine(col, a))
            for (k in rings) {
                val c2 = shine(col, a * exp(-4f * k * k) * (1f - k))
                for (i in 0 until n) {
                    val ang = i.toFloat() / n * TAU_F
                    emitVertex(c + Vec.angled(ang) * (r * k), c2)
                }
            }
            fun connect(mesh: MeshBuf, b: Int) {
                for (i in 0 until n) {
                    val j = (i + 1) % n
                    mesh.tri(b, b + 1 + i, b + 1 + j)
                    for (ring in 0 until rings.size - 1) {
                        val p = b + 1 + ring * n
                        val q = b + 1 + (ring + 1) * n
                        mesh.tri(p + i, p + j, q + j)
                        mesh.tri(p + i, q + j, q + i)
                    }
                }
            }
            connect(out.normal, bN)
            connect(out.add, bA)
        }

        fun under(sd: Side, pts: List<Pair<Float, Float>>, cut: FloatArray, col: (Float) -> Col) {
            for (i in 0 until pts.size - 1) {
                val (s0, rawD0) = pts[i]
                val (s1, rawD1) = pts[i + 1]
                val d0 = max(0f, rawD0)
                val d1 = max(0f, rawD1)
                if (s1 <= s0 || max(d0, d1) <= 0f) continue

                val quad = listOf(s0 to 0f, s1 to 0f, s1 to d1, s0 to d0)
                var lo = 0f
                val maxD = max(d0, d1)
                var ci = 0
                while (true) {
                    val hi = if (ci < cut.size) {
                        val cv = cut[ci++]
                        if (cv <= 0f) continue
                        cv
                    } else {
                        Float.POSITIVE_INFINITY
                    }
                    if (lo >= maxD) break
                    val poly = clip(clip(quad, lo, false), hi, true)
                    if (poly.size >= 3) {
                        val firstCol = col(poly[0].second)
                        val mesh = if (firstCol.mode == BlendKind.ADD) out.add else out.normal
                        val b = mesh.vertCount
                        for ((sv, dv) in poly) {
                            val p = sd.at(sv, dv)
                            val c = col(dv)
                            mesh.vertex(p.x, p.y, c.toArgb())
                        }
                        for (k in 1 until poly.size - 1) {
                            mesh.tri(b, b + k, b + k + 1)
                        }
                    }
                    lo = hi
                    if (hi.isInfinite()) break
                }
            }
            for (i in 0 until pts.size - 1) {
                val (s0, rawD0) = pts[i]
                val (s1, rawD1) = pts[i + 1]
                val d0 = max(0f, rawD0)
                val d1 = max(0f, rawD1)
                if (max(d0, d1) <= 0f) continue
                val t = Vec(s1 - s0, d1 - d0).normalized()
                val n = (sd.s * -t.y + sd.d * t.x) * aa
                val p0 = sd.at(s0, d0)
                val p1 = sd.at(s1, d1)
                val c0 = col(d0)
                val c1 = col(d1)
                val mesh = if (c0.mode == BlendKind.ADD) out.add else out.normal
                val b = mesh.vertCount
                mesh.vertex(p0.x, p0.y, c0.toArgb())
                mesh.vertex(p1.x, p1.y, c1.toArgb())
                mesh.vertex(p1.x + n.x, p1.y + n.y, 0)
                mesh.vertex(p0.x + n.x, p0.y + n.y, 0)
                mesh.tri(b, b + 1, b + 2)
                mesh.tri(b, b + 2, b + 3)
            }
        }

        fun capsules(sd: Side, bars: List<Pair<Float, Float>>, r: Float, col: Col) {
            val n = bars.size
            val gap = sd.len / max(1, n)
            val steps = ceil(sd.len).toInt()
            val pts = ArrayList<Pair<Float, Float>>(steps + 1)
            for (i in 0..steps) {
                val s = min(sd.len, i.toFloat())
                val lo = max(0, floor((s - r) / gap - 0.5f).toInt())
                val hi = min(n - 1, max(0, ceil((s + r) / gap - 0.5f).toInt()))
                var top = 0f
                for (k in lo..hi) {
                    val (c, hh) = bars[k]
                    val dx = abs(s - c)
                    if (dx < r) {
                        val hVal = hh + sqrt(r * r - dx * dx)
                        if (hVal > top) top = hVal
                    }
                }
                pts.add(s to top)
            }
            under(sd, pts, EMPTY_CUT) { col }
        }
    }
}
