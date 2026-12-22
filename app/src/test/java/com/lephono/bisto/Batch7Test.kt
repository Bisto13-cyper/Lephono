package com.lephono.bisto

import com.lephono.bisto.core.MemoryFormat
import com.lephono.bisto.core.Settings
import com.lephono.bisto.core.WipeCategory
import com.lephono.bisto.core.WipePlan
import com.lephono.bisto.core.WipeRemains
import com.lephono.bisto.data.SavedThemes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryFormatTest {

    @Test
    fun bytesFormatBinaryUnits() {
        assertEquals("0 B", MemoryFormat.bytes(0))
        assertEquals("0 B", MemoryFormat.bytes(-5))
        assertEquals("512 B", MemoryFormat.bytes(512))
        assertEquals("1 KB", MemoryFormat.bytes(1024))
        assertEquals("1.5 KB", MemoryFormat.bytes(1536))
        assertEquals("9.1 MB", MemoryFormat.bytes(9_540_000))
        assertEquals("2 GB", MemoryFormat.bytes(2L * 1024 * 1024 * 1024))
    }

    @Test
    fun durationClockFormats() {
        assertEquals("", MemoryFormat.durationClock(-1))
        assertEquals("0:00", MemoryFormat.durationClock(0))
        assertEquals("0:07", MemoryFormat.durationClock(7_400))
        assertEquals("12:34", MemoryFormat.durationClock(754_000))
        assertEquals("1:02:03", MemoryFormat.durationClock(3_723_000))
    }
}

class WipePlanTest {

    @Test
    fun clearCacheTouchesCacheOnly() {
        val plan = WipePlan.clearCache()
        assertEquals(listOf(WipeCategory.CACHE), plan)
        assertTrue(WipePlan.isCacheOnly(plan))
        assertFalse(WipePlan.isCacheOnly(WipePlan.clearAppData()))
    }

    @Test
    fun clearAppDataCoversEveryLocalCategory() {
        val plan = WipePlan.clearAppData()
        assertEquals(WipeCategory.entries.toSet(), plan.toSet())
        // The categories the warning dialog names explicitly.
        assertTrue(WipeCategory.NOTES in plan)
        assertTrue(WipeCategory.RECORDINGS in plan)
        assertTrue(WipeCategory.SAVED_THEMES in plan)
        assertTrue(WipeCategory.SETTINGS in plan)
        assertTrue(WipeCategory.APP_LOCK_PIN in plan)
    }

    @Test
    fun systemDataAlwaysRemains() {
        val remains = WipePlan.remainsAfterClearAppData()
        assertTrue(WipeRemains.SYSTEM_CONTACTS in remains)
        assertTrue(WipeRemains.SYSTEM_CALL_LOG_AND_SMS in remains)
        assertTrue(WipeRemains.EXPORTED_FILES in remains)
        assertTrue(WipeRemains.ROLES_AND_PERMISSIONS in remains)
    }
}

class SavedThemesTest {

    private fun theme(
        id: String = "t1",
        name: String = "My Theme!",
        updatedAt: Long = 100
    ) = SavedThemes.SavedTheme(
        id = id,
        name = name,
        createdAt = 50,
        updatedAt = updatedAt,
        theme = Settings.THEME_CUSTOM,
        accent = Settings.ACCENT_CUSTOM,
        customAccent = -16711936,
        customBackground = -16777216,
        customSurface = -123456,
        customText = -1,
        tabThemes = mapOf("notes" to Settings.THEME_LIGHT),
        textColor = -42,
        shadowColor = -43,
        fontScale = 1.25f,
        fontStyle = "serif"
    )

    @Test
    fun codecRoundTrips() {
        val themes = listOf(theme(), theme(id = "t2", name = "Quote \"and\" \\ slash\nline"))
        assertEquals(themes, SavedThemes.decode(SavedThemes.encode(themes)))
    }

    @Test
    fun decodeToleratesGarbage() {
        assertTrue(SavedThemes.decode(null).isEmpty())
        assertTrue(SavedThemes.decode("").isEmpty())
        assertTrue(SavedThemes.decode("not json").isEmpty())
        assertTrue(SavedThemes.decode("[{\"name\":\"no id\"}]").isEmpty())
    }

    @Test
    fun exportRoundTripsAndRejectsForeignFiles() {
        val original = theme()
        assertEquals(original, SavedThemes.decodeExport(SavedThemes.exportJson(original)))
        assertNull(SavedThemes.decodeExport("{\"theme\":{}}"))
        assertNull(SavedThemes.decodeExport("hello"))
    }

    @Test
    fun exportFileNameSlug() {
        assertEquals(
            "lephono-theme-my-theme.json",
            SavedThemes.exportFileName(theme())
        )
        assertEquals(
            "lephono-theme-theme.json",
            SavedThemes.exportFileName(theme(name = "!!!"))
        )
    }

    @Test
    fun appliedToOnlyChangesThemeFields() {
        val before = Settings(language = "ar", defaultSimSubId = 7)
        val after = SavedThemes.appliedTo(theme(), before)
        assertEquals(Settings.THEME_CUSTOM, after.theme)
        assertEquals(-16777216, after.customThemeBackground)
        assertEquals(mapOf("notes" to Settings.THEME_LIGHT), after.tabThemes)
        assertEquals("ar", after.language)
        assertEquals(7, after.defaultSimSubId)
    }

    @Test
    fun fromSettingsSnapshotsThemeFields() {
        val settings = Settings(
            theme = Settings.THEME_LIGHT,
            accent = 3,
            customThemeText = -99,
            tabThemes = mapOf("phone" to Settings.THEME_DARK)
        )
        val saved = SavedThemes.fromSettings(" Snap ", settings, now = 123)
        assertEquals("Snap", saved.name)
        assertEquals(123L, saved.createdAt)
        assertEquals(Settings.THEME_LIGHT, saved.theme)
        assertEquals(-99, saved.customText)
        assertEquals(settings.tabThemes, saved.tabThemes)
    }

    @Test
    fun sortedByNameThenRecency() {
        val sorted = SavedThemes.sorted(
            listOf(
                theme(id = "b", name = "beta", updatedAt = 1),
                theme(id = "a2", name = "Alpha", updatedAt = 2),
                theme(id = "a1", name = "alpha", updatedAt = 9)
            )
        )
        assertEquals(listOf("a1", "a2", "b"), sorted.map { it.id })
    }
}
