package dev.keycode.app.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 覆盖 CommonMark + GFM 解析（表格、删除线、有序列表、任务列表、嵌套行内样式、
 * 块级/行内公式、货币防误伤、图片块、引用块嵌套、HTML 注释过滤）与轻量语法高亮。
 */
class MarkdownAndSyntaxTest {
    private val inlineColors =
        InlineColors(
            text = Color.White,
            link = Color.Cyan,
            code = Color.Green,
            codeBg = Color.DarkGray,
            math = Color.Yellow,
            mathBg = Color.DarkGray,
        )

    private val highlightColors =
        HighlightColors(
            keyword = Color(0xFF7AA2F7),
            type = Color(0xFFE0AF68),
            string = Color(0xFF9ECE6A),
            comment = Color(0xFF565F89),
            number = Color(0xFFFF9E64),
            function = Color(0xFFC0CAF5),
            annotation = Color(0xFFBB9AF7),
            diffAdd = Color(0xFF9ECE6A),
            diffDel = Color(0xFFF7768E),
            diffMeta = Color(0xFF7DCFFF),
        )

    @Test
    fun `splitBlocks parses GFM tables with inline formatting in cells`() {
        val md =
            """
            | 模块 | 状态 | 说明 |
            | --- | --- | --- |
            | **SSE** | ~~旧轮询~~ `已上线` | 见 [文档](https://example.com) |
            """.trimIndent()

        val table = splitBlocks(md).filterIsInstance<MdBlock.TableBlock>().single()
        assertEquals(3, table.headers.size)
        assertEquals(1, table.rows.size)

        val firstCell = table.rows[0][0]
        assertTrue(firstCell.any { it is MdInline.Strong })

        val secondCell = table.rows[0][1]
        assertTrue(secondCell.any { it is MdInline.Strike })
        assertTrue(secondCell.any { it is MdInline.CodeSpan && it.text == "已上线" })

        val thirdCell = table.rows[0][2]
        assertTrue(thirdCell.any { it is MdInline.LinkSpan && it.url == "https://example.com" })
    }

    @Test
    fun `splitBlocks parses ordered lists with custom start number and nested items`() {
        val md =
            """
            3. 第三步
               - 子项 A
               - 子项 B
            4. 第四步
            """.trimIndent()

        val items = splitBlocks(md).filterIsInstance<MdBlock.ListItemBlock>()
        assertEquals(4, items.size)
        assertEquals("3.", items[0].marker)
        assertTrue(items[0].ordered)
        assertEquals(0, items[0].depth)

        assertEquals("•", items[1].marker)
        assertFalse(items[1].ordered)
        assertEquals(1, items[1].depth)

        assertEquals("4.", items[3].marker)
        assertTrue(items[3].ordered)
    }

    @Test
    fun `splitBlocks parses task lists and nested inline styles`() {
        val md =
            """
            - [x] **已完成** ~~旧方案~~
            - [ ] ***待处理*** `code`
            """.trimIndent()

        val tasks = splitBlocks(md).filterIsInstance<MdBlock.TaskItem>()
        assertEquals(2, tasks.size)
        assertTrue(tasks[0].done)
        assertTrue(tasks[0].inline.any { it is MdInline.Strong })
        assertTrue(tasks[0].inline.any { it is MdInline.Strike })

        assertFalse(tasks[1].done)
        assertTrue(tasks[1].inline.any { it is MdInline.CodeSpan && it.text == "code" })
    }

