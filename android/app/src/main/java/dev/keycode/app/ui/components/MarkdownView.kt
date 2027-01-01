package dev.keycode.app.ui.components

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import dev.keycode.app.ui.theme.LocalCodeFontFamily
import dev.keycode.app.ui.theme.LocalFontWeightOffset
import dev.keycode.app.ui.theme.shiftFontWeight
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.WrapText
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.rounded.CheckBoxOutlineBlank
import androidx.compose.runtime.rememberCoroutineScope
import dev.keycode.app.R
import kotlinx.coroutines.delay
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PriorityHigh
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import kotlin.math.roundToInt
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import dev.keycode.app.ui.theme.KeyCodeThreadScheduler
import dev.keycode.app.ui.theme.KeyCodeWorkLane
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import dev.keycode.app.ui.theme.LocalMotionScheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.commonmark.ext.gfm.strikethrough.Strikethrough
import org.commonmark.ext.gfm.strikethrough.StrikethroughExtension
import org.commonmark.ext.gfm.tables.TableBlock
import org.commonmark.ext.gfm.tables.TableCell
import org.commonmark.ext.gfm.tables.TableHead
import org.commonmark.ext.gfm.tables.TableRow
import org.commonmark.ext.gfm.tables.TablesExtension
import org.commonmark.ext.task.list.items.TaskListItemMarker
import org.commonmark.ext.task.list.items.TaskListItemsExtension
import org.commonmark.node.BlockQuote
import org.commonmark.node.BulletList
import org.commonmark.node.Code
import org.commonmark.node.Emphasis
import org.commonmark.node.FencedCodeBlock
import org.commonmark.node.HardLineBreak
import org.commonmark.node.Heading
import org.commonmark.node.HtmlBlock
import org.commonmark.node.Image
import org.commonmark.node.IndentedCodeBlock
import org.commonmark.node.Link
import org.commonmark.node.ListItem
import org.commonmark.node.Node
import org.commonmark.node.OrderedList
import org.commonmark.node.Paragraph
import org.commonmark.node.SoftLineBreak
import org.commonmark.node.StrongEmphasis
import org.commonmark.node.Text as CmText
import org.commonmark.node.ThematicBreak
import org.commonmark.node.HtmlInline
import org.commonmark.parser.Parser

// ---------------------------------------------------------------------------------------------
// 文档模型：CommonMark/GFM AST 的轻量投影（只保留渲染需要的字段）
// ---------------------------------------------------------------------------------------------

internal sealed interface MdInline {
    data class Plain(val text: String) : MdInline

    data class CodeSpan(val text: String) : MdInline

    data class Emph(val children: List<MdInline>) : MdInline

    data class Strong(val children: List<MdInline>) : MdInline

    data class Strike(val children: List<MdInline>) : MdInline

    data class Underline(val children: List<MdInline>) : MdInline

    data class Mark(val children: List<MdInline>) : MdInline

    data class LinkSpan(val url: String, val children: List<MdInline>) : MdInline

    /** 行内图片在纯文本流里无法真渲染，退化成「🖼 描述」样式的链接。 */
    data class ImageSpan(val url: String, val alt: String) : MdInline

    data class MathSpan(val formula: String) : MdInline

    data object LineBreak : MdInline
}

internal enum class MdCalloutKind(val label: String) {
    NOTE("说明"),
    TIP("提示"),
    IMPORTANT("重要"),
    WARNING("注意"),
    CAUTION("警告"),
}

internal enum class MdTableAlign {
    LEFT,
    CENTER,
    RIGHT,
}

internal sealed interface MdBlock {
    data class Heading(val level: Int, val inline: List<MdInline>) : MdBlock

    data class Paragraph(val inline: List<MdInline>) : MdBlock

    /** 有序 / 无序列表项；[marker] 是已经排好版的符号（`•`、`1.`、`a.`…）。 */
    data class ListItemBlock(
        val depth: Int,
        val marker: String,
        val inline: List<MdInline>,
        val ordered: Boolean = false,
        val isContinuation: Boolean = false,
    ) : MdBlock

    data class TaskItem(
        val depth: Int,
        val done: Boolean,
        val inline: List<MdInline>,
    ) : MdBlock

    data class CodeBlock(val lang: String, val code: String, val isClosed: Boolean = true) : MdBlock

    data class MathBlock(val formula: String) : MdBlock

    data class QuoteBlock(
        val blocks: List<MdBlock>,
        val callout: MdCalloutKind? = null,
    ) : MdBlock

    data class TableBlock(
        val headers: List<List<MdInline>>,
        val rows: List<List<List<MdInline>>>,
        val alignments: List<MdTableAlign> = emptyList(),
    ) : MdBlock

    data class ImageBlock(val url: String, val alt: String) : MdBlock

    data class MermaidBlock(val code: String, val isClosed: Boolean = true) : MdBlock

    data class ArtifactCardBlock(val artifactId: String, val fallbackTitle: String? = null) : MdBlock

    data object Divider : MdBlock
}

// ---------------------------------------------------------------------------------------------
// 解析：CommonMark + GFM（表格 / 删除线 / 任务列表），并保留流式围栏闭合状态
// ---------------------------------------------------------------------------------------------

private const val MAX_CACHEABLE_MARKDOWN_CHARS = 128_000

private const val MAX_BLOCKS_CACHE_CHARS = 2_000_000
private val blocksCacheLock = Any()
private var blocksCacheChars = 0
private val blocksCache = LinkedHashMap<String, List<MdBlock>>(64, 0.75f, true)

private val mdParser: Parser =
    Parser
        .builder()
        .extensions(
            listOf(
                TablesExtension.create(),
                StrikethroughExtension.create(),
                TaskListItemsExtension.create(),
            ),
        ).build()

/** 占位符：把 `$...$` 从源码里摘出来，避免 CommonMark 把它们当普通美元符号。 */
private const val MATH_OPEN = '\uE000'
private const val MATH_CLOSE = '\uE001'
private const val BLOCK_MATH_OPEN = '\uE002'
private const val BLOCK_MATH_CLOSE = '\uE003'
private val MATH_PLACEHOLDER = Regex("\uE000(\\d+)\uE001")
private val BLOCK_MATH_PLACEHOLDER = Regex("^\uE002(\\d+)\uE003$")
private val BARE_URL = Regex("""(?:https?|apsis|keycode|file|sidecar)://[^\s<>"'`]+""", RegexOption.IGNORE_CASE)
private val MATH_HINT_CHARS = charArrayOf('\\', '^', '_', '{', '}', '=', '+', '*', '/', '<', '>')

internal data class ExtractedMath(
    val source: String,
    val inlineFormulas: List<String>,
    val blockFormulas: List<String>,
)

/**
 * 逐行扫描围栏，返回「源码里最后一个代码围栏是否没有闭合」。
 *
 * 流式输出时正文就是半截 markdown：CommonMark 会把没闭合的围栏照样解析成代码块，但它不告诉我们
 * 围栏有没有收尾。没有这个信息，渲染层就会在每次 token 落下时重建 WebView（Mermaid/HTML 卡片）。
 */
internal fun hasUnterminatedFence(markdown: String): Boolean {
    var inFence = false
    var fenceChar = '`'
    var fenceLen = 0
    for (line in markdown.split('\n')) {
        val t = line.trimStart()
        if (!inFence) {
            val c = t.firstOrNull()
            if (t.length >= 3 && (c == '`' || c == '~')) {
                var run = 0
                while (run < t.length && t[run] == c) run++
                if (run >= 3) {
                    inFence = true
                    fenceChar = c
                    fenceLen = run
                }
            }
        } else {
            val c = t.firstOrNull()
            if (t.length >= fenceLen && c == fenceChar) {
                var run = 0
                while (run < t.length && t[run] == fenceChar) run++
                if (run >= fenceLen && t.drop(run).isBlank()) {
                    inFence = false
                }
            }
        }
    }
    return inFence
}

private fun looksLikeInlineMath(raw: String): Boolean {
    if (raw.isBlank() || raw.length > 200) return false
    if (raw.first().isWhitespace() || raw.last().isWhitespace()) return false
    // 避免把 "$100 和 $200" 这类货币金额误判成公式
    if (raw.first().isDigit() && raw.any { it.isWhitespace() } && raw.none { it in MATH_HINT_CHARS }) {
        return false
    }
    return true
}

/**
 * 把块级公式（`$$...$$` / `\[...\]`）与行内公式（`$x^2$` / `\(x^2\)`）替换成占位符，
 * 避免 CommonMark 把下划线/星号/反斜杠吃掉。围栏代码块与行内代码里保持原样。
 */
