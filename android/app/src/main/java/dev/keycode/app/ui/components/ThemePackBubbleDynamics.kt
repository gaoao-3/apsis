package dev.keycode.app.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.keycode.app.ui.theme.ActiveThemePackState
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import dev.keycode.app.ui.theme.ThemePackAiCardChrome
import dev.keycode.app.ui.theme.ThemePackBubbleStyle
import dev.keycode.app.ui.theme.ThemePackEnvironmentLevel
import dev.keycode.app.ui.theme.ThemePackLayoutArchetype
import dev.keycode.app.ui.theme.ThemePackSlot
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * 5 套通用昼夜双模用户气泡修饰符（120Hz 纯 GPU graphicsLayer + drawWithContent，零逐帧分配，零角色硬编码）：
 * - 立体柔光内景深：顶部柔和受光 + 底部微沉影，取代扁平纯色块；
 * - 通用骨架工艺层（画卷折笺/夜雨微晕、星仪四芒星/轨道弧、工程蓝图右标尺、禅意墨韵引线、原生液态轻棱）；
 * - 若外部主题包自带 `bubbleCrest` 角标，自动让出边角位置，绝不重叠；
 * - 克制 0.85dp 融合棱边：顶缘微高光随 2.5D 陀螺仪柔和流动，摒弃刺眼整圈粗白框；
 * - 触感微动效：新消息弹性绽放、按压柔韧回弹、轻点液态流光扫掠。
 */
