package com.lephono.bisto.core

import java.util.Calendar
import java.util.TimeZone

/**
 * Pure logic for the reminders overhaul (item 6, 1.9.23-debug).
 *
 * A rich reminder lives on its primary (first) contact in
 * [com.lephono.bisto.data.ContactMeta] — the store that already has
 * AlarmManager scheduling, boot re-arming and backup-v6 coverage — and
 * carries every linked contact, its optional actions and its optional
 * temporary note text with it. This file holds the rules that must not
 * drift between the editor UI, the store and the tests:
 *
 *  - a reminder needs at least one contact and a future date+time;
 *  - actions are only the ones Lephono can really perform (call,
 *    message, open contact), each aimed at one of the linked contacts;
 *  - a follow-up ("remind again") is N days after the later of the
 *    original trigger and now, at a user-picked time of day;
 *  - legacy reminders (stored before contacts/actions existed) read as
 *    a one-contact reminder for their owner, unchanged on disk until
 *    the user next saves them.
 */
object ReminderCore {

    /** One linked contact: lookup key + display snapshot + primary number. */
    data class ContactRef(
        val lookupKey: String,
        val name: String = "",
        val number: String = ""
    )

    /**
     * One optional action. [kind] is [ACTION_CALL], [ACTION_MESSAGE] or
     * [ACTION_OPEN_CONTACT]; [lookupKey]/[name]/[number] snapshot the
     * linked contact it acts on, so the action still works (and still
     * reads sensibly) if that contact is later renamed.
     */
    data class Action(
        val kind: String,
        val lookupKey: String,
        val name: String = "",
        val number: String = ""
    )

    const val ACTION_CALL = "call"
    const val ACTION_MESSAGE = "message"
    const val ACTION_OPEN_CONTACT = "open_contact"

    val SUPPORTED_ACTIONS = listOf(ACTION_CALL, ACTION_MESSAGE, ACTION_OPEN_CONTACT)

    enum class Error {
        NO_CONTACT,
        TRIGGER_NOT_FUTURE,
        UNSUPPORTED_ACTION,
        ACTION_CONTACT_NOT_LINKED,
        ACTION_NEEDS_NUMBER
    }

    /** Contacts with a usable key, de-duplicated by key, order kept. */
    fun normalizeContacts(contacts: List<ContactRef>): List<ContactRef> =
        contacts.filter { it.lookupKey.isNotBlank() }
            .distinctBy { it.lookupKey }
            .map { it.copy(name = it.name.trim(), number = it.number.trim()) }

    /** Supported actions only, de-duplicated by kind + target contact. */
    fun normalizeActions(actions: List<Action>): List<Action> =
        actions.filter { it.kind in SUPPORTED_ACTIONS && it.lookupKey.isNotBlank() }
            .distinctBy { it.kind to it.lookupKey }
            .map { it.copy(name = it.name.trim(), number = it.number.trim()) }

    /**
     * Everything wrong with a would-be reminder, in display order.
     * Empty = saveable. The editor disables Save while this is non-empty
     * and the store re-checks before persisting, so no path can save a
     * contact-less or past reminder.
     */
    fun validate(
        contacts: List<ContactRef>,
        actions: List<Action>,
        triggerAt: Long,
        now: Long
    ): List<Error> {
        val errors = ArrayList<Error>()
        val linked = normalizeContacts(contacts)
        if (linked.isEmpty()) errors.add(Error.NO_CONTACT)
        if (triggerAt <= now) errors.add(Error.TRIGGER_NOT_FUTURE)
        val linkedKeys = linked.map { it.lookupKey }.toSet()
        for (action in actions) {
            when {
                action.kind !in SUPPORTED_ACTIONS ->
                    if (Error.UNSUPPORTED_ACTION !in errors) {
                        errors.add(Error.UNSUPPORTED_ACTION)
                    }
                action.lookupKey !in linkedKeys ->
                    if (Error.ACTION_CONTACT_NOT_LINKED !in errors) {
                        errors.add(Error.ACTION_CONTACT_NOT_LINKED)
                    }
                (action.kind == ACTION_CALL || action.kind == ACTION_MESSAGE) &&
                    action.number.isBlank() ->
                    if (Error.ACTION_NEEDS_NUMBER !in errors) {
                        errors.add(Error.ACTION_NEEDS_NUMBER)
                    }
            }
        }
        return errors
    }

