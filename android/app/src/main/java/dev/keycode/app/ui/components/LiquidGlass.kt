package dev.keycode.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.LocalIndication
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import dev.keycode.app.ui.theme.MotionTokens
import androidx.compose.ui.unit.dp
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import dev.keycode.app.ui.theme.KeyCodePalette
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.rememberCanvasBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.Shadow

val LocalLiquidBackdrop = compositionLocalOf<Backdrop?> { null }

/**
 * Screen transitions redraw every glass surface per frame, and each one runs a blur plus a
 * chromatic-aberration lens pass. Stepping those effects down while the UI is animating keeps
 * the transition on budget; the full material returns the moment it settles.
 */
object GlassMotion {
    val reduced = mutableStateOf(false)
    val gestureActive = mutableStateOf(false)

    val isReduced: Boolean
        get() = reduced.value || gestureActive.value
}

@Composable
fun LiquidGlassBackdrop(content: @Composable () -> Unit) {
    val palette = LocalKeyCodePalette.current
    val backdrop = rememberCanvasBackdrop {
        drawRect(palette.canvas)
    }
    CompositionLocalProvider(LocalLiquidBackdrop provides backdrop) {
        content()
    }
}

@Composable
fun Modifier.liquidGlass(
    shape: Shape,
    baseColor: Color,
    dark: Boolean,
    shadowElevation: Dp = 5.dp,
    surfaceAlpha: Float? = null,
    blurRadius: Dp? = null,
    enableLens: Boolean = true,
): Modifier {
    val backdrop = LocalLiquidBackdrop.current
    val reduced = GlassMotion.isReduced
    if (backdrop != null) {
        val targetAlpha = surfaceAlpha ?: if (dark) 0.20f else 0.14f
        val resolvedBlur = blurRadius ?: if (shadowElevation > 3.dp) 10.dp else 5.dp
        return this.drawBackdrop(
            backdrop = backdrop,
            shape = { shape },
            effects = {
                vibrancy()
                blur(resolvedBlur.toPx())
                // The lens pass (three colour samples + aberration) dominates the cost while the
                // screen is sliding, so it only runs once the UI is still.
                if (enableLens && !reduced) {
                    lens(
                        if (shadowElevation > 3.dp) 10.dp.toPx() else 5.dp.toPx(),
                        if (shadowElevation > 3.dp) 16.dp.toPx() else 8.dp.toPx(),
                        chromaticAberration = true,
                    )
                }
            },
            highlight = {
                Highlight.Plain.copy(
                    width = 0.75.dp,
                    alpha = if (dark) 0.55f else 0.82f,
                )
            },
            shadow = {
                Shadow(
                    radius = shadowElevation * 2,
                    color = Color.Black.copy(alpha = if (dark) 0.30f else 0.10f),
                )
            },
            onDrawSurface = {
                drawRect(baseColor.copy(alpha = targetAlpha))
            },
        )
    }
    val fallbackAlpha = surfaceAlpha ?: if (dark) 0.80f else 0.86f
    return this
        .shadow(
            elevation = shadowElevation,
            shape = shape,
            ambientColor = Color.Black.copy(alpha = if (dark) 0.34f else 0.10f),
            spotColor = Color.Black.copy(alpha = if (dark) 0.42f else 0.13f),
        )
        .clip(shape)
        .background(baseColor.copy(alpha = fallbackAlpha))
        .drawWithCache {
            val sheen = Brush.verticalGradient(
                listOf(
                    Color.White.copy(alpha = if (dark) 0.075f else 0.38f),
                    Color.White.copy(alpha = 0.012f),
                    Color.Transparent,
                ),
            )
            val topHighlight = Brush.horizontalGradient(
                listOf(
                    Color.Transparent,
                    Color.White.copy(alpha = if (dark) 0.34f else 0.86f),
                    Color.Transparent,
                ),
            )
            onDrawWithContent {
                drawRect(sheen)
                drawContent()
                drawLine(
                    brush = topHighlight,
                    start = Offset(size.width * 0.12f, 0.5.dp.toPx()),
                    end = Offset(size.width * 0.88f, 0.5.dp.toPx()),
                    strokeWidth = 1.dp.toPx(),
                )
            }
        }
        .border(
            width = 0.75.dp,
            brush = Brush.linearGradient(
                if (dark) {
                    listOf(Color.White.copy(alpha = 0.22f), Color.White.copy(alpha = 0.055f))
                } else {
                    listOf(Color.White.copy(alpha = 0.85f), Color.Black.copy(alpha = 0.075f))
                },
            ),
            shape = shape,
        )
}

