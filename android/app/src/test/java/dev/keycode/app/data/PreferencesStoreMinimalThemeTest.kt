package dev.keycode.app.data

import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Regression test for DataStore MutablePreferences.remove<Long>() unboxing NPE.
 *
 * When switching Minimal theme presets or clearing custom color seeds while those
 * Long preference keys are not yet present in DataStore, MutablePreferences.remove(key)
 * returns null cast to non-null Long and Kotlin emits Number.longValue(), crashing with NPE.
 * Using `prefs -= key` (minusAssign -> Unit) avoids unboxing completely.
 */
class PreferencesStoreMinimalThemeTest {

    @Test
    fun `switching dark and light minimal presets succeeds when seed keys are absent`() {
        val prefs = mutablePreferencesOf()

        PreferencesStore.applyMinimalThemePreset(prefs, isDark = true, presetId = "vesper")
        assertEquals("vesper", prefs[stringPreferencesKey("dark_theme_preset_id")])
        assertNull(prefs[longPreferencesKey("dark_seed_bg_argb")])
        assertNull(prefs[longPreferencesKey("dark_seed_fg_argb")])
        assertNull(prefs[longPreferencesKey("dark_seed_primary_argb")])

        PreferencesStore.applyMinimalThemePreset(prefs, isDark = false, presetId = "solarized_light")
        assertEquals("solarized_light", prefs[stringPreferencesKey("light_theme_preset_id")])
        assertNull(prefs[longPreferencesKey("light_seed_bg_argb")])
        assertNull(prefs[longPreferencesKey("light_seed_fg_argb")])
        assertNull(prefs[longPreferencesKey("light_seed_primary_argb")])
    }

    @Test
    fun `clearing custom seeds and accent override succeeds whether keys exist or not`() {
        val prefs = mutablePreferencesOf()

        // Absent keys must not throw NPE
        PreferencesStore.applyResetMinimalThemeSeeds(prefs, isDark = true)
        PreferencesStore.applyResetMinimalThemeSeeds(prefs, isDark = false)
        PreferencesStore.applyAccentOverrideArgb(prefs, null)
        PreferencesStore.applyMinimalThemeSeed(prefs, isDark = true, slot = "primary", argb = null)

        // Present keys must be written and cleared cleanly
        PreferencesStore.applyMinimalThemeSeed(prefs, isDark = true, slot = "primary", argb = 0xFFFFC799L)
        PreferencesStore.applyAccentOverrideArgb(prefs, 0xFF346BF1L)
        assertEquals(0xFFFFC799L, prefs[longPreferencesKey("dark_seed_primary_argb")])
        assertEquals(0xFF346BF1L, prefs[longPreferencesKey("accent_override_argb")])

        PreferencesStore.applyMinimalThemePreset(prefs, isDark = true, presetId = "tokyo_night")
        assertEquals("tokyo_night", prefs[stringPreferencesKey("dark_theme_preset_id")])
        assertNull(prefs[longPreferencesKey("dark_seed_primary_argb")])

        PreferencesStore.applyAccentOverrideArgb(prefs, null)
        assertNull(prefs[longPreferencesKey("accent_override_argb")])
    }
}
