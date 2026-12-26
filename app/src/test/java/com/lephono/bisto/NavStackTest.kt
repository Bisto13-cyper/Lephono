package com.lephono.bisto

import com.lephono.bisto.core.NavDestination
import com.lephono.bisto.core.NavStack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NavStackTest {

    private fun tab(key: String) = NavDestination(tabKey = key)

    @Test
    fun backReturnsToActualPreviousDestinationNotDefaultTab() {
        // FamilyTree opened from Recent, contact opened from the tree:
        // Back must reveal the tree, then Recent — never Phone.
        val stack = NavStack(tab("phone"))
        stack.navigate(tab("recent"))
        stack.navigate(tab("recent").withOverlay(NavDestination.OVERLAY_FAMILY_TREE))
        stack.navigate(
            tab("recent").withOverlay(NavDestination.OVERLAY_CONTACT)
                .copy(contactId = 7L)
        )
        assertEquals(
            NavDestination.OVERLAY_FAMILY_TREE, stack.back()?.overlay
        )
        assertEquals(tab("recent"), stack.back())
        assertEquals(tab("phone"), stack.back())
        assertNull(stack.back())
        assertFalse(stack.canGoBack)
    }

    @Test
    fun navigatingToExistingDestinationTruncatesInsteadOfDuplicating() {
        val stack = NavStack(tab("contacts"))
        stack.navigate(tab("messages"))
        stack.navigate(tab("recent"))
        // Bottom-bar tap back to Contacts: no second Contacts entry and
        // no A -> B -> A -> B loop for Back to walk.
        assertTrue(stack.navigate(tab("contacts")))
        assertEquals(listOf(tab("contacts")), stack.entries)
        assertNull(stack.back())
    }

    @Test
    fun consecutiveDuplicateNavigationIsIgnored() {
        val stack = NavStack(tab("phone"))
        assertFalse(stack.navigate(tab("phone")))
        assertEquals(1, stack.entries.size)
    }

    @Test
    fun overlayUnderTabSwitchIsOneStepBack() {
        // Settings opened from Contacts, then bottom bar to Messages:
        // Back returns to Settings, then to Contacts.
        val stack = NavStack(tab("contacts"))
        stack.navigate(tab("contacts").withOverlay(NavDestination.OVERLAY_SETTINGS))
        stack.navigate(tab("messages"))
        assertEquals(
            NavDestination.OVERLAY_SETTINGS, stack.back()?.overlay
        )
        assertEquals(tab("contacts"), stack.back())
    }

    @Test
    fun replaceCurrentDoesNotAddHistory() {
        val stack = NavStack(tab("recent"))
        stack.navigate(tab("notes").copy(openNoteId = "n1"))
        stack.replaceCurrent(tab("notes"))
        assertEquals(2, stack.entries.size)
        assertEquals(tab("recent"), stack.back())
    }

    @Test
    fun destinationEncodeDecodeRoundTripsFreeText() {
        val dest = NavDestination(
            tabKey = "messages",
            overlay = NavDestination.OVERLAY_THREAD,
            threadId = 42L,
            threadTitle = "A|B % C\nD",
            threadAddress = "+20 100|200",
            threadHighlight = 9L,
            messagesGroups = true
        )
        assertEquals(dest, NavDestination.decode(dest.encode()))
    }

    @Test
    fun stackEncodeDecodeRoundTripsAndSkipsMalformedLines() {
        val entries = listOf(
            tab("phone"),
            tab("recent"),
            tab("recent").withOverlay(NavDestination.OVERLAY_CODES)
        )
        val encoded = NavDestination.encodeStack(entries) + "\ngarbage||"
        assertEquals(entries, NavDestination.decodeStack(encoded))
        assertNull(NavDestination.decode("only|three|fields"))
        assertNull(NavDestination.decode(""))
    }

    @Test
    fun plainClearsEveryOverlayArgument() {
        val dest = NavDestination(
            tabKey = "contacts",
            overlay = NavDestination.OVERLAY_CONTACT,
            contactId = 3L,
            threadId = 4L,
            threadTitle = "x",
            contactsGroups = true
        )
        val plain = dest.plain()
        assertEquals(NavDestination.OVERLAY_NONE, plain.overlay)
        assertEquals(-1L, plain.contactId)
        assertEquals(-1L, plain.threadId)
        assertEquals("", plain.threadTitle)
        // Tab-level state survives: groups view is part of the tab place.
        assertTrue(plain.contactsGroups)
    }
}
