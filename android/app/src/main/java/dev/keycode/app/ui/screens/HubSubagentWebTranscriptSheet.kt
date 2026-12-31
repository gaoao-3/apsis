package dev.keycode.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.keycode.app.data.AgySubagentStep
import dev.keycode.app.data.AgySubagentTranscript
import dev.keycode.app.data.KeyCodeStore
import dev.keycode.app.ui.components.AgentStateDots
import dev.keycode.app.ui.components.HubWebCollapsibleRow
import dev.keycode.app.ui.components.MarkdownView
import dev.keycode.app.ui.components.toolDisplayName
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * Hub Web's Subagent Tab (`subagent-tab-*`) ported to a ModalBottomSheet:
 *  - Top tab strip to switch between subagents (mirrors Web's multi-tab subagent bar).
 *  - Header: role title + "完整视图" text action.
 *  - Collapsible `pW` row `"已工作 {GWc}s"` (default collapsed): expands to show full thinking/tool trajectory.
 *  - Below trigger: the subagent's reply message rendered directly as Markdown body text (no tool card chrome).
 *  - Bottom composer (`subagent-tab-composer`): sends a message directly to that subagent's cascade via daemon.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HubSubagentWebTranscriptSheet(
    store: KeyCodeStore,
    threadId: String,
    childId: String,
    title: String?,
    allSubagents: List<dev.keycode.app.ui.components.SubagentCapsuleEntry> = emptyList(),
    allowDirectMessage: Boolean = true,
    onSwitchSubagent: ((childId: String, title: String?) -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()

    var transcript by remember(childId) { mutableStateOf<AgySubagentTranscript?>(null) }
    var error by remember(childId) { mutableStateOf<String?>(null) }
    var loading by remember(childId) { mutableStateOf(true) }
    var refreshNonce by remember(childId) { mutableIntStateOf(0) }
    var stepsExpanded by remember(childId) { mutableStateOf(false) }
    var inputText by remember(childId) { mutableStateOf("") }
    var sending by remember(childId) { mutableStateOf(false) }
    var sendError by remember(childId) { mutableStateOf<String?>(null) }

    // Continuous polling while sheet is open: fast while subagent is running, gentle while idle so external follow-ups appear.
    LaunchedEffect(threadId, childId, refreshNonce) {
        var attempts = 0
        while (true) {
            val creds = store.currentCreds()
            if (creds == null) {
                error = "连接已断开"
                loading = false
                delay(2_500)
                continue
            }
            runCatching { store.api.fetchAgySubagentTranscript(creds, threadId, childId, full = false) }
                .onSuccess {
                    transcript = it
                    error = null
                    loading = false
                    attempts = 0
                }
                .onFailure { err ->
                    attempts++
                    if (transcript == null) {
                        if (attempts < 12) {
                            loading = true
                            error = null
                        } else {
                            error = err.message ?: "读取子代理对话失败"
                            loading = false
                        }
                    }
                }
            val running = transcript?.status == "running" || loading || attempts in 1..11
            delay(if (running) 1_200 else 3_000)
        }
    }

    val steps = transcript?.steps.orEmpty()
    val isRunning = transcript?.status == "running" || loading
    val durationMs = transcript?.telemetry?.durationMs
    val workedLabel = formatWorkedLabel(isRunning, durationMs)

    val replyBody = remember(steps) {
        steps.lastOrNull { it.kind == "agent" && it.text.isNotBlank() }?.text
            ?: steps.filter { it.kind == "agent" }.joinToString("\n\n") { it.text }.takeIf { it.isNotBlank() }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = palette.canvas,
        dragHandle = null,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.92f)
                .navigationBarsPadding()
                .imePadding()
                .padding(bottom = 8.dp),
        ) {
            // Top multi-subagent switcher strip (mirrors Web's top subagent tabs when several exist).
            val tabs = if (allSubagents.isNotEmpty()) allSubagents else listOf(dev.keycode.app.ui.components.SubagentCapsuleEntry(childId = childId, label = title ?: "子代理", status = transcript?.status ?: "completed"))
            if (tabs.size > 1) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    for (tab in tabs) {
                        val selected = tab.childId.equals(childId, ignoreCase = true)
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (selected) palette.cardAlt else Color.Transparent)
                                .clickable(enabled = !selected) { onSwitchSubagent?.invoke(tab.childId, tab.label) }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                                .semantics { contentDescription = "切换到子代理 ${tab.label}" },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            if (tab.isRunning) {
                                Box(Modifier.size(6.dp).clip(CircleShape).background(palette.accent))
                            }
                            Text(
                                text = tab.label,
                                fontSize = 13.sp,
                                fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                                color = if (selected) palette.foreground else palette.secondaryText,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }

            // Header: role title + "完整视图" text button (subagent-tab-open-full-view).
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = transcript?.title ?: transcript?.agentName ?: title ?: "子代理",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Medium,
                    color = palette.foreground,
                    maxLines = 1,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Text(
                    text = "完整视图",
                    fontSize = 13.sp,
                    color = palette.secondaryText,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable { stepsExpanded = !stepsExpanded }
                        .padding(horizontal = 6.dp, vertical = 4.dp)
                        .semantics { contentDescription = "完整视图" },
                )
            }

            // Main content: collapsible "已工作 Xs ›" + reply body text (or expanded steps above reply).
            Column(
                modifier = Modifier
                    .weight(1f, fill = true)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp),
            ) {
                HubWebCollapsibleRow(
                    label = workedLabel,
                    expanded = stepsExpanded,
                    onToggle = { stepsExpanded = !stepsExpanded },
                    leading = if (isRunning) ({ AgentStateDots(palette.secondaryText) }) else null,
                )

                if (stepsExpanded) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 8.dp, top = 6.dp, bottom = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val traceSteps = steps.filter { it.kind != "agent" }
                        if (traceSteps.isEmpty()) {
                            Text("暂无更多执行步骤", fontSize = 13.sp, color = palette.secondaryText)
                        }
                        for (s in traceSteps) {
                            HubSubagentTraceStepRow(step = s)
                        }
                    }
                }

                if (!replyBody.isNullOrBlank()) {
                    Spacer(Modifier.height(4.dp))
                    MarkdownView(
                        text = replyBody,
                        wrapCode = true,
                        fontSize = 15.sp,
                    )
                } else if (!isRunning && error == null) {
                    Text(
                        text = transcript?.let { "已完成执行" } ?: "加载中…",
                        fontSize = 14.sp,
                        color = palette.secondaryText,
                    )
                }

                if (error != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(text = error.orEmpty(), fontSize = 12.sp, color = palette.danger)
                }
            }

            // Bottom composer (`subagent-tab-composer`): send message directly to this subagent (Agy Hub only).
            if (allowDirectMessage) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 6.dp),
            ) {
                if (sendError != null) {
                    Text(
                        text = sendError.orEmpty(),
                        fontSize = 12.sp,
                        color = palette.danger,
                        modifier = Modifier.padding(bottom = 4.dp),
                    )
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(palette.composer)
                        .border(1.dp, palette.border, RoundedCornerShape(20.dp)),
                ) {
                    TextField(
                        value = inputText,
                        onValueChange = { inputText = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics { contentDescription = "向子智能体发送消息" },
                        placeholder = {
                            Text(
                                text = "向子智能体发送消息，@ 可提及，/ 可执行操作",
                                fontSize = 13.sp,
                                color = palette.secondaryText,
                            )
                        },
                        minLines = 1,
                        maxLines = 4,
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = Color.Transparent,
                            unfocusedContainerColor = Color.Transparent,
                            focusedIndicatorColor = Color.Transparent,
                            unfocusedIndicatorColor = Color.Transparent,
                            cursorColor = palette.accent,
                        ),
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        val typeLabel = transcript?.agentName?.takeIf { it.isNotBlank() } ?: "子代理"
                        Text(text = typeLabel, fontSize = 12.sp, color = palette.secondaryText)

                        val canSend = inputText.isNotBlank() && !sending
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(if (canSend) palette.accent else palette.secondaryText.copy(alpha = 0.2f))
                                .clickable(enabled = canSend) {
                                    val txt = inputText.trim()
                                    if (txt.isEmpty()) return@clickable
                                    scope.launch {
                                        sending = true
                                        sendError = null
                                        try {
                                            val creds = store.currentCreds()
                                            if (creds == null) {
                                                sendError = "连接已断开，请稍后重试"
                                            } else {
                                                store.api.sendAgySubagentMessage(creds, threadId, childId, txt)
                                                inputText = ""
                                                // Immediately nudge transcript poll to pick up new running status & steps.
                                                refreshNonce++
                                                runCatching { store.api.fetchAgySubagentTranscript(creds, threadId, childId) }
                                                    .onSuccess { transcript = it }
                                            }
                                        } catch (err: Exception) {
                                            sendError = err.message ?: "发送失败"
                                        } finally {
                                            sending = false
                                        }
                                    }
                                }
                                .semantics { contentDescription = "发送给子代理" },
                            contentAlignment = Alignment.Center,
                        ) {
                            SendPaperPlaneIcon(if (canSend) palette.onAccent else palette.secondaryText)
                        }
                    }
                }
            }
            }
        }
    }
}

