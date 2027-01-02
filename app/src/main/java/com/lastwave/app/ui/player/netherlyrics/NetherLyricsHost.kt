/*
 * Based on NetherFlow by Volodya.rua - https://github.com/volodya-rua/NetherFlow
 * GNU GPL v3 only, with additional terms (credit, name and logo): see NOTICE.
 */
package com.lastwave.app.ui.player.netherlyrics

import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.imageLoader
import coil.request.ImageRequest
import com.lastwave.app.data.lyrics.LyricLine
import com.lastwave.app.playback.edgelight.NetherFlowAudioEngine
import com.lastwave.app.ui.common.ExpressiveMotion
import com.lastwave.app.ui.player.LocalCanvasMotionSource
import com.lastwave.app.ui.player.LocalPlayerForeground
import com.lastwave.app.ui.player.LyricsStyle
import com.lastwave.app.ui.player.hasNonLatinScript
import com.lastwave.app.ui.player.lyricsFadingEdge
import com.lastwave.app.ui.theme.LocalAppFont
import com.lastwave.app.ui.theme.LocalUseBoldFont
import com.lastwave.app.ui.theme.liquidGlassContainerColor
import com.lastwave.app.ui.theme.lyricsLeadFontFamily
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.abs

/**
 * Unified Compose stage rendering all unique NetherFlow kinetic styles, optional reactive
 * AGSL/Canvas shader backdrops (off by default), music-video passthrough, and 3D Fluent Emojis
 * natively on top of LastWave's pure blurred/fluid backdrop (no default black scrim layer!).
 *
 * Full native LastWave interactions:
 * - Vertical drag/swipe anywhere or single tap center → interactive scrollable line browser
 * - Double tap center → play/pause with tactile ripple feedback
 * - Tap left/right edge → jump previous/next line with directional chevron pulse & haptics
 * - Long press anywhere → LastWave quote/lyrics share card
 */
