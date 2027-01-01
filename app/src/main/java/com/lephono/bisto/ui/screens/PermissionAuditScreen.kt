package com.lephono.bisto.ui.screens

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.PermissionInfo
import android.net.Uri
import android.os.Build
import android.provider.Settings as AndroidSettings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.lephono.bisto.R
import com.lephono.bisto.core.PermissionAudit
import com.lephono.bisto.platform.Role
import com.lephono.bisto.ui.SectionCard
import com.lephono.bisto.ui.lephonoActionIcon

/**
 * 1.9.28 item 42: Permission Audit. Lists EVERY permission declared in
 * AndroidManifest.xml - read live from PackageManager, so the list can
 * never drift from the manifest - with why Lephono declares it and its
 * real granted state (core/PermissionAudit decides the label; runtime,
 * install-time, role-delivered and special-access states are told apart
 * instead of flattened into granted/denied).
 *
 * Read-only: nothing here requests a permission. Tapping a row or the
 * button opens Lephono's page in Android Settings, which is where
 * permissions are actually changed; Android offers no per-permission
 * deep link, and the screen says so rather than faking one.
 *
 * INTEGRATION (SettingsScreen, coordinator-owned): manager key
 * "permaudit" -> PermissionAuditManager(), with a tap row next to
 * "permissions" in the App category - see the 1.9.28 integration notes.
 */
@Composable
fun PermissionAuditManager() {
    val context = LocalContext.current
    var tick by remember { mutableStateOf(0) }

    // Re-read on resume: returning from Android Settings must show the
    // new state, not the one from when the screen opened.
    DisposableEffect(context) {
        val activity = context as? androidx.activity.ComponentActivity
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) tick++
        }
        activity?.lifecycle?.addObserver(observer)
        onDispose { activity?.lifecycle?.removeObserver(observer) }
    }

    val rows = remember(tick) { loadAuditRows(context) }
    val usable = rows.count { PermissionAudit.isUsable(it.status) }
    val internetDeclared = rows.any { it.permission == "android.permission.INTERNET" }

    SectionCard {
        Text(
            stringResource(R.string.i28a_permaudit_title),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary
        )
        Spacer(Modifier.size(6.dp))
        Text(
            stringResource(R.string.i28a_permaudit_body),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.size(8.dp))
        Text(
            stringResource(R.string.i28a_permaudit_count, usable, rows.size),
            style = MaterialTheme.typography.bodyMedium
        )
        if (!internetDeclared) {
            Spacer(Modifier.size(6.dp))
            Text(
                stringResource(R.string.i28a_permaudit_no_internet),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary
            )
        }
        Spacer(Modifier.size(8.dp))

        rows.forEachIndexed { index, row ->
            if (index > 0) HorizontalDivider()
            PermissionAuditRow(row) { openAppSettings(context) }
        }

        Spacer(Modifier.size(12.dp))
        Button(onClick = { openAppSettings(context) }) {
            Text(stringResource(R.string.i28a_permaudit_open_settings))
        }
        Spacer(Modifier.size(6.dp))
        Text(
            stringResource(R.string.i28a_permaudit_settings_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        TextButton(onClick = { tick++ }) {
            Text(stringResource(R.string.i28a_refresh))
        }
    }
}

private data class AuditRow(
    val permission: String,
    val status: PermissionAudit.Status
)

private fun loadAuditRows(context: Context): List<AuditRow> {
    val pm = context.packageManager
    @Suppress("DEPRECATION")
    val declared = try {
        pm.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
            .requestedPermissions?.toList().orEmpty()
    } catch (t: Throwable) {
        emptyList()
    }
    val nm = context.getSystemService(NotificationManager::class.java)
    val fullScreenAllowed = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        nm?.canUseFullScreenIntent() == true
    } else {
        true
    }
    val notificationsEnabled = nm?.areNotificationsEnabled() == true
    val smsRoleHeld = Role.isDefaultSms(context)

    return declared.distinct().sorted().map { permission ->
        val protectionBase = try {
            pm.getPermissionInfo(permission, 0).protectionLevel and
                PermissionInfo.PROTECTION_MASK_BASE
        } catch (t: Throwable) {
            // Unknown to this Android version (declared for a newer one).
            PermissionAudit.PROTECTION_NORMAL
        }
        val checkGranted = ContextCompat.checkSelfPermission(
            context, permission
        ) == PackageManager.PERMISSION_GRANTED
        AuditRow(
            permission = permission,
            status = PermissionAudit.classify(
                permission = permission,
                protectionBase = protectionBase,
                checkGranted = checkGranted,
                sdkInt = Build.VERSION.SDK_INT,
                smsRoleHeld = smsRoleHeld,
                fullScreenAllowed = fullScreenAllowed,
                notificationsEnabled = notificationsEnabled
            )
        )
    }
}

