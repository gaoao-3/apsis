package dev.keycode.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.keycode.app.ui.theme.KeyCodePalette
import java.util.concurrent.ConcurrentHashMap

/**
 * 精工拟物（Braun × Teenage Engineering 阳极氧化硬件）材质令牌。
 * 全程采用纯 Compose 渐变 + Canvas 光影绘制，严禁实时模糊（blur），锁稳 120Hz 满帧。
 */
@Immutable
data class SkeuoTokens(
    val chassisBg: Color,
    val chassisGrainDark: Color,
    val chassisGrainLight: Color,
    val plateTop: Color,
    val plateBottom: Color,
    val consoleTop: Color,
    val consoleBottom: Color,
    val wellTop: Color,
    val wellBottom: Color,
    val border: Color,
    val bevelHighlight: Color,
    val contactShadow: Color,
    val ambientShadow: Color,
    val insetShadow: Color,
    val insetReflect: Color,
    val keyCapTop: Color,
    val keyCapBottom: Color,
    val keyCapInk: Color,
    val keyCapBevel: Color,
    val stopKeyTop: Color,
    val stopKeyBottom: Color,
    val grooveLine: Color,
)

private val SkeuoBraunLight = SkeuoTokens(
    chassisBg = Color(0xFFE6E3DC),
    chassisGrainDark = Color(0xFF1A1916).copy(alpha = 0.032f),
    chassisGrainLight = Color.White.copy(alpha = 0.065f),
    plateTop = Color(0xFFF9F8F4),
    plateBottom = Color(0xFFECEAE3),
    consoleTop = Color(0xFFF1EFE9),
    consoleBottom = Color(0xFFE1DDD4),
    wellTop = Color(0xFFDAD6CC),
    wellBottom = Color(0xFFE6E3DA),
    border = Color(0xFFBBB6AA),
    bevelHighlight = Color.White.copy(alpha = 0.90f),
    contactShadow = Color(0xFF28251E).copy(alpha = 0.20f),
    ambientShadow = Color(0xFF28251E).copy(alpha = 0.09f),
    insetShadow = Color(0xFF26231C).copy(alpha = 0.24f),
    insetReflect = Color.White.copy(alpha = 0.80f),
    keyCapTop = Color(0xFFF46A1E),
    keyCapBottom = Color(0xFFC94406),
    keyCapInk = Color.White,
    keyCapBevel = Color.White.copy(alpha = 0.48f),
    stopKeyTop = Color(0xFFE0483E),
    stopKeyBottom = Color(0xFFB32A22),
    grooveLine = Color(0xFF26231C).copy(alpha = 0.14f),
)

private val SkeuoBraunDark = SkeuoTokens(
    chassisBg = Color(0xFF18191C),
    chassisGrainDark = Color.Black.copy(alpha = 0.14f),
    chassisGrainLight = Color.White.copy(alpha = 0.028f),
    plateTop = Color(0xFF2B2E34),
    plateBottom = Color(0xFF202227),
    consoleTop = Color(0xFF25282D),
    consoleBottom = Color(0xFF1A1C20),
    wellTop = Color(0xFF101114),
    wellBottom = Color(0xFF16181C),
    border = Color(0xFF3E424C),
    bevelHighlight = Color.White.copy(alpha = 0.14f),
    contactShadow = Color.Black.copy(alpha = 0.62f),
    ambientShadow = Color.Black.copy(alpha = 0.34f),
    insetShadow = Color.Black.copy(alpha = 0.72f),
    insetReflect = Color.White.copy(alpha = 0.09f),
    keyCapTop = Color(0xFFFF7A38),
    keyCapBottom = Color(0xFFD64B0C),
    keyCapInk = Color(0xFF190900),
    keyCapBevel = Color.White.copy(alpha = 0.36f),
    stopKeyTop = Color(0xFFE8564D),
    stopKeyBottom = Color(0xFFB32F28),
    grooveLine = Color.Black.copy(alpha = 0.45f),
)

val LocalSkeuoTokens = staticCompositionLocalOf { SkeuoBraunLight }

@Composable
fun skeuoTokens(dark: Boolean): SkeuoTokens = LocalSkeuoTokens.current

