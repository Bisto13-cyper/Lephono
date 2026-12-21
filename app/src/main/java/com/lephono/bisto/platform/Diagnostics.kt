package com.lephono.bisto.platform

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Telephony
import androidx.core.content.ContextCompat
import com.lephono.bisto.data.Prefs
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Diagnostics Center backend (1.8): role checks, screening log, crash log and
 * a redacted, shareable report. Phone numbers are masked everywhere in the
 * report (see [redact]) so it can be sent for support without leaking who
 * called or texted.
 *
 * INTEGRATION (parent): call [installCrashHandler] once early
 * (MainActivity.onCreate or AppModel init). Until then the crash log simply
 * stays empty; everything else works without it.
 */
object Diagnostics {

    private const val CRASH_DIR = "diagnostics"
    private const val CRASH_FILE = "crash.log"
    private const val MAX_CRASH_BYTES = 64 * 1024

    /** Runtime permissions Lephono can ask for (for the Permission Manager/report). */
    val RUNTIME_PERMISSIONS: List<String> = buildList {
        add(Manifest.permission.READ_CONTACTS)
        add(Manifest.permission.WRITE_CONTACTS)
        add(Manifest.permission.READ_CALL_LOG)
        add(Manifest.permission.WRITE_CALL_LOG)
        add(Manifest.permission.READ_PHONE_STATE)
        add(Manifest.permission.READ_PHONE_NUMBERS)
        add(Manifest.permission.CALL_PHONE)
        add(Manifest.permission.ANSWER_PHONE_CALLS)
        add(Manifest.permission.READ_SMS)
        add(Manifest.permission.SEND_SMS)
        add(Manifest.permission.RECEIVE_SMS)
        add(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            add(Manifest.permission.BLUETOOTH_CONNECT)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            add(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    fun isGranted(context: Context, permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) ==
            PackageManager.PERMISSION_GRANTED

    // ---- Redaction ----------------------------------------------------------

    /**
     * Mask phone-number-like runs and emails. Keeps the last two digits so
     * entries stay distinguishable ("***42") without identifying anyone.
     */
    fun redact(text: String): String {
        var out = text.replace(Regex("""[\w.+-]+@[\w-]+\.[\w.-]+"""), "***@***")
        out = out.replace(Regex("""\+?\d[\d\s\-()]{5,}\d""")) { m ->
            val digits = m.value.filter { it.isDigit() }
            if (digits.length >= 7) "***" + digits.takeLast(2) else m.value
        }
        return out
    }

    /** Mask a single number for display in the Diagnostics UI. */
    fun maskNumber(number: String): String {
        val digits = number.filter { it.isDigit() }
        return when {
            number.isBlank() -> ""
            digits.length >= 4 -> "***" + digits.takeLast(2)
            else -> "***"
        }
    }

    // ---- Crash log ------------------------------------------------------------

    @Volatile
    private var crashHandlerInstalled = false

    /**
     * Record uncaught exceptions to files/diagnostics/crash.log (capped,
     * redacted), then hand over to the previous handler so the crash behaves
     * exactly as before. Safe to call more than once.
     */
    fun installCrashHandler(context: Context) {
        if (crashHandlerInstalled) return
        crashHandlerInstalled = true
        val appContext = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                val dir = File(appContext.filesDir, CRASH_DIR).apply { mkdirs() }
                val file = File(dir, CRASH_FILE)
                val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
                val entry = buildString {
                    append("== ").append(stamp).append(" thread=")
                        .append(thread.name).append('\n')
                    append(throwable.stackTraceToString().take(8000)).append('\n')
                }
                val existing = if (file.exists()) file.readText() else ""
                val combined = (existing + redact(entry)).takeLast(MAX_CRASH_BYTES)
                file.writeText(combined)
            } catch (t: Throwable) {
                // Never let diagnostics break crash handling itself.
            }
            previous?.uncaughtException(thread, throwable)
        }
    }

    fun crashLog(context: Context): String = try {
        val file = File(File(context.filesDir, CRASH_DIR), CRASH_FILE)
        if (file.exists()) redact(file.readText()) else ""
    } catch (t: Throwable) {
        ""
    }

    fun clearCrashLog(context: Context) {
        try {
            File(File(context.filesDir, CRASH_DIR), CRASH_FILE).delete()
        } catch (t: Throwable) {
        }
    }

    // ---- Storage (Storage Manager) -------------------------------------------

    data class StorageSizes(
        val cacheBytes: Long,
        val filesBytes: Long,
        val recordingsBytes: Long,
        val recordingsCount: Int,
        val localBackupsBytes: Long,
        val localBackupsCount: Int,
        val databaseBytes: Long,
        val externalBytes: Long
    ) {
        val totalBytes: Long
            get() = cacheBytes + filesBytes + databaseBytes + externalBytes
    }

    fun dirSize(file: File?): Long {
        if (file == null || !file.exists()) return 0L
        if (file.isFile) return file.length()
        var total = 0L
        file.listFiles()?.forEach { total += dirSize(it) }
        return total
    }

    private fun fileCount(dir: File): Int =
        dir.listFiles()?.count { it.isFile } ?: 0

    fun storageSizes(context: Context): StorageSizes {
        val recordings = File(context.filesDir, "recordings")
        val backups = File(context.filesDir, "backups")
        return StorageSizes(
            cacheBytes = dirSize(context.cacheDir) + dirSize(context.externalCacheDir),
            filesBytes = dirSize(context.filesDir),
            recordingsBytes = dirSize(recordings),
            recordingsCount = fileCount(recordings),
            localBackupsBytes = dirSize(backups),
            localBackupsCount = fileCount(backups),
            databaseBytes = dirSize(context.getDatabasePath("lephono.db").parentFile),
            externalBytes = dirSize(context.getExternalFilesDir(null))
        )
    }

    /** Delete cache contents; returns bytes freed (best effort). */
    fun clearCache(context: Context): Long {
        val before = dirSize(context.cacheDir) + dirSize(context.externalCacheDir)
        deleteContents(context.cacheDir)
        context.externalCacheDir?.let { deleteContents(it) }
        return (before - dirSize(context.cacheDir)).coerceAtLeast(0L)
    }

    /** Delete mic-side call recordings in files/recordings. */
    fun clearRecordings(context: Context): Long =
        clearDir(File(context.filesDir, "recordings"))

    /** Delete local backup copies in files/backups (SAF/Drive files untouched). */
    fun clearLocalBackups(context: Context): Long =
        clearDir(File(context.filesDir, "backups"))

    private fun clearDir(dir: File): Long {
        val before = dirSize(dir)
        deleteContents(dir)
        return (before - dirSize(dir)).coerceAtLeast(0L)
    }

    private fun deleteContents(dir: File) {
        try {
            dir.listFiles()?.forEach { child ->
                try {
                    if (child.isDirectory) child.deleteRecursively() else child.delete()
                } catch (t: Throwable) {
                }
            }
        } catch (t: Throwable) {
        }
    }

    // ---- Report ---------------------------------------------------------------

    /**
     * The full diagnostic report as plain text, numbers redacted. This is
     * what Export/Share sends; the UI also saves it as a .txt via SAF.
     */
    fun report(context: Context): String {
        val prefs = Prefs(context)
        val settings = prefs.load()
        val role = Role.diagnose(context)
        val sizes = storageSizes(context)
        val version = try {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "?"
        } catch (t: Throwable) {
            "?"
        }
        val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        val sb = StringBuilder()
        sb.appendLine("Lephono diagnostic report")
        sb.appendLine("Generated: $stamp")
        sb.appendLine("App version: $version (${context.packageName})")
        sb.appendLine(
            "Device: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} " +
                "(API ${Build.VERSION.SDK_INT})"
        )
        sb.appendLine()
        sb.appendLine("== Default apps / roles ==")
        sb.appendLine("Dialer role held: ${role.held} (available: ${role.available})")
        sb.appendLine("Default dialer package: ${role.defaultDialerPackage ?: "unknown"}")
        val smsPkg = try {
            Telephony.Sms.getDefaultSmsPackage(context)
        } catch (t: Throwable) {
            null
        }
        sb.appendLine("Default SMS package: ${smsPkg ?: "unknown"} (Lephono: ${smsPkg == context.packageName})")
        sb.appendLine(
            "Call screening: held=${role.callScreeningHeld} active=${role.callScreeningActive} " +
                "service=${role.hasCallScreeningService} available=${role.callScreeningAvailable}"
        )
        sb.appendLine("Handles ACTION_DIAL: ${role.handlesDial}, VIEW tel: ${role.handlesViewTel}")
        sb.appendLine("InCallService declared: ${role.hasInCallService}")
        sb.appendLine("Full-screen intent allowed: ${role.fullScreenIntentAllowed}")
        sb.appendLine()
        sb.appendLine("== Permissions ==")
        for (perm in RUNTIME_PERMISSIONS) {
            sb.appendLine("${perm.substringAfterLast('.')}: ${if (isGranted(context, perm)) "granted" else "denied"}")
        }
        sb.appendLine()
        sb.appendLine("== Notification channels ==")
        try {
            val nm = context.getSystemService(NotificationManager::class.java)
            sb.appendLine("Notifications enabled: ${nm?.areNotificationsEnabled()}")
            nm?.notificationChannels?.forEach { ch ->
                sb.appendLine("${ch.id}: importance=${ch.importance}")
            }
        } catch (t: Throwable) {
            sb.appendLine("(unavailable)")
        }
        sb.appendLine()
        sb.appendLine("== SIMs ==")
        val lines = Lines.list(context)
        if (lines.isEmpty()) {
            sb.appendLine("(none visible; permission or no SIM)")
        } else {
            lines.forEach { line ->
                val label = settings.simLabel(line.subId) ?: line.label
                sb.appendLine(
                    "slot=${line.slot} subId=${line.subId} label=$label carrier=${line.carrier} " +
                        "number=${maskNumber(line.number)}"
                )
            }
        }
        sb.appendLine("Lephono default call SIM subId: ${settings.defaultSimSubId}")
        sb.appendLine("Lephono default SMS SIM subId: ${settings.defaultSmsSimSubId}")
        sb.appendLine()
        sb.appendLine("== Settings summary ==")
        sb.appendLine(
            "theme=${settings.theme} accent=${settings.accent} language=${settings.language} " +
                "iconStyle=${settings.iconStyle} density=${settings.density}"
        )
        sb.appendLine(
            "appLock=${settings.appLockEnabled} hideContacts=${settings.hideContacts} " +
                "features=${settings.featureToggles} experimental=${settings.experimentalFlags}"
        )
        sb.appendLine(
            "scheduledBackup=${prefs.scheduledBackupEnabled()} " +
                "intervalDays=${prefs.scheduledBackupIntervalDays()} " +
                "folderChosen=${prefs.backupFolderUri() != null} " +
                "lastOk=${prefs.lastBackupSuccessAt()} lastError=${prefs.lastBackupError() ?: "none"}"
        )
        sb.appendLine()
        sb.appendLine("== Storage (bytes) ==")
        sb.appendLine(
            "total=${sizes.totalBytes} cache=${sizes.cacheBytes} files=${sizes.filesBytes} " +
                "recordings=${sizes.recordingsBytes} (${sizes.recordingsCount}) " +
                "localBackups=${sizes.localBackupsBytes} (${sizes.localBackupsCount}) " +
                "database=${sizes.databaseBytes} external=${sizes.externalBytes}"
        )
        sb.appendLine()
        sb.appendLine("== Screening log (recent, redacted) ==")
        val log = ScreeningPrefs.log(context)
        if (log.isEmpty()) {
            sb.appendLine("(empty)")
        } else {
            log.take(30).forEach { e ->
                val whenText = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
                    .format(Date(e.timeMillis))
                sb.appendLine("$whenText ${maskNumber(e.number)} ${e.action} ${e.reason}")
            }
        }
        sb.appendLine()
        sb.appendLine("== USSD history (recent, redacted) ==")
        val ussd = com.lephono.bisto.data.UssdHistoryStore.all(context)
        if (ussd.isEmpty()) {
            sb.appendLine("(empty)")
        } else {
            ussd.take(20).forEach { e ->
                val whenText = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
                    .format(Date(e.timeMillis))
                sb.appendLine("$whenText ${e.code} sim=${e.simLabel} subId=${e.subId} -> ${e.result}")
            }
        }
        sb.appendLine()
        sb.appendLine("== Crash log (redacted) ==")
        val crash = crashLog(context)
        sb.appendLine(if (crash.isBlank()) "(empty)" else crash.takeLast(12000))
        return redact(sb.toString())
    }

    /** Share the report as plain text (the .txt export) via the system chooser. */
    fun shareReport(context: Context, chooserTitle: String) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "lephono-diagnostics.txt")
            putExtra(Intent.EXTRA_TEXT, report(context))
        }
        context.startActivity(
            Intent.createChooser(intent, chooserTitle)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}
