package com.lephono.bisto.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * General notes for the Notes main section (enhancement Batch 1).
 *
 * Separate from call notes ([CallNotes], keyed by call-log id) and in-call
 * notes: these are free-standing notes the user keeps in the app, optionally
 * linked to a contact (lookup key + display name snapshot) and/or a number.
 * Stored app-private as one JSON array in its own SharedPreferences file,
 * like the other Lephono-local stores. Nothing leaves the device.
 */
object NotesStore {

    data class Note(
        val id: String,
        val title: String,
        val body: String,
        val createdAt: Long,
        val updatedAt: Long,
        val pinned: Boolean = false,
        val contactLookupKey: String = "",
        val contactName: String = "",
        val number: String = "",
        /**
         * Provenance: "" = written in Notes, "call" = saved during a
         * call, [SOURCE_REMINDER] = a reminder's temporary note (item 6):
         * visible in Notes while its reminder is active and removed when
         * the reminder is completed/deleted. Normal notes never carry
         * that source, so cleanup can never touch them.
         */
        val source: String = "",
        /** Call start (epoch ms) for call notes; 0 otherwise. */
        val callStart: Long = 0L,
        /** Seconds into the call when a call note was saved; -1 otherwise. */
        val callOffsetSec: Long = -1L,
        /**
         * For [SOURCE_REMINDER] notes: ReminderCore.reminderKey(owner, id)
         * of the owning reminder; "" for every other note.
         */
        val reminderKey: String = "",
        /**
         * Folder id (#27, 1.9.28; core.NoteFoldersCore), "" = no
         * folder. Orthogonal to [pinned] and to the contact link:
         * assigning a folder changes only this field.
         */
        val folderId: String = ""
    )

    const val SOURCE_REMINDER = "reminder"

    /** True only for a reminder's temporary note, never a normal note. */
    fun isReminderNote(note: Note): Boolean =
        note.source == SOURCE_REMINDER && note.reminderKey.isNotBlank()

    private const val PREFS = "lephono_notes"
    private const val KEY_NOTES = "notes"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun all(context: Context): List<Note> {
        val raw = prefs(context).getString(KEY_NOTES, null) ?: return emptyList()
        return sorted(decode(raw))
    }

    /** Insert or replace [note] (matched by id), then persist. Returns the full sorted list. */
    fun upsert(context: Context, note: Note): List<Note> {
        val next = upserted(decode(prefs(context).getString(KEY_NOTES, null) ?: "[]"), note)
        store(context, next)
        return sorted(next)
    }

    /**
     * Upsert and *prove* it persisted: synchronous commit plus a read-back
     * check. Returns false when the note is not durably stored, so callers
     * (the in-call Save button) can say so instead of claiming success.
     */
    fun upsertVerified(context: Context, note: Note): Boolean = try {
        val next = upserted(decode(prefs(context).getString(KEY_NOTES, null) ?: "[]"), note)
        val committed = prefs(context).edit()
            .putString(KEY_NOTES, encode(next)).commit()
        committed && all(context).any { it.id == note.id && it.body == note.body }
    } catch (t: Throwable) {
        false
    }

    fun delete(context: Context, id: String): List<Note> {
        val next = decode(prefs(context).getString(KEY_NOTES, null) ?: "[]")
            .filter { it.id != id }
        store(context, next)
        return sorted(next)
    }

    fun newNote(now: Long = System.currentTimeMillis()): Note = Note(
        id = UUID.randomUUID().toString(),
        title = "",
        body = "",
        createdAt = now,
        updatedAt = now
    )

    /**
     * Associate [note] with a contact reference (lookup key + snapshot).
     * The note keeps its id, so re-associating or re-saving replaces the
     * same note instead of creating a duplicate.
     */
    fun associated(
        note: Note,
        contactLookupKey: String,
        contactName: String,
        number: String
    ): Note = note.copy(
        contactLookupKey = contactLookupKey,
        contactName = contactName.trim(),
        number = number.trim()
    )

    /**
     * Build the Notes-section note for a note saved during a call. The id
     * is deterministic per call + offset + text, so a double-tap on Save
     * (or a retry after an error) updates one note, never duplicates it.
     * Unknown/private numbers are fine: the note is kept with whatever
     * context exists instead of being dropped.
     */
    fun callNote(
        text: String,
        contactLookupKey: String,
        contactName: String,
        number: String,
        callStart: Long,
        offsetSec: Long,
        now: Long = System.currentTimeMillis()
    ): Note {
        val clean = text.trim()
        val identity = listOf(
            callStart.toString(), offsetSec.toString(),
            number.trim(), clean
        ).joinToString("|")
        val id = "call-" + identity.hashCode().toUInt().toString(16) +
            "-" + callStart.toString(16)
        return Note(
            id = id,
            title = contactName.trim().ifBlank { number.trim() },
            body = clean,
            createdAt = now,
            updatedAt = now,
            contactLookupKey = contactLookupKey,
            contactName = contactName.trim(),
            number = number.trim(),
            source = "call",
            callStart = callStart,
            callOffsetSec = offsetSec
        )
    }

