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
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.rounded.CheckBoxOutlineBlank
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
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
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
    data class MermaidBlock(val code: String) : MdBlock
    data object Divider : MdBlock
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

/** `---` / `***` / `___` on its own line, i.e. a horizontal rule (table separators never reach here). */
private fun isHorizontalRule(line: String): Boolean {
    val s = line.trim()
    if (s.length < 3) return false
    val ch = s[0]
    if (ch != '-' && ch != '*' && ch != '_') return false
    return s.all { it == ch }
}

/**
 * Parses a GitHub-style task item (`- [ ] todo` / `- [x] done`).
 * Returns done-flag to body, or null when the line isn't a task item.
 */
private fun parseTaskLine(line: String): Pair<Boolean, String>? {
    val t = line.trimStart()
    if (!(t.startsWith("- ") || t.startsWith("* ") || t.startsWith("+ "))) return null
    val rest = t.drop(2)
    if (rest.length < 4 || rest[0] != '[' || rest[2] != ']' || rest[3] != ' ') return null
    val mark = rest[1]
    val done = mark == 'x' || mark == 'X'
    if (!done && mark != ' ') return null
    return done to rest.drop(4)
}

/** Nested list items are indented by 2-4 spaces per level; mirror that as padding instead of dropping it. */
private fun nestedIndent(rawLine: String): Dp {
    val spaces = rawLine.takeWhile { it == ' ' || it == '\t' }.fold(0) { acc, c -> acc + if (c == '\t') 2 else 1 }
    if (spaces < 2) return 0.dp
    return (minOf(spaces, 8) * 5).dp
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
                val body = code.joinToString("\n")
                if (lang.equals("mermaid", ignoreCase = true)) {
                    blocks += MdBlock.MermaidBlock(body)
                } else {
                    blocks += MdBlock.CodeBlock(lang, body)
                }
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

            // Horizontal rule --- / *** / ___
            isHorizontalRule(trimmed) -> {
                blocks += MdBlock.Divider
                i++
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
                        isHorizontalRule(t) ||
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

                    is MdBlock.MermaidBlock -> {
                        MermaidBox(code = block.code)
                    }

                    is MdBlock.Divider -> {
                        HorizontalDivider(
                            modifier = Modifier.padding(vertical = 4.dp),
                            thickness = 0.8.dp,
                            color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f),
                        )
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
                                        val task = parseTaskLine(trimmed)
                                        if (task != null) {
                                            MarkdownTaskRow(
                                                done = task.first,
                                                body = task.second,
                                                inlineBg = inlineBg,
                                                linkColor = primary,
                                                fontSize = fontSize,
                                            )
                                        } else {
                                            val isBullet = trimmed.startsWith("- ") || trimmed.startsWith("* ")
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
                                                modifier = if (isBullet) {
                                                    Modifier.padding(start = nestedIndent(rawLine))
                                                } else {
                                                    Modifier
                                                },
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
                    val url = line.substring(closeBracket + 2, closeParen).trim()
                    withLink(LinkAnnotation.Url(url, TextLinkStyles(SpanStyle(color = linkColor, fontWeight = FontWeight.Medium)))) {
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

/**
 * Read-only task item (`- [ ]` / `- [x]`): a checkbox glyph plus the body. Tapping does nothing —
 * the markdown is the agent's content, not a local checklist, so mutating it would be a lie.
 */
@Composable
private fun MarkdownTaskRow(
    done: Boolean,
    body: String,
    inlineBg: Color,
    linkColor: Color,
    fontSize: TextUnit,
) {
    val palette = LocalKeyCodePalette.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(
            imageVector = if (done) Icons.Rounded.CheckBox else Icons.Rounded.CheckBoxOutlineBlank,
            contentDescription = if (done) "已完成" else "未完成",
            tint = if (done) palette.accent else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .padding(top = 2.dp)
                .size(16.dp),
        )
        Text(
            text = renderCachedInline(body, inlineBg, linkColor),
            style = MaterialTheme.typography.bodyMedium.copy(
                fontSize = fontSize,
                lineHeight = (fontSize.value * 1.45f).sp,
            ),
            color = if (done) {
                MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f)
            } else {
                MaterialTheme.colorScheme.onSurface
            },
            textDecoration = if (done) TextDecoration.LineThrough else null,
            modifier = Modifier.weight(1f),
        )
    }
}

/**
 * ```mermaid fence. Rendering needs mermaid.js inside a WebView, so it goes through the existing
 * HTML preview card: tap to run, and the list stays cheap until the user actually wants the chart.
 */
@Composable
private fun MermaidBox(code: String) {
    val palette = LocalKeyCodePalette.current
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.AccountTree,
                contentDescription = null,
                tint = palette.accent,
                modifier = Modifier.size(15.dp),
            )
            Text(
                text = "Mermaid 图表",
                style = MaterialTheme.typography.labelSmall,
                color = palette.mutedText,
            )
        }
        // mermaid.js comes from a CDN (≈3 MB), so give the page longer to try mirrors before capturing a still frame.
        HtmlPreviewBox(code = mermaidDocument(code), lang = "mermaid", settleDelayMs = 20_000L)
    }
}

