package com.lephono.bisto

import com.lephono.bisto.core.AutoTheme
import com.lephono.bisto.core.Settings
import com.lephono.bisto.core.ThemeAutomation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.9.30: Manual/Gallery/Automation model, overlap refusal. */
class ThemeAutomationTest {

    private fun slot(
        id: String, start: Int, end: Int,
        source: ThemeAutomation.Source = ThemeAutomation.Source.DEFAULT,
        ref: String = ""
    ) = ThemeAutomation.Slot(id, start, end, source, ref)

    private fun config(vararg slots: ThemeAutomation.Slot) =
        ThemeAutomation.Config(
            automationEnabled = true,
            manualEnabled = true,
            manual = ThemeAutomation.ThemeSpec(theme = Settings.THEME_DARK),
            defaultSpec = ThemeAutomation.ThemeSpec(
                theme = Settings.THEME_LIGHT
            ),
            slots = slots.toList(),
            initialized = true
        )

    // ---- Overlap refusal (user addition) --------------------------

    @Test
    fun partialOverlapIsRefusedWithExactTime() {
        // Existing 1:00-4:00, candidate 3:00-10:00 -> 3:00-4:00.
        val c = config(slot("a", 60, 240))
        val candidate = slot("b", 180, 600)
        val overlaps = ThemeAutomation.overlaps(c, candidate)
        assertEquals(1, overlaps.size)
        assertEquals("a", overlaps[0].slot.id)
        assertEquals(180, overlaps[0].startMinute)
        assertEquals(240, overlaps[0].endMinute)
        assertFalse(ThemeAutomation.canSave(c, candidate))
    }

    @Test
    fun containedRangeOverlapsFully() {
        val c = config(slot("a", 60, 600))
        val overlaps = ThemeAutomation.overlaps(c, slot("b", 180, 240))
        assertEquals(1, overlaps.size)
        assertEquals(180, overlaps[0].startMinute)
        assertEquals(240, overlaps[0].endMinute)
        // And the containing candidate over a small existing slot.
        val c2 = config(slot("a", 180, 240))
        val o2 = ThemeAutomation.overlaps(c2, slot("b", 60, 600))
        assertEquals(180, o2[0].startMinute)
        assertEquals(240, o2[0].endMinute)
    }

    @Test
    fun touchingEndpointsDoNotOverlap() {
        val c = config(slot("a", 60, 600)) // ends 10:00
        assertTrue(ThemeAutomation.overlaps(c, slot("b", 600, 720)).isEmpty())
        assertTrue(ThemeAutomation.canSave(c, slot("b", 600, 720)))
        assertTrue(ThemeAutomation.overlaps(c, slot("b", 0, 60)).isEmpty())
    }

    @Test
    fun midnightCrossingOverlapsAreExact() {
        // Existing 23:00-02:00; candidate 01:00-04:00 -> 01:00-02:00.
        val c = config(slot("night", 23 * 60, 2 * 60))
        val o = ThemeAutomation.overlaps(c, slot("b", 60, 240))
        assertEquals(1, o.size)
        assertEquals(60, o[0].startMinute)
        assertEquals(120, o[0].endMinute)
        // Candidate also crossing: 22:00-01:00 vs 23:00-02:00
        // -> 23:00-24:00 and 00:00-01:00, two exact stretches.
        val o2 = ThemeAutomation.overlaps(
            c, slot("b", 22 * 60, 60)
        )
        assertEquals(2, o2.size)
        assertEquals(0, o2[0].startMinute)
        assertEquals(60, o2[0].endMinute)
        assertEquals(23 * 60, o2[1].startMinute)
        assertEquals(1440, o2[1].endMinute)
        // Touching a crossing range at its end is fine.
        assertTrue(
            ThemeAutomation.overlaps(c, slot("b", 120, 300)).isEmpty()
        )
    }

    @Test
    fun editingASlotExcludesItself() {
        val c = config(slot("a", 60, 240), slot("b", 300, 400))
        assertTrue(ThemeAutomation.canSave(c, slot("a", 60, 240)))
        assertTrue(ThemeAutomation.canSave(c, slot("a", 30, 290)))
        assertFalse(ThemeAutomation.canSave(c, slot("a", 30, 320)))
    }

    @Test
    fun emptyRangeIsInvalid() {
        assertFalse(slot("a", 600, 600).isValid)
        assertFalse(ThemeAutomation.canSave(config(), slot("a", 600, 600)))
    }

    // ---- Effective theme ------------------------------------------

