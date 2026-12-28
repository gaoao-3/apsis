package dev.keycode.app.ui.components

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.keycode.app.ui.theme.KeyCodeMotionScheduler
import dev.keycode.app.ui.theme.LocalActiveThemePack
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import dev.keycode.app.ui.theme.LocalMotionScheduler
import dev.keycode.app.ui.theme.MotionFidelity
import dev.keycode.app.ui.theme.ThemePackAtmosphereKind
import dev.keycode.app.ui.theme.ThemePackEnvironmentLevel
import dev.keycode.app.ui.theme.ThemePackManifest
import dev.keycode.app.ui.theme.matchThemePackEasterEgg
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

/**
 * 进程内共享的「子主题互动环境控制器」：
 * - 汇总 2.5D 陀螺仪倾角（仅由 GPU graphicsLayer 与 Canvas 读取，零重组开销）
 * - 承接触控风场 / 点击波纹、AI 思考态加速、发消息关键词彩蛋、以及扒栏挂件连戳互动。
 */
@Stable
class ThemePackEnvironmentController {
    var gyroX by mutableFloatStateOf(0f)
        internal set
    var gyroY by mutableFloatStateOf(0f)
        internal set

    var isAiThinking by mutableStateOf(false)
        private set

    var burstSeq by mutableLongStateOf(0L)
        private set
    var lastBurstEffect by mutableStateOf("BURST")
        private set
    var lastBurstOrigin by mutableStateOf<Offset?>(null)
        private set

    var companionSpeech by mutableStateOf<String?>(null)
        private set
    var companionSpeechSeq by mutableLongStateOf(0L)
        private set
    var companionHopSeq by mutableLongStateOf(0L)
        private set

    // 仅由 Canvas / graphicsLayer 渲染阶段高频读写，零 Compose 重组
    internal var touchActive: Boolean = false
    internal var touchPos: Offset = Offset.Zero
    internal var touchVelX: Float = 0f
    internal var touchVelY: Float = 0f
    internal var pendingRipple: Offset? = null

    // 气泡随动波纹传播状态（dp 物理单位，跨 DPI 一致；仅在 graphicsLayer / drawWithContent 读取）
    internal var rippleWaveOrigin: Offset = Offset.Zero
    var rippleWaveSeq by mutableLongStateOf(0L)
        private set
    var rippleWaveRadiusDp by mutableFloatStateOf(0f)
        internal set
    var rippleWaveEnvelope by mutableFloatStateOf(0f)
        internal set

    // 列表滚动二阶阻尼弹簧弹性随动（dp 物理单位，松手自然微过冲回弹后归零）
    var scrollElasticDp by mutableFloatStateOf(0f)
        internal set
    internal var scrollElasticVelDp: Float = 0f
    internal var lastDynamicsStepNanos: Long = 0L
    internal var foregroundTapOverlayActive: Boolean = false

    private var quoteCursor = 0
    private var comboCount = 0
    private var lastPokeAtMs = 0L

    fun updateAiThinking(thinking: Boolean) {
        isAiThinking = thinking
    }

    fun triggerRipple(pos: Offset) {
        pendingRipple = pos
        rippleWaveOrigin = pos
        rippleWaveRadiusDp = 0f
        rippleWaveEnvelope = 1f
        rippleWaveSeq += 1L
    }

    fun feedScrollImpulse(deltaPx: Float, density: Float = 3f) {
        if (!deltaPx.isFinite() || abs(deltaPx) < 0.25f) return
        val d = density.coerceAtLeast(1f)
        val deltaDp = deltaPx / d
        // 柔和注入弹簧位移与初速度，制造跟手弹性与松手微过冲回弹
        val nextPos = (scrollElasticDp * 0.72f + deltaDp * 0.36f).coerceIn(-12.5f, 12.5f)
        scrollElasticDp = nextPos
        scrollElasticVelDp = (scrollElasticVelDp * 0.56f + deltaDp * 4.4f).coerceIn(-115f, 115f)
    }

    internal fun stepInteractiveDynamics(step: Float, nowNanos: Long = System.nanoTime()) {
        lastDynamicsStepNanos = nowNanos
        val dtSec = (step / 60f).coerceIn(0.002f, 0.05f)
        if (rippleWaveEnvelope > 0.008f) {
            // 540 dp/s 舒缓扩散至 320 dp，确保点空白处稳定扫过邻近 2~3 条气泡
            rippleWaveRadiusDp += 540f * dtSec
            rippleWaveEnvelope = (rippleWaveEnvelope * 0.946.pow(step.toDouble()).toFloat())
                .let { if (it < 0.012f || rippleWaveRadiusDp > 320f) 0f else it }
            if (rippleWaveEnvelope == 0f) {
                rippleWaveRadiusDp = 0f
            }
        }
        if (abs(scrollElasticDp) > 0.03f || abs(scrollElasticVelDp) > 0.25f) {
            // 二阶欠阻尼弹簧（ζ ≈ 0.62）：松手柔韧回弹约 10% 轻过冲，~260ms 干脆收束归零
            val stiffness = 220f
            val damping = 18.5f
            val acc = -stiffness * scrollElasticDp - damping * scrollElasticVelDp
            val nextVel = (scrollElasticVelDp + acc * dtSec).coerceIn(-140f, 140f)
            val nextPos = (scrollElasticDp + nextVel * dtSec).coerceIn(-14f, 14f)
            if (abs(nextPos) < 0.045f && abs(nextVel) < 0.45f) {
                scrollElasticDp = 0f
                scrollElasticVelDp = 0f
            } else {
                scrollElasticDp = nextPos
                scrollElasticVelDp = nextVel
            }
        }
    }

    fun triggerBurst(
        effect: String = "BURST",
        origin: Offset? = null,
        speech: String? = null,
    ) {
        lastBurstEffect = effect
        lastBurstOrigin = origin
        burstSeq += 1L
        if (!speech.isNullOrBlank()) {
            showCompanionSpeech(speech)
        }
    }

    fun showCompanionSpeech(text: String) {
        companionSpeech = text
        companionSpeechSeq += 1L
    }

    fun clearCompanionSpeech(expectedSeq: Long) {
        if (companionSpeechSeq == expectedSeq) {
            companionSpeech = null
        }
    }

    /**
     * 轻戳底栏扒栏挂件：单次弹出轮换台词并 Q 弹跳动；3.2 秒内连戳 5 次触发隐藏彩蛋爆发！
     * 返回 true 表示触发了 5 连戳隐藏彩蛋。
     */
    fun pokeCompanion(
        quotes: List<String>,
        comboQuote: String,
    ): Boolean {
        val now = System.currentTimeMillis()
        comboCount = if (now - lastPokeAtMs <= 3200L) comboCount + 1 else 1
        lastPokeAtMs = now
        companionHopSeq += 1L

        return if (comboCount >= 5) {
            comboCount = 0
            triggerBurst(effect = "COMBO", speech = comboQuote)
            true
        } else {
            val pick = if (quotes.isNotEmpty()) quotes[quoteCursor++ % quotes.size] else "✨"
            showCompanionSpeech(pick)
            triggerBurst(effect = "POKE")
            false
        }
    }

