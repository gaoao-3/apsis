package dev.keycode.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Hearing
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.keycode.app.data.HubVoicePresetDto
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import dev.keycode.app.voice.DEFAULT_HUB_VOICE_PRESETS
import dev.keycode.app.voice.HubVoiceCallPhase
import dev.keycode.app.voice.HubVoiceCallUiState
import dev.keycode.app.voice.formatVoiceBitrateKbps
import java.util.Locale

private fun rgbColor(rgb: List<Int>, fallback: Color): Color {
    if (rgb.size < 3) return fallback
    return Color(rgb[0].coerceIn(0, 255), rgb[1].coerceIn(0, 255), rgb[2].coerceIn(0, 255))
}

internal fun formatCallDuration(seconds: Long): String {
    val safe = seconds.coerceAtLeast(0L)
    val mins = safe / 60L
    val secs = safe % 60L
    return String.format(Locale.US, "%02d:%02d", mins, secs)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HubVoiceCallSheet(
    threadTitle: String,
    uiState: HubVoiceCallUiState,
    voices: List<HubVoicePresetDto> = DEFAULT_HUB_VOICE_PRESETS,
    hubVoiceReady: Boolean = true,
    serverSupportsOpus: Boolean = true,
    onSelectVoice: (String) -> Unit,
    onSelectSpeed: (Float) -> Unit,
    onToggleLowBandwidth: ((Boolean) -> Unit)? = null,
    onToggleDsp: ((Boolean) -> Unit)? = null,
    onStartCall: () -> Unit,
    onHangup: () -> Unit,
    onToggleMute: () -> Unit,
    onToggleSpeaker: () -> Unit,
    onSendText: (String) -> Unit,
    onMinimize: () -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current
    val resolvedVoices = voices.ifEmpty { DEFAULT_HUB_VOICE_PRESETS }
    val activeVoice = remember(uiState.voiceName, resolvedVoices) {
        resolvedVoices.firstOrNull { it.name.equals(uiState.voiceName, ignoreCase = true) }
            ?: resolvedVoices.first()
    }
    val deepColor = remember(activeVoice) { rgbColor(activeVoice.deepRgb, Color(0xFF1E2E6C)) }
    val coreColor = remember(activeVoice) { rgbColor(activeVoice.coreRgb, Color(0xFF688EE4)) }
    val glintColor = remember(activeVoice) { rgbColor(activeVoice.glintRgb, Color(0xFFCEDEFA)) }

    var showTextInput by remember { mutableStateOf(false) }
    var draftText by remember { mutableStateOf("") }
    val transcriptListState = rememberLazyListState()

    LaunchedEffect(uiState.lines.size, uiState.lines.lastOrNull()?.text) {
        if (uiState.lines.isNotEmpty()) {
            transcriptListState.animateScrollToItem(uiState.lines.lastIndex)
        }
    }

    ApsisModalBottomSheet(
        onDismissRequest = {
            if (uiState.isLive) onMinimize() else onDismiss()
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 18.dp)
                .padding(bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(
                                    when (uiState.phase) {
                                        HubVoiceCallPhase.LISTENING, HubVoiceCallPhase.SPEAKING -> palette.success
                                        HubVoiceCallPhase.CONNECTING, HubVoiceCallPhase.RETRYING -> palette.warning
                                        HubVoiceCallPhase.ERROR -> palette.danger
                                        else -> palette.mutedText
                                    },
                                ),
                        )
                        Text(
                            text = "Hub 实时语音通话",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.foreground,
                        )
                        if (uiState.isLive) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(palette.well)
                                    .border(0.75.dp, palette.hairline, RoundedCornerShape(999.dp))
                                    .padding(horizontal = 8.dp, vertical = 2.5.dp),
                            ) {
                                Text(
                                    text = formatCallDuration(uiState.elapsedSeconds),
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFeatureSettings = "tnum",
                                        fontWeight = FontWeight.SemiBold,
                                    ),
                                    color = palette.foreground,
                                )
                                uiState.rttMs?.let { rtt ->
                                    Text(
                                        text = "· ${rtt}ms",
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = 10.sp,
                                            fontFeatureSettings = "tnum",
                                        ),
                                        color = when {
                                            rtt < 120L -> palette.success
                                            rtt < 300L -> palette.warning
                                            else -> palette.danger
                                        },
                                    )
                                }
                            }
                        }
                    }
                    Text(
                        text = uiState.statusMessage ?: threadTitle.ifBlank { "当前 Hub 会话" },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (uiState.phase == HubVoiceCallPhase.ERROR) palette.danger else palette.mutedText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    if (uiState.isLive) {
                        IconButton(onClick = onMinimize) {
                            Icon(
                                imageVector = Icons.Rounded.KeyboardArrowDown,
                                contentDescription = "最小化为悬浮条",
                                tint = palette.secondaryText,
                            )
                        }
                    }
                    IconButton(onClick = { if (uiState.isLive) onMinimize() else onDismiss() }) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "关闭",
                            tint = palette.secondaryText,
                        )
                    }
                }
            }

            // Animated Voice Orb (pure luminous 3-stop orb + crisp caption underneath for high contrast)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 2.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                HubVoiceAnimatedOrb(
                    deepColor = deepColor,
                    coreColor = coreColor,
                    glintColor = glintColor,
                    phase = uiState.phase,
                    energy = maxOf(uiState.micLevel, uiState.agentLevel),
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = activeVoice.name,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = palette.foreground,
                    )
                    if (activeVoice.toneLabel.isNotBlank()) {
                        Text(
                            text = activeVoice.toneLabel,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                            color = coreColor,
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(coreColor.copy(alpha = 0.14f))
                                .border(0.6.dp, coreColor.copy(alpha = 0.32f), RoundedCornerShape(999.dp))
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                    if (uiState.isLive) {
                        val isOpus = uiState.negotiatedCodec.equals("opus", ignoreCase = true)
                        val badgeAccent = if (isOpus) palette.success else palette.secondaryText
                        Text(
                            text = uiState.transportBadgeLabel,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.sp,
                                fontFeatureSettings = "tnum",
                                fontWeight = FontWeight.Medium,
                            ),
                            color = badgeAccent,
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(if (isOpus) palette.success.copy(alpha = 0.12f) else palette.well)
                                .border(
                                    0.6.dp,
                                    if (isOpus) palette.success.copy(alpha = 0.35f) else palette.hairline,
                                    RoundedCornerShape(999.dp),
                                )
                                .padding(horizontal = 7.dp, vertical = 2.dp),
                        )
                    }
                }
                if (uiState.isLive) {
                    HubVoiceBitratePill(
                        uplinkKbps = uiState.uplinkKbps,
                        downlinkKbps = uiState.downlinkKbps,
                    )
                }
            }

            // AskQuestion voice progress banner
            uiState.activeAskQuestion?.let { aq ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(palette.accentSoft)
                        .border(0.75.dp, palette.accent.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Rounded.GraphicEq, contentDescription = null, tint = palette.accent, modifier = Modifier.size(16.dp))
                    Text(
                        text = "语音交互确认（步骤 #${aq.cascadeStepIndex} · 已答 ${aq.answers.size} 项）— 可直接口头回答",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.foreground,
                    )
                }
            }

            // Live Bilingual Teleprompter
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 92.dp, max = 168.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(palette.card)
                    .border(0.75.dp, palette.hairline, RoundedCornerShape(14.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            ) {
                if (uiState.lines.isEmpty()) {
                    Text(
                        text = if (uiState.isLive) {
                            "实时字幕就绪——支持随时插话打断（Barge-in），对话内容同步写入主会话。"
                        } else if (!hubVoiceReady) {
                            "本机 Hub 语音服务暂未就绪，请检查宿主机 `agy --hub` 状态。"
                        } else {
                            "选择音色后点击下方「开始通话」，即可与当前 Hub 会话全双工实时语音协作。"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.mutedText,
                        modifier = Modifier.align(Alignment.CenterStart),
                    )
                } else {
                    LazyColumn(
                        state = transcriptListState,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        contentPadding = PaddingValues(vertical = 2.dp),
                    ) {
                        items(uiState.lines, key = { it.id }) { line ->
                            val isUser = line.speaker == "user"
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.Top,
                            ) {
                                Text(
                                    text = if (isUser) "你" else activeVoice.name,
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = if (isUser) palette.mutedText else coreColor,
                                    maxLines = 1,
                                    modifier = Modifier.widthIn(min = 34.dp),
                                )
                                Text(
                                    text = line.text,
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        fontStyle = if (line.interim) FontStyle.Italic else FontStyle.Normal,
                                    ),
                                    color = if (line.interim) palette.mutedText else palette.foreground,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }
            }

            // 9-Voice Picker Row
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "音色（9 款官方声线）",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.mutedText,
                    )
                    // Playback Speed Pills
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        listOf(0.8f to "0.8×", 1.0f to "1.0×", 1.25f to "1.25×", 1.5f to "1.5×").forEach { (spd, lbl) ->
                            val picked = kotlin.math.abs(uiState.playbackSpeed - spd) < 0.05f
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (picked) palette.selected else palette.well)
                                    .border(0.75.dp, if (picked) palette.border else palette.hairline, RoundedCornerShape(6.dp))
                                    .clickable {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onSelectSpeed(spd)
                                    }
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                            ) {
                                Text(
                                    text = lbl,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 10.sp,
                                        fontFeatureSettings = "tnum",
                                        fontWeight = if (picked) FontWeight.SemiBold else FontWeight.Normal,
                                    ),
                                    color = if (picked) palette.foreground else palette.mutedText,
                                )
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    resolvedVoices.forEach { preset ->
                        val selected = preset.name.equals(activeVoice.name, ignoreCase = true)
                        val dotColor = rgbColor(preset.coreRgb, palette.accent)
                        val pillShape = RoundedCornerShape(10.dp)
                        Row(
                            modifier = Modifier
                                .clip(pillShape)
                                .background(if (selected) palette.selected else palette.well)
                                .border(
                                    0.75.dp,
                                    if (selected) dotColor.copy(alpha = 0.7f) else palette.hairline,
                                    pillShape,
                                )
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onSelectVoice(preset.name)
                                }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(dotColor),
                            )
                            Text(
                                text = preset.name,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                ),
                                color = if (selected) palette.foreground else palette.secondaryText,
                            )
                        }
                    }
                }

                // Low-Bandwidth Opus + Rust Mic DSP Controls
                if (onToggleLowBandwidth != null || onToggleDsp != null) {
                    val canUseOpus = uiState.opusSupportedOnDevice && serverSupportsOpus
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (onToggleLowBandwidth != null) {
                            val active = canUseOpus && uiState.lowBandwidthOpus
                            val pillShape = RoundedCornerShape(8.dp)
                            Row(
                                modifier = Modifier
                                    .clip(pillShape)
                                    .background(if (active) palette.success.copy(alpha = 0.13f) else palette.well)
                                    .border(
                                        0.75.dp,
                                        if (active) palette.success.copy(alpha = 0.42f) else palette.hairline,
                                        pillShape,
                                    )
                                    .clickable(enabled = canUseOpus) {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onToggleLowBandwidth(!uiState.lowBandwidthOpus)
                                    }
                                    .padding(horizontal = 9.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(if (active) palette.success else palette.mutedText.copy(alpha = 0.45f)),
                                )
                                Text(
                                    text = when {
                                        !uiState.opusSupportedOnDevice -> "Opus（需 Android 10+）"
                                        !serverSupportsOpus -> "Opus（宿主机未启用）"
                                        active -> "Opus 省流 · 15×"
                                        else -> "无损 PCM"
                                    },
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 10.5.sp,
                                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                    ),
                                    color = if (active) palette.foreground else palette.mutedText,
                                )
                            }
                        }
                        if (onToggleDsp != null) {
                            val active = uiState.dspEnabled
                            val pillShape = RoundedCornerShape(8.dp)
                            Row(
                                modifier = Modifier
                                    .clip(pillShape)
                                    .background(if (active) palette.selected else palette.well)
                                    .border(
                                        0.75.dp,
                                        if (active) palette.border else palette.hairline,
                                        pillShape,
                                    )
                                    .clickable {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onToggleDsp(!uiState.dspEnabled)
                                    }
                                    .padding(horizontal = 9.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(if (active) coreColor else palette.mutedText.copy(alpha = 0.45f)),
                                )
                                Text(
                                    text = if (active) "Rust DSP 降噪" else "关闭 DSP",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 10.5.sp,
                                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                    ),
                                    color = if (active) palette.foreground else palette.mutedText,
                                )
                            }
                        }
                    }
                }
            }

            // Optional Text-Into-Call Quick Input
            AnimatedVisibility(visible = showTextInput && uiState.isLive) {
                val shape = RoundedCornerShape(11.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(shape)
                        .background(palette.well)
                        .border(0.75.dp, palette.hairline, shape)
                        .padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(modifier = Modifier.weight(1f)) {
                        if (draftText.isEmpty()) {
                            Text(
                                text = "在通话中发送文字指令…",
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.mutedText,
                            )
                        }
                        BasicTextField(
                            value = draftText,
                            onValueChange = { draftText = it },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodySmall.copy(color = palette.foreground),
                            cursorBrush = SolidColor(palette.accent),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                            keyboardActions = KeyboardActions(
                                onSend = {
                                    if (draftText.isNotBlank()) {
                                        onSendText(draftText)
                                        draftText = ""
                                    }
                                },
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    IconButton(
                        enabled = draftText.isNotBlank(),
                        onClick = {
                            onSendText(draftText)
                            draftText = ""
                        },
                        modifier = Modifier.size(30.dp),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Send,
                            contentDescription = "发送文字",
                            tint = if (draftText.isNotBlank()) palette.accent else palette.mutedText,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }

            // Bottom Call Controls Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Speaker / Earpiece / Headset
                VoiceRoundControlButton(
                    icon = if (uiState.speakerOn) Icons.AutoMirrored.Rounded.VolumeUp else Icons.Rounded.Hearing,
                    label = uiState.audioRouteLabel.ifBlank { if (uiState.speakerOn) "扬声器" else "听筒" },
                    active = uiState.speakerOn,
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onToggleSpeaker()
                    },
                )

                // Mute / Unmute
                VoiceRoundControlButton(
                    icon = if (uiState.muted) Icons.Rounded.MicOff else Icons.Rounded.Mic,
                    label = if (uiState.muted) "已静音" else "麦克风",
                    active = uiState.muted,
                    dangerTint = uiState.muted,
                    enabled = uiState.isLive,
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onToggleMute()
                    },
                )

                // Primary Call / Hangup Button (fixed 60dp icon slot aligns all 4 labels on one crisp baseline)
                val isLive = uiState.isLive
                val primaryBg = if (isLive) palette.danger else coreColor
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Box(
                        modifier = Modifier.size(60.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(58.dp)
                                .shadow(if (isLive) 8.dp else 6.dp, CircleShape, ambientColor = primaryBg, spotColor = primaryBg)
                                .clip(CircleShape)
                                .background(primaryBg)
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    if (isLive) onHangup() else onStartCall()
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = if (isLive) Icons.Rounded.CallEnd else Icons.Rounded.Call,
                                contentDescription = if (isLive) "挂断" else "开始通话",
                                tint = Color.White,
                                modifier = Modifier.size(25.dp),
                            )
                        }
                    }
                    Text(
                        text = when {
                            isLive -> "挂断"
                            uiState.phase == HubVoiceCallPhase.ERROR -> "重新连接"
                            else -> "开始通话"
                        },
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold, fontSize = 11.sp),
                        color = if (isLive) palette.danger else palette.foreground,
                    )
                }

                // Keyboard text-inject toggle
                VoiceRoundControlButton(
                    icon = Icons.Rounded.Keyboard,
                    label = "文字",
                    active = showTextInput,
                    enabled = uiState.isLive,
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        showTextInput = !showTextInput
                    },
                )
            }
        }
    }
}

