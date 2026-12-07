package dev.keycode.app.ui.screens

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AddComment
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Commit
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.RateReview
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Source
import androidx.compose.material.icons.rounded.UnfoldLess
import androidx.compose.material.icons.rounded.UnfoldMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.keycode.app.R
import dev.keycode.app.data.GitDiffFile
import dev.keycode.app.data.GitFileChange
import dev.keycode.app.data.GitStashEntry
import dev.keycode.app.data.GitStatusResponse
import dev.keycode.app.data.KeyCodeStore
import dev.keycode.app.ui.components.GitBranchSheet
import dev.keycode.app.ui.components.GitHubPrCiPanel
import dev.keycode.app.ui.components.GitStashSheet
import dev.keycode.app.ui.components.GitSyncActionStrip
import dev.keycode.app.ui.components.apsisSheetCard
import dev.keycode.app.data.UiMaterialStyle
import dev.keycode.app.ui.components.KcIcon
import dev.keycode.app.ui.components.KeyCodeHeader
import dev.keycode.app.ui.components.LocalUiMaterialStyle
import dev.keycode.app.ui.components.PixelSegmentBar
import dev.keycode.app.ui.components.highlightCode
import dev.keycode.app.ui.components.rememberHighlightColors
import dev.keycode.app.ui.components.retroGridCanvas
import dev.keycode.app.ui.components.retroHardBox
import dev.keycode.app.ui.components.retroLcdScreen
import dev.keycode.app.ui.components.retroLcdTokens
import dev.keycode.app.ui.components.springPress
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import dev.keycode.app.ui.theme.MotionTokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

private enum class DiffFilterMode(val label: String) {
    ALL("全部"),
    MODIFIED("修改"),
    ADDED("新增"),
    ANNOTATED("已批注"),
    UNREVIEWED("未审"),
}

private data class CommentDraftTarget(
    val filePath: String,
    val lineIndex: Int?,
    val lineNumber: Int?,
    val lineKind: DiffLineKind?,
    val codeLine: String?,
    val editingCommentId: String? = null,
    val initialText: String = "",
)

