package com.lastwave.app.ui.player.voxel

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationCompat
import com.lastwave.app.R
import com.lastwave.app.playback.rhythm.FluidRhythmEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Resolves the active [VoxelVerseTemplate] honoring rotation scope (pinned vs all)
 * and rotation trigger (interval vs track change).
 */
@Composable
fun rememberActiveVoxelVerseTemplate(state: VoxelStudioState): VoxelVerseTemplate {
    val pool = remember(state.rotationScope, state.pinnedVerseStyleIds) { state.rotationPool() }
    var rotationOffset by remember(pool, state.autoRotateVerseStyles, state.rotationTrigger) { mutableIntStateOf(0) }
    LaunchedEffect(pool, state.autoRotateVerseStyles, state.rotationTrigger, state.rotateIntervalSeconds) {
        if (!state.autoRotateVerseStyles || state.rotationTrigger != VoxelRotationTrigger.INTERVAL) {
            rotationOffset = 0
            return@LaunchedEffect
        }
        val intervalMs = state.rotateIntervalSeconds.coerceIn(5, 180) * 1000L
        while (true) {
            delay(intervalMs)
            rotationOffset = (rotationOffset + 1) % pool.size
        }
    }
    return if (state.autoRotateVerseStyles && state.rotationTrigger == VoxelRotationTrigger.INTERVAL) {
        val startIdx = pool.indexOf(state.verseTemplate).coerceAtLeast(0)
        pool[(startIdx + rotationOffset) % pool.size]
    } else {
        state.verseTemplate
    }
}

/**
 * Full VoxelVerse renderer supporting all 23 visual styles, word-level sweep
 * progress, typography customization, album glow, and palette sync.
 */