@Composable
private fun HubVoiceAnimatedOrb(
    deepColor: Color,
    coreColor: Color,
    glintColor: Color,
    phase: HubVoiceCallPhase,
    energy: Float,
) {
    val active = LocalRunningAnimationsActive.current
    val breathState = if (active) {
        val infinite = rememberInfiniteTransition(label = "voice-orb-idle")
        infinite.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 2400, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "voice-orb-breath",
        )
    } else {
        null
    }
    val smoothEnergyState = animateFloatAsState(
        targetValue = energy.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 85),
        label = "voice-orb-energy",
    )
    val isLive =
        phase == HubVoiceCallPhase.LISTENING ||
            phase == HubVoiceCallPhase.SPEAKING ||
            phase == HubVoiceCallPhase.CONNECTING ||
            phase == HubVoiceCallPhase.RETRYING

    Spacer(
        modifier = Modifier
            .size(144.dp)
            .drawWithCache {
                val center = Offset(size.width / 2f, size.height / 2f)
                val baseRadius = size.minDimension * 0.27f
                val maxOuterR = (baseRadius + 44.5.dp.toPx()).coerceAtLeast(1f)
                val outerGlowBrush = Brush.radialGradient(
                    colors = listOf(coreColor, Color.Transparent),
                    center = Offset.Zero,
                    radius = maxOuterR,
                )
                val coreBrush = Brush.radialGradient(
                    colors = listOf(glintColor, coreColor, deepColor),
                    center = Offset(-baseRadius * 0.30f, -baseRadius * 0.26f),
                    radius = (baseRadius * 1.45f).coerceAtLeast(1f),
                )
                val rimColor = glintColor.copy(alpha = 0.38f)
                val rimStroke = Stroke(width = 0.9.dp.toPx())
                val dp3 = 3.dp.toPx()
                val dp4_5 = 4.5.dp.toPx()
                val dp5 = 5.dp.toPx()
                val dp10 = 10.dp.toPx()
                val dp18 = 18.dp.toPx()
                val dp22 = 22.dp.toPx()
                val dp1_1 = 1.1.dp.toPx()
                val dp1_4 = 1.4.dp.toPx()

                onDrawBehind {
                    val breath = breathState?.value ?: 0.5f
                    val smoothEnergy = smoothEnergyState.value
                    val pulseBoost = if (!isLive) {
                        breath * dp3
                    } else {
                        (breath * dp4_5) + (smoothEnergy * dp18)
                    }
                    val outerR = baseRadius + pulseBoost + dp22
                    val outerScale = (outerR / maxOuterR).coerceAtLeast(0.01f)
                    val outerAlpha = (0.28f + smoothEnergy * 0.24f).coerceIn(0f, 1f)
                    val ringR = baseRadius + pulseBoost * 0.7f + dp10
                    val orbRadius = baseRadius + smoothEnergy * dp5
                    val orbScale = (orbRadius / baseRadius.coerceAtLeast(1f)).coerceAtLeast(0.01f)

                    // Outer soft radial glow (cached brush + GPU transform, 0 per-frame Brush alloc)
                    withTransform({
                        translate(left = center.x, top = center.y)
                        scale(scaleX = outerScale, scaleY = outerScale, pivot = Offset.Zero)
                    }) {
                        drawCircle(
                            brush = outerGlowBrush,
                            radius = maxOuterR,
                            center = Offset.Zero,
                            alpha = outerAlpha,
                        )
                    }

                    // Crisp acoustic wave ring when live
                    if (isLive) {
                        drawCircle(
                            color = glintColor.copy(alpha = (0.22f + smoothEnergy * 0.35f).coerceIn(0f, 1f)),
                            radius = ringR,
                            center = center,
                            style = Stroke(width = dp1_1 + smoothEnergy * dp1_4),
                        )
                    }

                    // Main pure 3-stop luminous voice orb (cached brush + subtle breathing tilt)
                    withTransform({
                        translate(left = center.x, top = center.y)
                        scale(scaleX = orbScale, scaleY = orbScale, pivot = Offset.Zero)
                        rotate(degrees = (breath - 0.5f) * 14f, pivot = Offset.Zero)
                    }) {
                        drawCircle(
                            brush = coreBrush,
                            radius = baseRadius,
                            center = Offset.Zero,
                        )
                    }

                    // Subtle specular glass rim
                    drawCircle(
                        color = rimColor,
                        radius = orbRadius,
                        center = center,
                        style = rimStroke,
                    )
                }
            },
    )
}

