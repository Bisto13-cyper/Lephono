package com.lephono.bisto.data

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import com.lephono.bisto.R
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar

/**
 * App-private per-contact extras that the system provider has no good home for:
 * custom label/value fields, relational links, reminders, the hidden flag and a
 * ringtone backup. Keyed by contact lookup key (the same key styles/groups use,
 * so it survives contact-id churn) in its own SharedPreferences file — no DB
 * migration, nothing leaves the device, and other apps never see it.
 *
 * The hidden-contacts unlock is a placeholder for the Settings/biometric slice:
 * [hiddenUnlocked] reads boolean `lephono_hidden_unlocked` from the main
 * "lephono" preferences file, which that slice's toggle is expected to write.
 */
object ContactMeta {

    data class CustomField(val label: String, val value: String)

    /**
     * A directed relationship to another contact: [kind]/[label] is the
     * target's role relative to the owner (A -> B "wife" = B is A's wife).
     * Batch 4 adds [mode] (oneway / reciprocal / custom_reciprocal, see
     * core.Relations), [inverseLabel] (reverse wording for custom pairs)
     * and [pairId] linking the two halves of a reciprocal pair. All three
     * default to the legacy one-way behaviour, so pre-Batch-4 JSON loads
     * unchanged and is never rewritten until the user edits that relation.
     */
    data class Relation(
        val lookupKey: String,
        val nameSnapshot: String,
        val kind: String,
        val label: String = "",
        val mode: String = com.lephono.bisto.core.Relations.MODE_ONEWAY,
        val inverseLabel: String = "",
        val pairId: String = ""
    ) {
        companion object {
            const val SPOUSE = "spouse"
            const val FAMILY = "family"
            const val COLLEAGUE = "colleague"
            const val CUSTOM = "custom"
        }
    }

    /**
     * kind: birthday (re-arms yearly) / custom (one-shot).
     *
     * Item 6 (1.9.23): a custom reminder is stored on its primary
     * contact and carries [contacts] (every linked contact, primary
     * first, at least one — enforced by core.ReminderCore.validate),
     * optional [actions] (call / message / open contact, each aimed at
     * a linked contact) and optional [noteText]. A non-blank noteText
     * is mirrored as a temporary note in the Notes section
     * (NotesStore SOURCE_REMINDER) while the reminder is active and
     * removed when it is completed/deleted; the text also stays here
     * so backup/restore can rebuild the mirror from either section.
     * Reminders stored before item 6 have empty lists and read back
     * with the owner as their single contact (see [load]).
     */
    data class Reminder(
        val id: Long,
        val title: String,
        val triggerAt: Long,
        val kind: String = KIND_CUSTOM,
        val birthday: String = "",
        val contacts: List<com.lephono.bisto.core.ReminderCore.ContactRef> =
            emptyList(),
        val actions: List<com.lephono.bisto.core.ReminderCore.Action> =
            emptyList(),
        val noteText: String = "",
        /**
         * Recurrence (#25, 1.9.28): ReminderCore.Recurrence stored
         * value ("none"/"daily"/"weekly"/"monthly"/"yearly").
         * [triggerAt] is always the NEXT occurrence; completing an
         * occurrence advances it, ending the series deletes the
         * reminder. [seriesEndAt] 0 = repeats until ended by hand.
         * [anchorMonth]/[anchorDay] pin monthly/yearly to the first
         * occurrence's day (Jan 31 / Feb 29 do not drift).
         */
        val recurrence: String =
            com.lephono.bisto.core.ReminderCore.Recurrence.NONE.stored,
        val seriesEndAt: Long = 0L,
        val anchorMonth: Int = 0,
        val anchorDay: Int = 0
    ) {
        val recurrenceKind: com.lephono.bisto.core.ReminderCore.Recurrence
            get() = com.lephono.bisto.core.ReminderCore.Recurrence
                .fromStored(recurrence)
        val isRecurring: Boolean
            get() = kind == KIND_CUSTOM &&
                recurrenceKind !=
                com.lephono.bisto.core.ReminderCore.Recurrence.NONE

        companion object {
            const val KIND_BIRTHDAY = "birthday"
            const val KIND_CUSTOM = "custom"

            /**
             * Item 17: yearly reminder for one custom date field.
             * [birthday] carries the field's stored date and [id] is
             * core.CustomDates.reminderIdFor(field id), so re-saving
             * the field re-arms the same alarm. Re-arms yearly like
             * a birthday; no Done action (it is not completable).
             */
            const val KIND_ANNIVERSARY = "anniversary"
        }
    }

    data class Meta(
        val hidden: Boolean = false,
        val customFields: List<CustomField> = emptyList(),
        val relations: List<Relation> = emptyList(),
        val reminders: List<Reminder> = emptyList(),
        val ringtoneUri: String? = null,
        val ringtoneTitle: String? = null,
        val contactName: String = "",
        /**
         * Lephono-local birthday used only when the provider refused the
         * Event-row write (read-only account): null = none, "" = cleared
         * locally, otherwise the stored YYYY-MM-DD / --MM-DD value.
         */
        val localBirthday: String? = null,
        /**
         * 1.9.26 item 6: pinned to the top of the Contacts list.
         * Separate from the provider starred/favourite flag, which is
         * untouched. Lephono-local (the provider has no pin column);
         * carried in the Contacts backup section / full backup and
         * cleared by the Memory wipe with the rest of this store.
         */
        val pinned: Boolean = false,
        /**
         * 1.9.26 item 2.1: owner-supplied maps link for the contact's
         * address (provider StructuredPostal has no link column).
         * Same backup/wipe treatment as [pinned].
         */
        val mapLink: String = "",
        /**
         * 1.9.26 item 3: contact edit history recorded going forward
         * (timestamp, field, old/new). Rides this store, so the
         * Contacts backup section / full backup carry it and the
         * Memory wipe clears it with the rest of the meta. Capped at
         * core.ContactTimeline.MAX_EDIT_RECORDS per contact.
         */
        val editHistory: List<com.lephono.bisto.core.ContactTimeline.EditRecord> =
            emptyList(),
        /**
         * Item 17: anniversaries / custom date fields (label + date,
         * several per contact), Lephono-local like the rest of this
         * store. Carried by the Contacts backup section / full
         * backup (Backup "dates" array) and cleared by the Memory
         * wipe with the rest of lephono_contact_meta.
         */
        val customDates: List<com.lephono.bisto.core.CustomDateField> =
            emptyList()
    )

