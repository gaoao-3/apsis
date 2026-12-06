package dev.keycode.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.keycode.app.data.UiMaterialStyle
import dev.keycode.app.ui.theme.KeyCodePalette

val LocalUiMaterialStyle = staticCompositionLocalOf { UiMaterialStyle.RETRO_LCD }

@Immutable
data class RetroLcdTokens(
    val canvas: Color,
    val gridLine: Color,
    val card: Color,
    val consoleShell: Color,
    val inputWell: Color,
    val border: Color,
    val hardShadow: Color,
    val lcdBg: Color,
    val lcdGrid: Color,
    val lcdInsetShadow: Color,
    val lcdInk: Color,
    val lcdInkMuted: Color,
    val lcdBarOn: Color,
    val lcdBarOff: Color,
    val sendYellow: Color,
    val sendYellowInk: Color,
    val sendYellowHighlight: Color,
    val stopRed: Color,
    val topBevel: Color,
    val foreground: Color,
    val secondaryText: Color,
    val mutedText: Color,
)

private val RetroLcdLight = RetroLcdTokens(
    canvas = Color(0xFFE7E4D8),
    gridLine = Color(0xFF1E221A).copy(alpha = 0.055f),
    card = Color(0xFFF5F3EA),
    consoleShell = Color(0xFFDBD7C8),
    inputWell = Color(0xFFFCFBF5),
    border = Color(0xFF232721),
    hardShadow = Color(0xFF232721),
    lcdBg = Color(0xFFC8D2B6),
    lcdGrid = Color(0xFF1C2616).copy(alpha = 0.085f),
    lcdInsetShadow = Color(0xFF192314).copy(alpha = 0.22f),
    lcdInk = Color(0xFF1B2416),
    lcdInkMuted = Color(0xFF3F4E36),
    lcdBarOn = Color(0xFF1F2B1B),
    lcdBarOff = Color(0xFF1F2B1B).copy(alpha = 0.16f),
    sendYellow = Color(0xFFF5B400),
    sendYellowInk = Color(0xFF1C1F1A),
    sendYellowHighlight = Color(0xFFFFFFFF).copy(alpha = 0.55f),
    stopRed = Color(0xFFE04B3E),
    topBevel = Color(0xFFFFFFFF).copy(alpha = 0.72f),
    foreground = Color(0xFF1C1F1A),
    secondaryText = Color(0xFF474D43),
    mutedText = Color(0xFF6B7166),
)

private val RetroLcdDark = RetroLcdTokens(
    canvas = Color(0xFF151816),
    gridLine = Color(0xFFA8D89E).copy(alpha = 0.045f),
    card = Color(0xFF212621),
    consoleShell = Color(0xFF1E231E),
    inputWell = Color(0xFF121512),
    border = Color(0xFF455444),
    hardShadow = Color(0xFF070907),
    lcdBg = Color(0xFF1D291E),
    lcdGrid = Color(0xFF8CF091).copy(alpha = 0.06f),
    lcdInsetShadow = Color(0xFF000000).copy(alpha = 0.55f),
    lcdInk = Color(0xFFB9F5B2),
    lcdInkMuted = Color(0xFF7CB677),
    lcdBarOn = Color(0xFF82F27A),
    lcdBarOff = Color(0xFF82F27A).copy(alpha = 0.16f),
    sendYellow = Color(0xFFF5B400),
    sendYellowInk = Color(0xFF191C16),
    sendYellowHighlight = Color(0xFFFFFFFF).copy(alpha = 0.42f),
    stopRed = Color(0xFFE8564A),
    topBevel = Color(0xFFFFFFFF).copy(alpha = 0.10f),
    foreground = Color(0xFFE5ECE0),
    secondaryText = Color(0xFFA2B39E),
    mutedText = Color(0xFF768872),
)

fun retroLcdTokens(dark: Boolean): RetroLcdTokens = if (dark) RetroLcdDark else RetroLcdLight

