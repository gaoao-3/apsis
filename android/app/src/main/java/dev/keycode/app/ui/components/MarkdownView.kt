package dev.keycode.app.ui.components

import android.util.LruCache
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.keycode.app.ui.theme.LocalKeyCodePalette

internal sealed interface MdBlock {
    data class TextBlock(val lines: List<String>) : MdBlock
    data class CodeBlock(val lang: String, val code: String) : MdBlock
    data class MathBlock(val formula: String) : MdBlock
    data class QuoteBlock(val text: String) : MdBlock
    data class TableBlock(val headers: List<String>, val rows: List<List<String>>) : MdBlock
}

private val blocksCache = LruCache<String, List<MdBlock>>(128)
private val inlineCache = LruCache<String, AnnotatedString>(512)

/** Frame-time cache probe: never parses on the calling thread. */
internal fun peekCachedBlocks(markdown: String): List<MdBlock>? =
    if (markdown.length < 8000) blocksCache.get(markdown) else null

/** Parses off the main thread so opening a thread never blocks on markdown layout work. */
internal fun getCachedOrSplitBlocks(markdown: String): List<MdBlock> {
    if (markdown.length < 8000) {
        val cached = blocksCache.get(markdown)
        if (cached != null) return cached
    }
    val blocks = splitBlocks(markdown)
    if (markdown.length < 8000) {
        blocksCache.put(markdown, blocks)
    }
    return blocks
}

private fun isTableRow(line: String): Boolean {
    val s = line.trim()
    return s.startsWith('|') && s.endsWith('|') && s.length > 2
}

private fun isTableSeparator(line: String): Boolean {
    val s = line.trim()
    if (!s.startsWith('|') || !s.endsWith('|')) return false
    val parts = s.substring(1, s.length - 1).split('|').map { it.trim() }
    return parts.isNotEmpty() && parts.all { p ->
        p.isNotEmpty() && p.all { it == '-' || it == ':' || it == ' ' }
    }
}

private fun splitBlocks(markdown: String): List<MdBlock> {
    val lines = markdown.split('\n')
    val blocks = mutableListOf<MdBlock>()
    var i = 0

    while (i < lines.size) {
        val line = lines[i]
        val trimmed = line.trim()

        when {
            // Code block
            trimmed.startsWith("```") -> {
                val lang = trimmed.removePrefix("```").trim()
                val code = mutableListOf<String>()
                i++
                while (i < lines.size && !lines[i].trim().startsWith("```")) {
                    code += lines[i]
                    i++
                }
                if (i < lines.size) i++ // consume closing ```
                blocks += MdBlock.CodeBlock(lang, code.joinToString("\n"))
            }

            // LaTeX Block Math $$ ... $$
            trimmed.startsWith("$$") -> {
                val rest = trimmed.removePrefix("$$").trim()
                if (rest.endsWith("$$") && rest.length > 2) {
                    blocks += MdBlock.MathBlock(rest.removeSuffix("$$").trim())
                    i++
                } else {
                    val formula = mutableListOf<String>()
                    if (rest.isNotEmpty()) formula += rest
                    i++
                    while (i < lines.size && !lines[i].trim().endsWith("$$")) {
                        formula += lines[i]
                        i++
                    }
                    if (i < lines.size) {
                        val endLine = lines[i].trim().removeSuffix("$$").trim()
                        if (endLine.isNotEmpty()) formula += endLine
                        i++
                    }
                    blocks += MdBlock.MathBlock(formula.joinToString("\n").trim())
                }
            }

            // Blockquote >
            trimmed.startsWith(">") -> {
                val quotes = mutableListOf<String>()
                while (i < lines.size && lines[i].trim().startsWith(">")) {
                    quotes += lines[i].trim().removePrefix(">").trimStart()
                    i++
                }
                blocks += MdBlock.QuoteBlock(quotes.joinToString("\n"))
            }

            // Table | a | b |
            isTableRow(line) && i + 1 < lines.size && isTableSeparator(lines[i + 1]) -> {
                val headers = line.trim().let { it.substring(1, it.length - 1) }
                    .split('|').map { it.trim() }
                i += 2 // skip header and separator
                val rows = mutableListOf<List<String>>()
                while (i < lines.size && isTableRow(lines[i])) {
                    val cells = lines[i].trim().let { it.substring(1, it.length - 1) }
                        .split('|').map { it.trim() }
                    rows += cells
                    i++
                }
                blocks += MdBlock.TableBlock(headers, rows)
            }

            // Paragraph / text block
            else -> {
                val text = mutableListOf<String>()
                while (i < lines.size) {
                    val l = lines[i]
                    val t = l.trim()
                    if (t.startsWith("```") || t.startsWith("$$") || t.startsWith(">") ||
                        (isTableRow(l) && i + 1 < lines.size && isTableSeparator(lines[i + 1]))
                    ) {
                        break
                    }
                    text += l
                    i++
                }
                if (text.any { it.isNotBlank() }) {
                    blocks += MdBlock.TextBlock(text)
                }
            }
        }
    }
    return blocks
}