@Composable
private fun VoiceRoundControlButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    active: Boolean,
    dangerTint: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val bg = when {
        !enabled -> palette.well.copy(alpha = 0.5f)
        dangerTint -> palette.dangerSoft
        active -> palette.selected
        else -> palette.well
    }
    val fg = when {
        !enabled -> palette.mutedText.copy(alpha = 0.45f)
        dangerTint -> palette.danger
        active -> palette.foreground
        else -> palette.secondaryText
    }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(
            modifier = Modifier.size(60.dp),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(CircleShape)
                    .background(bg)
                    .border(0.75.dp, if (active) palette.border else palette.hairline, CircleShape)
                    .clickable(enabled = enabled, onClick = onClick),
                contentAlignment = Alignment.Center,
            ) {
                Icon(imageVector = icon, contentDescription = label, tint = fg, modifier = Modifier.size(20.dp))
            }
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
            color = fg,
        )
    }
}

@Composable
private fun HubVoiceBitratePill(
    uplinkKbps: Float,
    downlinkKbps: Float,
    compact: Boolean = false,
) {
    val palette = LocalKeyCodePalette.current
    val rateSize = if (compact) 9.5.sp else 10.sp
    val unitSize = if (compact) 9.sp else 9.5.sp
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (compact) 3.5.dp else 5.dp),
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(palette.well)
            .border(0.6.dp, palette.hairline, RoundedCornerShape(999.dp))
            .padding(
                horizontal = if (compact) 6.5.dp else 9.dp,
                vertical = if (compact) 1.5.dp else 2.5.dp,
            ),
    ) {
        Text(
            text = "↑ ${formatVoiceBitrateKbps(uplinkKbps)}",
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = rateSize,
                fontFeatureSettings = "tnum",
            ),
            color = palette.accent,
            maxLines = 1,
            softWrap = false,
        )
        Text(
            text = "/",
            style = MaterialTheme.typography.labelSmall.copy(fontSize = rateSize),
            color = palette.mutedText.copy(alpha = 0.5f),
            maxLines = 1,
        )
        Text(
            text = "↓ ${formatVoiceBitrateKbps(downlinkKbps)}",
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = rateSize,
                fontFeatureSettings = "tnum",
            ),
            color = palette.success,
            maxLines = 1,
            softWrap = false,
        )
        Text(
            text = "kbps",
            style = MaterialTheme.typography.labelSmall.copy(fontSize = unitSize),
            color = palette.mutedText,
            maxLines = 1,
            softWrap = false,
        )
    }
}

