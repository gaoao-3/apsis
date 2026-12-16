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
 * 主路由宿主（无预测性返回整屏裁剪开销）：
 * - 使用原生干脆返回 + 轻量 GPU 进出场过渡；
 * - 转场期间短暂拉高帧率预算并降级重度玻璃折射，保证切页流畅。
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
        GlassMotion.reduced.value = true
        val lease = scheduler.beginMotion(MotionPriority.CRITICAL)
        try {
            kotlinx.coroutines.delay(360)
        } finally {
            lease.close()
            GlassMotion.reduced.value = false
        }
    }

    NavHost(
        navController = navController,
        startDestination = startDestination,
        enterTransition = {
            slideInHorizontally(
                initialOffsetX = { (it * 0.14f).toInt() },
                animationSpec = MotionTokens.ColorOsPageSlideSpring,
            ) + scaleIn(
                initialScale = 0.98f,
                animationSpec = MotionTokens.ColorOsPageDepthSpring,
            ) + fadeIn(tween(210, easing = MotionTokens.ColorOsLuminousEasing))
        },
        exitTransition = {
            slideOutHorizontally(
                targetOffsetX = { -(it * 0.06f).toInt() },
                animationSpec = MotionTokens.ColorOsPageSlideSpring,
            ) + scaleOut(
                targetScale = 0.97f,
                animationSpec = MotionTokens.ColorOsPageDepthSpring,
            ) + fadeOut(tween(165, easing = MotionTokens.ColorOsExitEasing))
        },
        popEnterTransition = {
            slideInHorizontally(
                initialOffsetX = { -(it * 0.06f).toInt() },
                animationSpec = MotionTokens.ColorOsPageSlideSpring,
            ) + scaleIn(
                initialScale = 0.97f,
                animationSpec = MotionTokens.ColorOsPageDepthSpring,
            ) + fadeIn(tween(210, easing = MotionTokens.ColorOsLuminousEasing))
        },
        popExitTransition = {
            slideOutHorizontally(
                targetOffsetX = { (it * 0.14f).toInt() },
                animationSpec = MotionTokens.ColorOsPageSlideSpring,
            ) + scaleOut(
                targetScale = 0.98f,
                animationSpec = MotionTokens.ColorOsPageDepthSpring,
            ) + fadeOut(tween(160, easing = MotionTokens.ColorOsExitEasing))
        },
        builder = builder,
    )
}
