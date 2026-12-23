package dev.keycode.app.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.unit.dp
import dev.keycode.app.R
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val LaunchBloomEasing = CubicBezierEasing(0.22f, 0.68f, 0.24f, 1.00f)
private val LaunchSheenEasing = CubicBezierEasing(0.28f, 0.08f, 0.24f, 1.00f)

/**
 * 冷启动期间决定是否继续停留原生 Splash 画面：
 * 在 DataStore 偏好与激活主题包首次载入完成前保持 Splash，防止已配对用户首帧闪现配对页或主题切换重建卡顿；
 * 达到 [maxWaitMs] 后无条件放行作为安全兜底。
 */
internal fun shouldKeepSplashOnScreen(
    preferencesLoaded: Boolean,
    themePackReady: Boolean = true,
    elapsedMs: Long,
    maxWaitMs: Long = 550L,
): Boolean = (!preferencesLoaded || !themePackReady) && elapsedMs < maxWaitMs

/**
 * 进程首次冷启动时的景深启航与对角棱镜微光横扫容器：
 * - 外层始终铺满与原生 Splash 一致的昼夜底色，杜绝退场淡出时透出黑色窗口空底；
 * - 动效期间临时降阶 AGSL 透镜/鲜艳度着色器，确保首帧锁稳 120Hz，收尾后自动恢复；
 * - 仅在 [animateColdLaunch] 为 true 且 [ready] 变为 true 时触发一次。
 */
@Composable
fun ApsisLaunchRevealContainer(
    ready: Boolean,
    animateColdLaunch: Boolean,
    onColdLaunchConsumed: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val shouldAnimate = remember { animateColdLaunch }
    val contentProgress = remember { Animatable(if (shouldAnimate) 0f else 1f) }
    val sheenProgress = remember { Animatable(0f) }
    var showSheen by remember { mutableStateOf(shouldAnimate) }
    var didStart by remember { mutableStateOf(false) }

    DisposableEffect(shouldAnimate) {
        if (shouldAnimate) {
            GlassMotion.reduced.value = true
        }
        onDispose {
            if (shouldAnimate) {
                GlassMotion.reduced.value = false
            }
        }
    }

    LaunchedEffect(ready) {
        if (!ready || !shouldAnimate || didStart) return@LaunchedEffect
        didStart = true
        onColdLaunchConsumed()
        GlassMotion.reduced.value = true
        try {
            launch {
                contentProgress.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(
                        durationMillis = 420,
                        easing = LaunchBloomEasing,
                    ),
                )
            }
            delay(110L)
            sheenProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = 460,
                    easing = LaunchSheenEasing,
                ),
            )
            showSheen = false
        } finally {
            GlassMotion.reduced.value = false
        }
    }

    val translateYOffsetPx = with(LocalDensity.current) { 10.dp.toPx() }
    val splashBg = colorResource(R.color.apsis_splash_bg)

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(splashBg),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val p = contentProgress.value
                    val scale = 0.968f + 0.032f * p
                    scaleX = scale
                    scaleY = scale
                    translationY = (1f - p) * translateYOffsetPx
                    alpha = (0.38f + 0.62f * p).coerceIn(0f, 1f)
                },
        ) {
            content()
        }

        if (showSheen && didStart) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val p = sheenProgress.value
                val w = size.width
                val h = size.height
                val bandW = w * 0.44f
                val travel = w + h * 0.55f + bandW
                val centerX = -bandW * 0.5f + p * travel
                val skew = h * 0.28f
                val fadeAlpha = (1f - (p * 1.15f - 0.15f).coerceIn(0f, 1f)) *
                    (p * 4.5f).coerceIn(0f, 1f)

                val beamPath = Path().apply {
                    moveTo(centerX - bandW * 0.5f, 0f)
                    lineTo(centerX + bandW * 0.5f, 0f)
                    lineTo(centerX + bandW * 0.5f - skew, h)
                    lineTo(centerX - bandW * 0.5f - skew, h)
                    close()
                }
                drawPath(
                    path = beamPath,
                    brush = Brush.linearGradient(
                        colorStops = arrayOf(
                            0.0f to Color.Transparent,
                            0.30f to Color(0xFF38BDF8).copy(alpha = 0.11f * fadeAlpha),
                            0.52f to Color.White.copy(alpha = 0.18f * fadeAlpha),
                            0.74f to Color(0xFF818CF8).copy(alpha = 0.10f * fadeAlpha),
                            1.0f to Color.Transparent,
                        ),
                        start = Offset(centerX - bandW * 0.5f, h * 0.2f),
                        end = Offset(centerX + bandW * 0.5f, h * 0.5f),
                    ),
                )
            }
        }
    }
}
