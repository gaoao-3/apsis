package dev.keycode.app

import dev.keycode.app.data.KeyCodeUiState
import dev.keycode.app.ui.components.shouldKeepSplashOnScreen
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LaunchSplashTimingTest {

    @Test
    fun `KeyCodeUiState starts with preferencesLoaded false`() {
        assertFalse(KeyCodeUiState().preferencesLoaded)
    }

    @Test
    fun `shouldKeepSplashOnScreen holds until loaded or timeout`() {
        assertTrue(shouldKeepSplashOnScreen(preferencesLoaded = false, elapsedMs = 0L))
        assertTrue(shouldKeepSplashOnScreen(preferencesLoaded = false, elapsedMs = 549L))
        assertFalse(shouldKeepSplashOnScreen(preferencesLoaded = false, elapsedMs = 550L))
        assertFalse(shouldKeepSplashOnScreen(preferencesLoaded = false, elapsedMs = 900L))
        assertFalse(shouldKeepSplashOnScreen(preferencesLoaded = true, elapsedMs = 0L))
        assertFalse(shouldKeepSplashOnScreen(preferencesLoaded = true, elapsedMs = 120L))
    }

    @Test
    fun `shouldKeepSplashOnScreen waits for theme pack until timeout`() {
        assertTrue(shouldKeepSplashOnScreen(preferencesLoaded = true, themePackReady = false, elapsedMs = 0L))
        assertTrue(shouldKeepSplashOnScreen(preferencesLoaded = true, themePackReady = false, elapsedMs = 549L))
        assertFalse(shouldKeepSplashOnScreen(preferencesLoaded = true, themePackReady = false, elapsedMs = 550L))
        assertFalse(shouldKeepSplashOnScreen(preferencesLoaded = true, themePackReady = true, elapsedMs = 120L))
    }
}
