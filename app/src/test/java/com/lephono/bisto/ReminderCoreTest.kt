package com.lephono.bisto

import com.lephono.bisto.core.ReminderCore
import com.lephono.bisto.core.Settings
import com.lephono.bisto.data.Backup
import com.lephono.bisto.data.ContactMeta
import com.lephono.bisto.data.NotesStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

/**
 * Item 6 reminders overhaul: validation (>=1 contact, future
 * date+time, real actions only), legacy migration, follow-up
 * scheduling arithmetic, the temporary-note lifecycle, and the
 * backup-v6 round-trip of the rich fields.
 */
class ReminderCoreTest {

    private val ahmed = ReminderCore.ContactRef("key-a", "Ahmed", "01001234567")
    private val sara = ReminderCore.ContactRef("key-b", "Sara", "01009876543")
    private val now = 1_700_000_000_000L

    // ---- Validation ------------------------------------------------------

    @Test
    fun saveableReminderHasNoErrors() {
        val errors = ReminderCore.validate(
            contacts = listOf(ahmed, sara),
            actions = listOf(
                ReminderCore.Action(
                    ReminderCore.ACTION_CALL, ahmed.lookupKey,
                    ahmed.name, ahmed.number
                ),
                ReminderCore.Action(
                    ReminderCore.ACTION_OPEN_CONTACT, sara.lookupKey, sara.name
                )
            ),
            triggerAt = now + 60_000L,
            now = now
        )
        assertTrue(errors.isEmpty())
    }

    @Test
    fun noContactCannotSave() {
        val errors = ReminderCore.validate(
            emptyList(), emptyList(), now + 60_000L, now
        )
        assertEquals(listOf(ReminderCore.Error.NO_CONTACT), errors)
        // A blank-key "contact" is not a contact either.
        val blank = ReminderCore.validate(
            listOf(ReminderCore.ContactRef("  ", "Ghost")),
            emptyList(), now + 60_000L, now
        )
        assertTrue(ReminderCore.Error.NO_CONTACT in blank)
    }

    @Test
    fun pastOrNowTriggerCannotSave() {
        for (trigger in listOf(now - 1, now)) {
            val errors = ReminderCore.validate(
                listOf(ahmed), emptyList(), trigger, now
            )
            assertTrue(ReminderCore.Error.TRIGGER_NOT_FUTURE in errors)
        }
    }

    @Test
    fun onlyRealActionsOnLinkedContactsWithNumbers() {
        val unsupported = ReminderCore.validate(
            listOf(ahmed),
            listOf(ReminderCore.Action("email", ahmed.lookupKey, "Ahmed")),
            now + 1, now
        )
        assertTrue(ReminderCore.Error.UNSUPPORTED_ACTION in unsupported)

        val unlinked = ReminderCore.validate(
            listOf(ahmed),
            listOf(
                ReminderCore.Action(
                    ReminderCore.ACTION_CALL, sara.lookupKey,
                    sara.name, sara.number
                )
            ),
            now + 1, now
        )
        assertTrue(ReminderCore.Error.ACTION_CONTACT_NOT_LINKED in unlinked)

        val noNumber = ReminderCore.ContactRef("key-c", "No Phone", "")
        val needsNumber = ReminderCore.validate(
            listOf(noNumber),
            listOf(
                ReminderCore.Action(
                    ReminderCore.ACTION_MESSAGE, noNumber.lookupKey, "No Phone"
                )
            ),
            now + 1, now
        )
        assertTrue(ReminderCore.Error.ACTION_NEEDS_NUMBER in needsNumber)

        // Open-contact needs no number.
        val openOnly = ReminderCore.validate(
            listOf(noNumber),
            listOf(
                ReminderCore.Action(
                    ReminderCore.ACTION_OPEN_CONTACT, noNumber.lookupKey, "No Phone"
                )
            ),
            now + 1, now
        )
        assertTrue(openOnly.isEmpty())
    }

