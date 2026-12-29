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
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil3.SingletonImageLoader
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.request.crossfade
import coil3.toBitmap
import dev.keycode.app.ui.theme.ActiveThemePackState
import dev.keycode.app.ui.theme.LocalActiveThemePack
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import dev.keycode.app.ui.theme.ResolvedThemePack
import dev.keycode.app.ui.theme.ThemePackBubbleStyle
import dev.keycode.app.ui.theme.ThemePackLayoutArchetype
import dev.keycode.app.ui.theme.ThemePackSlot
import dev.keycode.app.ui.theme.themePackModelCacheKey
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 切换子主题包时在后台异步预热主页壁纸、聊天壁纸与 AI 头像到 Coil 内存缓存，
 * 避免切回主页/会话页首帧出现纯底色闪屏。
 */
fun prefetchThemePackAssets(
    context: android.content.Context,
    pack: ResolvedThemePack,
    isDark: Boolean,
) {
    val loader = SingletonImageLoader.get(context.applicationContext)
    val models = listOfNotNull(
        pack.modelFor(ThemePackSlot.HOME_BG, isDark = isDark),
        pack.modelFor(ThemePackSlot.CHAT_BG, isDark = isDark),
        pack.modelFor(ThemePackSlot.CHAT_FG, isDark = isDark),
        pack.modelFor(ThemePackSlot.DRAWER_BG, isDark = isDark),
        pack.modelFor(ThemePackSlot.AI_AVATAR, isDark = isDark),
    ).distinct()
    models.forEach { model ->
        val cacheKey = themePackModelCacheKey(model)
        val req = ImageRequest.Builder(context.applicationContext)
            .data(model)
            .apply {
                if (cacheKey != null) {
                    memoryCacheKey(cacheKey)
                    diskCacheKey(cacheKey)
                }
            }
            .build()
        loader.enqueue(req)
    }
}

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
    applyScrim: Boolean = true,
    includeEnvironmentOverlay: Boolean = true,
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

        // 零实时模糊护眼遮罩：按 (slot, canvas, scrimAlpha) 记忆化渐变画刷，避免重组重复分配数组
        val scrimBrush = remember(slot, palette.canvas, scrimAlpha) {
            val isLightCanvas = palette.canvas.luminance() > 0.5f
            val lightFloor = if (isLightCanvas) 0.10f else 0f
            when (slot) {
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
                ThemePackSlot.CHAT_FG,
                ThemePackSlot.TOPBAR_BG,
                ThemePackSlot.USER_BUBBLE_BG,
                ThemePackSlot.BUBBLE_CREST,
                ThemePackSlot.COMPOSER_BG,
                ThemePackSlot.COMPOSER_PEEK,
                -> Brush.verticalGradient(listOf(Color.Transparent, Color.Transparent))
            }
        }

        if (applyScrim) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(scrimBrush),
            )
        }

        // 120Hz 原生 Canvas 昼夜互动氛围层（仅在主页与聊天页背景启用，置于文字卡片底层保证 100% 可读性）
        if (includeEnvironmentOverlay && (slot == ThemePackSlot.HOME_BG || slot == ThemePackSlot.CHAT_BG)) {
            ThemePackEnvironmentOverlay(modifier = Modifier.fillMaxSize())
        }
    }
}

/**
 * 聊天页居中透明前景水印层（类似 Cmoera `chat_main_fg_1.png`）：
 * 仅在主题包提供 `chatFg` 且 `layout.json` 启用 `chat.watermark` 时渲染于消息列表下方，
 * 零模糊、零事件拦截；键盘弹出时柔和淡降保持输入区清爽。
 */