private val QUICK_REVIEW_PRESETS = listOf(
    "检查边界条件",
    "简化这段逻辑",
    "补充单元测试",
    "优化命名与注释",
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GitScreen(
    store: KeyCodeStore,
    threadId: String,
    onBack: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val dark = palette.canvas.luminance() < 0.18f
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current

    var statusResp by remember { mutableStateOf<GitStatusResponse?>(null) }
    var diffFiles by remember { mutableStateOf<List<GitDiffFile>>(emptyList()) }
    var parsedDiffByPath by remember { mutableStateOf<Map<String, List<ParsedDiffLine>>>(emptyMap()) }
    var loading by remember { mutableStateOf(true) }
    var commitMessage by remember { mutableStateOf("") }
    var committing by remember { mutableStateOf(false) }
    var showCommitDialog by remember { mutableStateOf(false) }
    var showWorktreeDialog by remember { mutableStateOf(false) }
    var showBranchSheet by remember { mutableStateOf(false) }
    var showStashSheet by remember { mutableStateOf(false) }
    var stashes by remember { mutableStateOf<List<GitStashEntry>>(emptyList()) }
    var syncBusyAction by remember { mutableStateOf<String?>(null) }
    var pendingDiscardFile by remember { mutableStateOf<GitDiffFile?>(null) }
    var discarding by remember { mutableStateOf(false) }
    var showSendReviewDialog by remember { mutableStateOf(false) }
    var filterMode by remember { mutableStateOf(DiffFilterMode.ALL) }
    var activeGitTab by remember { mutableStateOf("changes") }

    // 审查批注列表、已审状态与展开状态（按会话隔离）
    val reviewComments = remember(threadId) { mutableStateListOf<DiffReviewComment>() }
    val reviewedPaths = remember(threadId) { mutableStateMapOf<String, Boolean>() }
    val expandedPaths = remember(threadId) { mutableStateMapOf<String, Boolean>() }
    var activeCommentTarget by remember { mutableStateOf<CommentDraftTarget?>(null) }

    fun refresh(waitForRouteTransition: Boolean = false) {
        scope.launch {
            val startedAt = android.os.SystemClock.uptimeMillis()
            loading = true
            val creds = store.currentCreds() ?: run {
                loading = false
                return@launch
            }
            runCatching {
                val s = async { store.api.getGitStatus(creds, threadId) }
                val d = async { store.api.getGitDiff(creds, threadId) }
                val st = async { runCatching { store.api.listGitStashes(creds, threadId) }.getOrDefault(emptyList()) }
                val statusVal = s.await()
                val diffVal = d.await()
                val stashVal = st.await()
                // 在后台线程预先解析全部 Unified Diff，避免 UI 线程首帧同步解析引发掉帧
                val parsedMap = withContext(Dispatchers.Default) {
                    diffVal.files.associate { f -> f.path to UnifiedDiffParser.parse(f.patch) }
                }
                Triple(Triple(statusVal, diffVal, stashVal), parsedMap, startedAt)
            }.onSuccess { (triple, parsedMap, t0) ->
                if (waitForRouteTransition) {
                    // 等 PredictiveBackNavHost 路由滑入动效（~240ms）落地后再提交重型列表状态，消除切页首帧 150ms 毛刺
                    val elapsed = android.os.SystemClock.uptimeMillis() - t0
                    val remain = 240L - elapsed
                    if (remain > 0L) delay(remain)
                }
                val (s, d, st) = triple
                statusResp = s
                diffFiles = d.files
                parsedDiffByPath = parsedMap
                stashes = st
                // 默认展开前 3 个文件（其余折叠防大提交卡顿）
                d.files.forEachIndexed { idx, f ->
                    if (!expandedPaths.containsKey(f.path)) {
                        expandedPaths[f.path] = idx < 3
                    }
                }
            }.onFailure {
                Toast.makeText(context, it.message ?: "读取 Git 状态失败", Toast.LENGTH_SHORT).show()
            }
            loading = false
        }
    }

    LaunchedEffect(threadId) {
        refresh(waitForRouteTransition = true)
    }

    val status = statusResp?.status
    val totalInsertions = remember(diffFiles) { diffFiles.sumOf { it.insertions } }
    val totalDeletions = remember(diffFiles) { diffFiles.sumOf { it.deletions } }
    val reviewedCount = diffFiles.count { reviewedPaths[it.path] == true }
    val annotatedFileSet = reviewComments.map { it.filePath }.toSet()
    val allExpanded = diffFiles.isNotEmpty() && diffFiles.all { expandedPaths[it.path] != false }

    val filteredFiles = remember(diffFiles, filterMode, reviewComments.size, reviewedPaths.toMap()) {
        when (filterMode) {
            DiffFilterMode.ALL -> diffFiles
            DiffFilterMode.MODIFIED -> diffFiles.filter { it.status == "modified" || it.status == "renamed" }
            DiffFilterMode.ADDED -> diffFiles.filter { it.status == "added" || it.status == "untracked" }
            DiffFilterMode.ANNOTATED -> diffFiles.filter { it.path in annotatedFileSet }
            DiffFilterMode.UNREVIEWED -> diffFiles.filter { reviewedPaths[it.path] != true }
        }
    }

    val emeraldTint = if (dark) Color(0xFF4ADE80) else Color(0xFF0F9D58)
    val coralTint = if (dark) Color(0xFFFB7185) else Color(0xFFE11D48)
    val violetTint = if (dark) Color(0xFFB794F4) else Color(0xFF7C3AED)
    val isRetro = LocalUiMaterialStyle.current == UiMaterialStyle.RETRO_LCD
    val retro = retroLcdTokens(dark)

    @Composable
    fun GitHeaderAction(
        pixelRes: Int,
        fallback: androidx.compose.ui.graphics.vector.ImageVector,
        desc: String,
        onClick: () -> Unit,
    ) {
        if (isRetro) {
            Box(
                modifier = Modifier
                    .padding(horizontal = 3.dp)
                    .size(34.dp)
                    .retroHardBox(
                        cornerRadius = 5.dp,
                        backgroundColor = retro.card,
                        borderColor = retro.border,
                        shadowColor = retro.hardShadow,
                        borderWidth = 1.5.dp,
                        shadowOffsetX = 1.5.dp,
                        shadowOffsetY = 2.dp,
                        topBevelColor = retro.topBevel,
                    )
                    .clickable(onClick = onClick),
                contentAlignment = Alignment.Center,
            ) {
                KcIcon(resId = pixelRes, contentDescription = desc, tint = retro.foreground, size = 15.dp)
            }
        } else {
            IconButton(onClick = onClick) {
                Icon(imageVector = fallback, contentDescription = desc, tint = palette.foreground)
            }
        }
    }

    Scaffold(
        containerColor = if (isRetro) retro.canvas else palette.canvas,
        contentColor = palette.foreground,
        topBar = {
            KeyCodeHeader(
                title = "变更审查",
                subtitle = status?.branch?.let { b ->
                    val prefix = if (status.isWorktree) "Worktree · " else ""
                    val ab = buildString {
                        if (status.ahead > 0) append(" ↑${status.ahead}")
                        if (status.behind > 0) append(" ↓${status.behind}")
                    }
                    "$prefix$b$ab"
                },
                onBack = onBack,
                actions = {
                    if (diffFiles.isNotEmpty()) {
                        GitHeaderAction(
                            pixelRes = R.drawable.ic_px_unfold,
                            fallback = if (allExpanded) Icons.Rounded.UnfoldLess else Icons.Rounded.UnfoldMore,
                            desc = if (allExpanded) "全部折叠" else "全部展开",
                        ) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            val next = !allExpanded
                            diffFiles.forEach { expandedPaths[it.path] = next }
                        }
                    }
                    if (status?.isRepo == true && !status.isWorktree) {
                        GitHeaderAction(
                            pixelRes = R.drawable.ic_px_plus,
                            fallback = Icons.Rounded.Add,
                            desc = "创建 Worktree",
                        ) { showWorktreeDialog = true }
                    }
                    GitHeaderAction(
                        pixelRes = R.drawable.ic_px_refresh,
                        fallback = Icons.Rounded.Refresh,
                        desc = "刷新",
                    ) { refresh() }
                },
            )
        },
        bottomBar = {
            if (activeGitTab == "changes" && status?.isRepo == true && (diffFiles.isNotEmpty() || reviewComments.isNotEmpty())) {
                Surface(
                    color = if (isRetro) retro.consoleShell else palette.card,
                    contentColor = palette.foreground,
                    tonalElevation = 0.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(if (isRetro) 1.75.dp else 0.75.dp, if (isRetro) retro.border else palette.border)
                        .navigationBarsPadding(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (reviewComments.isNotEmpty()) {
                            if (diffFiles.isNotEmpty()) {
                                if (isRetro) {
                                    Row(
                                        modifier = Modifier
                                            .retroHardBox(
                                                cornerRadius = 6.dp,
                                                backgroundColor = retro.card,
                                                borderColor = retro.border,
                                                shadowColor = retro.hardShadow,
                                                borderWidth = 1.5.dp,
                                                shadowOffsetX = 1.5.dp,
                                                shadowOffsetY = 2.dp,
                                                topBevelColor = retro.topBevel,
                                            )
                                            .clickable { showCommitDialog = true }
                                            .padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                    ) {
                                        KcIcon(resId = R.drawable.ic_px_commit, size = 15.dp, tint = retro.foreground)
                                        Text("提交", style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold), color = retro.foreground)
                                    }
                                } else {
                                    OutlinedButton(
                                        onClick = { showCommitDialog = true },
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                    ) {
                                        Icon(Icons.Rounded.Commit, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("提交", style = MaterialTheme.typography.labelLarge)
                                    }
                                }
                            }
                            if (isRetro) {
                                Row(
                                    modifier = Modifier
                                        .weight(1f)
                                        .retroHardBox(
                                            cornerRadius = 6.dp,
                                            backgroundColor = retro.sendYellow,
                                            borderColor = retro.border,
                                            shadowColor = retro.hardShadow,
                                            borderWidth = 1.75.dp,
                                            shadowOffsetX = 2.dp,
                                            shadowOffsetY = 2.dp,
                                            topBevelColor = retro.sendYellowHighlight,
                                        )
                                        .clickable {
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            showSendReviewDialog = true
                                        }
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center,
                                ) {
                                    KcIcon(resId = R.drawable.ic_px_send, size = 14.dp, tint = retro.sendYellowInk)
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = "发送 ${reviewComments.size} 条批注给 Agent",
                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                        color = retro.sendYellowInk,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            } else {
                                Button(
                                    onClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        showSendReviewDialog = true
                                    },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = palette.accent,
                                        contentColor = palette.onAccent,
                                    ),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.Send,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = "发送 ${reviewComments.size} 条批注给 Agent",
                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                    )
                                }
                            }
                        } else {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = "${diffFiles.size} 个变更文件",
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                    color = palette.foreground,
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        text = "+$totalInsertions",
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current),
                                        color = emeraldTint,
                                    )
                                    Text(
                                        text = "-$totalDeletions",
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current),
                                        color = coralTint,
                                    )
                                    Text(
                                        text = "· 已审 $reviewedCount/${diffFiles.size}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = palette.mutedText,
                                    )
                                }
                            }
                            if (isRetro) {
                                Row(
                                    modifier = Modifier
                                        .retroHardBox(
                                            cornerRadius = 6.dp,
                                            backgroundColor = retro.sendYellow,
                                            borderColor = retro.border,
                                            shadowColor = retro.hardShadow,
                                            borderWidth = 1.75.dp,
                                            shadowOffsetX = 2.dp,
                                            shadowOffsetY = 2.dp,
                                            topBevelColor = retro.sendYellowHighlight,
                                        )
                                        .clickable { showCommitDialog = true }
                                        .padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    KcIcon(resId = R.drawable.ic_px_commit, size = 15.dp, tint = retro.sendYellowInk)
                                    Text(
                                        text = "暂存并提交",
                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                        color = retro.sendYellowInk,
                                    )
                                }
                            } else {
                                Button(
                                    onClick = { showCommitDialog = true },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = palette.accent,
                                        contentColor = palette.onAccent,
                                    ),
                                ) {
                                    Icon(Icons.Rounded.Commit, contentDescription = null, modifier = Modifier.size(17.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("暂存并提交", style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold))
                                }
                            }
                        }
                    }
                }
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .then(if (isRetro) Modifier.retroGridCanvas(dark = dark) else Modifier)
                .padding(padding),
        ) {
            // P3-1 & P3-4 Top Tab Switch: 本地变更 / GitHub PR & CI / Worktrees
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 6.dp)
                    .apsisSheetCard(glassCornerRadius = 12.dp)
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                listOf(
                    "changes" to "变更 (${diffFiles.size})",
                    "github" to "PR & CI",
                    "worktrees" to "Worktrees",
                ).forEach { (tabKey, label) ->
                    val selected = activeGitTab == tabKey
                    val tabShape = RoundedCornerShape(if (isRetro) 4.dp else 9.dp)
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(tabShape)
                            .background(if (selected) palette.accentSoft else Color.Transparent)
                            .then(
                                if (isRetro && selected) {
                                    Modifier.border(1.dp, palette.accent.copy(alpha = 0.65f), tabShape)
                                } else {
                                    Modifier
                                },
                            )
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                activeGitTab = tabKey
                            }
                            .padding(vertical = 7.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            ),
                            color = if (selected) palette.accent else palette.mutedText,
                        )
                    }
                }
            }

            when (activeGitTab) {
                "github" -> {
                    GitHubPrCiPanel(
                        threadId = threadId,
                        store = store,
                        onSendPromptToChat = { prompt ->
                            store.sendOptimistic(threadId, prompt, "auto", emptyList()) { err ->
                                Toast.makeText(context, err, Toast.LENGTH_LONG).show()
                            }
                            Toast.makeText(context, "已发送到当前会话", Toast.LENGTH_SHORT).show()
                            onBack()
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
                "worktrees" -> {
                    dev.keycode.app.ui.components.WorktreesManagerPanel(
                        threadId = threadId,
                        store = store,
                        onCreateWorktree = { showWorktreeDialog = true },
                        onMutated = { refresh() },
                        modifier = Modifier.weight(1f),
                    )
                }
                else -> {
            if (!loading && status?.isRepo == true) {
                GitSyncActionStrip(
                    branch = status.branch,
                    ahead = status.ahead,
                    behind = status.behind,
                    stashCount = stashes.size,
                    busyAction = syncBusyAction,
                    onOpenBranches = { showBranchSheet = true },
                    onPull = {
                        if (syncBusyAction != null) return@GitSyncActionStrip
                        val creds = store.currentCreds() ?: return@GitSyncActionStrip
                        syncBusyAction = "pull"
                        scope.launch {
                            runCatching { store.api.gitPull(creds, threadId, rebase = true) }
                                .onSuccess { res ->
                                    Toast.makeText(context, res.output.take(80).ifBlank { "Pull 完成" }, Toast.LENGTH_SHORT).show()
                                    refresh()
                                }
                                .onFailure { Toast.makeText(context, it.message ?: "Pull 失败", Toast.LENGTH_LONG).show() }
                            syncBusyAction = null
                        }
                    },
                    onPush = {
                        if (syncBusyAction != null) return@GitSyncActionStrip
                        val creds = store.currentCreds() ?: return@GitSyncActionStrip
                        syncBusyAction = "push"
                        scope.launch {
                            runCatching { store.api.gitPush(creds, threadId) }
                                .onSuccess { res ->
                                    Toast.makeText(context, res.output.take(80).ifBlank { "Push 成功" }, Toast.LENGTH_SHORT).show()
                                    refresh()
                                }
                                .onFailure { Toast.makeText(context, it.message ?: "Push 失败", Toast.LENGTH_LONG).show() }
                            syncBusyAction = null
                        }
                    },
                    onOpenStash = { showStashSheet = true },
                )
            }
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            when {
                loading -> CircularProgressIndicator(
                    color = palette.accent,
                    modifier = Modifier.align(Alignment.Center),
                )
                status?.isRepo != true -> {
                    Text(
                        text = "当前会话目录不是 Git 仓库",
                        color = palette.secondaryText,
                        modifier = Modifier.align(Alignment.Center),
                    )
                }
                diffFiles.isEmpty() -> {
                    Column(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            Icons.Rounded.Source,
                            contentDescription = null,
                            tint = palette.accent,
                            modifier = Modifier.size(36.dp),
                        )
                        Text(
                            text = "工作区很干净，当前没有未提交的改动",
                            color = palette.foreground,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        if (!status.isWorktree) {
                            OutlinedButton(onClick = { showWorktreeDialog = true }) {
                                Text("为当前会话创建隔离 Worktree")
                            }
                        }
                    }
                }
                else -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        // Top Review Summary & Filter Strip
                        item(key = "changes-summary") {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                if (isRetro) {
                                    val reviewRatio = if (diffFiles.isNotEmpty()) reviewedCount.toFloat() / diffFiles.size.toFloat() else 0f
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .retroLcdScreen(dark = dark, cornerRadius = 7.dp, borderWidth = 1.75.dp, hardShadowOffset = 2.dp)
                                            .padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalArrangement = Arrangement.spacedBy(7.dp),
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                        ) {
                                            Text(
                                                text = "■ ${diffFiles.size} 个文件变动",
                                                style = MaterialTheme.typography.bodyMedium.copy(
                                                    fontWeight = FontWeight.Bold,
                                                    fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                                                ),
                                                color = retro.lcdInk,
                                            )
                                            Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                                Text(
                                                    text = "+$totalInsertions",
                                                    style = MaterialTheme.typography.labelSmall.copy(
                                                        fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                                                        fontWeight = FontWeight.Bold,
                                                    ),
                                                    color = emeraldTint,
                                                )
                                                Text(
                                                    text = "-$totalDeletions",
                                                    style = MaterialTheme.typography.labelSmall.copy(
                                                        fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                                                        fontWeight = FontWeight.Bold,
                                                    ),
                                                    color = coralTint,
                                                )
                                            }
                                        }
                                        PixelSegmentBar(
                                            fraction = reviewRatio.toDouble(),
                                            onColor = emeraldTint,
                                            offColor = retro.lcdBarOff,
                                            segments = 10,
                                            height = 8.dp,
                                        )
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(
                                                text = "点击任意代码行写批注，审完回传 Agent",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = retro.lcdInkMuted,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f),
                                            )
                                            Text(
                                                text = "已审 $reviewedCount/${diffFiles.size}",
                                                style = MaterialTheme.typography.labelSmall.copy(
                                                    fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                                                    fontWeight = FontWeight.Bold,
                                                ),
                                                color = retro.lcdInk,
                                            )
                                        }
                                    }
                                } else {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(palette.card)
                                            .border(0.75.dp, palette.border, RoundedCornerShape(14.dp))
                                            .padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(30.dp)
                                                .clip(RoundedCornerShape(9.dp))
                                                .background(violetTint.copy(alpha = if (dark) 0.16f else 0.12f)),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.RateReview,
                                                contentDescription = null,
                                                tint = violetTint,
                                                modifier = Modifier.size(16.dp),
                                            )
                                        }
                                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            ) {
                                                Text(
                                                    text = "${diffFiles.size} 个文件变动",
                                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                                    color = palette.foreground,
                                                )
                                                Text(
                                                    text = "+$totalInsertions",
                                                    style = MaterialTheme.typography.labelSmall.copy(
                                                        fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                                                        fontWeight = FontWeight.SemiBold,
                                                    ),
                                                    color = emeraldTint,
                                                )
                                                Text(
                                                    text = "-$totalDeletions",
                                                    style = MaterialTheme.typography.labelSmall.copy(
                                                        fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                                                        fontWeight = FontWeight.SemiBold,
                                                    ),
                                                    color = coralTint,
                                                )
                                            }
                                            Text(
                                                text = "点击任意代码行添加行内批注，审完一键回传给 Agent 修改",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = palette.mutedText,
                                            )
                                        }
                                    }
                                }

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    DiffFilterMode.entries.forEach { mode ->
                                        if (mode == DiffFilterMode.ANNOTATED && reviewComments.isEmpty()) return@forEach
                                        val countLabel = when (mode) {
                                            DiffFilterMode.ALL -> " (${diffFiles.size})"
                                            DiffFilterMode.ANNOTATED -> " (${annotatedFileSet.size})"
                                            DiffFilterMode.UNREVIEWED -> " (${diffFiles.size - reviewedCount})"
                                            else -> ""
                                        }
                                        val selected = filterMode == mode
                                        if (isRetro) {
                                            Box(
                                                modifier = Modifier
                                                    .then(
                                                        if (selected) {
                                                            Modifier.retroLcdScreen(dark = dark, cornerRadius = 5.dp, borderWidth = 1.5.dp)
                                                        } else {
                                                            Modifier.retroHardBox(
                                                                cornerRadius = 5.dp,
                                                                backgroundColor = retro.card,
                                                                borderColor = retro.border,
                                                                shadowColor = retro.hardShadow,
                                                                borderWidth = 1.5.dp,
                                                                shadowOffsetX = 1.5.dp,
                                                                shadowOffsetY = 1.5.dp,
                                                            )
                                                        },
                                                    )
                                                    .clickable {
                                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                        filterMode = mode
                                                    }
                                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                            ) {
                                                Text(
                                                    text = "${mode.label}$countLabel",
                                                    style = MaterialTheme.typography.labelSmall.copy(
                                                        fontWeight = FontWeight.Bold,
                                                        fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                                                    ),
                                                    color = if (selected) retro.lcdInk else palette.secondaryText,
                                                )
                                            }
                                        } else {
                                            FilterChip(
                                                selected = selected,
                                                onClick = {
                                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    filterMode = mode
                                                },
                                                label = { Text("${mode.label}$countLabel") },
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        if (filteredFiles.isEmpty()) {
                            item(key = "filter-empty") {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 36.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = "当前筛选条件下暂无匹配文件",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = palette.mutedText,
                                    )
                                }
                            }
                        } else {
                            items(filteredFiles, key = { it.path }) { file ->
                                val fileComments = reviewComments.filter { it.filePath == file.path }
                                val isReviewed = reviewedPaths[file.path] == true
                                val isExpanded = expandedPaths[file.path] != false
                                val fileChange = status?.files?.firstOrNull { it.path == file.path }
                                DiffFileCard(
                                    file = file,
                                    fileChange = fileChange,
                                    preParsedLines = parsedDiffByPath[file.path],
                                    expanded = isExpanded,
                                    reviewed = isReviewed,
                                    comments = fileComments,
                                    onToggleExpand = { expandedPaths[file.path] = !isExpanded },
                                    onToggleReviewed = {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        val next = !isReviewed
                                        reviewedPaths[file.path] = next
                                        if (next) expandedPaths[file.path] = false
                                    },
                                    onToggleStageFile = { shouldUnstage ->
                                        val creds = store.currentCreds() ?: return@DiffFileCard
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        scope.launch {
                                            runCatching {
                                                store.api.gitStageFile(creds, threadId, file.path, unstage = shouldUnstage)
                                            }.onSuccess { res ->
                                                if (res.status != null && statusResp != null) {
                                                    statusResp = statusResp!!.copy(status = res.status)
                                                }
                                                Toast.makeText(
                                                    context,
                                                    if (shouldUnstage) "已取消暂存 ${file.path.substringAfterLast('/')}" else "已暂存 ${file.path.substringAfterLast('/')}",
                                                    Toast.LENGTH_SHORT,
                                                ).show()
                                            }.onFailure { e ->
                                                Toast.makeText(context, e.message ?: "暂存操作失败", Toast.LENGTH_LONG).show()
                                            }
                                        }
                                    },
                                    onStageHunk = { hunkHeader ->
                                        val creds = store.currentCreds() ?: return@DiffFileCard
                                        val hunkPatch = dev.keycode.app.ui.components.P4CodeEditHelper.extractHunkPatch(file.patch, hunkHeader)
                                        if (hunkPatch == null) {
                                            Toast.makeText(context, "无法提取该片段补丁", Toast.LENGTH_SHORT).show()
                                            return@DiffFileCard
                                        }
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        scope.launch {
                                            runCatching {
                                                store.api.gitStageHunk(creds, threadId, hunkPatch, unstage = false)
                                            }.onSuccess { res ->
                                                if (res.status != null && statusResp != null) {
                                                    statusResp = statusResp!!.copy(status = res.status)
                                                }
                                                Toast.makeText(context, "已暂存该代码片段", Toast.LENGTH_SHORT).show()
                                            }.onFailure { e ->
                                                Toast.makeText(context, e.message ?: "暂存片段失败（可能已暂存）", Toast.LENGTH_LONG).show()
                                            }
                                        }
                                    },
                                    onAddFileComment = {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        activeCommentTarget = CommentDraftTarget(
                                            filePath = file.path,
                                            lineIndex = null,
                                            lineNumber = null,
                                            lineKind = null,
                                            codeLine = null,
                                        )
                                    },
                                    onTapDiffLine = { parsed ->
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        activeCommentTarget = CommentDraftTarget(
                                            filePath = file.path,
                                            lineIndex = parsed.index,
                                            lineNumber = parsed.anchorLineNumber,
                                            lineKind = parsed.kind,
                                            codeLine = parsed.content,
                                        )
                                    },
                                    onEditComment = { existing ->
                                        activeCommentTarget = CommentDraftTarget(
                                            filePath = existing.filePath,
                                            lineIndex = existing.lineIndex,
                                            lineNumber = existing.lineNumber,
                                            lineKind = existing.lineKind,
                                            codeLine = existing.codeLine,
                                            editingCommentId = existing.id,
                                            initialText = existing.comment,
                                        )
                                    },
                                    onDeleteComment = { id ->
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        reviewComments.removeAll { it.id == id }
                                    },
                                    onDiscardFile = { pendingDiscardFile = file },
                                )
                            }
                        }
                    }
                }
            }
        }
            }
            }
        }
    }

    // Inline / File-Level Review Comment Dialog
    val draftTarget = activeCommentTarget
    if (draftTarget != null) {
        var commentText by remember(draftTarget) { mutableStateOf(draftTarget.initialText) }
        val fileName = draftTarget.filePath.substringAfterLast('/')
        val locationLabel = when {
            draftTarget.lineNumber != null && draftTarget.lineKind == DiffLineKind.DEL -> "$fileName · 旧 L${draftTarget.lineNumber}"
            draftTarget.lineNumber != null -> "$fileName · L${draftTarget.lineNumber}"
            else -> "$fileName · 整文件批注"
        }

        AlertDialog(
            onDismissRequest = { activeCommentTarget = null },
            title = {
                Text(
                    text = if (draftTarget.editingCommentId != null) "编辑批注" else "添加审查批注",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = locationLabel,
                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current),
                        color = palette.accent,
                    )
                    if (!draftTarget.codeLine.isNullOrBlank()) {
                        val barColor = when (draftTarget.lineKind) {
                            DiffLineKind.ADD -> emeraldTint
                            DiffLineKind.DEL -> coralTint
                            else -> palette.accent
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(palette.codeBackground)
                                .border(0.5.dp, palette.border, RoundedCornerShape(8.dp))
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(3.dp)
                                    .height(18.dp)
                                    .clip(CircleShape)
                                    .background(barColor),
                            )
                            Text(
                                text = draftTarget.codeLine.trim(),
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current),
                                color = palette.codeText,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    // One-tap quick review presets
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        QUICK_REVIEW_PRESETS.forEach { preset ->
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(palette.cardAlt)
                                    .border(0.5.dp, palette.border, CircleShape)
                                    .clickable {
                                        commentText = if (commentText.isBlank()) preset else "${commentText.trimEnd()}；$preset"
                                    }
                                    .padding(horizontal = 9.dp, vertical = 4.dp),
                            ) {
                                Text(
                                    text = preset,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.secondaryText,
                                )
                            }
                        }
                    }

                    OutlinedTextField(
                        value = commentText,
                        onValueChange = { commentText = it },
                        label = { Text("写下你的修改意见") },
                        placeholder = { Text("例如：这里需要判空，避免返回 null 时崩溃") },
                        minLines = 2,
                        maxLines = 5,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = commentText.isNotBlank(),
                    onClick = {
                        val cleaned = commentText.trim()
                        if (draftTarget.editingCommentId != null) {
                            val idx = reviewComments.indexOfFirst { it.id == draftTarget.editingCommentId }
                            if (idx >= 0) {
                                reviewComments[idx] = reviewComments[idx].copy(comment = cleaned)
                            }
                        } else {
                            reviewComments.add(
                                DiffReviewComment(
                                    id = UUID.randomUUID().toString(),
                                    filePath = draftTarget.filePath,
                                    lineIndex = draftTarget.lineIndex,
                                    lineNumber = draftTarget.lineNumber,
                                    lineKind = draftTarget.lineKind,
                                    codeLine = draftTarget.codeLine,
                                    comment = cleaned,
                                ),
                            )
                        }
                        activeCommentTarget = null
                    },
                ) {
                    Text(if (draftTarget.editingCommentId != null) "保存修改" else "添加批注")
                }
            },
            dismissButton = {
                TextButton(onClick = { activeCommentTarget = null }) { Text("取消") }
            },
        )
    }

    // Send Aggregated Review Comments to Agent Dialog
    if (showSendReviewDialog) {
        var extraNote by remember { mutableStateOf("") }
        val previewPrompt = remember(reviewComments.toList(), extraNote) {
            DiffReviewPromptBuilder.buildPrompt(reviewComments.toList(), extraNote)
        }
        AlertDialog(
            onDismissRequest = { showSendReviewDialog = false },
            title = {
                Text(
                    text = "回传 ${reviewComments.size} 条审查批注",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                )
            },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "以下结构化批注将直接发回当前会话，Agent 会按文件与行号逐项修复：",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.secondaryText,
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(palette.codeBackground)
                            .border(0.5.dp, palette.border, RoundedCornerShape(10.dp))
                            .padding(10.dp),
                    ) {
                        Text(
                            text = previewPrompt,
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                                lineHeight = 17.sp,
                            ),
                            color = palette.codeText,
                        )
                    }
                    OutlinedTextField(
                        value = extraNote,
                        onValueChange = { extraNote = it },
                        label = { Text("补充总评（可选）") },
                        singleLine = false,
                        maxLines = 3,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = previewPrompt.isNotBlank(),
                    onClick = {
                        showSendReviewDialog = false
                        val count = reviewComments.size
                        reviewComments.clear()
                        store.sendOptimistic(threadId, previewPrompt, "auto", emptyList()) { err ->
                            Toast.makeText(context, err, Toast.LENGTH_SHORT).show()
                        }
                        Toast.makeText(context, "已发送 $count 条代码审查批注给 Agent", Toast.LENGTH_SHORT).show()
                        onBack()
                    },
                ) {
                    Text("发送给 Agent")
                }
            },
            dismissButton = {
                TextButton(onClick = { showSendReviewDialog = false }) { Text("继续审查") }
            },
        )
    }

    // Compact Commit Dialog (P4-1: 支持「仅提交已暂存」或「全部提交」)
    if (showCommitDialog) {
        val stagedCount = status?.files?.count { it.staged } ?: 0
        var commitStagedOnly by remember(showCommitDialog, stagedCount) { mutableStateOf(stagedCount > 0) }
        AlertDialog(
            onDismissRequest = { if (!committing) showCommitDialog = false },
            title = {
                Text(
                    if (commitStagedOnly && stagedCount > 0) "提交已暂存 ($stagedCount 个文件)" else "暂存全部并提交 (${diffFiles.size} 个文件)",
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "当前变动：+$totalInsertions / -$totalDeletions" + if (stagedCount > 0) " · 已暂存 $stagedCount 项" else "",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.secondaryText,
                    )
                    if (stagedCount > 0) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(true to "仅提交已暂存 ($stagedCount)", false to "全部提交 (${diffFiles.size})").forEach { (isStagedMode, label) ->
                                val picked = commitStagedOnly == isStagedMode
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (picked) palette.accentSoft else palette.cardAlt)
                                        .border(1.dp, if (picked) palette.accent else palette.border, RoundedCornerShape(8.dp))
                                        .clickable { commitStagedOnly = isStagedMode }
                                        .padding(vertical = 7.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                        color = if (picked) palette.accent else palette.secondaryText,
                                    )
                                }
                            }
                        }
                    }
                    OutlinedTextField(
                        value = commitMessage,
                        onValueChange = { commitMessage = it },
                        label = { Text("提交说明（留空将自动生成）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = !committing,
                    onClick = {
                        scope.launch {
                            committing = true
                            val creds = store.currentCreds() ?: run {
                                committing = false
                                return@launch
                            }
                            runCatching {
                                store.api.commitGitChanges(
                                    creds = creds,
                                    threadId = threadId,
                                    message = commitMessage,
                                    stagedOnly = commitStagedOnly && stagedCount > 0,
                                )
                            }
                                .onSuccess { res ->
                                    commitMessage = ""
                                    showCommitDialog = false
                                    Toast.makeText(context, "已提交 ${res.hash}", Toast.LENGTH_SHORT).show()
                                    refresh()
                                }
                                .onFailure {
                                    Toast.makeText(context, it.message ?: "提交失败", Toast.LENGTH_SHORT).show()
                                }
                            committing = false
                        }
                    },
                ) {
                    Text(if (committing) "正在提交…" else "确认提交")
                }
            },
            dismissButton = {
                TextButton(enabled = !committing, onClick = { showCommitDialog = false }) { Text("取消") }
            },
        )
    }

    if (showWorktreeDialog) {
        var branchName by remember { mutableStateOf("") }
        var creating by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { showWorktreeDialog = false },
            title = { Text("创建隔离 Worktree") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "将在独立目录检出新分支并切换当前会话的工作目录，避免污染主分支。",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedTextField(
                        value = branchName,
                        onValueChange = { branchName = it },
                        label = { Text("新分支名称") },
                        placeholder = { Text("例如 feat/fix-login") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val b = branchName.trim()
                        if (b.isEmpty()) return@Button
                        scope.launch {
                            creating = true
                            val creds = store.currentCreds() ?: run {
                                creating = false
                                return@launch
                            }
                            runCatching { store.api.createWorktree(creds, threadId, b) }
                                .onSuccess {
                                    showWorktreeDialog = false
                                    Toast.makeText(context, "已切换到 Worktree: $b", Toast.LENGTH_SHORT).show()
                                    refresh()
                                }
                                .onFailure {
                                    Toast.makeText(context, it.message ?: "创建失败", Toast.LENGTH_SHORT).show()
                                }
                            creating = false
                        }
                    },
                    enabled = !creating && branchName.isNotBlank(),
                ) {
                    Text(if (creating) "创建中…" else "创建并切换")
                }
            },
            dismissButton = {
                TextButton(onClick = { showWorktreeDialog = false }) { Text("取消") }
            },
        )
    }

    if (showBranchSheet && status?.isRepo == true) {
        GitBranchSheet(
            currentBranch = status.branch,
            branches = statusResp?.branches.orEmpty(),
            busy = syncBusyAction == "checkout",
            onCheckout = { targetBranch, createNew ->
                val creds = store.currentCreds() ?: return@GitBranchSheet
                syncBusyAction = "checkout"
                scope.launch {
                    runCatching { store.api.gitCheckoutBranch(creds, threadId, targetBranch, create = createNew) }
                        .onSuccess { res ->
                            showBranchSheet = false
                            Toast.makeText(context, "已切换到分支 ${res.branch ?: targetBranch}", Toast.LENGTH_SHORT).show()
                            refresh()
                        }
                        .onFailure { Toast.makeText(context, it.message ?: "切换分支失败", Toast.LENGTH_LONG).show() }
                    syncBusyAction = null
                }
            },
            onDismiss = { showBranchSheet = false },
        )
    }

    if (showStashSheet && status?.isRepo == true) {
        GitStashSheet(
            stashes = stashes,
            hasChanges = diffFiles.isNotEmpty(),
            busy = syncBusyAction == "stash",
            onPushStash = { memo ->
                val creds = store.currentCreds() ?: return@GitStashSheet
                syncBusyAction = "stash"
                scope.launch {
                    runCatching { store.api.gitStashPush(creds, threadId, message = memo) }
                        .onSuccess { res ->
                            stashes = res.stashes
                            Toast.makeText(context, "已暂存工作区改动", Toast.LENGTH_SHORT).show()
                            refresh()
                        }
                        .onFailure { Toast.makeText(context, it.message ?: "暂存失败", Toast.LENGTH_LONG).show() }
                    syncBusyAction = null
                }
            },
            onPopStash = { ref ->
                val creds = store.currentCreds() ?: return@GitStashSheet
                syncBusyAction = "stash"
                scope.launch {
                    runCatching { store.api.gitStashPop(creds, threadId, stashRef = ref) }
                        .onSuccess { res ->
                            stashes = res.stashes
                            showStashSheet = false
                            Toast.makeText(context, "已恢复 $ref", Toast.LENGTH_SHORT).show()
                            refresh()
                        }
                        .onFailure { Toast.makeText(context, it.message ?: "恢复 Stash 失败", Toast.LENGTH_LONG).show() }
                    syncBusyAction = null
                }
            },
            onDismiss = { showStashSheet = false },
        )
    }

    pendingDiscardFile?.let { target ->
        AlertDialog(
            onDismissRequest = { if (!discarding) pendingDiscardFile = null },
            title = { Text(if (target.status == "untracked") "删除未跟踪文件？" else "撤销文件修改？") },
            text = {
                Text(
                    text =
                        if (target.status == "untracked") {
                            "将永久删除未跟踪的新文件：\n${target.path}"
                        } else {
                            "将放弃该文件的所有未提交修改并恢复到 HEAD：\n${target.path}"
                        },
                    style = MaterialTheme.typography.bodySmall,
                )
            },
            confirmButton = {
                Button(
                    enabled = !discarding,
                    onClick = {
                        val creds = store.currentCreds() ?: return@Button
                        discarding = true
                        scope.launch {
                            runCatching { store.api.gitDiscardFile(creds, threadId, target.path) }
                                .onSuccess {
                                    Toast.makeText(context, "已撤销 ${target.path.substringAfterLast('/')}", Toast.LENGTH_SHORT).show()
                                    pendingDiscardFile = null
                                    refresh()
                                }
                                .onFailure { Toast.makeText(context, it.message ?: "撤销失败", Toast.LENGTH_LONG).show() }
                            discarding = false
                        }
                    },
                ) {
                    Text(if (discarding) "处理中…" else "确认撤销")
                }
            },
            dismissButton = {
                TextButton(enabled = !discarding, onClick = { pendingDiscardFile = null }) { Text("取消") }
            },
        )
    }
}

