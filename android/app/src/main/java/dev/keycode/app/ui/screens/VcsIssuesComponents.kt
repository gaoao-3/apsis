package dev.keycode.app.ui.screens

import android.content.Intent
import android.net.Uri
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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import dev.keycode.app.data.IssueCommentItem
import dev.keycode.app.data.IssueDetailResponse
import dev.keycode.app.data.IssueInboxItem
import dev.keycode.app.data.IssueInboxResponse
import dev.keycode.app.ui.components.MarkdownView
import dev.keycode.app.ui.components.ProjectAvatarBadge
import dev.keycode.app.ui.components.formatRelativeShort
import dev.keycode.app.ui.theme.LocalCodeFontFamily
import dev.keycode.app.ui.theme.LocalKeyCodePalette

internal fun formatVcsProviderLabel(provider: String?): String = when (provider?.trim()?.lowercase()) {
    "gitlab" -> "GitLab"
    "forgejo", "gitea" -> "Forgejo"
    "github", null, "" -> "GitHub"
    else -> provider.trim().replaceFirstChar { it.uppercase() }
}

internal fun formatPrRefNumber(provider: String?, number: Int): String =
    if (provider.equals("gitlab", ignoreCase = true)) "!$number" else "#$number"

/**
 * Wave P10-3：清洗 GitHub / GitLab / Forgejo 富 HTML 评论（如 CodeRabbit、Copilot、Bot 报告）
 * 使其在原生 MarkdownView 中清晰可读，同时严格保护围栏代码块（```）与行内代码（`）原样不变。
 */
internal fun sanitizeVcsMarkdownForDisplay(raw: String): String {
    if (raw.isBlank()) return raw
    val fencedRegex = Regex("```[\\s\\S]*?```")
    val out = StringBuilder(raw.length)
    var last = 0
    for (match in fencedRegex.findAll(raw)) {
        if (match.range.first > last) {
            out.append(sanitizeVcsMarkdownSegment(raw.substring(last, match.range.first)))
        }
        out.append(match.value)
        last = match.range.last + 1
    }
    if (last < raw.length) {
        out.append(sanitizeVcsMarkdownSegment(raw.substring(last)))
    }
    return out.toString()
        .replace(Regex("[ \\t]+\n"), "\n")
        .replace(Regex("\n{3,}"), "\n\n")
        .trim()
}

