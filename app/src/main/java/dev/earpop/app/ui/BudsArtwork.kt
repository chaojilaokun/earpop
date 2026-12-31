package dev.earpop.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.dp
import dev.earpop.app.ui.model.BudsColor

/**
 * Self-drawn vector earbuds + charging case (no vendor assets). Three colour variants and an
 * open/closed two-frame lid.
 */
data class BudsPalette(
    val body: Color,
    val shade: Color,
    val led: Color,
)

fun paletteOf(color: BudsColor): BudsPalette =
    when (color) {
        BudsColor.SKY_WHITE -> BudsPalette(Color(0xFFF6F3EE), Color(0xFFD3CEC6), Color(0xFF4CAF50))
        BudsColor.STREAM_PURPLE -> BudsPalette(Color(0xFFB9A7EA), Color(0xFF8F7BD0), Color(0xFF7C5CE0))
        BudsColor.NIGHT_BLACK -> BudsPalette(Color(0xFF34343A), Color(0xFF1C1C20), Color(0xFF4CAF50))
    }

@Composable
fun BudsArtwork(
    color: BudsColor,
    caseOpen: Boolean,
    modifier: Modifier = Modifier,
) {
    val palette = paletteOf(color)
    Canvas(modifier.size(width = 190.dp, height = 112.dp)) {
        val w = size.width
        val h = size.height
        val caseLeft = w * 0.31f
        val caseTop = h * 0.52f
        val caseW = w * 0.38f
        val caseH = h * 0.38f

        if (caseOpen) {
            drawBud(centerX = w * 0.22f, headY = h * 0.36f, body = palette.body, shade = palette.shade, w = w, h = h)
            drawBud(centerX = w * 0.78f, headY = h * 0.36f, body = palette.body, shade = palette.shade, w = w, h = h)
        }

        // Charging case body.
        drawRoundRect(
            color = palette.body,
            topLeft = Offset(caseLeft, caseTop),
            size = Size(caseW, caseH),
            cornerRadius = CornerRadius(caseW * 0.30f),
        )
        drawRoundRect(
            color = palette.shade.copy(alpha = 0.35f),
            topLeft = Offset(caseLeft + caseW * 0.08f, caseTop + caseH * 0.72f),
            size = Size(caseW * 0.84f, caseH * 0.10f),
            cornerRadius = CornerRadius(caseW * 0.05f),
        )

        if (caseOpen) {
            // Open lid tilted up behind the opening.
            drawRoundRect(
                color = palette.shade,
                topLeft = Offset(caseLeft + caseW * 0.05f, caseTop - caseH * 0.10f),
                size = Size(caseW * 0.90f, caseH * 0.16f),
                cornerRadius = CornerRadius(caseW * 0.14f),
            )
            rotate(degrees = -14f, pivot = Offset(caseLeft + caseW * 0.5f, caseTop - caseH * 0.04f)) {
                drawRoundRect(
                    color = palette.body,
                    topLeft = Offset(caseLeft, caseTop - caseH * 0.44f),
                    size = Size(caseW, caseH * 0.30f),
                    cornerRadius = CornerRadius(caseW * 0.16f),
                )
            }
        } else {
            // Closed lid and the seam between lid and body.
            drawRoundRect(
                color = palette.body,
                topLeft = Offset(caseLeft, caseTop - caseH * 0.12f),
                size = Size(caseW, caseH * 0.24f),
                cornerRadius = CornerRadius(caseW * 0.16f),
            )
            drawLine(
                color = palette.shade.copy(alpha = 0.55f),
                start = Offset(caseLeft + caseW * 0.06f, caseTop),
                end = Offset(caseLeft + caseW * 0.94f, caseTop),
                strokeWidth = h * 0.012f,
            )
        }

        // Front status LED.
        drawCircle(
            color = if (caseOpen) palette.led else palette.shade.copy(alpha = 0.6f),
            radius = w * 0.012f,
            center = Offset(caseLeft + caseW * 0.5f, caseTop + caseH * 0.88f),
        )
    }
}

private fun DrawScope.drawBud(
    centerX: Float,
    headY: Float,
    body: Color,
    shade: Color,
    w: Float,
    h: Float,
) {
    // Ear tip.
    drawRoundRect(
        color = shade,
        topLeft = Offset(centerX - w * 0.036f, headY - h * 0.16f),
        size = Size(w * 0.072f, h * 0.07f),
        cornerRadius = CornerRadius(w * 0.03f),
    )
    // Head.
    drawRoundRect(
        color = body,
        topLeft = Offset(centerX - w * 0.058f, headY - h * 0.11f),
        size = Size(w * 0.116f, h * 0.16f),
        cornerRadius = CornerRadius(w * 0.055f),
    )
    // Stem.
    drawRoundRect(
        color = body,
        topLeft = Offset(centerX - w * 0.024f, headY + h * 0.02f),
        size = Size(w * 0.048f, h * 0.24f),
        cornerRadius = CornerRadius(w * 0.024f),
    )
}
