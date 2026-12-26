package com.lephono.bisto.data

import android.content.Context
import com.lephono.bisto.core.Phones

/**
 * Per-conversation presentation state that the Telephony provider has no
 * columns for: pin, archive and a custom colour, plus the global message
 * bubble style. Kept in its own SharedPreferences file keyed by thread id
 * (same pattern as CallNotes) so no database migration is needed.
 *
 * Archiving is a Lephono-side hide, not a provider delete: the thread stays
 * in the SMS store, it only leaves the main list until unarchived. A new
 * message in an archived thread does not auto-unarchive it (nothing watches
 * the store for that); the Archived filter shows the count so it is findable.
 */
object ConversationMeta {

    /** Bubble outline choices for the in-app thread view. */
    enum class BubbleShape { ROUNDED, SQUARE, PILL, TAIL }

    data class Meta(
        val pinned: Boolean = false,
        val archived: Boolean = false,
        /** ARGB colour for this conversation, 0 = theme default. */
        val colorArgb: Int = 0,
        /**
         * Notifications muted for this conversation. Stored in
         * MessageMetaStore (the notification path checks it there); filled
         * in by [get] so the list UI sees it with the rest of the meta.
         */
        val muted: Boolean = false
    )

    /** Swatches offered for per-conversation / default bubble colours. */
    val PALETTE: List<Int> = listOf(
        0xFF2E7D32.toInt(), 0xFF1565C0.toInt(), 0xFF6A1B9A.toInt(),
        0xFFAD1457.toInt(), 0xFFEF6C00.toInt(), 0xFF00838F.toInt(),
        0xFF4E342E.toInt(), 0xFF37474F.toInt()
    )

    private fun prefs(context: Context) =
        context.getSharedPreferences("lephono_conversation_meta", Context.MODE_PRIVATE)

    fun all(context: Context): Map<Long, Meta> {
        val out = HashMap<Long, Meta>()
        for ((key, _) in prefs(context).all) {
            val id = key.removePrefix("pin_").toLongOrNull()
                ?: key.removePrefix("arch_").toLongOrNull()
                ?: key.removePrefix("color_").toLongOrNull()
                ?: continue
            if (!out.containsKey(id)) out[id] = get(context, id)
        }
        return out
    }

    fun get(context: Context, threadId: Long): Meta {
        val sp = prefs(context)
        return Meta(
            pinned = sp.getBoolean("pin_$threadId", false),
            archived = sp.getBoolean("arch_$threadId", false),
            colorArgb = sp.getInt("color_$threadId", 0),
            muted = MessageMetaStore.isMuted(context, threadId)
        )
    }

    /** Mute/unmute notifications for a conversation (MessageMetaStore). */
    fun setMuted(
        context: Context,
        threadId: Long,
        muted: Boolean,
        address: String? = null
    ): Boolean {
        indexAddress(context, threadId, address)
        return MessageMetaStore.setMuted(context, threadId, muted, address)
    }

    /**
     * Remember which thread an address belongs to, so [forAddress] (colour
     * for notifications) and the mute check work before the user ever
     * customises the conversation. The SMS receiver calls this on arrival.
     */
    fun noteThreadAddress(context: Context, threadId: Long, address: String) {
        indexAddress(context, threadId, address)
        MessageMetaStore.noteThreadAddress(context, threadId, address)
    }

    /**
     * Same lookup by sender address, for the notification/bubble path which
     * knows the address before it knows the thread. The address index is
     * written whenever a meta value is set from a thread row; an address
     * never customised simply has no entry.
     */
    fun forAddress(context: Context, address: String): Meta {
        val threadId = prefs(context)
            .getLong("addr_" + Phones.normalize(address), -1L)
        return if (threadId >= 0) get(context, threadId) else Meta()
    }

    private fun indexAddress(context: Context, threadId: Long, address: String?) {
        if (address.isNullOrBlank()) return
        prefs(context).edit()
            .putLong("addr_" + Phones.normalize(address), threadId)
            .apply()
    }

    fun setPinned(context: Context, threadId: Long, pinned: Boolean, address: String? = null) {
        indexAddress(context, threadId, address)
        prefs(context).edit().putBoolean("pin_$threadId", pinned).apply()
    }

    fun setArchived(context: Context, threadId: Long, archived: Boolean, address: String? = null) {
        indexAddress(context, threadId, address)
        prefs(context).edit().putBoolean("arch_$threadId", archived).apply()
    }

    fun setColor(context: Context, threadId: Long, colorArgb: Int, address: String? = null) {
        indexAddress(context, threadId, address)
        prefs(context).edit().putInt("color_$threadId", colorArgb).apply()
    }

    // ---- Global bubble style (in-app bubbles + Android Bubbles opt-in) ----

    fun bubbleShape(context: Context): BubbleShape {
        val name = prefs(context).getString("bubble_shape", null)
        return BubbleShape.entries.firstOrNull { it.name == name } ?: BubbleShape.ROUNDED
    }

    fun setBubbleShape(context: Context, shape: BubbleShape) {
        prefs(context).edit().putString("bubble_shape", shape.name).apply()
    }

