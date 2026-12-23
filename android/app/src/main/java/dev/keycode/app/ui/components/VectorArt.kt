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
                val leftWing = Path().apply {
                    moveTo(51.2f * unit, 29.5f * unit)
                    quadraticTo(53.2f * unit, 25.4f * unit, 55.6f * unit, 29.5f * unit)
                    lineTo(42.4f * unit, 76.0f * unit)
                    quadraticTo(41.8f * unit, 77.6f * unit, 40.0f * unit, 77.6f * unit)
                    lineTo(32.2f * unit, 77.6f * unit)
                    quadraticTo(30.2f * unit, 77.6f * unit, 31.0f * unit, 75.6f * unit)
                    close()
                }
                val bridge = Path().apply {
                    moveTo(39.8f * unit, 56.4f * unit)
                    quadraticTo(40.6f * unit, 55.2f * unit, 42.2f * unit, 55.8f * unit)
                    lineTo(60.2f * unit, 62.2f * unit)
                    quadraticTo(62.0f * unit, 62.9f * unit, 60.2f * unit, 63.8f * unit)
                    lineTo(44.4f * unit, 69.8f * unit)
                    quadraticTo(42.8f * unit, 70.4f * unit, 43.3f * unit, 68.6f * unit)
                    lineTo(45.0f * unit, 63.0f * unit)
                    close()
                }
                val rightWing = Path().apply {
                    moveTo(52.4f * unit, 29.5f * unit)
                    quadraticTo(54.5f * unit, 25.4f * unit, 56.8f * unit, 29.5f * unit)
                    lineTo(77.0f * unit, 75.6f * unit)
                    quadraticTo(77.8f * unit, 77.6f * unit, 75.8f * unit, 77.6f * unit)
                    lineTo(66.6f * unit, 77.6f * unit)
                    quadraticTo(64.9f * unit, 77.6f * unit, 64.2f * unit, 76.0f * unit)
                    lineTo(53.4f * unit, 48.6f * unit)
                    lineTo(46.4f * unit, 37.8f * unit)
                    close()
                }
                drawPath(
                    path = leftWing,
                    brush = Brush.linearGradient(
                        listOf(Color(0xFF1D4ED8), Color(0xFF4F46E5), Color(0xFF60A5FA)),
                        start = Offset(30f * unit, 77f * unit),
                        end = Offset(60f * unit, 27f * unit),
                    ),
                )
                drawPath(
                    path = bridge,
                    brush = Brush.linearGradient(
                        listOf(Color(0xFF7DD3FC), Color(0xFFE0F2FE), Color(0xFFFFFFFF)),
                        start = Offset(42f * unit, 66f * unit),
                        end = Offset(67f * unit, 56f * unit),
                    ),
                    alpha = 0.92f,
                )
                drawPath(
                    path = rightWing,
                    brush = Brush.linearGradient(
                        listOf(Color(0xFFFFFFFF), Color(0xFFE0F2FE), Color(0xFF38BDF8)),
                        start = Offset(46f * unit, 26f * unit),
                        end = Offset(78f * unit, 78f * unit),
                    ),
                    alpha = 0.94f,
                )
                drawLine(
                    brush = Brush.linearGradient(
                        listOf(Color(0xEBFFFFFF), Color(0x407DD3FC)),
                        start = Offset(48f * unit, 27f * unit),
                        end = Offset(76f * unit, 75f * unit),
                    ),
                    start = Offset(53.4f * unit, 30.0f * unit),
                    end = Offset(75.6f * unit, 75.6f * unit),
                    strokeWidth = 1.15f * unit,
                    cap = StrokeCap.Round,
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
