package dev.keycode.app.ui.components

import dev.keycode.app.data.PendingUiRequest
import dev.keycode.app.data.ThreadSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ThreadInboxAndP1HelpersTest {
    private fun thread(
        id: String,
        status: String = "idle",
        isCompacting: Boolean = false,
        pending: PendingUiRequest? = null,
    ) = ThreadSummary(
        id = id,
        title = "Thread $id",
        cwd = "/tmp/$id",
        status = status,
        isCompacting = isCompacting,
        pendingRequest = pending,
    )

    @Test
    fun drawerInboxFiltersPartitionAttentionAndRunningThreads() {
        val list = listOf(
            thread("t_run", status = "running"),
            thread("t_compact", status = "idle", isCompacting = true),
            thread("t_wait", status = "waiting"),
            thread("t_err", status = "error"),
            thread("t_done", status = "idle"),
            thread("t_idle", status = "idle"),
        )
        val unseen = setOf("t_done")

        val counts = computeDrawerInboxFilterCounts(list, unseen)
        assertEquals(6, counts.all)
        assertEquals(3, counts.attention) // waiting + error + unseen done
        assertEquals(2, counts.running) // running + compacting

        assertEquals(
            listOf("t_wait", "t_err", "t_done"),
            filterDrawerInboxThreads(list, DrawerInboxFilter.ATTENTION, unseen).map { it.id },
        )
        assertEquals(
            listOf("t_run", "t_compact"),
            filterDrawerInboxThreads(list, DrawerInboxFilter.RUNNING, unseen).map { it.id },
        )
        assertEquals(6, filterDrawerInboxThreads(list, DrawerInboxFilter.ALL, unseen).size)
    }

    @Test
    fun resolveProjectBadgeSpecExtractsMonogramsAndDeterministicTones() {
        val ke = resolveProjectBadgeSpec("keycode", "/home/hina/projects/keycode")
        val keRepeat = resolveProjectBadgeSpec("keycode", "/home/hina/projects/keycode")
        assertEquals("KE", ke.monogram)
        assertEquals(ke.toneIndex, keRepeat.toneIndex)

        assertEquals("T3", resolveProjectBadgeSpec("t3code", "/projects/t3code").monogram)
        assertEquals("MA", resolveProjectBadgeSpec("my-app", "/projects/my-app").monogram)
        assertEquals("AC", resolveProjectBadgeSpec("apsis_client", "/projects/apsis_client").monogram)
        assertEquals("千", resolveProjectBadgeSpec("千夏主题", "/projects/chinatsu").monogram)
        assertEquals("FO", resolveProjectBadgeSpec("", "/tmp/foo-bar").monogram.take(1) + "O")
        assertEquals("FB", resolveProjectBadgeSpec("", "/tmp/foo-bar").monogram)
        assertTrue(ke.toneIndex in 0 until 8)
    }

    @Test
    fun threadRowPresetsAndMetaSlotFilteringWorkCleanly() {
        val balanced = ThreadRowDisplayConfig(
            detailed = true,
            titleMaxLines = 2,
            visibleSlots = ThreadRowMetaSlot.DEFAULT_KEYS,
            showElapsedTimer = true,
        )
        assertEquals(ThreadRowPreset.BALANCED, detectMatchingThreadRowPreset(balanced))
        assertEquals("双行均衡", summarizeThreadRowConfig(balanced))

        val engineering = ThreadRowDisplayConfig(
            detailed = true,
            titleMaxLines = 2,
            visibleSlots = ThreadRowMetaSlot.ALL_KEYS,
            showElapsedTimer = true,
        )
        assertEquals(ThreadRowPreset.ENGINEERING, detectMatchingThreadRowPreset(engineering))

        val custom = balanced.copy(visibleSlots = setOf(ThreadRowMetaSlot.MODEL.key))
        assertNull(detectMatchingThreadRowPreset(custom))
        assertEquals("自定义 · 1 项", summarizeThreadRowConfig(custom))

        assertTrue(
            hasThreadRowMeta(
                branch = "main",
                worktreePath = null,
                todoTotal = 0,
                contextPercent = 0.0,
                modelLabel = "Gemini 4 Neon",
                visibleSlots = setOf(ThreadRowMetaSlot.MODEL.key),
            ),
        )
        assertFalse(
            hasThreadRowMeta(
                branch = "main",
                worktreePath = "/wt/a",
                todoTotal = 3,
                contextPercent = 42.0,
                modelLabel = null,
                visibleSlots = setOf(ThreadRowMetaSlot.MODEL.key),
            ),
        )
        assertNotEquals(ThreadRowPreset.COMPACT, detectMatchingThreadRowPreset(engineering))
    }
}