@Composable
private fun rememberMarkdownBlocks(text: String): List<MdBlock>? {
    val cached = remember(text) { peekCachedBlocks(text) }
    var blocks by remember(text) { mutableStateOf(cached) }
    LaunchedEffect(text) {
        if (blocks == null) {
            blocks = withContext(Dispatchers.Default) { getCachedOrSplitBlocks(text) }
        }
    }
    return blocks
}

@Composable
fun MarkdownView(
    text: String,
    modifier: Modifier = Modifier,
    wrapCode: Boolean = false,
    fontSize: TextUnit = 15.sp,
    onRunCode: ((String, String) -> Unit)? = null,
    selectable: Boolean = false,
) {
    val blocks = rememberMarkdownBlocks(text)
    val inlineBg = MaterialTheme.colorScheme.surfaceVariant
    val primary = MaterialTheme.colorScheme.primary

    if (blocks == null) {
        // First frame stays cheap: parse happens off the main thread and swaps in next frame.
        Text(
            text = text.trim(),
            modifier = modifier,
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = fontSize,
            lineHeight = (fontSize.value * 1.5f).sp,
        )
        return
    }

    // 默认不进入系统文本选择：长按消息改由我们自己的动作面板接管，
    // 需要挑选片段时再单独打开（系统那套「翻译/全选/朗读」工具条太吵）。
    val renderBlocks: @Composable () -> Unit = {
        Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            for (block in blocks) {
                when (block) {
                    is MdBlock.CodeBlock -> {
                        val isHtmlOrSvg = block.lang.equals("html", ignoreCase = true) ||
                            block.lang.equals("svg", ignoreCase = true) ||
                            block.code.trimStart().startsWith("<html", ignoreCase = true) ||
                            block.code.trimStart().startsWith("<!DOCTYPE html", ignoreCase = true) ||
                            (block.code.trimStart().startsWith("<svg", ignoreCase = true) && !block.code.contains("<html"))

                        if (isHtmlOrSvg) {
                            HtmlPreviewBox(code = block.code, lang = block.lang, wrapCode = wrapCode)
                        } else {
                            CodeFenceBox(lang = block.lang, code = block.code, wrapCode = wrapCode, onRunCode = onRunCode)
                        }
                    }

                    is MdBlock.MathBlock -> {
                        MathFormulaBox(formula = block.formula, isDisplayMode = true)
                    }

                    is MdBlock.QuoteBlock -> {
                        MarkdownQuoteBox(text = block.text)
                    }

                    is MdBlock.TableBlock -> {
                        MarkdownTableBox(headers = block.headers, rows = block.rows)
                    }

                    is MdBlock.TextBlock -> {
                        val content = block.lines.joinToString("\n").trimEnd()
                        if (content.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                for (rawLine in content.split('\n')) {
                                    val trimmed = rawLine.trimStart()
                                    val headingLevel = when {
                                        trimmed.startsWith("### ") -> 3
                                        trimmed.startsWith("## ") -> 2
                                        trimmed.startsWith("# ") -> 1
                                        else -> 0
                                    }
                                    if (headingLevel > 0) {
                                        val headingText = trimmed.drop(headingLevel + 1)
                                        Text(
                                            text = renderCachedInline(headingText, inlineBg, primary),
                                            style = when (headingLevel) {
                                                1 -> MaterialTheme.typography.titleMedium.copy(
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = (fontSize.value + 4f).sp,
                                                )
                                                2 -> MaterialTheme.typography.titleSmall.copy(
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = (fontSize.value + 2f).sp,
                                                )
                                                else -> MaterialTheme.typography.bodyLarge.copy(
                                                    fontWeight = FontWeight.SemiBold,
                                                    fontSize = (fontSize.value + 1f).sp,
                                                )
                                            },
                                            color = MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.padding(top = 4.dp),
                                        )
                                    } else {
                                        val displayLine = when {
                                            trimmed.startsWith("- ") -> "•  ${trimmed.drop(2)}"
                                            trimmed.startsWith("* ") -> "•  ${trimmed.drop(2)}"
                                            else -> rawLine
                                        }
                                        Text(
                                            text = renderCachedInline(displayLine, inlineBg, primary),
                                            style = MaterialTheme.typography.bodyMedium.copy(
                                                fontSize = fontSize,
                                                lineHeight = (fontSize.value * 1.45f).sp,
                                            ),
                                            color = MaterialTheme.colorScheme.onSurface,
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
    if (selectable) SelectionContainer { renderBlocks() } else renderBlocks()
}

@Composable
private fun MarkdownQuoteBox(
    text: String,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    val shape = RoundedCornerShape(8.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(palette.accentSoft.copy(alpha = 0.22f))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .width(3.dp)
                .height(24.dp)
                .clip(CircleShape)
                .background(palette.accent),
        )
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontStyle = FontStyle.Italic,
                lineHeight = 22.sp,
            ),
            color = palette.foreground.copy(alpha = 0.92f),
        )
    }
}

@Composable
private fun MarkdownTableBox(
    headers: List<String>,
    rows: List<List<String>>,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    val shape = RoundedCornerShape(10.dp)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(palette.groupedCard)
            .border(1.dp, palette.separator, shape)
            .horizontalScroll(rememberScrollState()),
    ) {
        // Table Header
        Row(
            modifier = Modifier
                .background(palette.cardAlt)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            headers.forEach { h ->
                Text(
                    text = h,
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    color = palette.foreground,
                    modifier = Modifier.defaultMinSize(minWidth = 72.dp),
                )
            }
        }
        HorizontalDivider(color = palette.separator, thickness = 1.dp)
        // Table Rows
        rows.forEachIndexed { idx, row ->
            Row(
                modifier = Modifier
                    .background(if (idx % 2 == 1) palette.cardAlt.copy(alpha = 0.35f) else Color.Transparent)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                row.forEach { cell ->
                    Text(
                        text = cell,
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.secondaryText,
                        modifier = Modifier.defaultMinSize(minWidth = 72.dp),
                    )
                }
            }
            if (idx < rows.lastIndex) {
                HorizontalDivider(color = palette.separator.copy(alpha = 0.5f), thickness = 0.5.dp)
            }
        }
    }
}

@Composable
private fun CodeFenceBox(
    lang: String,
    code: String,
    wrapCode: Boolean = false,
    onRunCode: ((String, String) -> Unit)? = null,
) {
    val haptic = LocalHapticFeedback.current
    var showPreview by remember { mutableStateOf(false) }
    val lineCount = remember(code) { code.lines().size }
    val isShellCmd = lang.lowercase().let { it == "bash" || it == "sh" || it == "zsh" || it == "shell" }
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    val shape = RoundedCornerShape(10.dp)
    val palette = LocalKeyCodePalette.current

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(palette.codeBackground)
            .border(1.dp, palette.separator, shape),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.cardAlt)
                .padding(start = 12.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "${lang.ifEmpty { "代码" }.uppercase()} · $lineCount 行",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold,
                ),
                color = palette.mutedText,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                if (isShellCmd && onRunCode != null) {
                    IconButton(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onRunCode(lang, code)
                        },
                        modifier = Modifier.size(32.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = "在终端中运行",
                            tint = palette.accent,
                            modifier = Modifier.size(17.dp),
                        )
                    }
                }
                if (lineCount > 8) {
                    IconButton(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            showPreview = true
                        },
                        modifier = Modifier.size(32.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.OpenInFull,
                            contentDescription = "代码预览",
                            tint = palette.mutedText,
                            modifier = Modifier.size(15.dp),
                        )
                    }
                }
                IconButton(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        clipboard.setText(AnnotatedString(code))
                        Toast.makeText(context, "代码已复制", Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = "复制代码",
                        tint = palette.mutedText,
                        modifier = Modifier.size(15.dp),
                    )
                }
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (wrapCode) Modifier else Modifier.horizontalScroll(rememberScrollState()))
                .padding(12.dp),
        ) {
            Text(
                text = code,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontFamily = FontFamily.Monospace,
                    lineHeight = 19.sp,
                ),
                color = palette.codeText,
                softWrap = wrapCode,
            )
        }
    }
    if (showPreview) {
        CodePreviewSheet(lang = lang, code = code, onDismiss = { showPreview = false })
    }
}