fun Modifier.livingUserBubble(
    messageId: String,
    isFreshMessage: Boolean,
    interactionSource: MutableInteractionSource,
    tapTriggerSeq: Long,
    accentColor: Color,
    isDark: Boolean,
    cornerRadiusDp: Dp = 18.dp,
    shape: Shape = RoundedCornerShape(cornerRadiusDp),
    layoutArchetype: ThemePackLayoutArchetype? = null,
    bubbleStyle: ThemePackBubbleStyle = ThemePackBubbleStyle.DEFAULT,
    fillColor: Color? = null,
    accent2Color: Color? = null,
    accent3Color: Color? = null,
    hasCustomCrest: Boolean = false,
    isSoftTint: Boolean = false,
    onCenterChanged: ((Offset) -> Unit)? = null,
): Modifier = composed {
    val env = LocalThemePackEnvironment.current
    val dslUserBubble = dev.keycode.app.ui.theme.LocalActiveThemePack.current?.layoutDsl?.chat?.userBubble
    val pressed by interactionSource.collectIsPressedAsState()

    val enterScale = remember(messageId) { Animatable(if (isFreshMessage) 0.94f else 1f) }
    val enterAlpha = remember(messageId) { Animatable(if (isFreshMessage) 0f else 1f) }
    val enterOffsetY = remember(messageId) { Animatable(if (isFreshMessage) 10f else 0f) }

    val tapBounce = remember(messageId) { Animatable(0f) }
    val sheenProgress = remember(messageId) { Animatable(if (isFreshMessage) 0f else 1.5f) }

    LaunchedEffect(messageId) {
        if (isFreshMessage) {
            enterAlpha.animateTo(1f, animationSpec = tween(durationMillis = 200, easing = dev.keycode.app.ui.theme.MotionTokens.ColorOsLuminousEasing))
        }
    }
    LaunchedEffect(messageId) {
        if (isFreshMessage) {
            enterOffsetY.animateTo(0f, animationSpec = dev.keycode.app.ui.theme.MotionTokens.ColorOsPopoverRevealSpring)
        }
    }
    LaunchedEffect(messageId) {
        if (isFreshMessage) {
            enterScale.animateTo(1f, animationSpec = dev.keycode.app.ui.theme.MotionTokens.ColorOsPopoverRevealSpring)
            sheenProgress.snapTo(-0.35f)
            sheenProgress.animateTo(1.45f, animationSpec = tween(durationMillis = 480, easing = dev.keycode.app.ui.theme.MotionTokens.ColorOsLuminousEasing))
        }
    }

    LaunchedEffect(tapTriggerSeq) {
        if (tapTriggerSeq > 0L) {
            tapBounce.animateTo(1f, animationSpec = spring(dampingRatio = 0.85f, stiffness = 560f))
            tapBounce.animateTo(0f, animationSpec = dev.keycode.app.ui.theme.MotionTokens.ColorOsPopoverRevealSpring)
        }
    }
    LaunchedEffect(tapTriggerSeq) {
        if (tapTriggerSeq > 0L) {
            sheenProgress.snapTo(-0.35f)
            sheenProgress.animateTo(1.45f, animationSpec = tween(durationMillis = 420, easing = dev.keycode.app.ui.theme.MotionTokens.ColorOsLuminousEasing))
        }
    }

    val pressScaleState = animateFloatAsState(
        targetValue = if (pressed) 0.976f else 1f,
        animationSpec = dev.keycode.app.ui.theme.MotionTokens.ColorOsPressSpring,
        label = "bubble-press-scale",
    )
    val clipOutlinePath = remember { Path() }
    val ornamentPath = remember { Path() }
    val drawCache = remember(shape, accentColor, fillColor, accent2Color, accent3Color, isDark, layoutArchetype, bubbleStyle, hasCustomCrest) {
        object {
            var lastSize: Size = Size.Unspecified
            var lastLayoutDirection: LayoutDirection? = null
            var cachedOutline: Outline? = null
            var lastRimWidth: Float = -1f
            var lastRimHeight: Float = -1f
            var lastQuantizedShift: Int = Int.MIN_VALUE
            var cachedRimBrush: Brush? = null
            var cachedFillBrush: Brush? = null
            var cachedDepthBrush: Brush? = null
            var lastCenterX: Float = Float.NaN
            var lastCenterY: Float = Float.NaN
        }
    }
    val dashEffect = remember { PathEffect.dashPathEffect(floatArrayOf(5f, 8f), 0f) }

    this
        .onGloballyPositioned { coords ->
            if (onCenterChanged != null && coords.isAttached) {
                val pos = coords.positionInRoot()
                val cx = pos.x + coords.size.width * 0.5f
                val cy = pos.y + coords.size.height * 0.5f
                if (drawCache.lastCenterX.isNaN() ||
                    abs(cx - drawCache.lastCenterX) >= 1f ||
                    abs(cy - drawCache.lastCenterY) >= 1f
                ) {
                    drawCache.lastCenterX = cx
                    drawCache.lastCenterY = cy
                    onCenterChanged(Offset(cx, cy))
                }
            }
        }
        .graphicsLayer {
            val bounce = tapBounce.value
            val pressScale = pressScaleState.value
            val s = enterScale.value * pressScale * (1f + bounce * 0.012f)
            scaleX = s
            scaleY = s
            translationY = enterOffsetY.value * density - bounce * 1.2f * density
            alpha = enterAlpha.value
            transformOrigin = TransformOrigin(0.88f, 0.85f)
        }
        .drawWithContent {
            val w = size.width
            val h = size.height
            if (w <= 1f || h <= 1f) {
                drawContent()
                return@drawWithContent
            }

            val outline = if (drawCache.cachedOutline != null &&
                drawCache.lastSize == size &&
                drawCache.lastLayoutDirection == layoutDirection
            ) {
                drawCache.cachedOutline!!
            } else {
                shape.createOutline(size, layoutDirection, this).also {
                    drawCache.lastSize = size
                    drawCache.lastLayoutDirection = layoutDirection
                    drawCache.cachedOutline = it
                    drawCache.cachedFillBrush = fillColor?.let { base ->
                        val topLift = if (isDark) 0.08f else 0.06f
                        val botShade = if (isDark) 0.14f else 0.08f
                        val topColor = Color(
                            red = (base.red + (1f - base.red) * topLift).coerceIn(0f, 1f),
                            green = (base.green + (1f - base.green) * topLift).coerceIn(0f, 1f),
                            blue = (base.blue + (1f - base.blue) * topLift).coerceIn(0f, 1f),
                            alpha = base.alpha,
                        )
                        val botColor = Color(
                            red = (base.red * (1f - botShade)).coerceIn(0f, 1f),
                            green = (base.green * (1f - botShade)).coerceIn(0f, 1f),
                            blue = (base.blue * (1f - botShade)).coerceIn(0f, 1f),
                            alpha = base.alpha,
                        )
                        Brush.verticalGradient(
                            colors = listOf(topColor, base, botColor),
                            startY = 0f,
                            endY = h,
                        )
                    }
                    drawCache.cachedDepthBrush = Brush.verticalGradient(
                        colorStops = arrayOf(
                            0.0f to Color.White.copy(alpha = if (isDark) 0.08f else 0.15f),
                            0.36f to Color.Transparent,
                            0.80f to Color.Transparent,
                            1.0f to Color.Black.copy(alpha = if (isDark) 0.14f else 0.05f),
                        ),
                        startY = 0f,
                        endY = h,
                    )
                }
            }

            val isZen = bubbleStyle == ThemePackBubbleStyle.ZEN_MANUSCRIPT ||
                layoutArchetype == ThemePackLayoutArchetype.ZEN_SCROLL
            val hasTailSpace = bubbleStyle == ThemePackBubbleStyle.WASHI_FOLIO
            val bw = if (hasTailSpace) (w - 6.5.dp.toPx()).coerceAtLeast(w * 0.6f) else w
            val goldAccent = accent3Color ?: Color(0xFFD4B475)
            val secondaryAccent = accent2Color ?: accentColor

            // 底层填充与主题精雕工艺层（严格位于正文下方，100% 不遮字）
            clipOutlinePath.reset()
            clipOutlinePath.addOutline(outline)
            clipPath(clipOutlinePath) {
                if (isSoftTint) {
                    fillColor?.let { drawRect(color = it) }
                } else {
                    drawCache.cachedFillBrush?.let { drawRect(brush = it) }
                    if (!isZen) {
                        drawCache.cachedDepthBrush?.let { drawRect(brush = it) }
                        drawBubbleInnerCraft(
                            style = bubbleStyle,
                            isDark = isDark,
                            w = w,
                            bw = bw,
                            h = h,
                            accentColor = accentColor,
                            secondaryAccent = secondaryAccent,
                            goldAccent = goldAccent,
                            ornamentPath = ornamentPath,
                            dashEffect = dashEffect,
                        )
                    }
                }
            }

            drawContent()

            if (isSoftTint) {
                // 柔色气泡：日间纯净白气泡加一圈极浅柔和青雾微投影托起，夜间极轻半透边缘
                if (!isDark) {
                    drawOutline(
                        outline = outline,
                        color = accentColor.copy(alpha = 0.08f),
                        style = Stroke(width = 2.0.dp.toPx(), join = StrokeJoin.Round),
                    )
                }
                drawOutline(
                    outline = outline,
                    color = accentColor.copy(alpha = if (isDark) 0.22f else 0.14f),
                    style = Stroke(width = 0.65.dp.toPx()),
                )
            } else if (isZen) {
                // 禅意文档流：左侧圆头渐变墨韵竖线 + 左上角微折角批注引标
                val barX = 2.dp.toPx()
                val insetY = 6.dp.toPx()
                val endY = (h - insetY).coerceAtLeast(insetY + 4f)
                drawLine(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            accentColor.copy(alpha = 0.90f),
                            accentColor.copy(alpha = 0.28f),
                        ),
                        startY = insetY,
                        endY = endY,
                    ),
                    start = Offset(barX, insetY),
                    end = Offset(barX, endY),
                    strokeWidth = 2.6.dp.toPx(),
                    cap = StrokeCap.Round,
                )
                val qx = 8.dp.toPx()
                val qy = 5.dp.toPx()
                val qLen = 5.dp.toPx()
                drawLine(
                    color = accentColor.copy(alpha = if (isDark) 0.34f else 0.30f),
                    start = Offset(qx, qy),
                    end = Offset(qx + qLen, qy),
                    strokeWidth = 0.9.dp.toPx(),
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = accentColor.copy(alpha = if (isDark) 0.34f else 0.30f),
                    start = Offset(qx, qy),
                    end = Offset(qx, qy + qLen * 0.85f),
                    strokeWidth = 0.9.dp.toPx(),
                    cap = StrokeCap.Round,
                )
            } else {
                // 3. 克制 0.85dp 融合折射边（顶缘微光随 2.5D 陀螺仪漂移，拒绝生硬粗白框）
                val gyroShift = (env?.gyroX ?: 0f) * w * 0.22f
                val quantizedShift = gyroShift.roundToInt()
                val rimBrush = if (drawCache.cachedRimBrush != null &&
                    drawCache.lastRimWidth == w &&
                    drawCache.lastRimHeight == h &&
                    drawCache.lastQuantizedShift == quantizedShift
                ) {
                    drawCache.cachedRimBrush!!
                } else {
                    val isOrbit = bubbleStyle == ThemePackBubbleStyle.ORBIT_PRISM
                    val isWashi = bubbleStyle == ThemePackBubbleStyle.WASHI_FOLIO
                    val topSpec = when {
                        isOrbit -> if (isDark) 0.38f else 0.64f
                        isWashi -> if (isDark) 0.30f else 0.50f
                        else -> if (isDark) 0.24f else 0.44f
                    }
                    val midTint = when {
                        isOrbit && isDark -> accentColor.copy(alpha = 0.52f)
                        isWashi && !isDark -> goldAccent.copy(alpha = 0.55f)
                        isWashi && isDark -> secondaryAccent.copy(alpha = 0.44f)
                        else -> accentColor.copy(alpha = if (isDark) 0.26f else 0.22f)
                    }
                    Brush.linearGradient(
                        colorStops = arrayOf(
                            0.0f to Color.White.copy(alpha = topSpec),
                            0.42f to midTint,
                            1.0f to Color.Black.copy(alpha = if (isDark) 0.22f else 0.08f),
                        ),
                        start = Offset(-w * 0.08f + quantizedShift, 0f),
                        end = Offset(w * 1.08f + quantizedShift, h),
                    ).also {
                        drawCache.lastRimWidth = w
                        drawCache.lastRimHeight = h
                        drawCache.lastQuantizedShift = quantizedShift
                        drawCache.cachedRimBrush = it
                    }
                }
                if (dslUserBubble != null) {
                    when (dslUserBubble.surface) {
                        dev.keycode.app.ui.theme.DslSurfaceKind.DOUBLE_BEZEL -> {
                            drawOutline(
                                outline = outline,
                                color = Color.White.copy(alpha = if (isDark) 0.78f else 0.94f),
                                style = Stroke(width = 1.55.dp.toPx(), join = StrokeJoin.Round),
                            )
                            val innerTone = when (dslUserBubble.innerBezelTone) {
                                dev.keycode.app.ui.theme.DslBezelTone.ACCENT -> accentColor
                                dev.keycode.app.ui.theme.DslBezelTone.ACCENT2 -> secondaryAccent
                                dev.keycode.app.ui.theme.DslBezelTone.WHITE_DARK -> Color.White
                                dev.keycode.app.ui.theme.DslBezelTone.BORDER -> accentColor.copy(alpha = 0.45f)
                            }
                            clipOutlinePath.reset()
                            clipOutlinePath.addOutline(outline)
                            clipPath(clipOutlinePath) {
                                val inset = 2.3.dp.toPx()
                                val rOuter = min(cornerRadiusDp.toPx(), min(w, h) * 0.44f)
                                val rInner = (rOuter - inset).coerceAtLeast(3f)
                                drawRoundRect(
                                    color = innerTone.copy(alpha = if (isDark) 0.62f else 0.54f),
                                    topLeft = Offset(inset, inset),
                                    size = Size((w - inset * 2f).coerceAtLeast(1f), (h - inset * 2f).coerceAtLeast(1f)),
                                    cornerRadius = CornerRadius(rInner, rInner),
                                    style = Stroke(width = 1.0.dp.toPx()),
                                )
                            }
                        }

                        dev.keycode.app.ui.theme.DslSurfaceKind.HARD_BEZEL -> {
                            drawOutline(
                                outline = outline,
                                color = Color.White.copy(alpha = if (isDark) 0.72f else 0.90f),
                                style = Stroke(width = 1.5.dp.toPx(), join = StrokeJoin.Round),
                            )
                        }

                        dev.keycode.app.ui.theme.DslSurfaceKind.SOLID_CARD -> {
                            drawOutline(
                                outline = outline,
                                color = accentColor.copy(alpha = if (isDark) 0.36f else 0.28f),
                                style = Stroke(width = 0.75.dp.toPx(), join = StrokeJoin.Round),
                            )
                        }

                        dev.keycode.app.ui.theme.DslSurfaceKind.TONAL_FLAT -> {
                            drawOutline(
                                outline = outline,
                                color = accentColor.copy(alpha = if (isDark) 0.22f else 0.16f),
                                style = Stroke(width = 0.75.dp.toPx(), join = StrokeJoin.Round),
                            )
                        }

                        dev.keycode.app.ui.theme.DslSurfaceKind.BARE -> Unit

                        dev.keycode.app.ui.theme.DslSurfaceKind.FRAMELESS_RAIL -> {
                            val railW = 2.8.dp.toPx()
                            drawLine(
                                color = accentColor.copy(alpha = 0.85f),
                                start = Offset(railW * 0.5f, 4.dp.toPx()),
                                end = Offset(railW * 0.5f, (h - 4.dp.toPx()).coerceAtLeast(4.dp.toPx())),
                                strokeWidth = railW,
                                cap = StrokeCap.Round,
                            )
                        }

                        else -> {
                            drawOutline(
                                outline = outline,
                                brush = rimBrush,
                                style = Stroke(width = 0.9.dp.toPx(), join = StrokeJoin.Round),
                            )
                        }
                    }
                } else if (bubbleStyle == ThemePackBubbleStyle.Y2K_ACRYLIC) {
                    // Y2K 双层硬质亚克力边线（外 1.55dp 亮白硬框 + 内缩 2.3dp 撞色细线，裁切在轮廓内避免右上尖角溢出）
                    drawOutline(
                        outline = outline,
                        color = Color.White.copy(alpha = if (isDark) 0.78f else 0.94f),
                        style = Stroke(width = 1.55.dp.toPx(), join = StrokeJoin.Round),
                    )
                    clipOutlinePath.reset()
                    clipOutlinePath.addOutline(outline)
                    clipPath(clipOutlinePath) {
                        val inset = 2.3.dp.toPx()
                        val rOuter = min(cornerRadiusDp.toPx(), min(w, h) * 0.44f)
                        val rInner = (rOuter - inset).coerceAtLeast(3f)
                        drawRoundRect(
                            color = secondaryAccent.copy(alpha = if (isDark) 0.62f else 0.54f),
                            topLeft = Offset(inset, inset),
                            size = Size((w - inset * 2f).coerceAtLeast(1f), (h - inset * 2f).coerceAtLeast(1f)),
                            cornerRadius = CornerRadius(rInner, rInner),
                            style = Stroke(width = 1.0.dp.toPx()),
                        )
                    }
                } else {
                    val strokeW = when (bubbleStyle) {
                        ThemePackBubbleStyle.ORBIT_PRISM,
                        ThemePackBubbleStyle.WASHI_FOLIO,
                        -> 0.9.dp.toPx()
                        else -> 0.8.dp.toPx()
                    }
                    drawOutline(
                        outline = outline,
                        brush = rimBrush,
                        style = Stroke(width = strokeW, join = StrokeJoin.Round),
                    )
                }

                // 4. 通用骨架边角微徽（若外部主题包自带 bubbleCrest，则让出位置避免重叠）
                if (!hasCustomCrest) {
                    drawBubbleEdgeCrest(
                        style = bubbleStyle,
                        isDark = isDark,
                        bw = bw,
                        h = h,
                        accentColor = accentColor,
                        secondaryAccent = secondaryAccent,
                        goldAccent = goldAccent,
                        ornamentPath = ornamentPath,
                    )
                }
            }

            // 5. 点击/发送斜向液态流光扫掠 + 右上角短促四芒星微闪（严格裁切/贴合轮廓）
            val p = sheenProgress.value
            if (p in -0.34f..1.44f) {
                val bandW = w * 0.38f
                val cx = w * p
                val sheenBrush = Brush.linearGradient(
                    colors = listOf(
                        Color.Transparent,
                        Color.White.copy(alpha = if (isDark) 0.18f else 0.28f),
                        Color.Transparent,
                    ),
                    start = Offset(cx - bandW, 0f),
                    end = Offset(cx + bandW * 0.4f, h),
                )
                clipOutlinePath.reset()
                clipOutlinePath.addOutline(outline)
                clipPath(clipOutlinePath) {
                    drawRect(brush = sheenBrush)
                }
                if (p in 0.40f..1.35f) {
                    val u = ((p - 0.40f) / 0.95f).coerceIn(0f, 1f)
                    val glint = sin(u * Math.PI).toFloat().coerceIn(0f, 1f)
                    if (glint > 0.06f) {
                        val sx = (bw - 8.dp.toPx()).coerceAtLeast(8.dp.toPx())
                        val sy = 7.dp.toPx()
                        val outerR = (5.2.dp.toPx() * (0.4f + 0.6f * glint))
                        drawCircle(
                            color = Color.White.copy(alpha = glint * 0.34f),
                            radius = outerR * 1.45f,
                            center = Offset(sx, sy),
                        )
                        rotate(degrees = u * 38f, pivot = Offset(sx, sy)) {
                            drawFourPointStar(
                                cx = sx,
                                cy = sy,
                                outerR = outerR,
                                innerR = outerR * 0.26f,
                                color = Color.White.copy(alpha = (glint * 0.92f).coerceIn(0f, 0.92f)),
                                path = ornamentPath,
                            )
                        }
                    }
                }
            }
        }
}

