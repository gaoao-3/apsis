package dev.keycode.app.ui.components

/**
 * 把一条回复切成「可以点选的片段」——「部分选中」的底座。
 *
 * 系统选择工具栏有两个问题：拿不到选区文本（没法走我们自己的清洗逻辑），
 * 而且 Compose 里选中长 Markdown 很容易选歪。这里改成段落/句子级的点选：
 * 用户点哪几块就复制哪几块，复制内容仍走 stripNextStepComments + 纯文本降级。
 *
 * 规则：
 * 1. 先剔除隐藏注释（apsis-next 之类），它们本来就是给我看的、不该被复制；
 * 2. 代码围栏整段作为一个片段，内部不切，避免把代码切成半句；
 * 3. 其余按空行分段落，过长的段落再按句末标点切，单段不超过约 200 字；
 * 4. 空片段丢弃。
 *
 * 纯函数、无副作用，便于单测。
 */
object MessageSegments {
    private const val MAX_SEGMENT_CHARS = 200
    private val SENTENCE_END = Regex("""(?<=[。！？；!?;])""")
    private val FENCE_OPEN = Regex("""^\s{0,3}(```+|~~~+)""")

    fun split(markdown: String): List<String> {
        val text = NextStepExtractor.stripNextStepComments(markdown).replace("\r\n", "\n")
        if (text.isBlank()) return emptyList()

        val out = mutableListOf<String>()
        val lines = text.split("\n")
        val prose = StringBuilder()
        var fence: String? = null
        val code = StringBuilder()

        fun flushProse() {
            if (prose.isBlank()) {
                prose.clear()
                return
            }
            prose.toString().split(Regex("""\n\s*\n""")).forEach { paragraph ->
                paragraph.trim().takeIf { it.isNotEmpty() }?.let { p ->
                    if (p.length <= MAX_SEGMENT_CHARS) {
                        out += degradeProse(p)
                    } else {
                        p
                            .split(SENTENCE_END)
                            .map { it.trim() }
                            .filter { it.isNotEmpty() }
                            .forEach { sentence ->
                                if (sentence.length <= MAX_SEGMENT_CHARS) {
                                    out += degradeProse(sentence)
                                } else {
                                    // 超长单句再按硬长度切，避免一条就占满屏幕。
                                    sentence.chunked(MAX_SEGMENT_CHARS).forEach { out += degradeProse(it.trim()) }
                                }
                            }
                    }
                }
            }
            prose.clear()
        }

        for (line in lines) {
            val currentFence = fence
            if (currentFence == null) {
                val open = FENCE_OPEN.find(line)
                if (open != null) {
                    flushProse()
                    fence = open.groupValues[1]
                    code.clear()
                    continue
                }
                prose.append(line).append('\n')
            } else {
                if (line.trimStart().startsWith(currentFence)) {
                    code
                        .toString()
                        .trim()
                        .takeIf { it.isNotEmpty() }
                        ?.let { out += it }
                    code.clear()
                    fence = null
                } else {
                    code.append(line).append('\n')
                }
            }
        }
        // 没闭合的围栏也当代码块收尾，不能丢内容。
        if (fence != null) {
            code
                .toString()
                .trim()
                .takeIf { it.isNotEmpty() }
                ?.let { out += it }
        }
        flushProse()
        return out.filter { it.isNotBlank() }
    }

    /**
     * 片段是直接展示给人看的，所以散文部分要顺手去掉 `##`、`**`、反引号这类
     * 排版标记（否则面板里满屏井号和星号）；代码片段不经过这一步，保持原样。
     */
    private fun degradeProse(text: String): String = MarkdownPlainText.convert(text).ifBlank { text }

    /** 选中的片段合并成待复制文本：段间空一行，保持可读性。 */
    fun join(segments: List<String>): String = segments.joinToString("\n\n")
}
