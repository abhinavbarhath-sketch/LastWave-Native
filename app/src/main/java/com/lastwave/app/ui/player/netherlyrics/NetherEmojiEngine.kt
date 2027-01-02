/*
 * Based on NetherFlow by Volodya.rua - https://github.com/volodya-rua/NetherFlow
 * GNU GPL v3 only, with additional terms (credit, name and logo): see NOTICE.
 * Uses Microsoft Fluent Emoji (3D, 256 px, MIT License).
 */
package com.lastwave.app.ui.player.netherlyrics

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Camera
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableIntStateOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.Collections
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

/**
 * Matches lyric words & inline emojis to Microsoft Fluent 3D Emoji WebP assets
 * under `assets/fluent_emoji/`, decodes them asynchronously into a 64-slot LRU cache,
 * publishes Compose state bumps when `index.json` or any bitmap finishes loading,
 * and renders NetherFlow-faithful spring-popped 3D word-anchored reactions with
 * 5-spot collision avoidance.
 */
internal object NetherEmojiEngine {
    private const val ASSET_DIR = "fluent_emoji"
    private const val MAX_CACHE_SLOTS = 64

    /** Looks that stay typographic only when `emojiOnAllStyles == false`. */
    val NO_EMOJI_KEYS: Set<String> = setOf(
        "stack", "flap", "decode", "typewriter", "highlighter",
        "glass", "cinema", "acid", "tactical", "killfeed",
    )

    private val mainHandler = Handler(Looper.getMainLooper())
    private val decodeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val bitmapCache = object : LruCache<String, Bitmap>(MAX_CACHE_SLOTS) {}
    private val inFlight: MutableSet<String> = Collections.newSetFromMap(ConcurrentHashMap())
    private val missingCodes: MutableSet<String> = Collections.newSetFromMap(ConcurrentHashMap())

    @Volatile
    private var indexWords: Map<String, String>? = null
    @Volatile
    private var availableCodes: Set<String>? = null
    @Volatile
    private var indexLoading = false

    private val _indexLoadedVersion = mutableIntStateOf(0)
    /** Increments on the main thread when `index.json` finishes loading so `nfLines` rebuilds. */
    val indexLoadedVersion: State<Int> get() = _indexLoadedVersion

    private val _decodedVersion = mutableIntStateOf(0)
    /** Increments on the main thread when any WebP finishes decoding so Canvas repaints even if paused. */
    val decodedVersion: State<Int> get() = _decodedVersion

    private val drawPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dstRect = RectF()
    private val camera = Camera()
    private val camMatrix = Matrix()
    private var lastGlowSize = -1f
    private var lastGlowShader: RadialGradient? = null

    /** Word placement input for collision-free, word-anchored 3D Fluent Emojis. */
    data class WordAnchor(
        val wordIndex: Int,
        val code: String,
        val startMs: Long,
        val rect: RectF,
        val isEndOfRow: Boolean,
    )

    private fun bumpIndexVersion() {
        mainHandler.post { _indexLoadedVersion.intValue = _indexLoadedVersion.intValue + 1 }
    }

    private fun bumpDecodedVersion() {
        mainHandler.post { _decodedVersion.intValue = _decodedVersion.intValue + 1 }
    }

    /** Converts an emoji grapheme sequence into its Fluent Emoji asset code (FE0F stripped). */
    fun toCode(emoji: String): String {
        val sb = StringBuilder()
        var i = 0
        while (i < emoji.length) {
            val cp = emoji.codePointAt(i)
            i += Character.charCount(cp)
            if (cp == 0xFE0F) continue
            if (sb.isNotEmpty()) sb.append('-')
            sb.append(cp.toString(16).lowercase(Locale.ROOT))
        }
        return sb.toString()
    }

    private fun isPictographic(cp: Int): Boolean = when (cp) {
        in 0x1F000..0x1FAFF,
        in 0x2600..0x27BF,
        in 0x2300..0x23FF,
        in 0x2B00..0x2BFF,
        in 0x2190..0x21FF,
        0x3030, 0x303D, 0x3297, 0x3299,
        0x00A9, 0x00AE, 0x203C, 0x2049,
        0x2122, 0x2139, 0x24C2,
        in 0x25AA..0x25FE,
        0x2934, 0x2935 -> true
        else -> false
    }