private fun sanitizeVcsMarkdownSegment(segment: String): String {
    // Protect inline code spans (`...`) before cleaning HTML tags
    val inlineCodes = ArrayList<String>()
    var text = Regex("`[^`\\n]+`").replace(segment) { m ->
        val idx = inlineCodes.size
        inlineCodes.add(m.value)
        "\u0000CODE_${idx}\u0000"
    }

    // 1. Strip HTML comments
    text = Regex("<!--[\\s\\S]*?-->").replace(text, "")
    // 2. Strip <picture>...</picture> (dark/light SVG badge wrappers) & <source ...>
    text = Regex("<picture\\b[^>]*>[\\s\\S]*?</picture>", RegexOption.IGNORE_CASE).replace(text, "")
    text = Regex("<source\\b[^>]*/?>", RegexOption.IGNORE_CASE).replace(text, "")
    // 3. Convert <a href="URL">inner</a> -> [label](URL) or drop icon-only badge links
    text = Regex(
        "<a\\b[^>]*href=[\"']([^\"']+)[\"'][^>]*>([\\s\\S]*?)</a>",
        RegexOption.IGNORE_CASE,
    ).replace(text) { m ->
        val url = decodeBasicHtmlEntities(m.groupValues[1]).trim()
        val label = decodeBasicHtmlEntities(
            Regex("<[^>]+>").replace(m.groupValues[2], " "),
        ).replace(Regex("\\s+"), " ").trim()
        if (label.isEmpty()) "" else "[$label]($url)"
    }
    // 4. Clean <img ...>: drop decorative/badge images, keep meaningful alt text if present
    text = Regex("<img\\b[^>]*/?>", RegexOption.IGNORE_CASE).replace(text) { m ->
        val tag = m.value
        val alt = Regex("alt=[\"']([^\"']*)[\"']", RegexOption.IGNORE_CASE)
            .find(tag)?.groupValues?.getOrNull(1)?.trim().orEmpty()
        val lower = tag.lowercase()
        val isBadge = lower.contains("badge") || lower.contains("icon") || lower.contains("button") ||
            lower.contains("shields.io") || lower.contains("width=\"16\"") || lower.contains("width=\"18\"")
        if (alt.isEmpty() || isBadge) "" else "[$alt]"
    }
    // 5. Convert <summary>...</summary> into readable blockquote headings
    text = Regex("<summary\\b[^>]*>([\\s\\S]*?)</summary>", RegexOption.IGNORE_CASE).replace(text) { m ->
        val title = decodeBasicHtmlEntities(
            Regex("<[^>]+>").replace(m.groupValues[1], " "),
        ).replace(Regex("\\s+"), " ").trim()
        if (title.isEmpty()) "\n" else "\n\n> **▾ $title**\n\n"
    }
    // 6. Headings, line breaks, lists, inline formatting
    text = Regex("<h[1-6]\\b[^>]*>([\\s\\S]*?)</h[1-6]>", RegexOption.IGNORE_CASE).replace(text) { m ->
        val heading = Regex("<[^>]+>").replace(m.groupValues[1], "").trim()
        if (heading.isEmpty()) "\n" else "\n\n### $heading\n\n"
    }
    text = Regex("<br\\s*/?>", RegexOption.IGNORE_CASE).replace(text, "\n")
    text = Regex("<hr\\s*/?>", RegexOption.IGNORE_CASE).replace(text, "\n---\n")
    text = Regex("<li\\b[^>]*>", RegexOption.IGNORE_CASE).replace(text, "\n- ")
    text = Regex("</?(?:strong|b)\\b[^>]*>", RegexOption.IGNORE_CASE).replace(text, "**")
    text = Regex("</?(?:em|i)\\b[^>]*>", RegexOption.IGNORE_CASE).replace(text, "*")
    text = Regex("</?code\\b[^>]*>", RegexOption.IGNORE_CASE).replace(text, "`")
    text = Regex("</(?:p|div|dd|dt|details|blockquote|tr)>", RegexOption.IGNORE_CASE).replace(text, "\n")
    // 7. Strip remaining structural HTML wrapper tags
    text = Regex(
        "</?(?:details|dl|dt|dd|ul|ol|li|div|p|span|sub|sup|kbd|blockquote|table|thead|tbody|tr|td|th|center|section|article|font)\\b[^>]*>",
        RegexOption.IGNORE_CASE,
    ).replace(text, "")

    text = decodeBasicHtmlEntities(text)

    // Restore inline code spans
    inlineCodes.forEachIndexed { idx, original ->
        text = text.replace("\u0000CODE_${idx}\u0000", original)
    }
    return text
}

private fun decodeBasicHtmlEntities(input: String): String =
    input
        .replace("&nbsp;", " ")
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&apos;", "'")

/**
 * Wave P7-2：将逗号/中文逗号/分号分隔的标签输入规范化为去重列表（最多 8 个）。
 */
internal fun parseIssueLabelsInput(raw: String): List<String> {
    if (raw.isBlank()) return emptyList()
    val seen = LinkedHashSet<String>()
    val result = ArrayList<String>()
    for (part in raw.split(',', '，', ';', '；')) {
        val trimmed = part.trim()
        if (trimmed.isEmpty()) continue
        val key = trimmed.lowercase()
        if (seen.add(key)) {
            result.add(trimmed)
            if (result.size >= 8) break
        }
    }
    return result
}

internal fun filterIssueInboxItems(
    issues: List<IssueInboxItem>,
    projectId: String?,
    providerFilter: String?,
    query: String,
): List<IssueInboxItem> {
    val q = query.trim().lowercase()
    return issues.filter { issue ->
        if (!projectId.isNullOrBlank() && issue.projectId != projectId) return@filter false
        if (!providerFilter.isNullOrBlank() && !issue.provider.equals(providerFilter, ignoreCase = true)) {
            return@filter false
        }
        if (q.isNotEmpty()) {
            val hay = buildString {
                append(issue.title).append(' ')
                append('#').append(issue.number).append(' ')
                append(issue.repo).append(' ')
                append(issue.projectName).append(' ')
                append(issue.author).append(' ')
                append(issue.provider).append(' ')
                append(issue.labels.joinToString(" ")).append(' ')
                append(issue.bodyPreview)
            }.lowercase()
            if (!hay.contains(q)) return@filter false
        }
        true
    }
}