/**
 * 按当前主题色板动态派生精工拟物材质令牌：
 * - 当处于 `BRAUN_STUDIO` 或默认 `T3_CODE` 且无覆盖时，呈现经典博朗暖银/阳极黑 + 国际橙机械键；
 * - 切换任意其他色板（Graphite / Ocean / Grove / Ember / Iris / Custom）时，完整保留阳极氧化微颗粒、
 *   倒角金属高光与物理机械按键光影，同时自动融色为对应色板。
 */
fun deriveSkeuoTokens(
    palette: KeyCodePalette,
    dark: Boolean,
    useClassicBraun: Boolean = false,
): SkeuoTokens {
    if (useClassicBraun) return if (dark) SkeuoBraunDark else SkeuoBraunLight
    val plateTop = if (dark) {
        lerp(palette.cardAlt, Color.White, 0.055f)
    } else {
        lerp(palette.card, Color.White, 0.62f)
    }
    val plateBottom = if (dark) {
        lerp(palette.card, Color.Black, 0.12f)
    } else {
        lerp(palette.card, palette.canvas, 0.48f)
    }
    val consoleTop = if (dark) {
        lerp(palette.card, palette.canvas, 0.20f)
    } else {
        lerp(palette.cardAlt, palette.canvas, 0.32f)
    }
    val consoleBottom = if (dark) {
        lerp(palette.canvas, Color.Black, 0.12f)
    } else {
        lerp(palette.canvas, Color.Black, 0.055f)
    }
    val wellTop = if (dark) {
        lerp(palette.canvas, Color.Black, 0.40f)
    } else {
        lerp(palette.canvas, Color.Black, 0.085f)
    }
    val wellBottom = if (dark) {
        lerp(palette.canvas, Color.Black, 0.18f)
    } else {
        lerp(palette.card, palette.canvas, 0.65f)
    }
    val border = if (dark) {
        lerp(palette.border, Color.White, 0.14f).copy(alpha = 0.85f)
    } else {
        lerp(palette.border, palette.foreground, 0.22f).copy(alpha = 0.72f)
    }
    val keyCapTop = lerp(palette.accent, Color.White, if (dark) 0.14f else 0.18f)
    val keyCapBottom = lerp(palette.accent, Color.Black, if (dark) 0.22f else 0.16f)
    return SkeuoTokens(
        chassisBg = palette.canvas,
        chassisGrainDark = if (dark) Color.Black.copy(alpha = 0.13f) else palette.foreground.copy(alpha = 0.028f),
        chassisGrainLight = Color.White.copy(alpha = if (dark) 0.026f else 0.06f),
        plateTop = plateTop,
        plateBottom = plateBottom,
        consoleTop = consoleTop,
        consoleBottom = consoleBottom,
        wellTop = wellTop,
        wellBottom = wellBottom,
        border = border,
        bevelHighlight = Color.White.copy(alpha = if (dark) 0.13f else 0.86f),
        contactShadow = if (dark) Color.Black.copy(alpha = 0.60f) else palette.foreground.copy(alpha = 0.18f),
        ambientShadow = if (dark) Color.Black.copy(alpha = 0.30f) else palette.foreground.copy(alpha = 0.08f),
        insetShadow = if (dark) Color.Black.copy(alpha = 0.70f) else palette.foreground.copy(alpha = 0.22f),
        insetReflect = Color.White.copy(alpha = if (dark) 0.085f else 0.78f),
        keyCapTop = keyCapTop,
        keyCapBottom = keyCapBottom,
        keyCapInk = palette.onAccent,
        keyCapBevel = Color.White.copy(alpha = if (dark) 0.34f else 0.46f),
        stopKeyTop = lerp(palette.danger, Color.White, 0.12f),
        stopKeyBottom = lerp(palette.danger, Color.Black, 0.22f),
        grooveLine = if (dark) Color.Black.copy(alpha = 0.42f) else palette.foreground.copy(alpha = 0.13f),
    )
}

