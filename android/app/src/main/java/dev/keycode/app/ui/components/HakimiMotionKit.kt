package dev.keycode.app.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.keycode.app.R
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * 哈基米 Gemini 赛璐璐动效与交互组件套件（120Hz 零模糊）：
 * 所有连续动画仅在 graphicsLayer / Canvas 绘制阶段读取状态，零重组风暴。
 */

/** 解析顶栏头像的实时情绪：检查点回溯 → REWIND；工具审批中 → 联动审批情绪；报错/超时 → HISSING；运行中 → THINKING；其余 → IDLE。 */
fun resolveHakimiTopBarMood(
    threadStatus: String?,
    hasLoadError: Boolean = false,
    lastTurnFailed: Boolean = false,
    pendingApprovalMood: HakimiAvatarMood? = null,
    isCheckpointOpen: Boolean = false,
): HakimiAvatarMood {
    if (isCheckpointOpen) return HakimiAvatarMood.REWIND
    if (pendingApprovalMood != null) return pendingApprovalMood
    val st = threadStatus.orEmpty().trim().lowercase()
    return when {
        hasLoadError ||
            st == "error" ||
            st == "failed" ||
            st == "timeout" ||
            st == "timed_out" ||
            st == "aborted" -> HakimiAvatarMood.HISSING
        st == "running" -> HakimiAvatarMood.THINKING
        lastTurnFailed -> HakimiAvatarMood.HISSING
        else -> HakimiAvatarMood.IDLE
    }
}

/**
 * 解析工具审批 / 提问弹窗的哈基米专属表情：
 * - 高危操作 / 突破沙箱 → HISSING（猫猫炸毛拦截 >_<）
 * - 提问 / 表单 / 选项收集 → THINKING（歪头思考等你回答）
 * - 普通 / 安全工具确认 → ALERT（警觉盯紧审批 !）
 */
fun resolveHakimiApprovalMood(
    riskLevelKey: String,
    isQuestion: Boolean = false,
    isSandboxBypass: Boolean = false,
): HakimiAvatarMood {
    if (isQuestion) return HakimiAvatarMood.THINKING
    if (isSandboxBypass || riskLevelKey.equals("danger", ignoreCase = true)) {
        return HakimiAvatarMood.HISSING
    }
    return HakimiAvatarMood.ALERT
}

/**
 * 解析代码检查点时间轴 / 回滚确认弹窗的哈基米专属表情：
 * - 常规浏览检查点与回滚确认 → REWIND（逆时针时光回溯 ↺）
 */
fun resolveHakimiCheckpointMood(isRestoring: Boolean = false): HakimiAvatarMood =
    if (isRestoring) HakimiAvatarMood.REWIND else HakimiAvatarMood.REWIND

/**
 * 解析全引擎 & 宿主机体检卡片 (Doctor) 的哈基米专属表情：
 * - 体检运行中 → THINKING
 * - 失败 / 存在异常项 → HISSING（猫猫炸毛告警 >_<）
 * - 存在警告项 → ALERT（盯紧告警 !）
 * - 全部正常 → HAPPY（^ ^ 满分健康）
 * - 尚未运行 → IDLE
 */
fun resolveHakimiDoctorMood(
    loading: Boolean,
    overallStatus: String?,
    hasError: Boolean = false,
): HakimiAvatarMood {
    if (loading) return HakimiAvatarMood.THINKING
    if (hasError) return HakimiAvatarMood.HISSING
    return when (overallStatus.orEmpty().trim().lowercase()) {
        "error", "fail", "failed" -> HakimiAvatarMood.HISSING
        "warn", "warning" -> HakimiAvatarMood.ALERT
        "ok", "healthy", "pass" -> HakimiAvatarMood.HAPPY
        else -> HakimiAvatarMood.IDLE
    }
}

/**
 * 解析宿主机连接状态的哈基米专属表情：
 * - 已连接 → IDLE
 * - 连接/重连中 → THINKING
 * - 断连/离线 → HISSING（掉线炸毛 >_<）
 */
