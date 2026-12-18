package com.lastwave.app.ui.common

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Puts [header] (an [ExpressiveHeader]) over [content]. Content starts below
 * the header as before; [content] receives a 0dp top inset.
 */
@Composable
fun GlassHeaderLayout(
    modifier: Modifier = Modifier,
    header: @Composable (modifier: Modifier) -> Unit,
    content: @Composable (topInset: Dp) -> Unit,
) {
    var headerHeightPx by remember { mutableIntStateOf(0) }
    val headerHeight = with(LocalDensity.current) { headerHeightPx.toDp() }
    Box(modifier) {
        Box(
            Modifier
                .fillMaxSize()
                .padding(top = headerHeight),
        ) {
            content(0.dp)
        }
        header(
            Modifier
                .align(Alignment.TopCenter)
                .onSizeChanged { if (it.height != headerHeightPx) headerHeightPx = it.height },
        )
    }
}
