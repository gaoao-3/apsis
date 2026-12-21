package dev.keycode.app.ui.components

import android.Manifest
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import dev.keycode.app.R
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import dev.keycode.app.ui.theme.MotionTokens
import dev.keycode.app.voice.VoiceConfig
import dev.keycode.app.voice.VoiceEngineMode
import dev.keycode.app.voice.VoiceInputController
import dev.keycode.app.voice.VoicePhase
import dev.keycode.app.voice.VoiceSessionState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.sin

class VoiceInputHandle(
    val state: State<VoiceSessionState>,
    val startWithPermission: (locked: Boolean) -> Unit,
    val lock: () -> Unit,
    val setCancelling: (Boolean) -> Unit,
    val finishAndCommit: (forceSend: Boolean?) -> Unit,
    val retryTranscription: () -> Unit,
    val cancel: () -> Unit,
)

@Composable
fun rememberVoiceInputHandle(
    config: VoiceConfig,
    onCommitText: (text: String, autoSend: Boolean) -> Unit,
): VoiceInputHandle {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val latestConfig by rememberUpdatedState(config)
    val latestOnCommit by rememberUpdatedState(onCommitText)

    val controller = remember(context) {
        VoiceInputController(
            context = context.applicationContext,
            scope = scope,
            configProvider = { latestConfig },
            onCommitText = { spoken, autoSend -> latestOnCommit(spoken, autoSend) },
        )
    }

    DisposableEffect(controller) {
        onDispose { controller.release() }
    }

    var pendingStartLocked by remember { mutableStateOf<Boolean?>(null) }
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val locked = pendingStartLocked
        pendingStartLocked = null
        if (granted && locked != null) {
            controller.start(locked = locked)
        } else if (!granted) {
            Toast.makeText(context, "需要麦克风权限才能使用语音输入", Toast.LENGTH_SHORT).show()
        }
    }

    val sessionState = controller.state.collectAsState()

    val startWithPermission: (Boolean) -> Unit = remember(controller, context) {
        { locked ->
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO,
            ) == PackageManager.PERMISSION_GRANTED
            if (granted) {
                controller.start(locked = locked)
            } else {
                pendingStartLocked = locked
                permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        }
    }

    return remember(controller, sessionState, startWithPermission) {
        VoiceInputHandle(
            state = sessionState,
            startWithPermission = startWithPermission,
            lock = { controller.lock() },
            setCancelling = { controller.setCancelling(it) },
            finishAndCommit = { controller.finishAndCommit(it) },
            retryTranscription = { controller.retryTranscription() },
            cancel = { controller.cancel() },
        )
    }
}

/**
 * 悬浮在输入框正上方的液态玻璃语音预览浮岛：
 * - 实时流式展示已识别与进行中文本
 * - 长按态提示「左滑取消 · 上滑锁定」与危险取消红态
 * - 转写中 / 失败态提供一键重试与关闭
 */