internal fun extractMath(markdown: String): ExtractedMath {
    val inlineFormulas = mutableListOf<String>()
    val blockFormulas = mutableListOf<String>()
    val lines = markdown.split('\n')
    val sb = StringBuilder(markdown.length)
    var inFence = false
    var fenceChar = '`'
    var fenceLen = 0
    var idx = 0

    while (idx < lines.size) {
        val line = lines[idx]
        val t = line.trimStart()
        val first = t.firstOrNull()
        if (!inFence && t.length >= 3 && (first == '`' || first == '~')) {
            var run = 0
            while (run < t.length && t[run] == first) run++
            if (run >= 3) {
                inFence = true
                fenceChar = first
                fenceLen = run
                if (sb.isNotEmpty()) sb.append('\n')
                sb.append(line)
                idx++
                continue
            }
        } else if (inFence && t.length >= fenceLen && first == fenceChar) {
            var run = 0
            while (run < t.length && t[run] == fenceChar) run++
            if (run >= fenceLen && t.drop(run).isBlank()) inFence = false
            if (sb.isNotEmpty()) sb.append('\n')
            sb.append(line)
            idx++
            continue
        }
        if (inFence) {
            if (sb.isNotEmpty()) sb.append('\n')
            sb.append(line)
            idx++
            continue
        }

        val trimmed = line.trim()
        // 块级公式：$$ ... $$ 或 \[ ... \]
        val blockDelim =
            when {
                trimmed.startsWith("$$") -> "$$" to "$$"
                trimmed.startsWith("\\[") -> "\\[" to "\\]"
                else -> null
            }
        if (blockDelim != null) {
            val (openDelim, closeDelim) = blockDelim
            val rest = trimmed.removePrefix(openDelim).trim()
            if (rest.endsWith(closeDelim) && rest.length > closeDelim.length) {
                val formula = rest.removeSuffix(closeDelim).trim()
                if (formula.isNotEmpty()) {
                    blockFormulas += formula
                    if (sb.isNotEmpty()) sb.append("\n\n")
                    sb.append(BLOCK_MATH_OPEN).append(blockFormulas.lastIndex).append(BLOCK_MATH_CLOSE).append('\n')
                    idx++
                    continue
                }
            } else {
                var endIdx = idx + 1
                val collected = mutableListOf<String>()
                if (rest.isNotEmpty()) collected += rest
                var closed = false
                while (endIdx < lines.size) {
                    val curTrimmed = lines[endIdx].trim()
                    if (curTrimmed.endsWith(closeDelim)) {
                        val tail = curTrimmed.removeSuffix(closeDelim).trim()
                        if (tail.isNotEmpty()) collected += tail
                        closed = true
                        break
                    }
                    collected += lines[endIdx]
                    endIdx++
                }
                if (closed) {
                    val formula = collected.joinToString("\n").trim()
                    if (formula.isNotEmpty()) {
                        blockFormulas += formula
                        if (sb.isNotEmpty()) sb.append("\n\n")
                        sb.append(BLOCK_MATH_OPEN).append(blockFormulas.lastIndex).append(BLOCK_MATH_CLOSE).append('\n')
                        idx = endIdx + 1
                        continue
                    }
                }
            }
        }

        if (sb.isNotEmpty()) sb.append('\n')
        var i = 0
        var inCode = false
        while (i < line.length) {
            val c = line[i]
            if (c == '`') {
                inCode = !inCode
                sb.append(c)
                i++
                continue
            }
            if (!inCode && c == '\\' && i + 1 < line.length && line[i + 1] == '(') {
                val end = line.indexOf("\\)", i + 2)
                if (end > i + 2) {
                    val formula = line.substring(i + 2, end).trim()
                    if (formula.isNotEmpty()) {
                        inlineFormulas += formula
                        sb.append(MATH_OPEN).append(inlineFormulas.lastIndex).append(MATH_CLOSE)
                        i = end + 2
                        continue
                    }
                }
            }
            if (!inCode && c == '$') {
                // 跳过行内 $$（避免把未闭合的 $$ 拆成空公式）
                if (i + 1 < line.length && line[i + 1] == '$') {
                    sb.append("$$")
                    i += 2
                    continue
                }
                val end = line.indexOf('$', i + 1)
                if (end > i + 1) {
                    val raw = line.substring(i + 1, end)
                    if (looksLikeInlineMath(raw)) {
                        inlineFormulas += raw
                        sb.append(MATH_OPEN).append(inlineFormulas.lastIndex).append(MATH_CLOSE)
                        i = end + 1
                        continue
                    }
                }
            }
            sb.append(c)
            i++
        }
        idx++
    }
    return ExtractedMath(sb.toString(), inlineFormulas, blockFormulas)
}

private val HTML_BR_RE = Regex("""^<br\s*/?>$""", RegexOption.IGNORE_CASE)
private val HTML_OPEN_TAG_RE = Regex("""^<(b|strong|i|em|s|del|u|mark|kbd|code|sup|sub)(?:\s[^>]*)?>$""", RegexOption.IGNORE_CASE)
private val HTML_CLOSE_TAG_RE = Regex("""^</(b|strong|i|em|s|del|u|mark|kbd|code|sup|sub)\s*>$""", RegexOption.IGNORE_CASE)
private val CALLOUT_TAG_RE = Regex("""^\[!(NOTE|TIP|IMPORTANT|WARNING|CAUTION)\](?:[ \t]*\n?|[ \t]+)""", RegexOption.IGNORE_CASE)

private fun normalizeHtmlInlineTag(raw: String): String =
    when (raw.lowercase()) {
        "b", "strong" -> "b"
        "i", "em" -> "i"
        "s", "del" -> "s"
        "u" -> "u"
        "mark" -> "mark"
        "kbd", "code" -> "kbd"
        "sup" -> "sup"
        "sub" -> "sub"
        else -> raw.lowercase()
    }

private fun wrapHtmlInlineTag(tag: String, children: List<MdInline>): List<MdInline> {
    if (children.isEmpty()) return emptyList()
    return when (tag) {
        "b" -> listOf(MdInline.Strong(children))
        "i" -> listOf(MdInline.Emph(children))
        "s" -> listOf(MdInline.Strike(children))
        "u" -> listOf(MdInline.Underline(children))
        "mark" -> listOf(MdInline.Mark(children))
        "kbd" -> listOf(MdInline.CodeSpan(flattenInlineText(children)))
        else -> children // sup / sub 去掉裸标签，保留可读文本
    }
}

private fun inlinesFrom(
    node: Node?,
    math: List<String>,
    styles: InlineStyleRefs,
): List<MdInline> {
    val stack = ArrayDeque<Pair<String, MutableList<MdInline>>>()
    val root = mutableListOf<MdInline>()

    fun currentTarget(): MutableList<MdInline> = stack.lastOrNull()?.second ?: root

    var child = node?.firstChild
    while (child != null) {
        when (child) {
            is CmText -> currentTarget() += plainWithMath(child.literal.orEmpty(), math)
            is Code -> currentTarget() += MdInline.CodeSpan(child.literal.orEmpty())
            is Emphasis -> currentTarget() += MdInline.Emph(inlinesFrom(child, math, styles))
            is StrongEmphasis -> currentTarget() += MdInline.Strong(inlinesFrom(child, math, styles))
            is Strikethrough -> currentTarget() += MdInline.Strike(inlinesFrom(child, math, styles))
            is Link -> currentTarget() += MdInline.LinkSpan(child.destination.orEmpty(), inlinesFrom(child, math, styles))
            is Image -> {
                val alt = child.title.orEmpty().ifBlank { collectText(child) }
                currentTarget() += MdInline.ImageSpan(child.destination.orEmpty(), alt)
            }
            is SoftLineBreak -> currentTarget() += MdInline.LineBreak
            is HardLineBreak -> currentTarget() += MdInline.LineBreak
            is HtmlInline -> {
                val raw = child.literal.orEmpty().trim()
                val openMatch = HTML_OPEN_TAG_RE.matchEntire(raw)
                val closeMatch = HTML_CLOSE_TAG_RE.matchEntire(raw)
                when {
                    HTML_BR_RE.matches(raw) -> currentTarget() += MdInline.LineBreak
                    openMatch != null -> {
                        val normTag = normalizeHtmlInlineTag(openMatch.groupValues[1])
                        stack.addLast(normTag to mutableListOf())
                    }
                    closeMatch != null -> {
                        val normTag = normalizeHtmlInlineTag(closeMatch.groupValues[1])
                        val matchIdx = stack.indexOfLast { it.first == normTag }
                        if (matchIdx >= 0) {
                            while (stack.size - 1 > matchIdx) {
                                val (unclosedTag, inner) = stack.removeLast()
                                currentTarget() += wrapHtmlInlineTag(unclosedTag, mergePlain(inner))
                            }
                            val (_, inner) = stack.removeLast()
                            currentTarget() += wrapHtmlInlineTag(normTag, mergePlain(inner))
                        }
                    }
                    else -> currentTarget() += MdInline.Plain(bareText(child.literal))
                }
            }
            else -> currentTarget() += inlinesFrom(child, math, styles)
        }
        child = child.next
    }
    while (stack.isNotEmpty()) {
        val (unclosedTag, inner) = stack.removeLast()
        currentTarget() += wrapHtmlInlineTag(unclosedTag, mergePlain(inner))
    }
    return mergePlain(root)
}

/** 无参占位，避免 inlinesFrom 的签名被样式对象污染。 */
private class InlineStyleRefs

private fun bareText(html: String?): String = html.orEmpty()

private fun collectText(node: Node): String {
    val sb = StringBuilder()
    var child = node.firstChild
    while (child != null) {
        if (child is CmText) sb.append(child.literal) else sb.append(collectText(child))
        child = child.next
    }
    return sb.toString()
}

private fun plainWithMath(
    text: String,
    math: List<String>,
): List<MdInline> {
    if (math.isEmpty() || !text.contains(MATH_OPEN)) return listOf(MdInline.Plain(text))
    val out = mutableListOf<MdInline>()
    var last = 0
    for (m in MATH_PLACEHOLDER.findAll(text)) {
        if (m.range.first > last) out += MdInline.Plain(text.substring(last, m.range.first))
        val idx = m.groupValues[1].toIntOrNull()
        val formula = idx?.let { math.getOrNull(it) }
        if (formula != null) out += MdInline.MathSpan(formula) else out += MdInline.Plain(m.value)
        last = m.range.last + 1
    }
    if (last < text.length) out += MdInline.Plain(text.substring(last))
    return out
}

private fun mergePlain(items: List<MdInline>): List<MdInline> {
    if (items.size < 2) return items
    val out = ArrayList<MdInline>(items.size)
    for (item in items) {
        val prev = out.lastOrNull()
        if (item is MdInline.Plain && prev is MdInline.Plain) {
            out[out.lastIndex] = MdInline.Plain(prev.text + item.text)
        } else {
            out += item
        }
    }
    return out
}

/**
 * 把通用块节点展开成渲染块列表。列表会带 [depth]，引用块会递归。
 */
