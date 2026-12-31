package dev.keycode.app.ui.components

import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.currentBackStackEntryAsState
import dev.keycode.app.ui.theme.LocalMotionScheduler
import dev.keycode.app.ui.theme.MotionPriority
import dev.keycode.app.ui.theme.MotionTokens

/**
 * 主路由宿主（支持 Android 14+ 系统级可跟手预测性返回）：
 * - 依赖 Navigation Compose 原生可跟手 Seekable Transition，全 GPU 滑移 + 景深微缩，无整屏离屏重绘开销；
 * - 转场期间通过引用计数 [GlassMotion.beginGesture] / [GlassMotion.endGesture] 短暂降级重度玻璃折射并拉高 120Hz 预算。
 */
@Composable
fun PredictiveBackNavHost(
    navController: NavHostController,
    startDestination: String,
    builder: NavGraphBuilder.() -> Unit,
) {
    val scheduler = LocalMotionScheduler.current
    var hasRenderedFirstEntry by remember { mutableStateOf(false) }

    val currentEntry by navController.currentBackStackEntryAsState()

    LaunchedEffect(currentEntry?.id) {
        if (!hasRenderedFirstEntry) {
            hasRenderedFirstEntry = true
            return@LaunchedEffect
        }
        GlassMotion.beginGesture()
        val lease = scheduler.beginMotion(MotionPriority.CRITICAL)
        try {
            kotlinx.coroutines.delay(340)
        } finally {
            lease.close()
            GlassMotion.endGesture()
        }
    }

    NavHost(
        navController = navController,
        startDestination = startDestination,
        enterTransition = {
            slideInHorizontally(
                initialOffsetX = { (it * 0.16f).toInt() },
                animationSpec = MotionTokens.ColorOsPageSlideSpring,
            ) + scaleIn(
                initialScale = 0.975f,
                animationSpec = MotionTokens.ColorOsPageDepthSpring,
            ) + fadeIn(tween(210, easing = MotionTokens.ColorOsLuminousEasing))
        },
        exitTransition = {
            slideOutHorizontally(
                targetOffsetX = { -(it * 0.08f).toInt() },
                animationSpec = MotionTokens.ColorOsPageSlideSpring,
            ) + scaleOut(
                targetScale = 0.96f,
                animationSpec = MotionTokens.ColorOsPageDepthSpring,
            ) + fadeOut(tween(165, easing = MotionTokens.ColorOsExitEasing))
        },
        popEnterTransition = {
            slideInHorizontally(
                initialOffsetX = { -(it * 0.09f).toInt() },
                animationSpec = MotionTokens.ColorOsPageSlideSpring,
            ) + scaleIn(
                initialScale = 0.95f,
                animationSpec = MotionTokens.ColorOsPageDepthSpring,
            ) + fadeIn(tween(210, easing = MotionTokens.ColorOsLuminousEasing))
        },
        popExitTransition = {
            slideOutHorizontally(
                targetOffsetX = { (it * 0.24f).toInt() },
                animationSpec = MotionTokens.ColorOsPageSlideSpring,
            ) + scaleOut(
                targetScale = 0.93f,
                animationSpec = MotionTokens.ColorOsPageDepthSpring,
            ) + fadeOut(tween(165, easing = MotionTokens.ColorOsExitEasing))
        },
        builder = builder,
    )
}
