package dev.keycode.app.ui.screens

import androidx.compose.animation.core.FastOutSlowInEasing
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import dev.keycode.app.ui.components.LocalRunningAnimationsActive
import dev.keycode.app.ui.theme.LocalKeyCodePalette

/**
 * 主页首屏骨架。
 *
 * 启动那一刻 `threads` 和 `projects` 都还是空的，如果直接渲染空状态，
 * 会先闪一下「还没有项目和会话」再跳成真实列表。这里用和会话骨架同一套
 * 呼吸节奏先把版式占住，数据一到再淡出。
 *
 * 颜色同样遵循会话骨架的教训：用前景色叠低透明度，不要用 groupedCard
 * （深色主题里它和背景几乎同色，骨架会「隐形」）。
 */
@Composable
fun HomePreloadSkeleton(modifier: Modifier = Modifier) {
    val palette = LocalKeyCodePalette.current
    val active = LocalRunningAnimationsActive.current
    val breatheState = if (active) {
        val transition = rememberInfiniteTransition(label = "home-preload")
        transition.animateFloat(
            initialValue = 0.35f,
            targetValue = 0.80f,
            animationSpec =
                infiniteRepeatable(
                    animation = tween(durationMillis = 820, easing = FastOutSlowInEasing),
                    repeatMode = RepeatMode.Reverse,
                ),
            label = "home-preload-breathe",
        )
    } else {
        null
    }

    fun bar(
        width: Modifier,
        height: Int,
        color: Color,
        weight: Float,
    ): Modifier =
        width
            .height(height.dp)
            .graphicsLayer { alpha = (breatheState?.value ?: 0.58f) * weight }
            .clip(RoundedCornerShape(height / 2))
            .background(color)

    Column(
        modifier =
            modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        repeat(2) { group ->
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                // 项目标题行：chevron + 名称 + 路径 + 右侧按钮
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier =
                            Modifier
                                .size(14.dp)
                                .graphicsLayer { alpha = (breatheState?.value ?: 0.58f) * 0.25f }
                                .clip(RoundedCornerShape(4.dp))
                                .background(palette.foreground),
                    )
                    Box(modifier = Modifier.width(8.dp))
                    Box(modifier = bar(Modifier.width(96.dp), 14, palette.foreground, 0.30f))
                    Box(modifier = Modifier.width(10.dp))
                    Box(modifier = bar(Modifier.width(150.dp), 10, palette.foreground, 0.18f))
                }
                Box(modifier = bar(Modifier.fillMaxWidth(0.34f), 10, palette.foreground, 0.16f))

                // 会话卡片
                Column(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .graphicsLayer { alpha = (breatheState?.value ?: 0.58f) * 0.9f }
                            .clip(RoundedCornerShape(12.dp))
                            .background(palette.foreground.copy(alpha = 0.06f))
                            .padding(13.dp),
                    verticalArrangement = Arrangement.spacedBy(9.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier =
                                Modifier
                                    .size(7.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(palette.accent.copy(alpha = 0.7f)),
                        )
                        Box(modifier = Modifier.width(8.dp))
                        Box(modifier = bar(Modifier.width(if (group == 0) 128.dp else 176.dp), 13, palette.foreground, 0.32f))
                    }
                    Box(modifier = bar(Modifier.fillMaxWidth(), 11, palette.foreground, 0.20f))
                    Box(modifier = bar(Modifier.fillMaxWidth(0.72f), 11, palette.foreground, 0.20f))
                    Box(modifier = bar(Modifier.width(120.dp), 9, palette.foreground, 0.14f))
                }
            }
        }
    }
}