    /** Extracts the first inline emoji's asset code and returns the remaining word text. */
    fun splitEmoji(raw: String): Pair<String?, String> {
        val cps = ArrayList<Int>(raw.length)
        var idx = 0
        while (idx < raw.length) {
            val cp = raw.codePointAt(idx)
            cps.add(cp)
            idx += Character.charCount(cp)
        }
        var firstCode: String? = null
        val rest = StringBuilder()
        var i = 0
        while (i < cps.size) {
            val cp = cps[i]
            if (isPictographic(cp)) {
                val start = i
                i++
                while (i < cps.size && (cps[i] == 0xFE0F || (cps[i] == 0x200D && i + 1 < cps.size && isPictographic(cps[i + 1])))) {
                    i += if (cps[i] == 0x200D) 2 else 1
                }
                if (firstCode == null) {
                    val sb = StringBuilder()
                    for (j in start until i) {
                        val part = cps[j]
                        if (part == 0xFE0F) continue
                        if (sb.isNotEmpty()) sb.append('-')
                        sb.append(part.toString(16).lowercase(Locale.ROOT))
                    }
                    if (sb.isNotEmpty()) firstCode = sb.toString()
                }
            } else {
                if (cp != 0xFE0F) rest.appendCodePoint(cp)
                i++
            }
        }
        return firstCode to rest.toString()
    }