internal fun buildIssueWorktreeBranchName(issueNumber: Int, title: String): String {
    val slug = Regex("[a-z0-9]+")
        .findAll(title.lowercase())
        .map { it.value }
        .take(3)
        .toList()
        .joinToString("-")
        .take(24)
        .trimEnd('-')
    return if (slug.isEmpty()) "fix/issue-$issueNumber" else "fix/issue-$issueNumber-$slug"
}

internal fun buildIssueAgentFixPrompt(detail: IssueDetailResponse): String = buildString {
    val providerLabel = formatVcsProviderLabel(detail.provider)
    append("请协助排查并修复来自 ")
    append(providerLabel)
    append(" 的 Issue（")
    append(detail.repo.nameWithOwner)
    append(" #")
    append(detail.issue.number)
    append("）：\n标题：")
    append(detail.issue.title)
    if (detail.issue.labels.isNotEmpty()) {
        append("\n标签：")
        append(detail.issue.labels.joinToString(", "))
    }
    if (detail.issue.url.isNotBlank()) {
        append("\n链接：")
        append(detail.issue.url)
    }
    if (detail.issue.body.isNotBlank()) {
        append("\n\n【Issue 正文】\n")
        append(detail.issue.body.trim().take(4000))
    }
    val recentComments = detail.comments.takeLast(5)
    if (recentComments.isNotEmpty()) {
        append("\n\n【最近讨论】\n")
        recentComments.forEach { c ->
            val author = c.author.ifBlank { "member" }
            append("- ")
            append(author)
            append(": ")
            append(c.body.trim().take(800))
            append('\n')
        }
    }
    append("\n请先定位根因，再完成修复并补充/运行相关测试验证改动。")
}.trim()

@Composable
internal fun VcsProviderChip(
    provider: String?,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    val dark = palette.canvas.luminance() < 0.18f
    val label = formatVcsProviderLabel(provider)
    val tint = when (provider?.trim()?.lowercase()) {
        "gitlab" -> if (dark) Color(0xFFFB923C) else Color(0xFFEA580C)
        "forgejo", "gitea" -> if (dark) Color(0xFF34D399) else Color(0xFF059669)
        else -> if (dark) Color(0xFFA5B4FC) else Color(0xFF4F46E5)
    }
    Text(
        text = label,
        style = MaterialTheme.typography.labelSmall.copy(
            fontSize = 9.5.sp,
            fontWeight = FontWeight.Bold,
        ),
        color = tint,
        maxLines = 1,
        modifier = modifier
            .clip(RoundedCornerShape(5.dp))
            .background(tint.copy(alpha = if (dark) 0.16f else 0.11f))
            .border(0.6.dp, tint.copy(alpha = 0.28f), RoundedCornerShape(5.dp))
            .padding(horizontal = 5.dp, vertical = 1.dp),
    )
}