private class BlockCollector(
    private val math: List<String>,
    private val blockMath: List<String>,
    private val styles: InlineStyleRefs,
    private val seenArtifactIds: MutableSet<String> = mutableSetOf(),
) {
    val blocks = mutableListOf<MdBlock>()
    var codeBlocks = 0
    private val artifactBlockIndex = mutableMapOf<String, Int>()

    private fun emitArtifactCard(
        artifactId: String,
        fallbackTitle: String? = null,
    ) {
        val key = artifactId.trim()
        if (key.isEmpty()) return
        val normalizedTitle = fallbackTitle?.trim()?.ifEmpty { null }
        if (!seenArtifactIds.add(key)) {
            val existingIdx = artifactBlockIndex[key]
            if (existingIdx != null && normalizedTitle != null) {
                val existing = blocks.getOrNull(existingIdx) as? MdBlock.ArtifactCardBlock
                if (existing != null && existing.fallbackTitle.isNullOrBlank()) {
                    blocks[existingIdx] = existing.copy(fallbackTitle = normalizedTitle)
                }
            }
            return
        }
        artifactBlockIndex[key] = blocks.size
        blocks += MdBlock.ArtifactCardBlock(artifactId = key, fallbackTitle = normalizedTitle)
    }

    fun walk(
        node: Node,
        depth: Int,
    ) {
        var child = node.firstChild
        while (child != null) {
            emit(child, depth)
            child = child.next
        }
    }

    private fun emit(
        node: Node,
        depth: Int,
    ) {
        when (node) {
            is Paragraph -> emitParagraph(node, depth)
            is Heading -> blocks += MdBlock.Heading(node.level, inlinesFrom(node, math, styles))
            is FencedCodeBlock -> emitFence(node.literal.orEmpty(), node.info.orEmpty().trim(), depth)
            is IndentedCodeBlock -> emitFence(node.literal.orEmpty(), "", depth)
            is HtmlBlock -> emitHtmlBlock(node.literal.orEmpty())
            is ThematicBreak -> blocks += MdBlock.Divider
            is BlockQuote -> {
                val inner = BlockCollector(math, blockMath, styles, seenArtifactIds)
                inner.walk(node, depth)
                inner.codeBlocks = 0
                val (callout, quoteBlocks) = extractCalloutFromQuoteBlocks(inner.blocks)
                blocks += MdBlock.QuoteBlock(quoteBlocks, callout = callout)
            }
            is BulletList -> emitList(node, depth, ordered = false, start = 1)
            is OrderedList -> emitList(node, depth, ordered = true, start = node.markerStartNumber ?: 1)
            is TableBlock -> emitTable(node)
            else -> walk(node, depth)
        }
    }

    private fun emitHtmlBlock(raw: String) {
        val body = raw.trim()
        if (body.isEmpty()) return
        parseArtifactCommentId(body)?.let { artId ->
            emitArtifactCard(artifactId = artId)
            return
        }
        // 忽略纯 HTML 注释，避免无端起 WebView 或渲染空块
        if (body.startsWith("<!--") && body.endsWith("-->")) return
        if (isHtmlOrSvgSnippet("", body)) {
            blocks += MdBlock.CodeBlock("html", body)
            codeBlocks++
        } else {
            blocks += MdBlock.Paragraph(listOf(MdInline.Plain(body)))
        }
    }

    private fun emitFence(
        code: String,
        lang: String,
        depth: Int,
    ) {
        val body = code.trimEnd('\n')
        if (body.isEmpty() && lang.isEmpty()) return
        val normalized = lang.substringBefore(' ').substringBefore(',').trim().lowercase()
        if (normalized == "apsis-artifact") {
            val meta = parseArtifactFenceMeta(lang.substringAfter(' ', ""))
            if (!meta.id.isNullOrBlank()) {
                emitArtifactCard(artifactId = meta.id, fallbackTitle = meta.title)
            } else {
                blocks +=
                    if (meta.kind == "mermaid") {
                        MdBlock.MermaidBlock(body)
                    } else {
                        MdBlock.CodeBlock(meta.kind, body)
                    }
                codeBlocks++
            }
            return
        }
        blocks +=
            if (normalized == "mermaid") {
                MdBlock.MermaidBlock(body)
            } else {
                MdBlock.CodeBlock(normalized, body)
            }
        codeBlocks++
    }

    private fun emitParagraph(
        node: Paragraph,
        depth: Int,
        isContinuation: Boolean = false,
    ) {
        // 独立块级公式占位符 → 还原成 MathBlock（走离线 KaTeX）
        val first = node.firstChild
        if (first is CmText && first.next == null) {
            val match = BLOCK_MATH_PLACEHOLDER.matchEntire(first.literal.orEmpty().trim())
            if (match != null) {
                val formula = match.groupValues[1].toIntOrNull()?.let { blockMath.getOrNull(it) }
                if (formula != null) {
                    blocks += MdBlock.MathBlock(formula)
                    return
                }
            }
        }

        // 独立成段的 [标题](apsis://artifact/art_xxx) → 提升为交互产物卡片
        if (first is Link && first.next == null) {
            val artId = parseArtifactSchemeId(first.destination.orEmpty())
            if (artId != null) {
                emitArtifactCard(
                    artifactId = artId,
                    fallbackTitle = collectText(first),
                )
                return
            }
        }

        // 段里只有一个图片（或若干个）→ 提升成图片块，让图片能占满宽度。
        val images = mutableListOf<MdBlock.ImageBlock>()
        var onlyImages = true
        var child = node.firstChild
        while (child != null) {
            if (child is Image) {
                images +=
                    MdBlock.ImageBlock(
                        url = child.destination.orEmpty(),
                        alt = child.title.orEmpty().ifBlank { collectText(child) },
                    )
            } else if (child is CmText && child.literal.isBlank()) {
                // 图片之间的空白忽略
            } else if (child is SoftLineBreak || child is HardLineBreak) {
                // 同上
            } else {
                onlyImages = false
            }
            child = child.next
        }
        if (onlyImages && images.isNotEmpty()) {
            blocks += images
            return
        }

        val inline = inlinesFrom(node, math, styles)
        if (inline.isNotEmpty()) {
            if (depth > 0) {
                blocks += MdBlock.ListItemBlock(
                    depth = depth - 1,
                    marker = if (isContinuation) "" else "•",
                    inline = inline,
                    ordered = false,
                    isContinuation = isContinuation,
                )
            } else {
                blocks += MdBlock.Paragraph(inline)
            }
        }
    }

    private fun emitList(
        node: Node,
        depth: Int,
        ordered: Boolean,
        start: Int,
    ) {
        var index = start
        var item = node.firstChild
        while (item != null) {
            if (item is ListItem) {
                val task = taskState(item)
                if (task != null) {
                    blocks += MdBlock.TaskItem(depth, task, inlinesFromListItem(item))
                } else {
                    val marker = if (ordered) "$index." else "•"
                    val inline = inlinesFromListItem(item)
                    if (inline.isNotEmpty()) {
                        blocks += MdBlock.ListItemBlock(depth, marker, inline, ordered)
                    }
                }
                // 列表项里的嵌套列表、代码块、引用块、表格
                var sub = item.firstChild
                var skippedFirstParagraph = false
                while (sub != null) {
                    when (sub) {
                        is Paragraph -> {
                            if (!skippedFirstParagraph) {
                                skippedFirstParagraph = true
                            } else {
                                emitParagraph(sub, depth + 1, isContinuation = true)
                            }
                            var inner = sub.firstChild
                            while (inner != null) {
                                if (inner is BulletList || inner is OrderedList) {
                                    emitList(inner, depth + 1, inner is OrderedList, (inner as? OrderedList)?.markerStartNumber ?: 1)
                                }
                                inner = inner.next
                            }
                        }
                        is BulletList, is OrderedList ->
                            emitList(sub, depth + 1, sub is OrderedList, (sub as? OrderedList)?.markerStartNumber ?: 1)
                        is FencedCodeBlock, is IndentedCodeBlock, is BlockQuote, is TableBlock ->
                            emit(sub, depth + 1)
                    }
                    sub = sub.next
                }
                index++
            }
            item = item.next
        }
    }

    private fun inlinesFromListItem(item: ListItem): List<MdInline> {
        var paragraph = item.firstChild
        while (paragraph != null && paragraph !is Paragraph) paragraph = paragraph.next
        return if (paragraph != null) {
            var child = paragraph.firstChild
            while (child != null && child is TaskListItemMarker) child = child.next
            if (child == null) emptyList() else inlinesFrom(paragraph, math, styles)
        } else {
            emptyList()
        }
    }

    private fun taskState(item: ListItem): Boolean? {
        // CommonMark TaskListItemsExtension 把 TaskListItemMarker 挂在 ListItem 的直接子节点上（Paragraph 之前），
        // 也兼容部分版本挂在首段子节点里的情况。
        var child = item.firstChild
        while (child != null) {
            if (child is TaskListItemMarker) return child.isChecked
            if (child is Paragraph) {
                var inner = child.firstChild
                while (inner != null) {
                    if (inner is TaskListItemMarker) return inner.isChecked
                    inner = inner.next
                }
                break
            }
            child = child.next
        }
        return null
    }

    private fun emitTable(node: TableBlock) {
        var headerCells: List<List<MdInline>> = emptyList()
        var headerAligns: List<MdTableAlign> = emptyList()
        val rows = mutableListOf<List<List<MdInline>>>()

        var section = node.firstChild
        while (section != null) {
            if (section is TableHead) {
                var row = section.firstChild
                while (row != null) {
                    if (row is TableRow) {
                        headerCells = cells(row)
                        headerAligns = cellAlignments(row)
                    }
                    row = row.next
                }
            } else if (section is TableRow) {
                rows += cells(section)
            } else {
                var row = section.firstChild
                while (row != null) {
                    if (row is TableRow) {
                        if (headerCells.isEmpty()) {
                            headerCells = cells(row)
                            headerAligns = cellAlignments(row)
                        } else {
                            rows += cells(row)
                        }
                    }
                    row = row.next
                }
            }
            section = section.next
        }
        if (headerCells.isNotEmpty()) {
            blocks += MdBlock.TableBlock(headerCells, rows, headerAligns)
        }
    }

    private fun cellAlignments(row: TableRow): List<MdTableAlign> {
        val out = mutableListOf<MdTableAlign>()
        var cell = row.firstChild
        while (cell != null) {
            if (cell is TableCell) {
                out +=
                    when (cell.alignment) {
                        TableCell.Alignment.CENTER -> MdTableAlign.CENTER
                        TableCell.Alignment.RIGHT -> MdTableAlign.RIGHT
                        else -> MdTableAlign.LEFT
                    }
            }
            cell = cell.next
        }
        return out
    }

    private fun cells(row: TableRow): List<List<MdInline>> {
        val out = mutableListOf<List<MdInline>>()
        var cell = row.firstChild
        while (cell != null) {
            if (cell is TableCell) out += inlinesFrom(cell, math, styles)
            cell = cell.next
        }
        return out
    }
}

