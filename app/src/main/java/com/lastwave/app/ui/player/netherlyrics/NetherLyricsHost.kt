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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.ui.text.font.FontStyle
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
import com.lastwave.app.ui.player.LocalCanvasMotionSource
import com.lastwave.app.ui.player.LocalPlayerForeground
import com.lastwave.app.ui.player.LyricsStyle
import com.lastwave.app.ui.player.LyricsStyleCategory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Unified Compose stage rendering all 26 NetherFlow Lyrics Animations (including faithful
 * `Soul` 12-row light pour, `Echo` 3-mode + split script + break heart, `Glitch` 3-row stack,
 * `Smear` 16-step directional streak, `Stretch` flush 3D block), all 59 Extreme kinetic looks
 * (`Mixed` + Theme FX), reactive AGSL/Canvas shader backdrops, LastWave music-video backdrop
 * passthrough, 3D Fluent Emojis across EVERY style, backing vocals, and translations.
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
        // Subtle backdrop darkening scrim (dialed lighter when music video shows through).
        val effectiveScrim = when {
            options.groundsMode == NfGroundsMode.LOOK_OWN -> 0f
            hasMotionVideo && options.showMusicVideoBg -> (options.scrimDarkening * 0.55f).coerceIn(0f, 0.50f)
            else -> options.scrimDarkening.coerceIn(0f, 0.80f)
        }
        if (effectiveScrim > 0.01f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = effectiveScrim)),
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

                // Reactive AGSL/Canvas shader backdrop when using LastWave's backdrop (never hides `LOOK_OWN` paper/blood/lime!).
                if (options.groundsMode == NfGroundsMode.APP_BG && options.shaderBackdrop != NfShaderBackdrop.OFF) {
                    val lookKeyForBg = if (style == LyricsStyle.NF_EXT_MIXED && extremeRenderer.lastResolvedLookKey.isNotEmpty()) {
                        extremeRenderer.lastResolvedLookKey
                    } else style.nfKey
                    val scene = shaderBackdrop.resolveEffective(options.shaderBackdrop, lookKeyForBg, style.isExtreme)
                    val bgIntensity = if (hasMotionVideo && options.showMusicVideoBg) 0.42f else 0.72f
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

        // Optional quiet pinned caption bar (+ timed backing vocals & translation line!).
        val needsCaption = style.isExtreme ||
            style.category == LyricsStyleCategory.NF_3D ||
            style.category == LyricsStyleCategory.NF_2D ||
            style.nfKey in CAPTION_EASY_KEYS
        if (nfLines.isNotEmpty()) {
            UnderLineOverlay(
                lines = nfLines,
                currentPositionMs = currentPositionMs,
                accentColor = shaderA,
                showLeadCaption = options.showReadableCaption && needsCaption,
                showBackingVocals = options.showBackingVocals,
                showTranslation = options.showTranslationLine,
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
 * active `(lineIdx, wordIdx, backingIdx)` changes (~2–3×/sec), keeping the 60fps stage jank-free.
 */
@Composable
private fun UnderLineOverlay(
    lines: List<NfLine>,
    currentPositionMs: () -> Long,
    accentColor: Color,
    showLeadCaption: Boolean,
    showBackingVocals: Boolean,
    showTranslation: Boolean,
    modifier: Modifier = Modifier,
) {
    val activeTriple by remember(lines, currentPositionMs) {
        derivedStateOf {
            val pos = currentPositionMs()
            val li = findActiveNfLineIndex(lines, pos)
            val line = lines.getOrNull(li)
            val wi = line?.activeWordIndex(pos) ?: -1
            val bi = line?.activeBackingWordIndex(pos) ?: -1
            Triple(li, wi, bi)
        }
    }
    val line = lines.getOrNull(activeTriple.first) ?: return
    val wordIdx = activeTriple.second
    val backIdx = activeTriple.third
    val hasBacking = showBackingVocals && line.backingWords.isNotEmpty()
    val hasTranslation = showTranslation && !line.translation.isNullOrBlank()
    if (!showLeadCaption && !hasBacking && !hasTranslation) return

    val pillShape = remember { RoundedCornerShape(16.dp) }
    Column(
        modifier = modifier
            .background(Color.Black.copy(alpha = 0.44f), pillShape)
            .border(1.dp, Color.White.copy(alpha = 0.14f), pillShape)
            .padding(horizontal = 16.dp, vertical = 9.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (showLeadCaption) {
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
            Text(
                text = annotated,
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp, lineHeight = 19.sp),
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (hasBacking) {
            val backText = remember(line, backIdx, accentColor) {
                buildAnnotatedString {
                    line.backingWords.forEachIndexed { idx, w ->
                        if (idx > 0) append(' ')
                        val color = when {
                            idx == backIdx -> accentColor.copy(alpha = 0.95f)
                            idx < backIdx -> Color.White.copy(alpha = 0.78f)
                            else -> Color.White.copy(alpha = 0.42f)
                        }
                        withStyle(
                            SpanStyle(
                                color = color,
                                fontStyle = FontStyle.Italic,
                                fontWeight = if (idx == backIdx) FontWeight.SemiBold else FontWeight.Normal,
                            ),
                        ) {
                            append(w.text)
                        }
                    }
                }
            }
            Text(
                text = backText,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp, lineHeight = 16.sp),
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (hasTranslation) {
            Text(
                text = line.translation!!,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    color = Color.White.copy(alpha = 0.74f),
                ),
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
