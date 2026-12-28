package com.lephono.bisto.data

import android.content.Context
import com.lephono.bisto.core.SectionThemeOverride
import com.lephono.bisto.core.Settings
import com.lephono.bisto.core.ThemeEngine
import java.util.UUID

/**
 * Saved themes store (enhancement Batch 7 access point, spec §10.4;
 * the theme engine that creates/edits these is Batch 8, spec §11).
 *
 * A record captures everything the theme system can apply — base theme,
 * accent, custom-builder colours (incl. shadow), font scale/style and
 * per-section overrides (Batch 8). textColor mirrors customText for
 * readers of the Batch 7 format.
 *
 * Stored app-private as JSON in its own SharedPreferences file. The
 * codec is hand-rolled (flat records) so it stays pure and
 * unit-testable, like CallExtras. Export writes the same JSON shape
 * with a format marker, so a theme file can be re-imported later.
 */
object SavedThemes {

    data class SavedTheme(
        val id: String,
        val name: String,
        val createdAt: Long,
        val updatedAt: Long,
        val theme: String = Settings.THEME_DARK,
        val accent: Int = 0,
        val customAccent: Int = 0,
        val customBackground: Int = 0,
        val customSurface: Int = 0,
        val customText: Int = 0,
        /** Per-section theme overrides, tab key -> theme name. */
        val tabThemes: Map<String, String> = emptyMap(),
        val textColor: Int = 0,
        val shadowColor: Int = 0,
        val fontScale: Float = 1f,
        val fontStyle: String = "",
        /** Encoded per-section overrides (ThemeEngine codec); "" = none. */
        val sectionThemes: String = ""
    )

    private const val PREFS = "lephono_saved_themes"
    private const val KEY_THEMES = "themes"
    const val EXPORT_FORMAT = "lephono-theme"
    const val EXPORT_VERSION = 2

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun all(context: Context): List<SavedTheme> =
        sorted(decode(prefs(context).getString(KEY_THEMES, null)))

    fun upsert(context: Context, theme: SavedTheme): List<SavedTheme> {
        val next = upserted(decode(prefs(context).getString(KEY_THEMES, null)), theme)
        store(context, next)
        return sorted(next)
    }

    fun delete(context: Context, id: String): List<SavedTheme> {
        val next = decode(prefs(context).getString(KEY_THEMES, null))
            .filter { it.id != id }
        store(context, next)
        return sorted(next)
    }

    fun rename(context: Context, id: String, name: String): List<SavedTheme> {
        val clean = name.trim()
        if (clean.isEmpty()) return all(context)
        val next = decode(prefs(context).getString(KEY_THEMES, null)).map {
            if (it.id == id) {
                it.copy(name = clean, updatedAt = System.currentTimeMillis())
            } else {
                it
            }
        }
        store(context, next)
        return sorted(next)
    }

    /** Snapshot the live [settings] as a new saved theme (Batch 8 save button). */
    fun fromSettings(
        name: String,
        settings: Settings,
        now: Long = System.currentTimeMillis()
    ): SavedTheme = SavedTheme(
        id = UUID.randomUUID().toString(),
        name = name.trim(),
        createdAt = now,
        updatedAt = now,
        theme = settings.theme,
        accent = settings.accent,
        customAccent = settings.customAccent,
        customBackground = settings.customThemeBackground,
        customSurface = settings.customThemeSurface,
        customText = settings.customThemeText,
        tabThemes = settings.tabThemes.filterKeys { it in ThemeEngine.SECTIONS },
        textColor = settings.customThemeText,
        shadowColor = settings.customThemeShadow,
        fontScale = ThemeEngine.clampFontScale(settings.fontScale),
        fontStyle = ThemeEngine.sanitizedFontStyle(settings.fontStyle),
        sectionThemes = ThemeEngine.encodeSectionThemes(settings.sectionThemes)
    )