/**
 * 沉静极简画布背景（Kettu 风格，无霓虹氛围光晕）。
 */
fun Modifier.ambientCanvas(palette: KeyCodePalette): Modifier =
    this.background(palette.canvas)

/**
 * 极简克制的顶栏/底栏底色：未滚动时与画布无缝衔接，滚动后微幅收敛透明度。
 */
@Composable
fun Modifier.liquidGlassBar(
    baseColor: Color,
    dark: Boolean,
    scrolled: Boolean = false,
): Modifier {
    val alphaState = animateFloatAsState(
        targetValue = if (scrolled) 0.96f else 1f,
        animationSpec = MotionTokens.FadeTween,
        label = "editorial-bar-alpha",
    )
    return this.drawBehind {
        drawRect(baseColor.copy(alpha = alphaState.value))
    }
}

/**
 * Gemini × Liquid Glass 顶栏胶囊 / 悬浮圆钮 / Todo 胶囊材质。
 * 保持克制通透与 0.75dp 顶棱高光；滚动或转场期间自动跳过 lens 折射保 120Hz。
 */
@Composable
fun Modifier.liquidGlassPill(
    shape: Shape = CircleShape,
    dark: Boolean = LocalKeyCodePalette.current.canvas.luminance() < 0.18f,
    baseColor: Color = LocalKeyCodePalette.current.card,
    enableLens: Boolean = true,
): Modifier =
    this.liquidGlass(
        shape = shape,
        baseColor = baseColor,
        dark = dark,
        shadowElevation = 4.dp,
        surfaceAlpha = if (dark) 0.56f else 0.72f,
        blurRadius = 14.dp,
        enableLens = enableLens,
    )

/**
 * Gemini 28dp 液态玻璃药丸输入框材质：
 * 更高不透明度保证键入文字高对比度，聚焦时顶棱叠加 1.5dp Gemini 蓝紫柔光带。
 */
@Composable
fun Modifier.liquidGlassComposer(
    shape: Shape = RoundedCornerShape(28.dp),
    focused: Boolean = false,
    dark: Boolean = LocalKeyCodePalette.current.canvas.luminance() < 0.18f,
    baseColor: Color = LocalKeyCodePalette.current.composer,
): Modifier {
    val haloAlphaState = animateFloatAsState(
        targetValue = if (focused) 1f else 0f,
        animationSpec = MotionTokens.FadeTween,
        label = "composer-gemini-halo",
    )
    return this
        .liquidGlass(
            shape = shape,
            baseColor = baseColor,
            dark = dark,
            shadowElevation = if (focused) 9.dp else 6.dp,
            surfaceAlpha = if (dark) 0.68f else 0.84f,
            blurRadius = 20.dp,
            enableLens = true,
        )
        .drawWithCache {
            val geminiTopGlow = Brush.horizontalGradient(
                listOf(
                    Color.Transparent,
                    Color(0xFF4285F4).copy(alpha = if (dark) 0.78f else 0.65f),
                    Color(0xFF9B72CB).copy(alpha = if (dark) 0.72f else 0.58f),
                    Color(0xFFD96570).copy(alpha = if (dark) 0.45f else 0.35f),
                    Color.Transparent,
                ),
            )
            onDrawWithContent {
                drawContent()
                val halo = haloAlphaState.value
                if (halo > 0.01f) {
                    drawLine(
                        brush = geminiTopGlow,
                        start = Offset(size.width * 0.14f, 0.9.dp.toPx()),
                        end = Offset(size.width * 0.86f, 0.9.dp.toPx()),
                        strokeWidth = 1.6.dp.toPx(),
                        alpha = halo,
                    )
                }
            }
        }
}

/**
 * 22dp 悬浮液态玻璃微浮层（`+` 菜单、思考档位、上下文环表、斜杠/@ 补全、模型切换器、高危审批卡）。
 */
