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
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.RectangleShape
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
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.spring
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.LocalIndication
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.PointerInputModifierNode
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import dev.keycode.app.ui.theme.MotionFidelity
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
import com.kyant.backdrop.highlight.HighlightStyle
import com.kyant.backdrop.shadow.InnerShadow
import com.kyant.backdrop.shadow.Shadow
import dev.keycode.app.data.GlassMaterialMode
import dev.keycode.app.ui.theme.ThemePackComposerStyle

val LocalLiquidBackdrop = compositionLocalOf<Backdrop?> { null }
val LocalGlassMaterialMode = compositionLocalOf { GlassMaterialMode.LIQUID_GLASS }
val LocalComposerStyle = compositionLocalOf { ThemePackComposerStyle.DEFAULT }

private val LIQUID_TOP_SHEEN_DARK = Brush.verticalGradient(
    colorStops = arrayOf(
        0f to Color.White.copy(alpha = 0.10f),
        0.35f to Color.White.copy(alpha = 0.02f),
        1f to Color.Transparent,
    ),
)

private val LIQUID_TOP_SHEEN_LIGHT = Brush.verticalGradient(
    colorStops = arrayOf(
        0f to Color.White.copy(alpha = 0.24f),
        0.35f to Color.White.copy(alpha = 0.05f),
        1f to Color.Transparent,
    ),
)

/**
 * Screen transitions redraw every glass surface per frame, and each one runs a blur plus a
 * chromatic-aberration lens pass. Stepping those effects down while the UI is animating keeps
 * the transition on budget; the full material returns the moment it settles.
 */
object GlassMotion {
    val reduced = mutableStateOf(false)
    val gestureActive = mutableStateOf(false)
    val schedulerFidelity = mutableStateOf(MotionFidelity.FULL)
    private val gestureRefCount = AtomicInteger(0)

    fun beginGesture() {
        if (gestureRefCount.incrementAndGet() == 1) {
            gestureActive.value = true
        }
    }

    fun endGesture() {
        val remaining = gestureRefCount.updateAndGet { (it - 1).coerceAtLeast(0) }
        if (remaining == 0) {
            gestureActive.value = false
        }
    }

