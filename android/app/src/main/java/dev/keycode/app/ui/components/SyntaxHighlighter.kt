package dev.keycode.app.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import dev.keycode.app.ui.theme.KeyCodePalette

/**
 * 轻量语法着色器。
 *
 * 聊天里的代码块用不着完整的词法分析器：这里只做「字符串 / 注释 / 数字 / 关键字 / 类型 / 函数调用」
 * 六类切分，覆盖日常阅读 90% 的场景，而且完全跑在 JVM 上（无 WebView、无额外依赖、无网络）。
 *
 * 之所以不用 highlight.js：那个要在每个代码块里挂一个 WebView，长会话会直接卡死主线程。
 */
internal enum class CodeTokenRole { KEYWORD, TYPE, STRING, COMMENT, NUMBER, FUNCTION, ANNOTATION, DIFF_ADD, DIFF_DEL, DIFF_META }

internal data class HighlightColors(
    val keyword: Color,
    val type: Color,
    val string: Color,
    val comment: Color,
    val number: Color,
    val function: Color,
    val annotation: Color,
    val diffAdd: Color,
    val diffDel: Color,
    val diffMeta: Color,
) {
    fun cacheKey(): String =
        listOf(keyword, type, string, comment, number, function, annotation, diffAdd, diffDel, diffMeta)
            .joinToString("|") { it.value.toString(16) }
}

private data class SyntaxSpec(
    val keywords: Set<String>,
    val types: Set<String>,
    val lineComments: List<String>,
    val blockComment: Pair<String, String>? = null,
    val quotes: Set<Char> = setOf('"', '\''),
    val tripleQuote: String? = null,
    val annotationPrefix: Char? = null,
    val caseInsensitive: Boolean = false,
)

private fun words(raw: String): Set<String> =
    raw
        .trim()
        .split(Regex("\\s+"))
        .filter { it.isNotEmpty() }
        .toSet()

private val KOTLIN =
    SyntaxSpec(
        keywords =
            words(
                "as break class continue do else for fun if in interface is object package return super this throw try typealias val var when while by catch constructor delegate dynamic field file finally get import init param property receiver set setparam where actual abstract annotation companion const crossinline data enum expect external final infix inline inner internal lateinit noinline open operator out override private protected public reified sealed suspend tailrec vararg value",
            ),
        types =
            words(
                "Any Array Boolean Byte Char CharSequence Double Float Int Long Nothing Number Pair Short String Triple Unit List Map MutableList MutableMap Set Sequence Flow Boolean?",
            ),
        lineComments = listOf("//"),
        blockComment = "/*" to "*/",
        tripleQuote = "\"\"\"",
        annotationPrefix = '@',
    )

private val JAVA =
    SyntaxSpec(
        keywords =
            words(
                "abstract assert break case catch class const continue default do else enum extends final finally for goto if implements import instanceof interface native new package private protected public return static strictfp super switch synchronized this throw throws transient try volatile while var record sealed permits yield non-sealed",
            ),
        types = words("boolean byte char double float int long short void String Integer Long Double Object List Map Set"),
        lineComments = listOf("//"),
        blockComment = "/*" to "*/",
        annotationPrefix = '@',
    )

private val TYPESCRIPT =
    SyntaxSpec(
        keywords =
            words(
                "abstract any as async await break case catch class const continue declare default delete do else enum export extends false finally for from function get if implements import in instanceof interface keyof let new null of private protected public readonly return satisfies set static super switch this throw true try type typeof undefined var void while yield",
            ),
        types =
            words(
                "string number boolean object symbol bigint never unknown void Array Promise Record Map Set Partial Readonly Pick Omit",
            ),
        lineComments = listOf("//"),
        blockComment = "/*" to "*/",
        quotes = setOf('"', '\'', '`'),
        annotationPrefix = '@',
    )

private val PYTHON =
    SyntaxSpec(
        keywords =
            words(
                "and as assert async await break class continue def del elif else except finally for from global if import in is lambda nonlocal not or pass raise return try while with yield match case None True False",
            ),
        types = words("int float bool str bytes list dict tuple set frozenset object Exception type"),
        lineComments = listOf("#"),
        tripleQuote = "\"\"\"",
        annotationPrefix = '@',
    )

private val GO =
    SyntaxSpec(
        keywords =
            words(
                "break case chan const continue default defer else fallthrough for func go goto if import interface map package range return select struct switch type var nil true false iota",
            ),
        types =
            words(
                "bool byte complex64 complex128 error float32 float64 int int8 int16 int32 int64 rune string uint uint8 uint16 uint32 uint64 uintptr any",
            ),
        lineComments = listOf("//"),
        blockComment = "/*" to "*/",
        quotes = setOf('"', '\'', '`'),
    )