@Composable
fun Modifier.liquidGlassPopover(
    shape: Shape = RoundedCornerShape(22.dp),
    dark: Boolean = LocalKeyCodePalette.current.canvas.luminance() < 0.18f,
    baseColor: Color = LocalKeyCodePalette.current.card,
): Modifier =
    this.liquidGlass(
        shape = shape,
        baseColor = baseColor,
        dark = dark,
        shadowElevation = 10.dp,
        surfaceAlpha = if (dark) 0.78f else 0.90f,
        blurRadius = 22.dp,
        enableLens = false,
    )

/**
 * 离边 8dp、圆角 28dp 的左侧浮空玻璃抽屉材质（拖拽全程禁用 lens，锁稳 120Hz）。
 */
@Composable
fun Modifier.liquidGlassDrawer(
    shape: Shape = RoundedCornerShape(28.dp),
    dark: Boolean = LocalKeyCodePalette.current.canvas.luminance() < 0.18f,
    baseColor: Color = LocalKeyCodePalette.current.card,
): Modifier =
    this.liquidGlass(
        shape = shape,
        baseColor = baseColor,
        dark = dark,
        shadowElevation = 12.dp,
        surfaceAlpha = if (dark) 0.78f else 0.90f,
        blurRadius = 22.dp,
        enableLens = false,
    )

@Composable
fun GlassPanel(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(20.dp),
    content: @Composable () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    Box(
        modifier = modifier.liquidGlass(
            shape = shape,
            baseColor = palette.cardAlt,
            dark = palette.canvas.luminance() < 0.18f,
        ),
    ) {
        content()
    }
}

@Composable
fun Modifier.springPress(
    targetScale: Float = 0.92f,
    interactionSource: MutableInteractionSource? = null,
): Modifier {
    val source = interactionSource ?: rememberPressSource()
    val pressed by source.collectIsPressedAsState()
    val scaleState = animateFloatAsState(
        targetValue = if (pressed) targetScale else 1f,
        animationSpec = MotionTokens.MicroSpring,
        label = "spring-press-scale",
    )
    return this.graphicsLayer {
        val s = scaleState.value
        scaleX = s
        scaleY = s
    }
}

@Composable
fun GlassActionButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    selected: Boolean = false,
    size: Dp = 38.dp,
) {
    val palette = LocalKeyCodePalette.current
    val interactionSource = rememberPressSource()
    val tint = when {
        !enabled -> palette.mutedText.copy(alpha = 0.40f)
        selected -> palette.accent
        else -> palette.secondaryText
    }
    Box(
        modifier = modifier
            .size(size)
            .springPress(targetScale = 0.90f, interactionSource = interactionSource)
            .clip(CircleShape)
            .background(if (selected) palette.accentSoft else Color.Transparent)
            .semantics(mergeDescendants = true) {
                this.contentDescription = contentDescription
                role = Role.Button
            }
            .clickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                enabled = enabled,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
fun GlassIconChip(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    showLabel: Boolean = true,
) {
    val palette = LocalKeyCodePalette.current
    val interactionSource = rememberPressSource()
    Row(
        modifier = modifier
            .springPress(targetScale = 0.94f, interactionSource = interactionSource)
            .clip(RoundedCornerShape(10.dp))
            .background(palette.cardAlt)
            .clickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                onClick = onClick,
            )
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = palette.secondaryText,
            modifier = Modifier.size(16.dp),
        )
        if (showLabel) {
            Text(
                label,
                style = MaterialTheme.typography.labelMedium,
                color = palette.secondaryText,
            )
        }
    }
}

