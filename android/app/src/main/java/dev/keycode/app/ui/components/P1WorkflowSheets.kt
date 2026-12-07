package dev.keycode.app.ui.components

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.MoveToInbox
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.keycode.app.data.ExternalSessionItem
import dev.keycode.app.data.KeyCodeStore
import dev.keycode.app.data.ProjectRecord
import dev.keycode.app.data.ScheduledTaskItem
import dev.keycode.app.data.ScheduledTaskRunItem
import dev.keycode.app.data.UiMaterialStyle
import dev.keycode.app.ui.theme.LocalCodeFontFamily
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import kotlinx.coroutines.launch

internal val CRON_PRESETS: List<Pair<String, String>> = listOf(
    "每 15 分钟" to "*/15 * * * *",
    "每小时" to "0 * * * *",
    "每天 08:00" to "0 8 * * *",
    "工作日 09:00" to "0 9 * * 1-5",
    "每周一 09:00" to "0 9 * * 1",
)

internal fun formatCronSummary(cronExpr: String): String {
    val clean = cronExpr.trim().replace(Regex("\\s+"), " ")
    CRON_PRESETS.firstOrNull { it.second == clean }?.let { return it.first }
    val parts = clean.split(" ")
    if (parts.size != 5) return clean
    val (min, hr, dom, mon, dow) = parts
    if (min.startsWith("*/") && hr == "*" && dom == "*" && mon == "*" && dow == "*") {
        return "每 ${min.removePrefix("*/")} 分钟"
    }
    if (min.all(Char::isDigit) && hr.all(Char::isDigit) && dom == "*" && mon == "*" && dow == "*") {
        return "每天 ${hr.padStart(2, '0')}:${min.padStart(2, '0')}"
    }
    return clean
}

internal fun formatEngineLabel(source: String): String = when (source.lowercase()) {
    "claude" -> "Claude Code"
    "codex" -> "OpenAI Codex"
    "agy" -> "Antigravity"
    else -> source
}

internal fun formatNotifyModeLabel(mode: String): String = when (mode) {
    "always" -> "每次推送"
    "never" -> "静默"
    else -> "仅报错推送"
}

