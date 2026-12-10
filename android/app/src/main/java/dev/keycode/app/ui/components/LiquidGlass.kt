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
import dev.keycode.app.data.UiMaterialStyle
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
    highlightAlpha: Float? = null,
): Modifier {
    val backdrop = LocalLiquidBackdrop.current
    val reduced = GlassMotion.isReduced
    if (backdrop != null) {
        val targetAlpha = surfaceAlpha ?: if (dark) 0.20f else 0.14f
        val resolvedBlur = blurRadius ?: if (shadowElevation > 3.dp) 10.dp else 5.dp
        val resolvedHighlightAlpha = highlightAlpha ?: if (dark) 0.55f else 0.82f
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
                    alpha = resolvedHighlightAlpha,
                )
            },
            shadow = {
                if (shadowElevation <= 0.dp) {
                    Shadow(radius = 0.dp, color = Color.Transparent)
                } else {
                    Shadow(
                        radius = shadowElevation * 2,
                        color = Color.Black.copy(alpha = if (dark) 0.30f else 0.075f),
                    )
                }
            },
            onDrawSurface = {
                drawRect(baseColor.copy(alpha = targetAlpha))
            },
        )
    }
    val fallbackAlpha = surfaceAlpha ?: if (dark) 0.80f else 0.86f
    val fallbackBorderAlpha = highlightAlpha ?: if (dark) 0.22f else 0.85f
    return this
        .then(
            if (shadowElevation > 0.dp) {
                Modifier.shadow(
                    elevation = shadowElevation,
                    shape = shape,
                    ambientColor = Color.Black.copy(alpha = if (dark) 0.34f else 0.10f),
                    spotColor = Color.Black.copy(alpha = if (dark) 0.42f else 0.13f),
                )
            } else {
                Modifier
            },
        )
        .clip(shape)
        .background(baseColor.copy(alpha = fallbackAlpha))
        .drawWithCache {
            val sheen = Brush.verticalGradient(
                listOf(
                    Color.White.copy(alpha = if (dark) (fallbackBorderAlpha * 0.32f) else 0.34f),
                    Color.White.copy(alpha = 0.01f),
                    Color.Transparent,
                ),
            )
            val topHighlight = Brush.horizontalGradient(
                listOf(
                    Color.Transparent,
                    Color.White.copy(alpha = if (dark) fallbackBorderAlpha else 0.82f),
                    Color.Transparent,
                ),
            )
            onDrawWithContent {
                drawRect(sheen)
                drawContent()
                if (fallbackBorderAlpha >= 0.18f) {
                    drawLine(
                        brush = topHighlight,
                        start = Offset(size.width * 0.12f, 0.5.dp.toPx()),
                        end = Offset(size.width * 0.88f, 0.5.dp.toPx()),
                        strokeWidth = 1.dp.toPx(),
                    )
                }
            }
        }
        .border(
            width = 0.75.dp,
            brush = Brush.linearGradient(
                if (dark) {
                    listOf(Color.White.copy(alpha = fallbackBorderAlpha), Color.White.copy(alpha = (fallbackBorderAlpha * 0.30f).coerceAtLeast(0.04f)))
                } else {
                    listOf(Color.White.copy(alpha = fallbackBorderAlpha), Color.Black.copy(alpha = 0.075f))
                },
            ),
            shape = shape,
        )
}

/**
 * 沉静极简画布背景（Kettu 风格，无霓虹氛围光晕）。
 */
