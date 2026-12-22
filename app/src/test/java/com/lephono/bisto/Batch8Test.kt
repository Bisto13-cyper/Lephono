package com.lephono.bisto

import com.lephono.bisto.core.SectionThemeOverride
import com.lephono.bisto.core.Settings
import com.lephono.bisto.core.ThemeEngine
import com.lephono.bisto.data.SavedThemes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeEngineTest {

    private val globalCustom = Settings(
        theme = Settings.THEME_CUSTOM,
        accent = Settings.ACCENT_CUSTOM,
        customAccent = 0xFF112233.toInt(),
        customThemeBackground = 0xFF101010.toInt(),
        customThemeSurface = 0xFF202020.toInt(),
        customThemeText = 0xFFEEEEEE.toInt(),
        customThemeShadow = 0xFF334455.toInt(),
        fontScale = 1.1f,
        fontStyle = Settings.FONT_SERIF
    )

    @Test
    fun presetAloneResolvesToPresetSlots() {
        val r = ThemeEngine.resolve(Settings(theme = Settings.THEME_LIGHT), "phone")
        assertEquals(Settings.THEME_LIGHT, r.theme)
        assertEquals(0, r.background)
        assertEquals(0, r.text)
        assertEquals(1f, r.fontScale, 0.001f)
        assertEquals(Settings.FONT_DEFAULT, r.fontStyle)
    }

    @Test
    fun globalCustomBeatsPreset() {
        val r = ThemeEngine.resolve(globalCustom, "contacts")
        assertEquals(Settings.THEME_CUSTOM, r.theme)
        assertEquals(0xFF101010.toInt(), r.background)
        assertEquals(0xFF202020.toInt(), r.surface)
        assertEquals(0xFFEEEEEE.toInt(), r.text)
        assertEquals(0xFF334455.toInt(), r.shadow)
        assertEquals(0xFF112233.toInt(), r.customAccent)
        assertEquals(1.1f, r.fontScale, 0.001f)
        assertEquals(Settings.FONT_SERIF, r.fontStyle)
    }

    @Test
    fun sectionOverrideBeatsGlobalFieldByField() {
        val settings = globalCustom.copy(
            sectionThemes = mapOf(
                "notes" to SectionThemeOverride(
                    background = 0xFF001122.toInt(),
                    fontScale = 1.25f
                )
            )
        )
        val notes = ThemeEngine.resolve(settings, "notes")
        assertEquals(0xFF001122.toInt(), notes.background)
        assertEquals(1.25f, notes.fontScale, 0.001f)
        // Unset fields still come from the global custom theme.
        assertEquals(0xFFEEEEEE.toInt(), notes.text)
        assertEquals(0xFF334455.toInt(), notes.shadow)
        assertEquals(Settings.FONT_SERIF, notes.fontStyle)
        // Other sections are untouched.
        val phone = ThemeEngine.resolve(settings, "phone")
        assertEquals(0xFF101010.toInt(), phone.background)
        assertEquals(1.1f, phone.fontScale, 0.001f)
    }

    @Test
    fun sectionPresetAndAccentOverrideWin() {
        val settings = Settings(
            theme = Settings.THEME_DARK,
            accent = 0,
            tabThemes = mapOf("messages" to Settings.THEME_LIGHT),
            sectionThemes = mapOf(
                "messages" to SectionThemeOverride(accent = 0xFFAA0000.toInt())
            )
        )
        val r = ThemeEngine.resolve(settings, "messages")
        assertEquals(Settings.THEME_LIGHT, r.theme)
        assertEquals(Settings.ACCENT_CUSTOM, r.accentIndex)
        assertEquals(0xFFAA0000.toInt(), r.customAccent)
    }

    @Test
    fun fontAndShadowApplyOnPresetsToo() {
        // Controls must not be dead while a preset is active.
        val settings = Settings(
            theme = Settings.THEME_DARK,
            customThemeShadow = 0xFF445566.toInt(),
            fontScale = 0.9f,
            fontStyle = Settings.FONT_MONO,
            customThemeBackground = 0xFF101010.toInt()
        )
        val r = ThemeEngine.resolve(settings, null)
        assertEquals(0xFF445566.toInt(), r.shadow)
        assertEquals(0.9f, r.fontScale, 0.001f)
        assertEquals(Settings.FONT_MONO, r.fontStyle)
        // Builder palette stays gated on the Custom preset.
        assertEquals(0, r.background)
    }

    @Test
    fun fontScaleClamps() {
        assertEquals(ThemeEngine.FONT_SCALE_MIN, ThemeEngine.clampFontScale(0.5f), 0.001f)
        assertEquals(ThemeEngine.FONT_SCALE_MAX, ThemeEngine.clampFontScale(2f), 0.001f)
        assertEquals(1f, ThemeEngine.clampFontScale(0f), 0.001f)
        assertEquals(1f, ThemeEngine.clampFontScale(Float.NaN), 0.001f)
        assertEquals(1.15f, ThemeEngine.clampFontScale(1.15f), 0.001f)
    }

    @Test
    fun sectionCodecRoundTripsAndDropsJunk() {
        val map = mapOf(
            "notes" to SectionThemeOverride(
                background = -16777216, text = -1, fontScale = 1.2f,
                fontStyle = Settings.FONT_CURSIVE
            ),
            "phone" to SectionThemeOverride(shadow = 0xFF010203.toInt())
        )
        val decoded = ThemeEngine.decodeSectionThemes(
            ThemeEngine.encodeSectionThemes(map)
        )
        assertEquals(map, decoded)
        assertTrue(ThemeEngine.decodeSectionThemes("bogus=1,2,3,4,1.0,serif").isEmpty())
        assertTrue(ThemeEngine.decodeSectionThemes(null).isEmpty())
        // Unknown font style is dropped, known colours survive.
        val cleaned = ThemeEngine.decodeSectionThemes("notes=5,0,0,0,9.9,wingdings")
        assertEquals(5, cleaned["notes"]?.background)
        assertEquals("", cleaned["notes"]?.fontStyle)
        assertEquals(
            ThemeEngine.FONT_SCALE_MAX, cleaned["notes"]?.fontScale ?: 0f, 0.001f
        )
    }
}

