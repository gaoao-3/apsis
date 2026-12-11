package dev.keycode.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import dev.keycode.app.ui.theme.ActiveThemePackState
import dev.keycode.app.ui.theme.LocalActiveThemePack
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import dev.keycode.app.ui.theme.ThemePackLayoutArchetype
import dev.keycode.app.ui.theme.ThemePackSlot
import dev.keycode.app.ui.theme.themePackModelCacheKey

/**
 * 构建带文件修改签名（lastModified + length）的 Coil ImageRequest，
 * 确保本地包原地换图或同 ID 重导后立即穿透内存/磁盘缓存刷新渲染。
 */
@Composable
internal fun rememberThemePackImageRequest(
    model: Any?,
    crossfadeMs: Int = 180,
): ImageRequest? {
    if (model == null) return null
    val context = LocalContext.current
    val cacheKey = themePackModelCacheKey(model)
    return remember(model, cacheKey, context, crossfadeMs) {
        ImageRequest.Builder(context)
            .data(model)
            .apply {
                if (cacheKey != null) {
                    memoryCacheKey(cacheKey)
                    diskCacheKey(cacheKey)
                }
            }
            .crossfade(crossfadeMs)
            .build()
    }
}

/**
 * 120Hz 零实时模糊的子主题包壁纸背景层。
 * 使用 Coil 异步解码 + 离线羽化底图 + 轻量渐变护眼遮罩，不在滚动帧中施加任何 RenderEffect/Blur。
 */
@Composable
fun ThemePackWallpaperLayer(
    slot: ThemePackSlot,
    modifier: Modifier = Modifier,
) {
    val active = LocalActiveThemePack.current ?: return
    val model = active.pack.modelFor(slot, isDark = active.isDark) ?: return
    val palette = LocalKeyCodePalette.current
    val scrimAlpha = active.effectiveScrimAlpha

    val request = rememberThemePackImageRequest(model = model, crossfadeMs = 220) ?: return

    val align = when (active.pack.manifest.stage.wallpaperAlign.uppercase()) {
        "CENTER" -> Alignment.Center
        "BOTTOM" -> Alignment.BottomCenter
        else -> Alignment.TopCenter
    }
    val env = LocalThemePackEnvironment.current
    val parallaxPx = with(LocalDensity.current) { active.effectiveParallaxDp.dp.toPx() }
    val useParallax = env != null && parallaxPx > 0f && (slot == ThemePackSlot.HOME_BG || slot == ThemePackSlot.CHAT_BG)

    Box(modifier = modifier.fillMaxSize()) {
        AsyncImage(
            model = request,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            alignment = align,
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (useParallax) {
                        Modifier.graphicsLayer {
                            scaleX = 1.07f
                            scaleY = 1.07f
                            translationX = -env!!.gyroX * parallaxPx
                            translationY = -env.gyroY * parallaxPx * 0.72f
                        }
                    } else {
                        Modifier
                    },
                ),
        )

        // 零实时模糊护眼遮罩：顶部保留清晰视窗，中下部平滑加深以保证标题、代码与对话可读性
        val isLightCanvas = palette.canvas.luminance() > 0.5f
        val lightFloor = if (isLightCanvas) 0.10f else 0f
        val scrimBrush = when (slot) {
            ThemePackSlot.DRAWER_BG -> Brush.verticalGradient(
                colorStops = arrayOf(
                    0.0f to palette.canvas.copy(alpha = (scrimAlpha + 0.24f).coerceIn(0.18f, 0.72f)),
                    0.65f to palette.canvas.copy(alpha = (scrimAlpha + 0.18f).coerceIn(0.14f, 0.68f)),
                    1.0f to palette.canvas.copy(alpha = (scrimAlpha + 0.10f).coerceIn(0.08f, 0.58f)),
                ),
            )
            ThemePackSlot.HOME_BG -> Brush.verticalGradient(
                colorStops = arrayOf(
                    0.0f to palette.canvas.copy(alpha = (scrimAlpha * 0.55f).coerceIn(0f, 0.30f)),
                    0.30f to palette.canvas.copy(alpha = (scrimAlpha * 0.85f).coerceIn(0f, 0.40f)),
                    0.50f to palette.canvas.copy(alpha = (scrimAlpha + 0.34f + lightFloor).coerceIn(0.28f, 0.82f)),
                    0.74f to palette.canvas.copy(alpha = (scrimAlpha + 0.44f + lightFloor).coerceIn(0.38f, 0.88f)),
                    1.0f to palette.canvas.copy(alpha = (scrimAlpha + 0.52f + lightFloor).coerceIn(0.46f, 0.92f)),
                ),
            )
            ThemePackSlot.CHAT_BG -> Brush.verticalGradient(
                colorStops = arrayOf(
                    0.0f to palette.canvas.copy(alpha = (scrimAlpha * 0.85f + lightFloor).coerceIn(0f, 0.48f)),
                    0.36f to palette.canvas.copy(alpha = (scrimAlpha + lightFloor).coerceIn(0f, 0.56f)),
                    0.68f to palette.canvas.copy(alpha = (scrimAlpha + 0.22f + lightFloor * 0.8f).coerceIn(0.18f, 0.78f)),
                    1.0f to palette.canvas.copy(alpha = (scrimAlpha + 0.30f + lightFloor * 0.6f).coerceIn(0.24f, 0.86f)),
                ),
            )
            ThemePackSlot.AI_AVATAR,
            ThemePackSlot.TOPBAR_BG,
            ThemePackSlot.USER_BUBBLE_BG,
            ThemePackSlot.COMPOSER_BG,
            ThemePackSlot.COMPOSER_PEEK,
            -> Brush.verticalGradient(listOf(Color.Transparent, Color.Transparent))
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(scrimBrush),
        )

        // 120Hz 原生 Canvas 昼夜互动氛围层（仅在主页与聊天页背景启用，置于文字卡片底层保证 100% 可读性）
        if (slot == ThemePackSlot.HOME_BG || slot == ThemePackSlot.CHAT_BG) {
            ThemePackEnvironmentOverlay(modifier = Modifier.fillMaxSize())
        }
    }
}

