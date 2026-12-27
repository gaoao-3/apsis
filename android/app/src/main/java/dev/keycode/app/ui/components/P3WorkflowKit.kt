package dev.keycode.app.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material.icons.automirrored.rounded.CallMerge
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.keycode.app.data.ActivityFeedResponse
import dev.keycode.app.data.ActivityItem
import dev.keycode.app.data.GitHubOverviewResponse
import dev.keycode.app.data.GitHubPrItem
import dev.keycode.app.data.GitHubRunFailedLogResponse
import dev.keycode.app.data.GitHubWorkflowRunItem
import dev.keycode.app.data.GitWorktreeItem
import dev.keycode.app.data.GitWorktreesResponse
import dev.keycode.app.data.GlobalSearchHit
import dev.keycode.app.data.KeyCodeStore
import dev.keycode.app.data.OfflineOutboxItem
import dev.keycode.app.data.abbreviateWorktreePath
import dev.keycode.app.data.formatWorktreeFolderName
import dev.keycode.app.ui.theme.LocalCodeFontFamily
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import dev.keycode.app.ui.theme.MotionTokens
import kotlinx.coroutines.launch
import java.time.Instant

// ── Pure Testable Helpers ─────────────────────────────────────────────────────

internal fun buildCiFixPrompt(log: GitHubRunFailedLogResponse): String {
    val jobsText = if (log.failedJobs.isNotEmpty()) {
        log.failedJobs.joinToString(", ") { "${it.name} (${it.conclusion.ifBlank { it.status }})" }
    } else {
        log.workflowName.ifBlank { "CI Workflow" }
    }
    val tail = log.logTail.trim().takeLast(6000)
    return buildString {
        appendLine("GitHub Actions CI 构建失败，请帮我定位根因、修复代码并验证本地单测通过：")
        appendLine("- Run: #${log.runId} · ${log.displayTitle}")
        if (log.headBranch.isNotBlank()) appendLine("- 分支 / Commit: `${log.headBranch}` (${log.headSha})")
        appendLine("- 失败 Job: $jobsText")
        if (log.url.isNotBlank()) appendLine("- 链接: ${log.url}")
        appendLine()
        appendLine("失败日志尾部：")
        appendLine("```")
        appendLine(tail)
        append("```")
    }
}

internal fun buildPrReviewPrompt(pr: GitHubPrItem): String = buildString {
    appendLine("请帮我审查 GitHub PR #${pr.number}「${pr.title}」：")
    appendLine("- 分支: `${pr.headRefName}` → `${pr.baseRefName}` (+${pr.additions} / -${pr.deletions}，${pr.changedFiles} 文件)")
    if (pr.url.isNotBlank()) appendLine("- 链接: ${pr.url}")
    append("请检查潜在逻辑漏洞、边界条件与安全隐患，并给出简明结论。")
}

internal fun filterActivityItems(items: List<ActivityItem>, filter: String): List<ActivityItem> =
    when (filter) {
        "urgent" -> items.filter { it.kind == "approval" || it.kind == "patrol_alert" || it.kind == "error" }
        "running" -> items.filter { it.kind == "running" || it.kind == "queued" }
        "done" -> items.filter { it.kind == "recent_done" }
        else -> items
    }

internal fun formatRelativeShort(iso: String?, nowMs: Long = System.currentTimeMillis()): String {
    if (iso.isNullOrBlank()) return ""
    val ts = runCatching { Instant.parse(iso.trim()).toEpochMilli() }.getOrNull() ?: return ""
    val diffSec = ((nowMs - ts) / 1000L).coerceAtLeast(0L)
    return when {
        diffSec < 60L -> "刚刚"
        diffSec < 3600L -> "${diffSec / 60L}分钟前"
        diffSec < 86_400L -> "${diffSec / 3600L}小时前"
        else -> "${diffSec / 86_400L}天前"
    }
}

internal fun normalizeQueuedEditMode(mode: String?): String = when (mode?.trim()?.lowercase()) {
    "steer" -> "steer"
    "auto" -> "auto"
    else -> "follow_up"
}

internal fun formatVcsCreatePrLabel(provider: String?): String =
    if (provider.equals("gitlab", ignoreCase = true)) "提 MR" else "提 PR"

internal fun formatVcsCiHeaderLabel(provider: String?, runCount: Int): String = when (provider?.trim()?.lowercase()) {
    "gitlab" -> "GitLab CI 流水线（最近 $runCount 次）"
    "forgejo", "gitea" -> "Forgejo 状态检查（最近 $runCount 项）"
    else -> "CI 构建流水线（最近 $runCount 次）"
}

internal fun formatVcsPrSectionLabel(provider: String?, prCount: Int): String =
    if (provider.equals("gitlab", ignoreCase = true)) {
        "开放中的 Merge Requests（$prCount）"
    } else {
        "开放中的 Pull Requests（$prCount）"
    }

// ── P3-1 / Wave P4: Multi-Platform VCS PR/MR & CI Panel inside GitScreen ──────

