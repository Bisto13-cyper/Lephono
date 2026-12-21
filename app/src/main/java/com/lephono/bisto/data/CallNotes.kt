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

/**
 * Notes attached to single call-log rows, plus one-shot call reminders.
 *
 * Notes live in their own SharedPreferences file keyed by call-log id, so this
 * needs no database migration. If the system later reuses a call-log id the
 * note could resurface on a different call; ids are autoincrement on stock
 * Android, so in practice they do not repeat.
 */
object CallNotes {

    private fun prefs(context: Context) =
        context.getSharedPreferences("lephono_call_notes", Context.MODE_PRIVATE)

    fun all(context: Context): Map<Long, String> {
        val out = HashMap<Long, String>()
        for ((key, value) in prefs(context).all) {
            val id = key.removePrefix("note_").toLongOrNull() ?: continue
            val text = value as? String ?: continue
            if (text.isNotBlank()) out[id] = text
        }
        return out
    }

    fun note(context: Context, callId: Long): String? =
        prefs(context).getString("note_$callId", null)?.takeIf { it.isNotBlank() }

    fun setNote(context: Context, callId: Long, text: String) {
        val e = prefs(context).edit()
        if (text.isBlank()) e.remove("note_$callId") else e.putString("note_$callId", text.trim())
        e.apply()
    }

    /** Watermark so the missed-call repeat reminder fires once per missed call. */
    fun lastMissedReminded(context: Context): Long =
        prefs(context).getLong("last_missed_reminded", -1L)

    fun markMissedReminded(context: Context, callId: Long) {
        prefs(context).edit().putLong("last_missed_reminded", callId).apply()
    }
}

/**
 * One-shot reminders via [AlarmManager]. Inexact on purpose:
 * setAndAllowWhileIdle needs no SCHEDULE_EXACT_ALARM permission and a
 * "call back in 15 minutes" nudge does not need second accuracy.
 *
 * COORDINATOR WIRING: the manifest must declare the receiver, e.g.
 *   <receiver android:name=".data.CallReminderReceiver" android:exported="false" />
 * Until then scheduling succeeds but nothing is delivered.
 */
object CallReminders {

    const val ACTION = "com.lephono.bisto.CALL_REMINDER"
    const val ACTION_SNOOZE = "com.lephono.bisto.CALL_REMINDER_SNOOZE"
    const val ACTION_DISMISS = "com.lephono.bisto.CALL_REMINDER_DISMISS"
    const val CHANNEL_ID = "call_reminders"
    const val EXTRA_NUMBER = "number"
    const val EXTRA_TITLE = "title"
    const val EXTRA_BODY = "body"
    const val EXTRA_NOTIFICATION_ID = "notification_id"

    /** Snooze length for the notification's Snooze action. */
    const val SNOOZE_MINUTES = 10

    fun schedule(
        context: Context,
        number: String,
        title: String,
        body: String,
        triggerAtMillis: Long,
        requestCode: Int
    ): Boolean {
        return try {
            ensureChannel(context)
            val intent = Intent(context, CallReminderReceiver::class.java).apply {
                action = ACTION
                putExtra(EXTRA_NUMBER, number)
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_BODY, body)
                // The notification id is the scheduling request code, so a
                // snooze re-arms under the same code the reminders list knows.
                putExtra(EXTRA_NOTIFICATION_ID, requestCode)
            }
            val pending = PendingIntent.getBroadcast(
                context, requestCode, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val alarms = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pending)
            true
        } catch (t: Throwable) {
            false
        }
    }

    /**
     * Cancel the alarm armed with [requestCode] (reminders-list edit/delete).
     * PendingIntent identity is component + action + request code, so the
     * extras do not need to match the original scheduling call.
     */
    fun cancel(context: Context, requestCode: Int) {
        if (requestCode == 0) return
        try {
            val intent = Intent(context, CallReminderReceiver::class.java).apply {
                action = ACTION
            }
            val pending = PendingIntent.getBroadcast(
                context, requestCode, intent,
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
            ) ?: return
            val alarms = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            alarms.cancel(pending)
            pending.cancel()
        } catch (t: Throwable) {
        }
    }

    fun scheduleInMinutes(
        context: Context,
        number: String,
        title: String,
        body: String,
        minutes: Int,
        requestCode: Int
    ): Boolean = schedule(
        context, number, title, body,
        System.currentTimeMillis() + minutes.coerceAtLeast(1) * 60_000L,
        requestCode
    )

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    context.getString(R.string.call_reminder_channel),
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply {
                    description =
                        context.getString(R.string.call_reminder_channel_desc)
                }
            )
        }
    }
}

