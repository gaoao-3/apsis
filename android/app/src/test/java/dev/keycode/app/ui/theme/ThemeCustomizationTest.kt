package dev.keycode.app.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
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

    @Test
    fun `onyx dark and light defaults produce strictly ordered 7-tier surface ladders`() {
        val dark = defaultPalette(dark = true)
        assertEquals(Color(0xFF0E0F12), dark.canvas)
        assertEquals(Color(0xFFEEECE8), dark.foreground)
        assertEquals(Color(0xFFE07D4B), dark.accent)
        // Dark surface tiers step monotonically brighter from canvas -> keySurface
        org.junit.Assert.assertTrue(dark.canvas.luminance() < dark.frame.luminance())
        org.junit.Assert.assertTrue(dark.frame.luminance() < dark.shell.luminance())
        org.junit.Assert.assertTrue(dark.shell.luminance() < dark.card.luminance())
        org.junit.Assert.assertTrue(dark.card.luminance() < dark.raised.luminance())
        org.junit.Assert.assertTrue(dark.raised.luminance() < dark.selected.luminance())
        org.junit.Assert.assertTrue(dark.selected.luminance() < dark.keySurface.luminance())

        val light = defaultPalette(dark = false)
        assertEquals(Color(0xFFF6F4EF), light.canvas)
        assertEquals(Color(0xFF171614), light.foreground)
        assertEquals(Color(0xFFB84E1D), light.accent)
        org.junit.Assert.assertTrue(light.shell.luminance() < light.canvas.luminance())
        org.junit.Assert.assertTrue(light.selected.luminance() < light.shell.luminance())
        // Light mode elevated cards lift crisply above warm alabaster canvas
        org.junit.Assert.assertTrue(light.canvas.luminance() < light.card.luminance())
        org.junit.Assert.assertTrue(light.card.luminance() < light.raised.luminance())
    }

    @Test
    fun `buildKeyCodeTextSelectionColors tones down handles and highlight alpha`() {
        val dark = defaultPalette(dark = true)
        val darkSel = buildKeyCodeTextSelectionColors(dark, isDark = true)
        org.junit.Assert.assertTrue(darkSel.backgroundColor.alpha <= 0.25f)
        org.junit.Assert.assertTrue(darkSel.handleColor.alpha >= 0.88f)
        assertNotEquals(dark.accent, darkSel.handleColor)

        val light = defaultPalette(dark = false)
        val lightSel = buildKeyCodeTextSelectionColors(light, isDark = false)
        org.junit.Assert.assertTrue(lightSel.backgroundColor.alpha <= 0.22f)
        org.junit.Assert.assertTrue(lightSel.handleColor.alpha >= 0.88f)
    }

    @Test
    fun `all curated dark and light presets pass WCAG text contrast and 3-seed overrides apply`() {
        for (preset in MINIMAL_DARK_PRESETS + MINIMAL_LIGHT_PRESETS) {
            val p = deriveMinimalPalette(
                background = Color(preset.backgroundArgb),
                foreground = Color(preset.foregroundArgb),
                primary = Color(preset.primaryArgb),
                isDark = preset.isDark,
                enhancedContrast = false,
            )
            org.junit.Assert.assertTrue(
                "Preset ${preset.name} foreground contrast too low",
                minimalContrastRatio(p.foreground, p.card) >= 7.0f,
            )
            org.junit.Assert.assertTrue(
                "Preset ${preset.name} accent contrast too low",
                minimalContrastRatio(p.accent, p.card) >= 3.0f,
            )
            org.junit.Assert.assertTrue(
                "Preset ${preset.name} userBubble text contrast too low",
                minimalContrastRatio(p.userBubbleText, p.userBubble) >= 7.0f,
            )
        }

        val vesperCustom = resolveMinimalBasePalette(
            options = KeyCodeThemeOptions(
                darkPresetId = "vesper",
                darkSeeds = ThemeColorSeeds(primaryArgb = 0xFF10B981L),
                contrastBoost = 0.55f,
            ),
            isDark = true,
        )
        assertEquals(Color(0xFF101010), vesperCustom.canvas)
        assertEquals(Color(0xFF10B981), vesperCustom.accent)
    }

    @Test
    fun `resolveEffectiveThemeOptions preserves dark theme pack surfaces instead of clobbering with oledPureBlack`() {
        val raw = KeyCodeThemeOptions(oledPureBlack = true, contrastBoost = 0.25f)

        val darkPack = resolveEffectiveThemeOptions(
            themeOptions = raw,
            packApplyPalette = true,
            packHasDarkPalette = true,
            isDark = true,
        )
        assertEquals(false, darkPack.oledPureBlack)
        assertEquals(0.25f, darkPack.contrastBoost, 0.001f)

        // Light-only pack in dark mode falls back to base dark surfaces, so OLED pure black still applies.
        val lightOnlyPackInDark = resolveEffectiveThemeOptions(
            themeOptions = raw,
            packApplyPalette = true,
            packHasDarkPalette = false,
            isDark = true,
        )
        assertEquals(true, lightOnlyPackInDark.oledPureBlack)

        // Without theme pack palette override, OLED pure black applies normally.
        val minimalDark = resolveEffectiveThemeOptions(
            themeOptions = raw,
            packApplyPalette = false,
            packHasDarkPalette = true,
            isDark = true,
        )
        assertEquals(true, minimalDark.oledPureBlack)
    }
}
