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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import kotlin.math.PI
import kotlin.math.sin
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
import androidx.compose.animation.core.tween
import androidx.compose.runtime.LaunchedEffect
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
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.highlight.HighlightStyle
import com.kyant.backdrop.shadow.InnerShadow
import com.kyant.backdrop.shadow.Shadow
import dev.keycode.app.data.GlassMaterialMode
import dev.keycode.app.ui.theme.ThemePackComposerStyle

val LocalLiquidBackdrop = compositionLocalOf<Backdrop?> { null }
val LocalGlassMaterialMode = compositionLocalOf { GlassMaterialMode.LUMINOUS_GLASS }
val LocalComposerStyle = compositionLocalOf { ThemePackComposerStyle.DEFAULT }

/**
 * ColorOS 17 光场漫反射顶光：上缘承接柔雾天光，中下段自然收束，无液态塑料反光感。
 */
private val LUMINOUS_LIGHT_FIELD_DARK = Brush.verticalGradient(
    colorStops = arrayOf(
        0.00f to Color.White.copy(alpha = 0.065f),
        0.26f to Color.White.copy(alpha = 0.015f),
        0.78f to Color.Transparent,
        1.00f to Color.Black.copy(alpha = 0.08f),
    ),
)

private val LUMINOUS_LIGHT_FIELD_LIGHT = Brush.verticalGradient(
    colorStops = arrayOf(
        0.00f to Color.White.copy(alpha = 0.36f),
        0.30f to Color.White.copy(alpha = 0.08f),
        1.00f to Color.Transparent,
    ),
)

private val LUMINOUS_RIM_DARK = Brush.verticalGradient(
    colorStops = arrayOf(
        0.00f to Color.White.copy(alpha = 0.22f),
        0.32f to Color.White.copy(alpha = 0.085f),
        1.00f to Color.White.copy(alpha = 0.045f),
    ),
)

private val LUMINOUS_RIM_LIGHT = Brush.verticalGradient(
    colorStops = arrayOf(
        0.00f to Color.White.copy(alpha = 0.92f),
        0.42f to Color.Black.copy(alpha = 0.055f),
        1.00f to Color.Black.copy(alpha = 0.095f),
    ),
)

