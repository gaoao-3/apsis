package dev.keycode.app.ui.components

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Difference
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.UnfoldLess
import androidx.compose.material.icons.rounded.UnfoldMore
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.keycode.app.R
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import dev.keycode.app.ui.theme.LocalCodeFontFamily
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import dev.keycode.app.ui.theme.LocalMotionScheduler
import dev.keycode.app.ui.theme.MotionPriority
import dev.keycode.app.ui.theme.MotionTokens

// ══════════════════════════════════════════════════════════════════════════════
// 1. 回合末极简改动文件树卡片（对齐 t3code ChangedFilesTree.tsx + turnDiffTree.ts）
// ══════════════════════════════════════════════════════════════════════════════

internal sealed interface TurnFileTreeNode {
    val name: String
    val path: String
    val additions: Int
    val deletions: Int

    data class Directory(
        override val name: String,
        override val path: String,
        override val additions: Int,
        override val deletions: Int,
        val children: List<TurnFileTreeNode>,
    ) : TurnFileTreeNode

    data class File(
        override val name: String,
        override val path: String,
        override val additions: Int,
        override val deletions: Int,
        val kind: String,
    ) : TurnFileTreeNode
}

private class MutableDirBuilder(
    val name: String,
    val path: String,
) {
    var additions: Int = 0
    var deletions: Int = 0
    val dirs = LinkedHashMap<String, MutableDirBuilder>()
    val files = ArrayList<TurnFileTreeNode.File>()
}

private fun compactSingleChildDirectory(node: TurnFileTreeNode.Directory): TurnFileTreeNode.Directory {
    var cur = node
    while (cur.children.size == 1 && cur.children[0] is TurnFileTreeNode.Directory) {
        val onlyChild = cur.children[0] as TurnFileTreeNode.Directory
        cur = TurnFileTreeNode.Directory(
            name = "${cur.name}/${onlyChild.name}",
            path = onlyChild.path,
            additions = onlyChild.additions,
            deletions = onlyChild.deletions,
            children = onlyChild.children,
        )
    }
    return cur
}

private fun buildNodesFrom(dir: MutableDirBuilder): List<TurnFileTreeNode> {
    val subDirs = dir.dirs.values
        .sortedBy { it.name.lowercase() }
        .map { sub ->
            compactSingleChildDirectory(
                TurnFileTreeNode.Directory(
                    name = sub.name,
                    path = sub.path,
                    additions = sub.additions,
                    deletions = sub.deletions,
                    children = buildNodesFrom(sub),
                ),
            )
        }
    val fileNodes = dir.files.sortedBy { it.name.lowercase() }
    return subDirs + fileNodes
}

/**
 * 构建可折叠压缩目录树（单子目录自动合并为 `a/b/c`，并汇总各级增删行数）。
 */
internal fun buildTurnChangedFileTree(files: List<TurnChangedFile>): List<TurnFileTreeNode> {
    val root = MutableDirBuilder(name = "", path = "")
    for (file in files) {
        val segments = file.relativePath.replace('\\', '/').split('/').filter { it.isNotEmpty() }
        if (segments.isEmpty()) continue
        val filePath = segments.joinToString("/")
        val fileName = segments.last()
        val ancestors = mutableListOf(root)
        var cur = root
        for (seg in segments.dropLast(1)) {
            val nextPath = if (cur.path.isEmpty()) seg else "${cur.path}/$seg"
            val next = cur.dirs.getOrPut(seg) { MutableDirBuilder(seg, nextPath) }
            cur = next
            ancestors.add(cur)
        }
        cur.files.add(
            TurnFileTreeNode.File(
                name = fileName,
                path = filePath,
                additions = file.additions,
                deletions = file.deletions,
                kind = file.kind,
            ),
        )
        if (file.additions > 0 || file.deletions > 0) {
            for (anc in ancestors) {
                anc.additions += file.additions
                anc.deletions += file.deletions
            }
        }
    }
    return buildNodesFrom(root)
}

