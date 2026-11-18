package dev.keycode.app.ui.components

import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.currentBackStackEntryAsState
import dev.keycode.app.ui.theme.MotionTokens
import kotlinx.coroutines.CancellationException

@Composable
fun PredictiveBackNavHost(
    navController: NavHostController,
    startDestination: String,
    builder: NavGraphBuilder.() -> Unit,
) {
    val backProgress = remember { Animatable(0f) }
    var backEdge by remember { mutableIntStateOf(BackEventCompat.EDGE_LEFT) }
    val currentEntry by navController.currentBackStackEntryAsState()
    val canPop = currentEntry?.destination?.route != "home" && navController.previousBackStackEntry != null

    LaunchedEffect(currentEntry?.id) {
        backProgress.snapTo(0f)
        // Glass effects step down for the duration of the transition only.
        GlassMotion.reduced.value = true
        try {
            kotlinx.coroutines.delay(320)
        } finally {
            GlassMotion.reduced.value = false
        }
    }

    PredictiveBackHandler(enabled = canPop) { progressFlow ->
        GlassMotion.gestureActive.value = true
        try {
            progressFlow.collect { event ->
                backEdge = event.swipeEdge
                backProgress.snapTo(event.progress)
            }
            navController.popBackStack()
        } catch (e: CancellationException) {
            backProgress.animateTo(0f, animationSpec = MotionTokens.BackSpring)
            throw e
        } finally {
            GlassMotion.gestureActive.value = false
        }
    }

    Box(
        modifier = Modifier.graphicsLayer {
            val raw = backProgress.value
            val progress = FastOutSlowInEasing.transform(raw)
            val direction = if (backEdge == BackEventCompat.EDGE_LEFT) 1f else -1f
            scaleX = 1f - 0.10f * progress
            scaleY = 1f - 0.10f * progress
            translationX = direction * 28.dp.toPx() * progress
            alpha = 1f - 0.12f * progress
            shape = RoundedCornerShape(26.dp * progress)
            clip = raw > 0.001f
        },
    ) {
        NavHost(
            navController = navController,
            startDestination = startDestination,
            enterTransition = {
                slideInHorizontally(
                    initialOffsetX = { (it * 0.22f).toInt() },
                    animationSpec = spring(stiffness = 500f, dampingRatio = 0.82f),
                ) + fadeIn(tween(200, easing = LinearOutSlowInEasing))
            },
            exitTransition = {
                slideOutHorizontally(
                    targetOffsetX = { -(it * 0.10f).toInt() },
                    animationSpec = spring(stiffness = 500f, dampingRatio = 0.82f),
                ) + fadeOut(tween(160, easing = FastOutLinearInEasing))
            },
            popEnterTransition = {
                slideInHorizontally(
                    initialOffsetX = { -(it * 0.10f).toInt() },
                    animationSpec = spring(stiffness = 500f, dampingRatio = 0.82f),
                ) + fadeIn(tween(200, easing = LinearOutSlowInEasing))
            },
            popExitTransition = {
                slideOutHorizontally(
                    targetOffsetX = { (it * 0.22f).toInt() },
                    animationSpec = spring(stiffness = 500f, dampingRatio = 0.82f),
                ) + fadeOut(tween(160, easing = FastOutLinearInEasing))
            },
            builder = builder,
        )
    }
}