@Composable
fun VoiceFloatingPreviewIsland(
    voiceState: VoiceSessionState,
    engineMode: VoiceEngineMode,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    val dark = palette.canvas.luminance() < 0.18f
    val showIsland = voiceState.isActive

    AnimatedVisibility(
        visible = showIsland,
        enter = fadeIn(MotionTokens.FadeTween) +
            expandVertically(expandFrom = Alignment.Bottom, animationSpec = MotionTokens.SheetExpandSpring) +
            scaleIn(initialScale = 0.95f, animationSpec = MotionTokens.ScaleRevealSpring),
        exit = fadeOut(MotionTokens.ExitFadeTween) +
            shrinkVertically(shrinkTowards = Alignment.Bottom, animationSpec = MotionTokens.SheetCollapseSpring),
        modifier = modifier,
    ) {
        val accentTint = when {
            voiceState.phase == VoicePhase.ERROR || voiceState.isCancelling -> palette.danger
            else -> palette.accent
        }
        val borderColorState = animateColorAsState(
            targetValue = accentTint.copy(alpha = if (dark) 0.42f else 0.34f),
            animationSpec = tween(180),
            label = "voice-island-border",
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 8.dp)
                .liquidGlassPill(
                    shape = RoundedCornerShape(20.dp),
                    dark = dark,
                    baseColor = palette.card,
                )
                .drawBehind {
                    val r = 20.dp.toPx()
                    drawRoundRect(
                        color = borderColorState.value,
                        cornerRadius = CornerRadius(r, r),
                        style = Stroke(width = 0.75.dp.toPx()),
                    )
                }
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            // Top status row: pulsing status dot + engine badge + gesture hint / lock badge
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    when (voiceState.phase) {
                        VoicePhase.LISTENING -> {
                            RunningPulse(
                                color = if (voiceState.isCancelling) palette.danger else palette.accent,
                                size = 7.dp,
                            )
                        }
                        VoicePhase.TRANSCRIBING -> {
                            CircularProgressIndicator(
                                strokeWidth = 1.8.dp,
                                color = palette.accent,
                                modifier = Modifier.size(11.dp),
                            )
                        }
                        VoicePhase.ERROR -> {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(palette.danger),
                            )
                        }
                        VoicePhase.IDLE -> Unit
                    }
                    Text(
                        text = when {
                            voiceState.isCancelling -> "松开取消本次录音"
                            voiceState.phase == VoicePhase.TRANSCRIBING -> "正在转写语音…"
                            voiceState.phase == VoicePhase.ERROR -> "语音识别未完成"
                            voiceState.isLocked -> "持续听写中"
                            else -> "按住说话中"
                        },
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = if (voiceState.isCancelling || voiceState.phase == VoicePhase.ERROR) {
                            palette.danger
                        } else {
                            palette.foreground
                        },
                    )
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(palette.accent.copy(alpha = if (dark) 0.16f else 0.11f))
                            .padding(horizontal = 7.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = voiceState.engineBadge,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Medium),
                            color = palette.accent,
                        )
                    }
                }

                if (voiceState.phase == VoicePhase.LISTENING && !voiceState.isLocked && !voiceState.isCancelling) {
                    Text(
                        text = "← 取消 · ↑ 锁定",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.mutedText,
                    )
                } else if (voiceState.phase == VoicePhase.LISTENING && voiceState.isLocked) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Lock,
                            contentDescription = null,
                            tint = palette.mutedText,
                            modifier = Modifier.size(11.dp),
                        )
                        Text(
                            text = "免提已锁定",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.mutedText,
                        )
                    }
                }
            }

            // Body content: live transcript, Whisper capture hint, or error + retry
            when (voiceState.phase) {
                VoicePhase.LISTENING -> {
                    val live = voiceState.liveTranscript
                    if (live.isNotBlank()) {
                        val textScroll = rememberScrollState()
                        LaunchedEffect(live) {
                            textScroll.animateScrollTo(textScroll.maxValue)
                        }
                        Text(
                            text = live,
                            style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 20.sp),
                            color = palette.foreground,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 96.dp)
                                .verticalScroll(textScroll),
                        )
                    } else if (engineMode == VoiceEngineMode.LOCAL_MODEL) {
                        Text(
                            text = if (voiceState.isLocked) {
                                "正在本地采集高清人声，说完点右侧 ✓ 立即离线转写"
                            } else {
                                "松开即刻手机端离线转写，零联网延迟"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.secondaryText,
                        )
                    } else if (engineMode == VoiceEngineMode.WHISPER_API) {
                        Text(
                            text = if (voiceState.isLocked) {
                                "正在采集 16kHz 高清人声，说完后点右侧 ✓ 立即转写"
                            } else {
                                "松开即刻上传转写，支持中英代码混排"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.secondaryText,
                        )
                    } else {
                        Text(
                            text = "请开始说话，识别结果将实时显示在这里…",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.mutedText,
                        )
                    }
                }
                VoicePhase.TRANSCRIBING -> {
                    Text(
                        text = if (engineMode == VoiceEngineMode.LOCAL_MODEL) {
                            "已录制 ${formatVoiceElapsed(voiceState.elapsedMs)}，正在手机端本地离线转写…"
                        } else {
                            "已录制 ${formatVoiceElapsed(voiceState.elapsedMs)}，正在生成带标点文本…"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.secondaryText,
                    )
                }
                VoicePhase.ERROR -> {
                    Text(
                        text = voiceState.errorMessage ?: "识别失败，请重试",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.danger,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (voiceState.hasRetryableAudio) {
                            Row(
                                modifier = Modifier
                                    .springPress(0.94f)
                                    .clip(CircleShape)
                                    .background(palette.accent.copy(alpha = if (dark) 0.20f else 0.14f))
                                    .border(0.75.dp, palette.accent.copy(alpha = 0.35f), CircleShape)
                                    .clickable(onClick = onRetry)
                                    .padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = null,
                                    tint = palette.accent,
                                    modifier = Modifier.size(13.dp),
                                )
                                Text(
                                    text = "重试转写",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = palette.accent,
                                )
                            }
                        }
                        Box(
                            modifier = Modifier
                                .springPress(0.94f)
                                .clip(CircleShape)
                                .background(palette.cardAlt)
                                .clickable(onClick = onDismiss)
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                        ) {
                            Text(
                                text = "关闭",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                                color = palette.secondaryText,
                            )
                        }
                    }
                }
                VoicePhase.IDLE -> Unit
            }
        }
    }
}

