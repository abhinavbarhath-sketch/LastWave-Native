package com.lastwave.app.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lastwave.app.data.local.BadgeVisualStyle

enum class CodecBadgeKind {
    FLAC,
    HI_RES_24BIT,
    DSD,
    EXPLICIT,
    DOWNLOADED,
    FALLBACK,
}

/**
 * Codec & Status Badge Styling (Track B.9):
 * Supports Monochrome, Color-Coded, or Hidden pills.
 */
@Composable
fun CodecStatusBadge(
    label: String,
    kind: CodecBadgeKind,
    style: BadgeVisualStyle,
    modifier: Modifier = Modifier,
) {
    if (style == BadgeVisualStyle.HIDDEN) return

    val (bgColor, fgColor) = when (style) {
        BadgeVisualStyle.HIDDEN -> return
        BadgeVisualStyle.MONOCHROME ->
            MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurfaceVariant
        BadgeVisualStyle.COLOR_CODED -> when (kind) {
            CodecBadgeKind.HI_RES_24BIT, CodecBadgeKind.DSD ->
                Color(0x33F59E0B) to Color(0xFFF59E0B)
            CodecBadgeKind.FLAC ->
                Color(0x3310B981) to Color(0xFF10B981)
            CodecBadgeKind.DOWNLOADED ->
                MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
            CodecBadgeKind.FALLBACK ->
                MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer
            CodecBadgeKind.EXPLICIT ->
                MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
        }
    }

    Text(
        text = label,
        color = fgColor,
        fontSize = 10.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = modifier
            .clip(RoundedCornerShape(4.dp))
            .background(bgColor)
            .padding(horizontal = 5.dp, vertical = 1.dp),
    )
}