    /**
     * Settings with this theme applied. Only theme-owned fields change;
     * every other setting (language, SIM, lock, …) is preserved.
     */
    fun appliedTo(theme: SavedTheme, settings: Settings): Settings = settings.copy(
        theme = ThemeEngine.sanitizedTheme(theme.theme),
        accent = theme.accent,
        customAccent = theme.customAccent,
        customThemeBackground = theme.customBackground,
        customThemeSurface = theme.customSurface,
        // Batch 7 files may carry the text colour only in textColor.
        customThemeText = if (theme.customText != 0) theme.customText
            else theme.textColor,
        tabThemes = theme.tabThemes.filterKeys { it in ThemeEngine.SECTIONS },
        customThemeShadow = theme.shadowColor,
        fontScale = ThemeEngine.clampFontScale(theme.fontScale),
        fontStyle = ThemeEngine.sanitizedFontStyle(theme.fontStyle),
        sectionThemes = ThemeEngine.decodeSectionThemes(theme.sectionThemes)
    )

    /**
     * Snapshot one section's current effective theme as a saved theme
     * (per-section Theme Manager "Save current theme"). Resolved through
     * ThemeEngine so what is saved is what that section actually shows
     * — its preset, override colours, accent and font — not the global
     * values it may be inheriting. A section background/text override on
     * a preset is saved as a custom theme carrying those colours, or a
     * later apply would gate them out with the preset. The record joins
     * the same store as global saves and applies globally or to any
     * section.
     */
    fun fromSection(
        name: String,
        sectionKey: String,
        settings: Settings,
        now: Long = System.currentTimeMillis()
    ): SavedTheme {
        val r = ThemeEngine.resolve(settings, sectionKey)
        val custom = r.theme == Settings.THEME_CUSTOM ||
            r.background != 0 || r.text != 0
        return SavedTheme(
            id = UUID.randomUUID().toString(),
            name = name.trim(),
            createdAt = now,
            updatedAt = now,
            theme = if (custom) Settings.THEME_CUSTOM else r.theme,
            accent = r.accentIndex,
            customAccent = r.customAccent,
            customBackground = r.background,
            customSurface = r.surface,
            customText = r.text,
            textColor = r.text,
            shadowColor = r.shadow,
            fontScale = r.fontScale,
            fontStyle = r.fontStyle
        )
    }

    /**
     * Settings with this theme applied to [sectionKey] only: the
     * section's preset and override change, the global theme and every
     * other section are untouched. The override is what a global apply
     * would resolve for that section — its saved per-section override
     * field by field over the saved global colours/accent/font — so
     * applying here looks the same as applying in the global Theme
     * Manager, scoped to one section.
     */
    fun appliedToSection(
        theme: SavedTheme,
        sectionKey: String,
        settings: Settings
    ): Settings {
        if (sectionKey !in ThemeEngine.SECTIONS) return settings
        val preset = ThemeEngine.sanitizedTheme(
            theme.tabThemes[sectionKey] ?: theme.theme
        )
        val saved = ThemeEngine.decodeSectionThemes(theme.sectionThemes)[
            sectionKey
        ]
        val isCustom = preset == Settings.THEME_CUSTOM
        val savedText = if (theme.customText != 0) theme.customText
            else theme.textColor
        val override = SectionThemeOverride(
            background = saved?.background?.takeIf { it != 0 }
                ?: if (isCustom) theme.customBackground else 0,
            text = saved?.text?.takeIf { it != 0 }
                ?: if (isCustom) savedText else 0,
            accent = saved?.accent?.takeIf { it != 0 }
                ?: ThemeEngine.accentArgb(theme.accent, theme.customAccent),
            shadow = saved?.shadow?.takeIf { it != 0 }
                ?: theme.shadowColor,
            fontScale = saved?.fontScale?.takeIf { it != 0f }
                ?: ThemeEngine.clampFontScale(theme.fontScale),
            fontStyle = saved?.fontStyle?.takeIf { it.isNotEmpty() }
                ?: ThemeEngine.sanitizedFontStyle(theme.fontStyle)
        )
        return settings.copy(
            tabThemes = settings.tabThemes + (sectionKey to preset),
            sectionThemes = if (override.isEmpty) {
                settings.sectionThemes - sectionKey
            } else {
                settings.sectionThemes + (sectionKey to override)
            }
        )
    }

    /**
     * Validate an imported record before it joins the store: known theme
     * and font style, clamped scale, known section keys, non-blank name.
     * Returns the cleaned record, or null when it is not usable.
     */
    fun sanitized(theme: SavedTheme): SavedTheme? {
        if (theme.name.isBlank()) return null
        if (theme.theme !in Settings.THEMES) return null
        return theme.copy(
            name = theme.name.trim().take(80),
            tabThemes = theme.tabThemes
                .filterKeys { it in ThemeEngine.SECTIONS }
                .filterValues { it in Settings.THEMES },
            fontScale = ThemeEngine.clampFontScale(theme.fontScale),
            fontStyle = ThemeEngine.sanitizedFontStyle(theme.fontStyle),
            sectionThemes = ThemeEngine.encodeSectionThemes(
                ThemeEngine.decodeSectionThemes(theme.sectionThemes)
            )
        )
    }

