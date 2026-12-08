package dev.keycode.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.VerticalAlignBottom
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.keycode.app.data.AgySubagentStep
import dev.keycode.app.data.AgySubagentTranscript
import dev.keycode.app.data.KeyCodeStore
import dev.keycode.app.ui.components.ApsisModalBottomSheet
import dev.keycode.app.ui.components.MarkdownView
import dev.keycode.app.ui.components.SubagentCapsuleEntry
import dev.keycode.app.ui.components.apsisSheetCard
import dev.keycode.app.ui.components.toolDisplayName
import dev.keycode.app.ui.theme.LocalCodeFontFamily
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import kotlinx.coroutines.delay

/**
 * 子代理的完整对话（只读，适配 Retro LCD / Liquid Glass 双材质）：
 * - 刚 spawn 尚未生成 transcript.jsonl（404）时自动短间隔重试，不再误判永久失败；
 * - 运行中每 2 秒增量拉取并支持自动滚底与手动刷新；
 * - 支持多子代理 / 嵌套子孙代理快速切换、思考过程折叠、工具参数摘要与 Markdown 渲染。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SubagentTranscriptSheet(
    store: KeyCodeStore,
    threadId: String,
    childId: String,
    title: String?,
    allSubagents: List<SubagentCapsuleEntry> = emptyList(),
    onSwitchSubagent: ((childId: String, title: String?) -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var transcript by remember(childId) { mutableStateOf<AgySubagentTranscript?>(null) }
    var error by remember(childId) { mutableStateOf<String?>(null) }
    var waitingForInit by remember(childId) { mutableStateOf(false) }
    var loading by remember(childId) { mutableStateOf(true) }
    var refreshNonce by remember(childId) { mutableIntStateOf(0) }
    var autoFollow by remember(childId) { mutableStateOf(true) }

    LaunchedEffect(threadId, childId, refreshNonce) {
        var initRetries = 0
        while (true) {
            val creds = store.currentCreds()
            if (creds == null) {
                error = "连接已断开"
                waitingForInit = false
                loading = false
                break
            }
            var shouldRetryNotFound = false
            runCatching { store.api.fetchAgySubagentTranscript(creds, threadId, childId) }
                .onSuccess {
                    transcript = it
                    error = null
                    waitingForInit = false
                    initRetries = 0
                }.onFailure { err ->
                    val msg = err.message ?: "读取子代理对话失败"
                    val isStartupNotFound =
                        transcript == null &&
                            initRetries < 14 &&
                            (msg.contains("404") || msg.contains("尚未产生记录") || msg.contains("NOT_FOUND", ignoreCase = true))
                    if (isStartupNotFound) {
                        shouldRetryNotFound = true
                        waitingForInit = true
                        error = null
                        initRetries += 1
                    } else {
                        waitingForInit = false
                        error = msg
                    }
                }
            loading = false
            if (shouldRetryNotFound) {
                delay(1_500)
            } else if (transcript?.status == "running" && error == null) {
                delay(2_000)
            } else {
                break
            }
        }
    }

    val listState = rememberLazyListState()
    val steps = transcript?.steps.orEmpty()
    LaunchedEffect(steps.size, autoFollow) {
        if (autoFollow && steps.isNotEmpty()) {
            runCatching { listState.animateScrollToItem(steps.size - 1) }
        }
    }

    val displayTitle = title?.takeIf { it.isNotBlank() }
        ?: transcript?.title?.takeIf { it.isNotBlank() }
        ?: "子代理"
    val depth = transcript?.depth ?: allSubagents.firstOrNull { it.childId.equals(childId, ignoreCase = true) }?.depth ?: 1

    ApsisModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(0.92f)
                    .padding(horizontal = 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // 顶部标题栏 + 状态徽章 + 刷新/跟随控制
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = displayTitle,
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.foreground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (depth > 1) {
                            Text(
                                text = "L$depth 嵌套",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = palette.accent,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(palette.accentSoft)
                                    .padding(horizontal = 5.dp, vertical = 1.dp),
                            )
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        val effectiveStatus = if (waitingForInit) "initializing" else transcript?.status
                        val statusColor = when (effectiveStatus) {
                            "running", "initializing" -> palette.accent
                            "completed" -> palette.success
                            "failed" -> palette.danger
                            else -> palette.mutedText
                        }
                        Text(
                            text = statusLabel(effectiveStatus),
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = statusColor,
                        )
                        Text(
                            text = "· ${childId.take(8)}" + if (steps.isNotEmpty()) " · ${steps.size} 步" else "",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = LocalCodeFontFamily.current),
                            color = palette.mutedText,
                        )
                    }
                }
                if (transcript?.status == "running" || waitingForInit) {
                    CircularProgressIndicator(
                        strokeWidth = 2.dp,
                        color = palette.accent,
                        modifier = Modifier.size(16.dp),
                    )
                }
                IconButton(
                    onClick = { autoFollow = !autoFollow },
                    modifier = Modifier.size(34.dp),
                ) {
                    Icon(
                        Icons.Rounded.VerticalAlignBottom,
                        contentDescription = if (autoFollow) "已开启跟随最新" else "开启跟随最新",
                        tint = if (autoFollow) palette.accent else palette.mutedText,
                        modifier = Modifier.size(18.dp),
                    )
                }
                IconButton(
                    onClick = {
                        loading = true
                        refreshNonce += 1
                    },
                    modifier = Modifier.size(34.dp),
                ) {
                    Icon(
                        Icons.Rounded.Refresh,
                        contentDescription = "刷新",
                        tint = palette.mutedText,
                        modifier = Modifier.size(18.dp),
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(34.dp),
                ) {
                    Icon(
                        Icons.Rounded.Close,
                        contentDescription = "关闭",
                        tint = palette.mutedText,
                        modifier = Modifier.size(19.dp),
                    )
                }
            }

            // 多子代理快速切换条
            if (allSubagents.size > 1 && onSwitchSubagent != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    allSubagents.forEach { entry ->
                        val selected = entry.childId.equals(childId, ignoreCase = true)
                        val prefix = when {
                            entry.isRunning -> "● "
                            entry.isError -> "✕ "
                            else -> ""
                        }
                        val depthTag = if (entry.depth > 1) "L${entry.depth} " else ""
                        FilterChip(
                            selected = selected,
                            onClick = {
                                if (!selected) onSwitchSubagent(entry.childId, entry.label)
                            },
                            label = {
                                Text(
                                    text = "$prefix$depthTag${entry.label}",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            },
                        )
                    }
                }
            }

            if (waitingForInit && transcript == null) {
                Box(
                    modifier = Modifier.fillMaxWidth().height(140.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(22.dp))
                        Text(
                            text = "子代理已启动，正在等待首批日志落盘…",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.mutedText,
                        )
                    }
                }
            } else if (loading && transcript == null) {
                Box(modifier = Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(22.dp))
                }
            } else if (error != null && transcript == null) {
                EmptyHint(error ?: "")
            } else if (steps.isEmpty()) {
                EmptyHint("子代理还没有输出内容")
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    itemsIndexed(
                        items = steps,
                        key = { idx, step -> "$idx:${step.kind}:${step.toolName.orEmpty()}" },
                    ) { _, step ->
                        SubagentStepRow(step)
                    }
                    item { Spacer(Modifier.height(24.dp)) }
                }
            }
        }
    }
}

@Composable
private fun EmptyHint(text: String) {
    val palette = LocalKeyCodePalette.current
    Box(modifier = Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
        Text(text = text, style = MaterialTheme.typography.bodySmall, color = palette.mutedText)
    }
}

@Composable
private fun SubagentStepRow(step: AgySubagentStep) {
    val palette = LocalKeyCodePalette.current
    val codeFont = LocalCodeFontFamily.current

    if (step.kind == "thinking") {
        var expanded by remember(step.text) { mutableStateOf(false) }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .apsisSheetCard(glassCornerRadius = 10.dp)
                .clickable { expanded = !expanded }
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "思考过程 · ${step.text.length} 字",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.mutedText,
                )
                Icon(
                    imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    tint = palette.mutedText,
                    modifier = Modifier.size(16.dp),
                )
            }
            AnimatedVisibility(visible = expanded) {
                Text(
                    text = step.text,
                    style = MaterialTheme.typography.bodySmall.copy(lineHeight = 18.sp),
                    color = palette.secondaryText,
                )
            }
        }
        return
    }

    if (step.kind == "tool") {
        val isError = step.status == "error"
        val isLongOutput = step.text.length > 360 || step.text.count { it == '\n' } > 6
        var expanded by remember(step.text) { mutableStateOf(!isLongOutput) }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .apsisSheetCard(
                    glassCornerRadius = 10.dp,
                    accentBorder = if (isError) palette.danger else null,
                )
                .clickable(enabled = isLongOutput) { expanded = !expanded }
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = toolDisplayName(step.toolName),
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = if (isError) palette.danger else palette.foreground,
                )
                step.toolArgs?.takeIf { it.isNotBlank() }?.let { args ->
                    Text(
                        text = args,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = codeFont),
                        color = palette.mutedText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                } ?: Spacer(Modifier.weight(1f))
                Text(
                    text = if (isError) "失败" else "完成",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = if (isError) palette.danger else palette.success,
                )
                if (isLongOutput) {
                    Icon(
                        imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        tint = palette.mutedText,
                        modifier = Modifier.size(15.dp),
                    )
                }
            }
            val displayBody = if (expanded) step.text else step.text.lineSequence().take(4).joinToString("\n").take(220) + "…"
            Text(
                text = displayBody,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontFamily = codeFont,
                    lineHeight = 17.sp,
                ),
                color = if (isError) palette.danger else palette.codeText,
            )
        }
        return
    }

    val isUser = step.kind == "user"
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .apsisSheetCard(
                glassCornerRadius = 12.dp,
                accentBorder = if (isUser) palette.accent else null,
            )
            .padding(11.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = if (isUser) "派发指令" else "子代理回复",
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
            color = if (isUser) palette.accent else palette.secondaryText,
        )
        if (isUser) {
            Text(
                text = step.text,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontFamily = FontFamily.Default,
                    lineHeight = 19.sp,
                ),
                color = palette.foreground,
            )
        } else {
            MarkdownView(
                text = step.text,
                fontSize = 13.5.sp,
                wrapCode = true,
            )
        }
    }
}

private fun statusLabel(status: String?): String =
    when (status) {
        "initializing" -> "启动中"
        "running" -> "运行中"
        "completed" -> "已完成"
        "failed" -> "失败"
        else -> "状态未知"
    }
