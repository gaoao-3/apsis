package dev.keycode.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt
import dev.keycode.app.data.UiMaterialStyle
import dev.keycode.app.ui.theme.KeyCodePalette
import dev.keycode.app.ui.theme.LocalKeyCodePalette

val LocalUiMaterialStyle = staticCompositionLocalOf { UiMaterialStyle.RETRO_LCD }
val LocalRetroLcdTokens = staticCompositionLocalOf { RetroLcdLight }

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

@Composable
fun retroLcdTokens(dark: Boolean): RetroLcdTokens = LocalRetroLcdTokens.current

/**
 * 按当前主题色板动态派生 Retro LCD 掌机令牌：
 * - 当处于默认 `T3_CODE` 且无自定义覆盖时，完整保留经典 Playdate × Casio 灰绿反射式 LCD 配色；
 * - 当用户切换任意主题预设（Ocean / Grove / Ember / Iris / Material You / 自定义）或调色盘覆盖时，
 *   保持掌机硬像素描边/点阵网格/内凹 LCD 几何质感，同时让画布、卡片、LCD 屏与实体主按钮完整响应新主题色。
 */
fun deriveRetroLcdTokens(
    palette: KeyCodePalette,
    dark: Boolean,
    useClassicRetroPalette: Boolean,
): RetroLcdTokens {
    if (useClassicRetroPalette) return if (dark) RetroLcdDark else RetroLcdLight
    val consoleShell = if (dark) {
        lerp(palette.card, palette.canvas, 0.32f)
    } else {
        lerp(palette.cardAlt, palette.canvas, 0.42f)
    }
    val inputWell = if (dark) {
        lerp(palette.canvas, Color.Black, 0.30f)
    } else {
        lerp(palette.card, Color.White, 0.65f)
    }
    val border = if (dark) {
        lerp(palette.border, palette.accent, 0.32f).copy(alpha = 0.88f)
    } else {
        lerp(palette.foreground, palette.accent, 0.18f).copy(alpha = 0.86f)
    }
    val hardShadow = if (dark) {
        Color(0xFF060708)
    } else {
        lerp(palette.foreground, Color.Black, 0.35f)
    }
    val lcdBg = if (dark) {
        lerp(palette.canvas, palette.accent, 0.16f)
    } else {
        lerp(palette.accentSoft, palette.cardAlt, 0.35f)
    }
    val lcdInk = if (dark) {
        lerp(palette.foreground, palette.accent, 0.28f)
    } else {
        lerp(palette.foreground, palette.accent, 0.16f)
    }
    val lcdBarOn = if (dark) {
        lerp(palette.accent, Color.White, 0.18f)
    } else {
        palette.accent
    }
    return RetroLcdTokens(
        canvas = palette.canvas,
        gridLine = (if (dark) palette.accent else palette.foreground).copy(alpha = if (dark) 0.06f else 0.055f),
        card = palette.card,
        consoleShell = consoleShell,
        inputWell = inputWell,
        border = border,
        hardShadow = hardShadow,
        lcdBg = lcdBg,
        lcdGrid = (if (dark) palette.accent else palette.foreground).copy(alpha = 0.075f),
        lcdInsetShadow = if (dark) Color.Black.copy(alpha = 0.55f) else palette.foreground.copy(alpha = 0.18f),
        lcdInk = lcdInk,
        lcdInkMuted = palette.secondaryText,
        lcdBarOn = lcdBarOn,
        lcdBarOff = palette.accent.copy(alpha = 0.18f),
        sendYellow = palette.accent,
        sendYellowInk = palette.onAccent,
        sendYellowHighlight = Color.White.copy(alpha = if (dark) 0.36f else 0.48f),
        stopRed = palette.danger,
        topBevel = Color.White.copy(alpha = if (dark) 0.10f else 0.68f),
        foreground = palette.foreground,
        secondaryText = palette.secondaryText,
        mutedText = palette.mutedText,
    )
}

