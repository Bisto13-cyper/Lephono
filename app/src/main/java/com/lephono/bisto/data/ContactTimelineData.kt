package com.lephono.bisto.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CallLog
import android.provider.Telephony
import androidx.core.content.ContextCompat
import com.lephono.bisto.core.Contact
import com.lephono.bisto.core.ContactTimeline
import com.lephono.bisto.core.Phones

/**
 * Item 3 (1.9.26): loads one contact's Timeline from the real
 * sources — call log, SMS, recorded edits, associated notes,
 * associated reminders — and merges them with
 * [ContactTimeline.merge] (newest first, de-duplicated on stable
 * source ids, so refresh/reopen never duplicates a row).
 *
 * Permission-graceful: a source whose permission is missing (or
 * whose query is refused) is reported in [Result.unavailable] and
 * simply contributes no rows; the rest of the timeline stays usable.
 * No event is ever fabricated: edit history exists only from when
 * recording started, and undated notes sort last.
 */
object ContactTimelineData {

    data class Result(
        val events: List<ContactTimeline.Event>,
        val unavailable: Set<ContactTimeline.Kind>,
        /** True when this contact has any recorded edit history. */
        val hasEditHistory: Boolean
    )

    /** Per-source scan caps so a huge log cannot stall the profile. */
    private const val MAX_PER_SOURCE = 300
    private const val MAX_SCANNED = 4000
    private const val MAX_TOTAL = 600

    fun load(context: Context, contact: Contact): Result {
        val unavailable = LinkedHashSet<ContactTimeline.Kind>()
        val tails = contact.numbers.map { Phones.tail(it.normalized) }
            .filter { it.length >= 7 }.toSet()
        val normalized = contact.numbers.map { it.normalized }.toSet()
        fun matches(number: String): Boolean {
            if (number.isBlank()) return false
            val n = Phones.normalize(number)
            return n in normalized || Phones.tail(n) in tails
        }

        val calls = loadCalls(context, contact, ::matches, unavailable)
        val messages = loadMessages(context, ::matches, unavailable)
        val meta = try {
            ContactMeta.load(context, contact.lookupKey)
        } catch (t: Throwable) {
            ContactMeta.Meta()
        }
        val edits = ContactTimeline.editEvents(meta.editHistory)
        val notes = loadNotes(context, contact, ::matches)
        val reminders = loadReminders(context, contact)

        val merged = ContactTimeline.merge(
            listOf(calls, messages, edits, notes, reminders)
        ).take(MAX_TOTAL)
        return Result(
            events = merged,
            unavailable = unavailable,
            hasEditHistory = meta.editHistory.isNotEmpty()
        )
    }

    private fun granted(context: Context, permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) ==
            PackageManager.PERMISSION_GRANTED

    private fun loadCalls(
        context: Context,
        contact: Contact,
        matches: (String) -> Boolean,
        unavailable: MutableSet<ContactTimeline.Kind>
    ): List<ContactTimeline.Event> {
        if (!granted(context, Manifest.permission.READ_CALL_LOG)) {
            unavailable.add(ContactTimeline.Kind.CALL)
            return emptyList()
        }
        val out = ArrayList<ContactTimeline.Event>()
        val callNotes = try {
            CallNotes.all(context)
        } catch (t: Throwable) {
            emptyMap()
        }
        try {
            context.contentResolver.query(
                CallLog.Calls.CONTENT_URI,
                arrayOf(
                    CallLog.Calls._ID, CallLog.Calls.NUMBER,
                    CallLog.Calls.DATE, CallLog.Calls.DURATION,
                    CallLog.Calls.TYPE
                ),
                null, null, "${CallLog.Calls.DATE} DESC"
            )?.use { c ->
                var scanned = 0
                while (c.moveToNext() && scanned < MAX_SCANNED &&
                    out.size < MAX_PER_SOURCE
                ) {
                    scanned++
                    val number = c.getString(1) ?: continue
                    if (!matches(number)) continue
                    val detail = when (c.getInt(4)) {
                        CallLog.Calls.INCOMING_TYPE -> "incoming"
                        CallLog.Calls.OUTGOING_TYPE -> "outgoing"
                        CallLog.Calls.MISSED_TYPE -> "missed"
                        CallLog.Calls.REJECTED_TYPE -> "rejected"
                        CallLog.Calls.BLOCKED_TYPE -> "blocked"
                        CallLog.Calls.VOICEMAIL_TYPE -> "voicemail"
                        else -> "call"
                    }
                    val id = c.getLong(0)
                    out.add(
                        ContactTimeline.Event(
                            kind = ContactTimeline.Kind.CALL,
                            id = "call:$id",
                            atMillis = c.getLong(2),
                            detail = detail,
                            title = number,
                            body = callNotes[id] ?: "",
                            durationSec = c.getLong(3),
                            targetId = id.toString(),
                            address = number
                        )
                    )
                }
            }
        } catch (t: SecurityException) {
            unavailable.add(ContactTimeline.Kind.CALL)
            return emptyList()
        } catch (t: Throwable) {
            unavailable.add(ContactTimeline.Kind.CALL)
            return emptyList()
        }
        return out
    }