@Composable
private fun PermissionAuditRow(row: AuditRow, onOpenSettings: () -> Unit) {
    val (statusRes, color) = when (row.status) {
        PermissionAudit.Status.GRANTED ->
            R.string.i28a_perm_status_granted to MaterialTheme.colorScheme.primary
        PermissionAudit.Status.AUTO_GRANTED ->
            R.string.i28a_perm_status_auto to MaterialTheme.colorScheme.primary
        PermissionAudit.Status.ROLE_GRANTED ->
            R.string.i28a_perm_status_role to MaterialTheme.colorScheme.primary
        PermissionAudit.Status.SPECIAL_GRANTED ->
            R.string.i28a_perm_status_special_granted to MaterialTheme.colorScheme.primary
        PermissionAudit.Status.DENIED ->
            R.string.i28a_perm_status_denied to MaterialTheme.colorScheme.error
        PermissionAudit.Status.SPECIAL_DENIED ->
            R.string.i28a_perm_status_special_denied to MaterialTheme.colorScheme.error
        PermissionAudit.Status.NOT_APPLICABLE ->
            R.string.i28a_perm_status_not_applicable to
                MaterialTheme.colorScheme.onSurfaceVariant
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onOpenSettings() }
            .padding(vertical = 10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                PermissionAudit.shortName(row.permission),
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.weight(1f)
            )
            Text(
                stringResource(statusRes),
                style = MaterialTheme.typography.bodySmall,
                color = color
            )
        }
        Text(
            row.permission,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.size(2.dp))
        Text(
            stringResource(permissionWhyRes(row.permission)),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/** Why Lephono declares each permission; unknown ones get the generic line. */
private fun permissionWhyRes(permission: String): Int = when (permission) {
    "android.permission.READ_CONTACTS" -> R.string.i28a_perm_why_read_contacts
    "android.permission.WRITE_CONTACTS" -> R.string.i28a_perm_why_write_contacts
    "android.permission.READ_CALL_LOG" -> R.string.i28a_perm_why_read_call_log
    "android.permission.WRITE_CALL_LOG" -> R.string.i28a_perm_why_write_call_log
    "android.permission.READ_PHONE_STATE" -> R.string.i28a_perm_why_read_phone_state
    "android.permission.READ_PHONE_NUMBERS" -> R.string.i28a_perm_why_read_phone_numbers
    "android.permission.CALL_PHONE" -> R.string.i28a_perm_why_call_phone
    "android.permission.ANSWER_PHONE_CALLS" -> R.string.i28a_perm_why_answer_phone_calls
    "android.permission.READ_SMS" -> R.string.i28a_perm_why_read_sms
    "android.permission.SEND_SMS" -> R.string.i28a_perm_why_send_sms
    "android.permission.RECEIVE_SMS" -> R.string.i28a_perm_why_receive_sms
    "android.permission.RECEIVE_MMS" -> R.string.i28a_perm_why_receive_mms
    "android.permission.RECEIVE_WAP_PUSH" -> R.string.i28a_perm_why_receive_wap_push
    "android.permission.POST_NOTIFICATIONS" -> R.string.i28a_perm_why_post_notifications
    "android.permission.RECEIVE_BOOT_COMPLETED" ->
        R.string.i28a_perm_why_receive_boot_completed
    "android.permission.VIBRATE" -> R.string.i28a_perm_why_vibrate
    "android.permission.MODIFY_AUDIO_SETTINGS" ->
        R.string.i28a_perm_why_modify_audio_settings
    "android.permission.RECORD_AUDIO" -> R.string.i28a_perm_why_record_audio
    "android.permission.MANAGE_OWN_CALLS" -> R.string.i28a_perm_why_manage_own_calls
    "android.permission.FOREGROUND_SERVICE" -> R.string.i28a_perm_why_foreground_service
    "android.permission.FOREGROUND_SERVICE_PHONE_CALL" ->
        R.string.i28a_perm_why_foreground_service_phone_call
    "android.permission.USE_FULL_SCREEN_INTENT" ->
        R.string.i28a_perm_why_use_full_screen_intent
    "android.permission.WAKE_LOCK" -> R.string.i28a_perm_why_wake_lock
    "android.permission.BLUETOOTH_CONNECT" -> R.string.i28a_perm_why_bluetooth_connect
    "android.permission.USE_BIOMETRIC" -> R.string.i28a_perm_why_use_biometric
    "android.permission.CAMERA" -> R.string.i28a_perm_why_camera
    else -> R.string.i28a_perm_why_unknown
}

private fun openAppSettings(context: Context) {
    val intent = Intent(
        AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS,
        Uri.fromParts("package", context.packageName, null)
    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        context.startActivity(intent)
    } catch (t: Throwable) {
        try {
            context.startActivity(
                Intent(AndroidSettings.ACTION_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (t2: Throwable) {
            // No settings app reachable; the audit itself still stands.
        }
    }
}

/** Full-screen wrapper (header + manager), CodesScreen-style. */
@Composable
fun PermissionAuditScreen(onBack: () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    lephonoActionIcon("back"),
                    contentDescription = stringResource(R.string.back)
                )
            }
            Text(
                stringResource(R.string.i28a_permaudit_title),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f)
            )
        }
        Column(Modifier.verticalScroll(rememberScrollState())) {
            PermissionAuditManager()
            Spacer(Modifier.size(30.dp))
        }
    }
}