    /** Default own-bubble colour when a conversation has none; 0 = theme. */
    fun defaultBubbleColor(context: Context): Int =
        prefs(context).getInt("bubble_color", 0)

    fun setDefaultBubbleColor(context: Context, colorArgb: Int) {
        prefs(context).edit().putInt("bubble_color", colorArgb).apply()
    }

    /**
     * Whether incoming-SMS notifications may float as Android Bubbles.
     * Default on; the system bubble setting can still veto it per app.
     */
    fun androidBubblesEnabled(context: Context): Boolean =
        prefs(context).getBoolean("android_bubbles", true)

    fun setAndroidBubblesEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean("android_bubbles", enabled).apply()
    }
}

/**
 * Log of call reminders set from the Recent tab, so the recent-activity feed
 * can merge them with calls and messages. CallReminders itself persists
 * nothing (AlarmManager holds the trigger), so without this log a scheduled
 * reminder would be invisible until it fires. Entries are pruned a week
 * after their trigger time; at most [MAX] are kept.
 */
object RecentActivityLog {

    /**
     * One call reminder. [id] is stable across edits; [requestCode] is the
     * AlarmManager PendingIntent code it was scheduled with, so the
     * reminders list (1.9) can cancel/reschedule exactly this alarm.
     * Entries written before 1.9 have requestCode 0 (unknown): they can be
     * removed from the list, but their already-armed alarm cannot be
     * cancelled by code and will still fire once.
     */
    data class ReminderEntry(
        val number: String,
        val title: String,
        val triggerAt: Long,
        val createdAt: Long,
        val id: Long = createdAt,
        val requestCode: Int = 0,
        val body: String = ""
    )

    private const val MAX = 50
    private const val KEEP_AFTER_MS = 7L * 24 * 60 * 60 * 1000

    private fun prefs(context: Context) =
        context.getSharedPreferences("lephono_recent_activity", Context.MODE_PRIVATE)

    fun recordReminder(
        context: Context,
        number: String,
        title: String,
        triggerAt: Long,
        requestCode: Int = 0,
        body: String = ""
    ): ReminderEntry {
        val now = System.currentTimeMillis()
        val entry = ReminderEntry(
            number = number,
            title = title,
            triggerAt = triggerAt,
            createdAt = now,
            id = now * 1000 + (0..999).random(),
            requestCode = requestCode,
            body = body
        )
        save(context, reminders(context) + entry)
        return entry
    }

    /** Replace the entry with [updated]'s id (edit / snooze from the list). */
    fun updateReminder(context: Context, updated: ReminderEntry) {
        save(
            context,
            reminders(context).map { if (it.id == updated.id) updated else it }
        )
    }

    fun deleteReminder(context: Context, id: Long) {
        save(context, reminders(context).filter { it.id != id })
    }

    private fun save(context: Context, all: List<ReminderEntry>) {
        val now = System.currentTimeMillis()
        val entries = all
            .filter { it.triggerAt > now - KEEP_AFTER_MS }
            .sortedByDescending { it.createdAt }
            .take(MAX)
        // One string per entry; tab-separated, tabs/newlines stripped from fields.
        fun clean(s: String) = s.replace('\t', ' ').replace('\n', ' ')
        val encoded = entries.map {
            listOf(
                clean(it.number),
                clean(it.title),
                it.triggerAt.toString(),
                it.createdAt.toString(),
                it.id.toString(),
                it.requestCode.toString(),
                clean(it.body)
            ).joinToString("\t")
        }.toSet()
        prefs(context).edit().putStringSet("reminders", encoded).apply()
    }

    /** Backup v6 restore: merge by id. Alarms are re-armed by the caller. */
    fun restoreReminders(
        context: Context,
        entries: List<ReminderEntry>
    ): List<ReminderEntry> {
        val existing = reminders(context)
        val known = existing.map { it.id }.toSet()
        val added = entries.filter { it.id !in known && it.number.isNotBlank() }
        if (added.isNotEmpty()) save(context, existing + added)
        return added
    }

    fun reminders(context: Context): List<ReminderEntry> {
        val now = System.currentTimeMillis()
        return (prefs(context).getStringSet("reminders", emptySet()) ?: emptySet())
            .mapNotNull { line ->
                val parts = line.split("\t")
                if (parts.size < 4) return@mapNotNull null
                val trigger = parts[2].toLongOrNull() ?: return@mapNotNull null
                val created = parts[3].toLongOrNull() ?: return@mapNotNull null
                ReminderEntry(
                    number = parts[0],
                    title = parts[1],
                    triggerAt = trigger,
                    createdAt = created,
                    // Pre-1.9 lines have only 4 fields.
                    id = parts.getOrNull(4)?.toLongOrNull() ?: created,
                    requestCode = parts.getOrNull(5)?.toIntOrNull() ?: 0,
                    body = parts.getOrNull(6) ?: ""
                )
            }
            .filter { it.triggerAt > now - KEEP_AFTER_MS }
            .sortedByDescending { it.triggerAt }
    }
}
