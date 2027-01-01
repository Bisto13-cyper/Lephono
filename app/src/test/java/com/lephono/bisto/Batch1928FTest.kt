package com.lephono.bisto

import com.lephono.bisto.core.AppIconVariants
import com.lephono.bisto.core.AutoTheme
import com.lephono.bisto.core.CustomFontCore
import com.lephono.bisto.core.EventsWidgetCore
import com.lephono.bisto.core.SectionThemeOverride
import com.lephono.bisto.core.Settings
import com.lephono.bisto.core.ThemeEngine
import com.lephono.bisto.core.UpcomingEvents
import com.lephono.bisto.data.ThemePresets
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.9.28 items 31/32/34/36/43 pure logic: preset gallery, auto
 * theme schedule, custom-font rules, icon variant catalogue and
 * events-widget row selection. Android-bound parts (PackageManager
 * switching, typeface loading, RemoteViews) are device-tested.
 */
class Batch1928FTest {

    // ---- #31 Theme Preset Gallery -----------------------------------

    @Test
    fun presetsCoverAllCategoriesWithUniqueIds() {
        assertTrue(ThemePresets.ALL.size >= 8)
        assertEquals(
            ThemePresets.ALL.size,
            ThemePresets.ALL.map { it.id }.distinct().size
        )
        for (category in ThemePresets.Category.values()) {
            assertTrue(
                "category $category has presets",
                ThemePresets.byCategory(category).size >= 3
            )
        }
        for (preset in ThemePresets.ALL) {
            assertTrue(preset.theme in Settings.THEMES)
            assertTrue(
                preset.accent == Settings.ACCENT_CUSTOM ||
                    preset.accent in Settings.ACCENT_PRESET_INDICES
            )
            if (preset.accent == Settings.ACCENT_CUSTOM) {
                assertTrue(preset.customAccent != 0)
            }
            assertTrue(preset.fontStyle in Settings.FONT_STYLES)
            // Preview palette is fully opaque, so cards never render
            // transparent by accident.
            for (argb in listOf(
                preset.previewBackground, preset.previewSurface,
                preset.previewText, preset.previewAccent
            )) {
                assertEquals(0xFF, argb ushr 24)
            }
        }
    }

    @Test
    fun presetApplyIsStartingPointAndPreservesSections() {
        val before = Settings(
            theme = Settings.THEME_DARK,
            language = Settings.LANG_AR,
            tabThemes = mapOf("phone" to Settings.THEME_LIGHT),
            sectionThemes = mapOf(
                "notes" to SectionThemeOverride(accent = 0xFF112233.toInt())
            )
        )
        val preset = ThemePresets.byId("sunset")!!
        val after = ThemePresets.applyTo(preset, before)
        assertEquals(Settings.THEME_CUSTOM, after.theme)
        assertEquals(preset.customBackground, after.customThemeBackground)
        assertEquals(preset.customSurface, after.customThemeSurface)
        assertEquals(preset.customText, after.customThemeText)
        // Starting point: section choices and non-theme settings stay.
        assertEquals(before.tabThemes, after.tabThemes)
        assertEquals(before.sectionThemes, after.sectionThemes)
        assertEquals(Settings.LANG_AR, after.language)
        assertTrue(ThemePresets.matches(preset, after))
        assertFalse(ThemePresets.matches(preset, before))
    }

    @Test
    fun presetApplyToSectionOnlyTouchesThatSection() {
        val before = Settings(theme = Settings.THEME_DARK)
        val preset = ThemePresets.byId("paper")!!
        val after = ThemePresets.applyToSection(preset, "messages", before)
        assertEquals(Settings.THEME_DARK, after.theme)
        assertEquals(
            Settings.THEME_LIGHT, after.tabThemes["messages"]
        )
        assertTrue(ThemePresets.matchesSection(preset, "messages", after))
        assertFalse(ThemePresets.matchesSection(preset, "phone", after))
        // Unknown section is a no-op, like saved-theme section apply.
        assertEquals(
            before,
            ThemePresets.applyToSection(preset, "nope", before)
        )
    }

    // ---- #32 Auto Theme by Time --------------------------------------

    private fun autoConfig() = AutoTheme.Config(
        enabled = true,
        dayRef = "preset:paper",
        nightRef = "saved:abc-123",
        dayStartMinute = 7 * 60,
        nightStartMinute = 19 * 60
    )

