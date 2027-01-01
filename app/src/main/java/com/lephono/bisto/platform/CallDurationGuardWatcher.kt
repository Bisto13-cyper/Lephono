package com.lephono.bisto.platform

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.lephono.bisto.R
import com.lephono.bisto.core.CallDurationGuard
import com.lephono.bisto.core.VibrationChoice
import com.lephono.bisto.data.CallDurationGuardPrefs

/**
 * 1.9.28 item 11 wiring: arms one timer per connected call and alerts
 * ONCE when it reaches the owner's threshold (vibration and/or a
 * notification, per settings). It never ends, holds or otherwise
 * touches the call.
 *
 * [sync] is called from the in-call service's refresh with the live
 * snapshots; timers for calls that ended are dropped, a threshold
 * changed mid-call re-arms, and a call that already alerted never
 * alerts again. Held calls still count — the call is still going.
 */
object CallDurationGuardWatcher {

    private const val CHANNEL = "lephono_call_guard"
    private const val NOTIFICATION_ID = 4102

    private val handler = Handler(Looper.getMainLooper())
    private val armed = HashMap<String, Runnable>()
    private val armedThreshold = HashMap<String, Int>()
    private val alerted = HashSet<String>()

    @Synchronized
    fun sync(context: Context, snapshots: List<CallSnapshot>) {
        val app = context.applicationContext
        val config = try {
            CallDurationGuardPrefs.load(app)
        } catch (t: Throwable) {
            CallDurationGuard.Config()
        }
        val connected = snapshots.filter {
            (it.isActive || it.isHolding) && it.connectTimeMillis > 0L
        }
        val liveIds = connected.map { it.id }.toSet()

        // Drop timers/state for calls that are gone.
        for (id in armed.keys.filter { it !in liveIds }) {
            armed.remove(id)?.let { handler.removeCallbacks(it) }
            armedThreshold.remove(id)
        }
        alerted.retainAll(liveIds)

        if (!config.enabled) {
            for ((_, runnable) in armed) handler.removeCallbacks(runnable)
            armed.clear()
            armedThreshold.clear()
            return
        }

        val now = System.currentTimeMillis()
        for (snapshot in connected) {
            if (snapshot.id in alerted) continue
            if (armed.containsKey(snapshot.id) &&
                armedThreshold[snapshot.id] == config.thresholdMinutes
            ) {
                continue
            }
            // New call, or the threshold changed under an armed timer.
            armed.remove(snapshot.id)?.let { handler.removeCallbacks(it) }
            armedThreshold.remove(snapshot.id)
            val delay = CallDurationGuard.delayUntilAlert(
                config, snapshot.connectTimeMillis, now
            ) ?: continue
            val callId = snapshot.id
            val headline = snapshot.headline
            val runnable = Runnable { fire(app, config, callId, headline) }
            armed[callId] = runnable
            armedThreshold[callId] = config.thresholdMinutes
            handler.postDelayed(runnable, delay)
        }
    }

    @Synchronized
    fun stopAll() {
        for ((_, runnable) in armed) handler.removeCallbacks(runnable)
        armed.clear()
        armedThreshold.clear()
        alerted.clear()
    }

    private fun fire(
        context: Context,
        config: CallDurationGuard.Config,
        callId: String,
        headline: String
    ) {
        synchronized(this) {
            if (!alerted.add(callId)) return
            armed.remove(callId)
            armedThreshold.remove(callId)
        }
        // Alert only. Nothing here touches the call itself.
        if (config.vibrate) {
            try {
                val ringerMode = context
                    .getSystemService(AudioManager::class.java)?.ringerMode
                    ?: AudioManager.RINGER_MODE_NORMAL
                if (VibrationChoice.mayVibrate(ringerMode)) {
                    vibrator(context)?.vibrate(
                        VibrationEffect.createWaveform(
                            longArrayOf(0, 250, 150, 250), -1
                        )
                    )
                }
            } catch (t: Throwable) {
            }
        }
        if (config.notify) {
            try {
                postNotification(context, config, headline)
            } catch (t: Throwable) {
            }
        }
    }

    private fun postNotification(
        context: Context,
        config: CallDurationGuard.Config,
        headline: String
    ) {
        val nm = context.getSystemService(NotificationManager::class.java)
            ?: return
        val channel = NotificationChannel(
            CHANNEL,
            context.getString(R.string.i28c_guard_channel),
            NotificationManager.IMPORTANCE_DEFAULT
        )
        channel.description =
            context.getString(R.string.i28c_guard_channel_desc)
        channel.setSound(null, null)
        channel.enableVibration(false)
        nm.createNotificationChannel(channel)

        val contentIntent = PendingIntent.getActivity(
            context, 0,
            LephonoInCallService.inCallIntent(context),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = Notification.Builder(context, CHANNEL)
            .setSmallIcon(android.R.drawable.sym_call_outgoing)
            .setContentTitle(
                context.getString(
                    R.string.i28c_guard_alert_title,
                    config.thresholdMinutes
                )
            )
            .setContentText(
                context.getString(R.string.i28c_guard_alert_body, headline)
            )
            .setCategory(Notification.CATEGORY_CALL)
            .setAutoCancel(true)
            .setContentIntent(contentIntent)
            .build()
        nm.notify(NOTIFICATION_ID, notification)
    }

    private fun vibrator(context: Context): Vibrator? = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(VibratorManager::class.java)
                ?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Vibrator::class.java)
        }
    } catch (t: Throwable) {
        null
    }
}