@Composable
internal fun VcsIssuesListPane(
    inbox: IssueInboxResponse?,
    loading: Boolean,
    errorMsg: String?,
    selectedProjectId: String?,
    onSelectProjectId: (String?) -> Unit,
    selectedProvider: String?,
    onSelectProvider: (String?) -> Unit,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    onRetry: () -> Unit,
    onOpenIssue: (IssueInboxItem) -> Unit,
    onOpenCreateIssue: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    val dark = palette.canvas.luminance() < 0.18f
    val haptic = LocalHapticFeedback.current
    val emeraldTint = if (dark) Color(0xFF4ADE80) else Color(0xFF0F9D58)

    val filteredIssues = remember(inbox?.issues, selectedProjectId, selectedProvider, searchQuery) {
        filterIssueInboxItems(
            issues = inbox?.issues.orEmpty(),
            projectId = selectedProjectId,
            providerFilter = selectedProvider,
            query = searchQuery,
        )
    }
    val availableProviders = remember(inbox?.issues, inbox?.projects) {
        buildList {
            inbox?.projects.orEmpty().mapNotNull { it.provider?.lowercase()?.takeIf(String::isNotBlank) }.forEach { add(it) }
            inbox?.issues.orEmpty().map { it.provider.lowercase() }.forEach { add(it) }
        }.distinct()
    }

    Column(modifier = modifier.fillMaxSize()) {
        // Search bar + New Issue action
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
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
                    onValueChange = onSearchQueryChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodySmall.copy(color = palette.foreground),
                    cursorBrush = SolidColor(palette.accent),
                    modifier = Modifier.weight(1f),
                    decorationBox = { inner ->
                        if (searchQuery.isEmpty()) {
                            Text("搜索 Issue 标题、编号、标签或作者…", style = MaterialTheme.typography.bodySmall, color = palette.mutedText)
                        }
                        inner()
                    },
                )
                if (searchQuery.isNotEmpty()) {
                    Icon(
                        Icons.Rounded.Close,
                        contentDescription = "清空",
                        tint = palette.mutedText,
                        modifier = Modifier.size(16.dp).clickable { onSearchQueryChange("") },
                    )
                }
            }
            if (onOpenCreateIssue != null) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(palette.accentSoft)
                        .border(0.75.dp, palette.accent.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onOpenCreateIssue()
                        }
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = "新建 Issue", tint = palette.accent, modifier = Modifier.size(15.dp))
                    Text(
                        text = "新建",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = palette.accent,
                        maxLines = 1,
                    )
                }
            }
        }

        // Project filter row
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
                VcsCompactPill(
                    label = "全部项目",
                    accent = selectedProjectId == null,
                    onClick = { onSelectProjectId(null) },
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
                                onSelectProjectId(if (active) null else proj.projectId)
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
                            text = if (proj.issueCount > 0) "${proj.projectName} ${proj.issueCount}" else proj.projectName,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = if (active) FontWeight.Bold else FontWeight.Medium),
                            color = if (active) palette.accent else palette.secondaryText,
                            maxLines = 1,
                        )
                    }
                }
            }
        }

        // Multi-platform provider chips (only shown when >1 provider exists)
        if (availableProviders.size > 1) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                VcsCompactPill(
                    label = "全部平台",
                    accent = selectedProvider == null,
                    onClick = { onSelectProvider(null) },
                )
                availableProviders.forEach { p ->
                    VcsCompactPill(
                        label = formatVcsProviderLabel(p),
                        accent = selectedProvider.equals(p, ignoreCase = true),
                        onClick = { onSelectProvider(if (selectedProvider.equals(p, ignoreCase = true)) null else p) },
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
                        Text(errorMsg, color = palette.danger, style = MaterialTheme.typography.bodyMedium)
                        OutlinedButton(onClick = onRetry) { Text("重新加载") }
                    }
                }
            }
            filteredIssues.isEmpty() -> {
                Box(modifier = Modifier.weight(1f).fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "暂无匹配的 Issue",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.foreground,
                        )
                        val hint = inbox?.projects?.firstOrNull { !it.available && !it.reason.isNullOrBlank() }?.reason
                            ?: "已注册 GitHub / GitLab / Forgejo 仓库的 Issue 将自动汇聚于此。"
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
                    items(filteredIssues, key = { "${it.provider}:${it.repo}#${it.number}" }) { issue ->
                        IssueInboxCard(
                            issue = issue,
                            emeraldTint = emeraldTint,
                            onClick = { onOpenIssue(issue) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun IssueInboxCard(
    issue: IssueInboxItem,
    emeraldTint: Color,
    onClick: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val codeFont = LocalCodeFontFamily.current
    val isOpen = issue.state.equals("OPEN", ignoreCase = true)
    val stateColor = if (isOpen) emeraldTint else palette.mutedText
    val stateLabel = if (isOpen) "打开" else "已关闭"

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
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            ProjectAvatarBadge(
                name = issue.projectName,
                projectId = issue.projectId,
                hasFavicon = issue.hasFavicon,
                size = 18.dp,
            )
            VcsProviderChip(provider = issue.provider)
            Text(
                text = "${issue.repo} #${issue.number}",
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
            text = issue.title,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold, lineHeight = 20.sp),
            color = palette.foreground,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )

        val cleanPreview = remember(issue.bodyPreview) { sanitizeIssuePreviewText(issue.bodyPreview) }
        if (cleanPreview.isNotBlank()) {
            Text(
                text = cleanPreview,
                style = MaterialTheme.typography.bodySmall.copy(lineHeight = 17.sp),
                color = palette.mutedText,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }

        if (issue.labels.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                issue.labels.take(5).forEach { label ->
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Medium),
                        color = palette.accent,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(palette.accentSoft)
                            .padding(horizontal = 6.dp, vertical = 1.5.dp),
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (issue.author.isNotBlank()) {
                Text(
                    text = "@${issue.author}",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                    color = palette.secondaryText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (issue.commentsCount > 0) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ChatBubbleOutline,
                        contentDescription = null,
                        tint = palette.mutedText,
                        modifier = Modifier.size(12.dp),
                    )
                    Text(
                        text = "${issue.commentsCount}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = codeFont, fontSize = 10.5.sp),
                        color = palette.mutedText,
                    )
                }
            }
            Spacer(Modifier.weight(1f))
            if (issue.updatedAt.isNotBlank()) {
                Text(
                    text = formatRelativeShort(issue.updatedAt),
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                    color = palette.mutedText,
                )
            }
        }
    }
}

@Composable
internal fun VcsIssueDetailPane(
    activeIssue: IssueInboxItem,
    detailResp: IssueDetailResponse?,
    loading: Boolean,
    errorMsg: String?,
    postingComment: Boolean,
    sendingToAgent: Boolean,
    togglingState: Boolean = false,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onPostComment: (String, onCleared: () -> Unit) -> Unit,
    onHandOffToAgent: (IssueDetailResponse, useWorktree: Boolean, branchName: String) -> Unit,
    onToggleIssueState: ((targetState: String) -> Unit)? = null,
) {
    val palette = LocalKeyCodePalette.current
    val dark = palette.canvas.luminance() < 0.18f
    val haptic = LocalHapticFeedback.current
    val context = LocalContext.current
    val codeFont = LocalCodeFontFamily.current
    val emeraldTint = if (dark) Color(0xFF4ADE80) else Color(0xFF0F9D58)
    val coralTint = if (dark) Color(0xFFFB7185) else Color(0xFFE11D48)

    var commentDraft by remember(activeIssue.projectId, activeIssue.number) { mutableStateOf("") }
    var useWorktree by remember(activeIssue.projectId, activeIssue.number) { mutableStateOf(true) }
    var confirmCloseDialog by remember(activeIssue.projectId, activeIssue.number) { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize().imePadding()) {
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
                        onBack()
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回列表", tint = palette.foreground, modifier = Modifier.size(19.dp))
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "#${activeIssue.number} ${activeIssue.title}",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold, fontSize = 15.sp),
                    color = palette.foreground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    VcsProviderChip(provider = detailResp?.provider ?: activeIssue.provider)
                    Text(
                        text = activeIssue.repo,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = codeFont, fontSize = 11.sp),
                        color = palette.mutedText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            val openUrl = detailResp?.issue?.url?.ifBlank { activeIssue.url } ?: activeIssue.url
            if (openUrl.isNotBlank()) {
                IconButton(
                    onClick = {
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(openUrl)))
                        }
                    },
                ) {
                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = "浏览器打开", tint = palette.foreground, modifier = Modifier.size(19.dp))
                }
            }
        }

        when {
            loading -> {
                Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = palette.accent)
                }
            }
            errorMsg != null -> {
                Box(modifier = Modifier.weight(1f).fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(errorMsg, color = palette.danger, style = MaterialTheme.typography.bodyMedium)
                        OutlinedButton(onClick = onRetry) { Text("重试") }
                    }
                }
            }
            detailResp != null -> {
                val issue = detailResp.issue
                val isOpen = issue.state.equals("OPEN", ignoreCase = true)
                val stateColor = if (isOpen) emeraldTint else palette.mutedText
                val suggestedBranch = remember(issue.number, issue.title) {
                    buildIssueWorktreeBranchName(issue.number, issue.title)
                }

                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    // Metadata & Title Card
                    item(key = "issue-meta-card") {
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
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = if (isOpen) "打开" else "已关闭",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                                    color = stateColor,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(stateColor.copy(alpha = 0.14f))
                                        .padding(horizontal = 7.dp, vertical = 2.dp),
                                )
                                if (issue.author.isNotBlank()) {
                                    Text(
                                        text = "@${issue.author}",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = palette.secondaryText,
                                    )
                                }
                                Spacer(Modifier.weight(1f))
                                if (issue.updatedAt.isNotBlank()) {
                                    Text(
                                        text = "更新于 ${formatRelativeShort(issue.updatedAt)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = palette.mutedText,
                                    )
                                }
                                if (onToggleIssueState != null) {
                                    val actionTint = if (isOpen) coralTint else emeraldTint
                                    Text(
                                        text = when {
                                            togglingState -> "处理中…"
                                            isOpen -> "关闭 Issue"
                                            else -> "重新打开"
                                        },
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = 10.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                        ),
                                        color = actionTint,
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .background(actionTint.copy(alpha = if (dark) 0.14f else 0.10f))
                                            .border(0.7.dp, actionTint.copy(alpha = 0.4f), CircleShape)
                                            .clickable(enabled = !togglingState) {
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                if (isOpen) {
                                                    confirmCloseDialog = true
                                                } else {
                                                    onToggleIssueState("open")
                                                }
                                            }
                                            .padding(horizontal = 8.dp, vertical = 3.dp),
                                    )
                                }
                            }
                            if (confirmCloseDialog) {
                                AlertDialog(
                                    onDismissRequest = { confirmCloseDialog = false },
                                    title = { Text("关闭 Issue #${issue.number}") },
                                    text = {
                                        Text(
                                            text = "确认将「${issue.title}」在 ${formatVcsProviderLabel(detailResp.provider)} 上标记为已关闭？后续随时可以重新打开。",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = palette.secondaryText,
                                        )
                                    },
                                    confirmButton = {
                                        Button(
                                            onClick = {
                                                confirmCloseDialog = false
                                                onToggleIssueState?.invoke("closed")
                                            },
                                        ) { Text("确认关闭") }
                                    },
                                    dismissButton = {
                                        TextButton(onClick = { confirmCloseDialog = false }) { Text("取消") }
                                    },
                                )
                            }
                            Text(
                                text = issue.title,
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold, lineHeight = 22.sp),
                                color = palette.foreground,
                            )
                            if (issue.labels.isNotEmpty()) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    issue.labels.forEach { label ->
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                                            color = palette.accent,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(palette.accentSoft)
                                                .padding(horizontal = 7.dp, vertical = 2.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Issue Body Markdown Card
                    item(key = "issue-body-card") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(palette.card)
                                .border(0.75.dp, palette.hairline, RoundedCornerShape(16.dp))
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = "问题描述",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = palette.mutedText,
                            )
                            if (issue.body.isBlank()) {
                                Text(
                                    text = "（该 Issue 暂无正文描述）",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = palette.mutedText,
                                )
                            } else {
                                MarkdownView(
                                    text = sanitizeVcsMarkdownForDisplay(issue.body),
                                    fontSize = 14.sp,
                                    selectable = true,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }

                    // Comments Header
                    item(key = "issue-comments-header") {
                        Text(
                            text = "讨论与评论 (${detailResp.comments.size})",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = palette.secondaryText,
                            modifier = Modifier.padding(top = 4.dp, start = 2.dp),
                        )
                    }

                    if (detailResp.comments.isEmpty()) {
                        item(key = "issue-comments-empty") {
                            Text(
                                text = "暂无评论，可在下方直接回复到 ${formatVcsProviderLabel(detailResp.provider)}。",
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.mutedText,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                            )
                        }
                    } else {
                        items(detailResp.comments, key = { it.id.ifBlank { "${it.author}:${it.createdAt}" } }) { comment ->
                            IssueCommentCard(comment = comment)
                        }
                    }

                    // Inline Comment Composer
                    item(key = "issue-comment-composer") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(palette.card)
                                .border(0.75.dp, palette.hairline, RoundedCornerShape(16.dp))
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = "回复到 ${formatVcsProviderLabel(detailResp.provider)}",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = palette.secondaryText,
                            )
                            OutlinedTextField(
                                value = commentDraft,
                                onValueChange = { commentDraft = it },
                                placeholder = { Text("输入评论内容（支持 Markdown）…", style = MaterialTheme.typography.bodySmall) },
                                minLines = 2,
                                maxLines = 5,
                                enabled = !postingComment,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End,
                            ) {
                                Button(
                                    enabled = !postingComment && commentDraft.isNotBlank(),
                                    onClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onPostComment(commentDraft.trim()) {
                                            commentDraft = ""
                                        }
                                    },
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                                ) {
                                    if (postingComment) {
                                        CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(14.dp), color = palette.onAccent)
                                        Spacer(Modifier.width(6.dp))
                                        Text("发送中…", style = MaterialTheme.typography.labelMedium)
                                    } else {
                                        Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = null, modifier = Modifier.size(14.dp))
                                        Spacer(Modifier.width(5.dp))
                                        Text("发表评论", style = MaterialTheme.typography.labelMedium)
                                    }
                                }
                            }
                        }
                    }

                    item { Spacer(Modifier.height(10.dp)) }
                }

                // Bottom Action Bar: One-Tap Worktree Issue Handoff to Agent
                Surface(
                    color = palette.card,
                    tonalElevation = 0.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(0.75.dp, palette.hairline)
                        .navigationBarsPadding(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(if (useWorktree) palette.accentSoft else palette.well)
                                    .border(0.75.dp, if (useWorktree) palette.accent.copy(alpha = 0.55f) else palette.hairline, CircleShape)
                                    .clickable {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        useWorktree = !useWorktree
                                    }
                                    .padding(horizontal = 9.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.AccountTree,
                                    contentDescription = null,
                                    tint = if (useWorktree) palette.accent else palette.mutedText,
                                    modifier = Modifier.size(13.dp),
                                )
                                Text(
                                    text = if (useWorktree) "隔离 Worktree: 开启" else "隔离 Worktree: 关闭",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                                    color = if (useWorktree) palette.accent else palette.secondaryText,
                                )
                            }
                            if (useWorktree) {
                                Text(
                                    text = suggestedBranch,
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = codeFont, fontSize = 10.5.sp),
                                    color = palette.mutedText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(start = 8.dp),
                                )
                            }
                        }

                        Button(
                            enabled = !sendingToAgent,
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                onHandOffToAgent(detailResp, useWorktree, suggestedBranch)
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = palette.accent,
                                contentColor = palette.onAccent,
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(Icons.Rounded.AutoFixHigh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = if (sendingToAgent) "正在创建修复会话…" else "交给 Agent 修复此 Issue",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun IssueCommentCard(
    comment: IssueCommentItem,
) {
    val palette = LocalKeyCodePalette.current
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
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "@${comment.author.ifBlank { "member" }}",
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = palette.foreground,
            )
            if (comment.createdAt.isNotBlank()) {
                Text(
                    text = formatRelativeShort(comment.createdAt),
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.mutedText,
                )
            }
        }
        MarkdownView(
            text = sanitizeVcsMarkdownForDisplay(comment.body).ifBlank { "_（空评论）_" },
            fontSize = 13.5.sp,
            selectable = true,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun VcsCompactPill(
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

/** 清理 Issue 列表卡片摘要里的原始 Markdown 标题、任务复选框、反引号与链接噪声。 */
internal fun sanitizeIssuePreviewText(raw: String): String {
    if (raw.isBlank()) return ""
    return raw
        .replace(Regex("""```[\s\S]*?```"""), " ")
        .replace(Regex("""<!--[\s\S]*?-->"""), " ")
        .replace(Regex("""!\[[^\]]*]\([^)]*\)"""), " ")
        .replace(Regex("""\[([^\]]+)]\([^)]*\)"""), "$1")
        .replace(Regex("""(?m)^\s*#{1,6}\s+"""), "")
        .replace(Regex("""(?m)^\s*[-*+]\s+\[[ xX]]\s*"""), "")
        .replace(Regex("""(?m)^\s*[-*+>]\s+"""), "")
        .replace(Regex("""\s+#{1,6}\s+"""), " ")
        .replace(Regex("""\s+-\s+\[[ xX]]\s*"""), " ")
        .replace("`", "")
        .replace(Regex("""\*\*|__"""), "")
        .replace(Regex("""\s+"""), " ")
        .trim()
}
