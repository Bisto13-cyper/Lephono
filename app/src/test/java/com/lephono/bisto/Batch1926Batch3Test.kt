package com.lephono.bisto

import com.lephono.bisto.core.ContactTimeline
import com.lephono.bisto.core.EditorSections
import com.lephono.bisto.data.Backup
import com.lephono.bisto.data.ContactMeta
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.9.26 Batch 3 (items 3 + 5): Timeline merge/filter/dedupe,
 * edit-history recording/diff/prune, collapsible section state and
 * summaries, and the backup round-trip of edit history.
 */
class Batch1926Batch3Test {

    private fun event(
        kind: ContactTimeline.Kind,
        id: String,
        at: Long
    ) = ContactTimeline.Event(kind = kind, id = id, atMillis = at)

    // ---- Timeline merge / dedupe / order -----------------------------

    @Test
    fun mergeIsNewestFirstAcrossSources() {
        val merged = ContactTimeline.merge(
            listOf(
                listOf(
                    event(ContactTimeline.Kind.CALL, "call:1", 100),
                    event(ContactTimeline.Kind.CALL, "call:2", 300)
                ),
                listOf(
                    event(ContactTimeline.Kind.MESSAGE, "sms:1", 200),
                    event(ContactTimeline.Kind.NOTE, "note:1", 400)
                ),
                listOf(
                    event(ContactTimeline.Kind.REMINDER, "reminder:a:1", 500)
                )
            )
        )
        assertEquals(
            listOf("reminder:a:1", "note:1", "call:2", "sms:1", "call:1"),
            merged.map { it.id }
        )
    }

    @Test
    fun mergeDedupesOnStableIdSoRefreshNeverDuplicates() {
        val calls = listOf(
            event(ContactTimeline.Kind.CALL, "call:1", 100),
            event(ContactTimeline.Kind.CALL, "call:2", 200)
        )
        // Same rows arriving again (refresh / reopen) collapse.
        val merged = ContactTimeline.merge(listOf(calls, calls, calls))
        assertEquals(2, merged.size)
        // Same id under a different kind is a different row.
        val mixed = ContactTimeline.merge(
            listOf(
                calls,
                listOf(event(ContactTimeline.Kind.MESSAGE, "call:1", 150))
            )
        )
        assertEquals(3, mixed.size)
        // Blank ids are dropped, never shown as fabricated rows.
        assertTrue(
            ContactTimeline.merge(
                listOf(listOf(event(ContactTimeline.Kind.NOTE, "", 1)))
            ).isEmpty()
        )
    }

    @Test
    fun undatedRowsSortLastAndTiesAreDeterministic() {
        val merged = ContactTimeline.merge(
            listOf(
                listOf(
                    event(ContactTimeline.Kind.NOTE, "note:provider", 0),
                    event(ContactTimeline.Kind.CALL, "call:9", 100),
                    event(ContactTimeline.Kind.MESSAGE, "sms:9", 100)
                )
            )
        )
        assertEquals("note:provider", merged.last().id)
        // Identical input merges identically every time.
        val again = ContactTimeline.merge(listOf(merged))
        assertEquals(merged.map { it.id }, again.map { it.id })
    }

    @Test
    fun filtersAndCountsPerType() {
        val events = ContactTimeline.merge(
            listOf(
                listOf(
                    event(ContactTimeline.Kind.CALL, "call:1", 10),
                    event(ContactTimeline.Kind.CALL, "call:2", 20),
                    event(ContactTimeline.Kind.MESSAGE, "sms:1", 30),
                    event(ContactTimeline.Kind.EDIT, "edit:1", 40),
                    event(ContactTimeline.Kind.NOTE, "note:1", 50),
                    event(ContactTimeline.Kind.REMINDER, "reminder:1", 60)
                )
            )
        )
        assertEquals(
            6,
            ContactTimeline.applyFilter(
                events, ContactTimeline.Filter.ALL
            ).size
        )
        assertEquals(
            2,
            ContactTimeline.applyFilter(
                events, ContactTimeline.Filter.CALLS
            ).size
        )
        for (filter in listOf(
            ContactTimeline.Filter.MESSAGES,
            ContactTimeline.Filter.EDITS,
            ContactTimeline.Filter.NOTES,
            ContactTimeline.Filter.REMINDERS
        )) {
            assertEquals(
                1,
                ContactTimeline.applyFilter(events, filter).size
            )
        }
        val counts = ContactTimeline.counts(events)
        assertEquals(6, counts[ContactTimeline.Filter.ALL])
        assertEquals(2, counts[ContactTimeline.Filter.CALLS])
        assertEquals(
            ContactTimeline.Kind.EDIT,
            ContactTimeline.filterKind(ContactTimeline.Filter.EDITS)
        )
    }

    // ---- Edit history recording --------------------------------------

    @Test
    fun diffRecordsOnlyChangedFieldsWithOldAndNew() {
        val records = ContactTimeline.diffFields(
            before = listOf(
                "name" to "Sara",
                "phones" to "0100",
                "address" to "",
                "note" to "old note"
            ),
            after = listOf(
                "name" to "Sara Ahmed",
                "phones" to "0100",
                "address" to "Cairo",
                "note" to ""
            ),
            atMillis = 1234L
        )
        assertEquals(3, records.size)
        val byField = records.associateBy { it.field }
        assertEquals("Sara", byField.getValue("name").oldValue)
        assertEquals("Sara Ahmed", byField.getValue("name").newValue)
        assertEquals("", byField.getValue("address").oldValue)
        assertEquals("Cairo", byField.getValue("address").newValue)
        assertEquals("", byField.getValue("note").newValue)
        assertTrue(records.all { it.atMillis == 1234L })
        // A save that changes nothing records nothing.
        assertTrue(
            ContactTimeline.diffFields(
                listOf("name" to " Sara "),
                listOf("name" to "Sara"),
                atMillis = 5L
            ).isEmpty()
        )
    }