@Composable
fun ThemePackChatWatermarkLayer(
    spec: dev.keycode.app.ui.theme.DslChatWatermarkSpec,
    activePack: ActiveThemePackState,
    imeVisible: Boolean = false,
    modifier: Modifier = Modifier,
) {
    if (!spec.enabled) return
    val model = activePack.effectiveChatFgModel ?: return
    val request = rememberThemePackImageRequest(model = model, crossfadeMs = 200) ?: return
    val targetAlpha = (if (activePack.isDark) spec.darkAlpha else spec.alpha) * if (imeVisible) 0.42f else 1f
    // 在绘制阶段读取动画透明度，键盘弹出/收起淡化水印全程 0 重组
    val animatedAlphaState = androidx.compose.animation.core.animateFloatAsState(
        targetValue = targetAlpha.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 220),
        label = "chat-watermark-alpha",
    )
    val env = LocalThemePackEnvironment.current
    val parallaxPx = with(LocalDensity.current) { (activePack.effectiveParallaxDp * 0.45f).dp.toPx() }
    val alignment = remember(spec.verticalBias) {
        androidx.compose.ui.BiasAlignment(0f, spec.verticalBias)
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = alignment,
    ) {
        AsyncImage(
            model = request,
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxWidth(spec.widthFraction)
                .graphicsLayer {
                    alpha = animatedAlphaState.value
                    if (env != null && parallaxPx > 0f) {
                        translationX = -env.gyroX * parallaxPx
                        translationY = -env.gyroY * parallaxPx * 0.65f
                    }
                },
        )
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
        val composerBrush = remember(palette.composer, visibility) {
            val leftCover = (1f - visibility * 0.72f).coerceIn(0.28f, 0.92f)
            val rightCover = (1f - visibility).coerceIn(0.14f, 0.86f)
            Brush.horizontalGradient(
                colorStops = arrayOf(
                    0.0f to palette.composer.copy(alpha = leftCover),
                    0.55f to palette.composer.copy(alpha = (leftCover + rightCover) * 0.5f),
                    1.0f to palette.composer.copy(alpha = rightCover),
                ),
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(composerBrush),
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
    val hopSeq = env?.companionHopSeq ?: 0L

    if (hopSeq > 0L) {
        LaunchedEffect(hopSeq) {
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

    val topbarBrush = remember(palette.canvas, palette.chrome) {
        val isLight = palette.canvas.luminance() > 0.5f
        val edgeAlpha = if (isLight) 0.46f else 0.38f
        val centerAlpha = if (isLight) 0.74f else 0.62f
        Brush.horizontalGradient(
            colorStops = arrayOf(
                0.0f to palette.chrome.copy(alpha = edgeAlpha),
                0.24f to palette.chrome.copy(alpha = centerAlpha),
                0.76f to palette.chrome.copy(alpha = centerAlpha),
                1.0f to palette.chrome.copy(alpha = edgeAlpha),
            ),
        )
    }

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
                .background(topbarBrush),
        )
    }
}

/**
 * 用户聊天气泡自定义贴图图层：
 * - 若主题包在 manifest.bubble.sliceInsetsDp 声明了九宫格拉伸边距（> 0），以真 9-Slice 绘出气泡皮肤（四角与气尾绝不变形）；
 * - 若 manifest.bubble.style == "IMAGE_CROP"，兼容旧版平铺裁剪底纹；
 * - 其余情况交由高定 6 套原生 GPU 矢量气泡绘出，彻底杜绝裁切壁纸人物遮挡正文的问题。
 */
@Composable
fun ThemePackUserBubbleBackgroundLayer(
    shape: Shape,
    modifier: Modifier = Modifier,
) {
    val active = LocalActiveThemePack.current ?: return
    val model = active.effectiveUserBubbleBgModel ?: return
    val bubbleSpec = active.pack.manifest.bubble
    val sliceInsetsDp = bubbleSpec.sliceInsetsDp
    val allowLegacyCrop = bubbleSpec.style.equals("IMAGE_CROP", ignoreCase = true)
    if (sliceInsetsDp <= 0 && !allowLegacyCrop) return

    val palette = LocalKeyCodePalette.current
    val bgAlpha = bubbleSpec.bgAlpha.coerceIn(0.10f, 0.85f)

    if (sliceInsetsDp > 0) {
        val context = LocalContext.current
        val cacheKey = themePackModelCacheKey(model)
        var bitmap by remember(model, cacheKey) { mutableStateOf<ImageBitmap?>(null) }
        LaunchedEffect(model, cacheKey) {
            val req = ImageRequest.Builder(context.applicationContext)
                .data(model)
                .allowHardware(false)
                .apply {
                    if (cacheKey != null) {
                        memoryCacheKey("${cacheKey}_9s")
                        diskCacheKey(cacheKey)
                    }
                }
                .build()
            val res = SingletonImageLoader.get(context.applicationContext).execute(req)
            if (res is SuccessResult) {
                bitmap = runCatching { res.image.toBitmap().asImageBitmap() }.getOrNull()
            }
        }
        val img = bitmap ?: return
        val insetPx = with(LocalDensity.current) { sliceInsetsDp.dp.toPx() }
        val srcXs = remember { IntArray(4) }
        val srcYs = remember { IntArray(4) }
        val dstXs = remember { IntArray(4) }
        val dstYs = remember { IntArray(4) }
        Canvas(modifier = modifier) {
            val dstW = size.width.roundToInt()
            val dstH = size.height.roundToInt()
            if (dstW <= 2 || dstH <= 2) return@Canvas
            val srcW = img.width
            val srcH = img.height
            if (srcW <= 4 || srcH <= 4) return@Canvas

            val srcInset = (min(srcW, srcH) * 0.34f).roundToInt().coerceIn(2, maxOf(2, min(srcW, srcH) / 2 - 1))
            val dstInsetX = insetPx.roundToInt().coerceIn(2, maxOf(2, dstW / 2 - 1))
            val dstInsetY = insetPx.roundToInt().coerceIn(2, maxOf(2, dstH / 2 - 1))

            srcXs[0] = 0; srcXs[1] = srcInset; srcXs[2] = srcW - srcInset; srcXs[3] = srcW
            srcYs[0] = 0; srcYs[1] = srcInset; srcYs[2] = srcH - srcInset; srcYs[3] = srcH
            dstXs[0] = 0; dstXs[1] = dstInsetX; dstXs[2] = dstW - dstInsetX; dstXs[3] = dstW
            dstYs[0] = 0; dstYs[1] = dstInsetY; dstYs[2] = dstH - dstInsetY; dstYs[3] = dstH

            for (row in 0 until 3) {
                val sh = srcYs[row + 1] - srcYs[row]
                val dh = dstYs[row + 1] - dstYs[row]
                if (sh <= 0 || dh <= 0) continue
                for (col in 0 until 3) {
                    val sw = srcXs[col + 1] - srcXs[col]
                    val dw = dstXs[col + 1] - dstXs[col]
                    if (sw <= 0 || dw <= 0) continue
                    drawImage(
                        image = img,
                        srcOffset = IntOffset(srcXs[col], srcYs[row]),
                        srcSize = IntSize(sw, sh),
                        dstOffset = IntOffset(dstXs[col], dstYs[row]),
                        dstSize = IntSize(dw, dh),
                        alpha = bgAlpha.coerceIn(0.35f, 1f),
                    )
                }
            }
        }
        return
    }

    val request = rememberThemePackImageRequest(model = model, crossfadeMs = 180) ?: return
    val readabilityBrush = remember(palette.userBubble, bgAlpha) {
        val baseCover = (1f - bgAlpha).coerceIn(0.32f, 0.88f)
        val centerCover = (baseCover + 0.08f).coerceAtMost(0.92f)
        Brush.verticalGradient(
            colorStops = arrayOf(
                0.0f to palette.userBubble.copy(alpha = baseCover),
                0.5f to palette.userBubble.copy(alpha = centerCover),
                1.0f to palette.userBubble.copy(alpha = (baseCover + 0.04f).coerceAtMost(0.90f)),
            ),
        )
    }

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
                .background(readabilityBrush),
        )
    }
}

