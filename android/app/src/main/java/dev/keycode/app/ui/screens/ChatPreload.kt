package dev.keycode.app.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.keycode.app.ui.components.LocalRunningAnimationsActive
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * 进入会话时的预加载占位（全链路 Draw 阶段延迟读取，120Hz 呼吸期间 0 次重组）。
 *
 * 动效设计：
 *  - 整块 320ms 从 0 -> 1 上浮 + 淡入（`Animatable(0f)`）；
 *  - 每个占位块按索引错峰显影，读起来像「内容正在铺开」；
 *  - `rememberInfiniteTransition` 的 `breathe` / `phase` 仅在 `graphicsLayer` Lambda 内读取，
 *    绝不触发组合或布局阶段，让主线程把 CPU 全力留给网络解析与会话首帧挂载。
 */
@Composable
fun ChatPreloadSkeleton(
    modifier: Modifier = Modifier,
    onRetry: (() -> Unit)? = null,
) {
    val palette = LocalKeyCodePalette.current
    val backdropSoften = if (dev.keycode.app.ui.theme.LocalActiveThemePack.current != null) 0.46f else 1f
    var showSlowHint by remember { mutableStateOf(false) }
    val active = LocalRunningAnimationsActive.current
    val introAnim = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        launch {
            introAnim.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 320, easing = FastOutSlowInEasing),
            )
        }
        launch {
            delay(3_500L)
            showSlowHint = true
        }
    }
    val introState = introAnim.asState()
    val breatheState: State<Float>?
    val phaseState: State<Float>?
    if (active) {
        val transition = rememberInfiniteTransition(label = "chat-preload")
        breatheState = transition.animateFloat(
            initialValue = 0.35f,
            targetValue = 0.80f,
            animationSpec =
                infiniteRepeatable(
                    animation = tween(durationMillis = 820, easing = FastOutSlowInEasing),
                    repeatMode = RepeatMode.Reverse,
                ),
            label = "chat-preload-breathe",
        )
        phaseState = transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec =
                infiniteRepeatable(
                    animation = tween(durationMillis = 1100, easing = LinearEasing),
                ),
            label = "chat-preload-phase",
        )
    } else {
        breatheState = null
        phaseState = null
    }

    Column(
        modifier =
            modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp, vertical = 14.dp)
                .graphicsLayer {
                    val v = introState.value
                    alpha = v
                    translationY = (1f - v) * 10.dp.toPx()
                },
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // 用户气泡（右）
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            PreloadPill(
                width = 164.dp,
                height = 38.dp,
                radius = 18.dp,
                color = palette.accent,
                index = 0,
                weight = 0.26f * backdropSoften,
                introState = introState,
                breatheState = breatheState,
            )
        }

        // 助手正文 + 工具卡片（左）
        Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
            PreloadLine(0.90f, palette.foreground, 1, 0.30f * backdropSoften, introState, breatheState)
            PreloadLine(0.76f, palette.foreground, 2, 0.30f * backdropSoften, introState, breatheState)
            PreloadLine(0.52f, palette.foreground, 3, 0.27f * backdropSoften, introState, breatheState)
            PreloadPill(
                width = Dp.Unspecified,
                height = 54.dp,
                radius = 14.dp,
                color = palette.foreground,
                index = 4,
                weight = 0.22f * backdropSoften,
                introState = introState,
                breatheState = breatheState,
            )
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            PreloadPill(
                width = 112.dp,
                height = 34.dp,
                radius = 16.dp,
                color = palette.accent,
                index = 5,
                weight = 0.26f * backdropSoften,
                introState = introState,
                breatheState = breatheState,
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
            PreloadLine(0.84f, palette.foreground, 6, 0.30f, introState, breatheState)
            PreloadLine(0.61f, palette.foreground, 7, 0.30f, introState, breatheState)
        }

        // 正在载入：三个错相呼吸圆点（全在 Draw 阶段运算，零重组）
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            repeat(3) { index ->
                Box(
                    modifier =
                        Modifier
                            .size(6.dp)
                            .graphicsLayer {
                                val phase = phaseState?.value
                                val dotAlpha = if (phase != null) {
                                    val local = (phase + index * 0.22f) % 1f
                                    0.20f + 0.80f * (1f - abs(local * 2f - 1f))
                                } else {
                                    0.55f
                                }
                                alpha = dotAlpha * preloadRevealAt(introState.value, 8)
                            }
                            .clip(CircleShape)
                            .background(palette.secondaryText),
                )
            }
            Text(
                text = if (showSlowHint) "正在重连主机…" else "正在载入对话",
                style = MaterialTheme.typography.labelSmall,
                color = palette.secondaryText,
                modifier = Modifier.graphicsLayer {
                    alpha = 0.65f + 0.35f * preloadRevealAt(introState.value, 9)
                },
            )
            if (showSlowHint && onRetry != null) {
                Text(
                    text = "立即重试",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.accent,
                    modifier =
                        Modifier
                            .clip(CircleShape)
                            .background(palette.accentSoft)
                            .clickable(onClick = onRetry)
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }
    }
}

private fun preloadRevealAt(intro: Float, index: Int): Float {
    val start = index * 0.07f
    return ((intro - start) / 0.45f).coerceIn(0f, 1f)
}

@Composable
private fun PreloadLine(
    fraction: Float,
    color: Color,
    index: Int,
    weight: Float,
    introState: State<Float>,
    breatheState: State<Float>?,
) {
    Box(
        modifier =
            Modifier
                .fillMaxWidth(fraction)
                .height(13.dp)
                .graphicsLayer {
                    val rev = preloadRevealAt(introState.value, index)
                    alpha = (breatheState?.value ?: 0.58f) * rev * weight
                    translationY = (1f - rev) * 6.dp.toPx()
                }.clip(RoundedCornerShape(7.dp))
                .background(color),
    )
}

@Composable
private fun PreloadPill(
    width: Dp,
    height: Dp,
    radius: Dp,
    color: Color,
    index: Int,
    weight: Float,
    introState: State<Float>,
    breatheState: State<Float>?,
) {
    val sized =
        if (width == Dp.Unspecified) {
            Modifier.fillMaxWidth()
        } else {
            Modifier.width(width)
        }
    Box(
        modifier =
            sized
                .height(height)
                .graphicsLayer {
                    val rev = preloadRevealAt(introState.value, index)
                    alpha = (breatheState?.value ?: 0.58f) * rev * weight
                    translationY = (1f - rev) * 6.dp.toPx()
                }.clip(RoundedCornerShape(radius))
                .background(color),
    )
}