    @Test
    fun normalizeDedupesContactsAndActions() {
        assertEquals(
            listOf(ahmed, sara),
            ReminderCore.normalizeContacts(listOf(ahmed, ahmed, sara))
        )
        val call = ReminderCore.Action(
            ReminderCore.ACTION_CALL, ahmed.lookupKey, ahmed.name, ahmed.number
        )
        assertEquals(
            listOf(call),
            ReminderCore.normalizeActions(
                listOf(call, call, ReminderCore.Action("email", ahmed.lookupKey))
            )
        )
    }

    // ---- Migration --------------------------------------------------------

    @Test
    fun legacyReminderMigratesToOwnerAsSingleContact() {
        assertEquals(
            listOf(ReminderCore.ContactRef("key-a", "Ahmed")),
            ReminderCore.contactsFor(emptyList(), "key-a", "Ahmed")
        )
        // A rich list that lost its owner gets the owner back in front,
        // so it can never become contact-less.
        assertEquals(
            listOf(ReminderCore.ContactRef("key-a", "Ahmed"), sara),
            ReminderCore.contactsFor(listOf(sara), "key-a", "Ahmed")
        )
        // A well-formed rich list is untouched.
        assertEquals(
            listOf(ahmed, sara),
            ReminderCore.contactsFor(listOf(ahmed, sara), "key-a", "Ahmed")
        )
    }

    // ---- Follow-up scheduling ---------------------------------------------

    private fun millis(
        zone: TimeZone, year: Int, month: Int, day: Int, hour: Int, minute: Int
    ): Long = Calendar.getInstance(zone).apply {
        clear()
        set(year, month - 1, day, hour, minute, 0)
    }.timeInMillis

    @Test
    fun followUpIsDaysLaterAtPickedTime() {
        val zone = TimeZone.getTimeZone("Africa/Cairo")
        val base = millis(zone, 2026, 12, 26, 10, 30)
        val followUp = ReminderCore.followUpTrigger(
            baseTriggerAt = base, now = base - 60_000L,
            days = 3, hour = 9, minute = 15, timeZone = zone
        )
        assertEquals(millis(zone, 2026, 12, 29, 9, 15), followUp)
    }

    @Test
    fun followUpFromDueReminderCountsFromNow() {
        val zone = TimeZone.getTimeZone("Africa/Cairo")
        val staleBase = millis(zone, 2026, 12, 20, 10, 30)
        val nowAt = millis(zone, 2026, 12, 26, 18, 0)
        val followUp = ReminderCore.followUpTrigger(
            baseTriggerAt = staleBase, now = nowAt,
            days = 2, hour = 10, minute = 30, timeZone = zone
        )
        assertEquals(millis(zone, 2026, 12, 28, 10, 30), followUp)
        assertTrue(followUp > nowAt)
    }

    @Test
    fun followUpKeepsWallClockAcrossDst() {
        // US spring-forward 2026: Mar 8, 02:00 -> 03:00.
        val zone = TimeZone.getTimeZone("America/New_York")
        val base = millis(zone, 2026, 3, 6, 9, 0)
        val followUp = ReminderCore.followUpTrigger(
            baseTriggerAt = base, now = base - 1,
            days = 3, hour = 9, minute = 0, timeZone = zone
        )
        assertEquals(millis(zone, 2026, 3, 9, 9, 0), followUp)
        // 3 calendar days but only 71 hours of elapsed time.
        assertEquals(71L * 60 * 60 * 1000, followUp - base)
    }

    @Test
    fun combineDayAndTimeAndFollowUpDayStart() {
        val zone = TimeZone.getTimeZone("Africa/Cairo")
        val base = millis(zone, 2026, 12, 26, 23, 45)
        assertEquals(
            millis(zone, 2026, 12, 29, 0, 0),
            ReminderCore.followUpDayStart(base, base, 3, zone)
        )
        assertEquals(
            millis(zone, 2026, 12, 29, 8, 5),
            ReminderCore.combineDayAndTime(
                millis(zone, 2026, 12, 29, 17, 0), 8, 5, zone
            )
        )
        // days is clamped to at least 1: a follow-up is never same-day.
        assertEquals(
            millis(zone, 2026, 12, 27, 0, 0),
            ReminderCore.followUpDayStart(base, base, 0, zone)
        )
    }