    /**
     * Build (or rebuild) the temporary Notes-section note mirroring a
     * reminder's note text (item 6). The id is deterministic per
     * reminder, so re-saving a reminder updates its one temp note
     * instead of stacking duplicates. [existing] keeps the original
     * creation time / pin across edits.
     */
    fun reminderNote(
        ownerKey: String,
        reminderId: Long,
        reminderTitle: String,
        text: String,
        contactLookupKey: String,
        contactName: String,
        number: String,
        existing: Note? = null,
        now: Long = System.currentTimeMillis()
    ): Note = Note(
        id = com.lephono.bisto.core.ReminderCore.tempNoteId(ownerKey, reminderId),
        title = reminderTitle.trim(),
        body = text.trim(),
        createdAt = existing?.createdAt ?: now,
        updatedAt = now,
        pinned = existing?.pinned ?: false,
        contactLookupKey = contactLookupKey,
        contactName = contactName.trim(),
        number = number.trim(),
        source = SOURCE_REMINDER,
        reminderKey = com.lephono.bisto.core.ReminderCore
            .reminderKey(ownerKey, reminderId),
        // A temp note the user filed into a folder stays filed
        // across reminder edits.
        folderId = existing?.folderId ?: ""
    )

    /**
     * Temp-note lifecycle, pure: ids of reminder notes whose reminder
     * is no longer active (completed, deleted, or never restored).
     * Normal and call notes are never returned, whatever their fields.
     */
    fun orphanReminderNoteIds(
        notes: List<Note>,
        activeReminderKeys: Set<String>
    ): List<String> = notes
        .filter { isReminderNote(it) && it.reminderKey !in activeReminderKeys }
        .map { it.id }

    /** [notes] with every orphaned reminder temp note removed. */
    fun withoutOrphanReminderNotes(
        notes: List<Note>,
        activeReminderKeys: Set<String>
    ): List<Note> {
        val orphans = orphanReminderNoteIds(notes, activeReminderKeys).toSet()
        return if (orphans.isEmpty()) notes
        else notes.filter { it.id !in orphans }
    }

    private fun store(context: Context, notes: List<Note>) {
        prefs(context).edit().putString(KEY_NOTES, encode(notes)).apply()
    }

    // ---- Pure logic (unit-tested; no Android types) ----

    /** Pinned first, then most recently updated. Stable for equal timestamps. */
    fun sorted(notes: List<Note>): List<Note> =
        notes.sortedWith(
            compareByDescending<Note> { it.pinned }
                .thenByDescending { it.updatedAt }
                .thenByDescending { it.createdAt }
        )

    /** Case-insensitive match over title, body, linked name and number. Blank query = all. */
    fun filter(notes: List<Note>, query: String): List<Note> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return sorted(notes)
        return sorted(notes.filter { note ->
            note.title.lowercase().contains(q) ||
                note.body.lowercase().contains(q) ||
                note.contactName.lowercase().contains(q) ||
                note.number.lowercase().contains(q)
        })
    }

    /** Replace the note with the same id, or append when new. Order is [sorted]'s job. */
    fun upserted(notes: List<Note>, note: Note): List<Note> =
        if (notes.any { it.id == note.id }) {
            notes.map { if (it.id == note.id) note else it }
        } else {
            notes + note
        }

    /** Text handed to the system share sheet: title, body, linked contact/number. */
    fun shareText(note: Note): String {
        val parts = ArrayList<String>()
        if (note.title.isNotBlank()) parts.add(note.title.trim())
        if (note.body.isNotBlank()) parts.add(note.body.trim())
        val link = listOf(note.contactName.trim(), note.number.trim())
            .filter { it.isNotEmpty() }.joinToString(" · ")
        if (link.isNotEmpty()) parts.add(link)
        return parts.joinToString("\n\n")
    }

    // ---- JSON ----

    fun encode(notes: List<Note>): String {
        val array = JSONArray()
        notes.forEach { note ->
            array.put(
                JSONObject()
                    .put("id", note.id)
                    .put("title", note.title)
                    .put("body", note.body)
                    .put("createdAt", note.createdAt)
                    .put("updatedAt", note.updatedAt)
                    .put("pinned", note.pinned)
                    .put("contactLookupKey", note.contactLookupKey)
                    .put("contactName", note.contactName)
                    .put("number", note.number)
                    .put("source", note.source)
                    .put("callStart", note.callStart)
                    .put("callOffsetSec", note.callOffsetSec)
                    .put("reminderKey", note.reminderKey)
                    .put("folderId", note.folderId)
            )
        }
        return array.toString()
    }

    fun decode(raw: String): List<Note> = try {
        val array = JSONArray(raw)
        val out = ArrayList<Note>(array.length())
        for (i in 0 until array.length()) {
            val o = array.optJSONObject(i) ?: continue
            val id = o.optString("id")
            if (id.isBlank()) continue
            out.add(
                Note(
                    id = id,
                    title = o.optString("title"),
                    body = o.optString("body"),
                    createdAt = o.optLong("createdAt"),
                    updatedAt = o.optLong("updatedAt"),
                    pinned = o.optBoolean("pinned"),
                    contactLookupKey = o.optString("contactLookupKey"),
                    contactName = o.optString("contactName"),
                    number = o.optString("number"),
                    source = o.optString("source"),
                    callStart = o.optLong("callStart"),
                    callOffsetSec = o.optLong("callOffsetSec", -1L),
                    // Absent in pre-item-6 notes/backups: a normal note.
                    reminderKey = o.optString("reminderKey"),
                    // Absent in pre-#27 notes/backups: no folder.
                    folderId = o.optString("folderId")
                )
            )
        }
        out
    } catch (t: Throwable) {
        emptyList()
    }
}
