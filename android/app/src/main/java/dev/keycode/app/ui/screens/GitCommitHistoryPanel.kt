package dev.keycode.app.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.keycode.app.data.GitCommitDiffResponse
import dev.keycode.app.data.GitCommitLogResponse
import dev.keycode.app.data.GitCommitSummary
import dev.keycode.app.data.GitDiffFile
import dev.keycode.app.data.KeyCodeStore
import dev.keycode.app.ui.components.formatRelativeShort
import dev.keycode.app.ui.components.highlightCode
import dev.keycode.app.ui.components.rememberHighlightColors
import dev.keycode.app.ui.theme.LocalCodeFontFamily
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import kotlinx.coroutines.launch

/**
 * Wave P7-1：按关键词过滤提交历史（匹配短/全哈希、标题、正文、作者及分支/标签 ref）。
 */
internal fun filterGitCommits(
    commits: List<GitCommitSummary>,
    query: String,
): List<GitCommitSummary> {
    val q = query.trim().lowercase()
    if (q.isEmpty()) return commits
    return commits.filter { c ->
        c.shortHash.lowercase().contains(q) ||
            c.hash.lowercase().contains(q) ||
            c.subject.lowercase().contains(q) ||
            c.body.lowercase().contains(q) ||
            c.authorName.lowercase().contains(q) ||
            c.refs.any { it.lowercase().contains(q) }
    }
}

/**
 * Wave P7-1：构造“交给 Agent 审阅/复盘指定提交”的结构化指令。
 */
internal fun buildCommitAgentReviewPrompt(
    commit: GitCommitSummary,
    files: List<GitDiffFile>,
): String = buildString {
    val sha = commit.shortHash.ifBlank { commit.hash.take(7) }
    append("请帮我审阅提交 `").append(sha).append("`（").append(commit.subject).append("）：\n")
    if (commit.authorName.isNotBlank()) {
        append("- 作者：").append(commit.authorName).append('\n')
    }
    if (files.isNotEmpty()) {
        append("- 变更文件（").append(files.size).append("）：\n")
        files.take(15).forEach { f ->
            append("  - `").append(f.path).append("` (+").append(f.insertions).append("/-").append(f.deletions).append(")\n")
        }
        if (files.size > 15) {
            append("  - …以及其余 ").append(files.size - 15).append(" 个文件\n")
        }
    }
    append("\n请检查本次提交的逻辑正确性、潜在边界回归以及是否缺少测试覆盖，并给出简明结论。")
}.trim()