@Composable
fun VoxelVerseLyricCard(
    state: VoxelStudioState,
    previousLine: String,
    activeLine: String,
    nextLine: String,
    modifier: Modifier = Modifier,
    progressOverride: Float? = null,
    overrideTemplate: VoxelVerseTemplate? = null,
) {
    val template = overrideTemplate ?: rememberActiveVoxelVerseTemplate(state)
    val palette = state.effectivePalette()
    val typo = state.typography
    val accent = if (state.colorMode == VoxelColorMode.MANUAL || state.reactivity.shareColorsWithVerse) {
        palette.primaryColor
    } else {
        Color.White
    }
    val glow = if (state.colorMode == VoxelColorMode.MANUAL || state.reactivity.shareColorsWithVerse) {
        palette.glowColor
    } else {
        Color.White.copy(alpha = 0.85f)
    }
    val baseText = if (state.colorMode == VoxelColorMode.MANUAL) palette.textColor else Color.White
    val progress = (progressOverride ?: state.activeLineProgress).coerceIn(0f, 1f)
    val fontFamily = typo.fontFamily.toComposeFontFamily()
    val fontWeight = FontWeight(typo.fontWeightLevel.coerceIn(300, 900))
    val hAlign = when (typo.horizontalAlign) {
        VoxelHorizontalAlign.LEFT -> Alignment.Start
        VoxelHorizontalAlign.CENTER -> Alignment.CenterHorizontally
        VoxelHorizontalAlign.RIGHT -> Alignment.End
    }
    val textAlign = when (typo.horizontalAlign) {
        VoxelHorizontalAlign.LEFT -> TextAlign.Start
        VoxelHorizontalAlign.CENTER -> TextAlign.Center
        VoxelHorizontalAlign.RIGHT -> TextAlign.End
    }

    var motionTime by remember { mutableDoubleStateOf(0.0) }
    val motionEnabled = typo.motionIntensity > 0.01f && !state.reactivity.energySaver
    LaunchedEffect(motionEnabled, state.isPlaying) {
        if (!motionEnabled) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            val dtMs = (now - last) / 1_000_000L
            if (dtMs >= 24L) {
                last = now
                motionTime += (dtMs / 1000.0) * (if (state.isPlaying) 1.0 else 0.4)
            }
        }
    }
    val kickBounce = if (motionEnabled && state.isPlaying) {
        FluidRhythmEngine.kickPulse * 0.07f * typo.motionIntensity
    } else {
        0f
    }

    val scrimBg = Color.Black.copy(alpha = (typo.readabilityScrim * 0.65f).coerceIn(0f, 0.85f))

    Column(
        modifier = modifier
            .fillMaxWidth()
            .offset(x = typo.horizontalOffsetDp.dp, y = typo.verticalOffsetDp.dp)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalAlignment = hAlign,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // Optional ambient motif for Constellation & Iris
        if (template == VoxelVerseTemplate.CONSTELLATION) {
            ConstellationEyeMotif(
                accent = accent,
                glow = glow,
                time = motionTime,
                modifier = Modifier.size(34.dp),
            )
        }

        if (previousLine.isNotBlank() && template != VoxelVerseTemplate.MINIMAL_FLOAT) {
            Text(
                text = previousLine,
                color = baseText.copy(alpha = 0.44f),
                fontSize = (typo.fontSizeSp * 0.62f).sp,
                fontFamily = fontFamily,
                textAlign = textAlign,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        AnimatedContent(
            targetState = activeLine.ifBlank { "Waiting for synced lyrics…" },
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            label = "voxelVerseTemplateLine",
        ) { line ->
            val hasSyllables = progressOverride == null && state.activeWords.isNotEmpty()
            val words = remember(line, hasSyllables, state.activeWords) {
                if (hasSyllables) state.activeWords.map { it.text }
                else line.split(Regex("\\s+")).filter { it.isNotBlank() }
            }
            val activeWordIdx = if (hasSyllables) {
                state.activeWords.indexOfLast { state.livePositionMs >= it.timeMs }
                    .coerceIn(0, (words.size - 1).coerceAtLeast(0))
            } else {
                (progress * words.size).toInt().coerceIn(0, (words.size - 1).coerceAtLeast(0))
            }
            val highlightedText = buildAnnotatedString {
                words.forEachIndexed { idx, w ->
                    val spoken = idx <= activeWordIdx
                    withStyle(
                        SpanStyle(
                            color = if (spoken) baseText else baseText.copy(alpha = 0.42f),
                            background = if (template == VoxelVerseTemplate.HIGHLIGHTER && idx == activeWordIdx) {
                                glow.copy(alpha = 0.42f)
                            } else {
                                Color.Transparent
                            },
                        ),
                    ) {
                        append(w)
                    }
                    if (idx < words.lastIndex) append(' ')
                }
            }

            when (template) {
                VoxelVerseTemplate.HIGHLIGHTER -> Box(
                    Modifier
                        .background(scrimBg.copy(alpha = (typo.readabilityScrim * 0.55f)), RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = highlightedText,
                        fontFamily = fontFamily,
                        fontWeight = fontWeight,
                        fontSize = typo.fontSizeSp.sp,
                        textAlign = textAlign,
                        style = TextStyle(shadow = Shadow(glow.copy(alpha = 0.55f), Offset.Zero, 10f)),
                    )
                }

                VoxelVerseTemplate.STORYBOARD -> Box(
                    Modifier
                        .shadow(10.dp, RoundedCornerShape(6.dp), ambientColor = accent, spotColor = glow)
                        .background(Color.Black.copy(alpha = 0.55f + typo.readabilityScrim * 0.35f), RoundedCornerShape(6.dp))
                        .border(1.dp, accent.copy(alpha = 0.55f), RoundedCornerShape(6.dp))
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    Text(line, color = baseText, fontFamily = fontFamily, fontWeight = fontWeight, fontSize = typo.fontSizeSp.sp, letterSpacing = 0.6.sp, textAlign = textAlign)
                }

                VoxelVerseTemplate.TYPEWRITER -> {
                    val revealCount = (progress * line.length).roundToInt().coerceIn(0, line.length)
                    val cursor = if ((motionTime * 2.5).toInt() % 2 == 0) "▌" else " "
                    Box(Modifier.background(scrimBg, RoundedCornerShape(8.dp)).padding(horizontal = 12.dp, vertical = 6.dp)) {
                        Text(
                            text = line.take(revealCount) + cursor,
                            color = baseText,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = fontWeight,
                            fontSize = (typo.fontSizeSp * 0.92f).sp,
                            textAlign = textAlign,
                        )
                    }
                }

                VoxelVerseTemplate.MINIMAL_FLOAT -> Text(
                    text = highlightedText,
                    fontFamily = fontFamily,
                    fontWeight = fontWeight,
                    fontSize = typo.fontSizeSp.sp,
                    textAlign = textAlign,
                )

                VoxelVerseTemplate.FILMSTRIP -> Column(
                    modifier = Modifier
                        .background(Color.Black.copy(alpha = 0.72f), RoundedCornerShape(6.dp))
                        .border(1.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(6.dp))
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Row(Modifier.fillMaxWidth(0.9f), horizontalArrangement = Arrangement.SpaceBetween) {
                        repeat(8) { Box(Modifier.size(width = 8.dp, height = 4.dp).background(Color.White.copy(alpha = 0.35f), RoundedCornerShape(1.dp))) }
                    }
                    Text(line, color = baseText, fontFamily = fontFamily, fontWeight = fontWeight, fontSize = (typo.fontSizeSp * 0.92f).sp, textAlign = textAlign, modifier = Modifier.padding(vertical = 5.dp))
                    Row(Modifier.fillMaxWidth(0.9f), horizontalArrangement = Arrangement.SpaceBetween) {
                        repeat(8) { Box(Modifier.size(width = 8.dp, height = 4.dp).background(Color.White.copy(alpha = 0.35f), RoundedCornerShape(1.dp))) }
                    }
                }

                VoxelVerseTemplate.MONOLITH -> Box(
                    Modifier
                        .background(Brush.verticalGradient(listOf(accent.copy(alpha = 0.25f), Color.Black.copy(alpha = 0.78f))), RoundedCornerShape(4.dp))
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                ) {
                    Text(line.uppercase(), color = baseText, fontFamily = fontFamily, fontWeight = FontWeight.Black, fontSize = (typo.fontSizeSp * 1.12f).sp, letterSpacing = 1.2.sp, textAlign = textAlign)
                }

                VoxelVerseTemplate.ELASTIC_TYPE -> Text(
                    text = highlightedText,
                    fontFamily = fontFamily,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = typo.fontSizeSp.sp,
                    textAlign = textAlign,
                    modifier = Modifier.graphicsLayer {
                        val s = 1f + kickBounce + sin(motionTime * 3.0).toFloat() * 0.025f * typo.motionIntensity
                        scaleX = s
                        scaleY = s
                    },
                    style = TextStyle(shadow = Shadow(glow.copy(alpha = 0.75f), Offset.Zero, 16f)),
                )

                VoxelVerseTemplate.BOLD_CLUSTER -> Column(horizontalAlignment = hAlign, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    words.chunked(3).forEachIndexed { chunkIdx, chunk ->
                        Text(
                            text = chunk.joinToString(" ").uppercase(),
                            color = if (chunkIdx == activeWordIdx / 3) glow else baseText.copy(alpha = 0.72f),
                            fontFamily = fontFamily,
                            fontWeight = FontWeight.Black,
                            fontSize = (typo.fontSizeSp * if (chunkIdx == activeWordIdx / 3) 1.08f else 0.86f).sp,
                            textAlign = textAlign,
                        )
                    }
                }

                VoxelVerseTemplate.WAVE_RIBBON -> Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                    words.take(7).forEachIndexed { idx, w ->
                        val dy = sin(motionTime * 3.6 + idx * 0.75).toFloat() * 5f * typo.motionIntensity
                        Text(
                            text = w,
                            color = if (idx <= activeWordIdx) baseText else baseText.copy(alpha = 0.45f),
                            fontFamily = fontFamily,
                            fontWeight = fontWeight,
                            fontSize = (typo.fontSizeSp * 0.92f).sp,
                            modifier = Modifier.offset(y = dy.dp),
                        )
                    }
                }

                VoxelVerseTemplate.PULSE_BANNER -> Box(
                    Modifier
                        .fillMaxWidth()
                        .background(Brush.horizontalGradient(listOf(Color.Transparent, accent.copy(alpha = 0.42f + kickBounce * 2f), Color.Transparent)))
                        .padding(vertical = 8.dp, horizontal = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(line, color = baseText, fontFamily = fontFamily, fontWeight = fontWeight, fontSize = typo.fontSizeSp.sp, textAlign = TextAlign.Center)
                }

                VoxelVerseTemplate.ECHO_CHAMBER -> Box(contentAlignment = Alignment.Center) {
                    Text(line, color = accent.copy(alpha = 0.25f), fontFamily = fontFamily, fontWeight = fontWeight, fontSize = (typo.fontSizeSp * 1.18f).sp, textAlign = textAlign, modifier = Modifier.offset(y = (-6).dp))
                    Text(line, color = baseText, fontFamily = fontFamily, fontWeight = fontWeight, fontSize = typo.fontSizeSp.sp, textAlign = textAlign)
                }

                VoxelVerseTemplate.LAYERED_ECHO -> Box(contentAlignment = Alignment.Center) {
                    Text(line, color = Color(0xFFFF3B7F).copy(alpha = 0.65f), fontFamily = fontFamily, fontWeight = fontWeight, fontSize = typo.fontSizeSp.sp, textAlign = textAlign, modifier = Modifier.offset(x = (-2).dp, y = (-1).dp))
                    Text(line, color = Color(0xFF00E5FF).copy(alpha = 0.65f), fontFamily = fontFamily, fontWeight = fontWeight, fontSize = typo.fontSizeSp.sp, textAlign = textAlign, modifier = Modifier.offset(x = 2.dp, y = 1.dp))
                    Text(line, color = baseText, fontFamily = fontFamily, fontWeight = fontWeight, fontSize = typo.fontSizeSp.sp, textAlign = textAlign)
                }

                VoxelVerseTemplate.KINETIC_GRID -> Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    words.take(6).forEachIndexed { idx, w ->
                        Box(
                            Modifier
                                .background(if (idx == activeWordIdx) accent.copy(alpha = 0.55f) else Color.White.copy(alpha = 0.1f), RoundedCornerShape(6.dp))
                                .border(1.dp, if (idx == activeWordIdx) glow else Color.White.copy(alpha = 0.2f), RoundedCornerShape(6.dp))
                                .padding(horizontal = 7.dp, vertical = 4.dp),
                        ) {
                            Text(w, color = baseText, fontFamily = fontFamily, fontWeight = fontWeight, fontSize = (typo.fontSizeSp * 0.78f).sp)
                        }
                    }
                }

                VoxelVerseTemplate.SPLIT_HORIZON -> Column(horizontalAlignment = hAlign, verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(line, color = baseText, fontFamily = fontFamily, fontWeight = fontWeight, fontSize = typo.fontSizeSp.sp, textAlign = textAlign)
                    Box(Modifier.fillMaxWidth(0.75f).height(2.dp).background(Brush.horizontalGradient(listOf(Color.Transparent, glow, Color.Transparent))))
                }

                VoxelVerseTemplate.PRISM_STACK -> Box(
                    Modifier
                        .rotate(-1.8f)
                        .background(accent.copy(alpha = 0.22f), RoundedCornerShape(12.dp))
                        .border(1.dp, glow.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 14.dp, vertical = 7.dp),
                ) {
                    Text(line, color = baseText, fontFamily = fontFamily, fontWeight = fontWeight, fontSize = typo.fontSizeSp.sp, textAlign = textAlign, modifier = Modifier.rotate(1.8f))
                }

                VoxelVerseTemplate.GLASS_CAPTION -> Box(
                    Modifier
                        .background(Color.White.copy(alpha = 0.14f), RoundedCornerShape(999.dp))
                        .border(1.dp, Color.White.copy(alpha = 0.36f), RoundedCornerShape(999.dp))
                        .padding(horizontal = 18.dp, vertical = 8.dp),
                ) {
                    Text(line, color = baseText, fontFamily = fontFamily, fontWeight = fontWeight, fontSize = (typo.fontSizeSp * 0.94f).sp, textAlign = textAlign)
                }

                VoxelVerseTemplate.VINYL_SPIN -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .size(28.dp)
                            .rotate((motionTime * 90.0).toFloat())
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.8f))
                            .border(2.dp, accent, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(Modifier.size(8.dp).clip(CircleShape).background(glow))
                    }
                    Text(highlightedText, fontFamily = fontFamily, fontWeight = fontWeight, fontSize = typo.fontSizeSp.sp, textAlign = textAlign)
                }

                VoxelVerseTemplate.IRIS -> Box(
                    Modifier
                        .drawBehind {
                            drawCircle(
                                brush = Brush.radialGradient(listOf(accent.copy(alpha = 0.42f), Color.Transparent)),
                                radius = size.maxDimension * (0.48f + kickBounce * 1.4f),
                            )
                            drawCircle(color = glow.copy(alpha = 0.45f), radius = size.minDimension * 0.65f, style = Stroke(width = 2f))
                        }
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                ) {
                    Text(line, color = baseText, fontFamily = fontFamily, fontWeight = fontWeight, fontStyle = FontStyle.Italic, fontSize = (typo.fontSizeSp * 1.04f).sp, textAlign = textAlign, style = TextStyle(shadow = Shadow(glow.copy(alpha = 0.9f), Offset.Zero, 22f)))
                }

                VoxelVerseTemplate.CONSTELLATION -> Text(
                    text = line.uppercase(),
                    color = baseText,
                    fontFamily = fontFamily,
                    fontWeight = fontWeight,
                    fontSize = (typo.fontSizeSp * 0.88f).sp,
                    letterSpacing = 2.0.sp,
                    textAlign = textAlign,
                    style = TextStyle(shadow = Shadow(accent.copy(alpha = 0.95f), Offset.Zero, 20f)),
                )

                VoxelVerseTemplate.NEON_RIBBON -> Column(horizontalAlignment = hAlign, verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(line, color = baseText, fontFamily = fontFamily, fontWeight = fontWeight, fontSize = typo.fontSizeSp.sp, textAlign = textAlign)
                    Box(Modifier.fillMaxWidth(0.72f).height(3.dp).background(Color.White.copy(alpha = 0.16f), RoundedCornerShape(99.dp))) {
                        Box(Modifier.fillMaxWidth(progress.coerceAtLeast(0.08f)).height(3.dp).background(glow, RoundedCornerShape(99.dp)))
                    }
                }

                VoxelVerseTemplate.SPOTLIGHT -> Box(
                    Modifier
                        .drawBehind {
                            drawOval(
                                brush = Brush.radialGradient(listOf(glow.copy(alpha = 0.36f), Color.Transparent)),
                                topLeft = Offset(0f, -size.height * 0.3f),
                                size = Size(size.width, size.height * 1.6f),
                            )
                        }
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                ) {
                    Text(highlightedText, fontFamily = fontFamily, fontWeight = fontWeight, fontSize = typo.fontSizeSp.sp, textAlign = textAlign)
                }

                VoxelVerseTemplate.HORIZON_GLOW -> Box(
                    Modifier
                        .background(Brush.verticalGradient(listOf(Color.Transparent, accent.copy(alpha = 0.42f))), RoundedCornerShape(10.dp))
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                ) {
                    Text(line, color = baseText, fontFamily = fontFamily, fontWeight = fontWeight, fontSize = typo.fontSizeSp.sp, textAlign = textAlign)
                }

                VoxelVerseTemplate.AURORA_SCRIPT -> Text(
                    text = line,
                    fontFamily = FontFamily.Cursive,
                    fontWeight = FontWeight.Bold,
                    fontStyle = FontStyle.Italic,
                    fontSize = (typo.fontSizeSp * 1.18f).sp,
                    textAlign = textAlign,
                    color = baseText,
                    style = TextStyle(shadow = Shadow(palette.secondaryColor.copy(alpha = 0.9f), Offset(0f, 0f), 18f)),
                )
            }
        }

        if (nextLine.isNotBlank() && template != VoxelVerseTemplate.MINIMAL_FLOAT) {
            Text(
                text = nextLine,
                color = baseText.copy(alpha = 0.38f),
                fontSize = (typo.fontSizeSp * 0.62f).sp,
                fontFamily = fontFamily,
                textAlign = textAlign,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.alpha(0.9f),
            )
        }
    }
}

