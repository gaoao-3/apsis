package dev.keycode.app.ui.components

/**
 * 把 Markdown 压成「适合贴进聊天软件」的纯文本。
 *
 * 场景：回复里带 `##`、`**粗体**`、反引号、代码围栏标记时，直接粘到微信/QQ 里
 * 满屏标记符号很难看。这里只做「视觉等价」的降级，不改动正文语义：
 * 代码内容、列表结构、链接地址都保留，只去掉排版符号。
 *
 * 与 [NextStepExtractor.stripNextStepComments] 一样纯粹、无副作用，便于单测。
 */
object MarkdownPlainText {
    private val HEADING = Regex("""^\s{0,3}#{1,6}\s+""", RegexOption.MULTILINE)
    private val BLOCKQUOTE = Regex("""^\s{0,3}>\s?""", RegexOption.MULTILINE)
    private val LIST_STAR = Regex("""^(\s*)[-*+]\s+""", RegexOption.MULTILINE)
    private val HR = Regex("""^\s{0,3}(?:-{3,}|\*{3,}|_{3,})\s*$""", RegexOption.MULTILINE)
    private val FENCE = Regex("""^\s{0,3}(?:`{3,}|~{3,})[^\n]*$""", RegexOption.MULTILINE)
    private val TABLE_RULE = Regex("""^\s*\|?[\s:|-]{3,}\|?\s*$""", RegexOption.MULTILINE)
    private val IMAGE = Regex("""!\[([^\]\n]{0,120})\]\(([^)\s]{0,500})\)""")
    private val LINK = Regex("""\[([^\]\n]{0,200})\]\(([^)\s]{0,500})\)""")
    private val STRIKE = Regex("""~~(.{1,300}?)~~""")
    private val BOLD_STAR = Regex("""\*\*(.{1,300}?)\*\*""")
    private val BOLD_UNDER = Regex("""__(.{1,300}?)__""")
    private val ITALIC_STAR = Regex("""(?<![\w*])\*(?!\s)(.{1,300}?)(?<!\s)\*(?![\w*])""")
    private val ITALIC_UNDER = Regex("""(?<![\w_])_(?!\s)(.{1,300}?)(?<!\s)_(?![\w_])""")
    private val INLINE_CODE = Regex("""`([^`\n]{1,400})`""")
    private val MANY_BLANK = Regex("""\n{3,}""")

    fun convert(markdown: String): String {
        if (markdown.isBlank()) return ""
        var text = NextStepExtractor.stripNextStepComments(markdown)

        // 链接先于图片处理顺序无关，但图片语法是链接的超集，必须先吃掉 `![]()`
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
        text = INLINE_CODE.replace(text) { it.groupValues[1] }
        text = FENCE.replace(text, "")
        text = TABLE_RULE.replace(text, "")
        text = HEADING.replace(text, "")
        text = BLOCKQUOTE.replace(text, "")
        text = LIST_STAR.replace(text) { m -> "${m.groupValues[1]}· " }
        text = HR.replace(text, "————")
        text = STRIKE.replace(text) { it.groupValues[1] }
        text = BOLD_STAR.replace(text) { it.groupValues[1] }
        text = BOLD_UNDER.replace(text) { it.groupValues[1] }
        text = ITALIC_STAR.replace(text) { it.groupValues[1] }
        text = ITALIC_UNDER.replace(text) { it.groupValues[1] }
        text = MANY_BLANK.replace(text, "\n\n")
        return text.trim()
    }
}
