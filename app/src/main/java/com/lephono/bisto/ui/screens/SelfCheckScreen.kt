package com.lephono.bisto.ui.screens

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
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import com.lephono.bisto.data.SelfCheckPrefs
import com.lephono.bisto.platform.SelfCheckEngine
import com.lephono.bisto.ui.SectionCard
import com.lephono.bisto.ui.lephonoActionIcon
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 1.9.28 item 3: hidden Self-Check. Revealed by tapping the version row
 * in Settings > About three times (data/SelfCheckPrefs persists the
 * revealed state); the Hide button at the bottom hides it again and
 * calls [onHidden] so Settings can navigate back and drop the row.
 *
 * INTEGRATION (SettingsScreen, coordinator-owned): add manager key
 * "selfcheck" -> SelfCheckManager(onHidden = { setManager(null) },
 * onOpenPermissionAudit = { setManager("permaudit") }), shown in the App
 * category only while SelfCheckPrefs.isRevealed(context) - see the
 * 1.9.28 integration notes for the exact snippets. The full-screen
 * [SelfCheckScreen] wrapper exists for any non-Settings entry point.
 */
@Composable
fun SelfCheckManager(
    onHidden: () -> Unit = {},
    onOpenPermissionAudit: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var items by remember { mutableStateOf<List<SelfCheckEngine.CheckItem>?>(null) }
    var running by remember { mutableStateOf(false) }

    fun runChecks() {
        if (running) return
        running = true
        scope.launch {
            items = withContext(Dispatchers.IO) { SelfCheckEngine.run(context) }
            running = false
        }
    }

    // Run once on open: the owner opened this to see current state.
    LaunchedEffect(Unit) { runChecks() }

    SectionCard {
        Text(
            stringResource(R.string.i28a_selfcheck_title),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary
        )
        Spacer(Modifier.size(6.dp))
        Text(
            stringResource(R.string.i28a_selfcheck_body),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.size(12.dp))

        val current = items
        if (current == null) {
            Text(
                stringResource(R.string.i28a_selfcheck_running),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            val pass = current.count { it.status == SelfCheckEngine.Status.PASS }
            val warn = current.count { it.status == SelfCheckEngine.Status.WARN }
            val fail = current.count { it.status == SelfCheckEngine.Status.FAIL }
            Text(
                stringResource(R.string.i28a_selfcheck_summary, pass, warn, fail),
                style = MaterialTheme.typography.bodyMedium
            )
            Spacer(Modifier.size(8.dp))
            current.forEachIndexed { index, item ->
                if (index > 0) HorizontalDivider()
                SelfCheckRow(item)
            }
        }

        Spacer(Modifier.size(12.dp))
        Button(onClick = { runChecks() }, enabled = !running) {
            Text(
                stringResource(
                    if (running) {
                        R.string.i28a_selfcheck_running
                    } else {
                        R.string.i28a_selfcheck_run
                    }
                )
            )
        }
        if (onOpenPermissionAudit != null) {
            Spacer(Modifier.size(6.dp))
            OutlinedButton(onClick = onOpenPermissionAudit) {
                Text(stringResource(R.string.i28a_permaudit_title))
            }
        }
        Spacer(Modifier.size(6.dp))
        // Developer-mode style: hiding is one explicit button inside.
        TextButton(onClick = {
            SelfCheckPrefs.hide(context)
            onHidden()
        }) {
            Icon(lephonoActionIcon("eye_off"), contentDescription = null)
            Spacer(Modifier.size(6.dp))
            Text(stringResource(R.string.i28a_selfcheck_hide))
        }
        Text(
            stringResource(R.string.i28a_selfcheck_hide_body),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun SelfCheckRow(item: SelfCheckEngine.CheckItem) {
    val (symbol, statusRes, color) = when (item.status) {
        SelfCheckEngine.Status.PASS ->
            Triple("✓", R.string.i28a_status_pass, MaterialTheme.colorScheme.primary)
        SelfCheckEngine.Status.WARN ->
            Triple("!", R.string.i28a_status_warn, MaterialTheme.colorScheme.tertiary)
        SelfCheckEngine.Status.FAIL ->
            Triple("✕", R.string.i28a_status_fail, MaterialTheme.colorScheme.error)
        SelfCheckEngine.Status.INFO ->
            Triple(
                "i", R.string.i28a_status_info,
                MaterialTheme.colorScheme.onSurfaceVariant
            )
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            symbol,
            style = MaterialTheme.typography.titleMedium,
            color = color,
            modifier = Modifier.padding(end = 12.dp)
        )
        Column(Modifier.weight(1f)) {
            Text(
                stringResource(selfCheckTitleRes(item.id)),
                style = MaterialTheme.typography.bodyLarge
            )
            val subtitle = listOf(
                stringResource(statusRes),
                item.detail
            ).filter { it.isNotBlank() }.joinToString(" · ")
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

private fun selfCheckTitleRes(id: String): Int = when (id) {
    SelfCheckEngine.ID_ROLE_DIALER -> R.string.i28a_check_role_dialer
    SelfCheckEngine.ID_ROLE_SMS -> R.string.i28a_check_role_sms
    SelfCheckEngine.ID_ROLE_SCREENING -> R.string.i28a_check_role_screening
    SelfCheckEngine.ID_DEFAULT_DIALER -> R.string.i28a_check_default_dialer
    SelfCheckEngine.ID_DEFAULT_SMS -> R.string.i28a_check_default_sms
    SelfCheckEngine.ID_PERMISSIONS -> R.string.i28a_check_permissions
    SelfCheckEngine.ID_NOTIFICATIONS -> R.string.i28a_check_notifications
    SelfCheckEngine.ID_FULL_SCREEN -> R.string.i28a_check_full_screen
    SelfCheckEngine.ID_BACKUP_SCHEDULED -> R.string.i28a_check_backup_scheduled
    SelfCheckEngine.ID_BACKUP_LAST -> R.string.i28a_check_backup_last
    SelfCheckEngine.ID_BACKUP_FOLDER -> R.string.i28a_check_backup_folder
    SelfCheckEngine.ID_STORAGE_SPACE -> R.string.i28a_check_storage_space
    SelfCheckEngine.ID_STORAGE_WRITABLE -> R.string.i28a_check_storage_writable
    SelfCheckEngine.ID_INTERNET_ABSENT -> R.string.i28a_check_internet_absent
    SelfCheckEngine.ID_FEATURE_TOGGLES -> R.string.i28a_check_feature_toggles
    SelfCheckEngine.ID_APP_ICON -> R.string.i29_check_app_icon
    else -> R.string.i28a_selfcheck_title
}

/** Full-screen wrapper (header + manager), CodesScreen-style. */
@Composable
fun SelfCheckScreen(onBack: () -> Unit, onHidden: () -> Unit = onBack) {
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
                stringResource(R.string.i28a_selfcheck_title),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f)
            )
        }
        Column(Modifier.verticalScroll(rememberScrollState())) {
            SelfCheckManager(onHidden = onHidden)
            Spacer(Modifier.size(30.dp))
        }
    }
}