private fun extractCalloutFromQuoteBlocks(
    blocks: List<MdBlock>,
): Pair<MdCalloutKind?, List<MdBlock>> {
    val first = blocks.firstOrNull() as? MdBlock.Paragraph ?: return null to blocks
    val firstInline = first.inline.firstOrNull() as? MdInline.Plain ?: return null to blocks
    val match = CALLOUT_TAG_RE.find(firstInline.text) ?: return null to blocks
    val kind =
        when (match.groupValues[1].uppercase()) {
            "NOTE" -> MdCalloutKind.NOTE
            "TIP" -> MdCalloutKind.TIP
            "IMPORTANT" -> MdCalloutKind.IMPORTANT
            "WARNING" -> MdCalloutKind.WARNING
            "CAUTION" -> MdCalloutKind.CAUTION
            else -> return null to blocks
        }
    val remainingFirstText = firstInline.text.substring(match.range.last + 1)
    val nextInlines = mutableListOf<MdInline>()
    if (remainingFirstText.isNotEmpty()) {
        nextInlines += MdInline.Plain(remainingFirstText)
    }
    nextInlines += first.inline.drop(1)
    while (nextInlines.firstOrNull() == MdInline.LineBreak) {
        nextInlines.removeAt(0)
    }
    val cleanedFirst =
        if (nextInlines.isEmpty()) {
            null
        } else {
            val head = nextInlines.first()
            if (head is MdInline.Plain && head.text.isBlank() && nextInlines.size == 1) {
                null
            } else {
                first.copy(inline = nextInlines)
            }
        }
    val rest = blocks.drop(1)
    val rebuilt = if (cleanedFirst != null) listOf(cleanedFirst) + rest else rest
    return kind to rebuilt
}

/** 解析入口：纯字符串 → 渲染块。 */
internal fun splitBlocks(markdown: String): List<MdBlock> {
    if (markdown.isBlank()) return emptyList()
    val sanitized = NextStepExtractor.stripNextStepComments(markdown)
    if (sanitized.isBlank()) return emptyList()
    val extracted = extractMath(sanitized)
    val styles = InlineStyleRefs()
    val collector = BlockCollector(extracted.inlineFormulas, extracted.blockFormulas, styles)
    val document = mdParser.parse(extracted.source)
    collector.walk(document, 0)

    // 流式：最后一个围栏没闭合时，把文档里最后那个代码/图表块标成「未收尾」。
    if (collector.codeBlocks > 0 && hasUnterminatedFence(markdown)) {
        val idx = collector.blocks.indexOfLast { it is MdBlock.CodeBlock || it is MdBlock.MermaidBlock }
        if (idx >= 0) {
            collector.blocks[idx] =
                when (val blk = collector.blocks[idx]) {
                    is MdBlock.CodeBlock -> blk.copy(isClosed = false)
                    is MdBlock.MermaidBlock -> blk.copy(isClosed = false)
                    else -> blk
                }
        }
    }
    return collector.blocks
}
internal fun peekCachedBlocks(markdown: String): List<MdBlock>? {
    if (markdown.length > MAX_CACHEABLE_MARKDOWN_CHARS) return null
    return synchronized(blocksCacheLock) { blocksCache[markdown] }
}

internal fun getCachedOrSplitBlocks(markdown: String): List<MdBlock> {
    if (markdown.length <= MAX_CACHEABLE_MARKDOWN_CHARS) {
        synchronized(blocksCacheLock) {
            blocksCache[markdown]?.let { return it }
        }
    }
    val blocks = runCatching { splitBlocks(markdown) }.getOrElse { emptyList() }
    if (markdown.length <= MAX_CACHEABLE_MARKDOWN_CHARS) {
        synchronized(blocksCacheLock) {
            val prev = blocksCache.put(markdown, blocks)
            if (prev == null) blocksCacheChars += markdown.length.coerceAtLeast(1)
            val it = blocksCache.entries.iterator()
            while (blocksCacheChars > MAX_BLOCKS_CACHE_CHARS && it.hasNext()) {
                val eldest = it.next()
                blocksCacheChars -= eldest.key.length.coerceAtLeast(1)
                it.remove()
            }
        }
    }
    return blocks
}

@Composable
private fun rememberMarkdownBlocks(
    text: String,
    isStreaming: Boolean = false,
): List<MdBlock>? {
    val motionScheduler = LocalMotionScheduler.current
    val cached = remember(text) { peekCachedBlocks(text) }
    var parsedText by remember { mutableStateOf(if (cached != null) text else "") }
    var parsedBlocks by remember { mutableStateOf(cached) }

    if (cached == null) {
        LaunchedEffect(text, isStreaming) {
            // 流式追加且已有前缀块兜底展示时，按调度器帧预算自适应防抖，避免每 token 全量重算 AST 与 GC 抖动
            if (isStreaming && parsedBlocks != null && parsedText.isNotEmpty() && text.startsWith(parsedText)) {
                val parseDelayMs = motionScheduler.recommendedMarkdownParseDelayMs(isStreaming = true)
                if (parseDelayMs > 0L) delay(parseDelayMs)
            }
            val lane = if (isStreaming) {
                KeyCodeWorkLane.INTERACTIVE_COMPUTE
            } else {
                KeyCodeWorkLane.BACKGROUND_COMPUTE
            }
            val next = KeyCodeThreadScheduler.Global.withLane(lane) { getCachedOrSplitBlocks(text) }
            parsedText = text
            parsedBlocks = next
        }
    }

    if (cached != null) return cached
    // 流式追加：上一帧的解析结果仍然是新文本的前缀时先顶着，避免逐字回落成纯文本。
    return if (parsedBlocks != null && parsedText.isNotEmpty() && text.startsWith(parsedText)) {
        parsedBlocks
    } else {
        null
    }
}

// ---------------------------------------------------------------------------------------------
// 行内渲染
// ---------------------------------------------------------------------------------------------

internal data class InlineColors(
    val text: Color,
    val link: Color,
    val code: Color,
    val codeBg: Color,
    val math: Color,
    val mathBg: Color,
    val codeFont: FontFamily = FontFamily.Monospace,
    val weightOffset: Int = 0,
    val inlineCodeFontSize: TextUnit = 13.sp,
    /** 可选复制态下省略行内代码/高亮两侧的 `\u2009` 窄空格填充，避免系统选词复制带出脏字符。 */
    val omitSelectionPadding: Boolean = false,
    /** 选字模式下适当拉宽行距，给水滴手柄留出上下空间避免压住相邻行文字。 */
    val lineHeightMultiplier: Float = 1.5f,
)

private const val MAX_INLINE_CACHE_ENTRIES = 512
private val inlineCacheLock = Any()
private val inlineCache =
    object : LinkedHashMap<String, AnnotatedString>(MAX_INLINE_CACHE_ENTRIES, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, AnnotatedString>?): Boolean =
            size > MAX_INLINE_CACHE_ENTRIES
    }

private fun inlineCacheKey(
    inlines: List<MdInline>,
    colors: InlineColors,
): String =
    buildString {
        append(colors.text.value).append('|').append(colors.link.value).append('|')
        append(colors.codeBg.value).append('|').append(colors.mathBg.value).append('|')
        append(colors.codeFont.hashCode()).append('|')
        append(colors.weightOffset).append('|').append(colors.inlineCodeFontSize.value).append('|')
        append(if (colors.omitSelectionPadding) '1' else '0').append('|')
        append(inlines.hashCode())
        append('|').append(inlines.size)
    }

private fun containsArtifactLink(inlines: List<MdInline>): Boolean =
    inlines.any { node ->
        when (node) {
            is MdInline.Plain ->
                node.text.contains("apsis://", ignoreCase = true) &&
                    BARE_URL.findAll(node.text).any { parseArtifactSchemeId(trimBalancedUrlEnd(it.value)) != null }
            is MdInline.LinkSpan -> parseArtifactSchemeId(node.url) != null || containsArtifactLink(node.children)
            is MdInline.Emph -> containsArtifactLink(node.children)
            is MdInline.Strong -> containsArtifactLink(node.children)
            is MdInline.Strike -> containsArtifactLink(node.children)
            is MdInline.Underline -> containsArtifactLink(node.children)
            is MdInline.Mark -> containsArtifactLink(node.children)
            else -> false
        }
    }

internal fun renderInline(
    inlines: List<MdInline>,
    colors: InlineColors,
    onOpenArtifact: ((String) -> Unit)? = null,
): AnnotatedString {
    if (onOpenArtifact != null && containsArtifactLink(inlines)) {
        return buildAnnotatedString { appendInlines(inlines, colors, onOpenArtifact) }
    }
    val key = inlineCacheKey(inlines, colors)
    synchronized(inlineCacheLock) {
        inlineCache[key]?.let { return it }
    }
    val rendered = buildAnnotatedString { appendInlines(inlines, colors, null) }
    synchronized(inlineCacheLock) {
        inlineCache[key] = rendered
    }
    return rendered
}