    @Test
    fun autoThemeSlotFollowsDeviceClockBoundaries() {
        val config = autoConfig()
        assertEquals(AutoTheme.Slot.NIGHT, AutoTheme.slotAt(config, 0))
        assertEquals(
            AutoTheme.Slot.NIGHT, AutoTheme.slotAt(config, 7 * 60 - 1)
        )
        assertEquals(AutoTheme.Slot.DAY, AutoTheme.slotAt(config, 7 * 60))
        assertEquals(
            AutoTheme.Slot.DAY, AutoTheme.slotAt(config, 19 * 60 - 1)
        )
        assertEquals(
            AutoTheme.Slot.NIGHT, AutoTheme.slotAt(config, 19 * 60)
        )
        assertEquals(
            AutoTheme.Slot.NIGHT, AutoTheme.slotAt(config, 23 * 60 + 59)
        )
        // Disabled or incomplete config never switches.
        assertNull(AutoTheme.slotAt(config.copy(enabled = false), 600))
        assertNull(AutoTheme.slotAt(config.copy(dayRef = ""), 600))
        assertNull(
            AutoTheme.slotAt(
                config.copy(nightStartMinute = config.dayStartMinute), 600
            )
        )
    }

    @Test
    fun autoThemeSlotHandlesReversedStartTimes() {
        val config = autoConfig().copy(
            dayStartMinute = 19 * 60, nightStartMinute = 7 * 60
        )
        assertEquals(AutoTheme.Slot.DAY, AutoTheme.slotAt(config, 20 * 60))
        assertEquals(AutoTheme.Slot.DAY, AutoTheme.slotAt(config, 3 * 60))
        assertEquals(AutoTheme.Slot.NIGHT, AutoTheme.slotAt(config, 12 * 60))
    }

    @Test
    fun autoThemePeriodKeyPreventsStompingManualChange() {
        val config = autoConfig()
        val day = LocalDate.of(2027, 1, 1).toEpochDay()
        // First check in the day period: due.
        assertEquals(
            AutoTheme.Slot.DAY, AutoTheme.dueSlot(config, day, 8 * 60)
        )
        val applied = config.copy(
            lastPeriodKey = AutoTheme.periodKey(config, day, 8 * 60)!!
        )
        // Later resumes in the same period: not due, so a manual
        // theme change survives.
        assertNull(AutoTheme.dueSlot(applied, day, 9 * 60))
        assertNull(AutoTheme.dueSlot(applied, day, 18 * 60 + 59))
        // Night boundary: due again.
        assertEquals(
            AutoTheme.Slot.NIGHT, AutoTheme.dueSlot(applied, day, 19 * 60)
        )
        // Small hours belong to last evening's night period.
        val nightApplied = config.copy(
            lastPeriodKey = AutoTheme.periodKey(config, day, 20 * 60)!!
        )
        assertNull(AutoTheme.dueSlot(nightApplied, day + 1, 2 * 60))
        assertEquals(
            AutoTheme.Slot.DAY,
            AutoTheme.dueSlot(nightApplied, day + 1, 7 * 60)
        )
        // Changing the chosen theme re-triggers inside the period.
        val changed = applied.copy(dayRef = "preset:mint")
        assertEquals(
            AutoTheme.Slot.DAY, AutoTheme.dueSlot(changed, day, 9 * 60)
        )
        // Changing a start time re-triggers too.
        val retimed = applied.copy(dayStartMinute = 6 * 60)
        assertEquals(
            AutoTheme.Slot.DAY, AutoTheme.dueSlot(retimed, day, 9 * 60)
        )
    }

    @Test
    fun autoThemeNextSwitchAndCodec() {
        val config = autoConfig()
        assertEquals(
            60 to AutoTheme.Slot.NIGHT,
            AutoTheme.nextSwitch(config, 18 * 60)
        )
        assertEquals(
            12 * 60 to AutoTheme.Slot.DAY,
            AutoTheme.nextSwitch(config, 19 * 60)
        )
        val roundTrip = AutoTheme.decode(AutoTheme.encode(config))
        assertEquals(config, roundTrip)
        assertEquals(AutoTheme.Config(), AutoTheme.decode(null))
        assertEquals(AutoTheme.Config(), AutoTheme.decode("garbage"))
        // A bad reference reads as not chosen, not as a crash.
        val bad = AutoTheme.decode("v1|1|bogus|preset:paper|420|1140|")
        assertEquals("", bad.dayRef)
        assertEquals("preset:paper", bad.nightRef)
        assertFalse(bad.isValid)
    }