@Composable
internal fun NetherLyricsHost(
    lines: List<LyricLine>,
    style: LyricsStyle,
    currentPositionMs: () -> Long,
    isPlaying: Boolean,
    onSeek: (Long) -> Unit,
    onLongClickLine: ((Int) -> Unit)? = null,
    onTogglePlayPause: (() -> Unit)? = null,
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

    LaunchedEffect(Unit) {
        NetherEmojiEngine.warmUpIndex(context)
    }

    val emojiIndexVer by NetherEmojiEngine.indexLoadedVersion
    val nfLines = remember(lines, subLines, emojiIndexVer) {
        buildNetherLines(lines, subLines)
    }

    LaunchedEffect(nfLines) {
        nfLines.take(24).forEach { NetherEmojiEngine.prewarmLine(context, it) }
    }

    val beatState = rememberNetherAudioBeat(active = true, isPlaying = isPlaying, sourceKey = style)
    val extremeRenderer = remember { NetherExtremeRenderer() }
    val animEasyRenderer = remember { NetherAnimEasySpecial() }
    val animShapesRenderer = remember { NetherAnimShapes() }
    val shaderBackdrop = remember { NetherShaderBackdrop() }
    val appFont = LocalAppFont.current
    val boldFont = LocalUseBoldFont.current
    val playerTypeface = remember(context, appFont, boldFont) {
        NetherFonts.resolvePlayerTypeface(context, appFont, boldFont)
    }
    val browseFontFamily = remember(appFont, boldFont) {
        lyricsLeadFontFamily(boldFont, appFont)
    }

    // Interactive native-LastWave controls state.
    var browseOpen by remember { mutableStateOf(false) }
    var interactionTick by remember { mutableIntStateOf(0) }
    var edgeFlashSide by remember { mutableIntStateOf(0) } // -1 left, +1 right
    var centerPulsePlaying by remember { mutableStateOf<Boolean?>(null) }

    LaunchedEffect(edgeFlashSide, interactionTick) {
        if (edgeFlashSide != 0) {
            delay(360L)
            edgeFlashSide = 0
        }
    }
    LaunchedEffect(centerPulsePlaying, interactionTick) {
        if (centerPulsePlaying != null) {
            delay(520L)
            centerPulsePlaying = null
        }
    }

    val activeLineIdx by remember(nfLines, currentPositionMs) {
        derivedStateOf { findActiveNfLineIndex(nfLines, currentPositionMs()).coerceAtLeast(0) }
    }

    val listState = rememberLazyListState()
    LaunchedEffect(browseOpen, interactionTick, listState.isScrollInProgress) {
        if (!browseOpen) return@LaunchedEffect
        if (listState.isScrollInProgress) return@LaunchedEffect
        delay(4_500L)
        browseOpen = false
    }
    LaunchedEffect(browseOpen) {
        if (browseOpen && nfLines.isNotEmpty()) {
            listState.animateScrollToItem((activeLineIdx - 2).coerceAtLeast(0))
        }
    }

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

    val stageAlpha by animateFloatAsState(
        targetValue = if (browseOpen) 0.14f else 1f,
        animationSpec = tween(260),
        label = "nfStageAlpha",
    )

    val gestureModifier = modifier
        .fillMaxSize()
        .pointerInput(nfLines, onSeek, onLongClickLine, onTogglePlayPause, browseOpen) {
            detectTapGestures(
                onTap = { offset ->
                    if (browseOpen || nfLines.isEmpty()) {
                        browseOpen = false
                        return@detectTapGestures
                    }
                    val curIdx = findActiveNfLineIndex(nfLines, currentPositionMs()).coerceAtLeast(0)
                    when {
                        offset.x < size.width * 0.28f -> {
                            val prev = nfLines.getOrNull((curIdx - 1).coerceAtLeast(0))
                            if (prev != null) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSeek(prev.startMs)
                                edgeFlashSide = -1
                                interactionTick++
                            }
                        }
                        offset.x > size.width * 0.72f -> {
                            val next = nfLines.getOrNull((curIdx + 1).coerceAtMost(nfLines.lastIndex))
                            if (next != null) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSeek(next.startMs)
                                edgeFlashSide = 1
                                interactionTick++
                            }
                        }
                        else -> {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            browseOpen = true
                            interactionTick++
                        }
                    }
                },
                onDoubleTap = { offset ->
                    if (onTogglePlayPause != null && offset.x in (size.width * 0.22f)..(size.width * 0.78f)) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        centerPulsePlaying = !isPlaying
                        interactionTick++
                        onTogglePlayPause()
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
        .pointerInput(nfLines) {
            var accumY = 0f
            detectVerticalDragGestures(
                onDragStart = { accumY = 0f },
                onVerticalDrag = { _, dragAmount ->
                    accumY += dragAmount
                    if (!browseOpen && nfLines.isNotEmpty() && abs(accumY) > 28f) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        browseOpen = true
                        interactionTick++
                    }
                },
            )
        }

    Box(modifier = gestureModifier) {
        // Optional user-controlled darkening vignette — defaults to 0f so LastWave's pure backdrop shines!
        val effectiveScrim = when {
            options.groundsMode == NfGroundsMode.LOOK_OWN -> 0f
            hasMotionVideo && options.showMusicVideoBg -> (options.scrimDarkening * 0.55f).coerceIn(0f, 0.45f)
            else -> options.scrimDarkening.coerceIn(0f, 0.80f)
        }
        val vignetteBrush = remember(effectiveScrim) {
            if (effectiveScrim <= 0.01f) null
            else Brush.verticalGradient(
                0.0f to Color.Black.copy(alpha = effectiveScrim),
                0.28f to Color.Black.copy(alpha = effectiveScrim * 0.25f),
                0.72f to Color.Black.copy(alpha = effectiveScrim * 0.25f),
                1.0f to Color.Black.copy(alpha = (effectiveScrim * 1.1f).coerceAtMost(0.75f)),
            )
        }
        if (vignetteBrush != null) {
            Box(Modifier.fillMaxSize().background(vignetteBrush))
        }

        // Main live kinetic lyrics canvas.
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = stageAlpha },
        ) {
            val _frame = beatState.frameTick.longValue
            val _emojiDecoded = NetherEmojiEngine.decodedVersion.value
            val posMs = currentPositionMs()
            val visualPosMs = posMs + LYRIC_PRECUE_LEAD_MS
            val nowMs = beatState.timeSec * 1000.0
            val kick = beatState.kick
            val w = size.width
            val h = size.height
            drawIntoCanvas { canvas ->
                val native = canvas.nativeCanvas

                if (options.groundsMode == NfGroundsMode.APP_BG && options.shaderBackdrop != NfShaderBackdrop.OFF) {
                    val lookKeyForBg = if (style == LyricsStyle.NF_EXT_MIXED && extremeRenderer.lastResolvedLookKey.isNotEmpty()) {
                        extremeRenderer.lastResolvedLookKey
                    } else style.nfKey
                    val scene = shaderBackdrop.resolveEffective(options.shaderBackdrop, lookKeyForBg, style.isExtreme)
                    val bgIntensity = if (hasMotionVideo && options.showMusicVideoBg) 0.26f else 0.42f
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
                        posMs = visualPosMs,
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
                    val activeIdx = findActiveNfLineIndex(nfLines, visualPosMs).coerceAtLeast(0)
                    val handledEasy = animEasyRenderer.render(
                        canvas = native,
                        context = context,
                        key = style.nfKey,
                        width = w,
                        height = h,
                        lines = nfLines,
                        activeIdx = activeIdx,
                        posMs = visualPosMs,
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
                            posMs = visualPosMs,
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

        // Tactile directional edge chevron feedback when tapping left/right to skip lines.
        AnimatedVisibility(
            visible = edgeFlashSide == -1,
            enter = fadeIn(tween(90)) + scaleIn(initialScale = 0.8f),
            exit = fadeOut(tween(240)),
            modifier = Modifier
                .align(Alignment.CenterStart)
                .padding(start = 18.dp),
        ) {
            Surface(shape = CircleShape, color = shaderA.copy(alpha = 0.24f)) {
                Icon(
                    imageVector = Icons.Rounded.ChevronLeft,
                    contentDescription = "Previous line",
                    tint = foreground,
                    modifier = Modifier.padding(10.dp).size(26.dp),
                )
            }
        }
        AnimatedVisibility(
            visible = edgeFlashSide == 1,
            enter = fadeIn(tween(90)) + scaleIn(initialScale = 0.8f),
            exit = fadeOut(tween(240)),
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 18.dp),
        ) {
            Surface(shape = CircleShape, color = shaderA.copy(alpha = 0.24f)) {
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = "Next line",
                    tint = foreground,
                    modifier = Modifier.padding(10.dp).size(26.dp),
                )
            }
        }

        // Transient Play/Pause pulse ripple on double-tap center.
        AnimatedVisibility(
            visible = centerPulsePlaying != null,
            enter = fadeIn(tween(110)) + scaleIn(initialScale = 0.72f),
            exit = fadeOut(tween(280)) + scaleOut(targetScale = 1.15f),
            modifier = Modifier.align(Alignment.Center),
        ) {
            Surface(
                shape = CircleShape,
                color = shaderA.copy(alpha = 0.30f),
            ) {
                Icon(
                    imageVector = if (centerPulsePlaying == true) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                    contentDescription = null,
                    tint = foreground,
                    modifier = Modifier.padding(18.dp).size(38.dp),
                )
            }
        }

        // Native LastWave interactive line browser (triggered by tap center or vertical swipe).
        AnimatedVisibility(
            visible = browseOpen && nfLines.isNotEmpty(),
            enter = fadeIn(ExpressiveMotion.effectsDefault()) + scaleIn(initialScale = 0.96f),
            exit = fadeOut(ExpressiveMotion.effectsFast()) + scaleOut(targetScale = 0.96f),
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) { browseOpen = false },
            ) {
                val blurDist2 = remember {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) BlurEffect(1.6f, 1.6f) else null
                }
                val blurDist3 = remember {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) BlurEffect(3.0f, 3.0f) else null
                }
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(horizontal = 24.dp, vertical = 88.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                    modifier = Modifier
                        .fillMaxSize()
                        .lyricsFadingEdge(topFadeDp = 36.dp, bottomFadeDp = 104.dp),
                ) {
                    itemsIndexed(nfLines, key = { idx, it -> "${it.sourceIndex}_$idx" }) { idx, ln ->
                        val isAct = idx == activeLineIdx
                        val dist = abs(idx - activeLineIdx)
                        val rowAlpha = when {
                            isAct -> 1f
                            dist == 1 -> 0.64f
                            dist == 2 -> 0.44f
                            else -> 0.30f
                        }
                        val rowScale = when {
                            isAct -> 1.02f
                            dist == 1 -> 0.96f
                            else -> 0.92f
                        }
                        val rowEffect = when {
                            isAct || dist <= 1 -> null
                            dist == 2 -> blurDist2
                            else -> blurDist3
                        }
                        val rowFontSize = if (isAct) 24.sp else 21.sp
                        val rowFont = if (ln.text.hasNonLatinScript()) androidx.compose.ui.text.font.FontFamily.Default else browseFontFamily
                        Text(
                            text = ln.text,
                            style = MaterialTheme.typography.headlineSmall.copy(
                                fontFamily = rowFont,
                                fontWeight = if (isAct) FontWeight.Bold else FontWeight.SemiBold,
                                fontSize = rowFontSize,
                                lineHeight = (rowFontSize.value * 1.34f).sp,
                                letterSpacing = if (ln.text.hasNonLatinScript()) 0.sp else (-0.014f * rowFontSize.value).sp,
                            ),
                            color = if (isAct) foreground else foreground.copy(alpha = 0.92f),
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .graphicsLayer {
                                    alpha = rowAlpha
                                    scaleX = rowScale
                                    scaleY = rowScale
                                    renderEffect = rowEffect
                                }
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onSeek(ln.startMs)
                                    browseOpen = false
                                }
                                .padding(vertical = 4.dp),
                        )
                    }
                }
                // Compact floating return-to-live chip using LastWave's expressive glass pill language.
                Surface(
                    onClick = { browseOpen = false },
                    shape = CircleShape,
                    color = liquidGlassContainerColor(shaderA.copy(alpha = 0.22f)),
                    contentColor = foreground,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 14.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(15.dp))
                        Text(
                            text = "Back to live",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }
    }
}
