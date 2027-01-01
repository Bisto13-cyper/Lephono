package com.lephono.bisto.platform

import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.StatFs
import android.provider.Telephony
import android.telecom.TelecomManager
import com.lephono.bisto.core.Settings
import com.lephono.bisto.data.Prefs
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 1.9.28 item 3: the checks behind the hidden Self-Check screen.
 *
 * Every check reads live Android state (roles, permissions, notification
 * channels, backup prefs, storage) and reports honestly:
 *  - PASS: verified working right now;
 *  - WARN: works partially, or a choice the owner may want to revisit
 *    (scheduled backup off, a role held by another app);
 *  - FAIL: broken for the feature that needs it (permission denied,
 *    backup folder access lost, almost no free storage);
 *  - INFO: a fact, neither good nor bad (feature toggles turned off).
 *
 * Nothing here requests a permission, changes a setting, sends anything
 * or touches the network (Lephono declares no INTERNET permission, and
 * one check verifies exactly that). Each check is guarded on its own: a
 * check that throws reports FAIL with the exception name instead of
 * taking the whole screen down or pretending to pass.
 *
 * [CheckItem.detail] is raw fact only (package names, counts, dates,
 * sizes, missing permission names); the screen supplies the localized
 * title and status label per [CheckItem.id].
 */
object SelfCheckEngine {

    enum class Status { PASS, WARN, FAIL, INFO }

    data class CheckItem(
        val id: String,
        val status: Status,
        val detail: String = ""
    )

    // Item ids; ui/screens/SelfCheckScreen.kt maps each to its title.
    const val ID_ROLE_DIALER = "role_dialer"
    const val ID_ROLE_SMS = "role_sms"
    const val ID_ROLE_SCREENING = "role_screening"
    const val ID_DEFAULT_DIALER = "default_dialer"
    const val ID_DEFAULT_SMS = "default_sms"
    const val ID_PERMISSIONS = "permissions_runtime"
    const val ID_NOTIFICATIONS = "notifications"
    const val ID_FULL_SCREEN = "full_screen_intent"
    const val ID_BACKUP_SCHEDULED = "backup_scheduled"
    const val ID_BACKUP_LAST = "backup_last"
    const val ID_BACKUP_FOLDER = "backup_folder_access"
    const val ID_STORAGE_SPACE = "storage_space"
    const val ID_STORAGE_WRITABLE = "storage_writable"
    const val ID_INTERNET_ABSENT = "internet_absent"
    const val ID_FEATURE_TOGGLES = "feature_toggles"
    const val ID_APP_ICON = "app_icon_aliases"

    private const val LOW_STORAGE_BYTES = 50L * 1024 * 1024

    /** Run every check. Call off the main thread (storage walk). */
    fun run(context: Context): List<CheckItem> {
        val app = context.applicationContext
        return listOf(
            guarded(ID_ROLE_DIALER) { roleDialer(app) },
            guarded(ID_ROLE_SMS) { roleSms(app) },
            guarded(ID_ROLE_SCREENING) { roleScreening(app) },
            guarded(ID_DEFAULT_DIALER) { defaultDialer(app) },
            guarded(ID_DEFAULT_SMS) { defaultSms(app) },
            guarded(ID_PERMISSIONS) { permissions(app) },
            guarded(ID_NOTIFICATIONS) { notifications(app) },
            guarded(ID_FULL_SCREEN) { fullScreen(app) },
            guarded(ID_BACKUP_SCHEDULED) { backupScheduled(app) },
            guarded(ID_BACKUP_LAST) { backupLast(app) },
            guarded(ID_BACKUP_FOLDER) { backupFolder(app) },
            guarded(ID_STORAGE_SPACE) { storageSpace(app) },
            guarded(ID_STORAGE_WRITABLE) { storageWritable(app) },
            guarded(ID_INTERNET_ABSENT) { internetAbsent(app) },
            guarded(ID_FEATURE_TOGGLES) { featureToggles(app) },
            guarded(ID_APP_ICON) { appIcon(app) }
        )
    }

    private fun guarded(id: String, block: () -> CheckItem): CheckItem = try {
        block()
    } catch (t: Throwable) {
        CheckItem(id, Status.FAIL, t.javaClass.simpleName)
    }

    // ---- Roles ----------------------------------------------------------------

    private fun roleDialer(context: Context): CheckItem =
        if (Role.isDialer(context)) {
            CheckItem(ID_ROLE_DIALER, Status.PASS, context.packageName)
        } else {
            CheckItem(
                ID_ROLE_DIALER, Status.WARN,
                telecom(context)?.defaultDialerPackage.orEmpty()
            )
        }

