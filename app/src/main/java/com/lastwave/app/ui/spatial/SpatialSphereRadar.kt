package com.lastwave.app.ui.spatial

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.lastwave.app.spatial.SpatialTrajectory
import kotlin.math.cos
import kotlin.math.sin

/**
 * Interactive 3D spherical orbit radar. A wireframe sphere (rotated live by
 * head yaw/pitch) surrounds the listener; the source rides it at the live
 * spherical coordinates with a fading trail whose thickness/brightness
 * follow distance and elevation. Dragging scrubs the source (screen maps
 * it to Manual trajectory); releasing with velocity flings it.
 *
 * Color roles come from the theme per DESIGN.md: primary = trajectory /
 * head-lock, tertiary = elevation/space stems, secondary = bass anchor.
 */
@Composable
internal fun SpatialSphereRadar(
    azimuthDeg: Float,
    elevationDeg: Float,
    distanceM: Float,
    headYawDeg: Float,
    headPitchDeg: Float,
    trail: List<SpatialTrajectory.Position>,
    showStems: Boolean,
    enabled: Boolean,
    onScrub: (azimuthDeltaDeg: Float, elevationDeltaDeg: Float) -> Unit,
    onRelease: (velocityAzimuthDegPerSec: Float, velocityElevationDegPerSec: Float) -> Unit,
    modifier: Modifier = Modifier,
    pureBlack: Boolean = false,
) {
    val primary = MaterialTheme.colorScheme.primary
    val amber = MaterialTheme.colorScheme.secondary
    val cyan = androidx.compose.ui.graphics.Color.Cyan
    val purple = androidx.compose.ui.graphics.Color(0xFF9575CD)
    val wireColor = if (pureBlack) Color(0xFF334155) else MaterialTheme.colorScheme.onSurfaceVariant
    val discColor = if (pureBlack) Color.Black else MaterialTheme.colorScheme.surfaceContainerLow

    val currentOnScrub by rememberUpdatedState(onScrub)
    val currentOnRelease by rememberUpdatedState(onRelease)
    val gestureState = remember { DragVelocityTracker() }

    Box(
        modifier = modifier
            .size(310.dp)
            .semantics { contentDescription = "Spatial orbit radar" },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(
            Modifier
                .fillMaxSize()
                .pointerInput(enabled) {
                    if (!enabled) return@pointerInput
                    detectDragGestures(
                        onDragStart = { gestureState.reset(it) },
                        onDragEnd = {
                            val (vAz, vEl) = gestureState.velocityDegPerSec()
                            currentOnRelease(vAz, vEl)
                        },
                        onDragCancel = { gestureState.reset() },
                    ) { change, dragAmount ->
                        change.consume()
                        val dAz = dragAmount.x * 0.35f
                        val dEl = -dragAmount.y * 0.35f
                        gestureState.add(change.position, dAz, dEl)
                        currentOnScrub(dAz, dEl)
                    }
                },
        ) {
            val cx = size.width / 2f
            val cy = size.height / 2f
            val radius = minOf(size.width, size.height) / 2f * 0.86f
            val yawRad = Math.toRadians(headYawDeg.toDouble())
            val pitchRad = Math.toRadians(headPitchDeg.toDouble())

            fun project(azDeg: Double, elDeg: Double): Pair<Offset, Double> {
                val az = Math.toRadians(azDeg)
                val el = Math.toRadians(elDeg)
                val x = cos(el) * cos(az) // front
                val y = cos(el) * sin(az) // right
                val z = sin(el) // up
                // Yaw about z (world-locking counter-rotation), then pitch about y.
                val yaw = -yawRad
                val x1 = x * cos(yaw) - y * sin(yaw)
                val y1 = x * sin(yaw) + y * cos(yaw)
                val x2 = x1 * cos(pitchRad) + z * sin(pitchRad)
                val z2 = -x1 * sin(pitchRad) + z * cos(pitchRad)
                return Offset(cx + y1.toFloat() * radius, cy - z2.toFloat() * radius) to x2
            }

            drawCircle(color = discColor, radius = radius * 1.18f, center = Offset(cx, cy))

            // Head-tracking forward orientation cone
            val (coneLeft, _) = project(-25.0, 0.0)
            val (coneRight, _) = project(25.0, 0.0)
            val centerPt = Offset(cx, cy)
            drawLine(primary.copy(alpha = 0.28f), centerPt, coneLeft, strokeWidth = 1.5.dp.toPx())
            drawLine(primary.copy(alpha = 0.28f), centerPt, coneRight, strokeWidth = 1.5.dp.toPx())

            // Parallels.
            for (lat in listOf(-60.0, -30.0, 0.0, 30.0, 60.0)) {
                var prev: Offset? = null
                var prevDepth = 0.0
                for (step in 0..72) {
                    val az = step * 5.0
                    val (pos, depth) = project(az, lat)
                    val p = prev
                    if (p != null) {
                        val alpha = (0.10 + 0.30 * ((depth + prevDepth) / 2.0 * 0.5 + 0.5)).toFloat()
                        drawLine(wireColor.copy(alpha = alpha), p, pos, strokeWidth = 1.2.dp.toPx())
                    }
                    prev = pos
                    prevDepth = depth
                }
            }
            // Meridians.
            for (lon in 0 until 360 step 30) {
                var prev: Offset? = null
                var prevDepth = 0.0
                for (step in 0..36) {
                    val el = -90.0 + step * 5.0
                    val (pos, depth) = project(lon.toDouble(), el)
                    val p = prev
                    if (p != null) {
                        val alpha = (0.08 + 0.26 * ((depth + prevDepth) / 2.0 * 0.5 + 0.5)).toFloat()
                        drawLine(wireColor.copy(alpha = alpha), p, pos, strokeWidth = 1.2.dp.toPx())
                    }
                    prev = pos
                    prevDepth = depth
                }
            }

            if (enabled) {
                val distF = SpatialTrajectory.clampDistanceM(distanceM)
                val trailWidth = (3.2f / distF).coerceIn(1.2f, 6f).dp.toPx()
                val elBright = (0.55f + 0.45f * SpatialTrajectory.elevationCos(elevationDeg).toFloat())
                // Orbital trail: older points fade out.
                for (i in 1 until trail.size) {
                    val a = trail[i - 1]
                    val b = trail[i]
                    val (pa, _) = project(a.azimuthDeg.toDouble(), a.elevationDeg.toDouble())
                    val (pb, _) = project(b.azimuthDeg.toDouble(), b.elevationDeg.toDouble())
                    val t = i.toFloat() / trail.size.toFloat()
                    drawLine(
                        color = primary.copy(alpha = (0.10f + 0.55f * t) * elBright),
                        start = pa,
                        end = pb,
                        strokeWidth = trailWidth * t,
                        cap = StrokeCap.Round,
                    )
                }
                val (sourcePos, sourceDepth) = project(azimuthDeg.toDouble(), elevationDeg.toDouble())
                val depthScale = (0.75f + 0.45f * ((sourceDepth + 1.0) / 2.0).toFloat())
                val dotRadius = (7f * (1.6f / distF).coerceIn(0.55f, 1.6f) * depthScale).dp.toPx()
                drawCircle(primary.copy(alpha = 0.30f * elBright), radius = dotRadius * 2.1f, center = sourcePos)
                drawCircle(primary, radius = dotRadius, center = sourcePos)

                if (showStems) {
                    // Four color-coded stem orbits matching DESIGN.md palette:
                    // Cyan=Vocals, Amber=Drums, Purple=Bass, Green=Melody
                    val stemOffsets = mapOf(
                        "Vocals" to 0f,
                        "Drums" to 90f,
                        "Bass" to 180f,
                        "Melody" to 270f,
                    )
                    val stemBaseRadius = radius * 0.65f
                    val stemColorByName = mapOf(
                        "Vocals" to cyan,
                        "Drums" to amber,
                        "Bass" to purple,
                        "Melody" to Color.Green,
                    )
                    for ((name, offsetDeg) in stemOffsets) {
                        val color = stemColorByName[name] ?: primary
                        // Position the stem on a ring at offsetDeg from the source
                        val stemAz = azimuthDeg.toDouble() + offsetDeg
                        val stemEl = elevationDeg.toDouble()
                        // Compute Cartesian proj for this stem
                        val azRad = Math.toRadians(stemAz)
                        val elRad = Math.toRadians(stemEl)
                        val cEl = cos(elRad)
                        val x = cEl * cos(azRad)
                        val y = cEl * sin(azRad)
                        val z = sin(elRad)
                        // Apply head-tracking yaw/pitch rotation
                        val yaw = -yawRad
                        val x1 = x * cos(yaw) - y * sin(yaw)
                        val y1 = x * sin(yaw) + y * cos(yaw)
                        val x2 = x1 * cos(pitchRad) + z * sin(pitchRad)
                        val z2 = -x1 * sin(pitchRad) + z * cos(pitchRad)
                        val stemPos = Offset(cx + y1.toFloat() * stemBaseRadius, cy - z2.toFloat() * stemBaseRadius)
                        val stemDotRadius = (5f * (1.6f / distF).coerceIn(0.55f, 1.6f)).dp.toPx()
                        drawCircle(color.copy(alpha = 0.90f), radius = stemDotRadius, center = stemPos)
                    }
                }
            }

            // Listener hub.
            drawCircle(
                color = wireColor.copy(alpha = 0.35f),
                radius = radius * 0.16f,
                center = Offset(cx, cy),
                style = Stroke(width = 1.5.dp.toPx()),
            )
        }
        Icon(
            imageVector = Icons.Rounded.Headphones,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(34.dp),
        )
    }
}