    private const val PREFS = "lephono_contact_meta"
    private const val PREFIX = "meta_"
    const val KEY_HIDDEN_UNLOCKED = "lephono_hidden_unlocked"
    private const val KEY_SORT = "contacts_sort_mode"

    const val SORT_NAME_ASC = "name_asc"
    const val SORT_NAME_DESC = "name_desc"
    const val SORT_RECENT = "recent"
    const val SORT_FAVOURITES = "favourites"
    const val SORT_FREQUENCY = "frequency"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Placeholder gate for hidden contacts; the Settings slice owns the toggle. */
    fun hiddenUnlocked(context: Context): Boolean = try {
        context.applicationContext
            .getSharedPreferences("lephono", Context.MODE_PRIVATE)
            .getBoolean(KEY_HIDDEN_UNLOCKED, false)
    } catch (t: Throwable) {
        false
    }

    fun setHiddenUnlocked(context: Context, unlocked: Boolean) {
        try {
            context.applicationContext
                .getSharedPreferences("lephono", Context.MODE_PRIVATE)
                .edit().putBoolean(KEY_HIDDEN_UNLOCKED, unlocked).apply()
        } catch (t: Throwable) {
        }
    }

    fun sortMode(context: Context): String =
        prefs(context).getString(KEY_SORT, SORT_NAME_ASC) ?: SORT_NAME_ASC

    fun setSortMode(context: Context, mode: String) {
        prefs(context).edit().putString(KEY_SORT, mode).apply()
    }

    fun load(context: Context, lookupKey: String): Meta {
        val raw = prefs(context).getString(PREFIX + lookupKey, null) ?: return Meta()
        return try {
            val o = JSONObject(raw)
            Meta(
                hidden = o.optBoolean("hidden", false),
                customFields = o.optJSONArray("fields").mapObjects {
                    CustomField(it.optString("l"), it.optString("v"))
                }.filter { it.label.isNotBlank() || it.value.isNotBlank() },
                relations = o.optJSONArray("relations").mapObjects {
                    val edge = com.lephono.bisto.core.Relations.fromStored(
                        fromKey = lookupKey,
                        toKey = it.optString("k"),
                        toName = it.optString("n"),
                        kind = it.optString("kind", Relation.CUSTOM),
                        label = it.optString("l"),
                        mode = if (it.has("mode")) it.optString("mode") else null,
                        inverseLabel = it.optString("il"),
                        pairId = it.optString("pair")
                    )
                    Relation(
                        edge.toKey, edge.toName, edge.kind, edge.label,
                        edge.mode, edge.inverseLabel, edge.pairId
                    )
                }.filter { it.lookupKey.isNotBlank() },
                reminders = o.optJSONArray("reminders").mapObjects { r ->
                    Reminder(
                        id = r.optLong("id"),
                        title = r.optString("t"),
                        triggerAt = r.optLong("at"),
                        kind = r.optString("kind", Reminder.KIND_CUSTOM),
                        birthday = r.optString("b"),
                        // Item 6 fields; absent in legacy JSON, in which
                        // case contactsFor migrates the reminder to a
                        // one-contact reminder for its owner on read.
                        contacts = com.lephono.bisto.core.ReminderCore
                            .contactsFor(
                                r.optJSONArray("contacts").mapObjects { c ->
                                    com.lephono.bisto.core.ReminderCore
                                        .ContactRef(
                                            c.optString("k"), c.optString("n"),
                                            c.optString("num")
                                        )
                                },
                                lookupKey, o.optString("name")
                            ),
                        actions = com.lephono.bisto.core.ReminderCore
                            .normalizeActions(
                                r.optJSONArray("actions").mapObjects { a ->
                                    com.lephono.bisto.core.ReminderCore.Action(
                                        a.optString("kind"), a.optString("k"),
                                        a.optString("n"), a.optString("num")
                                    )
                                }
                            ),
                        noteText = r.optString("note")
                    )
                }.filter { it.triggerAt > 0 },
                ringtoneUri = o.optString("ring").ifBlank { null },
                ringtoneTitle = o.optString("ringTitle").ifBlank { null },
                contactName = o.optString("name"),
                localBirthday = if (o.has("lb")) o.optString("lb") else null,
                pinned = o.optBoolean("pinned", false),
                mapLink = o.optString("mapLink"),
                editHistory = o.optJSONArray("edits").mapObjects {
                    com.lephono.bisto.core.ContactTimeline.EditRecord(
                        atMillis = it.optLong("at"),
                        field = it.optString("f"),
                        oldValue = it.optString("o"),
                        newValue = it.optString("n")
                    )
                }.filter { it.atMillis > 0 && it.field.isNotBlank() },
                customDates = com.lephono.bisto.core.CustomDates.sanitize(
                    o.optJSONArray("dates").mapObjects {
                        com.lephono.bisto.core.CustomDateField(
                            id = it.optLong("id"),
                            label = it.optString("l"),
                            date = it.optString("d"),
                            remind = it.optBoolean("r", false)
                        )
                    }
                )
            )
        } catch (t: Throwable) {
            Meta()
        }
    }

