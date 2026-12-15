package dev.keycode.app.ui.components

import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.currentBackStackEntryAsState
import dev.keycode.app.ui.theme.ColorOsPredictivePhysics
import dev.keycode.app.ui.theme.KeyCodeMotionScheduler
import dev.keycode.app.ui.theme.LocalMotionScheduler
import dev.keycode.app.ui.theme.MotionPriority
import dev.keycode.app.ui.theme.MotionTokens
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow

/**
 * ColorOS 17 极光流体预测返回状态控制器：
 * - 全程仅写入 [Animatable] 与轻量原生字段，仅在 GPU `graphicsLayer` / `drawBehind` 阶段读取，120Hz 零重组；
 * - 支持左右边缘方向、`touchY` 指尖纵向跟手漂移、连续圆角生长、轻微 3D 景深倾角与无缝动量回弹。
 */
@Stable
class ColorOsPredictiveBackState {
    val progress = Animatable(0f)

    @Volatile
    var fromLeftEdge: Boolean = true
        internal set

    @Volatile
    var touchDeltaYFraction: Float = 0f
        internal set

    @Volatile
    var committed: Boolean = false
        internal set

    suspend fun handleGesture(
        progressFlow: Flow<BackEventCompat>,
        viewportHeightPx: Float,
        scheduler: KeyCodeMotionScheduler,
        resetAfterCommit: Boolean = true,
        onCommit: suspend () -> Unit,
    ) {
        GlassMotion.gestureActive.value = true
        val lease = scheduler.beginMotion(MotionPriority.CRITICAL)
        var startTouchY = Float.NaN
        try {
            progressFlow.collect { event ->
                if (startTouchY.isNaN()) {
                    startTouchY = event.touchY
                }
                fromLeftEdge = event.swipeEdge != BackEventCompat.EDGE_RIGHT
                touchDeltaYFraction = if (viewportHeightPx > 1f) {
                    ((event.touchY - startTouchY) / viewportHeightPx).coerceIn(-0.45f, 0.45f)
                } else {
                    0f
                }
                progress.snapTo(event.progress)
            }
            committed = true
            onCommit()
            if (resetAfterCommit) {
                progress.animateTo(0f, animationSpec = MotionTokens.ColorOsPageDepthSpring)
                touchDeltaYFraction = 0f
                committed = false
            }
        } catch (e: CancellationException) {
            committed = false
            progress.animateTo(0f, animationSpec = MotionTokens.ColorOsFluidBackSpring)
            touchDeltaYFraction = 0f
            throw e
        } finally {
            lease.close()
            GlassMotion.gestureActive.value = false
        }
    }
}

@Composable
fun rememberColorOsPredictiveBackState(): ColorOsPredictiveBackState =
    remember { ColorOsPredictiveBackState() }

/**
 * 将 ColorOS 17 极光流体预测返回变换直接绑定到 GPU `graphicsLayer`：
 * - 19 档预分配圆角（0dp..36dp，步进 2dp），零每帧对象分配，消除旧版阶梯圆角跳变；
 * - 同步应用非对称缩放、水平顺势位移、`touchY` 柔和浮移、±2.2° 玻璃景深倾角与动态悬浮阴影。
 */
fun Modifier.colorOsPredictiveCardLayer(
    state: ColorOsPredictiveBackState,
): Modifier = composed {
    val cornerShapes = remember {
        Array(19) { idx ->
            RoundedCornerShape((idx * ColorOsPredictivePhysics.CORNER_STEP_DP).dp)
        }
    }
    this.graphicsLayer {
        val raw = state.progress.value
        val t = ColorOsPredictivePhysics.evaluate(
            rawProgress = raw,
            fromLeftEdge = state.fromLeftEdge,
            touchDeltaYFraction = state.touchDeltaYFraction,
            viewportWidthPx = size.width,
            viewportHeightPx = size.height,
        )
        scaleX = t.scale
        scaleY = t.scale
        translationX = t.translationX
        translationY = t.translationY
        rotationY = t.rotationY
        cameraDistance = 16f * density
        alpha = t.contentAlpha
        if (raw > 0.004f) {
            val idx = ColorOsPredictivePhysics.resolveCornerShapeIndex(t.cornerRadiusDp, cornerShapes.size)
            shape = cornerShapes[idx]
            clip = true
            shadowElevation = t.shadowElevationDp.dp.toPx()
        } else {
            clip = false
            shadowElevation = 0f
        }
    }
}

/** 底层景深压暗幕：在预测返回把前景页面轻轻揭起时，为底层留出高级的景深暗角过渡（零重组）。 */
fun Modifier.colorOsPredictiveBackdropScrim(
    state: ColorOsPredictiveBackState,
): Modifier = this.drawBehind {
    val raw = state.progress.value
    if (raw > 0.004f) {
        val t = ColorOsPredictivePhysics.evaluate(
            rawProgress = raw,
            fromLeftEdge = state.fromLeftEdge,
            touchDeltaYFraction = state.touchDeltaYFraction,
            viewportWidthPx = size.width,
            viewportHeightPx = size.height,
        )
        if (t.scrimAlpha > 0.002f) {
            drawRect(Color.Black.copy(alpha = t.scrimAlpha))
        }
    }
}