    // ---- Temporary note lifecycle ------------------------------------------

    private fun normalNote(id: String) = NotesStore.Note(
        id = id, title = "Mine", body = "keep me",
        createdAt = 1L, updatedAt = 2L
    )

    @Test
    fun tempNoteIdentityIsDeterministicPerReminder() {
        assertEquals("key-a|42", ReminderCore.reminderKey("key-a", 42L))
        assertEquals(
            "reminder-note:key-a|42", ReminderCore.tempNoteId("key-a", 42L)
        )
        assertEquals(
            "key-a" to 42L, ReminderCore.parseReminderKey("key-a|42")
        )
        assertEquals(null, ReminderCore.parseReminderKey("no-separator"))
        assertEquals(null, ReminderCore.parseReminderKey("|42"))
        assertEquals(null, ReminderCore.parseReminderKey("key-a|soon"))
    }

    @Test
    fun tempNoteVisibleWhileActiveAndCleanedOnCompletion() {
        val temp = NotesStore.reminderNote(
            ownerKey = "key-a", reminderId = 42L,
            reminderTitle = "Call Ahmed", text = "Ask about the contract",
            contactLookupKey = "key-a", contactName = "Ahmed",
            number = ahmed.number, now = 100L
        )
        assertTrue(NotesStore.isReminderNote(temp))
        assertEquals("key-a|42", temp.reminderKey)

        val notes = listOf(normalNote("n1"), temp)
        // While the reminder is active the temp note stays.
        assertEquals(
            notes,
            NotesStore.withoutOrphanReminderNotes(notes, setOf("key-a|42"))
        )
        // Completion removes the reminder from the active set: the temp
        // note goes, the normal note is untouched.
        assertEquals(
            listOf(normalNote("n1")),
            NotesStore.withoutOrphanReminderNotes(notes, emptySet())
        )
        assertEquals(
            listOf(temp.id),
            NotesStore.orphanReminderNoteIds(notes, emptySet())
        )
    }

    @Test
    fun normalAndCallNotesAreNeverOrphans() {
        val callNote = normalNote("call-1").copy(source = "call")
        // Even a normal note that somehow carries a reminderKey is safe:
        // only source="reminder" notes are temporary.
        val tagged = normalNote("n2").copy(reminderKey = "key-a|42")
        val notes = listOf(normalNote("n1"), callNote, tagged)
        assertTrue(NotesStore.orphanReminderNoteIds(notes, emptySet()).isEmpty())
        assertEquals(
            notes, NotesStore.withoutOrphanReminderNotes(notes, emptySet())
        )
    }

    @Test
    fun reminderNoteRebuildKeepsIdentityCreationAndPin() {
        val first = NotesStore.reminderNote(
            "key-a", 42L, "Call", "v1", "key-a", "Ahmed", ahmed.number,
            now = 100L
        ).copy(pinned = true)
        val rebuilt = NotesStore.reminderNote(
            "key-a", 42L, "Call again", "v2", "key-a", "Ahmed", ahmed.number,
            existing = first, now = 200L
        )
        assertEquals(first.id, rebuilt.id)
        assertEquals(100L, rebuilt.createdAt)
        assertEquals(200L, rebuilt.updatedAt)
        assertTrue(rebuilt.pinned)
        assertEquals("v2", rebuilt.body)
    }