@Composable
private fun DiffFileCard(
    file: GitDiffFile,
    fileChange: GitFileChange? = null,
    preParsedLines: List<ParsedDiffLine>? = null,
    expanded: Boolean,
    reviewed: Boolean,
    comments: List<DiffReviewComment>,
    onToggleExpand: () -> Unit,
    onToggleReviewed: () -> Unit,
    onToggleStageFile: (unstage: Boolean) -> Unit = {},
    onStageHunk: (hunkHeader: String) -> Unit = {},
    onAddFileComment: () -> Unit,
    onTapDiffLine: (ParsedDiffLine) -> Unit,
    onEditComment: (DiffReviewComment) -> Unit,
    onDeleteComment: (String) -> Unit,
    onDiscardFile: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val dark = palette.canvas.luminance() < 0.18f
    val shape = RoundedCornerShape(16.dp)

    val emeraldTint = if (dark) Color(0xFF4ADE80) else Color(0xFF0F9D58)
    val coralTint = if (dark) Color(0xFFFB7185) else Color(0xFFE11D48)
    val skyTint = if (dark) Color(0xFF60A5FA) else Color(0xFF2563EB)
    val amberTint = if (dark) Color(0xFFFBBF24) else Color(0xFFD97706)
    val violetTint = if (dark) Color(0xFFB794F4) else Color(0xFF7C3AED)

    val (statusLabel, statusTint) = when (file.status) {
        "added" -> "新增" to emeraldTint
        "deleted" -> "删除" to coralTint
        "renamed" -> "重命名" to violetTint
        "untracked" -> "未跟踪" to amberTint
        else -> "修改" to skyTint
    }

    val fileName = remember(file.path) { file.path.substringAfterLast('/') }
    val parentDir = remember(file.path) {
        val idx = file.path.lastIndexOf('/')
        if (idx > 0) file.path.substring(0, idx) else ""
    }
    val parsedLines = remember(file.patch, preParsedLines) { preParsedLines ?: UnifiedDiffParser.parse(file.patch) }
    var showAllDiffLines by remember(file.path) { mutableStateOf(false) }
    val lang = remember(file.path) { UnifiedDiffParser.guessLangFromPath(file.path) }
    val highlightColors = rememberHighlightColors(palette)
    val fileLevelComments = comments.filter { it.lineIndex == null }
    val commentsByLineIdx = remember(comments) {
        comments.filter { it.lineIndex != null }.groupBy { it.lineIndex!! }
    }

    val isRetroCard = LocalUiMaterialStyle.current == UiMaterialStyle.RETRO_LCD
    val retroCard = retroLcdTokens(dark)
    val targetBorderColor = when {
        comments.isNotEmpty() -> if (isRetroCard) violetTint else violetTint.copy(alpha = if (dark) 0.45f else 0.35f)
        reviewed -> if (isRetroCard) emeraldTint else emeraldTint.copy(alpha = if (dark) 0.30f else 0.25f)
        else -> if (isRetroCard) retroCard.border else palette.border
    }
    val borderColor by animateColorAsState(
        targetValue = targetBorderColor,
        animationSpec = tween(durationMillis = 160),
        label = "diff-card-border",
    )
    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = MotionTokens.MicroSpring,
        label = "diff-card-chevron",
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (isRetroCard) {
                    Modifier.retroHardBox(
                        cornerRadius = 7.dp,
                        backgroundColor = retroCard.card,
                        borderColor = borderColor,
                        shadowColor = retroCard.hardShadow,
                        borderWidth = 1.75.dp,
                        shadowOffsetX = 2.dp,
                        shadowOffsetY = 2.5.dp,
                        topBevelColor = retroCard.topBevel,
                    )
                } else {
                    Modifier
                        .clip(shape)
                        .background(palette.card)
                        .border(0.75.dp, borderColor, shape)
                },
            ),
    ) {
        // File Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onToggleExpand)
                .padding(start = 12.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(if (isRetroCard) 4.dp else 6.dp))
                    .background(statusTint.copy(alpha = if (dark) 0.16f else 0.12f))
                    .then(
                        if (isRetroCard) Modifier.border(1.25.dp, retroCard.border, RoundedCornerShape(4.dp))
                        else Modifier,
                    )
                    .padding(horizontal = 6.dp, vertical = 2.5.dp),
            ) {
                Text(
                    text = statusLabel,
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold, fontSize = 10.5.sp),
                    color = statusTint,
                )
            }

            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = fileName,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                    ),
                    color = if (reviewed) palette.secondaryText else palette.foreground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (parentDir.isNotEmpty()) {
                        Text(
                            text = parentDir,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current),
                            color = palette.mutedText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                    }
                    if (file.insertions > 0) {
                        Text(
                            text = "+${file.insertions}",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current),
                            color = emeraldTint,
                        )
                    }
                    if (file.deletions > 0) {
                        Text(
                            text = "-${file.deletions}",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current),
                            color = coralTint,
                        )
                    }
                    // P4-1: 单文件暂存状态切换芯片
                    val isStaged = fileChange?.staged == true
                    val isPartial = isStaged && fileChange?.unstaged == true
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(if (isRetroCard) 4.dp else 999.dp))
                            .background(
                                when {
                                    isPartial -> amberTint.copy(alpha = if (dark) 0.22f else 0.14f)
                                    isStaged -> emeraldTint.copy(alpha = if (dark) 0.22f else 0.14f)
                                    else -> palette.cardAlt
                                },
                            )
                            .border(
                                0.75.dp,
                                when {
                                    isPartial -> amberTint.copy(alpha = 0.6f)
                                    isStaged -> emeraldTint.copy(alpha = 0.6f)
                                    else -> palette.border
                                },
                                RoundedCornerShape(if (isRetroCard) 4.dp else 999.dp),
                            )
                            .clickable { onToggleStageFile(isStaged && !isPartial) }
                            .padding(horizontal = 6.dp, vertical = 1.5.dp),
                    ) {
                        Text(
                            text = when {
                                isPartial -> "部分暂存"
                                isStaged -> "已暂存"
                                else -> "+ 暂存"
                            },
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                            color = when {
                                isPartial -> amberTint
                                isStaged -> emeraldTint
                                else -> palette.secondaryText
                            },
                        )
                    }
                    if (comments.isNotEmpty()) {
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(violetTint.copy(alpha = if (dark) 0.20f else 0.14f))
                                .padding(horizontal = 6.dp, vertical = 1.dp),
                        ) {
                            Text(
                                text = "${comments.size} 批注",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
                                color = violetTint,
                            )
                        }
                    }
                }
            }

            // File-level comment action
            IconButton(onClick = onAddFileComment, modifier = Modifier.size(32.dp)) {
                Icon(
                    imageVector = Icons.Rounded.AddComment,
                    contentDescription = "添加文件批注",
                    tint = if (fileLevelComments.isNotEmpty()) violetTint else palette.mutedText,
                    modifier = Modifier.size(16.dp),
                )
            }

            // Single-file discard action (P2-4)
            IconButton(onClick = onDiscardFile, modifier = Modifier.size(32.dp)) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.Undo,
                    contentDescription = "撤销此文件改动",
                    tint = palette.mutedText,
                    modifier = Modifier.size(16.dp),
                )
            }

            // Reviewed checkmark toggle
            IconButton(onClick = onToggleReviewed, modifier = Modifier.size(32.dp)) {
                Icon(
                    imageVector = if (reviewed) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                    contentDescription = if (reviewed) "取消已审标记" else "标记为已审",
                    tint = if (reviewed) emeraldTint else palette.mutedText,
                    modifier = Modifier.size(18.dp),
                )
            }

            Icon(
                imageVector = Icons.Rounded.ExpandMore,
                contentDescription = null,
                tint = palette.mutedText,
                modifier = Modifier.size(18.dp).graphicsLayer { rotationZ = chevronRotation },
            )
        }

        // File-level comments
        if (fileLevelComments.isNotEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                fileLevelComments.forEach { c ->
                    InlineReviewCommentBubble(
                        comment = c,
                        accentTint = violetTint,
                        dark = dark,
                        onEdit = { onEditComment(c) },
                        onDelete = { onDeleteComment(c.id) },
                    )
                }
            }
        }

        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically(animationSpec = MotionTokens.ExpandSpring) + fadeIn(MotionTokens.FadeTween),
            exit = shrinkVertically(animationSpec = MotionTokens.SheetCollapseSpring) + fadeOut(MotionTokens.ExitFadeTween),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.codeBackground),
            ) {
                HorizontalDivider(color = palette.border, thickness = 0.5.dp)
                if (parsedLines.isEmpty()) {
                    Text(
                        text = "（二进制文件或暂无文本差异）",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.mutedText,
                        modifier = Modifier.padding(12.dp),
                    )
                } else {
                    val hScroll = rememberScrollState()
                    val initialCap = 80
                    val visibleLines = if (showAllDiffLines || parsedLines.size <= initialCap) {
                        parsedLines
                    } else {
                        parsedLines.take(initialCap)
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 6.dp),
                    ) {
                        for (line in visibleLines) {
                            val lineComments = commentsByLineIdx[line.index].orEmpty()
                            val hasComments = lineComments.isNotEmpty()
                            val bg = when {
                                hasComments -> violetTint.copy(alpha = if (dark) 0.16f else 0.10f)
                                line.kind == DiffLineKind.ADD -> Color(0xFF16A34A).copy(alpha = if (dark) 0.16f else 0.11f)
                                line.kind == DiffLineKind.DEL -> Color(0xFFDC2626).copy(alpha = if (dark) 0.16f else 0.10f)
                                line.kind == DiffLineKind.HUNK -> palette.accent.copy(alpha = if (dark) 0.12f else 0.08f)
                                else -> Color.Transparent
                            }

                            if (line.kind == DiffLineKind.HUNK) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(bg)
                                        .padding(horizontal = 10.dp, vertical = 3.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        text = line.content,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                                            lineHeight = 18.sp,
                                        ),
                                        color = palette.accent,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    if (file.status != "untracked") {
                                        Text(
                                            text = "+ 暂存片段",
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                                            color = emeraldTint,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(4.dp))
                                                .background(emeraldTint.copy(alpha = if (dark) 0.18f else 0.12f))
                                                .clickable { onStageHunk(line.content) }
                                                .padding(horizontal = 6.dp, vertical = 1.dp),
                                        )
                                    }
                                }
                            } else {
                                val prefixColor = when (line.kind) {
                                    DiffLineKind.ADD -> emeraldTint
                                    DiffLineKind.DEL -> coralTint
                                    else -> palette.mutedText.copy(alpha = 0.5f)
                                }
                                val highlighted = remember(lang, line.content, highlightColors) {
                                    if (lang.isNotEmpty() && line.content.isNotBlank()) {
                                        highlightCode(lang, line.content, highlightColors)
                                    } else {
                                        null
                                    }
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(bg)
                                        .clickable { onTapDiffLine(line) }
                                        .padding(vertical = 1.dp),
                                    verticalAlignment = Alignment.Top,
                                ) {
                                    // Subtle left indicator bar on annotated lines
                                    Box(
                                        modifier = Modifier
                                            .width(3.dp)
                                            .height(19.dp)
                                            .background(if (hasComments) violetTint else Color.Transparent),
                                    )
                                    // Line number gutter (old / new, single-line fits 4-digit line numbers)
                                    Text(
                                        text = line.oldLine?.toString().orEmpty(),
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                                            fontSize = 10.sp,
                                            lineHeight = 19.sp,
                                            fontFeatureSettings = "tnum",
                                        ),
                                        color = palette.mutedText.copy(alpha = 0.55f),
                                        textAlign = TextAlign.End,
                                        maxLines = 1,
                                        softWrap = false,
                                        modifier = Modifier
                                            .width(34.dp)
                                            .padding(end = 4.dp),
                                    )
                                    Text(
                                        text = line.newLine?.toString().orEmpty(),
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                                            fontSize = 10.sp,
                                            lineHeight = 19.sp,
                                            fontFeatureSettings = "tnum",
                                        ),
                                        color = palette.mutedText.copy(alpha = 0.72f),
                                        textAlign = TextAlign.End,
                                        maxLines = 1,
                                        softWrap = false,
                                        modifier = Modifier
                                            .width(34.dp)
                                            .padding(end = 5.dp),
                                    )
                                    // Diff prefix (+ / - / space)
                                    Text(
                                        text = line.prefix,
                                        style = MaterialTheme.typography.bodySmall.copy(
                                            fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                                            fontWeight = FontWeight.Bold,
                                            lineHeight = 19.sp,
                                        ),
                                        color = prefixColor,
                                        modifier = Modifier.width(12.dp),
                                    )
                                    // Syntax-highlighted code content (shared horizontal scroll across card)
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .horizontalScroll(hScroll)
                                            .padding(end = 10.dp),
                                    ) {
                                        Text(
                                            text = highlighted ?: AnnotatedString(line.content.ifEmpty { " " }),
                                            style = MaterialTheme.typography.bodySmall.copy(
                                                fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                                                lineHeight = 19.sp,
                                            ),
                                            color = when (line.kind) {
                                                DiffLineKind.ADD -> if (highlighted != null) palette.codeText else emeraldTint
                                                DiffLineKind.DEL -> if (highlighted != null) palette.codeText.copy(alpha = 0.85f) else coralTint
                                                else -> palette.codeText.copy(alpha = 0.90f)
                                            },
                                            softWrap = false,
                                        )
                                    }
                                }

                                // Render inline review comments immediately underneath the annotated line
                                if (hasComments) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(start = 10.dp, end = 10.dp, top = 4.dp, bottom = 6.dp),
                                        verticalArrangement = Arrangement.spacedBy(5.dp),
                                    ) {
                                        lineComments.forEach { c ->
                                            InlineReviewCommentBubble(
                                                comment = c,
                                                accentTint = violetTint,
                                                dark = dark,
                                                onEdit = { onEditComment(c) },
                                                onDelete = { onDeleteComment(c.id) },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        if (!showAllDiffLines && parsedLines.size > initialCap) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { showAllDiffLines = true }
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = "展开剩余 ${parsedLines.size - initialCap} 行差异",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = palette.accent,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun InlineReviewCommentBubble(
    comment: DiffReviewComment,
    accentTint: Color,
    dark: Boolean,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val shape = RoundedCornerShape(10.dp)
    val locTag = when {
        comment.lineNumber != null && comment.lineKind == DiffLineKind.DEL -> "旧 L${comment.lineNumber}"
        comment.lineNumber != null -> "L${comment.lineNumber}"
        else -> "整文件"
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(accentTint.copy(alpha = if (dark) 0.14f else 0.10f))
            .border(0.75.dp, accentTint.copy(alpha = if (dark) 0.38f else 0.30f), shape)
            .clickable(onClick = onEdit)
            .padding(start = 10.dp, end = 6.dp, top = 7.dp, bottom = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(5.dp))
                .background(accentTint.copy(alpha = if (dark) 0.24f else 0.16f))
                .padding(horizontal = 5.dp, vertical = 2.dp),
        ) {
            Text(
                text = locTag,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
                color = accentTint,
            )
        }
        Text(
            text = comment.comment,
            style = MaterialTheme.typography.bodySmall.copy(lineHeight = 18.sp),
            color = palette.foreground,
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = onEdit, modifier = Modifier.size(26.dp)) {
            Icon(
                imageVector = Icons.Rounded.Edit,
                contentDescription = "编辑批注",
                tint = palette.mutedText,
                modifier = Modifier.size(14.dp),
            )
        }
        IconButton(onClick = onDelete, modifier = Modifier.size(26.dp)) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = "删除批注",
                tint = palette.mutedText,
                modifier = Modifier.size(15.dp),
            )
        }
    }
}