@Composable
fun GitHubPrCiPanel(
    threadId: String,
    store: KeyCodeStore,
    onSendPromptToChat: (String) -> Unit,
    onOpenIssuesInbox: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    val mono = LocalCodeFontFamily.current
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    var overview by remember(threadId) { mutableStateOf<GitHubOverviewResponse?>(null) }
    var loading by remember(threadId) { mutableStateOf(true) }
    var errorMsg by remember(threadId) { mutableStateOf<String?>(null) }
    var inspectLogRun by remember { mutableStateOf<GitHubWorkflowRunItem?>(null) }
    var showCreatePr by remember { mutableStateOf(false) }
    var mergeTargetPr by remember { mutableStateOf<GitHubPrItem?>(null) }
    var merging by remember { mutableStateOf(false) }
    var rerunningRunIds by remember(threadId) { mutableStateOf<Set<Long>>(emptySet()) }

    fun reload() {
        val creds = store.currentCreds() ?: run {
            loading = false
            errorMsg = "尚未连接宿主机"
            return
        }
        scope.launch {
            loading = true
            errorMsg = null
            runCatching { store.api.getGitHubOverview(creds, threadId) }
                .onSuccess { res ->
                    overview = res
                    loading = false
                }
                .onFailure { err ->
                    errorMsg = err.message ?: "读取 GitHub 状态失败"
                    loading = false
                }
        }
    }

    LaunchedEffect(threadId) { reload() }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Repo Header Deck
        GitHubRepoHeaderDeck(
            overview = overview,
            loading = loading,
            onCreatePr = { showCreatePr = true },
            onOpenIssuesInbox = onOpenIssuesInbox,
            onRefresh = { reload() },
        )

        if (loading && overview == null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 32.dp),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(strokeWidth = 2.dp, color = palette.accent, modifier = Modifier.size(24.dp))
            }
        } else if (errorMsg != null) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .apsisSheetCard(glassCornerRadius = 14.dp, accentBorder = palette.danger.copy(alpha = 0.55f))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text("无法拉取 GitHub 数据", style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold), color = palette.danger)
                Text(errorMsg!!, style = MaterialTheme.typography.bodySmall, color = palette.secondaryText)
            }
        } else if (overview != null && !overview!!.available) {
            val providerName = dev.keycode.app.ui.screens.formatVcsProviderLabel(overview!!.provider)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .apsisSheetCard(glassCornerRadius = 14.dp)
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text("$providerName 集成未就绪", style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold), color = palette.warning)
                Text(
                    text = overview!!.reason ?: "当前目录未绑定 GitHub / GitLab / Forgejo 远端或未配置访问令牌",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.secondaryText,
                )
            }
        } else if (overview != null) {
            val ov = overview!!
            val providerId = ov.provider
            val providerLabel = dev.keycode.app.ui.screens.formatVcsProviderLabel(providerId)

            // ── Recent CI Runs ──────────────────────────────────────────────
            Text(
                text = formatVcsCiHeaderLabel(providerId, ov.runs.size),
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                color = palette.secondaryText,
            )
            if (ov.runs.isEmpty()) {
                Text(
                    text = "暂无 $providerLabel CI 运行记录",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.mutedText,
                    modifier = Modifier.padding(vertical = 4.dp),
                )
            } else {
                ov.runs.forEach { run ->
                    GitHubCiRunCard(
                        run = run,
                        rerunning = run.databaseId in rerunningRunIds,
                        onInspectFailedLog = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            inspectLogRun = run
                        },
                        onRerunFailed = {
                            val creds = store.currentCreds() ?: return@GitHubCiRunCard
                            if (run.databaseId in rerunningRunIds) return@GitHubCiRunCard
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            rerunningRunIds = rerunningRunIds + run.databaseId
                            scope.launch {
                                runCatching { store.api.rerunGitHubRun(creds, threadId, run.databaseId) }
                                    .onSuccess { res ->
                                        Toast.makeText(context, res.message.ifBlank { "已触发重跑 CI 任务" }, Toast.LENGTH_SHORT).show()
                                        reload()
                                    }
                                    .onFailure { err ->
                                        Toast.makeText(context, err.message ?: "重跑 CI 任务失败", Toast.LENGTH_LONG).show()
                                    }
                                rerunningRunIds = rerunningRunIds - run.databaseId
                            }
                        },
                        onOpenUrl = { url -> openExternalUrl(context, url) },
                    )
                }
            }

            // ── Open Pull Requests / Merge Requests ─────────────────────────
            Spacer(Modifier.height(2.dp))
            Text(
                text = formatVcsPrSectionLabel(providerId, ov.prs.size),
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                color = palette.secondaryText,
            )
            if (ov.prs.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .apsisSheetCard(glassCornerRadius = 14.dp)
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = if (providerId.equals("gitlab", ignoreCase = true)) "当前没有开放中的 MR" else "当前没有开放中的 PR",
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                        color = palette.foreground,
                    )
                    Text(
                        text = "推送功能分支后，点右上角「${formatVcsCreatePrLabel(providerId)}」即可一键创建。",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.mutedText,
                    )
                }
            } else {
                ov.prs.forEach { pr ->
                    GitHubPrCard(
                        pr = pr,
                        provider = providerId,
                        isCurrentBranchPr = pr.number == ov.currentBranchPr?.number,
                        onReviewPr = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSendPromptToChat(buildPrReviewPrompt(pr))
                        },
                        onMergePr = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            mergeTargetPr = pr
                        },
                        onOpenUrl = { url -> openExternalUrl(context, url) },
                    )
                }
            }
        }
        Spacer(Modifier.height(16.dp))
    }

    // CI Failed Log Sheet
    inspectLogRun?.let { run ->
        CiFailedLogSheet(
            threadId = threadId,
            run = run,
            store = store,
            onSendFixToChat = { prompt ->
                inspectLogRun = null
                onSendPromptToChat(prompt)
            },
            onDismiss = { inspectLogRun = null },
        )
    }

    // Create PR Sheet
    if (showCreatePr) {
        CreatePrSheet(
            threadId = threadId,
            defaultBase = overview?.repo?.defaultBranch ?: "main",
            currentBranch = overview?.currentBranch,
            store = store,
            onCreated = { msg ->
                showCreatePr = false
                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                reload()
            },
            onDismiss = { showCreatePr = false },
        )
    }

    // Merge PR Confirm Dialog
    mergeTargetPr?.let { pr ->
        GitHubMergePrConfirmDialog(
            pr = pr,
            provider = overview?.provider,
            merging = merging,
            onConfirmMerge = {
                val creds = store.currentCreds() ?: return@GitHubMergePrConfirmDialog
                merging = true
                scope.launch {
                    runCatching { store.api.mergeGitHubPr(creds, threadId, pr.number, "squash") }
                        .onSuccess { res ->
                            Toast.makeText(context, res.message, Toast.LENGTH_SHORT).show()
                            merging = false
                            mergeTargetPr = null
                            reload()
                        }
                        .onFailure { err ->
                            Toast.makeText(context, err.message ?: "合并失败", Toast.LENGTH_LONG).show()
                            merging = false
                        }
                }
            },
            onDismiss = { if (!merging) mergeTargetPr = null },
        )
    }
}