    /**
     * 用户发送消息时调用：命中主题包或内置关键词彩蛋时绽放彩蛋雨与台词，否则触发一次轻柔涟漪。
     */
    fun onUserMessageSent(text: String, manifest: ThemePackManifest?) {
        val match = matchThemePackEasterEgg(text, manifest)
        if (match != null) {
            companionHopSeq += 1L
            triggerBurst(
                effect = match.effect,
                speech = match.quote.ifBlank { null },
            )
        } else {
            triggerBurst(effect = "SEND")
        }
    }

    /**
     * AI 回合完成时调用：挂件开心小跳并释放一次柔和光点。
     */
    fun onAiTurnFinished() {
        companionHopSeq += 1L
        triggerBurst(effect = "DONE")
    }
}

val LocalThemePackEnvironment = compositionLocalOf<ThemePackEnvironmentController?> { null }
val LocalThemeEnvironmentLevel = compositionLocalOf { ThemePackEnvironmentLevel.GENTLE }

/**
 * 生命周期安全的 2.5D 陀螺仪视差宿主：
 * 仅在应用处于前台 RESUMED 且用户启用了视差时注册重力传感器，退后台/息屏瞬间自动注销，零后台耗电。
 */
@Composable
fun ThemePackGyroSensorHost(
    controller: ThemePackEnvironmentController,
    enabled: Boolean,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var isResumed by remember(lifecycleOwner) {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> isResumed = true
                Lifecycle.Event.ON_PAUSE -> isResumed = false
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    DisposableEffect(context, controller, enabled, isResumed) {
        if (!enabled || !isResumed) {
            controller.gyroX = 0f
            controller.gyroY = 0f
            return@DisposableEffect onDispose {}
        }
        val sm = context.applicationContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val sensor = sm?.getDefaultSensor(Sensor.TYPE_GRAVITY)
            ?: sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        if (sm == null || sensor == null) {
            return@DisposableEffect onDispose {}
        }

        var smoothX = if (controller.gyroX.isFinite()) controller.gyroX else 0f
        var smoothY = if (controller.gyroY.isFinite()) controller.gyroY else 0f
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val ax = event.values.getOrNull(0) ?: return
                val ay = event.values.getOrNull(1) ?: return
                if (!ax.isFinite() || !ay.isFinite()) return
                // 高优转场/拥塞期间暂停陀螺仪状态写入，避免全屏气泡因微小传感器抖动重复重绘
                if (KeyCodeMotionScheduler.Global.currentFidelity == MotionFidelity.PERFORMANCE) return
                // 正常竖屏握持倾角约 30~40°（ay ≈ 5.5 m/s²），以此为中心归一化至 [-1, 1]
                val normX = (ax / 4.2f).coerceIn(-1f, 1f)
                val normY = ((ay - 5.4f) / 4.2f).coerceIn(-1f, 1f)
                smoothX += (normX - smoothX) * 0.14f
                smoothY += (normY - smoothY) * 0.14f
                // 死区滤波：手机静止时的微抖不触发 Compose 状态写入与气泡高光重绘
                if (abs(smoothX - controller.gyroX) >= 0.004f) {
                    controller.gyroX = smoothX
                }
                if (abs(smoothY - controller.gyroY) >= 0.004f) {
                    controller.gyroY = smoothY
                }
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        sm.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI)
        onDispose {
            sm.unregisterListener(listener)
        }
    }

    // 挂件气泡 2.6 秒自动淡出
    LaunchedEffect(controller.companionSpeechSeq) {
        val seq = controller.companionSpeechSeq
        if (seq > 0L && controller.companionSpeech != null) {
            delay(2600L)
            controller.clearCompanionSpeech(seq)
        }
    }
}

/**
 * 透明透传触控风场修饰符：
 * 在 PointerEventPass.Initial 窥探指尖位置与滑动速度，**绝不调用 consume()**，
 * 确保列表滚动、消息选中、长按与按钮点击 100% 原生不受干扰。
 */
fun Modifier.themePackEnvironmentTouchPassThrough(
    controller: ThemePackEnvironmentController?,
): Modifier {
    if (controller == null) return this
    return this.pointerInput(controller) {
        awaitPointerEventScope {
            var activePointerId: PointerId? = null
            var lastPos: Offset? = null
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val tracked = activePointerId?.let { id -> event.changes.firstOrNull { it.id == id && it.pressed } }
                val change = tracked ?: event.changes.firstOrNull { it.pressed }
                if (change == null) {
                    controller.touchActive = false
                    activePointerId = null
                    lastPos = null
                    continue
                }
                val pos = change.position
                val prev = if (change.id == activePointerId) lastPos else null
                activePointerId = change.id
                if (prev == null) {
                    controller.touchActive = true
                    controller.touchPos = pos
                    controller.touchVelX = 0f
                    controller.touchVelY = 0f
                    if (tracked == null) controller.triggerRipple(pos)
                } else {
                    controller.touchActive = true
                    controller.touchPos = pos
                    controller.touchVelX = ((pos.x - prev.x) * 0.35f).coerceIn(-24f, 24f)
                    controller.touchVelY = ((pos.y - prev.y) * 0.35f).coerceIn(-24f, 24f)
                }
                lastPos = pos
            }
        }
    }
}

private class EnvParticle(
    var x: Float = 0f,
    var y: Float = 0f,
    var vx: Float = 0f,
    var vy: Float = 0f,
    var size: Float = 4f,
    var rot: Float = 0f,
    var vrot: Float = 0f,
    var phase: Float = 0f,
    var alpha: Float = 0.6f,
    var burstExtra: Boolean = false,
)

private class EnvRipple(
    var x: Float = 0f,
    var y: Float = 0f,
    var radius: Float = 0f,
    var maxRadius: Float = 132f,
    var alpha: Float = 0f,
    var initAlpha: Float = 0.38f,
)

private class EnvSparkle(
    var x: Float = 0f,
    var y: Float = 0f,
    var maxRadius: Float = 11f,
    var delaySec: Float = 0f,
    var elapsedSec: Float = 0f,
    var durationSec: Float = 0.85f,
    var rotDeg: Float = 0f,
    var alpha: Float = 0f,
    var active: Boolean = false,
)

private class EnvMeteor(
    var x: Float = 0f,
    var y: Float = 0f,
    var vx: Float = -12f,
    var vy: Float = 6f,
    var life: Float = 0f,
)

/**
 * 120Hz 零模糊原生 Compose Canvas 互动环境粒子层：
 * - 预分配固定对象池，帧循环内零 GC 分配；
 * - 退后台自动停帧；
 * - 联动当前主题包的昼/夜氛围类型（含纯净系统风 `LUMINOUS_RIPPLE` 净光涟漪与延迟四芒星）、
 *   无壁纸/极简主题同样支持轻互动、2.5D 陀螺仪视差、触控风场、AI 思考态加速与关键词彩蛋绽放。
 */