/**
 * 主题包 AI 头像组件：若当前子主题包自带头像则展示清晰圆裁头像，否则无缝回退至默认图标。
 */
@Composable
fun ThemePackAvatarOrFallback(
    size: Dp,
    modifier: Modifier = Modifier,
    showAccentRing: Boolean = true,
    fallback: @Composable () -> Unit,
) {
    val active = LocalActiveThemePack.current
    val avatarModel = active?.effectiveAvatarModel
    if (avatarModel == null) {
        fallback()
        return
    }
    val palette = LocalKeyCodePalette.current
    val request = rememberThemePackImageRequest(model = avatarModel, crossfadeMs = 180) ?: run {
        fallback()
        return
    }
    AsyncImage(
        model = request,
        contentDescription = active.pack.manifest.name,
        contentScale = ContentScale.Crop,
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .then(
                if (showAccentRing) {
                    Modifier.border(1.25.dp, palette.accent.copy(alpha = 0.82f), CircleShape)
                } else {
                    Modifier
                },
            ),
    )
}

/**
 * 120Hz 零模糊的底栏输入框背景图图层：
 * 裁剪至输入框胶囊形状内，底层展示 `composerBg`，叠加柔和水平渐变遮罩以保证左侧输入区文字 100% 清晰。
 */
@Composable
fun ThemePackComposerBackgroundLayer(
    shape: Shape,
    modifier: Modifier = Modifier,
) {
    val active = LocalActiveThemePack.current ?: return
    val model = active.effectiveComposerBgModel ?: return
    val palette = LocalKeyCodePalette.current
    val visibility = active.effectiveComposerBgAlpha
    val borderColor = active.pack.manifest.composer.borderArgb?.let(::Color)

    val request = rememberThemePackImageRequest(model = model, crossfadeMs = 200) ?: return

    Box(
        modifier = modifier
            .clip(shape)
            .then(
                if (borderColor != null) {
                    Modifier.border(0.9.dp, borderColor.copy(alpha = 0.36f), shape)
                } else {
                    Modifier
                },
            ),
    ) {
        AsyncImage(
            model = request,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            alignment = Alignment.CenterEnd,
            modifier = Modifier.fillMaxSize(),
        )
        // 左侧更通透清晰方便打字，右侧自然露出插画质感
        val leftCover = (1f - visibility * 0.72f).coerceIn(0.28f, 0.92f)
        val rightCover = (1f - visibility).coerceIn(0.14f, 0.86f)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        colorStops = arrayOf(
                            0.0f to palette.composer.copy(alpha = leftCover),
                            0.55f to palette.composer.copy(alpha = (leftCover + rightCover) * 0.5f),
                            1.0f to palette.composer.copy(alpha = rightCover),
                        ),
                    ),
                ),
        )
    }
}