private val RUST =
    SyntaxSpec(
        keywords =
            words(
                "as async await break const continue crate dyn else enum extern false fn for if impl in let loop match mod move mut pub ref return self Self static struct super trait true type unsafe use where while",
            ),
        types =
            words(
                "i8 i16 i32 i64 i128 isize u8 u16 u32 u64 u128 usize f32 f64 bool char str String Vec Option Result Box Rc Arc HashMap HashSet",
            ),
        lineComments = listOf("//"),
        blockComment = "/*" to "*/",
        annotationPrefix = '#',
    )

private val BASH =
    SyntaxSpec(
        keywords =
            words(
                "if then else elif fi for while until do done case esac function in select time return break continue local export readonly declare unset shift set source exit",
            ),
        types = words("true false"),
        lineComments = listOf("#"),
        quotes = setOf('"', '\''),
    )

private val SHELL_CONFIG =
    SyntaxSpec(
        keywords = words("true false on off yes no"),
        types = emptySet(),
        lineComments = listOf("#", ";"),
    )

private val C_FAMILY =
    SyntaxSpec(
        keywords =
            words(
                "auto break case char const continue default do double else enum extern float for goto if inline int long register restrict return short signed sizeof static struct switch typedef union unsigned void volatile while class namespace template typename public private protected virtual override new delete using nullptr this operator friend explicit constexpr noexcept",
            ),
        types = words("bool size_t uint8_t uint16_t uint32_t uint64_t int8_t int16_t int32_t int64_t string vector map set"),
        lineComments = listOf("//"),
        blockComment = "/*" to "*/",
    )

private val JSON_SPEC =
    SyntaxSpec(
        keywords = words("true false null"),
        types = emptySet(),
        lineComments = listOf("//"),
    )

private val SQL =
    SyntaxSpec(
        keywords =
            words(
                "select from where insert into values update set delete create table alter drop index join left right inner outer on group by order having limit offset union all distinct as and or not null is in exists case when then else end primary key foreign references default",
            ),
        types = words("int integer text varchar char boolean date timestamp numeric decimal bigint serial uuid json jsonb"),
        lineComments = listOf("--"),
        blockComment = "/*" to "*/",
        caseInsensitive = true,
    )

private val RUBY =
    SyntaxSpec(
        keywords =
            words(
                "alias and begin break case class def defined do else elsif end ensure false for if in module next nil not or redo rescue retry return self super then true undef unless until when while yield require attr_accessor",
            ),
        types = words("String Integer Float Array Hash Symbol Proc"),
        lineComments = listOf("#"),
    )

private val SWIFT =
    SyntaxSpec(
        keywords =
            words(
                "associatedtype class deinit enum extension fileprivate func import init inout internal let open operator private protocol public rethrows static struct subscript typealias var break case continue default defer do else fallthrough for guard if in repeat return switch where while as catch false is nil super self throw throws true try async await actor some any",
            ),
        types = words("Int Double Float String Bool Array Dictionary Set Optional Any Void Character"),
        lineComments = listOf("//"),
        blockComment = "/*" to "*/",
        annotationPrefix = '@',
    )

private val DART =
    SyntaxSpec(
        keywords =
            words(
                "abstract as assert async await break case catch class const continue covariant default deferred do dynamic else enum export extends extension external factory false final finally for Function get hide if implements import in interface is late library mixin new null on operator part required rethrow return set show static super switch sync this throw true try typedef var void while with yield",
            ),
        types = words("int double num String bool List Map Set Future Stream Object dynamic"),
        lineComments = listOf("//"),
        blockComment = "/*" to "*/",
        annotationPrefix = '@',
    )

private val LUA =
    SyntaxSpec(
        keywords =
            words(
                "and break do else elseif end false for function goto if in local nil not or repeat return then true until while self",
            ),
        types = words("string number boolean table function thread userdata"),
        lineComments = listOf("--"),
    )

private val MARKUP =
    SyntaxSpec(
        keywords = words(""),
        types = emptySet(),
        lineComments = emptyList(),
    )