@Composable
private fun ConstellationEyeMotif(
    accent: Color,
    glow: Color,
    time: Double,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val cx = size.width * 0.5f
        val cy = size.height * 0.5f
        val r = size.minDimension * 0.44f
        // Orbiting stars
        for (i in 0 until 6) {
            val a = time * 0.9 + (i / 6.0) * PI * 2.0
            drawCircle(
                color = glow.copy(alpha = 0.85f),
                radius = 2f,
                center = Offset(cx + cos(a).toFloat() * r, cy + sin(a).toFloat() * r * 0.65f),
            )
        }
        // Celestial eye outline
        drawOval(
            color = accent.copy(alpha = 0.85f),
            topLeft = Offset(cx - r * 0.82f, cy - r * 0.42f),
            size = Size(r * 1.64f, r * 0.84f),
            style = Stroke(width = 2f),
        )
        drawCircle(
            color = glow,
            radius = r * 0.22f,
            center = Offset(cx + sin(time * 1.4).toFloat() * r * 0.12f, cy),
        )
    }
}

private fun VoxelFontFamily.toComposeFontFamily(): FontFamily = when (this) {
    VoxelFontFamily.SANS -> FontFamily.SansSerif
    VoxelFontFamily.SERIF -> FontFamily.Serif
    VoxelFontFamily.MONO -> FontFamily.Monospace
    VoxelFontFamily.CURSIVE -> FontFamily.Cursive
}

