package com.lastwave.app.ui.player

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lastwave.app.data.waveform.WaveformPin
import kotlin.math.abs
import kotlin.math.sin

private fun formatPinTime(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    return "%d:%02d".format(totalSec / 60L, totalSec % 60L)
}

/**
 * SoundCloud-inspired interactive amplitude waveform timeline with pinned timestamp notes.
 * Tap or drag anywhere on the waveform to scrub; tap a marker or pin row to jump straight there.
 */
@Composable
fun WaveformTimelineWithPins(
    durationMs: Long,
    positionMs: Long,
    pins: List<WaveformPin>,
    amplitudes: List<Float> = emptyList(),
    onSeek: (Long) -> Unit,
    onAddPin: (Long, String) -> Unit,
    onRemovePin: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val safeDuration = durationMs.coerceAtLeast(1L)
    val progress = (positionMs.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)
    val bars = remember(amplitudes) {
        if (amplitudes.size >= 24) {
            amplitudes
        } else {
            // Deterministic visual envelope when real decoded peaks aren't loaded yet.
            List(56) { i ->
                val t = i / 55f
                (0.28f + 0.52f * abs(sin(t * 14f)) * (0.55f + 0.45f * abs(sin(t * 4.3f))))
                    .coerceIn(0.16f, 0.96f)
            }
        }
    }

    var draftNote by remember { mutableStateOf("") }
    var showAddRow by remember { mutableStateOf(false) }

    val playedColor = MaterialTheme.colorScheme.primary
    val unplayedColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.28f)
    val pinColor = MaterialTheme.colorScheme.tertiary

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // Interactive waveform bar canvas
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                .pointerInput(safeDuration) {
                    detectTapGestures { offset ->
                        val frac = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                        onSeek((frac * safeDuration).toLong())
                    }
                }
                .pointerInput(safeDuration) {
                    detectHorizontalDragGestures { change, _ ->
                        change.consume()
                        val frac = (change.position.x / size.width.toFloat()).coerceIn(0f, 1f)
                        onSeek((frac * safeDuration).toLong())
                    }
                },
        ) {
            val padX = 12f
            val usableW = (size.width - padX * 2f).coerceAtLeast(1f)
            val gap = 4f
            val barW = ((usableW - gap * (bars.size - 1)) / bars.size).coerceAtLeast(2f)
            val midY = size.height / 2f

            bars.forEachIndexed { idx, amp ->
                val frac = idx.toFloat() / bars.lastIndex.coerceAtLeast(1)
                val x = padX + idx * (barW + gap)
                val barH = (amp.coerceIn(0.1f, 1f) * size.height * 0.72f)
                drawRoundRect(
                    color = if (frac <= progress) playedColor else unplayedColor,
                    topLeft = Offset(x, midY - barH / 2f),
                    size = Size(barW, barH),
                    cornerRadius = CornerRadius(barW / 2f, barW / 2f),
                )
            }

            // Pin markers directly along the timeline
            pins.forEach { pin ->
                val px = padX + (pin.positionMs.toFloat() / safeDuration).coerceIn(0f, 1f) * usableW
                drawLine(
                    color = pinColor,
                    start = Offset(px, 6f),
                    end = Offset(px, size.height - 6f),
                    strokeWidth = 2.5f,
                )
                drawCircle(
                    color = pinColor,
                    radius = 6f,
                    center = Offset(px, 10f),
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "${formatPinTime(positionMs)} / ${formatPinTime(durationMs)} • ${pins.size} pinned",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TextButton(onClick = { showAddRow = !showAddRow }) {
                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Text(if (showAddRow) "Cancel" else "Pin note here")
            }
        }

        if (showAddRow) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = draftNote,
                    onValueChange = { draftNote = it },
                    placeholder = { Text("Note at ${formatPinTime(positionMs)}") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    enabled = draftNote.isNotBlank(),
                    onClick = {
                        onAddPin(positionMs, draftNote)
                        draftNote = ""
                        showAddRow = false
                    },
                ) { Text("Pin") }
            }
        }

        pins.forEach { pin ->
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth().clickable { onSeek(pin.positionMs) },
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier = Modifier.size(8.dp).clip(CircleShape).background(pinColor),
                    )
                    Text(
                        text = formatPinTime(pin.positionMs),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = pinColor,
                    )
                    Text(
                        text = pin.note,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = { onRemovePin(pin.id) }, modifier = Modifier.size(24.dp)) {
                        Icon(Icons.Rounded.Close, contentDescription = "Delete pin", modifier = Modifier.size(16.dp))
                    }
                }
            }
        }
    }
}
