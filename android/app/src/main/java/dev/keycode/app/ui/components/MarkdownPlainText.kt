package dev.keycode.app.ui.components

/**
 * 把 Markdown 压成「适合贴进聊天软件」的纯文本。
 *
 * 场景：回复里带 `##`、`**粗体**`、反引号、代码围栏标记时，直接粘到微信/QQ 里
 * 满屏标记符号很难看。先保护围栏代码块，再做语义无损的排版降级，确保代码里的
 * `# 注释`、`__init__`、`*ptr`、`` `template` `` 绝不会被正则误伤。
 */
object MarkdownPlainText {
    private const val CODE_PLACEHOLDER_PREFIX = "\uE010CODE_"
    private const val CODE_PLACEHOLDER_SUFFIX = "\uE011"
    private const val INLINE_CODE_PLACEHOLDER_PREFIX = "\uE012ICODE_"
    private const val INLINE_CODE_PLACEHOLDER_SUFFIX = "\uE013"

    private val HEADING = Regex("""^[ \t]{0,3}#{1,6}[ \t]+""", RegexOption.MULTILINE)
    private val CALLOUT = Regex(
        """^[ \t]{0,3}>[ \t]?\[!(NOTE|TIP|IMPORTANT|WARNING|CAUTION)\][ \t]*$""",
        setOf(RegexOption.MULTILINE, RegexOption.IGNORE_CASE),
    )
    private val BLOCKQUOTE = Regex("""^[ \t]{0,3}>[ \t]?""", RegexOption.MULTILINE)
    private val TASK_DONE = Regex("""^([ \t]*)[-*+][ \t]+\[[xX]\][ \t]+""", RegexOption.MULTILINE)
    private val TASK_OPEN = Regex("""^([ \t]*)[-*+][ \t]+\[ \][ \t]+""", RegexOption.MULTILINE)
    private val LIST_STAR = Regex("""^([ \t]*)[-*+][ \t]+""", RegexOption.MULTILINE)
    private val HR = Regex("""^[ \t]{0,3}(?:-{3,}|\*{3,}|_{3,})[ \t]*$""", RegexOption.MULTILINE)
    private val TABLE_RULE = Regex(
        """^[ \t]*\|?(?:[ \t]*:?-+:?[ \t]*\|)+[ \t]*(?::?-+:?[ \t]*\|?)?[ \t]*(?:\n|\z)""",
        RegexOption.MULTILINE,
    )
    private val TABLE_ROW = Regex("""^[ \t]*\|(.+)\|[ \t]*$""", RegexOption.MULTILINE)
    private val BR_TAG = Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE)
    private val INLINE_HTML_TAG = Regex(
        """</?(?:b|strong|i|em|s|del|ins|u|mark|kbd|code|sup|sub|small|span)(?:\s[^>]*)?>""",
        RegexOption.IGNORE_CASE,
    )
    private val IMAGE = Regex("""!\[([^\]\n]{0,120})\]\(([^)\s]{0,500})\)""")
    private val LINK = Regex("""\[([^\]\n]{0,200})\]\(([^)\s]{0,500})\)""")
    private val STRIKE = Regex("""~~(.{1,300}?)~~""")
    private val BOLD_STAR = Regex("""\*\*(.{1,300}?)\*\*""")
    private val BOLD_UNDER = Regex("""__(.{1,300}?)__""")
    private val ITALIC_STAR = Regex("""(?<![\w*])\*(?!\s)(.{1,300}?)(?<!\s)\*(?![\w*])""")
    private val ITALIC_UNDER = Regex("""(?<![\w_])_(?!\s)(.{1,300}?)(?<!\s)_(?![\w_])""")
    private val INLINE_CODE = Regex("""`([^`\n]{1,400})`""")
    private val MANY_BLANK = Regex("""\n{3,}""")

    private val CALLOUT_LABELS = mapOf(
        "NOTE" to "【说明】",
        "TIP" to "【提示】",
        "IMPORTANT" to "【重要】",
        "WARNING" to "【注意】",
        "CAUTION" to "【警告】",
    )

    private fun extractAndProtectFences(source: String): Pair<String, List<String>> {
        val lines = source.replace("\r\n", "\n").replace('\r', '\n').split('\n')
        val out = StringBuilder(source.length)
        val savedBlocks = mutableListOf<String>()

        var inFence = false
        var fenceChar = '`'
        var fenceLen = 0
        val codeBuf = StringBuilder()

        fun flushCode() {
            val body = codeBuf.toString().trimEnd('\n')
            val idx = savedBlocks.size
            savedBlocks += body
            if (out.isNotEmpty() && out.last() != '\n') out.append('\n')
            out.append(CODE_PLACEHOLDER_PREFIX).append(idx).append(CODE_PLACEHOLDER_SUFFIX)
            codeBuf.clear()
        }

        for (line in lines) {
            if (!inFence) {
                val lead = line.indexOfFirst { it != ' ' }
                if (lead in 0..3) {
                    val trimmed = line.substring(lead)
                    val first = trimmed.firstOrNull()
                    if (first == '`' || first == '~') {
                        var run = 0
                        while (run < trimmed.length && trimmed[run] == first) run++
                        if (run >= 3) {
                            val info = trimmed.substring(run).trim()
                            if (!(first == '`' && info.contains('`'))) {
                                inFence = true
                                fenceChar = first
                                fenceLen = run
                                codeBuf.clear()
                                continue
                            }
                        }
                    }
                }
                if (out.isNotEmpty()) out.append('\n')
                out.append(line)
            } else {
                val lead = line.indexOfFirst { it != ' ' }
                val isClosing =
                    if (lead in 0..3) {
                        val trimmed = line.substring(lead)
                        if (trimmed.length >= fenceLen && trimmed.firstOrNull() == fenceChar) {
                            var run = 0
                            while (run < trimmed.length && trimmed[run] == fenceChar) run++
                            run >= fenceLen && trimmed.substring(run).isBlank()
                        } else {
                            false
                        }
                    } else {
                        false
                    }
                if (isClosing) {
                    flushCode()
                    inFence = false
                } else {
                    codeBuf.append(line).append('\n')
                }
            }
        }
        if (inFence) flushCode()
        return out.toString() to savedBlocks
    }

    private fun cleanTableRow(inner: String): String {
        val cells = mutableListOf<String>()
        val cur = StringBuilder()
        var i = 0
        while (i < inner.length) {
            val ch = inner[i]
            if (ch == '\\' && i + 1 < inner.length && inner[i + 1] == '|') {
                cur.append('|')
                i += 2
            } else if (ch == '|') {
                cells += cur.toString().trim()
                cur.clear()
                i++
            } else {
                cur.append(ch)
                i++
            }
        }
        cells += cur.toString().trim()
        return cells.joinToString("  |  ")
    }

    fun convert(markdown: String): String {
        if (markdown.isBlank()) return ""
        val stripped = NextStepExtractor.stripNextStepComments(markdown)
        val (protected, codeBlocks) = extractAndProtectFences(stripped)
        val inlineCodes = mutableListOf<String>()
        var text =
            INLINE_CODE.replace(protected) { m ->
                val idx = inlineCodes.size
                inlineCodes += m.groupValues[1]
                "$INLINE_CODE_PLACEHOLDER_PREFIX$idx$INLINE_CODE_PLACEHOLDER_SUFFIX"
            }

        // 换行标签、内联 HTML 标签与图片/链接（图片语法是链接超集，先吃掉 `![]()`）
        text = BR_TAG.replace(text, "\n")
        text = INLINE_HTML_TAG.replace(text, "")
        text = IMAGE.replace(text) { m -> m.groupValues[1].ifBlank { "图片" } }
        text =
            LINK.replace(text) { m ->
                val label = m.groupValues[1].trim()
                val url = m.groupValues[2].trim()
                when {
                    label.isEmpty() -> url
                    label == url -> url
                    else -> "$label（$url）"
                }
            }
        text = TABLE_RULE.replace(text, "")
        text = TABLE_ROW.replace(text) { m -> cleanTableRow(m.groupValues[1]) }
        text = CALLOUT.replace(text) { m -> CALLOUT_LABELS[m.groupValues[1].uppercase()] ?: "" }
        text = HEADING.replace(text, "")
        text = BLOCKQUOTE.replace(text, "")
        text = TASK_DONE.replace(text) { m -> "${m.groupValues[1]}☑ " }
        text = TASK_OPEN.replace(text) { m -> "${m.groupValues[1]}☐ " }
        text = LIST_STAR.replace(text) { m -> "${m.groupValues[1]}· " }
        text = HR.replace(text, "————")
        text = STRIKE.replace(text) { it.groupValues[1] }
        text = BOLD_STAR.replace(text) { it.groupValues[1] }
        text = BOLD_UNDER.replace(text) { it.groupValues[1] }
        text = ITALIC_STAR.replace(text) { it.groupValues[1] }
        text = ITALIC_UNDER.replace(text) { it.groupValues[1] }
        text = MANY_BLANK.replace(text, "\n\n")

        // 还原未被正则碰过的原始行内代码与围栏代码内容
        inlineCodes.forEachIndexed { idx, code ->
            text = text.replace("$INLINE_CODE_PLACEHOLDER_PREFIX$idx$INLINE_CODE_PLACEHOLDER_SUFFIX", code)
        }
        codeBlocks.forEachIndexed { idx, code ->
            text = text.replace("$CODE_PLACEHOLDER_PREFIX$idx$CODE_PLACEHOLDER_SUFFIX", code)
        }
        return text.trim()
    }
}
