package com.lephono.bisto.platform

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.ContactsContract
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.content.ContextCompat
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.lephono.bisto.MainActivity
import com.lephono.bisto.R
import com.lephono.bisto.core.Phones
import com.lephono.bisto.data.ConversationMeta
import com.lephono.bisto.data.SmsRepo

/**
 * Incoming-SMS notification with Android Bubbles support.
 *
 * COORDINATOR WIRING (one call): SmsDeliverReceiver currently stores the
 * text and posts NO notification at all. After its insert, call
 *   SmsBubbles.notifyIncoming(context, address, body.toString(), date)
 * and incoming texts get a conversation notification that floats as a chat
 * bubble (API 30+, user toggle in Messages > Bubble style, system bubble
 * setting permitting). Nothing else needs to change; the bubble opens
 * MainActivity on that thread via EXTRA_OPEN_THREAD_*.
 *
 * Bubble requirements honoured here: MessagingStyle, a long-lived dynamic
 * shortcut carrying the same Person, setShortcutId, and
 * NotificationCompat.BubbleMetadata with a mutable activity PendingIntent.
 * On API 29 (bubbles were developer-option only) or when the user turned
 * bubbles off, the same notification posts without bubble metadata.
 */
object SmsBubbles {

    const val CHANNEL_ID = "lephono_messages"

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.m18_channel_messages),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = context.getString(R.string.m18_channel_messages_desc)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                setAllowBubbles(true)
            }
        }
        manager.createNotificationChannel(channel)
    }

    fun notifyIncoming(context: Context, address: String, body: String, date: Long) {
        try {
            ensureChannel(context)
            val name = lookupName(context, address) ?: Phones.format(address)
            val threadId = SmsRepo(context).threadIdForAddress(address)
            val meta = ConversationMeta.forAddress(context, address)
            val shortcutId = "sms_" + Phones.normalize(address).ifBlank { address }

            val openIntent = Intent(context, MainActivity::class.java).apply {
                action = Intent.ACTION_VIEW
                putExtra(MainActivity.EXTRA_OPEN_TAB, "messages")
                if (threadId >= 0) {
                    putExtra(MainActivity.EXTRA_OPEN_THREAD_ID, threadId)
                    putExtra(MainActivity.EXTRA_OPEN_THREAD_TITLE, name)
                    putExtra(MainActivity.EXTRA_OPEN_THREAD_ADDRESS, address)
                }
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            // Bubbles require a mutable PendingIntent so the system can
            // attach its bubble window extras.
            val bubblePending = PendingIntent.getActivity(
                context, shortcutId.hashCode(), openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            )
            val contentPending = PendingIntent.getActivity(
                context, shortcutId.hashCode() + 1, openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val person = Person.Builder()
                .setName(name)
                .setKey(shortcutId)
                .build()
            val me = Person.Builder()
                .setName(context.getString(R.string.app_name))
                .build()

            val icon = IconCompat.createWithResource(context, R.mipmap.ic_launcher)
            try {
                val shortcut = ShortcutInfoCompat.Builder(context, shortcutId)
                    .setShortLabel(name)
                    .setLongLabel(name)
                    .setIcon(icon)
                    .setIntent(openIntent)
                    .setPerson(person)
                    .setLongLived(true)
                    .build()
                ShortcutManagerCompat.pushDynamicShortcut(context, shortcut)
            } catch (t: Throwable) {
                // Shortcut publishing can be rate-limited; the notification
                // still posts, it just may not bubble on this message.
            }

            val style = NotificationCompat.MessagingStyle(me)
                .setConversationTitle(name)
                .addMessage(body, date, person)

            val builder = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.sym_action_chat)
                .setContentTitle(name)
                .setContentText(body)
                .setStyle(style)
                .setCategory(NotificationCompat.CATEGORY_MESSAGE)
                .setContentIntent(contentPending)
                .setAutoCancel(true)
                .setShortcutId(shortcutId)
                .addPerson(person)
            if (meta.colorArgb != 0) builder.setColor(meta.colorArgb)

            if (bubblesAllowed(context)) {
                val metadata = NotificationCompat.BubbleMetadata.Builder(
                    bubblePending, icon
                )
                    .setDesiredHeight(640)
                    .setAutoExpandBubble(false)
                    .setSuppressNotification(false)
                    .build()
                builder.setBubbleMetadata(metadata)
            }

            // Android 13+ needs the runtime notification permission; the
            // text is already stored, so just skip posting without it.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(
                    context, Manifest.permission.POST_NOTIFICATIONS
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                return
            }
            NotificationManagerCompat.from(context)
                .notify(shortcutId.hashCode(), builder.build())
        } catch (t: Throwable) {
            // A failed notification must never break SMS delivery/storage.
        }
    }

    fun cancelForAddress(context: Context, address: String) {
        val shortcutId = "sms_" + Phones.normalize(address).ifBlank { address }
        try {
            NotificationManagerCompat.from(context).cancel(shortcutId.hashCode())
        } catch (t: Throwable) {
        }
    }

    private fun bubblesAllowed(context: Context): Boolean {
        // Stable Bubbles API is Android 11+; on 10 it was dev-option only.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return false
        if (!ConversationMeta.androidBubblesEnabled(context)) return false
        return try {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE)
                as NotificationManager
            manager.getNotificationChannel(CHANNEL_ID)?.canBubble() ?: true
        } catch (t: Throwable) {
            true
        }
    }

    private fun lookupName(context: Context, address: String): String? {
        return try {
            val uri = Uri.withAppendedPath(
                ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(address)
            )
            context.contentResolver.query(
                uri,
                arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME),
                null, null, null
            )?.use { c ->
                if (c.moveToFirst()) c.getString(0)?.takeIf { it.isNotBlank() } else null
            }
        } catch (t: Throwable) {
            null
        }
    }
}