// =========================================================================
// P1-2: 电脑端终端会话接力导入面板（ExternalSessionsSheet）
// =========================================================================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExternalSessionsSheet(
    store: KeyCodeStore,
    onDismiss: () -> Unit,
    onOpenThread: (String) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val sheetReveal = rememberSheetReveal(sheetState)
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val palette = LocalKeyCodePalette.current
    val mono = LocalCodeFontFamily.current
    val dark = palette.canvas.luminance() < 0.18f
    val isRetro = LocalUiMaterialStyle.current == UiMaterialStyle.RETRO_LCD
    val retro = retroLcdTokens(dark)

    var selectedSource by remember { mutableStateOf("all") }
    var sessions by remember { mutableStateOf<List<ExternalSessionItem>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var importingId by remember { mutableStateOf<String?>(null) }
    var errorText by remember { mutableStateOf<String?>(null) }

    fun reload() {
        scope.launch {
            loading = true
            errorText = null
            val creds = store.currentCreds()
            if (creds == null) {
                errorText = "尚未连接主机"
                loading = false
                return@launch
            }
            runCatching { store.api.listExternalSessions(creds, source = selectedSource, limit = 40) }
                .onSuccess { sessions = it }
                .onFailure { errorText = it.message ?: "扫描本机会话失败" }
            loading = false
        }
    }

    LaunchedEffect(selectedSource) { reload() }

    ApsisModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .sheetReveal(sheetReveal)
                .heightIn(min = 340.dp, max = 600.dp)
                .padding(horizontal = 16.dp)
                .navigationBarsPadding()
                .padding(bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Rounded.MoveToInbox, contentDescription = null, tint = palette.accent, modifier = Modifier.size(19.dp))
                    Column {
                        Text(
                            text = "电脑端会话接力",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = palette.foreground,
                        )
                        Text(
                            text = "扫描宿主机 Claude / Codex / Agy 会话一键接力到手机",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.mutedText,
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .springPress(0.93f)
                        .clip(RoundedCornerShape(if (isRetro) 5.dp else 99.dp))
                        .background(palette.cardAlt)
                        .border(0.75.dp, palette.border, RoundedCornerShape(if (isRetro) 5.dp else 99.dp))
                        .clickable { reload() }
                        .padding(horizontal = 9.dp, vertical = 5.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "刷新", tint = palette.foreground, modifier = Modifier.size(14.dp))
                        Text("刷新", style = MaterialTheme.typography.labelSmall, color = palette.foreground)
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                listOf("all" to "全部", "claude" to "Claude", "codex" to "Codex", "agy" to "Antigravity").forEach { (key, label) ->
                    val active = selectedSource == key
                    Box(
                        modifier = Modifier
                            .springPress(0.94f)
                            .then(
                                if (isRetro && active) {
                                    Modifier.retroLcdScreen(dark = dark, cornerRadius = 5.dp, borderWidth = 1.25.dp)
                                } else {
                                    Modifier
                                        .clip(RoundedCornerShape(if (isRetro) 5.dp else 99.dp))
                                        .background(if (active) palette.accentSoft else palette.cardAlt)
                                },
                            )
                            .clickable { selectedSource = key }
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.Bold,
                                fontFamily = mono,
                            ),
                            color = if (isRetro && active) retro.lcdInk else if (active) palette.accent else palette.mutedText,
                        )
                    }
                }
            }

            when {
                loading -> {
                    Box(Modifier.fillMaxWidth().height(180.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = palette.accent, strokeWidth = 2.dp)
                    }
                }
                errorText != null -> {
                    Box(Modifier.fillMaxWidth().height(150.dp), contentAlignment = Alignment.Center) {
                        Text(errorText ?: "加载失败", color = palette.danger, style = MaterialTheme.typography.bodySmall)
                    }
                }
                sessions.isEmpty() -> {
                    Box(Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) {
                        Text(
                            text = "未扫描到可接力的外部终端会话。\n请先在电脑运行 claude / codex / agy 产生本地会话记录。",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.mutedText,
                        )
                    }
                }
                else -> {
                    LazyColumn(
                        modifier = Modifier.weight(1f, fill = false),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        itemsIndexed(sessions, key = { _, it -> "${it.source}:${it.externalId}" }) { idx, item ->
                            val isImported = !item.importedThreadId.isNullOrBlank()
                            val isBusy = importingId == item.externalId
                            val rowReveal = rememberRevealProgress(
                                key = "$selectedSource:${item.source}:${item.externalId}",
                                delayMs = idx.coerceAtMost(5) * 24,
                            )
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .revealProgress(rowReveal)
                                    .clip(RoundedCornerShape(if (isRetro) 6.dp else 12.dp))
                                    .background(palette.cardAlt.copy(alpha = 0.85f))
                                    .border(0.75.dp, palette.border, RoundedCornerShape(if (isRetro) 6.dp else 12.dp))
                                    .padding(11.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Text(
                                            text = formatEngineLabel(item.source),
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontFamily = mono,
                                                fontWeight = FontWeight.ExtraBold,
                                                fontSize = 10.sp,
                                            ),
                                            color = palette.accent,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(4.dp))
                                                .background(palette.accentSoft)
                                                .padding(horizontal = 5.dp, vertical = 1.dp),
                                        )
                                        Text(
                                            text = "${item.messageCount} 条消息",
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = mono, fontSize = 10.sp),
                                            color = palette.mutedText,
                                        )
                                    }
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(if (isRetro) 4.dp else 99.dp))
                                            .background(
                                                when {
                                                    isImported -> palette.success.copy(alpha = 0.16f)
                                                    isRetro -> retro.sendYellow
                                                    else -> palette.accent
                                                },
                                            )
                                            .clickable(enabled = !isBusy) {
                                                if (isImported && item.importedThreadId != null) {
                                                    onOpenThread(item.importedThreadId)
                                                    onDismiss()
                                                } else {
                                                    scope.launch {
                                                        val creds = store.currentCreds() ?: return@launch
                                                        importingId = item.externalId
                                                        runCatching {
                                                            store.api.importExternalSession(creds, item.source, item.externalId)
                                                        }.onSuccess { res ->
                                                            store.refreshBootstrap()
                                                            Toast.makeText(
                                                                context,
                                                                if (res.alreadyImported) "已打开关联会话" else "已接力导入（${res.importedMessages} 条历史）",
                                                                Toast.LENGTH_SHORT,
                                                            ).show()
                                                            onOpenThread(res.thread.id)
                                                            onDismiss()
                                                        }.onFailure { err ->
                                                            Toast.makeText(context, err.message ?: "导入失败", Toast.LENGTH_SHORT).show()
                                                        }
                                                        importingId = null
                                                    }
                                                }
                                            }
                                            .padding(horizontal = 9.dp, vertical = 4.dp),
                                    ) {
                                        Text(
                                            text = when {
                                                isBusy -> "导入中…"
                                                isImported -> "打开会话 ›"
                                                else -> "接力导入 ›"
                                            },
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontFamily = mono,
                                                fontWeight = FontWeight.Bold,
                                            ),
                                            color = when {
                                                isImported -> palette.success
                                                isRetro -> retro.sendYellowInk
                                                else -> Color.White
                                            },
                                        )
                                    }
                                }
                                Text(
                                    text = item.title,
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = palette.foreground,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (item.preview.isNotBlank()) {
                                    Text(
                                        text = item.preview,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = palette.mutedText,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Text(
                                    text = item.cwd.ifBlank { "~" }.let { p -> if (p.length > 42) "…${p.takeLast(40)}" else p },
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = mono, fontSize = 10.sp),
                                    color = palette.mutedText.copy(alpha = 0.8f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

// =========================================================================
// P1-3: 定时巡检任务面板（ScheduledTasksSheet）
// =========================================================================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScheduledTasksSheet(
    store: KeyCodeStore,
    projects: List<ProjectRecord>,
    defaultCwd: String,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val sheetReveal = rememberSheetReveal(sheetState)
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val palette = LocalKeyCodePalette.current
    val mono = LocalCodeFontFamily.current
    val dark = palette.canvas.luminance() < 0.18f
    val isRetro = LocalUiMaterialStyle.current == UiMaterialStyle.RETRO_LCD
    val retro = retroLcdTokens(dark)

    var tasks by remember { mutableStateOf<List<ScheduledTaskItem>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var runningTaskId by remember { mutableStateOf<String?>(null) }
    var showCreateDialog by remember { mutableStateOf(false) }
    var viewingRunsTask by remember { mutableStateOf<ScheduledTaskItem?>(null) }
    var viewingRuns by remember { mutableStateOf<List<ScheduledTaskRunItem>>(emptyList()) }

    fun reload() {
        scope.launch {
            loading = true
            val creds = store.currentCreds() ?: run {
                loading = false
                return@launch
            }
            runCatching { store.api.listScheduledTasks(creds) }
                .onSuccess { tasks = it }
                .onFailure { Toast.makeText(context, it.message ?: "加载定时任务失败", Toast.LENGTH_SHORT).show() }
            loading = false
        }
    }

    LaunchedEffect(Unit) { reload() }

    ApsisModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .sheetReveal(sheetReveal)
                .heightIn(min = 340.dp, max = 620.dp)
                .padding(horizontal = 16.dp)
                .navigationBarsPadding()
                .padding(bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Rounded.Schedule, contentDescription = null, tint = palette.accent, modifier = Modifier.size(19.dp))
                    Column {
                        Text(
                            text = "定时巡检任务",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = palette.foreground,
                        )
                        Text(
                            text = "宿主机按 Cron 定时跑命令或 AI 巡检，异常自动 FCM 推送",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.mutedText,
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .springPress(0.93f)
                        .clip(RoundedCornerShape(if (isRetro) 5.dp else 99.dp))
                        .background(if (isRetro) retro.sendYellow else palette.accent)
                        .clickable { showCreateDialog = true }
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        Icon(
                            Icons.Rounded.Add,
                            contentDescription = "新建",
                            tint = if (isRetro) retro.sendYellowInk else Color.White,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = "新建",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, fontFamily = mono),
                            color = if (isRetro) retro.sendYellowInk else Color.White,
                        )
                    }
                }
            }

            if (loading) {
                Box(Modifier.fillMaxWidth().height(180.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = palette.accent, strokeWidth = 2.dp)
                }
            } else if (tasks.isEmpty()) {
                Box(Modifier.fillMaxWidth().height(170.dp), contentAlignment = Alignment.Center) {
                    Text(
                        text = "还没有定时巡检任务。\n点右上角「新建」，可配置每小时跑测试或每日早报巡检。",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.mutedText,
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f, fill = false),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    itemsIndexed(tasks, key = { _, it -> it.id }) { idx, task ->
                        val isRunning = runningTaskId == task.id || task.lastStatus == "running"
                        val rowReveal = rememberRevealProgress(key = task.id, delayMs = idx.coerceAtMost(5) * 24)
                        val statusColor = when (task.lastStatus) {
                            "success" -> palette.success
                            "failed" -> palette.danger
                            "running" -> palette.warning
                            else -> palette.mutedText
                        }
                        val statusLabel = when (task.lastStatus) {
                            "success" -> "成功"
                            "failed" -> "失败"
                            "running" -> "运行中"
                            else -> "待触发"
                        }
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .revealProgress(rowReveal)
                                .clip(RoundedCornerShape(if (isRetro) 6.dp else 12.dp))
                                .background(palette.cardAlt.copy(alpha = 0.85f))
                                .border(0.75.dp, palette.border, RoundedCornerShape(if (isRetro) 6.dp else 12.dp))
                                .padding(11.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Text(
                                            text = task.name,
                                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                                            color = palette.foreground,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = statusLabel,
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontFamily = mono,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 9.5.sp,
                                            ),
                                            color = statusColor,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(4.dp))
                                                .background(statusColor.copy(alpha = 0.16f))
                                                .padding(horizontal = 5.dp, vertical = 1.dp),
                                        )
                                    }
                                    Text(
                                        text = "${formatCronSummary(task.cronExpr)} (${task.cronExpr}) · ${if (task.actionType == "prompt") "AI 指令" else "Shell"} · ${formatNotifyModeLabel(task.notifyMode)}",
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = mono, fontSize = 10.sp),
                                        color = palette.mutedText,
                                    )
                                }
                                Switch(
                                    checked = task.enabled,
                                    onCheckedChange = { next ->
                                        scope.launch {
                                            val creds = store.currentCreds() ?: return@launch
                                            runCatching { store.api.toggleScheduledTask(creds, task.id, next) }
                                                .onSuccess { updated ->
                                                    tasks = tasks.map { if (it.id == updated.id) updated else it }
                                                }
                                                .onFailure { Toast.makeText(context, it.message ?: "切换失败", Toast.LENGTH_SHORT).show() }
                                        }
                                    },
                                )
                            }

                            Text(
                                text = task.payload,
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = mono),
                                color = palette.secondaryText,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (!task.lastSummary.isNullOrBlank()) {
                                Text(
                                    text = "上次结果：${task.lastSummary}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = statusColor,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(5.dp))
                                        .background(palette.accentSoft)
                                        .clickable(enabled = !isRunning) {
                                            scope.launch {
                                                val creds = store.currentCreds() ?: return@launch
                                                runningTaskId = task.id
                                                runCatching { store.api.runScheduledTaskNow(creds, task.id) }
                                                    .onSuccess { run ->
                                                        Toast.makeText(
                                                            context,
                                                            if (run.status == "success") "巡检执行成功" else "巡检执行失败（码 ${run.exitCode}）",
                                                            Toast.LENGTH_SHORT,
                                                        ).show()
                                                        reload()
                                                    }
                                                    .onFailure { Toast.makeText(context, it.message ?: "执行失败", Toast.LENGTH_SHORT).show() }
                                                runningTaskId = null
                                            }
                                        }
                                        .padding(horizontal = 8.dp, vertical = 4.dp),
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = palette.accent, modifier = Modifier.size(13.dp))
                                        Text(
                                            text = if (isRunning) "运行中…" else "立即执行",
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = mono, fontWeight = FontWeight.Bold),
                                            color = palette.accent,
                                        )
                                    }
                                }

                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(5.dp))
                                        .background(palette.card)
                                        .border(0.6.dp, palette.border, RoundedCornerShape(5.dp))
                                        .clickable {
                                            scope.launch {
                                                val creds = store.currentCreds() ?: return@launch
                                                viewingRunsTask = task
                                                viewingRuns = runCatching { store.api.listScheduledTaskRuns(creds, task.id) }.getOrDefault(emptyList())
                                            }
                                        }
                                        .padding(horizontal = 8.dp, vertical = 4.dp),
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Icon(Icons.Rounded.History, contentDescription = null, tint = palette.mutedText, modifier = Modifier.size(13.dp))
                                        Text("日志", style = MaterialTheme.typography.labelSmall.copy(fontFamily = mono), color = palette.foreground)
                                    }
                                }

                                Spacer(Modifier.weight(1f))

                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = "删除",
                                    tint = palette.mutedText,
                                    modifier = Modifier
                                        .size(18.dp)
                                        .clickable {
                                            scope.launch {
                                                val creds = store.currentCreds() ?: return@launch
                                                runCatching { store.api.deleteScheduledTask(creds, task.id) }
                                                    .onSuccess { tasks = tasks.filterNot { it.id == task.id } }
                                            }
                                        },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreateDialog) {
        CreateScheduledTaskDialog(
            projects = projects,
            defaultCwd = defaultCwd,
            onDismiss = { showCreateDialog = false },
            onCreate = { name, projectId, cwd, cronExpr, actionType, payload, notifyMode ->
                scope.launch {
                    val creds = store.currentCreds() ?: return@launch
                    runCatching {
                        store.api.createScheduledTask(creds, name, projectId, cwd, cronExpr, actionType, payload, notifyMode)
                    }.onSuccess { created ->
                        tasks = listOf(created) + tasks
                        showCreateDialog = false
                        Toast.makeText(context, "已创建定时巡检「${created.name}」", Toast.LENGTH_SHORT).show()
                    }.onFailure { err ->
                        Toast.makeText(context, err.message ?: "创建失败", Toast.LENGTH_SHORT).show()
                    }
                }
            },
        )
    }

    viewingRunsTask?.let { task ->
        AlertDialog(
            onDismissRequest = { viewingRunsTask = null },
            title = { Text("运行日志 · ${task.name}", style = MaterialTheme.typography.titleSmall) },
            text = {
                if (viewingRuns.isEmpty()) {
                    Text("暂无执行记录", style = MaterialTheme.typography.bodySmall, color = palette.mutedText)
                } else {
                    LazyColumn(
                        modifier = Modifier.heightIn(max = 340.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(viewingRuns, key = { it.id }) { run ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(palette.cardAlt)
                                    .padding(8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = "${run.status.uppercase()} · exit=${run.exitCode ?: "-"} · ${run.durationMs ?: 0}ms",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = mono, fontWeight = FontWeight.Bold),
                                    color = if (run.status == "success") palette.success else palette.danger,
                                )
                                Text(
                                    text = run.output.ifBlank { "(无输出)" }.take(800),
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = mono, fontSize = 10.5.sp),
                                    color = palette.foreground,
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { viewingRunsTask = null }) { Text("关闭") }
            },
        )
    }
}

@Composable
private fun CreateScheduledTaskDialog(
    projects: List<ProjectRecord>,
    defaultCwd: String,
    onDismiss: () -> Unit,
    onCreate: (name: String, projectId: String?, cwd: String, cronExpr: String, actionType: String, payload: String, notifyMode: String) -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val mono = LocalCodeFontFamily.current
    var name by remember { mutableStateOf("") }
    var selectedProject by remember { mutableStateOf(projects.firstOrNull()) }
    var cronExpr by remember { mutableStateOf("0 * * * *") }
    var actionType by remember { mutableStateOf("shell") }
    var payload by remember { mutableStateOf("") }
    var notifyMode by remember { mutableStateOf("on_error") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("新建定时巡检", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("任务名称（如：每小时跑单测）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("shell" to "Shell 命令", "prompt" to "AI 巡检指令").forEach { (k, label) ->
                        val active = actionType == k
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (active) palette.accentSoft else palette.cardAlt)
                                .clickable { actionType = k }
                                .padding(horizontal = 9.dp, vertical = 5.dp),
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = if (active) palette.accent else palette.mutedText,
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = payload,
                    onValueChange = { payload = it },
                    label = { Text(if (actionType == "shell") "Bash 命令（如 git status -sb）" else "发送给 Agent 的指令") },
                    keyboardOptions = if (actionType == "shell") {
                        KeyboardOptions(keyboardType = KeyboardType.Ascii, autoCorrectEnabled = false)
                    } else {
                        KeyboardOptions.Default
                    },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    CRON_PRESETS.forEach { (label, expr) ->
                        val active = cronExpr == expr
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(5.dp))
                                .background(if (active) palette.accentSoft else palette.cardAlt)
                                .clickable { cronExpr = expr }
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = mono),
                                color = if (active) palette.accent else palette.mutedText,
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = cronExpr,
                    onValueChange = { cronExpr = it },
                    label = { Text("Cron 表达式（分 时 日 月 周）") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, autoCorrectEnabled = false),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (projects.isNotEmpty()) {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        projects.forEach { proj ->
                            val active = selectedProject?.id == proj.id
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(if (active) palette.accentSoft else palette.cardAlt)
                                    .clickable { selectedProject = proj }
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                            ) {
                                Text(
                                    text = proj.name,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (active) palette.accent else palette.mutedText,
                                )
                            }
                        }
                    }
                }
                HorizontalDivider(color = palette.separator.copy(alpha = 0.4f))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("on_error" to "仅报错推送", "always" to "每次推送", "never" to "静默").forEach { (k, label) ->
                        val active = notifyMode == k
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(5.dp))
                                .background(if (active) palette.accentSoft else palette.cardAlt)
                                .clickable { notifyMode = k }
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (active) palette.accent else palette.mutedText,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank() && payload.isNotBlank() && cronExpr.isNotBlank(),
                onClick = {
                    val cwd = selectedProject?.rootPath ?: defaultCwd
                    onCreate(name.trim(), selectedProject?.id, cwd, cronExpr.trim(), actionType, payload.trim(), notifyMode)
                },
            ) {
                Text("创建")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}