/**
 * 6 套昼夜双模高定用户气泡自定义矢量轮廓（零布局开销，带真实贝塞尔气尾与建筑切角）：
 * - 右侧为气尾预留 6.5dp 几何空间（配合文本右内边距），避免任何父容器裁剪；
 * - 支持单字「好」到长段落自适应缩放，四角圆弧、折角与气尾绝不变形。
 */
data class SculptedUserBubbleShape(
    val style: ThemePackBubbleStyle,
    val isDark: Boolean,
    val cornerDp: Int = 18,
    val showTail: Boolean = true,
) : Shape {
    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Outline {
        val w = size.width
        val h = size.height
        if (w <= 2f || h <= 2f) {
            return Outline.Rectangle(androidx.compose.ui.geometry.Rect(0f, 0f, w, h))
        }
        val d = density.density
        val path = Path()
        val hasTail = showTail &&
            style != ThemePackBubbleStyle.ATELIER_BLUEPRINT &&
            style != ThemePackBubbleStyle.ZEN_MANUSCRIPT &&
            style != ThemePackBubbleStyle.Y2K_ACRYLIC &&
            style != ThemePackBubbleStyle.DEFAULT &&
            style != ThemePackBubbleStyle.ORBIT_PRISM
        val tailW = if (hasTail) 6.5f * d else 0f
        val bw = (w - tailW).coerceAtLeast(12f * d)

        when (style) {
            ThemePackBubbleStyle.Y2K_ACRYLIC -> {
                // Y2K 双框糖果亚克力气泡：利落 17dp 方圆 + 右下 5.5dp 优雅对话指向，零突尾、零斜切裁字
                val r = min(cornerDp.coerceIn(14, 20) * d, min(w * 0.44f, h * 0.44f))
                val rBR = min(5.5f * d, r)
                path.moveTo(r, 0f)
                path.lineTo(w - r, 0f)
                path.quadraticTo(w, 0f, w, r)
                path.lineTo(w, h - rBR)
                path.quadraticTo(w, h, w - rBR, h)
                path.lineTo(r, h)
                path.quadraticTo(0f, h, 0f, h - r)
                path.lineTo(0f, r)
                path.quadraticTo(0f, 0f, r, 0f)
                path.close()
            }

            ThemePackBubbleStyle.ZEN_MANUSCRIPT -> {
                val rL = min(4f * d, h * 0.25f)
                val rR = min(10f * d, h * 0.35f)
                path.moveTo(rL, 0f)
                path.lineTo(w - rR, 0f)
                path.quadraticTo(w, 0f, w, rR)
                path.lineTo(w, h - rR)
                path.quadraticTo(w, h, w - rR, h)
                path.lineTo(rL, h)
                path.quadraticTo(0f, h, 0f, h - rL)
                path.lineTo(0f, rL)
                path.quadraticTo(0f, 0f, rL, 0f)
                path.close()
            }

            ThemePackBubbleStyle.ATELIER_BLUEPRINT -> {
                val r = min(7f * d, min(w, h) * 0.26f)
                val ch = min(6f * d, min(w, h) * 0.24f)
                path.moveTo(r, 0f)
                path.lineTo(w - r, 0f)
                path.quadraticTo(w, 0f, w, r)
                path.lineTo(w, h - ch)
                path.lineTo(w - ch, h)
                path.lineTo(r, h)
                path.quadraticTo(0f, h, 0f, h - r)
                path.lineTo(0f, r)
                path.quadraticTo(0f, 0f, r, 0f)
                path.close()
            }

            ThemePackBubbleStyle.WASHI_FOLIO -> {
                val r = min(cornerDp.coerceIn(10, 16) * d, min(bw * 0.42f, h * 0.38f))
                val rTL = min(5.5f * d, h * 0.22f)
                val fold = if (!isDark) min(9.5f * d, min(bw * 0.28f, h * 0.30f)) else 0f
                path.moveTo(rTL, 0f)
                if (fold > 0f) {
                    path.lineTo(bw - fold, 0f)
                    path.lineTo(bw, fold)
                } else {
                    path.lineTo(bw - r, 0f)
                    path.quadraticTo(bw, 0f, bw, r)
                }
                if (hasTail) {
                    val tStart = min(11f * d, h * 0.34f)
                    path.lineTo(bw, h - tStart)
                    path.cubicTo(
                        bw, h - 4.2f * d,
                        bw + 3.0f * d, h - 1.4f * d,
                        w - 0.3f * d, h - 0.5f * d,
                    )
                    path.cubicTo(
                        bw + 2.2f * d, h + 0.5f * d,
                        bw - 3.8f * d, h,
                        (bw - 10f * d).coerceAtLeast(r), h,
                    )
                } else {
                    path.lineTo(bw, h - r)
                    path.quadraticTo(bw, h, bw - r, h)
                }
                path.lineTo(r, h)
                path.quadraticTo(0f, h, 0f, h - r)
                path.lineTo(0f, rTL)
                path.quadraticTo(0f, 0f, rTL, 0f)
                path.close()
            }

            ThemePackBubbleStyle.ORBIT_PRISM -> {
                // 星仪浮岛气泡：利落圆润星仪轮廓（右下微收 6dp 对话指向，去生硬斜切角与尖锐三角尾）
                val r = min(cornerDp.coerceIn(14, 20) * d, min(w * 0.44f, h * 0.44f))
                val rBR = min(6f * d, r)
                path.moveTo(r, 0f)
                path.lineTo(w - r, 0f)
                path.quadraticTo(w, 0f, w, r)
                path.lineTo(w, h - rBR)
                path.quadraticTo(w, h, w - rBR, h)
                path.lineTo(r, h)
                path.quadraticTo(0f, h, 0f, h - r)
                path.lineTo(0f, r)
                path.quadraticTo(0f, 0f, r, 0f)
                path.close()
            }

            ThemePackBubbleStyle.DEFAULT -> {
                // 现代极简圆角气泡：19dp 柔润圆角 + 右下 6dp 轻柔指向，零突兀小尖尾
                val r = min(cornerDp.coerceIn(16, 22) * d, min(w * 0.46f, h * 0.46f))
                val rBR = min(6f * d, r)
                path.moveTo(r, 0f)
                path.lineTo(w - r, 0f)
                path.quadraticTo(w, 0f, w, r)
                path.lineTo(w, h - rBR)
                path.quadraticTo(w, h, w - rBR, h)
                path.lineTo(r, h)
                path.quadraticTo(0f, h, 0f, h - r)
                path.lineTo(0f, r)
                path.quadraticTo(0f, 0f, r, 0f)
                path.close()
            }
        }
        return Outline.Generic(path)
    }
}

