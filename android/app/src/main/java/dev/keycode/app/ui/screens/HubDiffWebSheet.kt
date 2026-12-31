package dev.keycode.app.ui.screens

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.keycode.app.data.KeyCodeStore
import dev.keycode.app.ui.components.HubDiffColors
import dev.keycode.app.ui.components.HubDiffLineCountPill
import dev.keycode.app.ui.components.HubDiffRequest
import dev.keycode.app.ui.components.HubDiffRow
import dev.keycode.app.ui.components.HubDiffRowKind
import dev.keycode.app.ui.components.HubFileExtBadge
import dev.keycode.app.ui.components.MaterialSymbolPath
import dev.keycode.app.ui.components.PATH_CHEVRON_RIGHT
import dev.keycode.app.ui.components.computeUnifiedRowsFromLines
import dev.keycode.app.ui.components.computeUnifiedRowsFromTexts
import dev.keycode.app.ui.components.foldUnchangedDiffRows
import dev.keycode.app.ui.components.highlightCode
import dev.keycode.app.ui.components.parseUnifiedDiffTextToHubLines
import dev.keycode.app.ui.components.rememberHighlightColors
import dev.keycode.app.ui.theme.LocalCodeFontFamily
import dev.keycode.app.ui.theme.LocalKeyCodePalette