@Composable
private fun GitHubRepoHeaderDeck(
    overview: GitHubOverviewResponse?,
    loading: Boolean,
    onCreatePr: () -> Unit,
    onOpenIssuesInbox: (() -> Unit)? = null,
    onRefresh: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val mono = LocalCodeFontFamily.current
    val providerId = overview?.provider
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .apsisSheetCard(glassCornerRadius = 16.dp)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (overview != null) {
                        dev.keycode.app.ui.screens.VcsProviderChip(provider = providerId)
                    }
                    Text(
                        text = overview?.repo?.nameWithOwner?.ifBlank { "多平台 PR & CI" } ?: "多平台 PR & CI",
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontWeight = FontWeight.Bold,
                            fontFamily = mono,
                        ),
                        color = palette.foreground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                val branchLine = buildString {
                    overview?.currentBranch?.let { append("分支 $it") }
                    overview?.let { ov ->
                        if (ov.available) {
                            if (isNotEmpty()) append(" · ")
                            val prUnit = if (providerId.equals("gitlab", ignoreCase = true)) "MR" else "PR"
                            append("${ov.prs.size} $prUnit · ${ov.runs.size} CI")
                        }
                    }
                }.ifBlank { "自动识别 GitHub / GitLab / Forgejo 远端" }
                Text(
                    text = branchLine,
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = mono),
                    color = palette.secondaryText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (overview?.available == true) {
                    P3CompactActionBtn(
                        label = formatVcsCreatePrLabel(providerId),
                        icon = Icons.Rounded.Add,
                        primary = true,
                        onClick = onCreatePr,
                    )
                }
                P3CompactActionBtn(
                    label = if (loading) "…" else "刷新",
                    icon = Icons.Rounded.Refresh,
                    primary = false,
                    enabled = !loading,
                    onClick = onRefresh,
                )
            }
        }
        if (onOpenIssuesInbox != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                P3InlineChip(
                    text = "查看跨平台 Issues",
                    fg = palette.accent,
                    bg = palette.accentSoft,
                    onClick = onOpenIssuesInbox,
                )
            }
        }
    }
}

@Composable
private fun GitHubCiRunCard(
    run: GitHubWorkflowRunItem,
    rerunning: Boolean = false,
    onInspectFailedLog: () -> Unit,
    onRerunFailed: (() -> Unit)? = null,
    onOpenUrl: (String) -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val mono = LocalCodeFontFamily.current
    val concl = run.conclusion.lowercase()
    val statusLow = run.status.lowercase()
    val isFailed = concl == "failure" || concl == "timed_out" || concl == "cancelled"
    val isRunning = statusLow == "in_progress" || statusLow == "queued" || statusLow == "waiting"
    val statusColor = when {
        isFailed -> palette.danger
        isRunning -> palette.warning
        concl == "success" -> palette.success
        else -> palette.mutedText
    }
    val statusLabel = when {
        isFailed -> "失败"
        isRunning -> "运行中"
        concl == "success" -> "通过"
        else -> run.status.ifBlank { "未知" }
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .apsisSheetCard(
                glassCornerRadius = 14.dp,
                accentBorder = if (isFailed) palette.danger.copy(alpha = 0.65f) else null,
            )
            .padding(11.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = when {
                        isFailed -> Icons.Rounded.ErrorOutline
                        isRunning -> Icons.Rounded.Schedule
                        else -> Icons.Rounded.CheckCircle
                    },
                    contentDescription = null,
                    tint = statusColor,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = run.displayTitle.ifBlank { run.workflowName },
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.foreground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(6.dp))
            QuotaPill(text = statusLabel, bg = statusColor.copy(alpha = 0.14f), fg = statusColor)
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "${run.headBranch} · ${run.headSha.take(7)} · ${formatRelativeShort(run.updatedAt.ifBlank { run.createdAt })}",
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = mono),
                color = palette.mutedText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (isFailed && onRerunFailed != null) {
                    P3InlineChip(
                        text = if (rerunning) "重跑中…" else "重跑失败",
                        fg = palette.warning,
                        bg = palette.warning.copy(alpha = 0.14f),
                        onClick = { if (!rerunning) onRerunFailed() },
                    )
                }
                if (isFailed) {
                    P3InlineChip(
                        text = "日志 & 修复",
                        fg = palette.danger,
                        bg = palette.danger.copy(alpha = 0.14f),
                        onClick = onInspectFailedLog,
                    )
                }
                if (run.url.isNotBlank()) {
                    P3InlineChip(
                        text = "打开",
                        fg = palette.secondaryText,
                        bg = palette.cardAlt,
                        onClick = { onOpenUrl(run.url) },
                    )
                }
            }
        }
    }
}

@Composable
private fun GitHubPrCard(
    pr: GitHubPrItem,
    provider: String? = "github",
    isCurrentBranchPr: Boolean,
    onReviewPr: () -> Unit,
    onMergePr: () -> Unit,
    onOpenUrl: (String) -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val mono = LocalCodeFontFamily.current
    val checkColor = when (pr.checks.state) {
        "failure" -> palette.danger
        "pending" -> palette.warning
        "success" -> palette.success
        else -> palette.mutedText
    }
    val checkText = when (pr.checks.state) {
        "failure" -> "CI ✗${pr.checks.fail}"
        "pending" -> "CI ⋯${pr.checks.pending}"
        "success" -> "CI ✓${pr.checks.pass}"
        else -> "无 CI"
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .apsisSheetCard(
                glassCornerRadius = 14.dp,
                accentBorder = if (isCurrentBranchPr) palette.accent.copy(alpha = 0.75f) else null,
            )
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top,
        ) {
            Text(
                text = "${dev.keycode.app.ui.screens.formatPrRefNumber(provider, pr.number)}  ${pr.title}",
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                color = palette.foreground,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(6.dp))
            QuotaPill(text = checkText, bg = checkColor.copy(alpha = 0.14f), fg = checkColor)
        }
        Text(
            text = "${pr.headRefName} → ${pr.baseRefName}  ·  +${pr.additions}/-${pr.deletions} (${pr.changedFiles} 文件)${if (pr.isDraft) "  ·  Draft" else ""}",
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = mono),
            color = palette.secondaryText,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            P3InlineChip(
                text = "AI 审查",
                fg = palette.accent,
                bg = palette.accentSoft,
                onClick = onReviewPr,
            )
            if (!pr.isDraft) {
                P3InlineChip(
                    text = "Squash 合并",
                    fg = palette.success,
                    bg = palette.success.copy(alpha = 0.14f),
                    onClick = onMergePr,
                )
            }
            if (pr.url.isNotBlank()) {
                P3InlineChip(
                    text = dev.keycode.app.ui.screens.formatVcsProviderLabel(provider),
                    fg = palette.secondaryText,
                    bg = palette.cardAlt,
                    onClick = { onOpenUrl(pr.url) },
                )
            }
        }
    }
}

