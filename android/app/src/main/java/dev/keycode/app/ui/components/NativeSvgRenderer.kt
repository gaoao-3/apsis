package dev.keycode.app.ui.components

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.RectF
import androidx.compose.ui.graphics.asImageBitmap
import com.caverock.androidsvg.PreserveAspectRatio
import com.caverock.androidsvg.SVG
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * 原生 Android Canvas SVG 极速光栅化通道（基于 AndroidSVG）：
 * - 零 WebView 启动开销（省去 ~300-600ms 冷启与 ~60MB Chromium 进程内存）
 * - 零 PNG 编码 / Base64 编解码 / JNI 桥接回传，直接在 Dispatchers.Default 线程绘制到 Bitmap
 * - 多张 SVG 可完全并行渲染，遇到 foreignObject / filter / CSS 动画等复杂特性自动静默回退 WebView
 */
internal object NativeSvgRenderer {
    private val SCRIPT_BLOCK_REGEX = Regex("<script\\b[^>]*>[\\s\\S]*?</script>", RegexOption.IGNORE_CASE)
    private val TITLE_REGEX = Regex("<title\\b[^>]*>([\\s\\S]*?)</title>", RegexOption.IGNORE_CASE)
    private val SVG_OPEN_TAG_REGEX = Regex("<svg\\b([^>]*)>", RegexOption.IGNORE_CASE)
    private val VIEWBOX_ATTR_REGEX = Regex("""viewBox\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    private val WIDTH_ATTR_REGEX = Regex("""\bwidth\s*=\s*["']\s*([0-9]+(?:\.[0-9]+)?)(?:px)?\s*["']""", RegexOption.IGNORE_CASE)
    private val HEIGHT_ATTR_REGEX = Regex("""\bheight\s*=\s*["']\s*([0-9]+(?:\.[0-9]+)?)(?:px)?\s*["']""", RegexOption.IGNORE_CASE)
    private val RECT_TAG_REGEX = Regex("<rect\\b([^>]*)/?>", RegexOption.IGNORE_CASE)
    private val SVG_CSS_COLOR_REGEX = Regex("""((?:^|[;{\s"'])(?:fill|stroke)\s*:\s*)([^;}"'\r\n]+)""", RegexOption.IGNORE_CASE)
    private val NON_NONE_STROKE_REGEX = Regex("""(?:\bstroke\s*=\s*["'](?!(?:none|transparent)["'])[^"']+["']|stroke\s*:\s*(?!(?:none|transparent)\b)[^;}"'\r\n]+)""", RegexOption.IGNORE_CASE)
    private val FILL_ATTR_REGEX = Regex("""\bfill\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    private val STROKE_ATTR_REGEX = Regex("""\bstroke\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    private val CURRENT_COLOR_REGEX = Regex("""\bcurrentColor\b""", RegexOption.IGNORE_CASE)
    private val TEXT_OPEN_TAG_REGEX = Regex("<(text|tspan)\\b([^>]*)>", RegexOption.IGNORE_CASE)

    private val DARK_INK_COLORS = setOf(
        "#000", "#000000", "#0f172a", "#111", "#111111", "#18181b", "#1a1a1a",
        "#1f2937", "#222", "#222222", "#27272a", "#333", "#333333", "black", "rgb(0,0,0)",
    )
    private val LIGHT_INK_COLORS = setOf(
        "#fff", "#ffffff", "#f8fafc", "#f4f4f5", "#f1f5f9", "#eef1f6", "#e5e7eb",
        "#e2e8f0", "#eeeeee", "#eee", "white", "rgb(255,255,255)",
    )

    /** 仅在 AndroidSVG 原生完全支持的特性范围内走极速通道，其余无缝回退无头 WebView。 */
    fun canUseNativeFastPath(rawSvg: String): Boolean {
        val lower = rawSvg.lowercase()
        if (!lower.contains("<svg")) return false
        val unsupportedTokens = listOf(
            "<foreignobject",
            "<filter",
            "<fegaussianblur",
            "<fedropshadow",
            "<animate",
            "<set ",
            "@keyframes",
            "var(--",
            "mix-blend-mode",
            "backdrop-filter",
            "url(http",
        )
        return unsupportedTokens.none { lower.contains(it) }
    }

    /** 同步极速解析 SVG 的固有宽高（< 0.05ms），用于占位符零跳动预排版。 */
    fun extractIntrinsicSize(rawSvg: String): Pair<Float, Float>? {
        val openTag = SVG_OPEN_TAG_REGEX.find(rawSvg)?.groupValues?.getOrNull(1) ?: return null
        val wAttr = WIDTH_ATTR_REGEX.find(openTag)?.groupValues?.getOrNull(1)?.toFloatOrNull()
        val hAttr = HEIGHT_ATTR_REGEX.find(openTag)?.groupValues?.getOrNull(1)?.toFloatOrNull()
        if (wAttr != null && hAttr != null && wAttr > 0f && hAttr > 0f) {
            return wAttr to hAttr
        }
        val vbRaw = VIEWBOX_ATTR_REGEX.find(openTag)?.groupValues?.getOrNull(1)
        if (!vbRaw.isNullOrBlank()) {
            val parts = vbRaw.trim().split(Regex("[\\s,]+")).mapNotNull { it.toFloatOrNull() }
            if (parts.size >= 4 && parts[2] > 0f && parts[3] > 0f) {
                return parts[2] to parts[3]
            }
        }
        return null
    }

    /** 同步估算 SVG 宽高比（用于加载态精确锁定高度，避免出图瞬间布局跳动）。 */
    fun extractAspectRatio(rawSvg: String): Float? {
        val (w, h) = extractIntrinsicSize(rawSvg) ?: return null
        if (h <= 0f) return null
        return ((w + 24f) / (h + 24f)).coerceIn(0.65f, 3.2f)
    }

    fun extractTitle(rawSvg: String): String? =
        TITLE_REGEX.find(rawSvg)
            ?.groupValues
            ?.getOrNull(1)
            ?.replace(Regex("\\s+"), " ")
            ?.trim()
            ?.takeIf { it.isNotEmpty() }

    /** 清洗并提取纯净 `<svg>...</svg>` XML，补齐默认命名空间。 */
    fun sanitizeSvgXml(rawSvg: String): String? {
        val noBom = rawSvg.trimStart('\uFEFF')
        val noScript = SCRIPT_BLOCK_REGEX.replace(noBom, "")
        val start = noScript.indexOf("<svg", ignoreCase = true)
        val end = noScript.lastIndexOf("</svg>", ignoreCase = true)
        if (start < 0 || end < start) return null
        var slice = noScript.substring(start, end + 6).trim()
        val openMatch = SVG_OPEN_TAG_REGEX.find(slice) ?: return null
        val attrs = openMatch.groupValues[1]
        if (!Regex("""\bxmlns\s*=""", RegexOption.IGNORE_CASE).containsMatchIn(attrs)) {
            slice = slice.replaceRange(
                openMatch.range,
                "<svg xmlns=\"http://www.w3.org/2000/svg\"$attrs>",
            )
        }
        return slice
    }

    /** 检测 SVG 是否自带大面积不透明画布背景（若是则保留作者原配色，不做深浅色自动反转）。 */
    fun hasOpaqueCanvasBackground(svgXml: String): Boolean {
        val (intrinsicW, intrinsicH) = extractIntrinsicSize(svgXml) ?: (0f to 0f)
        for (match in RECT_TAG_REGEX.findAll(svgXml).take(3)) {
            val attrs = match.groupValues[1]
            val fill = FILL_ATTR_REGEX.find(attrs)?.groupValues?.getOrNull(1)?.trim()?.lowercase().orEmpty()
            if (fill.isEmpty() || fill == "none" || fill == "transparent" || fill.startsWith("url(")) continue
            val isFullPct = attrs.contains(Regex("""\bwidth\s*=\s*["']100%["']""", RegexOption.IGNORE_CASE)) &&
                attrs.contains(Regex("""\bheight\s*=\s*["']100%["']""", RegexOption.IGNORE_CASE))
            if (isFullPct) return true
            if (intrinsicW > 0f && intrinsicH > 0f) {
                val rw = WIDTH_ATTR_REGEX.find(attrs)?.groupValues?.getOrNull(1)?.toFloatOrNull() ?: 0f
                val rh = HEIGHT_ATTR_REGEX.find(attrs)?.groupValues?.getOrNull(1)?.toFloatOrNull() ?: 0f
                if (rw >= intrinsicW * 0.85f && rh >= intrinsicH * 0.85f) return true
            }
        }
        return false
    }

    /**
     * 深浅主题自适应预处理：
     * 1. 解析 `currentColor` 为当前前景十六进制色（兼容 AndroidSVG 与 WebView）
     * 2. 若 SVG 无自带不透明画布背景：
     *    - 为未显式指定 `fill` 的 `<text>` / `<tspan>` 补齐前景色，杜绝深色模式下默认黑字隐身
     *    - 深色模式下自动提亮纯黑/极暗描边与文字；浅色模式下自动加深纯白/极浅描边与文字
     */
    fun adaptSvgForTheme(
        rawSvg: String,
        isDark: Boolean,
        foregroundHex: String,
    ): String {
        val base = sanitizeSvgXml(rawSvg) ?: return rawSvg
        var adapted = CURRENT_COLOR_REGEX.replace(base, foregroundHex)
        if (hasOpaqueCanvasBackground(adapted)) {
            return adapted
        }

        val targetIncompatible = if (isDark) DARK_INK_COLORS else LIGHT_INK_COLORS

        // 1. Remap incompatible stroke & fill colors in attributes and inline styles
        adapted = STROKE_ATTR_REGEX.replace(adapted) { m ->
            val norm = m.groupValues[1].trim().lowercase().replace(" ", "")
            if (norm in targetIncompatible) """stroke="$foregroundHex"""" else m.value
        }
        adapted = FILL_ATTR_REGEX.replace(adapted) { m ->
            val norm = m.groupValues[1].trim().lowercase().replace(" ", "")
            if (norm in targetIncompatible) """fill="$foregroundHex"""" else m.value
        }
        adapted = SVG_CSS_COLOR_REGEX.replace(adapted) { m ->
            val prefix = m.groupValues[1]
            val norm = m.groupValues[2].trim().lowercase().replace(" ", "")
            if (norm in targetIncompatible) "$prefix$foregroundHex" else m.value
        }

        // 2. Dark mode: inject root foreground fill on fill-only icons that omit fill altogether (default black ink)
        if (isDark) {
            val openMatch = SVG_OPEN_TAG_REGEX.find(adapted)
            if (openMatch != null) {
                val rootAttrs = openMatch.groupValues[1]
                val hasRootFill = FILL_ATTR_REGEX.containsMatchIn(rootAttrs) ||
                    Regex("""(?:^|[;\s"'])fill\s*:""", RegexOption.IGNORE_CASE).containsMatchIn(rootAttrs)
                if (!hasRootFill && !NON_NONE_STROKE_REGEX.containsMatchIn(adapted)) {
                    adapted = adapted.replaceRange(openMatch.range, "<svg fill=\"$foregroundHex\"$rootAttrs>")
                }
            }
        }

        // 3. Fix <text> / <tspan> fills: inject foregroundHex when omitted or incompatible with current theme
        adapted = TEXT_OPEN_TAG_REGEX.replace(adapted) { m ->
            val tag = m.groupValues[1]
            val attrs = m.groupValues[2]
            val fillMatch = FILL_ATTR_REGEX.find(attrs)
            if (fillMatch == null) {
                if (attrs.contains("style=", ignoreCase = true) && attrs.contains("fill:", ignoreCase = true)) {
                    m.value
                } else {
                    "<$tag fill=\"$foregroundHex\"$attrs>"
                }
            } else {
                val norm = fillMatch.groupValues[1].trim().lowercase().replace(" ", "")
                if (norm in targetIncompatible) {
                    val replacedAttrs = attrs.replaceRange(fillMatch.range, """fill="$foregroundHex"""")
                    "<$tag$replacedAttrs>"
                } else {
                    m.value
                }
            }
        }

        return adapted
    }

    suspend fun renderToDiagram(
        rawSvg: String,
        isDark: Boolean,
        foregroundHex: String,
        dpr: Float,
        maxBitmapSide: Int = 1680,
    ): Result<RenderedDiagram> = dev.keycode.app.ui.theme.KeyCodeThreadScheduler.Global.withLane(
        dev.keycode.app.ui.theme.KeyCodeWorkLane.BACKGROUND_COMPUTE,
    ) {
        runCatching {
            val cleanXml = adaptSvgForTheme(rawSvg, isDark = isDark, foregroundHex = foregroundHex)
            if (!cleanXml.contains("<svg", ignoreCase = true)) {
                throw IllegalArgumentException("未找到有效 <svg> 片段")
            }
            val svg = SVG.getFromString(cleanXml)

            val parsedSize = extractIntrinsicSize(cleanXml)
            val vb: RectF? = svg.documentViewBox
            val intrinsicW = when {
                parsedSize != null -> parsedSize.first
                vb != null && vb.width() > 0f -> vb.width()
                svg.documentWidth > 0f -> svg.documentWidth
                else -> 360f
            }.coerceIn(16f, 2048f)
            val intrinsicH = when {
                parsedSize != null -> parsedSize.second
                vb != null && vb.height() > 0f -> vb.height()
                svg.documentHeight > 0f -> svg.documentHeight
                else -> 220f
            }.coerceIn(16f, 2048f)

            if (vb == null || vb.width() <= 0f || vb.height() <= 0f) {
                svg.setDocumentViewBox(0f, 0f, intrinsicW, intrinsicH)
            }
            svg.setDocumentPreserveAspectRatio(PreserveAspectRatio.LETTERBOX)

            val padCss = 12f
            val totalCssW = ceil(intrinsicW + padCss * 2f).toInt()
            val totalCssH = ceil(intrinsicH + padCss * 2f).toInt()

            val safeDpr = dpr.coerceIn(1.5f, 3.0f)
            var rawW = max(1, ceil(totalCssW * safeDpr).toInt())
            var rawH = max(1, ceil(totalCssH * safeDpr).toInt())
            if (max(intrinsicW, intrinsicH) <= 128f) {
                val rawLongest = max(rawW, rawH)
                if (rawLongest in 1 until 320) {
                    val iconBoost = 320f / rawLongest.toFloat()
                    rawW = ceil(rawW * iconBoost).toInt()
                    rawH = ceil(rawH * iconBoost).toInt()
                }
            }
            val longest = max(rawW, rawH)
            val scale = if (longest > maxBitmapSide) maxBitmapSide.toFloat() / longest.toFloat() else 1f
            val bmpW = max(1, (rawW * scale).roundToInt())
            val bmpH = max(1, (rawH * scale).roundToInt())
            val padPx = (padCss * safeDpr * scale).roundToInt().coerceAtLeast(0)
            val drawW = (bmpW - padPx * 2).coerceAtLeast(1).toFloat()
            val drawH = (bmpH - padPx * 2).coerceAtLeast(1).toFloat()

            svg.setDocumentWidth(drawW)
            svg.setDocumentHeight(drawH)

            val bitmap = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            canvas.save()
            canvas.translate(padPx.toFloat(), padPx.toFloat())
            svg.renderToCanvas(canvas, RectF(0f, 0f, drawW, drawH))
            canvas.restore()
            bitmap.prepareToDraw()

            RenderedDiagram(
                bitmap = bitmap,
                imageBitmap = bitmap.asImageBitmap(),
                cssWidth = totalCssW,
                cssHeight = totalCssH,
                title = extractTitle(cleanXml),
                usedNativeFastPath = true,
            )
        }
    }
}
