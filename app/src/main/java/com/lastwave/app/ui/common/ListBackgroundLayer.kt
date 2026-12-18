package com.lastwave.app.ui.common

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.PowerManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.lastwave.app.data.local.ExtraUiConfig
import com.lastwave.app.data.local.ListBackgroundMode
import com.lastwave.app.diagnostics.SafeModeGuard

/**
 * Opt-in List / Library Background Tuning layer (Track B.2):
 *  - Renders blurred current album art or user-picked gallery photo behind lists.
 *  - Uses `Modifier.blur` (RenderEffect) on API 31+, downscaled-image + scrim fallback on API 24-30.
 *  - Automatically bypassed during SafeMode, Battery Saver, or Low-RAM devices.
 *  - Applies a WCAG-readable luminance scrim controlled by `details` & `intensity`.
 */
@Composable
fun ListBackgroundLayer(
    config: ExtraUiConfig,
    currentArtworkUrl: String?,
    modifier: Modifier = Modifier,
) {
    if (config.listBackgroundMode == ListBackgroundMode.NONE || SafeModeGuard.isSafeModeActive) {
        return
    }
    val context = LocalContext.current
    val lowPowerOrLowRam = remember(context) {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        (pm?.isPowerSaveMode == true) || (am?.isLowRamDevice == true)
    }
    if (lowPowerOrLowRam) return

    val imageModel: Any? = when (config.listBackgroundMode) {
        ListBackgroundMode.NONE -> null
        ListBackgroundMode.CURRENT_ALBUM_ART -> currentArtworkUrl
        ListBackgroundMode.CUSTOM_PHOTO -> config.listBackgroundCustomUri
    }
    if (imageModel == null) return

    val blurDp = (config.listBackgroundBlur * 32f).dp
    val satMatrix = remember(config.listBackgroundSaturation) {
        ColorMatrix().apply { setToSaturation(config.listBackgroundSaturation) }
    }
    val surfaceColor = MaterialTheme.colorScheme.surface
    // Details slider tunes contrast preservation (0 = softer, 1 = stronger scrim)
    val scrimAlpha = (1f - config.listBackgroundIntensity).coerceIn(0.15f, 0.92f) *
        (0.65f + 0.35f * config.listBackgroundDetails)

    Box(modifier = modifier.fillMaxSize()) {
        val imgModifier = Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = config.listBackgroundIntensity }
            .let { base ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && blurDp > 0.dp) {
                    base.blur(blurDp)
                } else {
                    base
                }
            }

        AsyncImage(
            model = ImageRequest.Builder(context)
                .data(imageModel)
                .size(if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) 256 else 720)
                .crossfade(true)
                .build(),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            colorFilter = ColorFilter.colorMatrix(satMatrix),
            modifier = imgModifier,
        )

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(surfaceColor.copy(alpha = scrimAlpha.coerceIn(0.25f, 0.92f))),
        )
    }
}