    // ---- #34 Custom Font Import ---------------------------------------

    @Test
    fun customFontMagicBytesDecideFormat() {
        assertEquals(
            CustomFontCore.Format.TTF,
            CustomFontCore.detectFormat(
                byteArrayOf(0x00, 0x01, 0x00, 0x00)
            )
        )
        assertEquals(
            CustomFontCore.Format.TTF,
            CustomFontCore.detectFormat("true".toByteArray())
        )
        assertEquals(
            CustomFontCore.Format.OTF,
            CustomFontCore.detectFormat("OTTO".toByteArray())
        )
        assertEquals(
            CustomFontCore.Format.TTC,
            CustomFontCore.detectFormat("ttcf".toByteArray())
        )
        // Renamed text / web fonts are not loadable fonts.
        assertNull(CustomFontCore.detectFormat("hello".toByteArray()))
        assertNull(CustomFontCore.detectFormat("wOFF".toByteArray()))
        assertTrue(CustomFontCore.isWoff("wOFF".toByteArray()))
        assertTrue(CustomFontCore.isWoff("wOF2".toByteArray()))
        assertFalse(CustomFontCore.isWoff("OTTO".toByteArray()))
        assertNull(CustomFontCore.detectFormat(byteArrayOf(0x00, 0x01)))
    }

    @Test
    fun customFontStyleValueSurvivesThemeEngine() {
        val style = CustomFontCore.styleValue("abc-123")
        assertEquals("custom:abc-123", style)
        assertEquals("abc-123", CustomFontCore.fontIdFromStyle(style))
        assertTrue(CustomFontCore.isCustomStyle(style))
        assertNull(CustomFontCore.fontIdFromStyle(Settings.FONT_SERIF))
        assertNull(CustomFontCore.fontIdFromStyle("custom:bad id!"))
        assertNull(CustomFontCore.fontIdFromStyle("custom:"))
        // The existing sanitizer keeps it instead of resetting.
        assertEquals(style, ThemeEngine.sanitizedFontStyle(style))
        assertEquals(
            Settings.FONT_DEFAULT,
            ThemeEngine.sanitizedFontStyle("custom:bad id!")
        )
        // Per-section override codec round-trips it.
        val sections = mapOf(
            "notes" to SectionThemeOverride(fontStyle = style)
        )
        assertEquals(
            sections,
            ThemeEngine.decodeSectionThemes(
                ThemeEngine.encodeSectionThemes(sections)
            )
        )
    }

    @Test
    fun customFontNameAndMetadataCodec() {
        assertEquals(
            "My Font",
            CustomFontCore.sanitizeDisplayName("/sdcard/Fonts/My Font.ttf")
        )
        assertEquals(
            "Cairo",
            CustomFontCore.sanitizeDisplayName("Cairo.OTF")
        )
        assertEquals("", CustomFontCore.sanitizeDisplayName(null))
        assertEquals("", CustomFontCore.sanitizeDisplayName(".ttf"))

        val metas = listOf(
            CustomFontCore.FontMeta(
                "id-1", "My Font", "id-1.ttf", 12345L, 99L
            ),
            CustomFontCore.FontMeta(
                "id-2", "Other", "id-2.otf", 678L, 100L
            )
        )
        assertEquals(
            metas,
            CustomFontCore.decodeMetas(CustomFontCore.encodeMetas(metas))
        )
        // A stored path escaping the fonts folder is refused.
        assertTrue(
            CustomFontCore.decodeMetas(
                "id-3\tEvil\t../evil.ttf\t10\t1"
            ).isEmpty()
        )
        assertTrue(CustomFontCore.decodeMetas(null).isEmpty())
        assertTrue(CustomFontCore.decodeMetas("garbage").isEmpty())
    }

    // ---- #36 App Icon Variants ----------------------------------------