/**
 * 供聊天页 LazyColumn 挂载的零侵入滚动弹性冲量监听器：
 * 仅在 onPostScroll 中读取已消费滚动位移与轻微越界推力，始终返回 Offset.Zero，不干扰原生滚动与跟底。
 */
@Composable
fun rememberInteractiveBubbleScrollConnection(
    controller: ThemePackEnvironmentController?,
    enabled: Boolean,
): NestedScrollConnection {
    val density = androidx.compose.ui.platform.LocalDensity.current.density
    return remember(controller, enabled, density) {
        object : NestedScrollConnection {
            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource,
            ): Offset {
                if (enabled && controller != null) {
                    val impulse = consumed.y + available.y * 0.45f
                    if (abs(impulse) >= 0.4f) {
                        controller.feedScrollImpulse(impulse, density)
                    }
                }
                return Offset.Zero
            }
        }
    }
}

/**
 * 120Hz 零重组「气泡随动」修饰符（参考 QQ 互动主题气泡随动）：
 * - 二阶欠阻尼弹簧滚动随动：按气泡在屏幕中的垂直位置施加错峰弹性位移（≤ ±8.2dp）与松手柔韧微过冲回弹；
 * - 场景涟漪波及微抬 + 双子四芒星微闪：点击背景荡开水波（可达 320dp）经过附近气泡时轻抬呼吸并在边角闪烁双星芒；
 * - 全程纯 GPU graphicsLayer / drawWithContent，绝不使用 LazyLayoutItemAnimator / animateItem。
 */
