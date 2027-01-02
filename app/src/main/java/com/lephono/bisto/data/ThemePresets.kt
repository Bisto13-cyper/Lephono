package com.lephono.bisto.data

import com.lephono.bisto.core.Settings
import com.lephono.bisto.core.ThemeEngine

/**
 * Theme Preset Gallery (1.9.28 item 31): curated starting-point themes.
 *
 * A preset is not a new theme mechanism: it is a bundle of the exact
 * fields the existing theme system already applies (base theme, accent,
 * custom-builder colours incl. shadow, font scale/style), so applying
 * one is the same write a saved theme makes and every control in the
 * Theme Manager can then tweak it further. [asSavedTheme] exposes the
 * same bundle as a [SavedThemes.SavedTheme] for the paths that already
 * speak that type (per-section apply, auto theme by time).
 *
 * Two deliberate differences from applying a saved theme by hand:
 *  - [applyTo] preserves per-section choices ([Settings.tabThemes] /
 *    [Settings.sectionThemes]). A preset is a starting point for the
 *    global theme; silently wiping section overrides the owner set up
 *    would not be. (SavedThemes.appliedTo replaces them, because a
 *    saved theme captured them.)
 *  - Presets are never written into the saved-themes store; their ids
 *    are stable ("preset:<id>" in references) and ship with the app.
 *
 * Preview colours are the resolved palette the preset actually renders
 * with (builtin presets mirror ui/Theme.kt), so a gallery card can be
 * drawn without resolving a whole theme. If a builtin palette in
 * Theme.kt changes, update the matching preview here.
 */
object ThemePresets {

    enum class Category { LIGHT, DARK, COLORFUL }

    data class Preset(
        val id: String,
        val category: Category,
        val theme: String,
        val accent: Int = 0,
        val customAccent: Int = 0,
        val customBackground: Int = 0,
        val customSurface: Int = 0,
        val customText: Int = 0,
        val shadowColor: Int = 0,
        val fontScale: Float = 1f,
        val fontStyle: String = Settings.FONT_DEFAULT,
        // Resolved preview palette (ARGB), for gallery cards.
        val previewBackground: Int,
        val previewSurface: Int,
        val previewText: Int,
        val previewAccent: Int
    ) {
        /** Reference used by auto theme / backup: "preset:<id>". */
        val ref: String get() = "preset:$id"
    }

