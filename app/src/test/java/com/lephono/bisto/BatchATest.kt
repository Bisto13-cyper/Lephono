package com.lephono.bisto

import com.lephono.bisto.core.ContactCsv
import com.lephono.bisto.core.Relations
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BatchATest {

    // ---- CSV export -------------------------------------------------------

    @Test
    fun exportStartsWithBomAndKeepsArabic() {
        val text = ContactCsv.build(
            listOf(
                ContactCsv.Row(
                    name = "أحمد محمد",
                    phones = listOf("+201012345678", "01098765432"),
                    emails = listOf("ahmed@example.com"),
                    note = "صديق, قديم"
                )
            ),
            ContactCsv.EXPORT_FIELDS.toSet()
        )
        assertTrue(text.startsWith("\uFEFF"))
        // BOM encodes to EF BB BF in UTF-8: Excel reads Arabic correctly.
        assertEquals(
            listOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()),
            text.toByteArray(Charsets.UTF_8).take(3)
        )
        assertTrue(text.contains("أحمد محمد"))
        assertTrue(text.contains("Phone 1,Phone 2"))
        assertTrue(text.contains("\"صديق, قديم\""))
    }

    @Test
    fun exportOnlyChosenFieldsPlusName() {
        val text = ContactCsv.build(
            listOf(
                ContactCsv.Row(
                    name = "Mona", phones = listOf("0100"),
                    emails = listOf("mona@example.com"), company = "Acme"
                )
            ),
            setOf(ContactCsv.Field.PHONES)
        )
        val header = text.removePrefix("\uFEFF").lineSequence().first()
        assertEquals("Name,Phone 1", header)
        assertFalse(text.contains("mona@example.com"))
        assertFalse(text.contains("Acme"))
    }

    @Test
    fun exportRoundTripsThroughImport() {
        val rows = listOf(
            ContactCsv.Row(
                name = "Sara Adel", nickname = "Soso",
                phones = listOf("+201112223334"),
                emails = listOf("sara@example.com"),
                birthday = "1995-03-04", company = "Acme",
                jobTitle = "Designer", address = "Cairo, Egypt",
                note = "Line one\nLine two",
                websites = listOf("https://example.com"),
                groups = listOf("Family", "Work"),
                tags = listOf("VIP"), starred = true,
                customFields = listOf("Blood" to "O+")
            )
        )
        val parsed = ContactCsv.parse(
            ContactCsv.build(rows, ContactCsv.EXPORT_FIELDS.toSet())
        )
        assertTrue(parsed.badRows.isEmpty())
        assertTrue(parsed.unknownColumns.isEmpty())
        val row = parsed.rows.single()
        assertEquals("Sara Adel", row.name)
        assertEquals("Soso", row.nickname)
        assertEquals(listOf("+201112223334"), row.phones)
        assertEquals("1995-03-04", row.birthday)
        assertEquals("Line one\nLine two", row.note)
        assertEquals(listOf("Family", "Work"), row.groups)
        assertEquals(listOf("VIP"), row.tags)
        assertTrue(row.starred)
        assertEquals(listOf("Blood" to "O+"), row.customFields)
    }

    // ---- CSV import parsing ----------------------------------------------

    @Test
    fun googleStyleHeadersAndUnknownColumns() {
        val csv = "\uFEFFFirst Name,Last Name,Phone 1 - Type,Phone 1 - Value," +
            "E-mail 1 - Value,Birthday,Labels,Mystery Column\n" +
            "Ahmed,Mohamed,Mobile,+201012345678,ahmed@example.com," +
            "1990-01-02,Family ::: Work,zzz\n"
        val parsed = ContactCsv.parse(csv)
        assertEquals(listOf("Mystery Column"), parsed.unknownColumns)
        assertEquals(listOf("Phone 1 - Type"), parsed.ignoredColumns)
        val row = parsed.rows.single()
        assertEquals("Ahmed Mohamed", row.name)
        assertEquals(listOf("+201012345678"), row.phones)
        assertEquals(listOf("Family", "Work"), row.groups)
        assertTrue(parsed.badRows.isEmpty())
    }

    @Test
    fun arabicHeadersAndSemicolonDelimiter() {
        val csv = "الاسم;رقم الهاتف;البريد الإلكتروني\n" +
            "منى علي;01012345678;mona@example.com\n"
        val parsed = ContactCsv.parse(csv)
        assertTrue(parsed.unknownColumns.isEmpty())
        val row = parsed.rows.single()
        assertEquals("منى علي", row.name)
        assertEquals(listOf("01012345678"), row.phones)
    }

    @Test
    fun badRowsAreSkippedWithReasons() {
        val csv = "Name,Phone,Email,Birthday\n" +
            "Good,01012345678,good@example.com,2000-01-01\n" +
            ",,,\n" +
            "Bad Email,01012345678,not-an-email,\n" +
            "Bad Phone,12,bad@example.com,\n" +
            "Bad Birthday,01012345678,b@example.com,31/02/2000\n" +
            "Too,Many,Columns,Here,Extra\n"
        val parsed = ContactCsv.parse(csv)
        assertEquals(1, parsed.rows.size)
        val reasons = parsed.badRows.map { it.rowNumber to it.reason }
        assertTrue(
            reasons.contains(3 to ContactCsv.BadReason.NO_IDENTITY)
        )
        assertTrue(
            reasons.contains(4 to ContactCsv.BadReason.INVALID_EMAIL)
        )
        assertTrue(
            reasons.contains(5 to ContactCsv.BadReason.INVALID_PHONE)
        )
        assertTrue(
            reasons.contains(6 to ContactCsv.BadReason.INVALID_BIRTHDAY)
        )
        assertTrue(
            reasons.contains(7 to ContactCsv.BadReason.COLUMN_COUNT)
        )
    }

    @Test
    fun noRecognizedColumnsFlagsEveryRow() {
        val parsed = ContactCsv.parse("Foo,Bar\n1,2\n3,4\n")
        assertFalse(parsed.hasRecognizedColumns)
        assertEquals(listOf("Foo", "Bar"), parsed.unknownColumns)
        assertTrue(parsed.rows.isEmpty())
        assertEquals(2, parsed.badRows.size)
        assertTrue(
            parsed.badRows.all {
                it.reason == ContactCsv.BadReason.NO_RECOGNIZED_COLUMNS
            }
        )
    }

    @Test
    fun quotedCellsKeepCommasAndNewlines() {
        val csv = "Name,Phone,Note\n" +
            "\"Adel, Sara\",01012345678,\"first\nsecond\"\n"
        val parsed = ContactCsv.parse(csv)
        val row = parsed.rows.single()
        assertEquals("Adel, Sara", row.name)
        assertEquals("first\nsecond", row.note)
        assertEquals(2, row.rowNumber)
    }

    @Test
    fun birthdayFormatsNormalizeDayFirst() {
        assertEquals("2000-02-03", ContactCsv.normalizeBirthday("03/02/2000"))
        assertEquals("2000-02-03", ContactCsv.normalizeBirthday("2000-2-3"))
        assertEquals("--02-03", ContactCsv.normalizeBirthday("--02-03"))
        assertEquals("--02-03", ContactCsv.normalizeBirthday("03.02"))
        assertEquals(null, ContactCsv.normalizeBirthday("31/02/2000"))
        assertEquals(null, ContactCsv.normalizeBirthday("not a date"))
    }

    // ---- Duplicates + merge fields ----------------------------------------

    @Test
    fun duplicatesCarryReasons() {
        val existing = listOf(
            ContactCsv.Existing(
                "key1",
                ContactCsv.Row(
                    name = "Ahmed", phones = listOf("+201012345678"),
                    emails = listOf("ahmed@example.com")
                )
            ),
            ContactCsv.Existing(
                "key2",
                ContactCsv.Row(name = "No Number")
            )
        )
        val rows = listOf(
            ContactCsv.Row(
                rowNumber = 2, name = "Ahmed M",
                phones = listOf("01012345678")
            ),
            ContactCsv.Row(
                rowNumber = 3, name = "Other",
                emails = listOf("AHMED@example.com")
            ),
            ContactCsv.Row(rowNumber = 4, name = "No Number"),
            ContactCsv.Row(
                rowNumber = 5, name = "Ahmed M",
                phones = listOf("01012345678")
            ),
            ContactCsv.Row(
                rowNumber = 6, name = "Fresh",
                phones = listOf("01099998888")
            )
        )
        val annotated = ContactCsv.annotate(rows, existing)
        assertEquals(
            setOf(ContactCsv.DuplicateReason.SAME_PHONE),
            annotated[0].duplicate?.reasons
        )
        assertEquals("key1", annotated[0].duplicate?.existingKey)
        assertEquals(
            setOf(ContactCsv.DuplicateReason.SAME_EMAIL),
            annotated[1].duplicate?.reasons
        )
        assertEquals(
            setOf(ContactCsv.DuplicateReason.SAME_NAME),
            annotated[2].duplicate?.reasons
        )
        // Existing contact outranks the earlier identical file row.
        assertEquals("key1", annotated[3].duplicate?.existingKey)
        assertEquals(null, annotated[4].duplicate)
    }

    @Test
    fun duplicateOfEarlierFileRow() {
        val rows = listOf(
            ContactCsv.Row(
                rowNumber = 2, name = "A", phones = listOf("01012345678")
            ),
            ContactCsv.Row(
                rowNumber = 3, name = "A2", phones = listOf("+201012345678")
            )
        )
        val annotated = ContactCsv.annotate(rows, emptyList())
        assertEquals(null, annotated[0].duplicate)
        assertEquals(2, annotated[1].duplicate?.earlierRowNumber)
        assertEquals(null, annotated[1].duplicate?.existingKey)
    }

    @Test
    fun mergeDefaultsAddButNeverOverwrite() {
        val existing = ContactCsv.Row(
            name = "Ahmed", phones = listOf("01012345678"),
            company = "Old Co"
        )
        val imported = ContactCsv.Row(
            name = "Ahmed Mohamed",
            phones = listOf("01012345678", "01098765432"),
            emails = listOf("ahmed@example.com"),
            company = "New Co", birthday = "1990-01-01",
            note = "hello", starred = true
        )
        val available = ContactCsv.availableMergeFields(imported, existing)
        assertTrue(ContactCsv.Field.NAME in available)
        assertTrue(ContactCsv.Field.COMPANY in available)
        val defaults = ContactCsv.defaultMergeFields(imported, existing)
        // Additive + fill-blank fields default on…
        assertTrue(ContactCsv.Field.PHONES in defaults)
        assertTrue(ContactCsv.Field.EMAILS in defaults)
        assertTrue(ContactCsv.Field.BIRTHDAY in defaults)
        assertTrue(ContactCsv.Field.NOTE in defaults)
        assertTrue(ContactCsv.Field.STARRED in defaults)
        // …differing existing scalars default off (kept unless ticked).
        assertFalse(ContactCsv.Field.NAME in defaults)
        assertFalse(ContactCsv.Field.COMPANY in defaults)
    }

    // ---- Graph focus + history --------------------------------------------

    private fun edge(from: String, to: String) =
        Relations.Edge(from, to, to, Relations.FRIEND)

    @Test
    fun focusShowsPersonAndDirectRelationsOnly() {
        val edges = listOf(
            edge("a", "b"), edge("c", "a"), edge("b", "c"),
            edge("b", "d"), edge("x", "y")
        )
        val focus = Relations.focus(edges, "a", setOf("a", "b", "c", "d"))
        assertEquals(listOf("a", "b", "c"), focus.nodeKeys)
        // b-c is between neighbours, not a direct relation of a: hidden.
        assertEquals(
            listOf(edge("a", "b"), edge("c", "a")), focus.edges
        )
        // Hidden neighbours are excluded entirely.
        val hidden = Relations.focus(edges, "a", setOf("a", "b"))
        assertEquals(listOf("a", "b"), hidden.nodeKeys)
        // Unknown focus person: empty, never a crash.
        assertTrue(Relations.focus(edges, "zz", setOf("a")).nodeKeys.isEmpty())
    }

    @Test
    fun historyUndoRedoAndFreshEditClearsRedo() {
        val history = Relations.History<String>()
        assertFalse(history.canUndo)
        assertEquals(null, history.undo("s0"))
        history.push("s0") // edit s0 -> s1
        history.push("s1") // edit s1 -> s2
        assertTrue(history.canUndo)
        assertEquals("s1", history.undo("s2"))
        assertEquals("s0", history.undo("s1"))
        assertFalse(history.canUndo)
        assertTrue(history.canRedo)
        assertEquals("s1", history.redo("s0"))
        // A fresh edit after undo discards the redo future.
        assertEquals("s0", history.undo("s1"))
        history.push("s0")
        assertFalse(history.canRedo)
        assertEquals(null, history.redo("sX"))
    }
}