private fun specFor(lang: String): SyntaxSpec? =
    when (lang.lowercase().trim()) {
        "kt", "kts", "kotlin", "gradle", "gradle.kts" -> KOTLIN
        "java" -> JAVA
        "ts", "tsx", "js", "jsx", "javascript", "typescript", "mjs", "cjs", "jsonc" -> TYPESCRIPT
        "py", "python", "python3" -> PYTHON
        "go", "golang" -> GO
        "rs", "rust" -> RUST
        "sh", "bash", "zsh", "shell", "console", "shell-session" -> BASH
        "yml", "yaml", "toml", "ini", "conf", "env", "properties", "dotenv" -> SHELL_CONFIG
        "c", "h", "cc", "cpp", "cxx", "hpp", "objc", "m", "mm", "cs", "csharp", "java-c" -> C_FAMILY
        "json" -> JSON_SPEC
        "sql", "sqlite", "postgres", "psql" -> SQL
        "rb", "ruby" -> RUBY
        "swift" -> SWIFT
        "dart" -> DART
        "lua" -> LUA
        "xml", "html", "htm", "svg", "vue", "svelte", "xhtml" -> MARKUP
        else -> null
    }

internal fun isHighlightableLang(lang: String): Boolean =
    specFor(lang) != null || lang.equals("diff", ignoreCase = true) || lang.equals("patch", ignoreCase = true)

private val DIGIT = Regex("[0-9]")

private fun lex(
    code: String,
    spec: SyntaxSpec,
): List<Triple<Int, Int, CodeTokenRole>> {
    val out = ArrayList<Triple<Int, Int, CodeTokenRole>>(code.length / 6 + 8)
    val n = code.length
    var i = 0

    fun matchesAt(
        pos: Int,
        token: String,
    ): Boolean = code.startsWith(token, pos)

    while (i < n) {
        val c = code[i]

        // ---- comments ----
        val lineComment = spec.lineComments.firstOrNull { matchesAt(i, it) }
        if (lineComment != null) {
            var end = code.indexOf('\n', i)
            if (end < 0) end = n
            out += Triple(i, end, CodeTokenRole.COMMENT)
            i = end
            continue
        }
        val block = spec.blockComment
        if (block != null && matchesAt(i, block.first)) {
            val end = code.indexOf(block.second, i + block.first.length)
            val stop = if (end < 0) n else end + block.second.length
            out += Triple(i, stop, CodeTokenRole.COMMENT)
            i = stop
            continue
        }

        // ---- strings ----
        val triple = spec.tripleQuote
        if (triple != null && matchesAt(i, triple)) {
            val end = code.indexOf(triple, i + triple.length)
            val stop = if (end < 0) n else end + triple.length
            out += Triple(i, stop, CodeTokenRole.STRING)
            i = stop
            continue
        }
        if (c in spec.quotes) {
            var j = i + 1
            var escaped = false
            while (j < n) {
                val ch = code[j]
                if (escaped) {
                    escaped = false
                } else if (ch == '\\') {
                    escaped = true
                } else if (ch == c) {
                    j++
                    break
                } else if (ch == '\n' && c != '`') {
                    break
                }
                j++
            }
            out += Triple(i, minOf(j, n), CodeTokenRole.STRING)
            i = minOf(j, n)
            continue
        }

        // ---- numbers ----
        if (DIGIT.matches(c.toString()) || (c == '.' && i + 1 < n && DIGIT.matches(code[i + 1].toString()))) {
            var j = i
            if (code.startsWith("0x", i) || code.startsWith("0X", i) || code.startsWith("0b", i)) {
                j += 2
                while (j < n && (code[j].isLetterOrDigit() || code[j] == '_')) j++
            } else {
                while (j < n && (
                        DIGIT.matches(code[j].toString()) || code[j] == '.' || code[j] == '_' ||
                            (code[j] in "eE" && j + 1 < n && (DIGIT.matches(code[j + 1].toString()) || code[j + 1] == '-'))
                    )
                ) {
                    j++
                }
                while (j < n && code[j] in "fFlLuU") j++
            }
            out += Triple(i, j, CodeTokenRole.NUMBER)
            i = j
            continue
        }

        // ---- annotations / preprocessor ----
        val ap = spec.annotationPrefix
        if (ap != null && c == ap) {
            var j = i + 1
            while (j < n && (code[j].isLetterOrDigit() || code[j] == '_' || code[j] == '.')) j++
            if (j > i + 1) {
                out += Triple(i, j, CodeTokenRole.ANNOTATION)
                i = j
                continue
            }
        }

        // ---- identifiers ----
        if (c.isLetter() || c == '_' || c == '$') {
            var j = i
            while (j < n && (code[j].isLetterOrDigit() || code[j] == '_' || code[j] == '$')) j++
            val word = code.substring(i, j)
            val lowered = if (spec.caseInsensitive) word.lowercase() else word
            val role =
                when {
                    lowered in spec.keywords -> {
                        CodeTokenRole.KEYWORD
                    }

                    lowered in spec.types -> {
                        CodeTokenRole.TYPE
                    }

                    word.length > 1 && word[0].isUpperCase() && word.drop(1).any { it.isLowerCase() } -> {
                        CodeTokenRole.TYPE
                    }

                    else -> {
                        val afterSpace = code.indexOfFirstFrom(j) { it != ' ' && it != '\t' }
                        if (afterSpace >= 0 && code[afterSpace] == '(') CodeTokenRole.FUNCTION else null
                    }
                }
            if (role != null) out += Triple(i, j, role)
            i = j
            continue
        }

        i++
    }
    return out
}

