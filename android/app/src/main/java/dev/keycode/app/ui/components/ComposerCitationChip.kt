package dev.keycode.app.ui.components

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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import dev.keycode.app.R
import dev.keycode.app.ui.theme.LocalKeyCodePalette

/**
 * 输入框待发引用片段芯片（对齐 t3code AssistantCitationChip）：
 * 选段引用不再倾倒大段 `> ...` 到编辑框，而是以紧凑芯片挂在输入框顶部，
 * 点击可查看全文或补充简短批注，发送时自动序列化为标准 Markdown 引用块。
 */
data class PendingCitation(
    val id: String,
    val excerpt: String,
    val comment: String = "",
)

data class ParsedUserCitation(
    val excerpt: String,
    val comment: String? = null,
)

data class ParsedUserMessageWithCitations(
    val citations: List<ParsedUserCitation>,
    val body: String,
)

private const val CITATION_COMMENT_PREFIX = "— 批注："

/** 提取适合芯片展示的单行简短摘要（去掉 Markdown 前缀符号并规整空白）。 */
internal fun formatCitationChipLabel(excerpt: String, maxChars: Int = 24): String {
    val firstLine = excerpt
        .lineSequence()
        .map { it.trim() }
        .firstOrNull { it.isNotEmpty() }
        .orEmpty()
    val cleaned = firstLine
        .replace(Regex("^[>#*`\\-\\s]+"), "")
        .replace(Regex("[*_`~]+"), "")
        .replace(Regex("\\s+"), " ")
        .trim()
        .ifEmpty { excerpt.trim().replace(Regex("[*_`~]+"), "").replace(Regex("\\s+"), " ") }
    if (cleaned.isEmpty()) return "引用片段"
    return if (cleaned.length > maxChars) {
        cleaned.take(maxChars - 1).trimEnd() + "…"
    } else {
        cleaned
    }
}

/**
 * 将输入框正文与顶部引用芯片合并为发送给模型的标准 Markdown 文本。
 * 后端无需额外协议改动，任意渠道（AGY / Claude / Codex / Pi）原生理解，且历史消息可无损反向解析。
 */
internal fun composeMessageWithCitations(
    body: String,
    citations: List<PendingCitation>,
): String {
    val cleanCitations = citations.mapNotNull { c ->
        val ex = c.excerpt.trim()
        if (ex.isEmpty()) null else c.copy(excerpt = ex, comment = c.comment.trim())
    }
    val cleanBody = body.trim()
    if (cleanCitations.isEmpty()) return cleanBody

    val quoteBlocks = cleanCitations.joinToString("\n\n") { cite ->
        buildString {
            cite.excerpt.lines().forEachIndexed { idx, line ->
                if (idx > 0) append('\n')
                append("> ").append(line.trimEnd())
            }
            if (cite.comment.isNotEmpty()) {
                append("\n> ").append(CITATION_COMMENT_PREFIX).append(cite.comment)
            }
        }
    }
    return if (cleanBody.isEmpty()) quoteBlocks else "$quoteBlocks\n\n$cleanBody"
}

/**
 * 从用户消息头部解析出一个或多个前置 Markdown 引用块（兼容旧版 `formatCitedFollowUp`），
 * 以便在用户气泡内以紧凑引用芯片呈现，避免长段引用把气泡拉得过高。
 */
internal fun parseLeadingUserCitations(rawText: String): ParsedUserMessageWithCitations {
    val normalized = rawText.replace("\r\n", "\n").trim()
    if (!normalized.startsWith(">")) {
        return ParsedUserMessageWithCitations(emptyList(), rawText)
    }
    val lines = normalized.lines()
    val citations = mutableListOf<ParsedUserCitation>()
    var i = 0
    while (i < lines.size) {
        val trimmed = lines[i].trimStart()
        if (trimmed.isEmpty()) {
            i++
            continue
        }
        if (!trimmed.startsWith(">")) break

        val blockLines = mutableListOf<String>()
        while (i < lines.size) {
            val cur = lines[i].trimStart()
            if (!cur.startsWith(">")) break
            val content = cur.removePrefix(">").let { if (it.startsWith(" ")) it.drop(1) else it }
            blockLines.add(content)
            i++
        }
        if (blockLines.isNotEmpty()) {
            var comment: String? = null
            if (blockLines.size >= 2 && blockLines.last().startsWith(CITATION_COMMENT_PREFIX)) {
                comment = blockLines.removeAt(blockLines.lastIndex)
                    .removePrefix(CITATION_COMMENT_PREFIX)
                    .trim()
                    .takeIf { it.isNotEmpty() }
            }
            val excerpt = blockLines.joinToString("\n").trim()
            if (excerpt.isNotEmpty()) {
                citations.add(ParsedUserCitation(excerpt = excerpt, comment = comment))
            }
        }
    }
    if (citations.isEmpty()) {
        return ParsedUserMessageWithCitations(emptyList(), rawText)
    }
    val remainingBody = lines.drop(i).joinToString("\n").trim()
    return ParsedUserMessageWithCitations(citations = citations, body = remainingBody)
}