    @Test
    fun notesCodecRoundTripsReminderKeyAndLegacyNotesStayNormal() {
        val temp = NotesStore.reminderNote(
            "key-a", 42L, "Call", "text", "key-a", "Ahmed", ahmed.number,
            now = 100L
        )
        val decoded = NotesStore.decode(
            NotesStore.encode(listOf(normalNote("n1"), temp))
        )
        assertEquals(listOf(normalNote("n1"), temp), decoded)

        // Pre-item-6 note JSON has no reminderKey: a normal note.
        val legacy = NotesStore.decode(
            """[{"id":"old","title":"T","body":"B","createdAt":1,""" +
                """"updatedAt":2,"pinned":false,"contactLookupKey":"key-a",""" +
                """"contactName":"Ahmed","number":"0100","source":""}]"""
        )
        assertEquals(1, legacy.size)
        assertEquals("", legacy[0].reminderKey)
        assertTrue(!NotesStore.isReminderNote(legacy[0]))
    }

    // ---- Backup v6 ----------------------------------------------------------

    @Test
    fun richReminderRoundTripsThroughBackupV6() {
        val reminder = ContactMeta.Reminder(
            id = 42L, title = "Call Ahmed", triggerAt = now + 86_400_000L,
            kind = ContactMeta.Reminder.KIND_CUSTOM, birthday = "",
            contacts = listOf(ahmed, sara),
            actions = listOf(
                ReminderCore.Action(
                    ReminderCore.ACTION_CALL, ahmed.lookupKey,
                    ahmed.name, ahmed.number
                ),
                ReminderCore.Action(
                    ReminderCore.ACTION_MESSAGE, sara.lookupKey,
                    sara.name, sara.number
                ),
                ReminderCore.Action(
                    ReminderCore.ACTION_OPEN_CONTACT, sara.lookupKey, sara.name
                )
            ),
            noteText = "Ask about the contract"
        )
        val temp = NotesStore.reminderNote(
            "key-a", 42L, "Call Ahmed", "Ask about the contract",
            "key-a", "Ahmed", ahmed.number, now = 100L
        )
        val text = Backup.exportFull(
            settings = Settings(),
            styles = emptyMap(),
            groups = emptyList(),
            membership = emptyMap(),
            contacts = emptyList(),
            messages = emptyList(),
            blocklist = emptyList(),
            notes = Backup.BackupNotes(notes = listOf(temp)),
            appData = Backup.BackupAppData(
                contactMeta = mapOf(
                    "key-a" to ContactMeta.Meta(
                        reminders = listOf(reminder), contactName = "Ahmed"
                    )
                )
            )
        )
        assertTrue(text.contains("\"version\": 6"))
        val restored = Backup.parse(text)
        assertEquals(
            listOf(reminder),
            restored.appData?.contactMeta?.get("key-a")?.reminders
        )
        assertEquals(listOf(temp), restored.notes.notes)
    }

    @Test
    fun legacyReminderInBackupParsesWithEmptyRichFields() {
        val v6 = """
            {"format":"lephono-backup","version":6,
             "sections":["settings","appData"],
             "settings":{},"styles":[],"groups":[],
             "appData":{"contactMeta":{"key-a":{
               "hidden":false,"name":"Ahmed","fields":[],"relations":[],
               "reminders":[{"id":7,"t":"Old","at":5000,"kind":"custom","b":""}],
               "ring":"","ringTitle":""}}}}
        """.trimIndent()
        val restored = Backup.parse(v6)
        val reminder = restored.appData?.contactMeta?.get("key-a")
            ?.reminders?.single()
        assertEquals(7L, reminder?.id)
        assertEquals("Old", reminder?.title)
        assertTrue(reminder?.contacts?.isEmpty() == true)
        assertTrue(reminder?.actions?.isEmpty() == true)
        assertEquals("", reminder?.noteText)
        // ...and reads back as a one-contact reminder for its owner.
        assertEquals(
            listOf(ReminderCore.ContactRef("key-a", "Ahmed")),
            ReminderCore.contactsFor(
                reminder?.contacts ?: emptyList(), "key-a", "Ahmed"
            )
        )
    }
}
