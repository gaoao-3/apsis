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

    @Test
    fun `resolvePredictiveBackLayerSpec is continuous across drag to commit handoff`() {
        val dragged = MotionPhysics.resolvePredictiveBackLayerSpec(
            backProgress = 0.55f,
            commitProgress = 0f,
            isRightEdge = false,
            touchDeltaYPx = 40f,
            viewportWidthPx = 1080f,
            maxVerticalDriftPx = 66f,
            originYFraction = 0.35f,
        )
        val commitStart = MotionPhysics.resolvePredictiveBackLayerSpec(
            backProgress = 0.55f,
            commitProgress = 0.00001f,
            isRightEdge = false,
            touchDeltaYPx = 40f,
            viewportWidthPx = 1080f,
            maxVerticalDriftPx = 66f,
            originYFraction = 0.35f,
        )
        assertEquals(dragged.chatScale, commitStart.chatScale, 1e-4f)
        assertEquals(dragged.chatTranslationX, commitStart.chatTranslationX, 1e-2f)
        assertEquals(dragged.chatTranslationY, commitStart.chatTranslationY, 1e-2f)
        assertEquals(dragged.chatAlpha, commitStart.chatAlpha, 1e-4f)
        assertEquals(dragged.homeScale, commitStart.homeScale, 1e-4f)
        assertEquals(dragged.homeAlpha, commitStart.homeAlpha, 1e-4f)

        // Left edge peels right (+tx); right edge peels left (-tx)
        val rightEdge = MotionPhysics.resolvePredictiveBackLayerSpec(
            backProgress = 0.55f,
            commitProgress = 0f,
            isRightEdge = true,
            touchDeltaYPx = 0f,
            viewportWidthPx = 1080f,
            maxVerticalDriftPx = 66f,
        )
        assertTrue(dragged.chatTranslationX > 0f)
        assertTrue(rightEdge.chatTranslationX < 0f)
        assertEquals(-dragged.chatTranslationX, rightEdge.chatTranslationX, 1e-3f)
        assertTrue(dragged.chatCornerDp in 1..28)

        // Commit completion leaves Home at 1.0x full opacity with zero scrim and Chat faded out
        val commitEnd = MotionPhysics.resolvePredictiveBackLayerSpec(
            backProgress = 0.55f,
            commitProgress = 1f,
            isRightEdge = false,
            touchDeltaYPx = 40f,
            viewportWidthPx = 1080f,
            maxVerticalDriftPx = 66f,
        )
        assertEquals(0f, commitEnd.chatAlpha, 1e-5f)
        assertEquals(1f, commitEnd.homeScale, 1e-5f)
        assertEquals(0f, commitEnd.homeTranslationX, 1e-5f)
        assertEquals(1f, commitEnd.homeAlpha, 1e-5f)
        assertEquals(0f, commitEnd.homeScrimAlpha, 1e-5f)
    }

    @Test
    fun `resolveShellOriginLayerSpec anchors vertical bloom to tapped Home card and settles cleanly`() {
        val midTopCard = MotionPhysics.resolveShellOriginLayerSpec(
            chatProgress = 0.35f,
            hasCardOrigin = true,
            originYFraction = 0.22f,
            viewportWidthPx = 1080f,
            maxOriginShiftYPx = 160f,
            useSharedShellBackdrop = true,
        )
        val midBottomCard = MotionPhysics.resolveShellOriginLayerSpec(
            chatProgress = 0.35f,
            hasCardOrigin = true,
            originYFraction = 0.78f,
            viewportWidthPx = 1080f,
            maxOriginShiftYPx = 160f,
            useSharedShellBackdrop = true,
        )
        assertTrue(midTopCard.chatTranslationY < 0f)
        assertTrue(midBottomCard.chatTranslationY > 0f)
        assertTrue(midTopCard.chatCornerDp in 1..24)
        assertTrue(midTopCard.chatScale in 0.90f..1f)

        val settledChat = MotionPhysics.resolveShellOriginLayerSpec(
            chatProgress = 1f,
            hasCardOrigin = true,
            originYFraction = 0.22f,
            viewportWidthPx = 1080f,
            maxOriginShiftYPx = 160f,
            useSharedShellBackdrop = true,
        )
        assertEquals(1f, settledChat.chatScale, 1e-5f)
        assertEquals(0f, settledChat.chatTranslationX, 1e-5f)
        assertEquals(0f, settledChat.chatTranslationY, 1e-5f)
        assertEquals(1f, settledChat.chatAlpha, 1e-5f)
        assertEquals(0, settledChat.chatCornerDp)
    }

    @Test
    fun `resolveDrawerParallaxSpec rests flat when closed and recedes smoothly when open`() {
        val closed = MotionPhysics.resolveDrawerParallaxSpec(0f, 1080f)
        assertEquals(1f, closed.scale, 1e-5f)
        assertEquals(0f, closed.translationX, 1e-5f)
        assertEquals(0, closed.cornerDp)

        val mid = MotionPhysics.resolveDrawerParallaxSpec(0.5f, 1080f)
        val open = MotionPhysics.resolveDrawerParallaxSpec(1f, 1080f)
        assertTrue(mid.scale in open.scale..1f)
        assertTrue(mid.translationX > 0f && mid.translationX < open.translationX)
        assertTrue(open.scale < 0.97f && open.scale > 0.95f)
        assertEquals(22, open.cornerDp)
    }
}