fun applyRetroLcdPalette(base: KeyCodePalette, dark: Boolean): KeyCodePalette {
    val t = retroLcdTokens(dark)
    return base.copy(
        canvas = t.canvas,
        chrome = t.consoleShell,
        card = t.card,
        cardAlt = if (dark) Color(0xFF1B201B) else Color(0xFFEAE6D9),
        groupedCard = t.card,
        composer = t.consoleShell,
        border = t.border,
        separator = if (dark) Color(0xFF344033) else Color(0xFFC2BDB0),
        foreground = t.foreground,
        secondaryText = t.secondaryText,
        mutedText = t.mutedText,
        accent = if (dark) Color(0xFFF5B400) else Color(0xFF232721),
        onAccent = if (dark) Color(0xFF191C16) else Color(0xFFF5F3EA),
        accentSoft = if (dark) Color(0xFF2A3629) else Color(0xFFD5DCC6),
        onAccentSoft = if (dark) Color(0xFFB9F5B2) else Color(0xFF1B2416),
        prominentAction = t.sendYellow,
        onProminentAction = t.sendYellowInk,
        userBubble = if (dark) Color(0xFF232A23) else Color(0xFFFFFEF9),
        userBubbleText = t.foreground,
        codeBackground = if (dark) Color(0xFF101310) else Color(0xFFF0EDE2),
        success = if (dark) Color(0xFF7CE876) else Color(0xFF1E7B34),
        warning = if (dark) Color(0xFFF5B400) else Color(0xFFB4690E),
        danger = t.stopRed,
    )
}

/**
 * Playdate × Casio 掌机网格底纹画布：零模糊、零分配、120Hz 稳帧。
 */
