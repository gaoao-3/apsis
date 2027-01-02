package dev.keycode.app.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CallSplit
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.VerticalAlignTop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.keycode.app.data.ThreadSummary
import dev.keycode.app.ui.theme.LocalCodeFontFamily
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

internal data class ThreadInfoStatusMeta(
    val label: String,
    val tone: String,
)

internal fun resolveThreadInfoPrimaryPath(thread: ThreadSummary): String =
    thread.worktreePath?.trim()?.takeIf(String::isNotBlank) ?: thread.cwd.trim()

internal fun resolveThreadInfoEngineLabel(thread: ThreadSummary, currentDriver: String): String =
    when {
        thread.channelId == "agy-hub" -> "Antigravity Hub"
        currentDriver == "agy" -> "Antigravity"
        currentDriver == "claude" -> "Claude Code"
        currentDriver == "codex" -> "OpenAI Codex"
        else -> "Pi Coding Agent"
    }

internal fun resolveThreadInfoThinkingLabel(level: String): String =
    when (level.trim().lowercase()) {
        "off", "none" -> "关闭"
        "minimal" -> "极简"
        "low" -> "低"
        "medium" -> "中"
        "high" -> "高"
        "xhigh" -> "极高"
        "" -> "默认"
        else -> level.trim()
    }

internal fun resolveThreadInfoStatusMeta(thread: ThreadSummary): ThreadInfoStatusMeta =
    when {
        thread.status == "running" -> ThreadInfoStatusMeta("运行中", "running")
        thread.status == "waiting" -> ThreadInfoStatusMeta("等待处理", "waiting")
        !thread.lastError.isNullOrBlank() -> ThreadInfoStatusMeta("异常", "error")
        !thread.archivedAt.isNullOrBlank() -> ThreadInfoStatusMeta("已归档", "archived")
        else -> ThreadInfoStatusMeta("空闲", "idle")
    }

internal fun resolveThreadInfoSessionId(thread: ThreadSummary): String? =
    thread.agySessionId?.trim()?.takeIf(String::isNotBlank)
        ?: thread.harnessSessionId?.trim()?.takeIf(String::isNotBlank)
        ?: thread.id.trim().takeIf(String::isNotBlank)

internal fun formatThreadInfoStatsLine(
    messageCount: Int,
    contextPercent: Double,
    cacheHitRate: Double,
): String = buildList {
    add("$messageCount 条消息")
    if (contextPercent > 0.0) {
        add("上下文 ${contextPercent.coerceIn(0.0, 100.0).roundToInt()}%")
    }
    if (cacheHitRate > 0.5) {
        add("缓存 ${cacheHitRate.coerceIn(0.0, 100.0).roundToInt()}%")
    }
}.joinToString(" · ")

