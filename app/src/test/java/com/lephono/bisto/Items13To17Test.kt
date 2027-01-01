package com.lephono.bisto

import com.lephono.bisto.core.Contact
import com.lephono.bisto.core.CustomDateField
import com.lephono.bisto.core.CustomDates
import com.lephono.bisto.core.Duplicates
import com.lephono.bisto.core.EmailRow
import com.lephono.bisto.core.GraphExport
import com.lephono.bisto.core.PhoneRow
import com.lephono.bisto.core.QrPayload
import com.lephono.bisto.core.RelationPath
import com.lephono.bisto.core.Relations
import com.lephono.bisto.core.TreeBuilder
import com.lephono.bisto.core.UpcomingEvents
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Items 13-17 (1.9.28): duplicates, path finder, export, QR, dates. */
class Items13To17Test {

    private fun contact(
        key: String,
        name: String,
        numbers: List<String> = emptyList(),
        emails: List<String> = emptyList()
    ) = Contact(
        id = key.hashCode().toLong(),
        lookupKey = key,
        name = name,
        numbers = numbers.map { PhoneRow(it, "", 2, "") },
        starred = false,
        photoUri = null,
        groupIds = emptyList(),
        sortKey = name,
        keys = emptyList(),
        emails = emails.map { EmailRow(it, 1, "") }
    )

    // ---- #13 duplicates ----

    @Test
    fun sameNumberAcrossFormats() {
        assertTrue(Duplicates.sameNumber("01012345678", "+20 101 234 5678"))
        assertTrue(Duplicates.sameNumber("00201012345678", "01012345678"))
        assertFalse(Duplicates.sameNumber("01012345678", "01012345679"))
        // Short codes never make two contacts duplicates.
        assertFalse(Duplicates.sameNumber("12345", "12345"))
    }

    @Test
    fun nameFoldingArabicAndLatin() {
        assertEquals(
            Duplicates.normalizeName("أحمد محمد"),
            Duplicates.normalizeName("احمد  محمد")
        )
        assertEquals("jose angel", Duplicates.normalizeName("José Ángel"))
        assertTrue(Duplicates.isSimilarName("Ahmed Mohamed", "Ahmed Mohammed"))
        assertTrue(Duplicates.isSimilarName("Sara Ahmed Ali", "Sara Ahmed"))
        assertFalse(Duplicates.isSimilarName("Ali Hassan", "Ali Mahmoud"))
        assertFalse(Duplicates.isSimilarName("Mona", "Mina"))
    }

    @Test
    fun finderRanksNumberAboveSimilarName() {
        val contacts = listOf(
            contact("a", "Ahmed Mohamed", listOf("01012345678")),
            contact("b", "Ahmed Mohammed", listOf("+201012345678")),
            contact("c", "Sara Ahmed Ali", listOf("01099998888")),
            contact("d", "Sara Ahmed", listOf("01077776666")),
            contact("e", "Unrelated Person", listOf("01055554444"))
        )
        val found = Duplicates.find(contacts)
        assertEquals(2, found.size)
        assertTrue(
            Duplicates.Reason.SAME_NUMBER in found[0].reasons
        )
        assertEquals(listOf("+201012345678"), found[0].sharedNumbers)
        assertTrue(
            Duplicates.Reason.SIMILAR_NAME in found[1].reasons
        )
    }

    @Test
    fun unionPhonesDedupesFormatsAndHonoursKeepSet() {
        val keeper = listOf(PhoneRow("01012345678", "", 2, ""))
        val other = listOf(
            PhoneRow("+201012345678", "", 2, ""),
            PhoneRow("01099998888", "", 1, "")
        )
        assertEquals(2, Duplicates.unionPhones(keeper, other).size)
        val kept = Duplicates.unionPhones(
            keeper, other, keepNumbers = setOf("+201099998888")
        )
        assertEquals(listOf("01099998888"), kept.map { it.number })
    }

