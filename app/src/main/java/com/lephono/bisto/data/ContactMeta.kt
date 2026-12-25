package com.lephono.bisto.data

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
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

    /** kind: birthday (re-arms yearly) / custom (one-shot). */
    data class Reminder(
        val id: Long,
        val title: String,
        val triggerAt: Long,
        val kind: String = KIND_CUSTOM,
        val birthday: String = ""
    ) {
        companion object {
            const val KIND_BIRTHDAY = "birthday"
            const val KIND_CUSTOM = "custom"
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
        val localBirthday: String? = null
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
                reminders = o.optJSONArray("reminders").mapObjects {
                    Reminder(
                        it.optLong("id"), it.optString("t"), it.optLong("at"),
                        it.optString("kind", Reminder.KIND_CUSTOM), it.optString("b")
                    )
                }.filter { it.triggerAt > 0 },
                ringtoneUri = o.optString("ring").ifBlank { null },
                ringtoneTitle = o.optString("ringTitle").ifBlank { null },
                contactName = o.optString("name"),
                localBirthday = if (o.has("lb")) o.optString("lb") else null
            )
        } catch (t: Throwable) {
            Meta()
        }
    }

    fun save(context: Context, lookupKey: String, meta: Meta) {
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
                meta.reminders.forEach {
                    put(
                        JSONObject().put("id", it.id).put("t", it.title)
                            .put("at", it.triggerAt).put("kind", it.kind).put("b", it.birthday)
                    )
                }
            })
            o.put("ring", meta.ringtoneUri ?: "")
            o.put("ringTitle", meta.ringtoneTitle ?: "")
            if (meta.localBirthday != null) o.put("lb", meta.localBirthday)
            prefs(context).edit().putString(PREFIX + lookupKey, o.toString()).apply()
        } catch (t: Throwable) {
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
}

/**
 * Contact reminders (birthday + custom) via inexact [AlarmManager] alarms, the
 * same approach as call reminders: no exact-alarm permission, close enough for
 * a 09:00 birthday nudge. Receiver declared in the manifest.
 */
object ContactReminders {

    const val CHANNEL_ID = "contact_reminders"
    const val EXTRA_LOOKUP = "lookup"
    const val EXTRA_NAME = "name"
    const val EXTRA_TITLE = "title"
    const val EXTRA_KIND = "kind"
    const val EXTRA_BIRTHDAY = "birthday"
    const val EXTRA_ID = "reminder_id"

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

    /** Re-arm everything still in the future (boot / app start safety net). */
    fun rescheduleAll(context: Context) {
        val now = System.currentTimeMillis()
        for ((lookupKey, meta) in ContactMeta.all(context)) {
            for (reminder in meta.reminders) {
                val effective = if (
                    reminder.kind == ContactMeta.Reminder.KIND_BIRTHDAY &&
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

/** Posts a contact-reminder notification; birthday ones re-arm for next year. */
class ContactReminderReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            ContactReminders.rescheduleAll(context)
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
        val body = when {
            kind == ContactMeta.Reminder.KIND_BIRTHDAY && name.isNotBlank() ->
                context.getString(R.string.c18_birthday_today, name)
            name.isNotBlank() && title != name -> "$name · $title"
            else -> title
        }
        val notification = NotificationCompat.Builder(context, ContactReminders.CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title.ifBlank { name })
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(openPending)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        try {
            val manager =
                context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.notify((lookupKey + id).hashCode(), notification)
        } catch (t: Throwable) {
        }

        if (kind == ContactMeta.Reminder.KIND_BIRTHDAY && lookupKey.isNotBlank()) {
            val next = ContactMeta.nextBirthdayMillis(
                birthday, System.currentTimeMillis() + 60_000L
            )
            if (next != null) {
                val reArmed = ContactMeta.Reminder(id, title, next, kind, birthday)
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