    /** Lazily loads `assets/fluent_emoji/index.json` once on IO thread and notifies Compose on completion. */
    fun warmUpIndex(context: Context) {
        if (indexWords != null || indexLoading) return
        indexLoading = true
        val appCtx = context.applicationContext
        decodeScope.launch {
            runCatching {
                val text = appCtx.assets.open("$ASSET_DIR/index.json").bufferedReader().use { it.readText() }
                val json = JSONObject(text)
                val wordsObj = json.optJSONObject("words")
                val map = HashMap<String, String>(wordsObj?.length() ?: 0)
                if (wordsObj != null) {
                    val keys = wordsObj.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        map[k.lowercase(Locale.ROOT)] = wordsObj.getString(k)
                    }
                }
                val codesArr = json.optJSONArray("codes")
                val codes = HashSet<String>(codesArr?.length() ?: 0)
                if (codesArr != null) {
                    for (i in 0 until codesArr.length()) {
                        codes.add(codesArr.getString(i))
                    }
                }
                indexWords = map
                availableCodes = codes
                bumpIndexVersion()
            }
            indexLoading = false
        }
    }

    private fun lookupExact(key: String): String? {
        if (key.length < 2) return null
        NetherEmojiWords.TABLE[key]?.let { return it }
        return indexWords?.get(key)
    }

    /**
     * Looks up a word's Fluent Emoji code: curated EN/HI/PA table first, then `index.json`,
     * then lyric-friendly suffix stems (`-ing`, `-in`, `-ed`, `-es`, `-s`, `-ies`, `-ly`, `-er`).
     */
    fun wordToCode(raw: String): String? {
        val sb = StringBuilder()
        for (ch in raw.lowercase(Locale.ROOT)) {
            if (ch.isLetter()) sb.append(ch)
        }
        val key = sb.toString()
        if (key.length < 2) return null
        lookupExact(key)?.let { return it }

        // Common English lyric inflections ("burnin'" -> "burn", "shinin" -> "shine", "cried" -> "cry").
        val stems = ArrayList<String>(8)
        if (key.length > 5 && key.endsWith("ing")) {
            val base = key.dropLast(3)
            stems.add(base)
            stems.add(base + "e")
            if (base.length >= 3 && base.last() == base[base.lastIndex - 1]) stems.add(base.dropLast(1))
        } else if (key.length > 4 && key.endsWith("in")) {
            val base = key.dropLast(2)
            stems.add(base)
            stems.add(base + "e")
            if (base.length >= 3 && base.last() == base[base.lastIndex - 1]) stems.add(base.dropLast(1))
        }
        if (key.length > 4 && key.endsWith("ied")) {
            stems.add(key.dropLast(3) + "y")
        } else if (key.length > 4 && key.endsWith("ed")) {
            val base = key.dropLast(2)
            stems.add(base)
            stems.add(base + "e")
            if (base.length >= 3 && base.last() == base[base.lastIndex - 1]) stems.add(base.dropLast(1))
        }
        if (key.length > 4 && key.endsWith("ies")) {
            stems.add(key.dropLast(3) + "y")
        } else if (key.length > 4 && key.endsWith("es")) {
            stems.add(key.dropLast(2))
            stems.add(key.dropLast(1))
        } else if (key.length > 3 && key.endsWith('s')) {
            stems.add(key.dropLast(1))
        }
        if (key.length > 5 && key.endsWith("ly")) {
            stems.add(key.dropLast(2))
        }
        if (key.length > 5 && key.endsWith("ers")) {
            stems.add(key.dropLast(3))
            stems.add(key.dropLast(2))
        } else if (key.length > 4 && key.endsWith("er")) {
            stems.add(key.dropLast(2))
            stems.add(key.dropLast(1))
        }
        for (stem in stems) {
            lookupExact(stem)?.let { return it }
        }
        return null
    }

    /** Resolves inline emoji OR word trigger to a Fluent Emoji code. */
    fun resolveForWord(raw: String): Pair<String?, String> {
        val (inline, clean) = splitEmoji(raw)
        val validInline = inline?.takeIf { hasAsset(it) }
        if (validInline != null) return validInline to clean
        val byWord = wordToCode(clean)?.takeIf { hasAsset(it) }
        return byWord to clean
    }

    /** Pre-warms bitmaps for every emoji in a line so reactions pop on the very first frame. */
    fun prewarmLine(context: Context, line: NfLine) {
        for (w in line.words) {
            val code = w.emojiCode ?: continue
            getBitmap(context, code)
        }
    }

    private fun hasAsset(code: String): Boolean {
        if (code in missingCodes) return false
        val codes = availableCodes
        return codes == null || code in codes || NetherEmojiWords.TABLE.containsValue(code)
    }

    /** Returns cached decoded bitmap or kicks off async IO decode. Zero main-thread disk IO. */
    fun getBitmap(context: Context, code: String): Bitmap? {
        if (code in missingCodes) return null
        bitmapCache.get(code)?.let { if (!it.isRecycled) return it }
        if (!inFlight.add(code)) return null
        val appCtx = context.applicationContext
        decodeScope.launch {
            try {
                val bmp = runCatching {
                    appCtx.assets.open("$ASSET_DIR/$code.webp").use { stream ->
                        BitmapFactory.decodeStream(stream)
                    }
                }.getOrNull()
                if (bmp != null) {
                    bitmapCache.put(code, bmp)
                    bumpDecodedVersion()
                } else {
                    missingCodes.add(code)
                }
            } finally {
                inFlight.remove(code)
            }
        }
        return null
    }

    /** NetherFlow damped spring (`easy.rs:228 pop_spring`): single crisp overshoot then settle. */
    fun popSpring(ageSec: Float): Float {
        if (ageSec <= 0f) return 0f
        if (ageSec >= 1.2f) return 1f
        val d = exp(-6.8f * ageSec)
        return (1f - d * (cos(13.5f * ageSec) + 0.50f * sin(13.5f * ageSec))).coerceIn(0f, 1.35f)
    }

    /**
     * NetherFlow 5-spot collision-free placement around a word box (`easy.rs:295-312`):
     * prefers top-right corner, then right flank, bottom-right, left flank, and top-left —
     * never covering sibling words or escaping the stage bounds.
     */
    internal fun pickClearSpot(
        wordBox: RectF,
        sizePx: Float,
        stageBounds: RectF,
        obstacles: List<RectF>,
        selfIndex: Int = -1,
    ): Pair<Float, Float>? {
        val half = sizePx * 0.5f
        val pad = sizePx * 0.08f
        val candidates = arrayOf(
            // (cx, cy, isCorner)
            Triple(wordBox.right - sizePx * 0.08f, wordBox.top - sizePx * 0.22f, true),
            Triple(wordBox.right + sizePx * 0.58f, wordBox.centerY(), false),
            Triple(wordBox.right - sizePx * 0.08f, wordBox.bottom + sizePx * 0.22f, true),
            Triple(wordBox.left - sizePx * 0.58f, wordBox.centerY(), false),
            Triple(wordBox.left + sizePx * 0.08f, wordBox.top - sizePx * 0.22f, true),
        )
        val probe = RectF()
        for ((rawX, rawY, isCorner) in candidates) {
            val cx = if (isCorner) {
                rawX.coerceIn(stageBounds.left + half + pad, stageBounds.right - half - pad)
            } else rawX
            val cy = rawY.coerceIn(stageBounds.top + half + pad, stageBounds.bottom - half - pad)
            probe.set(cx - half * 0.90f, cy - half * 0.90f, cx + half * 0.90f, cy + half * 0.90f)
            if (probe.left < stageBounds.left || probe.right > stageBounds.right ||
                probe.top < stageBounds.top || probe.bottom > stageBounds.bottom
            ) {
                continue
            }
            var hits = false
            for (j in obstacles.indices) {
                if (j == selfIndex) continue
                if (RectF.intersects(probe, obstacles[j])) {
                    hits = true
                    break
                }
            }
            if (!hits) return cx to cy
        }
        // Soft fallback above word center if row is extremely tight (clamped inside stage).
        val fx = wordBox.centerX().coerceIn(stageBounds.left + half + pad, stageBounds.right - half - pad)
        val fy = (wordBox.top - half - sizePx * 0.14f).coerceIn(stageBounds.top + half + pad, stageBounds.bottom - half - pad)
        return fx to fy
    }

    /**
     * Draws a NetherFlow-style popping 3D Fluent Emoji reaction next to a sung word:
     * damped spring pop (`popSpring`), squash/stretch wobble, gentle float bob,
     * true `Camera` 3D tilt (`rotateY` + `rotateZ`), beat kick pulse, crisp contact shadow,
     * and a subtle warm ambient rim glow (no milky white sticker disc!).
     */
    fun drawReaction(
        canvas: Canvas,
        context: Context,
        code: String,
        cx: Float,
        cy: Float,
        sizePx: Float,
        ageSec: Float,
        nowMs: Double,
        kick: Float,
        index: Int,
        alpha: Float = 1f,
    ) {
        val bmp = getBitmap(context, code) ?: return
        val a = ageSec - 0.02f
        if (a <= 0f || alpha <= 0.01f) return
        val normA = a / 0.45f
        val pop = popSpring(a)
        val sq = 1f + 0.24f * sin(normA.coerceAtMost(1f) * PI.toFloat() * 2f) * (1f - c01(normA))
        val beat = 1f + kick * 0.12f
        val bobY = sin(nowMs / 430.0 + index * 1.1).toFloat() * sizePx * 0.052f
        val rzDeg = (sin(nowMs / 740.0 + index * 2.0).toFloat() * 7.5f + (1f - c01(normA)) * 28f)
        val ryDeg = sin(nowMs / 920.0 + index * 1.7).toFloat() * 14f
        val rxDeg = cos(nowMs / 1100.0 + index * 0.8).toFloat() * 6f
        val finalScale = (pop * beat).coerceAtLeast(0.01f)
        val sx = finalScale / sq
        val sy = finalScale * sq
        val half = sizePx * 0.5f
        val fadeAlpha = (c01(normA * 3.2f) * alpha).coerceIn(0f, 1f)

        canvas.save()
        canvas.translate(cx, cy + bobY)
        // True subtle 3D perspective tilt via Camera (reused, zero allocations).
        camera.save()
        camera.rotateX(rxDeg)
        camera.rotateY(ryDeg)
        camera.getMatrix(camMatrix)
        camera.restore()
        canvas.concat(camMatrix)
        canvas.rotate(rzDeg)
        canvas.scale(sx, sy)

        // Subtle warm ambient rim glow (much cleaner than a milky opaque white circle).
        val glowR = half * 1.24f
        if (abs(lastGlowSize - glowR) > 2f || lastGlowShader == null) {
            lastGlowSize = glowR
            lastGlowShader = RadialGradient(
                0f, 0f, glowR.coerceAtLeast(1f),
                intArrayOf(
                    AndroidColor.argb(88, 255, 245, 224),
                    AndroidColor.argb(26, 255, 245, 224),
                    AndroidColor.TRANSPARENT,
                ),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        glowPaint.shader = lastGlowShader
        glowPaint.alpha = (fadeAlpha * 165f).toInt().coerceIn(0, 255)
        canvas.drawCircle(0f, 0f, glowR, glowPaint)

        // Crisp offset contact shadow grounding the 3D icon over bright or dark artwork.
        shadowPaint.color = AndroidColor.argb((fadeAlpha * 120f).toInt().coerceIn(0, 255), 0, 0, 0)
        canvas.drawCircle(sizePx * 0.055f, sizePx * 0.115f, half * 0.72f, shadowPaint)

        // Crisp 3D Fluent Emoji bitmap.
        drawPaint.alpha = (fadeAlpha * 255f).toInt().coerceIn(0, 255)
        dstRect.set(-half, -half, half, half)
        canvas.drawBitmap(bmp, null, dstRect, drawPaint)

        canvas.restore()
    }

    /**
     * Renders persistent, word-anchored 3D Fluent Emojis for every matched word that has
     * started on the current line — using NetherFlow's 5-spot collision avoidance so icons
     * stay docked cleanly beside their own words for the entire line without covering lyrics.
     */
    fun drawWordAnchoredReactions(
        canvas: Canvas,
        context: Context,
        anchors: List<WordAnchor>,
        posMs: Long,
        nowMs: Double,
        kick: Float,
        sizePx: Float,
        stageWidth: Float,
        stageHeight: Float,
        opts: NetherLyricsOptions,
        wordObstacles: List<RectF> = emptyList(),
        extraObstacles: List<RectF> = emptyList(),
        alpha: Float = 1f,
    ) {
        if (!opts.emojiEnabled || anchors.isEmpty() || alpha <= 0.01f) return
        val stage = RectF(10f, 10f, stageWidth - 10f, stageHeight - 10f)
        val baseObstacles = ArrayList<RectF>(wordObstacles.size + anchors.size + extraObstacles.size)
        if (wordObstacles.isNotEmpty()) {
            for (r in wordObstacles) {
                baseObstacles.add(RectF(r).apply { inset(-sizePx * 0.06f, -sizePx * 0.04f) })
            }
        } else {
            for (a in anchors) {
                baseObstacles.add(RectF(a.rect).apply { inset(-sizePx * 0.06f, -sizePx * 0.04f) })
            }
        }
        baseObstacles.addAll(extraObstacles)

        // Keep up to 3 persistent reactions per line so dense emoji lines never clutter.
        val activeAnchors = anchors.filter { posMs >= it.startMs }.takeLast(3)
        for (anchor in activeAnchors) {
            val age = ((posMs - anchor.startMs) / 1000f).coerceAtLeast(0f)
            val selfIdx = if (wordObstacles.isNotEmpty()) anchor.wordIndex else anchors.indexOf(anchor)
            val spot = pickClearSpot(
                wordBox = anchor.rect,
                sizePx = sizePx,
                stageBounds = stage,
                obstacles = baseObstacles,
                selfIndex = selfIdx,
            ) ?: continue
            drawReaction(
                canvas = canvas,
                context = context,
                code = anchor.code,
                cx = spot.first,
                cy = spot.second,
                sizePx = sizePx,
                ageSec = age,
                nowMs = nowMs,
                kick = kick,
                index = anchor.wordIndex,
                alpha = alpha,
            )
            // Reserve placed emoji footprint so later emojis on the same line never stack.
            baseObstacles.add(
                RectF(
                    spot.first - sizePx * 0.45f,
                    spot.second - sizePx * 0.45f,
                    spot.first + sizePx * 0.45f,
                    spot.second + sizePx * 0.45f,
                ),
            )
        }
    }

    /**
     * Orbital fallback for swirling 3D shapes (`globe`, `helix`, `dna`, `tornado`, `black_hole`,
     * `atom`, `orbit`, `tunnel`, `cube`, `ribbon`, `cylinder`, `spiral`): floats matched 3D
     * emojis along the focal shoulder arc near the center stage rather than pinned far in corners.
     */
    fun drawLineReactions(
        canvas: Canvas,
        context: Context,
        line: NfLine,
        posMs: Long,
        nowMs: Double,
        kick: Float,
        width: Float,
        height: Float,
        opts: NetherLyricsOptions,
    ) {
        if (!opts.emojiEnabled) return
        val activeW = line.activeWordIndex(posMs).coerceAtLeast(0)
        val candidates = ArrayList<Pair<Int, NfWord>>(3)
        for (i in 0..activeW.coerceAtMost(line.words.lastIndex)) {
            val w = line.words[i]
            if (w.emojiCode != null) candidates.add(i to w)
        }
        if (candidates.isEmpty()) return
        val shown = candidates.takeLast(2)
        val size = (minOf(width, height) * 0.145f).coerceIn(54f, 128f)
        val cxStage = width * 0.5f
        val cyStage = height * 0.48f
        val rx = minOf(width * 0.34f, size * 2.5f)
        val ry = minOf(height * 0.25f, size * 2.1f)
        shown.forEachIndexed { slot, (wi, word) ->
            val code = word.emojiCode ?: return@forEachIndexed
            val age = ((posMs - word.startMs) / 1000f).coerceAtLeast(0f)
            val ang = if (shown.size == 1) -0.95f else if (slot == 0) -2.2f else -0.82f
            val drift = sin(nowMs / 1600.0 + wi).toFloat() * 0.08f
            val cx = (cxStage + cos(ang + drift) * rx).coerceIn(size * 0.62f, width - size * 0.62f)
            val cy = (cyStage + sin(ang + drift) * ry).coerceIn(size * 0.68f, height - size * 0.68f)
            drawReaction(canvas, context, code, cx, cy, size, age, nowMs, kick, wi)
        }
    }
}
