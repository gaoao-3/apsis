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

    @Test
    fun `retro lcd keeps classic palette for default T3_CODE and adapts colors for other themes`() {
        val defaultLight = staticPalette(dev.keycode.app.data.ThemePreset.T3_CODE, dark = false)
        val classicPalette = dev.keycode.app.ui.components.applyRetroLcdPalette(
            base = defaultLight,
            dark = false,
            useClassicRetroPalette = true,
        )
        val classicTokens = dev.keycode.app.ui.components.deriveRetroLcdTokens(
            palette = classicPalette,
            dark = false,
            useClassicRetroPalette = true,
        )
        assertEquals(Color(0xFFE7E4D8), classicPalette.canvas)
        assertEquals(Color(0xFFC8D2B6), classicTokens.lcdBg)
        assertEquals(Color(0xFFF5B400), classicTokens.sendYellow)

        val oceanLight = staticPalette(dev.keycode.app.data.ThemePreset.OCEAN, dark = false)
        val oceanRetroPalette = dev.keycode.app.ui.components.applyRetroLcdPalette(
            base = oceanLight,
            dark = false,
            useClassicRetroPalette = false,
        )
        val oceanRetroTokens = dev.keycode.app.ui.components.deriveRetroLcdTokens(
            palette = oceanRetroPalette,
            dark = false,
            useClassicRetroPalette = false,
        )
        assertEquals(oceanLight.canvas, oceanRetroPalette.canvas)
        assertEquals(oceanLight.accent, oceanRetroPalette.accent)
        assertEquals(oceanLight.accent, oceanRetroTokens.sendYellow)
        assertNotEquals(classicTokens.lcdBg, oceanRetroTokens.lcdBg)

        val irisDark = staticPalette(dev.keycode.app.data.ThemePreset.IRIS, dark = true)
        val irisRetroPalette = dev.keycode.app.ui.components.applyRetroLcdPalette(
            base = irisDark,
            dark = true,
            useClassicRetroPalette = false,
        )
        val irisRetroTokens = dev.keycode.app.ui.components.deriveRetroLcdTokens(
            palette = irisRetroPalette,
            dark = true,
            useClassicRetroPalette = false,
        )
        assertEquals(irisDark.canvas, irisRetroTokens.canvas)
        assertEquals(irisDark.accent, irisRetroTokens.sendYellow)
        assertNotEquals(Color(0xFF1D291E), irisRetroTokens.lcdBg)
    }
}