private fun AnnotatedString.Builder.appendInlines(
    inlines: List<MdInline>,
    colors: InlineColors,
    onOpenArtifact: ((String) -> Unit)? = null,
) {
    for (node in inlines) {
        when (node) {
            is MdInline.Plain -> appendWithBareLinks(node.text, colors, onOpenArtifact)
            is MdInline.CodeSpan -> {
                withStyle(
                    SpanStyle(
                        fontFamily = colors.codeFont,
                        fontSize = colors.inlineCodeFontSize,
                        background = colors.codeBg,
                        color = colors.code,
                    ),
                ) {
                    if (!colors.omitSelectionPadding) append("\u2009")
                    append(node.text)
                    if (!colors.omitSelectionPadding) append("\u2009")
                }
            }

            is MdInline.Emph -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { appendInlines(node.children, colors, onOpenArtifact) }
            is MdInline.Strong -> withStyle(SpanStyle(fontWeight = shiftFontWeight(FontWeight.SemiBold, colors.weightOffset))) { appendInlines(node.children, colors, onOpenArtifact) }
            is MdInline.Strike ->
                withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough)) {
                    appendInlines(node.children, colors, onOpenArtifact)
                }
            is MdInline.Underline ->
                withStyle(SpanStyle(textDecoration = TextDecoration.Underline)) {
                    appendInlines(node.children, colors, onOpenArtifact)
                }
            is MdInline.Mark ->
                withStyle(SpanStyle(background = colors.mathBg, color = colors.text)) {
                    if (!colors.omitSelectionPadding) append("\u2009")
                    appendInlines(node.children, colors, onOpenArtifact)
                    if (!colors.omitSelectionPadding) append("\u2009")
                }

            is MdInline.LinkSpan -> {
                val url = node.url
                val artId = parseArtifactSchemeId(url)
                if (artId != null && onOpenArtifact != null) {
                    withLink(
                        LinkAnnotation.Clickable(
                            tag = "artifact:$artId",
                            styles = TextLinkStyles(SpanStyle(color = colors.link, fontWeight = shiftFontWeight(FontWeight.SemiBold, colors.weightOffset))),
                            linkInteractionListener = { onOpenArtifact(artId) },
                        ),
                    ) {
                        appendInlines(node.children, colors, onOpenArtifact)
                    }
                } else if (url.isBlank()) {
                    appendInlines(node.children, colors, onOpenArtifact)
                } else {
                    val isSwarmLink = parseSwarmSidecarUri(url) != null
                    withLink(
                        LinkAnnotation.Url(
                            url,
                            TextLinkStyles(
                                SpanStyle(
                                    color = colors.link,
                                    fontWeight = shiftFontWeight(
                                        if (isSwarmLink) FontWeight.SemiBold else FontWeight.Medium,
                                        colors.weightOffset,
                                    ),
                                ),
                            ),
                        ),
                    ) {
                        appendInlines(node.children, colors, onOpenArtifact)
                    }
                }
            }

            is MdInline.ImageSpan -> {
                val label = node.alt.ifBlank { "图片" }
                withLink(
                    LinkAnnotation.Url(
                        node.url,
                        TextLinkStyles(SpanStyle(color = colors.link, fontWeight = shiftFontWeight(FontWeight.Medium, colors.weightOffset))),
                    ),
                ) {
                    append("🖼 ")
                    append(label)
                }
            }

            is MdInline.MathSpan ->
                withStyle(
                    SpanStyle(
                        fontStyle = FontStyle.Italic,
                        fontFamily = FontFamily.Serif,
                        color = colors.math,
                        background = colors.mathBg,
                    ),
                ) {
                    append(" ")
                    append(node.formula)
                    append(" ")
                }

            MdInline.LineBreak -> append('\n')
        }
    }
}

/** 裸链接（没有写成 `[text](url)` 的 URL）也变成可点链接，保留成对括号并直连产物卡片。 */
private fun AnnotatedString.Builder.appendWithBareLinks(
    text: String,
    colors: InlineColors,
    onOpenArtifact: ((String) -> Unit)? = null,
) {
    if (!text.contains("://")) {
        append(text)
        return
    }
    var last = 0
    for (m in BARE_URL.findAll(text)) {
        if (m.range.first > last) append(text.substring(last, m.range.first))
        val url = trimBalancedUrlEnd(m.value)
        if (url.isEmpty()) {
            append(m.value)
            last = m.range.last + 1
            continue
        }
        val artId = parseArtifactSchemeId(url)
        if (artId != null && onOpenArtifact != null) {
            withLink(
                LinkAnnotation.Clickable(
                    tag = "artifact:$artId",
                    styles = TextLinkStyles(SpanStyle(color = colors.link, fontWeight = shiftFontWeight(FontWeight.SemiBold, colors.weightOffset))),
                    linkInteractionListener = { onOpenArtifact(artId) },
                ),
            ) {
                append(url)
            }
        } else {
            val isSwarmLink = parseSwarmSidecarUri(url) != null
            withLink(
                LinkAnnotation.Url(
                    url,
                    TextLinkStyles(
                        SpanStyle(
                            color = colors.link,
                            fontWeight = if (isSwarmLink) shiftFontWeight(FontWeight.SemiBold, colors.weightOffset) else null,
                        ),
                    ),
                ),
            ) {
                append(url)
            }
        }
        val consumed = m.range.first + url.length
        if (consumed < m.range.last + 1) append(text.substring(consumed, m.range.last + 1))
        last = m.range.last + 1
    }
    if (last < text.length) append(text.substring(last))
}

// ---------------------------------------------------------------------------------------------
// 渲染
// ---------------------------------------------------------------------------------------------

@Composable
fun MarkdownView(
    text: String,
    modifier: Modifier = Modifier,
    wrapCode: Boolean = false,
    fontSize: TextUnit = 15.sp,
    onRunCode: ((String, String) -> Unit)? = null,
    selectable: Boolean = false,
    isStreaming: Boolean = false,
) {
    val blocks = rememberMarkdownBlocks(text, isStreaming = isStreaming)
    val palette = LocalKeyCodePalette.current
    val onSurface = MaterialTheme.colorScheme.onSurface
    val codeFont = LocalCodeFontFamily.current
    val weightOffset = LocalFontWeightOffset.current
    val inlineCodeSize = (fontSize.value * 0.88f).coerceIn(11f, 16f).sp
    val colors =
        remember(palette, onSurface, codeFont, weightOffset, inlineCodeSize, selectable) {
            InlineColors(
                text = onSurface,
                link = palette.accent,
                code = palette.codeText,
                codeBg = palette.groupedCard,
                math = palette.accent,
                mathBg = palette.accentSoft.copy(alpha = 0.45f),
                codeFont = codeFont,
                weightOffset = weightOffset,
                inlineCodeFontSize = inlineCodeSize,
                omitSelectionPadding = selectable,
                lineHeightMultiplier = if (selectable) 1.68f else 1.5f,
            )
        }

    if (blocks == null) {
        // 首帧保持廉价：解析在后台线程进行，下一帧换成正版。
        Text(
            text = text.trim(),
            modifier = modifier,
            color = colors.text,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontSize = fontSize,
                lineHeight = (fontSize.value * 1.5f).sp,
            ),
        )
        return
    }

    val content: @Composable () -> Unit = {
        Column(modifier = modifier) {
            MarkdownBlockList(
                blocks = blocks,
                fontSize = fontSize,
                wrapCode = wrapCode,
                onRunCode = onRunCode,
                isStreaming = isStreaming,
                colors = colors,
            )
        }
    }
    if (selectable) SelectionContainer { content() } else content()
}

private fun blockSpacingDp(
    prev: MdBlock,
    curr: MdBlock,
    compact: Boolean,
): Dp {
    val isPrevListLike = prev is MdBlock.ListItemBlock || prev is MdBlock.TaskItem
    val isCurrListLike = curr is MdBlock.ListItemBlock || curr is MdBlock.TaskItem
    val isHeavyPrev =
        prev is MdBlock.CodeBlock ||
            prev is MdBlock.TableBlock ||
            prev is MdBlock.QuoteBlock ||
            prev is MdBlock.MermaidBlock ||
            prev is MdBlock.MathBlock
    val isHeavyCurr =
        curr is MdBlock.CodeBlock ||
            curr is MdBlock.TableBlock ||
            curr is MdBlock.QuoteBlock ||
            curr is MdBlock.MermaidBlock ||
            curr is MdBlock.MathBlock
    return when {
        isPrevListLike && isCurrListLike -> if (compact) 3.dp else 4.dp
        prev is MdBlock.Heading -> if (compact) 4.dp else 6.dp
        curr is MdBlock.Heading && curr.level <= 2 -> if (compact) 8.dp else 12.dp
        isHeavyPrev || isHeavyCurr -> if (compact) 7.dp else 10.dp
        else -> if (compact) 6.dp else 9.dp
    }
}