fun applySkeuoPalette(
    base: KeyCodePalette,
    dark: Boolean,
    useClassicBraun: Boolean = false,
): KeyCodePalette {
    val t = deriveSkeuoTokens(base, dark, useClassicBraun)
    if (!useClassicBraun) {
        return base.copy(
            chrome = t.consoleTop,
            composer = t.consoleTop,
            border = t.border,
            prominentAction = t.keyCapTop,
            onProminentAction = t.keyCapInk,
        )
    }
    return base.copy(
        canvas = t.chassisBg,
        chrome = t.consoleTop,
        card = t.plateTop,
        cardAlt = t.plateBottom,
        groupedCard = t.plateBottom,
        composer = t.consoleTop,
        border = t.border,
        separator = if (dark) Color(0xFF2F3239) else Color(0xFFCECAC0),
        foreground = if (dark) Color(0xFFECEAE4) else Color(0xFF1D1E1C),
        secondaryText = if (dark) Color(0xFFB5B2AA) else Color(0xFF4F4E49),
        mutedText = if (dark) Color(0xFF83817B) else Color(0xFF7A7870),
        accent = if (dark) Color(0xFFFF6D2B) else Color(0xFFE5530A),
        onAccent = if (dark) Color(0xFF1A0A00) else Color.White,
        accentSoft = if (dark) Color(0xFF432417) else Color(0xFFF8E0D2),
        onAccentSoft = if (dark) Color(0xFFFFC5A8) else Color(0xFF7B2800),
        prominentAction = t.keyCapTop,
        onProminentAction = t.keyCapInk,
        userBubble = if (dark) Color(0xFF2C2F36) else Color(0xFFF6F4EE),
        userBubbleText = if (dark) Color(0xFFF0EEE8) else Color(0xFF1D1E1C),
        codeBackground = t.wellTop,
        success = if (dark) Color(0xFF56C987) else Color(0xFF2B7A4B),
        warning = if (dark) Color(0xFFF4B740) else Color(0xFFC26A08),
        danger = if (dark) Color(0xFFFF6B63) else Color(0xFFC9342B),
        dangerSoft = if (dark) Color(0xFF432120) else Color(0xFFF7DCD9),
        onDangerSoft = if (dark) Color(0xFFFFB4AF) else Color(0xFF8C1D18),
    )
}

/**
 * 进程级 GPU 平铺阳极氧化喷砂微颗粒纹理缓存：
 * 预生成 64x64 确定性微颗粒贴图并封装为 ShaderBrush，每帧仅 1 次 drawRect，120Hz 零卡顿。
 */
private object SkeuoGrainTileCache {
    private val cache = ConcurrentHashMap<Long, ShaderBrush>()

    fun brush(bg: Color, darkDot: Color, lightDot: Color): ShaderBrush {
        val key = (bg.toArgb().toLong() and 0xFFFFFFFFL) xor
            ((darkDot.toArgb().toLong() and 0xFFFFFFFFL) shl 21) xor
            ((lightDot.toArgb().toLong() and 0xFFFFFFFFL) shl 42)
        return cache.getOrPut(key) {
            if (cache.size > 16) cache.clear()
            ShaderBrush(
                ImageShader(
                    image = createAnodizedGrainTile(bg, darkDot, lightDot),
                    tileModeX = TileMode.Repeated,
                    tileModeY = TileMode.Repeated,
                ),
            )
        }
    }

    private fun createAnodizedGrainTile(bg: Color, darkDot: Color, lightDot: Color): ImageBitmap {
        val size = 64
        val bmp = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888)
        val pixels = IntArray(size * size)
        val bgArgb = bg.toArgb()
        val darkArgb = compositeOver(darkDot.toArgb(), bgArgb)
        val lightArgb = compositeOver(lightDot.toArgb(), bgArgb)
        var seed = 0x51A7F3C9L
        for (i in pixels.indices) {
            seed = (seed * 6364136223846793005L + 1442695040888963407L)
            val roll = ((seed ushr 33) and 0xFFL).toInt()
            pixels[i] = when {
                roll < 26 -> darkArgb
                roll > 232 -> lightArgb
                else -> bgArgb
            }
        }
        bmp.setPixels(pixels, 0, size, 0, 0, size, size)
        return bmp.asImageBitmap()
    }

    private fun compositeOver(fg: Int, bg: Int): Int {
        val a = ((fg ushr 24) and 0xFF) / 255f
        val inv = 1f - a
        val r = (((fg ushr 16) and 0xFF) * a + ((bg ushr 16) and 0xFF) * inv).toInt().coerceIn(0, 255)
        val g = (((fg ushr 8) and 0xFF) * a + ((bg ushr 8) and 0xFF) * inv).toInt().coerceIn(0, 255)
        val b = ((fg and 0xFF) * a + (bg and 0xFF) * inv).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }
}

