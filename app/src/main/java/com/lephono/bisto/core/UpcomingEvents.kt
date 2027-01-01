package com.lephono.bisto.core

import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * Pure upcoming-events logic for Recent > Events (1.9.23 item 1): merge
 * contact birthdays with contact/call reminders into one chronological
 * list. Android stores (contacts provider, ContactMeta, RecentActivityLog)
 * are read by the UI layer and handed in as plain inputs, so ordering,
 * next-occurrence and de-duplication rules are unit-testable.
 */
object UpcomingEvents {

    /**
     * Recent > Events window (1.9.24 item 1): only events due today or
     * within this many days are listed. Overdue reminders are the one
     * exception — see [build].
     */
    const val WINDOW_DAYS: Long = 7

    enum class Kind { BIRTHDAY, REMINDER, CALL_REMINDER, CUSTOM_DATE }

    data class BirthdayInput(
        val contactId: Long,
        val lookupKey: String,
        val name: String,
        val photoUri: String?,
        val initials: String,
        /** Stored value: YYYY-MM-DD or --MM-DD (see [Birthday]). */
        val birthday: String
    )

    /**
     * Item 17: one anniversary / custom date field of one contact.
     * [date] is the stored YYYY-MM-DD / --MM-DD value; the event is
     * its next yearly occurrence inside the window, titled by the
     * owner's [label] with the contact name as subtitle.
     */
    data class CustomDateInput(
        val contactId: Long,
        val lookupKey: String,
        val name: String,
        val photoUri: String?,
        val initials: String,
        /** Stable field id (CustomDateField.id) for de-duplication. */
        val fieldId: Long,
        val label: String,
        val date: String
    )

    data class ReminderInput(
        /** Stable unique id across both reminder stores, e.g. "call-42". */
        val id: String,
        val kind: Kind,
        val title: String,
        /** Who / number line under the title; may be blank. */
        val subtitle: String,
        val triggerAt: Long,
        val contactId: Long? = null,
        val lookupKey: String = "",
        val number: String = "",
        val photoUri: String? = null,
        val initials: String = "#",
        /**
         * True for the yearly birthday reminder ContactMeta arms beside a
         * birthday: when the birthday itself is listed for the same day,
         * the reminder is the same event and must not appear twice.
         */
        val isBirthdayReminder: Boolean = false,
        /**
         * Item 17: identity of the annual event this reminder belongs
         * to — "birthday:<lookupKey>" or "date:<lookupKey>:<fieldId>".
         * When that event itself is listed for the same day, the
         * reminder is the same event and must not appear twice.
         * Blank = an ordinary one-shot reminder.
         */
        val annualKey: String = ""
    )

    data class Event(
        val id: String,
        val kind: Kind,
        val title: String,
        val subtitle: String,
        val date: LocalDate,
        /** Sort instant; birthdays sort at 09:00, like their reminder. */
        val sortMillis: Long,
        /** Reminder trigger instant; null for birthdays (all-day). */
        val triggerAt: Long?,
        val daysUntil: Long,
        /** Age the contact turns on [date]; null when the year is unknown. */
        val turningAge: Int?,
        val contactId: Long?,
        val lookupKey: String,
        val number: String,
        val photoUri: String?,
        val initials: String
    )

    /**
     * Next occurrence of a birthday on or after [today]. A 29 Feb
     * birthday falls on 1 Mar in non-leap years, matching [Birthday.ageOn]
     * and the reminder scheduler. Null when the value does not parse.
     */
    fun nextBirthdayDate(birthday: String, today: LocalDate): LocalDate? {
        val parts = Birthday.parse(birthday) ?: return null
        fun inYear(year: Int): LocalDate = try {
            LocalDate.of(year, parts.month, parts.day)
        } catch (t: Throwable) {
            // Only 29 Feb can fail: it is observed on 1 Mar that year.
            LocalDate.of(year, 3, 1)
        }
        val thisYear = inYear(today.year)
        return if (thisYear.isBefore(today)) inYear(today.year + 1) else thisYear
    }