fun Modifier.interactiveBubbleFollow(
    accentColor: Color,
    isDark: Boolean,
    isUserBubble: Boolean = false,
    enabled: Boolean = true,
): Modifier = composed {
    val env = LocalThemePackEnvironment.current
    val envLevel = LocalThemeEnvironmentLevel.current
    if (!enabled || env == null || envLevel == ThemePackEnvironmentLevel.OFF) return@composed this

    val geo = remember { FloatArray(3) { Float.NaN } }
    val glintPath = remember { Path() }
    val intensityScale = if (envLevel == ThemePackEnvironmentLevel.VIVID) 1.22f else 0.96f

    fun computeWaveStrength(cx: Float, cy: Float, waveOrigin: Offset, waveRDp: Float, envelope: Float, density: Float): Float {
        if (envelope <= 0.01f || cx.isNaN() || cy.isNaN()) return 0f
        val distDp = hypot(cx - waveOrigin.x, cy - waveOrigin.y) / density.coerceAtLeast(1f)
        if (distDp > 320f) return 0f
        val delta = (distDp - waveRDp) / 48f
        val band = exp(-(delta * delta).toDouble()).toFloat()
        val reach = (1f - distDp / 320f).coerceIn(0f, 1f)
        return (band * reach * envelope).coerceIn(0f, 1f)
    }

    this
        .onGloballyPositioned { coords ->
            if (coords.isAttached) {
                val pos = coords.positionInRoot()
                val cx = pos.x + coords.size.width * 0.5f
                val cy = pos.y + coords.size.height * 0.5f
                if (geo[0].isNaN() || abs(cx - geo[0]) >= 2f || abs(cy - geo[1]) >= 2f) {
                    geo[0] = cx
                    geo[1] = cy
                    geo[2] = pos.y
                }
            }
        }
        .graphicsLayer {
            val elasticDp = env.scrollElasticDp
            val envWave = env.rippleWaveEnvelope
            val waveRDp = env.rippleWaveRadiusDp
            val hasScroll = abs(elasticDp) > 0.03f
            val waveStrength = if (envWave > 0.01f) {
                computeWaveStrength(geo[0], geo[1], env.rippleWaveOrigin, waveRDp, envWave, density) * intensityScale
            } else {
                0f
            }
            if (!hasScroll && waveStrength <= 0.005f) return@graphicsLayer

            var dyPx = 0f
            var scaleMul = 1f
            var scaleYExtra = 1f
            if (hasScroll) {
                // 按气泡在屏幕垂直带的位置拉出平滑错峰相位，用户气泡额外多一点轻盈弹性
                val normY = if (geo[1].isNaN()) 0.5f else (geo[1] / (820f * density)).coerceIn(0f, 1f)
                val edgeWeight = if (elasticDp > 0f) (0.38f + 0.68f * normY) else (0.38f + 0.68f * (1f - normY))
                val roleWeight = if (isUserBubble) 1.12f else 0.94f
                val maxLagPx = 7.4.dp.toPx() * intensityScale
                val lagPx = (elasticDp * density * 0.68f * edgeWeight * roleWeight * intensityScale).coerceIn(-maxLagPx, maxLagPx)
                dyPx += lagPx
                scaleYExtra = (1f + abs(lagPx) / maxLagPx.coerceAtLeast(1f) * 0.0095f).coerceAtMost(1.011f)
            }
            if (waveStrength > 0.005f) {
                dyPx -= waveStrength * 3.8.dp.toPx()
                scaleMul += waveStrength * 0.014f
            }
            translationY = dyPx
            scaleX = scaleMul
            scaleY = scaleMul * scaleYExtra
            transformOrigin = if (isUserBubble) TransformOrigin(0.86f, 0.5f) else TransformOrigin(0.14f, 0.5f)
        }
        .drawWithContent {
            drawContent()
            val envWave = env.rippleWaveEnvelope
            if (envWave <= 0.02f) return@drawWithContent
            val waveStrength = computeWaveStrength(geo[0], geo[1], env.rippleWaveOrigin, env.rippleWaveRadiusDp, envWave, density) * intensityScale
            if (waveStrength > 0.08f && size.width > 24f && size.height > 18f) {
                val sx = if (isUserBubble) size.width - 10.dp.toPx() else 10.dp.toPx()
                val sy = 8.dp.toPx().coerceAtMost(size.height * 0.35f)
                val outerR = 6.2.dp.toPx() * (0.45f + 0.68f * waveStrength)
                val starAlpha = (waveStrength * 0.94f).coerceIn(0f, 0.94f)
                drawCircle(
                    color = accentColor.copy(alpha = starAlpha * 0.32f),
                    radius = outerR * 1.75f,
                    center = Offset(sx, sy),
                )
                rotate(degrees = (1f - envWave) * 48f, pivot = Offset(sx, sy)) {
                    if (!isDark) {
                        drawFourPointStar(
                            cx = sx,
                            cy = sy,
                            outerR = outerR * 1.18f,
                            innerR = outerR * 0.30f,
                            color = accentColor.copy(alpha = (starAlpha * 0.78f).coerceIn(0f, 0.78f)),
                            path = glintPath,
                        )
                    }
                    drawFourPointStar(
                        cx = sx,
                        cy = sy,
                        outerR = outerR,
                        innerR = outerR * 0.25f,
                        color = Color.White.copy(alpha = starAlpha),
                        path = glintPath,
                    )
                }
                // 伴生微星芒（双子闪耀）
                val subX = if (isUserBubble) sx - 11.dp.toPx() else sx + 11.dp.toPx()
                val subY = sy + 7.dp.toPx()
                val subR = outerR * 0.48f
                rotate(degrees = -(1f - envWave) * 32f, pivot = Offset(subX, subY)) {
                    drawFourPointStar(
                        cx = subX,
                        cy = subY,
                        outerR = subR,
                        innerR = subR * 0.28f,
                        color = if (isDark) Color(0xFFF3FFFD).copy(alpha = starAlpha * 0.85f) else accentColor.copy(alpha = starAlpha * 0.80f),
                        path = glintPath,
                    )
                }
            }
        }
}

