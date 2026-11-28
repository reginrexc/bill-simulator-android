package com.example.ui.theme

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow

enum class ThemeProfile(val label: String) {
    PROFESSIONAL("Professional"),
    OCEAN("Ocean"),
    FOREST("Forest"),
    SUNSET("Sunset")
}

object ThemeManager {
    private const val PREFS_NAME = "app_prefs"
    private const val KEY_THEME = "theme_profile"

    val currentTheme = MutableStateFlow(ThemeProfile.PROFESSIONAL)

    fun init(context: Context) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val savedName = prefs.getString(KEY_THEME, ThemeProfile.PROFESSIONAL.name)
        val profile = ThemeProfile.entries.firstOrNull { it.name == savedName } ?: ThemeProfile.PROFESSIONAL
        currentTheme.value = profile
    }

    fun setTheme(theme: ThemeProfile, context: Context? = null) {
        currentTheme.value = theme
        context?.applicationContext
            ?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            ?.edit()
            ?.putString(KEY_THEME, theme.name)
            ?.apply()
    }

    fun applyFromCloud(themeName: String, prefs: SharedPreferences) {
        val profile = ThemeProfile.entries.firstOrNull { it.name == themeName } ?: return
        if (currentTheme.value != profile) {
            currentTheme.value = profile
        }
        prefs.edit().putString(KEY_THEME, profile.name).apply()
    }
}
