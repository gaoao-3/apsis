package dev.keycode.app.ui.theme

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ThemeCustomizationTest {

    @Test
    fun `parseHexColor and formatHexColor round-trip cleanly`() {
        assertEquals(0xFFE86A2CL, parseHexColor("#E86A2C"))
        assertEquals(0xFF346BF1L, parseHexColor("346bf1"))
        assertNull(parseHexColor("#ZZZ"))
        assertEquals("#E86A2C", formatHexColor(0xFFE86A2CL))
    }

    @Test
    fun `oledPureBlack sets dark canvas to true black while keeping light mode unchanged`() {
        val baseDark = defaultPalette(dark = true)
        val oledDark = applyThemeCustomization(
            base = baseDark,
            options = KeyCodeThemeOptions(oledPureBlack = true),
            isDark = true,
        )
        assertEquals(Color.Black, oledDark.canvas)
        assertEquals(Color.Black, oledDark.chrome)

        val baseLight = defaultPalette(dark = false)
        val oledLight = applyThemeCustomization(
            base = baseLight,
            options = KeyCodeThemeOptions(oledPureBlack = true),
            isDark = false,
        )
        assertNotEquals(Color.Black, oledLight.canvas)
    }

    @Test
    fun `accent override and contrast boost modify palette`() {
        val base = defaultPalette(dark = false)
        val customized = applyThemeCustomization(
            base = base,
            options = KeyCodeThemeOptions(
                accentOverrideArgb = 0xFFE86A2CL,
                contrastBoost = 0.5f,
            ),
            isDark = false,
        )
        assertEquals(Color(0xFFE86A2CL), customized.accent)
        assertNotEquals(base.foreground, customized.foreground)
        assertNotEquals(base.border, customized.border)
    }
}
