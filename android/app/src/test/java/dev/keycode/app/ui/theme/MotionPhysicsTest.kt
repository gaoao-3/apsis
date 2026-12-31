package dev.keycode.app.ui.theme

import dev.keycode.app.ui.components.DrawerSwipeAction
import dev.keycode.app.ui.components.resolveDrawerSwipeActionWithVelocity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MotionPhysicsTest {

    @Test
    fun `rubberBandOffset is monotonic continuous at zero and strictly bounded`() {
        assertEquals(0f, MotionPhysics.rubberBandOffset(0f, 40f), 1e-5f)
        assertEquals(0f, MotionPhysics.rubberBandOffset(25f, 0f), 1e-5f)

        val small = MotionPhysics.rubberBandOffset(10f, 40f, coefficient = 0.5f)
        val medium = MotionPhysics.rubberBandOffset(60f, 40f, coefficient = 0.5f)
        val huge = MotionPhysics.rubberBandOffset(10_000f, 40f, coefficient = 0.5f)

        assertTrue(small > 0f && small < medium)
        assertTrue(medium < huge)
        assertTrue(huge < 40f)
        assertTrue(huge > 39f)

        val neg = MotionPhysics.rubberBandOffset(-60f, 40f, coefficient = 0.5f)
        assertEquals(-medium, neg, 1e-5f)
    }

    @Test
    fun `shouldDismissWithVelocity supports fast short fling and deliberate drag`() {
        // Deliberate slow drag past threshold
        assertTrue(
            MotionPhysics.shouldDismissWithVelocity(
                offsetPx = 76f,
                velocityPxPerSec = 0f,
                distanceThresholdPx = 72f,
            ),
        )
        // Below threshold with zero velocity stays open
        assertFalse(
            MotionPhysics.shouldDismissWithVelocity(
                offsetPx = 50f,
                velocityPxPerSec = 0f,
                distanceThresholdPx = 72f,
            ),
        )
        // Fast short flick triggers immediately even below distance threshold
        assertTrue(
            MotionPhysics.shouldDismissWithVelocity(
                offsetPx = 22f,
                velocityPxPerSec = 1_100f,
                distanceThresholdPx = 72f,
                velocityThresholdPxPerSec = 860f,
                minOffsetForFlingPx = 16f,
            ),
        )
        // Inertial landing projection crosses threshold
        assertTrue(
            MotionPhysics.shouldDismissWithVelocity(
                offsetPx = 40f,
                velocityPxPerSec = 320f,
                distanceThresholdPx = 72f,
                projectionSeconds = 0.12f,
            ),
        )
    }

    @Test
    fun `shouldDismissWithVelocity cancels when user flicks strongly backwards`() {
        assertFalse(
            MotionPhysics.shouldDismissWithVelocity(
                offsetPx = 95f,
                velocityPxPerSec = -700f,
                distanceThresholdPx = 72f,
                velocityThresholdPxPerSec = 860f,
            ),
        )
    }

    @Test
    fun `projectFlingBias projects along velocity and clamps to docking track`() {
        val settled = MotionPhysics.projectFlingBias(
            currentBias = 0f,
            velocityBiasPerSec = 1.5f,
            minBias = -0.62f,
            maxBias = 0.56f,
            projectionSeconds = 0.14f,
        )
        assertEquals(0.21f, settled, 1e-4f)

        assertEquals(
            0.56f,
            MotionPhysics.projectFlingBias(0.45f, 4f, -0.62f, 0.56f),
            1e-5f,
        )
        assertEquals(
            -0.62f,
            MotionPhysics.projectFlingBias(-0.50f, -5f, -0.62f, 0.56f),
            1e-5f,
        )
    }

    @Test
    fun `clampInitialVelocity guards against non-finite and excessive spikes`() {
        assertEquals(0f, MotionPhysics.clampInitialVelocity(Float.NaN), 1e-5f)
        assertEquals(0f, MotionPhysics.clampInitialVelocity(Float.POSITIVE_INFINITY), 1e-5f)
        assertEquals(6_000f, MotionPhysics.clampInitialVelocity(19_500f), 1e-5f)
        assertEquals(-6_000f, MotionPhysics.clampInitialVelocity(-22_000f), 1e-5f)
        assertEquals(1_250f, MotionPhysics.clampInitialVelocity(1_250f), 1e-5f)
    }

    @Test
    fun `resolveDrawerSwipeActionWithVelocity triggers pin archive unarchive and respects reverse cancel`() {
        // Fast right flick on active row -> PIN_TOGGLE
        assertEquals(
            DrawerSwipeAction.PIN_TOGGLE,
            resolveDrawerSwipeActionWithVelocity(
                offsetPx = 28f,
                velocityPxPerSec = 1_050f,
                thresholdPx = 74f,
                isArchived = false,
            ),
        )
        // Fast left flick on active row -> ARCHIVE
        assertEquals(
            DrawerSwipeAction.ARCHIVE,
            resolveDrawerSwipeActionWithVelocity(
                offsetPx = -30f,
                velocityPxPerSec = -1_100f,
                thresholdPx = 74f,
                isArchived = false,
            ),
        )
        // Left flick on archived row is blocked
        assertEquals(
            DrawerSwipeAction.NONE,
            resolveDrawerSwipeActionWithVelocity(
                offsetPx = -60f,
                velocityPxPerSec = -1_400f,
                thresholdPx = 74f,
                isArchived = true,
            ),
        )
        // Right flick on archived row -> UNARCHIVE
        assertEquals(
            DrawerSwipeAction.UNARCHIVE,
            resolveDrawerSwipeActionWithVelocity(
                offsetPx = 26f,
                velocityPxPerSec = 980f,
                thresholdPx = 74f,
                isArchived = true,
            ),
        )
        // Dragged past threshold then strongly reversed -> NONE
        assertEquals(
            DrawerSwipeAction.NONE,
            resolveDrawerSwipeActionWithVelocity(
                offsetPx = 88f,
                velocityPxPerSec = -750f,
                thresholdPx = 74f,
                isArchived = false,
            ),
        )
    }
}
