package dev.keycode.app.ui.components

import androidx.compose.ui.geometry.Offset
import dev.keycode.app.ui.theme.ThemePackAtmosphereKind
import dev.keycode.app.ui.theme.ThemePackEnvironmentSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
    fun burstAndCompanionPokeTrackEventsCleanly() {
        val controller = ThemePackEnvironmentController()
        val origin = Offset(320f, 840f)
        controller.triggerBurst(effect = "CELEBRATE", origin = origin)
        assertEquals(1L, controller.burstSeq)
        assertEquals("CELEBRATE", controller.lastBurstEffect)
        assertEquals(origin, controller.lastBurstOrigin)

        repeat(4) {
            assertFalse(controller.pokeCompanion(listOf("hi"), comboQuote = "combo"))
        }
        assertTrue(controller.pokeCompanion(listOf("hi"), comboQuote = "combo"))
        assertEquals("combo", controller.companionSpeech)
    }
}
