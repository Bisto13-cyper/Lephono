package com.lephono.bisto

import com.lephono.bisto.core.ContactImportMatch
import com.lephono.bisto.core.GroupVisibility
import com.lephono.bisto.data.MessageGroup
import com.lephono.bisto.data.MessageGroupCodec
import com.lephono.bisto.data.VCard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Batch 3: contact-group visibility selection (spec §4.1). */
class GroupVisibilityTest {

    @Test
    fun toggleSelectionAddsAndRemoves() {
        var selected = emptySet<String>()
        selected = GroupVisibility.toggleSelection(selected, "my:1")
        selected = GroupVisibility.toggleSelection(selected, "sys:2")
        assertEquals(setOf("my:1", "sys:2"), selected)
        selected = GroupVisibility.toggleSelection(selected, "my:1")
        assertEquals(setOf("sys:2"), selected)
    }

    @Test
    fun hideSelectedOnlyHidesSelected() {
        val hidden = GroupVisibility.apply(
            hidden = setOf("sys:9"),
            selected = setOf("my:1", "my:2"),
            hide = true
        )
        assertEquals(setOf("sys:9", "my:1", "my:2"), hidden)
    }

    @Test
    fun showSelectedOnlyShowsSelected() {
        val hidden = GroupVisibility.apply(
            hidden = setOf("my:1", "my:2", "sys:9"),
            selected = setOf("my:1", "sys:9"),
            hide = false
        )
        assertEquals(setOf("my:2"), hidden)
    }

    @Test
    fun emptySelectionChangesNothing() {
        assertEquals(
            setOf("my:1"),
            GroupVisibility.apply(setOf("my:1"), emptySet(), hide = true)
        )
        assertEquals(
            setOf("my:1"),
            GroupVisibility.apply(setOf("my:1"), emptySet(), hide = false)
        )
    }

    @Test
    fun countsIgnoreStaleHiddenKeys() {
        val all = listOf("my:1", "my:2", "sys:3")
        val hidden = setOf("my:2", "my:deleted")
        assertEquals(1, GroupVisibility.hiddenCount(all, hidden))
        assertEquals(2, GroupVisibility.shownCount(all, hidden))
        assertEquals(1, GroupVisibility.selectedHidden(setOf("my:1", "my:2"), hidden))
        assertEquals(1, GroupVisibility.selectedShown(setOf("my:1", "my:2"), hidden))
    }
}

/** Batch 3: message groups are a separate model (spec §4.2). */
class MessageGroupsTest {

    @Test
    fun codecRoundTripsTitlesAndAddresses() {
        val groups = listOf(
            MessageGroup(2, "Work | Team\tA", setOf("+201012345678", "+201098765432")),
            MessageGroup(1, "العيلة", emptySet())
        )
        val decoded = MessageGroupCodec.decode(MessageGroupCodec.encode(groups))
        // Sorted by title on decode.
        assertEquals(groups.sortedBy { it.title.lowercase() }, decoded)
    }

    @Test
    fun codecSkipsGarbageLines() {
        assertTrue(MessageGroupCodec.decode("").isEmpty())
        assertTrue(MessageGroupCodec.decode("not a group\n\t\t").isEmpty())
        val decoded = MessageGroupCodec.decode(
            "x\tbad\n3\t" + MessageGroupCodec.encode(
                listOf(MessageGroup(3, "Ok", setOf("+201012345678")))
            ).substringAfter("\t")
        )
        assertEquals(1, decoded.size)
        assertEquals("Ok", decoded[0].title)
    }

    @Test
    fun containsMatchesByNormalisedNumberAndTail() {
        val group = MessageGroup(1, "Family", setOf("+201012345678"))
        assertTrue(group.contains("01012345678"))
        assertTrue(group.contains("+20 101 234 5678"))
        assertFalse(group.contains("01099999999"))
        assertFalse(group.contains(""))
        assertFalse(group.contains("123"))
    }
}

/** Batch 3: import duplicate detection + vCard edge cases (spec §5). */
class ContactImportTest {

    private val existing = listOf(
        ContactImportMatch.Existing(
            "Ahmed Samy", listOf("+201012345678"), listOf("ahmed@example.com")
        ),
        ContactImportMatch.Existing("No Number", emptyList(), emptyList())
    )

    @Test
    fun duplicateByNumberInAnyFormat() {
        assertTrue(
            ContactImportMatch.isDuplicate(
                "Someone Else", listOf("01012345678"), emptyList(), existing[0]
            )
        )
    }

    @Test
    fun duplicateByEmailCaseInsensitive() {
        assertTrue(
            ContactImportMatch.isDuplicate(
                "Someone Else", emptyList(), listOf("AHMED@example.com"), existing[0]
            )
        )
    }

    @Test
    fun sameNameWithDifferentNumbersIsNotDuplicate() {
        assertFalse(
            ContactImportMatch.isDuplicate(
                "Ahmed Samy", listOf("01099999999"), emptyList(), existing[0]
            )
        )
    }

    @Test
    fun nameOnlyCardDuplicatesNameOnlyContact() {
        assertTrue(
            ContactImportMatch.isDuplicate(
                "no number", emptyList(), emptyList(), existing[1]
            )
        )
        assertEquals(
            2,
            ContactImportMatch.duplicateCount(
                listOf(
                    Triple("Ahmed Samy", listOf("01012345678"), emptyList()),
                    Triple("No Number", emptyList(), emptyList()),
                    Triple("Brand New", listOf("01055555555"), emptyList())
                ),
                existing
            )
        )
    }

    @Test
    fun vcardParseRejectsNonVcardText() {
        assertTrue(VCard.parse("hello world, not a vcard").isEmpty())
        assertTrue(VCard.parse("").isEmpty())
        assertTrue(VCard.parse("{\"json\": true}").isEmpty())
    }

    @Test
    fun vcardParseKeepsFieldsAndUnfoldsLines() {
        val text = "BEGIN:VCARD\r\nVERSION:3.0\r\nFN:Ahmed Sa\r\n my\r\n" +
            "TEL;TYPE=CELL:01012345678\r\nEMAIL:ahmed@example.com\r\n" +
            "BDAY:1990-01-02\r\nURL:https://example.com\r\nORG:Acme;Sales\r\n" +
            "NOTE:Hi\\, there\r\nEND:VCARD\r\n"
        val parsed = VCard.parse(text)
        assertEquals(1, parsed.size)
        val card = parsed[0]
        assertEquals("Ahmed Samy", card.name)
        assertEquals(listOf("01012345678"), card.numbers)
        assertEquals(listOf("ahmed@example.com"), card.emails)
        assertEquals("1990-01-02", card.birthday)
        assertEquals(listOf("https://example.com"), card.urls)
        assertEquals("Acme", card.company)
        assertEquals("Hi, there", card.note)
    }

    @Test
    fun vcardParseToleratesMissingEndAndNamelessCard() {
        val parsed = VCard.parse(
            "BEGIN:VCARD\nTEL:01012345678\n" +
                "BEGIN:VCARD\nFN:Second\nEND:VCARD\n"
        )
        // Second BEGIN resets the first (unterminated) card; only the
        // complete named card survives — no crash, no phantom contact.
        assertEquals(1, parsed.size)
        assertEquals("Second", parsed[0].name)
    }
}
