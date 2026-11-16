package dev.keycode.app.ui.screens

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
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
 * 只用一个 `rememberInfiniteTransition` 驱动全部占位块（alpha 呼吸）与三个跳动圆点，
 * 不触发列表测量、不挂 WebView，因此进入会话的第一帧就有内容感，而不是空屏跳变。
 */
@Composable
fun ChatPreloadSkeleton(modifier: Modifier = Modifier) {
    val palette = LocalKeyCodePalette.current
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

    Column(
        modifier =
            modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // 用户气泡（右）
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            PreloadPill(width = 164.dp, height = 38.dp, radius = 18.dp, color = palette.accentSoft, alpha = breathe)
        }

        // 助手正文 + 工具卡片（左）
        Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
            PreloadLine(fraction = 0.90f, color = palette.groupedCard, alpha = breathe)
            PreloadLine(fraction = 0.76f, color = palette.groupedCard, alpha = breathe)
            PreloadLine(fraction = 0.52f, color = palette.groupedCard, alpha = breathe * 0.9f)
            PreloadPill(
                width = Dp.Unspecified,
                height = 54.dp,
                radius = 14.dp,
                color = palette.groupedCard,
                alpha = breathe * 0.85f,
            )
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            PreloadPill(width = 112.dp, height = 34.dp, radius = 16.dp, color = palette.accentSoft, alpha = breathe)
        }

        Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
            PreloadLine(fraction = 0.84f, color = palette.groupedCard, alpha = breathe)
            PreloadLine(fraction = 0.61f, color = palette.groupedCard, alpha = breathe)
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
                            .graphicsLayer { alpha = dotAlpha }
                            .clip(CircleShape)
                            .background(palette.secondaryText),
                )
            }
            Text(
                text = "正在载入对话",
                style = MaterialTheme.typography.labelSmall,
                color = palette.secondaryText,
            )
        }
    }
}

@Composable
private fun PreloadLine(
    fraction: Float,
    color: Color,
    alpha: Float,
) {
    Box(
        modifier =
            Modifier
                .fillMaxWidth(fraction)
                .height(13.dp)
                .graphicsLayer { this.alpha = alpha }
                .clip(RoundedCornerShape(7.dp))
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
                .graphicsLayer { this.alpha = alpha }
                .clip(RoundedCornerShape(radius))
                .background(color),
    )
}