fun applyRetroLcdPalette(
    base: KeyCodePalette,
    dark: Boolean,
    useClassicRetroPalette: Boolean = true,
): KeyCodePalette {
    val t = deriveRetroLcdTokens(base, dark, useClassicRetroPalette)
    if (!useClassicRetroPalette) {
        return base.copy(
            chrome = t.consoleShell,
            composer = t.consoleShell,
            border = t.border,
            prominentAction = t.sendYellow,
            onProminentAction = t.sendYellowInk,
        )
    }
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
 * 进程级平铺网格 ShaderBrush 缓存：将原先每帧 116~227 次 drawLine 合并为 1 次 GPU 平铺 drawRect，
 * 显著降低 Retro LCD 画布与副屏在 120Hz 滚动/抽屉弹入/路由转场期间的 UI 线程 draw 指令开销。
 */
private object RetroGridTileCache {
    private val cache = ConcurrentHashMap<Long, ShaderBrush>()

    fun clear(): Int {
        val count = cache.size
        cache.clear()
        return count
    }

    fun getOrCreate(stepPx: Int, lineColor: Color): ShaderBrush {
        val safeStep = stepPx.coerceIn(4, 128)
        val argb = lineColor.toArgb()
        val key = (safeStep.toLong() shl 32) or (argb.toLong() and 0xFFFF_FFFFL)
        if (cache.size > 24 && !cache.containsKey(key)) {
            cache.clear()
        }
        return cache.getOrPut(key) {
            val bmp = android.graphics.Bitmap.createBitmap(
                safeStep,
                safeStep,
                android.graphics.Bitmap.Config.ARGB_8888,
            )
            val canvas = android.graphics.Canvas(bmp)
            val paint = android.graphics.Paint().apply {
                color = argb
                strokeWidth = 1f
                isAntiAlias = false
            }
            // 上沿 1px 横线 + 左沿 1px 竖线，平铺后与原 while(x/y += step) 格栅像素级一致
            canvas.drawLine(0f, 0.5f, safeStep.toFloat(), 0.5f, paint)
            canvas.drawLine(0.5f, 0f, 0.5f, safeStep.toFloat(), paint)
            val img: ImageBitmap = bmp.asImageBitmap()
            ShaderBrush(ImageShader(img, TileMode.Repeated, TileMode.Repeated))
        }
    }
}

internal fun clearRetroGridTileCache(): Int = RetroGridTileCache.clear()

/**
 * Playdate × Casio 掌机网格底纹画布：GPU 纹理平铺、零模糊、1 次 drawRect 稳帧 120Hz。
 */
@Composable
fun Modifier.retroGridCanvas(dark: Boolean): Modifier {
    val t = retroLcdTokens(dark)
    return this.drawWithCache {
        val stepPx = 12.dp.toPx().roundToInt().coerceAtLeast(4)
        val gridBrush = RetroGridTileCache.getOrCreate(stepPx, t.gridLine)
        onDrawBehind {
            drawRect(t.canvas)
            drawRect(gridBrush)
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
@Composable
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
            val stepPx = 3.dp.toPx().roundToInt().coerceAtLeast(4)
            val insetDepth = 2.dp.toPx()
            val lcdGridBrush = RetroGridTileCache.getOrCreate(stepPx, t.lcdGrid)
            onDrawBehind {
                drawRect(t.lcdBg)
                // 3dp 点阵像素格栅（单次 GPU 平铺绘制，替代 ~227 次 drawLine）
                drawRect(lcdGridBrush)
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
@Composable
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

/**
 * 统一的双材质底部抽屉壳层：
 * - RETRO_LCD：使用 consoleShell 底色、12dp 硬朗像素顶角与 40x4dp 像素拖柄
 * - GLASS：使用 canvas 底色、24dp 柔和顶角与药丸拖柄
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ApsisModalBottomSheet(
    onDismissRequest: () -> Unit,
    sheetState: SheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    modifier: Modifier = Modifier,
    showDragHandle: Boolean = true,
    glassContainerColor: Color? = null,
    retroContainerColor: Color? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val dark = palette.canvas.luminance() < 0.18f
    val style = LocalUiMaterialStyle.current
    val isRetro = style == UiMaterialStyle.RETRO_LCD
    val isSkeuo = style == UiMaterialStyle.SKEUOMORPHIC
    val isHakimi = style == UiMaterialStyle.ANIME_HAKIMI
    val retro = retroLcdTokens(dark)
    val skeuo = skeuoTokens(dark)
    val hakimi = hakimiTokens(dark)
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        modifier = modifier,
        containerColor = when {
            isRetro -> retroContainerColor ?: retro.consoleShell
            isSkeuo -> skeuo.consoleTop
            isHakimi -> hakimi.canvas
            else -> glassContainerColor ?: palette.canvas
        },
        contentColor = palette.foreground,
        shape = RoundedCornerShape(
            topStart = if (isRetro) 12.dp else if (isSkeuo) 20.dp else 24.dp,
            topEnd = if (isRetro) 12.dp else if (isSkeuo) 20.dp else 24.dp,
        ),
        dragHandle = if (showDragHandle) {
            {
                Box(
                    modifier = Modifier
                        .padding(top = 10.dp, bottom = 6.dp)
                        .width(if (isRetro) 40.dp else if (isSkeuo) 44.dp else 36.dp)
                        .height(4.dp)
                        .clip(RoundedCornerShape(if (isRetro) 1.dp else 2.dp))
                        .background(
                            when {
                                isRetro -> retro.border
                                isSkeuo -> skeuo.grooveLine
                                isHakimi -> hakimi.auroraEnd.copy(alpha = 0.65f)
                                else -> palette.separator
                            },
                        ),
                )
            }
        } else {
            null
        },
        content = content,
    )
}

/**
 * 底部抽屉内部统一四材质卡片：
 * - RETRO_LCD：硬描边硬阴影像素盒
 * - SKEUOMORPHIC：精工拟物金属凸起面板（顶部镜面高光 + 双层物理落影）
 * - ANIME_HAKIMI：哈基米二次元星芒赛璐璐卡片
 * - LIQUID_GLASS：柔和圆角边框卡
 */
@Composable
fun Modifier.apsisSheetCard(
    glassCornerRadius: Dp = 16.dp,
    accentBorder: Color? = null,
): Modifier {
    val palette = LocalKeyCodePalette.current
    val dark = palette.canvas.luminance() < 0.18f
    return when (LocalUiMaterialStyle.current) {
        UiMaterialStyle.RETRO_LCD -> {
            val retro = retroLcdTokens(dark)
            this.retroHardBox(
                cornerRadius = 6.dp,
                backgroundColor = retro.card,
                borderColor = accentBorder ?: retro.border,
                shadowColor = retro.hardShadow,
                borderWidth = 1.5.dp,
                shadowOffsetX = 1.5.dp,
                shadowOffsetY = 2.dp,
                topBevelColor = retro.topBevel,
            )
        }
        UiMaterialStyle.SKEUOMORPHIC -> {
            this.skeuoRaisedPlate(
                cornerRadius = 14.dp,
                dark = dark,
                accentBorder = accentBorder,
                shadowDepth = 2.5.dp,
            )
        }
        UiMaterialStyle.ANIME_HAKIMI -> {
            this.hakimiAnimeCard(
                cornerRadius = 16.dp,
                dark = dark,
                accentBorder = accentBorder,
                shadowOffsetY = 2.5.dp,
            )
        }
        UiMaterialStyle.LIQUID_GLASS -> {
            val shape = RoundedCornerShape(glassCornerRadius)
            this
                .clip(shape)
                .background(palette.card)
                .border(0.75.dp, accentBorder ?: palette.border, shape)
        }
    }
}