/**
 * Pixel-accurate Compose port of Hub Web's `CodeDiffView` & `reviewChanges` panel
 * (`13_diff_review.png` & `16_inline_diff_opened.png`):
 *  - Supports two modes matching Web:
 *    1) `SingleEdit` (clicking inline `Edited/Created +N -M`): shows `(single edit)` diff from `GetCodeActionDiff`.
 *    2) `TurnReview` (clicking `审查` or a file row in `已更改 N 个文件`): shows stacked collapsible file accordions
 *       from `GetTurnDiff(statsOnly=false)`.
 *  - Visual parity with Web:
 *    * Single line-number column (`kdf`) + crisp 3dp emerald/rose vertical gutter strip on added/removed lines.
 *    * Subtle green/red row tint + stronger intraline token highlight bg (`udf`).
 *    * Syntax-highlighted code wrapping naturally (`wordBreak: break-word`).
 *    * Folded unchanged sections rendered as hairline divider + centered **`+N 行`** pill (`xdf`).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HubDiffWebSheet(
    store: KeyCodeStore,
    threadId: String,
    request: HubDiffRequest,
    isHubChannel: Boolean = true,
    onDismiss: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val isDark = palette.canvas.luminance() < 0.5f
    val borderColor = HubDiffColors.cardBorder(isDark)
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var loading by remember(request) { mutableStateOf(true) }
    var error by remember(request) { mutableStateOf<String?>(null) }
    var loadedFiles by remember(request) { mutableStateOf<List<HubSheetDiffFile>>(emptyList()) }
    var totalAdd by remember(request) { mutableStateOf(0) }
    var totalDel by remember(request) { mutableStateOf(0) }

    val accordionState = remember(request) { mutableStateMapOf<String, Boolean>() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var pendingDiscardPath by remember { mutableStateOf<String?>(null) }
    var discarding by remember { mutableStateOf(false) }

    LaunchedEffect(threadId, request) {
        loading = true
        error = null
        val creds = store.currentCreds()
        if (creds == null) {
            error = "连接已断开"
            loading = false
            return@LaunchedEffect
        }
        when (request) {
            is HubDiffRequest.SingleEdit -> {
                if (isHubChannel && request.stepIndex >= 0) {
                    runCatching { store.api.getHubCodeActionDiff(creds, threadId, request.stepIndex) }
                        .onSuccess { resp ->
                            val rows = computeUnifiedRowsFromLines(resp.lines, startLine = 1)
                            loadedFiles = listOf(
                                HubSheetDiffFile(
                                    path = request.path,
                                    additions = resp.additions,
                                    deletions = resp.deletions,
                                    rows = rows,
                                ),
                            )
                            totalAdd = resp.additions
                            totalDel = resp.deletions
                            accordionState[request.path] = true
                            loading = false
                        }
                        .onFailure { e ->
                            if (request.inlineDiffLines.isNotEmpty()) {
                                val rows = computeUnifiedRowsFromLines(request.inlineDiffLines, startLine = 1)
                                loadedFiles = listOf(
                                    HubSheetDiffFile(
                                        path = request.path,
                                        additions = request.additions,
                                        deletions = request.deletions,
                                        rows = rows,
                                    ),
                                )
                                totalAdd = request.additions
                                totalDel = request.deletions
                                accordionState[request.path] = true
                            } else {
                                error = e.message ?: "读取 diff 失败"
                            }
                            loading = false
                        }
                } else if (request.inlineDiffLines.isNotEmpty()) {
                    val rows = computeUnifiedRowsFromLines(request.inlineDiffLines, startLine = 1)
                    val add = request.additions.takeIf { it > 0 } ?: request.inlineDiffLines.count { it.type == "insert" }
                    val del = request.deletions.takeIf { it > 0 } ?: request.inlineDiffLines.count { it.type == "delete" }
                    loadedFiles = listOf(
                        HubSheetDiffFile(
                            path = request.path,
                            additions = add,
                            deletions = del,
                            rows = rows,
                        ),
                    )
                    totalAdd = add
                    totalDel = del
                    accordionState[request.path] = true
                    loading = false
                } else {
                    // 兜底：兼容未携带内联 diff 的历史 Pi 会话，从工作区 git diff 提取该文件变更
                    runCatching { store.api.getGitDiff(creds, threadId) }
                        .onSuccess { gitResp ->
                            val matchedFile = findGitDiffFileForPath(gitResp.files, request.path)
                            val lines = parseUnifiedDiffTextToHubLines(matchedFile?.patch)
                            val rows = computeUnifiedRowsFromLines(lines, startLine = 1)
                            val add = matchedFile?.insertions?.takeIf { it > 0 }
                                ?: lines.count { it.type == "insert" }.takeIf { it > 0 }
                                ?: request.additions
                            val del = matchedFile?.deletions?.takeIf { it > 0 }
                                ?: lines.count { it.type == "delete" }.takeIf { it > 0 }
                                ?: request.deletions
                            loadedFiles = if (rows.isNotEmpty()) {
                                listOf(
                                    HubSheetDiffFile(
                                        path = request.path,
                                        additions = add,
                                        deletions = del,
                                        rows = rows,
                                    ),
                                )
                            } else {
                                emptyList()
                            }
                            totalAdd = add
                            totalDel = del
                            accordionState[request.path] = true
                            loading = false
                        }
                        .onFailure { e ->
                            error = e.message ?: "读取 diff 失败"
                            loading = false
                        }
                }
            }

            is HubDiffRequest.TurnReview -> {
                if (isHubChannel && request.stepIndex >= 0) {
                    runCatching { store.api.getHubTurnDiff(creds, threadId, request.stepIndex, statsOnly = false) }
                        .onSuccess { resp ->
                            val built = resp.files.map { f ->
                                val rows = computeUnifiedRowsFromTexts(
                                    original = f.originalContents.orEmpty(),
                                    modified = f.modifiedContents.orEmpty(),
                                )
                                HubSheetDiffFile(
                                    path = f.path,
                                    additions = f.additions,
                                    deletions = f.deletions,
                                    rows = rows,
                                )
                            }
                            loadedFiles = built
                            totalAdd = resp.totalAdditions
                            totalDel = resp.totalDeletions
                            val focus = request.focusPath
                            built.forEach { file ->
                                accordionState[file.path] = if (focus != null) file.path == focus else true
                            }
                            loading = false
                        }
                        .onFailure { e ->
                            val fallbackBuilt = request.fallbackFiles.mapNotNull { entry ->
                                val rows = computeUnifiedRowsFromLines(entry.inlineDiffLines, startLine = 1)
                                if (rows.isEmpty()) null else HubSheetDiffFile(entry.path, entry.additions, entry.deletions, rows)
                            }
                            if (fallbackBuilt.isNotEmpty()) {
                                loadedFiles = fallbackBuilt
                                totalAdd = fallbackBuilt.sumOf { it.additions }
                                totalDel = fallbackBuilt.sumOf { it.deletions }
                                val focus = request.focusPath
                                fallbackBuilt.forEach { file ->
                                    accordionState[file.path] = if (focus != null) file.path == focus else true
                                }
                            } else {
                                error = e.message ?: "读取轮次 diff 失败"
                            }
                            loading = false
                        }
                } else {
                    val hasAnyInline = request.fallbackFiles.any { it.inlineDiffLines.isNotEmpty() }
                    val gitFiles = if (!hasAnyInline) {
                        runCatching { store.api.getGitDiff(creds, threadId).files }.getOrNull().orEmpty()
                    } else {
                        emptyList()
                    }
                    val built = request.fallbackFiles.mapNotNull { entry ->
                        val matchedGit = if (entry.inlineDiffLines.isEmpty()) findGitDiffFileForPath(gitFiles, entry.path) else null
                        val lines = entry.inlineDiffLines.ifEmpty {
                            parseUnifiedDiffTextToHubLines(matchedGit?.patch)
                        }
                        val rows = computeUnifiedRowsFromLines(lines, startLine = 1)
                        val add = entry.additions.takeIf { it > 0 }
                            ?: matchedGit?.insertions?.takeIf { it > 0 }
                            ?: lines.count { it.type == "insert" }
                        val del = entry.deletions.takeIf { it > 0 }
                            ?: matchedGit?.deletions?.takeIf { it > 0 }
                            ?: lines.count { it.type == "delete" }
                        if (rows.isEmpty()) null else HubSheetDiffFile(entry.path, add, del, rows)
                    }
                    loadedFiles = built
                    totalAdd = built.sumOf { it.additions }
                    totalDel = built.sumOf { it.deletions }
                    val focus = request.focusPath
                    built.forEach { file ->
                        accordionState[file.path] = if (focus != null) file.path == focus else true
                    }
                    loading = false
                }
            }

            is HubDiffRequest.BattleArmDiff -> {
                runCatching { store.api.fetchHubBattleArmDiff(creds, threadId, request.armId) }
                    .onSuccess { resp ->
                        val built = resp.files.map { f ->
                            val rows = computeUnifiedRowsFromTexts(
                                original = f.originalContents.orEmpty(),
                                modified = f.modifiedContents.orEmpty(),
                            )
                            HubSheetDiffFile(
                                path = f.path,
                                additions = f.additions,
                                deletions = f.deletions,
                                rows = rows,
                            )
                        }
                        loadedFiles = built
                        totalAdd = resp.totalAdditions
                        totalDel = resp.totalDeletions
                        built.forEach { file -> accordionState[file.path] = true }
                        loading = false
                    }
                    .onFailure { e ->
                        error = e.message ?: "读取对比分支 Worktree diff 失败"
                        loading = false
                    }
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = if (isDark) Color(0xFF0B0B0D) else palette.canvas,
        dragHandle = null,
        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.88f),
        ) {
            // Top bar matching `13_diff_review.png` / `16_inline_diff_opened.png`
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                when (request) {
                    is HubDiffRequest.SingleEdit -> {
                        val fileName = request.path.substringAfterLast('/').ifBlank { request.path }
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            HubFileExtBadge(request.path)
                            Text(
                                text = fileName,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                color = palette.foreground,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            Text(
                                text = "(single edit)",
                                fontSize = 12.5.sp,
                                color = palette.mutedText,
                                maxLines = 1,
                            )
                        }
                        val shownAdd = if (!loading && error == null) totalAdd else request.additions
                        val shownDel = if (!loading && error == null) totalDel else request.deletions
                        if (shownAdd > 0 || shownDel > 0) {
                            HubDiffLineCountPill(
                                additions = shownAdd,
                                deletions = shownDel,
                                fontSize = 12.5.sp,
                            )
                        }
                    }

                    is HubDiffRequest.TurnReview -> {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(HubDiffColors.reviewButtonBg(isDark))
                                .border(1.dp, borderColor, RoundedCornerShape(6.dp))
                                .padding(horizontal = 7.dp, vertical = 3.dp),
                        ) {
                            Text(
                                text = "按轮次",
                                fontSize = 12.sp,
                                color = palette.secondaryText,
                                maxLines = 1,
                            )
                        }
                        Text(
                            text = "${loadedFiles.size.takeIf { it > 0 } ?: request.fallbackFiles.size} 个文件",
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = palette.foreground,
                            maxLines = 1,
                        )
                        if (totalAdd > 0 || totalDel > 0) {
                            HubDiffLineCountPill(
                                additions = totalAdd,
                                deletions = totalDel,
                                fontSize = 12.5.sp,
                            )
                        }
                        Spacer(Modifier.weight(1f))
                    }

                    is HubDiffRequest.BattleArmDiff -> {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(HubDiffColors.reviewButtonBg(isDark))
                                .border(1.dp, borderColor, RoundedCornerShape(6.dp))
                                .padding(horizontal = 7.dp, vertical = 3.dp),
                        ) {
                            Text(
                                text = "对比",
                                fontSize = 12.sp,
                                color = palette.secondaryText,
                                maxLines = 1,
                            )
                        }
                        Text(
                            text = "${request.modelLabel} · ${loadedFiles.size} 个文件",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            color = palette.foreground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (totalAdd > 0 || totalDel > 0) {
                            HubDiffLineCountPill(
                                additions = totalAdd,
                                deletions = totalDel,
                                fontSize = 12.5.sp,
                            )
                        }
                    }
                }
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onDismiss),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "关闭",
                        tint = palette.mutedText,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            if (request is HubDiffRequest.SingleEdit) {
                val parent = request.path.substringBeforeLast('/', missingDelimiterValue = "")
                if (parent.isNotBlank()) {
                    Text(
                        text = parent,
                        fontSize = 11.5.sp,
                        color = palette.mutedText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 0.dp).padding(bottom = 6.dp),
                    )
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(borderColor),
            )

            when {
                loading -> {
                    Box(
                        modifier = Modifier.fillMaxWidth().weight(1f),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(24.dp),
                            strokeWidth = 2.dp,
                            color = palette.mutedText,
                        )
                    }
                }

                error != null -> {
                    Box(
                        modifier = Modifier.fillMaxWidth().weight(1f).padding(24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = error.orEmpty(),
                            fontSize = 13.sp,
                            color = palette.danger,
                        )
                    }
                }

                loadedFiles.isEmpty() -> {
                    Box(
                        modifier = Modifier.fillMaxWidth().weight(1f).padding(24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "暂无文件变更内容",
                            fontSize = 13.sp,
                            color = palette.mutedText,
                        )
                    }
                }

                else -> {
                    val scrollState = rememberScrollState()
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .verticalScroll(scrollState)
                            .padding(bottom = 24.dp),
                    ) {
                        if (request is HubDiffRequest.SingleEdit) {
                            val file = loadedFiles.first()
                            HubCodeDiffView(
                                filePath = file.path,
                                rows = file.rows,
                                isDark = isDark,
                            )
                        } else {
                            loadedFiles.forEachIndexed { idx, file ->
                                val isExpanded = accordionState[file.path] ?: true
                                val chevRotState = animateFloatAsState(
                                    targetValue = if (isExpanded) 90f else 0f,
                                    animationSpec = dev.keycode.app.ui.theme.MotionTokens.MicroSpring,
                                    label = "diff-acc-chev-$idx",
                                )
                                if (idx > 0) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(1.dp)
                                            .background(borderColor),
                                    )
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 36.dp)
                                        .background(if (isDark) Color(0xFF101013) else palette.cardAlt.copy(alpha = 0.45f))
                                        .clickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = null,
                                            onClick = { accordionState[file.path] = !isExpanded },
                                        )
                                        .padding(horizontal = 12.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    HubFileExtBadge(file.path)
                                    Text(
                                        text = file.path.substringAfterLast('/').ifBlank { file.path },
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = palette.foreground,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    HubDiffLineCountPill(
                                        additions = file.additions,
                                        deletions = file.deletions,
                                        fontSize = 12.sp,
                                    )
                                    if (isHubChannel && request is HubDiffRequest.TurnReview && request.stepIndex >= 0) {
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(7.dp))
                                                .background(palette.well)
                                                .border(0.65.dp, palette.danger.copy(alpha = 0.35f), RoundedCornerShape(7.dp))
                                                .clickable(enabled = !discarding) {
                                                    pendingDiscardPath = file.path
                                                }
                                                .padding(horizontal = 7.dp, vertical = 2.5.dp),
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                                            ) {
                                                Icon(
                                                    imageVector = Icons.AutoMirrored.Rounded.Undo,
                                                    contentDescription = "放弃修改",
                                                    tint = palette.danger.copy(alpha = 0.88f),
                                                    modifier = Modifier.size(11.5.dp),
                                                )
                                                Text(
                                                    "放弃",
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.Medium,
                                                    color = palette.danger.copy(alpha = 0.88f),
                                                )
                                            }
                                        }
                                    }
                                    MaterialSymbolPath(
                                        pathData = PATH_CHEVRON_RIGHT,
                                        iconSize = 14.dp,
                                        color = palette.mutedText,
                                        modifier = Modifier.size(14.dp).graphicsLayer { rotationZ = chevRotState.value },
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(1.dp)
                                        .background(borderColor),
                                )
                                AnimatedVisibility(
                                    visible = isExpanded,
                                    enter = expandVertically(animationSpec = dev.keycode.app.ui.theme.MotionTokens.ExpandSpring) +
                                        fadeIn(dev.keycode.app.ui.theme.MotionTokens.FadeTween),
                                    exit = shrinkVertically(animationSpec = dev.keycode.app.ui.theme.MotionTokens.SheetCollapseSpring) +
                                        fadeOut(dev.keycode.app.ui.theme.MotionTokens.ExitFadeTween),
                                ) {
                                    HubCodeDiffView(
                                        filePath = file.path,
                                        rows = file.rows,
                                        isDark = isDark,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    pendingDiscardPath?.let { targetPath ->
        AlertDialog(
            onDismissRequest = { if (!discarding) pendingDiscardPath = null },
            title = { Text("放弃此文件修改？") },
            text = {
                Text("将通过 Hub 原生接口撤销工作区中「${targetPath.substringAfterLast('/')}」的未提交改动，无法恢复。")
            },
            confirmButton = {
                Button(
                    enabled = !discarding,
                    onClick = {
                        val creds = store.currentCreds() ?: return@Button
                        discarding = true
                        scope.launch {
                            runCatching {
                                store.api.discardHubFileChanges(creds, threadId, listOf(targetPath))
                            }.onSuccess {
                                loadedFiles = loadedFiles.filterNot { it.path == targetPath }
                                Toast.makeText(context, "已放弃修改 ${targetPath.substringAfterLast('/')}", Toast.LENGTH_SHORT).show()
                                pendingDiscardPath = null
                            }.onFailure { err ->
                                Toast.makeText(context, err.message ?: "放弃修改失败", Toast.LENGTH_LONG).show()
                            }
                            discarding = false
                        }
                    },
                ) { Text(if (discarding) "撤销中…" else "确认放弃") }
            },
            dismissButton = {
                TextButton(enabled = !discarding, onClick = { pendingDiscardPath = null }) { Text("取消") }
            },
        )
    }
}

private data class HubSheetDiffFile(
    val path: String,
    val additions: Int,
    val deletions: Int,
    val rows: List<HubDiffRow.Line>,
)

private fun findGitDiffFileForPath(
    files: List<dev.keycode.app.data.GitDiffFile>,
    targetPath: String,
): dev.keycode.app.data.GitDiffFile? {
    if (files.isEmpty() || targetPath.isBlank()) return null
    val normTarget = targetPath.trim().replace('\\', '/').trimStart('.', '/')
    val fileName = normTarget.substringAfterLast('/')
    return files.firstOrNull { f ->
        val normFile = f.path.trim().replace('\\', '/').trimStart('.', '/')
        normFile == normTarget || normTarget.endsWith("/$normFile") || normFile.endsWith("/$normTarget")
    } ?: files.firstOrNull { f ->
        fileName.isNotEmpty() && f.path.replace('\\', '/').substringAfterLast('/') == fileName
    }
}

/**
 * Unified code diff body matching Hub Web `Edf`/`tdf`/`kdf`/`udf`/`xdf`:
 *  - Right-aligned single line-number gutter + 3dp emerald/rose vertical bar (`kdf`).
 *  - Line bg + intraline token highlight bg (`qdf`/`udf`).
 *  - Folded unchanged blocks rendered as centered `+N 行` pill (`xdf`).
 */