/** Posts the reminder notification. Declare in the manifest (exported=false). */
class CallReminderReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val number = intent.getStringExtra(CallReminders.EXTRA_NUMBER) ?: ""
        val title = intent.getStringExtra(CallReminders.EXTRA_TITLE)
            ?: context.getString(R.string.remind_me)
        val body = intent.getStringExtra(CallReminders.EXTRA_BODY) ?: number
        val notificationId = intent.getIntExtra(
            CallReminders.EXTRA_NOTIFICATION_ID, (number + title).hashCode()
        )
        val manager =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        // Notification actions: Snooze re-arms the same reminder in
        // SNOOZE_MINUTES, Dismiss just clears it. Neither posts anything.
        when (intent.action) {
            CallReminders.ACTION_SNOOZE -> {
                CallReminders.scheduleInMinutes(
                    context, number, title, body,
                    CallReminders.SNOOZE_MINUTES, notificationId
                )
                // Keep the reminders list honest about the new trigger.
                try {
                    val entry = RecentActivityLog.reminders(context)
                        .filter { it.number == number }
                        .minByOrNull { kotlin.math.abs(it.triggerAt - System.currentTimeMillis()) }
                    if (entry != null) {
                        RecentActivityLog.updateReminder(
                            context,
                            entry.copy(
                                triggerAt = System.currentTimeMillis() +
                                    CallReminders.SNOOZE_MINUTES * 60_000L,
                                requestCode = notificationId,
                                body = body
                            )
                        )
                    }
                } catch (t: Throwable) {
                }
                try {
                    manager.cancel(notificationId)
                } catch (t: Throwable) {
                }
                return
            }
            CallReminders.ACTION_DISMISS -> {
                try {
                    val entry = RecentActivityLog.reminders(context)
                        .filter { it.number == number }
                        .minByOrNull { kotlin.math.abs(it.triggerAt - System.currentTimeMillis()) }
                    if (entry != null) {
                        RecentActivityLog.deleteReminder(context, entry.id)
                    }
                } catch (t: Throwable) {
                }
                try {
                    manager.cancel(notificationId)
                } catch (t: Throwable) {
                }
                return
            }
        }

        CallReminders.ensureChannel(context)

        val openIntent = Intent().apply {
            setClassName(context.packageName, context.packageName + ".MainActivity")
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            context, number.hashCode(), openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(context, CallReminders.CHANNEL_ID)
            .setSmallIcon(android.R.drawable.sym_call_missed)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(openPending)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)

        if (number.isNotBlank()) {
            // ACTION_DIAL, not ACTION_CALL: no permission needed, user confirms.
            val dialIntent = Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", number, null))
            val dialPending = PendingIntent.getActivity(
                context, number.hashCode() + 1, dialIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(
                android.R.drawable.sym_action_call,
                context.getString(R.string.call),
                dialPending
            )
        }

        // Snooze (+10 min, same reminder) and Dismiss, broadcast back to
        // this receiver. Extras carry everything needed to re-arm/cancel.
        fun actionPending(action: String, requestCode: Int): PendingIntent {
            val actionIntent = Intent(context, CallReminderReceiver::class.java).apply {
                this.action = action
                putExtra(CallReminders.EXTRA_NUMBER, number)
                putExtra(CallReminders.EXTRA_TITLE, title)
                putExtra(CallReminders.EXTRA_BODY, body)
                putExtra(CallReminders.EXTRA_NOTIFICATION_ID, notificationId)
            }
            return PendingIntent.getBroadcast(
                context, requestCode, actionIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }
        builder.addAction(
            android.R.drawable.ic_lock_idle_alarm,
            context.getString(R.string.reminder_snooze),
            actionPending(CallReminders.ACTION_SNOOZE, number.hashCode() + 2)
        )
        builder.addAction(
            android.R.drawable.ic_menu_close_clear_cancel,
            context.getString(R.string.reminder_dismiss),
            actionPending(CallReminders.ACTION_DISMISS, number.hashCode() + 3)
        )

        // If POST_NOTIFICATIONS was never granted (Android 13+) this is dropped
        // silently by the system; there is nothing useful to do about it here.
        try {
            manager.notify(notificationId, builder.build())
        } catch (t: Throwable) {
        }
    }
}
