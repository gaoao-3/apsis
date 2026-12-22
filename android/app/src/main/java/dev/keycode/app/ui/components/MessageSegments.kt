package dev.keycode.app.ui.components

enum class SegmentKind {
    PROSE,
    HEADING,
    LIST,
    QUOTE,
    CODE,
    TABLE,
}

data class MessageSegmentItem(
    val rawMarkdown: String,
    val displayText: String,
    val kind: SegmentKind,
    val metaLabel: String = "",
)

/**
 * 把一条回复切成「可以点选的片段」——「部分选中」的底座。
 *
 * 规则：
 * 1. 先剔除隐藏注释（apsis-next 之类）；
 * 2. 代码围栏整段保留（`rawMarkdown` 带围栏，`displayText` 为纯代码）；
 * 3. 连续 GFM 表格行整段保留；
 * 4. 标题 / 引用 / 列表按语义分类，超长正文段落按句末标点切分（单段 <= 200 字）。
 */
object MessageSegments {
    private const val MAX_SEGMENT_CHARS = 200
    private val SENTENCE_END = Regex("""(?<=[。！？；!?;])""")
    private val FENCE_OPEN = Regex("""^ {0,3}(`{3,}|~{3,})(.*)$""")
    private val HEADING_LINE = Regex("""^[ \t]{0,3}#{1,6}[ \t]+""")
    private val QUOTE_LINE = Regex("""^[ \t]{0,3}>[ \t]?""")
    private val LIST_LINE = Regex("""^[ \t]*(?:[-*+]|\d+[.)])[ \t]+""")
    private val TABLE_SEP_LINE = Regex("""^[ \t]*\|?(?:[ \t]*:?-+:?[ \t]*\|)+[ \t]*(?::?-+:?[ \t]*\|?)?[ \t]*$""")

    private fun isTableStart(lines: List<String>, index: Int): Boolean =
        index + 1 < lines.size &&
            lines[index].contains('|') &&
            !QUOTE_LINE.containsMatchIn(lines[index]) &&
            !HEADING_LINE.containsMatchIn(lines[index]) &&
            TABLE_SEP_LINE.matches(lines[index + 1])

    fun split(markdown: String): List<String> = splitRich(markdown).map { it.displayText }