    private fun roleSms(context: Context): CheckItem =
        if (Role.isDefaultSms(context)) {
            CheckItem(ID_ROLE_SMS, Status.PASS, context.packageName)
        } else {
            CheckItem(
                ID_ROLE_SMS, Status.WARN,
                Telephony.Sms.getDefaultSmsPackage(context).orEmpty()
            )
        }

    private fun roleScreening(context: Context): CheckItem = when {
        Role.isCallScreeningHeld(context) ->
            CheckItem(ID_ROLE_SCREENING, Status.PASS, "ROLE_CALL_SCREENING")
        Role.isCallScreeningActive(context) ->
            // Active through the dialer role; blocking still truly works.
            CheckItem(ID_ROLE_SCREENING, Status.PASS, "ROLE_DIALER")
        else -> CheckItem(ID_ROLE_SCREENING, Status.WARN)
    }

    // ---- Default apps (what Android itself reports, not the role prompt) ------

    private fun defaultDialer(context: Context): CheckItem {
        val pkg = telecom(context)?.defaultDialerPackage
        return when {
            pkg == context.packageName ->
                CheckItem(ID_DEFAULT_DIALER, Status.PASS, pkg)
            pkg.isNullOrBlank() -> CheckItem(ID_DEFAULT_DIALER, Status.WARN)
            else -> CheckItem(ID_DEFAULT_DIALER, Status.WARN, pkg)
        }
    }

    private fun defaultSms(context: Context): CheckItem {
        val pkg = Telephony.Sms.getDefaultSmsPackage(context)
        return when {
            pkg == context.packageName ->
                CheckItem(ID_DEFAULT_SMS, Status.PASS, pkg)
            pkg.isNullOrBlank() -> CheckItem(ID_DEFAULT_SMS, Status.WARN)
            else -> CheckItem(ID_DEFAULT_SMS, Status.WARN, pkg)
        }
    }

    private fun telecom(context: Context): TelecomManager? = try {
        context.getSystemService(TelecomManager::class.java)
    } catch (t: Throwable) {
        null
    }

    // ---- Permissions ------------------------------------------------------------

    private fun permissions(context: Context): CheckItem {
        val all = Diagnostics.RUNTIME_PERMISSIONS
        val missing = all.filter { !Diagnostics.isGranted(context, it) }
        val detail = "${all.size - missing.size}/${all.size}" +
            if (missing.isEmpty()) {
                ""
            } else {
                " · " + missing.joinToString(", ") { it.substringAfterLast('.') }
            }
        return CheckItem(
            ID_PERMISSIONS,
            if (missing.isEmpty()) Status.PASS else Status.FAIL,
            detail
        )
    }

    // ---- Notifications ------------------------------------------------------------