@Composable
private fun HubSubagentTraceStepRow(step: AgySubagentStep) {
    val palette = LocalKeyCodePalette.current
    when (step.kind) {
        "thinking" -> {
            Text(
                text = step.text,
                fontSize = 13.sp,
                color = palette.secondaryText,
                lineHeight = 19.sp,
            )
        }
        "tool" -> {
            val headerLabel = remember(step.toolName, step.toolArgs) {
                formatSubagentToolHeaderZh(step.toolName, step.toolArgs)
            }
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = headerLabel,
                    fontSize = 13.sp,
                    color = palette.secondaryText,
                    maxLines = 2,
                )
                if (!step.text.isBlank() && step.text != step.toolArgs) {
                    Text(
                        text = step.text.take(400),
                        fontSize = 12.sp,
                        color = palette.secondaryText.copy(alpha = 0.8f),
                        maxLines = 3,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
        }
        else -> {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(palette.cardAlt.copy(alpha = 0.7f))
                    .padding(10.dp),
            ) {
                Text(text = step.text, fontSize = 13.sp, color = palette.foreground)
            }
        }
    }
}

@Composable
private fun SendPaperPlaneIcon(color: Color) {
    val pathData = "M120-160v-240l360-80-360-80v-240l760 400-760 400Z"
    val path = remember(pathData) { androidx.compose.ui.graphics.vector.PathParser().parsePathString(pathData).toPath() }
    androidx.compose.foundation.Canvas(modifier = Modifier.size(16.dp)) {
        val s = size.width / 960f
        withTransform({
            translate(0f, 960f * s)
            scale(s, s, pivot = androidx.compose.ui.geometry.Offset.Zero)
        }) {
            drawPath(path = path, color = color)
        }
    }
}

