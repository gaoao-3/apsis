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

        // Running thread with stale unseenCompleted id must NOT be counted as attention
        val staleRunningCounts = computeDrawerInboxFilterCounts(list, setOf("t_done", "t_run"))
        assertEquals(3, staleRunningCounts.attention)
        assertFalse(isThreadAttention(thread("t_run", status = "running"), setOf("t_run")))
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

    @Test
    fun snoozeAndAutoResumeHelpersFormatCountdownsAndStatusSlotCleanly() {
        val nowMs = java.time.Instant.parse("2026-12-27T04:00:00Z").toEpochMilli()
        val snoozedThread = thread("t_snz").copy(snoozedUntil = "2026-12-27T04:30:00Z")
        val expiredSnooze = thread("t_exp").copy(snoozedUntil = "2026-12-27T03:59:00Z")
        val waitingSnooze = thread("t_wait", status = "waiting").copy(snoozedUntil = "2026-12-27T06:00:00Z")

        assertTrue(isThreadSnoozed(snoozedThread, nowMs))
        assertFalse(isThreadSnoozed(expiredSnooze, nowMs))
        assertFalse(isThreadSnoozed(waitingSnooze, nowMs))
        assertEquals("30m 后", formatSnoozeRemaining("2026-12-27T04:30:00Z", nowMs))
        assertEquals("2h 后", formatSnoozeRemaining("2026-12-27T06:00:00Z", nowMs))
        assertEquals("14:05", formatCountdownShort("2026-12-27T04:14:05Z", nowMs))
        assertEquals("2h 15m", formatCountdownShort("2026-12-27T06:15:00Z", nowMs))
        assertNull(formatCountdownShort("2026-12-27T03:59:00Z", nowMs))

        val (iso30, _) = computeSnoozeTarget(SnoozePreset.MIN_30, nowMs, java.time.ZoneOffset.UTC)
        assertEquals("2026-12-27T04:30:00Z", iso30)

        val armedStatus = resolveThreadRowStatus(
            status = "error",
            isCompacting = false,
            pendingRequestMethod = null,
            hasUnseenCompletion = false,
            isSelected = false,
            autoResumeArmed = true,
        )
        assertEquals(ThreadRowStatusKind.AUTO_RESUME, armedStatus?.kind)
        assertEquals("待续跑", armedStatus?.label)
    }
}
