package com.lastwave.app.ui.living

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
// #6 Era Worlds — Procedural animated Canvas scenes from playlist metadata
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
                        listOf(Color(0xFF0E0524), Color(0xFF280B4A), Color(0xFF070212)),
                    ),
                )
                val sunCenter = Offset(w * 0.5f, h * 0.48f)
                val sunR = minOf(w, h) * 0.24f
                drawCircle(
                    Brush.verticalGradient(listOf(Color(0xFFFFD54F), Color(0xFFFF2E93))),
                    radius = sunR,
                    center = sunCenter,
                )
                // Horizontal scanline cutouts across the synthwave sun
                for (i in 0 until 6) {
                    val sy = sunCenter.y + sunR * (0.12f + i * 0.15f)
                    drawRect(Color(0xFF1F083A), Offset(sunCenter.x - sunR, sy), Size(sunR * 2f, 3.5f + i))
                }
                val horizonY = h * 0.54f
                val neon = Color(0xFF00F0FF).copy(alpha = 0.45f)
                // Perspective grid
                for (i in -6..6) {
                    drawLine(neon, Offset(w * 0.5f + i * (w * 0.03f), horizonY), Offset(w * 0.5f + i * (w * 0.16f), h), 1.5f)
                }
                val scroll = (time * 0.55f) % 1f
                for (r in 0..7) {
                    val t = ((r + scroll) / 8f)
                    val y = horizonY + t * t * (h - horizonY)
                    drawLine(neon, Offset(0f, y), Offset(w, y), 1.5f)
                }
            }

            EraWorldKind.RAIN_ON_GLASS -> {
                drawRect(
                    Brush.verticalGradient(listOf(Color(0xFF0B1422), Color(0xFF132238), Color(0xFF090F18))),
                )
                // Soft city bokeh blurred through wet glass
                drawCircle(Color(0xFF4FC3F7).copy(alpha = 0.14f), w * 0.22f, Offset(w * 0.25f, h * 0.35f))
                drawCircle(Color(0xFFFFAB91).copy(alpha = 0.10f), w * 0.18f, Offset(w * 0.72f, h * 0.42f))
                for (i in 0 until 32) {
                    val x = ((i * 53.7f + (spec.seed and 0xFF)) % w)
                    val speed = 170f + (i % 5) * 45f
                    val y = ((time * speed + i * 71f) % (h + 60f)) - 30f
                    drawLine(
                        Color(0xFF90CAF9).copy(alpha = 0.34f),
                        Offset(x, y),
                        Offset(x - 6f, y + 26f + (i % 3) * 8f),
                        strokeWidth = 1.8f,
                        cap = StrokeCap.Round,
                    )
                }
            }

            EraWorldKind.KINETIC_SUN -> {
                drawRect(
                    Brush.verticalGradient(listOf(Color(0xFF280802), Color(0xFF5A1604), Color(0xFF140401))),
                )
                val cx = w * 0.5f
                val cy = h * 0.46f
                val maxR = minOf(w, h) * 0.42f
                val pulse = 1f + 0.08f * sin(time * 3.2f)
                for (ring in 4 downTo 1) {
                    val r = maxR * (ring / 4f) * pulse
                    drawCircle(
                        Color(0xFFFF9100).copy(alpha = 0.12f + (5 - ring) * 0.07f),
                        radius = r,
                        center = Offset(cx, cy),
                    )
                }
                for (ray in 0 until 12) {
                    val ang = (ray * 30f + time * 18f) * (PI / 180.0)
                    val sx = cx + cos(ang).toFloat() * maxR * 0.35f
                    val sy = cy + sin(ang).toFloat() * maxR * 0.35f
                    val ex = cx + cos(ang).toFloat() * maxR * 1.15f
                    val ey = cy + sin(ang).toFloat() * maxR * 1.15f
                    drawLine(Color(0xFFFFD180).copy(alpha = 0.25f), Offset(sx, sy), Offset(ex, ey), 2.2f, StrokeCap.Round)
                }
            }

            EraWorldKind.NOCTURNE_AURORA -> {
                drawRect(Brush.verticalGradient(listOf(Color(0xFF040814), Color(0xFF081A24), Color(0xFF04060D))))
                for (band in 0 until 3) {
                    val path = Path()
                    val baseY = h * (0.28f + band * 0.15f)
                    path.moveTo(0f, baseY)
                    val steps = 16
                    for (s in 0..steps) {
                        val xf = s.toFloat() / steps
                        val y = baseY + sin(xf * 5f + time * (0.6f + band * 0.2f) + band) * h * 0.07f
                        path.lineTo(xf * w, y)
                    }
                    val color = when (band) {
                        0 -> Color(0xFF26FFBF)
                        1 -> Color(0xFF53B8FF)
                        else -> Color(0xFFB388FF)
                    }.copy(alpha = 0.22f)
                    drawPath(path, color = color, style = Stroke(width = h * 0.09f, cap = StrokeCap.Round))
                }
            }

            EraWorldKind.GOLDEN_ARCHIVE -> {
                drawRect(Brush.verticalGradient(listOf(Color(0xFF261708), Color(0xFF472A0E), Color(0xFF140B03))))
                val cx = w * 0.5f
                val cy = h * 0.5f
                for (r in 1..6) {
                    val rad = minOf(w, h) * 0.08f * r + sin(time * 0.8f + r) * 3f
                    drawCircle(
                        Color(0xFFFFCC80).copy(alpha = 0.14f),
                        radius = rad,
                        center = Offset(cx, cy),
                        style = Stroke(width = 1.6f),
                    )
                }
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// #10 Era-Correct Player Hardware — Canvas-drawn skeuomorphic skins
// ─────────────────────────────────────────────────────────────────────────────

@Composable
fun PlayerHardwareChassis(
    skin: PlayerHardwareSkin,
    track: PlayableTrack,
    isPlaying: Boolean,
    bassEnergy: Float,
    vocalEnergy: Float,
    highEnergy: Float,
    modifier: Modifier = Modifier,
    artworkContent: @Composable () -> Unit,
) {
    if (skin == PlayerHardwareSkin.NONE) {
        Box(modifier) { artworkContent() }
        return
    }
    var tapeAngle by remember { mutableFloatStateOf(0f) }
    val active = LocalAmbientAnimationsActive.current && !rememberPlayerReduceMotion() && isPlaying
    LaunchedEffect(active, skin) {
        if (!active) return@LaunchedEffect
        while (true) {
            delay(33L)
            tapeAngle = (tapeAngle + 4.5f) % 360f
        }
    }
    val needleL by animateFloatAsState(
        targetValue = if (isPlaying) PlayerHardwareEngine.vuNeedleFraction(bassEnergy * 0.7f + vocalEnergy * 0.3f) else 0f,
        animationSpec = tween(90),
        label = "vuLeft",
    )
    val needleR by animateFloatAsState(
        targetValue = if (isPlaying) PlayerHardwareEngine.vuNeedleFraction(vocalEnergy * 0.6f + highEnergy * 0.4f) else 0f,
        animationSpec = tween(90),
        label = "vuRight",
    )

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = when (skin) {
            PlayerHardwareSkin.SEVENTIES_RECEIVER -> Color(0xFF2B2622)
            PlayerHardwareSkin.NINETIES_BOOMBOX -> Color(0xFF191B20)
            PlayerHardwareSkin.BRUSHED_WALKMAN -> Color(0xFF2C313A)
            PlayerHardwareSkin.NONE -> Color.Transparent
        },
        tonalElevation = 8.dp,
        shadowElevation = 18.dp,
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(12.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            // Top hardware faceplate bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = when (skin) {
                        PlayerHardwareSkin.SEVENTIES_RECEIVER -> "LW-77 STEREO RECEIVER"
                        PlayerHardwareSkin.NINETIES_BOOMBOX -> "LW-94 MEGA BASS"
                        PlayerHardwareSkin.BRUSHED_WALKMAN -> "WALKMAN AUTO-REV"
                        PlayerHardwareSkin.NONE -> ""
                    },
                    color = Color(0xFFE0D7C6),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.1.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = if (isPlaying) "ON AIR" else "STANDBY",
                    color = if (isPlaying) Color(0xFFFFB74D) else Color(0xFF8C8C8C),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }

            // Center artwork + hardware window
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(vertical = 8.dp)
                    .clip(RoundedCornerShape(14.dp)),
            ) {
                artworkContent()
                if (skin == PlayerHardwareSkin.BRUSHED_WALKMAN) {
                    // Cassette tape window overlay
                    Canvas(Modifier.fillMaxSize()) {
                        drawRect(Color.Black.copy(alpha = 0.24f))
                        val cy = size.height * 0.5f
                        val r = minOf(size.width, size.height) * 0.16f
                        for (cx in listOf(size.width * 0.30f, size.width * 0.70f)) {
                            drawCircle(Color(0xFF1A1D22).copy(alpha = 0.85f), radius = r, center = Offset(cx, cy))
                            drawCircle(Color(0xFFD0D5DD), radius = r, center = Offset(cx, cy), style = Stroke(2.5f))
                            for (spoke in 0 until 3) {
                                val ang = (tapeAngle + spoke * 120f) * (PI / 180.0)
                                drawLine(
                                    Color.White,
                                    Offset(cx, cy),
                                    Offset(cx + cos(ang).toFloat() * r * 0.72f, cy + sin(ang).toFloat() * r * 0.72f),
                                    strokeWidth = 3f,
                                    cap = StrokeCap.Round,
                                )
                            }
                        }
                    }
                }
            }

            // Bottom meters / speakers
            Canvas(modifier = Modifier.fillMaxWidth().height(54.dp)) {
                val w = size.width
                val h = size.height
                when (skin) {
                    PlayerHardwareSkin.SEVENTIES_RECEIVER -> {
                        val halfW = (w - 10f) / 2f
                        listOf(0f to needleL, (halfW + 10f) to needleR).forEach { (ox, level) ->
                            drawRoundRect(
                                color = Color(0xFFFFE0A3).copy(alpha = 0.88f),
                                topLeft = Offset(ox, 0f),
                                size = Size(halfW, h),
                                cornerRadius = CornerRadius(10f, 10f),
                            )
                            val pivot = Offset(ox + halfW / 2f, h * 0.92f)
                            val deg = -48f + level * 96f
                            val rad = (deg - 90f) * (PI / 180.0)
                            drawArc(
                                color = Color(0xFF4A3620).copy(alpha = 0.45f),
                                startAngle = 220f,
                                sweepAngle = 100f,
                                useCenter = false,
                                topLeft = Offset(ox + 10f, 6f),
                                size = Size(halfW - 20f, h * 1.3f),
                                style = Stroke(2.5f),
                            )
                            drawLine(
                                color = if (level > 0.78f) Color(0xFFD32F2F) else Color(0xFF21170E),
                                start = pivot,
                                end = Offset(pivot.x + cos(rad).toFloat() * h * 0.74f, pivot.y + sin(rad).toFloat() * h * 0.74f),
                                strokeWidth = 3f,
                                cap = StrokeCap.Round,
                            )
                        }
                    }

                    PlayerHardwareSkin.NINETIES_BOOMBOX -> {
                        val bars = 12
                        val segW = (w - (bars - 1) * 4f) / bars
                        val activeBars = ((needleL + needleR) * 0.5f * bars).toInt()
                        for (i in 0 until bars) {
                            val on = i < activeBars
                            val c = when {
                                i >= 10 -> Color(0xFFFF5252)
                                i >= 7 -> Color(0xFFFFD740)
                                else -> Color(0xFF69F0AE)
                            }.copy(alpha = if (on) 0.95f else 0.16f)
                            drawRoundRect(c, Offset(i * (segW + 4f), 8f), Size(segW, h - 16f), CornerRadius(4f, 4f))
                        }
                    }

                    PlayerHardwareSkin.BRUSHED_WALKMAN -> {
                        drawRoundRect(Color(0xFF3E4552), Offset.Zero, Size(w, h), CornerRadius(10f, 10f))
                        val barW = w * 0.7f * needleL
                        drawRoundRect(Color(0xFF4DD0E1), Offset(16f, h / 2f - 4f), Size(barW, 8f), CornerRadius(4f, 4f))
                    }

                    PlayerHardwareSkin.NONE -> Unit
                }
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// #25 Vinyl Ritual Skin — Spinning disc, lowering tonearm, true format label
// ─────────────────────────────────────────────────────────────────────────────

@Composable
fun VinylRitualArtwork(
    track: PlayableTrack,
    isPlaying: Boolean,
    progressFraction: Float,
    specLabel: String,
    bassEnergy: Float,
    onTogglePlay: () -> Unit,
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
            // 33 1/3 RPM = 200 deg/sec; toned to a calm 90 deg/sec for legible label
            spinDeg = (spinDeg + dt * 90f) % 360f
        }
    }
    val tonearmDeg by animateFloatAsState(
        targetValue = VinylRitualEngine.tonearmAngleDeg(isPlaying, progressFraction),
        animationSpec = tween(520),
        label = "tonearmDeg",
    )

    Box(
        modifier = modifier
            .aspectRatio(1f)
            .clickable(onClick = onTogglePlay),
        contentAlignment = Alignment.Center,
    ) {
        // Spinning vinyl record + grooves + runout crackle warmth
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .padding(14.dp)
                .graphicsLayer { rotationZ = spinDeg },
        ) {
            val r = size.minDimension / 2f
            val center = Offset(size.width / 2f, size.height / 2f)
            drawCircle(Color(0xFF101014), radius = r, center = center)
            // Specular highlight sheen
            drawCircle(
                Brush.sweepGradient(
                    listOf(
                        Color.White.copy(alpha = 0.02f),
                        Color.White.copy(alpha = 0.14f),
                        Color.White.copy(alpha = 0.02f),
                        Color.White.copy(alpha = 0.12f),
                        Color.White.copy(alpha = 0.02f),
                    ),
                    center = center,
                ),
                radius = r,
                center = center,
            )
            // Concentric microgrooves
            for (g in 4..16) {
                val gr = r * (0.42f + g * 0.034f)
                drawCircle(
                    color = Color.White.copy(alpha = if (g % 4 == 0) 0.11f else 0.045f),
                    radius = gr,
                    center = center,
                    style = Stroke(width = 1.1f),
                )
            }
            // Runout crackle warmth visualizer ring
            val runoutR = r * 0.39f
            val warmthAlpha = (0.15f + bassEnergy * 0.55f).coerceIn(0.15f, 0.75f)
            drawCircle(
                color = Color(0xFFFFB74D).copy(alpha = warmthAlpha),
                radius = runoutR,
                center = center,
                style = Stroke(width = 2.5f + bassEnergy * 3f),
            )
        }

        // Center record label with artwork + true format/bit-depth badge
        Box(
            modifier = Modifier
                .fillMaxSize(0.42f)
                .graphicsLayer { rotationZ = spinDeg }
                .clip(CircleShape)
                .background(Color(0xFF1E1B18)),
            contentAlignment = Alignment.Center,
        ) {
            ArtworkImage(
                name = track.title,
                artist = track.artist,
                embeddedUrl = track.artworkUrl,
                fallbackIcon = Icons.Rounded.Album,
                modifier = Modifier.fillMaxSize(),
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.42f)),
            )
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(horizontal = 8.dp),
            ) {
                Text(
                    text = specLabel,
                    color = Color(0xFFFFE0B2),
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(6.dp))
                Box(
                    Modifier
                        .size(12.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF0A0A0D)),
                )
            }
        }

        // Pivoting tonearm (top-right corner)
        Canvas(modifier = Modifier.fillMaxSize()) {
            val pivot = Offset(size.width * 0.88f, size.height * 0.12f)
            drawCircle(Color(0xFFB0B5BD), radius = 14f, center = pivot)
            drawCircle(Color(0xFF343840), radius = 7f, center = pivot)
            rotate(degrees = tonearmDeg, pivot = pivot) {
                val armEnd = Offset(pivot.x - size.width * 0.18f, pivot.y + size.height * 0.52f)
                drawLine(
                    color = Color(0xFFD5DAE0),
                    start = pivot,
                    end = armEnd,
                    strokeWidth = 6f,
                    cap = StrokeCap.Round,
                )
                // Headshell cartridge
                drawRoundRect(
                    color = Color(0xFF22252B),
                    topLeft = Offset(armEnd.x - 10f, armEnd.y - 4f),
                    size = Size(20f, 24f),
                    cornerRadius = CornerRadius(4f, 4f),
                )
            }
        }
    }
}
