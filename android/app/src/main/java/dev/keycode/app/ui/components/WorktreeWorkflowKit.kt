package dev.keycode.app.ui.components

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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.keycode.app.data.AppPreferences
import dev.keycode.app.data.GitWorktreeItem
import dev.keycode.app.data.ThreadSummary
import dev.keycode.app.data.WorktreeCreateOptions
import dev.keycode.app.data.formatWorktreeBranchNamingLabel
import dev.keycode.app.data.formatWorktreeFolderName
import dev.keycode.app.data.formatWorktreeOriginPolicyLabel
import dev.keycode.app.data.formatWorktreeSubmodulePolicyLabel
import dev.keycode.app.data.suggestWorktreeBranchName
import dev.keycode.app.data.toWorktreeCreateOptions
import dev.keycode.app.ui.theme.LocalCodeFontFamily
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import dev.keycode.app.ui.theme.MotionTokens

@Composable
fun WorktreeHandoffDialog(
    threadTitle: String,
    currentBranch: String?,
    branches: List<String>,
    existingWorktrees: List<GitWorktreeItem>,
    dirtyCount: Int,
    hasSetupScript: Boolean,
    setupScriptPreview: String?,
    preferences: AppPreferences,
    busy: Boolean,
    onDismiss: () -> Unit,
    onCreateAndSwitch: (branchName: String?, options: WorktreeCreateOptions) -> Unit,
    onAttachExisting: ((worktreePath: String) -> Unit)? = null,
) {
    val palette = LocalKeyCodePalette.current
    val mono = LocalCodeFontFamily.current

    val attachable = remember(existingWorktrees) {
        existingWorktrees.filter { !it.isCurrent }
    }
    var mode by remember(attachable.size) { mutableStateOf("create") }
    var branchName by remember { mutableStateOf("") }
    var selectedBaseRef by remember { mutableStateOf<String?>(null) }
    var carryChanges by remember(dirtyCount) { mutableStateOf(dirtyCount > 0) }
    var runSetup by remember(hasSetupScript) { mutableStateOf(hasSetupScript) }
    var selectedAttachPath by remember(attachable) { mutableStateOf(attachable.firstOrNull()?.path) }

    val previewBranch = remember(
        threadTitle,
        preferences.worktreeBranchNamingStrategy,
        preferences.worktreeBranchPrefix,
    ) {
        suggestWorktreeBranchName(
            hint = threadTitle.ifBlank { "task" },
            strategy = preferences.worktreeBranchNamingStrategy,
            prefix = preferences.worktreeBranchPrefix,
        )
    }
    val baseChoices = remember(branches, currentBranch) {
        buildList {
            if (!currentBranch.isNullOrBlank() && currentBranch != "HEAD (detached)") {
                add(currentBranch)
            }
            branches.forEach { b ->
                if (b.isNotBlank() && !contains(b)) add(b)
            }
        }.take(8)
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.AccountTree,
                    contentDescription = null,
                    tint = palette.accent,
                    modifier = Modifier.size(20.dp),
                )
                Text("隔离 Worktree")
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 440.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (attachable.isNotEmpty() && onAttachExisting != null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = mode == "create",
                            onClick = { if (!busy) mode = "create" },
                            label = { Text("新建 Worktree") },
                        )
                        FilterChip(
                            selected = mode == "attach",
                            onClick = { if (!busy) mode = "attach" },
                            label = { Text("绑定已有 (${attachable.size})") },
                        )
                    }
                }

                if (mode == "attach" && onAttachExisting != null) {
                    Text(
                        text = "选择一个已有工作区目录并把当前会话切换过去：",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.secondaryText,
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        attachable.forEach { wt ->
                            val selected = selectedAttachPath == wt.path
                            val folder = formatWorktreeFolderName(wt.path)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (selected) palette.accentSoft else palette.cardAlt)
                                    .border(
                                        width = if (selected) 1.dp else 0.5.dp,
                                        color = if (selected) palette.accent else palette.border,
                                        shape = RoundedCornerShape(12.dp),
                                    )
                                    .clickable(enabled = !busy) { selectedAttachPath = wt.path }
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                RadioButton(
                                    selected = selected,
                                    onClick = { if (!busy) selectedAttachPath = wt.path },
                                )
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Text(
                                            text = wt.branch ?: if (wt.isDetached) "游离 HEAD" else folder,
                                            style = MaterialTheme.typography.bodySmall.copy(
                                                fontWeight = FontWeight.Bold,
                                                fontFamily = mono,
                                            ),
                                            color = palette.foreground,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false),
                                        )
                                        if (wt.isMain) {
                                            Text(
                                                text = "主仓库",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = palette.accent,
                                            )
                                        }
                                        if (wt.dirtyCount > 0) {
                                            Text(
                                                text = "${wt.dirtyCount} 改动",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = palette.warning,
                                            )
                                        }
                                    }
                                    Text(
                                        text = if (!wt.threadTitle.isNullOrBlank()) {
                                            "$folder · 关联: ${wt.threadTitle}"
                                        } else {
                                            folder
                                        },
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = mono),
                                        color = palette.secondaryText,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                } else {
                    OutlinedTextField(
                        value = branchName,
                        onValueChange = { branchName = it },
                        label = { Text("新分支名（可选）") },
                        placeholder = { Text(previewBranch) },
                        supportingText = {
                            if (branchName.isBlank()) {
                                Text(
                                    text = "留空将自动生成：$previewBranch",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = mono),
                                    color = palette.secondaryText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        },
                        singleLine = true,
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth(),
                    )

                    Text(
                        text = "基线分支",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = palette.secondaryText,
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        val defaultLabel = formatWorktreeOriginPolicyLabel(
                            preferences.worktreeStartFromOriginPolicy,
                            withDefaultPrefix = true,
                        )
                        FilterChip(
                            selected = selectedBaseRef == null,
                            onClick = { if (!busy) selectedBaseRef = null },
                            label = { Text(defaultLabel) },
                        )
                        baseChoices.forEach { b ->
                            FilterChip(
                                selected = selectedBaseRef == b,
                                onClick = { if (!busy) selectedBaseRef = b },
                                label = { Text(b, maxLines = 1) },
                            )
                        }
                    }

                    if (dirtyCount > 0) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(palette.accentSoft.copy(alpha = 0.55f))
                                .clickable(enabled = !busy) { carryChanges = !carryChanges }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = "携带当前 $dirtyCount 项未提交改动",
                                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = palette.foreground,
                                )
                                Text(
                                    text = "自动转移暂存区、工作区和未跟踪文件；若冲突将回滚保留在原工作区。",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.secondaryText,
                                )
                            }
                            Switch(
                                checked = carryChanges,
                                onCheckedChange = { if (!busy) carryChanges = it },
                            )
                        }
                    }

                    if (hasSetupScript) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(palette.cardAlt)
                                .clickable(enabled = !busy) { runSetup = !runSetup }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = "运行 apsis.json 初始化脚本",
                                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = palette.foreground,
                                )
                                if (!setupScriptPreview.isNullOrBlank()) {
                                    Text(
                                        text = setupScriptPreview,
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = mono),
                                        color = palette.secondaryText,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            Switch(
                                checked = runSetup,
                                onCheckedChange = { if (!busy) runSetup = it },
                            )
                        }
                    }

                    val policySummary = buildString {
                        append("基线: ")
                        append(formatWorktreeOriginPolicyLabel(preferences.worktreeStartFromOriginPolicy))
                        append(" · 子模块: ")
                        append(formatWorktreeSubmodulePolicyLabel(preferences.worktreeSubmodulePolicy))
                        append(" · 命名: ")
                        append(formatWorktreeBranchNamingLabel(preferences.worktreeBranchNamingStrategy))
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(palette.cardAlt)
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                    ) {
                        Text(
                            text = policySummary,
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.mutedText,
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = !busy && (mode != "attach" || selectedAttachPath != null),
                onClick = {
                    if (mode == "attach" && onAttachExisting != null) {
                        selectedAttachPath?.let { onAttachExisting(it) }
                    } else {
                        val opts = preferences.toWorktreeCreateOptions(
                            baseRef = selectedBaseRef,
                            runSetupScript = runSetup,
                            carryUncommittedChanges = dirtyCount > 0 && carryChanges,
                        )
                        onCreateAndSwitch(branchName.trim().ifBlank { null }, opts)
                    }
                },
            ) {
                val label = when {
                    busy && mode == "attach" -> "切换中…"
                    busy -> "创建中…"
                    mode == "attach" -> "切到此目录"
                    dirtyCount > 0 && carryChanges -> "迁移改动并切换"
                    else -> "创建并切换"
                }
                Text(label)
            }
        },
        dismissButton = {
            TextButton(enabled = !busy, onClick = onDismiss) {
                Text("取消")
            }
        },
    )
}