private data class FlattenedTreeRow(
    val node: TurnFileTreeNode,
    val depth: Int,
)

private fun flattenTreeRows(
    nodes: List<TurnFileTreeNode>,
    overrides: Map<String, Boolean>,
    allExpanded: Boolean,
    depth: Int = 0,
    out: MutableList<FlattenedTreeRow> = mutableListOf(),
): List<FlattenedTreeRow> {
    for (node in nodes) {
        out.add(FlattenedTreeRow(node, depth))
        if (node is TurnFileTreeNode.Directory) {
            val isOpen = overrides[node.path] ?: allExpanded
            if (isOpen) {
                flattenTreeRows(node.children, overrides, allExpanded, depth + 1, out)
            }
        }
    }
    return out
}

private val EDIT_RESULT_DIFF_STAT_RE = Regex("""\(\+(\d+)\s*/\s*-(\d+)\s*lines?\)""", RegexOption.IGNORE_CASE)
private val JSON_CONTENT_FIELD_RE = Regex(""""(?:Content|content|new_string|Replacement)"\s*:\s*"((?:[^"\\]|\\.)*)"""")
private val JSON_TARGET_FIELD_RE = Regex(""""(?:Target|old_string)"\s*:\s*"((?:[^"\\]|\\.)*)"""")

private fun countEscapedJsonLines(rawEscaped: String): Int {
    if (rawEscaped.isEmpty()) return 0
    var lines = 1
    var i = 0
    while (i < rawEscaped.length) {
        val ch = rawEscaped[i]
        if (ch == '\\' && i + 1 < rawEscaped.length) {
            if (rawEscaped[i + 1] == 'n') lines++
            i += 2
        } else {
            if (ch == '\n') lines++
            i++
        }
    }
    return lines
}

/**
 * 从工具结果或参数提取增删行数：
 * 1) 优先读取标准 `(+N/-M lines)`；
 * 2) 其次统计 unified diff (`@@ ... @@` 后的 `+`/`-` 行)；
 * 3) 最后对 `write_file` / `edit_file` 从 `argsJson` 的 `Content` / `Target` / `Replacement` 做保守行数估算。
 */
internal fun extractToolDiffStats(
    resultText: String?,
    argsJson: String? = null,
    isNewFile: Boolean = false,
): Pair<Int, Int> {
    if (!resultText.isNullOrBlank()) {
        val m = EDIT_RESULT_DIFF_STAT_RE.find(resultText)
        if (m != null) {
            val add = m.groupValues[1].toIntOrNull() ?: 0
            val del = m.groupValues[2].toIntOrNull() ?: 0
            if (add > 0 || del > 0) return add to del
        }
        if (resultText.contains("@@ ") || resultText.contains("\n+++ ")) {
            var adds = 0
            var dels = 0
            for (line in resultText.lineSequence()) {
                when {
                    line.startsWith("+") && !line.startsWith("+++") -> adds++
                    line.startsWith("-") && !line.startsWith("---") -> dels++
                }
            }
            if (adds > 0 || dels > 0) return adds to dels
        }
    }
    if (!argsJson.isNullOrBlank()) {
        val contentMatches = JSON_CONTENT_FIELD_RE.findAll(argsJson).toList()
        if (contentMatches.isNotEmpty()) {
            val addedLines = contentMatches.sumOf { countEscapedJsonLines(it.groupValues[1]) }
            val deletedLines = if (isNewFile) {
                0
            } else {
                JSON_TARGET_FIELD_RE.findAll(argsJson).sumOf { countEscapedJsonLines(it.groupValues[1]) }
            }
            if (addedLines > 0 || deletedLines > 0) {
                return addedLines to deletedLines
            }
        }
    }
    return 0 to 0
}

/**
 * t3code 风格无边框极浅底改动文件树卡片：
 * 顶行展示 `N 个改动文件  +48 -12` + 目录折叠/快照/Diff 轻操作；主体为可折叠目录树，点击文件直达预览。
 */
@Composable
internal fun ChangedFilesTreeCard(
    files: List<TurnChangedFile>,
    onOpenFile: (HostFileLinkTarget) -> Unit,
    onOpenGitDiff: (() -> Unit)? = null,
    onOpenCheckpoints: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    if (files.isEmpty()) return
    val palette = LocalKeyCodePalette.current
    val dark = palette.canvas.luminance() < 0.18f
    val haptic = LocalHapticFeedback.current
    val mono = LocalCodeFontFamily.current

    val treeNodes = remember(files) { buildTurnChangedFileTree(files) }
    val hasDirs = remember(treeNodes) { treeNodes.any { it is TurnFileTreeNode.Directory } }
    val totalAdditions = remember(files) { files.sumOf { it.additions } }
    val totalDeletions = remember(files) { files.sumOf { it.deletions } }

    var allDirsExpanded by remember(files) { mutableStateOf(files.size <= 8) }
    val dirOverrides = remember(files, allDirsExpanded) { mutableStateMapOf<String, Boolean>() }
    val rows = remember(treeNodes, dirOverrides.toMap(), allDirsExpanded) {
        flattenTreeRows(treeNodes, dirOverrides, allDirsExpanded)
    }

    val activePack = dev.keycode.app.ui.theme.LocalActiveThemePack.current
    val dslAi = activePack?.layoutDsl?.chat?.aiBlock
    val isBento = activePack?.layoutTokens?.useBentoStudio == true
    val isHardBezel = isBento ||
        dslAi?.surface == dev.keycode.app.ui.theme.DslSurfaceKind.HARD_BEZEL ||
        dslAi?.surface == dev.keycode.app.ui.theme.DslSurfaceKind.DOUBLE_BEZEL
    val hasThemedSurface = activePack != null
    val cardCorner = (dslAi?.cornerDp ?: if (isBento) 12 else 12).dp
    val cardShape = RoundedCornerShape(cardCorner)
    val cardBg = when {
        isHardBezel -> palette.card
        hasThemedSurface -> palette.card.copy(alpha = if (dark) 0.86f else 0.94f)
        dark -> palette.cardAlt.copy(alpha = 0.42f)
        else -> palette.cardAlt.copy(alpha = 0.62f)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 4.dp)
            .clip(cardShape)
            .background(cardBg)
            .then(
                if (isHardBezel) {
                    Modifier.border(1.dp, palette.border, cardShape)
                } else if (hasThemedSurface && dslAi?.surface != dev.keycode.app.ui.theme.DslSurfaceKind.SOFT_TINT) {
                    Modifier.border(0.65.dp, palette.separator.copy(alpha = 0.45f), cardShape)
                } else {
                    Modifier
                },
            )
            .animateContentSize(animationSpec = MotionTokens.ExpandSpring)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        // 顶行：改动文件总数 + +N/-M 增删统计 + 轻图标动作
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 2.dp, vertical = 1.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                modifier = Modifier.weight(1f),
            ) {
                Text(
                    text = "${files.size} 个改动文件",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                    color = palette.foreground,
                    maxLines = 1,
                )
                if (totalAdditions > 0 || totalDeletions > 0) {
                    InlineDiffStat(
                        additions = totalAdditions,
                        deletions = totalDeletions,
                        fontSizeSp = 11f,
                    )
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                if (hasDirs) {
                    val treeScheduler = LocalMotionScheduler.current
                    Box(
                        modifier = Modifier
                            .size(26.dp)
                            .springPress(0.92f)
                            .clip(RoundedCornerShape(7.dp))
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                treeScheduler.pulseAutoAnimation(MotionPriority.INTERACTIVE, 260_000_000L)
                                allDirsExpanded = !allDirsExpanded
                                dirOverrides.clear()
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = if (allDirsExpanded) Icons.Rounded.UnfoldLess else Icons.Rounded.UnfoldMore,
                            contentDescription = if (allDirsExpanded) "折叠全部目录" else "展开全部目录",
                            tint = palette.mutedText,
                            modifier = Modifier.size(15.dp),
                        )
                    }
                }
                if (onOpenCheckpoints != null) {
                    Row(
                        modifier = Modifier
                            .springPress(0.95f)
                            .clip(RoundedCornerShape(7.dp))
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onOpenCheckpoints()
                            }
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        KcIcon(
                            resId = R.drawable.ic_t3_snapshot,
                            contentDescription = "查看快照",
                            tint = palette.mutedText,
                            size = 13.dp,
                        )
                        Text(
                            text = "快照",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                            color = palette.mutedText,
                        )
                    }
                }
                if (onOpenGitDiff != null) {
                    Row(
                        modifier = Modifier
                            .springPress(0.95f)
                            .clip(RoundedCornerShape(7.dp))
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onOpenGitDiff()
                            }
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        KcIcon(
                            resId = R.drawable.ic_t3_diff,
                            contentDescription = "查看 Diff",
                            tint = palette.mutedText,
                            size = 13.dp,
                        )
                        Text(
                            text = "Diff",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                            ),
                            color = palette.secondaryText,
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(2.dp))

        // 树形文件/目录行
        rows.forEach { (node, depth) ->
            val indentStart = (2 + depth * 13).dp
            when (node) {
                is TurnFileTreeNode.Directory -> {
                    val isOpen = dirOverrides[node.path] ?: allDirsExpanded
                    val dirScheduler = LocalMotionScheduler.current
                    val rotState = animateFloatAsState(
                        targetValue = if (isOpen) 90f else 0f,
                        animationSpec = MotionTokens.MicroSpring,
                        label = "dir-chev-${node.path}",
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(7.dp))
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                dirScheduler.pulseAutoAnimation(MotionPriority.INTERACTIVE, 240_000_000L)
                                dirOverrides[node.path] = !isOpen
                            }
                            .padding(start = indentStart, end = 4.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ChevronRight,
                            contentDescription = null,
                            tint = palette.mutedText.copy(alpha = 0.72f),
                            modifier = Modifier
                                .size(13.dp)
                                .graphicsLayer { rotationZ = rotState.value },
                        )
                        KcIcon(
                            resId = if (isOpen) R.drawable.ic_t3_folder_open else R.drawable.ic_t3_folder,
                            size = 13.5.dp,
                            tint = palette.mutedText.copy(alpha = 0.80f),
                        )
                        Text(
                            text = node.name,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 11.sp,
                                fontFamily = mono,
                            ),
                            color = palette.mutedText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (node.additions > 0 || node.deletions > 0) {
                            InlineDiffStat(
                                additions = node.additions,
                                deletions = node.deletions,
                                fontSizeSp = 10.5f,
                            )
                        }
                    }
                }
                is TurnFileTreeNode.File -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(7.dp))
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onOpenFile(HostFileLinkTarget(node.path))
                            }
                            .padding(start = indentStart, end = 4.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        if (hasDirs || depth > 0) {
                            Spacer(Modifier.width(13.dp))
                        }
                        KcIcon(
                            resId = R.drawable.ic_tree_file_edit,
                            size = 13.dp,
                            tint = if (node.kind == "NEW") palette.success.copy(alpha = 0.85f) else palette.mutedText.copy(alpha = 0.80f),
                        )
                        Text(
                            text = node.name,
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontSize = 11.5.sp,
                                fontFamily = mono,
                            ),
                            color = palette.foreground.copy(alpha = 0.88f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (node.kind == "NEW") {
                            Text(
                                text = "新建",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 9.5.sp,
                                    fontWeight = FontWeight.Medium,
                                ),
                                color = palette.success.copy(alpha = 0.88f),
                            )
                        }
                        if (node.additions > 0 || node.deletions > 0) {
                            InlineDiffStat(
                                additions = node.additions,
                                deletions = node.deletions,
                                fontSizeSp = 10.5f,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun InlineDiffStat(
    additions: Int,
    deletions: Int,
    fontSizeSp: Float,
) {
    val palette = LocalKeyCodePalette.current
    val mono = LocalCodeFontFamily.current
    Row(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (additions > 0) {
            Text(
                text = "+$additions",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = fontSizeSp.sp,
                    fontFamily = mono,
                    fontWeight = FontWeight.Medium,
                ),
                color = palette.success,
            )
        }
        if (deletions > 0) {
            Text(
                text = "-$deletions",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = fontSizeSp.sp,
                    fontFamily = mono,
                    fontWeight = FontWeight.Medium,
                ),
                color = palette.danger,
            )
        }
    }
}

// ══════════════════════════════════════════════════════════════════════════════
// 2. 长方案折叠卡（对齐 t3code ProposedPlanCard.tsx）
// ══════════════════════════════════════════════════════════════════════════════

internal data class ProposedPlanMatch(
    val title: String,
    val planMarkdown: String,
    val lineCount: Int,
    val canCollapse: Boolean,
    val leadingMarkdown: String = "",
    val trailingMarkdown: String = "",
)

private val PROPOSED_PLAN_TAG_RE = Regex(
    """<proposed_plan>\s*([\s\S]*?)\s*</proposed_plan>""",
    RegexOption.IGNORE_CASE,
)

private val PLAN_TITLE_KEYWORDS = listOf(
    "实施计划",
    "实施方案",
    "改造方案",
    "执行计划",
    "重构方案",
    "设计方案",
    "开发计划",
    "架构方案",
    "implementation plan",
    "proposed plan",
    "execution plan",
    "refactor plan",
)

private fun extractPlanHeadingTitle(planMarkdown: String): String {
    val firstHeading = planMarkdown
        .lineSequence()
        .map { it.trim() }
        .firstOrNull { it.startsWith("#") }
        ?.replace(Regex("^#+\\s*"), "")
        ?.trim()
    if (!firstHeading.isNullOrBlank()) return firstHeading
    val firstLine = planMarkdown
        .lineSequence()
        .map { it.trim() }
        .firstOrNull { it.isNotEmpty() }
        ?.replace(Regex("^[>*\\-`]+\\s*"), "")
        ?.take(36)
        ?.trim()
    return firstLine?.takeIf { it.isNotEmpty() } ?: "实施方案"
}

/**
 * 识别回复中的长实现方案：
 * 1) 显式 `<proposed_plan>...</proposed_plan>` 标签（Codex / Claude / AGY 规划模式）；
 * 2) 长篇结构化计划（>=22 行或 >=900 字，标题明确含“方案/计划/Plan”，且包含 >=3 项步骤或子标题）。
 */
internal fun detectProposedPlan(markdown: String): ProposedPlanMatch? {
    val trimmed = markdown.trim()
    if (trimmed.isEmpty()) return null

    // 1. 显式 <proposed_plan> 标签
    val tagMatch = PROPOSED_PLAN_TAG_RE.find(trimmed)
    if (tagMatch != null) {
        val inner = tagMatch.groupValues[1].trim()
        if (inner.isNotEmpty()) {
            val lineCount = inner.lines().size
            val leading = trimmed.substring(0, tagMatch.range.first).trim()
            val trailing = trimmed.substring(tagMatch.range.last + 1).trim()
            return ProposedPlanMatch(
                title = extractPlanHeadingTitle(inner),
                planMarkdown = inner,
                lineCount = lineCount,
                canCollapse = lineCount > 14 || inner.length > 700,
                leadingMarkdown = leading,
                trailingMarkdown = trailing,
            )
        }
    }

    // 2. 长篇结构化方案启发式（严格防误判：必须同时满足长度、首屏规划标题关键词、多步骤结构）
    val lines = trimmed.lines()
    val lineCount = lines.size
    if (lineCount < 22 && trimmed.length < 900) return null

    val topHeaderSlice = lines.take(4).joinToString("\n").lowercase()
    val hasPlanKeyword = PLAN_TITLE_KEYWORDS.any { topHeaderSlice.contains(it) }
    if (!hasPlanKeyword) return null

    val structureCount = lines.count { line ->
        val t = line.trimStart()
        t.startsWith("## ") ||
            t.startsWith("### ") ||
            t.startsWith("- [ ] ") ||
            t.startsWith("- [x] ") ||
            Regex("^\\d+\\.\\s+").containsMatchIn(t)
    }
    if (structureCount < 3) return null

    return ProposedPlanMatch(
        title = extractPlanHeadingTitle(trimmed),
        planMarkdown = trimmed,
        lineCount = lineCount,
        canCollapse = true,
    )
}

/** 截取前 [maxLines] 行作为折叠预览，避免在未闭合代码块中间截断。 */
internal fun buildCollapsedPlanPreview(planMarkdown: String, maxLines: Int = 10): String {
    val lines = planMarkdown.lines()
    if (lines.size <= maxLines) return planMarkdown
    val taken = lines.take(maxLines).toMutableList()
    val fenceCount = taken.count { it.trimStart().startsWith("```") }
    if (fenceCount % 2 == 1) {
        taken.add("```")
    }
    return taken.joinToString("\n")
}

/**
 * t3code 风格长方案折叠卡：
 * 默认折叠为前 10 行预览 + 底部渐变渐隐，提供「展开完整方案 / 收起方案」与「···」复制/填入执行入口。
 */
@Composable
internal fun ProposedPlanCard(
    plan: ProposedPlanMatch,
    wrapCode: Boolean,
    fontSize: TextUnit,
    onRunCode: ((String, String) -> Unit)? = null,
    onInsertToInput: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    val dark = palette.canvas.luminance() < 0.18f
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current

    var expanded by remember(plan.planMarkdown) { mutableStateOf(!plan.canCollapse) }
    var showMenu by remember(plan.planMarkdown) { mutableStateOf(false) }

    val previewMarkdown = remember(plan.planMarkdown) {
        buildCollapsedPlanPreview(plan.planMarkdown, maxLines = 10)
    }
    val activePack = dev.keycode.app.ui.theme.LocalActiveThemePack.current
    val dslAi = activePack?.layoutDsl?.chat?.aiBlock
    val isBento = activePack?.layoutTokens?.useBentoStudio == true
    val isHardBezel = isBento ||
        dslAi?.surface == dev.keycode.app.ui.theme.DslSurfaceKind.HARD_BEZEL ||
        dslAi?.surface == dev.keycode.app.ui.theme.DslSurfaceKind.DOUBLE_BEZEL
    val isSoftTint = dslAi?.surface == dev.keycode.app.ui.theme.DslSurfaceKind.SOFT_TINT
    val cardCorner = (dslAi?.cornerDp ?: if (isBento) 12 else 16).dp
    val cardShape = RoundedCornerShape(cardCorner)
    val cardBg = when {
        isHardBezel -> palette.card
        activePack != null -> palette.card.copy(alpha = if (dark) 0.90f else 0.96f)
        dark -> palette.card.copy(alpha = 0.78f)
        else -> palette.card.copy(alpha = 0.94f)
    }
    val cardBorder = when {
        isHardBezel -> palette.border
        isSoftTint -> Color.Transparent
        else -> palette.separator.copy(alpha = if (dark) 0.50f else 0.62f)
    }
    val isCollapsed = plan.canCollapse && !expanded

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (plan.leadingMarkdown.isNotBlank()) {
            MarkdownView(
                text = plan.leadingMarkdown,
                wrapCode = wrapCode,
                fontSize = fontSize,
                onRunCode = onRunCode,
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(cardShape)
                .background(cardBg)
                .then(
                    if (cardBorder != Color.Transparent) {
                        Modifier.border(if (isHardBezel) 1.dp else 0.75.dp, cardBorder, cardShape)
                    } else {
                        Modifier
                    },
                )
                .animateContentSize(animationSpec = MotionTokens.ExpandSpring)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // 卡片顶栏：中性「方案」徽章 + 标题 + 行数 + ··· 菜单
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(palette.cardAlt)
                        .padding(horizontal = 6.dp, vertical = 2.5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    KcIcon(
                        resId = R.drawable.ic_t3_plan,
                        size = 12.dp,
                        tint = palette.accent,
                    )
                    Text(
                        text = "方案",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Medium,
                        ),
                        color = palette.secondaryText,
                    )
                }
                Text(
                    text = plan.title,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = palette.foreground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "${plan.lineCount} 行",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 10.5.sp,
                        fontFamily = LocalCodeFontFamily.current,
                    ),
                    color = palette.mutedText,
                )
                Box {
                    Box(
                        modifier = Modifier
                            .size(26.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .border(0.65.dp, cardBorder, RoundedCornerShape(8.dp))
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                showMenu = true
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MoreHoriz,
                            contentDescription = "方案操作",
                            tint = palette.mutedText,
                            modifier = Modifier.size(15.dp),
                        )
                    }
                    DropdownMenu(
                        expanded = showMenu,
                        onDismissRequest = { showMenu = false },
                    ) {
                        DropdownMenuItem(
                            text = { Text("复制方案 Markdown", style = MaterialTheme.typography.bodySmall) },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.ContentCopy,
                                    contentDescription = null,
                                    modifier = Modifier.size(15.dp),
                                )
                            },
                            onClick = {
                                showMenu = false
                                copyPlainTextToClipboard(
                                    context,
                                    plan.planMarkdown,
                                    label = "Proposed plan",
                                    toastMessage = "已复制方案 Markdown",
                                )
                            },
                        )
                        if (onInsertToInput != null) {
                            DropdownMenuItem(
                                text = { Text("按此方案开始执行", style = MaterialTheme.typography.bodySmall) },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Rounded.PlayArrow,
                                        contentDescription = null,
                                        modifier = Modifier.size(15.dp),
                                    )
                                },
                                onClick = {
                                    showMenu = false
                                    onInsertToInput("按上面的「${plan.title}」开始执行。")
                                },
                            )
                        }
                    }
                }
            }

            // 内容预览区（折叠时底部柔和渐隐，展开/收起绘制期渐隐过渡）
            val planScheduler = LocalMotionScheduler.current
            val veilAlphaState = animateFloatAsState(
                targetValue = if (isCollapsed) 1f else 0f,
                animationSpec = MotionTokens.FadeTween,
                label = "plan-collapse-veil",
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (isCollapsed) Modifier.heightIn(max = 220.dp) else Modifier),
            ) {
                MarkdownView(
                    text = if (isCollapsed) previewMarkdown else plan.planMarkdown,
                    wrapCode = wrapCode,
                    fontSize = (fontSize.value - 0.5f).coerceAtLeast(13f).sp,
                    onRunCode = onRunCode,
                )
                if (plan.canCollapse) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .height(52.dp)
                            .graphicsLayer { alpha = veilAlphaState.value }
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(Color.Transparent, cardBg.copy(alpha = 0.96f)),
                                ),
                            ),
                    )
                }
            }

            // 居中展开/收起按钮（对齐 t3code Expand plan / Collapse plan）
            if (plan.canCollapse) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .springPress(0.95f)
                            .clip(CircleShape)
                            .border(0.75.dp, cardBorder, CircleShape)
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                planScheduler.pulseAutoAnimation(MotionPriority.INTERACTIVE, 280_000_000L)
                                expanded = !expanded
                            }
                            .padding(horizontal = 14.dp, vertical = 5.dp),
                    ) {
                        AnimatedContent(
                            targetState = expanded,
                            transitionSpec = {
                                fadeIn(MotionTokens.FadeTween) togetherWith fadeOut(MotionTokens.ExitFadeTween)
                            },
                            label = "plan-toggle-label",
                        ) { isExp ->
                            Text(
                                text = if (isExp) "收起方案" else "展开完整方案",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Medium,
                                ),
                                color = palette.secondaryText,
                            )
                        }
                    }
                }
            }
        }

        if (plan.trailingMarkdown.isNotBlank()) {
            MarkdownView(
                text = plan.trailingMarkdown,
                wrapCode = wrapCode,
                fontSize = fontSize,
                onRunCode = onRunCode,
            )
        }
    }
}