@Composable
private fun HubCodeDiffView(
    filePath: String,
    rows: List<HubDiffRow.Line>,
    isDark: Boolean,
) {
    val palette = LocalKeyCodePalette.current
    val mono = LocalCodeFontFamily.current
    val highlightColors = rememberHighlightColors(palette)
    val lang = remember(filePath) { filePath.substringAfterLast('.', missingDelimiterValue = "").lowercase() }

    val expandedBlocks = remember(filePath, rows) { mutableStateMapOf<Int, Boolean>() }
    val expandedSet = expandedBlocks.entries.filter { it.value }.map { it.key }.toSet()
    val displayRows = remember(rows, expandedSet) {
        foldUnchangedDiffRows(
            rows = rows,
            contextLines = 3,
            minFoldCount = 4,
            expandedBlockIds = expandedSet,
        )
    }

    val maxLineNum = remember(rows) {
        rows.maxOfOrNull { maxOf(it.origLine ?: 0, it.modLine ?: 0) } ?: 1
    }
    val gutterWidth: Dp = remember(maxLineNum) {
        val digits = maxLineNum.toString().length.coerceAtLeast(1)
        (digits * 8 + 14).dp
    }

    val insLineBg = HubDiffColors.insertedLineBg(isDark)
    val delLineBg = HubDiffColors.removedLineBg(isDark)
    val insTokenBg = HubDiffColors.insertedTokenBg(isDark)
    val delTokenBg = HubDiffColors.removedTokenBg(isDark)
    val borderColor = HubDiffColors.cardBorder(isDark)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
    ) {
        displayRows.forEach { row ->
            when (row) {
                is HubDiffRow.FoldBanner -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(1.dp)
                                .background(borderColor),
                        )
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (isDark) Color(0xFF18181C) else palette.card)
                                .border(1.dp, borderColor, RoundedCornerShape(6.dp))
                                .clickable { expandedBlocks[row.blockId] = true }
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                        ) {
                            Text(
                                text = "+${row.hiddenLines.size} 行",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                color = palette.secondaryText,
                            )
                        }
                    }
                }

                is HubDiffRow.Line -> {
                    val lineNum = row.modLine ?: row.origLine
                    val lineBg = when (row.kind) {
                        HubDiffRowKind.INSERT -> insLineBg
                        HubDiffRowKind.DELETE -> delLineBg
                        HubDiffRowKind.UNCHANGED -> Color.Transparent
                    }
                    val stripColor = when (row.kind) {
                        HubDiffRowKind.INSERT -> HubDiffColors.StripAdd
                        HubDiffRowKind.DELETE -> HubDiffColors.StripDel
                        HubDiffRowKind.UNCHANGED -> Color.Transparent
                    }
                    val tokenHighlightBg = when (row.kind) {
                        HubDiffRowKind.INSERT -> insTokenBg
                        HubDiffRowKind.DELETE -> delTokenBg
                        HubDiffRowKind.UNCHANGED -> Color.Transparent
                    }

                    val styledCode: AnnotatedString = remember(lang, row.text, row.highlightRanges, tokenHighlightBg, highlightColors) {
                        val base = if (lang.isNotEmpty() && row.text.isNotEmpty()) {
                            highlightCode(lang, row.text, highlightColors)
                        } else {
                            null
                        }
                        buildAnnotatedString {
                            if (base != null) append(base) else append(row.text)
                            if (row.highlightRanges.isNotEmpty() && tokenHighlightBg.alpha > 0f) {
                                for (r in row.highlightRanges) {
                                    val s = r.first.coerceIn(0, row.text.length)
                                    val e = (r.last + 1).coerceIn(s, row.text.length)
                                    if (e > s) addStyle(SpanStyle(background = tokenHighlightBg), s, e)
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min)
                            .heightIn(min = 19.dp),
                    ) {
                        // Single line-number gutter (`kdf`) + 3dp emerald/rose strip right edge
                        Box(
                            modifier = Modifier
                                .width(gutterWidth)
                                .fillMaxHeight(),
                        ) {
                            Text(
                                text = lineNum?.toString().orEmpty(),
                                style = TextStyle(
                                    fontFamily = mono,
                                    fontSize = 11.sp,
                                    lineHeight = 16.sp,
                                    textAlign = TextAlign.End,
                                    fontFeatureSettings = "tnum",
                                    color = palette.mutedText.copy(alpha = 0.78f),
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 4.dp, end = 8.dp, top = 1.5.dp, bottom = 1.5.dp),
                                maxLines = 1,
                            )
                            if (stripColor.alpha > 0f) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.CenterEnd)
                                        .width(3.dp)
                                        .fillMaxHeight()
                                        .background(stripColor),
                                )
                            }
                        }

                        // Code text cell (wraps naturally, exact Hub Web `wordBreak: break-word`)
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .background(lineBg)
                                .padding(start = 7.dp, end = 10.dp, top = 1.5.dp, bottom = 1.5.dp),
                        ) {
                            Text(
                                text = if (styledCode.text.isEmpty()) AnnotatedString(" ") else styledCode,
                                style = TextStyle(
                                    fontFamily = mono,
                                    fontSize = 11.5.sp,
                                    lineHeight = 16.sp,
                                    color = palette.foreground,
                                ),
                            )
                        }
                    }
                }
            }
        }
    }
}