/** Minimal HTML shell that boots mermaid.js and swaps the SVG in; failures fall back to a message. */
private fun mermaidDocument(source: String): String {
    // Must be a single-quoted JS string literal: escape backslashes, quotes and newlines.
    val escaped = source
        .replace("\\", "\\\\")
        .replace("</", "<\\/")
        .replace("'", "\\'")
        .replace("\r\n", "\\n")
        .replace("\n", "\\n")
        .replace("\r", "\\n")
    return """
<!DOCTYPE html>
<html>
<head>
<meta charset="utf-8" />
<meta name="viewport" content="width=device-width, initial-scale=1" />
<style>
  html, body { margin: 0; padding: 8px; background: transparent; }
  #out { display: flex; justify-content: center; }
  #out svg { max-width: 100%; height: auto; }
  #err { color: #d05a5a; font: 12px/1.5 system-ui, sans-serif; white-space: pre-wrap; }
  #hint { color: #8a8a8a; font: 11px/1.5 system-ui, sans-serif; margin-bottom: 6px; }
  #hint pre { background: rgba(127,127,127,0.12); padding: 8px; border-radius: 6px;
              font: 11px/1.45 ui-monospace, monospace; white-space: pre-wrap; overflow-wrap: anywhere; }
</style>
</head>
<body>
<div id="hint"></div>
<div id="out"></div>
<div id="err"></div>
<script>
  // 逐个试 CDN：国内网络对 jsdelivr/unpkg 常常不通，先试国内镜像再回退。
  var CDNS = [
    'https://cdn.staticfile.net/mermaid/10.9.1/mermaid.min.js',
    'https://cdn.bootcdn.net/ajax/libs/mermaid/10.9.1/mermaid.min.js',
    'https://unpkg.com/mermaid@10.9.1/dist/mermaid.min.js',
    'https://cdn.jsdelivr.net/npm/mermaid@10.9.1/dist/mermaid.min.js'
  ];
  var tried = [];
  var settled = false;
  function setHint(msg) {
    document.getElementById('hint').textContent = msg || '';
  }
  function fail(src) {
    if (settled) return;
    settled = true;
    setHint('');
    document.getElementById('err').textContent =
      '无法加载 mermaid.js（已尝试：' + tried.join(' , ') + '）。\n' +
      '当前网络可能离线或全部 CDN 不可达。\n\n源码：\n' + src;
  }
  function render(src) {
    if (settled) return;
    if (!window.mermaid) { tryNext(src); return; }
    settled = true;
    try {
      mermaid.initialize({ startOnLoad: false, theme: 'dark', securityLevel: 'loose' });
      mermaid.render('kcmd', src).then(function (res) {
        setHint('');
        document.getElementById('out').innerHTML = res.svg;
      }).catch(function (e) {
        setHint('');
        document.getElementById('err').textContent =
          'Mermaid 渲染失败：' + (e && e.message ? e.message : e) + '\n\n源码：\n' + src;
      });
    } catch (e) {
      setHint('');
      document.getElementById('err').textContent = 'Mermaid 初始化失败：' + e + '\n\n源码：\n' + src;
    }
  }
  var idx = 0;
  function tryNext(src) {
    if (settled) return;
    if (idx >= CDNS.length) { fail(src); return; }
    var url = CDNS[idx++];
    var host = url.replace(/^https:\/\/([^/]+).*/, '$1');
    tried.push(host);
    setHint('正在加载 Mermaid (' + host + ')…');
    var s = document.createElement('script');
    var advanced = false;
    var timer = null;
    function advance() {
      if (advanced || settled) return;
      advanced = true;
      if (timer) clearTimeout(timer);
      tryNext(src);
    }
    s.onload = function () {
      if (advanced || settled) return;
      if (timer) clearTimeout(timer);
      if (window.mermaid) {
        advanced = true;
        render(src);
      } else {
        advance();
      }
    };
    s.onerror = advance;
    timer = setTimeout(function () {
      if (!window.mermaid && !document.getElementById('out').innerHTML) advance();
    }, 4500);
    s.src = url;
    document.head.appendChild(s);
  }
  tryNext('$escaped');
</script>
</body>
</html>
""".trimIndent()
}
