package dev.keycode.app.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 控制隐藏区域（如已关闭的抽屉、被会话遮挡的主页）暂停无限循环动画，
 * 避免不可见的呼吸点持续触发 60Hz Choreographer 重绘。
 */
val LocalRunningAnimationsActive = compositionLocalOf { true }

/**
 * 「进行中」呼吸指示器（单节点 Draw 阶段直绘，0 重组、0 离屏图层）。
 *
 * 外圈柔和扩散并淡出 + 内核轻微呼吸，同一 1600ms 周期，
 * 读起来明确「在运行」，同时比转圈更沉静，且在列表多行并发运行时几乎零开销。
 */
@Composable
fun RunningPulse(
    color: Color,
    modifier: Modifier = Modifier,
    size: Dp = 14.dp,
) {
    if (!LocalRunningAnimationsActive.current) {
        Spacer(
            modifier = modifier
                .size(size)
                .drawBehind {
                    val maxRadius = this.size.minDimension * 0.5f
                    drawCircle(
                        color = color,
                        radius = maxRadius * 0.54f,
                        alpha = 0.82f,
                    )
                },
        )
        return
    }
    val transition = rememberInfiniteTransition(label = "running-pulse")
    val haloScaleState = transition.animateFloat(
        initialValue = 0.48f,
        targetValue = 1f,
        animationSpec =
            infiniteRepeatable(
                animation = tween(durationMillis = 1600, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Restart,
            ),
        label = "running-pulse-halo",
    )
    val haloAlphaState = transition.animateFloat(
        initialValue = 0.34f,
        targetValue = 0f,
        animationSpec =
            infiniteRepeatable(
                animation = tween(durationMillis = 1600, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Restart,
            ),
        label = "running-pulse-halo-alpha",
    )
    val coreAlphaState = transition.animateFloat(
        initialValue = 0.58f,
        targetValue = 1f,
        animationSpec =
            infiniteRepeatable(
                animation = tween(durationMillis = 1600, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse,
            ),
        label = "running-pulse-core",
    )

    Spacer(
        modifier = modifier
            .size(size)
            .drawBehind {
                val maxRadius = this.size.minDimension * 0.5f
                val haloA = haloAlphaState.value
                if (haloA > 0.005f) {
                    drawCircle(
                        color = color,
                        radius = maxRadius * haloScaleState.value,
                        alpha = haloA,
                    )
                }
                drawCircle(
                    color = color,
                    radius = maxRadius * 0.54f,
                    alpha = coreAlphaState.value,
                )
            },
    )
}