    @Test
    fun defaultShowsOutsideRangesAndWhenOff() {
        val c = config(slot("a", 60, 240))
        assertEquals("a", ThemeAutomation.activeSlot(c, 120)?.id)
        assertNull(ThemeAutomation.activeSlot(c, 300))
        assertNull(
            ThemeAutomation.activeSlot(
                c.copy(automationEnabled = false), 120
            )
        )
        // Default = manual while manual on, gallery default while off.
        assertEquals(Settings.THEME_DARK, c.effectiveDefault.theme)
        assertEquals(
            Settings.THEME_LIGHT,
            c.copy(manualEnabled = false).effectiveDefault.theme
        )
    }

    @Test
    fun slotSourcesKeyDistinctlyAndMissingGalleryFallsBack() {
        val gallery = config(
            slot(
                "g", 60, 240, ThemeAutomation.Source.GALLERY,
                "preset:ocean"
            )
        )
        assertTrue(
            ThemeAutomation.effectiveKey(gallery, 120) { true }
                .startsWith("slot:g:gallery:")
        )
        assertTrue(
            ThemeAutomation.effectiveKey(gallery, 120) { false }
                .startsWith("missing:preset:ocean:default:")
        )
        val manual = config(
            slot("m", 60, 240, ThemeAutomation.Source.MANUAL)
        )
        assertTrue(
            ThemeAutomation.effectiveKey(manual, 120) { true }
                .startsWith("slot:m:manual:")
        )
        assertTrue(
            ThemeAutomation.effectiveKey(manual, 300) { true }
                .startsWith("default:")
        )
    }

    @Test
    fun nextBoundaryCoversStartsAndEnds() {
        val c = config(slot("a", 60, 240))
        assertEquals(30, ThemeAutomation.minutesToNextBoundary(c, 30))
        assertEquals(120, ThemeAutomation.minutesToNextBoundary(c, 120))
        assertEquals(
            1440 - 300 + 60,
            ThemeAutomation.minutesToNextBoundary(c, 300)
        )
        assertNull(
            ThemeAutomation.minutesToNextBoundary(
                c.copy(automationEnabled = false), 30
            )
        )
    }

    // ---- Codec + migration -----------------------------------------

    @Test
    fun codecRoundTripsSlotsAndSpecs() {
        val c = config(
            slot(
                "id-1", 23 * 60, 2 * 60,
                ThemeAutomation.Source.GALLERY, "saved:abc-123"
            ),
            slot("id-2", 600, 720, ThemeAutomation.Source.MANUAL)
                .copy(
                    manual = ThemeAutomation.ThemeSpec(
                        theme = Settings.THEME_CUSTOM,
                        accent = Settings.ACCENT_CUSTOM,
                        customAccent = 0xFF112233.toInt(),
                        customBackground = 0xFF000000.toInt(),
                        fontScale = 1.1f,
                        fontStyle = Settings.FONT_SERIF
                    )
                )
        ).copy(defaultRef = "preset:paper", lastAppliedKey = "x:y")
        val decoded = ThemeAutomation.decode(ThemeAutomation.encode(c))
        assertEquals(c, decoded)
        assertNull(ThemeAutomation.decode("v1|1|preset:paper"))
        assertNull(ThemeAutomation.decode(""))
        assertNull(ThemeAutomation.decode(null))
    }

    @Test
    fun legacyDayNightMigratesToTwoRanges() {
        val legacy = AutoTheme.Config(
            enabled = true,
            dayRef = "preset:paper",
            nightRef = "preset:graphite",
            dayStartMinute = 7 * 60,
            nightStartMinute = 19 * 60
        )
        var n = 0
        val migrated = ThemeAutomation.fromLegacy(
            legacy, Settings(theme = Settings.THEME_MIDNIGHT)
        ) { "id-${n++}" }
        assertTrue(migrated.automationEnabled)
        assertTrue(migrated.manualEnabled)
        assertEquals(2, migrated.slots.size)
        assertEquals(7 * 60, migrated.slots[0].startMinute)
        assertEquals(19 * 60, migrated.slots[0].endMinute)
        assertEquals("preset:paper", migrated.slots[0].ref)
        assertEquals(19 * 60, migrated.slots[1].startMinute)
        assertEquals(7 * 60, migrated.slots[1].endMinute)
        // No overlap between the migrated pair; current theme kept.
        assertTrue(
            ThemeAutomation.overlaps(migrated, migrated.slots[0]).isEmpty()
        )
        assertEquals(
            Settings.THEME_MIDNIGHT, migrated.effectiveDefault.theme
        )
    }
}