fun resolveHakimiConnectionMood(
    isConnected: Boolean,
    isConnecting: Boolean,
): HakimiAvatarMood =
    when {
        isConnected -> HakimiAvatarMood.IDLE
        isConnecting -> HakimiAvatarMood.THINKING
        else -> HakimiAvatarMood.HISSING
    }

/**
 * 解析应用内更新弹窗 (AppUpdateDialog) 的哈基米专属表情：
 * - checking / downloading / verifying → THINKING
 * - up_to_date / available / ready → HAPPY
 * - permission → ALERT
 * - failed → HISSING
 */
fun resolveHakimiUpdateMood(stateKey: String): HakimiAvatarMood =
    when (stateKey.trim().lowercase()) {
        "checking", "downloading", "verifying" -> HakimiAvatarMood.THINKING
        "up_to_date", "available", "ready" -> HakimiAvatarMood.HAPPY
        "permission" -> HakimiAvatarMood.ALERT
        "failed", "error" -> HakimiAvatarMood.HISSING
        else -> HakimiAvatarMood.IDLE
    }

/** 解析单轮 AI 回复头像的情绪：流式中 → THINKING；存在失败工具或明显超时/错误文案 → HISSING；其余 → IDLE。 */
fun resolveHakimiTurnMood(
    isStreaming: Boolean,
    failedToolCount: Int,
    answerText: String,
): HakimiAvatarMood {
    if (isStreaming) return HakimiAvatarMood.THINKING
    if (failedToolCount > 0) return HakimiAvatarMood.HISSING
    val trimmed = answerText.trim()
    val lower = trimmed.lowercase()
    val looksLikeErrorOrTimeout =
        lower.startsWith("error:") ||
            lower.startsWith("错误:") ||
            lower.startsWith("错误：") ||
            lower.contains("timed out") ||
            lower.contains("timeout") ||
            lower.contains("请求超时") ||
            lower.contains("执行超时") ||
            lower.contains("连接中断") ||
            lower.contains("连接失败") ||
            lower.contains("回合已超时")
    return if (looksLikeErrorOrTimeout) HakimiAvatarMood.HISSING else HakimiAvatarMood.IDLE
}

/** 舒缓克制型哈基米动效时序常量（兼顾长时间编码耐看度与 120Hz 丝滑呼吸感）。 */
object HakimiMotionSpec {
    const val AVATAR_BREATH_IDLE_MS = 4800
    const val AVATAR_BREATH_ACTIVE_MS = 3000
    const val AVATAR_CLOCK_MS = 6200
    const val STAR_SPIN_MS = 8600
    const val STAR_PULSE_MS = 2200
    const val CURSOR_BREATH_MS = 1800
    const val CURSOR_SWAY_MS = 2600
    const val THINK_WAVE_MS = 2100
    const val THINK_SWEEP_CYCLE_MS = 3400
    const val THINK_SWEEP_ACTIVE_FRACTION = 0.55f
    const val STAGE_FLOAT_MS = 4200
    const val STAGE_ORBIT_MS = 28000
    const val STAGE_BURST_MS = 740
}

/** 赛璐璐冲击波 + 漫画速度线单帧几何参数（Sakuga ease-out-cubic 曲线）。 */
data class CelShockwaveFrame(
    val ringRadiusFactor: Float,
    val ringAlpha: Float,
    val rayInnerFactor: Float,
    val rayOuterFactor: Float,
    val rayAlpha: Float,
    val particleSpreadFactor: Float,
    val particleAlpha: Float,
)

/** 纯函数计算赛璐璐点击星爆/冲击波几何插值（progress ∈ [0f, 1f]）。 */
fun computeCelShockwaveFrame(progress: Float): CelShockwaveFrame {
    val p = progress.coerceIn(0f, 1f)
    val inv = 1f - p
    val easeOut = 1f - inv * inv * inv
    val fastOut = 1f - inv * inv
    val rayIn = (0.38f + p * 0.62f).coerceIn(0f, 1f)
    val rayOut = (0.46f + easeOut * 0.64f).coerceIn(rayIn, 1.15f)
    return CelShockwaveFrame(
        ringRadiusFactor = 0.42f + easeOut * 0.58f,
        ringAlpha = (inv * 1.15f).coerceIn(0f, 1f),
        rayInnerFactor = rayIn,
        rayOuterFactor = rayOut,
        rayAlpha = if (p < 0.78f) ((0.78f - p) / 0.78f).coerceIn(0f, 1f) else 0f,
        particleSpreadFactor = fastOut,
        particleAlpha = inv.coerceIn(0f, 1f),
    )
}