/**
 * 28 柱动态声纹波形（Canvas 零额外布局开销，平滑呼吸底噪 + 实时 RMS 振幅驱动）。
 */
@Composable
fun VoiceWaveformCanvas(
    amplitudes: List<Float>,
    isCancelling: Boolean,
    isTranscribing: Boolean,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    val dark = palette.canvas.luminance() < 0.18f
    val infinite = rememberInfiniteTransition(label = "voice-wave-breath")
    val phaseState = infinite.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (isTranscribing) 950 else 1800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "voice-wave-phase",
    )

    val primaryColor by animateColorAsState(
        targetValue = if (isCancelling) palette.danger else palette.accent,
        animationSpec = tween(160),
        label = "voice-wave-color",
    )
    val secondaryColor = if (isCancelling) {
        palette.danger.copy(alpha = 0.65f)
    } else if (dark) {
        Color(0xFFB794F4)
    } else {
        Color(0xFF7C3AED)
    }

    // 缓存渐变 Brush，并将 120Hz 相位读取严格延迟到 onDrawBehind，消除每帧对象分配与组合重组
    Spacer(
        modifier = modifier.drawWithCache {
            val brush = Brush.horizontalGradient(listOf(primaryColor, secondaryColor, primaryColor))
            onDrawBehind {
                val phase = phaseState.value
                val count = amplitudes.size.coerceAtLeast(1)
                val totalW = size.width
                val totalH = size.height
                val slotW = totalW / count
                val barW = (slotW * 0.52f).coerceIn(2.2.dp.toPx(), 4.dp.toPx())
                val minH = (totalH * 0.16f).coerceAtLeast(4.dp.toPx())
                val maxH = totalH * 0.94f

                for (i in 0 until count) {
                    val amp = amplitudes[i].coerceIn(0f, 1f)
                    val normPos = i.toFloat() / (count - 1).coerceAtLeast(1)
                    // 边缘衰减包络 + 柔和正弦呼吸，让波形呈现出优雅有机轮廓
                    val envelope = 0.55f + 0.45f * sin(normPos * PI).toFloat()
                    val breath = if (isTranscribing) {
                        0.28f + 0.24f * sin(phase + i * 0.42f).toFloat()
                    } else {
                        0.08f + 0.06f * sin(phase + i * 0.35f).toFloat()
                    }
                    val combined = if (isTranscribing) {
                        (breath * envelope).coerceIn(0.12f, 0.85f)
                    } else {
                        ((amp * 0.92f + breath) * envelope).coerceIn(0.08f, 1f)
                    }
                    val h = minH + (maxH - minH) * combined
                    val left = i * slotW + (slotW - barW) / 2f
                    val top = (totalH - h) / 2f
                    drawRoundRect(
                        brush = brush,
                        topLeft = Offset(left, top),
                        size = Size(barW, h),
                        cornerRadius = CornerRadius(barW / 2f, barW / 2f),
                        alpha = if (amp > 0.05f || isTranscribing) 0.95f else 0.55f,
                    )
                }
            }
        },
    )
}

/**
 * 嵌入 28dp 液态玻璃输入框底栏左侧/中部的实时声纹条（配合右侧常驻的 VoiceMicOrb 使用，
 * 确保按住说话期间 VoiceMicOrb 绝不卸载、手势追踪零中断）。
 */
