package dev.keycode.app.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration

/**
 * 终端 ANSI SGR 转义解析器：
 * - 支持标准 16 色 (30-37, 90-97, 40-47, 100-107)、256 色 (38;5;n / 48;5;n) 与 24-bit TrueColor (38;2;r;g;b / 48;2;r;g;b)；
 * - 支持粗体 (1)、暗淡 (2)、斜体 (3)、下划线 (4)、删除线 (9) 及复位 (0)；
 * - 自动剥离 OSC 标题/超链接等非 SGR 控制序列，避免终端输出中残留原始 ESC 乱码；
 * - 针对深色掌机 LCD 与浅色暖纸面分别校准标准 16 色对比度。
 */
private val OSC_REGEX = Regex("\u001B\\][^\\u0007\\u001B]*(?:\\u0007|\u001B\\\\)")
private val CSI_REGEX = Regex("\u001B\\[([0-9;?]*)([A-Za-z])")
private val CHARSET_ESC_REGEX = Regex("\u001B[()][0-9A-Za-z]")
private val NON_SGR_CSI_REGEX = Regex("\u001B\\[[0-9;?]*[A-LN-Za-ln-z]")

fun stripAnsiCodes(raw: String): String {
    if (!raw.contains('\u001B') && !raw.contains('\u0007')) return raw
    return CSI_REGEX.replace(CHARSET_ESC_REGEX.replace(OSC_REGEX.replace(raw, ""), ""), "")
        .replace("\u0007", "")
}

/**
 * 清洗交互式 PTY 原始字节流：
 * - 剥离 OSC 标题、字符集切换与非 SGR 的 CSI 控制序列（保留 `\u001B[...m` 真彩 ANSI）；
 * - 正确折叠同行的 `\r` 覆盖重绘（如进度条、Starship 提示符刷新），避免双行重复；
 * - 清理响铃 `\u0007` 与退格符 `\u0008`。
 */
fun normalizePtyLines(rawBuffer: String, maxLines: Int = 360): List<String> {
    if (rawBuffer.isEmpty()) return emptyList()
    val sanitized = NON_SGR_CSI_REGEX.replace(
        CHARSET_ESC_REGEX.replace(OSC_REGEX.replace(rawBuffer, ""), ""),
        "",
    ).replace("\u0007", "")

    val normalized = sanitized.replace("\r\n", "\n")
    val rawLines = normalized.split('\n')
    val out = ArrayList<String>(minOf(rawLines.size, maxLines))
    val startIdx = (rawLines.size - maxLines).coerceAtLeast(0)
    for (i in startIdx until rawLines.size) {
        val rawLine = rawLines[i]
        val crCollapsed = if (rawLine.contains('\r')) {
            val parts = rawLine.split('\r')
            parts.lastOrNull { stripAnsiCodes(it).isNotEmpty() } ?: parts.last()
        } else {
            rawLine
        }
        val cleanedLine = if (crCollapsed.contains('\b')) {
            applyBackspaces(crCollapsed)
        } else {
            crCollapsed
        }
        out.add(cleanedLine)
    }
    return out
}

private fun applyBackspaces(input: String): String {
    val sb = StringBuilder(input.length)
    for (ch in input) {
        if (ch == '\b') {
            if (sb.isNotEmpty()) sb.deleteCharAt(sb.length - 1)
        } else {
            sb.append(ch)
        }
    }
    return sb.toString()
}

