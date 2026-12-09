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

    @Test
    fun `skeuomorphic material uses Braun palette for classic studio and adapts other presets`() {
        val braunLight = staticPalette(dev.keycode.app.data.ThemePreset.BRAUN_STUDIO, dark = false)
        val classicPalette = dev.keycode.app.ui.components.applySkeuoPalette(
            base = braunLight,
            dark = false,
            useClassicBraun = true,
        )
        val classicTokens = dev.keycode.app.ui.components.deriveSkeuoTokens(
            palette = classicPalette,
            dark = false,
            useClassicBraun = true,
        )
        assertEquals(Color(0xFFE6E3DC), classicPalette.canvas)
        assertEquals(Color(0xFFE5530A), classicPalette.accent)
        assertEquals(Color(0xFFF46A1E), classicTokens.keyCapTop)

        val graphiteDark = staticPalette(dev.keycode.app.data.ThemePreset.GRAPHITE_PRO, dark = true)
        val graphiteSkeuo = dev.keycode.app.ui.components.applySkeuoPalette(
            base = graphiteDark,
            dark = true,
            useClassicBraun = false,
        )
        val graphiteTokens = dev.keycode.app.ui.components.deriveSkeuoTokens(
            palette = graphiteSkeuo,
            dark = true,
            useClassicBraun = false,
        )
        assertEquals(graphiteDark.canvas, graphiteTokens.chassisBg)
        assertEquals(graphiteDark.accent, graphiteSkeuo.accent)
        assertNotEquals(classicTokens.keyCapTop, graphiteTokens.keyCapTop)
    }

    @Test
    fun `ui material style round-trips skeuomorphic and bundles include flagship presets`() {
        assertEquals(
            dev.keycode.app.data.UiMaterialStyle.SKEUOMORPHIC,
            dev.keycode.app.data.UiMaterialStyle.fromKey("skeuomorphic"),
        )
        assertEquals(
            dev.keycode.app.data.UiMaterialStyle.ANIME_HAKIMI,
            dev.keycode.app.data.UiMaterialStyle.fromKey("anime_hakimi"),
        )
        assertEquals(8, dev.keycode.app.data.BUILT_IN_THEME_BUNDLES.size)
        val hakimi = dev.keycode.app.data.BUILT_IN_THEME_BUNDLES.first()
        assertEquals(dev.keycode.app.data.UiMaterialStyle.ANIME_HAKIMI, hakimi.materialStyle)
        assertEquals(dev.keycode.app.data.ThemePreset.HAKIMI_GEMINI, hakimi.themePreset)

        val hakimiLight = staticPalette(dev.keycode.app.data.ThemePreset.HAKIMI_GEMINI, dark = false)
        val hakimiPalette = dev.keycode.app.ui.components.applyHakimiPalette(
            base = hakimiLight,
            dark = false,
            useClassicHakimi = true,
        )
        val hakimiTokens = dev.keycode.app.ui.components.deriveHakimiTokens(
            palette = hakimiPalette,
            dark = false,
            useClassicHakimi = true,
        )
        assertEquals(Color(0xFFF4F5FC), hakimiPalette.canvas)
        assertEquals(Color(0xFF5D6DF5), hakimiPalette.accent)
        assertEquals(Color(0xFFB36CFF), hakimiTokens.pawBtnEnd)
        assertEquals(Color(0xFFE0286C), hakimiTokens.eyeLeftRuby)
        assertEquals(Color(0xFFF5A623), hakimiTokens.eyeRightGold)
        assertEquals(Color(0xFF3E3880), hakimiTokens.inkOutline)
        assertEquals(Color(0xFFC9C7EE), hakimiTokens.celShadow)
    }

    @Test
    fun `hakimi anime icon mapper resolves core ui icons to starlight neko vector drawables`() {
        assertEquals(
            dev.keycode.app.R.drawable.ic_hk_apsis_mark,
            dev.keycode.app.ui.components.mapToHakimiAnimeIcon(dev.keycode.app.R.drawable.ic_apsis_mark),
        )
        assertEquals(
            dev.keycode.app.R.drawable.ic_hk_terminal,
            dev.keycode.app.ui.components.mapToHakimiAnimeIcon(dev.keycode.app.R.drawable.ic_kc_terminal),
        )
        assertEquals(
            dev.keycode.app.R.drawable.ic_hk_new_chat,
            dev.keycode.app.ui.components.mapToHakimiAnimeIcon(dev.keycode.app.R.drawable.ic_kc_new_chat),
        )
        assertEquals(
            dev.keycode.app.R.drawable.ic_hk_send,
            dev.keycode.app.ui.components.mapToHakimiAnimeIcon(dev.keycode.app.R.drawable.ic_kc_send_up),
        )
        assertEquals(
            dev.keycode.app.R.drawable.ic_hk_bell,
            dev.keycode.app.ui.components.mapToHakimiAnimeIcon(dev.keycode.app.R.drawable.ic_kc_bell),
        )
        assertEquals(
            dev.keycode.app.R.drawable.ic_hk_tool,
            dev.keycode.app.ui.components.mapToHakimiAnimeIcon(dev.keycode.app.R.drawable.ic_tree_tool),
        )
        assertEquals(
            dev.keycode.app.R.drawable.ic_hk_home,
            dev.keycode.app.ui.components.mapToHakimiAnimeIcon(dev.keycode.app.R.drawable.ic_px_home),
        )
    }

    @Test
    fun `hakimi avatar mood switches to HISSING on errors timeouts and failed tools`() {
        assertEquals(
            dev.keycode.app.ui.components.HakimiAvatarMood.THINKING,
            dev.keycode.app.ui.components.resolveHakimiTopBarMood(threadStatus = "running"),
        )
        assertEquals(
            dev.keycode.app.ui.components.HakimiAvatarMood.HISSING,
            dev.keycode.app.ui.components.resolveHakimiTopBarMood(threadStatus = "error"),
        )
        assertEquals(
            dev.keycode.app.ui.components.HakimiAvatarMood.HISSING,
            dev.keycode.app.ui.components.resolveHakimiTopBarMood(threadStatus = "timeout"),
        )
        assertEquals(
            dev.keycode.app.ui.components.HakimiAvatarMood.HISSING,
            dev.keycode.app.ui.components.resolveHakimiTopBarMood(threadStatus = "idle", hasLoadError = true),
        )
        assertEquals(
            dev.keycode.app.ui.components.HakimiAvatarMood.HISSING,
            dev.keycode.app.ui.components.resolveHakimiTopBarMood(threadStatus = "idle", lastTurnFailed = true),
        )
        assertEquals(
            dev.keycode.app.ui.components.HakimiAvatarMood.IDLE,
            dev.keycode.app.ui.components.resolveHakimiTopBarMood(threadStatus = "idle"),
        )
        assertEquals(
            dev.keycode.app.ui.components.HakimiAvatarMood.HISSING,
            dev.keycode.app.ui.components.resolveHakimiTurnMood(
                isStreaming = false,
                failedToolCount = 1,
                answerText = "已完成",
            ),
        )
        assertEquals(
            dev.keycode.app.ui.components.HakimiAvatarMood.HISSING,
            dev.keycode.app.ui.components.resolveHakimiTurnMood(
                isStreaming = false,
                failedToolCount = 0,
                answerText = "请求超时，请稍后重试",
            ),
        )
        assertEquals(
            dev.keycode.app.ui.components.HakimiAvatarMood.THINKING,
            dev.keycode.app.ui.components.resolveHakimiTurnMood(
                isStreaming = true,
                failedToolCount = 1,
                answerText = "",
            ),
        )
    }

    @Test
    fun `hakimi approval and checkpoint moods resolve ALERT HISSING THINKING and REWIND`() {
        assertEquals(6, dev.keycode.app.ui.components.HakimiAvatarMood.entries.size)
        assertEquals(
            dev.keycode.app.ui.components.HakimiAvatarMood.ALERT,
            dev.keycode.app.ui.components.resolveHakimiApprovalMood(riskLevelKey = "CAUTION"),
        )
        assertEquals(
            dev.keycode.app.ui.components.HakimiAvatarMood.ALERT,
            dev.keycode.app.ui.components.resolveHakimiApprovalMood(riskLevelKey = "SAFE"),
        )
        assertEquals(
            dev.keycode.app.ui.components.HakimiAvatarMood.HISSING,
            dev.keycode.app.ui.components.resolveHakimiApprovalMood(riskLevelKey = "DANGER"),
        )
        assertEquals(
            dev.keycode.app.ui.components.HakimiAvatarMood.HISSING,
            dev.keycode.app.ui.components.resolveHakimiApprovalMood(
                riskLevelKey = "CAUTION",
                isSandboxBypass = true,
            ),
        )
        assertEquals(
            dev.keycode.app.ui.components.HakimiAvatarMood.THINKING,
            dev.keycode.app.ui.components.resolveHakimiApprovalMood(
                riskLevelKey = "DANGER",
                isQuestion = true,
                isSandboxBypass = true,
            ),
        )
        assertEquals(
            dev.keycode.app.ui.components.HakimiAvatarMood.REWIND,
            dev.keycode.app.ui.components.resolveHakimiCheckpointMood(isRestoring = false),
        )
        assertEquals(
            dev.keycode.app.ui.components.HakimiAvatarMood.REWIND,
            dev.keycode.app.ui.components.resolveHakimiTopBarMood(
                threadStatus = "running",
                isCheckpointOpen = true,
            ),
        )
        assertEquals(
            dev.keycode.app.ui.components.HakimiAvatarMood.ALERT,
            dev.keycode.app.ui.components.resolveHakimiTopBarMood(
                threadStatus = "running",
                pendingApprovalMood = dev.keycode.app.ui.components.HakimiAvatarMood.ALERT,
            ),
        )
    }

    @Test
    fun `hakimi doctor connection and update mood resolvers map all states cleanly`() {
        assertEquals(
            dev.keycode.app.ui.components.HakimiAvatarMood.THINKING,
            dev.keycode.app.ui.components.resolveHakimiDoctorMood(loading = true, overallStatus = "ok"),
        )
        assertEquals(
            dev.keycode.app.ui.components.HakimiAvatarMood.HAPPY,
            dev.keycode.app.ui.components.resolveHakimiDoctorMood(loading = false, overallStatus = "ok"),
        )
        assertEquals(
            dev.keycode.app.ui.components.HakimiAvatarMood.ALERT,
            dev.keycode.app.ui.components.resolveHakimiDoctorMood(loading = false, overallStatus = "warn"),
        )
        assertEquals(
            dev.keycode.app.ui.components.HakimiAvatarMood.HISSING,
            dev.keycode.app.ui.components.resolveHakimiDoctorMood(loading = false, overallStatus = "error"),
        )
        assertEquals(
            dev.keycode.app.ui.components.HakimiAvatarMood.HISSING,
            dev.keycode.app.ui.components.resolveHakimiDoctorMood(loading = false, overallStatus = null, hasError = true),
        )
        assertEquals(
            dev.keycode.app.ui.components.HakimiAvatarMood.IDLE,
            dev.keycode.app.ui.components.resolveHakimiDoctorMood(loading = false, overallStatus = null),
        )
        assertEquals(
            dev.keycode.app.ui.components.HakimiAvatarMood.IDLE,
            dev.keycode.app.ui.components.resolveHakimiConnectionMood(isConnected = true, isConnecting = false),
        )
        assertEquals(
            dev.keycode.app.ui.components.HakimiAvatarMood.THINKING,
            dev.keycode.app.ui.components.resolveHakimiConnectionMood(isConnected = false, isConnecting = true),
        )
        assertEquals(
            dev.keycode.app.ui.components.HakimiAvatarMood.HISSING,
            dev.keycode.app.ui.components.resolveHakimiConnectionMood(isConnected = false, isConnecting = false),
        )
        assertEquals(
            dev.keycode.app.ui.components.HakimiAvatarMood.HAPPY,
            dev.keycode.app.ui.components.resolveHakimiUpdateMood("available"),
        )
        assertEquals(
            dev.keycode.app.ui.components.HakimiAvatarMood.ALERT,
            dev.keycode.app.ui.components.resolveHakimiUpdateMood("permission"),
        )
        assertEquals(
            dev.keycode.app.ui.components.HakimiAvatarMood.HISSING,
            dev.keycode.app.ui.components.resolveHakimiUpdateMood("failed"),
        )
        assertEquals(
            dev.keycode.app.ui.components.HakimiAvatarMood.THINKING,
            dev.keycode.app.ui.components.resolveHakimiUpdateMood("downloading"),
        )
    }

    @Test
    fun `cel shockwave VFX frame expands monotonically and fades cleanly`() {
        val fStart = dev.keycode.app.ui.components.computeCelShockwaveFrame(0f)
        val fMid = dev.keycode.app.ui.components.computeCelShockwaveFrame(0.35f)
        val fEnd = dev.keycode.app.ui.components.computeCelShockwaveFrame(1f)
        assertEquals(0.42f, fStart.ringRadiusFactor, 0.001f)
        assertEquals(1f, fStart.ringAlpha, 0.001f)
        assertEquals(1f, fStart.rayAlpha, 0.001f)
        org.junit.Assert.assertTrue(fMid.ringRadiusFactor > fStart.ringRadiusFactor)
        org.junit.Assert.assertTrue(fMid.rayOuterFactor > fMid.rayInnerFactor)
        assertEquals(1.0f, fEnd.ringRadiusFactor, 0.001f)
        assertEquals(0f, fEnd.ringAlpha, 0.001f)
        assertEquals(0f, fEnd.rayAlpha, 0.001f)
        assertEquals(0f, fEnd.particleAlpha, 0.001f)
    }

    @Test
    fun `hakimi cel icon tint preserves native duotone colors only in ANIME_HAKIMI style`() {
        org.junit.Assert.assertTrue(
            dev.keycode.app.ui.components.isHakimiCelIconRes(dev.keycode.app.R.drawable.ic_hk_terminal),
        )
        org.junit.Assert.assertTrue(
            dev.keycode.app.ui.components.isHakimiCelIconRes(dev.keycode.app.R.drawable.ic_hk_apsis_mark),
        )
        org.junit.Assert.assertFalse(
            dev.keycode.app.ui.components.isHakimiCelIconRes(dev.keycode.app.R.drawable.ic_kc_terminal),
        )
        assertEquals(
            Color.Unspecified,
            dev.keycode.app.ui.components.resolveHakimiIconTint(
                resolvedRes = dev.keycode.app.R.drawable.ic_hk_terminal,
                requestedTint = Color.Black,
                style = dev.keycode.app.data.UiMaterialStyle.ANIME_HAKIMI,
            ),
        )
        assertEquals(
            Color.Black,
            dev.keycode.app.ui.components.resolveHakimiIconTint(
                resolvedRes = dev.keycode.app.R.drawable.ic_hk_terminal,
                requestedTint = Color.Black,
                style = dev.keycode.app.data.UiMaterialStyle.RETRO_LCD,
            ),
        )
    }

    @Test
    fun `hakimi calm motion spec maintains restrained low-fatigue timings`() {
        org.junit.Assert.assertTrue(dev.keycode.app.ui.components.HakimiMotionSpec.AVATAR_BREATH_IDLE_MS >= 4500)
        org.junit.Assert.assertTrue(dev.keycode.app.ui.components.HakimiMotionSpec.AVATAR_CLOCK_MS >= 6000)
        org.junit.Assert.assertTrue(dev.keycode.app.ui.components.HakimiMotionSpec.STAGE_ORBIT_MS >= 24000)
        org.junit.Assert.assertTrue(dev.keycode.app.ui.components.HakimiMotionSpec.THINK_SWEEP_ACTIVE_FRACTION < 0.70f)
    }
}
