package com.lephono.bisto.platform

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.KeyguardManager
import android.app.Person
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.telecom.Call
import com.lephono.bisto.R
import com.lephono.bisto.data.IncomingCallStyle
import com.lephono.bisto.data.Prefs
import com.lephono.bisto.ui.IncomingSquareActivity

/**
 * The ongoing / incoming call notification.
 *
 * This is not decoration: on Android 10+ (and strictly on 14+) an app in the
 * background cannot always start its in-call activity, so the full-screen-intent
 * notification is what reliably puts Answer/Reject in front of the owner, and the
 * ongoing notification is how they get back to a call they navigated away from.
 * Answer / Reject / End / Mute / Speaker actions go to [CallActionReceiver].
 *
 * Incoming presentation style (Prefs.incomingStyle, unlocked only):
 *  - FULL: full-screen intent to the in-call activity (the original behaviour).
 *  - TOP: no full-screen intent; a high-importance heads-up notification with
 *    Answer/Reject (CallStyle on API 31+, plain actions below that).
 *  - SQUARE: the service starts the centered card activity directly; this
 *    notification stays a quiet ongoing one (no full-screen intent, so Android
 *    does not also peek a heads-up over the card) with Answer/Reject in the shade.
 * Locked or screen-off always means FULL, whatever the setting says.
 */
object CallNotification {

    const val NOTIFICATION_ID = 4101
    private const val CHANNEL_INCOMING = "lephono_calls_incoming"
    private const val CHANNEL_TOP = "lephono_calls_incoming_top"
    private const val CHANNEL_ONGOING = "lephono_calls_ongoing"

    /** Locked keyguard or dark screen: the call must take the whole screen. */
    fun isLockedOrScreenOff(context: Context): Boolean {
        return try {
            val keyguard = context.getSystemService(KeyguardManager::class.java)
            val power = context.getSystemService(PowerManager::class.java)
            (keyguard?.isKeyguardLocked == true) || (power?.isInteractive == false)
        } catch (t: Throwable) {
            true
        }
    }

    /** The style that applies right now: lock screen overrides the setting to FULL. */
    fun effectiveStyle(context: Context): IncomingCallStyle {
        if (isLockedOrScreenOff(context)) return IncomingCallStyle.FULL
        return try {
            Prefs(context).incomingStyle()
        } catch (t: Throwable) {
            IncomingCallStyle.FULL
        }
    }

    const val ACTION_ANSWER = "com.lephono.bisto.action.CALL_ANSWER"
    const val ACTION_REJECT = "com.lephono.bisto.action.CALL_REJECT"
    const val ACTION_END = "com.lephono.bisto.action.CALL_END"
    const val ACTION_TOGGLE_MUTE = "com.lephono.bisto.action.CALL_TOGGLE_MUTE"
    const val ACTION_TOGGLE_SPEAKER = "com.lephono.bisto.action.CALL_TOGGLE_SPEAKER"
    const val EXTRA_CALL_ID = "com.lephono.bisto.extra.CALL_ID"