@Composable
fun DeleteWorktreeThreadDialog(
    thread: ThreadSummary,
    sharedByOtherThreads: Boolean,
    busy: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (removeWorktree: Boolean, force: Boolean, deleteBranch: Boolean) -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val mono = LocalCodeFontFamily.current
    val folderName = remember(thread.worktreePath) {
        formatWorktreeFolderName(thread.worktreePath.orEmpty())
    }
    var removeWorktree by remember(thread.id, sharedByOtherThreads) {
        mutableStateOf(!sharedByOtherThreads)
    }
    var deleteBranch by remember(thread.id) { mutableStateOf(true) }
    var forceRemove by remember(thread.id) { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("删除 Worktree 会话") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "即将删除会话「${thread.title.ifBlank { "未命名会话" }}」。",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.foreground,
                )
                if (folderName.isNotBlank()) {
                    Text(
                        text = buildString {
                            if (!thread.branch.isNullOrBlank()) append("${thread.branch} · ")
                            append(folderName)
                        },
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = mono),
                        color = palette.secondaryText,
                    )
                }

                if (sharedByOtherThreads) {
                    Text(
                        text = "仍有其他会话绑定到此 Worktree，为避免误删已保留目录。",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.warning,
                    )
                } else {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = !busy) { removeWorktree = !removeWorktree },
                    ) {
                        Checkbox(
                            checked = removeWorktree,
                            enabled = !busy,
                            onCheckedChange = { removeWorktree = it },
                        )
                        Text(
                            text = "同时移除隔离 Worktree 目录",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }

                    AnimatedVisibility(
                        visible = removeWorktree,
                        enter = expandVertically(animationSpec = MotionTokens.ExpandSpring) + fadeIn(),
                        exit = shrinkVertically(animationSpec = MotionTokens.SheetCollapseSpring) + fadeOut(),
                    ) {
                        Column(
                            modifier = Modifier.padding(start = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            if (!thread.branch.isNullOrBlank()) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable(enabled = !busy) { deleteBranch = !deleteBranch },
                                ) {
                                    Checkbox(
                                        checked = deleteBranch,
                                        enabled = !busy,
                                        onCheckedChange = { deleteBranch = it },
                                    )
                                    Text(
                                        text = "同时删除本地分支 ${thread.branch}",
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(enabled = !busy) { forceRemove = !forceRemove },
                            ) {
                                Checkbox(
                                    checked = forceRemove,
                                    enabled = !busy,
                                    onCheckedChange = { forceRemove = it },
                                )
                                Text(
                                    text = "强制清理（如有未提交改动将丢弃）",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !busy,
                onClick = {
                    onConfirm(
                        removeWorktree && !sharedByOtherThreads,
                        forceRemove,
                        deleteBranch,
                    )
                },
            ) {
                Text(
                    text = if (busy) "删除中…" else "确认删除",
                    color = palette.danger,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        },
        dismissButton = {
            TextButton(enabled = !busy, onClick = onDismiss) {
                Text("取消")
            }
        },
    )
}