@Composable
fun VoiceInlineBarCenter(
    voiceState: VoiceSessionState,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current
    val dark = palette.canvas.luminance() < 0.18f

    Row(
        modifier = modifier.height(36.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (voiceState.isLocked || voiceState.phase != VoicePhase.LISTENING) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .springPress(0.90f)
                    .clip(CircleShape)
                    .background(palette.danger.copy(alpha = if (dark) 0.18f else 0.12f))
                    .border(0.75.dp, palette.danger.copy(alpha = 0.28f), CircleShape)
                    .clickable {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onCancel()
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "取消语音",
                    tint = palette.danger,
                    modifier = Modifier.size(17.dp),
                )
            }
        }

        Row(
            modifier = Modifier
                .weight(1f)
                .height(36.dp)
                .clip(CircleShape)
                .background(
                    if (voiceState.isCancelling) {
                        palette.danger.copy(alpha = if (dark) 0.16f else 0.11f)
                    } else {
                        palette.cardAlt.copy(alpha = if (dark) 0.65f else 0.85f)
                    },
                )
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = formatVoiceElapsed(voiceState.elapsedMs),
                style = MaterialTheme.typography.labelMedium.copy(
                    fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                    fontWeight = FontWeight.SemiBold,
                    fontFeatureSettings = "tnum",
                ),
                color = if (voiceState.isCancelling) palette.danger else palette.foreground,
            )

            VoiceWaveformCanvas(
                amplitudes = voiceState.amplitudes,
                isCancelling = voiceState.isCancelling,
                isTranscribing = voiceState.phase == VoicePhase.TRANSCRIBING,
                modifier = Modifier
                    .weight(1f)
                    .height(22.dp),
            )
        }
    }
}

/** 免提锁定听写时的右侧确认操作组（✓ 填入 + 有实时文本时可一键 ↑ 发送）。 */
@Composable
fun VoiceLockedActionCluster(
    voiceState: VoiceSessionState,
    onConfirmInsert: () -> Unit,
    onConfirmSend: (() -> Unit)? = null,
) {
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current
    val showQuickSend = onConfirmSend != null && voiceState.liveTranscript.isNotBlank()

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .springPress(0.90f)
                .clip(CircleShape)
                .background(if (showQuickSend) palette.cardAlt else palette.accent)
                .clickable {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onConfirmInsert()
                },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = "完成并填入",
                tint = if (showQuickSend) palette.foreground else palette.onAccent,
                modifier = Modifier.size(19.dp),
            )
        }

        if (showQuickSend && onConfirmSend != null) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .springPress(0.90f)
                    .clip(CircleShape)
                    .background(palette.accent)
                    .clickable {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onConfirmSend()
                    },
                contentAlignment = Alignment.Center,
            ) {
                KcIcon(
                    resId = R.drawable.ic_kc_send_up,
                    size = 17.dp,
                    tint = palette.onAccent,
                )
            }
        }
    }
}

@Composable
fun VoiceTranscribingOrb() {
    val palette = LocalKeyCodePalette.current
    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(palette.accent.copy(alpha = 0.18f)),
        contentAlignment = Alignment.Center,
    ) {
        CircularProgressIndicator(
            strokeWidth = 2.dp,
            color = palette.accent,
            modifier = Modifier.size(17.dp),
        )
    }
}

/**
 * 自适应双模麦克风按钮（短按锁定免提听写 / 长按即说 + 左滑取消 + 上滑锁定）：
 * 必须在按住说话期间保持挂载，以保证 120Hz 手势追踪零中断。
 */
