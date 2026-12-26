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