    /**
     * Migration read for a stored reminder: reminders written before
     * item 6 have no contact list, so they belong to their owner alone.
     * Rich reminders keep their list (the owner is normally first; if a
     * hand-edited/restored list lost the owner, the owner is restored
     * at the front so the reminder can never become contact-less).
     */
    fun contactsFor(
        stored: List<ContactRef>,
        ownerKey: String,
        ownerName: String
    ): List<ContactRef> {
        val normalized = normalizeContacts(stored)
        if (ownerKey.isBlank()) return normalized
        if (normalized.any { it.lookupKey == ownerKey }) return normalized
        return listOf(ContactRef(ownerKey, ownerName.trim())) + normalized
    }

    // ---- Follow-up ("remind again") scheduling ---------------------------

    /**
     * The follow-up trigger: [days] calendar days after the later of
     * [baseTriggerAt] and [now] (a reminder that already fired counts
     * from now, not from its stale trigger), at [hour]:[minute] local.
     * Calendar arithmetic, so DST shifts keep the wall-clock time.
     */
    fun followUpTrigger(
        baseTriggerAt: Long,
        now: Long,
        days: Int,
        hour: Int,
        minute: Int,
        timeZone: TimeZone = TimeZone.getDefault()
    ): Long {
        val anchor = maxOf(baseTriggerAt, now)
        val cal = Calendar.getInstance(timeZone).apply {
            timeInMillis = anchor
            add(Calendar.DAY_OF_YEAR, days.coerceAtLeast(1))
            set(Calendar.HOUR_OF_DAY, hour.coerceIn(0, 23))
            set(Calendar.MINUTE, minute.coerceIn(0, 59))
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return cal.timeInMillis
    }

    /** Start-of-day [days] after the follow-up anchor; seeds the date picker. */
    fun followUpDayStart(
        baseTriggerAt: Long,
        now: Long,
        days: Int,
        timeZone: TimeZone = TimeZone.getDefault()
    ): Long {
        val anchor = maxOf(baseTriggerAt, now)
        return Calendar.getInstance(timeZone).apply {
            timeInMillis = anchor
            add(Calendar.DAY_OF_YEAR, days.coerceAtLeast(1))
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    /** Combine a picked day (any instant that day) with a picked time. */
    fun combineDayAndTime(
        dayMillis: Long,
        hour: Int,
        minute: Int,
        timeZone: TimeZone = TimeZone.getDefault()
    ): Long = Calendar.getInstance(timeZone).apply {
        timeInMillis = dayMillis
        set(Calendar.HOUR_OF_DAY, hour.coerceIn(0, 23))
        set(Calendar.MINUTE, minute.coerceIn(0, 59))
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    // ---- Recurrence (#25, 1.9.28) ---------------------------------------
    //
    // A recurring reminder is ONE stored reminder whose triggerAt is the
    // next occurrence. Completing an occurrence advances triggerAt to
    // the following occurrence (same wall-clock time, Calendar
    // arithmetic so DST keeps the local time); ending the series is a
    // separate, explicit action that deletes it. Monthly/yearly series
    // keep an anchor month/day (the first occurrence's), so Jan 31 ->
    // Feb 28 -> Mar 31 and Feb 29 -> Feb 28 -> Feb 29 in leap years,
    // instead of drifting to the clamped day forever.

    enum class Recurrence(val stored: String) {
        NONE("none"),
        DAILY("daily"),
        WEEKLY("weekly"),
        MONTHLY("monthly"),
        YEARLY("yearly");

        companion object {
            /** Unknown/legacy values read as one-shot, never crash. */
            fun fromStored(value: String?): Recurrence =
                entries.firstOrNull { it.stored == value } ?: NONE
        }
    }

    /**
     * The occurrence after [triggerAt] that is still in the future
     * relative to [now] (missed occurrences are skipped, not stacked:
     * completing late advances to the next future slot, it does not
     * replay every missed day). Null when [recurrence] is NONE, or
     * when the next occurrence would pass [seriesEndAt] (0 = no end;
     * an occurrence exactly at the end still counts).
     *
     * [anchorDay]/[anchorMonth] (1-based; 0 = take from [triggerAt])
     * pin the day-of-month for MONTHLY/YEARLY.
     */
    fun nextOccurrence(
        triggerAt: Long,
        recurrence: Recurrence,
        now: Long,
        seriesEndAt: Long = 0L,
        anchorDay: Int = 0,
        anchorMonth: Int = 0,
        timeZone: TimeZone = TimeZone.getDefault()
    ): Long? {
        if (recurrence == Recurrence.NONE || triggerAt <= 0L) return null
        val cal = Calendar.getInstance(timeZone).apply {
            timeInMillis = triggerAt
        }
        val day = if (anchorDay in 1..31) anchorDay
        else cal.get(Calendar.DAY_OF_MONTH)
        val month = if (anchorMonth in 1..12) anchorMonth - 1
        else cal.get(Calendar.MONTH)
        // Bound the skip loop: a daily series completed a decade late
        // is ~3650 steps; anything beyond is a corrupt trigger.
        var steps = 0
        // At least one step: completing an occurrence early (before its
        // trigger) still moves to the following occurrence.
        while ((steps == 0 || cal.timeInMillis <= now) && steps < 20_000) {
            when (recurrence) {
                Recurrence.DAILY -> cal.add(Calendar.DAY_OF_YEAR, 1)
                Recurrence.WEEKLY -> cal.add(Calendar.DAY_OF_YEAR, 7)
                Recurrence.MONTHLY -> {
                    // Move to the 1st first so add(MONTH) cannot clamp
                    // Jan 31 to Feb 28 and then drift; the anchor day
                    // is re-applied (clamped to the month) after.
                    cal.set(Calendar.DAY_OF_MONTH, 1)
                    cal.add(Calendar.MONTH, 1)
                    cal.set(
                        Calendar.DAY_OF_MONTH,
                        minOf(day, cal.getActualMaximum(Calendar.DAY_OF_MONTH))
                    )
                }
                Recurrence.YEARLY -> {
                    cal.set(Calendar.DAY_OF_MONTH, 1)
                    cal.set(Calendar.MONTH, month)
                    cal.add(Calendar.YEAR, 1)
                    cal.set(
                        Calendar.DAY_OF_MONTH,
                        minOf(day, cal.getActualMaximum(Calendar.DAY_OF_MONTH))
                    )
                }
                Recurrence.NONE -> return null
            }
            steps++
        }
        val next = cal.timeInMillis
        if (next <= now) return null
        if (seriesEndAt > 0L && next > seriesEndAt) return null
        return next
    }

    /**
     * What completing a reminder means (#25): [Advance] with the next
     * trigger for a recurring series that has a future occurrence,
     * [End] for a one-shot or an exhausted series. The store applies
     * exactly this; the UI labels the two outcomes differently.
     */
    sealed interface Completion {
        data class Advance(val nextTriggerAt: Long) : Completion
        data object End : Completion
    }

    fun completion(
        triggerAt: Long,
        recurrence: Recurrence,
        now: Long,
        seriesEndAt: Long = 0L,
        anchorDay: Int = 0,
        anchorMonth: Int = 0,
        timeZone: TimeZone = TimeZone.getDefault()
    ): Completion {
        val next = nextOccurrence(
            triggerAt, recurrence, now, seriesEndAt,
            anchorDay, anchorMonth, timeZone
        )
        return if (next == null) Completion.End
        else Completion.Advance(next)
    }

    /** Anchor month/day (1-based) for a series starting at [triggerAt]. */
    fun anchorFor(
        triggerAt: Long,
        timeZone: TimeZone = TimeZone.getDefault()
    ): Pair<Int, Int> {
        val cal = Calendar.getInstance(timeZone).apply {
            timeInMillis = triggerAt
        }
        return cal.get(Calendar.MONTH) + 1 to cal.get(Calendar.DAY_OF_MONTH)
    }

    // ---- Temporary reminder note identity --------------------------------

    /**
     * Stable key joining a reminder to its temporary Notes-section note.
     * The owner key is part of it because reminder ids are only unique
     * per owner contact.
     */
    fun reminderKey(ownerKey: String, reminderId: Long): String =
        "$ownerKey|$reminderId"

    /** Deterministic NotesStore id for a reminder's temporary note. */
    fun tempNoteId(ownerKey: String, reminderId: Long): String =
        "reminder-note:" + reminderKey(ownerKey, reminderId)

    /** Parse a [reminderKey] back into owner + id; null when malformed. */
    fun parseReminderKey(key: String): Pair<String, Long>? {
        val cut = key.lastIndexOf('|')
        if (cut <= 0) return null
        val id = key.substring(cut + 1).toLongOrNull() ?: return null
        return key.substring(0, cut) to id
    }
}
