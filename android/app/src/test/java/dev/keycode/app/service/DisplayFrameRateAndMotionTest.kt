package dev.keycode.app.service

import dev.keycode.app.ui.theme.KeyCodeMotionScheduler
import dev.keycode.app.ui.theme.KeyCodeThreadScheduler
import dev.keycode.app.ui.theme.KeyCodeWorkLane
import dev.keycode.app.ui.theme.KeyedAdaptiveCoalescer
import dev.keycode.app.ui.theme.MotionFidelity
import dev.keycode.app.ui.theme.MotionLoadLevel
import dev.keycode.app.ui.theme.MotionPriority
import dev.keycode.app.ui.theme.SingleAdaptiveCoalescer
import dev.keycode.app.ui.theme.resolveThreadLaneTopology
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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
    fun `android 14 and below boost on motion and relax when idle`() {
        val api34Active = resolveFrameRateDecision(
            mode = FrameRateMode.Auto,
            sdkInt = 34,
            isPowerSaveMode = false,
            isMotionActive = true,
            maxRefreshRateHz = 120f,
        )
        assertEquals(FrameRateVote.PreferredHz, api34Active.vote)
        assertEquals(120f, api34Active.preferredRefreshRateHz, 0.01f)

        val api34Idle = resolveFrameRateDecision(
            mode = FrameRateMode.Auto,
            sdkInt = 34,
            isPowerSaveMode = false,
            isMotionActive = false,
            maxRefreshRateHz = 120f,
        )
        assertEquals(FrameRateVote.SystemDefault, api34Idle.vote)
        assertEquals(0f, api34Idle.preferredRefreshRateHz, 0.01f)

        val api34System = resolveFrameRateDecision(
            mode = FrameRateMode.System,
            sdkInt = 34,
            isPowerSaveMode = false,
            isMotionActive = true,
            maxRefreshRateHz = 120f,
        )
        assertEquals(FrameRateVote.SystemDefault, api34System.vote)
        assertEquals(0f, api34System.preferredRefreshRateHz, 0.01f)

        val api33Active = resolveFrameRateDecision(
            mode = FrameRateMode.Auto,
            sdkInt = 33,
            isPowerSaveMode = false,
            isMotionActive = true,
            maxRefreshRateHz = 120f,
        )
        assertEquals(FrameRateVote.PreferredHz, api33Active.vote)
        assertEquals(120f, api33Active.preferredRefreshRateHz, 0.01f)

        val api33Idle = resolveFrameRateDecision(
            mode = FrameRateMode.Auto,
            sdkInt = 33,
            isPowerSaveMode = false,
            isMotionActive = false,
            maxRefreshRateHz = 120f,
        )
        assertEquals(FrameRateVote.SystemDefault, api33Idle.vote)
        assertEquals(0f, api33Idle.preferredRefreshRateHz, 0.01f)
    }

    @Test
    fun `effective target refresh rate tracks boost, power save and idle display rate`() {
        val boost = FrameRateDecision(FrameRateVote.HighCategory, 0f, true, true)
        assertEquals(
            120f,
            resolveEffectiveTargetRefreshRateHz(boost, isPowerSaveMode = false, maxRefreshRateHz = 120f, currentDisplayRefreshRateHz = 60f),
            0.01f,
        )
        assertEquals(
            60f,
            resolveEffectiveTargetRefreshRateHz(boost, isPowerSaveMode = true, maxRefreshRateHz = 120f, currentDisplayRefreshRateHz = 120f),
            0.01f,
        )

        val idle = FrameRateDecision(FrameRateVote.SystemDefault, 0f, true, true)
        assertEquals(
            90f,
            resolveEffectiveTargetRefreshRateHz(idle, isPowerSaveMode = false, maxRefreshRateHz = 120f, currentDisplayRefreshRateHz = 90f),
            0.01f,
        )
        assertEquals(
            60f,
            resolveEffectiveTargetRefreshRateHz(idle, isPowerSaveMode = false, maxRefreshRateHz = 120f, currentDisplayRefreshRateHz = 30f),
            0.01f,
        )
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

    @Test
    fun `motion fidelity follows priority and recovers smoothly with hysteresis`() {
        val scheduler = KeyCodeMotionScheduler()
        assertEquals(MotionFidelity.FULL, scheduler.currentFidelity)
        assertEquals(MotionFidelity.FULL, scheduler.fidelity.value)

        val interactive = scheduler.beginMotion(MotionPriority.INTERACTIVE)
        assertEquals(MotionFidelity.BALANCED, scheduler.currentFidelity)
        assertEquals(MotionFidelity.BALANCED, scheduler.fidelity.value)

        val critical = scheduler.beginMotion(MotionPriority.CRITICAL)
        assertEquals(MotionFidelity.PERFORMANCE, scheduler.currentFidelity)
        assertEquals(MotionFidelity.PERFORMANCE, scheduler.fidelity.value)

        critical.close()
        assertEquals(MotionFidelity.BALANCED, scheduler.currentFidelity)
        interactive.close()
        assertEquals(MotionFidelity.FULL, scheduler.currentFidelity)

        // 连续掉帧立刻进入 CONGESTED + PERFORMANCE 保护帧率
        repeat(4) {
            scheduler.recordFrameDurationNs(totalDurationNs = 22_000_000L, targetBudgetNs = 8_333_333L)
        }
        assertEquals(MotionLoadLevel.CONGESTED, scheduler.currentLoadLevel)
        assertEquals(MotionFidelity.PERFORMANCE, scheduler.currentFidelity)

        // 少量健康帧不足以解除冷静期（防抖滞回）
        repeat(3) {
            scheduler.recordFrameDurationNs(totalDurationNs = 4_000_000L, targetBudgetNs = 8_333_333L)
        }
        assertEquals(MotionLoadLevel.CONGESTED, scheduler.currentLoadLevel)

        // 满足首个冷静期窗口后先逐级回落到 BUSY + BALANCED
        repeat(3) {
            scheduler.recordFrameDurationNs(totalDurationNs = 4_000_000L, targetBudgetNs = 8_333_333L)
        }
        assertEquals(MotionLoadLevel.BUSY, scheduler.currentLoadLevel)
        assertEquals(MotionFidelity.BALANCED, scheduler.currentFidelity)

        // 再经历一轮连续健康帧，恢复至 SMOOTH + FULL
        repeat(6) {
            scheduler.recordFrameDurationNs(totalDurationNs = 4_000_000L, targetBudgetNs = 8_333_333L)
        }
        assertEquals(MotionLoadLevel.SMOOTH, scheduler.currentLoadLevel)
        assertEquals(MotionFidelity.FULL, scheduler.currentFidelity)
    }

    @Test
    fun `keyed adaptive coalescer delivers leading edge immediately and coalesces bursts`() = runBlocking {
        var fakeNow = 1_000_000_000L
        val scheduler = KeyCodeMotionScheduler(nanoClock = { fakeNow })
        val delivered = mutableListOf<Pair<String, String>>()
        val coalescer = KeyedAdaptiveCoalescer<String, String>(
            scheduler = scheduler,
            scope = this,
            baseWindowMs = 25L,
            onDeliver = { k, v -> delivered.add(k to v) },
        )

        // 首帧 0ms 直通
        coalescer.submit("t1", "delta-1")
        delay(5L)
        assertEquals(listOf("t1" to "delta-1"), delivered)

        // 窗口内高频突发只保留最后一帧并累计合帧遥测
        fakeNow += 2_000_000L
        coalescer.submit("t1", "delta-2")
        fakeNow += 2_000_000L
        coalescer.submit("t1", "delta-3")
        fakeNow += 2_000_000L
        coalescer.submit("t1", "delta-4")

        assertEquals(1, delivered.size)
        assertTrue(scheduler.telemetrySnapshot().coalescedEventsCount >= 2L)

        delay(45L)
        assertEquals(listOf("t1" to "delta-1", "t1" to "delta-4"), delivered)
    }

    @Test
    fun `keyed adaptive coalescer immediate flush and cancel preserve ordering`() = runBlocking {
        var fakeNow = 5_000_000_000L
        val scheduler = KeyCodeMotionScheduler(nanoClock = { fakeNow })
        val delivered = mutableListOf<String?>()
        val coalescer = KeyedAdaptiveCoalescer<String, String?>(
            scheduler = scheduler,
            scope = this,
            baseWindowMs = 40L,
            onDeliver = { _, v -> delivered.add(v) },
        )

        coalescer.submit("t1", "first")
        delay(5L)
        assertEquals(listOf<String?>("first"), delivered)

        // 缓存中的中间帧会被 immediate=true（如 live=null 终态）直接取消覆盖
        fakeNow += 5_000_000L
        coalescer.submit("t1", "stale-mid")
        fakeNow += 2_000_000L
        coalescer.submit("t1", null, immediate = true)
        delay(60L)
        assertEquals(listOf<String?>("first", null), delivered)

        // cancel 后（如 message.committed / thread.reset），任何挂起增量都不能倒灌
        fakeNow += 100_000_000L
        coalescer.submit("t1", "turn2-first")
        delay(5L)
        fakeNow += 5_000_000L
        coalescer.submit("t1", "turn2-stale")
        coalescer.cancel("t1")
        delay(60L)
        assertEquals(listOf<String?>("first", null, "turn2-first"), delivered)
    }

    @Test
    fun `single adaptive coalescer widens delivery window under critical motion`() = runBlocking {
        var fakeNow = 10_000_000_000L
        val scheduler = KeyCodeMotionScheduler(nanoClock = { fakeNow })
        val delivered = mutableListOf<Int>()
        val coalescer = SingleAdaptiveCoalescer<Int>(
            scheduler = scheduler,
            scope = this,
            baseWindowMs = 16L,
            onDeliver = { delivered.add(it) },
        )

        val critical = scheduler.beginMotion(MotionPriority.CRITICAL)
        coalescer.submit(1)
        delay(5L)
        assertEquals(listOf(1), delivered)

        // CRITICAL 下 recommendedPatchCoalesceMs(16) == 96ms，35ms 时不应过早投递
        fakeNow += 5_000_000L
        coalescer.submit(2)
        delay(35L)
        assertEquals(listOf(1), delivered)

        // 超过 96ms 窗口后干净投递
        delay(85L)
        assertEquals(listOf(1, 2), delivered)
        critical.close()
    }

    @Test
    fun `ambient pacing, markdown parse delay and blur scale adapt across fidelity tiers`() {
        val scheduler = KeyCodeMotionScheduler()

        // FULL 稳态：背景粒子 60Hz、流式 Markdown 24ms 防抖、完整模糊
        assertEquals(1_000_000_000L / 60L, scheduler.recommendedAmbientFrameIntervalNs(60))
        assertEquals(24L, scheduler.recommendedMarkdownParseDelayMs(isStreaming = true))
        assertEquals(0L, scheduler.recommendedMarkdownParseDelayMs(isStreaming = false))
        assertEquals(1.0f, scheduler.recommendedBlurScale(), 0.001f)

        // BALANCED（INTERACTIVE 滚动/菜单）：背景粒子降到 30Hz、流式 Markdown 64ms
        val interactive = scheduler.beginMotion(MotionPriority.INTERACTIVE)
        assertEquals(1_000_000_000L / 30L, scheduler.recommendedAmbientFrameIntervalNs(60))
        assertEquals(64L, scheduler.recommendedMarkdownParseDelayMs(isStreaming = true))
        assertEquals(1.0f, scheduler.recommendedBlurScale(), 0.001f)

        // PERFORMANCE（CRITICAL 转场）：背景粒子 15Hz、流式 Markdown 120ms、模糊半径柔化 0.65×
        val critical = scheduler.beginMotion(MotionPriority.CRITICAL)
        assertEquals(1_000_000_000L / 15L, scheduler.recommendedAmbientFrameIntervalNs(60))
        assertEquals(120L, scheduler.recommendedMarkdownParseDelayMs(isStreaming = true))
        assertEquals(0.65f, scheduler.recommendedBlurScale(), 0.001f)

        scheduler.recordAmbientFrameSkipped(3L)
        assertEquals(3L, scheduler.telemetrySnapshot().ambientSkippedFramesCount)

        critical.close()
        interactive.close()
    }

    @Test
    fun `ADPF target work duration reserves compositor headroom and sanitizes outliers`() {
        val target120 = resolveAdpfTargetWorkDurationNs(120f)
        // 120Hz = 8.333ms，保留 12% 合成余量约为 7.333ms
        assertTrue(target120 in 7_000_000L..7_600_000L)

        val target60 = resolveAdpfTargetWorkDurationNs(60f)
        // 60Hz = 16.666ms，88% 约为 14.666ms
        assertTrue(target60 in 14_000_000L..15_000_000L)

        assertNull(sanitizeAdpfActualWorkDurationNs(0L))
        assertNull(sanitizeAdpfActualWorkDurationNs(-5L))
        assertEquals(12_000_000L, sanitizeAdpfActualWorkDurationNs(12_000_000L))
        assertEquals(100_000_000L, sanitizeAdpfActualWorkDurationNs(500_000_000L))
    }

    @Test
    fun `thread lane topology scales safely across core counts`() {
        val quad = resolveThreadLaneTopology(4)
        assertEquals(2, quad.interactiveComputeThreads)
        assertEquals(1, quad.backgroundComputeThreads)
        assertEquals(2, quad.backgroundIoThreads)

        val octa = resolveThreadLaneTopology(8)
        assertEquals(4, octa.interactiveComputeThreads)
        assertEquals(2, octa.backgroundComputeThreads)
        assertEquals(2, octa.backgroundIoThreads)

        val dodeca = resolveThreadLaneTopology(12)
        assertEquals(4, dodeca.interactiveComputeThreads)
        assertEquals(3, dodeca.backgroundComputeThreads)
    }

    @Test
    fun `thread scheduler isolates named lanes and defers background compute under critical motion`() = runBlocking {
        val motion = KeyCodeMotionScheduler()
        val threads = KeyCodeThreadScheduler(motionScheduler = motion, availableProcessors = 8)
        try {
            val hiName = threads.withLane(KeyCodeWorkLane.INTERACTIVE_COMPUTE) { Thread.currentThread().name }
            val bgName = threads.withLane(KeyCodeWorkLane.BACKGROUND_COMPUTE) { Thread.currentThread().name }
            val ioName = threads.withLane(KeyCodeWorkLane.BACKGROUND_IO) { Thread.currentThread().name }
            assertTrue(hiName.startsWith("kc-hi-cpu-"))
            assertTrue(bgName.startsWith("kc-bg-cpu-"))
            assertTrue(ioName.startsWith("kc-bg-io-"))

            // CRITICAL 动效期间：高优交互计算立即放行，后台计算自动礼让至租约释放
            val lease = motion.beginMotion(MotionPriority.CRITICAL)
            var bgExecuted = false
            val bgJob = async {
                threads.withLane(KeyCodeWorkLane.BACKGROUND_COMPUTE) {
                    bgExecuted = true
                    "bg-ok"
                }
            }
            val hiResult = threads.withLane(KeyCodeWorkLane.INTERACTIVE_COMPUTE) { "hi-ok" }
            assertEquals("hi-ok", hiResult)
            delay(30L)
            assertFalse("CRITICAL 期间后台计算应让帧等待", bgExecuted)

            lease.close()
            assertEquals("bg-ok", bgJob.await())
            assertTrue(bgExecuted)
            assertTrue(threads.snapshot().deferredBackgroundTasks >= 1L)
        } finally {
            threads.shutdownForTest()
        }
    }
}
