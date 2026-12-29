package dev.keycode.app.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownPlainTextTest {
    @Test
    fun convertDropsMarkupButKeepsContent() {
        val md =
            """
            ## 结论

            **改法**：把 `selectable` 打开。

            ```kotlin
            val x = 1
            ```

            - 第一项
            - 第二项
            """.trimIndent()

        val plain = MarkdownPlainText.convert(md)
        assertFalse("标题井号应被去掉", plain.contains("##"))
        assertFalse("粗体星号应被去掉", plain.contains("**"))
        assertFalse("行内反引号应被去掉", plain.contains("`"))
        assertFalse("围栏标记应被去掉", plain.contains("```"))
        assertTrue(plain.contains("结论"))
        assertTrue(plain.contains("改法"))
        assertTrue(plain.contains("val x = 1"))
        assertTrue(plain.contains("· 第一项"))
        assertTrue(plain.contains("· 第二项"))
    }

    @Test
    fun convertKeepsLinkTargetsAndImageAlt() {
        val plain = MarkdownPlainText.convert("见 [文档](https://example.com/a) 与 ![截图](https://x/y.png)")
        assertTrue(plain.contains("文档（https://example.com/a）"))
        assertTrue(plain.contains("截图"))
        assertFalse(plain.contains("]("))
    }

    @Test
    fun convertStripsHiddenNextStepComments() {
        val plain = MarkdownPlainText.convert("好了。\n\n<!--apsis-next: 下一步-->")
        assertEquals("好了。", plain)
    }

    @Test
    fun convertHandlesBlankAndCodeOnly() {
        assertEquals("", MarkdownPlainText.convert("   "))
        assertEquals("echo hi", MarkdownPlainText.convert("```bash\necho hi\n```"))
    }

    @Test
    fun convertProtectsCodeBlocksAndFormatsTablesTasksCalloutsAndBr() {
        val md =
            """
            > [!WARNING]
            > 请检查参数<br/>再继续。

            - [x] 已完成任务
            - [ ] 待办任务

            | 列A | 列B |
            | --- | --- |
            | 值1 | a \| b |

            ```python
            # python comment must remain
            def __init__(self, *args):
                return `literal`
            ```
            """.trimIndent()

        val plain = MarkdownPlainText.convert(md)
        assertTrue(plain.contains("【注意】"))
        assertTrue(plain.contains("请检查参数\n再继续。"))
        assertTrue(plain.contains("☑ 已完成任务"))
        assertTrue(plain.contains("☐ 待办任务"))
        assertTrue(plain.contains("列A  |  列B\n值1  |  a | b"))
        assertTrue(plain.contains("# python comment must remain"))
        assertTrue(plain.contains("def __init__(self, *args):"))
        assertTrue(plain.contains("return `literal`"))
    }

    @Test
    fun convertStripsInlineHtmlFormattingButPreservesInlineCode() {
        val md = "快捷键 <kbd>Ctrl+C</kbd>，支持 <b>加粗</b>、<u>下划线</u>、<mark>高亮</mark>、<sub>2</sub>、<sup>3</sup>，以及行内代码 `<b>literal</b>` 和 `__init__`。"
        val plain = MarkdownPlainText.convert(md)

        assertTrue(plain.contains("Ctrl+C"))
        assertTrue(plain.contains("加粗"))
        assertTrue(plain.contains("下划线"))
        assertTrue(plain.contains("高亮"))
        assertTrue(plain.contains("<b>literal</b>"))
        assertTrue(plain.contains("__init__"))
        assertFalse(plain.contains("<kbd>"))
        assertFalse(plain.contains("<b>加粗</b>"))
        assertFalse(plain.contains("<u>"))
        assertFalse(plain.contains("<mark>"))
        assertFalse(plain.contains("<sub>"))
        assertFalse(plain.contains("<sup>"))

        val segs = MessageSegments.splitRich(md)
        val display = segs.first().displayText
        assertFalse(display.contains("<kbd>"))
        assertFalse(display.contains("<b>加粗</b>"))
        assertFalse(display.contains("<u>"))
        assertFalse(display.contains("<mark>"))
        assertTrue(display.contains("Ctrl+C"))
        assertTrue(display.contains("<b>literal</b>"))
    }

    @Test
    fun convertKeepsMultiRowTableHeaderSeparatedFromFirstRow() {
        val md =
            """
            | 范围 / 方法 | 拆分前 | 拆分后 |
            | --- | ---: | ---: |
            | 全包总方法数 | 39,031 | **39,014** |
            | `10,000 ~ 11,999` | 8 | 6 |
            | `9,000 ~ 9,999` | 3 | 2 |
            """.trimIndent()

        val plain = MarkdownPlainText.convert(md)
        assertEquals(
            listOf(
                "范围 / 方法  |  拆分前  |  拆分后",
                "全包总方法数  |  39,031  |  39,014",
                "10,000 ~ 11,999  |  8  |  6",
                "9,000 ~ 9,999  |  3  |  2",
            ),
            plain.lines(),
        )
    }
}