    val ALL: List<Preset> = listOf(
        // ---- Light ---------------------------------------------------
        Preset(
            id = "paper", category = Category.LIGHT,
            theme = Settings.THEME_LIGHT,
            accent = Settings.ACCENT_CUSTOM, customAccent = 0xFFB26A00.toInt(),
            fontStyle = Settings.FONT_SERIF,
            previewBackground = 0xFFF5F6F8.toInt(),
            previewSurface = 0xFFFFFFFF.toInt(),
            previewText = 0xFF14161B.toInt(),
            previewAccent = 0xFFB26A00.toInt()
        ),
        Preset(
            id = "sand", category = Category.LIGHT,
            theme = Settings.THEME_CUSTOM,
            accent = Settings.ACCENT_CUSTOM, customAccent = 0xFFB45309.toInt(),
            customBackground = 0xFFF7F0E1.toInt(),
            customSurface = 0xFFFFFAF0.toInt(),
            customText = 0xFF2B2118.toInt(),
            shadowColor = 0xFFD8C3A5.toInt(),
            previewBackground = 0xFFF7F0E1.toInt(),
            previewSurface = 0xFFFFFAF0.toInt(),
            previewText = 0xFF2B2118.toInt(),
            previewAccent = 0xFFB45309.toInt()
        ),
        Preset(
            id = "mint", category = Category.LIGHT,
            theme = Settings.THEME_CUSTOM,
            accent = Settings.ACCENT_CUSTOM, customAccent = 0xFF0E7C5B.toInt(),
            customBackground = 0xFFEAF7F0.toInt(),
            customSurface = 0xFFFFFFFF.toInt(),
            customText = 0xFF123128.toInt(),
            previewBackground = 0xFFEAF7F0.toInt(),
            previewSurface = 0xFFFFFFFF.toInt(),
            previewText = 0xFF123128.toInt(),
            previewAccent = 0xFF0E7C5B.toInt()
        ),
        // ---- Dark ----------------------------------------------------
        Preset(
            id = "graphite", category = Category.DARK,
            theme = Settings.THEME_DARK, accent = 0,
            previewBackground = 0xFF0B0C0E.toInt(),
            previewSurface = 0xFF15171C.toInt(),
            previewText = 0xFFE8EAEF.toInt(),
            previewAccent = 0xFF7CC4FF.toInt()
        ),
        Preset(
            id = "amoled_teal", category = Category.DARK,
            theme = Settings.THEME_AMOLED, accent = 6,
            previewBackground = 0xFF000000.toInt(),
            previewSurface = 0xFF0C0C0C.toInt(),
            previewText = 0xFFE8EAEF.toInt(),
            previewAccent = 0xFF6FE3D4.toInt()
        ),
        Preset(
            id = "midnight_violet", category = Category.DARK,
            theme = Settings.THEME_MIDNIGHT, accent = 3,
            previewBackground = 0xFF05070F.toInt(),
            previewSurface = 0xFF0C1226.toInt(),
            previewText = 0xFFE8EAEF.toInt(),
            previewAccent = 0xFFC9B6FF.toInt()
        ),
        Preset(
            id = "forest", category = Category.DARK,
            theme = Settings.THEME_CUSTOM, accent = 1,
            customBackground = 0xFF0C1A14.toInt(),
            customSurface = 0xFF12241B.toInt(),
            customText = 0xFFE4F2E8.toInt(),
            previewBackground = 0xFF0C1A14.toInt(),
            previewSurface = 0xFF12241B.toInt(),
            previewText = 0xFFE4F2E8.toInt(),
            previewAccent = 0xFF9BE7B0.toInt()
        ),
        // ---- Colourful -----------------------------------------------
        Preset(
            id = "sunset", category = Category.COLORFUL,
            theme = Settings.THEME_CUSTOM, accent = 9,
            customBackground = 0xFF1F1410.toInt(),
            customSurface = 0xFF2C1D16.toInt(),
            customText = 0xFFFBE9DC.toInt(),
            shadowColor = 0xFF3A1E12.toInt(),
            previewBackground = 0xFF1F1410.toInt(),
            previewSurface = 0xFF2C1D16.toInt(),
            previewText = 0xFFFBE9DC.toInt(),
            previewAccent = 0xFFFFAB7A.toInt()
        ),
        Preset(
            id = "grape", category = Category.COLORFUL,
            theme = Settings.THEME_CUSTOM, accent = 3,
            customBackground = 0xFF17102B.toInt(),
            customSurface = 0xFF221740.toInt(),
            customText = 0xFFEFE9FF.toInt(),
            previewBackground = 0xFF17102B.toInt(),
            previewSurface = 0xFF221740.toInt(),
            previewText = 0xFFEFE9FF.toInt(),
            previewAccent = 0xFFC9B6FF.toInt()
        ),
        Preset(
            id = "ocean", category = Category.COLORFUL,
            theme = Settings.THEME_CUSTOM, accent = 6,
            customBackground = 0xFF06222B.toInt(),
            customSurface = 0xFF0B3140.toInt(),
            customText = 0xFFE0F5FA.toInt(),
            previewBackground = 0xFF06222B.toInt(),
            previewSurface = 0xFF0B3140.toInt(),
            previewText = 0xFFE0F5FA.toInt(),
            previewAccent = 0xFF6FE3D4.toInt()
        ),
        Preset(
            id = "rose_quartz", category = Category.COLORFUL,
            theme = Settings.THEME_CUSTOM,
            accent = Settings.ACCENT_CUSTOM, customAccent = 0xFFC2185B.toInt(),
            customBackground = 0xFFFDF0F3.toInt(),
            customSurface = 0xFFFFFFFF.toInt(),
            customText = 0xFF3A1622.toInt(),
            previewBackground = 0xFFFDF0F3.toInt(),
            previewSurface = 0xFFFFFFFF.toInt(),
            previewText = 0xFF3A1622.toInt(),
            previewAccent = 0xFFC2185B.toInt()
        ),
        Preset(
            id = "citrus", category = Category.COLORFUL,
            theme = Settings.THEME_CUSTOM,
            accent = Settings.ACCENT_CUSTOM, customAccent = 0xFFD84315.toInt(),
            customBackground = 0xFFFFF8E1.toInt(),
            customSurface = 0xFFFFFFFF.toInt(),
            customText = 0xFF33270A.toInt(),
            fontScale = 1.05f,
            previewBackground = 0xFFFFF8E1.toInt(),
            previewSurface = 0xFFFFFFFF.toInt(),
            previewText = 0xFF33270A.toInt(),
            previewAccent = 0xFFD84315.toInt()
        )        ,
        // ---- 1.9.30 additions ------------------------------------
        Preset(
            id = "sky", category = Category.LIGHT,
            theme = Settings.THEME_CUSTOM,
            accent = Settings.ACCENT_CUSTOM, customAccent = 0xFF0277BD.toInt(),
            customBackground = 0xFFE8F4FC.toInt(),
            customSurface = 0xFFFFFFFF.toInt(),
            customText = 0xFF102A3A.toInt(),
            previewBackground = 0xFFE8F4FC.toInt(),
            previewSurface = 0xFFFFFFFF.toInt(),
            previewText = 0xFF102A3A.toInt(),
            previewAccent = 0xFF0277BD.toInt()
        ),
        Preset(
            id = "lavender", category = Category.LIGHT,
            theme = Settings.THEME_CUSTOM,
            accent = Settings.ACCENT_CUSTOM, customAccent = 0xFF6A4FB5.toInt(),
            customBackground = 0xFFF1ECFA.toInt(),
            customSurface = 0xFFFFFFFF.toInt(),
            customText = 0xFF2A2140.toInt(),
            previewBackground = 0xFFF1ECFA.toInt(),
            previewSurface = 0xFFFFFFFF.toInt(),
            previewText = 0xFF2A2140.toInt(),
            previewAccent = 0xFF6A4FB5.toInt()
        ),
        Preset(
            id = "peach", category = Category.LIGHT,
            theme = Settings.THEME_CUSTOM,
            accent = Settings.ACCENT_CUSTOM, customAccent = 0xFFC24E21.toInt(),
            customBackground = 0xFFFFF1E6.toInt(),
            customSurface = 0xFFFFFBF7.toInt(),
            customText = 0xFF3A2418.toInt(),
            previewBackground = 0xFFFFF1E6.toInt(),
            previewSurface = 0xFFFFFBF7.toInt(),
            previewText = 0xFF3A2418.toInt(),
            previewAccent = 0xFFC24E21.toInt()
        ),
        Preset(
            id = "cobalt", category = Category.DARK,
            theme = Settings.THEME_CUSTOM, accent = 10,
            customBackground = 0xFF0A1226.toInt(),
            customSurface = 0xFF121E3D.toInt(),
            customText = 0xFFE3EBFF.toInt(),
            previewBackground = 0xFF0A1226.toInt(),
            previewSurface = 0xFF121E3D.toInt(),
            previewText = 0xFFE3EBFF.toInt(),
            previewAccent = 0xFFA8B8FF.toInt()
        ),
        Preset(
            id = "emerald", category = Category.DARK,
            theme = Settings.THEME_CUSTOM,
            accent = Settings.ACCENT_CUSTOM, customAccent = 0xFF3ED598.toInt(),
            customBackground = 0xFF06231A.toInt(),
            customSurface = 0xFF0B3325.toInt(),
            customText = 0xFFE2F7EC.toInt(),
            previewBackground = 0xFF06231A.toInt(),
            previewSurface = 0xFF0B3325.toInt(),
            previewText = 0xFFE2F7EC.toInt(),
            previewAccent = 0xFF3ED598.toInt()
        ),
        Preset(
            id = "crimson_noir", category = Category.DARK,
            theme = Settings.THEME_CUSTOM,
            accent = Settings.ACCENT_CUSTOM, customAccent = 0xFFFF6B7A.toInt(),
            customBackground = 0xFF1A0A0E.toInt(),
            customSurface = 0xFF2A1118.toInt(),
            customText = 0xFFFBE8EC.toInt(),
            previewBackground = 0xFF1A0A0E.toInt(),
            previewSurface = 0xFF2A1118.toInt(),
            previewText = 0xFFFBE8EC.toInt(),
            previewAccent = 0xFFFF6B7A.toInt()
        ),
        Preset(
            id = "caramel", category = Category.COLORFUL,
            theme = Settings.THEME_CUSTOM,
            accent = Settings.ACCENT_CUSTOM, customAccent = 0xFFE8A34C.toInt(),
            customBackground = 0xFF241708.toInt(),
            customSurface = 0xFF35220E.toInt(),
            customText = 0xFFF9ECD8.toInt(),
            shadowColor = 0xFF4A2C10.toInt(),
            previewBackground = 0xFF241708.toInt(),
            previewSurface = 0xFF35220E.toInt(),
            previewText = 0xFFF9ECD8.toInt(),
            previewAccent = 0xFFE8A34C.toInt()
        ),
        Preset(
            id = "mono_paper", category = Category.LIGHT,
            theme = Settings.THEME_CUSTOM,
            accent = Settings.ACCENT_CUSTOM, customAccent = 0xFF111111.toInt(),
            customBackground = 0xFFFAFAF7.toInt(),
            customSurface = 0xFFFFFFFF.toInt(),
            customText = 0xFF111111.toInt(),
            previewBackground = 0xFFFAFAF7.toInt(),
            previewSurface = 0xFFFFFFFF.toInt(),
            previewText = 0xFF111111.toInt(),
            previewAccent = 0xFF111111.toInt()
        )
    )

