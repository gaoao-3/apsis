package dev.keycode.app.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast

internal data class ExtractedCodeBlock(
    val lang: String,
    val code: String,
)

/**
 * 归一化待写入剪贴板的文本：统一换行符，并移除行内代码渲染时插入的窄空格填充。
 */
internal fun normalizeCopiedText(raw: String): String =
    raw
        .replace("\r\n", "\n")
        .replace("\r", "\n")
        .replace("\u2009", "")
        .replace("\u200A", "")

/**
 * 统一写入系统剪贴板（规避已弃用的 LocalClipboardManager）。
 */
internal fun copyPlainTextToClipboard(
    context: Context,
    text: String,
    label: String = "Apsis",
    toastMessage: String? = null,
): Boolean {
    val normalized = normalizeCopiedText(text)
    if (normalized.isEmpty()) return false
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return false
    cm.setPrimaryClip(ClipData.newPlainText(label, normalized))
    if (!toastMessage.isNullOrBlank()) {
        Toast.makeText(context, toastMessage, Toast.LENGTH_SHORT).show()
    }
    return true
}

/**
 * 逐行扫描围栏代码块，完整支持 3 个及以上反引号（``` / ````）或波浪线（~~~）、
 * 0–3 个前导空格、语言标识提取以及流式未闭合围栏。
 */
internal fun extractAllCodeBlocks(markdown: String): List<ExtractedCodeBlock> {
    if (markdown.isBlank()) return emptyList()
    val lines = markdown.replace("\r\n", "\n").replace('\r', '\n').split('\n')
    val blocks = mutableListOf<ExtractedCodeBlock>()

    var inFence = false
    var fenceChar = '`'
    var fenceLen = 0
    var lang = ""
    val buffer = StringBuilder()

    fun flush() {
        val body = buffer.toString().trimEnd('\n')
        if (body.isNotEmpty()) {
            blocks += ExtractedCodeBlock(lang = lang, code = body)
        }
        buffer.clear()
        lang = ""
    }

    for (line in lines) {
        if (!inFence) {
            val leadSpaces = line.indexOfFirst { it != ' ' }
            if (leadSpaces in 0..3) {
                val trimmed = line.substring(leadSpaces)
                val first = trimmed.firstOrNull()
                if (first == '`' || first == '~') {
                    var run = 0
                    while (run < trimmed.length && trimmed[run] == first) run++
                    if (run >= 3) {
                        val info = trimmed.substring(run).trim()
                        // 反引号围栏的 info 字符串按 CommonMark 规范不能再包含反引号
                        if (first == '`' && info.contains('`')) continue
                        inFence = true
                        fenceChar = first
                        fenceLen = run
                        lang = info.substringBefore(' ').substringBefore(',').trim().lowercase()
                        buffer.clear()
                        continue
                    }
                }
            }
        } else {
            val leadSpaces = line.indexOfFirst { it != ' ' }
            val isClosing =
                if (leadSpaces in 0..3) {
                    val trimmed = line.substring(leadSpaces)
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
                flush()
                inFence = false
            } else {
                buffer.append(line).append('\n')
            }
        }
    }
    if (inFence) {
        flush()
    }
    return blocks
}

internal fun joinExtractedCodeBlocks(blocks: List<ExtractedCodeBlock>): String =
    when (blocks.size) {
        0 -> ""
        1 -> blocks.first().code
        else -> blocks.joinToString("\n\n") { it.code }
    }