fun parseAnsiToAnnotatedString(
    raw: String,
    dark: Boolean = true,
    defaultForeground: Color = Color.Unspecified,
): AnnotatedString {
    if (!raw.contains('\u001B')) return AnnotatedString(raw)

    val cleaned = OSC_REGEX.replace(raw, "")
    val palette16 = if (dark) ANSI_16_DARK else ANSI_16_LIGHT

    return buildAnnotatedString {
        var fg: Color = Color.Unspecified
        var bg: Color = Color.Unspecified
        var bold = false
        var dim = false
        var italic = false
        var underline = false
        var strike = false

        fun currentSpanStyle(): SpanStyle? {
            if (fg == Color.Unspecified && bg == Color.Unspecified && !bold && !dim && !italic && !underline && !strike) {
                return null
            }
            val effectiveFg = when {
                fg != Color.Unspecified && dim -> fg.copy(alpha = 0.62f)
                fg != Color.Unspecified -> fg
                dim && defaultForeground != Color.Unspecified -> defaultForeground.copy(alpha = 0.58f)
                else -> Color.Unspecified
            }
            val deco = when {
                underline && strike -> TextDecoration.combine(listOf(TextDecoration.Underline, TextDecoration.LineThrough))
                underline -> TextDecoration.Underline
                strike -> TextDecoration.LineThrough
                else -> null
            }
            return SpanStyle(
                color = effectiveFg,
                background = bg,
                fontWeight = if (bold) FontWeight.Bold else null,
                fontStyle = if (italic) FontStyle.Italic else null,
                textDecoration = deco,
            )
        }

        var cursor = 0
        for (match in CSI_REGEX.findAll(cleaned)) {
            val start = match.range.first
            if (start > cursor) {
                val segment = cleaned.substring(cursor, start)
                val style = currentSpanStyle()
                if (style != null) {
                    pushStyle(style)
                    append(segment)
                    pop()
                } else {
                    append(segment)
                }
            }
            cursor = match.range.last + 1

            val finalCmd = match.groupValues[2]
            if (finalCmd != "m") continue // 只解析 SGR ('m')，忽略光标移动/清屏等 CSI 控制码

            val paramsStr = match.groupValues[1]
            val codes = if (paramsStr.isEmpty()) {
                listOf(0)
            } else {
                paramsStr.split(';').map { it.toIntOrNull() ?: 0 }
            }

            var idx = 0
            while (idx < codes.size) {
                when (val code = codes[idx]) {
                    0 -> {
                        fg = Color.Unspecified
                        bg = Color.Unspecified
                        bold = false
                        dim = false
                        italic = false
                        underline = false
                        strike = false
                    }
                    1 -> bold = true
                    2 -> dim = true
                    3 -> italic = true
                    4 -> underline = true
                    9 -> strike = true
                    22 -> {
                        bold = false
                        dim = false
                    }
                    23 -> italic = false
                    24 -> underline = false
                    29 -> strike = false
                    in 30..37 -> fg = palette16[code - 30]
                    39 -> fg = Color.Unspecified
                    in 40..47 -> bg = palette16[code - 40].copy(alpha = if (dark) 0.32f else 0.22f)
                    49 -> bg = Color.Unspecified
                    in 90..97 -> fg = palette16[8 + (code - 90)]
                    in 100..107 -> bg = palette16[8 + (code - 100)].copy(alpha = if (dark) 0.34f else 0.24f)
                    38, 48 -> {
                        val isFg = code == 38
                        val mode = codes.getOrNull(idx + 1)
                        if (mode == 5 && idx + 2 < codes.size) {
                            val color = ansi256Color(codes[idx + 2], palette16)
                            if (isFg) fg = color else bg = color.copy(alpha = if (dark) 0.36f else 0.25f)
                            idx += 2
                        } else if (mode == 2 && idx + 4 < codes.size) {
                            val r = codes[idx + 2].coerceIn(0, 255)
                            val g = codes[idx + 3].coerceIn(0, 255)
                            val b = codes[idx + 4].coerceIn(0, 255)
                            val color = Color(r, g, b)
                            if (isFg) fg = color else bg = color.copy(alpha = if (dark) 0.38f else 0.26f)
                            idx += 4
                        }
                    }
                }
                idx++
            }
        }

        if (cursor < cleaned.length) {
            val tail = cleaned.substring(cursor)
            val style = currentSpanStyle()
            if (style != null) {
                pushStyle(style)
                append(tail)
                pop()
            } else {
                append(tail)
            }
        }
    }
}

private fun ansi256Color(n: Int, palette16: Array<Color>): Color {
    val idx = n.coerceIn(0, 255)
    if (idx < 16) return palette16[idx]
    if (idx < 232) {
        val c = idx - 16
        val r = (c / 36)
        val g = (c % 36) / 6
        val b = c % 6
        val lut = intArrayOf(0, 95, 135, 175, 215, 255)
        return Color(lut[r], lut[g], lut[b])
    }
    val gray = 8 + (idx - 232) * 10
    return Color(gray, gray, gray)
}

// 面向暗绿荧光掌机终端调校的 16 色盘
private val ANSI_16_DARK = arrayOf(
    Color(0xFF4B5648), // 0 black (muted olive-slate so it stays legible)
    Color(0xFFF06B62), // 1 red
    Color(0xFF7CE876), // 2 green (Casio phosphor green)
    Color(0xFFF5C43D), // 3 yellow (Playdate amber-yellow)
    Color(0xFF6BA8FF), // 4 blue
    Color(0xFFD08BF7), // 5 magenta
    Color(0xFF5EEAD4), // 6 cyan
    Color(0xFFE5ECE0), // 7 white
    Color(0xFF7D8E78), // 8 bright black
    Color(0xFFFF8A80), // 9 bright red
    Color(0xFFA6F79E), // 10 bright green
    Color(0xFFFFDF6B), // 11 bright yellow
    Color(0xFF93C5FD), // 12 bright blue
    Color(0xFFE9B5FF), // 13 bright magenta
    Color(0xFF99F6E4), // 14 bright cyan
    Color(0xFFFFFFFF), // 15 bright white
)

// 面向浅色暖纸面掌机调校的高对比度 16 色盘
private val ANSI_16_LIGHT = arrayOf(
    Color(0xFF1F241D), // 0 black
    Color(0xFFC62828), // 1 red
    Color(0xFF1B6E2D), // 2 green
    Color(0xFF9A5B00), // 3 yellow/amber
    Color(0xFF1D4ED8), // 4 blue
    Color(0xFF7E22CE), // 5 magenta
    Color(0xFF0E7490), // 6 cyan
    Color(0xFF566052), // 7 white (muted ink)
    Color(0xFF6B7366), // 8 bright black
    Color(0xFFDC2626), // 9 bright red
    Color(0xFF15803D), // 10 bright green
    Color(0xFFB45309), // 11 bright yellow
    Color(0xFF2563EB), // 12 bright blue
    Color(0xFF9333EA), // 13 bright magenta
    Color(0xFF0891B2), // 14 bright cyan
    Color(0xFF111410), // 15 bright white
)
