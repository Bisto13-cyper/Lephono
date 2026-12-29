package com.lephono.bisto.platform

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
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
import com.lephono.bisto.core.NotificationPrivacy
import com.lephono.bisto.core.NotificationPrivacyLogic
import com.lephono.bisto.core.Phones
import com.lephono.bisto.data.ConversationMeta
import com.lephono.bisto.data.MessageMetaStore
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
 * Called by SmsDeliverReceiver after storing the text; the tap (and the
 * bubble) opens MainActivity on that exact thread via EXTRA_OPEN_THREAD_*.
 *
 * 1.9.19: one notification per conversation (stable id, replaced in place,
 * never duplicated) carrying every unread message of the thread and its
 * unread count; muted conversations and the sound-off preference post on
 * the silent low-importance channel (no sound, no heads-up, no bubble);
 * the privacy preference (MessageMetaStore `notif_privacy`) controls
 * sender/body preview and lock-screen visibility. Channels keep the
 * sound/importance the user set in system settings after first creation —
 * Android does not let an app re-tune an existing channel.
 */
object SmsBubbles {

    /** High-importance channel: pop-up peek + bubbles. */
    const val CHANNEL_ID = "lephono_messages"

    /** Category marking the long-lived conversation (sharing) shortcut. */
    const val SHORTCUT_CATEGORY = "com.lephono.bisto.category.SMS_CONVERSATION"

    /** Default-importance channel: standard shade notification, no peek. */
    const val CHANNEL_STANDARD_ID = "lephono_messages_standard"