/** Tracks recent scrub velocity (deg/sec) for fling release. */
private class DragVelocityTracker {
    private var lastX = 0f
    private var lastY = 0f
    private var lastAtNanos = 0L
    private var velAz = 0f
    private var velEl = 0f

    fun reset(position: Offset? = null) {
        if (position != null) {
            lastX = position.x
            lastY = position.y
        }
        lastAtNanos = System.nanoTime()
        velAz = 0f
        velEl = 0f
    }

    fun add(position: Offset, dAzDeg: Float, dElDeg: Float) {
        val now = System.nanoTime()
        val dt = ((now - lastAtNanos) / 1e9).toFloat().coerceIn(0.001f, 0.25f)
        val instAz = dAzDeg / dt
        val instEl = dElDeg / dt
        velAz = velAz * 0.65f + instAz * 0.35f
        velEl = velEl * 0.65f + instEl * 0.35f
        lastX = position.x
        lastY = position.y
        lastAtNanos = now
    }

    fun velocityDegPerSec(): Pair<Float, Float> {
        val stale = System.nanoTime() - lastAtNanos > 120_000_000L
        return if (stale) 0f to 0f else velAz.coerceIn(-720f, 720f) to velEl.coerceIn(-360f, 360f)
    }
}

internal const val STEM_NOTE = "Multi-stem preview: nodes show planned orbits; playback is a single stereo mix."