    fun save(context: Context, lookupKey: String, meta: Meta) {
        // Item 6: remember which reminders existed, so a save that
        // removes one (contact-detail staged edit included) also
        // removes its temporary Notes-section note.
        val previousReminderIds = try {
            load(context, lookupKey).reminders.map { it.id }.toSet()
        } catch (t: Throwable) {
            emptySet()
        }
        try {
            val o = JSONObject()
            o.put("hidden", meta.hidden)
            o.put("name", meta.contactName)
            o.put("fields", JSONArray().apply {
                meta.customFields.forEach {
                    put(JSONObject().put("l", it.label).put("v", it.value))
                }
            })
            o.put("relations", JSONArray().apply {
                meta.relations.forEach {
                    put(
                        JSONObject().put("k", it.lookupKey).put("n", it.nameSnapshot)
                            .put("kind", it.kind).put("l", it.label)
                            .put("mode", it.mode).put("il", it.inverseLabel)
                            .put("pair", it.pairId)
                    )
                }
            })
            o.put("reminders", JSONArray().apply {
                meta.reminders.forEach { r ->
                    put(
                        JSONObject().put("id", r.id).put("t", r.title)
                            .put("at", r.triggerAt).put("kind", r.kind)
                            .put("b", r.birthday)
                            .put("contacts", JSONArray().apply {
                                r.contacts.forEach { c ->
                                    put(
                                        JSONObject().put("k", c.lookupKey)
                                            .put("n", c.name)
                                            .put("num", c.number)
                                    )
                                }
                            })
                            .put("actions", JSONArray().apply {
                                r.actions.forEach { a ->
                                    put(
                                        JSONObject().put("kind", a.kind)
                                            .put("k", a.lookupKey)
                                            .put("n", a.name)
                                            .put("num", a.number)
                                    )
                                }
                            })
                            .put("note", r.noteText)
                            .put("recur", r.recurrence)
                            .put("seriesEnd", r.seriesEndAt)
                            .put("anchorMonth", r.anchorMonth)
                            .put("anchorDay", r.anchorDay)
                    )
                }
            })
            o.put("ring", meta.ringtoneUri ?: "")
            o.put("ringTitle", meta.ringtoneTitle ?: "")
            if (meta.localBirthday != null) o.put("lb", meta.localBirthday)
            o.put("pinned", meta.pinned)
            o.put("mapLink", meta.mapLink)
            o.put("edits", JSONArray().apply {
                com.lephono.bisto.core.ContactTimeline
                    .prune(meta.editHistory).forEach { record ->
                        put(
                            JSONObject().put("at", record.atMillis)
                                .put("f", record.field)
                                .put("o", record.oldValue)
                                .put("n", record.newValue)
                        )
                    }
            })
            o.put("dates", JSONArray().apply {
                com.lephono.bisto.core.CustomDates
                    .sanitize(meta.customDates).forEach { field ->
                        put(
                            JSONObject().put("id", field.id)
                                .put("l", field.label)
                                .put("d", field.date)
                                .put("r", field.remind)
                        )
                    }
            })
            prefs(context).edit().putString(PREFIX + lookupKey, o.toString()).apply()
            val keptIds = meta.reminders.map { it.id }.toSet()
            for (removedId in previousReminderIds - keptIds) {
                NotesStore.delete(
                    context,
                    com.lephono.bisto.core.ReminderCore
                        .tempNoteId(lookupKey, removedId)
                )
            }
        } catch (t: Throwable) {
        }
    }

    /**
     * Append edit-history records (item 3) to the stored meta,
     * preserving every other field exactly as stored. Used by the
     * create save and the detail staged save; a no-op for no records.
     */
    fun recordEdits(
        context: Context,
        lookupKey: String,
        records: List<com.lephono.bisto.core.ContactTimeline.EditRecord>
    ) {
        if (records.isEmpty() || lookupKey.isBlank()) return
        update(context, lookupKey) { meta ->
            meta.copy(
                editHistory = com.lephono.bisto.core.ContactTimeline
                    .appendRecords(meta.editHistory, records)
            )
        }
    }

    fun update(context: Context, lookupKey: String, block: (Meta) -> Meta): Meta {
        val next = block(load(context, lookupKey))
        save(context, lookupKey, next)
        return next
    }

    /** Every stored meta, keyed by lookup key. Used for hidden/relation scans. */
    fun all(context: Context): Map<String, Meta> {
        val out = HashMap<String, Meta>()
        for (key in prefs(context).all.keys) {
            if (key.startsWith(PREFIX)) {
                out[key.removePrefix(PREFIX)] = load(context, key.removePrefix(PREFIX))
            }
        }
        return out
    }

    fun hiddenKeys(context: Context): Set<String> =
        all(context).filterValues { it.hidden }.keys

    /** Lookup keys pinned to the top of the Contacts list (item 6). */
    fun pinnedKeys(context: Context): Set<String> =
        all(context).filterValues { it.pinned }.keys

    /** Pin/unpin one contact; every other meta field is preserved. */
    fun setPinned(
        context: Context,
        lookupKey: String,
        pinned: Boolean,
        contactName: String = ""
    ) {
        update(context, lookupKey) { meta ->
            meta.copy(
                pinned = pinned,
                contactName = meta.contactName.ifBlank { contactName }
            )
        }
    }

    /**
     * Drop pins whose contact no longer exists (deleted elsewhere, or
     * removed by a restore). Returns true when anything changed.
     * Only the pin flag is cleared; the rest of the meta stays.
     */
    fun prunePinned(context: Context, existingKeys: Set<String>): Boolean {
        var changed = false
        for ((key, meta) in all(context)) {
            if (meta.pinned && key !in existingKeys) {
                save(context, key, meta.copy(pinned = false))
                changed = true
            }
        }
        return changed
    }

    // ---- Batch 4: relationship graph store (single relation system) ----

    private fun Relation.toEdge(fromKey: String) =
        com.lephono.bisto.core.Relations.Edge(
            fromKey, lookupKey, nameSnapshot, kind, label, mode,
            inverseLabel, pairId
        )

    private fun com.lephono.bisto.core.Relations.Edge.toRelation() =
        Relation(toKey, toName, kind, label, mode, inverseLabel, pairId)

    /** Every stored relation as a directed edge, keyed by source. */
    fun relationEdges(
        context: Context
    ): Map<String, List<com.lephono.bisto.core.Relations.Edge>> =
        all(context).mapValues { (from, meta) ->
            meta.relations.map { it.toEdge(from) }
        }.filterValues { it.isNotEmpty() }

    /**
     * Apply a pure Relations operation to the stored metas and persist only
     * the contacts whose relation list actually changed (their other meta
     * fields are loaded and written back untouched).
     */
    private fun applyRelationOp(
        context: Context,
        op: (Map<String, List<com.lephono.bisto.core.Relations.Edge>>) ->
            com.lephono.bisto.core.Relations.Result
    ): com.lephono.bisto.core.Relations.Result {
        val metas = all(context)
        val before = metas.mapValues { (from, meta) ->
            meta.relations.map { it.toEdge(from) }
        }
        val result = op(before)
        if (result is com.lephono.bisto.core.Relations.Result.Ok) {
            val keys = before.keys + result.edges.keys
            for (key in keys) {
                val oldList = before[key].orEmpty()
                val newList = result.edges[key].orEmpty()
                if (oldList != newList) {
                    val meta = metas[key] ?: Meta()
                    save(
                        context, key,
                        meta.copy(relations = newList.map { it.toRelation() })
                    )
                }
            }
        }
        return result
    }

    fun addRelation(
        context: Context,
        edge: com.lephono.bisto.core.Relations.Edge,
        fromName: String
    ): com.lephono.bisto.core.Relations.Result = applyRelationOp(context) {
        com.lephono.bisto.core.Relations.add(it, edge, fromName) {
            java.util.UUID.randomUUID().toString()
        }
    }

