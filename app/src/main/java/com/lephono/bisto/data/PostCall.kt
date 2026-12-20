package com.lephono.bisto.data

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.app.NotificationCompat
import com.lephono.bisto.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONObject

/**
 * The post-call bar: what just happened, and the four things the owner most
 * likely wants next (recall, block, remind, close). [show] is called when a
 * call ends; the in-app bar observes [state], and a notification carries the
 * same actions when the owner has already left the app.
 *
 * Notification actions broadcast to `ui.PostCallReceiver`
 * (com.lephono.bisto.ui.PostCallReceiver) with [ACTION_RECALL] /
 * [ACTION_BLOCK] / [ACTION_REMIND] / [ACTION_CLOSE] and extras
 * [EXTRA_NUMBER], [EXTRA_SUB_ID], [EXTRA_NAME] (plus started-at and
 * recording path). Tapping the notification body opens MainActivity with
 * `postcall=1`. The receiver is declared by the coordinator in the
 * manifest; until then the in-app bar still works and the notification
 * actions simply go nowhere.
 *
 * Settings live in the main `lephono` prefs file (same file [Prefs] uses)
 * under the KEY_* constants below, so the settings screen can bind them
 * directly or through the typed accessors here.
 *
 * Blocked-number skipping: the blocklist lives in the app database
 * (BlocklistRepo) and this object deliberately does not open it — it runs
 * on the call-end path. The in-call service checks [skipBlocked] against
 * the blocklist before calling [show], so blocked calls never surface.
 */
object PostCall {

    data class Info(
        val number: String = "",
        val name: String = "",
        val simLabel: String = "",
        val subId: Int = -1,
        val startedAt: Long = 0L,
        val endedAt: Long = 0L,
        val durationSec: Long = 0L,
        val dropped: Boolean = false,
        val recordingPath: String = "",
        val wasIncoming: Boolean = false,
        val disconnectCode: Int = 0
    )

    const val CHANNEL_ID = "post_call"
    const val NOTIFICATION_ID = 4201

    const val ACTION_RECALL = "com.lephono.bisto.POSTCALL_RECALL"
    const val ACTION_BLOCK = "com.lephono.bisto.POSTCALL_BLOCK"
    const val ACTION_REMIND = "com.lephono.bisto.POSTCALL_REMIND"
    const val ACTION_CLOSE = "com.lephono.bisto.POSTCALL_CLOSE"

    const val EXTRA_NUMBER = "number"
    const val EXTRA_SUB_ID = "subId"
    const val EXTRA_NAME = "name"
    const val EXTRA_STARTED_AT = "startedAt"
    const val EXTRA_RECORDING_PATH = "recordingPath"
    const val EXTRA_SIM_LABEL = "simLabel"
    const val EXTRA_POSTCALL = "postcall"

    // Settings keys in the main "lephono" prefs file.
    const val KEY_POST_CALL_BAR = "post_call_bar"
    const val KEY_DISMISS_SEC = "post_call_dismiss_sec"
    const val KEY_SKIP_SHORT = "post_call_skip_short"
    const val KEY_SKIP_BLOCKED = "post_call_skip_blocked"
    const val KEY_RECONNECT_PROMPT = "reconnect_prompt"
    const val KEY_RECONNECT_COUNTDOWN_SEC = "reconnect_countdown_sec"

    private const val PREFS_NAME = "lephono"
    private const val KEY_LAST_CALL = "post_call_last"

    const val DEFAULT_DISMISS_SEC = 12
    const val DEFAULT_RECONNECT_COUNTDOWN_SEC = 10

    private val _state = MutableStateFlow<Info?>(null)

    /** The call the post-call bar should currently show, or null. */
    val state: StateFlow<Info?> = _state

    // Lazy so the pure shouldShow() core stays loadable in JVM unit tests,
    // where android.os.Handler is a stub.
    private val handler: Handler by lazy { Handler(Looper.getMainLooper()) }
    private var autoDismiss: Runnable? = null

