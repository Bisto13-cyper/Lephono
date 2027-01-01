package com.lephono.bisto.core

import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * Item 17 (1.9.28): anniversaries / custom date fields on a contact —
 * a user label plus a date ("Wedding", "Started work", …), several per
 * contact. Stored Lephono-locally in ContactMeta (the provider Event
 * row only has birthday/anniversary/custom types with no label the
 * owner controls, and several sync adapters drop them), so the label,
 * the year-optional form and the reminder flag all survive exactly.
 *
 * [date] uses the same stored form as birthdays: `YYYY-MM-DD` when the
 * year is known, `--MM-DD` when it is not (see [Birthday]). The event
 * recurs yearly on that month/day; a 29 Feb date is observed on
 * 1 Mar in non-leap years, matching birthdays everywhere else.
 */
data class CustomDateField(
    /** Stable per-contact id (positive); the reminder id derives from it. */
    val id: Long,
    val label: String,
    val date: String,
    /** Arm a yearly 09:00 reminder (ContactMeta KIND_ANNIVERSARY). */
    val remind: Boolean = false
)

object CustomDates {

    /**
     * Reminder id for a custom date's yearly reminder. Negative, so it
     * can never collide with a user reminder (ids are epoch millis) or
     * a birthday reminder, and re-saving the same field re-arms the
     * same alarm instead of stacking a second one.
     */
    fun reminderIdFor(customDateId: Long): Long =
        -customDateId.coerceAtLeast(1L)

    /** True when [reminderId] belongs to a custom-date reminder. */
    fun isCustomDateReminderId(reminderId: Long): Boolean = reminderId < 0

    /**
     * Keep only usable fields: a non-blank label and a date that
     * parses. Labels are trimmed; duplicate ids keep the first, so a
     * hand-edited backup cannot create two fields fighting over one
     * reminder alarm. Order is the owner's order, preserved.
     */
    fun sanitize(fields: List<CustomDateField>): List<CustomDateField> {
        val seen = HashSet<Long>()
        val out = ArrayList<CustomDateField>()
        for (field in fields) {
            val label = field.label.trim()
            val date = field.date.trim()
            if (label.isEmpty() || Birthday.parse(date) == null) continue
            if (!seen.add(field.id)) continue
            out.add(field.copy(label = label, date = date))
        }
        return out
    }

    /** Next occurrence on or after [today]; null when unparseable. */
    fun nextOccurrence(date: String, today: LocalDate): LocalDate? =
        UpcomingEvents.nextBirthdayDate(date, today)

    /** Whole years completed on [occurrence]; null when year unknown. */
    fun yearsOn(date: String, occurrence: LocalDate): Int? {
        val year = Birthday.parse(date)?.year ?: return null
        return (occurrence.year - year).takeIf { it > 0 }
    }

    /** Days from [today] to the next occurrence; null when unparseable. */
    fun daysUntil(date: String, today: LocalDate): Long? =
        nextOccurrence(date, today)?.let { ChronoUnit.DAYS.between(today, it) }

    /**
     * Union for duplicate merge / backup restore: same label + date is
     * the same anniversary (the reminder flag ORs, the first id wins);
     * anything else from both sides is kept, [first] order first.
     */
    fun union(
        first: List<CustomDateField>,
        second: List<CustomDateField>
    ): List<CustomDateField> {
        val out = sanitize(first).toMutableList()
        val usedIds = out.map { it.id }.toMutableSet()
        // Sanitize field by field: two distinct anniversaries from the
        // other contact may share an id there; sanitize(second) would
        // drop the second before the renumber below can keep both.
        for (field in second.flatMap { sanitize(listOf(it)) }) {
            val index = out.indexOfFirst {
                it.label.equals(field.label, ignoreCase = true) &&
                    it.date == field.date
            }
            if (index >= 0) {
                if (field.remind && !out[index].remind) {
                    out[index] = out[index].copy(remind = true)
                }
            } else {
                // A colliding id from the other contact must not steal
                // this contact's reminder alarm: renumber above the max.
                val id = if (field.id in usedIds) {
                    (usedIds.maxOrNull() ?: 0L) + 1L
                } else {
                    field.id
                }
                usedIds.add(id)
                out.add(field.copy(id = id))
            }
        }
        return out
    }
}
