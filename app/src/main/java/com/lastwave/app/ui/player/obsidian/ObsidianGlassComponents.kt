package com.lastwave.app.ui.player.obsidian

import android.content.Context
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal object ObsidianTokens {
    val CanvasBlack = Color(0xFF000000)
    val CardSurface = Color(0xFF0C0E12).copy(alpha = 0.92f)
    val CardSurfaceElevated = Color(0xFF14171D).copy(alpha = 0.94f)
    val TextPrimary = Color(0xFFF5F7FA)
    val TextMuted = Color(0xFF9AA3B2)
    val Emerald = Color(0xFF10B981)
    val Amber = Color(0xFFF59E0B)
    val Coral = Color(0xFFEF4444)

    val SpecularEdgeBrush = Brush.linearGradient(
        colors = listOf(
            Color.White.copy(alpha = 0.18f),
            Color.White.copy(alpha = 0.04f),
            Color.White.copy(alpha = 0.10f),
        ),
    )

    val CardShape = RoundedCornerShape(22.dp)
    val PillShape = RoundedCornerShape(50)
}

/**
 * Smoked-obsidian glass card on pure AMOLED black with a thin directional
 * specular edge highlight and zero heavy live shaders.
 */
@Composable
internal fun ObsidianGlassCard(
    modifier: Modifier = Modifier,
    shape: Shape = ObsidianTokens.CardShape,
    elevated: Boolean = false,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val bg = if (elevated) ObsidianTokens.CardSurfaceElevated else ObsidianTokens.CardSurface
    val cardModifier = modifier
        .fillMaxWidth()
        .clip(shape)
        .background(bg)
        .border(BorderStroke(1.dp, ObsidianTokens.SpecularEdgeBrush), shape)
        .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
        .padding(18.dp)

    Column(modifier = cardModifier, content = content)
}

/**
 * Beginner-friendly `Simple | Pro` segmented pill (defaults to `Simple`).
 */
@Composable
internal fun SimpleProSegmentedPill(
    isPro: Boolean,
    onToggle: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .clip(ObsidianTokens.PillShape)
            .background(Color(0xFF14171E))
            .border(BorderStroke(1.dp, ObsidianTokens.SpecularEdgeBrush), ObsidianTokens.PillShape)
            .padding(3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SegmentOption(
            label = "Simple",
            selected = !isPro,
            onClick = { onToggle(false) },
        )
        SegmentOption(
            label = "Pro",
            selected = isPro,
            onClick = { onToggle(true) },
        )
    }
}

@Composable
private fun SegmentOption(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .defaultMinSize(minWidth = 64.dp, minHeight = 36.dp)
            .clip(ObsidianTokens.PillShape)
            .background(if (selected) Color.White.copy(alpha = 0.14f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) ObsidianTokens.TextPrimary else ObsidianTokens.TextMuted,
        )
    }
}

/**
 * Compact status pill under the artist name in FullPlayer:
 * e.g. emerald dot + `Hi-Res · Ears Safe 3h`.
 */
@Composable
internal fun ObsidianCompactStatusPill(
    qualityLabel: String,
    earsSafeShort: String,
    isSafe: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val dotColor = if (isSafe) ObsidianTokens.Emerald else ObsidianTokens.Amber
    Surface(
        onClick = onClick,
        shape = ObsidianTokens.PillShape,
        color = Color(0xFF0C0E12).copy(alpha = 0.78f),
        border = BorderStroke(1.dp, ObsidianTokens.SpecularEdgeBrush),
        modifier = modifier.defaultMinSize(minHeight = 32.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(dotColor),
            )
            Text(
                text = "$qualityLabel · $earsSafeShort",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium,
                ),
                color = ObsidianTokens.TextPrimary.copy(alpha = 0.90f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

internal data class WelcomeTipCard(
    val title: String,
    val body: String,
)

internal object ObsidianTipPrefs {
    private const val PREFS_NAME = "lastwave_obsidian_tips"

    fun hasSeen(context: Context, featureKey: String): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean("seen_$featureKey", false)

    fun markSeen(context: Context, featureKey: String) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean("seen_$featureKey", true)
            .apply()
    }
}

/**
 * Brief 3-card skippable welcome tip shown the first time a user taps each new feature.
 */
@Composable
internal fun FeatureWelcomeTipBanner(
    featureKey: String,
    cards: List<WelcomeTipCard>,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var visible by remember(featureKey) {
        mutableStateOf(!ObsidianTipPrefs.hasSeen(context, featureKey))
    }
    var page by remember(featureKey) { mutableIntStateOf(0) }

    if (!visible || cards.isEmpty()) return

    val safeIndex = page.coerceIn(0, cards.lastIndex)
    val current = cards[safeIndex]

    ObsidianGlassCard(
        modifier = modifier,
        elevated = true,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = ObsidianTokens.Emerald,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = "Quick Tip ${safeIndex + 1}/${cards.size}",
                    style = MaterialTheme.typography.labelMedium,
                    color = ObsidianTokens.Emerald,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            IconButton(
                onClick = {
                    ObsidianTipPrefs.markSeen(context, featureKey)
                    visible = false
                },
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Skip tip",
                    tint = ObsidianTokens.TextMuted,
                )
            }
        }

        AnimatedContent(
            targetState = current,
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            label = "welcomeTipCard",
        ) { card ->
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = card.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = ObsidianTokens.TextPrimary,
                )
                Text(
                    text = card.body,
                    style = MaterialTheme.typography.bodySmall,
                    color = ObsidianTokens.TextMuted,
                )
            }
        }

        Spacer(Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                cards.indices.forEach { idx ->
                    Box(
                        modifier = Modifier
                            .size(if (idx == safeIndex) 8.dp else 6.dp)
                            .clip(CircleShape)
                            .background(
                                if (idx == safeIndex) ObsidianTokens.Emerald
                                else Color.White.copy(alpha = 0.22f),
                            ),
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(
                    onClick = {
                        ObsidianTipPrefs.markSeen(context, featureKey)
                        visible = false
                    },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                ) {
                    Text("Skip", color = ObsidianTokens.TextMuted)
                }
                Button(
                    onClick = {
                        if (safeIndex < cards.lastIndex) {
                            page = safeIndex + 1
                        } else {
                            ObsidianTipPrefs.markSeen(context, featureKey)
                            visible = false
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color.White.copy(alpha = 0.14f),
                        contentColor = ObsidianTokens.TextPrimary,
                    ),
                    shape = ObsidianTokens.PillShape,
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                ) {
                    Text(if (safeIndex < cards.lastIndex) "Next" else "Got it")
                }
            }
        }
    }
}
