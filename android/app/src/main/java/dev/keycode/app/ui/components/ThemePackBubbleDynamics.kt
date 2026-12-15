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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.roundToInt
import dev.keycode.app.ui.theme.ActiveThemePackState
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import dev.keycode.app.ui.theme.ThemePackLayoutArchetype

/**
 * 灵动用户气泡修饰符（120Hz 纯 GPU graphicsLayer + drawWithContent，零额外布局开销）：
 * 1. 新发送消息果冻弹簧入场（从右下角弹性绽放 + 首帧斜向流光扫过）；
 * 2. 按压微缩回弹（collectIsPressedAsState）；
 * 3. 点击触发 Q 弹跃动 + 斜向液态流光扫掠；
 * 4. 顶部微高光镜面棱边，并随 2.5D 陀螺仪倾角平滑折射移位。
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
    onCenterChanged: ((Offset) -> Unit)? = null,
): Modifier = composed {
    val env = LocalThemePackEnvironment.current
    val pressed by interactionSource.collectIsPressedAsState()

    val enterScale = remember(messageId) { Animatable(if (isFreshMessage) 0.88f else 1f) }
    val enterAlpha = remember(messageId) { Animatable(if (isFreshMessage) 0f else 1f) }
    val enterOffsetY = remember(messageId) { Animatable(if (isFreshMessage) 22f else 0f) }

    val tapBounce = remember(messageId) { Animatable(0f) }
    val sheenProgress = remember(messageId) { Animatable(if (isFreshMessage) 0f else 1.5f) }

    LaunchedEffect(messageId) {
        if (isFreshMessage) {
            enterAlpha.animateTo(1f, animationSpec = tween(durationMillis = 190, easing = FastOutSlowInEasing))
        }
    }
    LaunchedEffect(messageId) {
        if (isFreshMessage) {
            enterOffsetY.animateTo(0f, animationSpec = spring(dampingRatio = 0.68f, stiffness = 460f))
        }
    }
    LaunchedEffect(messageId) {
        if (isFreshMessage) {
            enterScale.animateTo(1f, animationSpec = spring(dampingRatio = 0.56f, stiffness = 440f))
            sheenProgress.snapTo(-0.35f)
            sheenProgress.animateTo(1.45f, animationSpec = tween(durationMillis = 560, easing = FastOutSlowInEasing))
        }
    }

    LaunchedEffect(tapTriggerSeq) {
        if (tapTriggerSeq > 0L) {
            tapBounce.snapTo(0f)
            tapBounce.animateTo(1f, animationSpec = tween(durationMillis = 95, easing = FastOutSlowInEasing))
            tapBounce.animateTo(0f, animationSpec = spring(dampingRatio = 0.42f, stiffness = 480f))
        }
    }
    LaunchedEffect(tapTriggerSeq) {
        if (tapTriggerSeq > 0L) {
            sheenProgress.snapTo(-0.35f)
            sheenProgress.animateTo(1.45f, animationSpec = tween(durationMillis = 480, easing = FastOutSlowInEasing))
        }
    }

    val pressScaleState = animateFloatAsState(
        targetValue = if (pressed) 0.962f else 1f,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = 560f),
        label = "bubble-press-scale",
    )
    val clipOutlinePath = remember { Path() }
    val drawCache = remember(shape, accentColor, isDark) {
        object {
            var lastSize: Size = Size.Unspecified
            var lastLayoutDirection: LayoutDirection? = null
            var cachedOutline: Outline? = null
            var lastRimWidth: Float = -1f
            var lastQuantizedShift: Int = Int.MIN_VALUE
            var cachedRimBrush: Brush? = null
            var lastCenterX: Float = Float.NaN
            var lastCenterY: Float = Float.NaN
        }
    }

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
            val s = enterScale.value * pressScale * (1f + bounce * 0.032f)
            scaleX = s
            scaleY = enterScale.value * pressScale * (1f - bounce * 0.018f)
            translationY = enterOffsetY.value * density - bounce * 3.5f * density
            rotationZ = -bounce * 0.65f
            alpha = enterAlpha.value
            transformOrigin = TransformOrigin(0.92f, 0.88f)
        }
        .drawWithContent {
            drawContent()
            val w = size.width
            val h = size.height
            if (w <= 1f || h <= 1f) return@drawWithContent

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
                }
            }

            // 1. 顶部镜面高光棱边（按 1px 量化缓存 Brush，零帧分配）
            val gyroShift = (env?.gyroX ?: 0f) * w * 0.24f
            val quantizedShift = gyroShift.roundToInt()
            val rimBrush = if (drawCache.cachedRimBrush != null &&
                drawCache.lastRimWidth == w &&
                drawCache.lastQuantizedShift == quantizedShift
            ) {
                drawCache.cachedRimBrush!!
            } else {
                val rimAlpha = if (isDark) 0.34f else 0.52f
                Brush.horizontalGradient(
                    colorStops = arrayOf(
                        0.0f to Color.Transparent,
                        0.26f to Color.White.copy(alpha = rimAlpha * 0.55f),
                        0.50f to Color.White.copy(alpha = rimAlpha),
                        0.74f to accentColor.copy(alpha = rimAlpha * 0.60f),
                        1.0f to Color.Transparent,
                    ),
                    startX = -w * 0.15f + quantizedShift,
                    endX = w * 1.15f + quantizedShift,
                ).also {
                    drawCache.lastRimWidth = w
                    drawCache.lastQuantizedShift = quantizedShift
                    drawCache.cachedRimBrush = it
                }
            }
            drawOutline(
                outline = outline,
                brush = rimBrush,
                style = Stroke(width = 1.15.dp.toPx()),
            )

            // 2. 点击/发送斜向液态流光扫掠（严格裁切到气泡轮廓内）
            val p = sheenProgress.value
            if (p in -0.34f..1.44f) {
                val bandW = w * 0.42f
                val cx = w * p
                val sheenBrush = Brush.linearGradient(
                    colors = listOf(
                        Color.Transparent,
                        Color.White.copy(alpha = if (isDark) 0.22f else 0.34f),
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
            }
        }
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
        // 向外扩散淡出的能量呼吸环（仅在 graphicsLayer 绘制期读取，零重组）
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
                .border(1.4.dp, palette.accent, CircleShape),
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
 * 主题包激活时的灵动 AI 回复承载面（严格遵循 4 套布局骨架的视觉语言）：
 * - `FOLIO_CARD`（画卷承托）：温润折纸毛玻璃卡 + 顶部书签强调色带；
 * - `FLOATING_ISLAND`（沉浸浮岛）：大圆角通透悬浮胶囊 + 陀螺仪高光边缘；
 * - `ATELIER_RAIL`（画室工作台）：利落建筑方角 + 左侧 3dp 强调边轨；
 * - `ZEN_FRAMELESS`（禅意文档流）：无框长文阅读 + 左侧极细呼吸导引线。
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
            initialValue = 0.28f,
            targetValue = 0.78f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1350, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "ai-card-glow-alpha",
        )
    } else {
        null
    }

    // 禅意文档流：保持零卡片底框，用极细左侧呼吸导引线与留白建立清雅阅读节奏
    if (tokens.aiCardChrome == dev.keycode.app.ui.theme.ThemePackAiCardChrome.ZEN_FRAMELESS) {
        Box(
            modifier = modifier
                .drawWithContent {
                    val h = size.height
                    if (h > 4f) {
                        val lineW = 1.6.dp.toPx()
                        val glow = streamGlowState?.value ?: 0f
                        val topColor = if (isStreaming) {
                            palette.accent.copy(alpha = (0.35f + glow * 0.55f).coerceAtMost(0.95f))
                        } else {
                            palette.accent.copy(alpha = if (activePack.isDark) 0.36f else 0.42f)
                        }
                        val bottomColor = palette.border.copy(alpha = if (activePack.isDark) 0.14f else 0.22f)
                        drawLine(
                            brush = Brush.verticalGradient(listOf(topColor, bottomColor)),
                            start = Offset(lineW * 0.5f, 4.dp.toPx()),
                            end = Offset(lineW * 0.5f, (h - 4.dp.toPx()).coerceAtLeast(6.dp.toPx())),
                            strokeWidth = lineW,
                            cap = androidx.compose.ui.graphics.StrokeCap.Round,
                        )
                    }
                    drawContent()
                }
                .padding(
                    start = tokens.aiCardHorizontalPaddingDp.dp,
                    top = tokens.aiCardVerticalPaddingDp.dp,
                    bottom = tokens.aiCardVerticalPaddingDp.dp,
                ),
        ) {
            content()
        }
        return
    }

    val corner = when (tokens.aiCardChrome) {
        dev.keycode.app.ui.theme.ThemePackAiCardChrome.ATELIER_RAIL -> tokens.aiCardCornerDp
        dev.keycode.app.ui.theme.ThemePackAiCardChrome.FLOATING_ISLAND ->
            maxOf(tokens.aiCardCornerDp, activePack.effectiveBubbleCornerDp + 4).coerceAtMost(26)
        else -> ((tokens.aiCardCornerDp + activePack.effectiveBubbleCornerDp) / 2).coerceIn(12, 20)
    }
    val shape = RoundedCornerShape(
        topStart = tokens.aiCardTopStartCornerDp.dp,
        topEnd = corner.dp,
        bottomStart = corner.dp,
        bottomEnd = corner.dp,
    )
    val darkFactor = if (activePack.isDark) 0.94f else 1.0f
    val cardAlpha = (activePack.effectiveCardAlpha * tokens.aiCardAlphaMultiplier * darkFactor).coerceIn(0.58f, 0.96f)
    val startPad = if (tokens.aiCardChrome == dev.keycode.app.ui.theme.ThemePackAiCardChrome.ATELIER_RAIL) {
        (tokens.aiCardHorizontalPaddingDp + 3).dp
    } else {
        tokens.aiCardHorizontalPaddingDp.dp
    }

    val baseCardSurface = if (tokens.useFolioStageSheet &&
        activePack.pack.modelFor(dev.keycode.app.ui.theme.ThemePackSlot.CHAT_BG) != null
    ) {
        palette.cardAlt
    } else {
        palette.card
    }

    Box(
        modifier = modifier
            .clip(shape)
            .background(baseCardSurface.copy(alpha = cardAlpha))
            .drawWithContent {
                drawContent()
                val w = size.width
                val h = size.height
                if (w <= 1f || h <= 1f) return@drawWithContent
                val outline = shape.createOutline(size, layoutDirection, this)
                val gyroShift = (env?.gyroX ?: 0f) * w * 0.22f
                val streamGlow = streamGlowState?.value ?: 0f

                when (tokens.aiCardChrome) {
                    dev.keycode.app.ui.theme.ThemePackAiCardChrome.ATELIER_RAIL -> {
                        // 画室工作台：左侧 3dp 实体强调边轨 + 利落细框
                        val railW = 3.dp.toPx()
                        val railAlpha = if (isStreaming) (0.55f + streamGlow * 0.45f).coerceAtMost(1f) else 0.85f
                        drawRect(
                            brush = Brush.verticalGradient(
                                colors = listOf(
                                    palette.accent.copy(alpha = railAlpha),
                                    palette.accent.copy(alpha = railAlpha * 0.55f),
                                ),
                            ),
                            topLeft = Offset.Zero,
                            size = androidx.compose.ui.geometry.Size(railW, h),
                        )
                        drawOutline(
                            outline = outline,
                            color = if (isStreaming) {
                                palette.accent.copy(alpha = streamGlow * 0.65f)
                            } else {
                                palette.border.copy(alpha = if (activePack.isDark) 0.55f else 0.65f)
                            },
                            style = Stroke(width = if (isStreaming) 1.2.dp.toPx() else 0.85.dp.toPx()),
                        )
                    }

                    dev.keycode.app.ui.theme.ThemePackAiCardChrome.FOLIO_CARD -> {
                        // 画卷承托：顶部淡墨书签细色带 + 温润柔边
                        val stripeEnd = (w * 0.34f).coerceIn(48.dp.toPx(), 112.dp.toPx())
                        val stripeH = 2.dp.toPx()
                        val stripeAlpha = if (isStreaming) (0.48f + streamGlow * 0.48f).coerceAtMost(1f) else 0.62f
                        drawLine(
                            brush = Brush.horizontalGradient(
                                colorStops = arrayOf(
                                    0.0f to palette.accent.copy(alpha = stripeAlpha),
                                    0.65f to palette.accent.copy(alpha = stripeAlpha * 0.35f),
                                    1.0f to Color.Transparent,
                                ),
                                startX = 10.dp.toPx(),
                                endX = 10.dp.toPx() + stripeEnd,
                            ),
                            start = Offset(10.dp.toPx(), stripeH * 0.5f),
                            end = Offset(10.dp.toPx() + stripeEnd, stripeH * 0.5f),
                            strokeWidth = stripeH,
                            cap = androidx.compose.ui.graphics.StrokeCap.Round,
                        )
                        val borderBrush = if (isStreaming) {
                            Brush.horizontalGradient(
                                colorStops = arrayOf(
                                    0.0f to palette.accent.copy(alpha = streamGlow * 0.55f),
                                    0.45f to palette.accent.copy(alpha = streamGlow),
                                    1.0f to palette.border.copy(alpha = 0.40f),
                                ),
                                startX = gyroShift,
                                endX = w + gyroShift,
                            )
                        } else {
                            Brush.horizontalGradient(
                                colorStops = arrayOf(
                                    0.0f to Color.White.copy(alpha = if (activePack.isDark) 0.14f else 0.58f),
                                    0.55f to palette.border.copy(alpha = 0.48f),
                                    1.0f to palette.accent.copy(alpha = 0.18f),
                                ),
                                startX = -w * 0.1f + gyroShift,
                                endX = w * 1.1f + gyroShift,
                            )
                        }
                        drawOutline(
                            outline = outline,
                            brush = borderBrush,
                            style = Stroke(width = if (isStreaming) 1.25.dp.toPx() else 0.85.dp.toPx()),
                        )
                    }

                    dev.keycode.app.ui.theme.ThemePackAiCardChrome.FLOATING_ISLAND -> {
                        // 沉浸浮岛：更通透的双层高光镜面描边，随陀螺仪折射流动
                        val borderBrush = if (isStreaming) {
                            Brush.linearGradient(
                                colorStops = arrayOf(
                                    0.0f to Color.White.copy(alpha = if (activePack.isDark) 0.32f else 0.82f),
                                    0.45f to palette.accent.copy(alpha = streamGlow),
                                    1.0f to palette.accent.copy(alpha = streamGlow * 0.38f),
                                ),
                                start = Offset(gyroShift, 0f),
                                end = Offset(w + gyroShift, h),
                            )
                        } else {
                            Brush.linearGradient(
                                colorStops = arrayOf(
                                    0.0f to Color.White.copy(alpha = if (activePack.isDark) 0.28f else 0.84f),
                                    0.45f to palette.border.copy(alpha = 0.32f),
                                    1.0f to palette.accent.copy(alpha = if (activePack.isDark) 0.34f else 0.28f),
                                ),
                                start = Offset(-w * 0.1f + gyroShift, 0f),
                                end = Offset(w * 1.1f + gyroShift, h),
                            )
                        }
                        drawOutline(
                            outline = outline,
                            brush = borderBrush,
                            style = Stroke(width = if (isStreaming) 1.4.dp.toPx() else 1.05.dp.toPx()),
                        )
                    }

                    dev.keycode.app.ui.theme.ThemePackAiCardChrome.ZEN_FRAMELESS -> Unit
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
