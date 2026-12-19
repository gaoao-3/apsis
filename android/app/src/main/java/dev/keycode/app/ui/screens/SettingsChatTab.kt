package dev.keycode.app.ui.screens

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.speech.SpeechRecognizer
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Analytics
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Chat
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.keycode.app.BuildConfig
import dev.keycode.app.data.ConnectionState
import dev.keycode.app.data.KeyCodeStore
import dev.keycode.app.data.formatSelectedTitleModelSummary
import dev.keycode.app.data.groupTitleCandidatesByAgent
import dev.keycode.app.data.matchesSelectedTitleCandidate
import dev.keycode.app.data.ThreadTitleNamingSettings
import dev.keycode.app.data.ToolDisplayMode
import dev.keycode.app.service.NotificationHelper
import dev.keycode.app.ui.components.KeyCodeHeader
import dev.keycode.app.ui.components.StatusDot
import dev.keycode.app.ui.components.UsageQuerySheet
import dev.keycode.app.ui.theme.KeyCodePalette
import dev.keycode.app.ui.theme.LocalCodeFontFamily
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import dev.keycode.app.ui.theme.MotionTokens
import dev.keycode.app.voice.OfflineModelStatus
import dev.keycode.app.voice.OfflineVoiceModelManager
import dev.keycode.app.voice.VoiceDownloadMirror
import dev.keycode.app.voice.VoiceEngineMode
import dev.keycode.app.voice.VoiceLanguageOption
import dev.keycode.app.voice.VoiceWhisperPreset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