class MessageSegmentsTest {
    @Test
    fun splitsParagraphsAndKeepsCodeBlockWhole() {
        val md =
            """
            第一段。

            第二段。

            ```kotlin
            val a = 1
            val b = 2
            ```
            """.trimIndent()
        val segs = MessageSegments.split(md)
        assertEquals(listOf("第一段。", "第二段。", "val a = 1\nval b = 2"), segs)
    }

    @Test
    fun longParagraphSplitsOnSentenceEndAndDropsHiddenComments() {
        val body = "甲".repeat(120) + "。" + "乙".repeat(120) + "！"
        val segs = MessageSegments.split("$body\n\n<!--apsis-next: 下一步-->")
        assertEquals(2, segs.size)
        assertTrue(segs[0].endsWith("。"))
        assertTrue(segs[1].endsWith("！"))
        assertFalse(segs.joinToString().contains("apsis-next"))
    }

    @Test
    fun segmentsAreDisplayReadyWithoutMarkup() {
        val segs = MessageSegments.split("## 标题\n\n**加粗**的句子，带 `code` 内联。\n\n```kotlin\nval a = 1\n```")
        assertTrue(segs.none { it.contains("##") || it.contains("**") || it.contains("`") })
        assertTrue(segs.contains("标题"))
        assertTrue("代码片段内容必须保留", segs.any { it.contains("val a = 1") })
    }

    @Test
    fun joinUsesBlankLineBetweenSegments() {
        assertEquals("a\n\nb", MessageSegments.join(listOf("a", "b")))
    }

    @Test
    fun splitRichSeparatesMarkdownAndPlainTextAndIdentifiesKinds() {
        val md =
            """
            ## 概要

            **重要**说明。

            | 项 | 值 |
            | --- | --- |
            | A | 1 |

            ```kt
            val x = 1
            ```
            """.trimIndent()
        val items = MessageSegments.splitRich(md)
        assertEquals(
            listOf(SegmentKind.HEADING, SegmentKind.PROSE, SegmentKind.TABLE, SegmentKind.CODE),
            items.map { it.kind },
        )
        assertEquals("KT", items[3].metaLabel)

        val joinedMd = MessageSegments.joinMarkdown(items)
        val joinedPlain = MessageSegments.joinPlainText(items)
        assertTrue(joinedMd.contains("## 概要"))
        assertTrue(joinedMd.contains("**重要**"))
        assertTrue(joinedMd.contains("```kt"))
        assertFalse(joinedPlain.contains("##"))
        assertFalse(joinedPlain.contains("**"))
        assertFalse(joinedPlain.contains("```"))
        assertTrue(joinedPlain.contains("val x = 1"))
    }

    @Test
    fun splitRichIsolatesAdjacentHeadingLongTableAndTrailingProse() {
        val md =
            """
            ### 一、DEX 指令数前后对比
            | 范围 / 方法 | 拆分前 | 拆分后 |
            |---|---:|---:|
            | 全包总方法数（去重后净减 17 个） | `39,031` | **`39,014`** |
            | `>= 16,384` / `12,000 ~ 16,383` | `0` / `0` | **`0` / `0`** |
            | `10,000 ~ 11,999` / `9,000 ~ 9,999` | `8` / `3` | **`6` / `2`** |
            | `ChatMessageListKt.MessageItem` | `11,602` | **`< 1,500`** |
            补充说明：以上统计基于最新 Debug APK 实测。
            """.trimIndent()

        val items = MessageSegments.splitRich(md)
        assertEquals(
            listOf(SegmentKind.HEADING, SegmentKind.TABLE, SegmentKind.PROSE),
            items.map { it.kind },
        )
        assertEquals("一、DEX 指令数前后对比", items[0].displayText)
        assertEquals("表格", items[1].metaLabel)
        assertTrue(items[1].rawMarkdown.length > 200)
        assertEquals(5, items[1].displayText.lines().size)
        assertEquals("范围 / 方法  |  拆分前  |  拆分后", items[1].displayText.lines()[0])
        assertTrue(items[1].displayText.lines()[1].startsWith("全包总方法数"))
        assertEquals("补充说明：以上统计基于最新 Debug APK 实测。", items[2].displayText)
    }