    fun editRelation(
        context: Context,
        old: com.lephono.bisto.core.Relations.Edge,
        new: com.lephono.bisto.core.Relations.Edge,
        fromName: String
    ): com.lephono.bisto.core.Relations.Result = applyRelationOp(context) {
        com.lephono.bisto.core.Relations.edit(it, old, new, fromName) {
            java.util.UUID.randomUUID().toString()
        }
    }

    fun removeRelation(
        context: Context,
        edge: com.lephono.bisto.core.Relations.Edge
    ): com.lephono.bisto.core.Relations.Result = applyRelationOp(context) {
        com.lephono.bisto.core.Relations.remove(it, edge)
    }

    /**
     * Restore a whole relation-edge snapshot (graph undo/redo, Batch A).
     * Only relation lists are rewritten; every other meta field of each
     * touched contact is loaded fresh and written back untouched, so an
     * undo can never clobber notes, reminders or custom fields edited
     * since the snapshot. Contacts absent from [snapshot] lose their
     * relation list only if they currently have one in the snapshot's
     * key union — keys outside both maps are never touched.
     */
    fun restoreRelationEdges(
        context: Context,
        snapshot: Map<String, List<com.lephono.bisto.core.Relations.Edge>>
    ) {
        val current = relationEdges(context)
        for (key in current.keys + snapshot.keys) {
            val wanted = snapshot[key].orEmpty()
            if (current[key].orEmpty() != wanted) {
                update(context, key) { meta ->
                    meta.copy(relations = wanted.map { it.toRelation() })
                }
            }
        }
    }

    /**
     * Reconcile pair halves after the staged contact-detail save: relations
     * removed there lose their reverse half, reciprocal relations added or
     * changed there gain/refresh theirs. Runs after the owner's own meta is
     * saved, so it only ever touches the other contacts.
     */
    fun syncRelationPairs(
        context: Context,
        ownerKey: String,
        ownerName: String,
        oldRelations: List<Relation>,
        newRelations: List<Relation>
    ) {
        val newByPair = newRelations.filter { it.pairId.isNotBlank() }
            .associateBy { it.pairId }
        for (old in oldRelations) {
            if (old.pairId.isBlank()) continue
            val kept = newByPair[old.pairId]
            if (kept == null || kept.lookupKey != old.lookupKey) {
                update(context, old.lookupKey) { meta ->
                    meta.copy(relations = meta.relations.filter {
                        !(it.lookupKey == ownerKey && it.pairId == old.pairId)
                    })
                }
            }
        }
        for (rel in newRelations) {
            if (rel.mode == com.lephono.bisto.core.Relations.MODE_ONEWAY) continue
            val pairId = rel.pairId.ifBlank {
                java.util.UUID.randomUUID().toString()
            }
            if (pairId != rel.pairId) {
                update(context, ownerKey) { meta ->
                    meta.copy(relations = meta.relations.map {
                        if (it.lookupKey == rel.lookupKey && it.pairId.isBlank()) {
                            it.copy(pairId = pairId)
                        } else it
                    })
                }
            }
            val reverse = com.lephono.bisto.core.Relations.reverseOf(
                rel.toEdge(ownerKey).copy(pairId = pairId), ownerName
            ).toRelation()
            update(context, rel.lookupKey) { meta ->
                val others = meta.relations.filter {
                    !(it.lookupKey == ownerKey && it.pairId == pairId)
                }
                // An unrelated reverse edge already there wins; never stack
                // a contradictory second edge towards the owner.
                if (others.any { it.lookupKey == ownerKey }) meta
                else meta.copy(relations = others + reverse)
            }
        }
    }

    /** Relations other contacts declared pointing at [lookupKey]. */
    fun incomingRelations(context: Context, lookupKey: String): List<Pair<String, Relation>> {
        val out = ArrayList<Pair<String, Relation>>()
        for ((fromKey, meta) in all(context)) {
            if (fromKey == lookupKey) continue
            for (rel in meta.relations) {
                if (rel.lookupKey == lookupKey) out.add(fromKey to rel)
            }
        }
        return out
    }

    private fun <T> JSONArray?.mapObjects(block: (JSONObject) -> T): List<T> {
        if (this == null) return emptyList()
        val out = ArrayList<T>(length())
        for (i in 0 until length()) optJSONObject(i)?.let { out.add(block(it)) }
        return out
    }

    /**
     * Next 09:00 local occurrence of a birthday stored as YYYY-MM-DD or --MM-DD.
     * Returns null when the date does not parse.
     */
    fun nextBirthdayMillis(birthday: String, now: Long = System.currentTimeMillis()): Long? {
        val parsed = com.lephono.bisto.core.Birthday.parse(birthday) ?: return null
        val month = parsed.month
        val day = parsed.day
        val cal = Calendar.getInstance().apply {
            timeInMillis = now
            set(Calendar.MONTH, month - 1)
            set(Calendar.DAY_OF_MONTH, day)
            set(Calendar.HOUR_OF_DAY, 9)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (cal.timeInMillis <= now) cal.add(Calendar.YEAR, 1)
        return cal.timeInMillis
    }

    /**
     * Item 17: [meta] with its anniversary reminders rebuilt from its
     * custom date fields — one yearly 09:00 reminder per field whose
     * remind flag is on, none for the rest. Birthday and one-shot
     * reminders pass through untouched. Callers save the result and
     * (re)schedule its reminders exactly like a birthday reminder;
     * [titleFor] supplies the localised title per field.
     */
    fun withCustomDateReminders(
        meta: Meta,
        lookupKey: String,
        contactName: String,
        titleFor: (com.lephono.bisto.core.CustomDateField) -> String,
        now: Long = System.currentTimeMillis()
    ): Meta {
        val fields = com.lephono.bisto.core.CustomDates
            .sanitize(meta.customDates)
        val kept = meta.reminders.filter {
            it.kind != Reminder.KIND_ANNIVERSARY
        }
        val annual = fields.filter { it.remind }.mapNotNull { field ->
            nextBirthdayMillis(field.date, now)?.let { next ->
                Reminder(
                    id = com.lephono.bisto.core.CustomDates
                        .reminderIdFor(field.id),
                    title = titleFor(field),
                    triggerAt = next,
                    kind = Reminder.KIND_ANNIVERSARY,
                    birthday = field.date,
                    contacts = listOf(
                        com.lephono.bisto.core.ReminderCore.ContactRef(
                            lookupKey, contactName, ""
                        )
                    )
                )
            }
        }
        return meta.copy(
            customDates = fields,
            reminders = kept + annual
        )
    }
}

/**
 * Contact reminders (birthday + custom) via inexact [AlarmManager] alarms, the
 * same approach as call reminders: no exact-alarm permission, close enough for
 * a 09:00 birthday nudge. Receiver declared in the manifest.
 *
 * Item 6: this object is also the single write path for rich reminders
 * ([saveReminder] / [completeReminder] / [followUpReminder]) so the
 * stored reminder, its armed alarm and its temporary Notes-section
 * note can never drift apart, whichever screen edited it. Alarms are
 * held by AlarmManager (they fire with the app closed) and re-armed
 * after reboot by the manifest receiver's BOOT_COMPLETED branch —
 * including the number-based call reminders, which previously had no
 * boot re-arm.
 */
object ContactReminders {

