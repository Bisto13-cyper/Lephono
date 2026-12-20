package com.lephono.bisto.platform

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.telecom.Call

/**
 * The ongoing / incoming call notification.
 *
 * This is not decoration: on Android 10+ (and strictly on 14+) an app in the
 * background cannot always start its in-call activity, so the full-screen-intent
 * notification is what reliably puts Answer/Reject in front of the owner, and the
 * ongoing notification is how they get back to a call they navigated away from.
 * Answer / Reject / End / Mute / Speaker actions go to [CallActionReceiver].
 */
object CallNotification {

    const val NOTIFICATION_ID = 4101
    private const val CHANNEL_INCOMING = "lephono_calls_incoming"
    private const val CHANNEL_ONGOING = "lephono_calls_ongoing"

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
        val text = buildString {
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

        val contentIntent = PendingIntent.getActivity(
            context, 0, LephonoInCallService.inCallIntent(context),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = Notification.Builder(
            context, if (ringing) CHANNEL_INCOMING else CHANNEL_ONGOING
        )
            .setSmallIcon(
                if (ringing) android.R.drawable.sym_call_incoming
                else android.R.drawable.sym_call_outgoing
            )
            .setContentTitle(title)
            .setContentText(text)
            .setCategory(Notification.CATEGORY_CALL)
            .setOngoing(true)
            .setAutoCancel(false)
            .setContentIntent(contentIntent)
            .setVisibility(Notification.VISIBILITY_PUBLIC)

        if (ringing) {
            // The ringtone itself is Telecom's job; this notification only needs to
            // appear, full-screen, without adding a second sound.
            builder.setFullScreenIntent(contentIntent, true)
            builder.addAction(action(context, ACTION_REJECT, "Reject", primary.id, 1))
            builder.addAction(action(context, ACTION_ANSWER, "Answer", primary.id, 2))
        } else {
            if (primary.isActive && primary.connectTimeMillis > 0L) {
                builder.setWhen(primary.connectTimeMillis)
                builder.setUsesChronometer(true)
                builder.setShowWhen(true)
            }
            builder.addAction(
                action(
                    context, ACTION_TOGGLE_MUTE,
                    if (muted) "Unmute" else "Mute", primary.id, 3
                )
            )
            builder.addAction(action(context, ACTION_TOGGLE_SPEAKER, "Speaker", primary.id, 4))
            builder.addAction(action(context, ACTION_END, "End", primary.id, 5))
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
            if (nm.getNotificationChannel(CHANNEL_INCOMING) == null) {
                val incoming = NotificationChannel(
                    CHANNEL_INCOMING, "Incoming calls", NotificationManager.IMPORTANCE_HIGH
                )
                incoming.description = "Full-screen incoming call alerts"
                incoming.setSound(null, null)
                incoming.enableVibration(false)
                nm.createNotificationChannel(incoming)
            }
            if (nm.getNotificationChannel(CHANNEL_ONGOING) == null) {
                val ongoing = NotificationChannel(
                    CHANNEL_ONGOING, "Ongoing calls", NotificationManager.IMPORTANCE_LOW
                )
                ongoing.description = "Return to the current call"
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
