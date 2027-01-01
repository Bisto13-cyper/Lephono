package com.lephono.bisto.data

import android.content.Context
import com.lephono.bisto.core.CallDurationGuard

/**
 * 1.9.28 item 11 store: the duration-guard [CallDurationGuard.Config]
 * in its own SharedPreferences file, so the settings section and the
 * in-call watcher read/write it without touching Prefs/Settings.
 * Backup/wipe via [exportAll]/[importAll]/[clear].
 */
object CallDurationGuardPrefs {

    private const val PREFS = "lephono_call_duration_guard"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_THRESHOLD = "threshold_minutes"
    private const val KEY_VIBRATE = "vibrate"
    private const val KEY_NOTIFY = "notify"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun load(context: Context): CallDurationGuard.Config {
        val sp = prefs(context)
        return CallDurationGuard.Config(
            enabled = sp.getBoolean(KEY_ENABLED, false),
            thresholdMinutes = CallDurationGuard.clampThreshold(
                sp.getInt(
                    KEY_THRESHOLD,
                    CallDurationGuard.DEFAULT_THRESHOLD_MINUTES
                )
            ),
            vibrate = sp.getBoolean(KEY_VIBRATE, true),
            notify = sp.getBoolean(KEY_NOTIFY, true)
        )
    }

    fun save(context: Context, config: CallDurationGuard.Config) {
        prefs(context).edit()
            .putBoolean(KEY_ENABLED, config.enabled)
            .putInt(
                KEY_THRESHOLD,
                CallDurationGuard.clampThreshold(config.thresholdMinutes)
            )
            .putBoolean(KEY_VIBRATE, config.vibrate)
            .putBoolean(KEY_NOTIFY, config.notify)
            .apply()
    }

    // ---- Backup / wipe ----------------------------------------------------

    fun exportAll(context: Context): Map<String, String> {
        val config = load(context)
        return mapOf(
            KEY_ENABLED to config.enabled.toString(),
            KEY_THRESHOLD to config.thresholdMinutes.toString(),
            KEY_VIBRATE to config.vibrate.toString(),
            KEY_NOTIFY to config.notify.toString()
        )
    }

    fun importAll(context: Context, values: Map<String, String>): Int {
        if (values.isEmpty()) return 0
        val current = load(context)
        save(
            context,
            current.copy(
                enabled = values[KEY_ENABLED]?.toBooleanStrictOrNull()
                    ?: current.enabled,
                thresholdMinutes = values[KEY_THRESHOLD]?.toIntOrNull()
                    ?: current.thresholdMinutes,
                vibrate = values[KEY_VIBRATE]?.toBooleanStrictOrNull()
                    ?: current.vibrate,
                notify = values[KEY_NOTIFY]?.toBooleanStrictOrNull()
                    ?: current.notify
            )
        )
        return values.keys.count {
            it in setOf(KEY_ENABLED, KEY_THRESHOLD, KEY_VIBRATE, KEY_NOTIFY)
        }
    }

    fun clear(context: Context) {
        prefs(context).edit().clear().apply()
    }
}