@Composable
fun GlassActionButton(
    iconRes: Int,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    selected: Boolean = false,
    size: Dp = 38.dp,
) {
    val palette = LocalKeyCodePalette.current
    val interactionSource = rememberPressSource()
    Box(
        modifier = modifier
            .size(size)
            .springPress(targetScale = 0.90f, interactionSource = interactionSource)
            .clip(CircleShape)
            .background(if (selected) palette.accentSoft else Color.Transparent)
            .semantics(mergeDescendants = true) {
                this.contentDescription = contentDescription
                role = Role.Button
            }
            .clickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                enabled = enabled,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        GradientVectorIcon(
            iconRes = iconRes,
            contentDescription = contentDescription,
            modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
fun ComposerSendButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    containerColor: Color,
    contentColor: Color,
) {
    val haptic = LocalHapticFeedback.current
    val interactionSource = rememberPressSource()
    val scope = rememberCoroutineScope()
    val bounce = remember { Animatable(1f) }
    Box(
        modifier = modifier
            .size(38.dp)
            .springPress(targetScale = 0.91f, interactionSource = interactionSource)
            .clip(CircleShape)
            .background(containerColor)
            .clickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                enabled = enabled,
                onClick = {
                    scope.launch {
                        bounce.snapTo(0.80f)
                        bounce.animateTo(
                            targetValue = 1f,
                            animationSpec = spring(dampingRatio = 0.42f, stiffness = 620f),
                        )
                    }
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onClick()
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = contentColor,
            modifier = Modifier
                .size(17.dp)
                .graphicsLayer {
                    scaleX = bounce.value
                    scaleY = bounce.value
                },
        )
    }
}

@Composable
private fun rememberPressSource(): MutableInteractionSource {
    return androidx.compose.runtime.remember { MutableInteractionSource() }
}

/**
 * 顶部状态栏与悬浮顶栏后方的渐进柔和遮罩：
 * - 顶部状态栏区域近乎不透明，彻底消除滚动正文与时间/电量图标重叠打架；
 * - 向下平滑渐隐至完全透明，不影响上层液态玻璃胶囊实时折射底层画布。
 */
@Composable
fun TopChromeEdgeMask(
    height: Dp,
    color: Color,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier =
            modifier
                .fillMaxWidth()
                .height(height)
                .drawWithCache {
                    val brush =
                        Brush.verticalGradient(
                            colorStops =
                                arrayOf(
                                    0.00f to color,
                                    0.44f to color,
                                    0.64f to color.copy(alpha = 0.88f),
                                    0.84f to color.copy(alpha = 0.40f),
                                    1.00f to Color.Transparent,
                                ),
                        )
                    onDrawBehind {
                        drawRect(brush = brush)
                    }
                },
    )
}

/**
 * 底部 Dock 圆角渐进遮罩：
 * - 上缘以大圆角拱形与渐进羽化柔和过渡，避免生硬横切与穿透胶囊的线条；
 * - 覆盖输入框两侧、28dp 底角楔形空隙与底部手势导航栏区域至 100% 画布实色，
 *   彻底杜绝滚动文字从输入框圆角缝隙或底部手势条下方漏出，同时保留输入框玻璃本体折射。
 */
@Composable
fun BottomDockRoundedMask(
    height: Dp,
    color: Color,
    dark: Boolean,
    cornerRadius: Dp = 32.dp,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier =
            modifier
                .fillMaxWidth()
                .height(height)
                .drawWithCache {
                    val r = cornerRadius.toPx().coerceAtMost(size.height * 0.45f)
                    val upperFeather =
                        Brush.verticalGradient(
                            colorStops =
                                arrayOf(
                                    0.00f to Color.Transparent,
                                    0.28f to color.copy(alpha = 0.20f),
                                    0.58f to color.copy(alpha = 0.68f),
                                    0.82f to color.copy(alpha = 0.96f),
                                    1.00f to color,
                                ),
                        )
                    val dockStartY = (size.height * 0.22f).coerceAtMost(28.dp.toPx())
                    val dockPath =
                        Path().apply {
                            moveTo(0f, size.height)
                            lineTo(0f, dockStartY + r)
                            quadraticTo(0f, dockStartY, r, dockStartY)
                            lineTo(size.width - r, dockStartY)
                            quadraticTo(size.width, dockStartY, size.width, dockStartY + r)
                            lineTo(size.width, size.height)
                            close()
                        }
                    val dockFill =
                        Brush.verticalGradient(
                            colorStops =
                                arrayOf(
                                    0.00f to color.copy(alpha = if (dark) 0.58f else 0.64f),
                                    0.36f to color.copy(alpha = 0.94f),
                                    0.62f to color,
                                    1.00f to color,
                                ),
                            startY = dockStartY,
                            endY = size.height,
                        )
                    onDrawBehind {
                        drawRect(brush = upperFeather)
                        drawPath(path = dockPath, brush = dockFill)
                    }
                },
    )
}