    fun build(context: Context, snapshots: List<CallSnapshot>, muted: Boolean): Notification? {
        if (snapshots.isEmpty()) return null
        ensureChannels(context)
        val primary = snapshots.firstOrNull { it.isRinging }
            ?: snapshots.firstOrNull { it.isDialingOrConnecting }
            ?: snapshots.firstOrNull { it.isActive }
            ?: snapshots.first()
        val ringing = primary.isRinging
        val others = snapshots.size - 1

        val title = primary.headline
        val ringingStyle = if (ringing) effectiveStyle(context) else IncomingCallStyle.FULL
        val text = if (ringing && ringingStyle == IncomingCallStyle.TOP) {
            // Compact heads-up line: number · SIM, no prose.
            listOf(
                primary.number.takeIf { it.isNotBlank() && it != primary.headline }
                    ?: "Incoming call",
                primary.lineLabel
            ).filter { it.isNotBlank() }.joinToString(" · ")
        } else buildString {
            append(
                when (primary.state) {
                    Call.STATE_RINGING -> "Incoming call"
                    Call.STATE_DIALING, Call.STATE_CONNECTING -> "Calling…"
                    Call.STATE_SELECT_PHONE_ACCOUNT -> "Choose a line"
                    Call.STATE_HOLDING -> "On hold"
                    Call.STATE_ACTIVE -> "Ongoing call"
                    else -> "Call"
                }
            )
            if (primary.lineLabel.isNotBlank()) append(" · ").append(primary.lineLabel)
            if (others > 0) append(" · +").append(others).append(" more")
            if (muted) append(" · muted")
        }

        // 1.9.28 item 8: unknown-caller reputation from the owner's own
        // history/blocklist only, on the incoming notification. Saved
        // contacts are never labelled; no-history stays unlabelled.
        val reputationLabel = if (ringing &&
            primary.contactName.isBlank() && primary.number.isNotBlank()
        ) {
            try {
                val assessment = com.lephono.bisto.data.ReputationLookup
                    .assess(context, primary.number, isContact = false)
                when (assessment.label) {
                    com.lephono.bisto.core.CallerReputation.Label.BLOCKED ->
                        context.getString(R.string.i28c_rep_blocked)
                    com.lephono.bisto.core.CallerReputation.Label
                        .LIKELY_NUISANCE ->
                        context.getString(R.string.i28c_rep_nuisance)
                    com.lephono.bisto.core.CallerReputation.Label.SUSPICIOUS ->
                        context.getString(R.string.i28c_rep_suspicious)
                    com.lephono.bisto.core.CallerReputation.Label.FAMILIAR,
                    com.lephono.bisto.core.CallerReputation.Label.REGULAR ->
                        context.getString(R.string.i28c_rep_familiar)
                    else -> ""
                }
            } catch (t: Throwable) {
                ""
            }
        } else {
            ""
        }
        val displayText = if (reputationLabel.isBlank()) {
            text
        } else {
            "$text · $reputationLabel"
        }

        val style = ringingStyle
        val contentIntent = PendingIntent.getActivity(
            context, 0,
            if (ringing && style == IncomingCallStyle.SQUARE) {
                IncomingSquareActivity.intent(context, primary.id)
            } else {
                LephonoInCallService.inCallIntent(context)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val channel = when {
            !ringing -> CHANNEL_ONGOING
            style == IncomingCallStyle.TOP -> CHANNEL_TOP
            // SQUARE unlocked: card is already on screen; keep this quiet.
            style == IncomingCallStyle.SQUARE -> CHANNEL_ONGOING
            else -> CHANNEL_INCOMING
        }
        val builder = Notification.Builder(context, channel)
            .setSmallIcon(
                if (ringing) android.R.drawable.sym_call_incoming
                else android.R.drawable.sym_call_outgoing
            )
            .setContentTitle(title)
            .setContentText(displayText)
            .setCategory(Notification.CATEGORY_CALL)
            .setOngoing(true)
            .setAutoCancel(false)
            .setContentIntent(contentIntent)
            .setVisibility(Notification.VISIBILITY_PUBLIC)

        loadPhoto(context, primary.contactPhotoUri)?.let { builder.setLargeIcon(it) }

        if (ringing) {
            // The ringtone itself is Telecom's job; this notification only needs to
            // appear without adding a second sound.
            when (style) {
                IncomingCallStyle.FULL ->
                    builder.setFullScreenIntent(contentIntent, true)
                IncomingCallStyle.TOP -> {
                    // Heads-up: high-importance channel + CallStyle (API 31+) is
                    // what SystemUI peeks as an incoming-call banner. No
                    // full-screen intent, or it would take the screen instead.
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        val person = Person.Builder()
                            .setName(primary.headline)
                            .setImportant(true)
                            .apply {
                                loadPhoto(context, primary.contactPhotoUri)?.let {
                                    setIcon(Icon.createWithBitmap(it))
                                }
                            }
                            .build()
                        builder.setStyle(
                            Notification.CallStyle.forIncomingCall(
                                person,
                                actionPending(context, ACTION_REJECT, primary.id, 1),
                                actionPending(context, ACTION_ANSWER, primary.id, 2)
                            )
                        )
                    }
                }
                IncomingCallStyle.SQUARE -> Unit // card activity is the UI
            }
            if (style != IncomingCallStyle.TOP ||
                Build.VERSION.SDK_INT < Build.VERSION_CODES.S
            ) {
                builder.addAction(
                    action(
                        context, ACTION_REJECT,
                        context.getString(R.string.reject), primary.id, 1
                    )
                )
                builder.addAction(
                    action(
                        context, ACTION_ANSWER,
                        context.getString(R.string.answer), primary.id, 2
                    )
                )
            }
        } else {
            if (primary.isActive && primary.connectTimeMillis > 0L) {
                builder.setWhen(primary.connectTimeMillis)
                builder.setUsesChronometer(true)
                builder.setShowWhen(true)
            }
            builder.addAction(
                action(
                    context, ACTION_TOGGLE_MUTE,
                    context.getString(if (muted) R.string.unmute else R.string.mute),
                    primary.id, 3
                )
            )
            builder.addAction(
                action(
                    context, ACTION_TOGGLE_SPEAKER,
                    context.getString(R.string.speaker), primary.id, 4
                )
            )
            builder.addAction(
                action(
                    context, ACTION_END,
                    context.getString(R.string.end_call), primary.id, 5
                )
            )
        }
        return builder.build()
    }

    private fun action(
        context: Context,
        action: String,
        label: String,
        callId: String,
        requestCode: Int
    ): Notification.Action {
        val intent = Intent(context, CallActionReceiver::class.java)
            .setAction(action)
            .putExtra(EXTRA_CALL_ID, callId)
        val pending = PendingIntent.getBroadcast(
            context, requestCode, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return Notification.Action.Builder(null, label, pending).build()
    }

    private fun actionPending(
        context: Context,
        action: String,
        callId: String,
        requestCode: Int
    ): PendingIntent {
        val intent = Intent(context, CallActionReceiver::class.java)
            .setAction(action)
            .putExtra(EXTRA_CALL_ID, callId)
        return PendingIntent.getBroadcast(
            context, requestCode, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    /** Small contact photo for the notification / CallStyle person, or null. */
    private fun loadPhoto(context: Context, photoUri: String): Bitmap? {
        if (photoUri.isBlank()) return null
        return try {
            val uri = Uri.parse(photoUri)
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, bounds)
            }
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= 128) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, opts)
            }
        } catch (t: Throwable) {
            null
        }
    }

    fun post(context: Context, notification: Notification) {
        try {
            val nm = context.getSystemService(NotificationManager::class.java)
            nm?.notify(NOTIFICATION_ID, notification)
        } catch (t: Throwable) {
        }
    }

    fun cancel(context: Context) {
        try {
            val nm = context.getSystemService(NotificationManager::class.java)
            nm?.cancel(NOTIFICATION_ID)
        } catch (t: Throwable) {
        }
    }

    private fun ensureChannels(context: Context) {
        try {
            val nm = context.getSystemService(NotificationManager::class.java) ?: return
            run {
                val incoming = NotificationChannel(
                    CHANNEL_INCOMING, context.getString(R.string.channel_incoming),
                    NotificationManager.IMPORTANCE_HIGH
                )
                incoming.description = context.getString(R.string.channel_incoming_desc)
                incoming.setSound(null, null)
                incoming.enableVibration(false)
                nm.createNotificationChannel(incoming)
            }
            run {
                val top = NotificationChannel(
                    CHANNEL_TOP, context.getString(R.string.channel_top),
                    NotificationManager.IMPORTANCE_HIGH
                )
                top.description = context.getString(R.string.channel_top_desc)
                top.setSound(null, null)
                // A short buzz is what makes pre-CallStyle builds peek; the
                // ringtone itself stays Telecom's.
                top.enableVibration(true)
                top.vibrationPattern = longArrayOf(0, 60)
                nm.createNotificationChannel(top)
            }
            run {
                val ongoing = NotificationChannel(
                    CHANNEL_ONGOING, context.getString(R.string.channel_ongoing),
                    NotificationManager.IMPORTANCE_LOW
                )
                ongoing.description = context.getString(R.string.channel_ongoing_desc)
                ongoing.setSound(null, null)
                ongoing.enableVibration(false)
                nm.createNotificationChannel(ongoing)
            }
        } catch (t: Throwable) {
        }
    }
}