/**
 * 旋转呼吸的「8 切面香槟金棱镜四芒星」微动效徽章，用于思考态、工具执行与空态点缀。
 */
@Composable
fun HakimiSpinningPrismaticStar(
    modifier: Modifier = Modifier,
    size: Dp = 18.dp,
    dark: Boolean = false,
    spinning: Boolean = true,
) {
    val t = hakimiTokens(dark)
    val transition = rememberInfiniteTransition(label = "hakimi-star-spin")
    val angleState = transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = HakimiMotionSpec.STAR_SPIN_MS, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "hakimi-star-angle",
    )
    val pulseState = transition.animateFloat(
        initialValue = 0.94f,
        targetValue = 1.04f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = HakimiMotionSpec.STAR_PULSE_MS, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "hakimi-star-pulse",
    )

    Canvas(modifier = modifier.size(size)) {
        val c = Offset(this.size.width / 2f, this.size.height / 2f)
        val scale = if (spinning) pulseState.value else 1f
        val r = (this.size.minDimension * 0.44f) * scale
        val deg = if (spinning) angleState.value else 0f
        rotate(degrees = deg, pivot = c) {
            drawCelPrismaticStar(
                center = c,
                radius = r,
                goldRim = t.goldTrim,
                inkOutline = t.inkOutline,
            )
        }
    }
}

/**
 * 棱镜星芒流式光标（替代冷冰冰的竖条光标）：
 * 120Hz 轻微自转 + 呼吸缩放 + 异色星光闪烁，贴合文本流式末尾。
 */
@Composable
fun HakimiPrismaticStreamingCursor(
    modifier: Modifier = Modifier,
    dark: Boolean = false,
) {
    val t = hakimiTokens(dark)
    val transition = rememberInfiniteTransition(label = "hakimi-cursor")
    val phaseState = transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = HakimiMotionSpec.CURSOR_BREATH_MS, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "hakimi-cursor-phase",
    )
    val spinState = transition.animateFloat(
        initialValue = -9f,
        targetValue = 9f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = HakimiMotionSpec.CURSOR_SWAY_MS, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "hakimi-cursor-spin",
    )

    Canvas(
        modifier = modifier
            .padding(start = 4.dp, bottom = 2.dp)
            .size(16.dp)
            .graphicsLayer {
                val p = phaseState.value
                val s = 0.90f + 0.16f * p
                scaleX = s
                scaleY = s
                rotationZ = spinState.value
                alpha = 0.82f + 0.18f * p
            },
    ) {
        val c = Offset(size.width / 2f, size.height / 2f)
        val p = phaseState.value
        // 赛璐璐双色微星伴星（轻柔错峰微闪）
        drawCircle(
            color = t.auroraStart.copy(alpha = 0.32f + 0.40f * p),
            radius = 1.3.dp.toPx(),
            center = Offset(size.width * 0.85f, size.height * 0.18f),
        )
        drawCircle(
            color = t.eyeLeftRuby.copy(alpha = 0.32f + 0.40f * (1f - p)),
            radius = 1.1.dp.toPx(),
            center = Offset(size.width * 0.16f, size.height * 0.84f),
        )
        drawCelPrismaticStar(
            center = c,
            radius = size.minDimension * 0.42f,
            goldRim = t.goldTrim,
            inkOutline = t.inkOutline,
        )
    }
}

/**
 * 赛璐璐「星穹思考 / 组织回复」动态状态条：
 * - 旋转棱镜四芒星 + 三色异瞳星尘波浪弹跳（晴空青 / 红宝石洋红 / 琥珀金）
 * - 底边流动星穹极光扫描条（纯 Canvas，120Hz 零模糊）
 */