@Composable
private fun MarkdownBlockList(
    blocks: List<MdBlock>,
    fontSize: TextUnit,
    wrapCode: Boolean,
    onRunCode: ((String, String) -> Unit)?,
    isStreaming: Boolean,
    colors: InlineColors,
    compact: Boolean = false,
) {
    val artifactHost = LocalArtifactHost.current
    blocks.forEachIndexed { index, block ->
        if (index > 0) {
            Spacer(Modifier.height(blockSpacingDp(blocks[index - 1], block, compact)))
        }
        when (block) {
            is MdBlock.Heading -> {
                val headingColor = if (block.level >= 5) colors.text.copy(alpha = 0.80f) else colors.text
                Column(
                    modifier = Modifier.fillMaxWidth().padding(top = if (block.level <= 2) 2.dp else 1.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = renderInline(block.inline, colors, artifactHost.onOpenArtifact),
                        style =
                            when (block.level) {
                                1 -> MaterialTheme.typography.titleMedium.copy(
                                    fontWeight = shiftFontWeight(FontWeight.Bold, colors.weightOffset),
                                    fontSize = (fontSize.value + 5f).sp,
                                    lineHeight = ((fontSize.value + 5f) * 1.32f).sp,
                                )
                                2 -> MaterialTheme.typography.titleSmall.copy(
                                    fontWeight = shiftFontWeight(FontWeight.Bold, colors.weightOffset),
                                    fontSize = (fontSize.value + 3f).sp,
                                    lineHeight = ((fontSize.value + 3f) * 1.35f).sp,
                                )
                                3 -> MaterialTheme.typography.bodyLarge.copy(
                                    fontWeight = shiftFontWeight(FontWeight.SemiBold, colors.weightOffset),
                                    fontSize = (fontSize.value + 1.5f).sp,
                                    lineHeight = ((fontSize.value + 1.5f) * 1.38f).sp,
                                )
                                else -> MaterialTheme.typography.bodyLarge.copy(
                                    fontWeight = shiftFontWeight(FontWeight.SemiBold, colors.weightOffset),
                                    fontSize = (fontSize.value + 0.5f).sp,
                                    lineHeight = ((fontSize.value + 0.5f) * 1.4f).sp,
                                )
                            },
                        color = headingColor,
                    )
                    if (block.level == 1 && !compact) {
                        HorizontalDivider(
                            thickness = 0.75.dp,
                            color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f),
                        )
                    }
                }
            }

            is MdBlock.Paragraph ->
                Text(
                    text = renderInline(block.inline, colors, artifactHost.onOpenArtifact),
                    style =
                        MaterialTheme.typography.bodyMedium.copy(
                            fontSize = fontSize,
                            lineHeight = (fontSize.value * colors.lineHeightMultiplier).sp,
                        ),
                    color = colors.text,
                )

            is MdBlock.ListItemBlock -> {
                val codeFont = colors.codeFont
                val displayMarker =
                    if (!block.ordered && !block.isContinuation && block.marker == "•") {
                        when (block.depth) {
                            0 -> "•"
                            1 -> "◦"
                            else -> "▪"
                        }
                    } else {
                        block.marker
                    }
                Row(
                    modifier = Modifier.padding(start = (block.depth * 14).dp),
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Text(
                        text = displayMarker,
                        style =
                            MaterialTheme.typography.bodyMedium.copy(
                                fontSize = fontSize,
                                lineHeight = (fontSize.value * (colors.lineHeightMultiplier - 0.05f)).sp,
                                fontFamily = if (block.ordered) codeFont else MaterialTheme.typography.bodyMedium.fontFamily,
                            ),
                        color = colors.link,
                        modifier = Modifier.widthIn(min = if (block.ordered) 24.dp else 14.dp),
                        textAlign = TextAlign.End,
                        maxLines = 1,
                        softWrap = false,
                    )
                    Text(
                        text = renderInline(block.inline, colors, artifactHost.onOpenArtifact),
                        style =
                            MaterialTheme.typography.bodyMedium.copy(
                                fontSize = fontSize,
                                lineHeight = (fontSize.value * (colors.lineHeightMultiplier - 0.05f)).sp,
                            ),
                        color = colors.text,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            is MdBlock.TaskItem -> MarkdownTaskRow(
                done = block.done,
                inline = block.inline,
                colors = colors,
                fontSize = fontSize,
                depth = block.depth,
            )

            is MdBlock.CodeBlock -> {
                val isSvg = isStandaloneSvgSnippet(block.lang, block.code)
                val isHtml = !isSvg && isHtmlOrSvgSnippet(block.lang, block.code)
                when {
                    isSvg && (!isStreaming || block.isClosed) ->
                        DiagramCard(kind = DiagramKind.SVG, source = block.code)
                    isHtml && (!isStreaming || block.isClosed) -> {
                        val saveFn = artifactHost.onSaveHtmlAsArtifact
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            HtmlPreviewBox(code = block.code, lang = block.lang, wrapCode = wrapCode)
                            if (saveFn != null) {
                                val palette = LocalKeyCodePalette.current
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.End,
                                ) {
                                    Text(
                                        text = "存为版本化页面产物",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                                        color = palette.accent,
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .background(palette.accentSoft)
                                            .clickable {
                                                val titleMatch = Regex("<title[^>]*>([^<]{1,60})</title>", RegexOption.IGNORE_CASE).find(block.code)
                                                val title = titleMatch?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotEmpty() } ?: "HTML 交互页面"
                                                saveFn(title, block.code)
                                            }
                                            .padding(horizontal = 10.dp, vertical = 4.dp),
                                    )
                                }
                            }
                        }
                    }
                    else ->
                        CodeFenceBox(lang = block.lang, code = block.code, wrapCode = wrapCode, onRunCode = onRunCode)
                }
            }

            is MdBlock.MermaidBlock ->
                if (!isStreaming || block.isClosed) {
                    DiagramCard(kind = DiagramKind.MERMAID, source = block.code)
                } else {
                    CodeFenceBox(lang = "mermaid", code = block.code, wrapCode = wrapCode, onRunCode = onRunCode)
                }

            is MdBlock.ArtifactCardBlock ->
                ArtifactRefCard(
                    artifactId = block.artifactId,
                    fallbackTitle = block.fallbackTitle,
                )

            MdBlock.Divider ->
                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 2.dp),
                    thickness = 0.8.dp,
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f),
                )

            is MdBlock.MathBlock -> MathFormulaBox(formula = block.formula, isDisplayMode = true)

            is MdBlock.QuoteBlock -> MarkdownQuoteBox(blocks = block.blocks, fontSize = fontSize, colors = colors, callout = block.callout)

            is MdBlock.TableBlock -> MarkdownTableBox(block = block, colors = colors)

            is MdBlock.ImageBlock -> MarkdownImageBlock(url = block.url, alt = block.alt)
        }
    }
}

@Composable
private fun MarkdownTaskRow(
    done: Boolean,
    inline: List<MdInline>,
    colors: InlineColors,
    fontSize: TextUnit,
    depth: Int,
) {
    val palette = LocalKeyCodePalette.current
    val artifactHost = LocalArtifactHost.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = (depth * 14).dp),
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(
            imageVector = if (done) Icons.Rounded.CheckBox else Icons.Rounded.CheckBoxOutlineBlank,
            contentDescription = if (done) "已完成" else "未完成",
            tint = if (done) palette.accent else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier =
                Modifier
                    .padding(top = 2.dp)
                    .size(16.dp),
        )
        Text(
            text = renderInline(inline, colors, artifactHost.onOpenArtifact),
            style =
                MaterialTheme.typography.bodyMedium.copy(
                    fontSize = fontSize,
                    lineHeight = (fontSize.value * 1.45f).sp,
                ),
            color = if (done) colors.text.copy(alpha = 0.55f) else colors.text,
            textDecoration = if (done) TextDecoration.LineThrough else null,
            modifier = Modifier.weight(1f),
        )
    }
}

/** 引用块与 GitHub Callout：使用 drawBehind 绘制贯通全高的圆角左饰条，避免 IntrinsicSize 与嵌套代码块/表格冲突。 */
@Composable
private fun MarkdownQuoteBox(
    blocks: List<MdBlock>,
    fontSize: TextUnit,
    colors: InlineColors,
    callout: MdCalloutKind? = null,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    val shape = RoundedCornerShape(10.dp)
    val accentColor =
        when (callout) {
            MdCalloutKind.NOTE -> palette.accent
            MdCalloutKind.TIP -> palette.success
            MdCalloutKind.IMPORTANT -> Color(0xFFA78BFA)
            MdCalloutKind.WARNING -> palette.warning
            MdCalloutKind.CAUTION -> palette.danger
            null -> palette.accent.copy(alpha = 0.85f)
        }
    val bgColor =
        if (callout != null) {
            accentColor.copy(alpha = 0.12f)
        } else {
            palette.accentSoft.copy(alpha = 0.20f)
        }
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .clip(shape)
                .background(bgColor)
                .drawBehind {
                    val barWidth = 3.5.dp.toPx()
                    val vPad = 6.dp.toPx()
                    val barHeight = (size.height - vPad * 2f).coerceAtLeast(0f)
                    drawRoundRect(
                        color = accentColor,
                        topLeft = Offset(0f, vPad),
                        size = Size(barWidth, barHeight),
                        cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f),
                    )
                }
                .padding(start = 14.dp, end = 12.dp, top = 9.dp, bottom = 9.dp),
    ) {
        if (callout != null) {
            val icon =
                when (callout) {
                    MdCalloutKind.NOTE -> Icons.Rounded.Info
                    MdCalloutKind.TIP -> Icons.Rounded.Lightbulb
                    MdCalloutKind.IMPORTANT -> Icons.Rounded.PriorityHigh
                    MdCalloutKind.WARNING -> Icons.Rounded.WarningAmber
                    MdCalloutKind.CAUTION -> Icons.Rounded.ErrorOutline
                }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                modifier = Modifier.padding(bottom = if (blocks.isNotEmpty()) 5.dp else 0.dp),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = callout.label,
                    tint = accentColor,
                    modifier = Modifier.size(15.dp),
                )
                Text(
                    text = callout.label,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = shiftFontWeight(FontWeight.Bold, colors.weightOffset),
                    ),
                    color = accentColor,
                )
            }
        }
        MarkdownBlockList(
            blocks = blocks,
            fontSize = (fontSize.value - 0.5f).sp,
            wrapCode = true,
            onRunCode = null,
            isStreaming = false,
            colors = colors.copy(text = colors.text.copy(alpha = 0.94f)),
            compact = true,
        )
    }
}

internal fun estimateCellVisualLength(text: String): Float {
    var total = 0f
    for (ch in text.trim()) {
        total += if (ch.code > 0x2E7F) 1.8f else 1.0f
    }
    return total
}

internal fun computeMarkdownTableColumnWidthsDp(
    headers: List<String>,
    rows: List<List<String>>,
): List<Int> {
    val colCount = maxOf(headers.size, rows.maxOfOrNull { it.size } ?: 0)
    if (colCount <= 0) return emptyList()
    return List(colCount) { col ->
        var maxVisual = estimateCellVisualLength(headers.getOrNull(col).orEmpty())
        for (row in rows) {
            val v = estimateCellVisualLength(row.getOrNull(col).orEmpty())
            if (v > maxVisual) maxVisual = v
        }
        (maxVisual * 7.8f + 28f).roundToInt().coerceIn(76, 224)
    }
}

internal fun computeExpandedTableColumnWidthsDp(
    colWidths: List<Int>,
    availableWidthDp: Int,
): List<Int> {
    if (colWidths.isEmpty() || availableWidthDp <= 0) return colWidths
    val dividers = (colWidths.size - 1).coerceAtLeast(0)
    val usable = (availableWidthDp - dividers).coerceAtLeast(0)
    val naturalSum = colWidths.sum()
    if (naturalSum <= 0 || naturalSum >= usable) return colWidths
    val extra = usable - naturalSum
    val result = colWidths.toMutableList()
    var distributed = 0
    for (i in colWidths.indices) {
        val share = if (i == colWidths.lastIndex) {
            extra - distributed
        } else {
            (extra.toFloat() * colWidths[i] / naturalSum).toInt()
        }
        result[i] = colWidths[i] + share
        distributed += share
    }
    return result
}

internal fun formatTableAsMarkdown(
    headers: List<String>,
    rows: List<List<String>>,
    alignments: List<MdTableAlign> = emptyList(),
): String {
    val colCount = maxOf(headers.size, rows.maxOfOrNull { it.size } ?: 0)
    if (colCount <= 0) return ""
    fun sanitize(cell: String): String =
        cell.replace("\r\n", " ").replace("\n", " ").replace("|", "\\|").trim()
    val sb = StringBuilder()
    sb.append("| ")
    for (c in 0 until colCount) {
        if (c > 0) sb.append(" | ")
        sb.append(sanitize(headers.getOrNull(c).orEmpty()))
    }
    sb.append(" |\n|")
    for (c in 0 until colCount) {
        val align = alignments.getOrNull(c)
        val sep =
            if (alignments.isEmpty()) {
                " --- |"
            } else {
                when (align) {
                    MdTableAlign.CENTER -> " :---: |"
                    MdTableAlign.RIGHT -> " ---: |"
                    else -> " :--- |"
                }
            }
        sb.append(sep)
    }
    for (row in rows) {
        sb.append("\n| ")
        for (c in 0 until colCount) {
            if (c > 0) sb.append(" | ")
            sb.append(sanitize(row.getOrNull(c).orEmpty()))
        }
        sb.append(" |")
    }
    return sb.toString()
}

