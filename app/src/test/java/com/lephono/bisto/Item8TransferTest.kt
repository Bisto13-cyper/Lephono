package com.lephono.bisto

import com.lephono.bisto.core.Contact
import com.lephono.bisto.core.ContactCsv
import com.lephono.bisto.core.ContactTransfer
import com.lephono.bisto.core.EmailRow
import com.lephono.bisto.core.PhoneRow
import com.lephono.bisto.data.VCard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.9.23 item 8: combinable selection, MIME/filter, duplicates. */
class Item8TransferTest {

    private val refs = listOf(
        ContactTransfer.ContactRef(
            key = "a", groupKeys = setOf("my:1"),
            fieldTagIds = setOf("tag-work")
        ),
        ContactTransfer.ContactRef(
            key = "b", groupKeys = setOf("sys:2"),
            assignedTagIds = setOf("tag-work")
        ),
        ContactTransfer.ContactRef(
            key = "c", groupKeys = setOf("my:1", "sys:2"),
            fieldTagIds = setOf("tag-family")
        ),
        ContactTransfer.ContactRef(key = "d")
    )

    @Test
    fun exportSelectionUnionsGroupsTagsAndIndividuals() {
        val selected = ContactTransfer.resolveExport(
            refs,
            ContactTransfer.ExportSelection(
                groupKeys = setOf("sys:2"),
                tagIds = setOf("tag-family"),
                individualKeys = setOf("d")
            )
        )
        // b/c by group, c also by tag (once), d individually; a excluded.
        assertEquals(listOf("b", "c", "d"), selected)
    }

    @Test
    fun exportTagMatchesFieldPinOrLegacyAssignment() {
        // a carries tag-work pinned to a field, b as a legacy
        // assignment: both match, nobody is silently excluded.
        assertEquals(
            listOf("a", "b"),
            ContactTransfer.resolveExport(
                refs,
                ContactTransfer.ExportSelection(tagIds = setOf("tag-work"))
            )
        )
    }

    @Test
    fun exportEmptySelectionSelectsNothingAndAllSelectsAll() {
        assertTrue(
            ContactTransfer.resolveExport(
                refs, ContactTransfer.ExportSelection()
            ).isEmpty()
        )
        assertEquals(
            listOf("a", "b", "c", "d"),
            ContactTransfer.resolveExport(
                refs, ContactTransfer.ExportSelection(all = true)
            )
        )
    }

    private val candidates = listOf(
        ContactTransfer.Candidate(
            index = 0, name = "Amina", numbers = listOf("+201001234567"),
            groups = listOf("Family"),
            tags = listOf(
                ContactTransfer.TagRef(
                    "Work", "phone", "phone", "+201001234567"
                )
            )
        ),
        ContactTransfer.Candidate(
            index = 1, name = "Omar", numbers = listOf("+201009876543"),
            groups = listOf("Work")
        ),
        ContactTransfer.Candidate(
            index = 2, name = "Laila", emails = listOf("laila@example.com"),
            tags = listOf(ContactTransfer.TagRef("Work", "phone"))
        )
    )

    @Test
    fun importSelectionUnionsGroupsTagsAndIndividuals() {
        val selected = ContactTransfer.resolveImport(
            candidates,
            ContactTransfer.ImportSelection(
                groupLabels = setOf("work"),
                tagLabelKeys = setOf(
                    ContactTransfer.TagRef("Work", "phone").labelKey
                ),
                indices = setOf(1)
            )
        )
        // Omar by group+individual (once), Amina+Laila by tag.
        assertEquals(listOf(0, 1, 2), selected)
        assertEquals(
            listOf(1),
            ContactTransfer.resolveImport(
                candidates,
                ContactTransfer.ImportSelection(indices = setOf(1))
            )
        )
        assertTrue(
            ContactTransfer.resolveImport(
                candidates, ContactTransfer.ImportSelection()
            ).isEmpty()
        )
    }

    @Test
    fun pickerMimesAreOnlySupportedFormats() {
        val mimes = ContactTransfer.IMPORT_MIMES.toList()
        assertFalse(mimes.any { it.contains("*") })
        assertFalse("text/plain" in mimes)
        assertFalse("application/octet-stream" in mimes)
        assertTrue("text/x-vcard" in mimes)
        assertTrue("text/csv" in mimes)
        assertTrue("application/json" in mimes)
        assertEquals(
            ContactTransfer.Format.VCF,
            ContactTransfer.formatForMime("text/vcard; charset=utf-8")
        )
        assertEquals(
            ContactTransfer.Format.CSV,
            ContactTransfer.formatForMime("application/vnd.ms-excel")
        )
        assertEquals(null, ContactTransfer.formatForMime("image/png"))
    }

    @Test
    fun validationRefusesMislabelledAndUnsupportedFiles() {
        val vcf = "BEGIN:VCARD\r\nFN:Amina\r\nEND:VCARD\r\n"
        assertTrue(
            ContactTransfer.validate("text/x-vcard", "a.vcf", vcf)
                is ContactTransfer.Validation.Accepted
        )
        // A photo label is refused whatever the bytes claim.
        val photo = ContactTransfer.validate("image/png", "a.png", vcf)
        assertTrue(photo is ContactTransfer.Validation.Rejected)
        assertEquals(
            ContactTransfer.Reject.UNSUPPORTED_TYPE,
            (photo as ContactTransfer.Validation.Rejected).reason
        )
        // Random text renamed .vcf: content decides, refused.
        assertTrue(
            ContactTransfer.validate(
                "text/x-vcard", "a.vcf", "hello, this is not a contact"
            ) is ContactTransfer.Validation.Rejected
        )
        // A spreadsheet is not CSV.
        assertTrue(
            ContactTransfer.validate(
                "application/vnd.openxmlformats-officedocument." +
                    "spreadsheetml.sheet",
                "a.xlsx", "Name,Phone\nAmina,0100"
            ) is ContactTransfer.Validation.Rejected
        )
        // Empty is its own clear reason.
        assertEquals(
            ContactTransfer.Reject.EMPTY,
            (ContactTransfer.validate("text/csv", "a.csv", "  ")
                as ContactTransfer.Validation.Rejected).reason
        )
    }