    private fun store(context: Context, themes: List<SavedTheme>) {
        prefs(context).edit().putString(KEY_THEMES, encode(themes)).apply()
    }

    // ---- Pure logic (unit-tested) ----

    fun sorted(themes: List<SavedTheme>): List<SavedTheme> =
        themes.sortedWith(
            compareBy<SavedTheme> { it.name.lowercase() }
                .thenByDescending { it.updatedAt }
        )

    fun upserted(themes: List<SavedTheme>, theme: SavedTheme): List<SavedTheme> =
        if (themes.any { it.id == theme.id }) {
            themes.map { if (it.id == theme.id) theme else it }
        } else {
            themes + theme
        }

    /** Safe file name for export: "My Theme!" -> "lephono-theme-my-theme.json". */
    fun exportFileName(theme: SavedTheme): String {
        val slug = theme.name.lowercase()
            .replace(Regex("[^a-z0-9]+"), "-")
            .trim('-')
            .ifEmpty { "theme" }
        return "lephono-theme-$slug.json"
    }

    // ---- Codec (pure) ----

    fun encode(themes: List<SavedTheme>): String =
        themes.joinToString(prefix = "[", postfix = "]", separator = ",") { encodeOne(it) }

    fun exportJson(theme: SavedTheme): String = buildString {
        append("{\"format\":")
        appendJsonString(EXPORT_FORMAT)
        append(",\"version\":").append(EXPORT_VERSION)
        append(",\"theme\":").append(encodeOne(theme))
        append('}')
    }

    private fun encodeOne(t: SavedTheme): String = buildString {
        append('{')
        fun str(key: String, value: String) {
            appendJsonString(key); append(':'); appendJsonString(value); append(',')
        }
        fun num(key: String, value: Long) {
            appendJsonString(key); append(':'); append(value); append(',')
        }
        str("id", t.id)
        str("name", t.name)
        num("createdAt", t.createdAt)
        num("updatedAt", t.updatedAt)
        str("theme", t.theme)
        num("accent", t.accent.toLong())
        num("customAccent", t.customAccent.toLong())
        num("customBackground", t.customBackground.toLong())
        num("customSurface", t.customSurface.toLong())
        num("customText", t.customText.toLong())
        str(
            "tabThemes",
            t.tabThemes.entries.joinToString(";") { "${it.key}=${it.value}" }
        )
        num("textColor", t.textColor.toLong())
        num("shadowColor", t.shadowColor.toLong())
        appendJsonString("fontScale"); append(':'); append(t.fontScale); append(',')
        str("fontStyle", t.fontStyle)
        str("sectionThemes", t.sectionThemes)
        if (last() == ',') deleteCharAt(lastIndex)
        append('}')
    }

    fun decode(raw: String?): List<SavedTheme> {
        if (raw.isNullOrBlank()) return emptyList()
        return splitObjects(raw).mapNotNull { decodeOne(it) }
    }

    /** Parse one exported theme file, or null when it is not one of ours. */
    fun decodeExport(raw: String): SavedTheme? {
        if (!raw.contains(EXPORT_FORMAT)) return null
        // Accept Batch 7 (v1) and current (v2) files; refuse newer ones
        // rather than half-applying fields this build does not know.
        val version = longField(raw, "version")
        if (version < 1 || version > EXPORT_VERSION) return null
        val start = raw.indexOf("\"theme\"")
        if (start < 0) return null
        val brace = raw.indexOf('{', start)
        if (brace < 0) return null
        return decodeOne(raw.substring(brace))?.let { sanitized(it) }
    }