/**
 * Screen transitions step blur down slightly while the UI is actively animating so 120Hz stays
 * locked; full ColorOS 17 frosted vibrancy returns the moment motion settles.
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
    @Suppress("UNUSED_PARAMETER") enableLens: Boolean = false,
    highlightAlpha: Float? = null,
    @Suppress("UNUSED_PARAMETER") liquidSurfaceAlpha: Float? = null,
    @Suppress("UNUSED_PARAMETER") liquidBlurRadius: Dp? = null,
    @Suppress("UNUSED_PARAMETER") lensHeight: Dp? = null,
    @Suppress("UNUSED_PARAMETER") lensAmount: Dp? = null,
    acrylicCornerDp: Dp = 18.dp,
): Modifier {
    val backdrop = LocalLiquidBackdrop.current
    val materialMode = LocalGlassMaterialMode.current
    val palette = LocalKeyCodePalette.current
    if (backdrop != null && materialMode != GlassMaterialMode.TRANSLUCENT) {
        val isY2k = materialMode == GlassMaterialMode.Y2K_WINDOW
        val isLuminous = materialMode == GlassMaterialMode.LUMINOUS_GLASS
        val targetAlpha = when {
            isY2k -> if (dark) 0.87f else 0.92f
            isLuminous -> surfaceAlpha ?: if (dark) 0.72f else 0.82f
            else -> surfaceAlpha ?: if (dark) 0.76f else 0.86f
        }
        val baseBlur = when {
            isY2k -> 6.5.dp
            isLuminous -> blurRadius ?: if (shadowElevation > 3.dp) 22.dp else 16.dp
            else -> blurRadius ?: if (shadowElevation > 3.dp) 18.dp else 12.dp
        }
        val resolvedHighlightAlpha = highlightAlpha ?: when {
            isY2k -> if (dark) 0.78f else 0.96f
            isLuminous -> if (dark) 0.24f else 0.52f
            else -> if (dark) 0.18f else 0.42f
        }
        val innerAcrylicAccent = palette.accent.copy(alpha = if (dark) 0.54f else 0.46f)
        return this
            .drawBackdrop(
                backdrop = backdrop,
                shape = { shape },
                effects = {
                    // 在绘制期读取 GlassMotion.isReduced 与 schedulerFidelity（零组合重组）：
                    // 仅保留 ColorOS 17 柔雾高斯模糊与静默态轻盈色彩渗透，彻底零凸透镜畸变与零色散
                    val fidelity = GlassMotion.schedulerFidelity.value
                    val inMotion = GlassMotion.isReduced || fidelity != MotionFidelity.FULL
                    val blurScale = if (fidelity == MotionFidelity.PERFORMANCE) 0.65f else 1.0f
                    val activeBlurPx = (baseBlur * blurScale).toPx() * if (inMotion) 0.72f else 1.0f
                    if (isLuminous && !inMotion) {
                        vibrancy()
                    }
                    blur(activeBlurPx)
                },
                highlight = {
                    if (isY2k) {
                        Highlight(
                            width = 1.7.dp,
                            blurRadius = 0.dp,
                            alpha = if (dark) 0.74f else 0.96f,
                            style = HighlightStyle.Plain,
                        )
                    } else {
                        Highlight(
                            width = if (isLuminous) 0.85.dp else 0.75.dp,
                            blurRadius = if (isLuminous) 0.55.dp else 0.45.dp,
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
                            radius = shadowElevation * if (isLuminous) 2.5f else 2.2f,
                            color = if (isY2k) {
                                palette.accent.copy(alpha = if (dark) 0.24f else 0.14f)
                            } else {
                                Color.Black.copy(alpha = if (dark) 0.28f else 0.075f)
                            },
                        )
                    }
                },
                innerShadow = {
                    if (isLuminous && shadowElevation > 0.dp) {
                        InnerShadow(
                            radius = if (dark) 2.5.dp else 2.dp,
                            offset = DpOffset(0.dp, 0.75.dp),
                            color = if (dark) Color.White.copy(alpha = 0.08f) else Color.White.copy(alpha = 0.48f),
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
                    } else if (isLuminous) {
                        // ColorOS 17 柔和顶向天光漫反射层，营造磨砂玻璃的温润立体纵深（复用常量画刷零分配）
                        drawRect(if (dark) LUMINOUS_LIGHT_FIELD_DARK else LUMINOUS_LIGHT_FIELD_LIGHT)
                    }
                },
            )
            .then(
                if (isLuminous) {
                    Modifier.border(
                        width = 0.75.dp,
                        brush = if (dark) LUMINOUS_RIM_DARK else LUMINOUS_RIM_LIGHT,
                        shape = shape,
                    )
                } else {
                    Modifier
                },
            )
    }
    val fallbackAlpha = surfaceAlpha?.let {
        if (materialMode == GlassMaterialMode.TRANSLUCENT) (it * 0.92f).coerceIn(0.68f, 0.92f) else it
    } ?: if (dark) 0.82f else 0.90f
    return this
        .then(
            if (shadowElevation > 0.dp) {
                Modifier.shadow(
                    elevation = shadowElevation,
                    shape = shape,
                    ambientColor = Color.Black.copy(alpha = if (dark) 0.28f else 0.08f),
                    spotColor = Color.Black.copy(alpha = if (dark) 0.34f else 0.10f),
                )
            } else {
                Modifier
            },
        )
        .clip(shape)
        .background(baseColor.copy(alpha = fallbackAlpha))
        .drawBehind {
            drawRect(if (dark) LUMINOUS_LIGHT_FIELD_DARK else LUMINOUS_LIGHT_FIELD_LIGHT)
        }
        .border(
            width = 0.75.dp,
            brush = if (dark) LUMINOUS_RIM_DARK else LUMINOUS_RIM_LIGHT,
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
 * ColorOS 17 柔和顶向光场底布：
 * 按视口比例自适应绘制极轻微顶部漫反射光晕（零硬编码像素坐标、零每帧对象分配），
 * 为上层光场磨砂玻璃胶囊与输入坞提供自然通透的呼吸层次。
 */