@Composable
fun HakimiStarlightThinkingBar(
    label: String = "哈基米正在运转星穹大脑…",
    dark: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    val t = hakimiTokens(dark)
    val transition = rememberInfiniteTransition(label = "hakimi-thinking")
    val waveState = transition.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = HakimiMotionSpec.THINK_WAVE_MS, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "hakimi-wave",
    )
    val sweepState = transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = HakimiMotionSpec.THINK_SWEEP_CYCLE_MS, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "hakimi-sweep",
    )

    Box(
        modifier = modifier
            .hakimiAnimeCard(
                cornerRadius = 15.dp,
                dark = dark,
                backgroundColor = t.cardBg,
                accentBorder = t.goldTrim,
                shadowOffsetY = 2.dp,
            )
            .drawWithContent {
                drawContent()
                // 零 clipPath 内切柔光扫过（仅在前 55% 周期柔和划过，零 GPU Scratch Surface）
                val rawF = sweepState.value
                if (rawF <= HakimiMotionSpec.THINK_SWEEP_ACTIVE_FRACTION && size.width > 48.dp.toPx()) {
                    val f = (rawF / HakimiMotionSpec.THINK_SWEEP_ACTIVE_FRACTION).coerceIn(0f, 1f)
                    val padX = 14.dp.toPx()
                    val padY = 3.dp.toPx()
                    val usableW = (size.width - padX * 2f).coerceAtLeast(12f)
                    val glintW = 26.dp.toPx()
                    val x = padX + (usableW - glintW).coerceAtLeast(0f) * f
                    val glintCol = if (dark) Color(0xFF9EE7FF).copy(alpha = 0.08f) else Color.White.copy(alpha = 0.28f)
                    drawRoundRect(
                        brush = Brush.horizontalGradient(
                            colors = listOf(Color.Transparent, glintCol, Color.Transparent),
                            startX = x,
                            endX = x + glintW,
                        ),
                        topLeft = Offset(x, padY),
                        size = androidx.compose.ui.geometry.Size(glintW, (size.height - padY * 2f).coerceAtLeast(4f)),
                        cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx()),
                    )
                }
            }
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            HakimiSpinningPrismaticStar(size = 18.dp, dark = dark, spinning = true)
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = palette.foreground,
            )
            // 三颗异色瞳赛璐璐星尘轻柔起伏（克制振幅 2.2dp）
            Canvas(modifier = Modifier.size(width = 30.dp, height = 14.dp)) {
                val colors = listOf(t.auroraStart, t.eyeLeftRuby, t.eyeRightGold)
                val w = waveState.value
                val baseY = size.height * 0.62f
                val amp = 2.2.dp.toPx()
                val r = 2.5.dp.toPx()
                colors.forEachIndexed { idx, col ->
                    val cx = (idx + 0.5f) * (size.width / 3f)
                    val hop = sin(w - idx * 0.85f).coerceAtLeast(0f)
                    val cy = baseY - hop * amp
                    drawCircle(color = t.inkOutline, radius = r + 0.9.dp.toPx(), center = Offset(cx, cy))
                    drawCircle(color = col, radius = r, center = Offset(cx, cy))
                    drawCircle(
                        color = Color.White.copy(alpha = 0.85f),
                        radius = 0.85.dp.toPx(),
                        center = Offset(cx - r * 0.34f, cy - r * 0.34f),
                    )
                }
            }
        }
        // 底边柔光极光扫描条（柔和不刺眼）
        Canvas(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(1.8.dp),
        ) {
            val f = sweepState.value
            val segW = size.width * 0.32f
            val startX = -segW + (size.width + segW) * f
            val brush = Brush.horizontalGradient(
                colors = listOf(
                    Color.Transparent,
                    t.auroraStart.copy(alpha = 0.72f),
                    t.eyeLeftRuby.copy(alpha = 0.68f),
                    t.eyeRightGold.copy(alpha = 0.72f),
                    Color.Transparent,
                ),
                startX = startX,
                endX = startX + segW,
            )
            drawLine(
                brush = brush,
                start = Offset(startX.coerceAtLeast(0f), size.height / 2f),
                end = Offset((startX + segW).coerceAtMost(size.width), size.height / 2f),
                strokeWidth = 1.8.dp.toPx(),
                cap = StrokeCap.Round,
            )
        }
    }
}

