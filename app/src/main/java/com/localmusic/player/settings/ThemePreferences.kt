package com.localmusic.player.settings

import android.content.SharedPreferences
import com.localmusic.player.ui.theme.AppThemeMode

class ThemePreferences(private val preferences: SharedPreferences) {
    fun mode(): AppThemeMode {
        val saved = preferences.getString(KEY_MODE, null)
        return AppThemeMode.entries.firstOrNull { it.name == saved } ?: AppThemeMode.FollowSystem
    }

    fun setMode(mode: AppThemeMode) {
        preferences.edit().putString(KEY_MODE, mode.name).apply()
    }

    fun dynamicColorEnabled(): Boolean = preferences.getBoolean(KEY_DYNAMIC_COLOR, false)

    fun setDynamicColorEnabled(enabled: Boolean) {
        preferences.edit().putBoolean(KEY_DYNAMIC_COLOR, enabled).apply()
    }

    private companion object {
        const val KEY_MODE = "mode"
        const val KEY_DYNAMIC_COLOR = "dynamic_color"
    }
}
