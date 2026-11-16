package dev.keycode.app.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight

/**
 * 把 [text] 里所有匹配 [query] 的片段标上强调色，用于主页搜索结果的命中高亮。
 * 忽略大小写、不区分重叠；query 为空时原样返回。
 */
fun highlightMatches(
    text: String,
    query: String,
    matchColor: Color,
    matchBackground: Color,
): AnnotatedString {
    if (query.isBlank() || text.isEmpty()) return AnnotatedString(text)
    return buildAnnotatedString {
        append(text)
        var index = text.indexOf(query, ignoreCase = true)
        while (index >= 0) {
            addStyle(
                SpanStyle(
                    color = matchColor,
                    background = matchBackground,
                    fontWeight = FontWeight.SemiBold,
                ),
                index,
                index + query.length,
            )
            index = text.indexOf(query, index + query.length, ignoreCase = true)
        }
    }
}