@Composable
fun Modifier.ambientCanvas(palette: KeyCodePalette): Modifier {
    val style = LocalUiMaterialStyle.current
    val dark = palette.canvas.luminance() < 0.18f
    return when (style) {
        UiMaterialStyle.RETRO_LCD -> this.retroGridCanvas(dark = dark)
        UiMaterialStyle.SKEUOMORPHIC -> this.skeuoChassisCanvas(dark = dark)
        UiMaterialStyle.ANIME_HAKIMI -> this.hakimiStarfieldCanvas(dark = dark)
        UiMaterialStyle.LIQUID_GLASS -> this.background(palette.canvas)
    }
}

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
    subtle: Boolean = false,
): Modifier {
    when (LocalUiMaterialStyle.current) {
        UiMaterialStyle.RETRO_LCD -> {
            val t = retroLcdTokens(dark)
            return this.retroHardBox(
                cornerRadius = 6.dp,
                backgroundColor = t.card,
                borderColor = t.border,
                shadowColor = t.hardShadow,
                borderWidth = 1.75.dp,
                shadowOffsetX = 2.dp,
                shadowOffsetY = 2.dp,
                topBevelColor = t.topBevel,
            )
        }
        UiMaterialStyle.SKEUOMORPHIC -> {
            return this.skeuoRaisedPlate(
                cornerRadius = if (subtle) 15.dp else 18.dp,
                dark = dark,
                shadowDepth = if (subtle) 1.dp else 2.dp,
            )
        }
        UiMaterialStyle.ANIME_HAKIMI -> {
            return this.hakimiCelPill(
                cornerRadius = if (subtle) 16.dp else 22.dp,
                dark = dark,
                backgroundColor = if (subtle) baseColor.copy(alpha = if (dark) 0.72f else 0.84f) else baseColor,
            )
        }
        UiMaterialStyle.LIQUID_GLASS -> Unit
    }
    return this.liquidGlass(
        shape = shape,
        baseColor = baseColor,
        dark = dark,
        shadowElevation = if (subtle) 0.dp else 3.dp,
        surfaceAlpha = if (subtle) {
            if (dark) 0.44f else 0.64f
        } else {
            if (dark) 0.56f else 0.74f
        },
        blurRadius = if (subtle) 10.dp else 14.dp,
        enableLens = if (subtle) false else enableLens,
        highlightAlpha = if (subtle) {
            if (dark) 0.14f else 0.46f
        } else {
            if (dark) 0.32f else 0.76f
        },
    )
}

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
    when (LocalUiMaterialStyle.current) {
        UiMaterialStyle.RETRO_LCD -> {
            val t = retroLcdTokens(dark)
            return this.retroHardBox(
                cornerRadius = 8.dp,
                backgroundColor = t.consoleShell,
                borderColor = if (focused) t.sendYellow else t.border,
                shadowColor = t.hardShadow,
                borderWidth = 2.dp,
                shadowOffsetX = 0.dp,
                shadowOffsetY = 4.dp,
                topBevelColor = t.topBevel,
            )
        }
        UiMaterialStyle.SKEUOMORPHIC -> {
            val s = skeuoTokens(dark)
            val accent = LocalKeyCodePalette.current.accent
            return this.skeuoRaisedPlate(
                cornerRadius = 18.dp,
                dark = dark,
                surfaceTop = s.consoleTop,
                surfaceBottom = s.consoleBottom,
                accentBorder = if (focused) accent.copy(alpha = 0.72f) else null,
                shadowDepth = 3.5.dp,
            )
        }
        UiMaterialStyle.ANIME_HAKIMI -> {
            return this.hakimiCatEarComposer(
                cornerRadius = 20.dp,
                dark = dark,
                focused = focused,
            )
        }
        UiMaterialStyle.LIQUID_GLASS -> Unit
    }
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
            shadowElevation = if (dark) (if (focused) 9.dp else 6.dp) else (if (focused) 5.dp else 3.5.dp),
            surfaceAlpha = if (dark) 0.68f else 0.86f,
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
): Modifier {
    when (LocalUiMaterialStyle.current) {
        UiMaterialStyle.RETRO_LCD -> {
            val t = retroLcdTokens(dark)
            return this.retroHardBox(
                cornerRadius = 7.dp,
                backgroundColor = t.card,
                borderColor = t.border,
                shadowColor = t.hardShadow,
                borderWidth = 2.dp,
                shadowOffsetX = 3.dp,
                shadowOffsetY = 3.dp,
                topBevelColor = t.topBevel,
            )
        }
        UiMaterialStyle.SKEUOMORPHIC -> {
            return this.skeuoRaisedPlate(
                cornerRadius = 16.dp,
                dark = dark,
                shadowDepth = 3.5.dp,
            )
        }
        UiMaterialStyle.ANIME_HAKIMI -> {
            return this.hakimiAnimeCard(
                cornerRadius = 18.dp,
                dark = dark,
                shadowOffsetY = 3.5.dp,
                showSparkle = true,
            )
        }
        UiMaterialStyle.LIQUID_GLASS -> Unit
    }
    return this.liquidGlass(
        shape = shape,
        baseColor = baseColor,
        dark = dark,
        shadowElevation = 10.dp,
        surfaceAlpha = if (dark) 0.78f else 0.90f,
        blurRadius = 22.dp,
        enableLens = false,
    )
}

/**
 * 离边 8dp、圆角 28dp 的左侧浮空玻璃抽屉材质（拖拽全程禁用 lens，锁稳 120Hz）。
 */