    /**
     * Merged events for the next [WINDOW_DAYS] days, soonest first,
     * capped at [limit]. A birthday contributes its next occurrence
     * only when that falls today or within [WINDOW_DAYS] days; a
     * reminder due more than [WINDOW_DAYS] days out is likewise left
     * for later. Overdue reminders stay listed however old they are:
     * a stored reminder is still active (it remains stored as due
     * until completed, deleted or followed up), so it needs attention
     * rather than silently vanishing. The exception is an overdue
     * birthday reminder: the birthday has passed and the reminder
     * re-arms for next year, so listing it would duplicate a past
     * event forever.
     */
    fun build(
        today: LocalDate,
        zone: ZoneId,
        birthdays: List<BirthdayInput>,
        reminders: List<ReminderInput>,
        limit: Int = 100,
        customDates: List<CustomDateInput> = emptyList()
    ): List<Event> {
        val out = ArrayList<Event>()

        val seenContacts = HashSet<String>()
        for (input in birthdays) {
            if (input.lookupKey.isNotBlank() && !seenContacts.add(input.lookupKey)) {
                continue
            }
            val date = nextBirthdayDate(input.birthday, today) ?: continue
            if (ChronoUnit.DAYS.between(today, date) > WINDOW_DAYS) continue
            val birthYear = Birthday.parse(input.birthday)?.year
            out.add(
                Event(
                    id = "birthday-" + input.lookupKey.ifBlank {
                        input.contactId.toString()
                    },
                    kind = Kind.BIRTHDAY,
                    title = input.name,
                    subtitle = "",
                    date = date,
                    sortMillis = date.atTime(9, 0).atZone(zone)
                        .toInstant().toEpochMilli(),
                    triggerAt = null,
                    daysUntil = ChronoUnit.DAYS.between(today, date),
                    turningAge = birthYear?.let { date.year - it }
                        ?.takeIf { it > 0 },
                    contactId = input.contactId,
                    lookupKey = input.lookupKey,
                    number = "",
                    photoUri = input.photoUri,
                    initials = input.initials
                )
            )
        }

        val seenCustomDates = HashSet<String>()
        for (input in customDates) {
            val identity = input.lookupKey + ":" + input.fieldId
            if (!seenCustomDates.add(identity)) continue
            val date = nextBirthdayDate(input.date, today) ?: continue
            val daysUntil = ChronoUnit.DAYS.between(today, date)
            if (daysUntil > WINDOW_DAYS) continue
            val startYear = Birthday.parse(input.date)?.year
            out.add(
                Event(
                    id = "customdate-" + identity,
                    kind = Kind.CUSTOM_DATE,
                    title = input.label.ifBlank { input.name },
                    subtitle = input.name,
                    date = date,
                    sortMillis = date.atTime(9, 0).atZone(zone)
                        .toInstant().toEpochMilli(),
                    triggerAt = null,
                    daysUntil = daysUntil,
                    turningAge = startYear?.let { date.year - it }
                        ?.takeIf { it > 0 },
                    contactId = input.contactId,
                    lookupKey = input.lookupKey,
                    number = "",
                    photoUri = input.photoUri,
                    initials = input.initials
                )
            )
        }

        val birthdayDays = out
            .filter { it.kind == Kind.BIRTHDAY }
            .map { it.lookupKey to it.date }
            .toSet()
        // Annual events listed above, by reminder identity + day.
        val annualDays = HashSet<Pair<String, LocalDate>>()
        for (event in out) {
            when (event.kind) {
                Kind.BIRTHDAY -> annualDays.add(
                    ("birthday:" + event.lookupKey) to event.date
                )
                Kind.CUSTOM_DATE -> annualDays.add(
                    ("date:" + event.id.removePrefix("customdate-")) to
                        event.date
                )
                else -> Unit
            }
        }
        val seenReminders = HashSet<String>()
        for (input in reminders) {
            if (!seenReminders.add(input.id)) continue
            val date = java.time.Instant.ofEpochMilli(input.triggerAt)
                .atZone(zone).toLocalDate()
            val daysUntil = ChronoUnit.DAYS.between(today, date)
            if (daysUntil > WINDOW_DAYS) continue
            val annual = input.isBirthdayReminder ||
                input.annualKey.isNotBlank()
            if (daysUntil < 0 && annual) continue
            if (input.isBirthdayReminder &&
                (input.lookupKey to date) in birthdayDays
            ) {
                continue
            }
            if (input.annualKey.isNotBlank() &&
                (input.annualKey to date) in annualDays
            ) {
                continue
            }
            out.add(
                Event(
                    id = "reminder-" + input.id,
                    kind = input.kind,
                    title = input.title,
                    subtitle = input.subtitle,
                    date = date,
                    sortMillis = input.triggerAt,
                    triggerAt = input.triggerAt,
                    daysUntil = daysUntil,
                    turningAge = null,
                    contactId = input.contactId,
                    lookupKey = input.lookupKey,
                    number = input.number,
                    photoUri = input.photoUri,
                    initials = input.initials
                )
            )
        }

        return out
            .sortedWith(
                compareBy<Event> { it.sortMillis }
                    .thenBy { it.kind.ordinal }
                    .thenBy { it.title.lowercase() }
                    .thenBy { it.id }
            )
            .take(limit.coerceAtLeast(0))
    }
}
