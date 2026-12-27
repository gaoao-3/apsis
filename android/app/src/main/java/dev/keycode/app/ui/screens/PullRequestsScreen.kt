package dev.keycode.app.ui.screens

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AddComment
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Merge
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.keycode.app.data.IssueDetailResponse
import dev.keycode.app.data.IssueInboxItem
import dev.keycode.app.data.IssueInboxResponse
import dev.keycode.app.data.KeyCodeStore
import dev.keycode.app.data.PullRequestCommentItem
import dev.keycode.app.data.PullRequestFilesDetailResponse
import dev.keycode.app.data.PullRequestInboxItem
import dev.keycode.app.data.PullRequestInboxResponse
import dev.keycode.app.data.PullRequestReviewFileItem
import dev.keycode.app.ui.components.LocalProjectFaviconAuth
import dev.keycode.app.ui.components.MarkdownView
import dev.keycode.app.ui.components.ProjectAvatarBadge
import dev.keycode.app.ui.components.ProjectFaviconAuth
import dev.keycode.app.ui.components.formatRelativeShort
import dev.keycode.app.ui.components.highlightCode
import dev.keycode.app.ui.components.rememberHighlightColors
import dev.keycode.app.ui.theme.LocalCodeFontFamily
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import kotlinx.coroutines.launch

enum class PullRequestQuickFilter(val label: String) {
    ALL("全部"),
    CI_FAILED("CI 失败"),
    NEEDS_REVIEW("待审阅"),
    DRAFT("草稿"),
}

enum class PrReviewFileFilter(val label: String) {
    ALL("全部"),
    UNVIEWED("未阅"),
    STALE("新提交"),
}

enum class PrReviewDecision(val apiValue: String, val label: String) {
    APPROVE("approve", "通过 (Approve)"),
    COMMENT("comment", "评论"),
    REQUEST_CHANGES("request_changes", "请求修改"),
}

internal fun canSubmitPrReview(decision: PrReviewDecision, body: String): Boolean =
    decision == PrReviewDecision.APPROVE || body.isNotBlank()

internal fun filterPrReviewFiles(
    files: List<PullRequestReviewFileItem>,
    filter: PrReviewFileFilter,
    pathQuery: String = "",
): List<PullRequestReviewFileItem> {
    val byStatus = when (filter) {
        PrReviewFileFilter.ALL -> files
        PrReviewFileFilter.UNVIEWED -> files.filter { !it.viewed || it.staleSinceViewed }
        PrReviewFileFilter.STALE -> files.filter { it.staleSinceViewed }
    }
    val q = pathQuery.trim().lowercase()
    if (q.isEmpty()) return byStatus
    return byStatus.filter { it.path.lowercase().contains(q) }
}

internal fun filterPullRequestInboxItems(
    pulls: List<PullRequestInboxItem>,
    projectId: String?,
    quickFilter: PullRequestQuickFilter,
    query: String,
    providerFilter: String? = null,
): List<PullRequestInboxItem> {
    val q = query.trim().lowercase()
    return pulls.filter { pr ->
        if (!projectId.isNullOrBlank() && pr.projectId != projectId) return@filter false
        if (!providerFilter.isNullOrBlank() && !pr.provider.equals(providerFilter, ignoreCase = true)) {
            return@filter false
        }
        when (quickFilter) {
            PullRequestQuickFilter.ALL -> Unit
            PullRequestQuickFilter.CI_FAILED -> if (pr.checks.state != "failure") return@filter false
            PullRequestQuickFilter.NEEDS_REVIEW -> if (pr.isDraft || pr.state.uppercase() != "OPEN" || pr.reviewDecision == "APPROVED") return@filter false
            PullRequestQuickFilter.DRAFT -> if (!pr.isDraft) return@filter false
        }
        if (q.isNotEmpty()) {
            val hay = "${pr.title} ${formatPrRefNumber(pr.provider, pr.number)} #${pr.number} ${pr.repo} ${pr.projectName} ${pr.provider} ${pr.headRefName} ${pr.author} ${pr.labels.joinToString(" ")}".lowercase()
            if (!hay.contains(q)) return@filter false
        }
        true
    }
}

internal fun formatPrLineNoteTarget(
    path: String,
    lineNumber: Int?,
    kind: DiffLineKind?,
): String {
    val cleanPath = path.trim()
    if (lineNumber == null || lineNumber <= 0) return cleanPath
    val tag = if (kind == DiffLineKind.DEL) "旧L$lineNumber" else "L$lineNumber"
    return "$cleanPath:$tag"
}

internal fun doesPrNoteBelongToFile(noteTarget: String, filePath: String): Boolean =
    noteTarget == filePath || noteTarget.startsWith("$filePath:")

internal fun extractPrNoteLineTag(noteTarget: String, filePath: String): String? =
    if (noteTarget.startsWith("$filePath:")) {
        noteTarget.removePrefix("$filePath:").takeIf { it.isNotBlank() }
    } else {
        null
    }

internal fun buildPrReviewCommentMarkdown(
    detail: PullRequestFilesDetailResponse,
    notes: List<Pair<String, String>>,
): String = buildString {
    if (notes.isEmpty()) return ""
    val ref = formatPrRefNumber(detail.provider, detail.pr.number)
    append("### 审阅批注（").append(ref).append("）\n\n")
    notes.forEachIndexed { idx, (path, note) ->
        append(idx + 1).append(". **`").append(path).append("`**：").append(note.trim()).append('\n')
    }
}.trim()

internal fun buildPrAgentFixPrompt(
    detail: PullRequestFilesDetailResponse,
    notes: List<Pair<String, String>>,
): String = buildString {
    val prPrefix = if (detail.provider.equals("gitlab", ignoreCase = true)) "MR !" else "PR #"
    append("请协助审阅并修复 ")
    append(prPrefix)
    append(detail.pr.number)
    append("（")
    append(detail.repo.nameWithOwner)
    append(" · 分支 ")
    append(detail.pr.headRefName)
    append(" → ")
    append(detail.pr.baseRefName)
    append("）：\n标题：")
    append(detail.pr.title)
    if (notes.isNotEmpty()) {
        append("\n\n我在移动端审阅 PR 时添加了以下批注，请逐条核对并修改代码：\n")
        notes.forEachIndexed { idx, (path, note) ->
            append("${idx + 1}. [$path] $note\n")
        }
    } else {
        append("\n\n请检查当前 PR 的主要变更、潜在边界问题与失败的 CI 检查，并给出修复方案。")
    }
}.trim()

/**
 * Wave P2-B / P3：跨平台 PR / MR 与 Issues 统一收件箱 + 逐文件已阅审阅 + Issue 一键 Worktree 交办。
 */
