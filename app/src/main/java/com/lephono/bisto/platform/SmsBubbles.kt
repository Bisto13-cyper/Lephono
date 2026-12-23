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
import androidx.core.content.LocusIdCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.lephono.bisto.MainActivity
import com.lephono.bisto.R
import com.lephono.bisto.core.BubbleSystemPreference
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
 * When the chosen mode is unavailable (old Android, bubbles not allowed
 * by the system preference/channel, popup channel importance lowered by
 * the user, notifications disabled), [NotificationModes.resolve] reports
 * STANDARD as the effective presentation and Settings shows that, so a
 * rejected mode is never claimed as enabled. A chosen BUBBLES mode on
 * Android 11+ is still posted bubble-configured (metadata + long-lived
 * conversation shortcut) so Android can offer its bubble button and the
 * user can allow it; until then it presents as a normal notification.
 *
 * Called by SmsDeliverReceiver after storing the text; the bubble opens
 * MainActivity on that thread via EXTRA_OPEN_THREAD_*.
 */
object SmsBubbles {

    /** High-importance channel: pop-up peek + bubbles. */
    const val CHANNEL_ID = "lephono_messages"

    /** Category marking the long-lived conversation (sharing) shortcut. */
    const val SHORTCUT_CATEGORY = "com.lephono.bisto.category.SMS_CONVERSATION"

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

            fun threadIntent() = Intent(context, MainActivity::class.java).apply {
                action = Intent.ACTION_VIEW
                putExtra(MainActivity.EXTRA_OPEN_TAB, "messages")
                if (threadId >= 0) {
                    putExtra(MainActivity.EXTRA_OPEN_THREAD_ID, threadId)
                    putExtra(MainActivity.EXTRA_OPEN_THREAD_TITLE, name)
                    putExtra(MainActivity.EXTRA_OPEN_THREAD_ADDRESS, address)
                }
            }
            val openIntent = threadIntent().apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            // The bubble's expanded activity must launch inside the bubble
            // task: no NEW_TASK/CLEAR_TOP here (those collapse it to a
            // plain notification/full-screen launch), and MainActivity is
            // resizeable + allowEmbedded in the manifest as bubbles need.
            // Bubbles require a mutable PendingIntent so the system can
            // attach its bubble window extras.
            val bubblePending = PendingIntent.getActivity(
                context, shortcutId.hashCode(), threadIntent(),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            )
            val contentPending = PendingIntent.getActivity(
                context, shortcutId.hashCode() + 1, openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val person = Person.Builder()
                .setName(name)
                .setKey(shortcutId)
                .setImportant(true)
                .build()
            val me = Person.Builder()
                .setName(context.getString(R.string.app_name))
                .build()

            val icon = IconCompat.createWithResource(context, R.mipmap.ic_launcher)
            // Android 11+ conversation requirement: a published long-lived
            // shortcut with Person data, referenced by the notification.
            // If publishing is refused/rate-limited and no such shortcut
            // exists, the bubble metadata would be ignored, so it is only
            // attached when the shortcut is really there.
            var shortcutPublished = false
            try {
                val shortcut = ShortcutInfoCompat.Builder(context, shortcutId)
                    .setShortLabel(name)
                    .setLongLabel(name)
                    .setIcon(icon)
                    .setIntent(openIntent)
                    .setPerson(person)
                    .setCategories(setOf(SHORTCUT_CATEGORY))
                    .setLocusId(LocusIdCompat(shortcutId))
                    .setLongLived(true)
                    .build()
                shortcutPublished =
                    ShortcutManagerCompat.pushDynamicShortcut(context, shortcut) ||
                        ShortcutManagerCompat.getDynamicShortcuts(context)
                            // No public isLongLived getter exists on
                            // ShortcutInfoCompat (core 1.13.1) or the
                            // platform ShortcutInfo; this id is only ever
                            // published above as a long-lived shortcut, so
                            // its presence is the published check.
                            .any { it.id == shortcutId }
            } catch (t: Throwable) {
                shortcutPublished = false
            }

            val style = NotificationCompat.MessagingStyle(me)
                .setConversationTitle(name)
                .addMessage(body, date, person)

            val resolution = currentResolution(context)
            // Post by the *chosen* mode, report by the *effective* one:
            // chosen BUBBLES on Android 11+ must carry BubbleMetadata or
            // Android can never offer/allow the bubble, even while the
            // system preference still presents it as a notification.
            // POPUP keeps the old honest fallback to the standard channel
            // when the user quietened the pop-up channel.
            val bubbleConfigured = resolution.chosen == NotificationMode.BUBBLES &&
                Build.VERSION.SDK_INT >= NotificationModes.BUBBLES_MIN_SDK &&
                shortcutPublished
            val useStandardChannel = when (resolution.chosen) {
                NotificationMode.STANDARD -> true
                NotificationMode.POPUP ->
                    resolution.effective == NotificationMode.STANDARD
                NotificationMode.BUBBLES ->
                    Build.VERSION.SDK_INT < NotificationModes.BUBBLES_MIN_SDK
            }
            val builder = NotificationCompat.Builder(
                context,
                if (useStandardChannel) CHANNEL_STANDARD_ID else CHANNEL_ID
            )
                .setPriority(
                    if (useStandardChannel) {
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
                .addPerson(person)
            if (shortcutPublished) builder.setShortcutId(shortcutId)
            if (meta.colorArgb != 0) builder.setColor(meta.colorArgb)

            if (bubbleConfigured) {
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
        // this gathers Android's actual veto facts: API level, the app
        // bubble preference (getBubblePreference), and the messages
        // channel's canBubble/allowBubbles/importance. A missing channel
        // or any failure answers false — never claim bubbles are enabled
        // on a guess (the old code defaulted to true here).
        return try {
            if (Build.VERSION.SDK_INT < NotificationModes.BUBBLES_MIN_SDK) {
                return false
            }
            ensureChannel(context)
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE)
                as NotificationManager
            val channel = manager.getNotificationChannel(CHANNEL_ID)
                ?: return false
            // getBubblePreference is API 31+, not 30: on Android 11 the
            // channel's canBubble flag is the selection, which is exactly
            // the SELECTED branch in NotificationModes.
            val preference = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
                BubbleSystemPreference.SELECTED
            } else when (manager.bubblePreference) {
                NotificationManager.BUBBLE_PREFERENCE_ALL ->
                    BubbleSystemPreference.ALL
                NotificationManager.BUBBLE_PREFERENCE_SELECTED ->
                    BubbleSystemPreference.SELECTED
                NotificationManager.BUBBLE_PREFERENCE_NONE ->
                    BubbleSystemPreference.NONE
                else -> BubbleSystemPreference.UNKNOWN
            }
            NotificationModes.bubblesAllowedBySystem(
                sdkInt = Build.VERSION.SDK_INT,
                preference = preference,
                channelCanBubble = channel.canBubble(),
                // NotificationChannel has no public allowBubbles getter
                // or ALLOW_BUBBLE_* constants; canBubble() is the public
                // read of that same channel flag (setAllowBubbles).
                channelAllowBubblesOff = !channel.canBubble(),
                channelImportance = channel.importance
            )
        } catch (t: Throwable) {
            false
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
