package dev.keycode.app.ui.screens

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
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
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import kotlin.math.abs

/**
 * 进入会话时的预加载占位。
 *
 * 动效设计：
 *  - 整块 320ms 上浮 + 淡入（一次性，`intro`）；
 *  - 每个占位块按索引错峰显影，读起来像「内容正在铺开」；
 *  - 一个 `rememberInfiniteTransition` 负责呼吸与三点跳动，进入后持续低成本运行；
 *  - 不测量列表、不挂 WebView，所以第一帧就有内容感。
 *
 * 颜色注意：占位块用前景色/强调色叠低透明度，**不能用 groupedCard/accentSoft**——
 * 深色主题下那两个颜色和背景几乎同色，骨架会「隐形」。
 */
@Composable
fun ChatPreloadSkeleton(modifier: Modifier = Modifier) {
    val palette = LocalKeyCodePalette.current
    val intro by animateFloatAsState(
        targetValue = 1f,
        animationSpec = tween(durationMillis = 320, easing = FastOutSlowInEasing),
        label = "chat-preload-intro",
    )
    val transition = rememberInfiniteTransition(label = "chat-preload")
    val breathe by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 0.80f,
        animationSpec =
            infiniteRepeatable(
                animation = tween(durationMillis = 820, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse,
            ),
        label = "chat-preload-breathe",
    )
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec =
            infiniteRepeatable(
                animation = tween(durationMillis = 1100, easing = LinearEasing),
            ),
        label = "chat-preload-phase",
    )

    // 错峰显影：索引越大出现越晚，窗口 0.45（约 144ms）。
    fun reveal(index: Int): Float {
        val start = index * 0.07f
        return ((intro - start) / 0.45f).coerceIn(0f, 1f)
    }

    fun blockAlpha(
        index: Int,
        weight: Float,
    ) = breathe * reveal(index) * weight

    Column(
        modifier =
            modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp, vertical = 14.dp)
                .graphicsLayer {
                    alpha = intro
                    translationY = (1f - intro) * 10.dp.toPx()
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
                alpha = blockAlpha(0, 0.26f),
                lift = 1f - reveal(0),
            )
        }

        // 助手正文 + 工具卡片（左）
        Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
            PreloadLine(0.90f, palette.foreground, blockAlpha(1, 0.30f), 1f - reveal(1))
            PreloadLine(0.76f, palette.foreground, blockAlpha(2, 0.30f), 1f - reveal(2))
            PreloadLine(0.52f, palette.foreground, blockAlpha(3, 0.27f), 1f - reveal(3))
            PreloadPill(
                width = Dp.Unspecified,
                height = 54.dp,
                radius = 14.dp,
                color = palette.foreground,
                alpha = blockAlpha(4, 0.22f),
                lift = 1f - reveal(4),
            )
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            PreloadPill(
                width = 112.dp,
                height = 34.dp,
                radius = 16.dp,
                color = palette.accent,
                alpha = blockAlpha(5, 0.26f),
                lift = 1f - reveal(5),
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
            PreloadLine(0.84f, palette.foreground, blockAlpha(6, 0.30f), 1f - reveal(6))
            PreloadLine(0.61f, palette.foreground, blockAlpha(7, 0.30f), 1f - reveal(7))
        }

        // 正在载入：一个呼吸 + 三个错相圆点，暗示后台在动
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            repeat(3) { index ->
                val local = (phase + index * 0.22f) % 1f
                val dotAlpha = 0.20f + 0.80f * (1f - abs(local * 2f - 1f))
                Box(
                    modifier =
                        Modifier
                            .size(6.dp)
                            .graphicsLayer { alpha = dotAlpha * reveal(8) }
                            .clip(CircleShape)
                            .background(palette.secondaryText),
                )
            }
            Text(
                text = "正在载入对话",
                style = MaterialTheme.typography.labelSmall,
                color = palette.secondaryText.copy(alpha = 0.65f + 0.35f * reveal(9)),
            )
        }
    }
}

@Composable
private fun PreloadLine(
    fraction: Float,
    color: Color,
    alpha: Float,
    lift: Float,
) {
    Box(
        modifier =
            Modifier
                .fillMaxWidth(fraction)
                .height(13.dp)
                .graphicsLayer {
                    this.alpha = alpha
                    translationY = lift * 6.dp.toPx()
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
    alpha: Float,
    lift: Float,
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
                    this.alpha = alpha
                    translationY = lift * 6.dp.toPx()
                }.clip(RoundedCornerShape(radius))
                .background(color),
    )
}