/**
 * Notification actions for live calls. Exported=false in the manifest; the
 * PendingIntents above are what let the system deliver these on our behalf.
 */
class CallActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val callId = intent?.getStringExtra(CallNotification.EXTRA_CALL_ID)
        try {
            when (intent?.action) {
                CallNotification.ACTION_ANSWER -> {
                    // Answering a waiting call holds the current one.
                    if (LephonoInCallService.hasMultipleCalls()) {
                        LephonoInCallService.answerWaiting()
                    } else {
                        LephonoInCallService.answerById(callId)
                    }
                    try {
                        context.startActivity(LephonoInCallService.inCallIntent(context))
                    } catch (t: Throwable) {
                    }
                }
                CallNotification.ACTION_REJECT -> LephonoInCallService.rejectById(callId)
                CallNotification.ACTION_END -> LephonoInCallService.disconnectById(callId)
                CallNotification.ACTION_TOGGLE_MUTE -> LephonoInCallService.toggleMuted()
                CallNotification.ACTION_TOGGLE_SPEAKER -> {
                    val speaker = LephonoInCallService.currentRoute() ==
                        android.telecom.CallAudioState.ROUTE_SPEAKER
                    LephonoInCallService.setSpeaker(!speaker)
                }
            }
        } catch (t: Throwable) {
        }
        // The service refreshes the notification from its call callbacks; nudge it
        // for mute/speaker changes, which have no call-state callback.
        try {
            LephonoInCallService.instance?.refresh()
        } catch (t: Throwable) {
        }
    }
}