fun Modifier.retroGridCanvas(dark: Boolean): Modifier =
    this.drawWithCache {
        val t = retroLcdTokens(dark)
        val step = 12.dp.toPx()
        onDrawBehind {
            drawRect(t.canvas)
            var x = 0f
            while (x <= size.width) {
                drawLine(t.gridLine, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f)
                x += step
            }
            var y = 0f
            while (y <= size.height) {
                drawLine(t.gridLine, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
                y += step
            }
        }
    }

/**
 * S1-B 2dp 硬像素描边 + 硬偏移阴影物理容器（零模糊，按下可收缩影距）。
 */
fun Modifier.retroHardBox(
    cornerRadius: Dp = 6.dp,
    backgroundColor: Color,
    borderColor: Color,
    shadowColor: Color,
    borderWidth: Dp = 1.75.dp,
    shadowOffsetX: Dp = 2.dp,
    shadowOffsetY: Dp = 2.5.dp,
    topBevelColor: Color = Color.Transparent,
): Modifier {
    val shape = RoundedCornerShape(cornerRadius)
    return this
        .drawBehind {
            val r = cornerRadius.toPx()
            val ox = shadowOffsetX.toPx()
            val oy = shadowOffsetY.toPx()
            if (ox != 0f || oy != 0f) {
                drawRoundRect(
                    color = shadowColor,
                    topLeft = Offset(ox, oy),
                    size = size,
                    cornerRadius = CornerRadius(r, r),
                )
            }
        }
        .clip(shape)
        .background(backgroundColor)
        .drawWithContent {
            drawContent()
            if (topBevelColor.alpha > 0f) {
                val inset = borderWidth.toPx()
                drawLine(
                    color = topBevelColor,
                    start = Offset(inset, inset + 0.5.dp.toPx()),
                    end = Offset(size.width - inset, inset + 0.5.dp.toPx()),
                    strokeWidth = 1.2.dp.toPx(),
                )
            }
        }
        .border(borderWidth, borderColor, shape)
}

/**
 * 标志性灰绿反射式 LCD 点阵副屏（浅色：#C8D2B6；深色：#1D291E 夜光背光）。
 */
fun Modifier.retroLcdScreen(
    dark: Boolean,
    cornerRadius: Dp = 5.dp,
    borderWidth: Dp = 1.75.dp,
    hardShadowOffset: Dp = 0.dp,
): Modifier {
    val t = retroLcdTokens(dark)
    val shape = RoundedCornerShape(cornerRadius)
    return this
        .then(
            if (hardShadowOffset > 0.dp) {
                Modifier.drawBehind {
                    val r = cornerRadius.toPx()
                    val off = hardShadowOffset.toPx()
                    drawRoundRect(
                        color = t.hardShadow,
                        topLeft = Offset(off, off),
                        size = size,
                        cornerRadius = CornerRadius(r, r),
                    )
                }
            } else {
                Modifier
            },
        )
        .clip(shape)
        .drawWithCache {
            val step = 3.dp.toPx()
            val insetDepth = 2.dp.toPx()
            onDrawBehind {
                drawRect(t.lcdBg)
                // 3dp 点阵像素格栅
                var x = step
                while (x < size.width) {
                    drawLine(t.lcdGrid, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f)
                    x += step
                }
                var y = step
                while (y < size.height) {
                    drawLine(t.lcdGrid, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
                    y += step
                }
                // 上沿与左沿真实内凹投影
                drawRect(
                    color = t.lcdInsetShadow,
                    topLeft = Offset.Zero,
                    size = Size(size.width, insetDepth),
                )
                drawRect(
                    color = t.lcdInsetShadow,
                    topLeft = Offset(0f, insetDepth),
                    size = Size(insetDepth, (size.height - insetDepth).coerceAtLeast(0f)),
                )
            }
        }
        .border(borderWidth, t.border, shape)
}

/**
 * 内凹纸质/像素书写输入槽（带顶/左硬内影与 1.75dp 像素边框）。
 */
fun Modifier.retroInputWell(
    dark: Boolean,
    cornerRadius: Dp = 5.dp,
): Modifier {
    val t = retroLcdTokens(dark)
    val shape = RoundedCornerShape(cornerRadius)
    return this
        .clip(shape)
        .drawWithCache {
            val inset = 2.dp.toPx()
            val shadow = if (dark) Color.Black.copy(alpha = 0.65f) else Color.Black.copy(alpha = 0.11f)
            onDrawBehind {
                drawRect(t.inputWell)
                drawRect(shadow, topLeft = Offset.Zero, size = Size(size.width, inset))
                drawRect(shadow, topLeft = Offset(0f, inset), size = Size(inset, (size.height - inset).coerceAtLeast(0f)))
            }
        }
        .border(1.75.dp, t.border, shape)
}

/**
 * 虚线像素框（用于 LCD 诊断抽屉内的次级模型组分组框）。
 */
fun Modifier.retroDashedBorder(
    color: Color,
    cornerRadius: Dp = 4.dp,
    strokeWidth: Dp = 1.25.dp,
): Modifier =
    this.drawWithCache {
        val stroke = Stroke(
            width = strokeWidth.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()), 0f),
        )
        val r = cornerRadius.toPx()
        onDrawWithContent {
            drawContent()
            drawRoundRect(
                color = color,
                cornerRadius = CornerRadius(r, r),
                style = stroke,
            )
        }
    }

/**
 * 12 格独立像素块 LCD 进度条（[██████████░░]）。
 */
@Composable
fun PixelSegmentBar(
    fraction: Double,
    onColor: Color,
    offColor: Color,
    modifier: Modifier = Modifier,
    segments: Int = 12,
    height: Dp = 8.dp,
) {
    val clamped = fraction.coerceIn(0.0, 1.0)
    val filled = kotlin.math.round(clamped * segments).toInt().coerceIn(0, segments)
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(height),
    ) {
        val gap = 2.dp.toPx()
        val totalGap = gap * (segments - 1)
        val segW = ((size.width - totalGap) / segments).coerceAtLeast(2f)
        val r = 1.dp.toPx()
        for (i in 0 until segments) {
            val x = i * (segW + gap)
            drawRoundRect(
                color = if (i < filled) onColor else offColor,
                topLeft = Offset(x, 0f),
                size = Size(segW, size.height),
                cornerRadius = CornerRadius(r, r),
            )
        }
    }
}
