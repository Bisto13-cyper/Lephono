package com.lephono.bisto.core

/**
 * Theme resolution (enhancement Batch 8, spec §11). Pure, unit-tested.
 *
 * Precedence, highest first:
 *  1. Per-section override ([SectionThemeOverride] for the visible tab) —
 *     only the fields the owner actually set; unset fields fall through.
 *  2. Global custom theme (theme == custom builder colours, custom accent,
 *     shadow colour, font scale/style).
 *  3. The named preset (dark/amoled/darkblue/midnight/light) + accent preset.
 *
 * Font scale/style and shadow colour are global custom values that apply
 * on top of any preset (they are not gated on the Custom preset, or the
 * controls would look broken whenever a preset is active). Background /
 * surface / text builder colours stay gated on the Custom preset, as
 * before, because a preset is by definition its own palette; picking one
 * in the builder switches to Custom so the pick is visible immediately.
 */

/** Per-section overrides; 0 / 0f / "" = inherit from the global theme. */
data class SectionThemeOverride(
    val background: Int = 0,
    val text: Int = 0,
    val accent: Int = 0,
    val shadow: Int = 0,
    /** 0f = inherit; otherwise clamped by [ThemeEngine.clampFontScale]. */
    val fontScale: Float = 0f,
    /** "" = inherit; a [Settings.FONT_STYLES] value or "custom:<fontId>". */
    val fontStyle: String = ""
) {
    val isEmpty: Boolean
        get() = background == 0 && text == 0 && accent == 0 && shadow == 0 &&
            fontScale == 0f && fontStyle.isEmpty()
}

/** Everything ui/Theme.kt needs to render one screen's theme. */
data class ResolvedTheme(
    val theme: String,
    val accentIndex: Int,
    /** ARGB accent when [accentIndex] is custom or a section accent is set. */
    val customAccent: Int,
    /** ARGB builder colours; 0 = preset default for that slot. */
    val background: Int,
    val surface: Int,
    val text: Int,
    val shadow: Int,
    val fontScale: Float,
    val fontStyle: String
)

object ThemeEngine {

    const val FONT_SCALE_MIN = 0.85f
    const val FONT_SCALE_MAX = 1.30f

    /** Sections that can carry their own override (spec §11.2 + group views). */
    val SECTIONS = listOf(
        "contacts", "phone", "messages", "recent", "notes",
        "groups", "messages_groups"
    )

    /**
     * Accent preset ARGB by Settings.accent index (5 = ACCENT_CUSTOM
     * placeholder, never a preset). ui/Theme.kt Accents derives from
     * this table so section-theme application can turn a saved accent
     * preset into the ARGB a SectionThemeOverride carries.
     */
    val ACCENT_PRESET_ARGB = listOf(
        0xFF7CC4FF.toInt(), // 0 blue
        0xFF9BE7B0.toInt(), // 1 green
        0xFFFFC98B.toInt(), // 2 amber
        0xFFC9B6FF.toInt(), // 3 violet
        0xFFFF9BA8.toInt(), // 4 rose
        0xFF7CC4FF.toInt(), // 5 = ACCENT_CUSTOM placeholder
        0xFF6FE3D4.toInt(), // 6 teal
        0xFFFFD76F.toInt(), // 7 gold
        0xFF8FE388.toInt(), // 8 lime
        0xFFFFAB7A.toInt(), // 9 coral
        0xFFA8B8FF.toInt()  // 10 periwinkle
    )

    /** ARGB for an accent choice; 0 = inherit (custom with none picked). */
    fun accentArgb(accentIndex: Int, customAccent: Int): Int = when {
        accentIndex == Settings.ACCENT_CUSTOM -> customAccent
        else -> ACCENT_PRESET_ARGB.getOrElse(accentIndex) {
            ACCENT_PRESET_ARGB[0]
        }
    }

    fun clampFontScale(scale: Float): Float =
        if (scale.isNaN() || scale <= 0f) 1f
        else scale.coerceIn(FONT_SCALE_MIN, FONT_SCALE_MAX)