    /**
     * Low-importance silent channel: muted conversations and sound-off.
     * Reuses the standard channel's strings until dedicated ones land.
     */
    const val CHANNEL_SILENT_ID = "lephono_messages_silent"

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
                enableVibration(true)
                setSound(
                    RingtoneManager.getDefaultUri(
                        RingtoneManager.TYPE_NOTIFICATION
                    ),
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                lockscreenVisibility = Notification.VISIBILITY_PRIVATE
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
                enableVibration(true)
                lockscreenVisibility = Notification.VISIBILITY_PRIVATE
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    setAllowBubbles(false)
                }
            }
            manager.createNotificationChannel(standard)
        }
        if (manager.getNotificationChannel(CHANNEL_SILENT_ID) == null) {
            val silent = NotificationChannel(
                CHANNEL_SILENT_ID,
                context.getString(R.string.b6_channel_messages_standard),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description =
                    context.getString(R.string.b6_channel_messages_standard_desc)
                setSound(null, null)
                enableVibration(false)
                lockscreenVisibility = Notification.VISIBILITY_PRIVATE
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    setAllowBubbles(false)
                }
            }
            manager.createNotificationChannel(silent)
        }
    }

    /** True when a message notification may be posted right now. */
    fun canPost(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context, Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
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

    /**
     * Post (or replace) the notification for one conversation. The id is
     * stable per sender, so a second text updates the same notification —
     * with all unread messages of the thread — instead of stacking a
     * duplicate. [threadId]/[messageId]/[subscriptionId] are -1 when
     * unknown; the tap still opens the conversation by address.
     */
    fun notifyIncoming(
        context: Context,
        address: String,
        body: String,
        date: Long,
        threadId: Long = -1L,
        messageId: Long = -1L,
        subscriptionId: Int = -1
    ) {
        try {
            // Android 13+ needs the runtime notification permission; the
            // text is already stored, so just skip posting without it.
            if (!canPost(context)) return
            ensureChannel(context)
            val repo = SmsRepo(context)
            val resolvedThreadId =
                if (threadId > 0) threadId else repo.threadIdForAddress(address)
            val name = lookupName(context, address) ?: Phones.format(address)
            val meta = ConversationMeta.forAddress(context, address)
            val shortcutId = "sms_" + Phones.normalize(address).ifBlank { address }

            val muted = MessageMetaStore.isMuted(context, resolvedThreadId, address)
            val soundOn = MessageMetaStore.notificationSound(context)
            val silent = muted || !soundOn
            val privacy = MessageMetaStore.notificationPrivacy(context)
            val content = NotificationPrivacyLogic.resolve(
                privacy = privacy,
                sender = name,
                body = body,
                genericTitle = context.getString(R.string.app_name),
                genericBody = context.getString(R.string.new_message)
            )
            val displayName =
                if (privacy == NotificationPrivacy.HIDDEN) content.title else name

            fun threadIntent() = Intent(context, MainActivity::class.java).apply {
                action = Intent.ACTION_VIEW
                // Unique data per conversation: PendingIntent equality
                // ignores extras, so without this a tap could open the
                // previous conversation's thread.
                data = Uri.parse(
                    "lephono://thread/" +
                        if (resolvedThreadId > 0) resolvedThreadId.toString()
                        else Uri.encode(address)
                )
                putExtra(MainActivity.EXTRA_OPEN_TAB, "messages")
                if (resolvedThreadId > 0) {
                    putExtra(MainActivity.EXTRA_OPEN_THREAD_ID, resolvedThreadId)
                }
                putExtra(MainActivity.EXTRA_OPEN_THREAD_TITLE, name)
                putExtra(MainActivity.EXTRA_OPEN_THREAD_ADDRESS, address)
                // 1.9.26 item 1.1: the specific message to scroll to /
                // highlight, plus a token identifying this one post so
                // recreation/repeated taps cannot replay navigation.
                // (messageId used to be dropped here entirely.)
                if (messageId > 0) {
                    putExtra(MainActivity.EXTRA_OPEN_MESSAGE_ID, messageId)
                }
                putExtra(
                    MainActivity.EXTRA_NAV_TOKEN,
                    com.lephono.bisto.core.NotificationNav.tokenFor(
                        resolvedThreadId, address, messageId, date
                    )
                )
            }
            val openIntent = threadIntent().apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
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
                .setName(displayName)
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
            // attached when the shortcut is really there. A muted or
            // hidden-privacy conversation gets no bubble, so no shortcut
            // work is spent on it (and no sender name is published).
            var shortcutPublished = false
            if (!silent && privacy != NotificationPrivacy.HIDDEN) {
                try {
                    val shortcut = ShortcutInfoCompat.Builder(context, shortcutId)
                        .setShortLabel(displayName)
                        .setLongLabel(displayName)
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
            }

            // Every unread message of the thread, oldest first, so the
            // shade shows the whole unread run and the count is real.
            val unread = if (resolvedThreadId > 0) {
                repo.unreadMessages(resolvedThreadId, limit = 5)
            } else {
                emptyList()
            }
            val unreadCount = if (resolvedThreadId > 0) {
                repo.unreadCount(resolvedThreadId)
            } else {
                1
            }.coerceAtLeast(1)

            val resolution = currentResolution(context)
            // Post by the *chosen* mode, report by the *effective* one:
            // chosen BUBBLES on Android 11+ must carry BubbleMetadata or
            // Android can never offer/allow the bubble, even while the
            // system preference still presents it as a notification.
            // POPUP keeps the old honest fallback to the standard channel
            // when the user quietened the pop-up channel. Muted/sound-off
            // overrides all of it onto the silent channel: no heads-up
            // peek, no sound, no bubble.
            val bubbleConfigured = !silent &&
                privacy != NotificationPrivacy.HIDDEN &&
                resolution.chosen == NotificationMode.BUBBLES &&
                Build.VERSION.SDK_INT >= NotificationModes.BUBBLES_MIN_SDK &&
                shortcutPublished
            val channelId = when {
                silent -> CHANNEL_SILENT_ID
                resolution.chosen == NotificationMode.STANDARD ->
                    CHANNEL_STANDARD_ID
                resolution.chosen == NotificationMode.POPUP &&
                    resolution.effective == NotificationMode.STANDARD ->
                    CHANNEL_STANDARD_ID
                resolution.chosen == NotificationMode.BUBBLES &&
                    Build.VERSION.SDK_INT < NotificationModes.BUBBLES_MIN_SDK ->
                    CHANNEL_STANDARD_ID
                else -> CHANNEL_ID
            }
            val builder = NotificationCompat.Builder(context, channelId)
                .setPriority(
                    when (channelId) {
                        CHANNEL_ID -> NotificationCompat.PRIORITY_HIGH
                        CHANNEL_SILENT_ID -> NotificationCompat.PRIORITY_LOW
                        else -> NotificationCompat.PRIORITY_DEFAULT
                    }
                )
                .setSmallIcon(android.R.drawable.sym_action_chat)
                .setContentTitle(content.title)
                .setContentText(content.body)
                .setCategory(NotificationCompat.CATEGORY_MESSAGE)
                .setContentIntent(contentPending)
                // 1.9.26 item 1.1: NOT auto-cancel. The notification /
                // bubble must not disappear before navigation is
                // handled; ThreadScreen cancels it once the exact
                // conversation is open (full-screen), and dismissing
                // (swipe / bubble drag) stays a separate action that
                // never opens anything.
                .setAutoCancel(false)
                .setOnlyAlertOnce(false)
                .setWhen(date)
                .setShowWhen(true)
                .setNumber(unreadCount)
                .setVisibility(content.visibility)
                .addPerson(person)
            if (privacy == NotificationPrivacy.FULL) {
                // MessagingStyle carries the unread run; it would leak the
                // body under SENDER_ONLY/HIDDEN, so those stay plain.
                val style = NotificationCompat.MessagingStyle(me)
                    .setConversationTitle(name)
                if (unread.isEmpty()) {
                    style.addMessage(body, date, person)
                } else {
                    for (row in unread) {
                        style.addMessage(row.body, row.date, person)
                    }
                }
                builder.setStyle(style)
            }
            if (content.publicTitle != null) {
                // Lock-screen version: exactly what the privacy pref allows.
                builder.setPublicVersion(
                    NotificationCompat.Builder(context, channelId)
                        .setSmallIcon(android.R.drawable.sym_action_chat)
                        .setContentTitle(content.publicTitle)
                        .setContentText(content.publicBody)
                        .build()
                )
            }
            if (subscriptionId >= 0) {
                val simLabel = try {
                    Lines.labelFor(context, subscriptionId)
                } catch (t: Throwable) {
                    ""
                }
                if (simLabel.isNotBlank()) builder.setSubText(simLabel)
            }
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

    /**
     * Clear a conversation's notification (thread opened / marked read).
     * The id is address-derived, so the address is what cancels it;
     * [threadId] is accepted for call-site symmetry and future use.
     */
    fun cancelForThread(
        context: Context,
        @Suppress("UNUSED_PARAMETER") threadId: Long,
        address: String
    ) {
        if (address.isNotBlank()) cancelForAddress(context, address)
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