    @Test
    fun iconVariantsAreUniqueAndComponentsUseManifestPackage() {
        assertTrue(AppIconVariants.ALL.size >= 4)
        assertEquals(
            AppIconVariants.ALL.size,
            AppIconVariants.ALL.map { it.id }.distinct().size
        )
        assertEquals(
            AppIconVariants.ALL.size,
            AppIconVariants.ALL.map { it.aliasSuffix }.distinct().size
        )
        val ocean = AppIconVariants.byId("ocean")!!
        // Regression (1.9.29): alias class names live under the
        // manifest namespace, NOT the debug applicationId.
        assertEquals(
            "com.lephono.bisto.MainActivityAliasOcean",
            AppIconVariants.componentClassName(ocean)
        )
        assertTrue(
            AppIconVariants.ALL.none {
                AppIconVariants.componentClassName(it).contains(".debug.")
            }
        )
        assertNull(AppIconVariants.byId("nope"))
        assertNotNull(AppIconVariants.byId(AppIconVariants.DEFAULT_ID))
    }

    @Test
    fun iconCurrentPickFollowsComponentStates() {
        val d = AppIconVariants.STATE_DEFAULT
        val e = AppIconVariants.STATE_ENABLED
        val x = AppIconVariants.STATE_DISABLED
        // Fresh install: manifest defaults, default alias is entry.
        assertEquals(
            "default",
            AppIconVariants.currentId(
                AppIconVariants.ALL.associate { it.id to d }
            )
        )
        // After a switch exactly one alias is enabled.
        assertEquals(
            "ocean",
            AppIconVariants.currentId(
                mapOf("default" to x, "ocean" to e, "grape" to x)
            )
        )
        // Switching back to default is just another enabled alias.
        assertEquals(
            "default",
            AppIconVariants.currentId(
                mapOf("default" to e, "ocean" to x)
            )
        )
        assertEquals("default", AppIconVariants.currentId(emptyMap()))
    }

    // ---- #43 Events & Reminders Widget --------------------------------

    private fun event(
        id: String,
        kind: UpcomingEvents.Kind,
        daysUntil: Long,
        sortMillis: Long
    ) = UpcomingEvents.Event(
        id = id,
        kind = kind,
        title = id,
        subtitle = "",
        date = LocalDate.of(2027, 1, 1).plusDays(daysUntil),
        sortMillis = sortMillis,
        triggerAt = if (kind == UpcomingEvents.Kind.BIRTHDAY) {
            null
        } else {
            sortMillis
        },
        daysUntil = daysUntil,
        turningAge = null,
        contactId = null,
        lookupKey = "",
        number = "",
        photoUri = null,
        initials = "#"
    )

    @Test
    fun widgetRowsPutTodayRemindersFirstAndCap() {
        val events = listOf(
            event("birthday-today", UpcomingEvents.Kind.BIRTHDAY, 0, 900),
            event("reminder-in-3d", UpcomingEvents.Kind.REMINDER, 3, 3000),
            event("reminder-today-late", UpcomingEvents.Kind.REMINDER, 0, 1500),
            event("call-overdue", UpcomingEvents.Kind.CALL_REMINDER, -1, 100),
            event("reminder-today-early", UpcomingEvents.Kind.REMINDER, 0, 800),
            event("birthday-in-2d", UpcomingEvents.Kind.BIRTHDAY, 2, 2000),
            event("reminder-in-7d", UpcomingEvents.Kind.REMINDER, 7, 7000)
        )
        val rows = EventsWidgetCore.selectRows(events)
        assertEquals(EventsWidgetCore.MAX_ROWS, rows.size)
        assertEquals(
            listOf(
                "call-overdue",
                "reminder-today-early",
                "reminder-today-late",
                "birthday-today",
                "reminder-in-3d"
            ),
            rows.map { it.id }
        )
        assertTrue(EventsWidgetCore.selectRows(events, 0).isEmpty())
        assertTrue(EventsWidgetCore.selectRows(emptyList()).isEmpty())
        // Duplicates by id collapse.
        val dup = events + events.first()
        assertEquals(
            rows.map { it.id },
            EventsWidgetCore.selectRows(dup).map { it.id }
        )
    }

    @Test
    fun widgetWhenLabels() {
        assertEquals(
            EventsWidgetCore.When.OVERDUE, EventsWidgetCore.whenLabel(-2)
        )
        assertEquals(
            EventsWidgetCore.When.TODAY, EventsWidgetCore.whenLabel(0)
        )
        assertEquals(
            EventsWidgetCore.When.TOMORROW, EventsWidgetCore.whenLabel(1)
        )
        assertEquals(
            EventsWidgetCore.When.IN_DAYS, EventsWidgetCore.whenLabel(7)
        )
    }
}
