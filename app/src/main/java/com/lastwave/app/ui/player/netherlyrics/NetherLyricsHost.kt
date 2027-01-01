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
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.imageLoader
import coil.request.ImageRequest
import com.lastwave.app.data.lyrics.LyricLine
import com.lastwave.app.playback.edgelight.NetherFlowAudioEngine
import com.lastwave.app.ui.player.LocalPlayerForeground
import com.lastwave.app.ui.player.LyricsStyle
import com.lastwave.app.ui.player.LyricsStyleCategory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Unified Compose stage that renders all 26 NetherFlow Lyrics Animations and all 59
 * Extreme kinetic looks (plus `Mixed`) with beat-synced audio reactivity, Microsoft 3D
 * Fluent Emojis, LastWave artwork palette integration, and tap/long-press gestures.
 */
@Composable
internal fun NetherLyricsHost(
    lines: List<LyricLine>,
    style: LyricsStyle,
    currentPositionMs: () -> Long,
    isPlaying: Boolean,
    onSeek: (Long) -> Unit,
    onLongClickLine: ((Int) -> Unit)? = null,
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

    // Lazily warm up Fluent Emoji index.json off the main thread.
    LaunchedEffect(Unit) {
        NetherEmojiEngine.warmUpIndex(context)
    }

    val nfLines = remember(lines) { buildNetherLines(lines) }
    val beatState = rememberNetherAudioBeat(active = true, isPlaying = isPlaying, sourceKey = style)
    val extremeRenderer = remember { NetherExtremeRenderer() }
    val animEasyRenderer = remember { NetherAnimEasySpecial() }
    val animShapesRenderer = remember { NetherAnimShapes() }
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
        // Subtle backdrop darkening scrim matching NetherFlow `Extreme darkening` for sharp contrast on bright covers.
        if (options.colorMode != NfColorMode.ORIGINAL && options.scrimDarkening > 0.01f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = options.scrimDarkening.coerceIn(0f, 0.80f))),
            )
        }
        Canvas(modifier = Modifier.fillMaxSize()) {
            val posMs = currentPositionMs()
            val nowMs = beatState.timeSec * 1000.0
            val kick = beatState.kick
            val w = size.width
            val h = size.height
            drawIntoCanvas { canvas ->
                val native = canvas.nativeCanvas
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
        // Optional quiet pinned caption bar so 2D/3D/Extreme lyrics are effortless to follow at a glance.
        val needsCaption = style.isExtreme ||
            style.category == LyricsStyleCategory.NF_3D ||
            style.category == LyricsStyleCategory.NF_2D ||
            style.nfKey in CAPTION_EASY_KEYS
        if (options.showReadableCaption && needsCaption && nfLines.isNotEmpty()) {
            ReadableLineCaption(
                lines = nfLines,
                currentPositionMs = currentPositionMs,
                accentColor = if (options.colorMode == NfColorMode.WHITE) Color.White else primary,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 14.dp),
            )
        }
    }
}

private val CAPTION_EASY_KEYS = setOf("wall", "echo", "smear", "glitch", "stretch", "lens")

/**
 * Isolated leaf composable driven by `derivedStateOf` so it ONLY recomposes when the
 * active `(lineIdx, wordIdx)` changes (~2–3×/sec), keeping the 60fps kinetic stage jank-free.
 */
@Composable
private fun ReadableLineCaption(
    lines: List<NfLine>,
    currentPositionMs: () -> Long,
    accentColor: Color,
    modifier: Modifier = Modifier,
) {
    val activePair by remember(lines, currentPositionMs) {
        derivedStateOf {
            val pos = currentPositionMs()
            val li = findActiveNfLineIndex(lines, pos)
            val wi = if (li in lines.indices) lines[li].activeWordIndex(pos) else -1
            li to wi
        }
    }
    val lineIdx = activePair.first
    val wordIdx = activePair.second
    val line = lines.getOrNull(lineIdx) ?: return
    val pillShape = remember { RoundedCornerShape(16.dp) }
    val annotated = remember(line, wordIdx, accentColor) {
        buildAnnotatedString {
            line.words.forEachIndexed { idx, w ->
                if (idx > 0) append(' ')
                val color = when {
                    idx == wordIdx -> accentColor
                    idx < wordIdx -> Color.White.copy(alpha = 0.92f)
                    else -> Color.White.copy(alpha = 0.52f)
                }
                withStyle(
                    SpanStyle(
                        color = color,
                        fontWeight = if (idx == wordIdx) FontWeight.Bold else FontWeight.Medium,
                    ),
                ) {
                    append(w.text)
                }
            }
        }
    }
    Box(
        modifier = modifier
            .background(Color.Black.copy(alpha = 0.44f), pillShape)
            .border(1.dp, Color.White.copy(alpha = 0.14f), pillShape)
            .padding(horizontal = 16.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = annotated,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontSize = 14.sp,
                lineHeight = 19.sp,
            ),
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