    @Test
    fun `splitBlocks extracts block and inline math while ignoring currency and fenced code`() {
        val md =
            """
            价格从 $100 涨到 $200 不算公式，但 ${'$'}E = mc^2$ 和 \(a_1 + b_2\) 是公式。

            $$
            \int_0^1 x^2 \, dx = \frac{1}{3}
            $$

            ```bash
            echo "${'$'}HOME ${'$'}PATH"
            ```
            """.trimIndent()

        val blocks = splitBlocks(md)
        val para = blocks.filterIsInstance<MdBlock.Paragraph>().first()
        val mathSpans = para.inline.filterIsInstance<MdInline.MathSpan>()
        assertEquals(listOf("E = mc^2", "a_1 + b_2"), mathSpans.map { it.formula })

        val mathBlock = blocks.filterIsInstance<MdBlock.MathBlock>().single()
        assertTrue(mathBlock.formula.contains("\\int_0^1"))

        val codeBlock = blocks.filterIsInstance<MdBlock.CodeBlock>().single()
        assertEquals("bash", codeBlock.lang)
        assertTrue(codeBlock.code.contains("\$HOME \$PATH"))
    }

    @Test
    fun `splitBlocks promotes standalone images and skips html comments`() {
        val md =
            """
            <!-- internal comment -->

            ![架构图](https://example.com/arch.png)

            > 引用里的 **重点**
            >
            > - 引用内列表
            """.trimIndent()

        val blocks = splitBlocks(md)
        assertFalse(blocks.any { it is MdBlock.CodeBlock })

        val img = blocks.filterIsInstance<MdBlock.ImageBlock>().single()
        assertEquals("https://example.com/arch.png", img.url)
        assertEquals("架构图", img.alt)

        val quote = blocks.filterIsInstance<MdBlock.QuoteBlock>().single()
        assertTrue(quote.blocks.any { it is MdBlock.Paragraph })
        assertTrue(quote.blocks.any { it is MdBlock.ListItemBlock })
    }

    @Test
    fun `renderInline applies bold italic strikethrough and bare url links`() {
        val md = "**粗体** *斜体* ~~删除~~ https://keycode.dev/docs"
        val para = splitBlocks(md).filterIsInstance<MdBlock.Paragraph>().single()
        val annotated = renderInline(para.inline, inlineColors)

        assertTrue(annotated.text.contains("粗体"))
        assertTrue(annotated.spanStyles.any { it.item.fontWeight == FontWeight.SemiBold })
        assertTrue(annotated.spanStyles.any { it.item.fontStyle == FontStyle.Italic })
        assertTrue(annotated.spanStyles.any { it.item.textDecoration == TextDecoration.LineThrough })
        assertTrue(annotated.getLinkAnnotations(0, annotated.length).any { it.item.toString().contains("https://keycode.dev/docs") })
    }

    @Test
    fun `renderInline preserves balanced parens and routes bare apsis artifact and file urls`() {
        val md = "见 https://en.wikipedia.org/wiki/Kotlin_(programming_language)。还有 apsis://artifact/art_bare01 和 file:///home/u/repo/a.kt#L9"
        val para = splitBlocks(md).filterIsInstance<MdBlock.Paragraph>().single()
        val opened = mutableListOf<String>()
        val annotated = renderInline(para.inline, inlineColors) { opened.add(it) }
        val links = annotated.getLinkAnnotations(0, annotated.length)

        assertTrue(links.any { it.item.toString().contains("https://en.wikipedia.org/wiki/Kotlin_(programming_language)") })
        assertTrue(links.any { it.item.toString().contains("artifact:art_bare01") })
        assertTrue(links.any { it.item.toString().contains("file:///home/u/repo/a.kt#L9") })
    }

    @Test
    fun `highlightCode colors kotlin diff and returns null for unknown language`() {
        val kt = highlightCode("kotlin", "fun greet(name: String) = \"hi\" // ok", highlightColors)
        assertNotNull(kt)
        assertTrue(kt!!.spanStyles.any { it.item.color == highlightColors.keyword })
        assertTrue(kt.spanStyles.any { it.item.color == highlightColors.string })
        assertTrue(kt.spanStyles.any { it.item.color == highlightColors.comment })

        val diff = highlightCode("diff", "@@ -1,2 +1,2 @@\n-old\n+new", highlightColors)
        assertNotNull(diff)
        assertTrue(diff!!.spanStyles.any { it.item.color == highlightColors.diffMeta })
        assertTrue(diff.spanStyles.any { it.item.color == highlightColors.diffDel })
        assertTrue(diff.spanStyles.any { it.item.color == highlightColors.diffAdd })

        assertNull(highlightCode("brainfuck", "+++++.", highlightColors))
    }

