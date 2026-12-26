package com.lephono.bisto

import com.lephono.bisto.core.UpcomingEvents
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UpcomingEventsTest {

    private val zone: ZoneId = ZoneId.of("Africa/Cairo")
    private val today: LocalDate = LocalDate.of(2026, 12, 26)

    private fun millis(date: LocalDate, hour: Int, minute: Int = 0): Long =
        date.atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()

    private fun birthday(
        key: String,
        value: String,
        name: String = key
    ) = UpcomingEvents.BirthdayInput(
        contactId = key.hashCode().toLong(),
        lookupKey = key,
        name = name,
        photoUri = null,
        initials = "X",
        birthday = value
    )

    private fun reminder(
        id: String,
        triggerAt: Long,
        kind: UpcomingEvents.Kind = UpcomingEvents.Kind.REMINDER,
        lookupKey: String = "",
        isBirthdayReminder: Boolean = false
    ) = UpcomingEvents.ReminderInput(
        id = id,
        kind = kind,
        title = id,
        subtitle = "",
        triggerAt = triggerAt,
        lookupKey = lookupKey,
        isBirthdayReminder = isBirthdayReminder
    )

    @Test
    fun nextBirthdayTodayTomorrowAndYearWrap() {
        assertEquals(
            today, UpcomingEvents.nextBirthdayDate("1990-12-26", today)
        )
        assertEquals(
            today.plusDays(1),
            UpcomingEvents.nextBirthdayDate("--12-27", today)
        )
        assertEquals(
            LocalDate.of(2027, 1, 5),
            UpcomingEvents.nextBirthdayDate("2000-01-05", today)
        )
        assertNull(UpcomingEvents.nextBirthdayDate("", today))
        assertNull(UpcomingEvents.nextBirthdayDate("not-a-date", today))
    }

    @Test
    fun leapDayBirthdayFallsOnMarchFirstInNonLeapYears() {
        assertEquals(
            LocalDate.of(2027, 3, 1),
            UpcomingEvents.nextBirthdayDate("2000-02-29", today)
        )
        assertEquals(
            LocalDate.of(2028, 2, 29),
            UpcomingEvents.nextBirthdayDate(
                "2000-02-29", LocalDate.of(2027, 3, 2)
            )
        )
    }

    @Test
    fun turningAgeOnlyWhenYearKnown() {
        val events = UpcomingEvents.build(
            today, zone,
            birthdays = listOf(
                birthday("a", "1990-12-26"),
                birthday("b", "--12-27")
            ),
            reminders = emptyList()
        )
        assertEquals(36, events[0].turningAge)
        assertEquals(0L, events[0].daysUntil)
        assertNull(events[1].turningAge)
        assertEquals(1L, events[1].daysUntil)
    }

    @Test
    fun remindersFromStartOfTodayKeptOlderDropped() {
        val events = UpcomingEvents.build(
            today, zone,
            birthdays = emptyList(),
            reminders = listOf(
                reminder("earlier-today", millis(today, 7)),
                reminder("yesterday", millis(today.minusDays(1), 23)),
                reminder("tomorrow", millis(today.plusDays(1), 9))
            )
        )
        assertEquals(
            listOf("earlier-today", "tomorrow"), events.map { it.title }
        )
    }

    @Test
    fun birthdayReminderDoesNotDuplicateBirthdayCard() {
        val events = UpcomingEvents.build(
            today, zone,
            birthdays = listOf(birthday("a", "1990-12-27")),
            reminders = listOf(
                reminder(
                    "bday-a", millis(today.plusDays(1), 9),
                    lookupKey = "a", isBirthdayReminder = true
                ),
                // Same flag but no matching birthday card: still shown.
                reminder(
                    "bday-orphan", millis(today.plusDays(2), 9),
                    lookupKey = "ghost", isBirthdayReminder = true
                )
            )
        )
        assertEquals(2, events.size)
        assertEquals(UpcomingEvents.Kind.BIRTHDAY, events[0].kind)
        assertEquals("bday-orphan", events[1].title)
    }

    @Test
    fun mergedChronologicallyWithDuplicatesRemovedAndLimit() {
        val events = UpcomingEvents.build(
            today, zone,
            birthdays = listOf(
                birthday("a", "1990-12-28"),
                birthday("a", "1990-12-28")
            ),
            reminders = listOf(
                reminder(
                    "call-1", millis(today.plusDays(1), 18),
                    kind = UpcomingEvents.Kind.CALL_REMINDER
                ),
                reminder(
                    "call-1", millis(today.plusDays(1), 18),
                    kind = UpcomingEvents.Kind.CALL_REMINDER
                ),
                reminder("later", millis(today.plusDays(10), 9))
            ),
            limit = 2
        )
        assertEquals(2, events.size)
        assertEquals("call-1", events[0].title)
        assertEquals(UpcomingEvents.Kind.BIRTHDAY, events[1].kind)
    }
}
