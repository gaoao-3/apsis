package dev.keycode.app.service

import dev.keycode.app.ui.theme.KeyCodeMotionScheduler
import dev.keycode.app.ui.theme.MotionLoadLevel
import dev.keycode.app.ui.theme.MotionPriority
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DisplayFrameRateAndMotionTest {

    @Test
    fun `auto mode uses ARR high category only during motion on Android 15+`() {
        val active = resolveFrameRateDecision(
            mode = FrameRateMode.Auto,
            sdkInt = 35,
            isPowerSaveMode = false,
            isMotionActive = true,
            maxRefreshRateHz = 120f,
        )
        assertEquals(FrameRateVote.HighCategory, active.vote)

        val idle = resolveFrameRateDecision(
            mode = FrameRateMode.Auto,
            sdkInt = 35,
            isPowerSaveMode = false,
            isMotionActive = false,
            maxRefreshRateHz = 120f,
        )
        assertEquals(FrameRateVote.SystemDefault, idle.vote)
    }

    @Test
    fun `power save and system mode always fall back to SystemDefault`() {
        val powerSave = resolveFrameRateDecision(
            mode = FrameRateMode.Auto,
            sdkInt = 36,
            isPowerSaveMode = true,
            isMotionActive = true,
            maxRefreshRateHz = 120f,
        )
        assertEquals(FrameRateVote.SystemDefault, powerSave.vote)

        val systemMode = resolveFrameRateDecision(
            mode = FrameRateMode.System,
            sdkInt = 33,
            isPowerSaveMode = false,
            isMotionActive = true,
            maxRefreshRateHz = 120f,
        )
        assertEquals(FrameRateVote.SystemDefault, systemMode.vote)
    }

    @Test
    fun `highest refresh rate preserves active physical resolution`() {
        val modes = listOf(
            DisplayModeSpec(1, 1080, 2400, 60f),
            DisplayModeSpec(2, 1080, 2400, 120f),
            DisplayModeSpec(3, 1440, 3200, 144f),
        )
        assertEquals(120f, resolveHighestRefreshRateForCurrentResolution(1080, 2400, modes), 0.01f)
    }

    @Test
    fun `motion scheduler adapts patch coalescing to priority and frame load`() {
        var fakeNow = 1_000_000_000L
        var boostCalls = 0
        val scheduler = KeyCodeMotionScheduler(nanoClock = { fakeNow })
        scheduler.bindBoostCallback { boostCalls++ }

        assertEquals(16L, scheduler.recommendedPatchCoalesceMs(16L))

        val lease = scheduler.beginMotion(MotionPriority.CRITICAL)
        assertEquals(MotionPriority.CRITICAL, scheduler.currentPriority)
        assertEquals(96L, scheduler.recommendedPatchCoalesceMs(16L))
        assertTrue(boostCalls >= 1)
        lease.close()

        repeat(4) {
            scheduler.recordFrameDurationNs(totalDurationNs = 22_000_000L, targetBudgetNs = 8_333_333L)
        }
        assertEquals(MotionLoadLevel.CONGESTED, scheduler.currentLoadLevel)
        assertEquals(64L, scheduler.recommendedPatchCoalesceMs(16L))
    }
}