    private fun notifications(context: Context): CheckItem {
        val nm = context.getSystemService(NotificationManager::class.java)
            ?: return CheckItem(ID_NOTIFICATIONS, Status.FAIL)
        val enabled = nm.areNotificationsEnabled()
        val runtimeGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Diagnostics.isGranted(context, android.Manifest.permission.POST_NOTIFICATIONS)
        } else {
            true
        }
        val channels = try {
            nm.notificationChannels.filter { it.id.startsWith("lephono") }
        } catch (t: Throwable) {
            emptyList()
        }
        val silenced = channels.filter {
            it.importance == NotificationManager.IMPORTANCE_NONE
        }
        val detail = buildString {
            append(channels.size).append(" channels")
            if (silenced.isNotEmpty()) {
                append(" · off: ")
                append(silenced.joinToString(", ") { it.id })
            }
        }
        return CheckItem(
            ID_NOTIFICATIONS,
            when {
                !enabled || !runtimeGranted -> Status.FAIL
                silenced.isNotEmpty() -> Status.WARN
                channels.isEmpty() ->
                    // Channels are created on first use; none yet is a
                    // fact about a fresh install, not a failure.
                    Status.INFO
                else -> Status.PASS
            },
            detail
        )
    }

    private fun fullScreen(context: Context): CheckItem {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            return CheckItem(ID_FULL_SCREEN, Status.INFO, "Android <14")
        }
        val nm = context.getSystemService(NotificationManager::class.java)
        val allowed = nm?.canUseFullScreenIntent() == true
        return CheckItem(
            ID_FULL_SCREEN,
            if (allowed) Status.PASS else Status.WARN
        )
    }

    // ---- Backup -----------------------------------------------------------------

    private fun backupScheduled(context: Context): CheckItem {
        val prefs = Prefs(context)
        val enabled = prefs.scheduledBackupEnabled()
        val folder = prefs.backupFolderUri()
        return when {
            enabled && folder != null -> CheckItem(
                ID_BACKUP_SCHEDULED, Status.PASS,
                "${prefs.scheduledBackupIntervalDays()}d"
            )
            enabled -> CheckItem(ID_BACKUP_SCHEDULED, Status.FAIL)
            // Off is the owner's choice, not a defect.
            else -> CheckItem(ID_BACKUP_SCHEDULED, Status.INFO)
        }
    }

    private fun backupLast(context: Context): CheckItem {
        val prefs = Prefs(context)
        val lastOk = prefs.lastBackupSuccessAt()
        val error = prefs.lastBackupError()
        return when {
            error != null -> CheckItem(ID_BACKUP_LAST, Status.FAIL, error)
            lastOk > 0 -> CheckItem(
                ID_BACKUP_LAST, Status.PASS,
                SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(lastOk))
            )
            else -> CheckItem(ID_BACKUP_LAST, Status.INFO)
        }
    }

    private fun backupFolder(context: Context): CheckItem {
        val folder = Prefs(context).backupFolderUri()
            ?: return CheckItem(ID_BACKUP_FOLDER, Status.INFO)
        val persisted = try {
            context.contentResolver.persistedUriPermissions.any {
                it.uri.toString() == folder && it.isWritePermission
            }
        } catch (t: Throwable) {
            false
        }
        return CheckItem(
            ID_BACKUP_FOLDER,
            if (persisted) Status.PASS else Status.FAIL
        )
    }

    // ---- Storage ------------------------------------------------------------------

    private fun storageSpace(context: Context): CheckItem {
        val free = StatFs(context.filesDir.path).availableBytes
        val used = Diagnostics.storageSizes(context).totalBytes
        val detail = "free ${mb(free)} · Lephono ${mb(used)}"
        return CheckItem(
            ID_STORAGE_SPACE,
            if (free < LOW_STORAGE_BYTES) Status.FAIL else Status.PASS,
            detail
        )
    }

    private fun storageWritable(context: Context): CheckItem {
        val dir = context.filesDir
        val db = context.getDatabasePath("lephono.db")
        val writable = dir.exists() && dir.canWrite()
        val detail = buildString {
            append(if (db.exists()) "db ${mb(db.length())}" else "db -")
            val recordings = File(dir, "recordings")
            if (recordings.exists()) append(" · recordings ✓")
        }
        return CheckItem(
            ID_STORAGE_WRITABLE,
            if (writable) Status.PASS else Status.FAIL,
            detail
        )
    }

    private fun mb(bytes: Long): String =
        String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))

    // ---- Privacy + toggles ---------------------------------------------------------

    private fun internetAbsent(context: Context): CheckItem {
        @Suppress("DEPRECATION")
        val declared = context.packageManager
            .getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
            .requestedPermissions?.toSet().orEmpty()
        val hasInternet = "android.permission.INTERNET" in declared
        return CheckItem(
            ID_INTERNET_ABSENT,
            if (hasInternet) Status.FAIL else Status.PASS,
            "${declared.size} permissions"
        )
    }

    private fun featureToggles(context: Context): CheckItem {
        val settings = Prefs(context).load()
        val off = Settings.FEATURE_KEYS.filter { !settings.featureEnabled(it) }
        return if (off.isEmpty()) {
            CheckItem(ID_FEATURE_TOGGLES, Status.INFO, "${Settings.FEATURE_KEYS.size}/${Settings.FEATURE_KEYS.size}")
        } else {
            CheckItem(ID_FEATURE_TOGGLES, Status.INFO, "off: " + off.joinToString(", "))
        }
    }

    /**
     * App-icon aliases (1.9.29): every alias component must resolve
     * in PackageManager. This check would have caught the 1.9.28
     * debug bug (class name built from the .debug package instead
     * of the manifest namespace).
     */
    private fun appIcon(context: Context): CheckItem {
        val pm = context.packageManager
        var resolved = 0
        for (variant in com.lephono.bisto.core.AppIconVariants.ALL) {
            val cn = android.content.ComponentName(
                context.packageName,
                com.lephono.bisto.core.AppIconVariants
                    .componentClassName(variant)
            )
            pm.getActivityInfo(cn, 0)
            resolved++
        }
        return CheckItem(
            ID_APP_ICON, Status.PASS,
            AppIconSwitcher.currentId(context) + " - " + resolved +
                "/" + com.lephono.bisto.core.AppIconVariants.ALL.size
        )
    }
}
