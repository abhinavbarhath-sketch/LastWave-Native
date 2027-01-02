/*
 * Based on NetherFlow by Volodya.rua - https://github.com/volodya-rua/NetherFlow
 * GNU GPL v3 only, with additional terms (credit, name and logo): see NOTICE.
 * Uses Microsoft Fluent Emoji (3D, 256 px, MIT License).
 */
package com.lastwave.app.ui.player.netherlyrics

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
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
import kotlin.math.sin

/**
 * Matches lyric words & inline emojis to Microsoft Fluent 3D Emoji WebP assets
 * under `assets/fluent_emoji/`, decodes them asynchronously into a 64-slot LRU cache,
 * publishes Compose state bumps when `index.json` or any bitmap finishes loading
 * (eliminating the race condition!), and draws NetherFlow's spring-popped reaction.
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
    private var lastGlowSize = -1f
    private var lastGlowShader: RadialGradient? = null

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

    /** Looks up a word's Fluent Emoji code (curated EN/HI/PA table first, then index.json, then simple plural stem). */
    fun wordToCode(raw: String): String? {
        val sb = StringBuilder()
        for (ch in raw.lowercase(Locale.ROOT)) {
            if (ch.isLetter()) sb.append(ch)
        }
        val key = sb.toString()
        if (key.length < 2) return null
        NetherEmojiWords.TABLE[key]?.let { return it }
        indexWords?.get(key)?.let { return it }
        // Check singular stem for common plurals ("flames" -> "flame", "hearts" -> "heart").
        if (key.length > 4 && key.endsWith('s')) {
            val sing = key.dropLast(1)
            NetherEmojiWords.TABLE[sing]?.let { return it }
            indexWords?.get(sing)?.let { return it }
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

    /**
     * Draws a NetherFlow-style popping 3D Fluent Emoji reaction next to a sung word:
     * spring overshoot (`eBack`), squash/stretch wobble, gentle float bob, 3D-like tilt,
     * beat kick pulse, warm luminous back glow, and soft ground shadow.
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
        val a = (ageSec - 0.02f) / 0.42f
        if (a <= 0f || alpha <= 0.01f) return
        val pop = eBack(a)
        val sq = 1f + 0.28f * sin(a.coerceAtMost(1f) * PI.toFloat() * 2f) * (1f - c01(a))
        val beat = 1f + kick * 0.14f
        val bobY = sin(nowMs / 420.0 + index).toFloat() * sizePx * 0.055f
        val rzDeg = (sin(nowMs / 700.0 + index * 2.0).toFloat() * 0.12f + (1f - c01(a)) * 0.55f) * 57.2958f
        val ryScale = cos(sin(nowMs / 900.0 + index).toFloat() * 0.25f).coerceAtLeast(0.84f)
        val finalScale = (pop * beat).coerceAtLeast(0.01f)
        val sx = (finalScale / sq) * ryScale
        val sy = finalScale * sq
        val half = sizePx * 0.5f
        val fadeAlpha = (c01(a * 2.8f) * alpha).coerceIn(0f, 1f)

        canvas.save()
        canvas.translate(cx, cy + bobY)
        canvas.rotate(rzDeg)
        canvas.scale(sx, sy)

        // Soft warm luminous halo behind the 3D emoji so it pops cleanly on any ground.
        val glowR = half * 1.48f
        if (abs(lastGlowSize - glowR) > 2f || lastGlowShader == null) {
            lastGlowSize = glowR
            lastGlowShader = RadialGradient(
                0f, 0f, glowR.coerceAtLeast(1f),
                intArrayOf(AndroidColor.argb(170, 255, 248, 230), AndroidColor.argb(55, 255, 248, 230), AndroidColor.TRANSPARENT),
                floatArrayOf(0f, 0.52f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        glowPaint.shader = lastGlowShader
        glowPaint.alpha = (fadeAlpha * 195f).toInt().coerceIn(0, 255)
        canvas.drawCircle(0f, 0f, glowR, glowPaint)

        // Soft contact shadow offset downward.
        shadowPaint.color = AndroidColor.argb((fadeAlpha * 105f).toInt().coerceIn(0, 255), 0, 0, 0)
        canvas.drawCircle(sizePx * 0.06f, sizePx * 0.12f, half * 0.80f, shadowPaint)

        // Crisp 3D Fluent Emoji bitmap.
        drawPaint.alpha = (fadeAlpha * 255f).toInt().coerceIn(0, 255)
        dstRect.set(-half, -half, half, half)
        canvas.drawBitmap(bmp, null, dstRect, drawPaint)

        canvas.restore()
    }

    /**
     * Convenience helper for 2D/3D shapes and Easy styles: pops up to 2 active matching
     * 3D Fluent Emojis floating cleanly in the upper corner / flank without covering lyrics.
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
        val candidates = ArrayList<Pair<Int, NfWord>>(2)
        for (i in 0..activeW.coerceAtMost(line.words.lastIndex)) {
            val w = line.words[i]
            if (w.emojiCode != null) candidates.add(i to w)
        }
        if (candidates.isEmpty()) return
        val shown = candidates.takeLast(2)
        val size = (minOf(width, height) * 0.135f).coerceIn(48f, 118f)
        shown.forEachIndexed { slot, (wi, word) ->
            val code = word.emojiCode ?: return@forEachIndexed
            val age = ((posMs - word.startMs) / 1000f).coerceAtLeast(0f)
            val cx = if (shown.size == 1 || slot == 1) {
                width - size * 0.82f
            } else {
                size * 0.82f
            }
            val cy = if (slot == 0 && shown.size == 2) {
                height * 0.22f
            } else {
                height * 0.17f
            }
            drawReaction(canvas, context, code, cx, cy, size, age, nowMs, kick, wi)
        }
    }
}
