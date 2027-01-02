/*
 * Based on NetherFlow by Volodya.rua - https://github.com/volodya-rua/NetherFlow
 * GNU GPL v3 only, with additional terms (credit, name and logo): see NOTICE.
 */
package com.lastwave.app.ui.player.netherlyrics

import android.graphics.Bitmap
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import coil.imageLoader
import coil.request.ImageRequest
import com.lastwave.app.data.lyrics.LyricLine
import com.lastwave.app.playback.edgelight.NetherFlowAudioEngine
import com.lastwave.app.ui.player.LocalCanvasMotionSource
import com.lastwave.app.ui.player.LocalPlayerForeground
import com.lastwave.app.ui.player.LyricsStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Unified Compose stage rendering all 26 NetherFlow Lyrics Animations (including faithful
 * `Soul` 12-row light pour, `Echo` 3-mode + split script + break heart, `Glitch` 3-row stack,
 * `Smear` 16-step directional streak, `Stretch` flush 3D block), all 59 Extreme kinetic looks
 * (`Mixed` + Theme FX), optional reactive AGSL/Canvas shader backdrops (off by default so
 * LastWave's blurred/fluid backdrop shines cleanly), music-video passthrough, and 3D Fluent Emojis.
 */
@Composable
internal fun NetherLyricsHost(
    lines: List<LyricLine>,
    style: LyricsStyle,
    currentPositionMs: () -> Long,
    isPlaying: Boolean,
    onSeek: (Long) -> Unit,
    onLongClickLine: ((Int) -> Unit)? = null,
    subLines: List<String?>? = null,
    artworkUrl: String? = null,
    modifier: Modifier = Modifier,
    options: NetherLyricsOptions = LocalNetherLyricsOptions.current,
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val foreground = LocalPlayerForeground.current
    val primary = MaterialTheme.colorScheme.primary
    val secondary = remember(primary) {
        Color(NetherFlowAudioEngine.harmonizeSecondaryArgb(primary.toArgb(), isLightSurface = false))
    }
    val hasMotionVideo = LocalCanvasMotionSource.current != null

    val shaderA = when (options.colorMode) {
        NfColorMode.CUSTOM -> Color(options.customPrimaryArgb)
        NfColorMode.WHITE -> Color.White
        else -> primary
    }
    val shaderB = when (options.colorMode) {
        NfColorMode.CUSTOM -> Color(options.customSecondaryArgb)
        NfColorMode.WHITE -> secondary
        else -> secondary
    }

    // Lazily warm up Fluent Emoji index.json off the main thread.
    LaunchedEffect(Unit) {
        NetherEmojiEngine.warmUpIndex(context)
    }

    // Recompute `nfLines` once `index.json` finishes loading so ALL 1,000+ index emoji words activate!
    val emojiIndexVer by NetherEmojiEngine.indexLoadedVersion
    val nfLines = remember(lines, subLines, emojiIndexVer) {
        buildNetherLines(lines, subLines)
    }

    // Pre-decode upcoming emoji WebP bitmaps for the active song window.
    LaunchedEffect(nfLines) {
        nfLines.take(24).forEach { NetherEmojiEngine.prewarmLine(context, it) }
    }

    val beatState = rememberNetherAudioBeat(active = true, isPlaying = isPlaying, sourceKey = style)
    val extremeRenderer = remember { NetherExtremeRenderer() }
    val animEasyRenderer = remember { NetherAnimEasySpecial() }
    val animShapesRenderer = remember { NetherAnimShapes() }
    val shaderBackdrop = remember { NetherShaderBackdrop() }
    val playerTypeface = remember { Typeface.create(Typeface.DEFAULT, Typeface.BOLD) }

    // Load artwork bitmap for `coverfill` look only when needed.
    var coverBitmap by remember(artworkUrl) { mutableStateOf<Bitmap?>(null) }
    val needsCover = style == LyricsStyle.NF_EXT_COVERFILL || style == LyricsStyle.NF_EXT_MIXED
    LaunchedEffect(artworkUrl, needsCover) {
        if (!needsCover || artworkUrl.isNullOrBlank()) return@LaunchedEffect
        coverBitmap = withContext(Dispatchers.IO) {
            runCatching {
                val req = ImageRequest.Builder(context)
                    .data(artworkUrl)
                    .allowHardware(false)
                    .size(512)
                    .build()
                val res = context.imageLoader.execute(req)
                (res.drawable as? BitmapDrawable)?.bitmap
            }.getOrNull()
        }
    }

    val gestureModifier = modifier
        .fillMaxSize()
        .pointerInput(nfLines, onSeek, onLongClickLine) {
            detectTapGestures(
                onTap = { offset ->
                    val curIdx = findActiveNfLineIndex(nfLines, currentPositionMs()).coerceAtLeast(0)
                    when {
                        offset.x < size.width * 0.25f -> {
                            val prev = nfLines.getOrNull((curIdx - 1).coerceAtLeast(0))
                            if (prev != null) onSeek(prev.startMs)
                        }
                        offset.x > size.width * 0.75f -> {
                            val next = nfLines.getOrNull((curIdx + 1).coerceAtMost(nfLines.lastIndex))
                            if (next != null) onSeek(next.startMs)
                        }
                        else -> Unit
                    }
                },
                onLongPress = {
                    if (onLongClickLine != null && nfLines.isNotEmpty()) {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        val curIdx = findActiveNfLineIndex(nfLines, currentPositionMs()).coerceAtLeast(0)
                        onLongClickLine(nfLines[curIdx].sourceIndex)
                    }
                },
            )
        }

    Box(modifier = gestureModifier) {
        // Soft edge vignette keeps the center clear so LastWave's blurred/fluid artwork stays airy.
        val effectiveScrim = when {
            options.groundsMode == NfGroundsMode.LOOK_OWN -> 0f
            hasMotionVideo && options.showMusicVideoBg -> (options.scrimDarkening * 0.55f).coerceIn(0f, 0.45f)
            else -> options.scrimDarkening.coerceIn(0f, 0.80f)
        }
        val vignetteBrush = remember(effectiveScrim) {
            if (effectiveScrim <= 0.01f) null
            else Brush.verticalGradient(
                0.0f to Color.Black.copy(alpha = effectiveScrim),
                0.28f to Color.Black.copy(alpha = effectiveScrim * 0.28f),
                0.70f to Color.Black.copy(alpha = effectiveScrim * 0.28f),
                1.0f to Color.Black.copy(alpha = (effectiveScrim * 1.15f).coerceAtMost(0.75f)),
            )
        }
        if (vignetteBrush != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(vignetteBrush),
            )
        }

        Canvas(modifier = Modifier.fillMaxSize()) {
            // Read draw-scope-only invalidation states so shaders, floating emojis & newly decoded WebPs always repaint!
            val _frame = beatState.frameTick.longValue
            val _emojiDecoded = NetherEmojiEngine.decodedVersion.value
            val posMs = currentPositionMs()
            val nowMs = beatState.timeSec * 1000.0
            val kick = beatState.kick
            val w = size.width
            val h = size.height
            drawIntoCanvas { canvas ->
                val native = canvas.nativeCanvas

                // Optional reactive AGSL/Canvas shader backdrop when enabled (off by default to keep LastWave's backdrop pure).
                if (options.groundsMode == NfGroundsMode.APP_BG && options.shaderBackdrop != NfShaderBackdrop.OFF) {
                    val lookKeyForBg = if (style == LyricsStyle.NF_EXT_MIXED && extremeRenderer.lastResolvedLookKey.isNotEmpty()) {
                        extremeRenderer.lastResolvedLookKey
                    } else style.nfKey
                    val scene = shaderBackdrop.resolveEffective(options.shaderBackdrop, lookKeyForBg, style.isExtreme)
                    val bgIntensity = if (hasMotionVideo && options.showMusicVideoBg) 0.28f else 0.45f
                    shaderBackdrop.render(
                        canvas = native,
                        width = w,
                        height = h,
                        scene = scene,
                        timeSec = beatState.timeSec.toFloat(),
                        kick = kick * options.kickIntensity,
                        bass = beatState.bass,
                        energy = beatState.energy,
                        colorA = shaderA,
                        colorB = shaderB,
                        intensity = bgIntensity,
                    )
                }

                if (style.isExtreme) {
                    extremeRenderer.render(
                        canvas = native,
                        context = context,
                        width = w,
                        height = h,
                        lines = nfLines,
                        posMs = posMs,
                        nowMs = nowMs,
                        kickRaw = kick,
                        selectedLookKey = style.nfKey,
                        opts = options,
                        primaryColor = primary,
                        secondaryColor = secondary,
                        foregroundColor = foreground,
                        coverBitmap = coverBitmap,
                        playerTypeface = playerTypeface,
                    )
                } else if (style.isNetherAnim) {
                    val activeIdx = findActiveNfLineIndex(nfLines, posMs).coerceAtLeast(0)
                    val handledEasy = animEasyRenderer.render(
                        canvas = native,
                        context = context,
                        key = style.nfKey,
                        width = w,
                        height = h,
                        lines = nfLines,
                        activeIdx = activeIdx,
                        posMs = posMs,
                        nowMs = nowMs,
                        kick = kick * options.kickIntensity,
                        opts = options,
                        primary = primary,
                        secondary = secondary,
                        foreground = foreground,
                        playerTypeface = playerTypeface,
                    )
                    if (!handledEasy) {
                        animShapesRenderer.render(
                            canvas = native,
                            context = context,
                            key = style.nfKey,
                            width = w,
                            height = h,
                            lines = nfLines,
                            activeIdx = activeIdx,
                            posMs = posMs,
                            nowMs = nowMs,
                            kick = kick * options.kickIntensity,
                            opts = options,
                            primary = primary,
                            secondary = secondary,
                            foreground = foreground,
                            playerTypeface = playerTypeface,
                        )
                    }
                }
            }
        }
    }
}