/**
 * 底栏上沿互动扒栏挂件（支持轻戳 Q 弹跳动 + 主题专属随机台词气泡 + 5 连戳隐藏彩蛋 + AI 思考律动）：
 * 即使当前包没有扒栏图，命中关键词彩蛋时也会在底栏右上方优雅浮现台词气泡。
 */
@Composable
fun ThemePackComposerPeekSticker(
    modifier: Modifier = Modifier,
    heightOverride: Dp? = null,
) {
    val active = LocalActiveThemePack.current ?: return
    val env = LocalThemePackEnvironment.current
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current
    val model = active.effectiveComposerPeekModel
    val speech = env?.companionSpeech
    if (model == null && speech.isNullOrBlank()) return

    val peekHeight = heightOverride ?: active.pack.manifest.composer.peekHeightDp.dp
    val request = rememberThemePackImageRequest(model = model, crossfadeMs = 180)
    val hopAnim = remember { Animatable(0f) }

    LaunchedEffect(env?.companionHopSeq) {
        if ((env?.companionHopSeq ?: 0L) > 0L) {
            hopAnim.snapTo(0f)
            hopAnim.animateTo(1f, animationSpec = tween(durationMillis = 110))
            hopAnim.animateTo(0f, animationSpec = spring(dampingRatio = 0.42f, stiffness = 420f))
        }
    }

    val isThinking = env?.isAiThinking == true
    val swayDegState = if (isThinking) {
        val swayTransition = rememberInfiniteTransition(label = "peek-sway")
        swayTransition.animateFloat(
            initialValue = -2.6f,
            targetValue = 2.6f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1500, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "peek-sway-deg",
        )
    } else {
        null
    }
    val fgShiftPx = with(LocalDensity.current) { 3.5.dp.toPx() }

    Column(
        modifier = modifier
            .zIndex(3f)
            .offset(y = if (model != null) 6.dp else (-4).dp)
            .padding(end = 18.dp),
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        AnimatedVisibility(
            visible = !speech.isNullOrBlank(),
            enter = fadeIn(tween(160)) + scaleIn(
                initialScale = 0.88f,
                transformOrigin = TransformOrigin(0.9f, 1f),
                animationSpec = spring(dampingRatio = 0.65f, stiffness = 480f),
            ),
            exit = fadeOut(tween(180)) + scaleOut(
                targetScale = 0.90f,
                transformOrigin = TransformOrigin(0.9f, 1f),
            ),
        ) {
            val bubbleShape = RoundedCornerShape(
                topStart = 13.dp,
                topEnd = 13.dp,
                bottomStart = 13.dp,
                bottomEnd = 4.dp,
            )
            Box(
                modifier = Modifier
                    .widthIn(max = 228.dp)
                    .clip(bubbleShape)
                    .background(palette.card.copy(alpha = 0.95f))
                    .border(0.9.dp, palette.accent.copy(alpha = 0.55f), bubbleShape)
                    .padding(horizontal = 10.dp, vertical = 5.dp),
            ) {
                Text(
                    text = speech.orEmpty(),
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.Medium,
                        fontSize = 11.5.sp,
                    ),
                    color = palette.foreground,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        if (request != null) {
            val interactionSource = remember { MutableInteractionSource() }
            AsyncImage(
                model = request,
                contentDescription = "轻戳互动挂件",
                contentScale = ContentScale.Fit,
                alignment = Alignment.BottomEnd,
                modifier = Modifier
                    .height(peekHeight)
                    .wrapContentWidth()
                    .graphicsLayer {
                        val hop = hopAnim.value
                        translationY = -hop * 14f * density
                        translationX = if (env != null && active.effectiveParallaxDp > 0) env.gyroX * fgShiftPx else 0f
                        scaleX = 1f + hop * 0.08f
                        scaleY = 1f + hop * 0.08f
                        rotationZ = (swayDegState?.value ?: 0f) - hop * 5f
                        transformOrigin = TransformOrigin(0.5f, 1f)
                    }
                    .clickable(
                        interactionSource = interactionSource,
                        indication = null,
                    ) {
                        val isCombo = env?.pokeCompanion(
                            quotes = active.effectiveCompanionQuotes,
                            comboQuote = active.effectiveComboQuote,
                        ) == true
                        haptic.performHapticFeedback(
                            if (isCombo) HapticFeedbackType.LongPress else HapticFeedbackType.TextHandleMove,
                        )
                    },
            )
        }
    }
}

/**
 * 顶栏胶囊专属底图图层（零模糊，左右微渐变保证顶栏模型标题与副标题始终清晰）。
 */
@Composable
fun ThemePackTopbarBackgroundLayer(
    shape: Shape,
    modifier: Modifier = Modifier,
) {
    val active = LocalActiveThemePack.current ?: return
    val model = active.effectiveTopbarBgModel ?: return
    val palette = LocalKeyCodePalette.current

    val request = rememberThemePackImageRequest(model = model, crossfadeMs = 180) ?: return

    val isLight = palette.canvas.luminance() > 0.5f
    val edgeAlpha = if (isLight) 0.46f else 0.38f
    val centerAlpha = if (isLight) 0.74f else 0.62f

    Box(modifier = modifier.clip(shape)) {
        AsyncImage(
            model = request,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            alignment = Alignment.Center,
            modifier = Modifier.fillMaxSize(),
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        colorStops = arrayOf(
                            0.0f to palette.chrome.copy(alpha = edgeAlpha),
                            0.24f to palette.chrome.copy(alpha = centerAlpha),
                            0.76f to palette.chrome.copy(alpha = centerAlpha),
                            1.0f to palette.chrome.copy(alpha = edgeAlpha),
                        ),
                    ),
                ),
        )
    }
}