    fun sanitizedFontStyle(style: String?): String =
        // 1.9.28 item 34: an imported font is a "custom:<fontId>"
        // style (core/CustomFont.kt); it is a real font choice, not
        // an unknown value to reset to default.
        if (style in Settings.FONT_STYLES ||
            CustomFontCore.isCustomStyle(style)
        ) {
            style!!
        } else {
            Settings.FONT_DEFAULT
        }

    fun sanitizedTheme(theme: String?): String =
        if (theme in Settings.THEMES) theme!! else Settings.THEME_DARK

    /**
     * Resolve the theme for [tabKey] (null = global / Settings itself).
     * A section preset in [Settings.tabThemes] replaces the global preset
     * name; section colour/font overrides then win field by field.
     */
    fun resolve(settings: Settings, tabKey: String?): ResolvedTheme {
        val sectionTheme = tabKey?.let { settings.tabThemes[it] }
        val theme = sanitizedTheme(sectionTheme ?: settings.theme)
        val isCustom = theme == Settings.THEME_CUSTOM
        val o = tabKey?.let { settings.sectionThemes[it] }

        // Accent: section accent > global custom accent > accent preset.
        val accentIndex: Int
        val customAccent: Int
        when {
            o != null && o.accent != 0 -> {
                accentIndex = Settings.ACCENT_CUSTOM
                customAccent = o.accent
            }
            else -> {
                accentIndex = settings.accent
                customAccent = settings.customAccent
            }
        }

        return ResolvedTheme(
            theme = theme,
            accentIndex = accentIndex,
            customAccent = customAccent,
            background = when {
                o != null && o.background != 0 -> o.background
                isCustom -> settings.customThemeBackground
                else -> 0
            },
            surface = if (isCustom) settings.customThemeSurface else 0,
            text = when {
                o != null && o.text != 0 -> o.text
                isCustom -> settings.customThemeText
                else -> 0
            },
            shadow = when {
                o != null && o.shadow != 0 -> o.shadow
                else -> settings.customThemeShadow
            },
            fontScale = clampFontScale(
                if (o != null && o.fontScale != 0f) o.fontScale
                else settings.fontScale
            ),
            fontStyle = sanitizedFontStyle(
                if (o != null && o.fontStyle.isNotEmpty()) o.fontStyle
                else settings.fontStyle
            )
        )
    }

    // ---- Section override codec (prefs / backup / theme files) ----
    // "tab=bg,text,accent,shadow,scale,style" entries joined by ';'.
    // Keys and style names are ours and never contain '=' ';' or ','.

    fun encodeSectionThemes(map: Map<String, SectionThemeOverride>): String =
        map.entries
            .filter { it.key in SECTIONS && !it.value.isEmpty }
            .joinToString(";") { (tab, o) ->
                "$tab=${o.background},${o.text},${o.accent},${o.shadow}," +
                    "${o.fontScale},${o.fontStyle}"
            }

    fun decodeSectionThemes(raw: String?): Map<String, SectionThemeOverride> {
        if (raw.isNullOrBlank()) return emptyMap()
        val out = LinkedHashMap<String, SectionThemeOverride>()
        for (entry in raw.split(';')) {
            val eq = entry.indexOf('=')
            if (eq <= 0) continue
            val tab = entry.substring(0, eq)
            if (tab !in SECTIONS) continue
            val parts = entry.substring(eq + 1).split(',')
            fun intAt(i: Int) = parts.getOrNull(i)?.toIntOrNull() ?: 0
            val scale = parts.getOrNull(4)?.toFloatOrNull() ?: 0f
            val style = parts.getOrNull(5)?.takeIf {
                it in Settings.FONT_STYLES || CustomFontCore.isCustomStyle(it)
            } ?: ""
            val o = SectionThemeOverride(
                background = intAt(0),
                text = intAt(1),
                accent = intAt(2),
                shadow = intAt(3),
                fontScale = if (scale == 0f) 0f else clampFontScale(scale),
                fontStyle = style
            )
            if (!o.isEmpty) out[tab] = o
        }
        return out
    }
}
