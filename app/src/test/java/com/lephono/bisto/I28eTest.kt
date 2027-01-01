package com.lephono.bisto

import com.lephono.bisto.core.ActivityReportCore
import com.lephono.bisto.core.CallRow
import com.lephono.bisto.core.ConversationExportCore
import com.lephono.bisto.core.NoteFoldersCore
import com.lephono.bisto.core.NoteTemplatesCore
import com.lephono.bisto.core.ReminderCore
import com.lephono.bisto.core.ScheduledSmsCore
import com.lephono.bisto.core.SmsMessage
import com.lephono.bisto.data.NotesStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

/**
 * 1.9.28 batch E pure logic: #25 recurrence, #28 report periods +
 * aggregation, #30 template placement, #27 folders, #19 scheduled
 * SMS rules, #21 export ordering/direction.
 */
class I28eTest {

    private val utc: TimeZone = TimeZone.getTimeZone("UTC")

    private fun at(
        year: Int, month: Int, day: Int, hour: Int = 9, minute: Int = 0
    ): Long = Calendar.getInstance(utc).apply {
        set(year, month - 1, day, hour, minute, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    // ---- #25 recurrence -------------------------------------------------

    @Test
    fun dailyAdvanceSkipsMissedOccurrences() {
        val trigger = at(2027, 1, 1)
        // Completed 3.5 days late: next is Jan 5 09:00, not Jan 2.
        val next = ReminderCore.nextOccurrence(
            trigger, ReminderCore.Recurrence.DAILY,
            now = at(2027, 1, 4, 21), timeZone = utc
        )
        assertEquals(at(2027, 1, 5), next)
    }

    @Test
    fun completingEarlyStillAdvancesOneOccurrence() {
        val trigger = at(2027, 1, 10)
        val next = ReminderCore.nextOccurrence(
            trigger, ReminderCore.Recurrence.WEEKLY,
            now = at(2027, 1, 3), timeZone = utc
        )
        assertEquals(at(2027, 1, 17), next)
    }

    @Test
    fun monthlyAnchorDoesNotDrift() {
        // Jan 31 -> Feb 28 -> Mar 31 (anchor day 31 preserved).
        val feb = ReminderCore.nextOccurrence(
            at(2027, 1, 31), ReminderCore.Recurrence.MONTHLY,
            now = at(2027, 1, 31, 10), anchorDay = 31, timeZone = utc
        )
        assertEquals(at(2027, 2, 28), feb)
        val mar = ReminderCore.nextOccurrence(
            feb!!, ReminderCore.Recurrence.MONTHLY,
            now = at(2027, 2, 28, 10), anchorDay = 31, timeZone = utc
        )
        assertEquals(at(2027, 3, 31), mar)
    }

    @Test
    fun yearlyLeapDayReturnsInLeapYears() {
        val next = ReminderCore.nextOccurrence(
            at(2028, 2, 29), ReminderCore.Recurrence.YEARLY,
            now = at(2028, 3, 1), anchorDay = 29, anchorMonth = 2,
            timeZone = utc
        )
        assertEquals(at(2029, 2, 28), next)
        val leapAgain = ReminderCore.nextOccurrence(
            at(2031, 2, 28), ReminderCore.Recurrence.YEARLY,
            now = at(2031, 3, 1), anchorDay = 29, anchorMonth = 2,
            timeZone = utc
        )
        assertEquals(at(2032, 2, 29), leapAgain)
    }

    @Test
    fun seriesEndStopsAdvancement() {
        val end = at(2027, 1, 3, 23, 59)
        // Next occurrence Jan 3 counts (at/before end)...
        assertEquals(
            at(2027, 1, 3),
            ReminderCore.nextOccurrence(
                at(2027, 1, 2), ReminderCore.Recurrence.DAILY,
                now = at(2027, 1, 2, 10), seriesEndAt = end,
                timeZone = utc
            )
        )
        // ...Jan 4 would pass the end: series is exhausted.
        assertNull(
            ReminderCore.nextOccurrence(
                at(2027, 1, 3), ReminderCore.Recurrence.DAILY,
                now = at(2027, 1, 3, 10), seriesEndAt = end,
                timeZone = utc
            )
        )
        assertEquals(
            ReminderCore.Completion.End,
            ReminderCore.completion(
                at(2027, 1, 3), ReminderCore.Recurrence.DAILY,
                now = at(2027, 1, 3, 10), seriesEndAt = end,
                timeZone = utc
            )
        )
    }

    @Test
    fun oneShotCompletionEnds() {
        assertEquals(
            ReminderCore.Completion.End,
            ReminderCore.completion(
                at(2027, 1, 1), ReminderCore.Recurrence.NONE,
                now = at(2027, 1, 2), timeZone = utc
            )
        )
        assertEquals(
            ReminderCore.Recurrence.NONE,
            ReminderCore.Recurrence.fromStored("fortnightly")
        )
    }

    // ---- #28 activity report --------------------------------------------

    @Test
    fun freeIntervalPeriodsTileWithoutGaps() {
        val start = at(2027, 1, 1)
        // Every 10 days: Jan 1 -> Jan 11 -> Jan 21.
        assertEquals(
            at(2027, 1, 11),
            ActivityReportCore.periodEnd(start, 10, utc)
        )
        val elapsed = ActivityReportCore.elapsedPeriods(
            start, 10, now = at(2027, 1, 25), timeZone = utc
        )
        assertEquals(
            listOf(
                ActivityReportCore.Period(at(2027, 1, 1), at(2027, 1, 11)),
                ActivityReportCore.Period(at(2027, 1, 11), at(2027, 1, 21))
            ),
            elapsed
        )
        assertEquals(
            at(2027, 1, 21),
            ActivityReportCore.currentPeriodStart(
                start, 10, at(2027, 1, 25), utc
            )
        )
        // Not yet elapsed: nothing to generate.
        assertTrue(
            ActivityReportCore.elapsedPeriods(
                start, 10, now = at(2027, 1, 10), timeZone = utc
            ).isEmpty()
        )
    }

    @Test
    fun catchUpMergesBeyondCap() {
        val start = at(2027, 1, 1)
        val elapsed = ActivityReportCore.elapsedPeriods(
            start, 1, now = at(2027, 3, 1), timeZone = utc
        )
        assertEquals(
            ActivityReportCore.MAX_CATCH_UP_PERIODS, elapsed.size
        )
        // Tiling preserved: each period starts where the last ended.
        for (i in 1 until elapsed.size) {
            assertEquals(elapsed[i - 1].end, elapsed[i].start)
        }
        assertEquals(start, elapsed.first().start)
    }

    @Test
    fun reportAggregationCountsPeriodOnly() {
        val period = ActivityReportCore.Period(
            at(2027, 1, 1), at(2027, 1, 11)
        )
        fun call(
            number: String, name: String?, date: Long,
            duration: Long, type: Int
        ) = CallRow(
            id = date, number = number, name = name, date = date,
            duration = duration, type = type, isNew = false,
            normalized = number
        )
        val calls = listOf(
            call("01001234567", "Ahmed", at(2027, 1, 2), 120, 1),
            call("+201001234567", null, at(2027, 1, 3), 60, 2),
            call("01009876543", "Sara", at(2027, 1, 4), 0, 3),
            // Outside the period: ignored.
            call("01001234567", "Ahmed", at(2027, 2, 1), 999, 1)
        )
        fun sms(address: String, date: Long, type: Int) = SmsMessage(
            id = date, threadId = 1, address = address, body = "x",
            date = date, type = type
        )
        val messages = listOf(
            sms("01001234567", at(2027, 1, 2), 1),
            sms("01001234567", at(2027, 1, 2), 2),
            sms("01009876543", at(2027, 1, 5), 2),
            sms("01009876543", at(2027, 3, 5), 1)
        )
        val report = ActivityReportCore.aggregate(
            id = "r1", period = period, intervalDays = 10,
            generatedAt = at(2027, 1, 11), calls = calls,
            messages = messages
        )
        assertEquals(3, report.callsTotal)
        assertEquals(1, report.callsIncoming)
        assertEquals(1, report.callsOutgoing)
        assertEquals(1, report.callsMissed)
        assertEquals(180L, report.talkSeconds)
        assertEquals(1, report.messagesIncoming)
        assertEquals(2, report.messagesOutgoing)
        // Ahmed's two number forms group into one top contact.
        assertEquals("Ahmed", report.topContacts.first().name)
        assertEquals(2, report.topContacts.first().calls)
        assertEquals(2, report.topContacts.first().messages)
        assertEquals(180L, report.topContacts.first().talkSeconds)
    }

    // ---- #30 templates ----------------------------------------------------

    private val callTemplate = NoteTemplatesCore.Template(
        id = "t1",
        name = "Call",
        titleTemplate = "Call with {{contact}}",
        bodyTemplate = "## Summary\n{{summary}}\n\n" +
            "## Next steps\n{{next}}\n\nDate: {{date}}"
    )

    @Test
    fun placementTargetsCoverFieldsSectionsTitleEnd() {
        val targets = NoteTemplatesCore.placementTargets(callTemplate)
        assertEquals(
            listOf(
                NoteTemplatesCore.Target.Placeholder("summary"),
                NoteTemplatesCore.Target.Placeholder("next"),
                NoteTemplatesCore.Target.UnderSection("Summary"),
                NoteTemplatesCore.Target.UnderSection("Next steps"),
                NoteTemplatesCore.Target.Title,
                NoteTemplatesCore.Target.EndOfNote
            ),
            targets
        )
    }

    @Test
    fun textLandsExactlyInChosenPlaceholder() {
        val filled = NoteTemplatesCore.applyPlacement(
            callTemplate,
            NoteTemplatesCore.Target.Placeholder("next"),
            "Send the contract",
            knownValues = mapOf(
                "contact" to "Ahmed", "date" to "2027-01-01"
            )
        )
        assertEquals("Call with Ahmed", filled.title)
        assertTrue(filled.body.contains("## Next steps\nSend the contract"))
        // The other placeholder is removed, text appears exactly once.
        assertTrue(!filled.body.contains("{{"))
        assertEquals(
            1, filled.body.split("Send the contract").size - 1
        )
        assertTrue(filled.body.contains("Date: 2027-01-01"))
    }

    @Test
    fun textLandsUnderChosenSection() {
        val filled = NoteTemplatesCore.applyPlacement(
            callTemplate,
            NoteTemplatesCore.Target.UnderSection("Summary"),
            "Agreed on price",
            knownValues = mapOf("contact" to "Sara", "date" to "2027-01-02")
        )
        val lines = filled.body.lines()
        val summaryIndex = lines.indexOf("## Summary")
        assertEquals("Agreed on price", lines[summaryIndex + 1])
        assertTrue(!filled.body.contains("{{"))
    }

    @Test
    fun placementTitleAndEnd() {
        val titled = NoteTemplatesCore.applyPlacement(
            callTemplate, NoteTemplatesCore.Target.Title, "urgent",
            knownValues = mapOf("contact" to "Ahmed", "date" to "2027-01-01")
        )
        assertEquals("Call with Ahmed — urgent", titled.title)
        val ended = NoteTemplatesCore.applyPlacement(
            callTemplate, NoteTemplatesCore.Target.EndOfNote, "PS: call back",
            knownValues = mapOf("contact" to "Ahmed", "date" to "2027-01-01")
        )
        assertTrue(ended.body.endsWith("PS: call back"))
    }

    @Test
    fun instantiateFillsFieldsAndKnown() {
        val filled = NoteTemplatesCore.instantiate(
            callTemplate,
            knownValues = mapOf("contact" to "Ahmed", "date" to "2027-01-01"),
            fieldValues = mapOf("summary" to "Talked", "next" to "Meet")
        )
        assertEquals("Call with Ahmed", filled.title)
        assertTrue(filled.body.contains("## Summary\nTalked"))
        assertTrue(filled.body.contains("## Next steps\nMeet"))
    }

    // ---- #27 folders ------------------------------------------------------

    private fun note(
        id: String, folderId: String, pinned: Boolean, updatedAt: Long
    ) = NotesStore.Note(
        id = id, title = id, body = "", createdAt = updatedAt,
        updatedAt = updatedAt, pinned = pinned,
        contactLookupKey = "key-$id", contactName = "C$id",
        folderId = folderId
    )

    @Test
    fun folderViewKeepsPinnedOnTopAndLinksIntact() {
        val folders = listOf(NoteFoldersCore.Folder("f1", "Work", 1))
        val notes = listOf(
            note("a", "f1", pinned = false, updatedAt = 300),
            note("b", "f1", pinned = true, updatedAt = 100),
            note("c", "", pinned = true, updatedAt = 400),
            note("d", "deleted-folder", pinned = false, updatedAt = 200)
        )
        val work = NoteFoldersCore.visible(notes, folders, "f1")
        assertEquals(listOf("b", "a"), work.map { it.id })
        // Orphaned folder id reads as unfiled, never vanishes.
        val unfiled = NoteFoldersCore.visible(
            notes, folders, NoteFoldersCore.NO_FOLDER
        )
        assertEquals(listOf("c", "d"), unfiled.map { it.id })
        // Assigning a folder preserves the contact link + pin.
        val moved = NoteFoldersCore.assign(notes[2], "f1")
        assertEquals("key-c", moved.contactLookupKey)
        assertTrue(moved.pinned)
        assertEquals("f1", moved.folderId)
        val counts = NoteFoldersCore.counts(notes, folders)
        assertEquals(2, counts["f1"])
        assertEquals(2, counts[NoteFoldersCore.NO_FOLDER])
    }

    // ---- #19 scheduled SMS ------------------------------------------------

    @Test
    fun scheduledSmsValidationAndSimMapping() {
        assertTrue(
            ScheduledSmsCore.validate(
                "0100", "hi", triggerAt = 2000, now = 1000
            ).isEmpty()
        )
        assertEquals(
            listOf(ScheduledSmsCore.Error.TRIGGER_NOT_FUTURE),
            ScheduledSmsCore.validate("0100", "hi", 1000, 1000)
        )
        assertNull(
            ScheduledSmsCore.senderSubscriptionId(
                ScheduledSmsCore.SIM_DEFAULT_SETTING
            )
        )
        assertEquals(
            -1,
            ScheduledSmsCore.senderSubscriptionId(
                ScheduledSmsCore.SIM_SYSTEM
            )
        )
        assertEquals(7, ScheduledSmsCore.senderSubscriptionId(7))
    }

    @Test
    fun staleSendingBecomesFailedNeverResent() {
        val item = ScheduledSmsCore.ScheduledSms(
            id = "s1", address = "0100", body = "hi",
            triggerAt = 1000, createdAt = 0,
            state = ScheduledSmsCore.State.SENDING, attemptedAt = 1000
        )
        val stale = ScheduledSmsCore.staleSending(
            listOf(item), now = 1000 + 16 * 60 * 1000L
        )
        assertEquals(1, stale.size)
        assertEquals(ScheduledSmsCore.State.FAILED, stale.first().state)
        assertTrue(
            ScheduledSmsCore.due(stale, now = Long.MAX_VALUE).isEmpty()
        )
    }

    // ---- #21 export ---------------------------------------------------------

    @Test
    fun exportIsChronologicalWithDirection() {
        fun sms(id: Long, date: Long, type: Int, body: String) =
            SmsMessage(
                id = id, threadId = 1, address = "0100",
                body = body, date = date, type = type
            )
        val labels = ConversationExportCore.Labels(
            title = "Chat", exportedAt = "now", messageCount = "3",
            incoming = "Ahmed", outgoing = "Me",
            draft = "Draft", failed = "Failed"
        )
        val text = ConversationExportCore.text(
            listOf(
                sms(3, 3000, 2, "third"),
                sms(1, 1000, 1, "first"),
                sms(2, 2000, 5, "second")
            ),
            labels, formatTime = { it.toString() }
        )
        val first = text.indexOf("[Ahmed · 1000]")
        val second = text.indexOf("[Failed · 2000]")
        val third = text.indexOf("[Me · 3000]")
        assertTrue(first in 0 until second)
        assertTrue(second < third)
        assertEquals(
            "Ahmed-0100",
            ConversationExportCore.fileStem("Ahmed / 0100", "")
        )
    }
}
