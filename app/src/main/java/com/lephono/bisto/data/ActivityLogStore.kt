package com.lephono.bisto.data

import android.content.Context
import com.lephono.bisto.core.ActivityLog
import java.util.UUID

/**
 * Persisted app-wide activity log (see [ActivityLog]). Own SharedPreferences
 * file, newest first, capped; nothing leaves the device. Recording must
 * never break the action it describes, so every entry point swallows
 * failures. Block actions are deliberately never recorded by callers, and
 * the Recent tab additionally filters out currently-blocked numbers.
 */
object ActivityLogStore {

    private const val KEY = "entries_v1"

    private fun prefs(context: Context) =
        context.applicationContext
            .getSharedPreferences("lephono_activity_log", Context.MODE_PRIVATE)

    fun all(context: Context): List<ActivityLog.Entry> = try {
        ActivityLog.decode(prefs(context).getString(KEY, null))
    } catch (t: Throwable) {
        emptyList()
    }

    fun record(context: Context, entry: ActivityLog.Entry) {
        try {
            val next = ActivityLog.prepend(all(context), entry)
            prefs(context).edit()
                .putString(KEY, ActivityLog.encode(next)).apply()
        } catch (t: Throwable) {
        }
    }

    /** Convenience recorder for the common shapes. */
    fun record(
        context: Context,
        kind: String,
        title: String,
        subtitle: String = "",
        route: String = ActivityLog.ROUTE_NONE,
        arg: String = "",
        number: String = "",
        threadId: Long = -1L,
        callId: Long = -1L,
        contactId: Long = -1L,
        timeMillis: Long = System.currentTimeMillis()
    ) {
        if (title.isBlank() && number.isBlank()) return
        record(
            context,
            ActivityLog.Entry(
                id = UUID.randomUUID().toString(),
                timeMillis = timeMillis,
                kind = kind,
                title = title,
                subtitle = subtitle,
                route = route,
                arg = arg,
                number = number,
                threadId = threadId,
                callId = callId,
                contactId = contactId
            )
        )
    }

    /** Backup v6 restore: merge by id, newest first, capped. Returns added. */
    fun restoreAll(context: Context, entries: List<ActivityLog.Entry>): Int {
        val existing = all(context)
        val known = existing.map { it.id }.toSet()
        val added = entries.filter { it.id.isNotBlank() && it.id !in known }
        if (added.isNotEmpty()) {
            val merged = (existing + added)
                .sortedByDescending { it.timeMillis }
                .take(ActivityLog.MAX_ENTRIES)
            prefs(context).edit()
                .putString(KEY, ActivityLog.encode(merged)).apply()
        }
        return added.size
    }

    fun clear(context: Context) {
        try {
            prefs(context).edit().remove(KEY).apply()
        } catch (t: Throwable) {
        }
    }
}