    fun byId(id: String): Preset? = ALL.firstOrNull { it.id == id }

    fun byCategory(category: Category?): List<Preset> =
        if (category == null) ALL else ALL.filter { it.category == category }

    /** The preset as a saved-theme record (id "preset:<id>", never stored). */
    fun asSavedTheme(preset: Preset): SavedThemes.SavedTheme =
        SavedThemes.SavedTheme(
            id = preset.ref,
            name = preset.id,
            createdAt = 0L,
            updatedAt = 0L,
            theme = preset.theme,
            accent = preset.accent,
            customAccent = preset.customAccent,
            customBackground = preset.customBackground,
            customSurface = preset.customSurface,
            customText = preset.customText,
            textColor = preset.customText,
            shadowColor = preset.shadowColor,
            fontScale = ThemeEngine.clampFontScale(preset.fontScale),
            fontStyle = ThemeEngine.sanitizedFontStyle(preset.fontStyle)
        )

    /**
     * Apply globally as a starting point: only the global theme-owned
     * fields change. Per-section choices and every non-theme setting
     * are preserved (see class doc).
     */
    fun applyTo(preset: Preset, settings: Settings): Settings = settings.copy(
        theme = ThemeEngine.sanitizedTheme(preset.theme),
        accent = preset.accent,
        customAccent = preset.customAccent,
        customThemeBackground = preset.customBackground,
        customThemeSurface = preset.customSurface,
        customThemeText = preset.customText,
        customThemeShadow = preset.shadowColor,
        fontScale = ThemeEngine.clampFontScale(preset.fontScale),
        fontStyle = ThemeEngine.sanitizedFontStyle(preset.fontStyle)
    )