    @Test
    fun splitRichIsolatesHeadingImmediatelyBeforeBulletList() {
        val md =
            """
            ### 变更要点
            - 第一项
            - 第二项
            """.trimIndent()

        val items = MessageSegments.splitRich(md)
        assertEquals(listOf(SegmentKind.HEADING, SegmentKind.LIST), items.map { it.kind })
        assertEquals("变更要点", items[0].displayText)
        assertTrue(items[1].displayText.contains("· 第一项\n· 第二项"))
    }
}

class ClipboardHelperTest {
    @Test
    fun extractAllCodeBlocksHandlesVariableFencesTildesMultipleAndUnclosed() {
        val md =
            """
            ````markdown
            ```inner
            nested
            ```
            ````

            ~~~sh
            echo hi
            ~~~

            ```python
            unclosed = True
            """.trimIndent()
        val blocks = extractAllCodeBlocks(md)
        assertEquals(3, blocks.size)
        assertEquals("markdown", blocks[0].lang)
        assertTrue(blocks[0].code.contains("```inner"))
        assertEquals("sh", blocks[1].lang)
        assertEquals("echo hi", blocks[1].code)
        assertEquals("python", blocks[2].lang)
        assertEquals("unclosed = True", blocks[2].code)

        val joined = joinExtractedCodeBlocks(blocks)
        assertTrue(joined.contains("echo hi\n\nunclosed = True"))
    }

    @Test
    fun normalizeCopiedTextConvertsLineEndingsAndStripsThinSpaces() {
        assertEquals("a\nb\ncode", normalizeCopiedText("a\r\nb\r\u2009code\u200A"))
    }

    @Test
    fun computeQuickMenuPopupPositionFlipsBelowTopBarAndClampsToViewport() {
        val window = androidx.compose.ui.unit.IntSize(width = 1080, height = 2400)
        val popup = androidx.compose.ui.unit.IntSize(width = 600, height = 180)
        val topSafe = 260
        val bottomSafe = 220

        // 1. 屏幕中部空间充足 -> 弹在手指上方并水平居中
        val mid = computeQuickMenuPopupPosition(
            anchorBounds = androidx.compose.ui.unit.IntRect(100, 900, 980, 1300),
            localAnchor = androidx.compose.ui.geometry.Offset(440f, 150f),
            windowSize = window,
            popupSize = popup,
            topSafePx = topSafe,
            bottomSafePx = bottomSafe,
            edgeGapPx = 24,
            verticalGapPx = 24,
        )
        assertEquals(240, mid.x)
        assertEquals(1050 - 180 - 24, mid.y)

        // 2. 贴近顶栏上方放不下 -> 自动翻转到手指下方，绝不压住顶栏
        val nearTop = computeQuickMenuPopupPosition(
            anchorBounds = androidx.compose.ui.unit.IntRect(100, 180, 980, 800),
            localAnchor = androidx.compose.ui.geometry.Offset(40f, 120f),
            windowSize = window,
            popupSize = popup,
            topSafePx = topSafe,
            bottomSafePx = bottomSafe,
            edgeGapPx = 24,
            verticalGapPx = 24,
        )
        assertEquals(24, nearTop.x)
        assertEquals(300 + 24, nearTop.y)

        // 3. 贴右边界 -> 向左夹紧到安全边距内
        val nearRight = computeQuickMenuPopupPosition(
            anchorBounds = androidx.compose.ui.unit.IntRect(200, 1000, 1060, 1200),
            localAnchor = androidx.compose.ui.geometry.Offset(840f, 100f),
            windowSize = window,
            popupSize = popup,
            topSafePx = topSafe,
            bottomSafePx = bottomSafe,
            edgeGapPx = 24,
            verticalGapPx = 24,
        )
        assertEquals(1080 - 600 - 24, nearRight.x)

        // 4. LazyColumn 中 anchorBounds 为 0 时，useWindowCoordinates=true 仍能精确贴合手指
        val winCoords = computeQuickMenuPopupPosition(
            anchorBounds = androidx.compose.ui.unit.IntRect(0, 0, 0, 0),
            localAnchor = androidx.compose.ui.geometry.Offset(540f, 1800f),
            windowSize = window,
            popupSize = popup,
            topSafePx = topSafe,
            bottomSafePx = bottomSafe,
            edgeGapPx = 24,
            verticalGapPx = 24,
            useWindowCoordinates = true,
        )
        assertEquals(240, winCoords.x)
        assertEquals(1800 - 180 - 24, winCoords.y)
    }
}