@Composable
fun ThemePackEnvironmentOverlay(
    modifier: Modifier = Modifier,
    fallbackAtmosphere: ThemePackAtmosphereKind = ThemePackAtmosphereKind.LUMINOUS_RIPPLE,
) {
    val active = LocalActiveThemePack.current
    val controller = LocalThemePackEnvironment.current ?: return
    val globalLevel = LocalThemeEnvironmentLevel.current
    val level = active?.effectiveEnvironmentLevel ?: globalLevel
    val kind = active?.effectiveAtmosphere ?: fallbackAtmosphere
    if (level == ThemePackEnvironmentLevel.OFF || kind == ThemePackAtmosphereKind.NONE) return

    val palette = LocalKeyCodePalette.current
    val isDark = active?.isDark ?: (palette.canvas.luminance() < 0.18f)
    val motionScheduler = LocalMotionScheduler.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var isResumed by remember(lifecycleOwner) {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> isResumed = true
                Lifecycle.Event.ON_PAUSE -> isResumed = false
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val baseParticleColor = remember(active, kind, isDark, palette.accent) {
        active?.pack?.manifest?.environment?.tintArgbFor(isDark)?.let(::Color) ?: when (kind) {
            ThemePackAtmosphereKind.LUMINOUS_RIPPLE -> if (isDark) Color(0xFF9AE6DF) else Color(0xFF5FA8B8)
            ThemePackAtmosphereKind.SAKURA -> Color(0xFFEA869B)
            ThemePackAtmosphereKind.GOLD_DUST -> Color(0xFFD6AC63)
            ThemePackAtmosphereKind.RAIN -> if (isDark) Color(0xFF90D8D6) else Color(0xFF6A94A8)
            ThemePackAtmosphereKind.FIREFLIES -> Color(0xFFF6C667)
            ThemePackAtmosphereKind.STARFIELD -> if (isDark) Color(0xFFEBC86C) else Color(0xFF8B7DF5)
            ThemePackAtmosphereKind.SPIRIT_ORBS -> Color(0xFF76DEC2)
            ThemePackAtmosphereKind.NONE -> palette.accent
        }
    }

    val density = LocalDensity.current.density
    val particles = remember { ArrayList<EnvParticle>(96) }
    val ripples = remember { ArrayList<EnvRipple>(14) }
    val sparkles = remember { ArrayList<EnvSparkle>(20) }
    val meteors = remember { ArrayList<EnvMeteor>(6) }
    val stageSize = remember { FloatArray(2) }
    val starPath = remember { Path() }
    val rippleStroke = remember(density) { Stroke(width = 2.0f * density) }
    val echoRippleStroke = remember(density) { Stroke(width = 1.0f * density) }
    var frameTick by remember { mutableIntStateOf(0) }
    var handledBurstSeq by remember { mutableLongStateOf(controller.burstSeq) }

    fun resetParticle(p: EnvParticle, w: Float, h: Float, randomY: Boolean, burst: Boolean = false) {
        val sw = w.coerceAtLeast(360f)
        val sh = h.coerceAtLeast(640f)
        p.burstExtra = burst
        p.phase = Random.nextFloat() * (PI.toFloat() * 2f)
        when (kind) {
            ThemePackAtmosphereKind.LUMINOUS_RIPPLE -> {
                // 净光涟漪：平时仅留极稀疏的慢呼吸微星芒点缀中下与边角（按 density 缩放，高 DPI 依然清晰柔美）
                p.x = sw * (0.10f + Random.nextFloat() * 0.80f)
                p.y = sh * (0.24f + Random.nextFloat() * 0.62f)
                p.vx = (Random.nextFloat() - 0.5f) * 0.14f * density
                p.vy = -(0.05f + Random.nextFloat() * 0.11f) * density
                p.size = (3.8f + Random.nextFloat() * 3.8f) * density
                p.rot = Random.nextFloat() * 45f
                p.vrot = (Random.nextFloat() - 0.5f) * 0.35f
                p.alpha = 0.34f + Random.nextFloat() * 0.32f
            }
            ThemePackAtmosphereKind.RAIN -> {
                p.x = Random.nextFloat() * (sw + 140f) - 40f
                p.y = if (randomY) Random.nextFloat() * sh else -Random.nextFloat() * 60f - 16f
                p.vx = -2.2f
                p.vy = 14f + Random.nextFloat() * 9f
                p.size = 18f + Random.nextFloat() * 18f
                p.alpha = 0.22f + Random.nextFloat() * 0.28f
            }
            ThemePackAtmosphereKind.FIREFLIES, ThemePackAtmosphereKind.SPIRIT_ORBS -> {
                p.x = Random.nextFloat() * sw
                p.y = if (randomY) Random.nextFloat() * sh else sh + Random.nextFloat() * 40f
                p.vx = (Random.nextFloat() - 0.5f) * 0.9f
                p.vy = -(0.55f + Random.nextFloat() * 1.05f)
                p.size = 3.2f + Random.nextFloat() * 4.5f
                p.alpha = 0.45f + Random.nextFloat() * 0.42f
            }
            ThemePackAtmosphereKind.STARFIELD -> {
                p.x = Random.nextFloat() * sw
                p.y = Random.nextFloat() * sh
                p.vx = (Random.nextFloat() - 0.5f) * 0.24f
                p.vy = (Random.nextFloat() - 0.5f) * 0.24f
                p.size = 2.4f + Random.nextFloat() * 3.8f
                p.alpha = 0.35f + Random.nextFloat() * 0.55f
            }
            ThemePackAtmosphereKind.SAKURA, ThemePackAtmosphereKind.GOLD_DUST, ThemePackAtmosphereKind.NONE -> {
                p.x = Random.nextFloat() * (sw + 80f) - 40f
                p.y = if (randomY) Random.nextFloat() * sh else -Random.nextFloat() * 60f - 18f
                p.vx = 0.6f + Random.nextFloat() * 1.1f
                p.vy = 1.0f + Random.nextFloat() * 1.5f
                p.size = if (kind == ThemePackAtmosphereKind.SAKURA) 6.5f + Random.nextFloat() * 6.5f else 3.2f + Random.nextFloat() * 4.2f
                p.rot = Random.nextFloat() * 360f
                p.vrot = (Random.nextFloat() - 0.5f) * 2.4f
                p.alpha = if (kind == ThemePackAtmosphereKind.SAKURA) 0.48f + Random.nextFloat() * 0.34f else 0.32f + Random.nextFloat() * 0.34f
            }
        }
    }

    fun ensurePool(w: Float, h: Float) {
        val baseCount = when (kind) {
            ThemePackAtmosphereKind.LUMINOUS_RIPPLE -> 5
            ThemePackAtmosphereKind.RAIN -> 36
            ThemePackAtmosphereKind.STARFIELD -> 34
            ThemePackAtmosphereKind.SAKURA -> 22
            ThemePackAtmosphereKind.GOLD_DUST -> 22
            ThemePackAtmosphereKind.FIREFLIES -> 20
            ThemePackAtmosphereKind.SPIRIT_ORBS -> 22
            ThemePackAtmosphereKind.NONE -> 0
        }
        val minCount = if (kind == ThemePackAtmosphereKind.LUMINOUS_RIPPLE) 3 else 8
        val target = (baseCount * level.densityScale).toInt().coerceIn(minCount, 56)
        val nonBurst = particles.count { !it.burstExtra }
        if (nonBurst != target) {
            particles.clear()
            repeat(target) {
                particles.add(EnvParticle().also { resetParticle(it, w, h, randomY = true) })
            }
        }
    }

    fun spawnRipple(pos: Offset, maxR: Float, alpha: Float) {
        val reuse = ripples.firstOrNull { it.alpha <= 0.01f } ?: if (ripples.size < 14) {
            EnvRipple().also { ripples.add(it) }
        } else {
            ripples.first()
        }
        reuse.x = pos.x
        reuse.y = pos.y
        reuse.radius = 8f * density
        reuse.maxRadius = maxR
        reuse.alpha = alpha
        reuse.initAlpha = alpha.coerceAtLeast(0.05f)
    }

    fun spawnTapSparkles(pos: Offset, count: Int, spreadPx: Float) {
        repeat(count) { idx ->
            val sp = sparkles.firstOrNull { !it.active } ?: if (sparkles.size < 20) {
                EnvSparkle().also { sparkles.add(it) }
            } else {
                sparkles.first()
            }
            val angle = (2f * PI.toFloat() * idx / count.coerceAtLeast(1)) + Random.nextFloat() * 1.15f
            val dist = spreadPx * (0.30f + Random.nextFloat() * 0.70f)
            sp.x = pos.x + cos(angle) * dist
            sp.y = pos.y + sin(angle) * dist
            sp.maxRadius = (5.8f + Random.nextFloat() * 5.4f) * density
            sp.delaySec = 0.05f + idx * 0.065f + Random.nextFloat() * 0.05f
            sp.elapsedSec = 0f
            sp.durationSec = 0.78f + Random.nextFloat() * 0.36f
            sp.rotDeg = Random.nextFloat() * 45f
            sp.alpha = 0f
            sp.active = true
        }
    }

    fun spawnMeteor(w: Float, h: Float) {
        val reuse = meteors.firstOrNull { it.life <= 0f } ?: if (meteors.size < 6) {
            EnvMeteor().also { meteors.add(it) }
        } else {
            meteors.first()
        }
        reuse.x = w * (0.35f + Random.nextFloat() * 0.65f)
        reuse.y = h * (0.04f + Random.nextFloat() * 0.28f)
        reuse.vx = -(15f + Random.nextFloat() * 9f)
        reuse.vy = 8f + Random.nextFloat() * 5f
        reuse.life = 1f
    }

    fun spawnBurstWave(effect: String, origin: Offset?, w: Float, h: Float) {
        val cx = origin?.x ?: (w * 0.52f)
        val cy = origin?.y ?: (h * 0.62f)
        val isBig = effect == "COMBO" || effect == "CELEBRATE" || effect == "METEOR"
        val pos = Offset(cx, cy)
        if (!controller.foregroundTapOverlayActive) {
            spawnRipple(pos, maxR = (if (isBig) 118f else 82f) * density, alpha = if (isBig) 0.58f else 0.42f)
            spawnTapSparkles(pos, count = if (isBig) 6 else 3, spreadPx = (if (isBig) 88f else 56f) * density)
        }
        if (effect == "METEOR" || kind == ThemePackAtmosphereKind.STARFIELD) {
            repeat(if (isBig) 3 else 1) { spawnMeteor(w, h) }
        }
        val burstCount = when {
            kind == ThemePackAtmosphereKind.LUMINOUS_RIPPLE && !isBig -> 3
            effect == "COMBO" || effect == "CELEBRATE" -> 22
            effect == "SEND" || effect == "DONE" -> 8
            else -> 12
        }
        repeat(burstCount) { idx ->
            if (particles.size < 88) {
                val p = EnvParticle().also { resetParticle(it, w, h, randomY = false, burst = true) }
                val angle = (2f * PI.toFloat() * idx / burstCount) + Random.nextFloat() * 0.45f
                val speed = (if (isBig) 4.2f else 2.8f) + Random.nextFloat() * 3.4f
                p.x = cx
                p.y = cy
                p.vx = cos(angle) * speed
                p.vy = sin(angle) * speed - 2.0f
                p.alpha = 0.85f
                particles.add(p)
            }
        }
    }

    LaunchedEffect(kind, level, isResumed, motionScheduler) {
        if (!isResumed) return@LaunchedEffect
        particles.clear()
        var lastNanos = 0L
        while (true) {
            withFrameNanos { now ->
                val minIntervalNs = motionScheduler.recommendedAmbientFrameIntervalNs()
                val hasActiveInteractive = (!controller.foregroundTapOverlayActive && controller.pendingRipple != null) ||
                    controller.burstSeq != handledBurstSeq ||
                    controller.touchActive ||
                    controller.rippleWaveEnvelope > 0.008f ||
                    abs(controller.scrollElasticDp) > 0.03f ||
                    abs(controller.scrollElasticVelDp) > 0.25f ||
                    ripples.any { it.alpha > 0.01f } ||
                    sparkles.any { it.active }
                if (!hasActiveInteractive && lastNanos != 0L && (now - lastNanos) < minIntervalNs) {
                    motionScheduler.recordAmbientFrameSkipped()
                    return@withFrameNanos
                }
                val dtSec = if (lastNanos == 0L) 1f / 60f else ((now - lastNanos) / 1_000_000_000f).coerceIn(0.004f, 0.08f)
                lastNanos = now
                val step = dtSec * 60f
                val w = stageSize[0]
                val h = stageSize[1]
                controller.stepInteractiveDynamics(step, now)
                if (w > 1f && h > 1f) {
                    ensurePool(w, h)

                    // 若前景触控反馈层未挂载，则由背景层兜底绘制点击波纹与延迟四芒星
                    if (!controller.foregroundTapOverlayActive) {
                        controller.pendingRipple?.let { rp ->
                            controller.pendingRipple = null
                            val maxR = (if (kind == ThemePackAtmosphereKind.LUMINOUS_RIPPLE) 88f else 72f) * density
                            val initA = if (kind == ThemePackAtmosphereKind.LUMINOUS_RIPPLE) 0.48f else 0.38f
                            spawnRipple(rp, maxR = maxR, alpha = initA)
                            spawnTapSparkles(
                                pos = rp,
                                count = if (level == ThemePackEnvironmentLevel.VIVID) 4 else 3,
                                spreadPx = (if (kind == ThemePackAtmosphereKind.LUMINOUS_RIPPLE) 64f else 48f) * density,
                            )
                        }
                    }

                    // 消费彩蛋/发送/连戳爆发信号
                    if (controller.burstSeq != handledBurstSeq) {
                        handledBurstSeq = controller.burstSeq
                        spawnBurstWave(controller.lastBurstEffect, controller.lastBurstOrigin, w, h)
                    }

                    val speedMul = if (controller.isAiThinking) 1.75f else 1.0f
                    val gx = controller.gyroX * 0.45f
                    val gy = controller.gyroY * 0.25f

                    val dragFirefly = 0.985.pow(step.toDouble()).toFloat()
                    val dragPetal = 0.988.pow(step.toDouble()).toFloat()
                    val dragRipple = 0.942.pow(step.toDouble()).toFloat()
                    val dragTouch = 0.84.pow(step.toDouble()).toFloat()

                    var i = particles.size - 1
                    while (i >= 0) {
                        val p = particles[i]
                        // 指尖风场轻吹
                        if (controller.touchActive) {
                            val dx = p.x - controller.touchPos.x
                            val dy = p.y - controller.touchPos.y
                            val dist = hypot(dx, dy)
                            if (dist in 2f..190f) {
                                val force = (1f - dist / 190f) * 0.85f * step
                                p.vx += (controller.touchVelX * 0.08f + (dx / dist) * 0.38f) * force
                                p.vy += (controller.touchVelY * 0.08f + (dy / dist) * 0.38f) * force
                            }
                        }

                        when (kind) {
                            ThemePackAtmosphereKind.LUMINOUS_RIPPLE -> {
                                p.phase += 0.022f * speedMul * step
                                p.rot += p.vrot * step
                                p.x += (p.vx + gx * 0.28f) * step
                                p.y += (p.vy + gy * 0.22f) * step
                                p.vx *= dragFirefly
                                if (p.burstExtra) {
                                    p.alpha -= 0.018f * step
                                    if (p.alpha <= 0.02f) particles.removeAt(i)
                                } else {
                                    if (p.x < -16f) p.x = w + 12f
                                    if (p.x > w + 16f) p.x = -12f
                                    if (p.y < h * 0.14f) p.y = h * 0.88f
                                }
                            }
                            ThemePackAtmosphereKind.RAIN -> {
                                p.x += (p.vx + gx * 1.4f) * speedMul * step
                                p.y += p.vy * speedMul * step
                                if (p.y > h + 24f) {
                                    if (p.burstExtra) {
                                        particles.removeAt(i)
                                    } else {
                                        if (Random.nextFloat() < 0.08f) {
                                            spawnRipple(Offset(p.x, h - 24f - Random.nextFloat() * 48f), maxR = 38f, alpha = 0.22f)
                                        }
                                        resetParticle(p, w, h, randomY = false)
                                    }
                                }
                            }
                            ThemePackAtmosphereKind.FIREFLIES, ThemePackAtmosphereKind.SPIRIT_ORBS -> {
                                p.phase += 0.045f * speedMul * step
                                p.x += (p.vx + sin(p.phase) * 0.45f + gx) * speedMul * step
                                p.y += (p.vy + gy * 0.5f) * speedMul * step
                                p.vx *= dragFirefly
                                if (p.burstExtra) {
                                    p.alpha -= 0.012f * step
                                    if (p.alpha <= 0.02f) particles.removeAt(i)
                                } else if (p.y < -30f || p.x < -40f || p.x > w + 40f) {
                                    resetParticle(p, w, h, randomY = false)
                                }
                            }
                            ThemePackAtmosphereKind.STARFIELD -> {
                                p.phase += 0.05f * speedMul * step
                                p.x += (p.vx + gx * 0.4f) * speedMul * step
                                p.y += (p.vy + gy * 0.4f) * speedMul * step
                                if (p.burstExtra) {
                                    p.alpha -= 0.014f * step
                                    if (p.alpha <= 0.02f) particles.removeAt(i)
                                } else {
                                    if (p.x < -10f) p.x = w + 8f
                                    if (p.x > w + 10f) p.x = -8f
                                    if (p.y < -10f) p.y = h + 8f
                                    if (p.y > h + 10f) p.y = -8f
                                }
                            }
                            else -> {
                                p.phase += 0.035f * speedMul * step
                                p.rot += p.vrot * speedMul * step
                                p.x += (p.vx + sin(p.phase) * 0.65f + gx * 1.1f) * speedMul * step
                                p.y += (p.vy + gy * 0.4f) * speedMul * step
                                p.vx = p.vx * dragPetal + 0.014f * step
                                p.vy = p.vy * dragPetal + 0.022f * step
                                if (p.burstExtra) {
                                    p.alpha -= 0.011f * step
                                    if (p.alpha <= 0.02f || p.y > h + 40f) particles.removeAt(i)
                                } else if (p.y > h + 32f || p.x > w + 48f || p.x < -48f) {
                                    resetParticle(p, w, h, randomY = false)
                                }
                            }
                        }
                        i--
                    }

                    // 星轨模式偶发流星
                    if (kind == ThemePackAtmosphereKind.STARFIELD) {
                        val chance = if (controller.isAiThinking) 0.024f else 0.006f
                        if (Random.nextFloat() < chance * step) {
                            spawnMeteor(w, h)
                        }
                    }
                    for (m in meteors) {
                        if (m.life > 0f) {
                            m.x += m.vx * step
                            m.y += m.vy * step
                            m.life = (m.life - 0.028f * step).coerceAtLeast(0f)
                        }
                    }

                    for (rp in ripples) {
                        if (rp.alpha > 0.01f) {
                            val progress = (rp.radius / rp.maxRadius.coerceAtLeast(1f)).coerceIn(0f, 1f)
                            // 按 density 缩放 Ease-out 扩散速度（跨 DPI 体感一致）
                            rp.radius += (2.8f * density * (1.18f - progress * 0.62f)) * step
                            rp.alpha *= dragRipple
                            if (rp.radius >= rp.maxRadius || rp.alpha <= 0.012f) rp.alpha = 0f
                        }
                    }

                    for (sp in sparkles) {
                        if (!sp.active) continue
                        sp.elapsedSec += dtSec
                        val localT = sp.elapsedSec - sp.delaySec
                        if (localT < 0f) {
                            sp.alpha = 0f
                        } else if (localT >= sp.durationSec) {
                            sp.active = false
                            sp.alpha = 0f
                        } else {
                            val u = (localT / sp.durationSec).coerceIn(0f, 1f)
                            val curve = sin(u * PI.toFloat())
                            sp.alpha = (curve * curve).coerceIn(0f, 1f)
                            sp.rotDeg += 14f * dtSec
                        }
                    }

                    controller.touchVelX *= dragTouch
                    controller.touchVelY *= dragTouch
                    frameTick += 1
                }
            }
        }
    }

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { sz ->
                stageSize[0] = sz.width.toFloat()
                stageSize[1] = sz.height.toFloat()
            },
    ) {
        // 读取 frameTick 触发每帧重绘（仅在 Canvas DrawScope 内，不触发外部重组）
        val tick = frameTick
        if (tick < 0) return@Canvas

        val thinkingBoost = if (controller.isAiThinking) 1.18f else 1.0f
        val levelSoftener = if (level == ThemePackEnvironmentLevel.GENTLE) 0.72f else 0.90f
        val cw = size.width.coerceAtLeast(1f)
        val ch = size.height.coerceAtLeast(1f)

        for (i in 0 until particles.size) {
            val p = particles[i]
            // 中央正文阅读区柔化粒子透明度，边缘与彩蛋爆发保持灵动，避免亮斑干扰无底卡文字阅读
            val inReadingBand = !p.burstExtra &&
                p.x in (cw * 0.10f)..(cw * 0.90f) &&
                p.y in (ch * 0.15f)..(ch * 0.82f)
            val readingAttenuation = if (inReadingBand) 0.48f else 1.0f
            val a = (p.alpha * thinkingBoost * levelSoftener * readingAttenuation).coerceIn(0f, 0.82f)
            when (kind) {
                ThemePackAtmosphereKind.LUMINOUS_RIPPLE -> {
                    // 极克制的慢呼吸四芒星微光（仅在波峰柔和浮现，平时近乎隐身）
                    val breath = (0.5f + 0.5f * sin(p.phase)).let { it * it * it }
                    if (breath > 0.08f) {
                        val r = p.size * (0.65f + 0.55f * breath)
                        val starA = (a * breath * 0.92f).coerceIn(0f, 0.78f)
                        drawCircle(
                            color = Color.White.copy(alpha = starA * 0.30f),
                            radius = r * 1.9f,
                            center = Offset(p.x, p.y),
                        )
                        rotate(degrees = p.rot, pivot = Offset(p.x, p.y)) {
                            drawFourPointStar(
                                path = starPath,
                                center = Offset(p.x, p.y),
                                radius = r,
                                color = if (isDark) Color(0xFFF6FFFD).copy(alpha = starA) else Color.White.copy(alpha = starA),
                            )
                        }
                    }
                }
                ThemePackAtmosphereKind.RAIN -> {
                    drawLine(
                        color = baseParticleColor.copy(alpha = a),
                        start = Offset(p.x, p.y),
                        end = Offset(p.x + p.vx * 2.2f, p.y + p.size),
                        strokeWidth = 2.0f,
                        cap = StrokeCap.Round,
                    )
                }
                ThemePackAtmosphereKind.FIREFLIES, ThemePackAtmosphereKind.SPIRIT_ORBS -> {
                    val pulse = 0.45f + 0.55f * (0.5f + 0.5f * sin(p.phase))
                    val r = p.size * (if (controller.isAiThinking) 1.2f else 1f)
                    drawCircle(
                        color = baseParticleColor.copy(alpha = a * pulse * 0.28f),
                        radius = r * 2.4f,
                        center = Offset(p.x, p.y),
                    )
                    drawCircle(
                        color = baseParticleColor.copy(alpha = (a * pulse).coerceIn(0f, 0.95f)),
                        radius = r * 0.92f,
                        center = Offset(p.x, p.y),
                    )
                    drawCircle(
                        color = Color.White.copy(alpha = (a * pulse * 0.72f).coerceIn(0f, 0.9f)),
                        radius = r * 0.36f,
                        center = Offset(p.x, p.y),
                    )
                }
                ThemePackAtmosphereKind.STARFIELD -> {
                    val twinkle = 0.32f + 0.68f * (0.5f + 0.5f * sin(p.phase))
                    val r = p.size * (0.85f + 0.3f * twinkle)
                    drawFourPointStar(
                        path = starPath,
                        center = Offset(p.x, p.y),
                        radius = r,
                        color = baseParticleColor.copy(alpha = (a * twinkle).coerceIn(0f, 0.92f)),
                    )
                }
                ThemePackAtmosphereKind.SAKURA -> {
                    rotate(degrees = p.rot, pivot = Offset(p.x, p.y)) {
                        drawOval(
                            color = baseParticleColor.copy(alpha = a),
                            topLeft = Offset(p.x - p.size, p.y - p.size * 0.56f),
                            size = Size(p.size * 2f, p.size * 1.12f),
                        )
                        drawOval(
                            color = Color.White.copy(alpha = a * 0.35f),
                            topLeft = Offset(p.x - p.size * 0.55f, p.y - p.size * 0.28f),
                            size = Size(p.size * 1.1f, p.size * 0.52f),
                        )
                    }
                }
                ThemePackAtmosphereKind.GOLD_DUST, ThemePackAtmosphereKind.NONE -> {
                    val glimmer = 0.55f + 0.45f * (0.5f + 0.5f * sin(p.phase))
                    rotate(degrees = p.rot, pivot = Offset(p.x, p.y)) {
                        drawRect(
                            color = baseParticleColor.copy(alpha = (a * glimmer).coerceIn(0f, 0.85f)),
                            topLeft = Offset(p.x - p.size * 0.5f, p.y - p.size * 0.5f),
                            size = Size(p.size, p.size),
                        )
                    }
                }
            }
        }

        // 绘制流星拖尾
        for (i in 0 until meteors.size) {
            val m = meteors[i]
            if (m.life <= 0.01f) continue
            val tail = Offset(m.x - m.vx * 8f, m.y - m.vy * 8f)
            drawLine(
                brush = Brush.linearGradient(
                    colors = listOf(
                        baseParticleColor.copy(alpha = m.life * 0.92f),
                        baseParticleColor.copy(alpha = 0f),
                    ),
                    start = Offset(m.x, m.y),
                    end = tail,
                ),
                start = Offset(m.x, m.y),
                end = tail,
                strokeWidth = 3.2f,
                cap = StrokeCap.Round,
            )
            drawCircle(
                color = Color.White.copy(alpha = m.life * 0.9f),
                radius = 3.2f,
                center = Offset(m.x, m.y),
            )
        }

        // 轻抚背景时的指尖柔光晕（前景层未接管时在此兜底绘制）
        if (!controller.foregroundTapOverlayActive && controller.touchActive && controller.touchPos != Offset.Zero) {
            val haloAlpha = if (kind == ThemePackAtmosphereKind.LUMINOUS_RIPPLE) {
                if (isDark) 0.14f else 0.22f
            } else {
                if (isDark) 0.08f else 0.12f
            } * levelSoftener
            val haloColor = if (isDark) baseParticleColor else Color.White
            drawCircle(
                color = haloColor.copy(alpha = haloAlpha * 0.42f),
                radius = 44f * density,
                center = controller.touchPos,
            )
            drawCircle(
                color = haloColor.copy(alpha = haloAlpha * 0.78f),
                radius = 20f * density,
                center = controller.touchPos,
            )
        }

        // 兜底点击波纹与延迟四芒星（前景层激活时仅保留背景慢呼吸粒子，避免重复叠画）
        if (!controller.foregroundTapOverlayActive) {
            drawInteractiveRipplesAndSparkles(
                ripples = ripples,
                sparkles = sparkles,
                baseParticleColor = baseParticleColor,
                isDark = isDark,
                levelSoftener = levelSoftener,
                density = density,
                rippleStroke = rippleStroke,
                echoRippleStroke = echoRippleStroke,
                starPath = starPath,
            )
        }
    }
}