@Composable
fun VoiceMicOrb(
    voiceHandle: VoiceInputHandle,
    modifier: Modifier = Modifier,
    compactGhost: Boolean = false,
) {
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val voiceState by voiceHandle.state

    val isHoldRecording = voiceState.phase == VoicePhase.LISTENING && !voiceState.isLocked
    val isCancelling = voiceState.isCancelling

    val cancelThresholdPx = with(density) { -68.dp.toPx() }
    val lockThresholdPx = with(density) { -56.dp.toPx() }

    val scaleState = animateFloatAsState(
        targetValue = if (isHoldRecording) 1.18f else 1f,
        animationSpec = MotionTokens.MicroSpring,
        label = "mic-orb-scale",
    )
    val bgColorState = animateColorAsState(
        targetValue = when {
            isCancelling -> palette.danger
            isHoldRecording -> palette.accent
            compactGhost -> Color.Transparent
            else -> palette.cardAlt.copy(alpha = 0.80f)
        },
        animationSpec = tween(150),
        label = "mic-orb-bg",
    )
    val iconTint by animateColorAsState(
        targetValue = when {
            isCancelling -> Color.White
            isHoldRecording -> palette.onAccent
            compactGhost -> palette.mutedText
            else -> palette.foreground
        },
        animationSpec = tween(150),
        label = "mic-orb-tint",
    )

    val latestHandle by rememberUpdatedState(voiceHandle)
    val isY2kMic = LocalComposerStyle.current == dev.keycode.app.ui.theme.ThemePackComposerStyle.Y2K_WINDOW
    val activeMicPack = dev.keycode.app.ui.theme.LocalActiveThemePack.current
    val dslMic = activeMicPack?.layoutDsl?.chat?.composer
    val isBentoMic = dslMic != null || activeMicPack?.layoutTokens?.useBentoStudio == true
    val micCorner = if (dslMic != null) dslMic.keyCornerDp.dp else 9.dp
    val micHeight = if (dslMic != null) dslMic.keyHeightDp.dp else 30.dp
    val micShape = when {
        compactGhost -> CircleShape
        dslMic != null && !isHoldRecording -> RoundedCornerShape(micCorner)
        isBentoMic && !isHoldRecording -> RoundedCornerShape(9.dp)
        isY2kMic && !isHoldRecording -> RoundedCornerShape(13.dp)
        else -> CircleShape
    }

    Box(
        modifier = modifier
            .then(
                if (compactGhost && !isHoldRecording) {
                    Modifier.size(30.dp)
                } else if (isBentoMic && !isHoldRecording) {
                    Modifier.size(width = if (dslMic != null && dslMic.keyCornerDp >= 18) micHeight else 34.dp, height = micHeight)
                } else {
                    Modifier.size(if (isY2kMic) 38.dp else 36.dp)
                },
            )
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(micShape)
            .drawBehind {
                drawRect(
                    if (!compactGhost && isBentoMic && !isHoldRecording && !isCancelling) palette.cardAlt else bgColorState.value,
                )
            }
            .then(
                if (compactGhost) {
                    Modifier
                } else if (isBentoMic && !isHoldRecording) {
                    Modifier.border(1.dp, palette.border, micShape)
                } else if (isY2kMic) {
                    Modifier.border(
                        1.2.dp,
                        if (isHoldRecording) Color.White.copy(alpha = 0.90f) else palette.accent.copy(alpha = 0.44f),
                        micShape,
                    )
                } else {
                    Modifier
                },
            )
            .pointerInput(cancelThresholdPx, lockThresholdPx) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val startPos = down.position
                    var holdStarted = false
                    var lockedBySlide = false
                    var cancellingNow = false

                    val holdTimer = scope.launch {
                        delay(190L)
                        holdStarted = true
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        latestHandle.startWithPermission(false)
                    }

                    try {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Main)
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                break
                            }
                            if (holdStarted && !lockedBySlide) {
                                val dx = change.position.x - startPos.x
                                val dy = change.position.y - startPos.y
                                if (dy < lockThresholdPx && kotlin.math.abs(dy) > kotlin.math.abs(dx)) {
                                    lockedBySlide = true
                                    cancellingNow = false
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    latestHandle.lock()
                                } else {
                                    val shouldCancel = dx < cancelThresholdPx
                                    if (shouldCancel != cancellingNow) {
                                        cancellingNow = shouldCancel
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        latestHandle.setCancelling(shouldCancel)
                                    }
                                }
                            }
                        }
                    } finally {
                        holdTimer.cancel()
                        val stNow = latestHandle.state.value
                        if (!holdStarted) {
                            // Short tap -> Hands-free locked dictation mode
                            if (!stNow.isActive) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                latestHandle.startWithPermission(true)
                            }
                        } else if (!lockedBySlide && stNow.phase == VoicePhase.LISTENING && !stNow.isLocked) {
                            // Released from hold-to-talk
                            if (cancellingNow) {
                                latestHandle.cancel()
                            } else {
                                latestHandle.finishAndCommit(null)
                            }
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        KcIcon(
            resId = R.drawable.ic_kc_mic,
            size = 17.dp,
            tint = iconTint,
        )
    }
}

fun formatVoiceElapsed(elapsedMs: Long): String {
    val totalSec = (elapsedMs / 1000L).coerceAtLeast(0L)
    val min = totalSec / 60L
    val sec = totalSec % 60L
    return "%02d:%02d".format(min, sec)
}
