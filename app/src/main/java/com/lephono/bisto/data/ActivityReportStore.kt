package com.lephono.bisto.data

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.lephono.bisto.R
import com.lephono.bisto.core.ActivityReportCore
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Periodic activity report (#28, 1.9.28) for Recent > Extras.
 *
 * Worker-less by design: one inexact AlarmManager alarm
 * (setAndAllowWhileIdle, no exact-alarm permission — Doze may delay
 * generation, the report window itself is still exact) that re-arms
 * itself for the next period end after every run, plus a boot
 * re-arm and a reconcile when Extras opens. So it "runs always"
 * without WorkManager or any network: elapsed periods are caught up
 * (one report each, capped/merged per [ActivityReportCore]) even if
 * the phone was off, and stored reports stay viewable in Extras
 * until deleted.
 *
 * Config + reports persist in their own prefs file. Backup/wipe:
 * [exportJson]/[importJson] for the coordinator's backup section
 * (import re-arms); the Memory wipe clears the prefs file wholesale
 * but [cancelAlarm] must run first (coordinator snippet).
 */
object ActivityReportStore {

    private const val PREFS = "lephono_activity_report"
    private const val KEY_CONFIG = "config"
    private const val KEY_REPORTS = "reports"
    const val CHANNEL_ID = "activity_report"
    const val ACTION_RUN = "com.lephono.bisto.ACTIVITY_REPORT_RUN"
    private const val REQUEST_CODE = 0x1A28
    private const val MAX_STORED_REPORTS = 60

    data class Config(
        val enabled: Boolean = false,
        /** Free choice, 1..365 days (10 is as valid as 7 or 30). */
        val intervalDays: Int = 7,
        val notify: Boolean = true,
        /** Start of the current, not-yet-reported period. */
        val periodStart: Long = 0L
    ) {
        fun nextDueAt(): Long = if (!enabled || periodStart <= 0L) {
            0L
        } else {
            ActivityReportCore.periodEnd(periodStart, intervalDays)
        }
    }

    private fun prefs(context: Context) =
        context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun config(context: Context): Config {
        val raw = prefs(context).getString(KEY_CONFIG, null) ?: return Config()
        return try {
            val o = JSONObject(raw)
            Config(
                enabled = o.optBoolean("enabled"),
                intervalDays = ActivityReportCore
                    .clampIntervalDays(o.optInt("intervalDays", 7)),
                notify = o.optBoolean("notify", true),
                periodStart = o.optLong("periodStart")
            )
        } catch (t: Throwable) {
            Config()
        }
    }

    private fun storeConfig(context: Context, config: Config) {
        prefs(context).edit().putString(
            KEY_CONFIG,
            JSONObject()
                .put("enabled", config.enabled)
                .put("intervalDays", config.intervalDays)
                .put("notify", config.notify)
                .put("periodStart", config.periodStart)
                .toString()
        ).apply()
    }

    /**
     * Save config. Enabling (or changing the interval while enabled)
     * starts a fresh period now — the next report covers
     * [now, now + N days) — so the window the owner picked is the
     * window they get, never a leftover partial period. Toggling
     * notifications alone does not restart the period.
     */
    fun saveConfig(
        context: Context,
        enabled: Boolean,
        intervalDays: Int,
        notify: Boolean
    ): Config {
        val previous = config(context)
        val days = ActivityReportCore.clampIntervalDays(intervalDays)
        val restart = enabled &&
            (!previous.enabled || previous.intervalDays != days ||
                previous.periodStart <= 0L)
        val next = Config(
            enabled = enabled,
            intervalDays = days,
            notify = notify,
            periodStart = when {
                !enabled -> previous.periodStart
                restart -> System.currentTimeMillis()
                else -> previous.periodStart
            }
        )
        storeConfig(context, next)
        if (next.enabled) arm(context, next) else cancelAlarm(context)
        return next
    }

    fun reports(context: Context): List<ActivityReportCore.Report> =
        decodeReports(prefs(context).getString(KEY_REPORTS, null))
            .sortedByDescending { it.periodEnd }

    fun deleteReport(context: Context, id: String) {
        storeReports(context, reports(context).filter { it.id != id })
    }

    private fun storeReports(
        context: Context,
        reports: List<ActivityReportCore.Report>
    ) {
        prefs(context).edit()
            .putString(KEY_REPORTS, encodeReports(reports))
            .apply()
    }

    /**
     * Generate reports for every elapsed period and re-arm for the
     * next period end. Called by the alarm, on boot, and when Extras
     * opens. Returns the newly generated reports (usually 0 or 1).
     */
    @Synchronized
    fun reconcile(context: Context): List<ActivityReportCore.Report> {
        val cfg = config(context)
        if (!cfg.enabled || cfg.periodStart <= 0L) return emptyList()
        val now = System.currentTimeMillis()
        val elapsed = ActivityReportCore.elapsedPeriods(
            cfg.periodStart, cfg.intervalDays, now
        )
        if (elapsed.isEmpty()) {
            arm(context, cfg)
            return emptyList()
        }
        val generated = elapsed.map { period ->
            generate(context, period, cfg.intervalDays, now)
        }
        val kept = (generated + reports(context))
            .sortedByDescending { it.periodEnd }
            .take(MAX_STORED_REPORTS)
        storeReports(context, kept)
        val nextCfg = cfg.copy(periodStart = elapsed.last().end)
        storeConfig(context, nextCfg)
        arm(context, nextCfg)
        if (cfg.notify) {
            generated.lastOrNull()?.let { notifyReport(context, it) }
        }
        return generated
    }

    /** Report for the current partial period, without disturbing it. */
    fun runNow(context: Context): ActivityReportCore.Report {
        val cfg = config(context)
        val now = System.currentTimeMillis()
        val start = if (cfg.periodStart > 0L) cfg.periodStart
        else now - cfg.intervalDays * 86_400_000L
        val report = generate(
            context,
            ActivityReportCore.Period(start, now),
            cfg.intervalDays,
            now
        )
        storeReports(
            context,
            (listOf(report) + reports(context))
                .sortedByDescending { it.periodEnd }
                .take(MAX_STORED_REPORTS)
        )
        return report
    }

    private fun generate(
        context: Context,
        period: ActivityReportCore.Period,
        intervalDays: Int,
        now: Long
    ): ActivityReportCore.Report {
        // Provider reads are best-effort: no permission / cleared log
        // yields honest zeroes, never a crash in the alarm receiver.
        val calls = try {
            CallLogRepo(context).load(20_000)
        } catch (t: Throwable) {
            emptyList()
        }
        val messages = try {
            SmsRepo(context).messagesBetween(period.start, period.end, 20_000)
        } catch (t: Throwable) {
            emptyList()
        }
        return ActivityReportCore.aggregate(
            id = UUID.randomUUID().toString(),
            period = period,
            intervalDays = intervalDays,
            generatedAt = now,
            calls = calls,
            messages = messages
        )
    }

    private fun notifyReport(
        context: Context,
        report: ActivityReportCore.Report
    ) {
        try {
            ensureChannel(context)
            val openIntent = Intent().apply {
                setClassName(context.packageName, "com.lephono.bisto.MainActivity")
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val body = context.getString(
                R.string.i28e_report_notification_body,
                report.callsTotal,
                report.messagesIncoming + report.messagesOutgoing
            )
            val builder = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle(
                    context.getString(R.string.i28e_report_notification_title)
                )
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setContentIntent(
                    PendingIntent.getActivity(
                        context, REQUEST_CODE + 1, openIntent,
                        PendingIntent.FLAG_UPDATE_CURRENT or
                            PendingIntent.FLAG_IMMUTABLE
                    )
                )
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            val manager = context.applicationContext.getSystemService(
                Context.NOTIFICATION_SERVICE
            ) as NotificationManager
            manager.notify(REQUEST_CODE + 1, builder.build())
        } catch (t: Throwable) {
        }
    }

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        try {
            val manager = context.applicationContext.getSystemService(
                Context.NOTIFICATION_SERVICE
            ) as NotificationManager
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                manager.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL_ID,
                        context.getString(R.string.i28e_report_channel),
                        NotificationManager.IMPORTANCE_DEFAULT
                    ).apply {
                        description =
                            context.getString(R.string.i28e_report_channel_desc)
                    }
                )
            }
        } catch (t: Throwable) {
        }
    }

    private fun pending(context: Context): PendingIntent {
        val intent = Intent(context, ActivityReportReceiver::class.java).apply {
            action = ACTION_RUN
        }
        return PendingIntent.getBroadcast(
            context, REQUEST_CODE, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun arm(context: Context, cfg: Config) {
        val due = cfg.nextDueAt()
        if (due <= 0L) return
        try {
            ensureChannel(context)
            val alarms = context.applicationContext
                .getSystemService(Context.ALARM_SERVICE) as AlarmManager
            // Inexact (Doze may delay generation; the report window
            // stays exact). No exact-alarm permission, no worker.
            alarms.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP, due, pending(context)
            )
        } catch (t: Throwable) {
        }
    }

    /** Cancel the periodic alarm (disable / Memory wipe). */
    fun cancelAlarm(context: Context) {
        try {
            val alarms = context.applicationContext
                .getSystemService(Context.ALARM_SERVICE) as AlarmManager
            alarms.cancel(pending(context))
        } catch (t: Throwable) {
        }
    }

    // ---- Backup codec (coordinator wires into Backup.kt) ---------------

    fun exportJson(context: Context): String {
        val cfg = config(context)
        return JSONObject()
            .put(
                "config", JSONObject()
                    .put("enabled", cfg.enabled)
                    .put("intervalDays", cfg.intervalDays)
                    .put("notify", cfg.notify)
                    .put("periodStart", cfg.periodStart)
            )
            .put("reports", JSONArray(encodeReports(reports(context))))
            .toString()
    }

    /** Restore config + reports; re-arms and catches up if enabled. */
    fun importJson(context: Context, raw: String): Int {
        val root = try {
            JSONObject(raw)
        } catch (t: Throwable) {
            return 0
        }
        val c = root.optJSONObject("config")
        if (c != null) {
            storeConfig(
                context,
                Config(
                    enabled = c.optBoolean("enabled"),
                    intervalDays = ActivityReportCore
                        .clampIntervalDays(c.optInt("intervalDays", 7)),
                    notify = c.optBoolean("notify", true),
                    periodStart = c.optLong("periodStart")
                )
            )
        }
        val restored = decodeReports(
            root.optJSONArray("reports")?.toString()
        )
        storeReports(context, restored.take(MAX_STORED_REPORTS))
        reconcile(context)
        return restored.size
    }

    fun encodeReports(reports: List<ActivityReportCore.Report>): String {
        val array = JSONArray()
        for (report in reports) {
            array.put(
                JSONObject()
                    .put("id", report.id)
                    .put("periodStart", report.periodStart)
                    .put("periodEnd", report.periodEnd)
                    .put("generatedAt", report.generatedAt)
                    .put("intervalDays", report.intervalDays)
                    .put("callsTotal", report.callsTotal)
                    .put("callsIncoming", report.callsIncoming)
                    .put("callsOutgoing", report.callsOutgoing)
                    .put("callsMissed", report.callsMissed)
                    .put("talkSeconds", report.talkSeconds)
                    .put("messagesIncoming", report.messagesIncoming)
                    .put("messagesOutgoing", report.messagesOutgoing)
                    .put("top", JSONArray().apply {
                        report.topContacts.forEach { top ->
                            put(
                                JSONObject()
                                    .put("name", top.name)
                                    .put("number", top.number)
                                    .put("calls", top.calls)
                                    .put("messages", top.messages)
                                    .put("talkSeconds", top.talkSeconds)
                            )
                        }
                    })
            )
        }
        return array.toString()
    }

    fun decodeReports(raw: String?): List<ActivityReportCore.Report> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val array = JSONArray(raw)
            val out = ArrayList<ActivityReportCore.Report>(array.length())
            for (i in 0 until array.length()) {
                val o = array.optJSONObject(i) ?: continue
                val id = o.optString("id")
                if (id.isBlank()) continue
                val topArray = o.optJSONArray("top")
                val top = ArrayList<ActivityReportCore.ContactActivity>()
                if (topArray != null) {
                    for (j in 0 until topArray.length()) {
                        val t = topArray.optJSONObject(j) ?: continue
                        top.add(
                            ActivityReportCore.ContactActivity(
                                name = t.optString("name"),
                                number = t.optString("number"),
                                calls = t.optInt("calls"),
                                messages = t.optInt("messages"),
                                talkSeconds = t.optLong("talkSeconds")
                            )
                        )
                    }
                }
                out.add(
                    ActivityReportCore.Report(
                        id = id,
                        periodStart = o.optLong("periodStart"),
                        periodEnd = o.optLong("periodEnd"),
                        generatedAt = o.optLong("generatedAt"),
                        intervalDays = o.optInt("intervalDays", 7),
                        callsTotal = o.optInt("callsTotal"),
                        callsIncoming = o.optInt("callsIncoming"),
                        callsOutgoing = o.optInt("callsOutgoing"),
                        callsMissed = o.optInt("callsMissed"),
                        talkSeconds = o.optLong("talkSeconds"),
                        messagesIncoming = o.optInt("messagesIncoming"),
                        messagesOutgoing = o.optInt("messagesOutgoing"),
                        topContacts = top
                    )
                )
            }
            out
        } catch (t: Throwable) {
            emptyList()
        }
    }
}

/**
 * Periodic-alarm target + boot re-arm for the activity report.
 * Declared by the coordinator in the manifest (exported=false,
 * BOOT_COMPLETED filter); until then Extras-open reconcile still
 * catches up, but nothing generates while the app stays closed.
 */
class ActivityReportReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED,
            ActivityReportStore.ACTION_RUN ->
                ActivityReportStore.reconcile(context)
        }
    }
}
