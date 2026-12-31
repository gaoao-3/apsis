package dev.keycode.app.ui.components

import dev.keycode.app.ui.theme.ThemePackAtmosphereKind
import dev.keycode.app.ui.theme.ThemePackEnvironmentSpec
import org.junit.Assert.assertEquals
import org.junit.Test

class ThemePackInteractiveDynamicsTest {

    @Test
    fun luminousRippleAtmosphereParsesCaseInsensitivelyForLegacyManifests() {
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
}