@Composable
private fun GitHubMergePrConfirmDialog(
    pr: GitHubPrItem,
    provider: String? = "github",
    merging: Boolean,
    onConfirmMerge: () -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val ref = dev.keycode.app.ui.screens.formatPrRefNumber(provider, pr.number)
    val kind = if (provider.equals("gitlab", ignoreCase = true)) "MR" else "PR"
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.card,
        title = { Text("确认 Squash 合并 $kind $ref", color = palette.foreground) },
        text = {
            Text(
                text = "将 ${pr.headRefName} 合并至 ${pr.baseRefName}：\n${pr.title}",
                color = palette.secondaryText,
                style = MaterialTheme.typography.bodySmall,
            )
        },
        dismissButton = {
            TextButton(enabled = !merging, onClick = onDismiss) {
                Text("取消", color = palette.mutedText)
            }
        },
        confirmButton = {
            TextButton(
                enabled = !merging,
                onClick = onConfirmMerge,
            ) {
                Text(if (merging) "合并中…" else "确认合并", color = palette.success, fontWeight = FontWeight.Bold)
            }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CiFailedLogSheet(
    threadId: String,
    run: GitHubWorkflowRunItem,
    store: KeyCodeStore,
    onSendFixToChat: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val mono = LocalCodeFontFamily.current
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val sheetReveal = rememberSheetReveal(sheetState)

    var detail by remember(run.databaseId) { mutableStateOf<GitHubRunFailedLogResponse?>(null) }
    var loading by remember(run.databaseId) { mutableStateOf(true) }
    var errorMsg by remember(run.databaseId) { mutableStateOf<String?>(null) }

    LaunchedEffect(run.databaseId) {
        val creds = store.currentCreds() ?: run {
            loading = false
            errorMsg = "尚未连接宿主机"
            return@LaunchedEffect
        }
        runCatching { store.api.getGitHubRunFailedLog(creds, threadId, run.databaseId) }
            .onSuccess {
                detail = it
                loading = false
            }
            .onFailure {
                errorMsg = it.message ?: "读取失败日志出错"
                loading = false
            }
    }

    ApsisModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .sheetReveal(sheetReveal)
                .padding(horizontal = 16.dp)
                .navigationBarsPadding()
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "CI 失败日志 · #${run.databaseId}",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = palette.foreground,
                    )
                    Text(
                        text = "${run.workflowName} · ${run.headBranch}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = mono),
                        color = palette.secondaryText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (run.url.isNotBlank()) {
                    P3CompactActionBtn(
                        label = "网页",
                        icon = Icons.AutoMirrored.Rounded.OpenInNew,
                        primary = false,
                        onClick = { openExternalUrl(context, run.url) },
                    )
                }
            }

            if (loading) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(160.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(strokeWidth = 2.dp, color = palette.accent)
                }
            } else if (errorMsg != null) {
                Text(errorMsg!!, color = palette.danger, style = MaterialTheme.typography.bodySmall)
            } else if (detail != null) {
                val log = detail!!
                if (log.failedJobs.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        log.failedJobs.forEach { job ->
                            QuotaPill(
                                text = "✗ ${job.name}",
                                bg = palette.danger.copy(alpha = 0.14f),
                                fg = palette.danger,
                            )
                        }
                    }
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 140.dp, max = 320.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(palette.codeBackground)
                        .border(0.75.dp, palette.border, RoundedCornerShape(12.dp))
                        .verticalScroll(rememberScrollState())
                        .padding(10.dp),
                ) {
                    Text(
                        text = log.logTail,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = mono),
                        color = palette.codeText,
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    P3CompactActionBtn(
                        label = "复制日志",
                        icon = Icons.Rounded.ContentCopy,
                        primary = false,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            cm?.setPrimaryClip(ClipData.newPlainText("CI Log", log.logTail))
                            Toast.makeText(context, "失败日志已复制", Toast.LENGTH_SHORT).show()
                        },
                    )
                    P3CompactActionBtn(
                        label = "丢给 Agent 修复",
                        icon = Icons.Rounded.AutoFixHigh,
                        primary = true,
                        modifier = Modifier.weight(1.4f),
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            onSendFixToChat(buildCiFixPrompt(log))
                        },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CreatePrSheet(
    threadId: String,
    defaultBase: String,
    currentBranch: String?,
    store: KeyCodeStore,
    onCreated: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val sheetReveal = rememberSheetReveal(sheetState)

    var title by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }
    var base by remember { mutableStateOf(defaultBase) }
    var draft by remember { mutableStateOf(false) }
    var submitting by remember { mutableStateOf(false) }

    ApsisModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .sheetReveal(sheetReveal)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .navigationBarsPadding()
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "创建 Pull Request",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = palette.foreground,
            )
            if (!currentBranch.isNullOrBlank()) {
                Text(
                    text = "来源分支：$currentBranch",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = LocalCodeFontFamily.current),
                    color = palette.secondaryText,
                )
            }
            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("PR 标题（留空自动取最新提交）") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = body,
                onValueChange = { body = it },
                label = { Text("说明（留空自动汇总最近提交）") },
                minLines = 3,
                maxLines = 5,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = base,
                onValueChange = { base = it },
                label = { Text("目标分支 (Base)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("创建为 Draft PR", style = MaterialTheme.typography.bodySmall, color = palette.foreground)
                Switch(checked = draft, onCheckedChange = { draft = it })
            }
            P3CompactActionBtn(
                label = if (submitting) "创建中…" else "创建 Pull Request",
                icon = Icons.AutoMirrored.Rounded.CallMerge,
                primary = true,
                enabled = !submitting,
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    val creds = store.currentCreds() ?: return@P3CompactActionBtn
                    submitting = true
                    scope.launch {
                        runCatching { store.api.createGitHubPr(creds, threadId, title, body, base, draft) }
                            .onSuccess { res ->
                                submitting = false
                                onCreated(res.message.ifBlank { "PR 已创建" })
                            }
                            .onFailure { err ->
                                submitting = false
                                Toast.makeText(context, err.message ?: "创建 PR 失败", Toast.LENGTH_LONG).show()
                            }
                    }
                },
            )
        }
    }
}