    private fun decodeOne(obj: String): SavedTheme? {
        val id = stringField(obj, "id") ?: return null
        if (id.isBlank()) return null
        val tabThemes = (stringField(obj, "tabThemes") ?: "")
            .split(';')
            .mapNotNull { pair ->
                val eq = pair.indexOf('=')
                if (eq <= 0) null
                else pair.substring(0, eq) to pair.substring(eq + 1)
            }
            .toMap()
        return SavedTheme(
            id = id,
            name = stringField(obj, "name") ?: "",
            createdAt = longField(obj, "createdAt"),
            updatedAt = longField(obj, "updatedAt"),
            theme = stringField(obj, "theme")?.takeIf { it.isNotBlank() }
                ?: Settings.THEME_DARK,
            accent = longField(obj, "accent").toInt(),
            customAccent = longField(obj, "customAccent").toInt(),
            customBackground = longField(obj, "customBackground").toInt(),
            customSurface = longField(obj, "customSurface").toInt(),
            customText = longField(obj, "customText").toInt(),
            tabThemes = tabThemes,
            textColor = longField(obj, "textColor").toInt(),
            shadowColor = longField(obj, "shadowColor").toInt(),
            fontScale = floatField(obj, "fontScale").takeIf { it > 0f } ?: 1f,
            fontStyle = stringField(obj, "fontStyle") ?: "",
            sectionThemes = stringField(obj, "sectionThemes") ?: ""
        )
    }

    /** Top-level {...} chunks of a JSON array, string/escape aware. */
    private fun splitObjects(raw: String): List<String> {
        val out = ArrayList<String>()
        var depth = 0
        var start = -1
        var inString = false
        var escaped = false
        for (i in raw.indices) {
            val c = raw[i]
            if (inString) {
                when {
                    escaped -> escaped = false
                    c == '\\' -> escaped = true
                    c == '"' -> inString = false
                }
                continue
            }
            when (c) {
                '"' -> inString = true
                '{' -> {
                    if (depth == 0) start = i
                    depth++
                }
                '}' -> {
                    depth--
                    if (depth == 0 && start >= 0) {
                        out.add(raw.substring(start, i + 1))
                        start = -1
                    }
                }
            }
        }
        return out
    }

    private fun stringField(obj: String, key: String): String? {
        val marker = "\"$key\""
        var at = obj.indexOf(marker)
        while (at >= 0) {
            var i = at + marker.length
            while (i < obj.length && (obj[i] == ' ' || obj[i] == ':')) i++
            if (i < obj.length && obj[i] == '"') {
                val sb = StringBuilder()
                i++
                while (i < obj.length) {
                    val c = obj[i]
                    when {
                        c == '\\' && i + 1 < obj.length -> {
                            when (val e = obj[i + 1]) {
                                'n' -> sb.append('\n')
                                'r' -> sb.append('\r')
                                't' -> sb.append('\t')
                                'u' -> {
                                    val hex = obj.substring(
                                        i + 2, minOf(i + 6, obj.length)
                                    )
                                    hex.toIntOrNull(16)?.let { sb.append(it.toChar()) }
                                    i += 4
                                }
                                else -> sb.append(e)
                            }
                            i += 2
                        }
                        c == '"' -> return sb.toString()
                        else -> {
                            sb.append(c)
                            i++
                        }
                    }
                }
                return sb.toString()
            }
            at = obj.indexOf(marker, at + 1)
        }
        return null
    }

    private fun longField(obj: String, key: String): Long =
        numberField(obj, key)?.toLongOrNull() ?: 0L

    private fun floatField(obj: String, key: String): Float =
        numberField(obj, key)?.toFloatOrNull() ?: 0f

    private fun numberField(obj: String, key: String): String? {
        val marker = "\"$key\""
        var at = obj.indexOf(marker)
        while (at >= 0) {
            var i = at + marker.length
            while (i < obj.length && (obj[i] == ' ' || obj[i] == ':')) i++
            if (i < obj.length && (obj[i].isDigit() || obj[i] == '-')) {
                var j = i
                while (j < obj.length &&
                    (obj[j].isDigit() || obj[j] == '-' || obj[j] == '.' ||
                        obj[j] == 'e' || obj[j] == 'E' || obj[j] == '+')
                ) {
                    j++
                }
                return obj.substring(i, j)
            }
            at = obj.indexOf(marker, at + 1)
        }
        return null
    }

    private fun StringBuilder.appendJsonString(value: String) {
        append('"')
        for (c in value) {
            when (c) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (c.code < 0x20) {
                    append(String.format("\\u%04x", c.code))
                } else {
                    append(c)
                }
            }
        }
        append('"')
    }
}