/**
 * 输入框顶部紧凑引用芯片（t3code AssistantCitationChip 移动端形态）：
 * 点击可查看全文 / 编辑批注，点右侧 `×` 一键移除。
 */
@Composable
fun ComposerCitationChip(
    citation: PendingCitation,
    onRemove: () -> Unit,
    onUpdate: ((PendingCitation) -> Unit)? = null,
) {
    val palette = LocalKeyCodePalette.current
    val dark = palette.canvas.luminance() < 0.18f
    val haptic = LocalHapticFeedback.current
    var showEditorDialog by remember(citation.id) { mutableStateOf(false) }

    val label = remember(citation.excerpt) { formatCitationChipLabel(citation.excerpt) }
    val chipShape = RoundedCornerShape(9.dp)
    val chipBg = palette.foreground.copy(alpha = if (dark) 0.07f else 0.055f)
    val chipBorder = palette.separator.copy(alpha = if (dark) 0.45f else 0.55f)

    Row(
        modifier = Modifier
            .springPress(0.95f)
            .clip(chipShape)
            .background(chipBg)
            .border(0.65.dp, chipBorder, chipShape)
            .clickable {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                showEditorDialog = true
            }
            .padding(start = 7.dp, end = 5.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        KcIcon(
            resId = R.drawable.ic_t3_citation,
            contentDescription = "引用片段",
            tint = palette.accent.copy(alpha = 0.88f),
            size = 13.dp,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Medium,
            ),
            color = palette.foreground.copy(alpha = 0.88f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 172.dp),
        )
        if (citation.comment.isNotBlank()) {
            Box(
                modifier = Modifier
                    .size(5.dp)
                    .clip(CircleShape)
                    .background(palette.accent),
            )
        }
        Icon(
            imageVector = Icons.Rounded.Close,
            contentDescription = "移除引用",
            tint = palette.mutedText,
            modifier = Modifier
                .size(14.dp)
                .clip(CircleShape)
                .clickable {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onRemove()
                }
                .padding(1.dp),
        )
    }

    if (showEditorDialog) {
        CitationEditDialog(
            citation = citation,
            canEdit = onUpdate != null,
            onSave = { updated ->
                showEditorDialog = false
                onUpdate?.invoke(updated)
            },
            onRemove = {
                showEditorDialog = false
                onRemove()
            },
            onDismiss = { showEditorDialog = false },
        )
    }
}

/**
 * 用户气泡顶部紧凑引用芯片行（对齐 t3code UserMessageContextChips）：
 * 保持用户气泡克制清爽，点击任意引用芯片可弹出完整引用预览与复制。
 */
@Composable
fun UserBubbleCitationsRow(
    citations: List<ParsedUserCitation>,
    onBubbleTint: Color,
    isZenBubble: Boolean,
    modifier: Modifier = Modifier,
) {
    if (citations.isEmpty()) return
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current
    var previewCitation by remember { mutableStateOf<ParsedUserCitation?>(null) }

    val chipBg = if (isZenBubble) {
        palette.foreground.copy(alpha = 0.06f)
    } else {
        onBubbleTint.copy(alpha = 0.12f)
    }
    val chipInk = if (isZenBubble) palette.secondaryText else onBubbleTint.copy(alpha = 0.88f)
    val iconInk = if (isZenBubble) palette.accent else onBubbleTint.copy(alpha = 0.78f)

    Row(
        modifier = modifier
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (cite in citations) {
            val label = remember(cite.excerpt) { formatCitationChipLabel(cite.excerpt, maxChars = 22) }
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(7.dp))
                    .background(chipBg)
                    .clickable {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        previewCitation = cite
                    }
                    .padding(horizontal = 7.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                KcIcon(
                    resId = R.drawable.ic_t3_citation,
                    contentDescription = "查看引用原文",
                    tint = iconInk,
                    size = 12.dp,
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                    color = chipInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 190.dp),
                )
            }
        }
    }

    previewCitation?.let { cite ->
        CitationReadOnlyDialog(
            citation = cite,
            onDismiss = { previewCitation = null },
        )
    }
}