private fun DrawScope.drawBubbleInnerCraft(
    style: ThemePackBubbleStyle,
    isDark: Boolean,
    w: Float,
    bw: Float,
    h: Float,
    accentColor: Color,
    secondaryAccent: Color,
    goldAccent: Color,
    ornamentPath: Path,
    dashEffect: PathEffect,
) {
    when (style) {
        ThemePackBubbleStyle.WASHI_FOLIO -> {
            if (!isDark) {
                // 昼 · 清雅书斋：极淡横帘宣纸纹 + 泥金断开内细框 + 右上折纸三角
                var y = 9.dp.toPx()
                val step = 8.dp.toPx()
                val padX = 6.dp.toPx()
                while (y < h - 6.dp.toPx()) {
                    drawLine(
                        color = Color(0xFFFFF8EA).copy(alpha = 0.065f),
                        start = Offset(padX, y),
                        end = Offset((bw - padX).coerceAtLeast(padX), y),
                        strokeWidth = 0.6.dp.toPx(),
                    )
                    y += step
                }
                val inset = 4.dp.toPx()
                val fold = min(9.5.dp.toPx(), min(bw * 0.28f, h * 0.30f))
                val frameColor = goldAccent.copy(alpha = 0.34f)
                val sw = 0.75.dp.toPx()
                if (bw > 30.dp.toPx()) {
                    drawLine(frameColor, Offset(10.dp.toPx(), inset), Offset((bw - fold - 4.dp.toPx()).coerceAtLeast(12.dp.toPx()), inset), sw, StrokeCap.Round)
                    drawLine(frameColor, Offset(10.dp.toPx(), h - inset), Offset((bw - 16.dp.toPx()).coerceAtLeast(12.dp.toPx()), h - inset), sw, StrokeCap.Round)
                }
                if (h > 22.dp.toPx()) {
                    drawLine(frameColor, Offset(inset, 10.dp.toPx()), Offset(inset, h - 10.dp.toPx()), sw, StrokeCap.Round)
                }
                // 右上微折纸角
                ornamentPath.reset()
                ornamentPath.moveTo(bw - fold, 0f)
                ornamentPath.lineTo(bw - fold, fold)
                ornamentPath.lineTo(bw, fold)
                ornamentPath.close()
                drawPath(ornamentPath, color = goldAccent.copy(alpha = 0.78f))
                drawLine(
                    color = Color.Black.copy(alpha = 0.22f),
                    start = Offset(bw - fold, fold),
                    end = Offset(bw, fold),
                    strokeWidth = 0.7.dp.toPx(),
                )
            } else {
                // 夜 · 苔庭夜雨：左上石灯笼暖琥珀晕光 + 右上斜雨微丝 + 细金角标
                val glowCenter = Offset(13.dp.toPx(), 10.dp.toPx())
                val glowRadius = 26.dp.toPx()
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(accentColor.copy(alpha = 0.30f), Color.Transparent),
                        center = glowCenter,
                        radius = glowRadius,
                    ),
                    radius = glowRadius,
                    center = glowCenter,
                )
                val rainColor = secondaryAccent
                drawLine(rainColor.copy(alpha = 0.22f), Offset(bw - 24.dp.toPx(), 2.dp.toPx()), Offset(bw - 30.dp.toPx(), 15.dp.toPx()), 0.85.dp.toPx(), StrokeCap.Round)
                drawLine(rainColor.copy(alpha = 0.16f), Offset(bw - 15.dp.toPx(), 3.dp.toPx()), Offset(bw - 21.dp.toPx(), 18.dp.toPx()), 0.75.dp.toPx(), StrokeCap.Round)
                drawLine(rainColor.copy(alpha = 0.13f), Offset(bw - 7.dp.toPx(), 6.dp.toPx()), Offset(bw - 13.dp.toPx(), 17.dp.toPx()), 0.7.dp.toPx(), StrokeCap.Round)
                val cornerTint = accentColor.copy(alpha = 0.52f)
                drawLine(cornerTint, Offset(6.dp.toPx(), 4.5.dp.toPx()), Offset(16.dp.toPx(), 4.5.dp.toPx()), 0.85.dp.toPx(), StrokeCap.Round)
                drawLine(cornerTint, Offset(4.5.dp.toPx(), 6.dp.toPx()), Offset(4.5.dp.toPx(), 15.dp.toPx()), 0.85.dp.toPx(), StrokeCap.Round)
            }
        }

        ThemePackBubbleStyle.ORBIT_PRISM -> {
            val cut = min(10.5.dp.toPx(), min(bw * 0.30f, h * 0.32f))
            val starLineColor = if (isDark) secondaryAccent.copy(alpha = 0.28f) else Color.White.copy(alpha = 0.32f)
            if (bw > 36.dp.toPx()) {
                drawLine(
                    color = starLineColor,
                    start = Offset(cut + 5.dp.toPx(), 3.6.dp.toPx()),
                    end = Offset(bw - 16.dp.toPx(), 3.6.dp.toPx()),
                    strokeWidth = 0.75.dp.toPx(),
                    pathEffect = dashEffect,
                )
            }
            // 45° 切角发光棱线
            drawLine(
                color = (if (isDark) accentColor else goldAccent).copy(alpha = 0.88f),
                start = Offset(1.5.dp.toPx(), cut + 1.5.dp.toPx()),
                end = Offset(cut + 1.5.dp.toPx(), 1.5.dp.toPx()),
                strokeWidth = 1.25.dp.toPx(),
                cap = StrokeCap.Round,
            )
            if (isDark) {
                // 夜 · 天文指挥舱：右上 1/4 同心轨道弧水印 + 顶缘刻度点
                val orbitCenter = Offset(bw + 5.dp.toPx(), -3.dp.toPx())
                drawCircle(
                    color = secondaryAccent.copy(alpha = 0.16f),
                    radius = 30.dp.toPx(),
                    center = orbitCenter,
                    style = Stroke(width = 0.85.dp.toPx()),
                )
                drawCircle(
                    color = accentColor.copy(alpha = 0.15f),
                    radius = 19.dp.toPx(),
                    center = orbitCenter,
                    style = Stroke(width = 0.75.dp.toPx(), pathEffect = dashEffect),
                )
                val midX = bw * 0.56f
                drawLine(
                    color = accentColor.copy(alpha = 0.72f),
                    start = Offset(midX, 0f),
                    end = Offset(midX, 4.8.dp.toPx()),
                    strokeWidth = 0.9.dp.toPx(),
                    cap = StrokeCap.Round,
                )
            } else {
                // 昼 · 星穹画室：顶部柔光折射穹顶
                drawOval(
                    color = Color.White.copy(alpha = 0.14f),
                    topLeft = Offset(bw * 0.05f, -10.dp.toPx()),
                    size = Size(bw * 0.82f, 20.dp.toPx()),
                )
            }
        }

        ThemePackBubbleStyle.ATELIER_BLUEPRINT -> {
            // 画室工作台：右侧 3dp 垂直渐变强调标尺 + 左上制图十字准星 + 右侧卡尺刻痕
            val barW = 3.dp.toPx()
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        accentColor.copy(alpha = 0.90f),
                        accentColor.copy(alpha = 0.38f),
                    ),
                ),
                topLeft = Offset(w - barW, 0f),
                size = Size(barW, h),
            )
            val cx = 6.dp.toPx()
            val cy = 6.dp.toPx()
            val arm = 2.4.dp.toPx()
            val mark = accentColor.copy(alpha = 0.34f)
            drawLine(mark, Offset(cx - arm, cy), Offset(cx + arm, cy), 0.75.dp.toPx())
            drawLine(mark, Offset(cx, cy - arm), Offset(cx, cy + arm), 0.75.dp.toPx())
            drawLine(accentColor.copy(alpha = 0.45f), Offset(w - 7.5.dp.toPx(), 6.dp.toPx()), Offset(w - 4.dp.toPx(), 6.dp.toPx()), 0.8.dp.toPx())
            drawLine(accentColor.copy(alpha = 0.35f), Offset(w - 7.dp.toPx(), h - 6.dp.toPx()), Offset(w - 4.dp.toPx(), h - 6.dp.toPx()), 0.8.dp.toPx())
        }

        ThemePackBubbleStyle.Y2K_ACRYLIC -> {
            // Y2K 亚克力糖果气泡：顶部极轻玻璃反光带
            drawRect(
                brush = Brush.verticalGradient(
                    colorStops = arrayOf(
                        0.0f to Color.White.copy(alpha = if (isDark) 0.14f else 0.24f),
                        0.45f to Color.Transparent,
                    ),
                    startY = 0f,
                    endY = h,
                ),
            )
        }

        ThemePackBubbleStyle.DEFAULT -> {
            // 默认原生 · 液态轻棱：顶部液态柔光穹顶
            drawOval(
                color = Color.White.copy(alpha = if (isDark) 0.10f else 0.16f),
                topLeft = Offset(bw * 0.04f, -11.dp.toPx()),
                size = Size(bw * 0.86f, 22.dp.toPx()),
            )
        }

        ThemePackBubbleStyle.ZEN_MANUSCRIPT -> Unit
    }
}

private fun DrawScope.drawBubbleEdgeCrest(
    style: ThemePackBubbleStyle,
    isDark: Boolean,
    bw: Float,
    h: Float,
    accentColor: Color,
    secondaryAccent: Color,
    goldAccent: Color,
    ornamentPath: Path,
) {
    when (style) {
        ThemePackBubbleStyle.WASHI_FOLIO -> {
            if (!isDark) {
                // 左侧朱砂竖版微印（5.8dp × 12.5dp）
                val sealW = 5.8.dp.toPx()
                val sealH = 12.5.dp.toPx()
                val sx = 8.dp.toPx()
                val sy = ((h - sealH) * 0.5f).coerceIn(6.dp.toPx(), 14.dp.toPx())
                drawRoundRect(
                    color = accentColor.copy(alpha = 0.94f),
                    topLeft = Offset(sx, sy),
                    size = Size(sealW, sealH),
                    cornerRadius = CornerRadius(1.5.dp.toPx(), 1.5.dp.toPx()),
                )
                val glyphColor = Color(0xFFFFF6EA).copy(alpha = 0.90f)
                val gsw = 0.85.dp.toPx()
                drawLine(glyphColor, Offset(sx + sealW * 0.30f, sy + sealH * 0.25f), Offset(sx + sealW * 0.70f, sy + sealH * 0.25f), gsw, StrokeCap.Round)
                drawLine(glyphColor, Offset(sx + sealW * 0.50f, sy + sealH * 0.25f), Offset(sx + sealW * 0.50f, sy + sealH * 0.76f), gsw, StrokeCap.Round)
            } else {
                // 夜间石灯笼暖琥珀微光珠
                drawCircle(
                    color = accentColor.copy(alpha = 0.90f),
                    radius = 2.dp.toPx(),
                    center = Offset(9.dp.toPx(), 9.dp.toPx()),
                )
            }
        }

        ThemePackBubbleStyle.ORBIT_PRISM -> {
            // 左上 45° 切角四芒星微标
            val cx = 5.2.dp.toPx()
            val cy = 5.2.dp.toPx()
            val outer = 4.2.dp.toPx()
            val inner = 1.15.dp.toPx()
            drawFourPointStar(
                cx = cx,
                cy = cy,
                outerR = outer,
                innerR = inner,
                color = if (isDark) accentColor else goldAccent,
                path = ornamentPath,
            )
        }

        ThemePackBubbleStyle.Y2K_ACRYLIC,
        ThemePackBubbleStyle.ATELIER_BLUEPRINT,
        ThemePackBubbleStyle.ZEN_MANUSCRIPT,
        ThemePackBubbleStyle.DEFAULT,
        -> Unit
    }
}