private fun String.indexOfFirstFrom(
    start: Int,
    predicate: (Char) -> Boolean,
): Int {
    var i = start
    while (i < length) {
        if (predicate(this[i])) return i
        i++
    }
    return -1
}

private fun highlightDiff(
    code: String,
    colors: HighlightColors,
): AnnotatedString =
    buildAnnotatedString {
        code.split('\n').forEachIndexed { idx, line ->
            if (idx > 0) append('\n')
            val role =
                when {
                    line.startsWith(
                        "+++",
                    ) || line.startsWith("---") || line.startsWith("@@") || line.startsWith("diff ") -> CodeTokenRole.DIFF_META

                    line.startsWith("+") -> CodeTokenRole.DIFF_ADD

                    line.startsWith("-") -> CodeTokenRole.DIFF_DEL

                    else -> null
                }
            val color =
                when (role) {
                    CodeTokenRole.DIFF_META -> colors.diffMeta
                    CodeTokenRole.DIFF_ADD -> colors.diffAdd
                    CodeTokenRole.DIFF_DEL -> colors.diffDel
                    else -> null
                }
            if (color != null) {
                withStyle(SpanStyle(color = color, fontWeight = FontWeight.Medium)) { append(line) }
            } else {
                append(line)
            }
        }
    }

private const val MAX_HIGHLIGHT_CACHE_ENTRIES = 64

private val highlightCacheLock = Any()
private val highlightCache =
    object : LinkedHashMap<String, AnnotatedString>(MAX_HIGHLIGHT_CACHE_ENTRIES, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, AnnotatedString>?): Boolean =
            size > MAX_HIGHLIGHT_CACHE_ENTRIES
    }

@Composable
internal fun rememberHighlightColors(palette: KeyCodePalette): HighlightColors =
    remember(palette) {
        HighlightColors(
            keyword = palette.accent,
            type = palette.warning,
            string = palette.success,
            comment = palette.mutedText.copy(alpha = 0.85f),
            number = palette.warning.copy(alpha = 0.95f),
            function = palette.foreground,
            annotation = palette.accent.copy(alpha = 0.9f),
            diffAdd = palette.success,
            diffDel = palette.danger,
            diffMeta = palette.accent,
        )
    }

/**
 * 返回着色后的代码；无法识别的语言返回 null，让调用方回退到单色排版。
 */
internal fun highlightCode(
    lang: String,
    code: String,
    colors: HighlightColors,
): AnnotatedString? {
    if (code.isEmpty()) return null
    val key = "${lang.lowercase()}|${colors.cacheKey()}|${code.hashCode()}|${code.length}"
    synchronized(highlightCacheLock) {
        highlightCache[key]?.let { return it }
    }

    if (lang.equals("diff", ignoreCase = true) || lang.equals("patch", ignoreCase = true)) {
        val out = highlightDiff(code, colors)
        synchronized(highlightCacheLock) { highlightCache[key] = out }
        return out
    }

    val spec = specFor(lang) ?: return null
    val tokens = lex(code, spec)
    val out =
        buildAnnotatedString {
            append(code)
            for ((start, end, role) in tokens) {
                if (start >= end || start >= code.length) continue
                val safeEnd = minOf(end, code.length)
                val style =
                    when (role) {
                        CodeTokenRole.KEYWORD -> SpanStyle(color = colors.keyword, fontWeight = FontWeight.Medium)
                        CodeTokenRole.TYPE -> SpanStyle(color = colors.type)
                        CodeTokenRole.STRING -> SpanStyle(color = colors.string)
                        CodeTokenRole.COMMENT -> SpanStyle(color = colors.comment, fontStyle = FontStyle.Italic)
                        CodeTokenRole.NUMBER -> SpanStyle(color = colors.number)
                        CodeTokenRole.FUNCTION -> SpanStyle(color = colors.function)
                        CodeTokenRole.ANNOTATION -> SpanStyle(color = colors.annotation)
                        else -> continue
                    }
                addStyle(style, start, safeEnd)
            }
        }
    synchronized(highlightCacheLock) { highlightCache[key] = out }
    return out
}

/** 去掉缓存（主题切换时颜色会变，key 已包含颜色所以其实不需要，留作内存压力时清理）。 */
internal fun trimHighlightCache() {
    synchronized(highlightCacheLock) { highlightCache.clear() }
}