private fun VoxelFontFamily.toAndroidTypeface(weightLevel: Int): Typeface {
    val base = when (this) {
        VoxelFontFamily.SANS -> Typeface.SANS_SERIF
        VoxelFontFamily.SERIF -> Typeface.SERIF
        VoxelFontFamily.MONO -> Typeface.MONOSPACE
        VoxelFontFamily.CURSIVE -> Typeface.SERIF
    }
    val style = if (weightLevel >= 650) Typeface.BOLD else Typeface.NORMAL
    return Typeface.create(base, style)
}

/**
 * Draggable system floating lyrics overlay with tap-to-toggle compact control
 * strip (Prev Style, Next Style, Close), live typography & color-mode sync,
 * and Android 14+ `specialUse` foreground service compliance.
 */
class VoxelVerseFloatingService : Service() {

    private var windowManager: WindowManager? = null
    private var rootView: View? = null
    private var lyricTextView: TextView? = null
    private var metaTextView: TextView? = null
    private var controlsRow: LinearLayout? = null
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        VoxelStudioStore.init(this)
        if (!Settings.canDrawOverlays(this)) {
            VoxelStudioStore.setFloatingOverlayEnabled(false)
            stopSelf()
            return
        }
        startForegroundCompat()
        attachOverlay()
        VoxelStudioStore.setFloatingOverlayEnabled(true)