/**
 * 外部主题包可选自带的用户气泡边角微徽（`assets.bubbleCrest` / `darkAssets.bubbleCrest`）：
 * 支持多色/单色 SVG（2x 超采样）与透明 PNG/WebP，挂于气泡左上缘角，App 内核零角色硬编码。
 */
@Composable
fun ThemePackBubbleCrestBadge(
    modifier: Modifier = Modifier,
    size: Dp = 15.dp,
) {
    val active = LocalActiveThemePack.current ?: return
    val model = active.effectiveBubbleCrestModel ?: return
    val palette = LocalKeyCodePalette.current
    ThemePackIconModelView(
        model = model,
        size = size,
        tint = palette.accent,
        tintMode = dev.keycode.app.ui.theme.ThemePackIconTintMode.AUTO,
        contentDescription = null,
        modifier = modifier,
    )
}

/**
 * 根据当前主题包（或无主题包默认态）生成精雕用户气泡轮廓。
 */
fun resolveThemePackUserBubbleShape(
    active: ActiveThemePackState?,
    fallback: Shape,
    isDarkFallback: Boolean = false,
): Shape {
    if (active == null) {
        return SculptedUserBubbleShape(
            style = ThemePackBubbleStyle.DEFAULT,
            isDark = isDarkFallback,
            cornerDp = 19,
            showTail = true,
        )
    }
    val tokens = active.layoutTokens
    val resolvedCorner = (
        tokens.userBubbleCornerOverrideDp
            ?: (active.effectiveBubbleCornerDp + tokens.userBubbleCornerOffsetDp)
        ).coerceIn(6, 28)
    val showTail = !tokens.userBubbleSymmetrical && active.pack.manifest.bubble.asymmetricTail
    return SculptedUserBubbleShape(
        style = active.effectiveBubbleStyle,
        isDark = active.isDark,
        cornerDp = resolvedCorner,
        showTail = showTail,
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