@Composable
internal fun ChatTab(
    prefs: dev.keycode.app.data.AppPreferences,
    scope: CoroutineScope,
    store: KeyCodeStore,
    onNavigateToWorktrees: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val listItemColors = editorialListItemColors()
    val haptic = LocalHapticFeedback.current
    val context = LocalContext.current
    val state by store.state.collectAsState()
    val titleNaming = state.titleNaming
    val candidates = state.titleCandidateModels
    var showTitleModelDialog by remember { mutableStateOf(false) }
    var promptDraft by remember(titleNaming.customPrompt) {
        mutableStateOf(titleNaming.customPrompt.orEmpty())
    }

    LaunchedEffect(Unit) {
        store.refreshTitleNamingSettings()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        SectionCard("会话标题命名") {
            val namingModes = listOf(
                Triple(
                    "smart",
                    "智能首句提炼（默认）",
                    "自动去除客套话、代码块与斜杠命令前缀，按句界精准提取标题。",
                ),
                Triple(
                    "model",
                    "模型自动总结",
                    "首条消息先即时生成智能标题，并在后台调用轻量大模型凝练更精准标题。",
                ),
                Triple(
                    "manual",
                    "仅手动命名",
                    "保留「新会话」占位，可随时在侧边栏菜单或重命名窗口点击“AI 总结”。",
                ),
            )
            Column(modifier = Modifier.padding(vertical = 4.dp)) {
                namingModes.forEachIndexed { index, (key, label, subtitle) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                scope.launch {
                                    store.updateTitleNamingSettings(titleNaming.copy(mode = key))
                                        .onFailure {
                                            Toast.makeText(context, it.message ?: "保存失败", Toast.LENGTH_SHORT).show()
                                        }
                                }
                            }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.bodyLarge.copy(
                                    fontWeight = if (titleNaming.mode == key) FontWeight.SemiBold else FontWeight.Normal,
                                ),
                                color = palette.foreground,
                            )
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.secondaryText,
                            )
                        }
                        RadioButton(
                            selected = titleNaming.mode == key,
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                scope.launch {
                                    store.updateTitleNamingSettings(titleNaming.copy(mode = key))
                                        .onFailure {
                                            Toast.makeText(context, it.message ?: "保存失败", Toast.LENGTH_SHORT).show()
                                        }
                                }
                            },
                            colors = RadioButtonDefaults.colors(selectedColor = palette.accent),
                        )
                    }
                    if (index < namingModes.lastIndex) {
                        HorizontalDivider(color = palette.separator.copy(alpha = 0.5f), thickness = 0.5.dp)
                    }
                }

                AnimatedVisibility(
                    visible = titleNaming.mode == "model",
                    enter = expandVertically(animationSpec = MotionTokens.ExpandSpring) + fadeIn(),
                    exit = shrinkVertically(animationSpec = MotionTokens.SheetCollapseSpring) + fadeOut(),
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        HorizontalDivider(color = palette.separator.copy(alpha = 0.5f), thickness = 0.5.dp)
                        val modelSummaryText = formatSelectedTitleModelSummary(titleNaming, candidates)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showTitleModelDialog = true }
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = "总结模型",
                                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                                    color = palette.foreground,
                                )
                                Text(
                                    text = modelSummaryText,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = palette.accent,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                contentDescription = "选择总结模型",
                                tint = palette.mutedText,
                            )
                        }

                        HorizontalDivider(color = palette.separator.copy(alpha = 0.5f), thickness = 0.5.dp)

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = "自定义总结风格（可选）",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                color = palette.foreground,
                            )
                            OutlinedTextField(
                                value = promptDraft,
                                onValueChange = { promptDraft = it },
                                singleLine = true,
                                placeholder = { Text("例如：不超过 10 字、动词开头") },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            val promptDirty = promptDraft.trim() != (titleNaming.customPrompt ?: "")
                            if (promptDirty) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.End,
                                ) {
                                    TextButton(
                                        onClick = {
                                            val nextCustom = promptDraft.trim().ifBlank { null }
                                            scope.launch {
                                                store.updateTitleNamingSettings(
                                                    titleNaming.copy(customPrompt = nextCustom),
                                                ).onSuccess {
                                                    Toast.makeText(context, "已保存标题风格", Toast.LENGTH_SHORT).show()
                                                }.onFailure {
                                                    Toast.makeText(context, it.message ?: "保存失败", Toast.LENGTH_SHORT).show()
                                                }
                                            }
                                        },
                                    ) {
                                        Text("保存风格")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (showTitleModelDialog) {
            val mono = LocalCodeFontFamily.current
            var loadingTitleModels by remember { mutableStateOf(false) }
            var selectedAgentFilter by remember { mutableStateOf<String?>(null) }
            val agentGroups = remember(candidates) { groupTitleCandidatesByAgent(candidates) }
            val visibleGroups = remember(agentGroups, selectedAgentFilter) {
                selectedAgentFilter?.let { filterKey ->
                    agentGroups.filter { it.key == filterKey }.ifEmpty { agentGroups }
                } ?: agentGroups
            }

            LaunchedEffect(showTitleModelDialog) {
                loadingTitleModels = true
                store.refreshTitleNamingSettings(hydrate = true)
                loadingTitleModels = false
            }

            AlertDialog(
                onDismissRequest = { showTitleModelDialog = false },
                title = {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Rounded.AutoAwesome, null, tint = palette.accent, modifier = Modifier.size(20.dp))
                            Text(
                                text = "选择标题总结模型",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        IconButton(
                            enabled = !loadingTitleModels,
                            onClick = {
                                scope.launch {
                                    loadingTitleModels = true
                                    store.refreshTitleNamingSettings(refresh = true)
                                        .onFailure {
                                            Toast.makeText(context, it.message ?: "刷新模型失败", Toast.LENGTH_SHORT).show()
                                        }
                                    loadingTitleModels = false
                                }
                            },
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "刷新 Agent 模型",
                                tint = palette.accent,
                            )
                        }
                    }
                },
                text = {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 420.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (loadingTitleModels) {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                        val isAuto = titleNaming.provider == null && titleNaming.modelId == null
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (isAuto) palette.accentSoft else palette.cardAlt)
                                .clickable {
                                    showTitleModelDialog = false
                                    scope.launch {
                                        store.updateTitleNamingSettings(
                                            titleNaming.copy(channelId = null, provider = null, modelId = null),
                                        )
                                    }
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "自动选择（最轻量可用模型）",
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = if (isAuto) palette.accent else palette.foreground,
                                )
                                Text(
                                    text = "优先使用已配置的 flash / mini / haiku 等快速模型",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.secondaryText,
                                )
                            }
                            RadioButton(
                                selected = isAuto,
                                onClick = {
                                    showTitleModelDialog = false
                                    scope.launch {
                                        store.updateTitleNamingSettings(
                                            titleNaming.copy(channelId = null, provider = null, modelId = null),
                                        )
                                    }
                                },
                                colors = RadioButtonDefaults.colors(selectedColor = palette.accent),
                            )
                        }

                        if (agentGroups.size > 1) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState())
                                    .padding(vertical = 2.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                FilterChip(
                                    selected = selectedAgentFilter == null,
                                    onClick = { selectedAgentFilter = null },
                                    label = { Text("全部 (${candidates.size})", maxLines = 1) },
                                )
                                agentGroups.forEach { group ->
                                    FilterChip(
                                        selected = selectedAgentFilter == group.key,
                                        onClick = { selectedAgentFilter = group.key },
                                        label = { Text("${group.label} (${group.models.size})", maxLines = 1) },
                                    )
                                }
                            }
                        }

                        if (candidates.isEmpty()) {
                            Text(
                                text = "暂未检测到可用的 Agent 或直连总结模型。请在「Agent 管理」配置 API、登录 Antigravity / Pi 或启用 Claude/Codex 渠道，点击右上角刷新试试；未配置时将自动回退智能首句提炼。",
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.secondaryText,
                                modifier = Modifier.padding(top = 6.dp),
                            )
                        } else {
                            visibleGroups.forEach { group ->
                                if (selectedAgentFilter == null && agentGroups.size > 1) {
                                    Text(
                                        text = group.label,
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                        color = palette.secondaryText,
                                        modifier = Modifier.padding(start = 4.dp, top = 4.dp),
                                    )
                                }
                                group.models.forEach { cand ->
                                    val selected = matchesSelectedTitleCandidate(titleNaming, cand)
                                    val sourceTag = when (cand.source) {
                                        "pi-provider" -> "直连 API"
                                        "agy" -> "Antigravity"
                                        "pi-catalog" -> "Pi"
                                        "claude-cli" -> "Claude CLI"
                                        "codex-cli" -> "Codex CLI"
                                        else -> cand.source
                                    }
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(if (selected) palette.accentSoft else palette.cardAlt)
                                            .clickable {
                                                showTitleModelDialog = false
                                                scope.launch {
                                                    store.updateTitleNamingSettings(
                                                        titleNaming.copy(
                                                            channelId = cand.channelId,
                                                            provider = cand.provider,
                                                            modelId = cand.modelId,
                                                        ),
                                                    )
                                                }
                                            }
                                            .padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Column(
                                            modifier = Modifier.weight(1f),
                                            verticalArrangement = Arrangement.spacedBy(2.dp),
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            ) {
                                                Text(
                                                    text = cand.name.ifBlank { cand.modelId },
                                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                                    color = if (selected) palette.accent else palette.foreground,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f, fill = false),
                                                )
                                                if (cand.recommended) {
                                                    Text(
                                                        text = "推荐",
                                                        style = MaterialTheme.typography.labelSmall.copy(
                                                            fontSize = 10.sp,
                                                            fontWeight = FontWeight.SemiBold,
                                                        ),
                                                        color = palette.accent,
                                                        modifier = Modifier
                                                            .clip(RoundedCornerShape(5.dp))
                                                            .background(palette.accentSoft)
                                                            .padding(horizontal = 5.dp, vertical = 1.dp),
                                                    )
                                                }
                                            }
                                            Text(
                                                text = "$sourceTag · ${cand.provider} · ${cand.modelId}",
                                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = mono),
                                                color = palette.secondaryText,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        RadioButton(
                                            selected = selected,
                                            onClick = {
                                                showTitleModelDialog = false
                                                scope.launch {
                                                    store.updateTitleNamingSettings(
                                                        titleNaming.copy(
                                                            channelId = cand.channelId,
                                                            provider = cand.provider,
                                                            modelId = cand.modelId,
                                                        ),
                                                    )
                                                }
                                            },
                                            colors = RadioButtonDefaults.colors(selectedColor = palette.accent),
                                        )
                                    }
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showTitleModelDialog = false }) { Text("关闭") }
                },
            )
        }

        SectionCard("推理与思考过程") {
            ListItem(
                colors = listItemColors,
                headlineContent = { Text("显示模型思考过程") },
                supportingContent = { Text("展示可折叠的 Reasoning 深度思考块") },
                trailingContent = {
                    Switch(
                        checked = prefs.showThinking,
                        onCheckedChange = { scope.launch { store.prefs.setShowThinking(it) } },
                    )
                },
            )

            ListItem(
                colors = listItemColors,
                headlineContent = { Text("生成时保持屏幕常亮") },
                supportingContent = { Text("模型流式输出过程中防止手机自动熄屏") },
                trailingContent = {
                    Switch(
                        checked = prefs.keepScreenOnWhileStreaming,
                        onCheckedChange = { scope.launch { store.prefs.setKeepScreenOnWhileStreaming(it) } },
                    )
                },
            )

            ListItem(
                colors = listItemColors,
                headlineContent = { Text("待办全完成后彻底隐藏侧边标签") },
                supportingContent = { Text("开启后全部完成自动隐去；关闭则保留右侧极细绿条") },
                trailingContent = {
                    Switch(
                        checked = prefs.hideCompletedSideTodo,
                        onCheckedChange = { scope.launch { store.prefs.setHideCompletedSideTodo(it) } },
                    )
                },
            )

            ListItem(
                colors = listItemColors,
                headlineContent = { Text("子代理全完成后隐藏侧边标签") },
                supportingContent = { Text("开启后无运行中子代理时自动隐去；宿主机仍按 3 分钟空闲自动回收进程") },
                trailingContent = {
                    Switch(
                        checked = prefs.hideCompletedSideSubagents,
                        onCheckedChange = { scope.launch { store.prefs.setHideCompletedSideSubagents(it) } },
                    )
                },
            )
        }

        SectionCard("代码与差异") {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                val codeScrollState = rememberScrollState()
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(palette.chrome)
                        .then(if (prefs.codeBlockWrap) Modifier else Modifier.horizontalScroll(codeScrollState))
                        .padding(12.dp),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "1  const clientProfile = await api.users.fetchFullUserProfileWithPreferences(userId, tenantId);",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                                lineHeight = 18.sp,
                            ),
                            color = palette.accent,
                            softWrap = prefs.codeBlockWrap,
                        )
                        Text(
                            text = if (prefs.codeBlockWrap) "当前状态：已自动折行显示" else "当前状态：不换行，横向滑动查看",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                            color = palette.mutedText,
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("代码自动换行", style = MaterialTheme.typography.bodyLarge, color = palette.foreground)
                        Text("代码与差异过长时自动换行，关闭则横向平滑滚动", style = MaterialTheme.typography.bodySmall, color = palette.secondaryText)
                    }
                    Switch(
                        checked = prefs.codeBlockWrap,
                        onCheckedChange = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            scope.launch { store.prefs.setCodeBlockWrap(it) }
                        },
                    )
                }
            }
        }

        SectionCard("工具调用显示") {
            val toolModes = listOf(
                Pair(ToolDisplayMode.ALL, "全部展示"),
                Pair(ToolDisplayMode.HIDE_SUCCESS, "隐藏成功调用"),
                Pair(ToolDisplayMode.MINIMAL, "极简折叠"),
                Pair(ToolDisplayMode.ZEN, "禅模式"),
            )
            Column(modifier = Modifier.padding(vertical = 4.dp)) {
                toolModes.forEachIndexed { index, (mode, label) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                scope.launch { store.prefs.setToolDisplayMode(mode) }
                            }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.bodyLarge.copy(
                                fontWeight = if (prefs.toolDisplayMode == mode) FontWeight.SemiBold else FontWeight.Normal,
                            ),
                            color = palette.foreground,
                        )
                        RadioButton(
                            selected = prefs.toolDisplayMode == mode,
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                scope.launch { store.prefs.setToolDisplayMode(mode) }
                            },
                            colors = RadioButtonDefaults.colors(selectedColor = palette.accent),
                        )
                    }
                    if (index < toolModes.lastIndex) {
                        HorizontalDivider(color = palette.separator.copy(alpha = 0.5f), thickness = 0.5.dp)
                    }
                }
            }
        }
        Text(
            text = "控制智能体执行的命令、编辑和搜索过程展示方式。「隐藏成功」仅保留报错，「禅模式」仅展示最终回答。审批请求与错误信息始终正常显示。",
            style = MaterialTheme.typography.labelSmall,
            color = palette.mutedText,
            modifier = Modifier.padding(horizontal = 16.dp),
        )

        SectionCard("默认工作区模式") {
            Column(modifier = Modifier.padding(vertical = 4.dp)) {
                // Option 1: 当前工作目录
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            scope.launch { store.prefs.setDefaultWorkspaceMode("root") }
                        }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text("当前工作目录", style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold), color = palette.foreground)
                        Text("直接在现有工作区目录中启动新会话。", style = MaterialTheme.typography.bodySmall, color = palette.secondaryText)
                    }
                    RadioButton(
                        selected = prefs.defaultWorkspaceMode == "root",
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            scope.launch { store.prefs.setDefaultWorkspaceMode("root") }
                        },
                        colors = RadioButtonDefaults.colors(selectedColor = palette.accent),
                    )
                }

                HorizontalDivider(color = palette.separator.copy(alpha = 0.5f), thickness = 0.5.dp)

                // Option 2: 新建 Worktree
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            scope.launch { store.prefs.setDefaultWorkspaceMode("worktree") }
                        }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text("新建 Worktree", style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold), color = palette.foreground)
                        Text("为每个新会话分配独立的 Git Worktree 检出目录。", style = MaterialTheme.typography.bodySmall, color = palette.secondaryText)
                    }
                    RadioButton(
                        selected = prefs.defaultWorkspaceMode == "worktree",
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            scope.launch { store.prefs.setDefaultWorkspaceMode("worktree") }
                        },
                        colors = RadioButtonDefaults.colors(selectedColor = palette.accent),
                    )
                }

                HorizontalDivider(color = palette.separator.copy(alpha = 0.5f), thickness = 0.5.dp)

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onNavigateToWorktrees()
                        }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Worktrees 高级设置",
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.accent,
                        )
                        Text(
                            text = "远端基线跟踪、子模块策略、分支命名前缀规范",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.secondaryText,
                        )
                    }
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        contentDescription = null,
                        tint = palette.accent,
                    )
                }
            }
        }

        SectionCard("默认权限模式") {
            Column(modifier = Modifier.padding(vertical = 4.dp)) {
                // Option 1: 完全访问
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            scope.launch { store.prefs.setDefaultRuntimeMode("full-access") }
                        }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text("完全访问", style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold), color = palette.foreground)
                        Text("允许直接执行命令与文件编辑，不再逐项询问。", style = MaterialTheme.typography.bodySmall, color = palette.secondaryText)
                    }
                    RadioButton(
                        selected = prefs.defaultRuntimeMode == "full-access",
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            scope.launch { store.prefs.setDefaultRuntimeMode("full-access") }
                        },
                        colors = RadioButtonDefaults.colors(selectedColor = palette.accent),
                    )
                }

                HorizontalDivider(color = palette.separator.copy(alpha = 0.5f), thickness = 0.5.dp)

                // Option 2: 需要确认
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            scope.launch { store.prefs.setDefaultRuntimeMode("approval-required") }
                        }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text("需要确认", style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold), color = palette.foreground)
                        Text("执行命令和文件改动前会先请求确认。", style = MaterialTheme.typography.bodySmall, color = palette.secondaryText)
                    }
                    RadioButton(
                        selected = prefs.defaultRuntimeMode == "approval-required",
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            scope.launch { store.prefs.setDefaultRuntimeMode("approval-required") }
                        },
                        colors = RadioButtonDefaults.colors(selectedColor = palette.accent),
                    )
                }
            }
        }

        SectionCard("回复流式输出") {
            Column(modifier = Modifier.padding(vertical = 4.dp)) {
                // Option 1: 流式显示
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            scope.launch { store.prefs.setResponseStreamingMode("stream") }
                        }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text("按完成段落流式显示", style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold), color = palette.foreground)
                        Text("每完成一个段落或代码块即立刻渲染出来。", style = MaterialTheme.typography.bodySmall, color = palette.secondaryText)
                    }
                    RadioButton(
                        selected = prefs.responseStreamingMode == "stream",
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            scope.launch { store.prefs.setResponseStreamingMode("stream") }
                        },
                        colors = RadioButtonDefaults.colors(selectedColor = palette.accent),
                    )
                }

                HorizontalDivider(color = palette.separator.copy(alpha = 0.5f), thickness = 0.5.dp)

                // Option 2: 回合完成后显示
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            scope.launch { store.prefs.setResponseStreamingMode("complete") }
                        }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text("回合完成后显示", style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold), color = palette.foreground)
                        Text("等待智能体完整生成后再展示回复。", style = MaterialTheme.typography.bodySmall, color = palette.secondaryText)
                    }
                    RadioButton(
                        selected = prefs.responseStreamingMode == "complete",
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            scope.launch { store.prefs.setResponseStreamingMode("complete") }
                        },
                        colors = RadioButtonDefaults.colors(selectedColor = palette.accent),
                    )
                }
            }
        }
        SectionCard("键盘") {
            Column(modifier = Modifier.padding(vertical = 4.dp)) {
                Text(
                    text = "回车键行为",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.mutedText,
                    modifier = Modifier.padding(start = 16.dp, top = 8.dp, bottom = 4.dp),
                )

                // Option 1: 发送消息
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            scope.launch { store.prefs.setComposerEnterBehavior("send") }
                        }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Text(
                            text = "发送消息",
                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.foreground,
                        )
                        Text(
                            text = "按 Return 直接发送消息，Shift+Return 换行。",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.secondaryText,
                        )
                    }
                    RadioButton(
                        selected = prefs.composerEnterBehavior == "send",
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            scope.launch { store.prefs.setComposerEnterBehavior("send") }
                        },
                        colors = RadioButtonDefaults.colors(selectedColor = palette.accent),
                    )
                }

                HorizontalDivider(color = palette.separator.copy(alpha = 0.5f), thickness = 0.5.dp)

                // Option 2: 换行
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            scope.launch { store.prefs.setComposerEnterBehavior("newline") }
                        }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Text(
                            text = "换行",
                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.foreground,
                        )
                        Text(
                            text = "按 Return 换行，Ctrl+Return 发送消息。",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.secondaryText,
                        )
                    }
                    RadioButton(
                        selected = prefs.composerEnterBehavior == "newline",
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            scope.launch { store.prefs.setComposerEnterBehavior("newline") }
                        },
                        colors = RadioButtonDefaults.colors(selectedColor = palette.accent),
                    )
                }
            }
        }
        Text(
            text = "连接外接物理键盘时生效，软键盘始终保持换行。",
            style = MaterialTheme.typography.labelSmall,
            color = palette.mutedText,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 2.dp),
        )
        SectionCard("自动归结") {
            ListItem(
                colors = listItemColors,
                headlineContent = { Text("长期不活跃自动归结") },
                supportingContent = { Text("会话闲置达到设定天数后自动移至已归档列表") },
                trailingContent = {
                    Switch(
                        checked = prefs.autoArchiveInactive,
                        onCheckedChange = { scope.launch { store.prefs.setAutoArchiveInactive(it) } },
                    )
                },
            )

            if (prefs.autoArchiveInactive) {
                HorizontalDivider(color = palette.separator.copy(alpha = 0.5f), thickness = 0.5.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "不活跃天数",
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.foreground,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(palette.chrome)
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    scope.launch { store.prefs.setInactiveDays(prefs.inactiveDays - 1) }
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("-", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = palette.foreground)
                        }

                        Text(
                            text = "${prefs.inactiveDays}",
                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Bold),
                            color = palette.foreground,
                            modifier = Modifier.width(28.dp),
                            textAlign = TextAlign.Center,
                        )

                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(palette.chrome)
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    scope.launch { store.prefs.setInactiveDays(prefs.inactiveDays + 1) }
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("+", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = palette.foreground)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun VoiceSettingsTab(
    prefs: dev.keycode.app.data.AppPreferences,
    scope: CoroutineScope,
    store: KeyCodeStore,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        VoiceInputSettingsCard(
            prefs = prefs,
            scope = scope,
            store = store,
        )
    }
}

