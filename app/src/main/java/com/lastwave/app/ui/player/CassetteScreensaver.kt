package com.lastwave.app.ui.player

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlin.math.min

private const val AUTO_DIM_MS = 10L * 60L * 1000L

/**
 * Walkman NW-A306 inspired animated cassette tape playback screensaver.
 * Reels rotate smoothly while playing, tape pack thickness shifts with progress,
 * and the display gently dims after 10 minutes of inactivity (tap to wake).
 */
@Composable
fun CassetteScreensaver(
    title: String,
    artist: String,
    progressFraction: Float,
    isPlaying: Boolean,
    onPrevious: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val rotationDeg = remember { mutableFloatStateOf(0f) }
    var dimmed by remember { mutableStateOf(false) }
    var wakeTick by remember { mutableStateOf(0) }

    LaunchedEffect(wakeTick) {
        dimmed = false
        delay(AUTO_DIM_MS)
        dimmed = true
    }

    LaunchedEffect(isPlaying) {
        if (!isPlaying) return@LaunchedEffect
        var prev = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            val dt = ((now - prev) / 1_000_000_000f).coerceIn(0f, 0.1f)
            prev = now
            rotationDeg.floatValue = (rotationDeg.floatValue + dt * 52f) % 360f
        }
    }

    val clampedProgress = progressFraction.coerceIn(0f, 1f)
    val accent = MaterialTheme.colorScheme.primary
    val bodyColor = MaterialTheme.colorScheme.surfaceContainerHigh
    val windowColor = MaterialTheme.colorScheme.surfaceContainerLowest
    val tapeColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f)
    val spokeColor = MaterialTheme.colorScheme.onSurfaceVariant

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(Unit) {
                detectTapGestures { wakeTick++ }
            }
            .padding(24.dp),
    ) {
        IconButton(
            onClick = onDismiss,
            modifier = Modifier.align(Alignment.TopEnd).alpha(if (dimmed) 0.25f else 1f),
        ) {
            Icon(Icons.Rounded.Close, contentDescription = "Close cassette view", tint = Color.White)
        }

        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .fillMaxWidth()
                .alpha(if (dimmed) 0.28f else 1f),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            // Cassette shell
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = bodyColor,
                modifier = Modifier.fillMaxWidth().aspectRatio(1.62f),
            ) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(18.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    // Top label strip
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = accent.copy(alpha = 0.18f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                text = title.ifBlank { "LastWave Tape" },
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center,
                            )
                            Text(
                                text = artist.ifBlank { "Side A • ${(clampedProgress * 100).toInt()}%" },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    // Dual spinning reels window
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(84.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(windowColor),
                    ) {
                        val leftCenter = Offset(size.width * 0.29f, size.height / 2f)
                        val rightCenter = Offset(size.width * 0.71f, size.height / 2f)
                        val maxPack = min(size.height * 0.42f, size.width * 0.18f)
                        val hubRadius = maxPack * 0.44f
                        val leftPack = hubRadius + (maxPack - hubRadius) * (1f - clampedProgress)
                        val rightPack = hubRadius + (maxPack - hubRadius) * clampedProgress

                        // Tape ribbon between reels
                        drawLine(
                            color = tapeColor,
                            start = Offset(leftCenter.x, leftCenter.y + leftPack * 0.72f),
                            end = Offset(rightCenter.x, rightCenter.y + rightPack * 0.72f),
                            strokeWidth = 3f,
                        )

                        listOf(leftCenter to leftPack, rightCenter to rightPack).forEach { (center, packR) ->
                            // Magnetic tape pack
                            drawCircle(color = tapeColor, radius = packR, center = center)
                            // Hub ring
                            drawCircle(color = bodyColor, radius = hubRadius, center = center)
                            drawCircle(
                                color = accent,
                                radius = hubRadius * 0.92f,
                                center = center,
                                style = Stroke(width = 2.5f),
                            )
                            // Rotating 6-spoke cassette hub (read state inside draw phase only)
                            rotate(degrees = rotationDeg.floatValue, pivot = center) {
                                for (i in 0 until 6) {
                                    rotate(degrees = i * 60f, pivot = center) {
                                        drawRoundRect(
                                            color = spokeColor,
                                            topLeft = Offset(center.x - 2.5f, center.y - hubRadius * 0.76f),
                                            size = Size(5f, hubRadius * 0.42f),
                                            cornerRadius = CornerRadius(2f, 2f),
                                        )
                                    }
                                }
                            }
                            drawCircle(color = windowColor, radius = hubRadius * 0.28f, center = center)
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("SIDE A", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("LASTWAVE HI-FI", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold, color = accent)
                    }
                }
            }

            // Minimal transport controls
            Row(
                horizontalArrangement = Arrangement.spacedBy(20.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { wakeTick++; onPrevious() }) {
                    Icon(Icons.Rounded.SkipPrevious, contentDescription = "Previous", tint = Color.White, modifier = Modifier.size(32.dp))
                }
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(CircleShape)
                        .background(accent)
                        .clickable { wakeTick++; onPlayPause() },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (isPlaying) "Pause" else "Play",
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(34.dp),
                    )
                }
                IconButton(onClick = { wakeTick++; onNext() }) {
                    Icon(Icons.Rounded.SkipNext, contentDescription = "Next", tint = Color.White, modifier = Modifier.size(32.dp))
                }
            }

            Text(
                text = if (dimmed) "Dimmed to save power • tap to wake" else "Auto-dims after 10 min",
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.55f),
            )
        }
    }
}
