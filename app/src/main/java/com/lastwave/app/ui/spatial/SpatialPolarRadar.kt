package com.lastwave.app.ui.spatial

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.lastwave.app.playback.SpatialTelemetrySnapshot
import kotlin.math.cos
import kotlin.math.sin

/**
 * Interactive polar radar showing live 8D azimuth/elevation, head yaw, and
 * phase-safety status. Allocates zero objects inside DrawScope.
 */
@Composable
fun SpatialPolarRadar(
    telemetry: SpatialTelemetrySnapshot,
    enabled: Boolean,
    radarPaused: Boolean,
    onTogglePause: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val ringColor = MaterialTheme.colorScheme.outlineVariant
    val activeColor = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
    val headColor = MaterialTheme.colorScheme.tertiary
    val safeDotColor = if (telemetry.correlation >= 0.25f) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.error
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier.size(168.dp),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(modifier = Modifier.size(160.dp)) {
                val center = Offset(size.width * 0.5f, size.height * 0.5f)
                val maxR = size.minDimension * 0.46f

                drawCircle(color = ringColor, radius = maxR, center = center, style = Stroke(width = 2f))
                drawCircle(color = ringColor.copy(alpha = 0.6f), radius = maxR * 0.66f, center = center, style = Stroke(width = 1.5f))
                drawCircle(color = ringColor.copy(alpha = 0.4f), radius = maxR * 0.33f, center = center, style = Stroke(width = 1.5f))

                // Crosshairs
                drawLine(ringColor.copy(alpha = 0.35f), Offset(center.x - maxR, center.y), Offset(center.x + maxR, center.y), strokeWidth = 1.5f)
                drawLine(ringColor.copy(alpha = 0.35f), Offset(center.x, center.y - maxR), Offset(center.x, center.y + maxR), strokeWidth = 1.5f)

                // Head-tracking yaw indicator
                val headRad = Math.toRadians((telemetry.headYawDeg - 90f).toDouble())
                val headEnd = Offset(
                    center.x + (maxR * 0.42f * cos(headRad)).toFloat(),
                    center.y + (maxR * 0.42f * sin(headRad)).toFloat(),
                )
                drawLine(headColor, center, headEnd, strokeWidth = 4f)
                drawCircle(headColor, radius = 6f, center = center)

                if (enabled && !radarPaused) {
                    val azRad = Math.toRadians((telemetry.thetaDeg - 90f).toDouble())
                    val elevScale = (1f - (kotlin.math.abs(telemetry.phiDeg) / 90f) * 0.45f).coerceIn(0.3f, 1f)
                    val orbR = maxR * telemetry.radius.coerceIn(0.25f, 1.0f) * elevScale
                    val orbPos = Offset(
                        center.x + (orbR * cos(azRad)).toFloat(),
                        center.y + (orbR * sin(azRad)).toFloat(),
                    )
                    drawLine(activeColor.copy(alpha = 0.35f), center, orbPos, strokeWidth = 2.5f)
                    drawCircle(activeColor.copy(alpha = 0.25f), radius = 16f, center = orbPos)
                    drawCircle(safeDotColor, radius = 8f, center = orbPos)
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = if (!enabled) {
                    "8D Spatializer bypassed"
                } else if (radarPaused) {
                    "Radar paused (low-power)"
                } else {
                    "Azimuth ${telemetry.thetaDeg.toInt()}° · Elev ${telemetry.phiDeg.toInt()}°"
                },
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FilterChip(
                selected = radarPaused,
                onClick = onTogglePause,
                label = { Text(if (radarPaused) "Resume Radar" else "Pause Radar") },
            )
        }
    }
}
