/*
 * Based on NetherFlow by Volodya.rua - https://github.com/volodya-rua/NetherFlow
 * GNU GPL v3 only, with additional terms (credit, name and logo): see NOTICE.
 */
package com.lastwave.app.ui.player.netherlyrics

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.BlurMaskFilter
import android.graphics.Camera
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Hardware-accelerated native Canvas renderer implementing all 59 NetherFlow Extreme
 * kinetic lyrics looks (plus `Mixed`), ground shaders, material modes (chrome, holo,
 * neon, halftone dots, cover cut-out, liquid fill, outline, worn print), audio beat kick,
 * WCAG-safe flashes, and Microsoft 3D Fluent Emoji reactions.
 */
internal class NetherExtremeRenderer {
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
        textAlign = Paint.Align.CENTER
    }
    private val shapePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val rect = RectF()
    private val path = Path()
    private val shaderMatrix = Matrix()
    private val camera = Camera()
    private val cameraMatrix = Matrix()
    private val flashLimiter = NetherFlashLimiter()
    var lastResolvedLookKey: String = ""
        private set
    private var halftoneShader: BitmapShader? = null
    private var halftoneColor: Int = 0
    private var lastShotKey: Int = -1
    private var lastCutMs: Double = 0.0
    private var cachedLayout: NfShotLayout? = null
    private var cachedLayoutKey: Long = Long.MIN_VALUE
    private var cachedCoverBmp: Bitmap? = null
    private var cachedCoverShader: BitmapShader? = null

    private val scrambleChars = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789#$%&*@!?"
    private val slotChars = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789★◆♦"

    fun render(
        canvas: Canvas,
        context: Context,
        width: Float,
        height: Float,
        lines: List<NfLine>,
        posMs: Long,
        nowMs: Double,
        kickRaw: Float,
        selectedLookKey: String?,
        opts: NetherLyricsOptions,
        primaryColor: Color,
        secondaryColor: Color,
        foregroundColor: Color,
        coverBitmap: Bitmap?,
        playerTypeface: Typeface,
    ) {
        if (width < 4f || height < 4f || lines.isEmpty()) return
        val activeIdx = findActiveNfLineIndex(lines, posMs)
        if (activeIdx < 0) return
        val line = lines[activeIdx]

        // Chunk the active line into kinetic shots (2 / 3 / 5 words per shot).
        val wordStrings = line.words.map { it.text }
        val shotRanges = NetherShotLayout.chunks(wordStrings, opts.wordsPerShot)
        if (shotRanges.isEmpty()) return
        val curWordIdx = line.activeWordIndex(posMs).coerceAtLeast(0)
        val shotIdx = shotRanges.indexOfFirst { curWordIdx in it }.coerceAtLeast(0)
        val range = shotRanges[shotIdx]
        val shotWords = line.words.subList(range.first, range.last + 1)

        val shotKey = (activeIdx * 31 + shotIdx) xor (line.startMs.toInt())
        if (shotKey != lastShotKey) {
            lastShotKey = shotKey
            lastCutMs = nowMs
        }
        val cutAgeSec = ((nowMs - lastCutMs) / 1000.0).toFloat().coerceAtLeast(0f)
        val burst = (1f - c01(cutAgeSec / 0.28f)).let { it * it }
        val kick = kickRaw * opts.kickIntensity

        // Pick look: specific look or dynamic `Mixed` selection.
        val spec = if (selectedLookKey == null || selectedLookKey == "mixed") {
            val seedForPick = when (opts.mixedChangeMode) {
                MixedChangeMode.EVERY_FEW_WORDS -> activeIdx * 131 + shotIdx * 37
                MixedChangeMode.EVERY_LINE -> activeIdx * 97
                MixedChangeMode.EVERY_PART -> line.songPartIndex * 53
            }
            val pool = NetherExtremeLooks.mixedPool(
                isLoud = line.isLoud,
                mood = opts.mixedMood,
                flashesEnabled = opts.flashesEnabled,
                includeThemeLooks = true,
                disabledLooks = opts.disabledMixedLooks,
            )
            NetherRand(seedForPick xor 0x19a3c7).pick(pool)
        } else {
            NetherExtremeLooks.byKey(selectedLookKey) ?: NetherExtremeLooks.ALL.first()
        }
        lastResolvedLookKey = spec.key

        val rand = NetherRand(shotKey xor spec.key.hashCode())
        val ground = NetherExtremeLooks.resolveGround(spec, rand, opts.groundsMode)
        val cols = NetherExtremeLooks.resolveColors(
            spec = spec,
            rand = rand,
            ground = ground,
            primary = primaryColor,
            secondary = secondaryColor,
            foreground = foregroundColor,
            colorMode = opts.colorMode,
            customPrimaryArgb = opts.customPrimaryArgb,
            customSecondaryArgb = opts.customSecondaryArgb,
        )

        // Draw look ground (skipped/transparent when using LastWave theme or White mode).
        drawGround(canvas, width, height, ground, nowMs, shotKey, primaryColor, secondaryColor)

        // Subtle cut-zoom + beat kick pulse around screen center.
        val zoom = 1f + burst * 0.055f * opts.kickIntensity.coerceAtMost(1.5f) + kick * 0.022f
        val usableHeight = height
        val area = NfBox(0f, 0f, width, usableHeight)
        val layoutKey = (shotKey.toLong() shl 20) xor
            (spec.key.hashCode().toLong() shl 8) xor
            ((width.toInt() * 7 + usableHeight.toInt() * 13 + (opts.wordSizeScale * 100).toInt() +
                (if (opts.usePlayerFont) 999 else 0) + (opts.marginFraction * 100).toInt() +
                (opts.capsMode.ordinal * 31)).toLong())
        val layout = if (cachedLayout != null && cachedLayoutKey == layoutKey) {
            cachedLayout!!
        } else {
            NetherShotLayout.layout(
                words = shotWords,
                seed = shotKey,
                look = spec,
                area = area,
                opts = opts,
            ) { font, text, size ->
                NetherFonts.applyToPaint(fillPaint, context, font, text, opts.usePlayerFont, playerTypeface)
                NetherShotLayout.measureWithPaint(fillPaint, text, size)
            }.also {
                cachedLayout = it
                cachedLayoutKey = layoutKey
            }
        }

        // Handle cover bitmap shader cache for `coverfill`.
        if (spec.material == NfMaterial.COVER_FILL && coverBitmap != null && coverBitmap !== cachedCoverBmp) {
            cachedCoverBmp = coverBitmap
            cachedCoverShader = BitmapShader(coverBitmap, Shader.TileMode.MIRROR, Shader.TileMode.MIRROR)
        }

        val timeSec = nowMs / 1000.0
        canvas.save()
        canvas.translate(width * 0.5f, height * 0.5f)
        canvas.scale(zoom, zoom)
        canvas.translate(-width * 0.5f, -height * 0.5f)

        // Optional strobe flash inversion (strictly WCAG 2.3.1 rate-limited >= 500 ms).
        var strobeInvert = false
        if (spec.isFlashing) {
            val activeWordInShot = shotWords.indexOfLast { posMs >= it.startMs }.coerceAtLeast(0)
            strobeInvert = flashLimiter.allow(
                key = (shotKey.toLong() shl 8) or activeWordInShot.toLong(),
                nowMs = nowMs,
                flashesEnabled = opts.flashesEnabled,
            )
            if (strobeInvert) {
                shapePaint.color = if (opts.colorMode != NfColorMode.ORIGINAL) primaryColor.toArgbWithAlpha(0.24f)
                else AndroidColor.argb(180, 242, 234, 220)
                canvas.drawRect(0f, 0f, width, height, shapePaint)
            }
        }

        // Draw look-specific background props (notebook lines, CRT bezel, speed lines, cinema bars, etc.).
        drawLookBackdropProps(canvas, spec, layout, width, height, posMs, nowMs, timeSec, kick, cols, primaryColor, secondaryColor, opts)

        // Render each word in the shot with its look's signature motion & material!
        val activeLocalIdx = shotWords.indexOfLast { posMs >= it.startMs }.coerceAtLeast(-1)
        val shotStartMs = shotWords.firstOrNull()?.startMs ?: posMs
        val shotEndMs = shotWords.lastOrNull()?.endMs ?: (posMs + 1000L)
        val shotExitProgress = if (posMs > shotEndMs - 140L) c01((posMs - (shotEndMs - 140L)) / 140f) else 0f

        for (i in layout.words.indices) {
            val lw = layout.words[i]
            val sung = posMs >= lw.startMs
            val ageSec = ((posMs - lw.startMs) / 1000f).coerceAtLeast(0f)
            val durSec = max(0.06f, (lw.endMs - lw.startMs) / 1000f)
            val p = ((posMs - lw.startMs) / max(60L, lw.endMs - lw.startMs).toFloat()).coerceIn(0f, 1f)
            val isLatest = i == activeLocalIdx

            // `Rows.ONE` shows only the currently active word centered.
            if (spec.rows == NfRows.ONE && !isLatest) continue
            // Most kinetic looks reveal words as they are sung; Karaoke/Highlighter/Editorial/Glass show upcoming words dimmed.
            val showUpcoming = spec.key in UPCOMING_VISIBLE_KEYS
            if (!sung && !showUpcoming) continue

            drawSingleWord(
                canvas = canvas,
                context = context,
                spec = spec,
                layout = layout,
                lw = lw,
                index = i,
                total = layout.words.size,
                sung = sung,
                isLatest = isLatest,
                ageSec = ageSec,
                durSec = durSec,
                progress = p,
                shotAgeSec = ((posMs - shotStartMs) / 1000f).coerceAtLeast(0f),
                shotExit = shotExitProgress,
                nowMs = nowMs,
                timeSec = timeSec,
                kick = kick,
                burst = burst,
                strobeInvert = strobeInvert,
                ground = ground,
                cols = cols,
                primary = primaryColor,
                secondary = secondaryColor,
                foreground = foregroundColor,
                opts = opts,
                playerTypeface = playerTypeface,
                viewWidth = width,
                viewHeight = height,
            )
        }

        // Foreground HUD overlays (cinema letterbox bars, VHS REC HUD, tactical reticles, killfeed tag).
        drawLookForegroundProps(canvas, spec, layout, width, height, posMs, nowMs, timeSec, kick, cols, primaryColor, opts)

        // Popping Microsoft 3D Fluent Emojis across eligible looks (or ALL looks when emojiOnAllStyles is on!).
        val allowEmoji = opts.emojiEnabled && (opts.emojiOnAllStyles || spec.key !in NetherEmojiEngine.NO_EMOJI_KEYS)
        if (allowEmoji) {
            for (i in layout.words.indices) {
                val lw = layout.words[i]
                val code = lw.emojiCode ?: continue
                if (spec.rows == NfRows.ONE && i != activeLocalIdx) continue
                if (posMs < lw.startMs) continue
                val ageSec = (posMs - lw.startMs) / 1000f
                val hh = layout.box.height
                // Match NetherFlow emoji.rs: bold 1.2× word size (14–28% of layout height).
                val size = (lw.fontSize * 1.20f).coerceIn(hh * 0.14f, hh * 0.28f)
                val endOfRow = layout.words.getOrNull(i + 1)?.rowIndex != lw.rowIndex
                val top = lw.y - lw.asc
                val ex = if (endOfRow) {
                    (lw.x + lw.width * 0.5f + size * if (spec.key == "story") 0.56f else 0.28f)
                        .coerceAtMost(width - size * 0.54f)
                } else {
                    lw.x.coerceIn(size * 0.54f, width - size * 0.54f)
                }
                val ey = (if (endOfRow) top - size * 0.12f else top - size * 0.44f)
                    .coerceIn(size * 0.54f, usableHeight - size * 0.54f)
                NetherEmojiEngine.drawReaction(
                    canvas = canvas,
                    context = context,
                    code = code,
                    cx = ex,
                    cy = ey,
                    sizePx = size,
                    ageSec = ageSec,
                    nowMs = nowMs,
                    kick = kick,
                    index = i,
                )
            }
        }

        canvas.restore()
    }

    private fun drawGround(
        canvas: Canvas,
        w: Float,
        h: Float,
        ground: NfGround,
        nowMs: Double,
        seed: Int,
        primary: Color,
        secondary: Color,
    ) {
        if (ground == NfGround.CLEAR) return
        val t = (nowMs / 1000.0).toFloat()
        when (ground) {
            NfGround.NIGHT -> {
                shapePaint.shader = null
                shapePaint.color = NfColors.NIGHT.toArgbWithAlpha(0.32f)
                canvas.drawRect(0f, 0f, w, h, shapePaint)
            }
            NfGround.INK -> {
                shapePaint.shader = null
                shapePaint.color = NfColors.INK_BG.toArgbWithAlpha(0.92f)
                canvas.drawRect(0f, 0f, w, h, shapePaint)
            }
            NfGround.BLOOD -> {
                shapePaint.shader = RadialGradient(
                    w * 0.5f, h * 0.5f, max(w, h) * 0.72f,
                    intArrayOf(
                        mixColor(NfColors.BLOOD_LIGHT, primary, 0.2f).toArgbWithAlpha(0.90f),
                        NfColors.BLOOD_DARK.toArgbWithAlpha(0.94f),
                    ),
                    null, Shader.TileMode.CLAMP,
                )
                canvas.drawRect(0f, 0f, w, h, shapePaint)
                shapePaint.shader = null
            }
            NfGround.PAPER -> {
                shapePaint.shader = LinearGradient(
                    0f, 0f, w, h,
                    intArrayOf(Color(0.51f, 0.49f, 0.47f, 0.93f).toArgb(), Color(0.44f, 0.42f, 0.40f, 0.95f).toArgb()),
                    null, Shader.TileMode.CLAMP,
                )
                canvas.drawRect(0f, 0f, w, h, shapePaint)
                shapePaint.shader = null
            }
            NfGround.WHITE -> {
                shapePaint.shader = null
                shapePaint.color = NfColors.PAPER_LIGHT.toArgbWithAlpha(0.96f)
                canvas.drawRect(0f, 0f, w, h, shapePaint)
            }
            NfGround.Y2K -> {
                shapePaint.shader = LinearGradient(
                    0f, 0f, w, h,
                    intArrayOf(NfColors.Y2K_A.toArgbWithAlpha(0.93f), NfColors.Y2K_B.toArgbWithAlpha(0.92f)),
                    null, Shader.TileMode.CLAMP,
                )
                canvas.drawRect(0f, 0f, w, h, shapePaint)
                shapePaint.shader = null
                shapePaint.color = AndroidColor.argb(38, 255, 255, 255)
                shapePaint.strokeWidth = 6f
                shapePaint.style = Paint.Style.STROKE
                path.reset()
                path.moveTo(0f, h * 0.28f)
                var x = 0f
                while (x <= w) {
                    path.lineTo(x, h * 0.28f + sin(x * 0.012f + t * 0.4f) * h * 0.045f)
                    x += 24f
                }
                canvas.drawPath(path, shapePaint)
                shapePaint.style = Paint.Style.FILL
            }
            NfGround.MESH -> {
                val r = NetherRand(seed)
                shapePaint.shader = LinearGradient(
                    0f, 0f, w, h,
                    intArrayOf(
                        primary.copy(alpha = 0.72f).toArgb(),
                        secondary.copy(alpha = 0.76f).toArgb(),
                        mixColor(primary, Color.Black, 0.45f).copy(alpha = 0.90f).toArgb(),
                    ),
                    null, Shader.TileMode.CLAMP,
                )
                canvas.drawRect(0f, 0f, w, h, shapePaint)
                shapePaint.shader = RadialGradient(
                    w * (0.35f + 0.25f * sin(t * 0.25f + r.nextFloat())),
                    h * (0.4f + 0.22f * cos(t * 0.19f)),
                    max(w, h) * 0.6f,
                    intArrayOf(primary.toArgbWithAlpha(0.42f), AndroidColor.TRANSPARENT),
                    null, Shader.TileMode.CLAMP,
                )
                canvas.drawRect(0f, 0f, w, h, shapePaint)
                shapePaint.shader = null
            }
            NfGround.LIME -> {
                shapePaint.shader = null
                shapePaint.color = NfColors.LIME.toArgb()
                canvas.drawRect(0f, 0f, w, h, shapePaint)
            }
            NfGround.CLEAR -> Unit
        }
    }

    private fun drawLookBackdropProps(
        canvas: Canvas,
        spec: ExtremeLookSpec,
        layout: NfShotLayout,
        w: Float,
        h: Float,
        posMs: Long,
        nowMs: Double,
        timeSec: Double,
        kick: Float,
        cols: NfLookColors,
        primary: Color,
        secondary: Color,
        opts: NetherLyricsOptions,
    ) {
        when (spec.key) {
            "sketch", "doodle" -> {
                shapePaint.style = Paint.Style.STROKE
                shapePaint.strokeWidth = 2f
                shapePaint.color = cols.line.toArgbWithAlpha(0.14f)
                var y = h * 0.14f
                while (y < h * 0.88f) {
                    canvas.drawLine(layout.box.x0, y, layout.box.x1, y, shapePaint)
                    y += max(36f, h * 0.065f)
                }
                shapePaint.style = Paint.Style.FILL
            }
            "ripple" -> {
                shapePaint.style = Paint.Style.STROKE
                for (k in 0 until 4) {
                    val phase = ((timeSec * 0.8 + k * 0.25) % 1.0).toFloat()
                    shapePaint.strokeWidth = (1f - phase) * 6f + 1f
                    shapePaint.color = cols.fill.toArgbWithAlpha((1f - phase) * 0.34f * (0.7f + kick * 0.5f))
                    canvas.drawCircle(layout.cx, layout.cy, phase * min(w, h) * 0.58f, shapePaint)
                }
                shapePaint.style = Paint.Style.FILL
            }
            "spotlight" -> {
                val beamX = layout.cx + sin(timeSec * 1.4).toFloat() * w * 0.06f
                shapePaint.shader = RadialGradient(
                    beamX, layout.cy * 0.88f, max(w, h) * 0.52f,
                    intArrayOf(cols.echo.toArgbWithAlpha(0.28f + kick * 0.16f), AndroidColor.TRANSPARENT),
                    null, Shader.TileMode.CLAMP,
                )
                canvas.drawRect(0f, 0f, w, h, shapePaint)
                shapePaint.shader = null
            }
            "tunnel" -> {
                shapePaint.style = Paint.Style.STROKE
                for (k in 0 until 6) {
                    val z = ((timeSec * 0.75 + k / 6.0) % 1.0).toFloat()
                    val scale = 0.2f + z * z * 1.15f
                    val hw = w * 0.5f * scale
                    val hh = h * 0.42f * scale
                    shapePaint.strokeWidth = 2f + z * 3f
                    shapePaint.color = cols.echo.toArgbWithAlpha((1f - z) * 0.38f)
                    canvas.drawRect(layout.cx - hw, layout.cy - hh, layout.cx + hw, layout.cy + hh, shapePaint)
                }
                shapePaint.style = Paint.Style.FILL
            }
            "dreamy" -> {
                for (k in 0 until 8) {
                    val bx = w * (0.15f + 0.7f * hash2(k, 3)) + sin(timeSec * (0.3 + k * 0.08) + k).toFloat() * 24f
                    val by = h * (0.18f + 0.64f * hash2(k, 11)) + cos(timeSec * (0.25 + k * 0.06) + k).toFloat() * 18f
                    val r = min(w, h) * (0.04f + 0.06f * hash2(k, 17)) * (1f + kick * 0.15f)
                    shapePaint.color = (if (k % 2 == 0) primary else secondary).toArgbWithAlpha(0.11f)
                    canvas.drawCircle(bx, by, r, shapePaint)
                }
            }
            "speed" -> {
                shapePaint.style = Paint.Style.STROKE
                val n = 22
                val outer = max(w, h) * 0.72f
                for (k in 0 until n) {
                    val ang = k * TWO_PI_F / n + (nowMs / 160.0).toFloat() * 0.1f
                    val inner = min(w, h) * (0.26f + 0.10f * hash2(k, (timeSec * 12).toInt()))
                    shapePaint.strokeWidth = 2f + hash2(k, 5) * 4f
                    shapePaint.color = cols.echo.toArgbWithAlpha(0.26f + kick * 0.22f)
                    canvas.drawLine(
                        layout.cx + cos(ang) * inner,
                        layout.cy + sin(ang) * inner,
                        layout.cx + cos(ang) * outer,
                        layout.cy + sin(ang) * outer,
                        shapePaint,
                    )
                }
                shapePaint.style = Paint.Style.FILL
            }
            "glass" -> {
                rect.set(layout.box.x0 - 8f, layout.cy - layout.box.height * 0.36f, layout.box.x1 + 8f, layout.cy + layout.box.height * 0.36f)
                shapePaint.color = AndroidColor.argb(40, 255, 255, 255)
                canvas.drawRoundRect(rect, 32f, 32f, shapePaint)
                shapePaint.style = Paint.Style.STROKE
                shapePaint.strokeWidth = 2f
                shapePaint.color = AndroidColor.argb(80, 255, 255, 255)
                canvas.drawRoundRect(rect, 32f, 32f, shapePaint)
                shapePaint.style = Paint.Style.FILL
            }
            "ring" -> {
                val r = min(w, h) * 0.36f
                shapePaint.style = Paint.Style.STROKE
                shapePaint.strokeWidth = 2f + kick * 2f
                shapePaint.color = cols.echo.toArgbWithAlpha(0.32f)
                canvas.drawCircle(layout.cx, layout.cy, r, shapePaint)
                shapePaint.style = Paint.Style.FILL
            }
            "story" -> {
                // Connected rounded pill boxes behind each row, matching NetherFlow `story_prep`.
                for (ri in layout.rows.indices) {
                    val row = layout.rows[ri]
                    val anySung = row.any { posMs >= layout.words[it].startMs }
                    if (!anySung) continue
                    val first = layout.words[row.first()]
                    val last = layout.words[row.last()]
                    val padX = first.fontSize * 0.30f
                    val padY = first.fontSize * 0.14f
                    rect.set(first.x - first.width * 0.5f - padX, first.y - first.fontSize * 0.52f - padY, last.x + last.width * 0.5f + padX, last.y + first.fontSize * 0.52f + padY)
                    shapePaint.color = when (opts.colorMode) {
                        NfColorMode.LASTWAVE -> primary.toArgbWithAlpha(0.90f)
                        NfColorMode.CUSTOM -> Color(opts.customPrimaryArgb).toArgbWithAlpha(0.90f)
                        NfColorMode.WHITE -> AndroidColor.argb(235, 255, 255, 255)
                        NfColorMode.ORIGINAL -> AndroidColor.WHITE
                    }
                    canvas.drawRoundRect(rect, first.fontSize * 0.24f, first.fontSize * 0.24f, shapePaint)
                }
            }
            "comic" -> {
                // Dynamic pop-art starburst behind the shot!
                val pts = 14
                val outerR = min(w, h) * 0.44f * (1f + kick * 0.08f)
                val innerR = outerR * 0.66f
                path.reset()
                for (k in 0 until pts * 2) {
                    val ang = k * PI_F / pts + (timeSec * 0.2).toFloat()
                    val rad = if (k % 2 == 0) outerR else innerR
                    val px = layout.cx + cos(ang) * rad
                    val py = layout.cy + sin(ang) * rad
                    if (k == 0) path.moveTo(px, py) else path.lineTo(px, py)
                }
                path.close()
                shapePaint.color = cols.echo.toArgbWithAlpha(0.92f)
                canvas.drawPath(path, shapePaint)
                shapePaint.style = Paint.Style.STROKE
                shapePaint.strokeWidth = 6f
                shapePaint.color = AndroidColor.BLACK
                canvas.drawPath(path, shapePaint)
                shapePaint.style = Paint.Style.FILL
            }
            "arcade" -> {
                shapePaint.color = AndroidColor.argb(26, 255, 255, 255)
                var sy = 0f
                while (sy < h) {
                    canvas.drawRect(0f, sy, w, sy + 2f, shapePaint)
                    sy += 6f
                }
            }
            "track" -> {
                // VHS horizontal noise tracking bars.
                shapePaint.color = AndroidColor.argb(24, 255, 255, 255)
                for (k in 0 until 3) {
                    val ty = ((timeSec * 90 + k * h * 0.37) % h).toFloat()
                    canvas.drawRect(0f, ty, w, ty + 4f, shapePaint)
                }
            }
        }
    }

    private fun drawLookForegroundProps(
        canvas: Canvas,
        spec: ExtremeLookSpec,
        layout: NfShotLayout,
        w: Float,
        h: Float,
        posMs: Long,
        nowMs: Double,
        timeSec: Double,
        kick: Float,
        cols: NfLookColors,
        primary: Color,
        opts: NetherLyricsOptions,
    ) {
        when (spec.key) {
            "cinema" -> {
                val bar = h * 0.11f
                shapePaint.color = AndroidColor.argb(225, 0, 0, 0)
                canvas.drawRect(0f, 0f, w, bar, shapePaint)
                canvas.drawRect(0f, h - bar, w, h, shapePaint)
            }
            "track" -> {
                val hudPaint = shapePaint.apply {
                    textSize = min(w, h) * 0.036f
                    typeface = Typeface.MONOSPACE
                    textAlign = Paint.Align.LEFT
                }
                val blink = sin(timeSec * 5.0) > -0.2
                if (blink) {
                    hudPaint.color = AndroidColor.rgb(255, 52, 52)
                    canvas.drawCircle(layout.box.x0 + 18f, layout.box.y0 + 24f, 8f, hudPaint)
                }
                hudPaint.color = AndroidColor.argb(215, 255, 255, 255)
                canvas.drawText("PLAY  ${formatClockMMSS(posMs / 1000.0)}", layout.box.x0 + 36f, layout.box.y0 + 34f, hudPaint)
            }
            "tactical" -> {
                val len = min(w, h) * 0.06f
                shapePaint.style = Paint.Style.STROKE
                shapePaint.strokeWidth = 3f
                shapePaint.color = cols.echo.toArgbWithAlpha(0.75f + kick * 0.2f)
                val x0 = layout.box.x0 + 8f; val y0 = layout.box.y0 + 8f
                val x1 = layout.box.x1 - 8f; val y1 = layout.box.y1 - 8f
                canvas.drawLine(x0, y0, x0 + len, y0, shapePaint); canvas.drawLine(x0, y0, x0, y0 + len, shapePaint)
                canvas.drawLine(x1, y0, x1 - len, y0, shapePaint); canvas.drawLine(x1, y0, x1, y0 + len, shapePaint)
                canvas.drawLine(x0, y1, x0 + len, y1, shapePaint); canvas.drawLine(x0, y1, x0, y1 - len, shapePaint)
                canvas.drawLine(x1, y1, x1 - len, y1, shapePaint); canvas.drawLine(x1, y1, x1, y1 - len, shapePaint)
                shapePaint.style = Paint.Style.FILL
                shapePaint.textSize = min(w, h) * 0.026f
                shapePaint.typeface = Typeface.MONOSPACE
                shapePaint.textAlign = Paint.Align.RIGHT
                canvas.drawText("LOCK ${formatClockMMSS(posMs / 1000.0)}", x1 - 4f, y0 + 26f, shapePaint)
            }
            "doodle" -> {
                // Cute hand-drawn sparkles bouncing around the shot.
                val starPaint = shapePaint.apply {
                    style = Paint.Style.STROKE
                    strokeWidth = 3.5f
                    color = (if (opts.colorMode != NfColorMode.ORIGINAL) primary else cols.echo).toArgbWithAlpha(0.8f)
                }
                for (k in 0 until 3) {
                    val sx = layout.box.x0 + layout.box.width * (0.14f + 0.36f * k)
                    val sy = layout.box.y0 + layout.box.height * (if (k == 1) 0.14f else 0.84f)
                    val r = 10f + kick * 6f
                    canvas.drawLine(sx - r, sy, sx + r, sy, starPaint)
                    canvas.drawLine(sx, sy - r, sx, sy + r, starPaint)
                }
                starPaint.style = Paint.Style.FILL
            }
            "arcade" -> {
                shapePaint.textSize = min(w, h) * 0.032f
                shapePaint.typeface = Typeface.MONOSPACE
                shapePaint.textAlign = Paint.Align.LEFT
                shapePaint.color = AndroidColor.rgb(255, 232, 68)
                canvas.drawText("1UP  ${(posMs / 10L).toString().padStart(6, '0')}", layout.box.x0 + 12f, layout.box.y0 + 28f, shapePaint)
            }
            "texts" -> Unit
            else -> Unit
        }
        // Subtle glow vignette pulse on beat kick if glow enabled.
        if (opts.glowLevel > 0.05f && kick > 0.25f) {
            shapePaint.shader = null
            shapePaint.color = primary.toArgbWithAlpha(kick * 0.04f * opts.glowLevel)
            canvas.drawRect(0f, 0f, w, h, shapePaint)
        }
    }

    private fun drawSingleWord(
        canvas: Canvas,
        context: Context,
        spec: ExtremeLookSpec,
        layout: NfShotLayout,
        lw: NfLayoutWord,
        index: Int,
        total: Int,
        sung: Boolean,
        isLatest: Boolean,
        ageSec: Float,
        durSec: Float,
        progress: Float,
        shotAgeSec: Float,
        shotExit: Float,
        nowMs: Double,
        timeSec: Double,
        kick: Float,
        burst: Float,
        strobeInvert: Boolean,
        ground: NfGround,
        cols: NfLookColors,
        primary: Color,
        secondary: Color,
        foreground: Color,
        opts: NetherLyricsOptions,
        playerTypeface: Typeface,
        viewWidth: Float,
        viewHeight: Float,
    ) {
        val enter = eOut(ageSec / 0.22f)
        val back = eBack(ageSec / 0.30f)
        var tx = lw.x
        var ty = lw.y
        var sx = 1f
        var sy = 1f
        var rotDeg = lw.rotRad * 57.2958f
        var alpha = 1f
        var skewX = 0f

        val fontSlot = if (spec.key == "fontmix" && !opts.usePlayerFont) {
            NfFont.CUT[index % NfFont.CUT.size]
        } else lw.font
        NetherFonts.applyToPaint(fillPaint, context, fontSlot, lw.text, opts.usePlayerFont, playerTypeface)
        NetherFonts.applyToPaint(strokePaint, context, fontSlot, lw.text, opts.usePlayerFont, playerTypeface)
        NetherFonts.applyToPaint(glowPaint, context, fontSlot, lw.text, opts.usePlayerFont, playerTypeface)
        fillPaint.textSize = lw.fontSize
        strokePaint.textSize = lw.fontSize
        glowPaint.textSize = lw.fontSize
        val useDropShadow = ground == NfGround.CLEAR && spec.key !in NO_SHADOW_KEYS && spec.key != "focus"
        if (useDropShadow) {
            fillPaint.setShadowLayer(10f, 0f, 3f, AndroidColor.argb(155, 0, 0, 0))
        } else {
            fillPaint.clearShadowLayer()
        }
        val baseOffsetY = -(fillPaint.descent() + fillPaint.ascent()) * 0.5f

        var displayText = lw.text
        var fillCol = if (strobeInvert) cols.highlight else cols.fill
        var lineCol = cols.line

        // Look-specific motion transforms & special geometry.
        when (spec.key) {
            "slam" -> {
                val s = mixFloat(2.4f, 1.0f, eOut(ageSec / 0.16f))
                sx = s; sy = s
                if (ageSec < 0.18f) {
                    tx += jigX(nowMs, (1f - ageSec / 0.18f) * 14f, index.toDouble())
                    ty += jigY(nowMs, (1f - ageSec / 0.18f) * 14f, index.toDouble())
                }
            }
            "drop" -> {
                val dropY = (1f - eBounce(ageSec / 0.48f)) * -viewHeight * 0.42f
                ty += dropY
                val hit = if (ageSec in 0.16f..0.28f) sin((ageSec - 0.16f) / 0.12f * PI_F) else 0f
                sx = 1f + hit * 0.22f; sy = 1f - hit * 0.18f
            }
            "jelly" -> {
                val el = eElastic(ageSec / 0.65f)
                sx = 1f + (1f - el) * 0.35f + sin(timeSec * 8.0 + index).toFloat() * 0.03f * (1f + kick)
                sy = 1f / sx.coerceAtLeast(0.65f)
            }
            "flip" -> {
                val flip = eBack(ageSec / 0.36f)
                sy = flip.coerceAtLeast(0.05f)
                alpha = c01(ageSec / 0.12f)
            }
            "cube" -> {
                val ang = (1f - eOut(ageSec / 0.42f)) * 1.45f
                sy = cos(ang).coerceAtLeast(0.08f)
                ty -= sin(ang) * lw.fontSize * 0.6f
                alpha = c01(cos(ang) * 1.3f)
            }
            "velocity" -> {
                val slide = (1f - eOut(ageSec / 0.22f)) * viewWidth * 0.55f
                tx += slide - shotExit * viewWidth * 0.6f
                skewX = -0.24f - (1f - enter) * 0.22f
            }
            "swirl" -> {
                val k = 1f - eOut(ageSec / 0.48f)
                rotDeg += k * 240f * (if (index % 2 == 0) 1f else -1f)
                sx = mixFloat(0.25f, 1f, enter)
                sy = sx
            }
            "decode" -> {
                if (progress < 0.72f) {
                    val settled = (lw.text.length * (progress / 0.72f)).toInt()
                    val step = (nowMs / 45.0).toInt()
                    displayText = buildString {
                        for (cIdx in lw.text.indices) {
                            if (cIdx < settled || lw.text[cIdx].isWhitespace()) append(lw.text[cIdx])
                            else append(scrambleChars[(step + cIdx * 7 + index * 13).mod(scrambleChars.length)])
                        }
                    }
                }
            }
            "typewriter" -> {
                val shownCount = if (!sung) 0 else max(1, (lw.text.length * c01(progress * 1.25f)).toInt())
                displayText = lw.text.take(shownCount) + if (isLatest && sin(timeSec * 8.0) > 0) "▌" else ""
                tx += jigX(nowMs * 0.1, 1.5f, index.toDouble())
            }
            "dreamy" -> {
                ty += (1f - enter) * 28f + sin(timeSec * 1.5 + index).toFloat() * 7f
                alpha = enter * 0.96f
            }
            "focus" -> {
                val blurAmt = (1f - eOut(ageSec / 0.34f)) * 14f
                fillPaint.maskFilter = if (blurAmt > 0.8f) BlurMaskFilter(blurAmt, BlurMaskFilter.Blur.NORMAL) else null
                sx = mixFloat(1.16f, 1.0f, enter); sy = sx
                alpha = mixFloat(0.35f, 1f, enter)
            }
            "karaoke", "stack", "glass" -> {
                if (!sung) alpha = opts.upcomingWordAlpha.coerceIn(0.10f, 0.70f)
                else if (isLatest) {
                    sx = 1f + kick * 0.04f
                    sy = sx
                }
            }
            "highlighter" -> {
                if (!sung) {
                    alpha = opts.upcomingWordAlpha.coerceIn(0.10f, 0.70f)
                } else {
                    val sweep = lw.width * eOut(ageSec / 0.26f)
                    rect.set(lw.x - lw.width * 0.5f - 8f, lw.y - lw.fontSize * 0.40f, lw.x - lw.width * 0.5f + sweep + 8f, lw.y + lw.fontSize * 0.44f)
                    shapePaint.color = cols.highlight.toArgbWithAlpha(if (opts.colorMode != NfColorMode.ORIGINAL) 0.62f else 0.85f)
                    canvas.drawRoundRect(rect, 8f, 8f, shapePaint)
                    if (opts.colorMode != NfColorMode.ORIGINAL && luma(cols.highlight) > 0.55f) {
                        fillCol = Color.Black
                        fillPaint.clearShadowLayer()
                    }
                }
            }
            "graffiti" -> {
                sx = mixFloat(0.75f, 1.0f, back)
                sy = sx
                // Spray-paint splatter mist dots around the tag.
                shapePaint.color = cols.fill.toArgbWithAlpha(0.32f * enter)
                for (sp in 0 until 8) {
                    val ang = hash2(sp, index * 11) * TWO_PI_F
                    val dist = lw.width * (0.45f + hash2(sp + 5, index) * 0.35f)
                    val sr = 2.5f + hash2(sp, 23) * 5.5f
                    canvas.drawCircle(tx + cos(ang) * dist, ty + sin(ang) * dist * 0.55f, sr, shapePaint)
                }
                // Heavy black street-tag outline behind main fill.
                canvas.save()
                canvas.translate(tx, ty)
                canvas.rotate(rotDeg)
                canvas.scale(sx, sy)
                strokePaint.color = AndroidColor.BLACK
                strokePaint.strokeWidth = max(6f, lw.fontSize * 0.14f)
                canvas.drawText(displayText, 4f, baseOffsetY + 5f, strokePaint)
                canvas.restore()
            }
            "script" -> {
                // Calligraphy stroke-in reveal left-to-right.
                val reveal = c01(progress * 1.15f)
                val clipR = -lw.width * 0.55f + lw.width * 1.12f * reveal
                canvas.save()
                canvas.translate(tx, ty)
                canvas.rotate(rotDeg)
                canvas.clipRect(-lw.width * 0.65f, -lw.fontSize * 0.9f, clipR, lw.fontSize * 0.9f)
                fillPaint.color = fillCol.toArgbWithAlpha(alpha)
                canvas.drawText(displayText, 0f, baseOffsetY, fillPaint)
                canvas.restore()
                return
            }
            "acid" -> {
                sx = mixFloat(0.92f, 1.0f, enter)
                sy = sx
                fillCol = when (opts.colorMode) {
                    NfColorMode.LASTWAVE -> primary
                    NfColorMode.CUSTOM -> Color(opts.customPrimaryArgb)
                    NfColorMode.WHITE -> Color.White
                    NfColorMode.ORIGINAL -> fillCol
                }
            }
            "spotlight" -> {
                sx = back; sy = back
                alpha = if (isLatest) 1f else 0.25f
            }
            "ring" -> {
                sx = back; sy = back
                // Orbital spinning ring of the word around center.
                val copies = 8
                val rad = min(viewWidth, viewHeight) * 0.36f
                fillPaint.textSize = lw.fontSize * 0.22f
                fillPaint.color = cols.echo.toArgbWithAlpha(0.55f)
                for (k in 0 until copies) {
                    val ang = k * TWO_PI_F / copies + (timeSec * 0.55).toFloat()
                    canvas.save()
                    canvas.translate(layout.cx + cos(ang) * rad, layout.cy + sin(ang) * rad)
                    canvas.rotate(ang * 57.2958f + 90f)
                    canvas.drawText(lw.text, 0f, 0f, fillPaint)
                    canvas.restore()
                }
                fillPaint.textSize = lw.fontSize
            }
            "captions" -> {
                rect.set(
                    lw.x - lw.width * 0.5f - lw.fontSize * 0.22f,
                    lw.y - lw.fontSize * 0.54f,
                    lw.x + lw.width * 0.5f + lw.fontSize * 0.22f,
                    lw.y + lw.fontSize * 0.50f,
                )
                shapePaint.color = if (isLatest) cols.echo.toArgbWithAlpha(0.95f) else AndroidColor.argb(190, 12, 12, 16)
                canvas.drawRoundRect(rect, 16f, 16f, shapePaint)
                if (isLatest) fillCol = if (luma(cols.echo) > 0.55f) Color.Black else Color.White
            }
            "label" -> {
                rect.set(
                    lw.x - lw.width * 0.5f - lw.fontSize * 0.28f,
                    lw.y - lw.fontSize * 0.56f,
                    lw.x + lw.width * 0.5f + lw.fontSize * 0.28f,
                    lw.y + lw.fontSize * 0.56f,
                )
                canvas.save()
                canvas.translate(tx, ty)
                canvas.rotate(rotDeg)
                canvas.scale(back, back)
                canvas.translate(-tx, -ty)
                shapePaint.color = AndroidColor.argb(235, 18, 18, 20)
                canvas.drawRoundRect(rect, 6f, 6f, shapePaint)
                shapePaint.style = Paint.Style.STROKE
                shapePaint.strokeWidth = 2.5f
                shapePaint.color = AndroidColor.argb(110, 255, 255, 255)
                canvas.drawRoundRect(rect, 6f, 6f, shapePaint)
                shapePaint.style = Paint.Style.FILL
                canvas.restore()
            }
            "texts" -> {
                val isMine = index % 2 == 1
                rect.set(
                    lw.x - lw.width * 0.5f - lw.fontSize * 0.36f,
                    lw.y - lw.fontSize * 0.56f,
                    lw.x + lw.width * 0.5f + lw.fontSize * 0.36f,
                    lw.y + lw.fontSize * 0.54f,
                )
                ty += (1f - back) * 32f
                canvas.save()
                canvas.translate(0f, ty - lw.y)
                shapePaint.color = if (isMine) {
                    if (opts.colorMode == NfColorMode.CUSTOM) Color(opts.customPrimaryArgb).toArgbWithAlpha(0.95f)
                    else primary.toArgbWithAlpha(0.95f)
                } else AndroidColor.argb(215, 44, 44, 52)
                canvas.drawRoundRect(rect, lw.fontSize * 0.45f, lw.fontSize * 0.45f, shapePaint)
                canvas.restore()
                fillCol = Color.White
            }
            "story" -> {
                fillCol = when (opts.colorMode) {
                    NfColorMode.LASTWAVE -> if (luma(primary) > 0.55f) Color.Black else Color.White
                    NfColorMode.CUSTOM -> if (luma(Color(opts.customPrimaryArgb)) > 0.55f) Color.Black else Color.White
                    NfColorMode.WHITE, NfColorMode.ORIGINAL -> Color.Black
                }
                sx = back; sy = back
            }
            "killfeed" -> {
                tx += (1f - eOut(ageSec / 0.18f)) * viewWidth * 0.4f
                rect.set(tx - lw.width * 0.5f - 28f, ty - lw.fontSize * 0.55f, tx + lw.width * 0.5f + 28f, ty + lw.fontSize * 0.55f)
                shapePaint.color = AndroidColor.argb(210, 14, 16, 22)
                canvas.drawRoundRect(rect, 10f, 10f, shapePaint)
                shapePaint.color = cols.echo.toArgbWithAlpha(0.95f)
                canvas.drawRect(rect.left, rect.top, rect.left + 8f, rect.bottom, shapePaint)
            }
            "sticker" -> {
                sx = back; sy = back
                // Thick white die-cut sticker border drawn first behind the word.
                canvas.save()
                canvas.translate(tx, ty)
                canvas.rotate(rotDeg)
                canvas.scale(sx, sy)
                strokePaint.color = AndroidColor.argb(110, 0, 0, 0)
                strokePaint.strokeWidth = lw.fontSize * 0.24f
                canvas.drawText(displayText, 4f, baseOffsetY + 6f, strokePaint)
                strokePaint.color = AndroidColor.WHITE
                strokePaint.strokeWidth = lw.fontSize * 0.20f
                canvas.drawText(displayText, 0f, baseOffsetY, strokePaint)
                canvas.restore()
            }
            "marker" -> {
                val sweepW = lw.width * eOut(ageSec / 0.22f)
                rect.set(lw.x - lw.width * 0.5f - 10f, lw.y - lw.fontSize * 0.42f, lw.x - lw.width * 0.5f + sweepW + 10f, lw.y + lw.fontSize * 0.42f)
                canvas.save()
                canvas.rotate(rotDeg, lw.x, lw.y)
                shapePaint.color = cols.echo.toArgbWithAlpha(0.45f)
                canvas.drawRoundRect(rect, 12f, 12f, shapePaint)
                canvas.restore()
            }
            "flap" -> {
                // Split-flap airport departure board tiles.
                val flapT = eOut(ageSec / 0.30f)
                for (g in lw.glyphs) {
                    val gx = lw.x + g.dx
                    val tw = max(g.advance * 0.92f, lw.fontSize * 0.62f)
                    val th = lw.fontSize * 1.12f
                    rect.set(gx - tw * 0.5f, lw.y - th * 0.5f, gx + tw * 0.5f, lw.y + th * 0.5f)
                    shapePaint.color = AndroidColor.argb(235, 22, 22, 26)
                    canvas.drawRoundRect(rect, 6f, 6f, shapePaint)
                    fillPaint.textSize = lw.fontSize * 0.84f
                    fillPaint.color = fillCol.toArgb()
                    val ch = if (flapT < 0.72f) scrambleChars[(nowMs / 40.0 + g.j * 30).toInt().mod(scrambleChars.length)].toString() else g.ch
                    canvas.save()
                    canvas.translate(gx, lw.y)
                    canvas.scale(1f, 0.35f + 0.65f * flapT)
                    canvas.drawText(ch, 0f, baseOffsetY * 0.84f, fillPaint)
                    canvas.restore()
                    // Horizontal center hinge line.
                    shapePaint.color = AndroidColor.argb(180, 0, 0, 0)
                    canvas.drawRect(rect.left, lw.y - 1.5f, rect.right, lw.y + 1.5f, shapePaint)
                }
                return
            }
            "slot" -> {
                // Vertical spinning slot-machine letter reels!
                for (g in lw.glyphs) {
                    val gx = lw.x + g.dx
                    val settle = eOut((ageSec - g.j * 0.14f) / 0.42f)
                    val spinIdx = ((1f - settle) * 18f).toInt()
                    val ch = if (settle < 0.98f) slotChars[(spinIdx + (g.k * 20).toInt()).mod(slotChars.length)].toString() else g.ch
                    val slotOffset = (1f - settle) * sin(ageSec * 36f + g.j * 10f) * lw.fontSize * 0.25f
                    canvas.save()
                    canvas.clipRect(gx - g.advance * 0.65f, lw.y - lw.fontSize * 0.65f, gx + g.advance * 0.65f, lw.y + lw.fontSize * 0.65f)
                    fillPaint.color = fillCol.toArgb()
                    canvas.drawText(ch, gx, lw.y + baseOffsetY + slotOffset, fillPaint)
                    canvas.restore()
                }
                return
            }
            "collage" -> {
                // Ransom-note paper cut-out per letter!
                for ((gi, g) in lw.glyphs.withIndex()) {
                    val f = NfFont.CUT[(gi * 3 + index) % NfFont.CUT.size]
                    val gx = lw.x + g.dx
                    val gy = lw.y + (g.j - 0.5f) * lw.fontSize * 0.14f
                    val rot = (g.k - 0.5f) * 20f
                    val pop = eBack((ageSec - gi * 0.025f) / 0.22f)
                    canvas.save()
                    canvas.translate(gx, gy)
                    canvas.rotate(rot)
                    canvas.scale(pop, pop)
                    val pad = lw.fontSize * 0.14f
                    rect.set(-g.advance * 0.52f - pad, -lw.fontSize * 0.52f, g.advance * 0.52f + pad, lw.fontSize * 0.48f)
                    shapePaint.color = when {
                        opts.colorMode == NfColorMode.LASTWAVE && gi % 2 == 0 -> primary.toArgbWithAlpha(0.92f)
                        opts.colorMode == NfColorMode.LASTWAVE -> secondary.toArgbWithAlpha(0.92f)
                        opts.colorMode == NfColorMode.CUSTOM && gi % 2 == 0 -> Color(opts.customPrimaryArgb).toArgbWithAlpha(0.92f)
                        opts.colorMode == NfColorMode.CUSTOM -> Color(opts.customSecondaryArgb).toArgbWithAlpha(0.92f)
                        gi % 3 == 0 -> AndroidColor.rgb(245, 238, 222)
                        gi % 3 == 1 -> AndroidColor.rgb(220, 46, 46)
                        else -> AndroidColor.rgb(24, 24, 28)
                    }
                    canvas.drawRect(rect, shapePaint)
                    NetherFonts.applyToPaint(fillPaint, context, f, g.ch, false, playerTypeface)
                    fillPaint.textSize = lw.fontSize * (0.86f + g.j * 0.22f)
                    fillPaint.color = if (luma(Color(shapePaint.color)) > 0.5f) AndroidColor.BLACK else AndroidColor.WHITE
                    canvas.drawText(g.ch, 0f, -(fillPaint.descent() + fillPaint.ascent()) * 0.5f, fillPaint)
                    canvas.restore()
                }
                return
            }
            "shatter" -> {
                if (shotExit > 0.02f) {
                    for (g in lw.glyphs) {
                        val gx = lw.x + g.dx + (g.j - 0.5f) * shotExit * viewWidth * 0.7f
                        val gy = lw.y + (g.k - 0.35f) * shotExit * viewHeight * 0.7f + shotExit * shotExit * 220f
                        val rot = (g.j - 0.5f) * shotExit * 280f
                        canvas.save()
                        canvas.translate(gx, gy)
                        canvas.rotate(rot)
                        fillPaint.color = fillCol.toArgbWithAlpha(1f - shotExit)
                        canvas.drawText(g.ch, 0f, baseOffsetY, fillPaint)
                        canvas.restore()
                    }
                    return
                }
                sx = back; sy = back
            }
            "dust" -> {
                val converge = eOut(ageSec / 0.45f)
                val scatter = 1f - converge + shotExit
                for (g in lw.glyphs) {
                    val gx = lw.x + g.dx + (g.j - 0.5f) * scatter * 160f
                    val gy = lw.y + (g.k - 0.5f) * scatter * 140f
                    fillPaint.color = fillCol.toArgbWithAlpha((converge * (1f - shotExit)).coerceIn(0f, 1f))
                    canvas.drawText(g.ch, gx, gy + baseOffsetY, fillPaint)
                    if (scatter > 0.05f) {
                        shapePaint.color = cols.echo.toArgbWithAlpha((scatter * 0.75f).coerceIn(0f, 1f))
                        for (q in 0 until 2) {
                            val px = gx + sin(timeSec * 5.0 + g.j * 20 + q * 3).toFloat() * 18f * scatter
                            val py = gy + cos(timeSec * 4.0 + g.k * 20 + q * 5).toFloat() * 18f * scatter
                            canvas.drawCircle(px, py, 2.5f + q * 1.5f, shapePaint)
                        }
                    }
                }
                return
            }
            "blocks" -> {
                val pop = eBack(ageSec / 0.25f)
                canvas.save()
                canvas.translate(tx, ty)
                canvas.scale(pop, pop)
                for (step in 6 downTo 1) {
                    fillPaint.color = mixColor(fillCol, Color.Black, 0.55f).toArgb()
                    canvas.drawText(displayText, step * 2.5f, baseOffsetY + step * 2.5f, fillPaint)
                }
                fillPaint.color = fillCol.toArgb()
                canvas.drawText(displayText, 0f, baseOffsetY, fillPaint)
                strokePaint.color = AndroidColor.BLACK
                strokePaint.strokeWidth = 3f
                canvas.drawText(displayText, 0f, baseOffsetY, strokePaint)
                canvas.restore()
                return
            }
            "slice" -> {
                val slide = (1f - eOut(ageSec / 0.26f)) * 90f
                val halfH = lw.fontSize * 0.7f
                canvas.save()
                canvas.clipRect(0f, ty - halfH, viewWidth, ty)
                fillPaint.color = fillCol.toArgb()
                canvas.drawText(displayText, tx - slide, ty + baseOffsetY, fillPaint)
                canvas.restore()
                canvas.save()
                canvas.clipRect(0f, ty, viewWidth, ty + halfH)
                fillPaint.color = cols.echo.toArgb()
                canvas.drawText(displayText, tx + slide, ty + baseOffsetY, fillPaint)
                canvas.restore()
                return
            }
            "split" -> {
                val sep = (1f - eOut(ageSec / 0.24f)) * lw.fontSize * 0.55f
                canvas.save()
                canvas.clipRect(0f, ty - lw.fontSize, tx, ty + lw.fontSize)
                fillPaint.color = fillCol.toArgb()
                canvas.drawText(displayText, tx, ty + baseOffsetY - sep, fillPaint)
                canvas.restore()
                canvas.save()
                canvas.clipRect(tx, ty - lw.fontSize, viewWidth, ty + lw.fontSize)
                fillPaint.color = fillCol.toArgb()
                canvas.drawText(displayText, tx, ty + baseOffsetY + sep, fillPaint)
                canvas.restore()
                return
            }
            "mirror" -> {
                canvas.save()
                canvas.translate(tx, ty)
                fillPaint.color = fillCol.toArgbWithAlpha(enter)
                canvas.drawText(displayText, 0f, baseOffsetY, fillPaint)
                canvas.translate(0f, lw.fontSize * 0.85f)
                canvas.scale(1f, -0.58f)
                fillPaint.shader = LinearGradient(
                    0f, -lw.fontSize * 0.5f, 0f, lw.fontSize * 0.5f,
                    intArrayOf(AndroidColor.TRANSPARENT, fillCol.toArgbWithAlpha(0.38f * enter)),
                    null, Shader.TileMode.CLAMP,
                )
                canvas.drawText(displayText, sin(timeSec * 3.0 + index).toFloat() * 4f, baseOffsetY, fillPaint)
                fillPaint.shader = null
                canvas.restore()
                return
            }
            "floor" -> {
                canvas.save()
                canvas.translate(tx, ty + lw.fontSize * 0.2f)
                canvas.scale(1f, 0.56f)
                fillPaint.textSkewX = -0.35f
                fillPaint.color = fillCol.toArgbWithAlpha(enter * 0.92f)
                canvas.drawText(displayText, 0f, baseOffsetY, fillPaint)
                fillPaint.textSkewX = 0f
                canvas.restore()
                return
            }
            "echo" -> {
                for (k in 3 downTo 1) {
                    val off = k * lw.fontSize * 0.10f * (1f + kick * 0.6f)
                    fillPaint.color = cols.echo.toArgbWithAlpha(0.45f / k)
                    canvas.drawText(displayText, tx + off * if (k % 2 == 0) 1f else -1f, ty + baseOffsetY + off * 0.6f, fillPaint)
                }
            }
            "depth" -> {
                for (k in 5 downTo 1) {
                    val sc = 1f - k * 0.08f * (1f - eOut(ageSec / 0.35f))
                    canvas.save()
                    canvas.translate(tx, ty)
                    canvas.scale(sc, sc)
                    fillPaint.color = cols.echo.toArgbWithAlpha((0.40f / k) * enter)
                    canvas.drawText(displayText, 0f, baseOffsetY + k * 7f, fillPaint)
                    canvas.restore()
                }
            }
            "extrude" -> {
                canvas.save()
                canvas.translate(tx, ty)
                canvas.rotate(rotDeg)
                canvas.scale(back, back)
                for (k in 12 downTo 1) {
                    fillPaint.color = mixColor(cols.line, Color.Black, k / 15f).toArgb()
                    canvas.drawText(displayText, k * 2.2f, baseOffsetY + k * 2.2f, fillPaint)
                }
                fillPaint.color = fillCol.toArgb()
                canvas.drawText(displayText, 0f, baseOffsetY, fillPaint)
                canvas.restore()
                return
            }
            "track", "prism" -> {
                val sep = (if (spec.key == "prism") 7f else 5f) + kick * 6f + burst * 8f
                fillPaint.color = AndroidColor.argb(175, 255, 50, 80)
                canvas.drawText(displayText, tx - sep, ty + baseOffsetY, fillPaint)
                fillPaint.color = AndroidColor.argb(175, 50, 220, 255)
                canvas.drawText(displayText, tx + sep, ty + baseOffsetY, fillPaint)
            }
            else -> {
                sx = mixFloat(0.86f, 1.0f, back) + kick * 0.04f
                sy = sx
            }
        }

        val liftOffY = if (isLatest && sung) -lw.fontSize * 0.06f * opts.wordLift.factor else 0f
        val entScale = if (sung) 1f + (back - 1f) * (opts.wordEntrance.factor - 1f).coerceAtLeast(0f) else 1f
        canvas.save()
        canvas.translate(tx, ty + liftOffY)
        // Subtle 3D perspective tilt on kinetic card/flip/extrude looks via Camera!
        if (spec.key == "flip" || spec.key == "cube" || spec.key == "velocity" || spec.key == "extrude") {
            camera.save()
            camera.setLocation(0f, 0f, -12f)
            val ageTilt = (1f - eOut(ageSec / 0.36f)) * 28f * opts.wordEntrance.factor
            when (spec.key) {
                "flip" -> camera.rotateX(ageTilt)
                "cube" -> camera.rotateY(ageTilt * (if (index % 2 == 0) 1f else -1f))
                "velocity" -> camera.rotateY(-12f - ageTilt * 0.4f)
                "extrude" -> {
                    camera.rotateX(8f)
                    camera.rotateY(-10f)
                }
            }
            camera.getMatrix(cameraMatrix)
            camera.restore()
            canvas.concat(cameraMatrix)
        }
        canvas.rotate(rotDeg)
        canvas.scale(sx * entScale, sy * entScale)
        if (skewX != 0f) fillPaint.textSkewX = skewX

        // Dual-pass outer neon/atmospheric bloom (tight halo + wide glow) matching `extreme.wgsl`.
        if (opts.glowLevel > 0.05f && (spec.glow > 0f || isLatest) && alpha > 0.16f) {
            val gStrength = max(0.35f, spec.glow)
            val wideRad = (gStrength * 22f * opts.glowLevel * (0.85f + kick * 0.50f)).coerceIn(3f, 42f)
            glowPaint.maskFilter = BlurMaskFilter(wideRad, BlurMaskFilter.Blur.NORMAL)
            glowPaint.color = (if (spec.material == NfMaterial.NEON) lineCol else cols.echo)
                .toArgbWithAlpha(min(0.88f, 0.58f * opts.glowLevel * gStrength) * alpha)
            canvas.drawText(displayText, 0f, baseOffsetY, glowPaint)

            val tightRad = (gStrength * 7f * opts.glowLevel * (0.9f + kick * 0.35f)).coerceIn(2f, 16f)
            glowPaint.maskFilter = BlurMaskFilter(tightRad, BlurMaskFilter.Blur.NORMAL)
            glowPaint.color = mixColor(if (spec.material == NfMaterial.NEON) lineCol else cols.echo, Color.White, 0.45f)
                .toArgbWithAlpha(min(0.75f, 0.42f * opts.glowLevel * gStrength) * alpha)
            canvas.drawText(displayText, 0f, baseOffsetY, glowPaint)
            glowPaint.maskFilter = null
        }

        // Apply look material (Chrome, Holographic foil, Cover cut-out, Liquid fill, Neon, Outline, Halftone dots).
        fillPaint.shader = null
        when (spec.material) {
            NfMaterial.CHROME -> {
                val shift = sin(timeSec * 0.9 + index).toFloat() * lw.fontSize * 0.12f
                fillPaint.shader = LinearGradient(
                    0f, -lw.fontSize * 0.5f + shift, 0f, lw.fontSize * 0.5f + shift,
                    intArrayOf(
                        Color(0.97f, 0.98f, 1f).toArgb(),
                        mixColor(primary, Color.White, 0.4f).toArgb(),
                        Color(0.16f, 0.20f, 0.30f).toArgb(),
                        Color(0.95f, 0.97f, 1f).toArgb(),
                        Color(0.60f, 0.72f, 1f).toArgb(),
                    ),
                    floatArrayOf(0f, 0.35f, 0.50f, 0.58f, 1f),
                    Shader.TileMode.CLAMP,
                )
                fillPaint.alpha = (alpha * 255).toInt()
                canvas.drawText(displayText, 0f, baseOffsetY, fillPaint)
            }
            NfMaterial.HOLO -> {
                val shift = (timeSec * 120.0).toFloat() % 360f
                fillPaint.shader = LinearGradient(
                    -lw.width * 0.5f, -lw.fontSize * 0.4f, lw.width * 0.5f, lw.fontSize * 0.4f,
                    intArrayOf(
                        hslColor(shift, 0.90f, 0.76f).toArgb(),
                        hslColor(shift + 90f, 0.90f, 0.76f).toArgb(),
                        hslColor(shift + 180f, 0.90f, 0.76f).toArgb(),
                        hslColor(shift + 270f, 0.90f, 0.76f).toArgb(),
                    ),
                    null, Shader.TileMode.MIRROR,
                )
                fillPaint.alpha = (alpha * 255).toInt()
                canvas.drawText(displayText, 0f, baseOffsetY, fillPaint)
            }
            NfMaterial.COVER_FILL -> {
                fillPaint.clearShadowLayer()
                val bmpShader = cachedCoverShader
                if (bmpShader != null && cachedCoverBmp != null) {
                    val scale = max(viewWidth / cachedCoverBmp!!.width, viewHeight / cachedCoverBmp!!.height)
                    shaderMatrix.reset()
                    shaderMatrix.setScale(scale, scale)
                    shaderMatrix.postTranslate(-tx, -ty)
                    bmpShader.setLocalMatrix(shaderMatrix)
                    fillPaint.shader = bmpShader
                } else {
                    fillPaint.color = primary.toArgbWithAlpha(alpha)
                }
                canvas.drawText(displayText, 0f, baseOffsetY, fillPaint)
                strokePaint.color = foreground.toArgbWithAlpha(0.65f * alpha)
                strokePaint.strokeWidth = 3f
                canvas.drawText(displayText, 0f, baseOffsetY, strokePaint)
            }
            NfMaterial.LIQUID -> {
                fillPaint.clearShadowLayer()
                // Hollow outlined shell first, then wavy rising liquid fill clipped inside!
                strokePaint.color = lineCol.toArgbWithAlpha(alpha)
                strokePaint.strokeWidth = max(3f, lw.fontSize * 0.045f)
                canvas.drawText(displayText, 0f, baseOffsetY, strokePaint)
                val level = if (sung) c01(progress * 1.15f) else 0f
                val waveTop = lw.fontSize * (0.48f - level * 0.98f) + sin(timeSec * 6.0 + index).toFloat() * 5f
                canvas.save()
                canvas.clipRect(-lw.width * 0.6f, waveTop, lw.width * 0.6f, lw.fontSize * 0.65f)
                fillPaint.color = fillCol.toArgbWithAlpha(alpha)
                canvas.drawText(displayText, 0f, baseOffsetY, fillPaint)
                canvas.restore()
            }
            NfMaterial.OUTLINE -> {
                if (isLatest) {
                    fillPaint.color = fillCol.toArgbWithAlpha(alpha * c01(progress * 2f))
                    canvas.drawText(displayText, 0f, baseOffsetY, fillPaint)
                }
                strokePaint.color = lineCol.toArgbWithAlpha(alpha)
                strokePaint.strokeWidth = max(3f, lw.fontSize * 0.055f)
                canvas.drawText(displayText, 0f, baseOffsetY, strokePaint)
            }
            NfMaterial.NEON -> {
                fillPaint.clearShadowLayer()
                val flicker = if (ageSec < 0.25f) if (sin(nowMs * 0.09) > -0.3) 1f else 0.45f else 1f
                strokePaint.color = lineCol.toArgbWithAlpha(alpha * flicker)
                strokePaint.strokeWidth = max(4f, lw.fontSize * 0.08f)
                canvas.drawText(displayText, 0f, baseOffsetY, strokePaint)
                fillPaint.color = Color.White.toArgbWithAlpha(alpha * flicker)
                canvas.drawText(displayText, 0f, baseOffsetY, fillPaint)
            }
            NfMaterial.HALFTONE_DOTS -> {
                fillPaint.clearShadowLayer()
                val argb = fillCol.toArgbWithAlpha(alpha)
                if (halftoneShader == null || halftoneColor != argb) {
                    halftoneColor = argb
                    val tile = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
                    val tc = Canvas(tile)
                    val tp = Paint(Paint.ANTI_ALIAS_FLAG)
                    tc.drawColor(argb)
                    tp.color = cols.echo.toArgbWithAlpha(0.55f)
                    tc.drawCircle(4f, 4f, 3.2f, tp)
                    tc.drawCircle(12f, 12f, 3.2f, tp)
                    halftoneShader = BitmapShader(tile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
                }
                strokePaint.color = AndroidColor.WHITE
                strokePaint.strokeWidth = max(6f, lw.fontSize * 0.11f)
                canvas.drawText(displayText, 0f, baseOffsetY, strokePaint)
                fillPaint.shader = halftoneShader
                canvas.drawText(displayText, 0f, baseOffsetY, fillPaint)
                fillPaint.shader = null
            }
            NfMaterial.INK -> {
                if (spec.key == "karaoke" && sung) {
                    // Dim unsung shell + soft left-to-right sweep matching NetherFlow sweep edge!
                    val p = c01(progress * 1.05f)
                    val dimAlpha = opts.upcomingWordAlpha.coerceIn(0.14f, 0.70f)
                    val softPx = max(10f, lw.fontSize * 0.20f * opts.sweepEdgeSoftness)
                    val leftX = -lw.width * 0.5f
                    val cutX = leftX + p * (lw.width + softPx) - softPx * 0.5f
                    fillPaint.shader = LinearGradient(
                        cutX - softPx * 0.5f, 0f, cutX + softPx * 0.5f, 0f,
                        intArrayOf(fillCol.toArgbWithAlpha(alpha), cols.echo.toArgbWithAlpha(dimAlpha)),
                        null, Shader.TileMode.CLAMP,
                    )
                    canvas.drawText(displayText, 0f, baseOffsetY, fillPaint)
                    fillPaint.shader = null
                } else {
                    fillPaint.color = fillCol.toArgbWithAlpha(alpha)
                    canvas.drawText(displayText, 0f, baseOffsetY, fillPaint)
                    if (spec.wear > 0.25f) {
                        // Richer worn-print chip distress (deterministic ink/paper flecks).
                        shapePaint.color = if (opts.groundsMode == NfGroundsMode.APP_BG || !ground.isLight) {
                            AndroidColor.argb(68, 8, 6, 10)
                        } else {
                            AndroidColor.argb(64, 244, 236, 224)
                        }
                        for (s in 0 until 14) {
                            val sxp = (hash2(s + index * 7, 13) - 0.5f) * lw.width * 0.88f
                            val syp = (hash2(s + index * 7, 29) - 0.5f) * lw.fontSize * 0.68f
                            canvas.drawCircle(sxp, syp, 1.4f + hash2(s, 3) * 3.4f, shapePaint)
                        }
                    }
                }
            }
        }
        fillPaint.shader = null
        fillPaint.maskFilter = null
        fillPaint.clearShadowLayer()
        fillPaint.textSkewX = 0f
        canvas.restore()
    }

    companion object {
        private val UPCOMING_VISIBLE_KEYS = setOf("karaoke", "highlighter", "stack", "glass", "typewriter", "captions", "texts")
        private val NO_SHADOW_KEYS = setOf("story", "label", "texts", "captions", "collage", "flap", "sticker")
    }
}