/** 阳极氧化喷砂金属机身画布（单次 GPU 平铺绘制，零实时模糊）。 */
@Composable
fun Modifier.skeuoChassisCanvas(dark: Boolean): Modifier {
    val t = skeuoTokens(dark)
    return this.drawWithCache {
        val brush = SkeuoGrainTileCache.brush(t.chassisBg, t.chassisGrainDark, t.chassisGrainLight)
        onDrawBehind {
            drawRect(brush = brush)
        }
    }
}

/**
 * 精工拟物凸起金属面板：
 * - 双层物理落影（近距接触影 + 柔和环境落影，纯几何偏移无 blur）
 * - 顶亮底暗金属漫反射渐变
 * - 1dp 金属倒角外框 + 顶部 1.25dp 镜面高光棱线
 */
@Composable
fun Modifier.skeuoRaisedPlate(
    cornerRadius: Dp = 14.dp,
    dark: Boolean = false,
    surfaceTop: Color? = null,
    surfaceBottom: Color? = null,
    accentBorder: Color? = null,
    shadowDepth: Dp = 3.dp,
): Modifier {
    val t = skeuoTokens(dark)
    val topCol = surfaceTop ?: t.plateTop
    val botCol = surfaceBottom ?: t.plateBottom
    val rimCol = accentBorder ?: t.border
    return this.drawWithCache {
        val r = cornerRadius.toPx()
        val cr = CornerRadius(r, r)
        val strokePx = 1.dp.toPx()
        val depthPx = shadowDepth.toPx()
        val bodyBrush = Brush.verticalGradient(listOf(topCol, botCol))
        val bevelInset = (r * 0.45f).coerceAtLeast(4.dp.toPx())
        onDrawBehind {
            if (depthPx > 0f) {
                // 柔和环境落影
                drawRoundRect(
                    color = t.ambientShadow,
                    topLeft = Offset(0f, depthPx * 1.15f),
                    size = size,
                    cornerRadius = cr,
                )
                // 紧贴边缘的物理接触影
                drawRoundRect(
                    color = t.contactShadow,
                    topLeft = Offset(0f, depthPx * 0.48f),
                    size = size,
                    cornerRadius = cr,
                )
            }
            // 金属面板本体渐变
            drawRoundRect(
                brush = bodyBrush,
                topLeft = Offset.Zero,
                size = size,
                cornerRadius = cr,
            )
            // 顶棱镜面高光线
            if (size.width > bevelInset * 2f) {
                drawLine(
                    color = t.bevelHighlight,
                    start = Offset(bevelInset, strokePx * 1.1f),
                    end = Offset(size.width - bevelInset, strokePx * 1.1f),
                    strokeWidth = 1.25.dp.toPx(),
                )
            }
            // 倒角外描边
            drawRoundRect(
                color = rimCol,
                topLeft = Offset(strokePx / 2f, strokePx / 2f),
                size = Size(
                    (size.width - strokePx).coerceAtLeast(0f),
                    (size.height - strokePx).coerceAtLeast(0f),
                ),
                cornerRadius = cr,
                style = Stroke(width = strokePx),
            )
        }
    }
}

/**
 * 精工拟物物理内凹槽（输入框井 / 代码槽 / 数据凹窗）：
 * - 顶部内阴影渐隐 + 底部 1dp 接光反光边
 */
@Composable
fun Modifier.skeuoRecessedWell(
    cornerRadius: Dp = 10.dp,
    dark: Boolean = false,
    focused: Boolean = false,
    accentColor: Color? = null,
): Modifier {
    val t = skeuoTokens(dark)
    return this.drawWithCache {
        val r = cornerRadius.toPx()
        val cr = CornerRadius(r, r)
        val strokePx = (if (focused) 1.4.dp else 1.dp).toPx()
        val wellBrush = Brush.verticalGradient(listOf(t.wellTop, t.wellBottom))
        val topLipShadow = Brush.verticalGradient(
            colorStops = arrayOf(
                0.0f to t.insetShadow,
                0.24f to Color.Transparent,
            ),
            startY = 0f,
            endY = size.height.coerceAtLeast(24.dp.toPx()),
        )
        val rimColor = if (focused && accentColor != null) accentColor.copy(alpha = 0.82f) else t.border
        val reflectInset = (r * 0.45f).coerceAtLeast(4.dp.toPx())
        onDrawBehind {
            drawRoundRect(brush = wellBrush, topLeft = Offset.Zero, size = size, cornerRadius = cr)
            drawRoundRect(brush = topLipShadow, topLeft = Offset.Zero, size = size, cornerRadius = cr)
            // 底部接光反光唇边
            if (size.width > reflectInset * 2f) {
                drawLine(
                    color = t.insetReflect,
                    start = Offset(reflectInset, size.height - strokePx * 0.5f),
                    end = Offset(size.width - reflectInset, size.height - strokePx * 0.5f),
                    strokeWidth = 1.dp.toPx(),
                )
            }
            drawRoundRect(
                color = rimColor,
                topLeft = Offset(strokePx / 2f, strokePx / 2f),
                size = Size(
                    (size.width - strokePx).coerceAtLeast(0f),
                    (size.height - strokePx).coerceAtLeast(0f),
                ),
                cornerRadius = cr,
                style = Stroke(width = strokePx),
            )
        }
    }
}

