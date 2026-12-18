package com.lastwave.app.ui.common

import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp

/**
 * High-contrast D-pad / keyboard focus ring for Android TV & tablet keyboards (Track B.10).
 */
fun Modifier.tvKeyboardFocusRing(
    enabled: Boolean,
    ringColor: Color = Color(0xFFC9FB00),
    shape: Shape = RoundedCornerShape(12.dp),
): Modifier = if (!enabled) {
    this
} else {
    composed {
        var isFocused by remember { mutableStateOf(false) }
        this
            .onFocusChanged { isFocused = it.isFocused }
            .then(
                if (isFocused) {
                    Modifier.border(width = 2.5.dp, color = ringColor, shape = shape)
                } else {
                    Modifier
                },
            )
    }
}