@Composable
private fun CitationEditDialog(
    citation: PendingCitation,
    canEdit: Boolean,
    onSave: (PendingCitation) -> Unit,
    onRemove: () -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    var draftExcerpt by remember(citation.id, citation.excerpt) { mutableStateOf(citation.excerpt) }
    var draftComment by remember(citation.id, citation.comment) { mutableStateOf(citation.comment) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                KcIcon(
                    resId = R.drawable.ic_t3_citation,
                    tint = palette.accent,
                    size = 16.dp,
                )
                Text("引用片段", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold))
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp, max = 180.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(palette.cardAlt.copy(alpha = 0.72f))
                        .border(0.75.dp, palette.separator.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                ) {
                    if (canEdit) {
                        BasicTextField(
                            value = draftExcerpt,
                            onValueChange = { draftExcerpt = it },
                            textStyle = MaterialTheme.typography.bodySmall.copy(
                                fontSize = 12.5.sp,
                                lineHeight = 18.sp,
                                color = palette.foreground,
                            ),
                            cursorBrush = SolidColor(palette.accent),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else {
                        Text(
                            text = citation.excerpt,
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 18.sp),
                            color = palette.foreground,
                        )
                    }
                }
                if (canEdit) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "批注（可选）",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.mutedText,
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(9.dp))
                                .background(palette.cardAlt.copy(alpha = 0.58f))
                                .border(0.75.dp, palette.separator.copy(alpha = 0.55f), RoundedCornerShape(9.dp))
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                        ) {
                            if (draftComment.isEmpty()) {
                                Text(
                                    text = "补充一句针对这段引用的说明…",
                                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                                    color = palette.mutedText,
                                )
                            }
                            BasicTextField(
                                value = draftComment,
                                onValueChange = { draftComment = it },
                                textStyle = MaterialTheme.typography.bodySmall.copy(
                                    fontSize = 12.5.sp,
                                    color = palette.foreground,
                                ),
                                cursorBrush = SolidColor(palette.accent),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onRemove) {
                Text("移除", color = palette.danger)
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val trimmed = draftExcerpt.trim()
                    if (trimmed.isEmpty()) {
                        onRemove()
                    } else if (canEdit) {
                        onSave(citation.copy(excerpt = trimmed, comment = draftComment.trim()))
                    } else {
                        onDismiss()
                    }
                },
            ) {
                Text(if (canEdit) "保存" else "关闭", color = palette.accent, fontWeight = FontWeight.SemiBold)
            }
        },
    )
}

@Composable
private fun CitationReadOnlyDialog(
    citation: ParsedUserCitation,
    onDismiss: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                KcIcon(
                    resId = R.drawable.ic_t3_citation,
                    tint = palette.accent,
                    size = 16.dp,
                )
                Text("引用原文", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold))
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 260.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(palette.cardAlt.copy(alpha = 0.72f))
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                ) {
                    Text(
                        text = citation.excerpt,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontSize = 13.sp,
                            lineHeight = 19.sp,
                        ),
                        color = palette.foreground,
                    )
                }
                if (!citation.comment.isNullOrBlank()) {
                    Text(
                        text = "批注：${citation.comment}",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp),
                        color = palette.mutedText,
                    )
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    copyPlainTextToClipboard(
                        context,
                        citation.excerpt,
                        label = "Cited text",
                        toastMessage = "已复制引用原文",
                    )
                },
            ) {
                Icon(
                    imageVector = Icons.Rounded.ContentCopy,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                )
                Text(" 复制", color = palette.secondaryText)
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("关闭", color = palette.accent, fontWeight = FontWeight.SemiBold)
            }
        },
    )
}