    const val CHANNEL_ID = "contact_reminders"
    const val ACTION_DONE = "com.lephono.bisto.CONTACT_REMINDER_DONE"
    const val EXTRA_LOOKUP = "lookup"
    const val EXTRA_NAME = "name"
    const val EXTRA_TITLE = "title"
    const val EXTRA_KIND = "kind"
    const val EXTRA_BIRTHDAY = "birthday"
    const val EXTRA_ID = "reminder_id"
    /** Linked contact names, " · "-joined, for the notification body. */
    const val EXTRA_CONTACTS = "contacts"
    /** Actions as "kind\tname\tnumber" lines, for body + action buttons. */
    const val EXTRA_ACTIONS = "actions"
    const val EXTRA_NOTE = "note"
    /** #25: recurrence stored value, for the notification body. */
    const val EXTRA_RECURRENCE = "recurrence"

    fun schedule(
        context: Context,
        lookupKey: String,
        contactName: String,
        reminder: ContactMeta.Reminder
    ): Boolean {
        if (reminder.triggerAt <= System.currentTimeMillis()) return false
        return try {
            ensureChannel(context)
            val alarms = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            alarms.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP, reminder.triggerAt,
                pending(context, lookupKey, contactName, reminder)
            )
            true
        } catch (t: Throwable) {
            false
        }
    }

    fun cancel(context: Context, lookupKey: String, reminder: ContactMeta.Reminder) {
        try {
            val alarms = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            alarms.cancel(pending(context, lookupKey, "", reminder))
        } catch (t: Throwable) {
        }
    }

    /**
     * Re-arm everything still in the future (boot / restore safety
     * net), reconcile temporary reminder notes, and re-arm future
     * call-back reminders too — their alarms do not survive a reboot
     * on their own. A custom reminder whose time passed while the
     * phone was off stays stored as due (its note stays in Notes)
     * until the user completes, deletes or follows it up.
     */
    fun rescheduleAll(context: Context) {
        val now = System.currentTimeMillis()
        for ((lookupKey, meta) in ContactMeta.all(context)) {
            for (reminder in meta.reminders) {
                val effective = if (
                    (reminder.kind == ContactMeta.Reminder.KIND_BIRTHDAY ||
                        reminder.kind ==
                        ContactMeta.Reminder.KIND_ANNIVERSARY) &&
                    reminder.triggerAt <= now
                ) {
                    val next = ContactMeta.nextBirthdayMillis(reminder.birthday, now)
                    if (next == null) reminder else reminder.copy(triggerAt = next)
                } else {
                    reminder
                }
                if (effective.triggerAt > now) {
                    schedule(context, lookupKey, meta.contactName, effective)
                }
            }
        }
        try {
            for (entry in RecentActivityLog.reminders(context)) {
                if (entry.triggerAt > now && entry.requestCode != 0) {
                    CallReminders.schedule(
                        context, entry.number, entry.title, entry.body,
                        entry.triggerAt, entry.requestCode
                    )
                }
            }
        } catch (t: Throwable) {
        }
        reconcileTempNotes(context)
    }

    /** Cancel every armed reminder alarm (Memory wipe, before clearing). */
    fun cancelAll(context: Context) {
        try {
            for ((lookupKey, meta) in ContactMeta.all(context)) {
                for (reminder in meta.reminders) cancel(context, lookupKey, reminder)
            }
        } catch (t: Throwable) {
        }
        try {
            for (entry in RecentActivityLog.reminders(context)) {
                CallReminders.cancel(context, entry.requestCode)
            }
        } catch (t: Throwable) {
        }
    }

    // ---- Item 6: rich-reminder write path --------------------------------

    /** ReminderCore keys of every stored reminder (temp-note liveness). */
    fun activeReminderKeys(context: Context): Set<String> =
        ContactMeta.all(context).flatMap { (ownerKey, meta) ->
            meta.reminders.map {
                com.lephono.bisto.core.ReminderCore.reminderKey(ownerKey, it.id)
            }
        }.toSet()

    /**
     * Make the Notes section match the stored reminders: adopt edits
     * made to a temp note in Notes back into its reminder, delete temp
     * notes whose reminder is gone (completed/deleted/not restored),
     * and rebuild a missing mirror from the reminder's note text
     * (e.g. only the appData backup section was restored). Normal
     * notes are never touched.
     */
    fun reconcileTempNotes(context: Context) {
        try {
            val notes = NotesStore.all(context)
            val mirrors = notes.filter { NotesStore.isReminderNote(it) }
                .associateBy { it.reminderKey }
            val active = HashSet<String>()
            for ((ownerKey, meta) in ContactMeta.all(context)) {
                for (reminder in meta.reminders) {
                    val key = com.lephono.bisto.core.ReminderCore
                        .reminderKey(ownerKey, reminder.id)
                    active.add(key)
                    val mirror = mirrors[key]
                    when {
                        mirror != null && mirror.body.isNotBlank() &&
                            mirror.body != reminder.noteText -> {
                            // Edited in Notes: the note wins.
                            val adopted = reminder.copy(noteText = mirror.body)
                            ContactMeta.update(context, ownerKey) { m ->
                                m.copy(reminders = m.reminders.map {
                                    if (it.id == reminder.id) adopted else it
                                })
                            }
                        }
                        mirror == null && reminder.noteText.isNotBlank() ->
                            syncTempNote(context, ownerKey, reminder)
                    }
                }
            }
            for (orphanId in NotesStore.orphanReminderNoteIds(notes, active)) {
                NotesStore.delete(context, orphanId)
            }
        } catch (t: Throwable) {
        }
    }