        serviceScope.launch {
            VoxelStudioStore.state.collectLatest { st ->
                val palette = st.effectivePalette()
                val typo = st.typography
                val scrimAlpha = (140 + typo.readabilityScrim * 105).toInt().coerceIn(80, 245)
                val bg = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(18).toFloat()
                    setColor(AndroidColor.argb(scrimAlpha, AndroidColor.red(palette.background), AndroidColor.green(palette.background), AndroidColor.blue(palette.background)))
                    val strokeColor = if (st.colorMode == VoxelColorMode.MANUAL || st.reactivity.shareColorsWithVerse) {
                        palette.primary
                    } else {
                        AndroidColor.argb(80, 255, 255, 255)
                    }
                    setStroke(dp(1), strokeColor)
                }
                rootView?.background = bg

                val gravity = when (typo.horizontalAlign) {
                    VoxelHorizontalAlign.LEFT -> Gravity.START
                    VoxelHorizontalAlign.CENTER -> Gravity.CENTER_HORIZONTAL
                    VoxelHorizontalAlign.RIGHT -> Gravity.END
                }
                lyricTextView?.apply {
                    text = st.activeLyricLine.ifBlank { st.trackTitle.ifBlank { "VoxelVerse Ready" } }
                    setTextColor(if (st.colorMode == VoxelColorMode.MANUAL) palette.text else AndroidColor.WHITE)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, typo.fontSizeSp.coerceIn(12f, 24f))
                    typeface = typo.fontFamily.toAndroidTypeface(typo.fontWeightLevel)
                    this.gravity = gravity
                    setShadowLayer(
                        if (st.reactivity.albumGlow) 14f else 0f,
                        0f,
                        0f,
                        if (st.colorMode == VoxelColorMode.MANUAL || st.reactivity.shareColorsWithVerse) palette.glow else AndroidColor.WHITE,
                    )
                }
                val subtitle = listOf(st.verseTemplate.displayName, st.trackArtist)
                    .filter { it.isNotBlank() }
                    .joinToString(" • ")
                metaTextView?.text = subtitle
                metaTextView?.gravity = gravity
            }
        }
    }

    override fun onDestroy() {
        serviceScope.cancel()
        runCatching { rootView?.let { windowManager?.removeView(it) } }
        rootView = null
        VoxelStudioStore.setFloatingOverlayEnabled(false)
        super.onDestroy()
    }

    private fun startForegroundCompat() {
        val channelId = "voxel_verse_overlay"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(
                NotificationChannel(channelId, "VoxelVerse Floating Lyrics", NotificationManager.IMPORTANCE_LOW),
            )
        }
        val notification: Notification = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("VoxelVerse Floating Lyrics")
            .setContentText("Tap overlay to switch styles or close")
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
        startForeground(NOTIFICATION_ID, notification)
    }

    @Suppress("DEPRECATION")
    private fun attachOverlay() {
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        windowManager = wm
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            WindowManager.LayoutParams.TYPE_PHONE
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = dp(96)
        }

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(18), dp(10), dp(18), dp(10))
        }
        val lyricTv = TextView(this).apply {
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            maxWidth = dp(290)
        }
        val metaTv = TextView(this).apply {
            setTextColor(AndroidColor.argb(175, 220, 220, 235))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }

        val ctrlRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            visibility = View.GONE
            setPadding(0, dp(6), 0, 0)
        }
        ctrlRow.addView(overlayButton("‹ Style") { VoxelStudioStore.stepVerseTemplate(-1) })
        ctrlRow.addView(overlayButton("Style ›") { VoxelStudioStore.stepVerseTemplate(1) })
        ctrlRow.addView(overlayButton("✕ Hide") { stopSelf() })

        container.addView(lyricTv)
        container.addView(metaTv)
        container.addView(ctrlRow)

        var startX = 0
        var startY = 0
        var touchX = 0f
        var touchY = 0f
        container.setOnTouchListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = params.x; startY = params.y
                    touchX = ev.rawX; touchY = ev.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    params.x = startX + (ev.rawX - touchX).toInt()
                    params.y = startY + (ev.rawY - touchY).toInt()
                    runCatching { wm.updateViewLayout(container, params) }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    val moved = abs(ev.rawX - touchX) > 12 || abs(ev.rawY - touchY) > 12
                    if (!moved) {
                        ctrlRow.visibility = if (ctrlRow.visibility == View.VISIBLE) View.GONE else View.VISIBLE
                    }
                    true
                }
                else -> false
            }
        }

        rootView = container
        lyricTextView = lyricTv
        metaTextView = metaTv
        controlsRow = ctrlRow
        runCatching { wm.addView(container, params) }
    }

    private fun overlayButton(label: String, onClick: () -> Unit): TextView = TextView(this).apply {
        text = label
        setTextColor(AndroidColor.WHITE)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
        setPadding(dp(10), dp(4), dp(10), dp(4))
        setOnClickListener { onClick() }
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), resources.displayMetrics).toInt()

    companion object {
        private const val NOTIFICATION_ID = 44091

        fun start(context: Context): Boolean {
            if (!Settings.canDrawOverlays(context)) return false
            val intent = Intent(context, VoxelVerseFloatingService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
            return true
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, VoxelVerseFloatingService::class.java))
        }
    }
}
