package app.homepaper.prototype.data.theme

import android.content.Context
import app.homepaper.prototype.domain.theme.AppColorTheme
import app.homepaper.prototype.domain.theme.AppThemeMode
import app.homepaper.prototype.domain.theme.AppearanceSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class AppearancePreferences(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(readSnapshot())
    val state: StateFlow<AppearanceSettings> = _state.asStateFlow()

    fun setColorTheme(theme: AppColorTheme) {
        prefs.edit().putString(KEY_COLOR_THEME, theme.id).apply()
        _state.value = readSnapshot()
    }

    fun setThemeMode(mode: AppThemeMode) {
        prefs.edit().putString(KEY_THEME_MODE, mode.id).apply()
        _state.value = readSnapshot()
    }

    private fun readSnapshot(): AppearanceSettings {
        val colorTheme = AppColorTheme.fromIdOrDefault(prefs.getString(KEY_COLOR_THEME, null))
        val themeMode = AppThemeMode.fromIdOrDefault(prefs.getString(KEY_THEME_MODE, null))
        return AppearanceSettings(
            colorTheme = colorTheme,
            themeMode = themeMode,
        )
    }

    companion object {
        private const val PREFS_NAME = "homepaper_appearance_prefs"
        private const val KEY_COLOR_THEME = "color_theme_id"
        private const val KEY_THEME_MODE = "theme_mode_id"
    }
}
