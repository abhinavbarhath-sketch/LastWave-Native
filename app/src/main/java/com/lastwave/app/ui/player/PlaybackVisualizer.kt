package com.lastwave.app.ui.player

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

enum class VisualizerStyle(val id: String, val label: String) {
    OFF("off", "Off"),
    SPECTRUM_BARS("spectrum", "Spectrum Bars"),
    WAVEFORM("waveform", "Wave"),
    HALO_RING("halo", "Halo Ring");

    companion object {
        fun fromId(id: String?): VisualizerStyle =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: OFF
    }
}

@Immutable
data class LiquidGlassTuning(
    val blurScale: Float = 1.0f,
    val alphaScale: Float = 1.0f,
    val flatFallback: Boolean = false,
)

/**
 * Pure policy for Now Playing looping background video: automatically falls
 * back to static artwork on low-RAM devices, battery saver, or backgrounded UI.
 */
object VideoBackgroundPolicy {
    fun shouldPlayVideo(
        optInEnabled: Boolean,
        isLowRamDevice: Boolean,
        isBatterySaver: Boolean,
        isForeground: Boolean,
    ): Boolean = optInEnabled && !isLowRamDevice && !isBatterySaver && isForeground
}

/**
 * Lifecycle-aware audio visualizer that automatically pauses when the screen
 * turns off or the app is backgrounded, and allocates zero objects in DrawScope.
 */
@Composable
fun PlaybackVisualizerOverlay(
    style: VisualizerStyle,
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
) {
    if (style == VisualizerStyle.OFF) return

    val lifecycleOwner = LocalLifecycleOwner.current
    var isResumed by remember { mutableStateOf(true) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> isResumed = true
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> isResumed = false
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val active = isPlaying && isResumed
    val phase = if (active) {
        val transition = rememberInfiniteTransition(label = "visualizer")
        val animated by transition.animateFloat(
            initialValue = 0f,
            targetValue = (2f * PI).toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1600, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "phase",
        )
        animated
    } else {
        0f
    }

    val barColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(48.dp),
    ) {
        when (style) {
            VisualizerStyle.OFF -> Unit
            VisualizerStyle.SPECTRUM_BARS -> {
                val count = 24
                val step = size.width / count
                val barW = step * 0.56f
                for (i in 0 until count) {
                    val amp = if (active) {
                        0.2f + 0.75f * abs(sin(phase + i * 0.45f))
                    } else {
                        0.15f
                    }
                    val h = size.height * amp
                    drawRoundRect(
                        color = barColor,
                        topLeft = Offset(i * step + (step - barW) * 0.5f, size.height - h),
                        size = Size(barW, h),
                        cornerRadius = CornerRadius(4f, 4f),
                    )
                }
            }
            VisualizerStyle.WAVEFORM -> {
                val points = 32
                val dx = size.width / (points - 1)
                val midY = size.height * 0.5f
                var prevX = 0f
                var prevY = midY
                for (i in 1 until points) {
                    val x = i * dx
                    val y = midY + (if (active) sin(phase + i * 0.35f) * midY * 0.7f else 0f)
                    drawLine(barColor, Offset(prevX, prevY), Offset(x, y), strokeWidth = 3f)
                    prevX = x
                    prevY = y
                }
            }
            VisualizerStyle.HALO_RING -> {
                val center = Offset(size.width * 0.5f, size.height * 0.5f)
                val baseR = size.minDimension * 0.34f
                val pulse = if (active) (1f + 0.25f * abs(sin(phase))) else 1f
                drawCircle(barColor, radius = baseR * pulse, center = center, style = Stroke(width = 3f))
            }
        }
    }
}