@Composable
fun Modifier.liquidGlassDrawer(
    shape: Shape = RoundedCornerShape(28.dp),
    dark: Boolean = LocalKeyCodePalette.current.canvas.luminance() < 0.18f,
    baseColor: Color = LocalKeyCodePalette.current.card,
): Modifier {
    when (LocalUiMaterialStyle.current) {
        UiMaterialStyle.RETRO_LCD -> {
            val t = retroLcdTokens(dark)
            return this.retroHardBox(
                cornerRadius = 8.dp,
                backgroundColor = t.canvas,
                borderColor = t.border,
                shadowColor = t.hardShadow,
                borderWidth = 2.dp,
                shadowOffsetX = 4.dp,
                shadowOffsetY = 0.dp,
                topBevelColor = t.topBevel,
            )
        }
        UiMaterialStyle.SKEUOMORPHIC -> {
            val s = skeuoTokens(dark)
            return this.skeuoRaisedPlate(
                cornerRadius = 20.dp,
                dark = dark,
                surfaceTop = s.consoleTop,
                surfaceBottom = s.consoleBottom,
                shadowDepth = 4.dp,
            )
        }
        UiMaterialStyle.ANIME_HAKIMI -> {
            val h = hakimiTokens(dark)
            return this.hakimiAnimeCard(
                cornerRadius = 22.dp,
                dark = dark,
                backgroundColor = h.canvas,
                shadowOffsetY = 3.5.dp,
            )
        }
        UiMaterialStyle.LIQUID_GLASS -> Unit
    }
    return this.liquidGlass(
        shape = shape,
        baseColor = baseColor,
        dark = dark,
        shadowElevation = 12.dp,
        surfaceAlpha = if (dark) 0.78f else 0.90f,
        blurRadius = 22.dp,
        enableLens = false,
    )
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
    val isRetro = LocalUiMaterialStyle.current == UiMaterialStyle.RETRO_LCD
    Box(
        modifier =
            modifier
                .fillMaxWidth()
                .height(height)
                .drawWithCache {
                    val brush =
                        if (isRetro) {
                            Brush.verticalGradient(
                                colorStops =
                                    arrayOf(
                                        0.00f to color,
                                        0.64f to color,
                                        0.82f to color.copy(alpha = 0.88f),
                                        0.94f to color.copy(alpha = 0.42f),
                                        1.00f to Color.Transparent,
                                    ),
                            )
                        } else {
                            Brush.verticalGradient(
                                colorStops =
                                    arrayOf(
                                        0.00f to color,
                                        0.72f to color,
                                        0.85f to color.copy(alpha = 0.86f),
                                        0.94f to color.copy(alpha = 0.36f),
                                        1.00f to Color.Transparent,
                                    ),
                            )
                        }
                    onDrawBehind {
                        drawRect(brush = brush)
                    }
                },
    )
}

/**
 * 底部 Dock 单层柔和 S 曲线渐进羽化遮罩（方案 A）：
 * - 全程 C¹ 连续垂直渐变，彻底消除旧版圆角拱门阶跃断层线与内外圆角错位；
 * - 上缘 0→36% 柔和渐隐、输入框主体后方保留适度通透以呈现液态玻璃实时折射；
 * - 底角缝隙与手势导航栏区域平滑过渡至 100% 画布实色，滚动文字绝不漏出。
 */
@Composable
fun BottomDockRoundedMask(
    height: Dp,
    color: Color,
    dark: Boolean,
    cornerRadius: Dp = 32.dp,
    modifier: Modifier = Modifier,
) {
    @Suppress("UNUSED_VARIABLE")
    val ignoredDark = dark
    @Suppress("UNUSED_VARIABLE")
    val ignoredRadius = cornerRadius
    Box(
        modifier =
            modifier
                .fillMaxWidth()
                .height(height)
                .drawWithCache {
                    val smoothFeather =
                        Brush.verticalGradient(
                            colorStops =
                                arrayOf(
                                    0.00f to Color.Transparent,
                                    0.18f to color.copy(alpha = 0.06f),
                                    0.36f to color.copy(alpha = 0.22f),
                                    0.54f to color.copy(alpha = 0.48f),
                                    0.72f to color.copy(alpha = 0.78f),
                                    0.86f to color.copy(alpha = 0.96f),
                                    1.00f to color,
                                ),
                        )
                    onDrawBehind {
                        drawRect(brush = smoothFeather)
                    }
                },
    )
}
