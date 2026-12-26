package com.lephono.bisto.ui.screens

import android.accounts.AccountManager
import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.lephono.bisto.R
import com.lephono.bisto.core.DriveBackupCore
import com.lephono.bisto.core.Settings
import com.lephono.bisto.data.Backup
import com.lephono.bisto.data.DriveBackup
import com.lephono.bisto.data.Prefs
import com.lephono.bisto.data.ScheduledBackup
import com.lephono.bisto.ui.SectionCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Batch D item 6: Google Drive backup card inside Backup Manager.
 *
 * Manual backup, list of importable Drive backups, selective restore
 * (the downloaded+verified backup is handed to Backup Manager's
 * existing section checkboxes via [onRestoreReady]), automatic backup
 * on the scheduled interval, last success/error, progress with cancel.
 *
 * Sign-in cancel/failure is a first-class outcome here: cancelling the
 * account chooser or Google's consent step says so and changes
 * nothing; a refusal (the expected state until the Google Cloud
 * registration in the setup note exists) is shown verbatim.
 */
@Composable
fun DriveBackupSection(
    settings: Settings,
    onRestoreReady: (Backup.Restored) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { Prefs(context) }
    var account by remember { mutableStateOf(prefs.driveAccount()) }
    var auto by remember { mutableStateOf(prefs.driveAutoEnabled()) }
    var status by remember { mutableStateOf<String?>(null) }
    var files by remember { mutableStateOf<List<DriveBackup.DriveFile>?>(null) }
    var busyLabel by remember { mutableStateOf<Int?>(null) }
    var progress by remember { mutableStateOf(-1f) }
    var tick by remember { mutableStateOf(0) }
    val cancelled = remember { AtomicBoolean(false) }
    // What to do once Google's consent step returns successfully.
    var pendingAction by remember {
        mutableStateOf<((String) -> Unit)?>(null)
    }
    // Google consent is offered at most twice per tap; a third demand
    // is reported instead of looping the sign-in sheet forever.
    var consentAttempts by remember { mutableStateOf(0) }
    // The consent launcher and runWithToken reference each other; these
    // holders break the declaration-order cycle.
    val launchConsent = remember { object { var f: (android.content.Intent) -> Unit = {} } }
    val resumeWithToken = remember { object { var f: ((String) -> Unit) -> Unit = {} } }

    fun finish(message: String?) {
        busyLabel = null
        progress = -1f
        status = message
        tick++
    }

    /** Run [action] with a Drive token, handling consent/cancel/failure. */
    fun runWithToken(action: (String) -> Unit) {
        val acct = account ?: run {
            status = context.getString(R.string.drive_no_account)
            return
        }
        cancelled.set(false)
        scope.launch {
            var attempt = 0
            while (attempt < 2) {
                attempt++
                when (val auth = withContext(Dispatchers.IO) {
                    DriveBackup.requestToken(context, acct)
                }) {
                    is DriveBackup.AuthResult.Token -> {
                        try {
                            withContext(Dispatchers.IO) { action(auth.value) }
                            return@launch
                        } catch (t: DriveBackup.CancelledException) {
                            finish(context.getString(R.string.drive_cancelled))
                            return@launch
                        } catch (t: DriveBackup.DriveException) {
                            if (t.httpCode == 401 && attempt == 1) {
                                // Stale token: drop it and mint a fresh one.
                                withContext(Dispatchers.IO) {
                                    DriveBackup.invalidateToken(context, auth.value)
                                }
                                continue
                            }
                            prefs.recordDriveResult(false, t.message)
                            finish(t.message)
                            return@launch
                        } catch (t: Throwable) {
                            // Verbatim, and recorded as the last
                            // error: a failure must never look like
                            // the previous success.
                            val message = t.message
                                ?: t.javaClass.simpleName
                            prefs.recordDriveResult(false, message)
                            finish(message)
                            return@launch
                        }
                    }
                    is DriveBackup.AuthResult.NeedsUserAction -> {
                        consentAttempts++
                        if (consentAttempts > 2) {
                            finish(
                                context.getString(
                                    R.string.drive_signin_cancelled
                                )
                            )
                            return@launch
                        }
                        pendingAction = action
                        busyLabel = null
                        progress = -1f
                        launchConsent.f(auth.intent)
                        return@launch
                    }
                    DriveBackup.AuthResult.Cancelled -> {
                        finish(context.getString(R.string.drive_signin_cancelled))
                        return@launch
                    }
                    is DriveBackup.AuthResult.Failed -> {
                        prefs.recordDriveResult(false, auth.message)
                        finish(auth.message)
                        return@launch
                    }
                }
            }
        }
    }

    val consentLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val action = pendingAction
        pendingAction = null
        if (result.resultCode == Activity.RESULT_OK && action != null) {
            resumeWithToken.f(action)
        } else {
            finish(context.getString(R.string.drive_signin_cancelled))
        }
    }

    launchConsent.f = { intent -> consentLauncher.launch(intent) }
    resumeWithToken.f = { action -> runWithToken(action) }

    val accountLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val name = result.data
            ?.getStringExtra(AccountManager.KEY_ACCOUNT_NAME)
        if (result.resultCode == Activity.RESULT_OK && !name.isNullOrBlank()) {
            prefs.setDriveAccount(name)
            account = name
            status = null
            tick++
        } else {
            status = context.getString(R.string.drive_signin_cancelled)
        }
    }

    fun backupNow() {
        consentAttempts = 0
        busyLabel = R.string.drive_uploading
        progress = 0f
        runWithToken { token ->
            val text = Backup.collectFull(context, settings)
            val bytes = text.toByteArray(Charsets.UTF_8)
            when (val result = DriveBackup.upload(
                token, bytes, System.currentTimeMillis(),
                onProgress = { done, total ->
                    progress = if (total > 0) done.toFloat() / total else -1f
                },
                isCancelled = { cancelled.get() }
            )) {
                is DriveBackup.UploadResult.Uploaded -> {
                    prefs.recordDriveResult(true)
                    finish(
                        context.getString(
                            R.string.drive_uploaded, result.file.name
                        )
                    )
                }
                is DriveBackup.UploadResult.AlreadyThere -> {
                    prefs.recordDriveResult(true)
                    finish(
                        context.getString(
                            R.string.drive_already_there, result.file.name
                        )
                    )
                }
            }
        }
    }

    fun listBackups() {
        consentAttempts = 0
        busyLabel = R.string.drive_working
        progress = -1f
        runWithToken { token ->
            val found = DriveBackup.listBackups(token)
            files = found
            finish(
                if (found.isEmpty()) {
                    context.getString(R.string.drive_list_empty)
                } else {
                    context.getString(R.string.ft8_drive_listed, found.size)
                }
            )
        }
    }

    fun restore(file: DriveBackup.DriveFile) {
        consentAttempts = 0
        busyLabel = R.string.drive_downloading
        progress = 0f
        runWithToken { token ->
            val bytes = DriveBackup.download(
                token, file,
                onProgress = { done, total ->
                    progress = if (total > 0) done.toFloat() / total else -1f
                },
                isCancelled = { cancelled.get() }
            )
            // Integrity first: a corrupt/tampered download restores
            // nothing; a missing stored hash is warned about, not hidden.
            val integrity = DriveBackupCore.integrity(bytes, file.sha256)
            if (integrity == DriveBackupCore.Integrity.MISMATCH) {
                val message =
                    context.getString(R.string.drive_integrity_mismatch)
                prefs.recordDriveResult(false, message)
                finish(message)
                return@runWithToken
            }
            val text = String(bytes, Charsets.UTF_8)
            when (Backup.inspect(text)) {
                Backup.Inspection.TOO_NEW -> {
                    val message = context.getString(R.string.drive_too_new)
                    prefs.recordDriveResult(false, message)
                    finish(message)
                }
                Backup.Inspection.NOT_A_BACKUP, Backup.Inspection.EMPTY -> {
                    val message =
                        context.getString(R.string.drive_not_importable)
                    prefs.recordDriveResult(false, message)
                    finish(message)
                }
                Backup.Inspection.OK -> {
                    val restored = Backup.parse(text)
                    val lastLocal = maxOf(
                        prefs.lastBackupSuccessAt(), prefs.lastDriveSuccessAt()
                    )
                    val warning = when (
                        DriveBackupCore.restoreConflict(
                            restored.exportedAt, lastLocal
                        )
                    ) {
                        DriveBackupCore.RestoreConflict.OLDER_THAN_LAST_BACKUP ->
                            context.getString(R.string.drive_conflict_older)
                        DriveBackupCore.RestoreConflict.UNKNOWN_AGE ->
                            context.getString(R.string.drive_conflict_unknown)
                        DriveBackupCore.RestoreConflict.NONE -> null
                    }
                    val integrityWarning =
                        if (integrity == DriveBackupCore.Integrity.NO_STORED_HASH) {
                            context.getString(R.string.drive_integrity_unknown)
                        } else {
                            null
                        }
                    finish(
                        listOfNotNull(warning, integrityWarning)
                            .joinToString(" ").ifBlank { null }
                    )
                    onRestoreReady(restored)
                }
            }
        }
    }

    SectionCard {
        Text(
            stringResource(R.string.drive_title),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary
        )
        Text(
            stringResource(R.string.drive_body),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.size(6.dp))
        Text(
            stringResource(R.string.drive_setup_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.size(10.dp))
        Text(
            if (account != null) {
                stringResource(R.string.drive_account, account ?: "")
            } else {
                stringResource(R.string.drive_no_account)
            },
            style = MaterialTheme.typography.bodyMedium
        )
        Row {
            TextButton(
                onClick = { accountLauncher.launch(DriveBackup.chooseAccountIntent()) },
                enabled = busyLabel == null
            ) { Text(stringResource(R.string.drive_sign_in)) }
            if (account != null) {
                TextButton(
                    onClick = {
                        prefs.setDriveAccount(null)
                        account = null
                        auto = false
                        files = null
                        ScheduledBackup.schedule(context)
                        tick++
                    },
                    enabled = busyLabel == null
                ) { Text(stringResource(R.string.drive_sign_out)) }
            }
        }
        if (account != null) {
            HorizontalDivider()
            TextButton(
                onClick = { backupNow() },
                enabled = busyLabel == null,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    stringResource(R.string.drive_backup_now),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            TextButton(
                onClick = { listBackups() },
                enabled = busyLabel == null,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    stringResource(R.string.drive_list),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            files?.forEach { file ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(file.name, style = MaterialTheme.typography.bodyMedium)
                        Text(
                            stringResource(
                                R.string.drive_file_meta,
                                if (file.exportedAt > 0) {
                                    DateFormat.getDateTimeInstance()
                                        .format(Date(file.exportedAt))
                                } else {
                                    file.modifiedTime
                                },
                                "${file.sizeBytes / 1024} KB"
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Button(
                        onClick = { restore(file) },
                        enabled = busyLabel == null
                    ) { Text(stringResource(R.string.drive_restore_this)) }
                }
            }
            HorizontalDivider()
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        stringResource(R.string.drive_auto),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        stringResource(R.string.drive_auto_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = auto,
                    onCheckedChange = { enabled ->
                        auto = enabled
                        prefs.setDriveAutoEnabled(enabled)
                        ScheduledBackup.schedule(context)
                    }
                )
            }
        }
        val label = busyLabel
        if (label != null) {
            Spacer(Modifier.size(8.dp))
            Text(
                stringResource(label, (progress.coerceIn(0f, 1f) * 100).toInt()),
                style = MaterialTheme.typography.bodySmall
            )
            if (progress >= 0f) {
                LinearProgressIndicator(
                    progress = { progress.coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth()
                )
            } else {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            TextButton(onClick = { cancelled.set(true) }) {
                Text(stringResource(R.string.drive_cancel))
            }
        }
        // tick read: last-run lines refresh after each operation.
        val lastOk = remember(tick) { prefs.lastDriveSuccessAt() }
        val lastError = remember(tick) { prefs.lastDriveError() }
        Spacer(Modifier.size(8.dp))
        Text(
            stringResource(
                R.string.drive_last_success,
                if (lastOk > 0) {
                    DateFormat.getDateTimeInstance().format(Date(lastOk))
                } else {
                    stringResource(R.string.drive_never)
                }
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (lastError != null) {
            Text(
                stringResource(R.string.drive_last_error, lastError),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
        }
        if (status != null) {
            Spacer(Modifier.size(8.dp))
            Text(
                status ?: "",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}