    private fun loadMessages(
        context: Context,
        matches: (String) -> Boolean,
        unavailable: MutableSet<ContactTimeline.Kind>
    ): List<ContactTimeline.Event> {
        if (!granted(context, Manifest.permission.READ_SMS)) {
            unavailable.add(ContactTimeline.Kind.MESSAGE)
            return emptyList()
        }
        val out = ArrayList<ContactTimeline.Event>()
        try {
            context.contentResolver.query(
                Telephony.Sms.CONTENT_URI,
                arrayOf(
                    Telephony.Sms._ID, Telephony.Sms.THREAD_ID,
                    Telephony.Sms.ADDRESS, Telephony.Sms.BODY,
                    Telephony.Sms.DATE, Telephony.Sms.TYPE
                ),
                null, null, "${Telephony.Sms.DATE} DESC"
            )?.use { c ->
                var scanned = 0
                while (c.moveToNext() && scanned < MAX_SCANNED &&
                    out.size < MAX_PER_SOURCE
                ) {
                    scanned++
                    val address = c.getString(2) ?: continue
                    if (!matches(address)) continue
                    val outgoing = c.getInt(5) ==
                        Telephony.Sms.MESSAGE_TYPE_SENT ||
                        c.getInt(5) == Telephony.Sms.MESSAGE_TYPE_OUTBOX ||
                        c.getInt(5) == Telephony.Sms.MESSAGE_TYPE_QUEUED
                    val id = c.getLong(0)
                    out.add(
                        ContactTimeline.Event(
                            kind = ContactTimeline.Kind.MESSAGE,
                            id = "sms:$id",
                            atMillis = c.getLong(4),
                            detail = if (outgoing) "sms_out" else "sms_in",
                            title = address,
                            body = c.getString(3) ?: "",
                            targetId = c.getLong(1).toString(),
                            messageId = id,
                            address = address
                        )
                    )
                }
            }
        } catch (t: SecurityException) {
            unavailable.add(ContactTimeline.Kind.MESSAGE)
            return emptyList()
        } catch (t: Throwable) {
            unavailable.add(ContactTimeline.Kind.MESSAGE)
            return emptyList()
        }
        return out
    }

    private fun loadNotes(
        context: Context,
        contact: Contact,
        matches: (String) -> Boolean
    ): List<ContactTimeline.Event> {
        val out = ArrayList<ContactTimeline.Event>()
        try {
            for (note in NotesStore.all(context)) {
                val associated = note.contactLookupKey == contact.lookupKey ||
                    (note.number.isNotBlank() && matches(note.number))
                if (!associated) continue
                out.add(
                    ContactTimeline.Event(
                        kind = ContactTimeline.Kind.NOTE,
                        id = "note:${note.id}",
                        atMillis = note.updatedAt,
                        detail = "note",
                        title = note.title,
                        body = note.body,
                        targetId = note.id
                    )
                )
            }
        } catch (t: Throwable) {
        }
        // The contact's own note (provider row / Lephono style note)
        // has no date of its own: one undated row, de-duplicated by
        // text so the same note stored in both places shows once.
        try {
            val providerNote = ContactExtras.load(context, contact.id).note
            val knownBodies = out.map { it.body.trim() }.toSet()
            if (providerNote.isNotBlank() &&
                providerNote.trim() !in knownBodies
            ) {
                out.add(
                    ContactTimeline.Event(
                        kind = ContactTimeline.Kind.NOTE,
                        id = "note:provider:${contact.lookupKey}",
                        atMillis = 0L,
                        detail = "note",
                        body = providerNote
                    )
                )
            }
        } catch (t: Throwable) {
        }
        return out
    }

    private fun loadReminders(
        context: Context,
        contact: Contact
    ): List<ContactTimeline.Event> {
        val out = ArrayList<ContactTimeline.Event>()
        val now = System.currentTimeMillis()
        try {
            // A reminder is associated when this contact owns it or is
            // one of its linked contacts (item 6 multi-contact).
            for ((ownerKey, meta) in ContactMeta.all(context)) {
                for (reminder in meta.reminders) {
                    val associated = ownerKey == contact.lookupKey ||
                        reminder.contacts.any {
                            it.lookupKey == contact.lookupKey
                        }
                    if (!associated) continue
                    val status = when {
                        reminder.kind ==
                            ContactMeta.Reminder.KIND_BIRTHDAY -> "birthday"
                        reminder.triggerAt >= now -> "upcoming"
                        else -> "past"
                    }
                    out.add(
                        ContactTimeline.Event(
                            kind = ContactTimeline.Kind.REMINDER,
                            id = "reminder:$ownerKey:${reminder.id}",
                            atMillis = reminder.triggerAt,
                            detail = status,
                            title = reminder.title,
                            body = reminder.noteText,
                            targetId = ownerKey,
                            messageId = reminder.id
                        )
                    )
                }
            }
        } catch (t: Throwable) {
        }
        return out
    }
}