    @Test
    fun createdRecordAndAppendDedupeAndPrune() {
        val created = ContactTimeline.createdRecord(100L, "Sara")
        assertEquals(ContactTimeline.FIELD_CREATED, created.field)
        assertEquals("Sara", created.newValue)

        val once = ContactTimeline.appendRecords(emptyList(), listOf(created))
        // Retried save with the same record does not double-record.
        val twice = ContactTimeline.appendRecords(once, listOf(created))
        assertEquals(1, twice.size)

        val many = (1..250).map {
            ContactTimeline.EditRecord(it.toLong(), "name", "", "v$it")
        }
        val pruned = ContactTimeline.appendRecords(emptyList(), many)
        assertEquals(ContactTimeline.MAX_EDIT_RECORDS, pruned.size)
        // Oldest pruned first; newest kept, stored oldest-first.
        assertEquals(51L, pruned.first().atMillis)
        assertEquals(250L, pruned.last().atMillis)
    }

    @Test
    fun editEventsCarryFieldAndValues() {
        val events = ContactTimeline.editEvents(
            listOf(
                ContactTimeline.createdRecord(10L, "Sara"),
                ContactTimeline.EditRecord(20L, "phones", "0100", "0200")
            )
        )
        assertEquals(2, events.size)
        assertTrue(events.all { it.kind == ContactTimeline.Kind.EDIT })
        assertEquals("phones", events[1].detail)
        assertEquals("0100", events[1].title)
        assertEquals("0200", events[1].body)
        assertEquals(2, events.map { it.id }.toSet().size)
    }

    @Test
    fun editHistorySurvivesBackupRoundTrip() {
        val history = listOf(
            ContactTimeline.createdRecord(100L, "Sara"),
            ContactTimeline.EditRecord(200L, "name", "Sara", "Sara Ahmed")
        )
        val appData = Backup.BackupAppData(
            contactMeta = mapOf(
                "key1" to ContactMeta.Meta(
                    contactName = "Sara Ahmed",
                    editHistory = history
                )
            )
        )
        val text = Backup.exportFull(
            settings = com.lephono.bisto.core.Settings(),
            styles = emptyMap(),
            groups = emptyList(),
            membership = emptyMap(),
            contacts = emptyList(),
            messages = emptyList(),
            blocklist = emptyList(),
            appData = appData
        )
        val restored = Backup.parse(text)
        val meta = restored.appData?.contactMeta?.get("key1")
        assertEquals(history, meta?.editHistory)
        // Contacts section slice keeps edit history (it owns the meta).
        val sliced = Backup.sliceForSection(
            Backup.SectionKind.CONTACTS, restored
        )
        assertEquals(
            history,
            sliced.appData?.contactMeta?.get("key1")?.editHistory
        )
        // Graph slice (relations only) does not carry it.
        val graph = Backup.sliceForSection(
            Backup.SectionKind.GRAPH, restored
        )
        assertTrue(
            graph.appData?.contactMeta?.get("key1")
                ?.editHistory.isNullOrEmpty()
        )
    }

    // ---- Collapsible editor sections ---------------------------------

    @Test
    fun sectionsStartCollapsedAndMultiOpen() {
        var expanded = EditorSections.initialExpanded()
        assertTrue(expanded.isEmpty())
        for (section in EditorSections.ORDER) {
            assertFalse(EditorSections.isExpanded(expanded, section))
        }
        expanded = EditorSections.toggled(
            expanded, EditorSections.Section.PERSONAL
        )
        expanded = EditorSections.toggled(
            expanded, EditorSections.Section.PHONES
        )
        // Opening one never closes another.
        assertTrue(
            EditorSections.isExpanded(
                expanded, EditorSections.Section.PERSONAL
            )
        )
        assertTrue(
            EditorSections.isExpanded(
                expanded, EditorSections.Section.PHONES
            )
        )
        expanded = EditorSections.toggled(
            expanded, EditorSections.Section.PERSONAL
        )
        assertFalse(
            EditorSections.isExpanded(
                expanded, EditorSections.Section.PERSONAL
            )
        )
        assertTrue(
            EditorSections.isExpanded(
                expanded, EditorSections.Section.PHONES
            )
        )
    }

    @Test
    fun sectionOrderIsCanonicalEight() {
        assertEquals(
            listOf(
                EditorSections.Section.PERSONAL,
                EditorSections.Section.PHONES,
                EditorSections.Section.EMAIL,
                EditorSections.Section.WORK,
                EditorSections.Section.ADDRESS,
                EditorSections.Section.RELATIONSHIPS,
                EditorSections.Section.TAGS_GROUPS,
                EditorSections.Section.OTHER
            ),
            EditorSections.ORDER
        )
    }

    @Test
    fun summariesUseFilledValuesOnly() {
        assertEquals(
            "0100",
            EditorSections.firstFilled(listOf("", " 0100 ", "0200"))
        )
        assertEquals("", EditorSections.firstFilled(listOf("", " ")))
        assertEquals(
            2,
            EditorSections.filledCount(listOf("a", "", "b", " "))
        )
        assertEquals(
            "Sara · 1990-01-01",
            EditorSections.summary(listOf("Sara", "", "1990-01-01"))
        )
        assertEquals("", EditorSections.summary(listOf("", " ")))
        val long = EditorSections.summary(listOf("x".repeat(100)))
        assertTrue(long.length <= 61)
        assertTrue(long.endsWith("…"))
    }
}