    /** Upsert or remove [reminder]'s temporary Notes-section note. */
    fun syncTempNote(
        context: Context,
        ownerKey: String,
        reminder: ContactMeta.Reminder
    ) {
        try {
            val noteId = com.lephono.bisto.core.ReminderCore
                .tempNoteId(ownerKey, reminder.id)
            if (reminder.noteText.isBlank()) {
                NotesStore.delete(context, noteId)
                return
            }
            val primary = reminder.contacts.firstOrNull()
            val existing = NotesStore.all(context)
                .firstOrNull { it.id == noteId }
            NotesStore.upsert(
                context,
                NotesStore.reminderNote(
                    ownerKey = ownerKey,
                    reminderId = reminder.id,
                    reminderTitle = reminder.title,
                    text = reminder.noteText,
                    contactLookupKey = primary?.lookupKey ?: ownerKey,
                    contactName = primary?.name ?: "",
                    number = primary?.number ?: "",
                    existing = existing
                )
            )
        } catch (t: Throwable) {
        }
    }

    /**
     * Validate and persist a rich reminder on its primary contact,
     * moving it off [previousOwnerKey] when an edit changed the
     * primary contact. Re-arms the alarm and syncs the temp note.
     * Returns the validation errors; empty means saved. A reminder
     * that fails validation is not stored at all.
     */
    fun saveReminder(
        context: Context,
        ownerKey: String,
        ownerName: String,
        reminder: ContactMeta.Reminder,
        previousOwnerKey: String? = null
    ): List<com.lephono.bisto.core.ReminderCore.Error> {
        // #25: recurrence belongs to custom reminders only (birthday
        // / anniversary re-arm yearly by kind); the anchor is pinned
        // from the trigger when a series is first saved.
        val recurrence = if (
            reminder.kind == ContactMeta.Reminder.KIND_CUSTOM
        ) {
            reminder.recurrenceKind
        } else {
            com.lephono.bisto.core.ReminderCore.Recurrence.NONE
        }
        val (anchorMonth, anchorDay) = if (
            recurrence == com.lephono.bisto.core.ReminderCore.Recurrence.NONE
        ) {
            0 to 0
        } else if (reminder.anchorMonth in 1..12 &&
            reminder.anchorDay in 1..31
        ) {
            reminder.anchorMonth to reminder.anchorDay
        } else {
            com.lephono.bisto.core.ReminderCore.anchorFor(reminder.triggerAt)
        }
        val normalized = reminder.copy(
            contacts = com.lephono.bisto.core.ReminderCore.contactsFor(
                reminder.contacts, ownerKey, ownerName
            ),
            actions = com.lephono.bisto.core.ReminderCore
                .normalizeActions(reminder.actions),
            noteText = reminder.noteText.trim(),
            recurrence = recurrence.stored,
            seriesEndAt = if (
                recurrence ==
                com.lephono.bisto.core.ReminderCore.Recurrence.NONE
            ) {
                0L
            } else {
                reminder.seriesEndAt
            },
            anchorMonth = anchorMonth,
            anchorDay = anchorDay
        )
        if (normalized.kind == ContactMeta.Reminder.KIND_CUSTOM) {
            val errors = com.lephono.bisto.core.ReminderCore.validate(
                normalized.contacts, normalized.actions,
                normalized.triggerAt, System.currentTimeMillis()
            )
            if (errors.isNotEmpty()) return errors
        }
        if (previousOwnerKey != null && previousOwnerKey != ownerKey) {
            cancel(context, previousOwnerKey, normalized)
            ContactMeta.update(context, previousOwnerKey) { meta ->
                meta.copy(
                    reminders = meta.reminders.filter { it.id != normalized.id }
                )
            }
            NotesStore.delete(
                context,
                com.lephono.bisto.core.ReminderCore
                    .tempNoteId(previousOwnerKey, normalized.id)
            )
        }
        cancel(context, ownerKey, normalized)
        ContactMeta.update(context, ownerKey) { meta ->
            meta.copy(
                reminders = if (meta.reminders.any { it.id == normalized.id }) {
                    meta.reminders.map {
                        if (it.id == normalized.id) normalized else it
                    }
                } else {
                    meta.reminders + normalized
                },
                contactName = ownerName.ifBlank { meta.contactName }
            )
        }
        syncTempNote(context, ownerKey, normalized)
        schedule(context, ownerKey, ownerName, normalized)
        return emptyList()
    }

    /**
     * Complete a reminder (#25): a recurring series with a future
     * occurrence ADVANCES — triggerAt moves to the next occurrence,
     * the alarm re-arms and the temporary note stays — and this
     * returns true. A one-shot reminder, or a series whose next
     * occurrence would pass its end date, is removed exactly as
     * before (alarm cancelled, temp note removed) and this returns
     * false. Ending a series early is [endSeriesReminder], never a
     * side effect of completing an occurrence.
     */
    fun completeReminder(
        context: Context,
        ownerKey: String,
        reminderId: Long
    ): Boolean {
        val meta = ContactMeta.load(context, ownerKey)
        val existing = meta.reminders.firstOrNull { it.id == reminderId }
            ?: return false
        if (existing.isRecurring) {
            val completion = com.lephono.bisto.core.ReminderCore.completion(
                triggerAt = existing.triggerAt,
                recurrence = existing.recurrenceKind,
                now = System.currentTimeMillis(),
                seriesEndAt = existing.seriesEndAt,
                anchorDay = existing.anchorDay,
                anchorMonth = existing.anchorMonth
            )
            if (completion is
                com.lephono.bisto.core.ReminderCore.Completion.Advance
            ) {
                cancel(context, ownerKey, existing)
                val advanced = existing.copy(
                    triggerAt = completion.nextTriggerAt
                )
                ContactMeta.update(context, ownerKey) { m ->
                    m.copy(
                        reminders = m.reminders.map {
                            if (it.id == reminderId) advanced else it
                        }
                    )
                }
                syncTempNote(context, ownerKey, advanced)
                schedule(context, ownerKey, meta.contactName, advanced)
                return true
            }
        }
        endSeriesReminder(context, ownerKey, reminderId)
        return false
    }

    /**
     * End a reminder for good (#25 "end series"; also plain delete):
     * cancel its alarm, remove it from its owner and remove its
     * temporary note from Notes. Normal notes are untouched.
     */
    fun endSeriesReminder(context: Context, ownerKey: String, reminderId: Long) {
        val existing = ContactMeta.load(context, ownerKey)
            .reminders.firstOrNull { it.id == reminderId }
        if (existing != null) cancel(context, ownerKey, existing)
        ContactMeta.update(context, ownerKey) { meta ->
            meta.copy(reminders = meta.reminders.filter { it.id != reminderId })
        }
        try {
            NotesStore.delete(
                context,
                com.lephono.bisto.core.ReminderCore
                    .tempNoteId(ownerKey, reminderId)
            )
        } catch (t: Throwable) {
        }
    }

