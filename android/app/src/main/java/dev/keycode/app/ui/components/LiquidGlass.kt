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
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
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
        drawCircle(
            brush = Brush.radialGradient(
                listOf(palette.accent.copy(alpha = 0.30f), Color.Transparent),
                center = Offset(size.width * 0.12f, size.height * 0.18f),
                radius = size.maxDimension * 0.82f,
            ),
            radius = size.maxDimension * 0.82f,
            center = Offset(size.width * 0.12f, size.height * 0.18f),
        )
        drawCircle(
            brush = Brush.radialGradient(
                listOf(palette.accentSoft.copy(alpha = 0.22f), Color.Transparent),
                center = Offset(size.width * 0.92f, size.height * 0.86f),
                radius = size.maxDimension * 0.72f,
            ),
            radius = size.maxDimension * 0.72f,
            center = Offset(size.width * 0.92f, size.height * 0.86f),
        )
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
 * 为使用 layerBackdrop 的页面底层画布铺上柔和的氛围光晕，让顶栏毛玻璃与玻璃按钮在静止时
 * 也能折射出通透的层次感，而不是死黑底上的灰框。
 */
fun Modifier.ambientCanvas(palette: KeyCodePalette): Modifier =
    this
        .background(palette.canvas)
        .drawWithCache {
            val topGlow = Brush.radialGradient(
                listOf(palette.accent.copy(alpha = 0.18f), Color.Transparent),
                center = Offset(size.width * 0.14f, size.height * 0.10f),
                radius = size.maxDimension * 0.68f,
            )
            val bottomGlow = Brush.radialGradient(
                listOf(palette.accentSoft.copy(alpha = 0.14f), Color.Transparent),
                center = Offset(size.width * 0.88f, size.height * 0.88f),
                radius = size.maxDimension * 0.62f,
            )
            onDrawBehind {
                drawRect(topGlow)
                drawRect(bottomGlow)
            }
        }

/**
 * 全宽顶栏/底栏专用的高斯模糊毛玻璃条：
 * - 32dp 高斯模糊把背后滚动的文字彻底化开成柔和光晕；
 * - 顶部状态栏区域略稳重、标题栏区域更通透的垂直渐变着色，兼顾时间/标题可读性与毛玻璃质感；
 * - 表面微弱环境反光 + 底边 0.75dp 玻璃高光棱线。
 */
@Composable
fun Modifier.liquidGlassBar(
    baseColor: Color,
    dark: Boolean,
    scrolled: Boolean = false,
): Modifier {
    val backdrop = LocalLiquidBackdrop.current
    val bottomAlpha by animateFloatAsState(
        targetValue =
            when {
                backdrop == null -> if (scrolled) 0.96f else 0.92f
                scrolled -> if (dark) 0.60f else 0.68f
                else -> if (dark) 0.52f else 0.60f
            },
        animationSpec = MotionTokens.FadeTween,
        label = "glass-bar-bottom-alpha",
    )
    val topAlpha by animateFloatAsState(
        targetValue =
            when {
                backdrop == null -> if (scrolled) 0.98f else 0.95f
                scrolled -> if (dark) 0.90f else 0.92f
                else -> if (dark) 0.86f else 0.88f
            },
        animationSpec = MotionTokens.FadeTween,
        label = "glass-bar-top-alpha",
    )
    if (backdrop != null) {
        return this.drawBackdrop(
            backdrop = backdrop,
            shape = { androidx.compose.ui.graphics.RectangleShape },
            effects = {
                vibrancy()
                blur(24.dp.toPx(), if (dark) TileMode.Decal else TileMode.Mirror)
            },
            onDrawSurface = {
                drawRect(
                    brush = Brush.verticalGradient(
                        listOf(
                            baseColor.copy(alpha = topAlpha),
                            baseColor.copy(alpha = bottomAlpha),
                        ),
                    ),
                )
                drawRect(
                    brush = Brush.verticalGradient(
                        listOf(
                            Color.White.copy(alpha = if (dark) 0.055f else 0.32f),
                            Color.Transparent,
                        ),
                    ),
                )
                val edgeY = size.height - 0.5.dp.toPx()
                drawLine(
                    brush = Brush.horizontalGradient(
                        listOf(
                            Color.White.copy(alpha = if (dark) 0.04f else 0.20f),
                            Color.White.copy(alpha = if (dark) 0.16f else 0.55f),
                            Color.White.copy(alpha = if (dark) 0.04f else 0.20f),
                        ),
                    ),
                    start = Offset(0f, edgeY),
                    end = Offset(size.width, edgeY),
                    strokeWidth = 0.75.dp.toPx(),
                )
            },
        )
    }
    return this.background(baseColor.copy(alpha = bottomAlpha))
}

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
    val scale by animateFloatAsState(
        targetValue = if (pressed) targetScale else 1f,
        animationSpec = MotionTokens.MicroSpring,
        label = "spring-press-scale",
    )
    return this.graphicsLayer {
        scaleX = scale
        scaleY = scale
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
    val shape = RoundedCornerShape(12.dp)
    val interactionSource = rememberPressSource()
    val tint = when {
        !enabled -> palette.mutedText.copy(alpha = 0.45f)
        selected -> palette.accent
        else -> palette.foreground
    }
    Box(
        modifier = modifier
            .size(size)
            .springPress(targetScale = 0.91f, interactionSource = interactionSource)
            .liquidGlass(
                shape = shape,
                baseColor = if (selected) palette.accentSoft else palette.cardAlt,
                dark = palette.canvas.luminance() < 0.18f,
                shadowElevation = 2.dp,
            )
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
            modifier = Modifier.size(19.dp),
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
            .liquidGlass(
                shape = RoundedCornerShape(11.dp),
                baseColor = palette.cardAlt,
                dark = palette.canvas.luminance() < 0.18f,
                shadowElevation = 1.dp,
            )
            .clickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                onClick = onClick,
            )
            .padding(horizontal = 10.dp, vertical = 8.dp),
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
            .springPress(targetScale = 0.91f, interactionSource = interactionSource)
            .liquidGlass(
                shape = RoundedCornerShape(12.dp),
                baseColor = if (selected) palette.accentSoft else palette.cardAlt,
                dark = palette.canvas.luminance() < 0.18f,
                shadowElevation = 2.dp,
            )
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