internal fun formatSubagentToolHeaderZh(toolName: String?, toolArgs: String?): String {
    val rawName = toolName?.trim().orEmpty()
    val rawArgs = toolArgs?.trim().orEmpty()
    if (rawName.equals("send_message", ignoreCase = true)) {
        val localizedTarget = rawArgs
            .replace(Regex("""^Messaged\s+""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""^→\s*"""), "")
            .replace(Regex("""Parent Agent""", RegexOption.IGNORE_CASE), "父代理")
            .trim()
        return when {
            localizedTarget.isEmpty() || localizedTarget.equals("generic", ignoreCase = true) -> "发送消息"
            localizedTarget == "父代理" -> "回复父代理"
            else -> "发送消息 · ${localizedTarget.take(100)}"
        }
    }
    val display = toolDisplayName(rawName)
    val cleanArgs = rawArgs
        .replace(Regex("""Parent Agent""", RegexOption.IGNORE_CASE), "父代理")
        .takeIf { it.isNotBlank() && !it.equals("generic", ignoreCase = true) }
    return if (cleanArgs != null) "$display · ${cleanArgs.take(120)}" else display
}

/** Mirrors Web's `GWc` duration formatting (`6s`, `1m 5s`) with Web's `已工作 ...` label. */
internal fun formatWorkedLabel(isRunning: Boolean, durationMs: Long?): String {
    val totalSec = when {
        durationMs != null && durationMs >= 0 -> durationMs / 1000L
        else -> 0L
    }
    val formatted = if (totalSec < 60L) "${totalSec}s" else "${totalSec / 60L}m ${totalSec % 60L}s"
    return if (isRunning && (durationMs == null || durationMs == 0L)) "正在工作" else "已工作 $formatted"
}