fun Modifier.luminousAmbientCanvas(
    palette: KeyCodePalette,
    dark: Boolean,
): Modifier = this.drawWithCache {
    val glowRadius = (size.width * 0.92f).coerceAtLeast(1f)
    val overheadWash = Brush.radialGradient(
        colorStops = arrayOf(
            0.00f to palette.accent.copy(alpha = if (dark) 0.068f else 0.042f),
            0.55f to palette.accent.copy(alpha = if (dark) 0.020f else 0.012f),
            1.00f to Color.Transparent,
        ),
        center = Offset(size.width * 0.50f, 0f),
        radius = glowRadius,
    )
    onDrawBehind {
        drawRect(palette.canvas)
        drawRect(overheadWash)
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
 * ColorOS 17 光场磨砂顶栏胶囊 / 悬浮圆钮 / Todo 胶囊材质：
 * 柔雾半透基底 + 顶向漫反射微棱，零透镜畸变、高可读性、120Hz 轻负担。
 */
@Composable
fun Modifier.liquidGlassPill(
    shape: Shape = CircleShape,
    dark: Boolean = LocalKeyCodePalette.current.canvas.luminance() < 0.18f,
    baseColor: Color = LocalKeyCodePalette.current.card,
    @Suppress("UNUSED_PARAMETER") enableLens: Boolean = false,
    subtle: Boolean = false,
): Modifier {
    val isY2k = LocalGlassMaterialMode.current == GlassMaterialMode.Y2K_WINDOW
    val effectiveShape = if (isY2k && shape == CircleShape) RoundedCornerShape(14.dp) else shape
    return this.liquidGlass(
        shape = effectiveShape,
        baseColor = baseColor,
        dark = dark,
        shadowElevation = if (subtle) 0.dp else 3.dp,
        surfaceAlpha = if (subtle) {
            if (dark) 0.58f else 0.74f
        } else {
            if (dark) 0.68f else 0.82f
        },
        blurRadius = if (subtle) 14.dp else 18.dp,
        acrylicCornerDp = 14.dp,
        highlightAlpha = if (subtle) {
            if (dark) 0.16f else 0.36f
        } else {
            if (dark) 0.24f else 0.52f
        },
    )
}

/**
 * ColorOS 17 光场磨砂药丸输入框材质：
 * - 高可读磨砂半透底面 + 柔和顶向天光微棱；
 * - 聚焦瞬间沿顶缘掠过一道一过性凝光流光（620ms，零循环耗电），扫完后回归纯净无彩静止微亮细边。
 */
@Composable
fun Modifier.liquidGlassComposer(
    shape: Shape = RoundedCornerShape(28.dp),
    focused: Boolean = false,
    dark: Boolean = LocalKeyCodePalette.current.canvas.luminance() < 0.18f,
    baseColor: Color = LocalKeyCodePalette.current.composer,
): Modifier {
    val palette = LocalKeyCodePalette.current
    val accent = palette.accent
    val focusRimAlphaState = animateFloatAsState(
        targetValue = if (focused) 1f else 0f,
        animationSpec = MotionTokens.FadeTween,
        label = "composer-focus-rim",
    )
    val sweepProgress = remember { Animatable(1f) }
    var lastFocused by remember { mutableStateOf(focused) }
    LaunchedEffect(focused) {
        if (focused && !lastFocused) {
            sweepProgress.snapTo(0f)
            sweepProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = 620,
                    easing = MotionTokens.ColorOsLuminousEasing,
                ),
            )
        } else if (!focused) {
            sweepProgress.snapTo(1f)
        }
        lastFocused = focused
    }
    return this
        .liquidGlass(
            shape = shape,
            baseColor = baseColor,
            dark = dark,
            shadowElevation = if (dark) (if (focused) 8.dp else 5.5.dp) else (if (focused) 5.dp else 3.5.dp),
            surfaceAlpha = if (dark) 0.82f else 0.90f,
            blurRadius = 24.dp,
            acrylicCornerDp = 20.dp,
            highlightAlpha = if (dark) 0.26f else 0.56f,
        )
        .drawWithCache {
            val outline = shape.createOutline(size, layoutDirection, this)
            val clipOutlinePath = Path().apply { addOutline(outline) }
            val beamWidth = (size.width * 0.44f).coerceAtLeast(48.dp.toPx())
            val coreLight = lerp(accent, Color.White, if (dark) 0.44f else 0.24f)
            val sweepLineBrush = Brush.horizontalGradient(
                colorStops = arrayOf(
                    0.00f to Color.Transparent,
                    0.24f to accent.copy(alpha = if (dark) 0.46f else 0.36f),
                    0.50f to coreLight.copy(alpha = if (dark) 0.92f else 0.78f),
                    0.76f to accent.copy(alpha = if (dark) 0.46f else 0.36f),
                    1.00f to Color.Transparent,
                ),
                startX = 0f,
                endX = beamWidth,
            )
            val sweepGlowBrush = Brush.horizontalGradient(
                colorStops = arrayOf(
                    0.00f to Color.Transparent,
                    0.35f to accent.copy(alpha = if (dark) 0.24f else 0.16f),
                    0.50f to coreLight.copy(alpha = if (dark) 0.34f else 0.24f),
                    0.65f to accent.copy(alpha = if (dark) 0.24f else 0.16f),
                    1.00f to Color.Transparent,
                ),
                startX = 0f,
                endX = beamWidth,
            )
            val neutralFocusRim = if (dark) Color.White else Color(0xFF0A0A0C)
            val neutralRimStroke = 0.9.dp.toPx()
            val sweepRimStroke = 1.dp.toPx()
            val topGlowStroke = 1.6.dp.toPx()
            val topGlowY = 0.85.dp.toPx()
            val glowBandH = 6.dp.toPx()
            onDrawWithContent {
                drawContent()
                val focusRim = focusRimAlphaState.value
                if (focusRim > 0.01f) {
                    // 聚焦稳态：纯净无彩中性玻璃边框微亮，平静态零彩条
                    drawOutline(
                        outline = outline,
                        color = neutralFocusRim.copy(alpha = focusRim * if (dark) 0.22f else 0.16f),
                        style = Stroke(width = neutralRimStroke),
                    )
                }
                val p = sweepProgress.value
                if (p > 0.001f && p < 0.999f) {
                    // 聚焦瞬间一过性凝光流光：沿顶棱自左向右轻柔掠过并消散
                    val envelope = sin(p * PI).toFloat().coerceIn(0f, 1f)
                    val startX = -beamWidth * 0.24f + p * (size.width - beamWidth * 0.52f)
                    drawOutline(
                        outline = outline,
                        color = accent.copy(alpha = envelope * if (dark) 0.28f else 0.20f),
                        style = Stroke(width = sweepRimStroke),
                    )
                    clipPath(clipOutlinePath) {
                        withTransform({ translate(left = startX) }) {
                            drawRect(
                                brush = sweepGlowBrush,
                                size = Size(beamWidth, glowBandH),
                                alpha = envelope,
                            )
                            drawLine(
                                brush = sweepLineBrush,
                                start = Offset(0f, topGlowY),
                                end = Offset(beamWidth, topGlowY),
                                strokeWidth = topGlowStroke,
                                alpha = envelope,
                            )
                        }
                    }
                }
            }
        }
}

