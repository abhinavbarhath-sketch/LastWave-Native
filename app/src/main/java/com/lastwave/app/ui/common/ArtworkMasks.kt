package com.lastwave.app.ui.common

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.lastwave.app.data.local.ArtworkFitMode
import com.lastwave.app.data.local.ArtworkShapeMask

/**
 * Resolves the opt-in Album Artwork Shape Mask (Track B.6).
 * When [ArtworkShapeMask.DEFAULT], callers keep their existing baseline shape.
 */
@Composable
fun rememberArtworkMaskShape(
    mask: ArtworkShapeMask,
    defaultShape: Shape = RoundedCornerShape(12.dp),
): Shape = when (mask) {
    ArtworkShapeMask.DEFAULT -> defaultShape
    ArtworkShapeMask.SHARP_SQUARE -> RoundedCornerShape(0.dp)
    ArtworkShapeMask.ROUNDED_SQUARE -> RoundedCornerShape(16.dp)
    ArtworkShapeMask.CIRCLE -> CircleShape
    ArtworkShapeMask.SQUIRCLE -> RoundedCornerShape(percent = 28)
    ArtworkShapeMask.VINYL_CUTOUT -> VinylCutoutShape
    ArtworkShapeMask.EXPRESSIVE_M3 -> MaterialShapes.Cookie6Sided.toShape()
}

fun ArtworkFitMode.toContentScale(): ContentScale = when (this) {
    ArtworkFitMode.CROP -> ContentScale.Crop
    ArtworkFitMode.FIT -> ContentScale.Fit
}

private object VinylCutoutShape : Shape {
    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Outline {
        val outer = Path().apply {
            addOval(Rect(0f, 0f, size.width, size.height))
        }
        val holeRadius = minOf(size.width, size.height) * 0.14f
        val cx = size.width / 2f
        val cy = size.height / 2f
        val inner = Path().apply {
            addOval(Rect(cx - holeRadius, cy - holeRadius, cx + holeRadius, cy + holeRadius))
        }
        val ring = Path.combine(PathOperation.Difference, outer, inner)
        return Outline.Generic(ring)
    }
}