    /** Apply to one section only, via the existing section-apply path. */
    fun applyToSection(
        preset: Preset,
        sectionKey: String,
        settings: Settings
    ): Settings =
        SavedThemes.appliedToSection(asSavedTheme(preset), sectionKey, settings)

    /**
     * True when the global theme-owned fields already equal this
     * preset (the gallery's "current" checkmark). Section overrides
     * do not affect it: they layer over the global theme either way.
     */
    fun matches(preset: Preset, settings: Settings): Boolean =
        settings.theme == preset.theme &&
            settings.accent == preset.accent &&
            settings.customAccent == preset.customAccent &&
            settings.customThemeBackground == preset.customBackground &&
            settings.customThemeSurface == preset.customSurface &&
            settings.customThemeText == preset.customText &&
            settings.customThemeShadow == preset.shadowColor &&
            ThemeEngine.clampFontScale(settings.fontScale) ==
                ThemeEngine.clampFontScale(preset.fontScale) &&
            ThemeEngine.sanitizedFontStyle(settings.fontStyle) ==
                ThemeEngine.sanitizedFontStyle(preset.fontStyle)

    /** True when [sectionKey]'s override already equals this preset. */
    fun matchesSection(
        preset: Preset,
        sectionKey: String,
        settings: Settings
    ): Boolean {
        val applied = applyToSection(preset, sectionKey, settings)
        return applied.tabThemes[sectionKey] == settings.tabThemes[sectionKey] &&
            applied.sectionThemes[sectionKey] ==
                settings.sectionThemes[sectionKey]
    }

}