    val isReduced: Boolean
        get() = reduced.value || gestureActive.value || ChatScrollingBus.isScrolling.value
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

/**
 * 底部输入坞渐进式高斯模糊遮罩：
 * - 上缘羽化 0% → 65%（柔和过渡，不截断滚过底栏的消息）；
 * - 中段及底部（遥测条与系统手势栏）渐变为扎实磨砂 + 主题底色压暗/压白，消除「太透太突兀」感；
 * - 零透镜畸变，滚动时自动轻量降采样以保持 120Hz 流畅。
 */
@Composable
fun BottomDockFrostedScrim(
    baseColor: Color,
    dark: Boolean,
    modifier: Modifier = Modifier,
    backdrop: Backdrop? = LocalLiquidBackdrop.current,
    blurRadius: Dp = 28.dp,
) {
    val materialMode = LocalGlassMaterialMode.current
    val useBackdropBlur = backdrop != null && materialMode != GlassMaterialMode.TRANSLUCENT

    val scrimBrush = remember(baseColor, dark, useBackdropBlur) {
        Brush.verticalGradient(
            colorStops = if (useBackdropBlur) {
                arrayOf(
                    0.00f to Color.Transparent,
                    0.18f to baseColor.copy(alpha = if (dark) 0.42f else 0.48f),
                    0.42f to baseColor.copy(alpha = if (dark) 0.78f else 0.82f),
                    0.68f to baseColor.copy(alpha = if (dark) 0.92f else 0.94f),
                    1.00f to baseColor.copy(alpha = 0.98f),
                )
            } else {
                arrayOf(
                    0.00f to Color.Transparent,
                    0.18f to baseColor.copy(alpha = if (dark) 0.52f else 0.56f),
                    0.44f to baseColor.copy(alpha = if (dark) 0.86f else 0.88f),
                    0.72f to baseColor.copy(alpha = if (dark) 0.96f else 0.97f),
                    1.00f to baseColor.copy(alpha = 0.99f),
                )
            },
        )
    }
    val blurFadeMask = remember {
        Brush.verticalGradient(
            colorStops = arrayOf(
                0.00f to Color.Transparent,
                0.16f to Color.Black.copy(alpha = 0.65f),
                0.36f to Color.Black.copy(alpha = 0.96f),
                1.00f to Color.Black,
            ),
        )
    }

    Box(modifier = modifier) {
        if (backdrop != null && materialMode != GlassMaterialMode.TRANSLUCENT) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                    .drawWithCache {
                        onDrawWithContent {
                            drawContent()
                            drawRect(brush = blurFadeMask, blendMode = BlendMode.DstIn)
                        }
                    }
                    .drawBackdrop(
                        backdrop = backdrop,
                        shape = { RectangleShape },
                        effects = {
                            // 绘制期读取保真度（零组合重组），滚动/转场/拥塞时自动降轻模糊
                            val fidelity = GlassMotion.schedulerFidelity.value
                            val inMotion = GlassMotion.isReduced || fidelity != MotionFidelity.FULL
                            val blurScale = if (fidelity == MotionFidelity.PERFORMANCE) 0.65f else 1.0f
                            val radiusPx = (blurRadius * blurScale).toPx()
                            blur(if (inMotion) radiusPx * 0.70f else radiusPx)
                        },
                        highlight = null,
                        shadow = null,
                        innerShadow = null,
                    ),
            )
        }
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(scrimBrush),
        )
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
    liquidSurfaceAlpha: Float? = null,
    liquidBlurRadius: Dp? = null,
    lensHeight: Dp? = null,
    lensAmount: Dp? = null,
    acrylicCornerDp: Dp = 18.dp,
): Modifier {
    val backdrop = LocalLiquidBackdrop.current
    val materialMode = LocalGlassMaterialMode.current
    val palette = LocalKeyCodePalette.current
    if (backdrop != null && materialMode != GlassMaterialMode.TRANSLUCENT) {
        val isY2k = materialMode == GlassMaterialMode.Y2K_WINDOW
        val isLiquid = materialMode == GlassMaterialMode.LIQUID_GLASS
        val targetAlpha = when {
            isY2k -> if (dark) 0.87f else 0.92f
            isLiquid -> liquidSurfaceAlpha
                ?: surfaceAlpha?.let { (it * (if (dark) 0.56f else 0.62f)).coerceIn(0.24f, 0.68f) }
                ?: if (dark) 0.34f else 0.42f
            else -> surfaceAlpha ?: if (dark) 0.68f else 0.78f
        }
        val baseBlur = when {
            isY2k -> 6.5.dp
            isLiquid -> liquidBlurRadius ?: if (shadowElevation > 3.dp) 5.dp else 3.5.dp
            else -> blurRadius ?: if (shadowElevation > 3.dp) 14.dp else 9.dp
        }
        val resolvedHighlightAlpha = highlightAlpha ?: when {
            isY2k -> if (dark) 0.78f else 0.96f
            isLiquid -> if (dark) 0.72f else 0.94f
            else -> if (dark) 0.42f else 0.76f
        }
        val resolvedLensH = lensHeight ?: if (shadowElevation > 3.dp) 16.dp else 10.dp
        val resolvedLensAmt = lensAmount ?: if (shadowElevation > 3.dp) 36.dp else 22.dp
        val outerAcrylicColor = Color.White.copy(alpha = if (dark) 0.78f else 0.96f)
        val innerAcrylicAccent = palette.accent.copy(alpha = if (dark) 0.54f else 0.46f)
        return this.drawBackdrop(
            backdrop = backdrop,
            shape = { shape },
            effects = {
                // 在绘制期读取 GlassMotion.isReduced 与 schedulerFidelity（零组合重组）：活跃滚动/转场时降轻模糊并跳过色散 lens
                val fidelity = GlassMotion.schedulerFidelity.value
                val inMotion = GlassMotion.isReduced || fidelity != MotionFidelity.FULL
                val blurScale = if (fidelity == MotionFidelity.PERFORMANCE) 0.65f else 1.0f
                val activeBlurPx = (baseBlur * blurScale).toPx() * if (inMotion) 0.72f else 1.0f
                // Y2K 亚克力高不透明度或活跃滚动/转场期间跳过多余 vibrancy 饱和度采样，显著降低 120Hz 滚动帧耗
                if (!isY2k && !inMotion) {
                    vibrancy()
                }
                blur(activeBlurPx)
                // 仅在「液态玻璃」模式且静默稳态启用 Kyant0 AGSL 凸透镜折射；「糖果视窗」零畸变保持壁纸锐利
                if (isLiquid && enableLens && !inMotion) {
                    lens(
                        refractionHeight = resolvedLensH.toPx(),
                        refractionAmount = resolvedLensAmt.toPx(),
                        depthEffect = true,
                        chromaticAberration = true,
                    )
                }
            },
            highlight = {
                when {
                    isY2k -> Highlight(
                        width = 1.7.dp,
                        blurRadius = 0.dp,
                        alpha = if (dark) 0.74f else 0.96f,
                        style = HighlightStyle.Plain,
                    )
                    isLiquid -> Highlight(
                        width = 1.dp,
                        blurRadius = 0.75.dp,
                        alpha = resolvedHighlightAlpha,
                        style = HighlightStyle.Default(
                            intensity = if (dark) 0.62f else 0.82f,
                            angle = 45f,
                            falloff = 1.2f,
                        ),
                    )
                    else -> Highlight(
                        width = 0.75.dp,
                        blurRadius = 0.5.dp,
                        alpha = resolvedHighlightAlpha,
                        style = HighlightStyle.Ambient,
                    )
                }
            },
            shadow = {
                if (shadowElevation <= 0.dp) {
                    Shadow(radius = 0.dp, color = Color.Transparent)
                } else {
                    Shadow(
                        radius = shadowElevation * 2.2f,
                        color = if (isY2k) {
                            palette.accent.copy(alpha = if (dark) 0.24f else 0.14f)
                        } else {
                            Color.Black.copy(alpha = if (dark) 0.34f else 0.09f)
                        },
                    )
                }
            },
            innerShadow = {
                if (isLiquid && shadowElevation > 0.dp) {
                    InnerShadow(
                        radius = if (dark) 6.dp else 4.dp,
                        offset = DpOffset(0.dp, 1.dp),
                        color = if (dark) Color.White.copy(alpha = 0.09f) else Color.White.copy(alpha = 0.36f),
                    )
                } else {
                    null
                }
            },
            onDrawSurface = {
                drawRect(baseColor.copy(alpha = targetAlpha))
                if (isY2k) {
                    // Y2K 双层亚克力撞色内框（外层由 Highlight 1.7dp 纯白硬边构成，内层 1dp 主题荧光细线）
                    val inset = 2.4.dp.toPx()
                    val strokeW = 1.dp.toPx()
                    val maxR = (minOf(size.width, size.height) - inset * 2f) * 0.5f
                    val r = if (shape == CircleShape) {
                        maxR
                    } else {
                        (acrylicCornerDp.toPx() - inset).coerceIn(2f, maxR)
                    }
                    drawRoundRect(
                        color = innerAcrylicAccent,
                        topLeft = Offset(inset, inset),
                        size = Size(
                            (size.width - inset * 2f).coerceAtLeast(1f),
                            (size.height - inset * 2f).coerceAtLeast(1f),
                        ),
                        cornerRadius = CornerRadius(r, r),
                        style = Stroke(width = strokeW),
                    )
                } else if (isLiquid) {
                    // 极轻的顶部玻璃折射面高光扫层，增强晶体立体感而不遮文字（复用常量画刷零逐帧分配）
                    drawRect(if (dark) LIQUID_TOP_SHEEN_DARK else LIQUID_TOP_SHEEN_LIGHT)
                }
            },
        )
    }
    val fallbackAlpha = surfaceAlpha?.let {
        if (materialMode == GlassMaterialMode.TRANSLUCENT) (it * 0.88f).coerceIn(0.54f, 0.84f) else it
    } ?: if (dark) 0.72f else 0.82f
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
    return this.background(palette.canvas)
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
    val isY2k = LocalGlassMaterialMode.current == GlassMaterialMode.Y2K_WINDOW
    val effectiveShape = if (isY2k && shape == CircleShape) RoundedCornerShape(14.dp) else shape
    return this.liquidGlass(
        shape = effectiveShape,
        baseColor = baseColor,
        dark = dark,
        shadowElevation = if (subtle) 0.dp else 3.5.dp,
        surfaceAlpha = if (subtle) {
            if (dark) 0.44f else 0.64f
        } else {
            if (dark) 0.56f else 0.74f
        },
        liquidSurfaceAlpha = if (subtle) {
            if (dark) 0.18f else 0.24f
        } else {
            if (dark) 0.20f else 0.28f
        },
        blurRadius = if (subtle) 12.dp else 16.dp,
        liquidBlurRadius = if (subtle) 3.5.dp else 4.dp,
        enableLens = if (subtle) false else enableLens,
        lensHeight = 11.dp,
        lensAmount = 24.dp,
        acrylicCornerDp = 14.dp,
        highlightAlpha = if (subtle) {
            if (dark) 0.24f else 0.56f
        } else {
            if (dark) 0.64f else 0.90f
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
            shadowElevation = if (dark) (if (focused) 10.dp else 7.dp) else (if (focused) 6.dp else 4.5.dp),
            surfaceAlpha = if (dark) 0.82f else 0.88f,
            liquidSurfaceAlpha = if (dark) 0.62f else 0.72f,
            blurRadius = 24.dp,
            liquidBlurRadius = 16.dp,
            enableLens = true,
            lensHeight = 18.dp,
            lensAmount = 38.dp,
            acrylicCornerDp = 20.dp,
            highlightAlpha = if (dark) 0.76f else 0.94f,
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

fun Modifier.springPress(
    targetScale: Float = 0.92f,
    interactionSource: MutableInteractionSource? = null,
): Modifier = this then SpringPressElement(targetScale = targetScale, interactionSource = interactionSource)

private data class SpringPressElement(
    val targetScale: Float,
    val interactionSource: MutableInteractionSource?,
) : ModifierNodeElement<SpringPressNode>() {
    override fun create(): SpringPressNode = SpringPressNode(targetScale, interactionSource)

    override fun update(node: SpringPressNode) {
        node.update(targetScale, interactionSource)
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "springPress"
        properties["targetScale"] = targetScale
    }
}

private class SpringPressNode(
    private var targetScale: Float,
    private var interactionSource: MutableInteractionSource?,
) : Modifier.Node(), LayoutModifierNode, PointerInputModifierNode {
    override val shouldAutoInvalidate: Boolean get() = false

    private var pressed = false
    private var anim: Animatable<Float, AnimationVector1D>? = null
    private var hasActiveLayer by mutableStateOf(false)
    private var animJob: Job? = null
    private var interactionJob: Job? = null

    fun update(newTargetScale: Float, newInteractionSource: MutableInteractionSource?) {
        targetScale = newTargetScale
        if (interactionSource != newInteractionSource) {
            interactionSource = newInteractionSource
            if (isAttached) {
                setPressed(false)
                startCollectingInteractions()
            }
        }
    }

    override fun onAttach() {
        startCollectingInteractions()
    }

    override fun onDetach() {
        interactionJob?.cancel()
        interactionJob = null
        animJob?.cancel()
        animJob = null
        anim = null
        pressed = false
        hasActiveLayer = false
    }

    private fun startCollectingInteractions() {
        interactionJob?.cancel()
        interactionJob = null
        val src = interactionSource ?: return
        interactionJob = coroutineScope.launch {
            var activePresses = 0
            src.interactions.collect { interaction ->
                when (interaction) {
                    is PressInteraction.Press -> {
                        activePresses++
                        setPressed(true)
                    }
                    is PressInteraction.Release, is PressInteraction.Cancel -> {
                        activePresses = (activePresses - 1).coerceAtLeast(0)
                        if (activePresses == 0) setPressed(false)
                    }
                }
            }
        }
    }

    private fun setPressed(next: Boolean) {
        if (pressed == next) return
        pressed = next
        if (!isAttached) return
        val target = if (next) targetScale else 1f
        val a = anim ?: if (next) Animatable(1f).also { anim = it } else return
        hasActiveLayer = true
        animJob?.cancel()
        animJob = coroutineScope.launch {
            try {
                a.animateTo(target, animationSpec = MotionTokens.ColorOsPressSpring)
            } finally {
                if (!pressed && kotlin.math.abs(a.value - 1f) < 0.001f) {
                    hasActiveLayer = false
                }
            }
        }
    }

    override fun onPointerEvent(
        pointerEvent: PointerEvent,
        pass: PointerEventPass,
        bounds: IntSize,
    ) {
        if (interactionSource != null) return
        when (pass) {
            PointerEventPass.Initial -> when (pointerEvent.type) {
                PointerEventType.Press -> setPressed(true)
                PointerEventType.Release -> if (!pointerEvent.changes.any { it.pressed }) setPressed(false)
                PointerEventType.Exit -> setPressed(false)
                else -> Unit
            }
            PointerEventPass.Final -> {
                if (pressed && pointerEvent.type == PointerEventType.Move && pointerEvent.changes.any { it.isConsumed }) {
                    setPressed(false)
                }
            }
            PointerEventPass.Main -> Unit
        }
    }

    override fun onCancelPointerInput() {
        if (interactionSource == null) {
            setPressed(false)
        }
    }

    override fun MeasureScope.measure(
        measurable: Measurable,
        constraints: Constraints,
    ): MeasureResult {
        val placeable = measurable.measure(constraints)
        return layout(placeable.width, placeable.height) {
            if (!hasActiveLayer) {
                placeable.place(0, 0)
            } else {
                placeable.placeWithLayer(0, 0) {
                    val s = anim?.value ?: 1f
                    scaleX = s
                    scaleY = s
                }
            }
        }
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
                                    0.72f to color,
                                    0.85f to color.copy(alpha = 0.86f),
                                    0.94f to color.copy(alpha = 0.36f),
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
                                    0.16f to color.copy(alpha = 0.06f),
                                    0.34f to color.copy(alpha = 0.24f),
                                    0.52f to color.copy(alpha = 0.56f),
                                    0.68f to color.copy(alpha = 0.90f),
                                    0.78f to color,
                                    1.00f to color,
                                ),
                        )
                    onDrawBehind {
                        drawRect(brush = smoothFeather)
                    }
                },
    )
}