/**
 * Floating minimized call pill docked below the chat top bar while the user inspects diffs/code mid-call.
 */
@Composable
fun HubVoiceCallMiniPill(
    uiState: HubVoiceCallUiState,
    onExpand: () -> Unit,
    onToggleMute: () -> Unit,
    onHangup: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    val voicePreset = remember(uiState.voiceName) {
        DEFAULT_HUB_VOICE_PRESETS.firstOrNull { it.name.equals(uiState.voiceName, ignoreCase = true) }
            ?: DEFAULT_HUB_VOICE_PRESETS.first()
    }
    val coreColor = remember(voicePreset) { rgbColor(voicePreset.coreRgb, palette.accent) }
    val snippet = uiState.lines.lastOrNull()?.text?.takeIf { it.isNotBlank() }
    val shape = RoundedCornerShape(if (snippet != null) 22.dp else 999.dp)
    Row(
        modifier = modifier
            .shadow(10.dp, shape, ambientColor = coreColor.copy(alpha = 0.35f), spotColor = Color.Black.copy(alpha = 0.55f))
            .clip(shape)
            .background(palette.canvas)
            .background(palette.card.copy(alpha = 0.96f))
            .border(0.9.dp, coreColor.copy(alpha = 0.52f), shape)
            .clickable(onClick = onExpand)
            .padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val dotColor = when {
            uiState.muted || uiState.phase == HubVoiceCallPhase.RETRYING -> palette.warning
            uiState.phase == HubVoiceCallPhase.SPEAKING -> palette.success
            else -> coreColor
        }
        Box(
            modifier = Modifier
                .size(9.dp)
                .clip(CircleShape)
                .background(dotColor),
        )
        Column(
            modifier = Modifier.weight(1f, fill = false),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = "${uiState.voiceName} · ${formatCallDuration(uiState.elapsedSeconds)}",
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = FontWeight.SemiBold,
                        fontFeatureSettings = "tnum",
                    ),
                    color = palette.foreground,
                    maxLines = 1,
                    softWrap = false,
                )
                HubVoiceBitratePill(
                    uplinkKbps = uiState.uplinkKbps,
                    downlinkKbps = uiState.downlinkKbps,
                    compact = true,
                )
            }
            if (snippet != null) {
                Text(
                    text = snippet,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                    color = palette.mutedText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(CircleShape)
                .background(if (uiState.muted) palette.dangerSoft else palette.well)
                .border(0.6.dp, palette.hairline, CircleShape)
                .clickable(onClick = onToggleMute),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (uiState.muted) Icons.Rounded.MicOff else Icons.Rounded.Mic,
                contentDescription = "静音切换",
                tint = if (uiState.muted) palette.danger else palette.foreground,
                modifier = Modifier.size(15.dp),
            )
        }
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(CircleShape)
                .background(palette.danger)
                .clickable(onClick = onHangup),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.CallEnd,
                contentDescription = "挂断通话",
                tint = Color.White,
                modifier = Modifier.size(15.dp),
            )
        }
    }
}