@Composable
fun PullRequestsScreen(
    store: KeyCodeStore,
    onOpenThread: (String) -> Unit,
    onBack: () -> Unit,
    initialSection: String = "pulls",
    initialProjectId: String? = null,
) {
    val state by store.state.collectAsState()
    val palette = LocalKeyCodePalette.current
    val dark = palette.canvas.luminance() < 0.18f
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val codeFont = LocalCodeFontFamily.current

    val normalizedInitialProjectId = initialProjectId?.takeIf { it.isNotBlank() }
    var activeSection by remember(initialSection) {
        mutableStateOf(if (initialSection.equals("issues", ignoreCase = true)) "issues" else "pulls")
    }
    var stateFilter by remember { mutableStateOf("open") } // "open" | "all"
    var selectedProjectId by remember(normalizedInitialProjectId) { mutableStateOf(normalizedInitialProjectId) }
    var selectedProvider by remember { mutableStateOf<String?>(null) }
    var quickFilter by remember { mutableStateOf(PullRequestQuickFilter.ALL) }
    var searchQuery by remember { mutableStateOf("") }

    var inbox by remember { mutableStateOf<PullRequestInboxResponse?>(null) }
    var loading by remember { mutableStateOf(true) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    // Wave P3: Issues inbox & detail state
    var issueInbox by remember { mutableStateOf<IssueInboxResponse?>(null) }
    var issueLoading by remember { mutableStateOf(false) }
    var issueError by remember { mutableStateOf<String?>(null) }
    var issueProjectId by remember(normalizedInitialProjectId) { mutableStateOf(normalizedInitialProjectId) }
    var issueProviderFilter by remember { mutableStateOf<String?>(null) }
    var issueSearchQuery by remember { mutableStateOf("") }
    var selectedIssue by remember { mutableStateOf<IssueInboxItem?>(null) }
    var issueDetailResp by remember { mutableStateOf<IssueDetailResponse?>(null) }
    var issueDetailLoading by remember { mutableStateOf(false) }
    var issueDetailError by remember { mutableStateOf<String?>(null) }
    var postingIssueComment by remember { mutableStateOf(false) }
    var sendingIssueToAgent by remember { mutableStateOf(false) }
    var showCreateIssueDialog by remember { mutableStateOf(false) }
    var creatingIssue by remember { mutableStateOf(false) }
    var togglingIssueState by remember { mutableStateOf(false) }
    var prReviewDecision by remember { mutableStateOf(PrReviewDecision.COMMENT) }

    // 选中的 PR 审阅详情态
    var selectedPr by remember { mutableStateOf<PullRequestInboxItem?>(null) }
    var detailResp by remember { mutableStateOf<PullRequestFilesDetailResponse?>(null) }
    var detailLoading by remember { mutableStateOf(false) }
    var detailError by remember { mutableStateOf<String?>(null) }
    val expandedFiles = remember { mutableStateMapOf<String, Boolean>() }
    val reviewNotes = remember { mutableStateListOf<Pair<String, String>>() }
    var draftingNotePath by remember { mutableStateOf<String?>(null) }
    var draftingNoteLinePreview by remember { mutableStateOf<String?>(null) }
    var draftingNoteText by remember { mutableStateOf("") }
    var showMergeDialog by remember { mutableStateOf(false) }
    var merging by remember { mutableStateOf(false) }
    var showToggleDraftDialog by remember { mutableStateOf(false) }
    var togglingPrDraft by remember { mutableStateOf(false) }
    var sendingToAgent by remember { mutableStateOf(false) }
    var showPublishCommentDialog by remember { mutableStateOf(false) }
    var prCommentDraft by remember { mutableStateOf("") }
    var postingPrComment by remember { mutableStateOf(false) }
    var reviewFileFilter by remember { mutableStateOf(PrReviewFileFilter.ALL) }
    var prDetailTab by remember { mutableStateOf("files") } // "files" | "discussion"
    var prQuickReplyDraft by remember { mutableStateOf("") }
    var sendingPrQuickReply by remember { mutableStateOf(false) }

    val activeCreds = store.currentCreds()
    val faviconAuth = remember(activeCreds?.baseUrl, activeCreds?.accessToken) {
        activeCreds?.let { ProjectFaviconAuth(it.baseUrl, it.accessToken) }
    }

    fun loadInbox(forceRefresh: Boolean = false) {
        scope.launch {
            loading = true
            errorMsg = null
            val creds = store.currentCreds()
            if (creds == null) {
                loading = false
                errorMsg = "尚未连接开发主机"
                return@launch
            }
            runCatching { store.api.getPullRequestInbox(creds, state = stateFilter, refresh = forceRefresh) }
                .onSuccess { res ->
                    inbox = res
                    if (forceRefresh) {
                        store.refreshBootstrap()
                    }
                }
                .onFailure { err ->
                    errorMsg = err.message ?: "加载 PR 收件箱失败"
                }
            loading = false
        }
    }

    fun openPrDetail(item: PullRequestInboxItem) {
        selectedPr = item
        detailResp = null
        detailError = null
        expandedFiles.clear()
        reviewNotes.clear()
        reviewFileFilter = PrReviewFileFilter.ALL
        prDetailTab = "files"
        prQuickReplyDraft = ""
        scope.launch {
            detailLoading = true
            val creds = store.currentCreds()
            if (creds == null) {
                detailLoading = false
                detailError = "尚未连接开发主机"
                return@launch
            }
            runCatching { store.api.getPullRequestFiles(creds, item.projectId, item.number) }
                .onSuccess { res ->
                    detailResp = res
                    res.files.forEachIndexed { idx, file ->
                        expandedFiles[file.path] = !file.viewed && idx < 2
                    }
                }
                .onFailure { err ->
                    detailError = err.message ?: "读取 PR 变更文件失败"
                }
            detailLoading = false
        }
    }

    fun toggleFileViewed(file: PullRequestReviewFileItem, nextViewed: Boolean) {
        val current = detailResp ?: return
        val creds = store.currentCreds() ?: return
        val sha = file.blobSha.ifBlank { current.headSha }
        // 乐观更新，响应瞬间跟手
        val optimisticFiles = current.files.map { f ->
            if (f.path == file.path) {
                f.copy(
                    viewed = nextViewed,
                    viewedHeadSha = if (nextViewed) sha else null,
                    staleSinceViewed = false,
                )
            } else {
                f
            }
        }
        detailResp = current.copy(
            files = optimisticFiles,
            viewedCount = optimisticFiles.count { it.viewed && !it.staleSinceViewed },
        )
        if (nextViewed) {
            expandedFiles[file.path] = false
        }
        scope.launch {
            runCatching {
                store.api.setPullRequestFilesViewed(
                    creds = creds,
                    projectId = current.projectId,
                    prNumber = current.pr.number,
                    repo = current.repo.nameWithOwner,
                    files = listOf(file.path to sha),
                    viewed = nextViewed,
                )
            }.onFailure { err ->
                Toast.makeText(context, err.message ?: "同步已阅状态失败", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun setAllFilesViewed(viewed: Boolean) {
        val current = detailResp ?: return
        val creds = store.currentCreds() ?: return
        val targets = current.files.map { f -> f.path to f.blobSha.ifBlank { current.headSha } }
        if (targets.isEmpty()) return
        val optimisticFiles = current.files.map { f ->
            val sha = f.blobSha.ifBlank { current.headSha }
            f.copy(viewed = viewed, viewedHeadSha = if (viewed) sha else null, staleSinceViewed = false)
        }
        detailResp = current.copy(
            files = optimisticFiles,
            viewedCount = if (viewed) optimisticFiles.size else 0,
        )
        if (viewed) {
            optimisticFiles.forEach { expandedFiles[it.path] = false }
        }
        scope.launch {
            runCatching {
                store.api.setPullRequestFilesViewed(
                    creds = creds,
                    projectId = current.projectId,
                    prNumber = current.pr.number,
                    repo = current.repo.nameWithOwner,
                    files = targets,
                    viewed = viewed,
                )
            }.onSuccess {
                Toast.makeText(context, if (viewed) "已全部标记为已阅" else "已清空已阅标记", Toast.LENGTH_SHORT).show()
            }.onFailure { err ->
                Toast.makeText(context, err.message ?: "更新失败", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun sendReviewToAgent(detail: PullRequestFilesDetailResponse) {
        if (sendingToAgent) return
        sendingToAgent = true
        scope.launch {
            val prompt = buildPrAgentFixPrompt(detail, reviewNotes.toList())
            val existingTid = detail.linkedThreadId
            if (!existingTid.isNullOrBlank()) {
                store.sendOptimistic(existingTid, prompt, "auto", emptyList()) { err ->
                    Toast.makeText(context, err, Toast.LENGTH_LONG).show()
                }
                sendingToAgent = false
                Toast.makeText(context, "已发送到关联会话", Toast.LENGTH_SHORT).show()
                onOpenThread(existingTid)
                return@launch
            }
            val creds = store.currentCreds()
            val project = state.projects.firstOrNull { it.id == detail.projectId }
            val created = if (creds != null) {
                runCatching {
                    store.api.createThread(
                        creds = creds,
                        projectId = detail.projectId,
                        title = "PR #${detail.pr.number}: ${detail.pr.title.take(36)}",
                        cwd = project?.rootPath ?: state.homeDir,
                    )
                }.getOrNull()
            } else {
                null
            }
            sendingToAgent = false
            if (created != null) {
                store.refreshBootstrap()
                store.sendOptimistic(created.id, prompt, "auto", emptyList()) { err ->
                    Toast.makeText(context, err, Toast.LENGTH_LONG).show()
                }
                Toast.makeText(context, "已创建会话并发送 PR 批注", Toast.LENGTH_SHORT).show()
                onOpenThread(created.id)
            } else {
                Toast.makeText(context, "创建关联会话失败", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun loadIssueInbox(forceRefresh: Boolean = false) {
        scope.launch {
            issueLoading = true
            issueError = null
            val creds = store.currentCreds()
            if (creds == null) {
                issueLoading = false
                issueError = "尚未连接开发主机"
                return@launch
            }
            runCatching { store.api.getIssueInbox(creds, state = stateFilter, refresh = forceRefresh) }
                .onSuccess { res -> issueInbox = res }
                .onFailure { err -> issueError = err.message ?: "加载 Issue 收件箱失败" }
            issueLoading = false
        }
    }

    fun openIssueDetail(item: IssueInboxItem) {
        selectedIssue = item
        issueDetailResp = null
        issueDetailError = null
        scope.launch {
            issueDetailLoading = true
            val creds = store.currentCreds()
            if (creds == null) {
                issueDetailLoading = false
                issueDetailError = "尚未连接开发主机"
                return@launch
            }
            runCatching { store.api.getIssueDetail(creds, item.projectId, item.number) }
                .onSuccess { res -> issueDetailResp = res }
                .onFailure { err -> issueDetailError = err.message ?: "读取 Issue 详情失败" }
            issueDetailLoading = false
        }
    }

    fun postCommentOnIssue(body: String, onCleared: () -> Unit) {
        val current = issueDetailResp ?: return
        if (postingIssueComment) return
        postingIssueComment = true
        scope.launch {
            val creds = store.currentCreds()
            if (creds == null) {
                postingIssueComment = false
                Toast.makeText(context, "尚未连接开发主机", Toast.LENGTH_SHORT).show()
                return@launch
            }
            runCatching {
                store.api.postIssueComment(creds, current.projectId, current.issue.number, body)
            }.onSuccess { res ->
                issueDetailResp = current.copy(comments = current.comments + res.comment)
                onCleared()
                Toast.makeText(context, "评论已发表到 ${formatVcsProviderLabel(current.provider)}", Toast.LENGTH_SHORT).show()
            }.onFailure { err ->
                Toast.makeText(context, err.message ?: "发表评论失败", Toast.LENGTH_LONG).show()
            }
            postingIssueComment = false
        }
    }

    fun toggleIssueState(targetState: String) {
        val current = issueDetailResp ?: return
        if (togglingIssueState) return
        togglingIssueState = true
        scope.launch {
            val creds = store.currentCreds()
            if (creds == null) {
                togglingIssueState = false
                Toast.makeText(context, "尚未连接开发主机", Toast.LENGTH_SHORT).show()
                return@launch
            }
            runCatching {
                store.api.updateProjectIssueState(creds, current.projectId, current.issue.number, targetState)
            }.onSuccess { res ->
                issueDetailResp = current.copy(issue = current.issue.copy(state = res.state))
                selectedIssue = selectedIssue?.copy(state = res.state)
                Toast.makeText(context, res.message.ifBlank { "状态已更新" }, Toast.LENGTH_SHORT).show()
                loadIssueInbox(forceRefresh = true)
            }.onFailure { err ->
                Toast.makeText(context, err.message ?: "更新 Issue 状态失败", Toast.LENGTH_LONG).show()
            }
            togglingIssueState = false
        }
    }

    fun handOffIssueToAgent(detail: IssueDetailResponse, useWorktree: Boolean, branchName: String) {
        if (sendingIssueToAgent) return
        sendingIssueToAgent = true
        scope.launch {
            val creds = store.currentCreds()
            if (creds == null) {
                sendingIssueToAgent = false
                Toast.makeText(context, "尚未连接开发主机", Toast.LENGTH_SHORT).show()
                return@launch
            }
            val project = state.projects.firstOrNull { it.id == detail.projectId }
            val prompt = buildIssueAgentFixPrompt(detail)
            val createdResult = runCatching {
                store.api.createThread(
                    creds = creds,
                    projectId = detail.projectId,
                    title = "Issue #${detail.issue.number}: ${detail.issue.title.take(36)}",
                    cwd = project?.rootPath ?: state.homeDir,
                    createWorktree = useWorktree,
                    createWorktreeBranch = if (useWorktree) branchName else null,
                )
            }
            sendingIssueToAgent = false
            createdResult.onSuccess { created ->
                store.refreshBootstrap()
                store.sendOptimistic(created.id, prompt, "auto", emptyList()) { err ->
                    Toast.makeText(context, err, Toast.LENGTH_LONG).show()
                }
                val suffix = if (useWorktree) "（Worktree $branchName）" else ""
                Toast.makeText(context, "已创建修复会话$suffix", Toast.LENGTH_SHORT).show()
                onOpenThread(created.id)
            }.onFailure { err ->
                Toast.makeText(context, err.message ?: "创建 Issue 修复会话失败", Toast.LENGTH_LONG).show()
            }
        }
    }

    LaunchedEffect(stateFilter, activeSection) {
        if (activeSection == "issues") {
            loadIssueInbox(forceRefresh = false)
        } else {
            loadInbox(forceRefresh = false)
        }
    }

    BackHandler(enabled = selectedPr != null || selectedIssue != null) {
        if (selectedPr != null) {
            selectedPr = null
            detailResp = null
            loadInbox(forceRefresh = false)
        } else if (selectedIssue != null) {
            selectedIssue = null
            issueDetailResp = null
            loadIssueInbox(forceRefresh = false)
        }
    }

    val emeraldTint = if (dark) Color(0xFF4ADE80) else Color(0xFF0F9D58)
    val coralTint = if (dark) Color(0xFFFB7185) else Color(0xFFE11D48)
    val amberTint = if (dark) Color(0xFFFBBF24) else Color(0xFFD97706)
    val violetTint = if (dark) Color(0xFFC084FC) else Color(0xFF7C3AED)

    CompositionLocalProvider(LocalProjectFaviconAuth provides faviconAuth) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(palette.canvas)
                .statusBarsPadding(),
        ) {
            if (selectedPr != null) {
                val activePr = selectedPr!!
                Column(modifier = Modifier.fillMaxSize()) {
                    // Detail Top Bar
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(palette.card)
                                .border(0.75.dp, palette.hairline, CircleShape)
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    selectedPr = null
                                    detailResp = null
                                    loadInbox(forceRefresh = false)
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回列表", tint = palette.foreground, modifier = Modifier.size(19.dp))
                        }
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "${formatPrRefNumber(activePr.provider, activePr.number)} ${activePr.title}",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold, fontSize = 15.sp),
                                color = palette.foreground,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                VcsProviderChip(provider = detailResp?.provider ?: activePr.provider)
                                Text(
                                    text = "${activePr.repo} · ${activePr.headRefName} → ${activePr.baseRefName}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = codeFont, fontSize = 11.sp),
                                    color = palette.mutedText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        if (activePr.url.isNotBlank()) {
                            IconButton(
                                onClick = {
                                    runCatching {
                                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(activePr.url)))
                                    }
                                },
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = "浏览器打开", tint = palette.foreground, modifier = Modifier.size(19.dp))
                            }
                        }
                    }

                    when {
                        detailLoading -> {
                            Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(color = palette.accent)
                            }
                        }
                        detailError != null -> {
                            Box(modifier = Modifier.weight(1f).fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text(detailError!!, color = palette.danger, style = MaterialTheme.typography.bodyMedium)
                                    OutlinedButton(onClick = { openPrDetail(activePr) }) { Text("重试") }
                                }
                            }
                        }
                        detailResp != null -> {
                            val detail = detailResp!!
                            val totalFiles = detail.files.size.coerceAtLeast(1)
                            val viewedFraction = (detail.viewedCount.toFloat() / totalFiles.toFloat()).coerceIn(0f, 1f)
                            val allViewed = detail.files.isNotEmpty() && detail.viewedCount >= detail.files.size
                            val unviewedCount = detail.files.count { !it.viewed || it.staleSinceViewed }
                            val staleCount = detail.files.count { it.staleSinceViewed }
                            val effectiveFilter = if (reviewFileFilter == PrReviewFileFilter.STALE && staleCount == 0) {
                                PrReviewFileFilter.ALL
                            } else {
                                reviewFileFilter
                            }
                            var prFileSearchQuery by remember(detail.pr.number) { mutableStateOf("") }
                            val displayedFiles = remember(detail.files, effectiveFilter, prFileSearchQuery) {
                                filterPrReviewFiles(detail.files, effectiveFilter, prFileSearchQuery)
                            }
                            val anyFileExpanded = displayedFiles.any { expandedFiles[it.path] == true }
                            val highlightColors = rememberHighlightColors(palette)

                            // Wave P9-1: PR 详情 2-Segment 切换（变更文件 | 讨论与说明）
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 2.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(palette.well)
                                    .border(0.75.dp, palette.hairline, RoundedCornerShape(12.dp))
                                    .padding(3.dp),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                listOf(
                                    "files" to "变更文件 (${detail.files.size})",
                                    "discussion" to "讨论与说明 (${detail.comments.size})",
                                ).forEach { (tabKey, tabLabel) ->
                                    val active = prDetailTab == tabKey
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(9.dp))
                                            .background(if (active) palette.card else Color.Transparent)
                                            .border(
                                                0.75.dp,
                                                if (active) palette.accent.copy(alpha = 0.45f) else Color.Transparent,
                                                RoundedCornerShape(9.dp),
                                            )
                                            .clickable {
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                prDetailTab = tabKey
                                            }
                                            .padding(vertical = 6.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = tabLabel,
                                            style = MaterialTheme.typography.labelMedium.copy(
                                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                            ),
                                            color = if (active) palette.foreground else palette.mutedText,
                                            maxLines = 1,
                                        )
                                    }
                                }
                            }
                            Spacer(Modifier.height(4.dp))

                            if (prDetailTab == "discussion") {
                                LazyColumn(
                                    modifier = Modifier.weight(1f).fillMaxWidth().imePadding(),
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    item(key = "pr-description-card") {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(16.dp))
                                                .background(palette.card)
                                                .border(0.75.dp, palette.hairline, RoundedCornerShape(16.dp))
                                                .padding(14.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Text(
                                                    text = "PR 说明",
                                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                                    color = palette.mutedText,
                                                )
                                                if (detail.pr.author.isNotBlank()) {
                                                    Text(
                                                        text = "@${detail.pr.author}",
                                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                                        color = palette.secondaryText,
                                                    )
                                                }
                                            }
                                            if (detail.pr.body.isNotBlank()) {
                                                MarkdownView(text = sanitizeVcsMarkdownForDisplay(detail.pr.body))
                                            } else {
                                                Text(
                                                    text = "（该 PR 暂无正文说明）",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = palette.mutedText,
                                                )
                                            }
                                        }
                                    }

                                    item(key = "pr-comments-header") {
                                        Text(
                                            text = "审阅与讨论 (${detail.comments.size})",
                                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                            color = palette.secondaryText,
                                            modifier = Modifier.padding(horizontal = 2.dp),
                                        )
                                    }

                                    if (detail.comments.isEmpty()) {
                                        item(key = "pr-comments-empty") {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clip(RoundedCornerShape(14.dp))
                                                    .background(palette.card)
                                                    .border(0.75.dp, palette.hairline, RoundedCornerShape(14.dp))
                                                    .padding(18.dp),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Text(
                                                    text = "暂无审阅评论，可以在下方直接回复。",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = palette.mutedText,
                                                )
                                            }
                                        }
                                    } else {
                                        items(detail.comments, key = { it.id.ifBlank { "${it.author}:${it.createdAt}" } }) { comment ->
                                            val reviewBadge = when (comment.reviewState?.uppercase()) {
                                                "APPROVED" -> "已批准" to emeraldTint
                                                "CHANGES_REQUESTED" -> "请求修改" to coralTint
                                                "COMMENTED" -> "审阅评论" to violetTint
                                                else -> null
                                            }
                                            Column(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clip(RoundedCornerShape(14.dp))
                                                    .background(palette.card)
                                                    .border(0.75.dp, palette.hairline, RoundedCornerShape(14.dp))
                                                    .padding(12.dp),
                                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                            ) {
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                ) {
                                                    Text(
                                                        text = "@${comment.author.ifBlank { "member" }}",
                                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                                        color = palette.foreground,
                                                    )
                                                    reviewBadge?.let { (lbl, tint) ->
                                                        Text(
                                                            text = lbl,
                                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp, fontWeight = FontWeight.Bold),
                                                            color = tint,
                                                            modifier = Modifier
                                                                .clip(RoundedCornerShape(5.dp))
                                                                .background(tint.copy(alpha = 0.14f))
                                                                .padding(horizontal = 6.dp, vertical = 1.dp),
                                                        )
                                                    }
                                                    Spacer(Modifier.weight(1f))
                                                    if (comment.createdAt.isNotBlank()) {
                                                        Text(
                                                            text = formatRelativeShort(comment.createdAt),
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = palette.mutedText,
                                                        )
                                                    }
                                                }
                                                if (comment.body.isNotBlank()) {
                                                    val cleanBody = remember(comment.id, comment.body) {
                                                        sanitizeVcsMarkdownForDisplay(comment.body)
                                                    }
                                                    MarkdownView(text = cleanBody.ifBlank { "_（仅含装饰性 HTML 内容）_" })
                                                }
                                            }
                                        }
                                    }

                                    item(key = "pr-inline-reply-box") {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(14.dp))
                                                .background(palette.card)
                                                .border(0.75.dp, palette.hairline, RoundedCornerShape(14.dp))
                                                .padding(10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            OutlinedTextField(
                                                value = prQuickReplyDraft,
                                                onValueChange = { prQuickReplyDraft = it },
                                                enabled = !sendingPrQuickReply,
                                                placeholder = { Text("回复 PR 讨论…", style = MaterialTheme.typography.bodySmall) },
                                                maxLines = 4,
                                                modifier = Modifier.weight(1f),
                                            )
                                            IconButton(
                                                enabled = !sendingPrQuickReply && prQuickReplyDraft.isNotBlank(),
                                                onClick = {
                                                    val bodyText = prQuickReplyDraft.trim()
                                                    if (bodyText.isEmpty()) return@IconButton
                                                    sendingPrQuickReply = true
                                                    scope.launch {
                                                        val creds = store.currentCreds()
                                                        if (creds != null) {
                                                            runCatching {
                                                                store.api.postPullRequestComment(creds, detail.projectId, detail.pr.number, bodyText)
                                                            }.onSuccess { res ->
                                                                val appended = PullRequestCommentItem(
                                                                    id = res.comment.id,
                                                                    author = res.comment.author,
                                                                    body = res.comment.body,
                                                                    createdAt = res.comment.createdAt,
                                                                    url = res.comment.url,
                                                                )
                                                                detailResp = detail.copy(comments = detail.comments + appended)
                                                                prQuickReplyDraft = ""
                                                                Toast.makeText(context, "评论已发表到 ${formatVcsProviderLabel(detail.provider)}", Toast.LENGTH_SHORT).show()
                                                            }.onFailure { err ->
                                                                Toast.makeText(context, err.message ?: "发表评论失败", Toast.LENGTH_LONG).show()
                                                            }
                                                        }
                                                        sendingPrQuickReply = false
                                                    }
                                                },
                                            ) {
                                                if (sendingPrQuickReply) {
                                                    CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                                                } else {
                                                    Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = "发送评论", tint = palette.accent)
                                                }
                                            }
                                        }
                                    }
                                    item { Spacer(Modifier.height(12.dp)) }
                                }
                            } else {
                            LazyColumn(
                                modifier = Modifier.weight(1f).fillMaxWidth(),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                // Summary & Viewed Progress Deck
                                item(key = "pr-summary-deck") {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(16.dp))
                                            .background(palette.card)
                                            .border(0.75.dp, palette.hairline, RoundedCornerShape(16.dp))
                                            .padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                                if (detail.pr.isDraft) {
                                                    Text(
                                                        text = "草稿",
                                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                                                        color = amberTint,
                                                        modifier = Modifier
                                                            .clip(RoundedCornerShape(5.dp))
                                                            .background(amberTint.copy(alpha = 0.16f))
                                                            .padding(horizontal = 6.dp, vertical = 2.dp),
                                                    )
                                                }
                                                PrChecksBadge(checksState = detail.pr.checks.state, pass = detail.pr.checks.pass, fail = detail.pr.checks.fail, pending = detail.pr.checks.pending)
                                                Text("+${detail.pr.additions}", style = MaterialTheme.typography.labelSmall.copy(fontFamily = codeFont, fontWeight = FontWeight.SemiBold), color = emeraldTint)
                                                Text("-${detail.pr.deletions}", style = MaterialTheme.typography.labelSmall.copy(fontFamily = codeFont, fontWeight = FontWeight.SemiBold), color = coralTint)
                                            }
                                            Text(
                                                text = "已阅 ${detail.viewedCount}/${detail.files.size}",
                                                style = MaterialTheme.typography.labelMedium.copy(fontFamily = codeFont, fontWeight = FontWeight.Bold),
                                                color = if (allViewed) emeraldTint else palette.foreground,
                                            )
                                        }
                                        LinearProgressIndicator(
                                            progress = { viewedFraction },
                                            modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                                            color = emeraldTint,
                                            trackColor = palette.well,
                                            gapSize = 0.dp,
                                            drawStopIndicator = {},
                                        )
                                        Row(
                                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            PrCompactPillButton(
                                                label = if (allViewed) "清空已阅" else "全部标为已阅",
                                                accent = !allViewed,
                                                onClick = {
                                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    setAllFilesViewed(!allViewed)
                                                },
                                            )
                                            PrCompactPillButton(
                                                label = if (reviewNotes.isNotEmpty()) "提交审阅 (${reviewNotes.size} 批注)" else "提交审阅",
                                                accent = reviewNotes.isNotEmpty(),
                                                onClick = {
                                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    prReviewDecision = if (reviewNotes.isNotEmpty()) PrReviewDecision.COMMENT else PrReviewDecision.APPROVE
                                                    prCommentDraft = buildPrReviewCommentMarkdown(detail, reviewNotes.toList())
                                                    showPublishCommentDialog = true
                                                },
                                            )
                                            if (detail.pr.state.uppercase() == "OPEN") {
                                                PrCompactPillButton(
                                                    label = "批准通过",
                                                    accent = false,
                                                    onClick = {
                                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                        prReviewDecision = PrReviewDecision.APPROVE
                                                        prCommentDraft = buildPrReviewCommentMarkdown(detail, reviewNotes.toList())
                                                        showPublishCommentDialog = true
                                                    },
                                                )
                                                PrCompactPillButton(
                                                    label = if (detail.pr.isDraft) "标为就绪" else "转为草稿",
                                                    accent = detail.pr.isDraft,
                                                    onClick = {
                                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                        showToggleDraftDialog = true
                                                    },
                                                )
                                                PrCompactPillButton(
                                                    label = if (detail.provider.equals("gitlab", ignoreCase = true)) "合并 MR" else "合并 PR",
                                                    accent = false,
                                                    onClick = { showMergeDialog = true },
                                                )
                                            }
                                            if (!detail.linkedThreadId.isNullOrBlank()) {
                                                PrCompactPillButton(
                                                    label = "打开关联会话",
                                                    accent = false,
                                                    onClick = { onOpenThread(detail.linkedThreadId) },
                                                )
                                            }
                                        }
                                        // Wave P6-3: 变更文件过滤与批量折叠/展开
                                        if (detail.files.isNotEmpty()) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                PrCompactPillButton(
                                                    label = "全部 (${detail.files.size})",
                                                    accent = effectiveFilter == PrReviewFileFilter.ALL,
                                                    onClick = {
                                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                        reviewFileFilter = PrReviewFileFilter.ALL
                                                    },
                                                )
                                                PrCompactPillButton(
                                                    label = "未阅 ($unviewedCount)",
                                                    accent = effectiveFilter == PrReviewFileFilter.UNVIEWED,
                                                    onClick = {
                                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                        reviewFileFilter = PrReviewFileFilter.UNVIEWED
                                                    },
                                                )
                                                if (staleCount > 0) {
                                                    PrCompactPillButton(
                                                        label = "新提交 ($staleCount)",
                                                        accent = effectiveFilter == PrReviewFileFilter.STALE,
                                                        onClick = {
                                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                            reviewFileFilter = PrReviewFileFilter.STALE
                                                        },
                                                    )
                                                }
                                                PrCompactPillButton(
                                                    label = if (anyFileExpanded) "全部折叠" else "展开未阅",
                                                    accent = false,
                                                    onClick = {
                                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                        if (anyFileExpanded) {
                                                            displayedFiles.forEach { expandedFiles[it.path] = false }
                                                        } else {
                                                            val targets = displayedFiles.filter { !it.viewed || it.staleSinceViewed }
                                                                .ifEmpty { displayedFiles }
                                                            targets.forEach { expandedFiles[it.path] = true }
                                                        }
                                                    },
                                                )
                                            }
                                        }
                                        // Wave P10-3: 多文件 PR 路径快搜
                                        if (detail.files.size >= 4) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .background(palette.well)
                                                    .border(0.75.dp, palette.hairline, RoundedCornerShape(10.dp))
                                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            ) {
                                                Icon(Icons.Rounded.Search, contentDescription = null, tint = palette.mutedText, modifier = Modifier.size(14.dp))
                                                BasicTextField(
                                                    value = prFileSearchQuery,
                                                    onValueChange = { prFileSearchQuery = it },
                                                    singleLine = true,
                                                    textStyle = MaterialTheme.typography.bodySmall.copy(
                                                        color = palette.foreground,
                                                        fontFamily = codeFont,
                                                    ),
                                                    cursorBrush = SolidColor(palette.accent),
                                                    modifier = Modifier.weight(1f),
                                                    decorationBox = { inner ->
                                                        if (prFileSearchQuery.isEmpty()) {
                                                            Text(
                                                                text = "筛选变更文件路径 (${detail.files.size})…",
                                                                style = MaterialTheme.typography.labelSmall,
                                                                color = palette.mutedText,
                                                            )
                                                        }
                                                        inner()
                                                    },
                                                )
                                                if (prFileSearchQuery.isNotEmpty()) {
                                                    Icon(
                                                        Icons.Rounded.Close,
                                                        contentDescription = "清空路径筛选",
                                                        tint = palette.mutedText,
                                                        modifier = Modifier.size(15.dp).clickable { prFileSearchQuery = "" },
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }

                                if (allViewed || (effectiveFilter == PrReviewFileFilter.UNVIEWED && displayedFiles.isEmpty() && detail.files.isNotEmpty())) {
                                    item(key = "pr-review-complete-banner") {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(14.dp))
                                                .background(emeraldTint.copy(alpha = if (dark) 0.14f else 0.09f))
                                                .border(0.75.dp, emeraldTint.copy(alpha = 0.42f), RoundedCornerShape(14.dp))
                                                .padding(12.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.CheckCircle,
                                                    contentDescription = null,
                                                    tint = emeraldTint,
                                                    modifier = Modifier.size(18.dp),
                                                )
                                                Text(
                                                    text = "所有变更文件已审阅完毕",
                                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                                    color = palette.foreground,
                                                )
                                            }
                                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                if (detail.pr.state.uppercase() == "OPEN") {
                                                    PrCompactPillButton(
                                                        label = "批准通过 (Approve)",
                                                        accent = true,
                                                        onClick = {
                                                            prReviewDecision = PrReviewDecision.APPROVE
                                                            prCommentDraft = buildPrReviewCommentMarkdown(detail, reviewNotes.toList())
                                                            showPublishCommentDialog = true
                                                        },
                                                    )
                                                }
                                                PrCompactPillButton(
                                                    label = "提交审阅意见",
                                                    accent = detail.pr.state.uppercase() != "OPEN",
                                                    onClick = {
                                                        prReviewDecision = PrReviewDecision.COMMENT
                                                        prCommentDraft = buildPrReviewCommentMarkdown(detail, reviewNotes.toList())
                                                        showPublishCommentDialog = true
                                                    },
                                                )
                                                if (detail.pr.state.uppercase() == "OPEN") {
                                                    PrCompactPillButton(
                                                        label = if (detail.provider.equals("gitlab", ignoreCase = true)) "合并 MR" else "合并 PR",
                                                        accent = false,
                                                        onClick = { showMergeDialog = true },
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }

                                items(displayedFiles, key = { it.path }) { file ->
                                    val expanded = expandedFiles[file.path] == true
                                    val parsedLines = remember(file.path, file.patch) {
                                        if (file.patch.isBlank()) emptyList() else UnifiedDiffParser.parse(file.patch)
                                    }
                                    val fileNotes = reviewNotes.filter { doesPrNoteBelongToFile(it.first, file.path) }
                                    val cardBorder = when {
                                        file.staleSinceViewed -> amberTint.copy(alpha = 0.55f)
                                        file.viewed -> emeraldTint.copy(alpha = 0.35f)
                                        else -> palette.hairline
                                    }
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(palette.card)
                                            .border(0.75.dp, cardBorder, RoundedCornerShape(14.dp)),
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable { expandedFiles[file.path] = !expanded }
                                                .padding(start = 10.dp, end = 6.dp, top = 9.dp, bottom = 9.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            IconButton(
                                                onClick = {
                                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    val next = !(file.viewed && !file.staleSinceViewed)
                                                    toggleFileViewed(file, next)
                                                },
                                                modifier = Modifier.size(30.dp),
                                            ) {
                                                Icon(
                                                    imageVector = if (file.viewed && !file.staleSinceViewed) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                                                    contentDescription = "标记已阅",
                                                    tint = if (file.viewed && !file.staleSinceViewed) emeraldTint else palette.mutedText,
                                                    modifier = Modifier.size(19.dp),
                                                )
                                            }
                                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                Text(
                                                    text = file.path.substringAfterLast('/'),
                                                    style = MaterialTheme.typography.bodyMedium.copy(
                                                        fontFamily = codeFont,
                                                        fontWeight = FontWeight.SemiBold,
                                                    ),
                                                    color = if (file.viewed && !file.staleSinceViewed) palette.secondaryText else palette.foreground,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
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
                                                    if (file.additions > 0) {
                                                        Text("+${file.additions}", style = MaterialTheme.typography.labelSmall.copy(fontFamily = codeFont, fontSize = 10.sp), color = emeraldTint)
                                                    }
                                                    if (file.deletions > 0) {
                                                        Text("-${file.deletions}", style = MaterialTheme.typography.labelSmall.copy(fontFamily = codeFont, fontSize = 10.sp), color = coralTint)
                                                    }
                                                    if (file.staleSinceViewed) {
                                                        Text(
                                                            text = "新提交",
                                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp, fontWeight = FontWeight.Bold),
                                                            color = amberTint,
                                                            modifier = Modifier
                                                                .clip(RoundedCornerShape(4.dp))
                                                                .background(amberTint.copy(alpha = 0.16f))
                                                                .padding(horizontal = 5.dp, vertical = 1.dp),
                                                        )
                                                    }
                                                    if (fileNotes.isNotEmpty()) {
                                                        Text(
                                                            text = "${fileNotes.size} 批注",
                                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp, fontWeight = FontWeight.SemiBold),
                                                            color = violetTint,
                                                        )
                                                    }
                                                }
                                            }
                                            IconButton(
                                                onClick = {
                                                    draftingNotePath = file.path
                                                    draftingNoteLinePreview = null
                                                    draftingNoteText = ""
                                                },
                                                modifier = Modifier.size(30.dp),
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.AddComment,
                                                    contentDescription = "添加批注",
                                                    tint = if (fileNotes.isNotEmpty()) violetTint else palette.mutedText,
                                                    modifier = Modifier.size(16.dp),
                                                )
                                            }
                                            Icon(
                                                imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                                contentDescription = null,
                                                tint = palette.mutedText,
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }

                                        if (fileNotes.isNotEmpty()) {
                                            Column(
                                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                                                verticalArrangement = Arrangement.spacedBy(4.dp),
                                            ) {
                                                fileNotes.forEach { note ->
                                                    val lineTag = extractPrNoteLineTag(note.first, file.path)
                                                    Row(
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .clip(RoundedCornerShape(8.dp))
                                                            .background(violetTint.copy(alpha = if (dark) 0.14f else 0.09f))
                                                            .padding(horizontal = 8.dp, vertical = 5.dp),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                    ) {
                                                        if (lineTag != null) {
                                                            Text(
                                                                text = lineTag,
                                                                style = MaterialTheme.typography.labelSmall.copy(
                                                                    fontFamily = codeFont,
                                                                    fontSize = 10.sp,
                                                                    fontWeight = FontWeight.Bold,
                                                                ),
                                                                color = violetTint,
                                                                modifier = Modifier
                                                                    .clip(RoundedCornerShape(4.dp))
                                                                    .background(violetTint.copy(alpha = 0.18f))
                                                                    .padding(horizontal = 4.dp, vertical = 1.dp),
                                                            )
                                                        }
                                                        Text(
                                                            text = note.second,
                                                            style = MaterialTheme.typography.bodySmall,
                                                            color = palette.foreground,
                                                            modifier = Modifier.weight(1f),
                                                        )
                                                        Icon(
                                                            imageVector = Icons.Rounded.Close,
                                                            contentDescription = "删除批注",
                                                            tint = palette.mutedText,
                                                            modifier = Modifier
                                                                .size(15.dp)
                                                                .clickable { reviewNotes.remove(note) },
                                                        )
                                                    }
                                                }
                                            }
                                        }

                                        if (expanded) {
                                            if (parsedLines.isEmpty()) {
                                                Text(
                                                    text = "（二进制文件或补丁内容为空）",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = palette.mutedText,
                                                    modifier = Modifier.padding(12.dp),
                                                )
                                            } else {
                                                val lang = remember(file.path) { UnifiedDiffParser.guessLangFromPath(file.path) }
                                                val notedTargets = fileNotes.mapTo(HashSet()) { it.first }
                                                BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                                                    val minDiffWidth = maxWidth
                                                    Box(
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .horizontalScroll(rememberScrollState()),
                                                    ) {
                                                        Column(
                                                            modifier = Modifier
                                                                .width(IntrinsicSize.Max)
                                                                .defaultMinSize(minWidth = minDiffWidth)
                                                                .padding(bottom = 8.dp),
                                                        ) {
                                                            parsedLines.take(160).forEach { line ->
                                                                val lineTarget = if (line.kind != DiffLineKind.HUNK) {
                                                                    formatPrLineNoteTarget(file.path, line.anchorLineNumber, line.kind)
                                                                } else {
                                                                    null
                                                                }
                                                                val hasLineNote = lineTarget != null && lineTarget in notedTargets
                                                                val lineBg = when {
                                                                    hasLineNote -> violetTint.copy(alpha = if (dark) 0.22f else 0.14f)
                                                                    line.kind == DiffLineKind.ADD -> emeraldTint.copy(alpha = if (dark) 0.14f else 0.10f)
                                                                    line.kind == DiffLineKind.DEL -> coralTint.copy(alpha = if (dark) 0.14f else 0.10f)
                                                                    line.kind == DiffLineKind.HUNK -> palette.accentSoft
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
                                                                        .then(
                                                                            if (lineTarget != null) {
                                                                                Modifier.clickable {
                                                                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                                                    draftingNotePath = lineTarget
                                                                                    draftingNoteLinePreview = "${prefix}${line.content}".trim().take(120)
                                                                                    draftingNoteText = ""
                                                                                }
                                                                            } else {
                                                                                Modifier
                                                                            },
                                                                        )
                                                                        .padding(horizontal = 8.dp, vertical = 1.5.dp),
                                                                    verticalAlignment = Alignment.CenterVertically,
                                                                ) {
                                                            val rendered = if (line.kind == DiffLineKind.HUNK) {
                                                                androidx.compose.ui.text.AnnotatedString(line.content)
                                                            } else {
                                                                highlightCode(line.content, lang, highlightColors)
                                                                    ?: androidx.compose.ui.text.AnnotatedString(line.content)
                                                            }
                                                            Text(
                                                                text = line.anchorLineNumber?.toString() ?: "",
                                                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = codeFont, fontSize = 10.sp),
                                                                color = if (hasLineNote) violetTint else palette.mutedText.copy(alpha = 0.65f),
                                                                textAlign = androidx.compose.ui.text.style.TextAlign.End,
                                                                modifier = Modifier.width(26.dp).padding(end = 5.dp),
                                                            )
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
                                    }
                                }
                                item { Spacer(Modifier.height(12.dp)) }
                            }
                            } // end if prDetailTab == "discussion" else

                            // Bottom Action Bar: Send to Agent for Fix/Review
                            Surface(
                                color = palette.card,
                                tonalElevation = 0.dp,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .border(0.75.dp, palette.hairline)
                                    .navigationBarsPadding(),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Button(
                                        enabled = !sendingToAgent,
                                        onClick = {
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            sendReviewToAgent(detail)
                                        },
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = palette.accent,
                                            contentColor = palette.onAccent,
                                        ),
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            text = when {
                                                sendingToAgent -> "正在发送…"
                                                reviewNotes.isNotEmpty() -> "将 ${reviewNotes.size} 条批注交给 Agent 修复"
                                                else -> "交给 Agent 审查并修复此 PR"
                                            },
                                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            } else if (selectedIssue != null) {
                VcsIssueDetailPane(
                    activeIssue = selectedIssue!!,
                    detailResp = issueDetailResp,
                    loading = issueDetailLoading,
                    errorMsg = issueDetailError,
                    postingComment = postingIssueComment,
                    sendingToAgent = sendingIssueToAgent,
                    togglingState = togglingIssueState,
                    onBack = {
                        selectedIssue = null
                        issueDetailResp = null
                        loadIssueInbox(forceRefresh = false)
                    },
                    onRetry = { openIssueDetail(selectedIssue!!) },
                    onPostComment = { body, onCleared -> postCommentOnIssue(body, onCleared) },
                    onHandOffToAgent = { detail, useWt, branch -> handOffIssueToAgent(detail, useWt, branch) },
                    onToggleIssueState = { nextState -> toggleIssueState(nextState) },
                )
            } else {
                // Cross-Platform PR & Issues Unified Inbox List View
                val filteredPulls = remember(inbox?.pulls, selectedProjectId, selectedProvider, quickFilter, searchQuery) {
                    filterPullRequestInboxItems(
                        pulls = inbox?.pulls.orEmpty(),
                        projectId = selectedProjectId,
                        quickFilter = quickFilter,
                        query = searchQuery,
                        providerFilter = selectedProvider,
                    )
                }
                val prProviders = remember(inbox?.pulls, inbox?.projects) {
                    buildList {
                        inbox?.projects.orEmpty().mapNotNull { it.provider?.lowercase()?.takeIf(String::isNotBlank) }.forEach { add(it) }
                        inbox?.pulls.orEmpty().map { it.provider.lowercase() }.forEach { add(it) }
                    }.distinct()
                }
                val isIssuesTab = activeSection == "issues"
                val activeBusy = if (isIssuesTab) issueLoading else loading

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .navigationBarsPadding(),
                ) {
                    // Inbox Top Bar
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(palette.card)
                                .border(0.75.dp, palette.hairline, CircleShape)
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onBack()
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回", tint = palette.foreground, modifier = Modifier.size(19.dp))
                        }
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                            Text(
                                text = "跨平台 PR · Issue",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold, fontSize = 17.sp),
                                color = palette.foreground,
                            )
                            val subtitle = if (isIssuesTab) {
                                when {
                                    issueLoading && issueInbox == null -> "正在聚合跨平台 Issue…"
                                    issueInbox != null -> "${issueInbox!!.totalOpen} 个打开 · ${issueInbox!!.projects.count { it.available }}/${issueInbox!!.projects.size} 个托管仓库"
                                    else -> "GitHub / GitLab / Forgejo 统一 Issue"
                                }
                            } else {
                                when {
                                    loading && inbox == null -> "正在聚合跨平台 PR / MR…"
                                    inbox != null -> "${inbox!!.totalOpen} 个打开 · ${inbox!!.projects.count { it.available }}/${inbox!!.projects.size} 个托管仓库"
                                    else -> "GitHub / GitLab / Forgejo 代码审阅"
                                }
                            }
                            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = palette.mutedText)
                        }
                        Row(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(palette.well)
                                .border(0.75.dp, palette.hairline, CircleShape)
                                .padding(2.dp),
                        ) {
                            listOf("open" to "打开", "all" to "全部").forEach { (key, label) ->
                                val active = stateFilter == key
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = if (active) FontWeight.Bold else FontWeight.Medium),
                                    color = if (active) palette.foreground else palette.mutedText,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(if (active) palette.selected else Color.Transparent)
                                        .clickable { stateFilter = key }
                                        .padding(horizontal = 9.dp, vertical = 4.dp),
                                )
                            }
                        }
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(palette.card)
                                .border(0.75.dp, palette.hairline, CircleShape)
                                .clickable(enabled = !activeBusy) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    if (isIssuesTab) loadIssueInbox(forceRefresh = true) else loadInbox(forceRefresh = true)
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            if (activeBusy) {
                                CircularProgressIndicator(strokeWidth = 2.dp, color = palette.accent, modifier = Modifier.size(15.dp))
                            } else {
                                Icon(Icons.Rounded.Refresh, contentDescription = "刷新", tint = palette.foreground, modifier = Modifier.size(17.dp))
                            }
                        }
                    }

                    // Dual-segment switcher: PR / MR | Issues
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 2.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(palette.well)
                            .border(0.75.dp, palette.hairline, RoundedCornerShape(12.dp))
                            .padding(3.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        val prCountLabel = inbox?.let { " (${it.pulls.size})" }.orEmpty()
                        val issueCountLabel = issueInbox?.let { " (${it.issues.size})" }.orEmpty()
                        listOf(
                            "pulls" to "PR / MR$prCountLabel",
                            "issues" to "Issues$issueCountLabel",
                        ).forEach { (key, label) ->
                            val active = activeSection == key
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(if (active) palette.card else Color.Transparent)
                                    .border(
                                        width = if (active) 0.75.dp else 0.dp,
                                        color = if (active) palette.accent.copy(alpha = 0.45f) else Color.Transparent,
                                        shape = RoundedCornerShape(9.dp),
                                    )
                                    .clickable {
                                        if (activeSection != key) {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            activeSection = key
                                        }
                                    }
                                    .padding(vertical = 7.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                        fontSize = 12.5.sp,
                                    ),
                                    color = if (active) palette.foreground else palette.mutedText,
                                    maxLines = 1,
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(6.dp))

                    if (isIssuesTab) {
                        VcsIssuesListPane(
                            inbox = issueInbox,
                            loading = issueLoading,
                            errorMsg = issueError,
                            selectedProjectId = issueProjectId,
                            onSelectProjectId = { issueProjectId = it },
                            selectedProvider = issueProviderFilter,
                            onSelectProvider = { issueProviderFilter = it },
                            searchQuery = issueSearchQuery,
                            onSearchQueryChange = { issueSearchQuery = it },
                            onRetry = { loadIssueInbox(forceRefresh = true) },
                            onOpenIssue = { openIssueDetail(it) },
                            onOpenCreateIssue = { showCreateIssueDialog = true },
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                        )
                    } else {

                    // Search bar
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 2.dp)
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
                                    Text("搜索 PR 标题、编号、分支或作者…", style = MaterialTheme.typography.bodySmall, color = palette.mutedText)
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

                    // Project filter row (reusing ProjectAvatarBadge favicons!)
                    val projectsList = inbox?.projects.orEmpty()
                    if (projectsList.isNotEmpty()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 14.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            PrCompactPillButton(
                                label = "全部项目",
                                accent = selectedProjectId == null,
                                onClick = { selectedProjectId = null },
                            )
                            projectsList.forEach { proj ->
                                val active = selectedProjectId == proj.projectId
                                Row(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(if (active) palette.accentSoft else palette.well)
                                        .border(0.75.dp, if (active) palette.accent.copy(alpha = 0.55f) else palette.hairline, CircleShape)
                                        .clickable {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            selectedProjectId = if (active) null else proj.projectId
                                        }
                                        .padding(horizontal = 8.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    ProjectAvatarBadge(
                                        name = proj.projectName,
                                        projectId = proj.projectId,
                                        hasFavicon = proj.hasFavicon,
                                        size = 15.dp,
                                    )
                                    Text(
                                        text = if (proj.prCount > 0) "${proj.projectName} ${proj.prCount}" else proj.projectName,
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = if (active) FontWeight.Bold else FontWeight.Medium),
                                        color = if (active) palette.accent else palette.secondaryText,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }

                    // Status & optional multi-provider quick filter chips
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 14.dp, vertical = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        PullRequestQuickFilter.entries.forEach { f ->
                            PrCompactPillButton(
                                label = f.label,
                                accent = quickFilter == f,
                                onClick = { quickFilter = f },
                            )
                        }
                        if (prProviders.size > 1) {
                            prProviders.forEach { p ->
                                val active = selectedProvider.equals(p, ignoreCase = true)
                                PrCompactPillButton(
                                    label = formatVcsProviderLabel(p),
                                    accent = active,
                                    onClick = { selectedProvider = if (active) null else p },
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(6.dp))

                    when {
                        loading && inbox == null -> {
                            Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(color = palette.accent)
                            }
                        }
                        errorMsg != null && inbox == null -> {
                            Box(modifier = Modifier.weight(1f).fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text(errorMsg!!, color = palette.danger, style = MaterialTheme.typography.bodyMedium)
                                    OutlinedButton(onClick = { loadInbox(forceRefresh = true) }) { Text("重新加载") }
                                }
                            }
                        }
                        filteredPulls.isEmpty() -> {
                            Box(modifier = Modifier.weight(1f).fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        text = "暂无匹配的 Pull Request",
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = palette.foreground,
                                    )
                                    val hint = inbox?.projects?.firstOrNull { !it.available && !it.reason.isNullOrBlank() }?.reason
                                        ?: "已注册项目的打开 PR 将自动汇聚于此。"
                                    Text(
                                        text = hint,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = palette.mutedText,
                                    )
                                }
                            }
                        }
                        else -> {
                            LazyColumn(
                                modifier = Modifier.weight(1f).fillMaxWidth(),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                items(filteredPulls, key = { "${it.provider}:${it.repo}#${it.number}" }) { pr ->
                                    PullRequestInboxCard(
                                        pr = pr,
                                        emeraldTint = emeraldTint,
                                        coralTint = coralTint,
                                        violetTint = violetTint,
                                        onClick = { openPrDetail(pr) },
                                        onOpenLinkedThread = pr.linkedThreadId?.let { tid -> { onOpenThread(tid) } },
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

    // Add note dialog (supports both file-level and Wave P12-1 line-level diff notes)
    if (draftingNotePath != null) {
        val isLineNote = draftingNoteLinePreview != null
        AlertDialog(
            onDismissRequest = {
                draftingNotePath = null
                draftingNoteLinePreview = null
            },
            title = { Text(if (isLineNote) "添加行级 PR 批注" else "添加 PR 批注", style = MaterialTheme.typography.titleMedium) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = draftingNotePath!!,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = codeFont),
                        color = if (isLineNote) violetTint else palette.mutedText,
                    )
                    draftingNoteLinePreview?.takeIf { it.isNotBlank() }?.let { snippet ->
                        Text(
                            text = snippet,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = codeFont, fontSize = 11.sp),
                            color = palette.secondaryText,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(palette.well)
                                .border(0.5.dp, palette.hairline, RoundedCornerShape(8.dp))
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                        )
                    }
                    OutlinedTextField(
                        value = draftingNoteText,
                        onValueChange = { draftingNoteText = it },
                        placeholder = { Text("说明需要修改的问题或边界条件…") },
                        minLines = 3,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = draftingNoteText.isNotBlank(),
                    onClick = {
                        reviewNotes.add(draftingNotePath!! to draftingNoteText.trim())
                        draftingNotePath = null
                        draftingNoteLinePreview = null
                        draftingNoteText = ""
                    },
                ) { Text("添加") }
            },
            dismissButton = {
                TextButton(onClick = {
                    draftingNotePath = null
                    draftingNoteLinePreview = null
                }) { Text("取消") }
            },
        )
    }

    // Wave P12-1: Confirm Draft <-> Ready toggle dialog
    if (showToggleDraftDialog && detailResp != null) {
        val detail = detailResp!!
        val targetDraft = !detail.pr.isDraft
        val ref = formatPrRefNumber(detail.provider, detail.pr.number)
        AlertDialog(
            onDismissRequest = { if (!togglingPrDraft) showToggleDraftDialog = false },
            title = {
                Text(
                    text = if (targetDraft) "将 $ref 转为草稿？" else "将 $ref 标为就绪？",
                    style = MaterialTheme.typography.titleMedium,
                )
            },
            text = {
                Text(
                    text = if (targetDraft) {
                        "转为草稿后该变更将标记为进行中（Draft / WIP），提示审阅者暂勿合并。"
                    } else {
                        "标为就绪（Ready for review）后，审阅者可开始正式代码审查并合并。"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.secondaryText,
                )
            },
            confirmButton = {
                Button(
                    enabled = !togglingPrDraft,
                    onClick = {
                        val creds = store.currentCreds() ?: return@Button
                        scope.launch {
                            togglingPrDraft = true
                            runCatching {
                                store.api.updatePullRequestDraft(
                                    creds = creds,
                                    projectId = detail.projectId,
                                    prNumber = detail.pr.number,
                                    draft = targetDraft,
                                )
                            }.onSuccess { res ->
                                detailResp = detail.copy(pr = detail.pr.copy(isDraft = res.isDraft))
                                selectedPr = selectedPr?.copy(isDraft = res.isDraft)
                                inbox = inbox?.let { cur ->
                                    cur.copy(
                                        pulls = cur.pulls.map { item ->
                                            if (item.projectId == detail.projectId && item.number == detail.pr.number) {
                                                item.copy(isDraft = res.isDraft)
                                            } else {
                                                item
                                            }
                                        },
                                    )
                                }
                                showToggleDraftDialog = false
                                Toast.makeText(context, res.message.ifBlank { "状态已更新" }, Toast.LENGTH_SHORT).show()
                            }.onFailure { err ->
                                Toast.makeText(context, err.message ?: "切换草稿状态失败", Toast.LENGTH_LONG).show()
                            }
                            togglingPrDraft = false
                        }
                    },
                ) {
                    Text(if (togglingPrDraft) "处理中…" else if (targetDraft) "确认转草稿" else "标为就绪")
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !togglingPrDraft,
                    onClick = { showToggleDraftDialog = false },
                ) { Text("取消") }
            },
        )
    }

    // Wave P5-2 / P8-1: Cross-Platform PR/MR Formal Review Dialog (Approve / Comment / Request Changes)
    if (showPublishCommentDialog && detailResp != null) {
        val detail = detailResp!!
        val providerLabel = formatVcsProviderLabel(detail.provider)
        val ref = formatPrRefNumber(detail.provider, detail.pr.number)
        val canSubmit = !postingPrComment && canSubmitPrReview(prReviewDecision, prCommentDraft)
        AlertDialog(
            onDismissRequest = { if (!postingPrComment) showPublishCommentDialog = false },
            title = { Text("提交审阅到 $providerLabel ($ref)", style = MaterialTheme.typography.titleMedium) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "${detail.repo.nameWithOwner} · 支持 Markdown",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = codeFont),
                        color = palette.mutedText,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        PrReviewDecision.entries.forEach { decision ->
                            PrCompactPillButton(
                                label = decision.label,
                                accent = prReviewDecision == decision,
                                onClick = { if (!postingPrComment) prReviewDecision = decision },
                            )
                        }
                    }
                    OutlinedTextField(
                        value = prCommentDraft,
                        onValueChange = { prCommentDraft = it },
                        placeholder = {
                            Text(
                                if (prReviewDecision == PrReviewDecision.APPROVE) {
                                    "可选附言（如 LGTM）…"
                                } else {
                                    "输入要发布到 $providerLabel 的审阅意见…"
                                },
                            )
                        },
                        minLines = 3,
                        maxLines = 8,
                        enabled = !postingPrComment,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = canSubmit,
                    onClick = {
                        postingPrComment = true
                        scope.launch {
                            val creds = store.currentCreds()
                            if (creds != null) {
                                runCatching {
                                    store.api.submitPullRequestReview(
                                        creds = creds,
                                        projectId = detail.projectId,
                                        prNumber = detail.pr.number,
                                        event = prReviewDecision.apiValue,
                                        body = prCommentDraft.trim(),
                                    )
                                }.onSuccess { res ->
                                    Toast.makeText(
                                        context,
                                        res.message.ifBlank { "审阅已提交到 $providerLabel" },
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                    showPublishCommentDialog = false
                                    prCommentDraft = ""
                                    loadInbox(forceRefresh = true)
                                }.onFailure { err ->
                                    Toast.makeText(context, err.message ?: "提交审阅失败", Toast.LENGTH_LONG).show()
                                }
                            }
                            postingPrComment = false
                        }
                    },
                ) {
                    Text(
                        if (postingPrComment) {
                            "提交中…"
                        } else {
                            when (prReviewDecision) {
                                PrReviewDecision.APPROVE -> "批准通过"
                                PrReviewDecision.REQUEST_CHANGES -> "提交修改请求"
                                PrReviewDecision.COMMENT -> "发布评论"
                            }
                        },
                    )
                }
            },
            dismissButton = {
                TextButton(enabled = !postingPrComment, onClick = { showPublishCommentDialog = false }) { Text("取消") }
            },
        )
    }

    // Merge PR confirm dialog
    if (showMergeDialog && detailResp != null) {
        val detail = detailResp!!
        AlertDialog(
            onDismissRequest = { if (!merging) showMergeDialog = false },
            icon = { Icon(Icons.Rounded.Merge, contentDescription = null, tint = palette.accent) },
            title = { Text("合并 PR #${detail.pr.number}") },
            text = { Text("将使用 Squash 方式把 ${detail.pr.headRefName} 合并至 ${detail.pr.baseRefName}。") },
            confirmButton = {
                Button(
                    enabled = !merging,
                    onClick = {
                        merging = true
                        scope.launch {
                            val creds = store.currentCreds()
                            if (creds != null) {
                                runCatching {
                                    store.api.mergeProjectPullRequest(creds, detail.projectId, detail.pr.number, "squash")
                                }.onSuccess { res ->
                                    Toast.makeText(context, res.message, Toast.LENGTH_SHORT).show()
                                    showMergeDialog = false
                                    selectedPr = null
                                    detailResp = null
                                    loadInbox(forceRefresh = true)
                                }.onFailure { err ->
                                    Toast.makeText(context, err.message ?: "合并失败", Toast.LENGTH_LONG).show()
                                }
                            }
                            merging = false
                        }
                    },
                ) { Text(if (merging) "合并中…" else "确认 Squash 合并") }
            },
            dismissButton = {
                TextButton(enabled = !merging, onClick = { showMergeDialog = false }) { Text("取消") }
            },
        )
    }

    // Wave P7-2: Cross-platform Create Issue Dialog
    if (showCreateIssueDialog) {
        val availableProjects = remember(issueInbox?.projects, state.projects) {
            val fromInbox = issueInbox?.projects.orEmpty().filter { it.available }
            if (fromInbox.isNotEmpty()) {
                fromInbox.map { Triple(it.projectId, it.projectName, it.provider to it.repo) }
            } else {
                state.projects.map { Triple(it.id, it.name, null to it.rootPath) }
            }
        }
        var targetProjectId by remember(showCreateIssueDialog, issueProjectId, availableProjects) {
            mutableStateOf(
                availableProjects.firstOrNull { it.first == issueProjectId }?.first
                    ?: availableProjects.firstOrNull()?.first
                    ?: "",
            )
        }
        var titleDraft by remember(showCreateIssueDialog) { mutableStateOf("") }
        var bodyDraft by remember(showCreateIssueDialog) { mutableStateOf("") }
        var labelsDraft by remember(showCreateIssueDialog) { mutableStateOf("") }
        val selectedMeta = availableProjects.firstOrNull { it.first == targetProjectId }

        AlertDialog(
            onDismissRequest = { if (!creatingIssue) showCreateIssueDialog = false },
            title = { Text("新建 Issue") },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (availableProjects.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text(
                                text = "目标仓库",
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.mutedText,
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                availableProjects.forEach { (pid, pname, _) ->
                                    val active = pid == targetProjectId
                                    PrCompactPillButton(
                                        label = pname,
                                        accent = active,
                                        onClick = { if (!creatingIssue) targetProjectId = pid },
                                    )
                                }
                            }
                            selectedMeta?.third?.let { (provider, repo) ->
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    if (!provider.isNullOrBlank()) {
                                        VcsProviderChip(provider = provider)
                                    }
                                    if (!repo.isNullOrBlank()) {
                                        Text(
                                            text = repo,
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = codeFont, fontSize = 10.5.sp),
                                            color = palette.mutedText,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    } else {
                        Text(
                            text = "暂无可用的托管仓库项目，请先添加 Git 仓库并在「设置 → 代码托管平台」中配置凭据。",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.danger,
                        )
                    }
                    OutlinedTextField(
                        value = titleDraft,
                        onValueChange = { titleDraft = it },
                        enabled = !creatingIssue,
                        singleLine = true,
                        label = { Text("Issue 标题") },
                        placeholder = { Text("简明描述问题或需求…") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = bodyDraft,
                        onValueChange = { bodyDraft = it },
                        enabled = !creatingIssue,
                        minLines = 3,
                        maxLines = 6,
                        label = { Text("详细说明（可选，支持 Markdown）") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = labelsDraft,
                        onValueChange = { labelsDraft = it },
                        enabled = !creatingIssue,
                        singleLine = true,
                        label = { Text("标签（可选，逗号分隔）") },
                        placeholder = { Text("例如：bug, mobile") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = !creatingIssue && targetProjectId.isNotBlank() && titleDraft.isNotBlank(),
                    onClick = {
                        creatingIssue = true
                        scope.launch {
                            val creds = store.currentCreds()
                            if (creds != null) {
                                runCatching {
                                    store.api.createProjectIssue(
                                        creds = creds,
                                        projectId = targetProjectId,
                                        title = titleDraft.trim(),
                                        body = bodyDraft.trim(),
                                        labels = parseIssueLabelsInput(labelsDraft),
                                    )
                                }.onSuccess { res ->
                                    showCreateIssueDialog = false
                                    val numLabel = if (res.issue.number > 0) " #${res.issue.number}" else ""
                                    Toast.makeText(
                                        context,
                                        "已在 ${formatVcsProviderLabel(res.provider)} 创建 Issue$numLabel",
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                    loadIssueInbox(forceRefresh = true)
                                }.onFailure { err ->
                                    Toast.makeText(context, err.message ?: "创建 Issue 失败", Toast.LENGTH_LONG).show()
                                }
                            }
                            creatingIssue = false
                        }
                    },
                ) { Text(if (creatingIssue) "发布中…" else "发布 Issue") }
            },
            dismissButton = {
                TextButton(enabled = !creatingIssue, onClick = { showCreateIssueDialog = false }) { Text("取消") }
            },
        )
    }
}

@Composable
private fun PullRequestInboxCard(
    pr: PullRequestInboxItem,
    emeraldTint: Color,
    coralTint: Color,
    violetTint: Color,
    onClick: () -> Unit,
    onOpenLinkedThread: (() -> Unit)?,
) {
    val palette = LocalKeyCodePalette.current
    val codeFont = LocalCodeFontFamily.current
    val stateUpper = pr.state.uppercase()
    val stateColor = when {
        stateUpper == "MERGED" -> violetTint
        stateUpper == "CLOSED" -> palette.mutedText
        pr.isDraft -> palette.mutedText
        else -> emeraldTint
    }
    val stateLabel = when {
        stateUpper == "MERGED" -> "已合并"
        stateUpper == "CLOSED" -> "已关闭"
        pr.isDraft -> "草稿"
        else -> "打开"
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(palette.card)
            .border(0.75.dp, palette.hairline, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(13.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            ProjectAvatarBadge(
                name = pr.projectName,
                projectId = pr.projectId,
                hasFavicon = pr.hasFavicon,
                size = 18.dp,
            )
            VcsProviderChip(provider = pr.provider)
            Text(
                text = "${pr.repo} ${formatPrRefNumber(pr.provider, pr.number)}",
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = codeFont, fontWeight = FontWeight.SemiBold),
                color = palette.secondaryText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = stateLabel,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                color = stateColor,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(stateColor.copy(alpha = 0.14f))
                    .padding(horizontal = 6.dp, vertical = 1.5.dp),
            )
        }

        Text(
            text = pr.title,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold, lineHeight = 20.sp),
            color = palette.foreground,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "${pr.headRefName} → ${pr.baseRefName}",
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = codeFont, fontSize = 10.5.sp),
                color = palette.mutedText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text("+${pr.additions}", style = MaterialTheme.typography.labelSmall.copy(fontFamily = codeFont, fontSize = 10.5.sp), color = emeraldTint)
            Text("-${pr.deletions}", style = MaterialTheme.typography.labelSmall.copy(fontFamily = codeFont, fontSize = 10.5.sp), color = coralTint)
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            PrChecksBadge(
                checksState = pr.checks.state,
                pass = pr.checks.pass,
                fail = pr.checks.fail,
                pending = pr.checks.pending,
            )
            if (pr.changedFiles > 0) {
                Text(
                    text = "已阅 ${pr.viewedCount}/${pr.changedFiles}",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = codeFont, fontSize = 10.5.sp),
                    color = if (pr.viewedCount >= pr.changedFiles) emeraldTint else palette.mutedText,
                )
            }
            Spacer(Modifier.weight(1f))
            if (onOpenLinkedThread != null) {
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(palette.accentSoft)
                        .clickable(onClick = onOpenLinkedThread)
                        .padding(horizontal = 7.dp, vertical = 2.5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Icon(Icons.Rounded.Forum, contentDescription = null, tint = palette.accent, modifier = Modifier.size(11.dp))
                    Text("关联会话", style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold), color = palette.accent)
                }
            }
            Text(
                text = formatRelativeShort(pr.updatedAt),
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                color = palette.mutedText,
            )
        }
    }
}

@Composable
private fun PrChecksBadge(
    checksState: String,
    pass: Int,
    fail: Int,
    pending: Int,
) {
    val palette = LocalKeyCodePalette.current
    val (color, label) = when (checksState) {
        "success" -> palette.success to "CI ✓${if (pass > 0) " $pass" else ""}"
        "failure" -> palette.danger to "CI ✕${if (fail > 0) " $fail" else ""}"
        "pending" -> palette.warning to "CI …${if (pending > 0) " $pending" else ""}"
        else -> palette.mutedText to "无 CI"
    }
    Text(
        text = label,
        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
        color = color,
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(color.copy(alpha = 0.14f))
            .padding(horizontal = 6.dp, vertical = 1.5.dp),
    )
}

@Composable
private fun PrCompactPillButton(
    label: String,
    accent: Boolean,
    onClick: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    Text(
        text = label,
        style = MaterialTheme.typography.labelSmall.copy(
            fontWeight = if (accent) FontWeight.Bold else FontWeight.Medium,
            fontSize = 11.sp,
        ),
        color = if (accent) palette.accent else palette.secondaryText,
        modifier = Modifier
            .clip(CircleShape)
            .background(if (accent) palette.accentSoft else palette.well)
            .border(0.75.dp, if (accent) palette.accent.copy(alpha = 0.55f) else palette.hairline, CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    )
}