// ── P3-2: Global Activity Center Button, Inbox Sheet & Offline Outbox Strip ──

@Composable
fun ActivityInboxTopButton(
    attentionCount: Int,
    runningCount: Int,
    offlineCount: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current
    val totalBadge = attentionCount + offlineCount
    Box(
        modifier = modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(palette.card)
            .border(0.75.dp, if (totalBadge > 0) palette.warning.copy(alpha = 0.65f) else palette.border, CircleShape)
            .springPress(targetScale = 0.92f)
            .clickable {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Rounded.Notifications,
            contentDescription = "全局活动中心",
            tint = if (totalBadge > 0) palette.warning else palette.foreground,
            modifier = Modifier.size(18.dp),
        )
        if (totalBadge > 0) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(3.dp)
                    .clip(CircleShape)
                    .background(palette.danger)
                    .padding(horizontal = 4.dp, vertical = 0.5.dp),
            ) {
                Text(
                    text = if (totalBadge > 9) "9+" else "$totalBadge",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = Color.White,
                )
            }
        } else if (runningCount > 0) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(palette.success),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActivityInboxSheet(
    feed: ActivityFeedResponse?,
    loading: Boolean,
    offlineOutbox: List<OfflineOutboxItem>,
    onRefresh: () -> Unit,
    onOpenThread: (String) -> Unit,
    onRetryOutbox: () -> Unit,
    onClearOutbox: () -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val mono = LocalCodeFontFamily.current
    val haptic = LocalHapticFeedback.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val sheetReveal = rememberSheetReveal(sheetState)

    var selectedFilter by remember { mutableStateOf("all") }
    val allItems = feed?.items.orEmpty()
    val visibleItems = remember(allItems, selectedFilter) { filterActivityItems(allItems, selectedFilter) }

    LaunchedEffect(Unit) { onRefresh() }

    ApsisModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .sheetReveal(sheetReveal)
                .heightIn(min = 320.dp, max = 600.dp)
                .padding(horizontal = 16.dp)
                .navigationBarsPadding()
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "全局活动中心",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = palette.foreground,
                    )
                    val summaryLine = "待处理 ${feed?.attentionCount ?: 0} · 运行中 ${feed?.runningCount ?: 0} · 排队 ${feed?.queuedCount ?: 0}"
                    Text(
                        text = summaryLine,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = mono),
                        color = palette.secondaryText,
                    )
                }
                P3CompactActionBtn(
                    label = if (loading) "…" else "刷新",
                    icon = Icons.Rounded.Refresh,
                    primary = false,
                    enabled = !loading,
                    onClick = onRefresh,
                )
            }

            // Local Offline Outbox Banner (if any)
            if (offlineOutbox.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .apsisSheetCard(glassCornerRadius = 12.dp, accentBorder = palette.warning.copy(alpha = 0.7f))
                        .padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Rounded.CloudOff, contentDescription = null, tint = palette.warning, modifier = Modifier.size(18.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "本地离线待发箱（${offlineOutbox.size} 条）",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = palette.warning,
                        )
                        Text(
                            text = offlineOutbox.first().text,
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.secondaryText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    P3InlineChip("补发", palette.accent, palette.accentSoft, onClick = onRetryOutbox)
                    P3InlineChip("清空", palette.danger, palette.danger.copy(alpha = 0.14f), onClick = onClearOutbox)
                }
            }

            // Filter Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .apsisSheetCard(glassCornerRadius = 12.dp)
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                listOf("all" to "全部", "urgent" to "待处理", "running" to "运行中", "done" to "已完成").forEach { (key, label) ->
                    val active = selectedFilter == key
                    val shape = RoundedCornerShape(9.dp)
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(shape)
                            .background(if (active) palette.accentSoft else Color.Transparent)
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                selectedFilter = key
                            }
                            .padding(vertical = 6.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                            ),
                            color = if (active) palette.accent else palette.mutedText,
                        )
                    }
                }
            }

            if (visibleItems.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (loading) "正在聚合宿主机活动…" else "当前无待处理活动，一切安好",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.mutedText,
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(visibleItems, key = { it.id }) { item ->
                        val accent = when (item.kind) {
                            "approval", "patrol_alert" -> palette.danger
                            "running" -> palette.success
                            "error" -> palette.warning
                            "queued" -> palette.accent
                            else -> palette.secondaryText
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .apsisSheetCard(
                                    glassCornerRadius = 13.dp,
                                    accentBorder = if (item.severity == "urgent") accent.copy(alpha = 0.7f) else null,
                                )
                                .springPress(targetScale = 0.98f)
                                .clickable(enabled = item.threadId != null) {
                                    item.threadId?.let { tid ->
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onDismiss()
                                        onOpenThread(tid)
                                    }
                                }
                                .padding(11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = when (item.kind) {
                                    "approval" -> Icons.Rounded.WarningAmber
                                    "patrol_alert" -> Icons.Rounded.BugReport
                                    "running" -> Icons.Rounded.PlayArrow
                                    "queued" -> Icons.Rounded.Schedule
                                    "error" -> Icons.Rounded.ErrorOutline
                                    else -> Icons.Rounded.CheckCircle
                                },
                                contentDescription = null,
                                tint = accent,
                                modifier = Modifier.size(18.dp),
                            )
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = item.title,
                                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                                        color = palette.foreground,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    QuotaPill(text = item.badge, bg = accent.copy(alpha = 0.14f), fg = accent)
                                }
                                Text(
                                    text = item.subtitle,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.secondaryText,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                val meta = buildString {
                                    item.projectName?.takeIf { it.isNotBlank() }?.let { append(it) }
                                    val rel = formatRelativeShort(item.timestamp)
                                    if (rel.isNotEmpty()) {
                                        if (isNotEmpty()) append(" · ")
                                        append(rel)
                                    }
                                }
                                if (meta.isNotEmpty()) {
                                    Text(
                                        text = meta,
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = mono),
                                        color = palette.mutedText,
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

@Composable
fun OfflineOutboxStrip(
    items: List<OfflineOutboxItem>,
    isConnected: Boolean,
    onRetryAll: () -> Unit,
    onRemove: (String) -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    AnimatedVisibility(
        visible = items.isNotEmpty(),
        enter = expandVertically(MotionTokens.ExpandSpring) + fadeIn(MotionTokens.FadeTween),
        exit = shrinkVertically(MotionTokens.ExpandSpring) + fadeOut(MotionTokens.FadeTween),
    ) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 4.dp)
                .apsisSheetCard(glassCornerRadius = 12.dp, accentBorder = palette.warning.copy(alpha = 0.7f))
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Rounded.CloudOff, contentDescription = null, tint = palette.warning, modifier = Modifier.size(15.dp))
                    Text(
                        text = if (isConnected) "待补发 ${items.size} 条（已重连）" else "离线暂存 ${items.size} 条 · 重连自动发",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = palette.warning,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    P3InlineChip("立即补发", palette.accent, palette.accentSoft, onClick = onRetryAll)
                    P3InlineChip("清空", palette.mutedText, palette.cardAlt, onClick = onClear)
                }
            }
            items.take(2).forEach { item ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "• ${item.text}",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.secondaryText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "移除",
                        tint = palette.mutedText,
                        modifier = Modifier
                            .size(16.dp)
                            .clickable { onRemove(item.id) },
                    )
                }
            }
        }
    }
}