    /**
     * "Remind again": a fresh reminder at [triggerAt] copying the
     * contacts, actions and note of [reminder]. When the original is
     * already due it is completed (its temp note moves to the
     * follow-up); a still-future original is kept alongside. Returns
     * the follow-up, or null when [triggerAt] is not in the future.
     */
    fun followUpReminder(
        context: Context,
        ownerKey: String,
        ownerName: String,
        reminder: ContactMeta.Reminder,
        triggerAt: Long
    ): ContactMeta.Reminder? {
        if (triggerAt <= System.currentTimeMillis()) return null
        val existingIds = ContactMeta.load(context, ownerKey)
            .reminders.map { it.id }
        val followUp = reminder.copy(
            id = maxOf(
                System.currentTimeMillis(),
                (existingIds.maxOrNull() ?: 0L) + 1L
            ),
            triggerAt = triggerAt,
            kind = ContactMeta.Reminder.KIND_CUSTOM,
            birthday = "",
            // #25: a follow-up is one extra nudge, not a second
            // series; completing a due recurring original advances
            // the series and the follow-up stands beside it.
            recurrence = com.lephono.bisto.core.ReminderCore
                .Recurrence.NONE.stored,
            seriesEndAt = 0L,
            anchorMonth = 0,
            anchorDay = 0
        )
        val errors = saveReminder(context, ownerKey, ownerName, followUp)
        if (errors.isNotEmpty()) return null
        if (reminder.triggerAt <= System.currentTimeMillis()) {
            completeReminder(context, ownerKey, reminder.id)
        }
        return followUp
    }

    /**
     * A temp note was edited in the Notes section: fold the new text
     * back into its reminder (blank text removes the reminder's note
     * and the mirror). Returns false when the note is not a temp note.
     */
    fun onTempNoteEdited(context: Context, note: NotesStore.Note): Boolean {
        if (!NotesStore.isReminderNote(note)) return false
        val (ownerKey, reminderId) = com.lephono.bisto.core.ReminderCore
            .parseReminderKey(note.reminderKey) ?: return false
        val reminder = ContactMeta.load(context, ownerKey)
            .reminders.firstOrNull { it.id == reminderId } ?: return false
        val updated = reminder.copy(noteText = note.body.trim())
        ContactMeta.update(context, ownerKey) { meta ->
            meta.copy(reminders = meta.reminders.map {
                if (it.id == reminderId) updated else it
            })
        }
        if (updated.noteText.isBlank()) {
            NotesStore.delete(context, note.id)
        } else {
            // Rewrite the mirror so title/contact stay the reminder's,
            // whatever was typed into those fields in Notes.
            syncTempNote(context, ownerKey, updated)
        }
        return true
    }

    /** A temp note was deleted in Notes: clear the reminder's note too. */
    fun onTempNoteDeleted(context: Context, note: NotesStore.Note): Boolean {
        if (!NotesStore.isReminderNote(note)) return false
        val (ownerKey, reminderId) = com.lephono.bisto.core.ReminderCore
            .parseReminderKey(note.reminderKey) ?: return false
        ContactMeta.update(context, ownerKey) { meta ->
            meta.copy(reminders = meta.reminders.map {
                if (it.id == reminderId) it.copy(noteText = "") else it
            })
        }
        return true
    }

    private fun pending(
        context: Context,
        lookupKey: String,
        contactName: String,
        reminder: ContactMeta.Reminder
    ): PendingIntent {
        val intent = Intent(context, ContactReminderReceiver::class.java).apply {
            action = "com.lephono.bisto.CONTACT_REMINDER"
            putExtra(EXTRA_LOOKUP, lookupKey)
            putExtra(EXTRA_NAME, contactName)
            putExtra(EXTRA_TITLE, reminder.title)
            putExtra(EXTRA_KIND, reminder.kind)
            putExtra(EXTRA_BIRTHDAY, reminder.birthday)
            putExtra(EXTRA_ID, reminder.id)
            putExtra(
                EXTRA_CONTACTS,
                reminder.contacts.map { it.name }
                    .filter { it.isNotBlank() }.joinToString(" · ")
            )
            putExtra(
                EXTRA_ACTIONS,
                reminder.actions.joinToString("\n") { a ->
                    listOf(
                        a.kind,
                        a.name.replace('\t', ' ').replace('\n', ' '),
                        a.number.replace('\t', ' ').replace('\n', ' ')
                    ).joinToString("\t")
                }
            )
            putExtra(EXTRA_NOTE, reminder.noteText)
            putExtra(EXTRA_RECURRENCE, reminder.recurrence)
        }
        // Request code from lookup+id so cancelling one reminder is exact.
        val code = (lookupKey.hashCode() * 31 + reminder.id.hashCode())
        return PendingIntent.getBroadcast(
            context, code, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    context.getString(R.string.c18_reminders),
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply { description = context.getString(R.string.c18_reminders_body) }
            )
        }
    }
}

/**
 * Posts a contact-reminder notification; birthday ones re-arm for next
 * year. A fired custom reminder stays stored as due — with its temp
 * note in Notes — until the user completes it (notification Done
 * action, or the reminders list), deletes it, or follows it up.
 */
class ContactReminderReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            ContactReminders.rescheduleAll(context)
            return
        }
        if (intent.action == ContactReminders.ACTION_DONE) {
            val ownerKey = intent.getStringExtra(ContactReminders.EXTRA_LOOKUP) ?: ""
            val reminderId = intent.getLongExtra(ContactReminders.EXTRA_ID, 0L)
            if (ownerKey.isNotBlank() && reminderId != 0L) {
                ContactReminders.completeReminder(context, ownerKey, reminderId)
            }
            try {
                val manager = context.getSystemService(
                    Context.NOTIFICATION_SERVICE
                ) as NotificationManager
                manager.cancel((ownerKey + reminderId).hashCode())
            } catch (t: Throwable) {
            }
            return
        }
        val lookupKey = intent.getStringExtra(ContactReminders.EXTRA_LOOKUP) ?: ""
        val name = intent.getStringExtra(ContactReminders.EXTRA_NAME) ?: ""
        val title = intent.getStringExtra(ContactReminders.EXTRA_TITLE)
            ?.takeIf { it.isNotBlank() } ?: name
        val kind = intent.getStringExtra(ContactReminders.EXTRA_KIND)
            ?: ContactMeta.Reminder.KIND_CUSTOM
        val birthday = intent.getStringExtra(ContactReminders.EXTRA_BIRTHDAY) ?: ""
        val id = intent.getLongExtra(ContactReminders.EXTRA_ID, 0L)

        ContactReminders.ensureChannel(context)
        val openIntent = Intent().apply {
            setClassName(context.packageName, "com.lephono.bisto.MainActivity")
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            context, (lookupKey + id).hashCode(), openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val contactsLine =
            intent.getStringExtra(ContactReminders.EXTRA_CONTACTS) ?: ""
        val noteText = intent.getStringExtra(ContactReminders.EXTRA_NOTE) ?: ""
        val actions = (intent.getStringExtra(ContactReminders.EXTRA_ACTIONS) ?: "")
            .lines().filter { it.isNotBlank() }.map { line ->
                val parts = line.split("\t")
                Triple(
                    parts.getOrElse(0) { "" },
                    parts.getOrElse(1) { "" },
                    parts.getOrElse(2) { "" }
                )
            }
        fun actionLabel(kind: String, who: String): String = context.getString(
            when (kind) {
                com.lephono.bisto.core.ReminderCore.ACTION_CALL ->
                    R.string.ft6_action_call
                com.lephono.bisto.core.ReminderCore.ACTION_MESSAGE ->
                    R.string.ft6_action_message
                else -> R.string.ft6_action_open_contact
            },
            who
        )
        val body = buildString {
            when {
                kind == ContactMeta.Reminder.KIND_BIRTHDAY && name.isNotBlank() ->
                    append(context.getString(R.string.c18_birthday_today, name))
                contactsLine.isNotBlank() -> append(contactsLine)
                name.isNotBlank() && title != name -> append("$name · $title")
                else -> append(title)
            }
            if (actions.isNotEmpty()) {
                append("\n")
                append(actions.joinToString(" · ") { (k, who, _) ->
                    actionLabel(k, who)
                })
            }
            if (noteText.isNotBlank()) {
                append("\n")
                append(noteText)
            }
            // #25: say it repeats, so Done (= complete this
            // occurrence, series advances) is not a surprise.
            val recurrence = com.lephono.bisto.core.ReminderCore
                .Recurrence.fromStored(
                    intent.getStringExtra(
                        ContactReminders.EXTRA_RECURRENCE
                    )
                )
            if (recurrence !=
                com.lephono.bisto.core.ReminderCore.Recurrence.NONE
            ) {
                append("\n")
                append(
                    context.getString(
                        when (recurrence) {
                            com.lephono.bisto.core.ReminderCore
                                .Recurrence.DAILY ->
                                R.string.i28e_recur_daily
                            com.lephono.bisto.core.ReminderCore
                                .Recurrence.WEEKLY ->
                                R.string.i28e_recur_weekly
                            com.lephono.bisto.core.ReminderCore
                                .Recurrence.MONTHLY ->
                                R.string.i28e_recur_monthly
                            else -> R.string.i28e_recur_yearly
                        }
                    )
                )
            }
        }
        val builder = NotificationCompat.Builder(context, ContactReminders.CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title.ifBlank { name })
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(openPending)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
        if (kind != ContactMeta.Reminder.KIND_BIRTHDAY &&
            kind != ContactMeta.Reminder.KIND_ANNIVERSARY &&
            lookupKey.isNotBlank() && id != 0L
        ) {
            // Done = completion: removes the reminder and its temp note.
            val doneIntent = Intent(context, ContactReminderReceiver::class.java)
                .apply {
                    action = ContactReminders.ACTION_DONE
                    putExtra(ContactReminders.EXTRA_LOOKUP, lookupKey)
                    putExtra(ContactReminders.EXTRA_ID, id)
                }
            builder.addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                context.getString(R.string.ft6_done),
                PendingIntent.getBroadcast(
                    context, (lookupKey + id).hashCode() + 11, doneIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or
                        PendingIntent.FLAG_IMMUTABLE
                )
            )
            // First call/message action as a real button (dialer /
            // messaging via the system intents, user confirms).
            val first = actions.firstOrNull {
                it.third.isNotBlank() && (
                    it.first == com.lephono.bisto.core.ReminderCore.ACTION_CALL ||
                        it.first ==
                        com.lephono.bisto.core.ReminderCore.ACTION_MESSAGE
                    )
            }
            if (first != null) {
                val isCall = first.first ==
                    com.lephono.bisto.core.ReminderCore.ACTION_CALL
                val actIntent = if (isCall) {
                    Intent(
                        Intent.ACTION_DIAL,
                        Uri.fromParts("tel", first.third, null)
                    )
                } else {
                    Intent(
                        Intent.ACTION_SENDTO,
                        Uri.parse("smsto:" + Uri.encode(first.third))
                    )
                }
                builder.addAction(
                    if (isCall) android.R.drawable.sym_action_call
                    else android.R.drawable.sym_action_chat,
                    actionLabel(first.first, first.second),
                    PendingIntent.getActivity(
                        context, (lookupKey + id).hashCode() + 12, actIntent,
                        PendingIntent.FLAG_UPDATE_CURRENT or
                            PendingIntent.FLAG_IMMUTABLE
                    )
                )
            }
        }
        val notification = builder.build()
        try {
            val manager =
                context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.notify((lookupKey + id).hashCode(), notification)
        } catch (t: Throwable) {
        }

        if ((kind == ContactMeta.Reminder.KIND_BIRTHDAY ||
                kind == ContactMeta.Reminder.KIND_ANNIVERSARY) &&
            lookupKey.isNotBlank()
        ) {
            val next = ContactMeta.nextBirthdayMillis(
                birthday, System.currentTimeMillis() + 60_000L
            )
            if (next != null) {
                // Copy the stored reminder so contacts/actions/note
                // survive the yearly re-arm.
                val stored = ContactMeta.load(context, lookupKey)
                    .reminders.firstOrNull { it.id == id }
                val reArmed = (stored ?: ContactMeta.Reminder(
                    id, title, next, kind, birthday
                )).copy(triggerAt = next)
                ContactMeta.update(context, lookupKey) { meta ->
                    meta.copy(
                        reminders = meta.reminders.map {
                            if (it.id == id) reArmed else it
                        }
                    )
                }
                ContactReminders.schedule(context, lookupKey, name, reArmed)
            }
        }
    }
}
