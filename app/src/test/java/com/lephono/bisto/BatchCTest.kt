package com.lephono.bisto

import com.lephono.bisto.core.DialpadInput
import com.lephono.bisto.core.SectionThemeOverride
import com.lephono.bisto.core.Settings
import com.lephono.bisto.core.SpeedDial
import com.lephono.bisto.core.ThemeEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Batch C items 5, 7, 14: theme isolation, speed dial, dialer paste. */
class BatchCTest {

    // ---- Item 7: speed dial -------------------------------------------

    @Test
    fun speedDialNineSlotsEmptyByDefault() {
        assertEquals(9, SpeedDial.SLOTS.size)
        assertEquals((1..9).map { it.toString() }, SpeedDial.SLOTS)
        assertTrue(Settings().speedDial.isEmpty())
        for (slot in SpeedDial.SLOTS) {
            assertEquals(SpeedDial.Action.EMPTY, SpeedDial.actionFor(null))
            assertEquals(
                SpeedDial.Action.EMPTY,
                SpeedDial.actionFor(Settings().speedDial[slot])
            )
        }
    }

    @Test
    fun speedDialTapRoutesNumberUssdAndInvalid() {
        assertEquals(SpeedDial.Action.CALL, SpeedDial.actionFor("01001234567"))
        assertEquals(SpeedDial.Action.CALL, SpeedDial.actionFor("+201001234567"))
        assertEquals(SpeedDial.Action.USSD, SpeedDial.actionFor("*100#"))
        assertEquals(SpeedDial.Action.USSD, SpeedDial.actionFor("*#21#"))
        // Half-typed codes and junk never voice-dial.
        assertEquals(SpeedDial.Action.INVALID_CODE, SpeedDial.actionFor("*100"))
        assertEquals(SpeedDial.Action.INVALID_CODE, SpeedDial.actionFor("#"))
        assertEquals(SpeedDial.Action.INVALID_CODE, SpeedDial.actionFor("abc"))
        assertEquals(SpeedDial.Action.EMPTY, SpeedDial.actionFor("  "))
    }

    @Test
    fun speedDialEditClearAndIsolation() {
        var map = SpeedDial.withSlot(emptyMap(), "2", " 0100 ")
        map = SpeedDial.withSlot(map, "5", "*100#")
        assertEquals(mapOf("2" to "0100", "5" to "*100#"), map)
        // Editing one slot leaves the others remembered as they were.
        map = SpeedDial.withSlot(map, "2", "0111")
        assertEquals("0111", map["2"])
        assertEquals("*100#", map["5"])
        // Clear removes only that slot; blank edit clears too.
        map = SpeedDial.cleared(map, "5")
        assertEquals(mapOf("2" to "0111"), map)
        assertTrue(SpeedDial.withSlot(map, "2", " ").isEmpty())
        // No tenth slot, corrupt entries dropped.
        assertEquals(
            mapOf("1" to "0100"),
            SpeedDial.sanitized(mapOf("1" to "0100", "0" to "x", "10" to "y", "3" to " "))
        )
        assertEquals(map, SpeedDial.withSlot(map, "0", "999"))
    }

    // ---- Item 5: per-section theme isolation / App theme --------------

    @Test
    fun sectionThemesAreIndependentAndAppThemeFallsBack() {
        val settings = Settings(
            theme = Settings.THEME_DARK,
            tabThemes = mapOf(
                "phone" to Settings.THEME_LIGHT,
                "contacts" to Settings.THEME_AMOLED
            ),
            sectionThemes = mapOf(
                "phone" to SectionThemeOverride(background = 0xFF112233.toInt())
            )
        )
        val phone = ThemeEngine.resolve(settings, "phone")
        val contacts = ThemeEngine.resolve(settings, "contacts")
        val recent = ThemeEngine.resolve(settings, "recent")
        assertEquals(Settings.THEME_LIGHT, phone.theme)
        assertEquals(0xFF112233.toInt(), phone.background)
        assertEquals(Settings.THEME_AMOLED, contacts.theme)
        // Contacts did not inherit Phone's background override.
        assertEquals(0, contacts.background)
        // No section choice = App theme.
        assertEquals(Settings.THEME_DARK, recent.theme)
        // Removing Phone's choice (App theme option) falls back, and
        // Contacts keeps its own remembered choice.
        val after = settings.copy(tabThemes = settings.tabThemes - "phone")
        assertEquals(
            Settings.THEME_DARK,
            ThemeEngine.resolve(after, "phone").theme
        )
        assertEquals(
            Settings.THEME_AMOLED,
            ThemeEngine.resolve(after, "contacts").theme
        )
    }

    // ---- Item 14: cursor mid-edit, selection, paste -------------------

    @Test
    fun dialerPasteSanitizesAndInsertsAtCursor() {
        assertEquals("+20100123", DialpadInput.sanitizedPaste("+20 100-123"))
        assertEquals("*100#", DialpadInput.sanitizedPaste("call *100# now"))
        assertEquals("0100", DialpadInput.sanitizedPaste("٠١٠٠"))
        assertEquals("", DialpadInput.sanitizedPaste("hello"))
        assertEquals("", DialpadInput.sanitizedPaste(null))
        // Paste replaces the selection, cursor lands after the paste.
        var state = DialpadInput.State("0100999", 4, 7)
        state = DialpadInput.insert(
            state, DialpadInput.sanitizedPaste(" 555 ")
        )
        assertEquals("0100555", state.text)
        assertEquals(7, state.start)
        // Mid-edit insert/delete honour the cursor, not the end.
        state = DialpadInput.State("013", 2, 2)
        state = DialpadInput.insert(state, "2")
        assertEquals("0123", state.text)
        state = DialpadInput.delete(DialpadInput.State(state.text, 2, 2))
        assertEquals("023", state.text)
        // Select-all then copy-range is the whole input.
        val all = DialpadInput.selectAll(state)
        assertEquals(state.text, state.text.substring(all.start, all.end))
    }
}
