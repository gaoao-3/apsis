package dev.keycode.app.ui.components

import androidx.compose.ui.geometry.Offset
import dev.keycode.app.ui.theme.ThemePackAtmosphereKind
import dev.keycode.app.ui.theme.ThemePackEnvironmentSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemePackInteractiveDynamicsTest {

    @Test
    fun luminousRippleAtmosphereParsesCaseInsensitively() {
        assertEquals(
            ThemePackAtmosphereKind.LUMINOUS_RIPPLE,
            ThemePackAtmosphereKind.fromKey("LUMINOUS_RIPPLE"),
        )
        assertEquals(
            ThemePackAtmosphereKind.LUMINOUS_RIPPLE,
            ThemePackAtmosphereKind.fromKey("  luminous_ripple "),
        )
        val env = ThemePackEnvironmentSpec(
            atmosphere = "LUMINOUS_RIPPLE",
            darkAtmosphere = "LUMINOUS_RIPPLE",
        )
        assertEquals(ThemePackAtmosphereKind.LUMINOUS_RIPPLE, env.atmosphereFor(isDark = false))
        assertEquals(ThemePackAtmosphereKind.LUMINOUS_RIPPLE, env.atmosphereFor(isDark = true))
    }

    @Test
    fun rippleTriggerInitializesDpWaveAndDecaysCleanlyToZero() {
        val controller = ThemePackEnvironmentController()
        val tapPos = Offset(320f, 840f)
        controller.triggerRipple(tapPos)

        assertEquals(1L, controller.rippleWaveSeq)
        assertEquals(tapPos, controller.rippleWaveOrigin)
        assertEquals(0f, controller.rippleWaveRadiusDp, 0.001f)
        assertEquals(1f, controller.rippleWaveEnvelope, 0.001f)

        // Advance a few frames: radius should expand in physical dp (> 40dp)
        repeat(5) { controller.stepInteractiveDynamics(1f, nowNanos = (it + 1) * 16_000_000L) }
        assertTrue(controller.rippleWaveRadiusDp > 40f)
        assertTrue(controller.rippleWaveEnvelope in 0.1f..0.99f)

        // Advance enough frames to complete wave decay
        repeat(90) { controller.stepInteractiveDynamics(1f, nowNanos = (it + 10) * 16_000_000L) }
        assertEquals(0f, controller.rippleWaveEnvelope, 0.001f)
        assertEquals(0f, controller.rippleWaveRadiusDp, 0.001f)
    }

    @Test
    fun scrollImpulseUsesUnderdampedSpringWithCleanZeroSettle() {
        val controller = ThemePackEnvironmentController()
        controller.feedScrollImpulse(Float.NaN, density = 3f)
        controller.feedScrollImpulse(Float.POSITIVE_INFINITY, density = 3f)
        assertEquals(0f, controller.scrollElasticDp, 0.001f)

        repeat(6) { controller.feedScrollImpulse(120f, density = 3f) }
        assertTrue("scrollElasticDp should be clamped cleanly", controller.scrollElasticDp in 1f..13f)

        // Underdamped spring should overshoot slightly past 0 on rebound before settling
        var sawOvershoot = false
        repeat(80) {
            controller.stepInteractiveDynamics(1f, nowNanos = (it + 1) * 16_000_000L)
            if (controller.scrollElasticDp < -0.05f) sawOvershoot = true
        }
        assertTrue("2nd-order spring should exhibit gentle overshoot rebound", sawOvershoot)
        assertEquals(0f, controller.scrollElasticDp, 0.001f)
        assertEquals(0f, controller.scrollElasticVelDp, 0.001f)
    }
}