@Composable
internal fun GitCommitHistoryPanel(
    threadId: String,
    store: KeyCodeStore,
    onSendPromptToChat: (String) -> Unit,
    onMutated: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    val dark = palette.canvas.luminance() < 0.18f
    val codeFont = LocalCodeFontFamily.current
    val haptic = LocalHapticFeedback.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val emeraldTint = if (dark) Color(0xFF4ADE80) else Color(0xFF0F9D58)
    val coralTint = if (dark) Color(0xFFFB7185) else Color(0xFFE11D48)

    var logResp by remember(threadId) { mutableStateOf<GitCommitLogResponse?>(null) }
    var loading by remember(threadId) { mutableStateOf(true) }
    var errorMsg by remember(threadId) { mutableStateOf<String?>(null) }
    var searchQuery by remember(threadId) { mutableStateOf("") }

    var selectedCommit by remember(threadId) { mutableStateOf<GitCommitSummary?>(null) }
    var commitDiff by remember(threadId) { mutableStateOf<GitCommitDiffResponse?>(null) }
    var diffLoading by remember(threadId) { mutableStateOf(false) }
    var diffError by remember(threadId) { mutableStateOf<String?>(null) }
    val expandedFiles = remember(threadId) { mutableStateMapOf<String, Boolean>() }
    var pendingCommitAction by remember(threadId) { mutableStateOf<String?>(null) } // "undo" | "revert" | "cherry-pick"
    var runningCommitAction by remember(threadId) { mutableStateOf(false) }

    fun copySha(sha: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText("git-sha", sha))
        Toast.makeText(context, "已复制 SHA：$sha", Toast.LENGTH_SHORT).show()
    }

    fun loadLog() {
        scope.launch {
            loading = true
            errorMsg = null
            val creds = store.currentCreds()
            if (creds == null) {
                loading = false
                errorMsg = "尚未连接开发主机"
                return@launch
            }
            runCatching { store.api.getGitCommitLog(creds, threadId, limit = 40) }
                .onSuccess { logResp = it }
                .onFailure { errorMsg = it.message ?: "读取提交历史失败" }
            loading = false
        }
    }

    fun openCommit(commit: GitCommitSummary) {
        selectedCommit = commit
        commitDiff = null
        diffError = null
        expandedFiles.clear()
        scope.launch {
            diffLoading = true
            val creds = store.currentCreds()
            if (creds == null) {
                diffLoading = false
                diffError = "尚未连接开发主机"
                return@launch
            }
            runCatching { store.api.getGitCommitDiff(creds, threadId, commit.hash.ifBlank { commit.shortHash }) }
                .onSuccess { res ->
                    commitDiff = res
                    res.files.forEachIndexed { idx, file ->
                        expandedFiles[file.path] = idx < 2
                    }
                }
                .onFailure { diffError = it.message ?: "读取提交 Diff 失败" }
            diffLoading = false
        }
    }

    LaunchedEffect(threadId) { loadLog() }

    BackHandler(enabled = selectedCommit != null) {
        selectedCommit = null
        commitDiff = null
        diffError = null
    }

    val activeCommit = selectedCommit
    if (activeCommit != null) {
        val highlightColors = rememberHighlightColors(palette)
        Column(modifier = modifier.fillMaxSize()) {
            // Commit Detail Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(palette.card)
                        .border(0.75.dp, palette.hairline, CircleShape)
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            selectedCommit = null
                            commitDiff = null
                            diffError = null
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回提交列表", tint = palette.foreground, modifier = Modifier.size(17.dp))
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(
                        text = activeCommit.subject.ifBlank { activeCommit.shortHash },
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = palette.foreground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${activeCommit.shortHash} · ${activeCommit.authorName} · ${formatRelativeShort(activeCommit.authoredAt)}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = codeFont, fontSize = 10.5.sp),
                        color = palette.mutedText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        copySha(activeCommit.shortHash)
                    },
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(Icons.Rounded.ContentCopy, contentDescription = "复制 SHA", tint = palette.secondaryText, modifier = Modifier.size(16.dp))
                }
            }

            when {
                diffLoading && commitDiff == null -> {
                    Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = palette.accent, strokeWidth = 2.4.dp)
                    }
                }
                diffError != null -> {
                    Box(modifier = Modifier.weight(1f).fillMaxWidth().padding(20.dp), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(diffError!!, color = palette.danger, style = MaterialTheme.typography.bodySmall)
                            OutlinedButton(onClick = { openCommit(activeCommit) }) { Text("重试") }
                        }
                    }
                }
                commitDiff != null -> {
                    val detail = commitDiff!!
                    val anyExpanded = detail.files.any { expandedFiles[it.path] == true }
                    LazyColumn(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        item(key = "commit-meta-card") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(palette.card)
                                    .border(0.75.dp, palette.hairline, RoundedCornerShape(14.dp))
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = detail.commit.subject,
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = palette.foreground,
                                )
                                if (detail.commit.body.isNotBlank()) {
                                    Text(
                                        text = detail.commit.body,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = palette.secondaryText,
                                    )
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            text = "${detail.files.size} 文件",
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = codeFont),
                                            color = palette.secondaryText,
                                        )
                                        Text("+${detail.commit.additions}", style = MaterialTheme.typography.labelSmall.copy(fontFamily = codeFont, fontWeight = FontWeight.SemiBold), color = emeraldTint)
                                        Text("-${detail.commit.deletions}", style = MaterialTheme.typography.labelSmall.copy(fontFamily = codeFont, fontWeight = FontWeight.SemiBold), color = coralTint)
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text(
                                            text = if (anyExpanded) "全部折叠" else "展开全部",
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                                            color = palette.secondaryText,
                                            modifier = Modifier
                                                .clip(CircleShape)
                                                .background(palette.well)
                                                .border(0.75.dp, palette.hairline, CircleShape)
                                                .clickable {
                                                    val next = !anyExpanded
                                                    detail.files.forEach { expandedFiles[it.path] = next }
                                                }
                                                .padding(horizontal = 9.dp, vertical = 4.dp),
                                        )
                                        Row(
                                            modifier = Modifier
                                                .clip(CircleShape)
                                                .background(palette.accentSoft)
                                                .border(0.75.dp, palette.accent.copy(alpha = 0.45f), CircleShape)
                                                .clickable {
                                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                    onSendPromptToChat(buildCommitAgentReviewPrompt(detail.commit, detail.files))
                                                }
                                                .padding(horizontal = 10.dp, vertical = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        ) {
                                            Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = null, tint = palette.accent, modifier = Modifier.size(12.dp))
                                            Text(
                                                text = "交给 Agent 审阅",
                                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                                color = palette.accent,
                                            )
                                        }
                                    }
                                }
                                // Wave P11-1: 高级提交操作（撤回最新未推提交 / Revert / Cherry-Pick）
                                val isHeadCommit = logResp?.commits?.firstOrNull()?.hash == detail.commit.hash
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    if (isHeadCommit) {
                                        Text(
                                            text = "撤回提交 (Soft)",
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                            color = coralTint,
                                            modifier = Modifier
                                                .clip(CircleShape)
                                                .background(coralTint.copy(alpha = if (dark) 0.14f else 0.10f))
                                                .border(0.75.dp, coralTint.copy(alpha = 0.4f), CircleShape)
                                                .clickable(enabled = !runningCommitAction) {
                                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    pendingCommitAction = "undo"
                                                }
                                                .padding(horizontal = 9.dp, vertical = 4.dp),
                                        )
                                    }
                                    Text(
                                        text = "Revert 回滚",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                                        color = palette.foreground,
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .background(palette.well)
                                            .border(0.75.dp, palette.hairline, CircleShape)
                                            .clickable(enabled = !runningCommitAction) {
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                pendingCommitAction = "revert"
                                            }
                                            .padding(horizontal = 9.dp, vertical = 4.dp),
                                    )
                                    Text(
                                        text = "Cherry-Pick",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                                        color = palette.foreground,
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .background(palette.well)
                                            .border(0.75.dp, palette.hairline, CircleShape)
                                            .clickable(enabled = !runningCommitAction) {
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                pendingCommitAction = "cherry-pick"
                                            }
                                            .padding(horizontal = 9.dp, vertical = 4.dp),
                                    )
                                }
                            }
                        }

                        if (detail.files.isEmpty()) {
                            item(key = "commit-no-diff") {
                                Text(
                                    text = "（合并提交或空提交，无文本补丁差异）",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = palette.mutedText,
                                    modifier = Modifier.padding(16.dp),
                                )
                            }
                        } else {
                            items(detail.files, key = { it.path }) { file ->
                                val expanded = expandedFiles[file.path] == true
                                val parsedLines = remember(file.path, file.patch) {
                                    if (file.patch.isBlank()) emptyList() else UnifiedDiffParser.parse(file.patch)
                                }
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(palette.card)
                                        .border(0.75.dp, palette.hairline, RoundedCornerShape(12.dp)),
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { expandedFiles[file.path] = !expanded }
                                            .padding(horizontal = 11.dp, vertical = 9.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text(
                                                text = file.path.substringAfterLast('/'),
                                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = codeFont, fontWeight = FontWeight.SemiBold),
                                                color = palette.foreground,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                val parent = file.path.substringBeforeLast('/', "")
                                                if (parent.isNotEmpty()) {
                                                    Text(
                                                        text = parent,
                                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = codeFont, fontSize = 10.sp),
                                                        color = palette.mutedText,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                        modifier = Modifier.weight(1f, fill = false),
                                                    )
                                                }
                                                if (file.insertions > 0) {
                                                    Text("+${file.insertions}", style = MaterialTheme.typography.labelSmall.copy(fontFamily = codeFont, fontSize = 10.sp), color = emeraldTint)
                                                }
                                                if (file.deletions > 0) {
                                                    Text("-${file.deletions}", style = MaterialTheme.typography.labelSmall.copy(fontFamily = codeFont, fontSize = 10.sp), color = coralTint)
                                                }
                                            }
                                        }
                                        Icon(
                                            imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                            contentDescription = null,
                                            tint = palette.mutedText,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }

                                    if (expanded && parsedLines.isNotEmpty()) {
                                        val lang = remember(file.path) { UnifiedDiffParser.guessLangFromPath(file.path) }
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .horizontalScroll(rememberScrollState())
                                                .padding(bottom = 8.dp),
                                        ) {
                                            parsedLines.take(160).forEach { line ->
                                                val lineBg = when (line.kind) {
                                                    DiffLineKind.ADD -> emeraldTint.copy(alpha = if (dark) 0.14f else 0.10f)
                                                    DiffLineKind.DEL -> coralTint.copy(alpha = if (dark) 0.14f else 0.10f)
                                                    DiffLineKind.HUNK -> palette.accentSoft
                                                    else -> Color.Transparent
                                                }
                                                val prefix = when (line.kind) {
                                                    DiffLineKind.ADD -> "+"
                                                    DiffLineKind.DEL -> "-"
                                                    DiffLineKind.HUNK -> ""
                                                    else -> " "
                                                }
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .background(lineBg)
                                                        .padding(horizontal = 10.dp, vertical = 1.dp),
                                                ) {
                                                    val rendered = if (line.kind == DiffLineKind.HUNK) {
                                                        AnnotatedString(line.content)
                                                    } else {
                                                        highlightCode(line.content, lang, highlightColors) ?: AnnotatedString(line.content)
                                                    }
                                                    Text(
                                                        text = prefix,
                                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = codeFont, fontSize = 11.sp),
                                                        color = when (line.kind) {
                                                            DiffLineKind.ADD -> emeraldTint
                                                            DiffLineKind.DEL -> coralTint
                                                            else -> palette.mutedText
                                                        },
                                                        modifier = Modifier.width(12.dp),
                                                    )
                                                    Text(
                                                        text = rendered,
                                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = codeFont, fontSize = 11.sp),
                                                        color = if (line.kind == DiffLineKind.HUNK) palette.accent else palette.foreground,
                                                        softWrap = false,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        item { Spacer(Modifier.height(12.dp)) }
                    }
                }
            }
        }
        pendingCommitAction?.let { action ->
            val shaShort = activeCommit.shortHash.ifBlank { activeCommit.hash.take(7) }
            val (dlgTitle, dlgDesc, confirmLabel) = when (action) {
                "undo" -> Triple(
                    "撤回最近一次提交",
                    "将执行 git reset --soft HEAD~1 撤回「${activeCommit.subject}」，所有修改会安全保留在暂存区。若提交已推送至远端会被自动拦截。",
                    "确认撤回",
                )
                "revert" -> Triple(
                    "Revert 提交 $shaShort",
                    "将生成一个新的反向提交来安全撤销「${activeCommit.subject}」。若发生冲突会自动中止以保持工作区洁净。",
                    "确认 Revert",
                )
                else -> Triple(
                    "Cherry-Pick 提交 $shaShort",
                    "将把「${activeCommit.subject}」的变更重放到当前分支。若发生冲突会自动中止以保持工作区洁净。",
                    "确认应用",
                )
            }
            AlertDialog(
                onDismissRequest = { if (!runningCommitAction) pendingCommitAction = null },
                title = { Text(dlgTitle) },
                text = { Text(dlgDesc, style = MaterialTheme.typography.bodySmall, color = palette.secondaryText) },
                confirmButton = {
                    Button(
                        enabled = !runningCommitAction,
                        onClick = {
                            val creds = store.currentCreds() ?: return@Button
                            runningCommitAction = true
                            scope.launch {
                                when (action) {
                                    "undo" -> runCatching { store.api.gitUndoLastCommit(creds, threadId) }
                                        .onSuccess { res ->
                                            Toast.makeText(context, res.output.ifBlank { "已撤回提交" }, Toast.LENGTH_SHORT).show()
                                            pendingCommitAction = null
                                            selectedCommit = null
                                            commitDiff = null
                                            loadLog()
                                            onMutated?.invoke()
                                        }
                                        .onFailure { Toast.makeText(context, it.message ?: "撤回提交失败", Toast.LENGTH_LONG).show() }
                                    "revert" -> runCatching { store.api.gitRevertCommit(creds, threadId, activeCommit.hash.ifBlank { shaShort }) }
                                        .onSuccess { res ->
                                            Toast.makeText(context, "已 Revert 生成 ${res.hash}", Toast.LENGTH_SHORT).show()
                                            pendingCommitAction = null
                                            selectedCommit = null
                                            commitDiff = null
                                            loadLog()
                                            onMutated?.invoke()
                                        }
                                        .onFailure { Toast.makeText(context, it.message ?: "Revert 失败", Toast.LENGTH_LONG).show() }
                                    else -> runCatching { store.api.gitCherryPickCommit(creds, threadId, activeCommit.hash.ifBlank { shaShort }) }
                                        .onSuccess { res ->
                                            Toast.makeText(context, "已 Cherry-Pick 生成 ${res.hash}", Toast.LENGTH_SHORT).show()
                                            pendingCommitAction = null
                                            selectedCommit = null
                                            commitDiff = null
                                            loadLog()
                                            onMutated?.invoke()
                                        }
                                        .onFailure { Toast.makeText(context, it.message ?: "Cherry-Pick 失败", Toast.LENGTH_LONG).show() }
                                }
                                runningCommitAction = false
                            }
                        },
                    ) {
                        Text(if (runningCommitAction) "执行中…" else confirmLabel)
                    }
                },
                dismissButton = {
                    TextButton(enabled = !runningCommitAction, onClick = { pendingCommitAction = null }) {
                        Text("取消")
                    }
                },
            )
        }
        return
    }

    // Commit List View
    val filteredCommits = remember(logResp?.commits, searchQuery) {
        filterGitCommits(logResp?.commits.orEmpty(), searchQuery)
    }

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 4.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(palette.well)
                .border(0.75.dp, palette.hairline, RoundedCornerShape(12.dp))
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(Icons.Rounded.Search, contentDescription = null, tint = palette.mutedText, modifier = Modifier.size(16.dp))
            BasicTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodySmall.copy(color = palette.foreground),
                cursorBrush = SolidColor(palette.accent),
                modifier = Modifier.weight(1f),
                decorationBox = { inner ->
                    if (searchQuery.isEmpty()) {
                        Text("搜索提交标题、哈希或作者…", style = MaterialTheme.typography.bodySmall, color = palette.mutedText)
                    }
                    inner()
                },
            )
            if (searchQuery.isNotEmpty()) {
                Icon(
                    Icons.Rounded.Close,
                    contentDescription = "清空",
                    tint = palette.mutedText,
                    modifier = Modifier.size(16.dp).clickable { searchQuery = "" },
                )
            }
        }

        when {
            loading && logResp == null -> {
                Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = palette.accent, strokeWidth = 2.4.dp)
                }
            }
            errorMsg != null -> {
                Box(modifier = Modifier.weight(1f).fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(errorMsg!!, color = palette.danger, style = MaterialTheme.typography.bodySmall)
                        OutlinedButton(onClick = { loadLog() }) { Text("重试") }
                    }
                }
            }
            filteredCommits.isEmpty() -> {
                Box(modifier = Modifier.weight(1f).fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                    Text(
                        text = if (searchQuery.isNotBlank()) "未找到匹配「$searchQuery」的提交" else "当前仓库暂无提交记录",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.mutedText,
                    )
                }
            }
            else -> {
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(filteredCommits, key = { it.hash.ifBlank { it.shortHash } }) { commit ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(palette.card)
                                .border(0.75.dp, palette.hairline, RoundedCornerShape(14.dp))
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    openCommit(commit)
                                }
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = commit.shortHash,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFamily = codeFont,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 10.5.sp,
                                    ),
                                    color = palette.accent,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(palette.accentSoft)
                                        .clickable {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            copySha(commit.shortHash)
                                        }
                                        .padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                                commit.refs.take(2).forEach { ref ->
                                    Text(
                                        text = ref,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontFamily = codeFont,
                                            fontSize = 9.5.sp,
                                            fontWeight = FontWeight.Medium,
                                        ),
                                        color = palette.secondaryText,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(5.dp))
                                            .background(palette.well)
                                            .border(0.6.dp, palette.hairline, RoundedCornerShape(5.dp))
                                            .padding(horizontal = 5.dp, vertical = 1.dp),
                                    )
                                }
                                Spacer(Modifier.weight(1f))
                                Text(
                                    text = formatRelativeShort(commit.authoredAt),
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                                    color = palette.mutedText,
                                )
                            }
                            Text(
                                text = commit.subject.ifBlank { "(无提交说明)" },
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = palette.foreground,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = commit.authorName.ifBlank { "unknown" },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.mutedText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    if (commit.filesChanged > 0) {
                                        Text(
                                            text = "${commit.filesChanged} 文件",
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = codeFont, fontSize = 10.5.sp),
                                            color = palette.secondaryText,
                                        )
                                    }
                                    if (commit.additions > 0) {
                                        Text("+${commit.additions}", style = MaterialTheme.typography.labelSmall.copy(fontFamily = codeFont, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold), color = emeraldTint)
                                    }
                                    if (commit.deletions > 0) {
                                        Text("-${commit.deletions}", style = MaterialTheme.typography.labelSmall.copy(fontFamily = codeFont, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold), color = coralTint)
                                    }
                                }
                            }
                        }
                    }
                    item { Spacer(Modifier.height(14.dp)) }
                }
            }
        }
    }
}