/**
 * 顶栏标题区点击后弹出的「会话信息与快捷操作面板」：
 * - 展示完整未截断标题并支持内联重命名与 AI 一键起名；
 * - 展示项目 / 分支 / Worktree / 完整工作路径（一键复制）/ 引擎与模型 / 会话 ID；
 * - 提供回到顶部、会话内搜索、工作区文件、Git/Worktree、上下文详情、置顶切换、目录/分叉、导出等快捷操作。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatThreadInfoSheet(
    thread: ThreadSummary,
    currentDriver: String,
    modelLabel: String?,
    messageCount: Int,
    onRenameTitle: suspend (String) -> Result<Unit>,
    onAiSummarizeTitle: suspend () -> Result<Pair<String, String?>>,
    onTogglePin: suspend () -> Result<Boolean>,
    onScrollToTop: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenFiles: () -> Unit,
    onOpenGit: () -> Unit,
    onOpenContextSheet: () -> Unit,
    onOpenChapters: (() -> Unit)?,
    onForkThread: () -> Unit,
    onExportMarkdown: () -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val codeFont = LocalCodeFontFamily.current
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var isRenaming by remember(thread.id) { mutableStateOf(false) }
    var draftTitle by remember(thread.id, thread.title) { mutableStateOf(thread.title) }
    var isSavingTitle by remember(thread.id) { mutableStateOf(false) }
    var isSummarizingTitle by remember(thread.id) { mutableStateOf(false) }
    var isTogglingPin by remember(thread.id) { mutableStateOf(false) }

    val statusMeta = remember(thread.status, thread.lastError, thread.archivedAt) {
        resolveThreadInfoStatusMeta(thread)
    }
    val statusColor = when (statusMeta.tone) {
        "running" -> palette.success
        "waiting" -> palette.warning
        "error" -> palette.danger
        "archived" -> palette.mutedText
        else -> palette.secondaryText
    }
    val primaryPath = remember(thread.worktreePath, thread.cwd) { resolveThreadInfoPrimaryPath(thread) }
    val isWorktree = !thread.worktreePath.isNullOrBlank()
    val engineLabel = remember(thread.channelId, currentDriver) { resolveThreadInfoEngineLabel(thread, currentDriver) }
    val thinkingLabel = remember(thread.thinkingLevel) { resolveThreadInfoThinkingLabel(thread.thinkingLevel) }
    val sessionId = remember(thread.agySessionId, thread.harnessSessionId, thread.id) { resolveThreadInfoSessionId(thread) }
    val statsLine = remember(messageCount, thread.contextPercent, thread.cacheHitRate) {
        formatThreadInfoStatsLine(messageCount, thread.contextPercent, thread.cacheHitRate)
    }
    val isPinned = !thread.pinnedAt.isNullOrBlank()

    fun copyToClipboard(label: String, text: String, toastMessage: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText(label, text))
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        Toast.makeText(context, toastMessage, Toast.LENGTH_SHORT).show()
    }

    fun submitRename() {
        val trimmed = draftTitle.trim()
        if (trimmed.isEmpty() || isSavingTitle) return
        scope.launch {
            isSavingTitle = true
            onRenameTitle(trimmed)
                .onSuccess {
                    isRenaming = false
                    Toast.makeText(context, "已更新会话标题", Toast.LENGTH_SHORT).show()
                }
                .onFailure { err ->
                    Toast.makeText(context, err.message ?: "重命名失败", Toast.LENGTH_SHORT).show()
                }
            isSavingTitle = false
        }
    }

    ApsisModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // ── Header ──
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "会话信息",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = palette.foreground,
                    )
                    ThreadInfoBadge(
                        text = statusMeta.label,
                        textColor = statusColor,
                        bgColor = statusColor.copy(alpha = 0.14f),
                    )
                    if (isPinned) {
                        ThreadInfoBadge(
                            text = "已置顶",
                            textColor = palette.accent,
                            bgColor = palette.accentSoft,
                        )
                    }
                    if (isWorktree) {
                        ThreadInfoBadge(
                            text = "Worktree",
                            textColor = palette.accent,
                            bgColor = palette.accentSoft,
                        )
                    }
                }
                IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "关闭",
                        tint = palette.secondaryText,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            // ── Title & Inline Rename Card ──
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .apsisSheetCard(glassCornerRadius = 16.dp)
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "会话标题",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.mutedText,
                    )
                    if (!isRenaming) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(palette.accentSoft)
                                .clickable {
                                    draftTitle = thread.title
                                    isRenaming = true
                                }
                                .padding(horizontal = 9.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Edit,
                                contentDescription = null,
                                tint = palette.accent,
                                modifier = Modifier.size(13.dp),
                            )
                            Text(
                                text = "重命名",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = palette.accent,
                            )
                        }
                    }
                }

                if (!isRenaming) {
                    Text(
                        text = thread.title.ifBlank { "未命名会话" },
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontWeight = FontWeight.SemiBold,
                            lineHeight = 22.sp,
                        ),
                        color = palette.foreground,
                    )
                } else {
                    OutlinedTextField(
                        value = draftTitle,
                        onValueChange = { draftTitle = it },
                        singleLine = true,
                        enabled = !isSavingTitle && !isSummarizingTitle,
                        placeholder = { Text("输入会话标题…") },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { submitRename() }),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        OutlinedButton(
                            enabled = !isSavingTitle && !isSummarizingTitle,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            onClick = {
                                scope.launch {
                                    isSummarizingTitle = true
                                    onAiSummarizeTitle()
                                        .onSuccess { (title, note) ->
                                            if (title.isNotBlank()) draftTitle = title
                                            if (!note.isNullOrBlank()) {
                                                Toast.makeText(context, note, Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                        .onFailure { err ->
                                            Toast.makeText(context, err.message ?: "AI 总结失败", Toast.LENGTH_SHORT).show()
                                        }
                                    isSummarizingTitle = false
                                }
                            },
                        ) {
                            if (isSummarizingTitle) {
                                CircularProgressIndicator(modifier = Modifier.size(13.dp), strokeWidth = 1.6.dp)
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.AutoAwesome,
                                    contentDescription = null,
                                    modifier = Modifier.size(14.dp),
                                )
                            }
                            Spacer(Modifier.width(5.dp))
                            Text(
                                text = if (isSummarizingTitle) "生成中…" else "AI 起名",
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            TextButton(
                                enabled = !isSavingTitle,
                                onClick = {
                                    draftTitle = thread.title
                                    isRenaming = false
                                },
                            ) {
                                Text("取消")
                            }
                            Button(
                                enabled = !isSavingTitle && !isSummarizingTitle && draftTitle.trim().isNotEmpty(),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = palette.accent,
                                    contentColor = palette.canvas,
                                ),
                                onClick = { submitRename() },
                            ) {
                                Text(if (isSavingTitle) "保存中…" else "保存")
                            }
                        }
                    }
                }
            }

            // ── Workspace & Runtime Metadata Card ──
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .apsisSheetCard(glassCornerRadius = 16.dp)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val projectBranch = buildList {
                    thread.projectName?.takeIf(String::isNotBlank)?.let(::add)
                    thread.branch?.takeIf(String::isNotBlank)?.let { br ->
                        add(if (isWorktree) "WT · $br" else br)
                    }
                }.joinToString("  /  ").ifBlank { "未绑定项目" }

                ThreadInfoMetaRow(
                    label = "项目与分支",
                    value = projectBranch,
                    monospace = false,
                )
                HorizontalDivider(color = palette.hairline, thickness = 0.5.dp)

                if (primaryPath.isNotBlank()) {
                    ThreadInfoMetaRow(
                        label = if (isWorktree) "Worktree 路径" else "工作路径",
                        value = primaryPath,
                        monospace = true,
                        maxLines = 3,
                        onCopy = { copyToClipboard("workspace-path", primaryPath, "已复制工作路径") },
                    )
                    HorizontalDivider(color = palette.hairline, thickness = 0.5.dp)
                }

                val runtimeSummary = buildList {
                    add(engineLabel)
                    modelLabel?.takeIf(String::isNotBlank)?.let(::add)
                    add("思考 $thinkingLabel")
                }.joinToString(" · ")
                ThreadInfoMetaRow(
                    label = "引擎与模型",
                    value = runtimeSummary,
                    monospace = false,
                )
                HorizontalDivider(color = palette.hairline, thickness = 0.5.dp)

                ThreadInfoMetaRow(
                    label = "会话状态",
                    value = statsLine,
                    monospace = false,
                )

                if (!sessionId.isNullOrBlank()) {
                    HorizontalDivider(color = palette.hairline, thickness = 0.5.dp)
                    ThreadInfoMetaRow(
                        label = "会话 ID",
                        value = sessionId,
                        monospace = true,
                        maxLines = 1,
                        onCopy = { copyToClipboard("session-id", sessionId, "已复制会话 ID") },
                    )
                }
            }

            // ── Quick Actions Grid ──
            Text(
                text = "快捷操作",
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                color = palette.mutedText,
                modifier = Modifier.padding(start = 2.dp),
            )

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ThreadInfoActionTile(
                        icon = Icons.Rounded.VerticalAlignTop,
                        label = "回到顶部",
                        onClick = {
                            onDismiss()
                            onScrollToTop()
                        },
                        modifier = Modifier.weight(1f),
                    )
                    ThreadInfoActionTile(
                        icon = Icons.Rounded.Search,
                        label = "会话内搜索",
                        onClick = {
                            onDismiss()
                            onOpenSearch()
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ThreadInfoActionTile(
                        icon = Icons.Rounded.FolderOpen,
                        label = "工作区文件",
                        onClick = {
                            onDismiss()
                            onOpenFiles()
                        },
                        modifier = Modifier.weight(1f),
                    )
                    ThreadInfoActionTile(
                        icon = Icons.Rounded.AccountTree,
                        label = if (isWorktree) "Worktree / Git" else "Git 变更",
                        onClick = {
                            onDismiss()
                            onOpenGit()
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ThreadInfoActionTile(
                        icon = Icons.Rounded.Layers,
                        label = "上下文详情",
                        onClick = {
                            onDismiss()
                            onOpenContextSheet()
                        },
                        modifier = Modifier.weight(1f),
                    )
                    ThreadInfoActionTile(
                        icon = Icons.Rounded.PushPin,
                        label = if (isPinned) "取消置顶" else "置顶会话",
                        highlighted = isPinned,
                        enabled = !isTogglingPin,
                        onClick = {
                            if (isTogglingPin) return@ThreadInfoActionTile
                            scope.launch {
                                isTogglingPin = true
                                onTogglePin()
                                    .onSuccess { nowPinned ->
                                        Toast.makeText(
                                            context,
                                            if (nowPinned) "已置顶会话" else "已取消置顶",
                                            Toast.LENGTH_SHORT,
                                        ).show()
                                    }
                                    .onFailure { err ->
                                        Toast.makeText(context, err.message ?: "操作失败", Toast.LENGTH_SHORT).show()
                                    }
                                isTogglingPin = false
                            }
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (onOpenChapters != null) {
                        ThreadInfoActionTile(
                            icon = Icons.AutoMirrored.Rounded.MenuBook,
                            label = "章节目录",
                            onClick = {
                                onDismiss()
                                onOpenChapters()
                            },
                            modifier = Modifier.weight(1f),
                        )
                    } else {
                        ThreadInfoActionTile(
                            icon = Icons.AutoMirrored.Rounded.CallSplit,
                            label = "分叉会话",
                            onClick = {
                                onDismiss()
                                onForkThread()
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    ThreadInfoActionTile(
                        icon = Icons.Rounded.IosShare,
                        label = "导出 Markdown",
                        onClick = {
                            onDismiss()
                            onExportMarkdown()
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            Spacer(Modifier.height(2.dp))
        }
    }
}

@Composable
private fun ThreadInfoBadge(
    text: String,
    textColor: Color,
    bgColor: Color,
) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall.copy(
            fontSize = 10.5.sp,
            fontWeight = FontWeight.SemiBold,
        ),
        color = textColor,
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(bgColor)
            .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

@Composable
private fun ThreadInfoMetaRow(
    label: String,
    value: String,
    monospace: Boolean,
    maxLines: Int = 2,
    onCopy: (() -> Unit)? = null,
) {
    val palette = LocalKeyCodePalette.current
    val codeFont = LocalCodeFontFamily.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                color = palette.mutedText,
            )
            Text(
                text = value,
                style = if (monospace) {
                    MaterialTheme.typography.bodySmall.copy(
                        fontFamily = codeFont,
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                    )
                } else {
                    MaterialTheme.typography.bodySmall.copy(
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                        fontFeatureSettings = "tnum",
                    )
                },
                color = palette.foreground,
                maxLines = maxLines,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (onCopy != null) {
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(palette.well)
                    .border(0.5.dp, palette.hairline, RoundedCornerShape(8.dp))
                    .clickable(onClick = onCopy),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.ContentCopy,
                    contentDescription = "复制$label",
                    tint = palette.secondaryText,
                    modifier = Modifier.size(14.dp),
                )
            }
        }
    }
}

@Composable
private fun ThreadInfoActionTile(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
    enabled: Boolean = true,
) {
    val palette = LocalKeyCodePalette.current
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = modifier
            .clip(shape)
            .background(if (highlighted) palette.accentSoft else palette.well)
            .border(
                0.75.dp,
                if (highlighted) palette.accent.copy(alpha = 0.45f) else palette.hairline,
                shape,
            )
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (highlighted) palette.accent else palette.secondaryText,
            modifier = Modifier.size(17.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(
                fontWeight = if (highlighted) FontWeight.SemiBold else FontWeight.Medium,
            ),
            color = if (highlighted) palette.accent else palette.foreground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