    fun splitRich(markdown: String): List<MessageSegmentItem> {
        val text = NextStepExtractor.stripNextStepComments(markdown)
            .replace("\r\n", "\n")
            .replace('\r', '\n')
        if (text.isBlank()) return emptyList()

        val out = mutableListOf<MessageSegmentItem>()
        val lines = text.split('\n')
        val prose = mutableListOf<String>()

        var inFence = false
        var fenceChar = '`'
        var fenceLen = 0
        var fenceLang = ""
        val rawFenceLines = mutableListOf<String>()
        val bodyFenceLines = mutableListOf<String>()

        fun emitProseParagraph(rawParagraph: String) {
            val trimmed = rawParagraph.trim()
            if (trimmed.isEmpty()) return
            val pLines = trimmed.split('\n')

            // 识别连续 GFM 表格
            if (pLines.size >= 2 && pLines.any { TABLE_SEP_LINE.matches(it) } && pLines.all { it.contains('|') }) {
                val display = MarkdownPlainText.convert(trimmed).ifBlank { trimmed }
                out += MessageSegmentItem(
                    rawMarkdown = trimmed,
                    displayText = display,
                    kind = SegmentKind.TABLE,
                    metaLabel = "表格",
                )
                return
            }

            // 识别单段落语义类型
            val kind = when {
                pLines.size == 1 && HEADING_LINE.containsMatchIn(pLines[0]) -> SegmentKind.HEADING
                pLines.all { QUOTE_LINE.containsMatchIn(it) || it.isBlank() } -> SegmentKind.QUOTE
                pLines.any { LIST_LINE.containsMatchIn(it) } &&
                    LIST_LINE.containsMatchIn(pLines.first()) -> SegmentKind.LIST
                else -> SegmentKind.PROSE
            }

            if (kind != SegmentKind.PROSE || trimmed.length <= MAX_SEGMENT_CHARS) {
                val display = MarkdownPlainText.convert(trimmed).ifBlank { trimmed }
                out += MessageSegmentItem(
                    rawMarkdown = trimmed,
                    displayText = display,
                    kind = kind,
                )
            } else {
                trimmed
                    .split(SENTENCE_END)
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .forEach { sentence ->
                        if (sentence.length <= MAX_SEGMENT_CHARS) {
                            val display = MarkdownPlainText.convert(sentence).ifBlank { sentence }
                            out += MessageSegmentItem(
                                rawMarkdown = sentence,
                                displayText = display,
                                kind = SegmentKind.PROSE,
                            )
                        } else {
                            sentence.chunked(MAX_SEGMENT_CHARS).forEach { chunk ->
                                val cleanChunk = chunk.trim()
                                if (cleanChunk.isNotEmpty()) {
                                    out += MessageSegmentItem(
                                        rawMarkdown = cleanChunk,
                                        displayText = MarkdownPlainText.convert(cleanChunk).ifBlank { cleanChunk },
                                        kind = SegmentKind.PROSE,
                                    )
                                }
                            }
                        }
                    }
            }
        }

        fun flushProse() {
            if (prose.isEmpty()) return
            val blockLines = prose.toList()
            prose.clear()
            if (blockLines.all { it.isBlank() }) return

            val currentBuf = mutableListOf<String>()
            fun flushCurrentBuf() {
                if (currentBuf.isEmpty()) return
                emitProseParagraph(currentBuf.joinToString("\n"))
                currentBuf.clear()
            }

            var i = 0
            while (i < blockLines.size) {
                val line = blockLines[i]
                when {
                    line.isBlank() -> {
                        flushCurrentBuf()
                        i++
                    }
                    HEADING_LINE.containsMatchIn(line) -> {
                        flushCurrentBuf()
                        emitProseParagraph(line)
                        i++
                    }
                    isTableStart(blockLines, i) -> {
                        flushCurrentBuf()
                        val tableLines = mutableListOf(line, blockLines[i + 1])
                        var j = i + 2
                        while (j < blockLines.size &&
                            blockLines[j].isNotBlank() &&
                            blockLines[j].contains('|') &&
                            !HEADING_LINE.containsMatchIn(blockLines[j]) &&
                            !isTableStart(blockLines, j)
                        ) {
                            tableLines += blockLines[j]
                            j++
                        }
                        val rawTable = tableLines.joinToString("\n").trim()
                        if (rawTable.isNotEmpty()) {
                            val display = MarkdownPlainText.convert(rawTable).ifBlank { rawTable }
                            out += MessageSegmentItem(
                                rawMarkdown = rawTable,
                                displayText = display,
                                kind = SegmentKind.TABLE,
                                metaLabel = "表格",
                            )
                        }
                        i = j
                    }
                    else -> {
                        currentBuf += line
                        i++
                    }
                }
            }
            flushCurrentBuf()
        }

        fun flushFence() {
            val raw = rawFenceLines.joinToString("\n").trimEnd('\n')
            val body = bodyFenceLines.joinToString("\n").trim()
            if (body.isNotEmpty()) {
                out += MessageSegmentItem(
                    rawMarkdown = raw,
                    displayText = body,
                    kind = SegmentKind.CODE,
                    metaLabel = fenceLang.uppercase(),
                )
            }
            rawFenceLines.clear()
            bodyFenceLines.clear()
            fenceLang = ""
        }

        for (line in lines) {
            if (!inFence) {
                val open = FENCE_OPEN.find(line)
                if (open != null) {
                    val marker = open.groupValues[1]
                    val info = open.groupValues[2].trim()
                    if (!(marker.startsWith("`") && info.contains('`'))) {
                        flushProse()
                        inFence = true
                        fenceChar = marker[0]
                        fenceLen = marker.length
                        fenceLang = info.substringBefore(' ').substringBefore(',').trim().lowercase()
                        rawFenceLines.clear()
                        bodyFenceLines.clear()
                        rawFenceLines += line
                        continue
                    }
                }
                prose += line
            } else {
                rawFenceLines += line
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
                    flushFence()
                    inFence = false
                } else {
                    bodyFenceLines += line
                }
            }
        }
        if (inFence) flushFence()
        flushProse()
        return out.filter { it.displayText.isNotBlank() }
    }

    /** 选中的片段合并成待复制文本：段间空一行，保持可读性。 */
    fun join(segments: List<String>): String = segments.joinToString("\n\n")

    /** 保留原始 Markdown 排版（标题、加粗、围栏代码块、表格语法）。 */
    fun joinMarkdown(items: List<MessageSegmentItem>): String =
        items.joinToString("\n\n") { it.rawMarkdown }

    /** 纯文本降级：代码块保留裸代码，其余段落经 MarkdownPlainText 清洗。 */
    fun joinPlainText(items: List<MessageSegmentItem>): String =
        items.joinToString("\n\n") { item ->
            if (item.kind == SegmentKind.CODE) {
                item.displayText
            } else {
                MarkdownPlainText.convert(item.rawMarkdown).ifBlank { item.displayText }
            }
        }
}