private fun DrawScope.drawFourPointStar(
    cx: Float,
    cy: Float,
    outerR: Float,
    innerR: Float,
    color: Color,
    path: Path,
) {
    path.reset()
    path.moveTo(cx, cy - outerR)
    path.lineTo(cx + innerR, cy - innerR)
    path.lineTo(cx + outerR, cy)
    path.lineTo(cx + innerR, cy + innerR)
    path.lineTo(cx, cy + outerR)
    path.lineTo(cx - innerR, cy + innerR)
    path.lineTo(cx - outerR, cy)
    path.lineTo(cx - innerR, cy - innerR)
    path.close()
    drawPath(path, color = color)
}

/**
 * AI 流式回复时的灵动头像光环（呼吸外圈 + 轻微律动缩放；非流式状态零动画开销）。
 */
@Composable
fun LivingAiAvatarBadge(
    isStreaming: Boolean,
    size: Dp = 24.dp,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    if (!isStreaming) {
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            content()
        }
        return
    }
    val infinite = rememberInfiniteTransition(label = "ai-avatar-halo")
    val pulseState = infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1500, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "ai-halo-pulse",
    )
    val breathState = infinite.animateFloat(
        initialValue = 0.98f,
        targetValue = 1.05f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "ai-avatar-breath",
    )

    Box(
        modifier = modifier.size(size + 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(size)
                .graphicsLayer {
                    val pulse = pulseState.value
                    val s = 1f + pulse * 0.48f
                    scaleX = s
                    scaleY = s
                    alpha = (1f - pulse) * 0.65f
                }
                .border(1.3.dp, palette.accent, CircleShape),
        )
        Box(
            modifier = Modifier.graphicsLayer {
                val breath = breathState.value
                scaleX = breath
                scaleY = breath
            },
            contentAlignment = Alignment.Center,
        ) {
            content()
        }
    }
}

/**
 * AI 流式呼吸状态圆点（取代静止圆点，给流式输出柔和的呼吸生命感）。
 */
@Composable
fun LivingStreamingDot(
    color: Color = LocalKeyCodePalette.current.accent,
    modifier: Modifier = Modifier,
) {
    val infinite = rememberInfiniteTransition(label = "ai-streaming-dot")
    val phaseState = infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1100, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "dot-phase",
    )
    Box(
        modifier = modifier.size(12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(11.dp)
                .graphicsLayer {
                    val phase = phaseState.value
                    val s = 0.65f + phase * 0.55f
                    scaleX = s
                    scaleY = s
                    alpha = (1f - phase * 0.65f) * 0.45f
                }
                .clip(CircleShape)
                .background(color),
        )
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(color),
        )
    }
}

/**
 * 重构版高定 AI 回复承载面（严格与主题包绑定骨架联动）：
 * - `FOLIO_CARD`（画卷承托）：温润和纸卡片 + 顶部柔和受光面 + 左上内收圆头朱印微标；
 * - `FLOATING_ISLAND`（沉浸浮岛）：大圆角悬浮玻璃岛 + 陀螺仪顶部折射高光弧 + 克制融合描边；
 * - `ATELIER_RAIL`（画室工作台）：建筑方圆角 + 轮廓内裁切的左侧 2.5dp 渐变强调边轨 + 极轻内晕；
 * - `ZEN_FRAMELESS`（禅意文档流）：零底框长文阅读 + 左侧渐隐导引线 + 顶部呼吸锚点。
 */
