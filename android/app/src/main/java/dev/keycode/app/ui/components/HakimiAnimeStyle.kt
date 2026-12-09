package dev.keycode.app.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.core.content.ContextCompat
import dev.keycode.app.R
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.keycode.app.ui.theme.KeyCodePalette
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

/**
 * 哈基米 Gemini 二次元星穹材质令牌（参考社区 ZipZipPipe Gemini 娘经典视觉特征）：
 * - 蓝紫渐变长发（长春花蓝 → 星云紫 → 粉紫尾）+ 双丸子头 + 弯钩呆毛 + 蓝紫猫耳
 * - 左玫红 (#E0286C) × 右琥珀金 (#F5A623) 异色瞳
 * - 深星夜靛蓝礼服 × 礼服纯白 × 香槟金镶边 (#D8B56C) × 金边棱镜四芒星
 * 全程纯 Compose 渐变 + GPU 平铺星芒网点 Canvas 绘制（零实时模糊，120Hz 满帧）。
 */
@Immutable
data class HakimiTokens(
    val canvas: Color,
    val dotTint: Color,
    val starTint: Color,
    val cardBg: Color,
    val consoleBg: Color,
    val wellBg: Color,
    val border: Color,
    val goldTrim: Color,
    val popShadow: Color,
    val auroraStart: Color,
    val auroraMid: Color,
    val auroraEnd: Color,
    val catEarOuter: Color,
    val catEarInner: Color,
    val bubbleStart: Color,
    val bubbleEnd: Color,
    val pawBtnStart: Color,
    val pawBtnEnd: Color,
    val pawBtnInk: Color,
    val stopBtnStart: Color,
    val stopBtnEnd: Color,
    val glossHighlight: Color,
    val eyeLeftRuby: Color,
    val eyeRightGold: Color,
    val inkOutline: Color = Color(0xFF3B367E),
    val celShadow: Color = Color(0xFFC8C7EE),
)

private val HakimiLight = HakimiTokens(
    canvas = Color(0xFFF4F5FC),
    dotTint = Color(0xFF5D6DF5).copy(alpha = 0.065f),
    starTint = Color(0xFFD8B56C).copy(alpha = 0.24f),
    cardBg = Color(0xFFFFFFFF),
    consoleBg = Color(0xFFFCFCFF),
    wellBg = Color(0xFFEEEFFD),
    border = Color(0xFFC5C2EA),
    goldTrim = Color(0xFFD4AF62),
    popShadow = Color(0xFF3A3F8E).copy(alpha = 0.14f),
    auroraStart = Color(0xFF67D8FF),
    auroraMid = Color(0xFF6C7CF7),
    auroraEnd = Color(0xFFD98BFF),
    catEarOuter = Color(0xFF7B8DF6),
    catEarInner = Color(0xFFF9C6DA),
    bubbleStart = Color(0xFFE8EAFF),
    bubbleEnd = Color(0xFFF2E6FF),
    pawBtnStart = Color(0xFF5D6DF5),
    pawBtnEnd = Color(0xFFB36CFF),
    pawBtnInk = Color.White,
    stopBtnStart = Color(0xFFE83A79),
    stopBtnEnd = Color(0xFFC21E5A),
    glossHighlight = Color.White.copy(alpha = 0.85f),
    eyeLeftRuby = Color(0xFFE0286C),
    eyeRightGold = Color(0xFFF5A623),
    inkOutline = Color(0xFF3E3880),
    celShadow = Color(0xFFC9C7EE),
)

private val HakimiDark = HakimiTokens(
    canvas = Color(0xFF121328),
    dotTint = Color(0xFF8392FF).copy(alpha = 0.075f),
    starTint = Color(0xFFE8C97E).copy(alpha = 0.24f),
    cardBg = Color(0xFF1C1D3B),
    consoleBg = Color(0xFF1A1B38),
    wellBg = Color(0xFF0D0E1F),
    border = Color(0xFF4F5294),
    goldTrim = Color(0xFFDAB970),
    popShadow = Color(0xFF060612).copy(alpha = 0.65f),
    auroraStart = Color(0xFF7CE8FF),
    auroraMid = Color(0xFF8392FF),
    auroraEnd = Color(0xFFE096FF),
    catEarOuter = Color(0xFF6476E8),
    catEarInner = Color(0xFFF5A9C8),
    bubbleStart = Color(0xFF2B2D61),
    bubbleEnd = Color(0xFF3E2D68),
    pawBtnStart = Color(0xFF7686FF),
    pawBtnEnd = Color(0xFFC77BFF),
    pawBtnInk = Color(0xFF121330),
    stopBtnStart = Color(0xFFFF5C97),
    stopBtnEnd = Color(0xFFD12867),
    glossHighlight = Color.White.copy(alpha = 0.26f),
    eyeLeftRuby = Color(0xFFFF4D8D),
    eyeRightGold = Color(0xFFFFC947),
    inkOutline = Color(0xFF656BC4),
    celShadow = Color(0xFF070818),
)

val LocalHakimiTokens = staticCompositionLocalOf { HakimiLight }

@Composable
fun hakimiTokens(dark: Boolean): HakimiTokens = LocalHakimiTokens.current

fun deriveHakimiTokens(
    palette: KeyCodePalette,
    dark: Boolean,
    useClassicHakimi: Boolean = false,
): HakimiTokens {
    if (useClassicHakimi) return if (dark) HakimiDark else HakimiLight
    val lavenderPartner = if (dark) Color(0xFFE096FF) else Color(0xFFB36CFF)
    val skyPartner = if (dark) Color(0xFF7CE8FF) else Color(0xFF67D8FF)
    val gold = if (dark) Color(0xFFDAB970) else Color(0xFFD4AF62)
    return HakimiTokens(
        canvas = palette.canvas,
        dotTint = palette.accent.copy(alpha = if (dark) 0.075f else 0.06f),
        starTint = gold.copy(alpha = 0.22f),
        cardBg = palette.card,
        consoleBg = palette.composer,
        wellBg = if (dark) lerp(palette.canvas, Color.Black, 0.28f) else lerp(palette.accentSoft, Color.White, 0.45f),
        border = lerp(palette.border, palette.accent, if (dark) 0.35f else 0.42f).copy(alpha = 0.85f),
        goldTrim = gold,
        popShadow = if (dark) Color.Black.copy(alpha = 0.58f) else palette.accent.copy(alpha = 0.14f),
        auroraStart = skyPartner,
        auroraMid = palette.accent,
        auroraEnd = lavenderPartner,
        catEarOuter = lerp(palette.accent, Color.White, if (dark) 0.08f else 0.18f),
        catEarInner = if (dark) Color(0xFFF5A9C8) else Color(0xFFF9C6DA),
        bubbleStart = palette.userBubble,
        bubbleEnd = lerp(palette.userBubble, lavenderPartner, if (dark) 0.18f else 0.14f),
        pawBtnStart = palette.accent,
        pawBtnEnd = lerp(palette.accent, lavenderPartner, 0.55f),
        pawBtnInk = palette.onAccent,
        stopBtnStart = lerp(palette.danger, Color.White, 0.10f),
        stopBtnEnd = palette.danger,
        glossHighlight = Color.White.copy(alpha = if (dark) 0.24f else 0.82f),
        eyeLeftRuby = if (dark) Color(0xFFFF4D8D) else Color(0xFFE0286C),
        eyeRightGold = if (dark) Color(0xFFFFC947) else Color(0xFFF5A623),
        inkOutline = lerp(palette.foreground, palette.accent, if (dark) 0.48f else 0.35f).copy(alpha = if (dark) 0.82f else 0.78f),
        celShadow = if (dark) Color(0xFF070818) else lerp(palette.canvas, palette.accent, 0.22f),
    )
}

fun applyHakimiPalette(
    base: KeyCodePalette,
    dark: Boolean,
    useClassicHakimi: Boolean = false,
): KeyCodePalette {
    val t = deriveHakimiTokens(base, dark, useClassicHakimi)
    if (!useClassicHakimi) {
        return base.copy(
            chrome = t.consoleBg,
            composer = t.consoleBg,
            border = t.border,
            prominentAction = t.pawBtnStart,
            onProminentAction = t.pawBtnInk,
        )
    }
    return base.copy(
        canvas = t.canvas,
        chrome = t.consoleBg,
        card = t.cardBg,
        cardAlt = if (dark) Color(0xFF26284F) else Color(0xFFECEEFF),
        groupedCard = if (dark) Color(0xFF181934) else Color(0xFFF7F7FE),
        composer = t.consoleBg,
        border = t.border,
        separator = if (dark) Color(0xFF2F315E) else Color(0xFFE4E2F6),
        foreground = if (dark) Color(0xFFF3F4FF) else Color(0xFF1E1F42),
        secondaryText = if (dark) Color(0xFFC2C4EA) else Color(0xFF4F517D),
        mutedText = if (dark) Color(0xFF888BB8) else Color(0xFF7D7FA8),
        accent = if (dark) Color(0xFF8392FF) else Color(0xFF5D6DF5),
        onAccent = if (dark) Color(0xFF121433) else Color.White,
        accentSoft = if (dark) Color(0xFF2B2E63) else Color(0xFFE7E9FF),
        onAccentSoft = if (dark) Color(0xFFE1E4FF) else Color(0xFF282B6B),
        prominentAction = t.pawBtnStart,
        onProminentAction = t.pawBtnInk,
        userBubble = t.bubbleStart,
        userBubbleText = if (dark) Color(0xFFF5F6FF) else Color(0xFF1F2046),
        codeBackground = t.wellBg,
        success = if (dark) Color(0xFF5CE2B8) else Color(0xFF219E7A),
        warning = t.eyeRightGold,
        danger = t.eyeLeftRuby,
        dangerSoft = if (dark) Color(0xFF461D36) else Color(0xFFFFE4EE),
        onDangerSoft = if (dark) Color(0xFFFFB2CE) else Color(0xFF9E1649),
    )
}

/**
 * 进程级 GPU 平铺星穹网点 + 香槟金微星尘贴图缓存（128×128，每帧单次 drawRect）。
 */
private object HakimiStarfieldTileCache {
    private val cache = ConcurrentHashMap<Long, ShaderBrush>()

    fun brush(bg: Color, dotTint: Color, starTint: Color): ShaderBrush {
        val key = (bg.toArgb().toLong() and 0xFFFFFFFFL) xor
            ((dotTint.toArgb().toLong() and 0xFFFFFFFFL) shl 21) xor
            ((starTint.toArgb().toLong() and 0xFFFFFFFFL) shl 42)
        return cache.getOrPut(key) {
            if (cache.size > 16) cache.clear()
            ShaderBrush(
                ImageShader(
                    image = createStarfieldTile(bg, dotTint, starTint),
                    tileModeX = TileMode.Repeated,
                    tileModeY = TileMode.Repeated,
                ),
            )
        }
    }

