/*
 * Based on NetherFlow by Volodya.rua - https://github.com/volodya-rua/NetherFlow
 * GNU GPL v3 only, with additional terms (credit, name and logo): see NOTICE.
 */
package com.lastwave.app.ui.player.netherlyrics

import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.ui.graphics.Color
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Renders all 4 NetherFlow 2D shapes (`wave`, `spiral`, `shatter`, `fireworks`) and
 * all 12 NetherFlow 3D shapes (`swarm`, `black_hole`, `cylinder`, `globe`, `helix`,
 * `dna`, `tornado`, `ribbon`, `orbit`, `atom`, `tunnel`, `cube`) using depth-sorted
 * 3D perspective projection on native Android Canvas.
 */
internal class NetherAnimShapes {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val shapePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val drawList = ArrayList<DrawGlyph>(128)

    private class DrawGlyph(
        val ch: String,
        val x: Float,
        val y: Float,
        val z: Float,
        val size: Float,
        val rotDeg: Float,
        val alpha: Float,
        val colorArgb: Int,
        val glow: Boolean,
    )

    fun render(
        canvas: Canvas,
        key: String,
        width: Float,
        height: Float,
        lines: List<NfLine>,
        activeIdx: Int,
        posMs: Long,
        nowMs: Double,
        kick: Float,
        opts: NetherLyricsOptions,
        primary: Color,
        secondary: Color,
        foreground: Color,
        playerTypeface: Typeface,
    ): Boolean {
        if (activeIdx !in lines.indices) return false
        val line = lines[activeIdx]
        val cx = width * 0.5f
        val cy = height * 0.48f
        val radius = min(width, height) * 0.34f * opts.wordSizeScale.coerceIn(0.8f, 1.25f)
        val t = (nowMs / 1000.0).toFloat()
        val lineSpan = max(400L, line.endMs - line.startMs).toFloat()
        val lineP = ((posMs - line.startMs) / lineSpan).coerceIn(0f, 1f)
        val lineAge = ((posMs - line.startMs) / 1000f).coerceAtLeast(0f)

        val text = line.text.trim()
        if (text.isEmpty()) return true
        val graphemes = NetherShotLayout.splitGraphemes(text)
        val n = max(1, graphemes.size)
        val baseSize = (min(width, height) * 0.088f / sqrt(max(6f, n / 6f))).coerceIn(24f, 64f) * opts.wordSizeScale.coerceIn(0.8f, 1.25f)

        paint.typeface = playerTypeface
        drawList.clear()

        when (key) {
            "wave" -> {
                val usableW = width * 0.86f
                val step = usableW / max(1, n)
                for (i in 0 until n) {
                    val lit = i <= (lineP * n).toInt()
                    val phase = i * 0.55f - t * 4.5f
                    val x = cx - usableW * 0.5f + step * (i + 0.5f)
                    val y = cy + sin(phase) * radius * 0.24f * (1f + kick * 0.4f)
                    val rot = cos(phase) * 18f
                    val col = if (lit) mixColor(foreground, primary, 0.25f) else foreground
                    drawList.add(DrawGlyph(graphemes[i], x, y, 0f, baseSize * (if (lit) 1.08f else 0.90f), rot, if (lit) 1f else 0.35f, col.toArgbWithAlpha(if (lit) 1f else 0.35f), lit))
                }
            }
            "spiral" -> {
                for (i in 0 until n) {
                    val lit = i <= (lineP * n).toInt()
                    val frac = i.toFloat() / max(1, n - 1)
                    val ang = frac * TWO_PI_F * 2.1f - t * 0.9f
                    val r = radius * (0.24f + frac * 0.90f)
                    val x = cx + cos(ang) * r
                    val y = cy + sin(ang) * r
                    val col = if (lit) primary else foreground
                    drawList.add(DrawGlyph(graphemes[i], x, y, 0f, baseSize * (0.7f + 0.4f * frac), ang * 57.2958f + 90f, if (lit) 1f else 0.32f, col.toArgbWithAlpha(if (lit) 1f else 0.32f), lit))
                }
            }
            "shatter" -> {
                val exit = if (posMs > line.endMs - 320L) c01((posMs - (line.endMs - 320L)) / 320f) else 0f
                val step = min(width * 0.86f / n, baseSize * 0.95f)
                for (i in 0 until n) {
                    val lit = i <= (lineP * n).toInt()
                    val dx = (hash2(i, 3) - 0.5f) * width * 0.9f * exit
                    val dy = (hash2(i, 9) - 0.4f) * height * 0.7f * exit + exit * exit * 200f
                    val rot = (hash2(i, 17) - 0.5f) * 360f * exit
                    val x = cx + (i - (n - 1) * 0.5f) * step + dx
                    val y = cy + dy
                    val a = (1f - exit) * (if (lit) 1f else 0.4f)
                    drawList.add(DrawGlyph(graphemes[i], x, y, 0f, baseSize, rot, a, foreground.toArgbWithAlpha(a), lit))
                }
            }
            "fireworks" -> {
                val burstT = eOut(lineAge / 0.65f)
                for (i in 0 until n) {
                    val ang = i * TWO_PI_F / n + (activeIdx * 0.7f)
                    val r = radius * 1.15f * burstT * (0.6f + 0.4f * hash2(i, activeIdx))
                    val x = cx + cos(ang) * r
                    val y = cy + sin(ang) * r + burstT * burstT * 42f
                    val col = mixColor(primary, secondary, i.toFloat() / n)
                    val a = (1f - c01((lineAge - 0.9f) * 0.6f)).coerceAtLeast(0.25f)
                    shapePaint.color = col.toArgbWithAlpha(a * 0.35f)
                    canvas.drawLine(cx + cos(ang) * r * 0.65f, cy + sin(ang) * r * 0.65f, x, y, shapePaint)
                    drawList.add(DrawGlyph(graphemes[i], x, y, 0f, baseSize * (0.85f + kick * 0.15f), 0f, a, col.toArgbWithAlpha(a), true))
                }
            }
            "swarm" -> {
                for (i in 0 until n) {
                    val lit = i <= (lineP * n).toInt()
                    val sx = (hash2(i, 1) - 0.5f) * 2f * radius * 1.3f + sin(t * 1.8f + i) * 32f
                    val sy = (hash2(i, 2) - 0.5f) * 2f * radius * 0.9f + cos(t * 1.4f + i * 1.3f) * 28f
                    val sz = (hash2(i, 3) - 0.5f) * 2f * radius
                    val pr = projectPoint3D(sx, sy, sz, cx, cy, ry = t * 0.4f, focal = 700f)
                    val a = (0.35f + 0.65f * pr.scale.coerceIn(0f, 1.3f)) * (if (lit) 1f else 0.45f)
                    drawList.add(DrawGlyph(graphemes[i], pr.x, pr.y, pr.z, baseSize * pr.scale, 0f, a, (if (lit) primary else foreground).toArgbWithAlpha(a), lit))
                }
            }
            "black_hole" -> {
                shapePaint.color = AndroidColor.argb(235, 4, 2, 10)
                canvas.drawCircle(cx, cy, radius * 0.24f * (1f + kick * 0.15f), shapePaint)
                shapePaint.style = Paint.Style.STROKE
                shapePaint.strokeWidth = 6f
                shapePaint.color = primary.toArgbWithAlpha(0.55f)
                canvas.drawCircle(cx, cy, radius * 0.28f * (1f + kick * 0.15f), shapePaint)
                shapePaint.style = Paint.Style.FILL
                for (i in 0 until n) {
                    val frac = i.toFloat() / n
                    val ang = frac * TWO_PI_F * 2.5f + t * (1.8f + (1f - frac) * 1.6f)
                    val r = radius * (0.35f + frac * 0.95f)
                    val pr = projectPoint3D(cos(ang) * r, sin(ang) * r * 0.45f, sin(ang) * r * 0.7f, cx, cy, rx = 0.28f, focal = 720f)
                    val lit = i <= (lineP * n).toInt()
                    val a = (0.35f + 0.65f * pr.scale.coerceIn(0f, 1.3f)).coerceIn(0.2f, 1f)
                    drawList.add(DrawGlyph(graphemes[i], pr.x, pr.y, pr.z, baseSize * pr.scale, 0f, a, (if (lit) secondary else foreground).toArgbWithAlpha(a), lit))
                }
            }
            "cylinder" -> {
                for (i in 0 until n) {
                    val ang = i * TWO_PI_F / n + t * 0.85f
                    val pr = projectPoint3D(sin(ang) * radius, (i % 3 - 1) * baseSize * 0.45f, cos(ang) * radius, cx, cy, rx = 0.14f, focal = 760f)
                    val depth = ((pr.z / radius) * -0.5f + 0.5f).coerceIn(0f, 1f)
                    val a = 0.18f + 0.82f * depth
                    val lit = i <= (lineP * n).toInt()
                    drawList.add(DrawGlyph(graphemes[i], pr.x, pr.y, pr.z, baseSize * pr.scale, 0f, a, (if (lit) primary else foreground).toArgbWithAlpha(a), lit && depth > 0.6f))
                }
            }
            "globe" -> {
                val golden = PI.toFloat() * (3f - sqrt(5f))
                for (i in 0 until n) {
                    val y = 1f - (i / max(1f, n - 1f)) * 2f
                    val r = sqrt(max(0f, 1f - y * y))
                    val theta = golden * i + t * 0.7f
                    val pr = projectPoint3D(cos(theta) * r * radius, y * radius * 0.85f, sin(theta) * r * radius, cx, cy, rx = 0.22f, focal = 760f)
                    val front = ((-pr.z / radius) * 0.5f + 0.5f).coerceIn(0f, 1f)
                    val a = 0.18f + 0.82f * front
                    drawList.add(DrawGlyph(graphemes[i], pr.x, pr.y, pr.z, baseSize * pr.scale, 0f, a, (if (front > 0.6f) foreground else primary).toArgbWithAlpha(a), front > 0.7f))
                }
            }
            "helix" -> {
                for (i in 0 until n) {
                    val frac = i.toFloat() / max(1, n - 1)
                    val ang = frac * TWO_PI_F * 2.0f + t * 1.1f
                    val py = (frac - 0.5f) * height * 0.64f
                    val pr = projectPoint3D(cos(ang) * radius * 0.8f, py, sin(ang) * radius * 0.8f, cx, cy, focal = 760f)
                    val lit = i <= (lineP * n).toInt()
                    val a = (0.28f + 0.72f * pr.scale.coerceIn(0f, 1.3f)).coerceIn(0.2f, 1f)
                    drawList.add(DrawGlyph(graphemes[i], pr.x, pr.y, pr.z, baseSize * pr.scale, 0f, a, (if (lit) primary else foreground).toArgbWithAlpha(a), lit))
                }
            }
            "dna" -> {
                for (i in 0 until n) {
                    val frac = i.toFloat() / max(1, n - 1)
                    val ang = frac * TWO_PI_F * 2.2f + t * 1.0f
                    val py = (frac - 0.5f) * height * 0.64f
                    val pA = projectPoint3D(cos(ang) * radius * 0.72f, py, sin(ang) * radius * 0.72f, cx, cy, focal = 760f)
                    val pB = projectPoint3D(cos(ang + PI_F) * radius * 0.72f, py, sin(ang + PI_F) * radius * 0.72f, cx, cy, focal = 760f)
                    shapePaint.color = primary.toArgbWithAlpha(0.22f)
                    shapePaint.strokeWidth = 2.5f
                    canvas.drawLine(pA.x, pA.y, pB.x, pB.y, shapePaint)
                    drawList.add(DrawGlyph(graphemes[i], pA.x, pA.y, pA.z, baseSize * 0.85f * pA.scale, 0f, 0.92f, foreground.toArgbWithAlpha(0.92f), i <= (lineP * n).toInt()))
                    drawList.add(DrawGlyph(graphemes[i], pB.x, pB.y, pB.z, baseSize * 0.65f * pB.scale, 0f, 0.45f, secondary.toArgbWithAlpha(0.45f), false))
                }
            }
            "tornado" -> {
                for (i in 0 until n) {
                    val frac = i.toFloat() / max(1, n - 1)
                    val ang = frac * TWO_PI_F * 3.0f + t * (2.6f - frac)
                    val r = radius * (0.20f + frac * 0.95f)
                    val py = (0.5f - frac) * height * 0.62f
                    val pr = projectPoint3D(cos(ang) * r, py, sin(ang) * r, cx, cy, focal = 780f)
                    val lit = i <= (lineP * n).toInt()
                    val a = (0.25f + 0.75f * pr.scale.coerceIn(0f, 1.3f)).coerceIn(0.2f, 1f)
                    drawList.add(DrawGlyph(graphemes[i], pr.x, pr.y, pr.z, baseSize * pr.scale, 0f, a, (if (lit) primary else foreground).toArgbWithAlpha(a), lit))
                }
            }
            "ribbon" -> {
                val usableW = width * 0.92f
                for (i in 0 until n) {
                    val frac = i.toFloat() / max(1, n - 1)
                    val px = (frac - 0.5f) * usableW
                    val py = sin(frac * TWO_PI_F + t * 1.8f) * height * 0.14f
                    val pz = cos(frac * TWO_PI_F + t * 1.8f) * radius * 0.55f
                    val pr = projectPoint3D(px, py, pz, cx, cy, rx = 0.22f, focal = 820f)
                    val lit = i <= (lineP * n).toInt()
                    val a = (0.30f + 0.70f * pr.scale.coerceIn(0f, 1.2f)).coerceIn(0.2f, 1f)
                    drawList.add(DrawGlyph(graphemes[i], pr.x, pr.y, pr.z, baseSize * pr.scale, cos(frac * TWO_PI_F + t * 1.8f) * 20f, a, (if (lit) foreground else secondary).toArgbWithAlpha(a), lit))
                }
            }
            "orbit" -> {
                shapePaint.style = Paint.Style.STROKE
                shapePaint.strokeWidth = 2f
                shapePaint.color = primary.toArgbWithAlpha(0.28f)
                canvas.drawOval(cx - radius * 1.05f, cy - radius * 0.36f, cx + radius * 1.05f, cy + radius * 0.36f, shapePaint)
                shapePaint.style = Paint.Style.FILL
                for (i in 0 until n) {
                    val ang = i * TWO_PI_F / n + t * 0.85f
                    val pr = projectPoint3D(cos(ang) * radius * 1.05f, sin(ang) * radius * 0.22f, sin(ang) * radius * 0.9f, cx, cy, rz = -0.18f, focal = 780f)
                    val front = ((-pr.z / radius) * 0.5f + 0.5f).coerceIn(0f, 1f)
                    val a = 0.25f + 0.75f * front
                    drawList.add(DrawGlyph(graphemes[i], pr.x, pr.y, pr.z, baseSize * pr.scale, 0f, a, (if (front > 0.55f) foreground else primary).toArgbWithAlpha(a), front > 0.65f))
                }
            }
            "atom" -> {
                shapePaint.color = primary.toArgbWithAlpha(0.75f + kick * 0.2f)
                canvas.drawCircle(cx, cy, 14f + kick * 8f, shapePaint)
                val shells = 3
                for (i in 0 until n) {
                    val shell = i % shells
                    val ang = (i / shells) * TWO_PI_F / max(1f, (n / shells).toFloat()) + t * (1.1f + shell * 0.25f)
                    val tiltZ = shell * (PI_F / shells)
                    val pr = projectPoint3D(cos(ang) * radius, sin(ang) * radius * 0.32f, sin(ang) * radius * 0.65f, cx, cy, rz = tiltZ, focal = 780f)
                    val a = (0.30f + 0.70f * pr.scale.coerceIn(0f, 1.3f)).coerceIn(0.22f, 1f)
                    drawList.add(DrawGlyph(graphemes[i], pr.x, pr.y, pr.z, baseSize * 0.9f * pr.scale, 0f, a, (if (shell == 0) foreground else if (shell == 1) primary else secondary).toArgbWithAlpha(a), true))
                }
            }
            "tunnel" -> {
                for (k in 4 downTo 0) {
                    val targetIdx = (activeIdx - k).coerceAtLeast(0)
                    if (k > 0 && targetIdx == activeIdx) continue
                    val ln = lines[targetIdx]
                    val z = ((k - lineP) / 4f).coerceIn(0f, 1f)
                    val scale = 0.28f + (1f - z) * 0.85f + kick * 0.04f
                    val alpha = (1f - z * 0.82f).coerceIn(0.10f, 1f)
                    val fs = (min(width, height) * 0.095f * scale * opts.wordSizeScale).coerceAtLeast(14f)
                    paint.textSize = fs
                    val mw = max(1f, paint.measureText(ln.text))
                    val finalFs = if (mw > width * 0.9f) fs * (width * 0.9f / mw) else fs
                    paint.textSize = finalFs
                    paint.color = (if (k == 0) foreground else primary).toArgbWithAlpha(alpha)
                    canvas.drawText(ln.text, cx, cy - (paint.descent() + paint.ascent()) * 0.5f, paint)
                }
                return true
            }
            "cube" -> {
                val rot = eInOut(c01(lineAge / 0.55f))
                val prev = lines.getOrNull(activeIdx - 1)
                if (prev != null && rot < 0.99f) {
                    val cosA = cos(rot * PI_F * 0.5f).coerceAtLeast(0.05f)
                    val dy = -sin(rot * PI_F * 0.5f) * height * 0.28f
                    drawCenteredLine(canvas, prev.text, cx, cy + dy, width * 0.85f, baseSize * 1.15f, cosA, foreground.toArgbWithAlpha(cosA * 0.7f))
                }
                val sinA = sin(rot * PI_F * 0.5f).coerceAtLeast(0.08f)
                val dy = cos(rot * PI_F * 0.5f) * height * 0.28f
                drawCenteredLine(canvas, text, cx, cy + dy, width * 0.85f, baseSize * 1.25f * (1f + kick * 0.04f), sinA, mixColor(foreground, primary, 0.2f).toArgbWithAlpha(sinA))
                return true
            }
            else -> return false
        }

        // Depth-sort back to front (larger z further away drawn first).
        drawList.sortByDescending { it.z }
        for (g in drawList) {
            paint.textSize = g.size
            if (g.glow && opts.glowLevel > 0.1f) {
                paint.maskFilter = BlurMaskFilter(10f * opts.glowLevel, BlurMaskFilter.Blur.NORMAL)
                paint.color = primary.toArgbWithAlpha(g.alpha * 0.42f * opts.glowLevel)
                canvas.save()
                canvas.translate(g.x, g.y)
                if (g.rotDeg != 0f) canvas.rotate(g.rotDeg)
                canvas.drawText(g.ch, 0f, -(paint.descent() + paint.ascent()) * 0.5f, paint)
                canvas.restore()
                paint.maskFilter = null
            }
            paint.color = g.colorArgb
            canvas.save()
            canvas.translate(g.x, g.y)
            if (g.rotDeg != 0f) canvas.rotate(g.rotDeg)
            canvas.drawText(g.ch, 0f, -(paint.descent() + paint.ascent()) * 0.5f, paint)
            canvas.restore()
        }
        return true
    }

    private fun drawCenteredLine(canvas: Canvas, text: String, cx: Float, cy: Float, maxW: Float, maxFs: Float, scaleY: Float, colorArgb: Int) {
        paint.textSize = maxFs
        val mw = max(1f, paint.measureText(text))
        paint.textSize = if (mw > maxW) maxFs * (maxW / mw) else maxFs
        paint.color = colorArgb
        canvas.save()
        canvas.translate(cx, cy)
        canvas.scale(1f, scaleY)
        canvas.drawText(text, 0f, -(paint.descent() + paint.ascent()) * 0.5f, paint)
        canvas.restore()
    }
}
