package com.lephono.bisto.core

/**
 * Every setting in one immutable value, held in a StateFlow so a change repaints the app
 * immediately instead of waiting for the next screen.
 */
data class Settings(
    val theme: String = THEME_DARK,
    /** Preset index 0..4, or [ACCENT_CUSTOM] to use [customAccent]. */
    val accent: Int = 0,
    /** ARGB custom accent colour; 0 = none chosen yet. See [AccentColor]. */
    val customAccent: Int = 0,
    /** [LANG_SYSTEM] follows the phone; otherwise a language tag: en, ar or de. */
    val language: String = LANG_SYSTEM,
    val density: String = "comfortable",
    val arabicDigits: Boolean = java.util.Locale.getDefault().language == "ar",
    val showGroups: Boolean = true,
    val favouritesFirst: Boolean = true,
    val keepAwake: Boolean = true,
    val tabThemes: Map<String, String> = emptyMap(),
    val speedDial: Map<String, String> = emptyMap(),
    // Opt-in call gestures (all off by default; see ui/CallGestures.kt).
    val flashOnIncoming: Boolean = false,
    val flipToSilence: Boolean = false,
    val shakeToAnswer: Boolean = false,
    // Repeat notification for a missed call, and grouped Recent rows.
    val missedCallReminder: Boolean = false,
    val missedReminderMinutes: Int = 15,
    val groupRecents: Boolean = true
) {
    fun themeFor(tab: String): String = tabThemes[tab] ?: theme

    companion object {
        const val THEME_DARK = "dark"
        const val THEME_AMOLED = "amoled"
        const val THEME_DARK_BLUE = "darkblue"
        const val THEME_MIDNIGHT = "midnight"
        const val THEME_LIGHT = "light"

        val THEMES = listOf(
            THEME_DARK,
            THEME_AMOLED,
            THEME_DARK_BLUE,
            THEME_MIDNIGHT,
            THEME_LIGHT
        )

        val TABS = listOf("contacts", "phone", "messages", "recent")

        /** [accent] value meaning "use [Settings.customAccent] instead of a preset". */
        const val ACCENT_CUSTOM = 5

        const val LANG_SYSTEM = "system"
        const val LANG_EN = "en"
        const val LANG_AR = "ar"
        const val LANG_DE = "de"

        val LANGUAGES = listOf(LANG_SYSTEM, LANG_EN, LANG_AR, LANG_DE)

        /** Anything unrecognised (old backup, hand-edited prefs) falls back to system. */
        fun sanitizedLanguage(value: String?): String =
            if (value in LANGUAGES) value!! else LANG_SYSTEM
    }
}
