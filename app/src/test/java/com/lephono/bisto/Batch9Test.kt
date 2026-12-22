package com.lephono.bisto

import com.lephono.bisto.core.IconSystem
import com.lephono.bisto.core.Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IconSystemBatch9Test {

    @Test
    fun familyDefaultsMatchTheFiveSections() {
        assertEquals("person", IconSystem.defaultChoiceForTab("contacts"))
        assertEquals("call", IconSystem.defaultChoiceForTab("phone"))
        assertEquals("mail", IconSystem.defaultChoiceForTab("messages"))
        assertEquals("list", IconSystem.defaultChoiceForTab("recent"))
        assertEquals("note", IconSystem.defaultChoiceForTab("notes"))
        assertEquals("call", IconSystem.defaultChoiceForTab("unknown"))
    }

    @Test
    fun explicitChoiceBeatsFamilyDefault() {
        assertEquals(
            "mail_open",
            IconSystem.resolvedChoice("messages", "mail_open")
        )
        // A choice from another family is still honoured.
        assertEquals("clock", IconSystem.resolvedChoice("contacts", "clock"))
    }

    @Test
    fun blankDefaultAndUnknownChoicesFallBack() {
        assertEquals("person", IconSystem.resolvedChoice("contacts", null))
        assertEquals("person", IconSystem.resolvedChoice("contacts", ""))
        assertEquals("person", IconSystem.resolvedChoice("contacts", "default"))
        assertEquals("person", IconSystem.resolvedChoice("contacts", "nope"))
        assertNull(IconSystem.sanitizedChoice("default"))
        assertNull(IconSystem.sanitizedChoice("nope"))
    }

    @Test
    fun everyFamilyVariantIsARealChoice() {
        for ((tab, family) in IconSystem.TAB_FAMILIES) {
            assertTrue(tab in Settings.TABS)
            for (choice in family) {
                assertTrue("$choice missing from ICON_CHOICES", choice in Settings.ICON_CHOICES)
            }
        }
        // The spec's named variants exist.
        for (choice in listOf(
            "person_hair", "person_phone", "mail_open", "mail_half",
            "chat", "dialpad", "phone_wave", "clock", "history",
            "note_page", "note_sticky"
        )) {
            assertTrue(choice in Settings.ICON_CHOICES)
        }
    }

    @Test
    fun choicesForTabPutsFamilyFirstWithoutDuplicates() {
        val choices = IconSystem.choicesForTab("messages")
        assertEquals(
            listOf("default", "mail", "mail_open", "mail_half", "chat"),
            choices.take(5)
        )
        assertEquals(choices.size, choices.toSet().size)
        assertEquals(Settings.ICON_CHOICES.toSet(), choices.toSet())
    }

    @Test
    fun contrastSelectedFilledUnselectedOutlineMuted() {
        val selected = IconSystem.resolveState(
            Settings.ICON_OUTLINE, Settings.ICON_STATE_CONTRAST, selected = true
        )
        assertEquals(Settings.ICON_FILLED, selected.style)
        assertEquals(IconSystem.TintRole.FILL, selected.tint)

        val unselected = IconSystem.resolveState(
            Settings.ICON_FILLED, Settings.ICON_STATE_CONTRAST, selected = false
        )
        assertEquals(Settings.ICON_OUTLINE, unselected.style)
        assertEquals(IconSystem.TintRole.MUTED, unselected.tint)
    }

    @Test
    fun contrastKeepsRoundedCornersWhenSelected() {
        val selected = IconSystem.resolveState(
            Settings.ICON_ROUNDED, Settings.ICON_STATE_CONTRAST, selected = true
        )
        assertEquals(Settings.ICON_ROUNDED, selected.style)
    }

    @Test
    fun classicKeepsPackForBothStates() {
        val selected = IconSystem.resolveState(
            Settings.ICON_OUTLINE, Settings.ICON_STATE_CLASSIC, selected = true
        )
        val unselected = IconSystem.resolveState(
            Settings.ICON_OUTLINE, Settings.ICON_STATE_CLASSIC, selected = false
        )
        assertEquals(Settings.ICON_OUTLINE, selected.style)
        assertEquals(IconSystem.TintRole.FILL, selected.tint)
        assertEquals(Settings.ICON_OUTLINE, unselected.style)
        assertEquals(IconSystem.TintRole.DEFAULT, unselected.tint)
    }

    @Test
    fun uniformPaintsEveryTabWithFillColour() {
        for (selected in listOf(true, false)) {
            val state = IconSystem.resolveState(
                Settings.ICON_ROUNDED, Settings.ICON_STATE_UNIFORM, selected
            )
            assertEquals(Settings.ICON_ROUNDED, state.style)
            assertEquals(IconSystem.TintRole.FILL, state.tint)
        }
    }

    @Test
    fun unknownStyleAndModeSanitizeToDefaults() {
        assertEquals(
            Settings.ICON_STATE_CONTRAST,
            IconSystem.sanitizedStateMode("nope")
        )
        assertEquals(
            Settings.ICON_STATE_CONTRAST,
            IconSystem.sanitizedStateMode(null)
        )
        val state = IconSystem.resolveState("nope", "nope", selected = true)
        assertEquals(Settings.ICON_FILLED, state.style)
        assertEquals(IconSystem.TintRole.FILL, state.tint)
    }

    @Test
    fun fillColourZeroMeansInheritAccent() {
        assertEquals(0, IconSystem.fillColorArgb(0))
        assertEquals(0xFF336699.toInt(), IconSystem.fillColorArgb(0xFF336699.toInt()))
        // Settings default: inherit, contrast states.
        val defaults = Settings()
        assertEquals(0, defaults.iconFillColor)
        assertEquals(Settings.ICON_STATE_CONTRAST, defaults.iconStateMode)
    }
}
