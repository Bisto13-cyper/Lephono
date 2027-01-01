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
import com.lephono.bisto.core.ScheduledSmsCore
import com.lephono.bisto.platform.SmsSender
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Scheduled SMS (#19, 1.9.28): persisted queue + inexact alarms.
 *
 * Honesty about timing: alarms use setAndAllowWhileIdle (no
 * SCHEDULE_EXACT_ALARM permission, same as reminders/scheduled
 * backup). In Doze the system may deliver minutes late; the UI says
 * so. If the phone is off at the trigger time, the message is sent
 * late on boot / next reconcile rather than dropped — a scheduled
 * message the owner wrote should go out, and its list entry shows
 * the real attempt time.
 *
 * Sending goes through the existing [SmsSender.sendTracked], so the
 * message gets the normal OUTBOX row, SIM handling and
 * Sending/Sent/Failed/Delivered tracking. The claim protocol in
 * [ScheduledSmsCore] prevents double-sends.
 *
 * Backup/wipe: [exportJson]/[importJson] for the coordinator's
 * backup section (import re-arms future alarms, sends overdue ones);
 * the prefs file is cleared wholesale by the Memory wipe, but
 * [cancelAll] must run first so no ghost alarm fires (coordinator
 * snippet). No network use.
 */
object ScheduledSmsStore {

    private const val PREFS = "lephono_scheduled_sms"
    private const val KEY_ITEMS = "items"
    const val CHANNEL_ID = "scheduled_sms"
    const val ACTION_SEND = "com.lephono.bisto.SCHEDULED_SMS_SEND"
    const val EXTRA_ID = "scheduled_id"

    private fun prefs(context: Context) =
        context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun all(context: Context): List<ScheduledSmsCore.ScheduledSms> =
        ScheduledSmsCore.sorted(decode(prefs(context).getString(KEY_ITEMS, null)))

    fun get(context: Context, id: String): ScheduledSmsCore.ScheduledSms? =
        decode(prefs(context).getString(KEY_ITEMS, null))
            .firstOrNull { it.id == id }

    private fun store(
        context: Context,
        items: List<ScheduledSmsCore.ScheduledSms>,
        commit: Boolean = false
    ) {
        val editor = prefs(context).edit().putString(KEY_ITEMS, encode(items))
        if (commit) editor.commit() else editor.apply()
    }

    private fun replace(
        context: Context,
        item: ScheduledSmsCore.ScheduledSms,
        commit: Boolean = false
    ) {
        val items = decode(prefs(context).getString(KEY_ITEMS, null))
        store(
            context,
            if (items.any { it.id == item.id }) {
                items.map { if (it.id == item.id) item else it }
            } else {
                items + item
            },
            commit
        )
    }

    /**
     * Create or edit a scheduled message and (re-)arm its alarm.
     * Editing a terminal (sent/failed/cancelled) entry re-queues it
     * as PENDING — that is the "fix and schedule again" path.
     * Returns validation errors; empty means scheduled.
     */
    fun schedule(
        context: Context,
        item: ScheduledSmsCore.ScheduledSms
    ): List<ScheduledSmsCore.Error> {
        val now = System.currentTimeMillis()
        val errors = ScheduledSmsCore.validate(
            item.address, item.body, item.triggerAt, now
        )
        if (errors.isNotEmpty()) return errors
        val queued = item.copy(
            id = item.id.ifBlank { UUID.randomUUID().toString() },
            address = item.address.trim(),
            body = item.body.trim(),
            state = ScheduledSmsCore.State.PENDING,
            attemptedAt = 0L,
            failure = ""
        )
        replace(context, queued, commit = true)
        arm(context, queued)
        return emptyList()
    }

    /** Cancel a pending message: alarm off, entry kept as CANCELLED. */
    fun cancel(context: Context, id: String) {
        val item = get(context, id) ?: return
        disarm(context, item)
        if (item.state == ScheduledSmsCore.State.PENDING) {
            replace(
                context,
                item.copy(state = ScheduledSmsCore.State.CANCELLED)
            )
        }
    }

    /** Delete an entry entirely (any state); cancels its alarm. */
    fun delete(context: Context, id: String) {
        val item = get(context, id) ?: return
        disarm(context, item)
        store(
            context,
            decode(prefs(context).getString(KEY_ITEMS, null))
                .filter { it.id != id }
        )
    }

    /** Send a pending/failed entry right now, through the claim path. */
    fun sendNow(context: Context, id: String): Boolean {
        val item = get(context, id) ?: return false
        if (item.state == ScheduledSmsCore.State.SENT ||
            item.state == ScheduledSmsCore.State.SENDING
        ) {
            return false
        }
        disarm(context, item)
        return dispatch(context, item.copy(state = ScheduledSmsCore.State.PENDING))
    }

    /**
     * Boot / restore / list-open reconcile: stale SENDING claims
     * become FAILED-unknown, overdue PENDING messages send now
     * (late, honestly timestamped), future ones re-arm.
     */
    fun reconcile(context: Context) {
        try {
            val now = System.currentTimeMillis()
            val items = decode(prefs(context).getString(KEY_ITEMS, null))
            for (stale in ScheduledSmsCore.staleSending(items, now)) {
                replace(context, stale, commit = true)
            }
            for (item in all(context)) {
                when {
                    item.state != ScheduledSmsCore.State.PENDING -> Unit
                    item.triggerAt <= now -> dispatch(context, item)
                    else -> arm(context, item)
                }
            }
        } catch (t: Throwable) {
            // Reconcile must never crash boot or the list.
        }
    }

    /** Cancel every armed alarm (Memory wipe, before clearing). */
    fun cancelAll(context: Context) {
        try {
            for (item in all(context)) disarm(context, item)
        } catch (t: Throwable) {
        }
    }

    /**
     * Claim + send one item. The SENDING claim is committed before
     * SmsSender is touched; only the claim winner sends.
     */
    @Synchronized
    internal fun dispatch(
        context: Context,
        item: ScheduledSmsCore.ScheduledSms
    ): Boolean {
        val now = System.currentTimeMillis()
        val current = get(context, item.id) ?: return false
        if (current.state != ScheduledSmsCore.State.PENDING) return false
        val claimed = current.copy(
            state = ScheduledSmsCore.State.SENDING,
            attemptedAt = now
        )
        replace(context, claimed, commit = true)
        // Re-read: if another path claimed first, its attemptedAt wins.
        val stored = get(context, item.id)
        if (stored == null || stored.attemptedAt != now ||
            stored.state != ScheduledSmsCore.State.SENDING
        ) {
            return false
        }
        val result = try {
            SmsSender.sendTracked(
                context = context,
                threadId = claimed.threadId,
                address = claimed.address,
                body = claimed.body,
                subscriptionId = ScheduledSmsCore
                    .senderSubscriptionId(claimed.subscriptionId)
            )
        } catch (t: Throwable) {
            null
        }
        val finished = when (result) {
            is SmsSender.Result.Accepted -> claimed.copy(
                state = ScheduledSmsCore.State.SENT,
                attemptedAt = System.currentTimeMillis(),
                failure = ""
            )
            is SmsSender.Result.Rejected -> claimed.copy(
                state = ScheduledSmsCore.State.FAILED,
                attemptedAt = System.currentTimeMillis(),
                failure = result.failure.name
            )
            null -> claimed.copy(
                state = ScheduledSmsCore.State.FAILED,
                attemptedAt = System.currentTimeMillis(),
                failure = "GENERIC"
            )
        }
        replace(context, finished, commit = true)
        notifyResult(context, finished)
        return finished.state == ScheduledSmsCore.State.SENT
    }

    private fun notifyResult(
        context: Context,
        item: ScheduledSmsCore.ScheduledSms
    ) {
        try {
            ensureChannel(context)
            val who = item.displayName.ifBlank { item.address }
            val title = context.getString(
                if (item.state == ScheduledSmsCore.State.SENT) {
                    R.string.i28e_sched_sent_title
                } else {
                    R.string.i28e_sched_failed_title
                },
                who
            )
            val openIntent = Intent().apply {
                setClassName(context.packageName, "com.lephono.bisto.MainActivity")
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val builder = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.sym_action_chat)
                .setContentTitle(title)
                .setContentText(item.body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(item.body))
                .setContentIntent(
                    PendingIntent.getActivity(
                        context, item.id.hashCode(), openIntent,
                        PendingIntent.FLAG_UPDATE_CURRENT or
                            PendingIntent.FLAG_IMMUTABLE
                    )
                )
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            val manager = context.applicationContext.getSystemService(
                Context.NOTIFICATION_SERVICE
            ) as NotificationManager
            manager.notify(item.id.hashCode(), builder.build())
        } catch (t: Throwable) {
            // The list entry is the record; notification is a courtesy.
        }
    }

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        try {
            val manager = context.applicationContext.getSystemService(
                Context.NOTIFICATION_SERVICE
            ) as NotificationManager
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                manager.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL_ID,
                        context.getString(R.string.i28e_sched_channel),
                        NotificationManager.IMPORTANCE_DEFAULT
                    ).apply {
                        description =
                            context.getString(R.string.i28e_sched_channel_desc)
                    }
                )
            }
        } catch (t: Throwable) {
        }
    }

    private fun pending(
        context: Context,
        item: ScheduledSmsCore.ScheduledSms
    ): PendingIntent {
        val intent = Intent(context, ScheduledSmsReceiver::class.java).apply {
            action = ACTION_SEND
            data = Uri.parse("lephono-scheduled-sms://${item.id}")
            putExtra(EXTRA_ID, item.id)
        }
        return PendingIntent.getBroadcast(
            context, item.id.hashCode(), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun arm(context: Context, item: ScheduledSmsCore.ScheduledSms) {
        try {
            ensureChannel(context)
            val alarms = context.applicationContext
                .getSystemService(Context.ALARM_SERVICE) as AlarmManager
            // Inexact on purpose (Doze may delay it; UI says so) — no
            // exact-alarm permission, same as reminders.
            alarms.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP, item.triggerAt, pending(context, item)
            )
        } catch (t: Throwable) {
        }
    }

    private fun disarm(context: Context, item: ScheduledSmsCore.ScheduledSms) {
        try {
            val alarms = context.applicationContext
                .getSystemService(Context.ALARM_SERVICE) as AlarmManager
            alarms.cancel(pending(context, item))
        } catch (t: Throwable) {
        }
    }

    // ---- Backup codec (coordinator wires into Backup.kt) ---------------

    fun exportJson(context: Context): String =
        encode(decode(prefs(context).getString(KEY_ITEMS, null)))

    /**
     * Restore: replaces the queue, re-arms future alarms and sends
     * overdue pending messages (same reconcile as boot). A message
     * restored mid-SENDING reads as FAILED-unknown, never resent.
     */
    fun importJson(context: Context, raw: String): Int {
        val items = decode(raw).map {
            if (it.state == ScheduledSmsCore.State.SENDING) {
                it.copy(state = ScheduledSmsCore.State.FAILED, failure = "UNKNOWN")
            } else {
                it
            }
        }
        for (old in all(context)) disarm(context, old)
        store(context, items, commit = true)
        reconcile(context)
        return items.size
    }

    fun encode(items: List<ScheduledSmsCore.ScheduledSms>): String {
        val array = JSONArray()
        for (item in items) {
            array.put(
                JSONObject()
                    .put("id", item.id)
                    .put("threadId", item.threadId)
                    .put("address", item.address)
                    .put("name", item.displayName)
                    .put("body", item.body)
                    .put("triggerAt", item.triggerAt)
                    .put("createdAt", item.createdAt)
                    .put("subId", item.subscriptionId)
                    .put("state", item.state.stored)
                    .put("attemptedAt", item.attemptedAt)
                    .put("failure", item.failure)
            )
        }
        return array.toString()
    }

    fun decode(raw: String?): List<ScheduledSmsCore.ScheduledSms> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val array = JSONArray(raw)
            val out = ArrayList<ScheduledSmsCore.ScheduledSms>(array.length())
            for (i in 0 until array.length()) {
                val o = array.optJSONObject(i) ?: continue
                val id = o.optString("id")
                if (id.isBlank()) continue
                out.add(
                    ScheduledSmsCore.ScheduledSms(
                        id = id,
                        threadId = o.optLong("threadId", -1L),
                        address = o.optString("address"),
                        displayName = o.optString("name"),
                        body = o.optString("body"),
                        triggerAt = o.optLong("triggerAt"),
                        createdAt = o.optLong("createdAt"),
                        subscriptionId = o.optInt(
                            "subId", ScheduledSmsCore.SIM_DEFAULT_SETTING
                        ),
                        state = ScheduledSmsCore.State
                            .fromStored(o.optString("state")),
                        attemptedAt = o.optLong("attemptedAt"),
                        failure = o.optString("failure")
                    )
                )
            }
            out
        } catch (t: Throwable) {
            emptyList()
        }
    }
}

/**
 * Alarm target for scheduled SMS + boot re-arm. Declared by the
 * coordinator in the manifest (exported=false, BOOT_COMPLETED
 * filter); until then scheduling persists and reconcile on list
 * open still sends overdue messages, but nothing fires while the
 * app is closed.
 */
class ScheduledSmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED ->
                ScheduledSmsStore.reconcile(context)
            ScheduledSmsStore.ACTION_SEND -> {
                val id = intent.getStringExtra(ScheduledSmsStore.EXTRA_ID)
                    ?: return
                val item = ScheduledSmsStore.get(context, id) ?: return
                ScheduledSmsStore.dispatch(context, item)
            }
        }
    }
}