// ── Shared Compact Tactile Controls ───────────────────────────────────────────

@Composable
private fun P3CompactActionBtn(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    primary: Boolean,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current
    val bg = if (primary) palette.accent else palette.card
    val fg = if (primary) palette.onAccent else palette.foreground
    val borderCol = if (primary) palette.accent else palette.border
    val shape = RoundedCornerShape(10.dp)
    Row(
        modifier = modifier
            .graphicsLayer { alpha = if (enabled) 1f else 0.45f }
            .clip(shape)
            .background(bg)
            .border(0.75.dp, borderCol, shape)
            .springPress(targetScale = 0.94f)
            .clickable(enabled = enabled) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            }
            .padding(horizontal = 10.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(15.dp))
        Spacer(Modifier.width(4.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
            color = fg,
            maxLines = 1,
        )
    }
}

@Composable
private fun P3InlineChip(
    text: String,
    fg: Color,
    bg: Color,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(999.dp)
    Box(
        modifier = Modifier
            .clip(shape)
            .background(bg)
            .springPress(targetScale = 0.94f)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
            color = fg,
            maxLines = 1,
        )
    }
}

private fun openExternalUrl(context: Context, url: String) {
    openExternalUriSafely(context, url, "无法打开链接")
}

// ═════════════════════════════════════════════════════════════════════════════
// P3-4: Git Worktree 管理器面板（列表 / 脏文件统计 / 合并回主分支 / 安全清理）
// ═════════════════════════════════════════════════════════════════════════════

