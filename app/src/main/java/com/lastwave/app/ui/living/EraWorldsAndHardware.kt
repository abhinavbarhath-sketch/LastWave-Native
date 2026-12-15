package com.lastwave.app.ui.living

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lastwave.app.data.living.EraWorldKind
import com.lastwave.app.data.living.EraWorldSpec
import com.lastwave.app.data.living.PlayerHardwareEngine
import com.lastwave.app.data.living.PlayerHardwareSkin
import com.lastwave.app.data.living.VinylRitualEngine
import com.lastwave.app.playback.PlayableTrack
import com.lastwave.app.ui.common.ArtworkImage
import com.lastwave.app.ui.common.LocalAmbientAnimationsActive
import com.lastwave.app.ui.player.rememberPlayerReduceMotion
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

// ─────────────────────────────────────────────────────────────────────────────
// #6 Era Worlds — Atmospheric Canvas Art from Playlist Metadata
// ─────────────────────────────────────────────────────────────────────────────

@Composable
fun EraWorldCanvas(
    spec: EraWorldSpec,
    isPlaying: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val active = LocalAmbientAnimationsActive.current && !rememberPlayerReduceMotion() && isPlaying
    var time by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(active, spec) {
        if (!active) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (true) {
            delay(33L)
            val now = withFrameNanos { it }
            time += ((now - last) / 1_000_000_000f).coerceIn(0.001f, 0.08f)
            last = now
        }
    }

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas

        when (spec.kind) {
            EraWorldKind.EIGHTIES_NEON -> {
                drawRect(
                    Brush.verticalGradient(
                        listOf(Color(0xFF0E0521), Color(0xFF2B0E4A), Color(0xFF140928)),
                    ),
                )
                val sunCenter = Offset(w * 0.5f, h * 0.44f)
                val sunR = minOf(w, h) * 0.24f
                drawCircle(
                    brush = Brush.radialGradient(
                        listOf(Color(0xFFFFB74D).copy(alpha = 0.55f), Color(0xFFFF3D8B).copy(alpha = 0.22f), Color.Transparent),
                        center = sunCenter,
                        radius = sunR * 2.1f,
                    ),
                    radius = sunR * 2.1f,
                    center = sunCenter,
                )
                drawCircle(
                    brush = Brush.verticalGradient(listOf(Color(0xFFFFD180), Color(0xFFFF3D8B), Color(0xFF7B1FA2))),
                    radius = sunR,
                    center = sunCenter,
                )
                // Soft horizon glow + perspective grid
                val horizonY = h * 0.56f
                drawLine(Color(0xFFFF59B4).copy(alpha = 0.65f), Offset(0f, horizonY), Offset(w, horizonY), strokeWidth = 2f)
                val scroll = (time * 0.35f) % 1f
                for (i in 0..7) {
                    val f = (i + scroll) / 8f
                    val y = horizonY + (f * f) * (h - horizonY)
                    drawLine(
                        Color(0xFF3DF5FF).copy(alpha = (0.12f + f * 0.30f)),
                        Offset(0f, y),
                        Offset(w, y),
                        strokeWidth = 1.4f,
                    )
                }
                for (c in -4..4) {
                    drawLine(
                        Color(0xFF3DF5FF).copy(alpha = 0.22f),
                        Offset(w * 0.5f + c * w * 0.055f, horizonY),
                        Offset(w * 0.5f + c * w * 0.32f, h),
                        strokeWidth = 1.3f,
                    )
                }
            }

            EraWorldKind.RAIN_ON_GLASS -> {
                drawRect(
                    Brush.verticalGradient(
                        listOf(Color(0xFF0C1726), Color(0xFF172B40), Color(0xFF0A121C)),
                    ),
                )
                // Warm city bokeh spheres behind glass
                val bokehColors = listOf(Color(0xFF64B5F6), Color(0xFFFFCC80), Color(0xFF80CBC4))
                for (b in 0 until 6) {
                    val bx = ((b * 197 + 40) % 100) / 100f * w
                    val by = ((b * 131 + 25) % 85) / 100f * h
                    val br = minOf(w, h) * (0.08f + (b % 3) * 0.045f)
                    drawCircle(
                        brush = Brush.radialGradient(
                            listOf(bokehColors[b % bokehColors.size].copy(alpha = 0.22f), Color.Transparent),
                            center = Offset(bx, by),
                            radius = br * 1.4f,
                        ),
                        radius = br * 1.4f,
                        center = Offset(bx, by),
                    )
                }
                val rnd = kotlin.random.Random(spec.seed)
                for (i in 0 until 28) {
                    val x = (rnd.nextFloat() * w + time * 14f) % w
                    val speed = 80f + rnd.nextFloat() * 140f
                    val y = (rnd.nextFloat() * h + time * speed) % (h + 60f) - 30f
                    val len = 18f + rnd.nextFloat() * 30f
                    drawLine(
                        brush = Brush.linearGradient(
                            listOf(Color.Transparent, Color(0xFFBAE6FD).copy(alpha = 0.42f)),
                            start = Offset(x + 4f, y - len),
                            end = Offset(x, y),
                        ),
                        start = Offset(x + 4f, y - len),
                        end = Offset(x, y),
                        strokeWidth = 1.6f,
                        cap = StrokeCap.Round,
                    )
                }
            }

            EraWorldKind.KINETIC_SUN -> {
                drawRect(
                    Brush.radialGradient(
                        listOf(Color(0xFF4A1905), Color(0xFF210903), Color(0xFF0E0504)),
                        center = Offset(w * 0.5f, h * 0.45f),
                        radius = maxOf(w, h) * 0.85f,
                    ),
                )
                val c = Offset(w * 0.5f, h * 0.45f)
                val baseR = minOf(w, h) * 0.20f
                for (ring in 1..4) {
                    val phase = ((time * 0.42f + ring * 0.25f) % 1f)
                    val radius = baseR * (1f + phase * 1.9f)
                    drawCircle(
                        color = Color(0xFFFF8A50).copy(alpha = (1f - phase) * 0.34f),
                        radius = radius,
                        center = c,
                        style = Stroke(width = 2.4f),
                    )
                }
                drawCircle(
                    brush = Brush.radialGradient(
                        listOf(Color(0xFFFFE082), Color(0xFFFF6D00).copy(alpha = 0.72f), Color.Transparent),
                        center = c,
                        radius = baseR * 1.65f,
                    ),
                    radius = baseR * 1.65f,
                    center = c,
                )
            }

            EraWorldKind.NOCTURNE_AURORA -> {
                drawRect(Brush.verticalGradient(listOf(Color(0xFF050A14), Color(0xFF0D1D33), Color(0xFF070B14))))
                val bands = listOf(Color(0xFF2EE6C5), Color(0xFF9C7DFF), Color(0xFF4FC3F7))
                for (b in bands.indices) {
                    val path = Path()
                    val yBase = h * (0.28f + b * 0.16f)
                    path.moveTo(0f, yBase)
                    var x = 0f
                    while (x <= w + 24f) {
                        val y = yBase + sin(x * 0.01f + time * (0.65f + b * 0.2f) + b * 1.6f) * h * 0.085f
                        path.lineTo(x, y)
                        x += 24f
                    }
                    drawPath(
                        path = path,
                        brush = Brush.horizontalGradient(
                            listOf(
                                bands[b].copy(alpha = 0.08f),
                                bands[b].copy(alpha = 0.34f),
                                bands[(b + 1) % bands.size].copy(alpha = 0.28f),
                            ),
                        ),
                        style = Stroke(width = h * 0.14f, cap = StrokeCap.Round),
                    )
                }
            }

            EraWorldKind.GOLDEN_ARCHIVE -> {
                drawRect(Brush.verticalGradient(listOf(Color(0xFF1F160E), Color(0xFF2D1E13), Color(0xFF140D08))))
                val center = Offset(w * 0.5f, h * 0.45f)
                drawCircle(
                    brush = Brush.radialGradient(
                        listOf(Color(0xFFFFD08B).copy(alpha = 0.28f), Color.Transparent),
                        center = center,
                        radius = minOf(w, h) * 0.65f,
                    ),
                    radius = minOf(w, h) * 0.65f,
                    center = center,
                )
                for (r in 1..4) {
                    val rr = minOf(w, h) * (0.14f + r * 0.09f)
                    drawCircle(
                        color = Color(0xFFE0B473).copy(alpha = 0.14f),
                        radius = rr,
                        center = center,
                        style = Stroke(width = 1.6f),
                    )
                }
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// #10 Era-Correct Player Hardware — Unobstructed cover + analog deck strip
// ─────────────────────────────────────────────────────────────────────────────

@Composable
fun PlayerHardwareChassis(
    skin: PlayerHardwareSkin,
    track: PlayableTrack,
    isPlaying: Boolean,
    bassEnergy: Float,
    vocalEnergy: Float,
    highEnergy: Float,
    cornerDp: Dp = 22.dp,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    if (skin == PlayerHardwareSkin.NONE) {
        Box(modifier = modifier) { content() }
        return
    }

    val panelBg = when (skin) {
        PlayerHardwareSkin.SEVENTIES_RECEIVER -> Color(0xFF252422)
        PlayerHardwareSkin.NINETIES_BOOMBOX -> Color(0xFF191C22)
        PlayerHardwareSkin.BRUSHED_WALKMAN -> Color(0xFF1F242D)
        PlayerHardwareSkin.NONE -> Color.Transparent
    }
    val metalRim = when (skin) {
        PlayerHardwareSkin.SEVENTIES_RECEIVER -> Color(0xFFD5C6A5)
        PlayerHardwareSkin.NINETIES_BOOMBOX -> Color(0xFF5EEAD4)
        PlayerHardwareSkin.BRUSHED_WALKMAN -> Color(0xFFB8C7E0)
        PlayerHardwareSkin.NONE -> Color.Transparent
    }

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(cornerDp),
        color = panelBg,
        tonalElevation = 4.dp,
        shadowElevation = 18.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .border(1.dp, metalRim.copy(alpha = 0.28f), RoundedCornerShape(cornerDp))
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(RoundedCornerShape((cornerDp - 6.dp).coerceAtLeast(10.dp))),
            ) {
                content()
            }

            // Sleek integrated hardware deck strip beneath the crisp cover
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color.Black.copy(alpha = 0.40f))
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = when (skin) {
                        PlayerHardwareSkin.SEVENTIES_RECEIVER -> "STEREO · 70s"
                        PlayerHardwareSkin.NINETIES_BOOMBOX -> "MEGA BASS · 90s"
                        PlayerHardwareSkin.BRUSHED_WALKMAN -> "TAPE · CHROME"
                        PlayerHardwareSkin.NONE -> ""
                    },
                    color = metalRim.copy(alpha = 0.85f),
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Canvas(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    val w = size.width
                    val h = size.height
                    val left = PlayerHardwareEngine.vuNeedleFraction(if (isPlaying) bassEnergy else 0f)
                    val right = PlayerHardwareEngine.vuNeedleFraction(if (isPlaying) (vocalEnergy * 0.7f + highEnergy * 0.3f) else 0f)
                    when (skin) {
                        PlayerHardwareSkin.SEVENTIES_RECEIVER -> {
                            // Dual warm amber analog VU bars + needles
                            val half = w * 0.46f
                            for (idx in 0..1) {
                                val ox = if (idx == 0) 0f else w - half
                                val lvl = if (idx == 0) left else right
                                drawRoundRect(
                                    Color(0xFFFFD580).copy(alpha = 0.16f),
                                    topLeft = Offset(ox, 2f),
                                    size = Size(half, h - 4f),
                                    cornerRadius = CornerRadius(6f),
                                )
                                val pivot = Offset(ox + half * 0.5f, h - 2f)
                                val ang = (-38f + lvl * 76f) * (PI.toFloat() / 180f)
                                drawLine(
                                    color = if (lvl > 0.82f) Color(0xFFFF6B57) else Color(0xFFFFCA68),
                                    start = pivot,
                                    end = Offset(pivot.x + sin(ang) * h * 0.78f, pivot.y - cos(ang) * h * 0.78f),
                                    strokeWidth = 2.2f,
                                    cap = StrokeCap.Round,
                                )
                            }
                        }
                        PlayerHardwareSkin.NINETIES_BOOMBOX -> {
                            val bars = 12
                            val gap = 3f
                            val bw = (w - gap * (bars - 1)) / bars
                            for (i in 0 until bars) {
                                val energy = if (i % 3 == 0) left else right
                                val frac = (energy * (1f - (i % 4) * 0.14f)).coerceIn(0.1f, 1f)
                                val bh = (h - 4f) * frac
                                val col = when {
                                    i >= bars - 2 -> Color(0xFFFB7185)
                                    i >= bars - 5 -> Color(0xFFFBBF24)
                                    else -> Color(0xFF34D399)
                                }
                                drawRoundRect(
                                    col,
                                    topLeft = Offset(i * (bw + gap), h - 2f - bh),
                                    size = Size(bw, bh),
                                    cornerRadius = CornerRadius(3f),
                                )
                            }
                        }
                        PlayerHardwareSkin.BRUSHED_WALKMAN -> {
                            // Two mini spools spinning smoothly along tape window
                            val c1 = Offset(w * 0.25f, h * 0.5f)
                            val c2 = Offset(w * 0.75f, h * 0.5f)
                            val r = minOf(h * 0.38f, 11f)
                            drawLine(Color(0xFF93C5FD).copy(alpha = 0.45f), c1, c2, strokeWidth = 2f)
                            drawCircle(metalRim.copy(alpha = 0.75f), r, c1, style = Stroke(2.2f))
                            drawCircle(metalRim.copy(alpha = 0.75f), r, c2, style = Stroke(2.2f))
                            drawCircle(Color(0xFF60A5FA), r * (0.35f + left * 0.25f), c1)
                            drawCircle(Color(0xFF60A5FA), r * (0.35f + right * 0.25f), c2)
                        }
                        PlayerHardwareSkin.NONE -> Unit
                    }
                }
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// #25 Vinyl Ritual Skin — Vinyl Peek (disc glides out behind real full cover art)
// ─────────────────────────────────────────────────────────────────────────────

@Composable
fun VinylRitualArtwork(
    track: PlayableTrack,
    isPlaying: Boolean,
    progressFraction: Float,
    specLabel: String,
    bassEnergy: Float,
    onTogglePlay: () -> Unit,
    cornerDp: Dp = 20.dp,
    modifier: Modifier = Modifier,
) {
    val active = LocalAmbientAnimationsActive.current && !rememberPlayerReduceMotion() && isPlaying
    var spinDeg by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(active) {
        if (!active) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (true) {
            delay(16L)
            val now = withFrameNanos { it }
            val dt = ((now - last) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
            last = now
            spinDeg = (spinDeg + dt * 68f) % 360f
        }
    }
    val peekFraction by animateFloatAsState(
        targetValue = if (isPlaying) 1f else 0.16f,
        animationSpec = spring(dampingRatio = 0.78f, stiffness = 260f),
        label = "vinylPeekSlide",
    )
    val tonearmDeg by animateFloatAsState(
        targetValue = VinylRitualEngine.tonearmAngleDeg(isPlaying, progressFraction),
        animationSpec = tween(550),
        label = "tonearmDeg",
    )

    Box(
        modifier = modifier.clickable(onClick = onTogglePlay),
        contentAlignment = Alignment.CenterStart,
    ) {
        // Spinning grooved vinyl record sliding out smoothly behind the square sleeve
        Box(
            modifier = Modifier
                .fillMaxHeight(0.86f)
                .aspectRatio(1f)
                .align(Alignment.CenterEnd)
                .graphicsLayer {
                    translationX = size.width * 0.10f * peekFraction
                    rotationZ = spinDeg
                },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val r = minOf(size.width, size.height) / 2f
                val c = Offset(size.width / 2f, size.height / 2f)
                drawCircle(
                    brush = Brush.radialGradient(
                        listOf(Color(0xFF1F1F24), Color(0xFF0A0A0D), Color(0xFF1A1A20)),
                        center = c,
                        radius = r,
                    ),
                    radius = r,
                    center = c,
                )
                // Glossy light sweep across grooves
                drawArc(
                    brush = Brush.sweepGradient(
                        listOf(
                            Color.Transparent,
                            Color.White.copy(alpha = 0.16f),
                            Color.Transparent,
                            Color.White.copy(alpha = 0.10f),
                            Color.Transparent,
                        ),
                        center = c,
                    ),
                    startAngle = 0f,
                    sweepAngle = 360f,
                    useCenter = true,
                )
                for (g in 4..10) {
                    drawCircle(
                        color = Color.White.copy(alpha = 0.06f + (if (g == 4) bassEnergy * 0.06f else 0f)),
                        radius = r * (0.48f + g * 0.047f),
                        center = c,
                        style = Stroke(width = 1f),
                    )
                }
                drawCircle(Color(0xFFE0B473).copy(alpha = 0.85f), radius = r * 0.25f, center = c)
                drawCircle(Color(0xFF0A0A0D), radius = r * 0.055f, center = c)
            }
        }

        // Unobstructed square cover sleeve in front (76% width so full vinyl disc peeks cleanly right)
        Surface(
            shape = RoundedCornerShape(cornerDp),
            shadowElevation = 20.dp,
            tonalElevation = 4.dp,
            modifier = Modifier
                .fillMaxHeight(0.90f)
                .fillMaxWidth(0.76f)
                .align(Alignment.CenterStart),
        ) {
            Box(Modifier.fillMaxSize()) {
                ArtworkImage(
                    name = track.title,
                    artist = track.artist,
                    embeddedUrl = track.artworkUrl,
                    fallbackIcon = Icons.Rounded.Album,
                    modifier = Modifier.fillMaxSize(),
                )
                // Subtle bottom-left technical label pill on sleeve
                Surface(
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = 0.62f),
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(10.dp),
                ) {
                    Text(
                        text = specLabel,
                        color = Color.White.copy(alpha = 0.92f),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
            }
        }

        // Sleek brushed metallic tonearm top-right
        Canvas(modifier = Modifier.fillMaxSize()) {
            val pivot = Offset(size.width * 0.94f, size.height * 0.14f)
            rotate(degrees = tonearmDeg, pivot = pivot) {
                drawCircle(Color(0xFFD1D5DB), radius = 8f, center = pivot)
                drawLine(
                    color = Color(0xFFE5E7EB),
                    start = pivot,
                    end = Offset(pivot.x - size.width * 0.09f, pivot.y + size.height * 0.40f),
                    strokeWidth = 4.2f,
                    cap = StrokeCap.Round,
                )
                drawRoundRect(
                    color = Color(0xFF1F2937),
                    topLeft = Offset(pivot.x - size.width * 0.115f, pivot.y + size.height * 0.39f),
                    size = Size(16f, 22f),
                    cornerRadius = CornerRadius(4f),
                )
            }
        }
    }
}