    private fun createStarfieldTile(bg: Color, dotTint: Color, starTint: Color): ImageBitmap {
        val size = 128
        val bmp = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888)
        val pixels = IntArray(size * size)
        val bgArgb = bg.toArgb()
        val dotArgb = blendOver(dotTint.toArgb(), bgArgb)
        val starArgb = blendOver(starTint.toArgb(), bgArgb)
        pixels.fill(bgArgb)

        for (y in 0 until size step 16) {
            val xOff = if ((y / 16) % 2 == 0) 0 else 8
            for (x in xOff until size step 16) {
                pixels[y * size + x] = dotArgb
                if (x + 1 < size) pixels[y * size + x + 1] = dotArgb
                if (y + 1 < size) pixels[(y + 1) * size + x] = dotArgb
            }
        }
        drawTinySparkle(pixels, size, cx = 28, cy = 32, radius = 4, argb = starArgb)
        drawTinySparkle(pixels, size, cx = 94, cy = 90, radius = 3, argb = starArgb)

        bmp.setPixels(pixels, 0, size, 0, 0, size, size)
        return bmp.asImageBitmap()
    }

    private fun drawTinySparkle(pixels: IntArray, size: Int, cx: Int, cy: Int, radius: Int, argb: Int) {
        for (d in -radius..radius) {
            val px = cx + d
            val py = cy + d
            if (px in 0 until size) pixels[cy * size + px] = argb
            if (py in 0 until size) pixels[py * size + cx] = argb
            if (abs(d) <= 1) {
                val nx = cx + d
                val ny = cy - d
                if (nx in 0 until size && ny in 0 until size) pixels[ny * size + nx] = argb
            }
        }
    }

    private fun blendOver(fg: Int, bg: Int): Int {
        val a = ((fg ushr 24) and 0xFF) / 255f
        val inv = 1f - a
        val r = (((fg ushr 16) and 0xFF) * a + ((bg ushr 16) and 0xFF) * inv).toInt().coerceIn(0, 255)
        val g = (((fg ushr 8) and 0xFF) * a + ((bg ushr 8) and 0xFF) * inv).toInt().coerceIn(0, 255)
        val b = ((fg and 0xFF) * a + (bg and 0xFF) * inv).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }
}

/** 二次元星穹网点画布（单次 GPU 平铺绘制，120Hz 零开销）。 */
@Composable
fun Modifier.hakimiStarfieldCanvas(dark: Boolean): Modifier {
    val t = hakimiTokens(dark)
    return this.drawWithCache {
        val brush = HakimiStarfieldTileCache.brush(t.canvas, t.dotTint, t.starTint)
        onDrawBehind {
            drawRect(brush = brush)
        }
    }
}

/**
 * 绘制 ZipZipPipe Gemini 娘标志性的「赛璐璐四切面 · 香槟金镶边棱镜四芒星」：
 * 四象限分色结晶面（晴空青 / 极光白 / 星云粉紫 / 暖奶油金）+ 深靛描边 + 香槟金框，与角色发卡完全一致。
 */
private fun DrawScope.drawPrismaticGeminiStar(
    center: Offset,
    radius: Float,
    goldRim: Color,
    inkOutline: Color = Color(0xFF383070),
) {
    val inner = radius * 0.29f
    val top = Offset(center.x, center.y - radius)
    val right = Offset(center.x + radius, center.y)
    val bottom = Offset(center.x, center.y + radius)
    val left = Offset(center.x - radius, center.y)
    val tr = Offset(center.x + inner, center.y - inner)
    val br = Offset(center.x + inner, center.y + inner)
    val bl = Offset(center.x - inner, center.y + inner)
    val tl = Offset(center.x - inner, center.y - inner)

    fun drawFacet(a: Offset, b: Offset, color: Color) {
        val p = Path().apply {
            moveTo(center.x, center.y)
            lineTo(a.x, a.y)
            lineTo(b.x, b.y)
            close()
        }
        drawPath(p, color = color)
    }

    // 8 切面赛璐璐晶体折射（上青白、右金粉、下蓝紫、左冰蓝）
    drawFacet(top, tr, Color(0xFF7CE9FF))
    drawFacet(top, tl, Color(0xFFFFFFFF))
    drawFacet(right, tr, Color(0xFFFFF4C8))
    drawFacet(right, br, Color(0xFFE394FF))
    drawFacet(bottom, br, Color(0xFFB57DFF))
    drawFacet(bottom, bl, Color(0xFF6F86FF))
    drawFacet(left, bl, Color(0xFF7D8EFF))
    drawFacet(left, tl, Color(0xFF9EE7FF))

    val outline = Path().apply {
        moveTo(top.x, top.y)
        lineTo(tr.x, tr.y)
        lineTo(right.x, right.y)
        lineTo(br.x, br.y)
        lineTo(bottom.x, bottom.y)
        lineTo(bl.x, bl.y)
        lineTo(left.x, left.y)
        lineTo(tl.x, tl.y)
        close()
    }
    // 外层深靛赛璐璐描边 + 内层香槟金镶边
    drawPath(
        path = outline,
        color = inkOutline,
        style = Stroke(width = (radius * 0.24f).coerceAtLeast(1.8f), join = StrokeJoin.Round),
    )
    drawPath(
        path = outline,
        color = goldRim,
        style = Stroke(width = (radius * 0.14f).coerceAtLeast(1.1f), join = StrokeJoin.Round),
    )
    drawCircle(color = Color.White, radius = (radius * 0.14f).coerceAtLeast(1.1f), center = center)
}

/**
 * 哈基米赛璐璐动画卡片（Cel-Shaded Anime Panel）：
 * - 硬边不透明偏移投影（celShadow），清晰利落的二次元贴纸层次感
 * - 彩色深靛描边（inkOutline，与角色 SVG 线稿 #383070 同源）
 * - 顶部 2-Tone 赛璐璐高光带 + 晴空青→蓝紫→粉紫极光细饰条
 * - 可选右上角「四切面金边棱镜四芒星」徽章
 */
@Composable
fun Modifier.hakimiAnimeCard(
    cornerRadius: Dp = 18.dp,
    dark: Boolean = false,
    backgroundColor: Color? = null,
    accentBorder: Color? = null,
    shadowOffsetY: Dp = 3.dp,
    showSparkle: Boolean = false,
): Modifier {
    val t = hakimiTokens(dark)
    val bg = backgroundColor ?: t.cardBg
    val borderCol = accentBorder ?: t.inkOutline
    return this.drawWithCache {
        val r = cornerRadius.toPx()
        val cr = CornerRadius(r, r)
        val strokePx = 1.6.dp.toPx()
        val sy = shadowOffsetY.toPx()
        val sx = (sy * 0.65f).coerceAtLeast(if (sy > 0f) 1.5.dp.toPx() else 0f)
        val auroraBrush = Brush.horizontalGradient(
            listOf(Color.Transparent, t.auroraStart, t.auroraMid, t.auroraEnd, Color.Transparent),
        )
        val celSheenColor = if (dark) Color(0xFF9AA7FF).copy(alpha = 0.09f) else Color.White.copy(alpha = 0.72f)
        val slashColor = if (dark) Color(0xFFB5C4FF).copy(alpha = 0.075f) else Color.White.copy(alpha = 0.56f)
        val bottomShadeColor = if (dark) Color(0xFF0A0B1E).copy(alpha = 0.24f) else t.celShadow.copy(alpha = 0.22f)
        val halftoneColor = if (dark) t.auroraMid.copy(alpha = 0.14f) else t.inkOutline.copy(alpha = 0.11f)
        val sparkleR = 5.6.dp.toPx()
        // 预计算无 clipPath 的内切斜切光泽路径与底边坐标，避免 Skia/Vulkan 为每张卡片分配 Scratch Surface
        val inset = (r * 0.55f).coerceAtLeast(10.dp.toPx())
        val innerPadY = strokePx + 2.dp.toPx()
        val slash1 = if (size.width > 88.dp.toPx() && size.height > 30.dp.toPx()) {
            val topY = innerPadY
            val botY = (size.height - innerPadY).coerceAtLeast(topY + 4f)
            val spanH = botY - topY
            val skew = (spanH * 0.32f).coerceAtMost(22.dp.toPx())
            val x0 = (r * 0.85f + skew).coerceAtMost(size.width * 0.35f)
            val w1 = 14.dp.toPx()
            Path().apply {
                moveTo(x0, topY)
                lineTo(x0 + w1, topY)
                lineTo(x0 + w1 - skew, botY)
                lineTo(x0 - skew, botY)
                close()
            }
        } else null
        val slash2 = if (slash1 != null && size.width > 112.dp.toPx()) {
            val topY = innerPadY
            val botY = (size.height - innerPadY).coerceAtLeast(topY + 4f)
            val spanH = botY - topY
            val skew = (spanH * 0.32f).coerceAtMost(22.dp.toPx())
            val x1 = (r * 0.85f + skew).coerceAtMost(size.width * 0.35f) + 19.dp.toPx()
            val w2 = 5.dp.toPx()
            Path().apply {
                moveTo(x1, topY)
                lineTo(x1 + w2, topY)
                lineTo(x1 + w2 - skew, botY)
                lineTo(x1 - skew, botY)
                close()
            }
        } else null
        onDrawBehind {
            // 1. 赛璐璐硬边不透明偏置阴影
            if (sy > 0f) {
                drawRoundRect(
                    color = t.celShadow,
                    topLeft = Offset(sx, sy),
                    size = size,
                    cornerRadius = cr,
                )
            }
            // 2. 卡片底色
            drawRoundRect(color = bg, topLeft = Offset.Zero, size = size, cornerRadius = cr)

            // 2B. 零 clipPath 赛璐璐内部特效层（内切双斜高光带 + 底边 2-Tone 暗线 + 右下漫画网点三角）
            if (slash1 != null) drawPath(slash1, color = slashColor)
            if (slash2 != null) drawPath(slash2, color = slashColor)
            if (size.width > inset * 2f && size.height > 32.dp.toPx()) {
                drawLine(
                    color = bottomShadeColor,
                    start = Offset(inset, size.height - strokePx - 1.8.dp.toPx()),
                    end = Offset(size.width - inset, size.height - strokePx - 1.8.dp.toPx()),
                    strokeWidth = 3.dp.toPx(),
                    cap = StrokeCap.Round,
                )
            }
            if (size.width > 96.dp.toPx() && size.height > 44.dp.toPx()) {
                val step = 6.2.dp.toPx()
                val baseX = size.width - (r * 0.55f).coerceAtLeast(9.dp.toPx())
                val baseY = size.height - (r * 0.50f).coerceAtLeast(8.dp.toPx())
                for (row in 0..2) {
                    for (col in 0..(2 - row)) {
                        val cx = baseX - col * step
                        val cy = baseY - row * step
                        val dotR = (1.65f - (row + col) * 0.22f).coerceAtLeast(0.85f).dp.toPx()
                        drawCircle(color = halftoneColor, radius = dotR, center = Offset(cx, cy))
                    }
                }
            }

            // 3. 赛璐璐顶部硬切光泽带（2-tone cel shine）
            if (size.width > inset * 2f && size.height > 20.dp.toPx()) {
                drawLine(
                    color = celSheenColor,
                    start = Offset(inset, strokePx + 2.2.dp.toPx()),
                    end = Offset(size.width - inset, strokePx + 2.2.dp.toPx()),
                    strokeWidth = 2.4.dp.toPx(),
                    cap = StrokeCap.Round,
                )
                drawLine(
                    brush = auroraBrush,
                    start = Offset(inset, strokePx * 0.95f),
                    end = Offset(size.width - inset, strokePx * 0.95f),
                    strokeWidth = 1.4.dp.toPx(),
                )
            }
            // 4. 彩色赛璐璐墨线轮廓
            drawRoundRect(
                color = borderCol,
                topLeft = Offset(strokePx / 2f, strokePx / 2f),
                size = Size(
                    (size.width - strokePx).coerceAtLeast(0f),
                    (size.height - strokePx).coerceAtLeast(0f),
                ),
                cornerRadius = cr,
                style = Stroke(width = strokePx),
            )
            // 5. 四切面金边棱镜四芒星角标
            if (showSparkle && size.width > 56.dp.toPx()) {
                drawPrismaticGeminiStar(
                    center = Offset(size.width - 13.dp.toPx(), 12.dp.toPx()),
                    radius = sparkleR,
                    goldRim = t.goldTrim,
                    inkOutline = t.inkOutline,
                )
            }
        }
    }
}

