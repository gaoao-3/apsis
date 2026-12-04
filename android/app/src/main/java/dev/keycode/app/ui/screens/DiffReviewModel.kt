package dev.keycode.app.ui.screens

import androidx.compose.runtime.Immutable

enum class DiffLineKind {
    HUNK,
    ADD,
    DEL,
    CONTEXT,
}

@Immutable
data class ParsedDiffLine(
    val index: Int,
    val kind: DiffLineKind,
    val oldLine: Int?,
    val newLine: Int?,
    val prefix: String,
    val content: String,
) {
    /** 优先展示新文件行号，删除行展示旧文件行号。 */
    val anchorLineNumber: Int?
        get() = when (kind) {
            DiffLineKind.DEL -> oldLine
            DiffLineKind.ADD, DiffLineKind.CONTEXT -> newLine ?: oldLine
            DiffLineKind.HUNK -> null
        }
}

@Immutable
data class DiffReviewComment(
    val id: String,
    val filePath: String,
    val lineIndex: Int?,
    val lineNumber: Int?,
    val lineKind: DiffLineKind?,
    val codeLine: String?,
    val comment: String,
)

/**
 * Unified Diff 解析器：提取 hunk 起始行号并逐行追踪 oldLine / newLine，
 * 供手机端变更审查与行内批注精准定位 `file:line`。
 */
object UnifiedDiffParser {
    private val HUNK_HEADER_REGEX = Regex("""^@@\s+-(\d+)(?:,\d+)?\s+\+(\d+)(?:,\d+)?\s+@@""")

    fun parse(patch: String): List<ParsedDiffLine> {
        if (patch.isBlank()) return emptyList()
        val rawLines = patch.split('\n')
        val result = ArrayList<ParsedDiffLine>(rawLines.size)
        var oldCur = 0
        var newCur = 0
        var hasHunk = false

        for (raw in rawLines) {
            if (raw.startsWith("diff --git ") ||
                raw.startsWith("index ") ||
                raw.startsWith("--- ") ||
                raw.startsWith("+++ ") ||
                raw.startsWith("new file mode ") ||
                raw.startsWith("deleted file mode ") ||
                raw.startsWith("old mode ") ||
                raw.startsWith("new mode ") ||
                raw.startsWith("similarity index ") ||
                raw.startsWith("rename from ") ||
                raw.startsWith("rename to ")
            ) {
                continue
            }
            if (raw.startsWith("\\ No newline at end of file")) {
                continue
            }

            val hunkMatch = HUNK_HEADER_REGEX.find(raw)
            if (hunkMatch != null) {
                oldCur = hunkMatch.groupValues[1].toIntOrNull() ?: 1
                newCur = hunkMatch.groupValues[2].toIntOrNull() ?: 1
                hasHunk = true
                result += ParsedDiffLine(
                    index = result.size,
                    kind = DiffLineKind.HUNK,
                    oldLine = null,
                    newLine = null,
                    prefix = "",
                    content = raw,
                )
                continue
            }

            if (raw.startsWith("+")) {
                val nLine = if (hasHunk) newCur++ else result.size + 1
                result += ParsedDiffLine(
                    index = result.size,
                    kind = DiffLineKind.ADD,
                    oldLine = null,
                    newLine = nLine,
                    prefix = "+",
                    content = raw.drop(1),
                )
            } else if (raw.startsWith("-")) {
                val oLine = if (hasHunk) oldCur++ else result.size + 1
                result += ParsedDiffLine(
                    index = result.size,
                    kind = DiffLineKind.DEL,
                    oldLine = oLine,
                    newLine = null,
                    prefix = "-",
                    content = raw.drop(1),
                )
            } else if (raw.isNotEmpty() || hasHunk) {
                val oLine = if (hasHunk) oldCur++ else null
                val nLine = if (hasHunk) newCur++ else result.size + 1
                val content = if (raw.startsWith(" ")) raw.drop(1) else raw
                result += ParsedDiffLine(
                    index = result.size,
                    kind = DiffLineKind.CONTEXT,
                    oldLine = oLine,
                    newLine = nLine,
                    prefix = " ",
                    content = content,
                )
            }
        }
        return result
    }

    fun guessLangFromPath(path: String): String {
        val name = path.substringAfterLast('/').lowercase()
        return when {
            name.endsWith(".kt") || name.endsWith(".kts") -> "kotlin"
            name.endsWith(".ts") || name.endsWith(".tsx") || name.endsWith(".mts") -> "typescript"
            name.endsWith(".js") || name.endsWith(".jsx") || name.endsWith(".mjs") -> "javascript"
            name.endsWith(".py") -> "python"
            name.endsWith(".go") -> "go"
            name.endsWith(".rs") -> "rust"
            name.endsWith(".java") -> "java"
            name.endsWith(".xml") || name.endsWith(".html") || name.endsWith(".svg") -> "xml"
            name.endsWith(".json") -> "json"
            name.endsWith(".yml") || name.endsWith(".yaml") -> "yaml"
            name.endsWith(".sh") || name.endsWith(".bash") || name.endsWith(".zsh") -> "bash"
            name.endsWith(".css") || name.endsWith(".scss") -> "css"
            name.endsWith(".sql") -> "sql"
            name.endsWith(".md") -> "markdown"
            else -> ""
        }
    }
}

/**
 * 将手机端收集的行内/文件级审查批注打包成清晰、结构化的 Code Review 指令发送回 Agent。
 */
object DiffReviewPromptBuilder {
    fun buildPrompt(
        comments: List<DiffReviewComment>,
        generalNote: String = "",
    ): String {
        val valid = comments.filter { it.comment.isNotBlank() }
        val extra = generalNote.trim()
        if (valid.isEmpty() && extra.isEmpty()) return ""

        val sb = StringBuilder()
        sb.appendLine("请根据以下针对当前代码变更的审查批注逐条修改：")
        sb.appendLine()

        val grouped = valid.groupBy { it.filePath }
        for ((path, items) in grouped) {
            sb.appendLine("### `$path`")
            val sorted = items.sortedWith(compareBy<DiffReviewComment> { it.lineNumber == null }.thenBy { it.lineNumber ?: Int.MAX_VALUE })
            for (item in sorted) {
                val loc = when {
                    item.lineNumber != null && item.lineKind == DiffLineKind.DEL -> "旧 L${item.lineNumber}"
                    item.lineNumber != null -> "L${item.lineNumber}"
                    else -> "整文件"
                }
                val snippet = item.codeLine?.trim()?.take(88)?.takeIf { it.isNotEmpty() }
                if (snippet != null) {
                    val sign = when (item.lineKind) {
                        DiffLineKind.ADD -> "+ "
                        DiffLineKind.DEL -> "- "
                        else -> ""
                    }
                    sb.appendLine("- **$loc** (`$sign$snippet`)：${item.comment.trim()}")
                } else {
                    sb.appendLine("- **$loc**：${item.comment.trim()}")
                }
            }
            sb.appendLine()
        }

        if (extra.isNotEmpty()) {
            sb.appendLine("### 补充说明")
            sb.appendLine(extra)
            sb.appendLine()
        }

        sb.append("修改完成后，请简要汇报每条批注的处理结果并确认编译/测试状态。")
        return sb.toString().trim()
    }
}