    // ---- #14 relation path ----

    @Test
    fun shortestPathAcrossGraphAndTree() {
        val graph = RelationPath.fromGraph(
            mapOf(
                "a" to listOf(
                    Relations.Edge("a", "b", "B", Relations.WIFE)
                ),
                "c" to listOf(
                    Relations.Edge("c", "d", "D", Relations.FRIEND)
                )
            )
        )
        val tree = TreeBuilder.Tree(
            id = "t1", name = "Family", rootId = "n1",
            nodes = mapOf(
                "n1" to TreeBuilder.Node(
                    "n1", "b", "B", relationId = TreeBuilder.SELF,
                    children = listOf("n2")
                ),
                "n2" to TreeBuilder.Node(
                    "n2", "c", "C", relationId = "son"
                )
            )
        )
        val workspace = TreeBuilder.Workspace(trees = listOf(tree))
        val edges = graph + RelationPath.fromTree(workspace)
        val result = RelationPath.find(edges, "a", "d")
        assertTrue(result is RelationPath.Result.Found)
        val found = result as RelationPath.Result.Found
        assertEquals(listOf("a", "b", "c", "d"), found.keys)
        assertEquals(Relations.WIFE, found.steps[0].kind)
        assertEquals(RelationPath.Source.TREE, found.steps[1].source)
        assertEquals("son", found.steps[1].kind)
    }

    @Test
    fun reverseTraversalInvertsLabel() {
        val edges = listOf(
            RelationPath.Edge("a", "b", Relations.FATHER)
        )
        val result = RelationPath.find(edges, "b", "a")
        assertTrue(result is RelationPath.Result.Found)
        val step = (result as RelationPath.Result.Found).steps.single()
        assertEquals(Relations.CHILD, step.kind)
        assertTrue(step.reversed)
        assertEquals("grandchild", RelationPath.inverseTreeKind("grandfather"))
        assertEquals("nephew_niece", RelationPath.inverseTreeKind("uncle"))
        assertEquals("employee", RelationPath.inverseTreeKind("manager"))
    }

    @Test
    fun sameAndNoPath() {
        assertTrue(
            RelationPath.find(emptyList(), "a", "a")
                is RelationPath.Result.Same
        )
        assertEquals(
            RelationPath.Result.NoPath,
            RelationPath.find(
                listOf(RelationPath.Edge("a", "b", Relations.FRIEND)),
                "a", "z"
            )
        )
    }

    // ---- #15 export geometry ----

    @Test
    fun exportBoundsFitAndPage() {
        val scene = GraphExport.Scene(
            title = "Family / Tree: 2027",
            nodes = listOf(
                GraphExport.Node("1", "A", x = 0f, y = 0f),
                GraphExport.Node("2", "B", x = 400f, y = 200f)
            ),
            edges = listOf(GraphExport.Edge("1", "2"))
        )
        val bounds = GraphExport.bounds(scene)
        assertTrue(bounds.left < 0f && bounds.right > 400f)
        val fit = GraphExport.fit(bounds, 595f, 842f)
        assertTrue(fit.mapX(bounds.left) >= 35f)
        assertTrue(fit.mapX(bounds.right) <= 560f)
        assertEquals(842 to 595, GraphExport.pdfPageSize(scene))
        val (w, h) = GraphExport.bitmapSize(scene, maxSide = 800)
        assertTrue(maxOf(w, h) <= 800)
        assertEquals(
            "Family-Tree-2027",
            GraphExport.fileStem(scene.title, "export")
        )
        assertEquals("export", GraphExport.fileStem("///", "export"))
    }

    // ---- #16 QR payload ----