    @Test
    fun validationAcceptsByContentAndRejectsWrongExpectedFormat() {
        val csv = "Name,Phone\nAmina,+201001234567\n"
        // Misnamed .vcf but real CSV: accepted as CSV (summary says so).
        val accepted = ContactTransfer.validate("text/plain", "a.vcf", csv)
        assertEquals(
            ContactTransfer.Format.CSV,
            (accepted as ContactTransfer.Validation.Accepted).format
        )
        // A VCF-only route refuses CSV content.
        val mismatch = ContactTransfer.validate(
            "text/csv", "a.csv", csv,
            setOf(ContactTransfer.Format.VCF)
        )
        assertEquals(
            ContactTransfer.Reject.CONTENT_MISMATCH,
            (mismatch as ContactTransfer.Validation.Rejected).reason
        )
        val backup = """{"format":"lephono-backup","version":6}"""
        assertEquals(
            ContactTransfer.Format.BACKUP_JSON,
            ContactTransfer.sniff(backup)
        )
        assertEquals(null, ContactTransfer.sniff("""{"format":"other"}"""))
    }

    @Test
    fun duplicateClassificationReusesCsvRules() {
        val existing = listOf(
            ContactTransfer.ExistingRef(
                key = "key-amina", name = "Amina",
                numbers = listOf("01001234567"), emails = emptyList()
            ),
            ContactTransfer.ExistingRef(
                key = "key-laila", name = "Laila",
                numbers = emptyList(), emails = listOf("LAILA@example.com")
            )
        )
        val file = candidates + ContactTransfer.Candidate(
            index = 3, name = "Omar Again",
            numbers = listOf("+201009876543")
        )
        val classified = ContactTransfer.classify(file, existing)
            .associateBy { it.index }
        // Same normalised number as an existing contact.
        assertEquals(
            ContactTransfer.DuplicateClass.DUPLICATE_EXISTING,
            classified[0]?.classification
        )
        assertEquals("key-amina", classified[0]?.existingKey)
        assertTrue(
            ContactCsv.DuplicateReason.SAME_PHONE in
                classified[0]!!.reasons
        )
        assertEquals(
            ContactTransfer.DuplicateClass.NEW,
            classified[1]?.classification
        )
        // Email match is case-insensitive.
        assertEquals(
            ContactTransfer.DuplicateClass.DUPLICATE_EXISTING,
            classified[2]?.classification
        )
        assertTrue(
            ContactCsv.DuplicateReason.SAME_EMAIL in
                classified[2]!!.reasons
        )
        // Second copy inside the same file.
        assertEquals(
            ContactTransfer.DuplicateClass.DUPLICATE_IN_FILE,
            classified[3]?.classification
        )
        assertEquals(1, classified[3]?.earlierIndex)
    }

    @Test
    fun outcomeIsHonestAboutPartialAndFailure() {
        assertEquals(
            ContactTransfer.Outcome.SUCCESS,
            ContactTransfer.outcome(3, added = 2, merged = 0, failed = 0,
                associationsUnmapped = 0)
        )
        assertEquals(
            ContactTransfer.Outcome.PARTIAL,
            ContactTransfer.outcome(3, added = 2, merged = 0, failed = 1,
                associationsUnmapped = 0)
        )
        assertEquals(
            ContactTransfer.Outcome.PARTIAL,
            ContactTransfer.outcome(3, added = 3, merged = 0, failed = 0,
                associationsUnmapped = 2)
        )
        assertEquals(
            ContactTransfer.Outcome.FAILURE,
            ContactTransfer.outcome(3, added = 0, merged = 0, failed = 3,
                associationsUnmapped = 0)
        )
        assertEquals(
            ContactTransfer.Outcome.CANCELLED,
            ContactTransfer.outcome(3, added = 0, merged = 0, failed = 0,
                associationsUnmapped = 0, cancelled = true)
        )
    }

    @Test
    fun vcardRoundTripsGroupsAndPerFieldTags() {
        val contact = Contact(
            id = 1L, lookupKey = "key-1", name = "Amina",
            numbers = listOf(
                PhoneRow("+201001234567", "+201001234567", 2, "")
            ),
            starred = false, photoUri = null, groupIds = emptyList(),
            sortKey = "amina", keys = emptyList(),
            emails = listOf(EmailRow("amina@example.com", 1, ""))
        )
        val text = VCard.build(
            contact, null, emptyList(), emptyList(), "",
            groups = listOf("Family, Close", "Work"),
            tags = listOf(
                ContactTransfer.TagRef(
                    "Mobile", "phone", "phone", "+201001234567"
                ),
                ContactTransfer.TagRef(
                    "Personal", "email", "email", "amina@example.com"
                ),
                ContactTransfer.TagRef("Friend", "relationship")
            )
        )
        val parsed = VCard.parse(text).single()
        assertEquals(listOf("Family, Close", "Work"), parsed.groups)
        assertEquals(3, parsed.tags.size)
        val mobile = parsed.tags.first { it.name == "Mobile" }
        assertEquals("phone", mobile.category)
        assertEquals("phone", mobile.kind)
        assertEquals("+201001234567", mobile.value)
        val friend = parsed.tags.first { it.name == "Friend" }
        assertEquals("relationship", friend.category)
        assertEquals(null, friend.kind)
    }
}
