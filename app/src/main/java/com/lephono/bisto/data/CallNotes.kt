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
    const val CHANNEL_ID = "call_reminders"
    const val EXTRA_NUMBER = "number"
    const val EXTRA_TITLE = "title"
    const val EXTRA_BODY = "body"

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
                    CHANNEL_ID, "Call reminders", NotificationManager.IMPORTANCE_DEFAULT
                ).apply { description = "Reminders to call someone back" }
            )
        }
    }
}

/** Posts the reminder notification. Declare in the manifest (exported=false). */
class CallReminderReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val number = intent.getStringExtra(CallReminders.EXTRA_NUMBER) ?: ""
        val title = intent.getStringExtra(CallReminders.EXTRA_TITLE) ?: "Call reminder"
        val body = intent.getStringExtra(CallReminders.EXTRA_BODY) ?: number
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
            builder.addAction(android.R.drawable.sym_action_call, "Call", dialPending)
        }

        val manager =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        // If POST_NOTIFICATIONS was never granted (Android 13+) this is dropped
        // silently by the system; there is nothing useful to do about it here.
        try {
            manager.notify((number + title).hashCode(), builder.build())
        } catch (t: Throwable) {
        }
    }
}
