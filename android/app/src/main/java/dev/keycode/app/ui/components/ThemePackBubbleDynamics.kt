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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
import androidx.compose.ui.unit.dp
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

    this
        .onGloballyPositioned { coords ->
            if (onCenterChanged != null && coords.isAttached) {
                val pos = coords.positionInRoot()
                onCenterChanged(
                    Offset(
                        pos.x + coords.size.width * 0.5f,
                        pos.y + coords.size.height * 0.5f,
                    ),
                )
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

            val outline = shape.createOutline(size, layoutDirection, this)

            // 1. 顶部镜面高光棱边（严格贴合气泡实际非对称轮廓，随 2.5D 陀螺仪倾角平滑移位）
            val gyroShift = (env?.gyroX ?: 0f) * w * 0.24f
            val rimAlpha = if (isDark) 0.34f else 0.52f
            val rimBrush = Brush.horizontalGradient(
                colorStops = arrayOf(
                    0.0f to Color.Transparent,
                    0.26f to Color.White.copy(alpha = rimAlpha * 0.55f),
                    0.50f to Color.White.copy(alpha = rimAlpha),
                    0.74f to accentColor.copy(alpha = rimAlpha * 0.60f),
                    1.0f to Color.Transparent,
                ),
                startX = -w * 0.15f + gyroShift,
                endX = w * 1.15f + gyroShift,
            )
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
 * 主题包激活时的灵动 AI 回复柔雾承载卡：
 * - 在插画壁纸上提供温润高可读的毛玻璃托底与柔和微光描边；
 * - 流式生成中描边随节奏柔和呼吸发光；
 * - `ZEN_SCROLL` 布局保持无框禅意文档流以区分骨架风格。
 */
@Composable
fun LivingAiReplySurface(
    activePack: ActiveThemePackState?,
    isStreaming: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    if (activePack == null || activePack.effectiveLayout == ThemePackLayoutArchetype.ZEN_SCROLL) {
        Box(modifier = modifier) { content() }
        return
    }
    val palette = LocalKeyCodePalette.current
    val corner = activePack.effectiveBubbleCornerDp.coerceIn(12, 24)
    val shape = RoundedCornerShape(
        topStart = 6.dp,
        topEnd = corner.dp,
        bottomStart = corner.dp,
        bottomEnd = corner.dp,
    )
    val cardAlpha = (activePack.effectiveCardAlpha * if (activePack.isDark) 0.84f else 0.88f).coerceIn(0.62f, 0.94f)
    val env = LocalThemePackEnvironment.current

    val streamGlowState = if (isStreaming) {
        val inf = rememberInfiniteTransition(label = "ai-card-stream-glow")
        inf.animateFloat(
            initialValue = 0.28f,
            targetValue = 0.68f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1350, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "ai-card-glow-alpha",
        )
    } else {
        null
    }

    Box(
        modifier = modifier
            .clip(shape)
            .background(palette.card.copy(alpha = cardAlpha))
            .drawWithContent {
                drawContent()
                val w = size.width
                val h = size.height
                if (w <= 1f || h <= 1f) return@drawWithContent
                val outline = shape.createOutline(size, layoutDirection, this)
                val gyroShift = (env?.gyroX ?: 0f) * w * 0.22f
                val streamGlow = streamGlowState?.value ?: 0f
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
                            0.0f to Color.White.copy(alpha = if (activePack.isDark) 0.16f else 0.62f),
                            0.55f to palette.border.copy(alpha = 0.45f),
                            1.0f to palette.accent.copy(alpha = 0.20f),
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
            .padding(horizontal = 13.dp, vertical = 10.dp),
    ) {
        content()
    }
}
