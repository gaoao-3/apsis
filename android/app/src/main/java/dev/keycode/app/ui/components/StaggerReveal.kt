package dev.keycode.app.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp

/**
 * 一次性错峰显影。
 *
 * 只在「刚刚换了分组 / 刚刚展开」这种明确时机用（见 HomeScreen 的 expandBurst）：
 * 卡片按索引依次淡入 + 8dp 上浮，读起来像内容铺开。
 *
 * 刻意**不**绑在列表滚动上——懒加载列表如果在滚动入屏时也做延迟，
 * 快速滑动会变成内容追着手指跳出来，反而更廉价。
 *
 * @param key 变化时重播；传 null 表示不动画（直接可见）
 * @param delayMs 该条目的延迟，通常 = index × 26ms（建议封顶 6 条）
 */
@Composable
fun rememberRevealProgress(
    key: Any?,
    delayMs: Int,
): Float {
    val progress = remember(key, delayMs) { Animatable(if (delayMs <= 0) 1f else 0f) }
    LaunchedEffect(key, delayMs) {
        if (delayMs > 0) {
            progress.animateTo(
                targetValue = 1f,
                animationSpec =
                    tween(
                        durationMillis = 220,
                        delayMillis = delayMs,
                        easing = FastOutSlowInEasing,
                    ),
            )
        }
    }
    return progress.value
}

fun Modifier.revealProgress(
    progress: Float,
    riseDp: Int = 8,
): Modifier =
    this.graphicsLayer {
        alpha = progress
        translationY = (1f - progress) * riseDp.dp.toPx()
    }