internal fun formatTableAsTsv(
    headers: List<String>,
    rows: List<List<String>>,
): String {
    val colCount = maxOf(headers.size, rows.maxOfOrNull { it.size } ?: 0)
    if (colCount <= 0) return ""
    fun sanitize(cell: String): String =
        cell.replace("\r\n", " ").replace("\n", " ").replace("\t", " ").trim()
    val lines = mutableListOf<String>()
    lines += (0 until colCount).joinToString("\t") { sanitize(headers.getOrNull(it).orEmpty()) }
    for (row in rows) {
        lines += (0 until colCount).joinToString("\t") { sanitize(row.getOrNull(it).orEmpty()) }
    }
    return lines.joinToString("\n")
}

private fun flattenInlineText(inlines: List<MdInline>): String =
    buildString {
        for (node in inlines) {
            when (node) {
                is MdInline.Plain -> append(node.text)
                is MdInline.CodeSpan -> append(node.text)
                is MdInline.Emph -> append(flattenInlineText(node.children))
                is MdInline.Strong -> append(flattenInlineText(node.children))
                is MdInline.Strike -> append(flattenInlineText(node.children))
                is MdInline.Underline -> append(flattenInlineText(node.children))
                is MdInline.Mark -> append(flattenInlineText(node.children))
                is MdInline.LinkSpan -> append(flattenInlineText(node.children))
                is MdInline.ImageSpan -> append(node.alt.ifBlank { node.url })
                is MdInline.MathSpan -> append(node.formula)
                MdInline.LineBreak -> append(' ')
            }
        }
    }