private val HAKIMI_GREETINGS = listOf(
    "有什么代码难题交给我吧 ✦",
    "红金异色瞳已锁定当前工作区喵！",
    "输入 / 召唤技能，@ 直接艾特文件 ✦",
    "120Hz 星穹全开，随时待命！",
)

internal data class HakimiQuickStarter(
    val label: String,
    val prompt: String,
    val iconRes: Int,
)

internal val HAKIMI_QUICK_STARTERS = listOf(
    HakimiQuickStarter("检查仓库状态", "帮我检查当前工作区的 git 状态和最近改动", R.drawable.ic_hk_git_branch),
    HakimiQuickStarter("制定方案 /plan", "/plan ", R.drawable.ic_hk_thinking),
    HakimiQuickStarter("运行测试套件", "帮我运行当前项目的测试套件并汇报结果", R.drawable.ic_hk_terminal),
)

/**
 * 空会话「哈基米二次元看板娘」互动欢迎舞台：
 * - 96dp 纯 SVG 赛璐璐头像轻盈呼吸悬浮 + 慢速旋转香槟金星轨环 + 红/金双色异瞳卫星公转
 * - 点按头像触发 Q 弹果冻压扁回弹（Squash & Stretch）+ 切换元气台词 + 轻微触感反馈
 * - 底部附 3 枚赛璐璐快捷起手胶囊（支持点击直发或填入）
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HakimiWelcomeStage(
    dark: Boolean,
    onSelectStarter: (prompt: String, sendImmediately: Boolean) -> Unit,
    modifier: Modifier = Modifier,
    workspaceLabel: String? = null,
) {
    val palette = LocalKeyCodePalette.current
    val t = hakimiTokens(dark)
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    var greetingIndex by remember { mutableIntStateOf(0) }
    var stageMood by remember { androidx.compose.runtime.mutableStateOf(HakimiAvatarMood.IDLE) }
    var rapidBoopCount by remember { mutableIntStateOf(0) }
    var lastBoopMs by remember { androidx.compose.runtime.mutableLongStateOf(0L) }
    var moodJob by remember { androidx.compose.runtime.mutableStateOf<Job?>(null) }
    val boopAnim = remember { Animatable(0f) }
    val burstAnim = remember { Animatable(0f) }

    val transition = rememberInfiniteTransition(label = "hakimi-welcome-orbit")
    val floatState = transition.animateFloat(
        initialValue = -1f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = HakimiMotionSpec.STAGE_FLOAT_MS, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "hakimi-float-y",
    )
    val orbitState = transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = HakimiMotionSpec.STAGE_ORBIT_MS, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "hakimi-orbit-deg",
    )

    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // 看板娘星轨舞台（点按 Q 弹互动）
        Box(
            modifier = Modifier
                .size(144.dp)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                ) {
                    val nowMs = android.os.SystemClock.uptimeMillis()
                    rapidBoopCount = if (nowMs - lastBoopMs < 950L) rapidBoopCount + 1 else 1
                    lastBoopMs = nowMs
                    val triggeredHiss = rapidBoopCount >= 5
                    if (triggeredHiss) {
                        rapidBoopCount = 0
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    } else {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        greetingIndex = (greetingIndex + 1) % HAKIMI_GREETINGS.size
                    }
                    moodJob?.cancel()
                    stageMood = if (triggeredHiss) HakimiAvatarMood.HISSING else HakimiAvatarMood.HAPPY
                    moodJob = scope.launch {
                        delay(if (triggeredHiss) 2000L else 1500L)
                        stageMood = HakimiAvatarMood.IDLE
                    }
                    scope.launch {
                        boopAnim.snapTo(1f)
                        boopAnim.animateTo(
                            targetValue = 0f,
                            animationSpec = spring(
                                dampingRatio = 0.72f,
                                stiffness = Spring.StiffnessMediumLow,
                            ),
                        )
                    }
                    scope.launch {
                        burstAnim.snapTo(0f)
                        burstAnim.animateTo(
                            targetValue = 1f,
                            animationSpec = tween(durationMillis = HakimiMotionSpec.STAGE_BURST_MS, easing = FastOutSlowInEasing),
                        )
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            // 旋转香槟金星轨环 + 红/金双色公转卫星
            Canvas(modifier = Modifier.size(140.dp)) {
                val c = Offset(size.width / 2f, size.height / 2f)
                val outerR = size.minDimension * 0.455f
                val deg = orbitState.value

                rotate(degrees = deg, pivot = c) {
                    drawCircle(
                        color = t.goldTrim.copy(alpha = if (dark) 0.34f else 0.44f),
                        radius = outerR,
                        center = c,
                        style = Stroke(
                            width = 1.35.dp.toPx(),
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 10f), 0f),
                        ),
                    )
                }

                // 左红右金双色异瞳卫星公转
                val rad1 = Math.toRadians(deg.toDouble())
                val sat1 = Offset(
                    c.x + (outerR * cos(rad1)).toFloat(),
                    c.y + (outerR * sin(rad1)).toFloat(),
                )
                val rad2 = Math.toRadians((deg + 180f).toDouble())
                val sat2 = Offset(
                    c.x + (outerR * cos(rad2)).toFloat(),
                    c.y + (outerR * sin(rad2)).toFloat(),
                )
                drawCircle(color = t.inkOutline, radius = 5.2.dp.toPx(), center = sat1)
                drawCircle(color = t.eyeLeftRuby, radius = 3.8.dp.toPx(), center = sat1)
                drawCircle(color = Color.White, radius = 1.2.dp.toPx(), center = Offset(sat1.x - 1.dp.toPx(), sat1.y - 1.dp.toPx()))

                drawCircle(color = t.inkOutline, radius = 5.2.dp.toPx(), center = sat2)
                drawCircle(color = t.eyeRightGold, radius = 3.8.dp.toPx(), center = sat2)
                drawCircle(color = Color.White, radius = 1.2.dp.toPx(), center = Offset(sat2.x - 1.dp.toPx(), sat2.y - 1.dp.toPx()))

                // 右上静态棱镜星点缀
                drawCelPrismaticStar(
                    center = Offset(size.width * 0.84f, size.height * 0.16f),
                    radius = 7.dp.toPx(),
                    goldRim = t.goldTrim,
                    inkOutline = t.inkOutline,
                )

                // 戳头赛璐璐漫画冲击特效：双层扩张冲击环 + 8 道集中速度线 + 6 枚深靛描边星尘爆散
                val burst = burstAnim.value
                if (burst in 0.01f..0.99f) {
                    val f = computeCelShockwaveFrame(burst)
                    val isHissBurst = stageMood == HakimiAvatarMood.HISSING
                    val maxR = size.minDimension * 0.50f
                    val ringR = maxR * f.ringRadiusFactor
                    val ringAccent = if (isHissBurst) t.eyeLeftRuby else t.goldTrim

                    // 1. 轻柔扩张双层赛璐璐波纹环（克制透明度，不喧宾夺主）
                    drawCircle(
                        color = t.inkOutline.copy(alpha = f.ringAlpha * 0.56f),
                        radius = ringR,
                        center = c,
                        style = Stroke(width = (2.8f * (1f - burst * 0.55f)).dp.toPx()),
                    )
                    drawCircle(
                        color = ringAccent.copy(alpha = f.ringAlpha * 0.68f),
                        radius = ringR,
                        center = c,
                        style = Stroke(width = (1.6f * (1f - burst * 0.55f)).dp.toPx()),
                    )

                    // 2. 8 道克制漫画速度短线
                    if (f.rayAlpha > 0.02f) {
                        val rayCol = if (isHissBurst) Color(0xFFFFC947) else t.auroraStart
                        for (k in 0 until 8) {
                            val aRad = Math.toRadians(k * 45.0 + 18.0)
                            val rIn = maxR * f.rayInnerFactor
                            val rOut = maxR * f.rayOuterFactor
                            val startPt = Offset(c.x + (rIn * cos(aRad)).toFloat(), c.y + (rIn * sin(aRad)).toFloat())
                            val endPt = Offset(c.x + (rOut * cos(aRad)).toFloat(), c.y + (rOut * sin(aRad)).toFloat())
                            drawLine(
                                color = t.inkOutline.copy(alpha = f.rayAlpha * 0.48f),
                                start = startPt,
                                end = endPt,
                                strokeWidth = 2.4.dp.toPx(),
                                cap = StrokeCap.Round,
                            )
                            drawLine(
                                color = rayCol.copy(alpha = f.rayAlpha * 0.62f),
                                start = startPt,
                                end = endPt,
                                strokeWidth = 1.25.dp.toPx(),
                                cap = StrokeCap.Round,
                            )
                        }
                    }

                    // 3. 6 枚带深靛描边的柔和四芒星尘扩散
                    val burstColors = if (isHissBurst) {
                        listOf(t.eyeLeftRuby, Color(0xFFFFC947), Color(0xFFFF4D8D), Color.White, t.eyeLeftRuby, Color(0xFFFFC947))
                    } else {
                        listOf(t.auroraStart, Color(0xFFFF5D9E), t.eyeRightGold, t.auroraEnd, t.goldTrim, Color.White)
                    }
                    for (i in 0 until 6) {
                        val aRad = Math.toRadians(i * 60.0 - 25.0)
                        val dist = (42f + f.particleSpreadFactor * 22f).dp.toPx()
                        val px = c.x + (dist * cos(aRad)).toFloat()
                        val py = c.y + (dist * sin(aRad)).toFloat()
                        val pr = ((4.6f - burst * 2.0f).coerceAtLeast(1.3f)).dp.toPx()
                        val inner = pr * 0.28f
                        val sp = Path().apply {
                            moveTo(px, py - pr)
                            lineTo(px + inner, py - inner)
                            lineTo(px + pr, py)
                            lineTo(px + inner, py + inner)
                            lineTo(px, py + pr)
                            lineTo(px - inner, py + inner)
                            lineTo(px - pr, py)
                            lineTo(px - inner, py - inner)
                            close()
                        }
                        drawPath(
                            sp,
                            color = t.inkOutline.copy(alpha = f.particleAlpha * 0.68f),
                            style = Stroke(width = 1.4.dp.toPx(), join = StrokeJoin.Round),
                        )
                        drawPath(sp, color = burstColors[i].copy(alpha = f.particleAlpha * 0.85f))
                    }
                }
            }

            // 98dp Live2D 动态纯 SVG 赛璐璐头像 + 舒缓悬浮 + 柔和点按回弹
            HakimiGeminiAvatar(
                size = 98.dp,
                dark = dark,
                animated = true,
                mood = stageMood,
                modifier = Modifier.graphicsLayer {
                    val bob = floatState.value * 2.2.dp.toPx()
                    val b = boopAnim.value
                    translationY = bob + b * 2.4.dp.toPx()
                    scaleX = 1f + b * 0.07f
                    scaleY = 1f - b * 0.06f
                },
            )
        }

        // 赛璐璐名牌 + 可切换元气台词气泡
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier
                    .hakimiCelPill(cornerRadius = 999.dp, dark = dark, backgroundColor = t.cardBg, highlightGold = true)
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                KcIcon(
                    resId = R.drawable.ic_hk_spark,
                    tint = t.goldTrim,
                    size = 13.dp,
                )
                Text(
                    text = "哈基米 Gemini ✦ 待命中",
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 0.3.sp,
                    ),
                    color = palette.foreground,
                )
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(t.eyeLeftRuby),
                )
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(t.eyeRightGold),
                )
            }

            AnimatedContent(
                targetState = if (stageMood == HakimiAvatarMood.HISSING) {
                    "哈——！别一直戳我头啦喵 >_<"
                } else {
                    HAKIMI_GREETINGS[greetingIndex]
                },
                transitionSpec = {
                    (fadeIn(tween(180)) + slideInVertically(tween(200)) { it / 3 }) togetherWith
                        (fadeOut(tween(120)) + slideOutVertically(tween(140)) { -it / 3 })
                },
                label = "hakimi-greeting-line",
            ) { line ->
                Text(
                    text = line,
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                    color = palette.secondaryText,
                    textAlign = TextAlign.Center,
                )
            }
            if (!workspaceLabel.isNullOrBlank()) {
                Text(
                    text = workspaceLabel,
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = t.auroraMid,
                    textAlign = TextAlign.Center,
                )
            }
        }

        // 3 枚赛璐璐快捷起手胶囊
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(top = 4.dp),
        ) {
            HAKIMI_QUICK_STARTERS.forEach { starter ->
                val isSlash = starter.prompt.startsWith("/")
                Row(
                    modifier = Modifier
                        .springPress(0.94f)
                        .hakimiCelPill(
                            cornerRadius = 16.dp,
                            dark = dark,
                            backgroundColor = if (isSlash) palette.accentSoft else t.cardBg,
                            highlightGold = isSlash,
                        )
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelectStarter(starter.prompt, !isSlash)
                        }
                        .padding(horizontal = 11.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    KcIcon(
                        resId = starter.iconRes,
                        tint = if (isSlash) t.goldTrim else palette.accent,
                        size = 15.dp,
                    )
                    Text(
                        text = starter.label,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = palette.foreground,
                    )
                }
            }
        }
    }
}

/** 内部共享的 8 切面赛璐璐香槟金棱镜四芒星绘制函数。 */
internal fun DrawScope.drawCelPrismaticStar(
    center: Offset,
    radius: Float,
    goldRim: Color,
    inkOutline: Color,
) {
    val inner = radius * 0.29f
    val top = Offset(center.x, center.y - radius)
    val right = Offset(center.x + radius, center.y)
    val bottom = Offset(center.x, center.y + radius)
    val left = Offset(center.x - radius, center.y)
    val tr = Offset(center.x + inner, center.y - inner)
    val br = Offset(center.x + inner, center.y + inner)
    val bl = Offset(center.x - inner, center.y + inner)
    val tl = Offset(center.x - inner, center.y - inner)

    fun facet(a: Offset, b: Offset, color: Color) {
        val p = Path().apply {
            moveTo(center.x, center.y)
            lineTo(a.x, a.y)
            lineTo(b.x, b.y)
            close()
        }
        drawPath(p, color = color)
    }

    facet(top, tr, Color(0xFF7CE9FF))
    facet(top, tl, Color(0xFFFFFFFF))
    facet(right, tr, Color(0xFFFFF4C8))
    facet(right, br, Color(0xFFE394FF))
    facet(bottom, br, Color(0xFFB57DFF))
    facet(bottom, bl, Color(0xFF6F86FF))
    facet(left, bl, Color(0xFF7D8EFF))
    facet(left, tl, Color(0xFF9EE7FF))

    val outline = Path().apply {
        moveTo(top.x, top.y)
        lineTo(tr.x, tr.y)
        lineTo(right.x, right.y)
        lineTo(br.x, br.y)
        lineTo(bottom.x, bottom.y)
        lineTo(bl.x, bl.y)
        lineTo(left.x, left.y)
        lineTo(tl.x, tl.y)
        close()
    }
    drawPath(
        path = outline,
        color = inkOutline,
        style = Stroke(width = (radius * 0.24f).coerceAtLeast(1.6f), join = StrokeJoin.Round),
    )
    drawPath(
        path = outline,
        color = goldRim,
        style = Stroke(width = (radius * 0.14f).coerceAtLeast(1.0f), join = StrokeJoin.Round),
    )
    drawCircle(color = Color.White, radius = (radius * 0.14f).coerceAtLeast(1.0f), center = center)
}
