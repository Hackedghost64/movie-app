package com.kinobox.movie.ui.theme

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.min

/**
 * G2-continuous squircle shape using cubic Bezier smoothing so straight edges
 * transition smoothly into corners without a harsh circular arc seam.
 */
class KinoSquircleShape(private val cornerRadius: Dp = 14.dp) : Shape {
    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density
    ): Outline {
        val w = size.width
        val h = size.height
        val r = with(density) { cornerRadius.toPx() }.coerceAtMost(min(w, h) * 0.45f)
        // G2 extension factor (Apple/Figma continuous corner smoothing ~ 1.28x radius span, handle ~ 0.35r)
        val ext = (r * 1.28f).coerceAtMost(min(w, h) * 0.5f)
        val ctrl = ext * 0.32f

        val path = Path().apply {
            moveTo(ext, 0f)
            lineTo(w - ext, 0f)
            cubicTo(w - ctrl, 0f, w, ctrl, w, ext)
            lineTo(w, h - ext)
            cubicTo(w, h - ctrl, w - ctrl, h, w - ext, h)
            lineTo(ext, h)
            cubicTo(ctrl, h, 0f, h - ctrl, 0f, h - ext)
            lineTo(0f, ext)
            cubicTo(0f, ctrl, ctrl, 0f, ext, 0f)
            close()
        }
        return Outline.Generic(path)
    }
}