/**
 * 用户聊天气泡专属底纹图层（零模糊，自动叠加高可读保护遮罩）。
 */
@Composable
fun ThemePackUserBubbleBackgroundLayer(
    shape: Shape,
    modifier: Modifier = Modifier,
) {
    val active = LocalActiveThemePack.current ?: return
    val model = active.effectiveUserBubbleBgModel ?: return
    val palette = LocalKeyCodePalette.current
    val bgAlpha = active.pack.manifest.bubble.bgAlpha.coerceIn(0.10f, 0.85f)

    val request = rememberThemePackImageRequest(model = model, crossfadeMs = 180) ?: return

    Box(modifier = modifier.clip(shape)) {
        AsyncImage(
            model = request,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            alignment = Alignment.Center,
            modifier = Modifier.fillMaxSize(),
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(palette.userBubble.copy(alpha = (1f - bgAlpha).coerceIn(0.28f, 0.88f))),
        )
    }
}

/**
 * 根据当前主题包的气泡圆角与布局骨架生成用户气泡形态。
 */
fun resolveThemePackUserBubbleShape(
    active: ActiveThemePackState?,
    fallback: Shape,
): Shape {
    if (active == null) return fallback
    val tokens = active.layoutTokens
    val resolvedCorner = (
        tokens.userBubbleCornerOverrideDp
            ?: (active.effectiveBubbleCornerDp + tokens.userBubbleCornerOffsetDp)
        ).coerceIn(6, 28)
    val tail = if (tokens.userBubbleSymmetrical || !active.pack.manifest.bubble.asymmetricTail) {
        resolvedCorner
    } else {
        (resolvedCorner / 3).coerceIn(4, 8)
    }
    return RoundedCornerShape(
        topStart = resolvedCorner.dp,
        topEnd = resolvedCorner.dp,
        bottomStart = resolvedCorner.dp,
        bottomEnd = tail.dp,
    )
}

/**
 * 根据当前布局骨架生成顶栏中央胶囊形态（>= 50dp 视为全圆胶囊）。
 */
fun resolveThemePackTopBarCapsuleShape(
    active: ActiveThemePackState?,
    fallback: Shape,
): Shape {
    val corner = active?.layoutTokens?.topBarCapsuleCornerDp ?: return fallback
    return if (corner >= 50) CircleShape else RoundedCornerShape(corner.dp)
}

/**
 * 根据当前布局骨架生成顶栏左右功能球形态（>= 50dp 视为全圆球）。
 */
fun resolveThemePackTopBarOrbShape(
    active: ActiveThemePackState?,
    fallback: Shape,
): Shape {
    val corner = active?.layoutTokens?.topBarOrbCornerDp ?: return fallback
    return if (corner >= 50) CircleShape else RoundedCornerShape(corner.dp)
}