/**
 * 哈基米赛璐璐悬浮药丸（顶栏胶囊 / 圆形功能按钮）：
 * 带赛璐璐硬偏置投影 + 彩色墨线 + 香槟金细内高光。
 */
@Composable
fun Modifier.hakimiCelPill(
    cornerRadius: Dp = 22.dp,
    dark: Boolean = false,
    backgroundColor: Color? = null,
    highlightGold: Boolean = false,
): Modifier {
    val t = hakimiTokens(dark)
    val bg = backgroundColor ?: t.cardBg
    val borderCol = if (highlightGold) t.goldTrim else t.inkOutline
    return this.drawWithCache {
        val r = cornerRadius.toPx().coerceAtMost(size.minDimension / 2f)
        val cr = CornerRadius(r, r)
        val strokePx = 1.55.dp.toPx()
        val sx = 1.5.dp.toPx()
        val sy = 2.2.dp.toPx()
        val topGloss = if (dark) Color.White.copy(alpha = 0.10f) else Color.White.copy(alpha = 0.82f)
        onDrawBehind {
            drawRoundRect(color = t.celShadow, topLeft = Offset(sx, sy), size = size, cornerRadius = cr)
            drawRoundRect(color = bg, topLeft = Offset.Zero, size = size, cornerRadius = cr)
            if (size.width > r * 1.4f) {
                val glossPad = (r * 0.55f).coerceAtLeast(8.dp.toPx())
                drawLine(
                    color = topGloss,
                    start = Offset(glossPad, strokePx + 2.dp.toPx()),
                    end = Offset((size.width - glossPad).coerceAtLeast(glossPad), strokePx + 2.dp.toPx()),
                    strokeWidth = 2.dp.toPx(),
                    cap = StrokeCap.Round,
                )
            }
            drawRoundRect(
                color = borderCol,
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
 * 哈基米赛璐璐对话气泡（用户气泡专用）：
 * 粉紫-长春花蓝赛璐璐渐变 + 左上角斜向动画高光切带 + 彩色墨线 + 硬偏置投影。
 */
@Composable
fun Modifier.hakimiCelBubble(
    dark: Boolean = false,
): Modifier {
    val t = hakimiTokens(dark)
    return this.drawWithCache {
        val r = 18.dp.toPx()
        val cr = CornerRadius(r, r)
        val strokePx = 1.6.dp.toPx()
        val sx = 2.dp.toPx()
        val sy = 2.8.dp.toPx()
        val bgBrush = Brush.linearGradient(
            colors = listOf(t.bubbleStart, t.bubbleEnd),
            start = Offset.Zero,
            end = Offset(size.width, size.height),
        )
        val shineCol = if (dark) Color(0xFFB3BDFF).copy(alpha = 0.14f) else Color.White.copy(alpha = 0.65f)
        val diagSlashCol = if (dark) Color(0xFFC2CEFF).copy(alpha = 0.09f) else Color.White.copy(alpha = 0.42f)
        val lowerShade = if (dark) Color(0xFF0A0C22).copy(alpha = 0.22f) else t.celShadow.copy(alpha = 0.25f)
        val bSlash = if (size.width > 68.dp.toPx() && size.height > 26.dp.toPx()) {
            val topY = strokePx + 2.dp.toPx()
            val botY = (size.height - strokePx - 2.dp.toPx()).coerceAtLeast(topY + 4f)
            val skew = ((botY - topY) * 0.30f).coerceAtMost(16.dp.toPx())
            val x0 = (r * 0.78f + skew).coerceAtMost(size.width * 0.38f)
            val w1 = 11.dp.toPx()
            Path().apply {
                moveTo(x0, topY)
                lineTo(x0 + w1, topY)
                lineTo(x0 + w1 - skew, botY)
                lineTo(x0 - skew, botY)
                close()
            }
        } else null
        onDrawBehind {
            drawRoundRect(color = t.celShadow, topLeft = Offset(sx, sy), size = size, cornerRadius = cr)
            drawRoundRect(brush = bgBrush, topLeft = Offset.Zero, size = size, cornerRadius = cr)
            // 零 clipPath 内切斜高光与底边 2-Tone 暗线（零 Scratch Surface）
            if (bSlash != null) drawPath(bSlash, color = diagSlashCol)
            if (size.width > 42.dp.toPx()) {
                drawLine(
                    color = lowerShade,
                    start = Offset(14.dp.toPx(), size.height - strokePx - 1.8.dp.toPx()),
                    end = Offset(size.width - 14.dp.toPx(), size.height - strokePx - 1.8.dp.toPx()),
                    strokeWidth = 2.6.dp.toPx(),
                    cap = StrokeCap.Round,
                )
            }
            // 赛璐璐顶部光泽条 + 左上高光点
            if (size.width > 42.dp.toPx()) {
                drawLine(
                    color = shineCol,
                    start = Offset(14.dp.toPx(), strokePx + 2.4.dp.toPx()),
                    end = Offset(size.width - 14.dp.toPx(), strokePx + 2.4.dp.toPx()),
                    strokeWidth = 2.2.dp.toPx(),
                    cap = StrokeCap.Round,
                )
            }
            drawRoundRect(
                color = t.inkOutline,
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
 * 哈基米蓝紫赛璐璐猫耳输入控制台外壳：
 * - 顶边探出**圆润毛绒贝塞尔双猫耳**（长春花蓝→粉紫渐变 + 柔粉内耳 + 白色绒毛耳簇 + 彩色墨线）
 * - 右耳根佩戴「四切面金边棱镜四芒星发卡」，左耳根点缀香槟金小星尘
 * - 外壳采用硬边赛璐璐偏置阴影 + 聚焦态香槟金双层描边
 */
@Composable
fun Modifier.hakimiCatEarComposer(
    cornerRadius: Dp = 20.dp,
    dark: Boolean = false,
    focused: Boolean = false,
): Modifier {
    val t = hakimiTokens(dark)
    // 聚焦时猫耳轻柔竖起 + 右耳棱镜星发卡舒缓微倾（仅在 draw 阶段读值，120Hz 零重组）
    val earPerkState = animateFloatAsState(
        targetValue = if (focused) 1f else 0f,
        animationSpec = spring(
            dampingRatio = 0.78f,
            stiffness = Spring.StiffnessLow,
        ),
        label = "hakimi-cat-ear-perk",
    )
    return this.drawWithCache {
        val r = cornerRadius.toPx()
        val cr = CornerRadius(r, r)
        val strokePx = (if (focused) 1.85.dp else 1.6.dp).toPx()
        val earW = 21.dp.toPx()
        val baseEarH = 12.dp.toPx()
        val perkBoost = 1.6.dp.toPx()
        val leftX = 22.dp.toPx()
        val auroraBrush = Brush.horizontalGradient(listOf(t.auroraStart, t.auroraMid, t.auroraEnd))
        val borderCol = if (focused) t.goldTrim else t.inkOutline
        onDrawBehind {
            val perk = earPerkState.value
            val earH = (baseEarH + perk * perkBoost).coerceAtLeast(8.dp.toPx())
            val rightX = (size.width - 22.dp.toPx() - earW).coerceAtLeast(leftX + earW + 8.dp.toPx())

            fun drawPlushCatEar(baseX: Float, tiltRight: Boolean) {
                val tipShift = perk * 0.05f
                val tipX = baseX + if (tiltRight) earW * (0.70f + tipShift) else earW * (0.30f - tipShift)
                val ctrlOuterX = baseX + if (tiltRight) earW * 1.06f else -earW * 0.06f
                val ctrlInnerX = baseX + if (tiltRight) earW * 0.22f else earW * 0.78f

                // 圆润饱满的赛璐璐贝塞尔外耳轮廓
                val outerPath = Path().apply {
                    moveTo(baseX, strokePx * 1.2f)
                    if (tiltRight) {
                        quadraticTo(ctrlInnerX, -earH * 0.55f, tipX, -earH)
                        quadraticTo(ctrlOuterX, -earH * 0.65f, baseX + earW, strokePx * 1.2f)
                    } else {
                        quadraticTo(ctrlOuterX, -earH * 0.65f, tipX, -earH)
                        quadraticTo(ctrlInnerX, -earH * 0.55f, baseX + earW, strokePx * 1.2f)
                    }
                    close()
                }
                // 柔和淡粉内耳
                val innerPath = Path().apply {
                    val inL = baseX + earW * 0.22f
                    val inR = baseX + earW * 0.78f
                    val inTipX = baseX + if (tiltRight) earW * (0.65f + tipShift) else earW * (0.35f - tipShift)
                    moveTo(inL, strokePx * 1.1f)
                    quadraticTo((inL + inTipX) * 0.5f, -earH * 0.42f, inTipX, -earH * 0.68f)
                    quadraticTo((inR + inTipX) * 0.5f, -earH * 0.42f, inR, strokePx * 1.1f)
                    close()
                }
                // 标志性白色绒毛耳簇（与头像原画呼应）
                val tuftPath = Path().apply {
                    val mid = baseX + earW * 0.5f
                    moveTo(baseX + earW * 0.26f, strokePx * 1.1f)
                    lineTo(mid - earW * 0.08f, -earH * 0.24f)
                    lineTo(mid + earW * 0.02f, -earH * 0.08f)
                    lineTo(mid + earW * 0.14f, -earH * 0.28f)
                    lineTo(baseX + earW * 0.74f, strokePx * 1.1f)
                    close()
                }
                val furBrush = Brush.verticalGradient(
                    listOf(t.catEarOuter, t.auroraEnd.copy(alpha = 0.88f)),
                    startY = -earH,
                    endY = strokePx,
                )
                drawPath(outerPath, brush = furBrush)
                drawPath(innerPath, color = t.catEarInner)
                drawPath(tuftPath, color = Color.White.copy(alpha = 0.94f))
                drawPath(
                    outerPath,
                    color = t.inkOutline,
                    style = Stroke(width = strokePx, join = StrokeJoin.Round),
                )
            }
            if (size.width > 120.dp.toPx()) {
                drawPlushCatEar(leftX, tiltRight = false)
                drawPlushCatEar(rightX, tiltRight = true)
                // 左耳根微星尘
                drawCircle(
                    color = t.goldTrim,
                    radius = (2.1f + perk * 0.5f).dp.toPx(),
                    center = Offset(leftX + earW * 0.92f, -earH * 0.18f),
                )
                // 右耳根八切面金边棱镜四芒星发卡（聚焦时舒缓微旋 + 轻微放大）
                val starCenter = Offset(rightX + earW * 0.14f, -earH * 0.16f)
                rotate(degrees = perk * 10f, pivot = starCenter) {
                    drawPrismaticGeminiStar(
                        center = starCenter,
                        radius = (6.0f + perk * 0.55f).dp.toPx(),
                        goldRim = t.goldTrim,
                        inkOutline = t.inkOutline,
                    )
                }
            }

            // 硬边赛璐璐偏置阴影
            drawRoundRect(
                color = t.celShadow,
                topLeft = Offset(2.dp.toPx(), 3.8.dp.toPx()),
                size = size,
                cornerRadius = cr,
            )
            drawRoundRect(color = t.consoleBg, topLeft = Offset.Zero, size = size, cornerRadius = cr)

            val glowInset = (r * 0.6f).coerceAtLeast(12.dp.toPx())
            if (size.width > glowInset * 2f) {
                drawLine(
                    brush = auroraBrush,
                    start = Offset(glowInset, strokePx * 1.05f),
                    end = Offset(size.width - glowInset, strokePx * 1.05f),
                    strokeWidth = (if (focused) 2.3.dp else 1.5.dp).toPx(),
                    cap = StrokeCap.Round,
                )
            }
            drawRoundRect(
                color = borderCol,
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

/** 赛璐璐星夜内凹输入槽。 */
@Composable
fun Modifier.hakimiInputWell(
    cornerRadius: Dp = 14.dp,
    dark: Boolean = false,
    focused: Boolean = false,
): Modifier {
    val t = hakimiTokens(dark)
    return this.drawWithCache {
        val r = cornerRadius.toPx()
        val cr = CornerRadius(r, r)
        val strokePx = (if (focused) 1.5.dp else 1.15.dp).toPx()
        val rimCol = if (focused) t.auroraMid else t.inkOutline.copy(alpha = if (dark) 0.55f else 0.35f)
        onDrawBehind {
            drawRoundRect(color = t.wellBg, topLeft = Offset.Zero, size = size, cornerRadius = cr)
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
 * 哈基米赛璐璐双色光泽主按钮（2-Tone Cel Gloss Pill）：
 * - 硬边不透明投影 + 渐变底色 + 上半部 40% 赛璐璐高光切带 + 左上角斜向高光胶囊 + 深靛/香槟金双描边。
 */
@Composable
fun Modifier.hakimiPawButton(
    cornerRadius: Dp = 14.dp,
    startColor: Color,
    endColor: Color,
    shadowColor: Color,
    glossColor: Color,
    goldRim: Color = Color(0xFFD8B56C),
): Modifier =
    this.drawWithCache {
        val r = cornerRadius.toPx()
        val cr = CornerRadius(r, r)
        val strokePx = 1.5.dp.toPx()
        val grad = Brush.linearGradient(
            colors = listOf(startColor, endColor),
            start = Offset.Zero,
            end = Offset(size.width, size.height),
        )
        onDrawBehind {
            // 1. 赛璐璐硬投影
            drawRoundRect(
                color = shadowColor,
                topLeft = Offset(1.5.dp.toPx(), 2.8.dp.toPx()),
                size = size,
                cornerRadius = cr,
            )
            // 2. 主色底板
            drawRoundRect(brush = grad, topLeft = Offset.Zero, size = size, cornerRadius = cr)
            // 3. 上半部 2-tone 赛璐璐光泽带
            val bandInset = 2.4.dp.toPx()
            val bandW = (size.width - bandInset * 2f).coerceAtLeast(0f)
            val bandH = (size.height * 0.36f).coerceAtLeast(4.dp.toPx())
            if (bandW > 6.dp.toPx()) {
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.20f),
                    topLeft = Offset(bandInset, bandInset),
                    size = Size(bandW, bandH),
                    cornerRadius = CornerRadius((r - bandInset).coerceAtLeast(4f)),
                )
            }
            // 4. 经典动漫左上双高光（胶囊 + 小圆点）
            drawLine(
                color = glossColor,
                start = Offset(size.width * 0.20f, size.height * 0.24f),
                end = Offset(size.width * 0.36f, size.height * 0.24f),
                strokeWidth = 2.dp.toPx(),
                cap = StrokeCap.Round,
            )
            drawCircle(
                color = glossColor,
                radius = 1.3.dp.toPx(),
                center = Offset(size.width * 0.45f, size.height * 0.24f),
            )
            // 5. 香槟金/墨线外框
            drawRoundRect(
                color = goldRim.copy(alpha = 0.90f),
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

/**
 * 进程级纯矢量头像高分 GPU 纹理缓存（384×384，从 VectorDrawable 一次性光栅化，仅占 ~576KB）：
 * 避免 35 层复杂三次贝塞尔 SVG 在 120Hz 呼吸/列表滚动时每帧重绘路径导致 RenderThread 飙升。
 */
private object HakimiAvatarBitmapCache {
    @Volatile
    private var cached: ImageBitmap? = null

    fun getOrCreate(context: android.content.Context): ImageBitmap? {
        cached?.let { return it }
        synchronized(this) {
            cached?.let { return it }
            val drawable = ContextCompat.getDrawable(context.applicationContext, R.drawable.ic_hakimi_gemini_avatar)
                ?: return null
            val px = 384
            val bmp = android.graphics.Bitmap.createBitmap(px, px, android.graphics.Bitmap.Config.ARGB_8888)
            val canvas = android.graphics.Canvas(bmp)
            drawable.setBounds(0, 0, px, px)
            drawable.draw(canvas)
            val img = bmp.asImageBitmap()
            cached = img
            return img
        }
    }
}

/** 哈基米 Live2D 矢量头像情绪态：待机自然眨眼 / 思考歪头星瞳闪烁 / 戳头开心 ^ ^ / 报错高危猫猫哈气炸毛 >_< / 工具审批警觉盯紧 ! / 检查点时光回溯 ↺。 */
enum class HakimiAvatarMood { IDLE, THINKING, HAPPY, HISSING, ALERT, REWIND }

/**
 * 哈基米 Gemini Live2D 级动态纯矢量 SVG 角色头像（120Hz 零模糊、零卡顿）：
 * - 底层由 256×256 纯矢量 VectorDrawable 一次性渲染到 384×384 GPU 纹理缓存（单次四边形贴图，~0.03ms）
 * - 智能省电降帧：小尺寸 IDLE 静态图标（<48dp）或显式 `animated = false` 时零 InfiniteTransition，空载 0% CPU；
 *   大舞台头像（>=48dp）与全部情绪态（THINKING/HAPPY/HISSING/ALERT/REWIND）自动启用丝滑 Live2D 动画。
 */
@Composable
fun HakimiGeminiAvatar(
    modifier: Modifier = Modifier,
    size: Dp = 32.dp,
    @Suppress("UNUSED_PARAMETER") dark: Boolean = false,
    animated: Boolean = true,
    mood: HakimiAvatarMood = HakimiAvatarMood.IDLE,
) {
    val context = LocalContext.current
    val avatarBitmap = remember(context) { HakimiAvatarBitmapCache.getOrCreate(context) }

    // 关键性能优化：小尺寸待机态图标与历史静态消息绝不启动无限动画循环，消除空载 62% CPU 占用
    val runLiveLoop = animated && (size >= 48.dp || mood != HakimiAvatarMood.IDLE)
    if (!runLiveLoop) {
        Box(
            modifier = modifier
                .size(size)
                .clip(CircleShape),
        ) {
            if (avatarBitmap != null) {
                Image(
                    bitmap = avatarBitmap,
                    contentDescription = "哈基米 Gemini",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Image(
                    painter = painterResource(id = R.drawable.ic_hakimi_gemini_avatar),
                    contentDescription = "哈基米 Gemini",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            // 静态模式同样保留清晰表情覆盖（如历史报错消息的 >_< 哈气脸）与稳固表圈，零动画开销
            Canvas(modifier = Modifier.fillMaxSize()) {
                val s = this.size.minDimension / 256f
                val r = 119f * s
                val c = Offset(this.size.width / 2f, this.size.height / 2f)
                if (mood == HakimiAvatarMood.HISSING) {
                    val skinFill = Color(0xFFFDE5DC)
                    val lashInk = Color(0xFF2B1B38)
                    val lCover = Path().apply {
                        moveTo(82f * s, 112.5f * s)
                        cubicTo(91f * s, 111.5f * s, 104f * s, 111.5f * s, 110.5f * s, 114.5f * s)
                        lineTo(109.5f * s, 131.5f * s)
                        cubicTo(102f * s, 133.5f * s, 90f * s, 133.5f * s, 83.5f * s, 129.5f * s)
                        close()
                    }
                    val rCover = Path().apply {
                        moveTo(128.5f * s, 111.5f * s)
                        cubicTo(138f * s, 109.5f * s, 152f * s, 110.5f * s, 161f * s, 114.5f * s)
                        lineTo(159f * s, 130.5f * s)
                        cubicTo(149.5f * s, 133f * s, 136f * s, 132.5f * s, 128.5f * s, 129f * s)
                        close()
                    }
                    drawPath(lCover, color = skinFill)
                    drawPath(rCover, color = skinFill)
                    val eyeStroke = Stroke(width = 3.7f * s, cap = StrokeCap.Round, join = StrokeJoin.Round)
                    drawPath(
                        Path().apply {
                            moveTo(87f * s, 118.5f * s)
                            lineTo(106.5f * s, 123.5f * s)
                            lineTo(87.5f * s, 128.5f * s)
                        },
                        color = lashInk,
                        style = eyeStroke,
                    )
                    drawPath(
                        Path().apply {
                            moveTo(156f * s, 117.5f * s)
                            lineTo(133.5f * s, 122.5f * s)
                            lineTo(155.5f * s, 127.5f * s)
                        },
                        color = lashInk,
                        style = eyeStroke,
                    )
                }
                drawCircle(color = Color(0xFF262350), radius = r, center = c, style = Stroke(width = 5.2f * s))
                val rimColor = when (mood) {
                    HakimiAvatarMood.HISSING -> Color(0xFFFF3B74)
                    HakimiAvatarMood.ALERT -> Color(0xFFF5A623)
                    HakimiAvatarMood.REWIND -> Color(0xFF67D8FF)
                    HakimiAvatarMood.HAPPY -> Color(0xFFFF85B8)
                    else -> Color(0xFFE0BA64)
                }
                drawCircle(color = rimColor, radius = r, center = c, style = Stroke(width = 3.6f * s))
            }
        }
        return
    }

    val happyBlendState = animateFloatAsState(
        targetValue = if (mood == HakimiAvatarMood.HAPPY) 1f else 0f,
        animationSpec = tween(durationMillis = 280, easing = FastOutSlowInEasing),
        label = "hakimi-avatar-happy",
    )
    val thinkBlendState = animateFloatAsState(
        targetValue = if (mood == HakimiAvatarMood.THINKING) 1f else 0f,
        animationSpec = tween(durationMillis = 280, easing = FastOutSlowInEasing),
        label = "hakimi-avatar-think",
    )
    val hissBlendState = animateFloatAsState(
        targetValue = if (mood == HakimiAvatarMood.HISSING) 1f else 0f,
        animationSpec = tween(durationMillis = 240, easing = FastOutSlowInEasing),
        label = "hakimi-avatar-hiss",
    )
    val alertBlendState = animateFloatAsState(
        targetValue = if (mood == HakimiAvatarMood.ALERT) 1f else 0f,
        animationSpec = tween(durationMillis = 260, easing = FastOutSlowInEasing),
        label = "hakimi-avatar-alert",
    )
    val rewindBlendState = animateFloatAsState(
        targetValue = if (mood == HakimiAvatarMood.REWIND) 1f else 0f,
        animationSpec = tween(durationMillis = 280, easing = FastOutSlowInEasing),
        label = "hakimi-avatar-rewind",
    )

    val isThinking = mood == HakimiAvatarMood.THINKING
    val isAlert = mood == HakimiAvatarMood.ALERT
    val transition = rememberInfiniteTransition(label = "hakimi-live2d-avatar")
    // 舒缓呼吸微摆相位（待机 4.8s 轻柔呼吸；思考/警觉态 3.0s 柔和歪头）
    val breathState = transition.animateFloat(
        initialValue = -1f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (isThinking || isAlert) 3000 else 4800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "hakimi-breath",
    )
    // 6.2 秒舒缓周期驱动自然眨眼 + 发卡微闪 + 表圈星辉巡航
    val clockState = transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 6200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "hakimi-live-clock",
    )

    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape),
    ) {
        // 动态内层：纯矢量角色 + 同步眼部/高光 Canvas 绑定（围绕颈领支点舒缓呼吸微摆）
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val b = breathState.value
                    val h = happyBlendState.value
                    val hiss = hissBlendState.value
                    val alert = alertBlendState.value
                    val rewind = rewindBlendState.value
                    val t = clockState.value
                    transformOrigin = TransformOrigin(0.48f, 0.86f)
                    // 克制可爱的微颤（告别高频刺眼抖动）
                    val shiverX = if (hiss > 0.02f) {
                        kotlin.math.sin(t * 14.0 * kotlin.math.PI).toFloat() * size.toPx() * 0.0075f * hiss
                    } else 0f
                    val shiverRot = if (hiss > 0.02f) {
                        kotlin.math.sin(t * 10.0 * kotlin.math.PI).toFloat() * 0.95f * hiss
                    } else 0f
                    val alertTilt = alert * (1.4f + kotlin.math.sin(t * 4.0 * kotlin.math.PI).toFloat() * 0.30f)
                    val rewindTilt = -rewind * (1.3f + kotlin.math.sin(t * 2.0 * kotlin.math.PI).toFloat() * 0.30f)
                    rotationZ =
                        b * (if (isThinking) 1.45f else 0.85f) * (1f - hiss * 0.55f - alert * 0.35f) +
                            h * 1.30f +
                            alertTilt +
                            rewindTilt +
                            shiverRot
                    val breathScaleY = 1.0f + (b + 1f) * 0.0045f
                    val baseScale = 1.012f + hiss * 0.014f + alert * 0.016f + rewind * 0.008f
                    scaleX = baseScale
                    scaleY = baseScale * breathScaleY
                    translationX = shiverX
                    translationY = -b * size.toPx() * 0.006f - alert * size.toPx() * 0.004f
                },
        ) {
            if (avatarBitmap != null) {
                Image(
                    bitmap = avatarBitmap,
                    contentDescription = "哈基米 Gemini",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Image(
                    painter = painterResource(id = R.drawable.ic_hakimi_gemini_avatar),
                    contentDescription = "哈基米 Gemini",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
            }

            Canvas(modifier = Modifier.fillMaxSize()) {
                val s = this.size.minDimension / 256f
                val t = clockState.value
                val happy = happyBlendState.value
                val think = thinkBlendState.value
                val alert = alertBlendState.value
                val rewind = rewindBlendState.value

                // 1. 计算自然不对称眨眼闭合度 [0f = 睁眼, 1f = 闭眼]
                // 每 6.2s 在 0.88..0.955 之间自然闭合后柔和睁开（约 465ms）；警觉/回溯态保持睁大星瞳
                val blink = when {
                    alert > 0.25f || rewind > 0.25f -> 0f
                    t < 0.88f || t > 0.955f -> 0f
                    t < 0.905f -> ((t - 0.88f) / 0.025f).coerceIn(0f, 1f)
                    t < 0.920f -> 1f
                    else -> (1f - (t - 0.920f) / 0.035f).coerceIn(0f, 1f)
                }

                val skinFill = Color(0xFFFDE5DC)
                val lashInk = Color(0xFF2B1B38)
                val hiss = hissBlendState.value

                // 2A. HISSING 态（猫猫哈气炸毛 >_< + 双小虎牙哈气嘴 + 跳动怒气十字青筋 + 炸毛闪电）
                if (hiss > 0.04f) {
                    val lCover = Path().apply {
                        moveTo(82f * s, 112.5f * s)
                        cubicTo(91f * s, 111.5f * s, 104f * s, 111.5f * s, 110.5f * s, 114.5f * s)
                        lineTo(109.5f * s, 131.5f * s)
                        cubicTo(102f * s, 133.5f * s, 90f * s, 133.5f * s, 83.5f * s, 129.5f * s)
                        close()
                    }
                    val rCover = Path().apply {
                        moveTo(128.5f * s, 111.5f * s)
                        cubicTo(138f * s, 109.5f * s, 152f * s, 110.5f * s, 161f * s, 114.5f * s)
                        lineTo(159f * s, 130.5f * s)
                        cubicTo(149.5f * s, 133f * s, 136f * s, 132.5f * s, 128.5f * s, 129f * s)
                        close()
                    }
                    drawPath(lCover, color = skinFill.copy(alpha = hiss))
                    drawPath(rCover, color = skinFill.copy(alpha = hiss))

                    // 锐利俏皮的 > < 炸毛眼
                    val leftGt = Path().apply {
                        moveTo(87f * s, 118.5f * s)
                        lineTo(106.5f * s, 123.5f * s)
                        lineTo(87.5f * s, 128.5f * s)
                    }
                    val rightLt = Path().apply {
                        moveTo(156f * s, 117.5f * s)
                        lineTo(133.5f * s, 122.5f * s)
                        lineTo(155.5f * s, 127.5f * s)
                    }
                    val eyeStroke = Stroke(width = 3.7f * s, cap = StrokeCap.Round, join = StrokeJoin.Round)
                    drawPath(leftGt, color = lashInk.copy(alpha = hiss), style = eyeStroke)
                    drawPath(rightLt, color = lashInk.copy(alpha = hiss), style = eyeStroke)

                    // 恼羞成怒桃红腮红
                    drawOval(
                        color = Color(0xFFFF5085).copy(alpha = 0.34f * hiss),
                        topLeft = Offset(80.5f * s, 129.5f * s),
                        size = Size(23f * s, 11f * s),
                    )
                    drawOval(
                        color = Color(0xFFFF5085).copy(alpha = 0.34f * hiss),
                        topLeft = Offset(135f * s, 127.8f * s),
                        size = Size(24f * s, 11.6f * s),
                    )

                    // 遮盖原微笑，绘制张嘴哈气猫嘴 + 粉舌 + 两颗白虎牙
                    drawOval(
                        color = Color(0xFFFDE4DB).copy(alpha = hiss),
                        topLeft = Offset(108.5f * s, 144.5f * s),
                        size = Size(26f * s, 13f * s),
                    )
                    val hissMouth = Path().apply {
                        moveTo(111f * s, 152f * s)
                        quadraticTo(116f * s, 146f * s, 121.5f * s, 148.5f * s)
                        quadraticTo(127f * s, 146f * s, 132f * s, 152f * s)
                        quadraticTo(128f * s, 159.5f * s, 121.5f * s, 159.5f * s)
                        quadraticTo(115f * s, 159.5f * s, 111f * s, 152f * s)
                        close()
                    }
                    drawPath(hissMouth, color = Color(0xFFC93058).copy(alpha = hiss))
                    val tongue = Path().apply {
                        moveTo(116f * s, 156.5f * s)
                        quadraticTo(121.5f * s, 153.5f * s, 127f * s, 156.5f * s)
                        quadraticTo(121.5f * s, 159.5f * s, 116f * s, 156.5f * s)
                        close()
                    }
                    drawPath(tongue, color = Color(0xFFFF89A7).copy(alpha = hiss))
                    val fangL = Path().apply {
                        moveTo(114.2f * s, 150.2f * s)
                        lineTo(116.2f * s, 154.0f * s)
                        lineTo(118.2f * s, 150.2f * s)
                        close()
                    }
                    val fangR = Path().apply {
                        moveTo(124.8f * s, 150.2f * s)
                        lineTo(126.8f * s, 154.0f * s)
                        lineTo(128.8f * s, 150.2f * s)
                        close()
                    }
                    drawPath(fangL, color = Color.White.copy(alpha = hiss))
                    drawPath(fangR, color = Color.White.copy(alpha = hiss))
                    drawPath(
                        hissMouth,
                        color = lashInk.copy(alpha = hiss),
                        style = Stroke(width = 2.1f * s, join = StrokeJoin.Round),
                    )

                    // 漫画左右两侧克制冲击速度线（柔和呼吸，不刺眼）
                    val rayAlpha = (0.24f + 0.18f * ((kotlin.math.sin(t * 6.0 * kotlin.math.PI).toFloat() + 1f) * 0.5f)) * hiss
                    val rayCol = Color(0xFFFF3B74).copy(alpha = rayAlpha)
                    drawLine(rayCol, Offset(28f * s, 98f * s), Offset(48f * s, 104f * s), 2.4f * s, StrokeCap.Round)
                    drawLine(rayCol, Offset(24f * s, 126f * s), Offset(44f * s, 127f * s), 2.0f * s, StrokeCap.Round)
                    drawLine(rayCol, Offset(226f * s, 100f * s), Offset(207f * s, 106f * s), 2.4f * s, StrokeCap.Round)
                    drawLine(rayCol, Offset(230f * s, 130f * s), Offset(212f * s, 130f * s), 2.0f * s, StrokeCap.Round)

                    // 右上空域轻盈律动怒气青筋 💢（避开右猫耳尖，位于 (206, 72)）
                    val popPulse = 0.94f + 0.13f * ((kotlin.math.sin(t * 6.0 * kotlin.math.PI).toFloat() + 1f) * 0.5f)
                    val popC = Offset(206f * s, 72f * s)
                    val ps = s * popPulse
                    rotate(degrees = 12f, pivot = popC) {
                        val angerPath = Path().apply {
                            moveTo(popC.x - 3f * ps, popC.y - 11f * ps)
                            quadraticTo(popC.x - 3f * ps, popC.y - 3f * ps, popC.x - 11f * ps, popC.y - 3f * ps)
                            moveTo(popC.x + 3f * ps, popC.y - 11f * ps)
                            quadraticTo(popC.x + 3f * ps, popC.y - 3f * ps, popC.x + 11f * ps, popC.y - 3f * ps)
                            moveTo(popC.x - 3f * ps, popC.y + 11f * ps)
                            quadraticTo(popC.x - 3f * ps, popC.y + 3f * ps, popC.x - 11f * ps, popC.y + 3f * ps)
                            moveTo(popC.x + 3f * ps, popC.y + 11f * ps)
                            quadraticTo(popC.x + 3f * ps, popC.y + 3f * ps, popC.x + 11f * ps, popC.y + 3f * ps)
                        }
                        drawPath(angerPath, color = Color(0xFF262350).copy(alpha = hiss), style = Stroke(width = 6.0f * ps, cap = StrokeCap.Round))
                        drawPath(angerPath, color = Color(0xFFFF3B74).copy(alpha = hiss), style = Stroke(width = 3.2f * ps, cap = StrokeCap.Round))
                    }

                    // 左耳旁赛璐璐粗描边炸毛闪电（柔和微亮，拒绝高频频闪）
                    val zapAlpha = (0.76f + 0.20f * ((kotlin.math.cos(t * 6.0 * kotlin.math.PI).toFloat() + 1f) * 0.5f)) * hiss
                    val zap1 = Path().apply {
                        moveTo(44f * s, 68f * s)
                        lineTo(53f * s, 58f * s)
                        lineTo(48f * s, 55f * s)
                        lineTo(58f * s, 44f * s)
                    }
                    val zap2 = Path().apply {
                        moveTo(36f * s, 84f * s)
                        lineTo(46f * s, 80f * s)
                        lineTo(43f * s, 75f * s)
                        lineTo(52f * s, 70f * s)
                    }
                    drawPath(zap1, color = Color(0xFF262350).copy(alpha = zapAlpha), style = Stroke(width = 5.4f * s, cap = StrokeCap.Round, join = StrokeJoin.Round))
                    drawPath(zap1, color = Color(0xFFFFC947).copy(alpha = zapAlpha), style = Stroke(width = 2.9f * s, cap = StrokeCap.Round, join = StrokeJoin.Round))
                    drawPath(zap2, color = Color(0xFF262350).copy(alpha = zapAlpha), style = Stroke(width = 4.8f * s, cap = StrokeCap.Round, join = StrokeJoin.Round))
                    drawPath(zap2, color = Color(0xFFFF4D8D).copy(alpha = zapAlpha), style = Stroke(width = 2.5f * s, cap = StrokeCap.Round, join = StrokeJoin.Round))
                } else if (happy > 0.04f) {
                    // 完整遮盖双眸，绘出俏皮 ^ ^ 弯月笑眼
                    val lCover = Path().apply {
                        moveTo(82f * s, 112.5f * s)
                        cubicTo(91f * s, 111.5f * s, 104f * s, 111.5f * s, 110.5f * s, 114.5f * s)
                        lineTo(109.5f * s, 131.5f * s)
                        cubicTo(102f * s, 133.5f * s, 90f * s, 133.5f * s, 83.5f * s, 129.5f * s)
                        close()
                    }
                    val rCover = Path().apply {
                        moveTo(128.5f * s, 111.5f * s)
                        cubicTo(138f * s, 109.5f * s, 152f * s, 110.5f * s, 161f * s, 114.5f * s)
                        lineTo(159f * s, 130.5f * s)
                        cubicTo(149.5f * s, 133f * s, 136f * s, 132.5f * s, 128.5f * s, 129f * s)
                        close()
                    }
                    drawPath(lCover, color = skinFill.copy(alpha = happy))
                    drawPath(rCover, color = skinFill.copy(alpha = happy))

                    val lSmile = Path().apply {
                        moveTo(86.5f * s, 126f * s)
                        quadraticTo(97.5f * s, 117.2f * s, 108f * s, 125.5f * s)
                    }
                    val rSmile = Path().apply {
                        moveTo(131f * s, 125f * s)
                        quadraticTo(144.5f * s, 116.2f * s, 157.5f * s, 124.5f * s)
                    }
                    drawPath(
                        lSmile,
                        color = lashInk.copy(alpha = happy),
                        style = Stroke(width = 3.6f * s, cap = StrokeCap.Round),
                    )
                    drawPath(
                        rSmile,
                        color = lashInk.copy(alpha = happy),
                        style = Stroke(width = 3.6f * s, cap = StrokeCap.Round),
                    )
                    // 赛璐璐桃粉腮红晕染 + 可爱腮红斜线
                    drawOval(
                        color = Color(0xFFFF6B9D).copy(alpha = 0.34f * happy),
                        topLeft = Offset(81f * s, 129.5f * s),
                        size = Size(22f * s, 11f * s),
                    )
                    drawOval(
                        color = Color(0xFFFF6B9D).copy(alpha = 0.34f * happy),
                        topLeft = Offset(135f * s, 127.8f * s),
                        size = Size(24f * s, 11.5f * s),
                    )
                    val blushStroke = Stroke(width = 1.5f * s, cap = StrokeCap.Round)
                    val blushCol = Color(0xFFF45C90).copy(alpha = 0.65f * happy)
                    drawLine(blushCol, Offset(87f * s, 136.5f * s), Offset(90f * s, 132.5f * s), blushStroke.width, StrokeCap.Round)
                    drawLine(blushCol, Offset(93f * s, 136.5f * s), Offset(96f * s, 132.5f * s), blushStroke.width, StrokeCap.Round)
                    drawLine(blushCol, Offset(142f * s, 135f * s), Offset(145f * s, 131f * s), blushStroke.width, StrokeCap.Round)
                    drawLine(blushCol, Offset(148f * s, 135f * s), Offset(151f * s, 131f * s), blushStroke.width, StrokeCap.Round)

                    // 飘浮赛璐璐粗描边光泽小粉心（舒缓轻盈起伏）
                    val heartBobA = kotlin.math.sin(t * 4.0 * kotlin.math.PI).toFloat() * 2.0f * s
                    val heartBobB = kotlin.math.cos(t * 4.0 * kotlin.math.PI).toFloat() * 1.8f * s
                    drawCelGlossHeart(
                        center = Offset(208f * s, 72f * s + heartBobA),
                        scale = s * 0.98f,
                        rotationDeg = 14f,
                        fill = Color(0xFFFF5D9E).copy(alpha = happy),
                        outline = Color(0xFF262350).copy(alpha = happy),
                        highlight = Color(0xFFFFD6E8).copy(alpha = happy),
                    )
                    drawCelGlossHeart(
                        center = Offset(46f * s, 70f * s + heartBobB),
                        scale = s * 0.70f,
                        rotationDeg = -18f,
                        fill = Color(0xFFFF85B8).copy(alpha = happy),
                        outline = Color(0xFF262350).copy(alpha = happy),
                        highlight = Color.White.copy(alpha = happy),
                    )
                    drawCelOutlinedFourStar(
                        center = Offset(212f * s, 98f * s - heartBobB * 0.4f),
                        radius = (4.4f + 0.8f * ((kotlin.math.sin(t * 4.0 * kotlin.math.PI).toFloat() + 1f) * 0.5f)) * s,
                        fill = Color(0xFFFFF1A8).copy(alpha = happy),
                        outline = Color(0xFF262350).copy(alpha = happy),
                        strokeWidth = 1.6f * s,
                    )
                } else if (blink > 0.02f) {
                    // 3. 自然周期眨眼（上眼睑帘顺滑下压，满闭时化为温柔下弯睫毛弧）
                    val lTop = 112.5f
                    val lBot = 131.5f
                    val lEdge = lTop + (lBot - lTop) * (0.15f + 0.85f * blink)
                    val lArcMid = lEdge + (if (blink > 0.65f) 4.2f * ((blink - 0.65f) / 0.35f) else -1.6f * (1f - blink))
                    val lLid = Path().apply {
                        moveTo(82f * s, lTop * s)
                        lineTo(110.5f * s, lTop * s)
                        lineTo(110f * s, lEdge * s)
                        quadraticTo(97f * s, lArcMid * s, 83.5f * s, (lEdge - 0.8f) * s)
                        close()
                    }
                    drawPath(lLid, color = skinFill)
                    val lLash = Path().apply {
                        moveTo(85f * s, (lEdge - 1.2f) * s)
                        quadraticTo(97.5f * s, (lArcMid + 0.4f) * s, 108.5f * s, (lEdge - 0.4f) * s)
                    }
                    drawPath(lLash, color = lashInk, style = Stroke(width = 3.3f * s, cap = StrokeCap.Round))

                    val rTop = 111f
                    val rBot = 130.5f
                    val rEdge = rTop + (rBot - rTop) * (0.15f + 0.85f * blink)
                    val rArcMid = rEdge + (if (blink > 0.65f) 4.0f * ((blink - 0.65f) / 0.35f) else -1.6f * (1f - blink))
                    val rLid = Path().apply {
                        moveTo(128.5f * s, rTop * s)
                        lineTo(161f * s, rTop * s)
                        lineTo(159f * s, (rEdge - 0.8f) * s)
                        quadraticTo(144.5f * s, rArcMid * s, 129.5f * s, rEdge * s)
                        close()
                    }
                    drawPath(rLid, color = skinFill)
                    val rLash = Path().apply {
                        moveTo(130.5f * s, (rEdge - 0.4f) * s)
                        quadraticTo(144.5f * s, (rArcMid + 0.4f) * s, 158f * s, (rEdge - 1.5f) * s)
                    }
                    drawPath(rLash, color = lashInk, style = Stroke(width = 3.3f * s, cap = StrokeCap.Round))
                } else {
                    // 4. 睁眼态：异色星瞳轻柔呼吸微光（舒缓克制，耐看不刺眼）
                    val glintWave = (kotlin.math.sin(t * 2.0 * kotlin.math.PI * (if (isThinking || alert > 0.2f || rewind > 0.2f) 2.0 else 1.0)).toFloat() + 1f) * 0.5f
                    val eyeR = (2.4f + glintWave * (if (isThinking) 1.3f else 0.9f) + alert * 0.8f + rewind * 1.2f) * s
                    val eyeAlpha = (0.38f + 0.36f * glintWave + (alert + rewind) * 0.16f).coerceAtMost(0.88f)
                    drawTinyWhiteFourStar(Offset(97.2f * s, 121.2f * s), eyeR, eyeAlpha)
                    drawTinyWhiteFourStar(Offset(140.2f * s, 119.8f * s), eyeR, eyeAlpha)

                    // 4A. THINKING 思考态（右上空域三颗舒缓起伏赛璐璐思考泡泡 • ◦ ○ + 左侧粗描边冰蓝星芒）
                    if (think > 0.04f) {
                        val b1 = kotlin.math.sin(t * 4.0 * kotlin.math.PI).toFloat() * 1.1f * s
                        val b2 = kotlin.math.sin(t * 4.0 * kotlin.math.PI - 0.9).toFloat() * 1.5f * s
                        val b3 = kotlin.math.sin(t * 4.0 * kotlin.math.PI - 1.8).toFloat() * 1.8f * s
                        val p1 = Offset(195f * s, 96f * s + b1)
                        val p2 = Offset(204f * s, 83f * s + b2)
                        val p3 = Offset(212f * s, 65f * s + b3)
                        val inkC = Color(0xFF262350).copy(alpha = think)
                        drawCircle(inkC, radius = 5.3f * s, center = p1)
                        drawCircle(Color.White.copy(alpha = think), radius = 3.8f * s, center = p1)
                        drawCircle(inkC, radius = 7.4f * s, center = p2)
                        drawCircle(Color(0xFFE8F8FF).copy(alpha = think), radius = 5.8f * s, center = p2)
                        drawCircle(Color.White.copy(alpha = think), radius = 1.6f * s, center = Offset(p2.x - 1.6f * s, p2.y - 1.8f * s))
                        drawCircle(inkC, radius = 11.7f * s, center = p3)
                        drawCircle(Color.White.copy(alpha = think), radius = 9.9f * s, center = p3)
                        drawCircle(Color(0xFF7CE9FF).copy(alpha = 0.55f * think), radius = 2.6f * s, center = Offset(p3.x - 3f * s, p3.y - 3f * s))
                        drawCelOutlinedFourStar(
                            center = Offset(p3.x + 0.5f * s, p3.y + 0.5f * s),
                            radius = (4.4f + 0.6f * ((kotlin.math.sin(t * 4.0 * kotlin.math.PI).toFloat() + 1f) * 0.5f)) * s,
                            fill = Color(0xFF8392FF).copy(alpha = think),
                            outline = Color.Transparent,
                            strokeWidth = 0f,
                        )
                        drawCelOutlinedFourStar(
                            center = Offset(47f * s, 72f * s - b2 * 0.5f),
                            radius = (6.0f + 0.9f * ((kotlin.math.cos(t * 4.0 * kotlin.math.PI).toFloat() + 1f) * 0.5f)) * s,
                            fill = Color(0xFF7CE9FF).copy(alpha = think),
                            outline = inkC,
                            strokeWidth = 2.0f * s,
                        )
                    }

                    // 4B. ALERT 警觉审批态（盯紧工具确认：双眸副星点 + 专注小 "o" 嘴 + 右上弹跳琥珀 ! 徽章 + 赛璐璐雷达冲击弧）
                    if (alert > 0.04f) {
                        drawCircle(Color(0xFFFFF7D6).copy(alpha = 0.92f * alert), radius = 1.8f * s, center = Offset(102.2f * s, 126.5f * s))
                        drawCircle(Color(0xFFFFF7D6).copy(alpha = 0.92f * alert), radius = 1.8f * s, center = Offset(146.0f * s, 125.2f * s))

                        // 遮盖原微笑，绘制可爱警觉小 "o" 嘴
                        drawOval(
                            color = Color(0xFFFDE4DB).copy(alpha = alert),
                            topLeft = Offset(109.5f * s, 144.8f * s),
                            size = Size(24f * s, 12.4f * s),
                        )
                        drawOval(
                            color = Color(0xFFE87192).copy(alpha = alert),
                            topLeft = Offset(117.3f * s, 147.9f * s),
                            size = Size(8.4f * s, 9.2f * s),
                        )
                        drawOval(
                            color = Color(0xFFFFBCD0).copy(alpha = alert),
                            topLeft = Offset(119.0f * s, 149.9f * s),
                            size = Size(2.8f * s, 2.2f * s),
                        )
                        drawOval(
                            color = lashInk.copy(alpha = alert),
                            topLeft = Offset(117.3f * s, 147.9f * s),
                            size = Size(8.4f * s, 9.2f * s),
                            style = Stroke(width = 2.1f * s),
                        )

                        // 右上空域克制呼吸琥珀 ! 徽章 (208, 76) + 慢速旋转虚线雷达波纹环
                        val popScale = 0.95f + 0.10f * ((kotlin.math.sin(t * 4.0 * kotlin.math.PI).toFloat() + 1f) * 0.5f)
                        val bc = Offset(208f * s, 76f * s)
                        val bs = s * popScale
                        rotate(degrees = t * 90f, pivot = bc) {
                            drawCircle(
                                color = Color(0xFFFFC947).copy(alpha = 0.48f * alert),
                                radius = (20.5f + 1.4f * ((kotlin.math.sin(t * 4.0 * kotlin.math.PI).toFloat() + 1f) * 0.5f)) * s,
                                center = bc,
                                style = Stroke(
                                    width = 2.0f * s,
                                    cap = StrokeCap.Round,
                                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f * s, 7f * s), 0f),
                                ),
                            )
                        }
                        rotate(degrees = 12f, pivot = bc) {
                            // 放射警觉短线
                            drawLine(Color(0xFF262350).copy(alpha = alert), Offset(bc.x - 13f * bs, bc.y - 15f * bs), Offset(bc.x - 18f * bs, bc.y - 21f * bs), 4.4f * bs, StrokeCap.Round)
                            drawLine(Color(0xFFFFC947).copy(alpha = alert), Offset(bc.x - 13f * bs, bc.y - 15f * bs), Offset(bc.x - 18f * bs, bc.y - 21f * bs), 2.4f * bs, StrokeCap.Round)
                            drawLine(Color(0xFF262350).copy(alpha = alert), Offset(bc.x + 13f * bs, bc.y - 14f * bs), Offset(bc.x + 18f * bs, bc.y - 20f * bs), 4.4f * bs, StrokeCap.Round)
                            drawLine(Color(0xFFFFC947).copy(alpha = alert), Offset(bc.x + 13f * bs, bc.y - 14f * bs), Offset(bc.x + 18f * bs, bc.y - 20f * bs), 2.4f * bs, StrokeCap.Round)
                            // ! 竖干 + 高光
                            val stem = Path().apply {
                                moveTo(bc.x - 5.2f * bs, bc.y - 18f * bs)
                                lineTo(bc.x + 5.2f * bs, bc.y - 18f * bs)
                                lineTo(bc.x + 3.0f * bs, bc.y + 3.0f * bs)
                                lineTo(bc.x - 3.0f * bs, bc.y + 3.0f * bs)
                                close()
                            }
                            drawPath(stem, color = Color(0xFF262350).copy(alpha = alert), style = Stroke(width = 4.0f * bs, join = StrokeJoin.Round))
                            drawPath(stem, color = Color(0xFFF5A623).copy(alpha = alert))
                            val stemHi = Path().apply {
                                moveTo(bc.x - 2.5f * bs, bc.y - 15.5f * bs)
                                lineTo(bc.x + 1.8f * bs, bc.y - 15.5f * bs)
                                lineTo(bc.x + 1.0f * bs, bc.y - 2.5f * bs)
                                lineTo(bc.x - 1.5f * bs, bc.y - 2.5f * bs)
                                close()
                            }
                            drawPath(stemHi, color = Color(0xFFFFF1A8).copy(alpha = alert))
                            // ! 圆点 + 高光
                            drawCircle(Color(0xFF262350).copy(alpha = alert), radius = 6.5f * bs, center = Offset(bc.x, bc.y + 12.5f * bs))
                            drawCircle(Color(0xFFF5A623).copy(alpha = alert), radius = 4.6f * bs, center = Offset(bc.x, bc.y + 12.5f * bs))
                            drawCircle(Color(0xFFFFF1A8).copy(alpha = alert), radius = 1.6f * bs, center = Offset(bc.x - 1.3f * bs, bc.y + 11.2f * bs))
                        }

                        // 左耳旁双道琥珀警觉斜线（柔和微闪）
                        val tickAlpha = (0.72f + 0.20f * ((kotlin.math.cos(t * 4.0 * kotlin.math.PI).toFloat() + 1f) * 0.5f)) * alert
                        drawLine(Color(0xFF262350).copy(alpha = tickAlpha), Offset(45f * s, 65f * s), Offset(54f * s, 56f * s), 4.4f * s, StrokeCap.Round)
                        drawLine(Color(0xFFFFC947).copy(alpha = tickAlpha), Offset(45f * s, 65f * s), Offset(54f * s, 56f * s), 2.4f * s, StrokeCap.Round)
                        drawLine(Color(0xFF262350).copy(alpha = tickAlpha), Offset(38f * s, 80f * s), Offset(49f * s, 76f * s), 4.4f * s, StrokeCap.Round)
                        drawLine(Color(0xFFFFC947).copy(alpha = tickAlpha), Offset(38f * s, 80f * s), Offset(49f * s, 76f * s), 2.4f * s, StrokeCap.Round)
                    }

                    // 4C. REWIND 时光回溯态（舒缓逆时针钟表律动 + 柔和青紫星轨 + ↺ 徽章）
                    if (rewind > 0.04f) {
                        val chronoPulse = (kotlin.math.sin(t * 4.0 * kotlin.math.PI).toFloat() + 1f) * 0.5f
                        drawTinyWhiteFourStar(Offset(102.5f * s, 126.2f * s), (2.2f + chronoPulse * 0.7f) * s, 0.80f * rewind)
                        drawTinyWhiteFourStar(Offset(146.2f * s, 125.0f * s), (2.2f + chronoPulse * 0.7f) * s, 0.80f * rewind)

                        // 双层舒缓错速旋转虚线时光轨道（外青逆旋 + 内紫慢速顺旋）
                        val centerPt = Offset(128f * s, 128f * s)
                        rotate(degrees = -t * 180f, pivot = centerPt) {
                            drawCircle(
                                color = Color(0xFF67D8FF).copy(alpha = 0.44f * rewind),
                                radius = 108f * s,
                                center = centerPt,
                                style = Stroke(
                                    width = 2.3f * s,
                                    cap = StrokeCap.Round,
                                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f * s, 14f * s), 0f),
                                ),
                            )
                        }
                        rotate(degrees = t * 90f, pivot = centerPt) {
                            drawCircle(
                                color = Color(0xFFC4B5FD).copy(alpha = 0.34f * rewind),
                                radius = 101f * s,
                                center = centerPt,
                                style = Stroke(
                                    width = 1.5f * s,
                                    cap = StrokeCap.Round,
                                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f * s, 18f * s), 0f),
                                ),
                            )
                        }

                        // 右上空域 ↺ 时光倒流赛璐璐徽章 (208, 76)（带深靛粗描边，舒缓逆旋）
                        val rc = Offset(208f * s, 76f * s)
                        drawCircle(Color(0xFF262350).copy(alpha = rewind), radius = 19.2f * s, center = rc)
                        drawCircle(Color(0xFF1A2250).copy(alpha = 0.95f * rewind), radius = 16.5f * s, center = rc)
                        drawCircle(Color(0xFF67D8FF).copy(alpha = rewind), radius = 16.5f * s, center = rc, style = Stroke(width = 2.8f * s))
                        rotate(degrees = -t * 180f, pivot = rc) {
                            drawArc(
                                color = Color.White.copy(alpha = rewind),
                                startAngle = -45f,
                                sweepAngle = 255f,
                                useCenter = false,
                                topLeft = Offset(rc.x - 9.2f * s, rc.y - 9.2f * s),
                                size = Size(18.4f * s, 18.4f * s),
                                style = Stroke(width = 3.0f * s, cap = StrokeCap.Round),
                            )
                            val arrowHead = Path().apply {
                                moveTo(rc.x - 11.5f * s, rc.y - 7.2f * s)
                                lineTo(rc.x - 8.4f * s, rc.y - 2.2f * s)
                                lineTo(rc.x - 2.6f * s, rc.y - 4.4f * s)
                            }
                            drawPath(
                                arrowHead,
                                color = Color(0xFF67D8FF).copy(alpha = rewind),
                                style = Stroke(width = 3.0f * s, cap = StrokeCap.Round, join = StrokeJoin.Round),
                            )
                        }
                        drawTinyWhiteFourStar(rc, (3.2f + chronoPulse * 1.4f) * s, 0.95f * rewind)

                        // 左耳旁深靛描边时光星尘尾迹
                        drawCelOutlinedFourStar(
                            center = Offset(48f * s, 63f * s),
                            radius = (5.4f + chronoPulse * 2.2f) * s,
                            fill = Color(0xFF67D8FF).copy(alpha = 0.96f * rewind),
                            outline = Color(0xFF262350).copy(alpha = rewind),
                            strokeWidth = 2.0f * s,
                        )
                        drawCelOutlinedFourStar(
                            center = Offset(39f * s, 85f * s),
                            radius = (4.0f + (1f - chronoPulse) * 1.6f) * s,
                            fill = Color(0xFFC4B5FD).copy(alpha = 0.92f * rewind),
                            outline = Color(0xFF262350).copy(alpha = rewind),
                            strokeWidth = 1.6f * s,
                        )
                    }
                }

                // 5. 右耳棱镜四芒星发卡 & 领口星徽柔和周期微闪（在 t=0.22..0.38 轻柔闪耀）
                if (t in 0.22f..0.38f) {
                    val p = kotlin.math.sin(((t - 0.22f) / 0.16f) * kotlin.math.PI).toFloat().coerceIn(0f, 1f)
                    val pinCenter = Offset(171f * s, 93f * s)
                    rotate(degrees = p * 22f, pivot = pinCenter) {
                        drawTinyWhiteFourStar(pinCenter, (5f + p * 7.5f) * s, 0.62f * p)
                    }
                    val broochCenter = Offset(123f * s, 195f * s)
                    drawTinyWhiteFourStar(broochCenter, (3.5f + p * 4.5f) * s, 0.52f * p)
                }

                // 6. 背景两颗微星错峰轻呼吸（柔和纵深感，不抢视觉焦点）
                val bgPulseA = (kotlin.math.sin(t * 2.0 * kotlin.math.PI).toFloat() + 1f) * 0.5f
                val bgPulseB = (kotlin.math.cos(t * 2.0 * kotlin.math.PI).toFloat() + 1f) * 0.5f
                drawTinyWhiteFourStar(Offset(217f * s, 79f * s), (3.0f + bgPulseA * 2.2f) * s, 0.30f * bgPulseA)
                drawTinyWhiteFourStar(Offset(44f * s, 154f * s), (3.0f + bgPulseB * 2.2f) * s, 0.30f * bgPulseB)
            }
        }

        // 外层稳固表圈（IDLE 香槟金 / HAPPY 樱粉金 / HISSING 柔脉冲红宝石 / ALERT 柔脉冲琥珀金 / REWIND 逆时针青紫时光环）
        Canvas(modifier = Modifier.fillMaxSize()) {
            val s = this.size.minDimension / 256f
            val r = 119f * s
            val c = Offset(this.size.width / 2f, this.size.height / 2f)
            val hiss = hissBlendState.value
            val happy = happyBlendState.value
            val alert = alertBlendState.value
            val rewind = rewindBlendState.value
            val rimSweepDeg = if (rewind > 0.5f) -clockState.value * 360f else clockState.value * 360f
            drawCircle(color = Color(0xFF262350), radius = r, center = c, style = Stroke(width = 5.2f * s))
            when {
                hiss > 0.04f -> {
                    val alertPulse = 0.86f + 0.14f * ((kotlin.math.sin(clockState.value * 6.0 * kotlin.math.PI).toFloat() + 1f) * 0.5f)
                    drawCircle(
                        color = lerp(Color(0xFFE0BA64), Color(0xFFFF3B74), hiss).copy(alpha = alertPulse),
                        radius = r,
                        center = c,
                        style = Stroke(width = 3.8f * s),
                    )
                }
                alert > 0.04f -> {
                    val cautionPulse = 0.88f + 0.12f * ((kotlin.math.sin(clockState.value * 4.0 * kotlin.math.PI).toFloat() + 1f) * 0.5f)
                    drawCircle(
                        color = lerp(Color(0xFFE0BA64), Color(0xFFF5A623), alert).copy(alpha = cautionPulse),
                        radius = r,
                        center = c,
                        style = Stroke(width = 3.8f * s),
                    )
                }
                rewind > 0.04f -> {
                    drawCircle(
                        brush = Brush.linearGradient(
                            colors = listOf(Color(0xFF67D8FF), Color(0xFF8392FF), Color(0xFFC4B5FD)),
                            start = Offset(c.x - r, c.y - r),
                            end = Offset(c.x + r, c.y + r),
                        ),
                        radius = r,
                        center = c,
                        style = Stroke(width = 3.8f * s),
                        alpha = 0.72f + 0.28f * rewind,
                    )
                }
                happy > 0.04f -> {
                    drawCircle(
                        brush = Brush.linearGradient(
                            colors = listOf(Color(0xFFFFD6E8), Color(0xFFFF85B8), Color(0xFFE0BA64)),
                            start = Offset(c.x - r, c.y - r),
                            end = Offset(c.x + r, c.y + r),
                        ),
                        radius = r,
                        center = c,
                        style = Stroke(width = 3.8f * s),
                    )
                }
                else -> {
                    drawCircle(
                        brush = Brush.linearGradient(
                            colors = listOf(Color(0xFFFFF0BF), Color(0xFFE0BA64), Color(0xFFA87E34)),
                            start = Offset(c.x - r, c.y - r),
                            end = Offset(c.x + r, c.y + r),
                        ),
                        radius = r,
                        center = c,
                        style = Stroke(width = 3.6f * s),
                    )
                }
            }
            // 表圈轻柔金属彗尾弧 + 精致四芒星闪光巡航（克制不抢眼）
            val tailSweep = if (rewind > 0.5f) 22f else -22f
            drawArc(
                color = if (rewind > 0.5f) Color(0xFFD6F7FF).copy(alpha = 0.42f) else Color.White.copy(alpha = 0.38f),
                startAngle = rimSweepDeg,
                sweepAngle = tailSweep,
                useCenter = false,
                topLeft = Offset(c.x - r, c.y - r),
                size = Size(r * 2f, r * 2f),
                style = Stroke(width = 2.2f * s, cap = StrokeCap.Round),
            )
            val arcRad = Math.toRadians(rimSweepDeg.toDouble())
            val glintPos = Offset(
                c.x + (r * kotlin.math.cos(arcRad)).toFloat(),
                c.y + (r * kotlin.math.sin(arcRad)).toFloat(),
            )
            drawTinyWhiteFourStar(
                center = glintPos,
                radius = 4.2f * s,
                alpha = if (rewind > 0.5f) 0.80f else 0.72f,
            )
        }
    }
}

private fun DrawScope.drawCelGlossHeart(
    center: Offset,
    scale: Float,
    rotationDeg: Float,
    fill: Color,
    outline: Color,
    highlight: Color,
) {
    rotate(degrees = rotationDeg, pivot = center) {
        val heart = Path().apply {
            moveTo(center.x, center.y + 10f * scale)
            cubicTo(
                center.x - 11f * scale, center.y + 2f * scale,
                center.x - 13f * scale, center.y - 8f * scale,
                center.x - 6f * scale, center.y - 11f * scale,
            )
            cubicTo(
                center.x - 2f * scale, center.y - 13f * scale,
                center.x, center.y - 9f * scale,
                center.x, center.y - 6f * scale,
            )
            cubicTo(
                center.x, center.y - 9f * scale,
                center.x + 2f * scale, center.y - 13f * scale,
                center.x + 6f * scale, center.y - 11f * scale,
            )
            cubicTo(
                center.x + 13f * scale, center.y - 8f * scale,
                center.x + 11f * scale, center.y + 2f * scale,
                center.x, center.y + 10f * scale,
            )
            close()
        }
        drawPath(heart, color = outline, style = Stroke(width = 3.4f * scale, join = StrokeJoin.Round))
        drawPath(heart, color = fill)
        drawOval(
            color = highlight,
            topLeft = Offset(center.x - 6.2f * scale, center.y - 7.1f * scale),
            size = Size(4.4f * scale, 2.6f * scale),
        )
    }
}

private fun DrawScope.drawCelOutlinedFourStar(
    center: Offset,
    radius: Float,
    fill: Color,
    outline: Color,
    strokeWidth: Float,
) {
    if (radius <= 0.4f) return
    val inner = radius * 0.27f
    val p = Path().apply {
        moveTo(center.x, center.y - radius)
        lineTo(center.x + inner, center.y - inner)
        lineTo(center.x + radius, center.y)
        lineTo(center.x + inner, center.y + inner)
        lineTo(center.x, center.y + radius)
        lineTo(center.x - inner, center.y + inner)
        lineTo(center.x - radius, center.y)
        lineTo(center.x - inner, center.y - inner)
        close()
    }
    if (strokeWidth > 0.1f && outline.alpha > 0.01f) {
        drawPath(p, color = outline, style = Stroke(width = strokeWidth, join = StrokeJoin.Round))
    }
    drawPath(p, color = fill)
}

private fun DrawScope.drawTinyWhiteFourStar(center: Offset, radius: Float, alpha: Float) {
    if (radius <= 0.3f || alpha <= 0.02f) return
    val inner = radius * 0.24f
    val p = Path().apply {
        moveTo(center.x, center.y - radius)
        lineTo(center.x + inner, center.y - inner)
        lineTo(center.x + radius, center.y)
        lineTo(center.x + inner, center.y + inner)
        lineTo(center.x, center.y + radius)
        lineTo(center.x - inner, center.y + inner)
        lineTo(center.x - radius, center.y)
        lineTo(center.x - inner, center.y - inner)
        close()
    }
    drawPath(p, color = Color.White.copy(alpha = alpha.coerceIn(0f, 1f)))
}
