package dev.keycode.app.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 「进行中」呼吸指示器。
 *
 * 替代 indeterminate `CircularProgressIndicator`：那个转圈在 12～14dp 的尺寸下
 * 看起来像一根静止的弯弧，反而让人以为卡住了。
 *
 * 画法：外圈光晕从 0.55 放大到 1.0 并淡出 + 内点轻微呼吸，同一 1600ms 周期，
 * 读起来是「在动」，但比转圈安静，不会跟正文抢注意力。
 */
@Composable
fun RunningPulse(
    color: Color,
    modifier: Modifier = Modifier,
    size: Dp = 14.dp,
) {
    val transition = rememberInfiniteTransition(label = "running-pulse")
    val haloScale by transition.animateFloat(
        initialValue = 0.5f,
        targetValue = 1f,
        animationSpec =
            infiniteRepeatable(
                animation = tween(durationMillis = 1600, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Restart,
            ),
        label = "running-pulse-halo",
    )
    val haloAlpha by transition.animateFloat(
        initialValue = 0.32f,
        targetValue = 0f,
        animationSpec =
            infiniteRepeatable(
                animation = tween(durationMillis = 1600, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Restart,
            ),
        label = "running-pulse-halo-alpha",
    )
    val coreAlpha by transition.animateFloat(
        initialValue = 0.55f,
        targetValue = 1f,
        animationSpec =
            infiniteRepeatable(
                animation = tween(durationMillis = 1600, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse,
            ),
        label = "running-pulse-core",
    )

    Box(modifier = modifier.size(size), contentAlignment = Alignment.Center) {
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = haloScale
                        scaleY = haloScale
                        alpha = haloAlpha
                    }.clip(CircleShape)
                    .background(color),
        )
        Box(
            modifier =
                Modifier
                    .size(size * 0.55f)
                    .graphicsLayer { alpha = coreAlpha }
                    .clip(CircleShape)
                    .background(color),
        )
    }
}