@Composable
fun WorktreesManagerPanel(
    threadId: String,
    store: KeyCodeStore,
    onCreateWorktree: () -> Unit,
    onMutated: () -> Unit,
    modifier: Modifier = Modifier,
    refreshSignal: Int = 0,
    onOpenThread: ((String) -> Unit)? = null,
    onAttachWorktree: ((GitWorktreeItem) -> Unit)? = null,
    onNewThreadInWorktree: ((GitWorktreeItem) -> Unit)? = null,
    onLoadedMeta: ((GitWorktreesResponse) -> Unit)? = null,
) {
    val palette = LocalKeyCodePalette.current
    val mono = LocalCodeFontFamily.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var data by remember(threadId) { mutableStateOf<GitWorktreesResponse?>(null) }
    var loading by remember(threadId) { mutableStateOf(true) }
    var errorMsg by remember(threadId) { mutableStateOf<String?>(null) }
    var busyAction by remember(threadId) { mutableStateOf(false) }

    var pendingMergeItem by remember { mutableStateOf<GitWorktreeItem?>(null) }
    var pendingRemoveItem by remember { mutableStateOf<GitWorktreeItem?>(null) }
    var removeForce by remember { mutableStateOf(false) }
    var removeDeleteBranch by remember { mutableStateOf(true) }

    fun reload() {
        scope.launch {
            loading = true
            errorMsg = null
            val creds = store.currentCreds()
            if (creds == null) {
                errorMsg = "未连接到宿主机"
                loading = false
                return@launch
            }
            runCatching { store.api.listGitWorktrees(creds, threadId) }
                .onSuccess {
                    data = it
                    onLoadedMeta?.invoke(it)
                }
                .onFailure { errorMsg = it.message ?: "读取 Worktree 列表失败" }
            loading = false
        }
    }

    LaunchedEffect(threadId, refreshSignal) { reload() }

    val worktrees = data?.worktrees.orEmpty()
    val extraCount = worktrees.count { !it.isMain }

    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(
            start = 14.dp,
            end = 14.dp,
            top = 8.dp,
            bottom = 24.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item(key = "wt-summary") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .apsisSheetCard(glassCornerRadius = 14.dp)
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "活跃 Worktree (${worktrees.size})",
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontWeight = FontWeight.Bold,
                            ),
                            color = palette.foreground,
                        )
                        Text(
                            text = if (extraCount > 0) "共 $extraCount 个隔离工作区，可一键合并或清理" else "当前仅主工作区，可随时创建隔离 Worktree 并行开发",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.secondaryText,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        P3CompactActionBtn(
                            label = "新建",
                            icon = Icons.Rounded.Add,
                            primary = true,
                            enabled = !busyAction && data?.isRepo == true,
                            onClick = onCreateWorktree,
                        )
                        P3CompactActionBtn(
                            label = "刷新",
                            icon = Icons.Rounded.Refresh,
                            primary = false,
                            enabled = !loading && !busyAction,
                            onClick = { reload() },
                        )
                    }
                }
            }
        }

        when {
            loading -> {
                item(key = "wt-loading") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 36.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(color = palette.accent, modifier = Modifier.size(28.dp))
                    }
                }
            }

            errorMsg != null -> {
                item(key = "wt-error") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .apsisSheetCard(glassCornerRadius = 12.dp)
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = errorMsg ?: "读取失败",
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.danger,
                        )
                    }
                }
            }

            data?.isRepo != true -> {
                item(key = "wt-not-repo") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .apsisSheetCard(glassCornerRadius = 12.dp)
                            .padding(18.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "当前目录不是 Git 仓库",
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.secondaryText,
                        )
                    }
                }
            }

            else -> {
                items(worktrees, key = { it.path }) { wt ->
                    val folderName = formatWorktreeFolderName(wt.path)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .apsisSheetCard(glassCornerRadius = 13.dp)
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AccountTree,
                                contentDescription = null,
                                tint = if (wt.isMain) palette.accent else Color(0xFF38BDF8),
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = wt.branch ?: if (wt.isDetached) "游离 HEAD" else folderName,
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = mono,
                                ),
                                color = palette.foreground,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            if (wt.isMain) {
                                P3StatusTag("主仓库", palette.accent, palette.accentSoft)
                            } else if (!wt.isManaged) {
                                P3StatusTag("外部", palette.secondaryText, palette.cardAlt)
                            }
                            if (wt.isCurrent) {
                                P3StatusTag("当前", palette.success, palette.success.copy(alpha = 0.14f))
                            }
                            if (wt.dirtyCount > 0) {
                                P3StatusTag("${wt.dirtyCount} 脏改动", palette.warning, palette.warning.copy(alpha = 0.16f))
                            } else {
                                P3StatusTag("干净", palette.mutedText, palette.cardAlt)
                            }
                        }

                        Text(
                            text = "${wt.head.take(8)} · ${abbreviateWorktreePath(wt.path)}",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = mono),
                            color = palette.secondaryText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )

                        if (!wt.threadTitle.isNullOrBlank()) {
                            val canOpenLinked = wt.threadId != null && wt.threadId != threadId && onOpenThread != null
                            val extraLinked = if (wt.linkedThreadCount > 1) " (+${wt.linkedThreadCount - 1})" else ""
                            Text(
                                text = "关联会话：${wt.threadTitle}$extraLinked",
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.accent,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = if (canOpenLinked) {
                                    Modifier.clickable { wt.threadId?.let { tid -> onOpenThread?.invoke(tid) } }
                                } else {
                                    Modifier
                                },
                            )
                        }

                        val showOpenBtn = wt.threadId != null && wt.threadId != threadId && onOpenThread != null
                        val showAttachBtn = !wt.isCurrent && onAttachWorktree != null
                        val showNewThreadBtn = onNewThreadInWorktree != null
                        if (showOpenBtn || showAttachBtn || showNewThreadBtn) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                if (showOpenBtn) {
                                    P3CompactActionBtn(
                                        label = "打开会话",
                                        icon = Icons.AutoMirrored.Rounded.OpenInNew,
                                        primary = false,
                                        enabled = !busyAction,
                                        onClick = { wt.threadId?.let { onOpenThread?.invoke(it) } },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                if (showAttachBtn) {
                                    P3CompactActionBtn(
                                        label = "切到此目录",
                                        icon = Icons.Rounded.SwapHoriz,
                                        primary = false,
                                        enabled = !busyAction,
                                        onClick = { onAttachWorktree?.invoke(wt) },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                if (showNewThreadBtn) {
                                    P3CompactActionBtn(
                                        label = "新建会话",
                                        icon = Icons.Rounded.Add,
                                        primary = false,
                                        enabled = !busyAction,
                                        onClick = { onNewThreadInWorktree?.invoke(wt) },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }

                        if (!wt.isMain && (!wt.branch.isNullOrBlank() || wt.isManaged)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                if (!wt.branch.isNullOrBlank()) {
                                    P3CompactActionBtn(
                                        label = "合并回主分支",
                                        icon = Icons.AutoMirrored.Rounded.CallMerge,
                                        primary = true,
                                        enabled = !busyAction && wt.dirtyCount == 0,
                                        onClick = { pendingMergeItem = wt },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                if (wt.isManaged) {
                                    P3CompactActionBtn(
                                        label = "清理",
                                        icon = Icons.Rounded.DeleteOutline,
                                        primary = false,
                                        enabled = !busyAction,
                                        onClick = {
                                            removeForce = wt.dirtyCount > 0
                                            removeDeleteBranch = true
                                            pendingRemoveItem = wt
                                        },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    pendingMergeItem?.let { item ->
        val srcBranch = item.branch.orEmpty()
        AlertDialog(
            onDismissRequest = { if (!busyAction) pendingMergeItem = null },
            title = { Text("合并 Worktree 到主分支") },
            text = {
                Text("将在主工作区执行 git merge --no-ff $srcBranch。请确保主工作区干净；如遇冲突将自动中止回滚。")
            },
            confirmButton = {
                TextButton(
                    enabled = !busyAction && srcBranch.isNotBlank(),
                    onClick = {
                        val creds = store.currentCreds() ?: return@TextButton
                        busyAction = true
                        scope.launch {
                            runCatching { store.api.mergeGitWorktree(creds, threadId, srcBranch) }
                                .onSuccess { res ->
                                    Toast.makeText(
                                        context,
                                        "已合并 ${res.sourceBranch} → ${res.targetBranch}",
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                    pendingMergeItem = null
                                    reload()
                                    onMutated()
                                }
                                .onFailure { e ->
                                    Toast.makeText(context, e.message ?: "合并失败", Toast.LENGTH_LONG).show()
                                }
                            busyAction = false
                        }
                    },
                ) {
                    Text(if (busyAction) "合并中…" else "确认合并")
                }
            },
            dismissButton = {
                TextButton(enabled = !busyAction, onClick = { pendingMergeItem = null }) {
                    Text("取消")
                }
            },
        )
    }

    pendingRemoveItem?.let { item ->
        AlertDialog(
            onDismissRequest = { if (!busyAction) pendingRemoveItem = null },
            title = { Text("清理 Worktree") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("移除隔离目录：${formatWorktreeFolderName(item.path)}")
                    if (item.dirtyCount > 0) {
                        Text(
                            text = "警告：该 Worktree 仍有 ${item.dirtyCount} 个未提交变更。",
                            color = palette.warning,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.clickable { removeDeleteBranch = !removeDeleteBranch },
                    ) {
                        Checkbox(checked = removeDeleteBranch, onCheckedChange = { removeDeleteBranch = it })
                        Text("同时删除本地分支 ${item.branch.orEmpty()}", style = MaterialTheme.typography.bodySmall)
                    }
                    if (item.dirtyCount > 0) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.clickable { removeForce = !removeForce },
                        ) {
                            Checkbox(checked = removeForce, onCheckedChange = { removeForce = it })
                            Text("强制清理（丢弃未提交变更）", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !busyAction,
                    onClick = {
                        val creds = store.currentCreds() ?: return@TextButton
                        busyAction = true
                        scope.launch {
                            runCatching {
                                store.api.removeGitWorktree(
                                    creds = creds,
                                    threadId = threadId,
                                    worktreePath = item.path,
                                    force = removeForce,
                                    deleteBranch = removeDeleteBranch,
                                    branchName = item.branch,
                                )
                            }.onSuccess { res ->
                                Toast.makeText(
                                    context,
                                    if (res.branchDeleted) "已清理 Worktree 及分支" else "已清理 Worktree",
                                    Toast.LENGTH_SHORT,
                                ).show()
                                pendingRemoveItem = null
                                reload()
                                onMutated()
                            }.onFailure { e ->
                                Toast.makeText(context, e.message ?: "清理失败", Toast.LENGTH_LONG).show()
                            }
                            busyAction = false
                        }
                    },
                ) {
                    Text(if (busyAction) "清理中…" else "确认清理", color = palette.danger)
                }
            },
            dismissButton = {
                TextButton(enabled = !busyAction, onClick = { pendingRemoveItem = null }) {
                    Text("取消")
                }
            },
        )
    }
}

// ═════════════════════════════════════════════════════════════════════════════
// P3-4: 首页全历史与产物全文检索结果卡片
// ═════════════════════════════════════════════════════════════════════════════

@Composable
fun GlobalSearchResultsCard(
    query: String,
    loading: Boolean,
    hits: List<GlobalSearchHit>,
    onOpenThread: (String) -> Unit,
    onOpenArtifact: ((artifactId: String, threadId: String?) -> Unit)? = null,
    onImportHubSession: ((GlobalSearchHit) -> Unit)? = null,
    importingExternalId: String? = null,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    val mono = LocalCodeFontFamily.current

    Column(
        modifier = modifier
            .fillMaxWidth()
            .apsisSheetCard(glassCornerRadius = 14.dp)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = null,
                    tint = palette.accent,
                    modifier = Modifier.size(15.dp),
                )
                Text(
                    text = "全历史消息与产物检索",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    color = palette.foreground,
                )
            }
            if (loading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(14.dp),
                    strokeWidth = 1.8.dp,
                    color = palette.accent,
                )
            } else {
                Text(
                    text = "${hits.size} 条匹配",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = mono),
                    color = palette.secondaryText,
                )
            }
        }

        if (!loading && hits.isEmpty()) {
            Text(
                text = "全库未找到包含「$query」的历史消息或产物",
                style = MaterialTheme.typography.bodySmall,
                color = palette.mutedText,
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                hits.take(20).forEach { hit ->
                    val isHubUnimported = hit.kind == "hub_session" && hit.threadId.isNullOrBlank()
                    val hitExternalId = hit.externalId ?: hit.id.removePrefix("hub:")
                    val isImportingThis = isHubUnimported && importingExternalId == hitExternalId
                    val (badgeText, badgeFg, icon) = when (hit.kind) {
                        "artifact" -> Triple("产物", Color(0xFF38BDF8), Icons.Rounded.Description)
                        "hub_session" -> Triple(
                            if (isHubUnimported) "Hub · 导入" else "Hub",
                            palette.foreground,
                            Icons.Rounded.Forum,
                        )
                        "message" -> Triple(
                            if (hit.role == "user") "提问" else "回复",
                            palette.accent,
                            Icons.Rounded.Forum,
                        )
                        else -> Triple("会话", palette.success, Icons.Rounded.Forum)
                    }
                    val badgeBg = if (hit.kind == "hub_session") palette.well else badgeFg.copy(alpha = 0.14f)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(palette.cardAlt.copy(alpha = 0.72f))
                            .clickable(enabled = !isImportingThis) {
                                if (hit.kind == "artifact" && !hit.artifactId.isNullOrBlank() && onOpenArtifact != null) {
                                    onOpenArtifact(hit.artifactId, hit.threadId)
                                } else if (!hit.threadId.isNullOrBlank()) {
                                    onOpenThread(hit.threadId)
                                } else if (isHubUnimported && onImportHubSession != null) {
                                    onImportHubSession(hit)
                                }
                            }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (isImportingThis) {
                            CircularProgressIndicator(
                                modifier = Modifier
                                    .padding(top = 2.dp)
                                    .size(14.dp),
                                strokeWidth = 1.8.dp,
                                color = palette.foreground,
                            )
                        } else {
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                tint = if (hit.kind == "hub_session") palette.secondaryText else badgeFg,
                                modifier = Modifier
                                    .padding(top = 2.dp)
                                    .size(15.dp),
                            )
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                P3StatusTag(badgeText, badgeFg, badgeBg)
                                Text(
                                    text = hit.threadTitle.ifBlank { "未命名会话" },
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = palette.foreground,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                                if (!hit.projectName.isNullOrBlank()) {
                                    Text(
                                        text = hit.projectName,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = palette.mutedText,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            if (hit.snippet.isNotBlank()) {
                                Text(
                                    text = hit.snippet,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = palette.secondaryText,
                                    maxLines = 2,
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

@Composable
private fun P3StatusTag(
    label: String,
    fg: Color,
    bg: Color,
) {
    val shape = RoundedCornerShape(999.dp)
    Box(
        modifier = Modifier
            .clip(shape)
            .background(bg)
            .padding(horizontal = 6.dp, vertical = 1.5.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
            color = fg,
            maxLines = 1,
        )
    }
}
