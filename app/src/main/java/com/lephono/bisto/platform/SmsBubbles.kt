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
import com.lephono.bisto.core.NotificationMode
import com.lephono.bisto.core.NotificationModes
import com.lephono.bisto.core.Phones
import com.lephono.bisto.data.ConversationMeta
import com.lephono.bisto.data.Prefs
import com.lephono.bisto.data.SmsRepo

/**
 * Incoming-SMS notification, presented per the owner's chosen
 * [NotificationMode] (Batch 6, spec §9; Settings > Messages > Notifications):
 *
 *  - POPUP: high-importance channel, heads-up banner peeks over the current
 *    app. No full-screen intent: Android reserves full-screen takeover for
 *    calls/alarms, and Lephono does not claim otherwise.
 *  - BUBBLES: floating chat bubble (API 30+, system bubble setting
 *    permitting) via MessagingStyle + long-lived shortcut + BubbleMetadata.
 *  - STANDARD: default-importance channel, shade/status bar only, no peek.
 *
 * When the chosen mode is unavailable (old Android, system bubbles off,
 * popup channel importance lowered by the user, notifications disabled),
 * [NotificationModes.resolve] falls back to STANDARD; Settings shows the
 * same resolution so the fallback is explained, never silent.
 *
 * Called by SmsDeliverReceiver after storing the text; the bubble opens
 * MainActivity on that thread via EXTRA_OPEN_THREAD_*.
 */
object SmsBubbles {

    /** High-importance channel: pop-up peek + bubbles. */
    const val CHANNEL_ID = "lephono_messages"

    /** Default-importance channel: standard shade notification, no peek. */
    const val CHANNEL_STANDARD_ID = "lephono_messages_standard"

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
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
        if (manager.getNotificationChannel(CHANNEL_STANDARD_ID) == null) {
            val standard = NotificationChannel(
                CHANNEL_STANDARD_ID,
                context.getString(R.string.b6_channel_messages_standard),
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description =
                    context.getString(R.string.b6_channel_messages_standard_desc)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    setAllowBubbles(false)
                }
            }
            manager.createNotificationChannel(standard)
        }
    }

    /**
     * How a message notification would present right now — the same
     * resolution Settings displays, so UI and behaviour cannot drift.
     */
    fun currentResolution(context: Context) =
        NotificationModes.resolve(
            chosen = Prefs(context).notificationMode(),
            sdkInt = Build.VERSION.SDK_INT,
            notificationsEnabled =
                NotificationManagerCompat.from(context).areNotificationsEnabled(),
            bubblesAllowedBySystem = bubblesAllowedBySystem(context),
            popupChannelImportance = popupChannelImportance(context)
        )

    private fun popupChannelImportance(context: Context): Int = try {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE)
            as NotificationManager
        manager.getNotificationChannel(CHANNEL_ID)?.importance
            ?: NotificationManager.IMPORTANCE_HIGH
    } catch (t: Throwable) {
        NotificationManager.IMPORTANCE_HIGH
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

            val effective = currentResolution(context).effective
            val builder = NotificationCompat.Builder(
                context,
                if (effective == NotificationMode.STANDARD) {
                    CHANNEL_STANDARD_ID
                } else {
                    CHANNEL_ID
                }
            )
                .setPriority(
                    if (effective == NotificationMode.STANDARD) {
                        NotificationCompat.PRIORITY_DEFAULT
                    } else {
                        NotificationCompat.PRIORITY_HIGH
                    }
                )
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

            if (effective == NotificationMode.BUBBLES) {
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

    private fun bubblesAllowedBySystem(context: Context): Boolean {
        // The owner's mode choice is checked by NotificationModes.resolve;
        // this is only the system's veto (per-app/channel bubble setting).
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