class SavedThemeBatch8Test {

    @Test
    fun snapshotRoundTripsNewFields() {
        val settings = Settings(
            theme = Settings.THEME_CUSTOM,
            accent = Settings.ACCENT_CUSTOM,
            customAccent = 0xFF112233.toInt(),
            customThemeBackground = 0xFF101010.toInt(),
            customThemeSurface = 0xFF202020.toInt(),
            customThemeText = 0xFFEEEEEE.toInt(),
            customThemeShadow = 0xFF334455.toInt(),
            fontScale = 1.2f,
            fontStyle = Settings.FONT_SERIF,
            tabThemes = mapOf("notes" to Settings.THEME_LIGHT),
            sectionThemes = mapOf(
                "phone" to SectionThemeOverride(background = 0xFF001122.toInt())
            )
        )
        val saved = SavedThemes.fromSettings("Mine", settings, now = 42L)
        val restored = SavedThemes.appliedTo(saved, Settings())
        assertEquals(settings.theme, restored.theme)
        assertEquals(settings.customThemeShadow, restored.customThemeShadow)
        assertEquals(1.2f, restored.fontScale, 0.001f)
        assertEquals(Settings.FONT_SERIF, restored.fontStyle)
        assertEquals(settings.tabThemes, restored.tabThemes)
        assertEquals(settings.sectionThemes, restored.sectionThemes)

        // Export -> import keeps the new fields too.
        val imported = SavedThemes.decodeExport(SavedThemes.exportJson(saved))
        assertNotNull(imported)
        assertEquals(saved.shadowColor, imported?.shadowColor)
        assertEquals(saved.sectionThemes, imported?.sectionThemes)
        assertEquals(saved.fontStyle, imported?.fontStyle)
    }

    @Test
    fun importValidationRejectsForeignAndNewerFiles() {
        assertNull(SavedThemes.decodeExport("""{"format":"other","version":1}"""))
        val saved = SavedThemes.fromSettings("Mine", Settings(), now = 1L)
        val newer = SavedThemes.exportJson(saved)
            .replace("\"version\":2", "\"version\":99")
        assertNull(SavedThemes.decodeExport(newer))
        // Batch 7 v1 files still import.
        val v1 = SavedThemes.exportJson(saved)
            .replace("\"version\":2", "\"version\":1")
        assertNotNull(SavedThemes.decodeExport(v1))
        // Unknown base theme is refused, not half-applied.
        assertNull(
            SavedThemes.sanitized(saved.copy(theme = "neon"))
        )
        assertNull(SavedThemes.sanitized(saved.copy(name = "  ")))
    }
}
