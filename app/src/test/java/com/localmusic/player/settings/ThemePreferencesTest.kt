package com.localmusic.player.settings

import com.localmusic.player.playlist.FakeSharedPreferences
import com.localmusic.player.ui.theme.AppThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemePreferencesTest {
    @Test
    fun followsSystemWithAppColorsUntilChanged() {
        val store = FakeSharedPreferences()
        val preferences = ThemePreferences(store)
        assertEquals(AppThemeMode.FollowSystem, preferences.mode())
        assertFalse(preferences.dynamicColorEnabled())

        preferences.setMode(AppThemeMode.Dark)
        preferences.setDynamicColorEnabled(true)
        val restored = ThemePreferences(store)
        assertEquals(AppThemeMode.Dark, restored.mode())
        assertTrue(restored.dynamicColorEnabled())

        restored.setMode(AppThemeMode.Light)
        assertTrue(preferences.dynamicColorEnabled())
        assertEquals(AppThemeMode.Light, preferences.mode())
    }

    @Test
    fun unknownModeFallsBackToSystem() {
        val store = FakeSharedPreferences()
        store.edit().putString("mode", "unknown").apply()
        assertEquals(AppThemeMode.FollowSystem, ThemePreferences(store).mode())
    }
}
