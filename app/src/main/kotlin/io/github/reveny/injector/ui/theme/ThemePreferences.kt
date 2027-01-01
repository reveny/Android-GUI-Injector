package io.github.reveny.injector.ui.theme

import android.content.SharedPreferences
import android.os.Build
import androidx.annotation.StringRes
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.ui.graphics.Color
import androidx.core.os.LocaleListCompat
import io.github.reveny.injector.App
import io.github.reveny.injector.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ThemeMode(val key: String, @StringRes val labelRes: Int) {
    SYSTEM("MODE_NIGHT_FOLLOW_SYSTEM", R.string.theme_system),
    LIGHT("MODE_NIGHT_NO", R.string.theme_light),
    DARK("MODE_NIGHT_YES", R.string.theme_dark);

    companion object {
        fun fromKey(key: String?): ThemeMode =
            entries.firstOrNull { it.key == key } ?: SYSTEM
    }
}

enum class AccentPalette(
    val key: String,
    @StringRes val labelRes: Int,
    val seedColor: Color
) {
    BLUE("COLOR_BLUE", R.string.color_blue, Color(0xFF1A73E8)),
    INDIGO("COLOR_INDIGO", R.string.color_indigo, Color(0xFF3F51B5)),
    PURPLE("COLOR_PURPLE", R.string.color_purple, Color(0xFF7C4DFF)),
    SAKURA("COLOR_SAKURA", R.string.color_sakura, Color(0xFFE91E63)),
    RED("COLOR_RED", R.string.color_red, Color(0xFFD32F2F)),
    ORANGE("COLOR_ORANGE", R.string.color_orange, Color(0xFFEF6C00)),
    AMBER("COLOR_AMBER", R.string.color_amber, Color(0xFFF9A825)),
    GREEN("COLOR_GREEN", R.string.color_green, Color(0xFF2E7D32)),
    TEAL("COLOR_TEAL", R.string.color_teal, Color(0xFF00796B)),
    CYAN("COLOR_CYAN", R.string.color_cyan, Color(0xFF0097A7)),
    BLUE_GREY("COLOR_BLUE_GREY", R.string.color_blue_grey, Color(0xFF546E7A));

    companion object {
        fun fromKey(key: String?): AccentPalette =
            entries.firstOrNull { it.key == key } ?: BLUE
    }
}

enum class AppLanguage(val tag: String, val displayName: String) {
    SYSTEM("SYSTEM", ""),
    ENGLISH("en", "English"),
    PORTUGUESE_BR("pt-BR", "Português (Brasil)"),
    PORTUGUESE_PT("pt-PT", "Português (Portugal)");

    companion object {
        fun fromTag(tag: String?): AppLanguage =
            entries.firstOrNull { it.tag.equals(tag, ignoreCase = true) } ?: SYSTEM
    }
}

data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val useDynamicColor: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S,
    val accentPalette: AccentPalette = AccentPalette.BLUE,
    val pureBlackDark: Boolean = false,
    val language: AppLanguage = AppLanguage.SYSTEM,
    val hasSeenSpoofPrompt: Boolean = false
)

object SettingsRepository {
    private const val KEY_THEME_MODE = "dark_theme"
    private const val KEY_DYNAMIC_COLOR = "follow_system_accent"
    private const val KEY_ACCENT_PALETTE = "theme_color"
    private const val KEY_PURE_BLACK = "black_dark_theme"
    private const val KEY_LANGUAGE = "language"
    private const val KEY_SEEN_SPOOF_PROMPT = "seen_spoof_prompt"

    private val prefs: SharedPreferences
        get() = App.getPreferences()

    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private fun load(): AppSettings {
        val p = prefs
        val currentLocales = AppCompatDelegate.getApplicationLocales()
        val storedLang = if (!currentLocales.isEmpty) {
            currentLocales.toLanguageTags()
        } else {
            p.getString(KEY_LANGUAGE, AppLanguage.SYSTEM.tag)
        }
        return AppSettings(
            themeMode = ThemeMode.fromKey(p.getString(KEY_THEME_MODE, ThemeMode.SYSTEM.key)),
            useDynamicColor = p.getBoolean(
                KEY_DYNAMIC_COLOR,
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
            ),
            accentPalette = AccentPalette.fromKey(
                p.getString(KEY_ACCENT_PALETTE, AccentPalette.BLUE.key)
            ),
            pureBlackDark = p.getBoolean(KEY_PURE_BLACK, false),
            language = AppLanguage.fromTag(storedLang),
            hasSeenSpoofPrompt = p.getBoolean(KEY_SEEN_SPOOF_PROMPT, false)
        )
    }

    fun setThemeMode(mode: ThemeMode) {
        prefs.edit().putString(KEY_THEME_MODE, mode.key).apply()
        _settings.value = _settings.value.copy(themeMode = mode)
    }

    fun setUseDynamicColor(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_DYNAMIC_COLOR, enabled).apply()
        _settings.value = _settings.value.copy(useDynamicColor = enabled)
    }

    fun setAccentPalette(palette: AccentPalette) {
        prefs.edit().putString(KEY_ACCENT_PALETTE, palette.key).apply()
        _settings.value = _settings.value.copy(accentPalette = palette)
    }

    fun setPureBlackDark(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_PURE_BLACK, enabled).apply()
        _settings.value = _settings.value.copy(pureBlackDark = enabled)
    }

    fun setLanguage(language: AppLanguage) {
        prefs.edit().putString(KEY_LANGUAGE, language.tag).apply()
        _settings.value = _settings.value.copy(language = language)
        val localeList = if (language == AppLanguage.SYSTEM) {
            LocaleListCompat.getEmptyLocaleList()
        } else {
            LocaleListCompat.forLanguageTags(language.tag)
        }
        AppCompatDelegate.setApplicationLocales(localeList)
    }

    fun markSpoofPromptSeen() {
        prefs.edit().putBoolean(KEY_SEEN_SPOOF_PROMPT, true).apply()
        _settings.value = _settings.value.copy(hasSeenSpoofPrompt = true)
    }
}