/**
 * 实体机械键帽按钮（发送键 / 停止键 / 关键触发键）：
 * - 厚实底部键裙阴影 + 球面微光渐变 + 顶部倒角高光线
 */
@Composable
fun Modifier.skeuoTactileButton(
    cornerRadius: Dp = 10.dp,
    topColor: Color,
    bottomColor: Color,
    bevelColor: Color,
    shadowColor: Color,
    borderColor: Color,
): Modifier =
    this.drawWithCache {
        val r = cornerRadius.toPx()
        val cr = CornerRadius(r, r)
        val strokePx = 1.dp.toPx()
        val skirtPx = 2.5.dp.toPx()
        val bodyBrush = Brush.verticalGradient(listOf(topColor, bottomColor))
        val bevelInset = (r * 0.4f).coerceAtLeast(3.dp.toPx())
        onDrawBehind {
            // 厚实键帽底座阴影
            drawRoundRect(
                color = shadowColor,
                topLeft = Offset(0f, skirtPx),
                size = size,
                cornerRadius = cr,
            )
            // 键帽主体球面渐变
            drawRoundRect(
                brush = bodyBrush,
                topLeft = Offset.Zero,
                size = size,
                cornerRadius = cr,
            )
            // 顶部弧光高光线
            if (size.width > bevelInset * 2f) {
                drawLine(
                    color = bevelColor,
                    start = Offset(bevelInset, strokePx * 1.2f),
                    end = Offset(size.width - bevelInset, strokePx * 1.2f),
                    strokeWidth = 1.35.dp.toPx(),
                )
            }
            drawRoundRect(
                color = borderColor,
                topLeft = Offset(strokePx / 2f, strokePx / 2f),
                size = Size(
                    (size.width - strokePx).coerceAtLeast(0f),
                    (size.height - strokePx).coerceAtLeast(0f),
                ),
                cornerRadius = cr,
                style = Stroke(width = strokePx),
            )
        }
    }

/** 嵌入式物理 LED 状态灯珠（金属凹环 + 径向发光灯芯 + 针尖高光）。 */
@Composable
fun SkeuoIndicatorLed(
    color: Color,
    modifier: Modifier = Modifier,
    size: Dp = 8.dp,
    active: Boolean = true,
) {
    Canvas(modifier = modifier.size(size)) {
        val radius = this.size.minDimension / 2f
        val center = Offset(this.size.width / 2f, this.size.height / 2f)
        // 外圈微凹金属环
        drawCircle(
            color = Color.Black.copy(alpha = 0.35f),
            radius = radius,
            center = center,
        )
        val innerR = (radius - 0.8.dp.toPx()).coerceAtLeast(1f)
        val ledBrush = if (active) {
            Brush.radialGradient(
                colors = listOf(
                    lerp(color, Color.White, 0.45f),
                    color,
                    lerp(color, Color.Black, 0.35f),
                ),
                center = Offset(center.x - innerR * 0.25f, center.y - innerR * 0.25f),
                radius = innerR * 1.25f,
            )
        } else {
            Brush.radialGradient(
                colors = listOf(color.copy(alpha = 0.35f), color.copy(alpha = 0.18f)),
                center = center,
                radius = innerR,
            )
        }
        drawCircle(brush = ledBrush, radius = innerR, center = center)
        if (active) {
            drawCircle(
                color = Color.White.copy(alpha = 0.82f),
                radius = (innerR * 0.28f).coerceAtLeast(0.9f),
                center = Offset(center.x - innerR * 0.3f, center.y - innerR * 0.3f),
            )
        }
    }
}