/**
 * 顶层零侵入触控柔光反馈层（挂在 MainShell 顶层，不拦截任何点击/滚动）：
 * - 平时完全休眠（零 GPU 唤醒），仅在用户轻触、滑动或触发彩蛋的 0.5~0.9 秒内以 120Hz 优雅呈现；
 * - 渲染双层液态玻璃涟漪 + 延迟绽放的珠宝级四芒星微光 + 轻抚指尖柔光晕，
 *   确保即便点击在卡片/列表区域也能看到与 QQ 互动主题一致的细腻水波与星芒反馈。
 */
@Composable
fun ThemePackTapFeedbackOverlay(
    modifier: Modifier = Modifier,
) {
    val active = LocalActiveThemePack.current
    val controller = LocalThemePackEnvironment.current ?: return
    val globalLevel = LocalThemeEnvironmentLevel.current
    val level = active?.effectiveEnvironmentLevel ?: globalLevel
    val kind = active?.effectiveAtmosphere ?: ThemePackAtmosphereKind.LUMINOUS_RIPPLE
    if (level == ThemePackEnvironmentLevel.OFF || kind == ThemePackAtmosphereKind.NONE) return

    val palette = LocalKeyCodePalette.current
    val isDark = active?.isDark ?: (palette.canvas.luminance() < 0.18f)
    val density = LocalDensity.current.density
    val lifecycleOwner = LocalLifecycleOwner.current
    var isResumed by remember(lifecycleOwner) {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> isResumed = true
                Lifecycle.Event.ON_PAUSE -> isResumed = false
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    DisposableEffect(controller) {
        controller.foregroundTapOverlayActive = true
        onDispose { controller.foregroundTapOverlayActive = false }
    }

    val baseParticleColor = remember(active, kind, isDark, palette.accent) {
        active?.pack?.manifest?.environment?.tintArgbFor(isDark)?.let(::Color) ?: when (kind) {
            ThemePackAtmosphereKind.LUMINOUS_RIPPLE -> if (isDark) Color(0xFF9AE6DF) else Color(0xFF3E94A4)
            ThemePackAtmosphereKind.SAKURA -> Color(0xFFEA869B)
            ThemePackAtmosphereKind.GOLD_DUST -> Color(0xFFD6AC63)
            ThemePackAtmosphereKind.RAIN -> if (isDark) Color(0xFF90D8D6) else Color(0xFF6A94A8)
            ThemePackAtmosphereKind.FIREFLIES -> Color(0xFFF6C667)
            ThemePackAtmosphereKind.STARFIELD -> if (isDark) Color(0xFFEBC86C) else Color(0xFF8B7DF5)
            ThemePackAtmosphereKind.SPIRIT_ORBS -> Color(0xFF76DEC2)
            ThemePackAtmosphereKind.NONE -> palette.accent
        }
    }

    val ripples = remember { ArrayList<EnvRipple>(14) }
    val sparkles = remember { ArrayList<EnvSparkle>(24) }
    val starPath = remember { Path() }
    val rippleStroke = remember(density) { Stroke(width = 2.0f * density) }
    val echoRippleStroke = remember(density) { Stroke(width = 1.05f * density) }
    var frameTick by remember { mutableIntStateOf(0) }
    var handledBurstSeq by remember { mutableLongStateOf(controller.burstSeq) }
    val stageSize = remember { FloatArray(2) }

    fun spawnTapRipple(pos: Offset, maxR: Float, alpha: Float) {
        val reuse = ripples.firstOrNull { it.alpha <= 0.01f } ?: if (ripples.size < 14) {
            EnvRipple().also { ripples.add(it) }
        } else {
            ripples.first()
        }
        reuse.x = pos.x
        reuse.y = pos.y
        reuse.radius = 7f * density
        reuse.maxRadius = maxR
        reuse.alpha = alpha
        reuse.initAlpha = alpha.coerceAtLeast(0.05f)
    }

    fun spawnDelayedStars(pos: Offset, count: Int, spreadPx: Float) {
        repeat(count) { idx ->
            val sp = sparkles.firstOrNull { !it.active } ?: if (sparkles.size < 24) {
                EnvSparkle().also { sparkles.add(it) }
            } else {
                sparkles.first()
            }
            val angle = (2f * PI.toFloat() * idx / count.coerceAtLeast(1)) + Random.nextFloat() * 1.1f
            val dist = spreadPx * (0.28f + Random.nextFloat() * 0.72f)
            sp.x = pos.x + cos(angle) * dist
            sp.y = pos.y + sin(angle) * dist
            sp.maxRadius = (5.6f + Random.nextFloat() * 5.6f) * density
            sp.delaySec = 0.045f + idx * 0.06f + Random.nextFloat() * 0.045f
            sp.elapsedSec = 0f
            sp.durationSec = 0.76f + Random.nextFloat() * 0.34f
            sp.rotDeg = Random.nextFloat() * 45f
            sp.alpha = 0f
            sp.active = true
        }
    }

    LaunchedEffect(kind, level, isResumed, density) {
        if (!isResumed) return@LaunchedEffect
        var lastNanos = 0L
        while (true) {
            val activeNow = controller.pendingRipple != null ||
                controller.burstSeq != handledBurstSeq ||
                controller.touchActive ||
                ripples.any { it.alpha > 0.01f } ||
                sparkles.any { it.active }
            if (!activeNow) {
                lastNanos = 0L
                delay(42L)
                continue
            }
            withFrameNanos { now ->
                val dtSec = if (lastNanos == 0L) 1f / 60f else ((now - lastNanos) / 1_000_000_000f).coerceIn(0.004f, 0.06f)
                lastNanos = now
                val step = dtSec * 60f
                val dragRipple = 0.942.pow(step.toDouble()).toFloat()

                controller.pendingRipple?.let { rp ->
                    controller.pendingRipple = null
                    val maxR = (if (kind == ThemePackAtmosphereKind.LUMINOUS_RIPPLE) 86f else 68f) * density
                    val initA = if (kind == ThemePackAtmosphereKind.LUMINOUS_RIPPLE) 0.54f else 0.42f
                    spawnTapRipple(rp, maxR = maxR, alpha = initA)
                    spawnDelayedStars(
                        pos = rp,
                        count = if (level == ThemePackEnvironmentLevel.VIVID) 4 else 3,
                        spreadPx = (if (kind == ThemePackAtmosphereKind.LUMINOUS_RIPPLE) 64f else 48f) * density,
                    )
                }

                if (controller.burstSeq != handledBurstSeq) {
                    handledBurstSeq = controller.burstSeq
                    val isBig = controller.lastBurstEffect == "COMBO" || controller.lastBurstEffect == "CELEBRATE"
                    val origin = controller.lastBurstOrigin ?: Offset(
                        (stageSize[0].takeIf { it > 1f } ?: 1080f) * 0.52f,
                        (stageSize[1].takeIf { it > 1f } ?: 2200f) * 0.60f,
                    )
                    spawnTapRipple(
                        origin,
                        maxR = (if (isBig) 115f else 78f) * density,
                        alpha = if (isBig) 0.62f else 0.46f,
                    )
                    spawnDelayedStars(
                        origin,
                        count = if (isBig) 6 else 3,
                        spreadPx = (if (isBig) 88f else 56f) * density,
                    )
                }

                for (rp in ripples) {
                    if (rp.alpha > 0.01f) {
                        val progress = (rp.radius / rp.maxRadius.coerceAtLeast(1f)).coerceIn(0f, 1f)
                        rp.radius += (2.85f * density * (1.20f - progress * 0.64f)) * step
                        rp.alpha *= dragRipple
                        if (rp.radius >= rp.maxRadius || rp.alpha <= 0.012f) rp.alpha = 0f
                    }
                }
                for (sp in sparkles) {
                    if (!sp.active) continue
                    sp.elapsedSec += dtSec
                    val localT = sp.elapsedSec - sp.delaySec
                    if (localT < 0f) {
                        sp.alpha = 0f
                    } else if (localT >= sp.durationSec) {
                        sp.active = false
                        sp.alpha = 0f
                    } else {
                        val u = (localT / sp.durationSec).coerceIn(0f, 1f)
                        val curve = sin(u * PI.toFloat())
                        sp.alpha = (curve * curve).coerceIn(0f, 1f)
                        sp.rotDeg += 16f * dtSec
                    }
                }
                frameTick += 1
            }
        }
    }

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { sz ->
                stageSize[0] = sz.width.toFloat()
                stageSize[1] = sz.height.toFloat()
            },
    ) {
        val tick = frameTick
        if (tick < 0) return@Canvas
        val levelSoftener = if (level == ThemePackEnvironmentLevel.GENTLE) 0.80f else 0.96f

        if (controller.touchActive && controller.touchPos != Offset.Zero) {
            val haloAlpha = (if (isDark) 0.13f else 0.16f) * levelSoftener
            val haloColor = if (isDark) baseParticleColor else Color.White
            drawCircle(
                color = haloColor.copy(alpha = haloAlpha * 0.42f),
                radius = 42f * density,
                center = controller.touchPos,
            )
            drawCircle(
                color = haloColor.copy(alpha = haloAlpha * 0.78f),
                radius = 18f * density,
                center = controller.touchPos,
            )
        }

        drawInteractiveRipplesAndSparkles(
            ripples = ripples,
            sparkles = sparkles,
            baseParticleColor = baseParticleColor,
            isDark = isDark,
            levelSoftener = levelSoftener,
            density = density,
            rippleStroke = rippleStroke,
            echoRippleStroke = echoRippleStroke,
            starPath = starPath,
        )
    }
}

