package dev.keycode.app.ui.components

import dev.keycode.app.data.TodoItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TodoCardSummaryTest {

    @Test
    fun `summarizes all five native agy todo statuses in order`() {
        val todos = listOf(
            TodoItem(id = 1, subject = "读取代码", status = "completed"),
            TodoItem(id = 2, subject = "跳过旧逻辑", status = "skipped"),
            TodoItem(id = 3, subject = "实现优化", activeForm = "正在实现优化", status = "in_progress"),
            TodoItem(id = 4, subject = "运行测试", status = "pending"),
            TodoItem(id = 5, subject = "部署验证", status = "failed"),
        )
        val summary = summarizeTodoList(todos)
        assertEquals(5, summary.total)
        assertEquals(1, summary.completed)
        assertEquals(1, summary.skipped)
        assertEquals(1, summary.failed)
        assertEquals(1, summary.inProgress)
        assertEquals(1, summary.pending)
        assertEquals(2, summary.resolved)
        assertEquals(3, summary.unresolved)
        assertFalse(summary.isAllResolved)
        assertTrue(summary.hasActive)
        assertTrue(summary.hasFailed)
        assertEquals("正在实现优化", summary.activeItem?.activeForm)
        assertEquals("2/5", summary.compactCountLabel)
        assertEquals("2/5 · 1 失败", summary.badgeLabel)
    }

    @Test
    fun `treats completed plus skipped with no failures as all resolved`() {
        val todos = listOf(
            TodoItem(id = 1, subject = "排查", status = "completed"),
            TodoItem(id = 2, subject = "可选清理", status = "skipped"),
        )
        val summary = summarizeTodoList(todos)
        assertTrue(summary.isAllResolved)
        assertFalse(summary.hasFailed)
        assertEquals(2, summary.resolved)
        assertEquals("已结束 · 1 跳过", summary.badgeLabel)

        val pureDone = summarizeTodoList(listOf(TodoItem(id = 1, subject = "完成", status = "completed")))
        assertTrue(pureDone.isAllResolved)
        assertEquals("全部完成", pureDone.badgeLabel)
    }
}