@Composable
fun LivingAiReplySurface(
    activePack: ActiveThemePackState?,
    isStreaming: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    if (activePack == null) {
        Box(modifier = modifier) { content() }
        return
    }
    val palette = LocalKeyCodePalette.current
    val tokens = activePack.layoutTokens
    val env = LocalThemePackEnvironment.current

    val streamGlowState = if (isStreaming) {
        val inf = rememberInfiniteTransition(label = "ai-card-stream-glow")
        inf.animateFloat(
            initialValue = 0.30f,
            targetValue = 0.85f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1350, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "ai-card-glow-alpha",
        )
    } else {
        null
    }

    // 禅意文档流：保持零卡片底框，左侧顶部圆点锚标 + 渐隐导引线建立清雅长文阅读节奏
    if (tokens.aiCardChrome == ThemePackAiCardChrome.ZEN_FRAMELESS) {
        Box(
            modifier = modifier
                .drawWithContent {
                    val h = size.height
                    if (h > 8f) {
                        val glow = streamGlowState?.value ?: 0f
                        val dotRadius = 2.2.dp.toPx()
                        val lineX = dotRadius + 0.5.dp.toPx()
                        val dotY = 10.dp.toPx()
                        val accentAlpha = if (isStreaming) {
                            (0.45f + glow * 0.50f).coerceAtMost(0.95f)
                        } else {
                            if (activePack.isDark) 0.48f else 0.55f
                        }
                        drawCircle(
                            color = palette.accent.copy(alpha = accentAlpha),
                            radius = dotRadius,
                            center = Offset(lineX, dotY),
                        )
                        val lineStartY = dotY + dotRadius + 4.dp.toPx()
                        val lineEndY = (h - 6.dp.toPx()).coerceAtLeast(lineStartY + 2f)
                        if (lineEndY > lineStartY + 2f) {
                            drawLine(
                                brush = Brush.verticalGradient(
                                    colorStops = arrayOf(
                                        0.0f to palette.accent.copy(alpha = accentAlpha * 0.72f),
                                        0.65f to palette.border.copy(alpha = if (activePack.isDark) 0.24f else 0.32f),
                                        1.0f to Color.Transparent,
                                    ),
                                    startY = lineStartY,
                                    endY = lineEndY,
                                ),
                                start = Offset(lineX, lineStartY),
                                end = Offset(lineX, lineEndY),
                                strokeWidth = 1.5.dp.toPx(),
                                cap = StrokeCap.Round,
                            )
                        }
                    }
                    drawContent()
                }
                .padding(
                    start = (tokens.aiCardHorizontalPaddingDp + 2).dp,
                    top = tokens.aiCardVerticalPaddingDp.dp,
                    bottom = tokens.aiCardVerticalPaddingDp.dp,
                ),
        ) {
            content()
        }
        return
    }

    // 全局对齐 agy web 极简无框正文：回复正文直接铺在画布上，去掉厚重底框与描边；
    // 仅保留主题包配色、禅意导引线及流式输出时的柔和强调色脉动竖线。
    if (tokens.aiCardChrome != ThemePackAiCardChrome.ZEN_FRAMELESS) {
        Box(
            modifier = modifier
                .drawWithContent {
                    if (isStreaming && size.height > 8f) {
                        val glow = streamGlowState?.value ?: 0.6f
                        val x = 1.dp.toPx()
                        drawLine(
                            brush = Brush.verticalGradient(
                                colors = listOf(
                                    palette.accent.copy(alpha = (0.45f + glow * 0.45f).coerceAtMost(0.92f)),
                                    palette.accent.copy(alpha = (0.12f + glow * 0.20f).coerceAtMost(0.35f)),
                                ),
                                startY = 2.dp.toPx(),
                                endY = (size.height - 2.dp.toPx()).coerceAtLeast(4f),
                            ),
                            start = Offset(x, 2.dp.toPx()),
                            end = Offset(x, (size.height - 2.dp.toPx()).coerceAtLeast(4f)),
                            strokeWidth = 2.dp.toPx(),
                            cap = StrokeCap.Round,
                        )
                    }
                    drawContent()
                }
                .padding(
                    start = if (isStreaming) 10.dp else 0.dp,
                    end = 0.dp,
                    top = 2.dp,
                    bottom = 2.dp,
                ),
        ) {
            content()
        }
        return
    }

    val corner = when (tokens.aiCardChrome) {
        ThemePackAiCardChrome.ATELIER_RAIL,
        ThemePackAiCardChrome.BENTO_MODULE,
        ThemePackAiCardChrome.SOFT_TINT,
        -> tokens.aiCardCornerDp
        ThemePackAiCardChrome.FLOATING_ISLAND ->
            maxOf(tokens.aiCardCornerDp, activePack.effectiveBubbleCornerDp + 4).coerceAtMost(24)
        else -> ((tokens.aiCardCornerDp + activePack.effectiveBubbleCornerDp) / 2).coerceIn(14, 20)
    }
    val shape = remember(tokens.aiCardTopStartCornerDp, corner) {
        RoundedCornerShape(
            topStart = tokens.aiCardTopStartCornerDp.dp,
            topEnd = corner.dp,
            bottomStart = corner.dp,
            bottomEnd = corner.dp,
        )
    }
    val cardAlpha = if (tokens.aiCardChrome == ThemePackAiCardChrome.BENTO_MODULE) {
        (activePack.effectiveCardAlpha * tokens.aiCardAlphaMultiplier).coerceIn(0.88f, 1.0f)
    } else {
        (activePack.effectiveCardAlpha * tokens.aiCardAlphaMultiplier).coerceIn(0.84f, 0.96f)
    }
    val startPad = when (tokens.aiCardChrome) {
        ThemePackAiCardChrome.ATELIER_RAIL -> (tokens.aiCardHorizontalPaddingDp + 4).dp
        ThemePackAiCardChrome.BENTO_MODULE -> (tokens.aiCardHorizontalPaddingDp + 3).dp
        ThemePackAiCardChrome.FOLIO_CARD -> (tokens.aiCardHorizontalPaddingDp + 2).dp
        else -> tokens.aiCardHorizontalPaddingDp.dp
    }

    val baseCardSurface = if (tokens.useFolioStageSheet &&
        activePack.pack.modelFor(ThemePackSlot.CHAT_BG, isDark = activePack.isDark) != null
    ) {
        palette.cardAlt
    } else {
        palette.card
    }
    val clipPath = remember { Path() }
    val aiOrnamentPath = remember { Path() }
    val aiDrawCache = remember(shape, tokens.aiCardChrome, activePack.isDark, palette.accent) {
        object {
            var lastSize: Size = Size.Unspecified
            var lastLayoutDir: LayoutDirection? = null
            var cachedOutline: Outline? = null
            var cachedTopWash: Brush? = null
        }
    }

    Box(
        modifier = modifier
            .clip(shape)
            .background(baseCardSurface.copy(alpha = cardAlpha))
            .drawWithContent {
                val w = size.width
                val h = size.height
                if (w <= 1f || h <= 1f) {
                    drawContent()
                    return@drawWithContent
                }
                val outline = if (aiDrawCache.cachedOutline != null &&
                    aiDrawCache.lastSize == size &&
                    aiDrawCache.lastLayoutDir == layoutDirection
                ) {
                    aiDrawCache.cachedOutline!!
                } else {
                    shape.createOutline(size, layoutDirection, this).also {
                        aiDrawCache.lastSize = size
                        aiDrawCache.lastLayoutDir = layoutDirection
                        aiDrawCache.cachedOutline = it
                        val topWashAlpha = when (tokens.aiCardChrome) {
                            ThemePackAiCardChrome.FLOATING_ISLAND -> if (activePack.isDark) 0.05f else 0.18f
                            ThemePackAiCardChrome.FOLIO_CARD -> if (activePack.isDark) 0.045f else 0.14f
                            else -> if (activePack.isDark) 0.03f else 0.09f
                        }
                        aiDrawCache.cachedTopWash = Brush.verticalGradient(
                            colorStops = arrayOf(
                                0.0f to Color.White.copy(alpha = topWashAlpha),
                                0.26f to Color.Transparent,
                            ),
                            startY = 0f,
                            endY = h.coerceAtMost(140.dp.toPx()),
                        )
                    }
                }
                val gyroShift = (env?.gyroX ?: 0f) * w * 0.20f
                val streamGlow = streamGlowState?.value ?: 0f

                // 内层柔和顶面受光（在内容下方渲染，保持文字锐利，缓存零逐帧分配；BENTO_MODULE 走哑光硬边跳过顶白晕）
                clipPath.reset()
                clipPath.addOutline(outline)
                clipPath(clipPath) {
                    if (tokens.aiCardChrome != ThemePackAiCardChrome.BENTO_MODULE &&
                        tokens.aiCardChrome != ThemePackAiCardChrome.SOFT_TINT
                    ) {
                        aiDrawCache.cachedTopWash?.let { drawRect(brush = it) }
                    }
                    if (tokens.aiCardChrome == ThemePackAiCardChrome.ATELIER_RAIL) {
                        // 左侧极轻强调色内晕
                        val glowWidth = 28.dp.toPx().coerceAtMost(w * 0.18f)
                        drawRect(
                            brush = Brush.horizontalGradient(
                                colors = listOf(
                                    palette.accent.copy(alpha = if (activePack.isDark) 0.09f else 0.06f),
                                    Color.Transparent,
                                ),
                                startX = 0f,
                                endX = glowWidth,
                            ),
                            size = Size(glowWidth, h),
                        )
                    }
                }

                drawContent()

                when (tokens.aiCardChrome) {
                    ThemePackAiCardChrome.ATELIER_RAIL -> {
                        // 画室工作台：严格裁切在轮廓内的左侧 3dp 渐变强调边轨 + 右上制图十字准星 + 0.75dp 建筑细框
                        val railW = 3.dp.toPx()
                        val railAlpha = if (isStreaming) (0.55f + streamGlow * 0.45f).coerceAtMost(1f) else 0.88f
                        clipPath(clipPath) {
                            drawRect(
                                brush = Brush.verticalGradient(
                                    colorStops = arrayOf(
                                        0.0f to palette.accent.copy(alpha = railAlpha * 0.90f),
                                        0.30f to palette.accent.copy(alpha = railAlpha),
                                        1.0f to palette.accent.copy(alpha = railAlpha * 0.34f),
                                    ),
                                ),
                                topLeft = Offset.Zero,
                                size = Size(railW, h),
                            )
                            val cx = w - 9.dp.toPx()
                            val cy = 7.dp.toPx()
                            val arm = 2.2.dp.toPx()
                            val crossColor = palette.accent.copy(alpha = 0.36f)
                            drawLine(crossColor, Offset(cx - arm, cy), Offset(cx + arm, cy), 0.75.dp.toPx())
                            drawLine(crossColor, Offset(cx, cy - arm), Offset(cx, cy + arm), 0.75.dp.toPx())
                        }
                        drawOutline(
                            outline = outline,
                            color = if (isStreaming) {
                                palette.accent.copy(alpha = streamGlow * 0.58f)
                            } else {
                                palette.border.copy(alpha = if (activePack.isDark) 0.48f else 0.58f)
                            },
                            style = Stroke(width = if (isStreaming) 1.05.dp.toPx() else 0.75.dp.toPx()),
                        )
                    }

                    ThemePackAiCardChrome.FOLIO_CARD -> {
                        // 画卷承托：顶缘居中朱砂/琥珀书签细线 + 左上内收圆头竖标 + 克制 0.75dp 纸缘描边
                        val markAlpha = if (isStreaming) (0.52f + streamGlow * 0.48f).coerceAtMost(1f) else 0.76f
                        val topBarHalf = min(22.dp.toPx(), w * 0.11f)
                        if (topBarHalf > 6.dp.toPx()) {
                            val topY = 0.9.dp.toPx()
                            drawLine(
                                color = palette.accent.copy(alpha = markAlpha),
                                start = Offset(w * 0.5f - topBarHalf, topY),
                                end = Offset(w * 0.5f + topBarHalf, topY),
                                strokeWidth = 1.8.dp.toPx(),
                                cap = StrokeCap.Round,
                            )
                        }
                        val markX = 5.5.dp.toPx()
                        val markTop = 12.dp.toPx()
                        val markBottom = (markTop + 20.dp.toPx()).coerceAtMost(h - 10.dp.toPx())
                        if (markBottom > markTop + 4f) {
                            drawLine(
                                brush = Brush.verticalGradient(
                                    colors = listOf(
                                        palette.accent.copy(alpha = markAlpha),
                                        palette.accent.copy(alpha = markAlpha * 0.36f),
                                    ),
                                    startY = markTop,
                                    endY = markBottom,
                                ),
                                start = Offset(markX, markTop),
                                end = Offset(markX, markBottom),
                                strokeWidth = 2.2.dp.toPx(),
                                cap = StrokeCap.Round,
                            )
                        }
                        val borderBrush = if (isStreaming) {
                            Brush.horizontalGradient(
                                colorStops = arrayOf(
                                    0.0f to palette.accent.copy(alpha = streamGlow * 0.55f),
                                    0.45f to palette.accent.copy(alpha = streamGlow * 0.88f),
                                    1.0f to palette.border.copy(alpha = 0.36f),
                                ),
                                startX = gyroShift,
                                endX = w + gyroShift,
                            )
                        } else {
                            Brush.linearGradient(
                                colorStops = arrayOf(
                                    0.0f to Color.White.copy(alpha = if (activePack.isDark) 0.14f else 0.48f),
                                    0.45f to palette.border.copy(alpha = if (activePack.isDark) 0.42f else 0.52f),
                                    1.0f to palette.accent.copy(alpha = if (activePack.isDark) 0.16f else 0.14f),
                                ),
                                start = Offset(-w * 0.08f + gyroShift, 0f),
                                end = Offset(w * 1.08f + gyroShift, h),
                            )
                        }
                        drawOutline(
                            outline = outline,
                            brush = borderBrush,
                            style = Stroke(width = if (isStreaming) 1.1.dp.toPx() else 0.75.dp.toPx()),
                        )
                    }

                    ThemePackAiCardChrome.FLOATING_ISLAND -> {
                        // 沉浸浮岛：顶部高光强调弧段 + 左上四芒星锚点 + 随陀螺仪折射描边
                        val starAlpha = if (isStreaming) (0.55f + streamGlow * 0.45f).coerceAtMost(1f) else 0.78f
                        drawFourPointStar(
                            cx = 10.dp.toPx(),
                            cy = 10.dp.toPx(),
                            outerR = 3.2.dp.toPx(),
                            innerR = 0.85.dp.toPx(),
                            color = palette.accent.copy(alpha = starAlpha),
                            path = aiOrnamentPath,
                        )
                        val ridgeEnd = min(w - 22.dp.toPx(), 84.dp.toPx())
                        if (ridgeEnd > 24.dp.toPx()) {
                            drawLine(
                                color = palette.accent.copy(alpha = starAlpha * 0.72f),
                                start = Offset(22.dp.toPx(), 0.9.dp.toPx()),
                                end = Offset(ridgeEnd, 0.9.dp.toPx()),
                                strokeWidth = 1.4.dp.toPx(),
                                cap = StrokeCap.Round,
                            )
                        }
                        val borderBrush = if (isStreaming) {
                            Brush.linearGradient(
                                colorStops = arrayOf(
                                    0.0f to Color.White.copy(alpha = if (activePack.isDark) 0.28f else 0.65f),
                                    0.45f to palette.accent.copy(alpha = streamGlow * 0.88f),
                                    1.0f to palette.accent.copy(alpha = streamGlow * 0.30f),
                                ),
                                start = Offset(gyroShift, 0f),
                                end = Offset(w + gyroShift, h),
                            )
                        } else {
                            Brush.linearGradient(
                                colorStops = arrayOf(
                                    0.0f to Color.White.copy(alpha = if (activePack.isDark) 0.24f else 0.62f),
                                    0.38f to palette.border.copy(alpha = if (activePack.isDark) 0.28f else 0.34f),
                                    1.0f to palette.accent.copy(alpha = if (activePack.isDark) 0.24f else 0.20f),
                                ),
                                start = Offset(-w * 0.08f + gyroShift, 0f),
                                end = Offset(w * 1.08f + gyroShift, h),
                            )
                        }
                        drawOutline(
                            outline = outline,
                            brush = borderBrush,
                            style = Stroke(width = if (isStreaming) 1.2.dp.toPx() else 0.85.dp.toPx()),
                        )
                    }

                    ThemePackAiCardChrome.BENTO_MODULE -> {
                        val dslAi = activePack.layoutDsl?.chat?.aiBlock
                        val showRail = dslAi?.showLeftRail ?: true
                        val railW = (dslAi?.railWidthDp ?: 3f).dp.toPx()
                        val strokeW = if (dslAi?.surface == dev.keycode.app.ui.theme.DslSurfaceKind.SOLID_CARD) 1.dp.toPx() else 1.5.dp.toPx()
                        if (showRail) {
                            val railAlpha = if (isStreaming) (0.62f + streamGlow * 0.38f).coerceAtMost(1f) else 0.92f
                            clipPath(clipPath) {
                                drawRect(
                                    color = palette.accent.copy(alpha = railAlpha),
                                    topLeft = Offset.Zero,
                                    size = Size(railW, h),
                                )
                            }
                        }
                        drawOutline(
                            outline = outline,
                            color = if (isStreaming) {
                                palette.accent.copy(alpha = (0.58f + streamGlow * 0.42f).coerceAtMost(1f))
                            } else {
                                palette.border
                            },
                            style = Stroke(width = strokeW),
                        )
                    }

                    ThemePackAiCardChrome.SOFT_TINT -> {
                        val dslAi = activePack.layoutDsl?.chat?.aiBlock
                        val showRail = dslAi?.showLeftRail ?: false
                        val railW = (dslAi?.railWidthDp ?: 2.5f).dp.toPx()
                        if (showRail) {
                            val railAlpha = if (isStreaming) (0.55f + streamGlow * 0.45f).coerceAtMost(1f) else 0.72f
                            clipPath(clipPath) {
                                drawRect(
                                    brush = Brush.verticalGradient(
                                        listOf(
                                            palette.accent.copy(alpha = railAlpha),
                                            palette.accent.copy(alpha = railAlpha * 0.30f),
                                        ),
                                    ),
                                    topLeft = Offset.Zero,
                                    size = Size(railW, h),
                                )
                            }
                        }
                        if (isStreaming) {
                            drawOutline(
                                outline = outline,
                                color = palette.accent.copy(alpha = (0.14f + streamGlow * 0.14f).coerceAtMost(0.30f)),
                                style = Stroke(width = 0.5.dp.toPx()),
                            )
                        } else {
                            drawOutline(
                                outline = outline,
                                color = palette.border.copy(alpha = if (activePack.isDark) 0.14f else 0.08f),
                                style = Stroke(width = 0.5.dp.toPx()),
                            )
                        }
                    }

                    ThemePackAiCardChrome.ZEN_FRAMELESS -> Unit
                }
            }
            .padding(
                start = startPad,
                end = tokens.aiCardHorizontalPaddingDp.dp,
                top = tokens.aiCardVerticalPaddingDp.dp,
                bottom = tokens.aiCardVerticalPaddingDp.dp,
            ),
    ) {
        content()
    }
}