    /** True while the owner has a bar dialog open: auto-dismiss waits. */
    @Volatile
    private var autoDismissPaused: Boolean = false

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    // ---- Settings accessors --------------------------------------------------

    fun barEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_POST_CALL_BAR, true)

    fun setBarEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_POST_CALL_BAR, enabled).apply()
    }

    /** Seconds before the bar/notification dismiss themselves; 0 = stay. */
    fun dismissSec(context: Context): Int =
        prefs(context).getInt(KEY_DISMISS_SEC, DEFAULT_DISMISS_SEC).coerceIn(0, 300)

    fun setDismissSec(context: Context, seconds: Int) {
        prefs(context).edit()
            .putInt(KEY_DISMISS_SEC, seconds.coerceIn(0, 300)).apply()
    }

    fun skipShort(context: Context): Boolean =
        prefs(context).getBoolean(KEY_SKIP_SHORT, true)

    fun setSkipShort(context: Context, skip: Boolean) {
        prefs(context).edit().putBoolean(KEY_SKIP_SHORT, skip).apply()
    }

    fun skipBlocked(context: Context): Boolean =
        prefs(context).getBoolean(KEY_SKIP_BLOCKED, true)

    fun setSkipBlocked(context: Context, skip: Boolean) {
        prefs(context).edit().putBoolean(KEY_SKIP_BLOCKED, skip).apply()
    }

    /** Offer fast-reconnect (countdown redial) after a dropped call. */
    fun reconnectPromptEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_RECONNECT_PROMPT, true)

    fun setReconnectPromptEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_RECONNECT_PROMPT, enabled).apply()
    }

    fun reconnectCountdownSec(context: Context): Int =
        prefs(context).getInt(
            KEY_RECONNECT_COUNTDOWN_SEC, DEFAULT_RECONNECT_COUNTDOWN_SEC
        ).coerceIn(0, 120)

    fun setReconnectCountdownSec(context: Context, seconds: Int) {
        prefs(context).edit()
            .putInt(KEY_RECONNECT_COUNTDOWN_SEC, seconds.coerceIn(0, 120)).apply()
    }

    // ---- Show / dismiss --------------------------------------------------------

    /**
     * Record [info] as the last call (always) and, when [shouldShow] allows
     * it or [force] is set, surface the bar ([state]) and its notification.
     */
    fun show(context: Context, info: Info, force: Boolean = false) {
        saveLast(context, info)
        if (!force && !shouldShow(context, info)) return
        _state.value = info
        postNotification(context, info)
        scheduleAutoDismiss(context, info)
    }

    /** Hide the bar and cancel its notification. The last call stays saved. */
    fun dismiss(context: Context) {
        autoDismissPaused = false
        autoDismiss?.let { handler.removeCallbacks(it) }
        autoDismiss = null
        _state.value = null
        try {
            val manager = context.applicationContext
                .getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.cancel(NOTIFICATION_ID)
        } catch (t: Throwable) {
            // Nothing to cancel is fine.
        }
    }

    /**
     * Whether the bar should appear for [info] under current settings.
     * Short calls (<3s) are skipped when [KEY_SKIP_SHORT] is on — except a
     * dropped call (the owner may want fast-reconnect) and a missed
     * incoming call (duration 0, incoming: the owner may want to call
     * back), which always show. Blocked numbers cannot be checked here
     * without opening the database; see the class doc.
     */
    fun shouldShow(context: Context, info: Info): Boolean =
        shouldShow(
            info = info,
            barEnabled = barEnabled(context),
            skipShort = skipShort(context),
            reconnectPrompt = reconnectPromptEnabled(context)
        )

    /**
     * Pure core of [shouldShow], for unit tests. A dropped call still
     * surfaces when the bar itself is off but the reconnect prompt is on:
     * the two settings are independent switches.
     */
    fun shouldShow(
        info: Info,
        barEnabled: Boolean,
        skipShort: Boolean,
        reconnectPrompt: Boolean = false
    ): Boolean {
        if (!barEnabled && !(info.dropped && reconnectPrompt)) return false
        val missedIncoming = info.wasIncoming && info.durationSec == 0L
        if (skipShort && info.durationSec < 3L && !info.dropped && !missedIncoming) {
            return false
        }
        return true
    }

    /**
     * Was this a dropped call (network/error death) rather than a normal
     * end? Only explicit error causes count. UNKNOWN deliberately does
     * not: several OEMs report UNKNOWN for an ordinary remote hangup, and
     * misreading that as a drop would auto-redial after normal calls.
     * Codes are android.telecom.DisconnectCause values (ERROR=1,
     * OTHER=9, CONNECTION_MANAGER_NOT_SUPPORTED=10), inlined so this
     * stays loadable in JVM unit tests.
     */
    fun isDropped(
        sawActiveOrDialing: Boolean,
        localHangup: Boolean,
        disconnectCode: Int
    ): Boolean = sawActiveOrDialing && !localHangup &&
        disconnectCode in intArrayOf(1, 9, 10)

    /** Pause/resume auto-dismiss while a bar dialog is open. */
    fun setAutoDismissPaused(context: Context, paused: Boolean) {
        autoDismissPaused = paused
        if (!paused) {
            _state.value?.let { scheduleAutoDismiss(context, it) }
        }
    }

    private fun scheduleAutoDismiss(context: Context, info: Info) {
        autoDismiss?.let { handler.removeCallbacks(it) }
        autoDismiss = null
        var seconds = dismissSec(context)
        // Never dismiss out from under a running reconnect countdown.
        if (info.dropped && reconnectPromptEnabled(context)) {
            seconds = maxOf(seconds, reconnectCountdownSec(context) + 2)
        }
        if (seconds <= 0) return
        val appContext = context.applicationContext
        val runnable = Runnable {
            // Only dismiss if this is still the call being shown; a newer
            // call resets the clock through its own show(). While a dialog
            // is open, wait instead of dismissing under the owner.
            if (_state.value == info) {
                if (autoDismissPaused) {
                    scheduleAutoDismiss(appContext, info)
                } else {
                    dismiss(appContext)
                }
            }
        }
        autoDismiss = runnable
        handler.postDelayed(runnable, seconds * 1000L)
    }

    // ---- Last call persistence -------------------------------------------------

    fun saveLast(context: Context, info: Info) {
        try {
            val json = JSONObject()
                .put("number", info.number)
                .put("name", info.name)
                .put("simLabel", info.simLabel)
                .put("subId", info.subId)
                .put("startedAt", info.startedAt)
                .put("endedAt", info.endedAt)
                .put("durationSec", info.durationSec)
                .put("dropped", info.dropped)
                .put("recordingPath", info.recordingPath)
                .put("wasIncoming", info.wasIncoming)
                .put("disconnectCode", info.disconnectCode)
            // commit(): the process may be reaped right after a call ends,
            // and "redial last" must still know the number.
            prefs(context).edit().putString(KEY_LAST_CALL, json.toString()).commit()
        } catch (t: Throwable) {
            // Persistence must never break call teardown.
        }
    }

    fun lastCall(context: Context): Info? {
        val raw = try {
            prefs(context).getString(KEY_LAST_CALL, null)
        } catch (t: Throwable) {
            null
        } ?: return null
        return try {
            val json = JSONObject(raw)
            Info(
                number = json.optString("number"),
                name = json.optString("name"),
                simLabel = json.optString("simLabel"),
                subId = json.optInt("subId", -1),
                startedAt = json.optLong("startedAt"),
                endedAt = json.optLong("endedAt"),
                durationSec = json.optLong("durationSec"),
                dropped = json.optBoolean("dropped"),
                recordingPath = json.optString("recordingPath"),
                wasIncoming = json.optBoolean("wasIncoming"),
                disconnectCode = json.optInt("disconnectCode")
            )
        } catch (t: Throwable) {
            null
        }
    }

    // ---- Notification ------------------------------------------------------------

    private fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.applicationContext
            .getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    context.getString(R.string.post_call_channel),
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply {
                    description = context.getString(R.string.post_call_channel_desc)
                }
            )
        }
    }

    private fun actionIntent(context: Context, action: String, info: Info): Intent =
        Intent(action).apply {
            setClassName(
                context.packageName,
                "com.lephono.bisto.ui.PostCallReceiver"
            )
            putExtra(EXTRA_NUMBER, info.number)
            putExtra(EXTRA_SUB_ID, info.subId)
            putExtra(EXTRA_NAME, info.name)
            putExtra(EXTRA_STARTED_AT, info.startedAt)
            putExtra(EXTRA_RECORDING_PATH, info.recordingPath)
            putExtra(EXTRA_SIM_LABEL, info.simLabel)
        }

    private fun actionPending(
        context: Context,
        requestCode: Int,
        action: String,
        info: Info
    ): PendingIntent = PendingIntent.getBroadcast(
        context,
        requestCode,
        actionIntent(context, action, info),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private fun postNotification(context: Context, info: Info) {
        try {
            ensureChannel(context)
            val display = info.name.ifBlank { info.number }
            val title = if (info.dropped) {
                context.getString(R.string.call_dropped)
            } else {
                context.getString(R.string.postcall_notification_title, display)
            }
            val bodyParts = ArrayList<String>()
            if (info.name.isNotBlank() && info.number.isNotBlank()) {
                bodyParts.add(info.number)
            }
            if (info.durationSec > 0) bodyParts.add(formatDuration(info.durationSec))
            if (info.simLabel.isNotBlank()) bodyParts.add(info.simLabel)
            val body = bodyParts.joinToString(" · ")

            val openIntent = Intent().apply {
                setClassName(context.packageName, context.packageName + ".MainActivity")
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_POSTCALL, 1)
                putExtra(EXTRA_NUMBER, info.number)
                putExtra(EXTRA_SUB_ID, info.subId)
                putExtra(EXTRA_NAME, info.name)
            }
            val openPending = PendingIntent.getActivity(
                context, 7300, openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val builder = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.sym_call_outgoing)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setContentIntent(openPending)
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setCategory(NotificationCompat.CATEGORY_CALL)

            var dismissSeconds = dismissSec(context)
            if (info.dropped && reconnectPromptEnabled(context)) {
                dismissSeconds =
                    maxOf(dismissSeconds, reconnectCountdownSec(context) + 2)
            }
            if (dismissSeconds > 0) {
                builder.setTimeoutAfter(dismissSeconds * 1000L)
            }

            if (info.number.isNotBlank()) {
                builder.addAction(
                    android.R.drawable.sym_action_call,
                    context.getString(R.string.recall),
                    actionPending(context, 7301, ACTION_RECALL, info)
                )
                builder.addAction(
                    android.R.drawable.ic_menu_close_clear_cancel,
                    context.getString(R.string.block_number),
                    actionPending(context, 7302, ACTION_BLOCK, info)
                )
                builder.addAction(
                    android.R.drawable.ic_lock_idle_alarm,
                    context.getString(R.string.remind_me),
                    actionPending(context, 7303, ACTION_REMIND, info)
                )
            }
            builder.addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                context.getString(R.string.close_bar),
                actionPending(context, 7304, ACTION_CLOSE, info)
            )

            val manager = context.applicationContext
                .getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            // Dropped silently by the system when POST_NOTIFICATIONS was
            // never granted; the in-app bar is unaffected.
            manager.notify(NOTIFICATION_ID, builder.build())
        } catch (t: Throwable) {
            // The bar (state) is already set; a notification failure must
            // not take call teardown down with it.
        }
    }

    /** mm:ss (h:mm:ss past an hour), locale-neutral digits. */
    private fun formatDuration(durationSec: Long): String {
        val total = durationSec.coerceAtLeast(0L)
        val hours = total / 3600
        val minutes = (total % 3600) / 60
        val seconds = total % 60
        return if (hours > 0) {
            "%d:%02d:%02d".format(hours, minutes, seconds)
        } else {
            "%d:%02d".format(minutes, seconds)
        }
    }
}
