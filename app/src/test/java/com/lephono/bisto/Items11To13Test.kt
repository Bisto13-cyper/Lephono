package com.lephono.bisto

import com.lephono.bisto.core.CallHistoryClear
import com.lephono.bisto.core.DialpadInput
import com.lephono.bisto.core.PhoneKeyboard
import com.lephono.bisto.core.Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Items 11-13 (1.9.23): editable dialpad entry, visibility settings,
 * clear history. Plus item 2 (next): no system keyboard in Phone.
 */
class Items11To13Test {

    // ---- 11: real edits through the editable entry field -------------

    @Test
    fun applyEditTypingInsertsAtCursor() {
        // Typed "2" between 01 and 3: cursor lands after the new digit.
        val state = DialpadInput.applyEdit("0123", 3, 3)
        assertEquals("0123", state.text)
        assertEquals(3, state.start)
        assertEquals(3, state.end)
    }

    @Test
    fun applyEditSelectionReplaceAndDelete() {
        // Selection replaced by typed digit.
        var state = DialpadInput.applyEdit("015", 3, 3)
        assertEquals("015", state.text)
        // Backspace over a selection arrives as shorter text.
        state = DialpadInput.applyEdit("01", 2, 2)
        assertEquals("01", state.text)
        assertEquals(2, state.start)
        // A live selection survives an edit callback unchanged.
        state = DialpadInput.applyEdit("0100", 1, 3)
        assertTrue(state.hasSelection)
        assertEquals("10", state.text.substring(state.start, state.end))
    }

    @Test
    fun applyEditFiltersAndRemapsCursor() {
        // System paste of a formatted number into an empty field.
        var state = DialpadInput.applyEdit("+20 100-123", 11, 11)
        assertEquals("+20100123", state.text)
        assertEquals(9, state.start)
        // Letters/spaces typed mid-number are dropped, cursor unmoved
        // past the kept digits before it.
        state = DialpadInput.applyEdit("01a 23", 4, 4)
        assertEquals("0123", state.text)
        assertEquals(2, state.start)
        // Arabic digits normalise; a non-leading + is dropped.
        state = DialpadInput.applyEdit("٠١+٢", 4, 4)
        assertEquals("012", state.text)
        assertEquals(3, state.start)
        // USSD code characters are kept.
        state = DialpadInput.applyEdit("*100#", 5, 5)
        assertEquals("*100#", state.text)
    }

    @Test
    fun applyEditCapsLengthAndClampsSelection() {
        val state = DialpadInput.applyEdit("1".repeat(40), 40, 99)
        assertEquals(32, state.text.length)
        assertEquals(32, state.start)
        assertEquals(32, state.end)
        val empty = DialpadInput.applyEdit("", 0, 0)
        assertEquals("", empty.text)
        assertFalse(empty.hasSelection)
    }

    @Test
    fun formattedPreservedAfterEdit() {
        val state = DialpadInput.applyEdit("01001234567", 11, 11)
        assertEquals(
            DialpadInput.formatted("01001234567").text,
            DialpadInput.formatted(state.text).text
        )
    }

    // ---- 12: visibility defaults = current behaviour -----------------

    @Test
    fun visibilitySettingsDefaultShownAndKeepEntries() {
        val settings = Settings(speedDial = mapOf("2" to "01001234567"))
        assertTrue(settings.showSpeedDialStrip)
        assertTrue(settings.showDialpadEditToolbar)
        // Hiding the strip is UI-only: slots are untouched.
        val hidden = settings.copy(
            showSpeedDialStrip = false,
            showDialpadEditToolbar = false
        )
        assertEquals(settings.speedDial, hidden.speedDial)
        assertFalse(hidden.showSpeedDialStrip)
        assertFalse(hidden.showDialpadEditToolbar)
    }

    // ---- 13: clear-history outcome rules -----------------------------

    @Test
    fun clearOutcomeRequiresVerifiedEmpty() {
        assertEquals(
            CallHistoryClear.Outcome.SUCCESS,
            CallHistoryClear.outcome(deleted = 42, remaining = 0, refused = false)
        )
        // Already empty is success, not failure.
        assertEquals(
            CallHistoryClear.Outcome.SUCCESS,
            CallHistoryClear.outcome(deleted = 0, remaining = 0, refused = false)
        )
        // The 1.9.21 bug: some deleted, some left, reported cleared.
        assertEquals(
            CallHistoryClear.Outcome.PARTIAL,
            CallHistoryClear.outcome(deleted = 5, remaining = 37, refused = false)
        )
        assertEquals(
            CallHistoryClear.Outcome.FAILED,
            CallHistoryClear.outcome(deleted = 0, remaining = 37, refused = true)
        )
        // Unverifiable (remaining unreadable) is never success.
        assertEquals(
            CallHistoryClear.Outcome.FAILED,
            CallHistoryClear.outcome(deleted = 5, remaining = -1, refused = false)
        )
    }

    // ---- Item 2: no system keyboard in Phone, normal elsewhere ------

    @Test
    fun phoneKeyboardSuppressedModeForcesAlwaysHiddenResize() {
        // Manifest mode (adjustResize, state unspecified) -> suppressed.
        val suppressed = PhoneKeyboard.suppressedMode(PhoneKeyboard.ADJUST_RESIZE)
        assertEquals(
            PhoneKeyboard.STATE_ALWAYS_HIDDEN or PhoneKeyboard.ADJUST_RESIZE,
            suppressed
        )
        assertTrue(PhoneKeyboard.isSuppressed(suppressed))
        // Whatever state/adjust the window was in (visible, always
        // visible, pan, nothing), entering Phone forces the same mode.
        for (state in 0..5) {
            for (adjust in listOf(0x00, 0x10, 0x20, 0x30)) {
                assertEquals(suppressed, PhoneKeyboard.suppressedMode(state or adjust))
            }
        }
        // Idempotent: re-entering / recomposing changes nothing.
        assertEquals(suppressed, PhoneKeyboard.suppressedMode(suppressed))
    }

    @Test
    fun phoneKeyboardRestoredModeIsManifestNormal() {
        // Leaving Phone restores exactly adjustResize + unspecified,
        // so search/messages/notes/forms open the keyboard normally.
        val restored = PhoneKeyboard.restoredMode(
            PhoneKeyboard.suppressedMode(PhoneKeyboard.ADJUST_RESIZE)
        )
        assertEquals(PhoneKeyboard.ADJUST_RESIZE, restored)
        assertFalse(PhoneKeyboard.isSuppressed(restored))
        // Round-trip from any starting state/adjust lands on normal.
        for (state in 0..5) {
            for (adjust in listOf(0x00, 0x10, 0x20, 0x30)) {
                assertEquals(
                    PhoneKeyboard.ADJUST_RESIZE,
                    PhoneKeyboard.restoredMode(
                        PhoneKeyboard.suppressedMode(state or adjust)
                    )
                )
            }
        }
    }

    @Test
    fun phoneKeyboardPreservesUnrelatedModeBits() {
        // SOFT_INPUT_IS_FORWARD_NAVIGATION (0x100) and any other bit
        // outside the state/adjust masks survive both directions.
        val forward = 0x100
        assertEquals(
            forward or PhoneKeyboard.STATE_ALWAYS_HIDDEN or
                PhoneKeyboard.ADJUST_RESIZE,
            PhoneKeyboard.suppressedMode(forward or 0x25)
        )
        assertEquals(
            forward or PhoneKeyboard.ADJUST_RESIZE,
            PhoneKeyboard.restoredMode(forward or 0x13)
        )
    }
}