/**
 * 通用 ColorOS 17 预测返回容器（适合会话返回主页、设置二级页返回等非 NavHost 内嵌场景）。
 */
@Composable
fun ColorOsPredictiveBackContainer(
    enabled: Boolean,
    onBackCommit: () -> Unit,
    modifier: Modifier = Modifier,
    state: ColorOsPredictiveBackState = rememberColorOsPredictiveBackState(),
    content: @Composable () -> Unit,
) {
    val scheduler = LocalMotionScheduler.current
    val density = LocalDensity.current
    val viewportHeightPx = with(density) { LocalConfiguration.current.screenHeightDp.dp.toPx() }

    PredictiveBackHandler(enabled = enabled) { progressFlow ->
        state.handleGesture(
            progressFlow = progressFlow,
            viewportHeightPx = viewportHeightPx,
            scheduler = scheduler,
            resetAfterCommit = true,
            onCommit = { onBackCommit() },
        )
    }

    Box(
        modifier = modifier
            .colorOsPredictiveBackdropScrim(state)
            .colorOsPredictiveCardLayer(state),
    ) {
        content()
    }
}

@Composable
fun PredictiveBackNavHost(
    navController: NavHostController,
    startDestination: String,
    builder: NavGraphBuilder.() -> Unit,
) {
    val scheduler = LocalMotionScheduler.current
    val predictiveState = rememberColorOsPredictiveBackState()
    val density = LocalDensity.current
    val viewportHeightPx = with(density) { LocalConfiguration.current.screenHeightDp.dp.toPx() }
    var hasRenderedFirstEntry by remember { mutableStateOf(false) }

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
            if (predictiveState.committed) {
                // 预测返回提交后以极光景深弹簧无缝展开归位，消除硬跳闪帧
                predictiveState.committed = false
                predictiveState.progress.animateTo(0f, animationSpec = MotionTokens.ColorOsPageDepthSpring)
                predictiveState.touchDeltaYFraction = 0f
            } else {
                predictiveState.progress.snapTo(0f)
                predictiveState.touchDeltaYFraction = 0f
                kotlinx.coroutines.delay(280)
            }
        } finally {
            lease.close()
            GlassMotion.reduced.value = false
        }
    }

    PredictiveBackHandler(enabled = canPop) { progressFlow ->
        predictiveState.handleGesture(
            progressFlow = progressFlow,
            viewportHeightPx = viewportHeightPx,
            scheduler = scheduler,
            resetAfterCommit = false,
            onCommit = { navController.popBackStack() },
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .colorOsPredictiveBackdropScrim(predictiveState),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .colorOsPredictiveCardLayer(predictiveState),
        ) {
            NavHost(
                navController = navController,
                startDestination = startDestination,
                enterTransition = {
                    slideInHorizontally(
                        initialOffsetX = { (it * 0.24f).toInt() },
                        animationSpec = MotionTokens.ColorOsPageSlideSpring,
                    ) + scaleIn(
                        initialScale = 0.955f,
                        animationSpec = MotionTokens.ColorOsPageDepthSpring,
                    ) + fadeIn(tween(210, easing = MotionTokens.ColorOsLuminousEasing))
                },
                exitTransition = {
                    slideOutHorizontally(
                        targetOffsetX = { -(it * 0.09f).toInt() },
                        animationSpec = MotionTokens.ColorOsPageSlideSpring,
                    ) + scaleOut(
                        targetScale = 0.935f,
                        animationSpec = MotionTokens.ColorOsPageDepthSpring,
                    ) + fadeOut(tween(170, easing = MotionTokens.ColorOsExitEasing))
                },
                popEnterTransition = {
                    slideInHorizontally(
                        initialOffsetX = { -(it * 0.09f).toInt() },
                        animationSpec = MotionTokens.ColorOsPageSlideSpring,
                    ) + scaleIn(
                        initialScale = 0.935f,
                        animationSpec = MotionTokens.ColorOsPageDepthSpring,
                    ) + fadeIn(tween(220, easing = MotionTokens.ColorOsLuminousEasing))
                },
                popExitTransition = {
                    slideOutHorizontally(
                        targetOffsetX = { (it * 0.26f).toInt() },
                        animationSpec = MotionTokens.ColorOsPageSlideSpring,
                    ) + scaleOut(
                        targetScale = 0.95f,
                        animationSpec = MotionTokens.ColorOsPageDepthSpring,
                    ) + fadeOut(tween(155, easing = MotionTokens.ColorOsExitEasing))
                },
                builder = builder,
            )
        }
    }
}