private fun DrawScope.drawInteractiveRipplesAndSparkles(
    ripples: List<EnvRipple>,
    sparkles: List<EnvSparkle>,
    baseParticleColor: Color,
    isDark: Boolean,
    levelSoftener: Float,
    density: Float,
    rippleStroke: Stroke,
    echoRippleStroke: Stroke,
    starPath: Path,
) {
    val glassWhite = if (isDark) Color(0xFFE8FAFF) else Color.White
    val primaryRingColor = if (isDark) glassWhite else baseParticleColor
    val echoRingColor = if (isDark) baseParticleColor else glassWhite
    for (i in 0 until ripples.size) {
        val rp = ripples[i]
        if (rp.alpha <= 0.01f) continue
        val center = Offset(rp.x, rp.y)
        val normA = (rp.alpha / rp.initAlpha).coerceIn(0f, 1f)
        // 1. 中心柔白玻璃光团
        drawCircle(
            color = glassWhite.copy(alpha = (rp.alpha * (if (isDark) 0.28f else 0.44f) * normA).coerceIn(0f, 0.36f)),
            radius = rp.radius * 0.70f,
            center = center,
        )
        drawCircle(
            color = baseParticleColor.copy(alpha = (rp.alpha * (if (isDark) 0.16f else 0.24f) * normA).coerceIn(0f, 0.26f)),
            radius = rp.radius * 0.94f,
            center = center,
        )
        // 2. 主外扩液态玻璃光环
        drawCircle(
            color = primaryRingColor.copy(alpha = (rp.alpha * (if (isDark) 0.90f else 0.72f)).coerceIn(0f, 0.76f)),
            radius = rp.radius,
            center = center,
            style = rippleStroke,
        )
        // 3. 尾随轻回声细环
        val echoR = rp.radius - 13f * density
        if (echoR > 5f * density) {
            drawCircle(
                color = echoRingColor.copy(alpha = (rp.alpha * (if (isDark) 0.56f else 0.84f)).coerceIn(0f, 0.64f)),
                radius = echoR,
                center = center,
                style = echoRippleStroke,
            )
        }
    }

    for (i in 0 until sparkles.size) {
        val sp = sparkles[i]
        if (!sp.active || sp.alpha <= 0.01f) continue
        val r = sp.maxRadius * (0.46f + 0.58f * sp.alpha)
        val center = Offset(sp.x, sp.y)
        val sa = (sp.alpha * levelSoftener * 0.96f).coerceIn(0f, 0.96f)
        drawCircle(
            color = baseParticleColor.copy(alpha = sa * (if (isDark) 0.26f else 0.38f)),
            radius = r * 2.1f,
            center = center,
        )
        drawCircle(
            color = Color.White.copy(alpha = sa * (if (isDark) 0.46f else 0.68f)),
            radius = r * 1.15f,
            center = center,
        )
        rotate(degrees = sp.rotDeg, pivot = center) {
            if (!isDark) {
                drawFourPointStar(
                    path = starPath,
                    center = center,
                    radius = r * 1.18f,
                    color = baseParticleColor.copy(alpha = (sa * 0.76f).coerceIn(0f, 0.78f)),
                )
            }
            drawFourPointStar(
                path = starPath,
                center = center,
                radius = r,
                color = Color.White.copy(alpha = sa),
            )
        }
    }
}

private fun DrawScope.drawFourPointStar(
    path: Path,
    center: Offset,
    radius: Float,
    color: Color,
) {
    val inner = radius * 0.28f
    path.reset()
    path.moveTo(center.x, center.y - radius)
    path.lineTo(center.x + inner, center.y - inner)
    path.lineTo(center.x + radius, center.y)
    path.lineTo(center.x + inner, center.y + inner)
    path.lineTo(center.x, center.y + radius)
    path.lineTo(center.x - inner, center.y + inner)
    path.lineTo(center.x - radius, center.y)
    path.lineTo(center.x - inner, center.y - inner)
    path.close()
    drawPath(path = path, color = color)
}