private fun renderCachedInline(
    line: String,
    inlineBg: Color,
    linkColor: Color,
): AnnotatedString {
    val key = "${inlineBg.value}_${linkColor.value}_$line"
    val cached = inlineCache.get(key)
    if (cached != null) return cached
    val rendered = renderInline(line, inlineBg, linkColor)
    inlineCache.put(key, rendered)
    return rendered
}
private fun renderInline(
    line: String,
    inlineBg: Color,
    linkColor: Color,
): AnnotatedString = buildAnnotatedString {
    var i = 0
    while (i < line.length) {
        // Inline code `...`
        if (line[i] == '`') {
            val end = line.indexOf('`', i + 1)
            if (end != -1) {
                withStyle(
                    SpanStyle(
                        fontFamily = FontFamily.Monospace,
                        background = inlineBg,
                        fontSize = 13.sp,
                    ),
                ) {
                    append(" ${line.substring(i + 1, end)} ")
                }
                i = end + 1
                continue
            }
        }

        // Inline LaTeX formula $...$
        if (line[i] == '$' && i + 1 < line.length && line[i + 1] != ' ' && line[i + 1] != '$') {
            val end = line.indexOf('$', i + 1)
            if (end != -1 && end > i + 1) {
                withStyle(
                    SpanStyle(
                        fontFamily = FontFamily.Monospace,
                        fontStyle = FontStyle.Italic,
                        color = linkColor,
                    ),
                ) {
                    append(line.substring(i + 1, end))
                }
                i = end + 1
                continue
            }
        }

        // Bold **...**
        if (line.startsWith("**", i)) {
            val end = line.indexOf("**", i + 2)
            if (end != -1) {
                withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                    append(line.substring(i + 2, end))
                }
                i = end + 2
                continue
            }
        }

        // Italic *...*
        if (line[i] == '*' && i + 1 < line.length && line[i + 1] != ' ') {
            val end = line.indexOf('*', i + 1)
            if (end != -1) {
                withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                    append(line.substring(i + 1, end))
                }
                i = end + 1
                continue
            }
        }

        // Link [label](url)
        if (line[i] == '[') {
            val closeBracket = line.indexOf(']', i + 1)
            if (closeBracket != -1 && closeBracket + 1 < line.length && line[closeBracket + 1] == '(') {
                val closeParen = line.indexOf(')', closeBracket + 2)
                if (closeParen != -1) {
                    val label = line.substring(i + 1, closeBracket)
                    withStyle(SpanStyle(color = linkColor, fontWeight = FontWeight.Medium)) {
                        append(label)
                    }
                    i = closeParen + 1
                    continue
                }
            }
        }

        append(line[i])
        i += 1
    }
}
