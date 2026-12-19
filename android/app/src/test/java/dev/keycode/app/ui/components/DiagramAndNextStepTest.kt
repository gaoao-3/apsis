package dev.keycode.app.ui.components

import coil3.size.Scale
import dev.keycode.app.data.ThemePreset
import dev.keycode.app.data.ToolCallRecord
import dev.keycode.app.ui.theme.staticPalette
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagramAndNextStepTest {

    @Test
    fun standaloneSvgDetectionDistinguishesSvgFromFullHtmlAndPlainCode() {
        val svgFence = """<svg viewBox="0 0 120 80"><rect width="120" height="80" rx="8"/></svg>"""
        assertTrue(isStandaloneSvgSnippet("svg", svgFence))
        assertTrue(isStandaloneSvgSnippet("xml", svgFence))
        assertTrue(isStandaloneSvgSnippet("html", svgFence))
        assertTrue(isStandaloneSvgSnippet("", svgFence))

        val fullHtml = "<html><body><svg viewBox=\"0 0 10 10\"></svg></body></html>"
        assertFalse(isStandaloneSvgSnippet("html", fullHtml))
        assertFalse(isStandaloneSvgSnippet("kotlin", "val x = 1"))
    }

    @Test
    fun nextStepExtractorParsesExplicitTagsAndIgnoresCodeFences() {
        val md = """
            已完成重构！

            ```html
            <!--apsis-next: 代码块里的示例不能被提取-->
            ```

            <!--apsis-next: 运行测试验证 | 查看 Git 变更-->
            <!--kettu-next: 发一版正式包-->
        """.trimIndent()

        val extracted = NextStepExtractor.extractExplicit(md)
        assertEquals(3, extracted.size)
        assertEquals("运行测试验证", extracted[0].label)
        assertEquals(NextStepIconKind.TEST, extracted[0].iconKind)
        assertTrue(extracted[0].isFromModel)

        assertEquals("查看 Git 变更", extracted[1].label)
        assertEquals(NextStepIconKind.GIT, extracted[1].iconKind)

        assertEquals("发一版正式包", extracted[2].label)
        assertEquals(NextStepIconKind.GIT, extracted[2].iconKind)

        val stripped = NextStepExtractor.stripNextStepComments(md)
        assertTrue(stripped.contains("代码块里的示例不能被提取"))
        assertFalse(stripped.contains("运行测试验证"))
        assertFalse(stripped.contains("发一版正式包"))
    }

    @Test
    fun copyableReplyNeverCarriesHiddenNextStepComments() {
        // 契约：所有「复制回复 / 复制全文」路径拿到的文本都必须是剔除注释后的干净 markdown。
        // 真实回复形态 = 围栏代码块 + 末尾连续两行 apsis-next 注释 + 无尾换行。
        val md = "## 结论\n\n```bash\necho ok\n```\n\n要我继续吗？\n\n" +
            "<!--apsis-next: 推送并延迟重启 daemon-->\n" +
            "<!--apsis-next: 先看 CI 结果-->"
        val copyable = NextStepExtractor.stripNextStepComments(md)
        assertFalse(copyable.contains("<!--"))
        assertFalse(copyable.contains("apsis-next"))
        assertTrue(copyable.contains("```bash"))
        assertTrue(copyable.endsWith("要我继续吗？"))
    }

    @Test
    fun nextStepExtractorSynthesizesContextualFallbackWhenModelOmitsTags() {
        val editTool = ToolCallRecord(
            toolCallId = "t1",
            toolName = "edit_file",
            argsSummary = "ChatScreen.kt",
            status = "done",
        )
        val afterEdit = NextStepExtractor.extractContextual(
            finalAnswerText = "已经改完 ChatScreen.kt 的布局代码。",
            toolCalls = listOf(editTool),
            failedToolCount = 0,
        )
        assertTrue(afterEdit.isNotEmpty())
        assertEquals(NextStepIconKind.TEST, afterEdit.first().iconKind)
        assertFalse(afterEdit.first().isFromModel)

        val questionReply = NextStepExtractor.extractContextual(
            finalAnswerText = "目前有两个待办，老师定：\n1. 补日志行\n2. 下沉摘要函数\n要不要我先做第 1 项？",
            toolCalls = emptyList(),
            failedToolCount = 0,
        )
        assertEquals(2, questionReply.size)
        assertEquals("先做第 1 项", questionReply[0].label)
        assertEquals(NextStepIconKind.CONFIRM, questionReply[0].iconKind)

        val abortedReply = NextStepExtractor.extractContextual(
            finalAnswerText = "⚠️ Request aborted",
            toolCalls = emptyList(),
            failedToolCount = 0,
        )
        assertEquals(2, abortedReply.size)
        assertEquals("重试刚才的请求", abortedReply[0].label)
    }

    @Test
    fun nativeSvgFastPathChecksCapabilitiesExtractsMetadataAndSanitizesScripts() {
        val simpleSvg = """
            <svg viewBox="0 0 360 120">
              <title>  架构示意图  </title>
              <script>alert(1)</script>
              <rect x="0" y="0" width="360" height="120" rx="12" fill="#181A1F"/>
            </svg>
        """.trimIndent()
        assertTrue(NativeSvgRenderer.canUseNativeFastPath(simpleSvg))
        assertEquals("架构示意图", NativeSvgRenderer.extractTitle(simpleSvg))
        assertEquals(360f to 120f, NativeSvgRenderer.extractIntrinsicSize(simpleSvg))
        val ratio = NativeSvgRenderer.extractAspectRatio(simpleSvg)!!
        assertTrue(ratio > 2.4f && ratio < 2.9f)

        val cleaned = NativeSvgRenderer.sanitizeSvgXml(simpleSvg)!!
        assertFalse(cleaned.contains("<script"))
        assertTrue(cleaned.contains("""xmlns="http://www.w3.org/2000/svg""""))

        // Complex SVG features automatically route to headless WebView fallback
        assertFalse(NativeSvgRenderer.canUseNativeFastPath("""<svg viewBox="0 0 100 100"><foreignObject><div>hi</div></foreignObject></svg>"""))
        assertFalse(NativeSvgRenderer.canUseNativeFastPath("""<svg viewBox="0 0 100 100"><defs><filter id="b"><feGaussianBlur/></filter></defs></svg>"""))
        assertFalse(NativeSvgRenderer.canUseNativeFastPath("""<svg viewBox="0 0 100 100"><rect fill="var(--accent)"/></svg>"""))

        val k1 = DiagramRenderer.buildCacheKey(DiagramKind.SVG, simpleSvg, isDark = true, accentArgb = 0xFF8AB4F8.toInt())
        val k2 = DiagramRenderer.buildCacheKey(DiagramKind.SVG, simpleSvg, isDark = false, accentArgb = 0xFF8AB4F8.toInt())
        val kHiRes = DiagramRenderer.buildCacheKey(
            DiagramKind.SVG,
            simpleSvg,
            isDark = true,
            accentArgb = 0xFF8AB4F8.toInt(),
            maxBitmapSide = DiagramRenderer.LIGHTBOX_HIRES_MAX_SIDE,
        )
        assertEquals(64, k1.length)
        assertTrue(k1 != k2)
        assertTrue(k1 != kHiRes)
    }

    @Test
    fun svgThemeAdaptationFixesInvisibleTextAndPreservesOpaqueCanvasDiagrams() {
        // Transparent SVG with black stroke + currentColor + implicit black <text>
        val transparentSvg = """
            <svg viewBox="0 0 200 100">
              <path d="M10 50 L190 50" stroke="currentColor" stroke-width="2"/>
              <rect x="20" y="20" width="160" height="60" fill="none" stroke="#000000"/>
              <text x="100" y="55">暗色模式不能隐身</text>
            </svg>
        """.trimIndent()
        assertFalse(NativeSvgRenderer.hasOpaqueCanvasBackground(transparentSvg))

        val darkAdapted = NativeSvgRenderer.adaptSvgForTheme(transparentSvg, isDark = true, foregroundHex = "#EEF1F6")
        assertFalse(darkAdapted.contains("currentColor"))
        assertTrue(darkAdapted.contains("""stroke="#EEF1F6""""))
        assertTrue(darkAdapted.contains("""<text fill="#EEF1F6""""))

        // Light mode remaps white ink to dark ink
        val whiteInkSvg = """<svg viewBox="0 0 200 100"><text x="10" y="30" fill="#FFFFFF">白字</text></svg>"""
        val lightAdapted = NativeSvgRenderer.adaptSvgForTheme(whiteInkSvg, isDark = false, foregroundHex = "#111827")
        assertTrue(lightAdapted.contains("""fill="#111827""""))

        // Opaque full-bleed white poster preserves author's exact dark text colors
        val posterSvg = """
            <svg viewBox="0 0 200 100">
              <rect x="0" y="0" width="200" height="100" fill="#FFFFFF"/>
              <text x="100" y="55" fill="#000000">保留原黑字</text>
            </svg>
        """.trimIndent()
        assertTrue(NativeSvgRenderer.hasOpaqueCanvasBackground(posterSvg))
        val posterAdapted = NativeSvgRenderer.adaptSvgForTheme(posterSvg, isDark = true, foregroundHex = "#EEF1F6")
        assertTrue(posterAdapted.contains("""fill="#000000""""))
    }

    @Test
    fun darkModeMonochromeSvgFillAndCoilDecoderHelpersWorkCleanly() {
        val explicitBlackFill = """<svg viewBox="0 0 24 24"><path fill="#000" d="M4 4h16v16H4z"/></svg>"""
        val darkExplicit = NativeSvgRenderer.adaptSvgForTheme(explicitBlackFill, isDark = true, foregroundHex = "#EEF1F6")
        assertTrue(darkExplicit.contains("""fill="#EEF1F6""""))

        val implicitSolidIcon = """<svg viewBox="0 0 24 24"><path d="M12 2L2 22h20z"/></svg>"""
        val darkImplicit = NativeSvgRenderer.adaptSvgForTheme(implicitSolidIcon, isDark = true, foregroundHex = "#EEF1F6")
        assertTrue(darkImplicit.contains("""<svg fill="#EEF1F6""""))

        assertTrue(looksLikeSvgXml("\uFEFF<?xml version=\"1.0\"?><svg viewBox=\"0 0 24 24\"></svg>"))
        assertTrue(looksLikeSvgXml("<!-- badge --><svg xmlns=\"http://www.w3.org/2000/svg\"/>"))
        assertFalse(looksLikeSvgXml("<html><body>not svg</body></html>"))

        // Small 24x24 icon upscales crisply without inflating to 1080px when height is unbounded
        assertEquals(
            120 to 120,
            computeSvgDecodeDimensions(24f, 24f, 1080, null, Scale.FIT),
        )
        // Compact 96x24 shields badge stays razor-sharp (~3.5x) without full-width distortion
        assertEquals(
            336 to 84,
            computeSvgDecodeDimensions(96f, 24f, 1080, null, Scale.FIT),
        )
        // Large diagram uses available width cleanly
        assertEquals(
            1080 to 540,
            computeSvgDecodeDimensions(800f, 400f, 1080, null, Scale.FIT),
        )
        // Explicit target box respects exact constraints
        assertEquals(
            64 to 64,
            computeSvgDecodeDimensions(24f, 24f, 64, 64, Scale.FIT),
        )
    }

    @Test
    fun mermaidMetaClassificationLayoutAndThemePaletteCoverAllChartTypes() {
        val fmFlow = """
            ---
            title: 请求路由链路
            ---
            flowchart LR
              A[App] --> B[Daemon]
        """.trimIndent()
        val flowMeta = extractMermaidMeta(fmFlow)
        assertEquals("流程图", flowMeta.typeLabel)
        assertEquals("请求路由链路", flowMeta.title)

        val pieSrc = "%% comment\npie title 模块耗时占比\n  \"SSE\" : 45\n  \"Render\" : 55"
        val pieMeta = extractMermaidMeta(pieSrc)
        assertEquals("饼图", pieMeta.typeLabel)
        assertEquals("模块耗时占比", pieMeta.title)

        val xySrc = """
            xychart-beta
              title "周调用趋势"
              x-axis [Mon, Tue, Wed]
              bar [12, 18, 25]
        """.trimIndent()
        val xyMeta = extractMermaidMeta(xySrc)
        assertEquals("趋势图", xyMeta.typeLabel)
        assertEquals("周调用趋势", xyMeta.title)

        assertEquals("时序图", extractMermaidMeta("%%{init: {}}%%\nsequenceDiagram\nA->>B: hi").typeLabel)
        assertEquals("甘特图", extractMermaidMeta("gantt\n  title 发布计划").typeLabel)

        assertEquals(DiagramLayoutMode.COMPACT_ICON, classifyDiagramLayout(DiagramKind.SVG, 24, 24))
        assertEquals(DiagramLayoutMode.PANORAMIC_SCROLL, classifyDiagramLayout(DiagramKind.MERMAID, 920, 300))
        assertEquals(DiagramLayoutMode.TALL, classifyDiagramLayout(DiagramKind.MERMAID, 280, 640))
        assertEquals(DiagramLayoutMode.STANDARD, classifyDiagramLayout(DiagramKind.MERMAID, 420, 320))

        val darkJson = DiagramRenderer.buildMermaidThemeVarsJson(
            palette = staticPalette(ThemePreset.T3_CODE, dark = true),
            isDark = true,
        )
        val obj = Json.parseToJsonElement(darkJson).jsonObject
        assertEquals("transparent", obj["xyChart"]?.jsonObject?.get("backgroundColor")?.jsonPrimitive?.contentOrNull)
        assertNotNull(obj["pie1"]?.jsonPrimitive?.contentOrNull)
        assertNotNull(obj["taskBkgColor"]?.jsonPrimitive?.contentOrNull)
        assertNotNull(obj["cScale0"]?.jsonPrimitive?.contentOrNull)
    }
}
