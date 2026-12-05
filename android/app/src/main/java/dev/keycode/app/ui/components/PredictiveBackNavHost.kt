package dev.keycode.app.ui.components

import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.currentBackStackEntryAsState
import dev.keycode.app.ui.theme.LocalMotionScheduler
import dev.keycode.app.ui.theme.MotionPriority
import dev.keycode.app.ui.theme.MotionTokens
import kotlinx.coroutines.CancellationException

@Composable
fun PredictiveBackNavHost(
    navController: NavHostController,
    startDestination: String,
    builder: NavGraphBuilder.() -> Unit,
) {
    val scheduler = LocalMotionScheduler.current
    val backProgress = remember { Animatable(0f) }
    var backEdge by remember { mutableIntStateOf(BackEventCompat.EDGE_LEFT) }
    var committedPredictiveBack by remember { mutableStateOf(false) }
    var hasRenderedFirstEntry by remember { mutableStateOf(false) }
    // 预分配阶梯圆角，避免预测返回手势期间 120Hz 每帧分配对象，同时消除首帧突然切出 28dp 大圆角的生硬跳变
    val backClipShapes = remember {
        arrayOf(
            RoundedCornerShape(8.dp),
            RoundedCornerShape(16.dp),
            RoundedCornerShape(22.dp),
            RoundedCornerShape(28.dp),
        )
    }
    val currentEntry by navController.currentBackStackEntryAsState()
    val canPop = currentEntry?.destination?.route != "home" && navController.previousBackStackEntry != null

    LaunchedEffect(currentEntry?.id) {
        if (!hasRenderedFirstEntry) {
            hasRenderedFirstEntry = true
            return@LaunchedEffect
        }
        // 页面转场期间同步拉高 120Hz 帧率预算并降级重度玻璃折射，保证零掉帧
        GlassMotion.reduced.value = true
        val lease = scheduler.beginMotion(MotionPriority.CRITICAL)
        try {
            if (committedPredictiveBack) {
                // 预测返回提交后平滑展开归位，替代 snapTo(0f) 的一帧硬弹跳闪
                committedPredictiveBack = false
                backProgress.animateTo(0f, animationSpec = MotionTokens.PageDepthSpring)
            } else {
                backProgress.snapTo(0f)
                kotlinx.coroutines.delay(280)
            }
        } finally {
            lease.close()
            GlassMotion.reduced.value = false
        }
    }

    PredictiveBackHandler(enabled = canPop) { progressFlow ->
        GlassMotion.gestureActive.value = true
        val lease = scheduler.beginMotion(MotionPriority.CRITICAL)
        try {
            progressFlow.collect { event ->
                backEdge = event.swipeEdge
                backProgress.snapTo(event.progress)
            }
            committedPredictiveBack = true
            navController.popBackStack()
        } catch (e: CancellationException) {
            committedPredictiveBack = false
            backProgress.animateTo(0f, animationSpec = MotionTokens.BackSpring)
            throw e
        } finally {
            lease.close()
            GlassMotion.gestureActive.value = false
        }
    }

    Box(
        modifier = Modifier.graphicsLayer {
            val raw = backProgress.value
            val progress = FastOutSlowInEasing.transform(raw)
            val direction = if (backEdge == BackEventCompat.EDGE_LEFT) 1f else -1f
            scaleX = 1f - 0.09f * progress
            scaleY = 1f - 0.09f * progress
            translationX = direction * 24.dp.toPx() * progress
            alpha = 1f - 0.10f * progress
            if (raw > 0.008f) {
                val idx = ((progress * backClipShapes.size).toInt()).coerceIn(0, backClipShapes.lastIndex)
                shape = backClipShapes[idx]
                clip = true
            } else {
                clip = false
            }
        },
    ) {
        NavHost(
            navController = navController,
            startDestination = startDestination,
            enterTransition = {
                slideInHorizontally(
                    initialOffsetX = { (it * 0.18f).toInt() },
                    animationSpec = MotionTokens.PageSlideSpring,
                ) + scaleIn(
                    initialScale = 0.985f,
                    animationSpec = MotionTokens.PageDepthSpring,
                ) + fadeIn(tween(190, easing = LinearOutSlowInEasing))
            },
            exitTransition = {
                slideOutHorizontally(
                    targetOffsetX = { -(it * 0.07f).toInt() },
                    animationSpec = MotionTokens.PageSlideSpring,
                ) + scaleOut(
                    targetScale = 0.965f,
                    animationSpec = MotionTokens.PageDepthSpring,
                ) + fadeOut(tween(140, easing = FastOutLinearInEasing))
            },
            popEnterTransition = {
                slideInHorizontally(
                    initialOffsetX = { -(it * 0.07f).toInt() },
                    animationSpec = MotionTokens.PageSlideSpring,
                ) + scaleIn(
                    initialScale = 0.965f,
                    animationSpec = MotionTokens.PageDepthSpring,
                ) + fadeIn(tween(190, easing = LinearOutSlowInEasing))
            },
            popExitTransition = {
                slideOutHorizontally(
                    targetOffsetX = { (it * 0.18f).toInt() },
                    animationSpec = MotionTokens.PageSlideSpring,
                ) + scaleOut(
                    targetScale = 0.985f,
                    animationSpec = MotionTokens.PageDepthSpring,
                ) + fadeOut(tween(140, easing = FastOutLinearInEasing))
            },
            builder = builder,
        )
    }
}
