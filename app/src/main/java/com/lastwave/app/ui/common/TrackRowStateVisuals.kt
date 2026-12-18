package com.lastwave.app.ui.common

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.lastwave.app.data.local.ActiveTrackIndicator
import com.lastwave.app.data.local.ExtraUiConfig

/**
 * Active Track-Row & Queue State Visuals (Track B.8):
 *  - Mini equalizer bars pause cleanly when [isPlaying] is false (or when row leaves composition).
 *  - Computes dimmed row alpha for already-played queue items or unavailable tracks.
 */
fun trackRowContentAlpha(
    config: ExtraUiConfig,
    isPlayedQueueItem: Boolean,
    isUnavailable: Boolean,
): Float = when {
    isUnavailable && config.dimUnavailableTracks -> 0.42f
    isPlayedQueueItem && config.dimPlayedQueueItems -> 0.52f
    else -> 1f
}

@Composable
fun ActiveTrackIndicatorView(
    indicator: ActiveTrackIndicator,
    isPlaying: Boolean,
    accentColor: Color = MaterialTheme.colorScheme.primary,
    modifier: Modifier = Modifier,
) {
    when (indicator) {
        ActiveTrackIndicator.NONE,
        ActiveTrackIndicator.ACCENT_BORDER -> Unit
        ActiveTrackIndicator.ACCENT_DOT -> {
            Box(
                modifier = modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(accentColor),
            )
        }
        ActiveTrackIndicator.MINI_EQUALIZER -> {
            MiniEqualizerBars(
                isPlaying = isPlaying,
                color = accentColor,
                modifier = modifier,
            )
        }
    }
}

@Composable
private fun MiniEqualizerBars(
    isPlaying: Boolean,
    color: Color,
    modifier: Modifier = Modifier,
) {
    val barHeights = if (isPlaying) {
        val transition = rememberInfiniteTransition(label = "miniEq")
        val h1 by transition.animateFloat(
            initialValue = 0.25f,
            targetValue = 0.95f,
            animationSpec = infiniteRepeatable(tween(420), RepeatMode.Reverse),
            label = "eq1",
        )
        val h2 by transition.animateFloat(
            initialValue = 0.85f,
            targetValue = 0.30f,
            animationSpec = infiniteRepeatable(tween(340), RepeatMode.Reverse),
            label = "eq2",
        )
        val h3 by transition.animateFloat(
            initialValue = 0.40f,
            targetValue = 1.0f,
            animationSpec = infiniteRepeatable(tween(510), RepeatMode.Reverse),
            label = "eq3",
        )
        listOf(h1, h2, h3)
    } else {
        listOf(0.35f, 0.55f, 0.35f)
    }

    Row(
        modifier = modifier.height(14.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        for (fraction in barHeights) {
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .fillMaxHeight(fraction)
                    .clip(RoundedCornerShape(1.5.dp))
                    .background(color),
            )
        }
    }
}
