package com.jossephus.chuchu.ui.screens.Files

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlin.math.cos
import kotlin.math.sin

// ── Toolbar & action icons ──────────────────────────────────────────────


/**
 * Refresh / circular arrow icon.
 */
@Composable
fun RefreshIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = w * 0.12f
        val cx = w / 2f
        val cy = h / 2f
        val radius = w * 0.34f

        // Arc: 300-degree sweep, open at top-right
        val arcPath = Path().apply {
            arcTo(
                androidx.compose.ui.geometry.Rect(
                    left = cx - radius,
                    top = cy - radius,
                    right = cx + radius,
                    bottom = cy + radius,
                ),
                startAngleDegrees = 135f,
                sweepAngleDegrees = 300f,
                forceMoveTo = true,
            )
        }
        drawPath(arcPath, color, style = Stroke(width = stroke))

        // Arrowhead at the end of the arc (at ~75° direction)
        val endAngleRad = (75.0 * Math.PI / 180.0)
        val tipX = cx + radius * cos(endAngleRad).toFloat()
        val tipY = cy + radius * sin(endAngleRad).toFloat()
        val headLen = w * 0.18f
        drawLine(
            color = color,
            start = Offset(tipX, tipY),
            end = Offset(
                (tipX - headLen * cos(endAngleRad + 0.7)).toFloat(),
                (tipY - headLen * sin(endAngleRad + 0.7)).toFloat(),
            ),
            strokeWidth = stroke,
        )
        drawLine(
            color = color,
            start = Offset(tipX, tipY),
            end = Offset(
                (tipX - headLen * cos(endAngleRad - 1.3)).toFloat(),
                (tipY - headLen * sin(endAngleRad - 1.3)).toFloat(),
            ),
            strokeWidth = stroke,
        )
    }
}

/**
 * Copy / duplicate icon: two overlapping rectangles.
 */
@Composable
fun CopyIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = w * 0.1f

        // Back rectangle (offset right and up)
        val backRect = androidx.compose.ui.geometry.Rect(
            left = w * 0.35f,
            top = h * 0.0f,
            right = w * 1.0f,
            bottom = h * 0.65f,
        )
        drawRect(
            color = color.copy(alpha = 0.35f),
            topLeft = backRect.topLeft,
            size = backRect.size,
        )
        drawRect(
            color = color,
            topLeft = backRect.topLeft,
            size = backRect.size,
            style = Stroke(width = stroke),
        )

        // Front rectangle (offset left and down)
        val frontRect = androidx.compose.ui.geometry.Rect(
            left = w * 0.0f,
            top = h * 0.35f,
            right = w * 0.65f,
            bottom = h * 1.0f,
        )
        drawRect(
            color = color,
            topLeft = frontRect.topLeft,
            size = frontRect.size,
        )
        drawRect(
            color = color,
            topLeft = frontRect.topLeft,
            size = frontRect.size,
            style = Stroke(width = stroke),
        )
    }
}
