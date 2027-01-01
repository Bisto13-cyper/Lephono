package com.lephono.bisto.ui.screens

import android.app.KeyguardManager
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PersistableBundle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.lephono.bisto.AppModel
import com.lephono.bisto.R
import com.lephono.bisto.core.CodeEntry
import com.lephono.bisto.core.Phones
import com.lephono.bisto.core.Search
import com.lephono.bisto.platform.Ussd
import com.lephono.bisto.ui.EmptyState
import com.lephono.bisto.ui.lephonoActionIcon

@Composable
fun CodesScreen(model: AppModel, onBack: () -> Unit) {
    var unlocked by remember { mutableStateOf(false) }
    // 1.9.28 item 1: the Codes vault feature toggle genuinely gates the
    // vault. While off, entry points are hidden (Phone/Recent) and this
    // screen itself refuses to open - stored codes are never deleted or
    // altered, turning the toggle back on restores access as it was.
    val vaultEnabled = com.lephono.bisto.core.FeatureTogglesAudit.codesVaultOpen(
        model.settings.collectAsState().value
            .featureEnabled(com.lephono.bisto.core.Settings.FEATURE_CODES_VAULT)
    )

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(lephonoActionIcon("back"), contentDescription = stringResource(R.string.back))
            }
            Text(
                stringResource(R.string.important_codes),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f)
            )
        }
        if (!vaultEnabled) {
            EmptyState(
                title = stringResource(R.string.i28a_codes_disabled_title),
                body = stringResource(R.string.i28a_codes_disabled_body)
            )
        } else if (unlocked) {
            CodesList(model)
        } else {
            UnlockPanel(onUnlocked = { unlocked = true })
        }
    }
}

@Composable
private fun UnlockPanel(onUnlocked: () -> Unit) {
    val context = LocalContext.current
    val keyguard = context.getSystemService(KeyguardManager::class.java)
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == android.app.Activity.RESULT_OK) onUnlocked()
    }

    Column(
        Modifier
            .fillMaxSize()
            .padding(28.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            lephonoActionIcon("lock"),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(42.dp)
        )
        Spacer(Modifier.size(16.dp))
        Text(
            stringResource(R.string.unlock_vault),
            style = MaterialTheme.typography.titleMedium
        )
        Spacer(Modifier.size(8.dp))
        Text(
            stringResource(R.string.vault_locked_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.size(20.dp))
        Button(onClick = {
            val secure = keyguard?.isDeviceSecure == true
            val intent = if (secure) {
                keyguard?.createConfirmDeviceCredentialIntent(
                    context.getString(R.string.important_codes),
                    context.getString(R.string.unlock_vault)
                )
            } else {
                null
            }
            if (intent != null) launcher.launch(intent) else onUnlocked()
        }) { Text(stringResource(R.string.unlock)) }
    }
}

