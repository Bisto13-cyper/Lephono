package com.lephono.bisto.core

/**
 * Every setting in one immutable value, held in a StateFlow so a change repaints the app
 * immediately instead of waiting for the next screen.
 */
data class Settings(
    val theme: String = THEME_DARK,
    val accent: Int = 0,
    val density: String = "comfortable",
    val arabicDigits: Boolean = java.util.Locale.getDefault().language == "ar",
    val showGroups: Boolean = true,
    val favouritesFirst: Boolean = true,
    val keepAwake: Boolean = true,
    val tabThemes: Map<String, String> = emptyMap(),
    val speedDial: Map<String, String> = emptyMap()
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
    }
}
