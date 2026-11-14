package dev.keycode.app.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import dev.keycode.app.R

/** Lightweight vector artwork with real gradient stops and no platform tinting. */
@Composable
fun GradientVectorIcon(
    @DrawableRes iconRes: Int,
    contentDescription: String?,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val brush = Brush.linearGradient(
            listOf(Color(0xFF7DD3FC), Color(0xFF38BDF8), Color(0xFF818CF8)),
            start = Offset.Zero,
            end = Offset(size.width, size.height),
        )
        when (iconRes) {
            R.drawable.ic_launcher_foreground -> {
                val unit = size.minDimension / 108f
                val chevron = Path().apply {
                    moveTo(25f * unit, 30f * unit)
                    lineTo(45f * unit, 51f * unit)
                    lineTo(25f * unit, 72f * unit)
                    lineTo(32f * unit, 79f * unit)
                    lineTo(59f * unit, 51f * unit)
                    lineTo(32f * unit, 23f * unit)
                    close()
                }
                drawPath(chevron, brush)
                drawRoundRect(
                    brush = Brush.linearGradient(
                        listOf(Color(0xFFE0F2FE), Color(0xFFC7D2FE)),
                        start = Offset(49f * unit, 74f * unit),
                        end = Offset(83f * unit, 82f * unit),
                    ),
                    topLeft = Offset(49f * unit, 74f * unit),
                    size = Size(34f * unit, 8f * unit),
                    cornerRadius = CornerRadius(4f * unit),
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        listOf(Color(0xFFBAE6FD), Color(0xFF38BDF8)),
                        center = Offset(73f * unit, 27f * unit),
                        radius = 7f * unit,
                    ),
                    radius = 6f * unit,
                    center = Offset(73f * unit, 27f * unit),
                )
            }
            R.drawable.ic_browser_globe -> {
                val unit = size.minDimension / 24f
                val stroke = Stroke(width = 1.45f * unit, cap = StrokeCap.Round, join = StrokeJoin.Round)
                drawCircle(brush, radius = 8.8f * unit, center = Offset(12f * unit, 12f * unit), style = stroke)
                drawLine(brush, Offset(3.6f * unit, 9.2f * unit), Offset(20.4f * unit, 9.2f * unit), strokeWidth = 1.25f * unit, cap = StrokeCap.Round)
                drawLine(brush, Offset(3.6f * unit, 14.8f * unit), Offset(20.4f * unit, 14.8f * unit), strokeWidth = 1.25f * unit, cap = StrokeCap.Round)
                val meridians = Path().apply {
                    moveTo(12f * unit, 3.2f * unit)
                    cubicTo(14.1f * unit, 5.55f * unit, 15.2f * unit, 8.5f * unit, 15.2f * unit, 12f * unit)
                    cubicTo(15.2f * unit, 15.5f * unit, 14.1f * unit, 18.45f * unit, 12f * unit, 20.8f * unit)
                    cubicTo(9.9f * unit, 18.45f * unit, 8.8f * unit, 15.5f * unit, 8.8f * unit, 12f * unit)
                    cubicTo(8.8f * unit, 8.5f * unit, 9.9f * unit, 5.55f * unit, 12f * unit, 3.2f * unit)
                }
                drawPath(meridians, brush, style = Stroke(width = 1.25f * unit, cap = StrokeCap.Round))
            }
            R.drawable.ic_terminal_prompt -> {
                val unit = size.minDimension / 24f
                drawRoundRect(
                    brush = brush,
                    topLeft = Offset(2.5f * unit, 3.5f * unit),
                    size = Size(19f * unit, 17f * unit),
                    cornerRadius = CornerRadius(2.5f * unit),
                    style = Stroke(width = 1.45f * unit),
                )
                val prompt = Path().apply {
                    moveTo(6.5f * unit, 8.5f * unit)
                    lineTo(9.5f * unit, 12f * unit)
                    lineTo(6.5f * unit, 15.5f * unit)
                }
                drawPath(prompt, brush, style = Stroke(width = 1.8f * unit, cap = StrokeCap.Round, join = StrokeJoin.Round))
                drawLine(brush, Offset(12.5f * unit, 15.5f * unit), Offset(17.5f * unit, 15.5f * unit), strokeWidth = 1.8f * unit, cap = StrokeCap.Round)
            }
            R.drawable.ic_sparkles_gradient -> {
                val unit = size.minDimension / 24f
                val large = Path().apply {
                    moveTo(10f * unit, 3f * unit)
                    lineTo(11.35f * unit, 7.15f * unit)
                    lineTo(15.5f * unit, 8.5f * unit)
                    lineTo(11.35f * unit, 9.85f * unit)
                    lineTo(10f * unit, 14f * unit)
                    lineTo(8.65f * unit, 9.85f * unit)
                    lineTo(4.5f * unit, 8.5f * unit)
                    lineTo(8.65f * unit, 7.15f * unit)
                    close()
                }
                val small = Path().apply {
                    moveTo(17f * unit, 12f * unit)
                    lineTo(18.05f * unit, 15.1f * unit)
                    lineTo(21f * unit, 16.15f * unit)
                    lineTo(18.05f * unit, 17.2f * unit)
                    lineTo(17f * unit, 20.3f * unit)
                    lineTo(15.95f * unit, 17.2f * unit)
                    lineTo(13f * unit, 16.15f * unit)
                    lineTo(15.95f * unit, 15.1f * unit)
                    close()
                }
                drawPath(large, brush)
                drawPath(small, brush)
                drawCircle(Color(0xFFE0F2FE), radius = 1.15f * unit, center = Offset(17.5f * unit, 5f * unit))
            }
        }
    }
}