/**
 * 22dp 悬浮光场磨砂微浮层（`+` 菜单、思考档位、上下文环表、斜杠/@ 补全、模型切换器、高危审批卡）。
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
        shadowElevation = 9.dp,
        surfaceAlpha = if (dark) 0.82f else 0.92f,
        blurRadius = 24.dp,
        highlightAlpha = if (dark) 0.24f else 0.52f,
    )
}

/**
 * 离边 8dp、圆角 28dp 的左侧浮空光场磨砂抽屉材质（零畸变锁稳 120Hz）。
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
        shadowElevation = 10.dp,
        surfaceAlpha = if (dark) 0.82f else 0.92f,
        blurRadius = 24.dp,
        highlightAlpha = if (dark) 0.24f else 0.52f,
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
    solidBottomDp: Dp? = null,
) {
    Box(
        modifier =
            modifier
                .fillMaxWidth()
                .height(height)
                .drawWithCache {
                    val colorStops = if (solidBottomDp != null && size.height > 1f) {
                        val solidEnd = (solidBottomDp.toPx() / size.height).coerceIn(0.10f, 0.96f)
                        val mid1 = (solidEnd + (1f - solidEnd) * 0.38f).coerceAtMost(0.98f)
                        val mid2 = (solidEnd + (1f - solidEnd) * 0.72f).coerceAtMost(0.99f)
                        arrayOf(
                            0.00f to color,
                            solidEnd to color,
                            mid1 to color.copy(alpha = 0.82f),
                            mid2 to color.copy(alpha = 0.32f),
                            1.00f to Color.Transparent,
                        )
                    } else {
                        arrayOf(
                            0.00f to color,
                            0.72f to color,
                            0.85f to color.copy(alpha = 0.86f),
                            0.94f to color.copy(alpha = 0.36f),
                            1.00f to Color.Transparent,
                        )
                    }
                    val brush = Brush.verticalGradient(colorStops = colorStops)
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