@Composable
private fun VoiceInputSettingsCard(
    prefs: dev.keycode.app.data.AppPreferences,
    scope: CoroutineScope,
    store: KeyCodeStore,
) {
    val palette = LocalKeyCodePalette.current
    val listItemColors = editorialListItemColors()
    val haptic = LocalHapticFeedback.current
    val context = LocalContext.current

    val onDeviceAvailable = remember(context) {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            runCatching { SpeechRecognizer.isOnDeviceRecognitionAvailable(context) }.getOrDefault(false)
    }
    LaunchedEffect(Unit) {
        OfflineVoiceModelManager.refreshStates(context)
    }
    val modelStatuses by OfflineVoiceModelManager.statuses.collectAsState()
    val currentEngine = VoiceEngineMode.fromId(prefs.voiceEngine)
    val currentLang = VoiceLanguageOption.fromCode(prefs.voiceLanguage)
    val activeLocalSpec = OfflineVoiceModelManager.findSpec(prefs.voiceLocalModelId)
    val activeLocalDownloaded = modelStatuses[activeLocalSpec.id] is OfflineModelStatus.Downloaded
    val currentMirror = VoiceDownloadMirror.fromId(prefs.voiceDownloadMirror)

    SectionCard("语音输入与转写") {
        Column(modifier = Modifier.padding(vertical = 4.dp)) {
            // Engine Option 1: Local Downloadable Offline Models (sherpa-onnx)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        scope.launch { store.prefs.setVoiceEngine(VoiceEngineMode.LOCAL_MODEL.id) }
                    }
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = "本地离线模型（可下载）",
                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.foreground,
                        )
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(
                                    if (activeLocalDownloaded) {
                                        palette.success.copy(alpha = 0.16f)
                                    } else {
                                        palette.cardAlt
                                    },
                                )
                                .padding(horizontal = 7.dp, vertical = 2.dp),
                        ) {
                            Text(
                                text = if (activeLocalDownloaded) "已就绪 · ${activeLocalSpec.shortBadge}" else "支持下载",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = if (activeLocalDownloaded) palette.success else palette.secondaryText,
                            )
                        }
                    }
                    Text(
                        text = "内置 sherpa-onnx 端侧推理，可一键下载 SenseVoice / Whisper 模型，100% 离线免 Key。",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.secondaryText,
                    )
                }
                RadioButton(
                    selected = currentEngine == VoiceEngineMode.LOCAL_MODEL,
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        scope.launch { store.prefs.setVoiceEngine(VoiceEngineMode.LOCAL_MODEL.id) }
                    },
                    colors = RadioButtonDefaults.colors(selectedColor = palette.accent),
                )
            }

            // Downloadable Offline Model Manager Panel
            if (currentEngine == VoiceEngineMode.LOCAL_MODEL) {
                HorizontalDivider(color = palette.separator.copy(alpha = 0.5f), thickness = 0.5.dp)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "离线模型库",
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.foreground,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            VoiceDownloadMirror.entries.forEach { mirror ->
                                val selected = currentMirror == mirror
                                Box(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(
                                            if (selected) palette.accent.copy(alpha = 0.18f) else palette.cardAlt,
                                        )
                                        .border(
                                            width = if (selected) 0.75.dp else 0.dp,
                                            color = if (selected) palette.accent.copy(alpha = 0.35f) else Color.Transparent,
                                            shape = CircleShape,
                                        )
                                        .clickable {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            scope.launch { store.prefs.setVoiceDownloadMirror(mirror.id) }
                                        }
                                        .padding(horizontal = 9.dp, vertical = 4.dp),
                                ) {
                                    Text(
                                        text = if (mirror == VoiceDownloadMirror.HF_MIRROR) "国内镜像" else "HF 官方",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                                        color = if (selected) palette.accent else palette.secondaryText,
                                    )
                                }
                            }
                        }
                    }

                    OfflineVoiceModelManager.CATALOG.forEach { spec ->
                        val status = modelStatuses[spec.id] ?: OfflineModelStatus.NotDownloaded
                        val isSelected = prefs.voiceLocalModelId == spec.id
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(palette.cardAlt.copy(alpha = 0.55f))
                                .border(
                                    width = if (isSelected && status is OfflineModelStatus.Downloaded) 1.dp else 0.75.dp,
                                    color = if (isSelected && status is OfflineModelStatus.Downloaded) {
                                        palette.accent.copy(alpha = 0.45f)
                                    } else {
                                        palette.border
                                    },
                                    shape = RoundedCornerShape(14.dp),
                                )
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Text(
                                            text = spec.name,
                                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                            color = palette.foreground,
                                        )
                                        if (spec.recommended) {
                                            Box(
                                                modifier = Modifier
                                                    .clip(CircleShape)
                                                    .background(palette.accent.copy(alpha = 0.16f))
                                                    .padding(horizontal = 6.dp, vertical = 1.5.dp),
                                            ) {
                                                Text(
                                                    text = "推荐",
                                                    style = MaterialTheme.typography.labelSmall.copy(
                                                        fontSize = 10.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                    ),
                                                    color = palette.accent,
                                                )
                                            }
                                        }
                                        Text(
                                            text = spec.sizeLabel,
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current),
                                            color = palette.mutedText,
                                        )
                                    }
                                    Text(
                                        text = spec.description,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = palette.secondaryText,
                                    )
                                }
                            }

                            when (status) {
                                is OfflineModelStatus.NotDownloaded -> {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.End,
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .clip(CircleShape)
                                                .background(palette.accent.copy(alpha = 0.18f))
                                                .border(0.75.dp, palette.accent.copy(alpha = 0.34f), CircleShape)
                                                .clickable {
                                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    OfflineVoiceModelManager.startDownload(
                                                        context = context,
                                                        modelId = spec.id,
                                                        mirror = currentMirror,
                                                        onCompleted = {
                                                            scope.launch {
                                                                store.prefs.setVoiceLocalModelId(spec.id)
                                                            }
                                                        },
                                                    )
                                                }
                                                .padding(horizontal = 12.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Download,
                                                contentDescription = null,
                                                tint = palette.accent,
                                                modifier = Modifier.size(14.dp),
                                            )
                                            Text(
                                                text = "下载模型",
                                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                                color = palette.accent,
                                            )
                                        }
                                    }
                                }
                                is OfflineModelStatus.Downloading -> {
                                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        LinearProgressIndicator(
                                            progress = { status.progress },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(CircleShape),
                                            color = palette.accent,
                                            trackColor = palette.border,
                                        )
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                        ) {
                                            Text(
                                                text = "${OfflineVoiceModelManager.formatBytes(status.downloadedBytes)} / ${OfflineVoiceModelManager.formatBytes(status.totalBytes)} · ${(status.progress * 100).toInt()}%",
                                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current),
                                                color = palette.secondaryText,
                                            )
                                            Text(
                                                text = "取消",
                                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                                color = palette.danger,
                                                modifier = Modifier
                                                    .clip(CircleShape)
                                                    .clickable { OfflineVoiceModelManager.cancelDownload(spec.id) }
                                                    .padding(horizontal = 8.dp, vertical = 3.dp),
                                            )
                                        }
                                    }
                                }
                                is OfflineModelStatus.Downloaded -> {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Text(
                                            text = "已缓存 ${OfflineVoiceModelManager.formatBytes(status.totalBytes)}",
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current),
                                            color = palette.mutedText,
                                        )
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            if (isSelected) {
                                                Row(
                                                    modifier = Modifier
                                                        .clip(CircleShape)
                                                        .background(palette.success.copy(alpha = 0.16f))
                                                        .padding(horizontal = 10.dp, vertical = 5.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Rounded.CheckCircle,
                                                        contentDescription = null,
                                                        tint = palette.success,
                                                        modifier = Modifier.size(13.dp),
                                                    )
                                                    Text(
                                                        text = "当前启用",
                                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                                        color = palette.success,
                                                    )
                                                }
                                            } else {
                                                Box(
                                                    modifier = Modifier
                                                        .clip(CircleShape)
                                                        .background(palette.accent.copy(alpha = 0.16f))
                                                        .clickable {
                                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                            scope.launch { store.prefs.setVoiceLocalModelId(spec.id) }
                                                        }
                                                        .padding(horizontal = 10.dp, vertical = 5.dp),
                                                ) {
                                                    Text(
                                                        text = "切换使用",
                                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                                        color = palette.accent,
                                                    )
                                                }
                                            }
                                            Box(
                                                modifier = Modifier
                                                    .size(28.dp)
                                                    .clip(CircleShape)
                                                    .background(palette.danger.copy(alpha = 0.12f))
                                                    .clickable {
                                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                        OfflineVoiceModelManager.deleteModel(context, spec.id)
                                                        Toast.makeText(context, "已删除 ${spec.shortBadge}", Toast.LENGTH_SHORT).show()
                                                    },
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.DeleteOutline,
                                                    contentDescription = "删除模型",
                                                    tint = palette.danger,
                                                    modifier = Modifier.size(15.dp),
                                                )
                                            }
                                        }
                                    }
                                }
                                is OfflineModelStatus.Error -> {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Text(
                                            text = status.message,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = palette.danger,
                                            modifier = Modifier.weight(1f),
                                        )
                                        Text(
                                            text = "重试",
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                            color = palette.accent,
                                            modifier = Modifier
                                                .clip(CircleShape)
                                                .clickable {
                                                    OfflineVoiceModelManager.startDownload(
                                                        context = context,
                                                        modelId = spec.id,
                                                        mirror = currentMirror,
                                                        onCompleted = {
                                                            scope.launch { store.prefs.setVoiceLocalModelId(spec.id) }
                                                        },
                                                    )
                                                }
                                                .padding(horizontal = 8.dp, vertical = 4.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = palette.separator.copy(alpha = 0.5f), thickness = 0.5.dp)

            // Engine Option 2: System (On-Device preferred)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        scope.launch { store.prefs.setVoiceEngine(VoiceEngineMode.SYSTEM.id) }
                    }
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = "系统内置语音（端侧优先）",
                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.foreground,
                        )
                        if (onDeviceAvailable) {
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(palette.success.copy(alpha = 0.16f))
                                    .padding(horizontal = 7.dp, vertical = 2.dp),
                            ) {
                                Text(
                                    text = "端侧就绪",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = palette.success,
                                )
                            }
                        }
                    }
                    Text(
                        text = "零配置实时流式上屏，支持短按免提听写与长按即说。",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.secondaryText,
                    )
                }
                RadioButton(
                    selected = currentEngine == VoiceEngineMode.SYSTEM,
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        scope.launch { store.prefs.setVoiceEngine(VoiceEngineMode.SYSTEM.id) }
                    },
                    colors = RadioButtonDefaults.colors(selectedColor = palette.accent),
                )
            }

            HorizontalDivider(color = palette.separator.copy(alpha = 0.5f), thickness = 0.5.dp)

            // Engine Option 2: Whisper Compatible API
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        scope.launch { store.prefs.setVoiceEngine(VoiceEngineMode.WHISPER_API.id) }
                    }
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        text = "Whisper 兼容 API（中英混排）",
                        style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = palette.foreground,
                    )
                    Text(
                        text = "支持 Groq / 硅基流动 SenseVoice / OpenAI / 自托管 faster-whisper，写代码说中英混排与标点更准。",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.secondaryText,
                    )
                }
                RadioButton(
                    selected = currentEngine == VoiceEngineMode.WHISPER_API,
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        scope.launch { store.prefs.setVoiceEngine(VoiceEngineMode.WHISPER_API.id) }
                    },
                    colors = RadioButtonDefaults.colors(selectedColor = palette.accent),
                )
            }

            HorizontalDivider(color = palette.separator.copy(alpha = 0.5f), thickness = 0.5.dp)

            // Language Chips
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "识别语言",
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    color = palette.foreground,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    VoiceLanguageOption.entries.forEach { lang ->
                        FilterChip(
                            selected = currentLang == lang,
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                scope.launch { store.prefs.setVoiceLanguage(lang.code) }
                            },
                            label = { Text(lang.label) },
                        )
                    }
                }
            }

            if (currentEngine == VoiceEngineMode.SYSTEM) {
                HorizontalDivider(color = palette.separator.copy(alpha = 0.5f), thickness = 0.5.dp)
                ListItem(
                    colors = listItemColors,
                    headlineContent = { Text("持续听写（停顿不中断）") },
                    supportingContent = { Text("思考代码停顿数秒时自动续接下一段，不再被系统提前截断") },
                    trailingContent = {
                        Switch(
                            checked = prefs.voiceContinuous,
                            onCheckedChange = { scope.launch { store.prefs.setVoiceContinuous(it) } },
                        )
                    },
                )
            }

            HorizontalDivider(color = palette.separator.copy(alpha = 0.5f), thickness = 0.5.dp)
            ListItem(
                colors = listItemColors,
                headlineContent = { Text("语音完成后自动发送") },
                supportingContent = { Text("关闭时仅填入输入框，方便核对或补充 @文件；锁定态仍可一键直发") },
                trailingContent = {
                    Switch(
                        checked = prefs.voiceAutoSend,
                        onCheckedChange = { scope.launch { store.prefs.setVoiceAutoSend(it) } },
                    )
                },
            )

            // Whisper API Configuration Panel
            if (currentEngine == VoiceEngineMode.WHISPER_API) {
                HorizontalDivider(color = palette.separator.copy(alpha = 0.5f), thickness = 0.5.dp)
                var endpointText by remember(prefs.voiceWhisperEndpoint) { mutableStateOf(prefs.voiceWhisperEndpoint) }
                var apiKeyText by remember(prefs.voiceWhisperApiKey) { mutableStateOf(prefs.voiceWhisperApiKey) }
                var modelText by remember(prefs.voiceWhisperModel) { mutableStateOf(prefs.voiceWhisperModel) }
                var promptText by remember(prefs.voiceWhisperPrompt) { mutableStateOf(prefs.voiceWhisperPrompt) }
                var showKey by remember { mutableStateOf(false) }
                val activePreset = VoiceWhisperPreset.detect(endpointText)

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "快速预设",
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        color = palette.foreground,
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        VoiceWhisperPreset.entries.forEach { preset ->
                            FilterChip(
                                selected = activePreset == preset,
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    endpointText = preset.endpoint
                                    modelText = preset.defaultModel
                                    scope.launch {
                                        store.prefs.setVoiceWhisperEndpoint(preset.endpoint)
                                        store.prefs.setVoiceWhisperModel(preset.defaultModel)
                                    }
                                },
                                label = { Text(preset.label) },
                            )
                        }
                    }
                    Text(
                        text = activePreset.hint,
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.mutedText,
                    )

                    OutlinedTextField(
                        value = endpointText,
                        onValueChange = {
                            endpointText = it
                            scope.launch { store.prefs.setVoiceWhisperEndpoint(it) }
                        },
                        label = { Text("转写接口地址 (/v1/audio/transcriptions)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )

                    OutlinedTextField(
                        value = apiKeyText,
                        onValueChange = {
                            apiKeyText = it
                            scope.launch { store.prefs.setVoiceWhisperApiKey(it) }
                        },
                        label = { Text("API Key（自托管免鉴权可留空）") },
                        singleLine = true,
                        visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { showKey = !showKey }) {
                                Icon(
                                    imageVector = if (showKey) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                    contentDescription = if (showKey) "隐藏密钥" else "显示密钥",
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )

                    OutlinedTextField(
                        value = modelText,
                        onValueChange = {
                            modelText = it
                            scope.launch { store.prefs.setVoiceWhisperModel(it) }
                        },
                        label = { Text("模型 ID") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )

                    OutlinedTextField(
                        value = promptText,
                        onValueChange = {
                            promptText = it
                            scope.launch { store.prefs.setVoiceWhisperPrompt(it) }
                        },
                        label = { Text("热词提示词（提升专业词汇与标点准确度）") },
                        maxLines = 3,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}