@Composable
private fun MarkdownTableBox(
    block: MdBlock.TableBlock,
    colors: InlineColors,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    val artifactHost = LocalArtifactHost.current
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val shape = RoundedCornerShape(12.dp)

    val plainHeaders = remember(block.headers) { block.headers.map { flattenInlineText(it) } }
    val plainRows = remember(block.rows) { block.rows.map { r -> r.map { flattenInlineText(it) } } }
    val baseColWidths = remember(plainHeaders, plainRows) {
        computeMarkdownTableColumnWidthsDp(plainHeaders, plainRows)
    }
    val colCount = baseColWidths.size
    var copiedKind by remember(block) { mutableStateOf<String?>(null) }

    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .clip(shape)
                .background(palette.groupedCard)
                .border(0.75.dp, palette.separator, shape),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.cardAlt.copy(alpha = 0.88f))
                .padding(start = 12.dp, end = 6.dp, top = 5.dp, bottom = 5.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "${colCount} 列 · ${block.rows.size} 行",
                style = MaterialTheme.typography.labelSmall,
                color = palette.mutedText,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(7.dp))
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            copyPlainTextToClipboard(
                                context,
                                formatTableAsTsv(plainHeaders, plainRows),
                                label = "Table TSV",
                                toastMessage = "已复制 TSV（可直接粘贴到表格）",
                            )
                            copiedKind = "tsv"
                            scope.launch {
                                delay(1500L)
                                if (copiedKind == "tsv") copiedKind = null
                            }
                        }
                        .padding(horizontal = 7.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    if (copiedKind == "tsv") {
                        Icon(Icons.Rounded.Check, contentDescription = "已复制 TSV", tint = palette.success, modifier = Modifier.size(12.dp))
                    }
                    Text(
                        text = if (copiedKind == "tsv") "已复制" else "TSV",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                        color = if (copiedKind == "tsv") palette.success else palette.mutedText,
                    )
                }
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(7.dp))
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            copyPlainTextToClipboard(
                                context,
                                formatTableAsMarkdown(plainHeaders, plainRows, block.alignments),
                                label = "Table Markdown",
                                toastMessage = "已复制 Markdown 表格",
                            )
                            copiedKind = "md"
                            scope.launch {
                                delay(1500L)
                                if (copiedKind == "md") copiedKind = null
                            }
                        }
                        .padding(horizontal = 7.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (copiedKind == "md") {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = "已复制",
                            tint = palette.success,
                            modifier = Modifier.size(13.dp),
                        )
                        Text(
                            text = "已复制",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                            color = palette.success,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.ContentCopy,
                            contentDescription = "复制表格",
                            tint = palette.secondaryText,
                            modifier = Modifier.size(12.dp),
                        )
                        Text(
                            text = "复制表格",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                            color = palette.secondaryText,
                        )
                    }
                }
            }
        }
        HorizontalDivider(color = palette.separator, thickness = 0.75.dp)

        // BoxWithConstraints 必须放在 horizontalScroll 外侧以获取有限视口宽度，按比例铺满窄表避免右侧留白
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val availableWidthDp = maxWidth.value.roundToInt()
            val colWidths = remember(baseColWidths, availableWidthDp) {
                computeExpandedTableColumnWidthsDp(baseColWidths, availableWidthDp)
            }
            val tableGridWidth = (colWidths.sum() + (colCount - 1).coerceAtLeast(0)).dp

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
            ) {
                Row(
                    modifier = Modifier
                        .width(tableGridWidth)
                        .height(IntrinsicSize.Min)
                        .background(palette.cardAlt.copy(alpha = 0.55f)),
                ) {
                    for (c in 0 until colCount) {
                        val cellInlines = block.headers.getOrNull(c).orEmpty()
                        val colAlign = block.alignments.getOrNull(c) ?: MdTableAlign.LEFT
                        val boxAlign =
                            when (colAlign) {
                                MdTableAlign.CENTER -> Alignment.Center
                                MdTableAlign.RIGHT -> Alignment.CenterEnd
                                MdTableAlign.LEFT -> Alignment.CenterStart
                            }
                        val txtAlign =
                            when (colAlign) {
                                MdTableAlign.CENTER -> TextAlign.Center
                                MdTableAlign.RIGHT -> TextAlign.End
                                MdTableAlign.LEFT -> TextAlign.Start
                            }
                        Box(
                            modifier = Modifier
                                .width(colWidths[c].dp)
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            contentAlignment = boxAlign,
                        ) {
                            Text(
                                text = renderInline(cellInlines, colors.copy(text = palette.foreground), artifactHost.onOpenArtifact),
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                textAlign = txtAlign,
                                color = palette.foreground,
                            )
                        }
                        if (c < colCount - 1) {
                            VerticalDivider(
                                modifier = Modifier.fillMaxHeight(),
                                thickness = 0.5.dp,
                                color = palette.separator.copy(alpha = 0.45f),
                            )
                        }
                    }
                }
                HorizontalDivider(
                    modifier = Modifier.width(tableGridWidth),
                    color = palette.separator,
                    thickness = 1.dp,
                )
                block.rows.forEachIndexed { idx, row ->
                    Row(
                        modifier = Modifier
                            .width(tableGridWidth)
                            .height(IntrinsicSize.Min)
                            .background(if (idx % 2 == 1) palette.cardAlt.copy(alpha = 0.35f) else Color.Transparent),
                    ) {
                        for (c in 0 until colCount) {
                            val cellInlines = row.getOrNull(c).orEmpty()
                            val colAlign = block.alignments.getOrNull(c) ?: MdTableAlign.LEFT
                            val boxAlign =
                                when (colAlign) {
                                    MdTableAlign.CENTER -> Alignment.Center
                                    MdTableAlign.RIGHT -> Alignment.CenterEnd
                                    MdTableAlign.LEFT -> Alignment.CenterStart
                                }
                            val txtAlign =
                                when (colAlign) {
                                    MdTableAlign.CENTER -> TextAlign.Center
                                    MdTableAlign.RIGHT -> TextAlign.End
                                    MdTableAlign.LEFT -> TextAlign.Start
                                }
                            Box(
                                modifier = Modifier
                                    .width(colWidths[c].dp)
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                contentAlignment = boxAlign,
                            ) {
                                Text(
                                    text = renderInline(cellInlines, colors.copy(text = palette.secondaryText), artifactHost.onOpenArtifact),
                                    style = MaterialTheme.typography.bodySmall,
                                    textAlign = txtAlign,
                                    color = palette.secondaryText,
                                )
                            }
                            if (c < colCount - 1) {
                                VerticalDivider(
                                    modifier = Modifier.fillMaxHeight(),
                                    thickness = 0.5.dp,
                                    color = palette.separator.copy(alpha = 0.32f),
                                )
                            }
                        }
                    }
                    if (idx < block.rows.lastIndex) {
                        HorizontalDivider(
                            modifier = Modifier.width(tableGridWidth),
                            color = palette.separator.copy(alpha = 0.5f),
                            thickness = 0.5.dp,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Markdown 图片：走 Coil 异步加载，点开全屏查看。
 * 失败时退化成一条带链接的提示，而不是留一块空白。
 */
@Composable
private fun MarkdownImageBlock(
    url: String,
    alt: String,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    val uriHandler = LocalUriHandler.current
    val density = LocalDensity.current.density
    val shape = RoundedCornerShape(12.dp)
    var showFull by remember(url) { mutableStateOf(false) }
    var failed by remember(url) { mutableStateOf(false) }
    var loading by remember(url) { mutableStateOf(true) }
    var intrinsicWidthDp by remember(url) { mutableStateOf<Float?>(null) }
    var intrinsicHeightDp by remember(url) { mutableStateOf<Float?>(null) }

    val wDp = intrinsicWidthDp
    val hDp = intrinsicHeightDp
    val isCompactBadgeOrIcon =
        !failed && wDp != null && hDp != null && (wDp <= 140f || (hDp <= 48f && wDp <= 320f))

    Box(
        modifier =
            modifier
                .then(
                    if (isCompactBadgeOrIcon) {
                        Modifier.wrapContentWidth()
                    } else {
                        Modifier.fillMaxWidth()
                    },
                )
                .clip(if (isCompactBadgeOrIcon) RoundedCornerShape(8.dp) else shape)
                .background(if (isCompactBadgeOrIcon) Color.Transparent else palette.groupedCard)
                .then(
                    if (isCompactBadgeOrIcon) {
                        Modifier
                    } else {
                        Modifier.border(1.dp, palette.separator, shape)
                    },
                )
                .clickable {
                    if (failed) {
                        runCatching { uriHandler.openUri(url) }
                    } else {
                        showFull = true
                    }
                }
                .padding(if (failed) 12.dp else 0.dp),
    ) {
        if (failed) {
            Text(
                text = "图片加载失败 · 点击打开链接\n$url",
                style = MaterialTheme.typography.bodySmall.copy(textDecoration = TextDecoration.Underline),
                color = palette.accent,
            )
        } else {
            AsyncImage(
                model = url,
                contentDescription = alt.ifBlank { "图片" },
                contentScale = if (isCompactBadgeOrIcon) ContentScale.Fit else ContentScale.FillWidth,
                modifier =
                    if (isCompactBadgeOrIcon) {
                        Modifier
                            .width(wDp!!.coerceIn(24f, 320f).dp)
                            .height(hDp!!.coerceIn(18f, 140f).dp)
                    } else {
                        Modifier.fillMaxWidth()
                    },
                onLoading = { loading = true },
                onSuccess = { state ->
                    val sz = state.painter.intrinsicSize
                    if (sz.width.isFinite() && sz.width > 0f && sz.height.isFinite() && sz.height > 0f) {
                        intrinsicWidthDp = sz.width / density
                        intrinsicHeightDp = sz.height / density
                    }
                    loading = false
                },
                onError = {
                    loading = false
                    failed = true
                },
            )
            if (loading) {
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 72.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = palette.accent)
                }
            }
        }
    }

    if (showFull) {
        val context = LocalContext.current
        Dialog(
            onDismissRequest = { showFull = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            var scale by remember(url) { mutableStateOf(1f) }
            var offset by remember(url) { mutableStateOf(Offset.Zero) }

            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.96f))
                        .pointerInput(url) {
                            detectTransformGestures { _, pan, zoom, _ ->
                                val nextScale = (scale * zoom).coerceIn(1f, 5f)
                                scale = nextScale
                                offset = if (nextScale <= 1.01f) {
                                    Offset.Zero
                                } else {
                                    Offset(
                                        x = (offset.x + pan.x).coerceIn(-1200f, 1200f),
                                        y = (offset.y + pan.y).coerceIn(-1200f, 1200f),
                                    )
                                }
                            }
                        }
                        .pointerInput(url) {
                            detectTapGestures(
                                onDoubleTap = {
                                    if (scale > 1.2f) {
                                        scale = 1f
                                        offset = Offset.Zero
                                    } else {
                                        scale = 2.5f
                                    }
                                },
                                onTap = {
                                    if (scale <= 1.05f) showFull = false
                                },
                            )
                        },
                contentAlignment = Alignment.Center,
            ) {
                AsyncImage(
                    model = url,
                    contentDescription = alt.ifBlank { "图片" },
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(12.dp)
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                            translationX = offset.x
                            translationY = offset.y
                        },
                )
                Row(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .background(Color.Black.copy(alpha = 0.45f))
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = buildString {
                            append(alt.ifBlank { "图片预览" })
                            if (scale > 1.05f) append(" · ${String.format("%.1fx", scale)}")
                        },
                        style = MaterialTheme.typography.labelLarge,
                        color = Color.White,
                        maxLines = 1,
                        modifier = Modifier.weight(1f),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        IconButton(
                            onClick = {
                                copyPlainTextToClipboard(context, url, label = "Image URL", toastMessage = "已复制图片链接")
                            },
                        ) {
                            Icon(Icons.Rounded.ContentCopy, contentDescription = "复制链接", tint = Color.White)
                        }
                        IconButton(onClick = { showFull = false }) {
                            Icon(Icons.Rounded.Close, contentDescription = "关闭", tint = Color.White)
                        }
                    }
                }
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
    val scope = rememberCoroutineScope()
    var showPreview by remember { mutableStateOf(false) }
    var copiedRecently by remember(code) { mutableStateOf(false) }
    var localWrap by remember(wrapCode) { mutableStateOf(wrapCode) }
    val lines = remember(code) { code.lines() }
    val lineCount = lines.size
    val hasLongLine = remember(lines) { lines.any { it.length > 52 } }
    val isShellCmd = lang.lowercase().let { it == "bash" || it == "sh" || it == "zsh" || it == "shell" }
    val context = LocalContext.current
    val shape = RoundedCornerShape(14.dp)
    val palette = LocalKeyCodePalette.current

    val highlightColors = rememberHighlightColors(palette)
    val highlighted = remember(lang, code, highlightColors) { highlightCode(lang, code, highlightColors) }
    val codeStyle =
        MaterialTheme.typography.bodySmall.copy(
            fontFamily = LocalCodeFontFamily.current,
            lineHeight = 19.sp,
        )

    val dark = palette.canvas.luminance() < 0.18f
    val codeCardShape = RoundedCornerShape(11.dp)
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(codeCardShape)
                .background(if (dark) palette.codeBackground.copy(alpha = 0.86f) else palette.codeBackground)
                .then(
                    if (dark) {
                        Modifier
                    } else {
                        Modifier.border(0.6.dp, palette.separator.copy(alpha = 0.55f), codeCardShape)
                    },
                ),
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(start = 11.dp, end = 6.dp, top = 5.dp, bottom = 1.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                KcIcon(
                    resId = if (isShellCmd) R.drawable.ic_tree_terminal else R.drawable.ic_tree_file_read,
                    size = 12.5.dp,
                    tint = palette.mutedText.copy(alpha = 0.80f),
                )
                Text(
                    text = lang.ifEmpty { "code" }.lowercase(),
                    style =
                        MaterialTheme.typography.labelSmall.copy(
                            fontSize = 11.sp,
                            fontFamily = LocalCodeFontFamily.current,
                            fontWeight = FontWeight.Medium,
                        ),
                    color = palette.mutedText,
                )
                Text(
                    text = "· $lineCount 行",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                    color = palette.mutedText.copy(alpha = 0.72f),
                )
            }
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
                        modifier = Modifier.size(30.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = "在终端中运行",
                            tint = palette.accent,
                            modifier = Modifier.size(17.dp),
                        )
                    }
                }
                IconButton(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        localWrap = !localWrap
                    },
                    modifier = Modifier.size(28.dp),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.WrapText,
                        contentDescription = if (localWrap) "取消自动折行" else "自动折行",
                        tint = if (localWrap) palette.accent else palette.mutedText,
                        modifier = Modifier.size(15.dp),
                    )
                }
                if (lineCount > 6 || localWrap || hasLongLine) {
                    IconButton(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            showPreview = true
                        },
                        modifier = Modifier.size(28.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.OpenInFull,
                            contentDescription = "代码预览",
                            tint = palette.mutedText,
                            modifier = Modifier.size(15.dp),
                        )
                    }
                }
                Row(
                    modifier =
                        Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                copyPlainTextToClipboard(context, code, label = "Code", toastMessage = "已复制代码")
                                copiedRecently = true
                                scope.launch {
                                    delay(1600L)
                                    copiedRecently = false
                                }
                            }
                            .padding(horizontal = 7.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (copiedRecently) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = "已复制",
                            tint = palette.success,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = "已复制",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                            color = palette.success,
                        )
                    } else {
                        KcIcon(
                            resId = R.drawable.ic_kc_copy,
                            contentDescription = "复制代码",
                            tint = palette.mutedText,
                            size = 13.5.dp,
                        )
                        Text(
                            text = "复制",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                            color = palette.mutedText,
                        )
                    }
                }
            }
        }

        // 行号只在「不折行 + 足够长」时出现：折行会让行号与代码错位，不如不显示。
        // 严格将 TextLayoutResult 的读取延迟到 drawBehind 阶段，杜绝 onTextLayout 反向写入触发二次布局与整块重组。
        val showGutter = !localWrap && lineCount >= 3
        val scroll = rememberScrollState()
        val density = LocalDensity.current
        val codeLayoutState = remember(code, localWrap) { mutableStateOf<TextLayoutResult?>(null) }
        val gutterWidth = when {
            !showGutter -> 0.dp
            lineCount < 100 -> 28.dp
            lineCount < 1000 -> 36.dp
            else -> 44.dp
        }
        val separatorColor = palette.separator.copy(alpha = 0.5f)
        val gutterPaint = remember(palette, density) {
            android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                textAlign = android.graphics.Paint.Align.RIGHT
                typeface = android.graphics.Typeface.MONOSPACE
                textSize = with(density) { 11.sp.toPx() }
                color = palette.mutedText.copy(alpha = 0.55f).toArgb()
            }
        }
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .then(if (localWrap) Modifier else Modifier.horizontalScroll(scroll))
                    .padding(vertical = 10.dp)
                    .then(
                        if (showGutter) {
                            Modifier.drawBehind {
                                val gutterPx = gutterWidth.toPx()
                                val dividerPx = 1.dp.toPx()
                                drawRect(
                                    color = separatorColor,
                                    topLeft = Offset(gutterPx, 0f),
                                    size = Size(dividerPx, size.height),
                                )
                                val layout = codeLayoutState.value ?: return@drawBehind
                                val rightX = gutterPx - 8.dp.toPx()
                                val count = minOf(lineCount, layout.lineCount)
                                for (i in 0 until count) {
                                    drawContext.canvas.nativeCanvas.drawText(
                                        "${i + 1}",
                                        rightX,
                                        layout.getLineBaseline(i),
                                        gutterPaint,
                                    )
                                }
                            }
                        } else {
                            Modifier
                        },
                    ),
        ) {
            Text(
                text = highlighted ?: AnnotatedString(code),
                style = codeStyle,
                color = palette.codeText,
                softWrap = localWrap,
                onTextLayout = if (showGutter) {
                    { codeLayoutState.value = it }
                } else {
                    {}
                },
                modifier =
                    Modifier
                        .padding(start = if (showGutter) gutterWidth + 11.dp else 12.dp, end = 12.dp)
                        .widthIn(min = 0.dp),
            )
        }
    }

    if (showPreview) {
        CodePreviewSheet(
            lang = lang,
            code = code,
            initialWrapLines = localWrap,
            onDismiss = { showPreview = false },
        )
    }
}