    @Test
    fun `computeMarkdownTableColumnWidthsDp and formatTableAsMarkdown handle mixed CJK widths and pipes`() {
        val headers = listOf("ID", "模块名称与职责说明", "状态")
        val rows = listOf(
            listOf("1", "流式渲染与图表离线引擎", "正常 | 已上线"),
            listOf("2", "短"),
        )
        val widths = computeMarkdownTableColumnWidthsDp(headers, rows)
        assertEquals(3, widths.size)
        assertTrue(widths[1] > widths[0])
        assertTrue(widths.all { it in 76..224 })

        val md = formatTableAsMarkdown(headers, rows)
        assertTrue(md.contains("""正常 \| 已上线"""))
        assertTrue(md.contains("| 2 | 短 |  |"))
    }

    @Test
    fun `splitBlocks handles inline html, callouts, and list continuation paragraphs`() {
        val md =
            """
            按 <kbd>Ctrl+C</kbd> 中断，<b>加粗</b> <u>下划线</u> <mark>高亮</mark> 第一行<br/>第二行。

            > [!WARNING]
            > 注意 **参数** 校验。

            > [!NOTE]
            > 补充说明。

            - 第一项

              第一项的续段文本。
            """.trimIndent()

        val blocks = splitBlocks(md)
        val para = blocks.filterIsInstance<MdBlock.Paragraph>().first()
        assertTrue(para.inline.any { it is MdInline.CodeSpan && it.text == "Ctrl+C" })
        assertTrue(para.inline.any { it is MdInline.Strong })
        assertTrue(para.inline.any { it is MdInline.Underline })
        assertTrue(para.inline.any { it is MdInline.Mark })
        assertTrue(para.inline.any { it === MdInline.LineBreak })

        val quotes = blocks.filterIsInstance<MdBlock.QuoteBlock>()
        assertEquals(2, quotes.size)
        assertEquals(MdCalloutKind.WARNING, quotes[0].callout)
        assertEquals(MdCalloutKind.NOTE, quotes[1].callout)
        assertFalse(quotes[0].blocks.toString().contains("[!WARNING]"))

        val listItems = blocks.filterIsInstance<MdBlock.ListItemBlock>()
        assertEquals(2, listItems.size)
        assertFalse(listItems[0].isContinuation)
        assertTrue(listItems[1].isContinuation)
        assertEquals("", listItems[1].marker)
    }

    @Test
    fun `table alignments, width expansion, markdown alignment markers, and tsv export work`() {
        val md =
            """
            | 名称 | 数量 | 占比 |
            | :--- | :---: | ---: |
            | A | 10 | 20% |
            """.trimIndent()
        val table = splitBlocks(md).filterIsInstance<MdBlock.TableBlock>().single()
        assertEquals(listOf(MdTableAlign.LEFT, MdTableAlign.CENTER, MdTableAlign.RIGHT), table.alignments)

        val expanded = computeExpandedTableColumnWidthsDp(listOf(80, 80), 320)
        assertEquals(319, expanded.sum())
        assertTrue(computeExpandedTableColumnWidthsDp(listOf(200, 200), 320) == listOf(200, 200))

        val exportedMd = formatTableAsMarkdown(
            listOf("名称", "数量", "占比"),
            listOf(listOf("A", "10", "20%")),
            table.alignments,
        )
        assertTrue(exportedMd.contains("| :--- | :---: | ---: |"))

        val tsv = formatTableAsTsv(
            listOf("名称", "说明"),
            listOf(listOf("A", "第一行\n第二行\t列")),
        )
        assertEquals("名称\t说明\nA\t第一行 第二行 列", tsv)
    }
}