    @Test
    fun mecardAndTelParsing() {
        val mecard = QrPayload.parse(
            "MECARD:N:Mohamed,Ahmed;TEL:+201012345678;" +
                "EMAIL:a@example.com;BDAY:19900102;ORG:Acme;;"
        )
        assertEquals("Ahmed Mohamed", mecard?.name)
        assertEquals(listOf("+201012345678"), mecard?.numbers)
        assertEquals("1990-01-02", mecard?.birthday)
        assertEquals("Acme", mecard?.company)

        assertEquals(
            QrPayload.Kind.VCARD,
            QrPayload.classify("BEGIN:VCARD\nFN:X\nEND:VCARD")
        )
        assertNull(QrPayload.parse("BEGIN:VCARD\nFN:X\nEND:VCARD"))
        assertEquals(
            listOf("+201012345678"),
            QrPayload.parse("tel:+201012345678")?.numbers
        )
        assertEquals(
            QrPayload.Kind.UNKNOWN,
            QrPayload.classify("https://example.com")
        )
        assertNull(QrPayload.parse("WIFI:T:WPA;S:home;P:secret;;"))
    }

    // ---- #17 custom dates ----

    @Test
    fun customDateSanitizeUnionAndReminderIds() {
        val fields = CustomDates.sanitize(
            listOf(
                CustomDateField(1, " Wedding ", "2015-06-01", remind = true),
                CustomDateField(2, "", "2015-06-01"),
                CustomDateField(3, "Bad", "not-a-date"),
                CustomDateField(1, "Duplicate id", "2020-01-01")
            )
        )
        assertEquals(1, fields.size)
        assertEquals("Wedding", fields[0].label)
        assertEquals(-1L, CustomDates.reminderIdFor(1L))
        assertTrue(CustomDates.isCustomDateReminderId(-5L))

        val union = CustomDates.union(
            listOf(CustomDateField(1, "Wedding", "2015-06-01")),
            listOf(
                CustomDateField(1, "wedding", "2015-06-01", remind = true),
                CustomDateField(1, "Started work", "--09-15")
            )
        )
        assertEquals(2, union.size)
        assertTrue(union[0].remind)
        assertTrue(union[1].id != 1L)
    }

    @Test
    fun customDatesAppearInEventsWindowAndDedupeReminder() {
        val zone = ZoneId.of("Africa/Cairo")
        val today = LocalDate.of(2026, 12, 26)
        val events = UpcomingEvents.build(
            today = today,
            zone = zone,
            birthdays = emptyList(),
            reminders = listOf(
                UpcomingEvents.ReminderInput(
                    id = "contact-k--7",
                    kind = UpcomingEvents.Kind.REMINDER,
                    title = "Wedding · Ahmed",
                    subtitle = "Ahmed",
                    triggerAt = today.plusDays(3).atTime(9, 0)
                        .atZone(zone).toInstant().toEpochMilli(),
                    lookupKey = "k",
                    annualKey = "date:k:7"
                )
            ),
            customDates = listOf(
                UpcomingEvents.CustomDateInput(
                    contactId = 1L, lookupKey = "k", name = "Ahmed",
                    photoUri = null, initials = "A", fieldId = 7L,
                    label = "Wedding", date = "2015-12-29"
                ),
                UpcomingEvents.CustomDateInput(
                    contactId = 1L, lookupKey = "k", name = "Ahmed",
                    photoUri = null, initials = "A", fieldId = 8L,
                    label = "Far away", date = "--02-01"
                )
            )
        )
        assertEquals(1, events.size)
        assertEquals(UpcomingEvents.Kind.CUSTOM_DATE, events[0].kind)
        assertEquals("Wedding", events[0].title)
        assertEquals(3L, events[0].daysUntil)
        assertEquals(11, events[0].turningAge)
    }

    @Test
    fun customDateNextOccurrenceLeap() {
        assertEquals(
            LocalDate.of(2027, 3, 1),
            CustomDates.nextOccurrence(
                "2016-02-29", LocalDate.of(2026, 12, 26)
            )
        )
        assertNull(CustomDates.nextOccurrence("", LocalDate.now()))
    }
}
