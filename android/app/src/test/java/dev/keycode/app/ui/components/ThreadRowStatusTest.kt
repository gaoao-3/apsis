package dev.keycode.app.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ThreadRowStatusTest {

    @Test
    fun `approval confirm preempts running compacting and unseen completion`() {
        val spec = resolveThreadRowStatus(
            status = "waiting",
            isCompacting = true,
            pendingRequestMethod = "confirm",
            hasUnseenCompletion = true,
            isSelected = false,
        )
        assertNotNull(spec)
        assertEquals(ThreadRowStatusKind.APPROVAL, spec!!.kind)
        assertEquals("审批", spec.label)
        assertTrue(spec.emphasizeTitle)
    }

    @Test
    fun `waiting non-confirm maps to input or generic waiting`() {
        val inputSpec = resolveThreadRowStatus(
            status = "waiting",
            isCompacting = false,
            pendingRequestMethod = "input",
            hasUnseenCompletion = false,
            isSelected = false,
        )
        assertEquals(ThreadRowStatusKind.INPUT, inputSpec?.kind)
        assertEquals("输入", inputSpec?.label)

        val selectSpec = resolveThreadRowStatus(
            status = "waiting",
            isCompacting = false,
            pendingRequestMethod = "select",
            hasUnseenCompletion = false,
            isSelected = false,
        )
        assertEquals(ThreadRowStatusKind.INPUT, selectSpec?.kind)
        assertEquals("输入", selectSpec?.label)

        val fallbackSpec = resolveThreadRowStatus(
            status = "waiting",
            isCompacting = false,
            pendingRequestMethod = null,
            hasUnseenCompletion = false,
            isSelected = false,
        )
        assertEquals(ThreadRowStatusKind.INPUT, fallbackSpec?.kind)
        assertEquals("待处理", fallbackSpec?.label)
    }

    @Test
    fun `error preempts compacting running and unseen completion`() {
        val spec = resolveThreadRowStatus(
            status = "error",
            isCompacting = true,
            pendingRequestMethod = null,
            hasUnseenCompletion = true,
            isSelected = false,
        )
        assertEquals(ThreadRowStatusKind.FAILED, spec?.kind)
        assertEquals("失败", spec?.label)
    }

    @Test
    fun `compacting preempts plain running and pulses`() {
        val spec = resolveThreadRowStatus(
            status = "running",
            isCompacting = true,
            pendingRequestMethod = null,
            hasUnseenCompletion = false,
            isSelected = false,
        )
        assertEquals(ThreadRowStatusKind.COMPACTING, spec?.kind)
        assertEquals("压缩中", spec?.label)
        assertTrue(spec!!.pulse)
    }

    @Test
    fun `running pulses and unseen completion clears when selected`() {
        val running = resolveThreadRowStatus(
            status = "running",
            isCompacting = false,
            pendingRequestMethod = null,
            hasUnseenCompletion = false,
            isSelected = true,
        )
        assertEquals(ThreadRowStatusKind.RUNNING, running?.kind)
        assertTrue(running!!.pulse)

        val unseen = resolveThreadRowStatus(
            status = "idle",
            isCompacting = false,
            pendingRequestMethod = null,
            hasUnseenCompletion = true,
            isSelected = false,
        )
        assertEquals(ThreadRowStatusKind.DONE, unseen?.kind)
        assertEquals("已完成", unseen?.label)

        val seen = resolveThreadRowStatus(
            status = "idle",
            isCompacting = false,
            pendingRequestMethod = null,
            hasUnseenCompletion = true,
            isSelected = true,
        )
        assertNull(seen)
    }

    @Test
    fun `archived rows suppress all status badges`() {
        val spec = resolveThreadRowStatus(
            status = "waiting",
            isCompacting = true,
            pendingRequestMethod = "confirm",
            hasUnseenCompletion = true,
            isSelected = false,
            isArchived = true,
        )
        assertNull(spec)
    }

    @Test
    fun `interrupted shows calm status without title emphasis`() {
        val spec = resolveThreadRowStatus(
            status = "interrupted",
            isCompacting = false,
            pendingRequestMethod = null,
            hasUnseenCompletion = false,
            isSelected = false,
        )
        assertEquals(ThreadRowStatusKind.INTERRUPTED, spec?.kind)
        assertFalse(spec!!.emphasizeTitle)
    }

    @Test
    fun `brand icon alpha dims idle and archived rows`() {
        val running = ThreadRowStatusSpec(ThreadRowStatusKind.RUNNING, "运行中", emphasizeTitle = true, pulse = true)
        assertEquals(1f, resolveThreadRowBrandAlpha(running, isSelected = false, isArchived = false), 0.001f)
        assertEquals(1f, resolveThreadRowBrandAlpha(null, isSelected = true, isArchived = false), 0.001f)
        assertEquals(0.42f, resolveThreadRowBrandAlpha(running, isSelected = true, isArchived = true), 0.001f)
        assertTrue(resolveThreadRowBrandAlpha(null, isSelected = false, isArchived = false) < 0.75f)
    }

    @Test
    fun `middle truncation keeps branch prefix and suffix`() {
        assertEquals("main", formatMiddleTruncatedBranch("main", maxChars = 18))
        val truncated = formatMiddleTruncatedBranch("feat/super-long-thread-row-status", maxChars = 18)
        assertTrue(truncated.contains("…"))
        assertTrue(truncated.startsWith("feat/"))
        assertTrue(truncated.endsWith("status"))
        assertEquals(18, truncated.length)
    }

    @Test
    fun `meta row folds when all fields are empty`() {
        assertFalse(hasThreadRowMeta(branch = null, worktreePath = null, todoTotal = 0, contextPercent = 0.0))
        assertFalse(hasThreadRowMeta(branch = "  ", worktreePath = "", todoTotal = 0, contextPercent = 0.0))
        assertTrue(hasThreadRowMeta(branch = "main", worktreePath = null, todoTotal = 0, contextPercent = 0.0))
        assertTrue(hasThreadRowMeta(branch = null, worktreePath = "/wt/a", todoTotal = 0, contextPercent = 0.0))
        assertTrue(hasThreadRowMeta(branch = null, worktreePath = null, todoTotal = 3, contextPercent = 0.0))
        assertTrue(hasThreadRowMeta(branch = null, worktreePath = null, todoTotal = 0, contextPercent = 12.5))
    }

    @Test
    fun `drawer row density parses safely`() {
        assertEquals(DrawerRowDensity.COMPACT, DrawerRowDensity.fromKey(null))
        assertEquals(DrawerRowDensity.COMPACT, DrawerRowDensity.fromKey("unknown"))
        assertEquals(DrawerRowDensity.DETAILED, DrawerRowDensity.fromKey("DETAILED"))
        assertEquals(DrawerRowDensity.COMPACT, DrawerRowDensity.fromKey("compact"))
    }

    @Test
    fun `drawer swipe action resolves pin archive and unarchive cleanly`() {
        assertEquals(DrawerSwipeAction.NONE, resolveDrawerSwipeAction(40f, 76f, isArchived = false))
        assertEquals(DrawerSwipeAction.PIN_TOGGLE, resolveDrawerSwipeAction(80f, 76f, isArchived = false))
        assertEquals(DrawerSwipeAction.ARCHIVE, resolveDrawerSwipeAction(-80f, 76f, isArchived = false))
        assertEquals(DrawerSwipeAction.UNARCHIVE, resolveDrawerSwipeAction(80f, 76f, isArchived = true))
        assertEquals(DrawerSwipeAction.NONE, resolveDrawerSwipeAction(-120f, 76f, isArchived = true))
        assertEquals(DrawerSwipeAction.NONE, resolveDrawerSwipeAction(80f, 0f, isArchived = false))
    }

    @Test
    fun `drawer swipe clamp respects archived left-swipe guard`() {
        assertEquals(96f, clampDrawerSwipeOffset(180f, 96f, isArchived = false), 0.001f)
        assertEquals(-96f, clampDrawerSwipeOffset(-180f, 96f, isArchived = false), 0.001f)
        assertEquals(0f, clampDrawerSwipeOffset(-60f, 96f, isArchived = true), 0.001f)
        assertEquals(96f, clampDrawerSwipeOffset(180f, 96f, isArchived = true), 0.001f)
    }

    @Test
    fun `elapsed duration formats compact tabular strings`() {
        assertEquals("0:00", formatElapsedDuration(-500L))
        assertEquals("0:08", formatElapsedDuration(8_400L))
        assertEquals("1:24", formatElapsedDuration(84_000L))
        assertEquals("12:05", formatElapsedDuration(725_000L))
        assertEquals("1:04:12", formatElapsedDuration(3_852_000L))
    }

    @Test
    fun `parseIsoTimestampMs handles valid and invalid strings`() {
        assertNull(parseIsoTimestampMs(null))
        assertNull(parseIsoTimestampMs("   "))
        assertNull(parseIsoTimestampMs("not-a-timestamp"))
        assertEquals(1700000000000L, parseIsoTimestampMs("2023-11-14T22:13:20Z"))
    }

    @Test
    fun `resolveThreadTimerStartIso prefers runningStartedAt over updatedAt`() {
        assertEquals(
            "2026-12-27T01:00:00Z",
            resolveThreadTimerStartIso("2026-12-27T01:00:00Z", "2026-12-27T01:05:00Z"),
        )
        assertEquals(
            "2026-12-27T01:05:00Z",
            resolveThreadTimerStartIso(null, "2026-12-27T01:05:00Z"),
        )
        assertEquals(
            "2026-12-27T01:05:00Z",
            resolveThreadTimerStartIso("  ", "2026-12-27T01:05:00Z"),
        )
        assertNull(resolveThreadTimerStartIso(null, ""))
    }

    @Test
    fun `active swarm workers surface pulsing running badge even when coordinator is idle`() {
        val swarmRunning = resolveThreadRowStatus(
            status = "idle",
            isCompacting = false,
            pendingRequestMethod = null,
            hasUnseenCompletion = false,
            isSelected = false,
            swarmActive = true,
            swarmWorkingCount = 3,
        )
        assertNotNull(swarmRunning)
        assertEquals(ThreadRowStatusKind.RUNNING, swarmRunning!!.kind)
        assertEquals("蜂群 3", swarmRunning.label)
        assertTrue(swarmRunning.pulse)

        val swarmIdle = resolveThreadRowStatus(
            status = "idle",
            isCompacting = false,
            pendingRequestMethod = null,
            hasUnseenCompletion = false,
            isSelected = false,
            swarmActive = false,
            swarmWorkingCount = 0,
        )
        assertNull(swarmIdle)

        val swarmQuota = resolveThreadRowStatus(
            status = "idle",
            isCompacting = false,
            pendingRequestMethod = null,
            hasUnseenCompletion = false,
            isSelected = false,
            swarmQuotaCount = 1,
        )
        assertEquals(ThreadRowStatusKind.AUTO_RESUME, swarmQuota?.kind)
        assertEquals("蜂群限流", swarmQuota?.label)

        val swarmError = resolveThreadRowStatus(
            status = "idle",
            isCompacting = false,
            pendingRequestMethod = null,
            hasUnseenCompletion = false,
            isSelected = false,
            swarmErrorCount = 1,
        )
        assertEquals(ThreadRowStatusKind.FAILED, swarmError?.kind)
        assertEquals("蜂群异常", swarmError?.label)

        val swarmStall = resolveThreadRowStatus(
            status = "idle",
            isCompacting = false,
            pendingRequestMethod = null,
            hasUnseenCompletion = false,
            isSelected = false,
            swarmStallAlert = true,
        )
        assertEquals(ThreadRowStatusKind.APPROVAL, swarmStall?.kind)
        assertEquals("蜂群停滞", swarmStall?.label)

        val swarmNeedsYou = resolveThreadRowStatus(
            status = "idle",
            isCompacting = false,
            pendingRequestMethod = null,
            hasUnseenCompletion = false,
            isSelected = false,
            swarmNeedsYou = true,
        )
        assertEquals(ThreadRowStatusKind.INPUT, swarmNeedsYou?.kind)
        assertEquals("蜂群待处理", swarmNeedsYou?.label)
    }
}
