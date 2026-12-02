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
        val baseDark = generateCustomPalette(0xFF346BF1L, isDark = true)
        val oledDark = applyThemeCustomization(
            base = baseDark,
            options = KeyCodeThemeOptions(oledPureBlack = true),
            isDark = true,
        )
        assertEquals(Color.Black, oledDark.canvas)
        assertEquals(Color.Black, oledDark.chrome)

        val baseLight = generateCustomPalette(0xFF346BF1L, isDark = false)
        val oledLight = applyThemeCustomization(
            base = baseLight,
            options = KeyCodeThemeOptions(oledPureBlack = true),
            isDark = false,
        )
        assertNotEquals(Color.Black, oledLight.canvas)
    }

    @Test
    fun `accent override and surface tint modify palette`() {
        val base = generateCustomPalette(0xFF346BF1L, isDark = false)
        val customized = applyThemeCustomization(
            base = base,
            options = KeyCodeThemeOptions(
                accentOverrideArgb = 0xFFE86A2CL,
                surfaceTintArgb = 0xFFD9C3A3L,
                surfaceTintStrength = 0.5f,
                contrastBoost = 0.5f,
            ),
            isDark = false,
        )
        assertEquals(Color(0xFFE86A2CL), customized.accent)
        assertNotEquals(base.card, customized.card)
    }
}