@Composable
private fun CodesList(model: AppModel) {
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    var adding by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    // Code whose USSD run failed, so the system-dialer fallback can be offered.
    var failedCode by remember { mutableStateOf<String?>(null) }
    var pendingCode by remember { mutableStateOf<CodeEntry?>(null) }
    // 1.9.26 item 1.5: Auto SIM with no reliable choice — the code
    // waiting for the owner to pick a line in the picker below.
    var simChoiceCode by remember { mutableStateOf<CodeEntry?>(null) }

    fun runCode(code: CodeEntry, chosenSubId: Int? = model.prefs.dialpadSimSubId()) {
        val normalized = Phones.ussdCode(code.payload)
        if (normalized == null) {
            status = context.getString(R.string.ussd_incomplete)
            failedCode = null
            return
        }
        status = context.getString(R.string.ussd_running)
        failedCode = null
        // Same line the dialpad would use, unless the picker chose one.
        val subId = chosenSubId
        Ussd.send(context, normalized, subId) { result ->
            // Batch 6: same diagnosed, distinct messages as the dialpad.
            // 1.9.26 item 1.5: failures are named, never silently handed
            // to Telecom/system dialer (voice-call surface); the button
            // below stays the explicit owner tap.
            val diagnosis = Ussd.diagnosisOf(result)
            when {
                result is Ussd.Result.NeedsSimChoice -> {
                    status = null
                    simChoiceCode = code
                }
                result is Ussd.Result.Response && diagnosis == null ->
                    status = result.text
                result is Ussd.Result.HandedOff -> status = null
                diagnosis != null -> {
                    status = ussdProblemMessage(context, diagnosis)
                    failedCode = if (diagnosis.canOpenSystemDialer) {
                        normalized
                    } else {
                        null
                    }
                }
                else -> {
                    status = context.getString(R.string.ussd_failed)
                    failedCode = normalized
                }
            }
        }
        model.markCodeUsed(code.id)
    }

    // CALL_PHONE is requested before sending, like the dialpad; the old code
    // sent without it and every vault USSD run failed silently as "no answer".
    val ussdPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val code = pendingCode
        pendingCode = null
        if (code != null) {
            if (granted) {
                runCode(code)
            } else {
                status = context.getString(R.string.b6_ussd_permission)
                failedCode = Phones.ussdCode(code.payload)
            }
        }
    }

    fun startCode(code: CodeEntry) {
        if (Ussd.hasCallPermission(context)) {
            runCode(code)
        } else {
            pendingCode = code
            ussdPermissionLauncher.launch(android.Manifest.permission.CALL_PHONE)
        }
    }

    val codes = model.codes.collectAsState().value
    val shown = remember(codes, query) { Search.codes(codes, query) }

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 8.dp),
                placeholder = { Text(stringResource(R.string.search_codes)) },
                singleLine = true
            )
            IconButton(onClick = { adding = true }) {
                Icon(lephonoActionIcon("add"), contentDescription = stringResource(R.string.add_code))
            }
        }

        if (status != null) {
            Text(
                text = status ?: "",
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary
            )
        }
        failedCode?.let { code ->
            TextButton(
                onClick = {
                    Ussd.openInSystemDialer(
                        context, code, model.prefs.dialpadSimSubId()
                    )
                    failedCode = null
                },
                modifier = Modifier.padding(horizontal = 12.dp)
            ) {
                Text(stringResource(R.string.open_system_dialer))
            }
        }

        // SIM picker for Auto with no reliable choice (item 1.5):
        // same badge rows as the call picker; nothing runs until a
        // line is tapped.
        simChoiceCode?.let { code ->
            val badges = remember(code.id) {
                try {
                    com.lephono.bisto.platform.Lines.badges(context)
                } catch (t: Throwable) {
                    emptyList()
                }
            }
            AlertDialog(
                onDismissRequest = { simChoiceCode = null },
                title = { Text(stringResource(R.string.ussd_choose_sim_title)) },
                text = {
                    Column {
                        Text(stringResource(R.string.ussd_choose_sim_body))
                        badges.forEach { badge ->
                            TextButton(
                                onClick = {
                                    simChoiceCode = null
                                    runCode(code, chosenSubId = badge.subId)
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    com.lephono.bisto.ui.SimBadge(
                                        badge.shape,
                                        androidx.compose.ui.graphics.Color(
                                            badge.colourArgb
                                        ),
                                        16.dp
                                    )
                                    Spacer(Modifier.size(8.dp))
                                    Text(badge.shortLabel + " · " + badge.label)
                                }
                            }
                        }
                    }
                },
                confirmButton = {},
                dismissButton = {
                    TextButton(onClick = { simChoiceCode = null }) {
                        Text(stringResource(R.string.cancel))
                    }
                }
            )
        }

        if (codes.isEmpty()) {
            EmptyState(
                title = stringResource(R.string.no_codes),
                body = stringResource(R.string.no_codes_body)
            )
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                items(shown, key = { it.id }) { code ->
                    CodeRow(
                        code = code,
                        onRun = {
                            if (code.kind == CodeEntry.KIND_USSD &&
                                Phones.isCode(code.payload)
                            ) {
                                startCode(code)
                            } else {
                                copyCode(context, code.payload)
                                status = context.getString(R.string.copied)
                            }
                        },
                        onCopy = {
                            copyCode(context, code.payload)
                            status = context.getString(R.string.copied)
                        },
                        onDelete = { model.deleteCode(code.id) }
                    )
                }
            }
        }
    }

    if (adding) {
        AddCodeDialog(
            onDismiss = { adding = false },
            onSave = { label, kind, payload, note ->
                model.addCode(label, kind, payload, note) { }
                adding = false
            }
        )
    }
}

@Composable
private fun CodeRow(
    code: CodeEntry,
    onRun: () -> Unit,
    onCopy: () -> Unit,
    onDelete: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onRun() }
            .padding(horizontal = 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(code.label, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = code.payload,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (code.note.isNotBlank()) {
                Text(
                    text = code.note,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        TextButton(onClick = onCopy) { Text(stringResource(R.string.copy)) }
        IconButton(onClick = onDelete) {
            Icon(lephonoActionIcon("delete"), contentDescription = stringResource(R.string.delete))
        }
    }
}

@Composable
private fun AddCodeDialog(
    onDismiss: () -> Unit,
    onSave: (String, Int, String, String) -> Unit
) {
    var label by remember { mutableStateOf("") }
    var payload by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf(CodeEntry.KIND_USSD) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.add_code)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text(stringResource(R.string.code_label)) },
                    singleLine = true
                )
                OutlinedTextField(
                    value = payload,
                    onValueChange = { payload = it },
                    label = { Text(stringResource(R.string.code_value)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone)
                )
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text(stringResource(R.string.code_note)) },
                    singleLine = true
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(
                        selected = kind == CodeEntry.KIND_USSD,
                        onClick = { kind = CodeEntry.KIND_USSD },
                        label = { Text(stringResource(R.string.kind_ussd)) }
                    )
                    FilterChip(
                        selected = kind == CodeEntry.KIND_PIN,
                        onClick = { kind = CodeEntry.KIND_PIN },
                        label = { Text(stringResource(R.string.kind_pin)) }
                    )
                    FilterChip(
                        selected = kind == CodeEntry.KIND_DOOR,
                        onClick = { kind = CodeEntry.KIND_DOOR },
                        label = { Text(stringResource(R.string.kind_door)) }
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (label.isNotBlank() && payload.isNotBlank()) {
                        onSave(label.trim(), kind, payload.trim(), note.trim())
                    }
                }
            ) { Text(stringResource(R.string.save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        }
    )
}

private fun copyCode(context: Context, text: String) {
    try {
        val cm = context.getSystemService(ClipboardManager::class.java) ?: return
        val clip = ClipData.newPlainText("code", text)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            clip.description.extras = PersistableBundle().apply {
                putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
            }
        }
        cm.setPrimaryClip(clip)
        Handler(Looper.getMainLooper()).postDelayed({
            try {
                val current = cm.primaryClip
                if (current != null && current.itemCount > 0 &&
                    current.getItemAt(0).text?.toString() == text
                ) {
                    cm.clearPrimaryClip()
                }
            } catch (t: Throwable) {
            }
        }, 30_000)
    } catch (t: Throwable) {
    }
}
