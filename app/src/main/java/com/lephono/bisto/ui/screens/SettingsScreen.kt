package com.lephono.bisto.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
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
import com.lephono.bisto.AppModel
import com.lephono.bisto.R
import com.lephono.bisto.core.Settings
import com.lephono.bisto.ui.SectionCard
import com.lephono.bisto.ui.SettingsRow
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(
    model: AppModel,
    section: String?,
    onRequestRole: () -> Unit,
    onRequestSmsRole: () -> Unit,
    onBack: () -> Unit
) {
    val settings = model.settings.collectAsState().value
    val roleHeld = model.roleHeld.collectAsState().value
    val roleAvailable = model.roleAvailable.collectAsState().value
    val smsHeld = model.smsRoleHeld.collectAsState().value
    val smsAvailable = model.smsRoleAvailable.collectAsState().value

    fun set(block: (Settings) -> Settings) = model.updateSettings(block)

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<String?>(null) }

    val backupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                try {
                    val text = model.exportData()
                    context.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray()) }
                    status = context.getString(R.string.backup_done)
                } catch (t: Throwable) {
                    status = context.getString(R.string.backup_failed)
                }
            }
        }
    }

    val restoreLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                try {
                    val text = context.contentResolver.openInputStream(uri)
                        ?.bufferedReader()?.use { it.readText() } ?: ""
                    val ok = model.importData(text)
                    status = context.getString(if (ok) R.string.restore_done else R.string.backup_failed)
                } catch (t: Throwable) {
                    status = context.getString(R.string.backup_failed)
                }
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                try {
                    val text = context.contentResolver.openInputStream(uri)
                        ?.bufferedReader()?.use { it.readText() } ?: ""
                    val count = model.importContacts(text)
                    status = if (count > 0) context.getString(R.string.import_done)
                    else context.getString(R.string.backup_failed)
                } catch (t: Throwable) {
                    status = context.getString(R.string.backup_failed)
                }
            }
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
            }
            Text(stringResource(R.string.settings), style = MaterialTheme.typography.titleMedium)
        }

        if (section == "phone" || section == null) {
            SectionCard {
                Text(
                    stringResource(R.string.settings_phone),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.size(6.dp))
                Text(
                    text = if (roleHeld) stringResource(R.string.role_held)
                    else stringResource(R.string.role_not_held),
                    style = MaterialTheme.typography.bodyLarge
                )
                Text(
                    stringResource(R.string.role_explain),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.size(10.dp))
                if (!roleHeld) {
                    if (roleAvailable) {
                        Button(onClick = onRequestRole) {
                            Text(stringResource(R.string.role_request))
                        }
                    } else {
                        Text(
                            stringResource(R.string.role_not_available),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
                Spacer(Modifier.size(4.dp))
                SettingsRow(
                    title = stringResource(R.string.keep_screen_awake),
                    trailing = {
                        Switch(
                            checked = settings.keepAwake,
                            onCheckedChange = { v -> set { it.copy(keepAwake = v) } }
                        )
                    }
                )
            }

            SectionCard {
                Text(
                    stringResource(R.string.sms_role),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.size(6.dp))
                Text(
                    text = if (smsHeld) stringResource(R.string.sms_role_held)
                    else stringResource(R.string.sms_role_not_held),
                    style = MaterialTheme.typography.bodyLarge
                )
                Text(
                    stringResource(R.string.sms_role_explain),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.size(10.dp))
                if (!smsHeld) {
                    if (smsAvailable) {
                        Button(onClick = onRequestSmsRole) {
                            Text(stringResource(R.string.sms_role_request))
                        }
                    } else {
                        Text(
                            stringResource(R.string.sms_role_not_available),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        }

        if (section == "contacts" || section == null) {
            SectionCard {
                Text(
                    stringResource(R.string.settings_contacts),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
                SettingsRow(
                    title = stringResource(R.string.show_groups),
                    trailing = {
                        Switch(
                            checked = settings.showGroups,
                            onCheckedChange = { v -> set { it.copy(showGroups = v) } }
                        )
                    }
                )
                SettingsRow(
                    title = stringResource(R.string.show_favourites),
                    trailing = {
                        Switch(
                            checked = settings.favouritesFirst,
                            onCheckedChange = { v -> set { it.copy(favouritesFirst = v) } }
                        )
                    }
                )
            }
        }

        if (section == "recent" || section == null) {
            SectionCard {
                Text(
                    stringResource(R.string.settings_recent),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    stringResource(R.string.codes_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.size(8.dp))
                Text(
                    text = model.codes.collectAsState().value.size.toString(),
                    style = MaterialTheme.typography.headlineSmall
                )
            }
        }

        if (section == "messages" || section == null) {
            SectionCard {
                Text(
                    stringResource(R.string.settings_messages),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    stringResource(R.string.sms_role_explain),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        SectionCard {
            Text(
                stringResource(R.string.settings_app),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.size(8.dp))
            Text(stringResource(R.string.theme), style = MaterialTheme.typography.bodyMedium)
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Settings.THEMES.forEach { t ->
                    FilterChip(
                        selected = settings.theme == t,
                        onClick = { set { it.copy(theme = t) } },
                        label = { Text(themeName(t)) }
                    )
                }
            }
            Spacer(Modifier.size(10.dp))
            Text(stringResource(R.string.accent), style = MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (i in 0 until 5) {
                    FilterChip(
                        selected = settings.accent == i,
                        onClick = { set { it.copy(accent = i) } },
                        label = { Text("${i + 1}") }
                    )
                }
            }
            Spacer(Modifier.size(10.dp))
            Text(stringResource(R.string.density), style = MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("compact" to R.string.density_compact, "comfortable" to R.string.density_comfortable, "large" to R.string.density_large)
                    .forEach { (key, label) ->
                        FilterChip(
                            selected = settings.density == key,
                            onClick = { set { it.copy(density = key) } },
                            label = { Text(stringResource(label)) }
                        )
                    }
            }
            Spacer(Modifier.size(10.dp))
            Text(stringResource(R.string.digits), style = MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = !settings.arabicDigits,
                    onClick = { set { it.copy(arabicDigits = false) } },
                    label = { Text(stringResource(R.string.digits_latin)) }
                )
                FilterChip(
                    selected = settings.arabicDigits,
                    onClick = { set { it.copy(arabicDigits = true) } },
                    label = { Text(stringResource(R.string.digits_arabic)) }
                )
            }
        }

        SectionCard {
            Text(
                stringResource(R.string.per_tab_theme),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                stringResource(R.string.per_tab_theme_body),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.size(8.dp))
            Settings.TABS.forEach { tabKey ->
                Text(
                    text = tabLabel(tabKey),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = 8.dp)
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = settings.tabThemes[tabKey] == null,
                        onClick = {
                            set { s -> s.copy(tabThemes = s.tabThemes - tabKey) }
                        },
                        label = { Text(stringResource(R.string.follow_app)) }
                    )
                    Settings.THEMES.forEach { t ->
                        FilterChip(
                            selected = settings.tabThemes[tabKey] == t,
                            onClick = {
                                set { s -> s.copy(tabThemes = s.tabThemes + (tabKey to t)) }
                            },
                            label = { Text(themeName(t)) }
                        )
                    }
                }
            }
        }

        SectionCard {
            Text(
                stringResource(R.string.backup),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                stringResource(R.string.backup_body),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.size(8.dp))
            Button(onClick = { backupLauncher.launch("lephono-backup.json") }) {
                Text(stringResource(R.string.backup_app))
            }
            Spacer(Modifier.size(6.dp))
            Button(onClick = { restoreLauncher.launch(arrayOf("application/json", "text/plain")) }) {
                Text(stringResource(R.string.restore_app))
            }
            Spacer(Modifier.size(6.dp))
            Button(onClick = { importLauncher.launch(arrayOf("text/x-vcard", "text/plain", "*/*")) }) {
                Text(stringResource(R.string.import_contacts))
            }
            if (status != null) {
                Spacer(Modifier.size(8.dp))
                Text(
                    text = status ?: "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }

        SectionCard {
            Text(
                stringResource(R.string.about),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.size(6.dp))
            Text(
                text = stringResource(R.string.version) + " 1.1.0",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.size(30.dp))
    }
}

@Composable
private fun themeName(key: String): String = when (key) {
    Settings.THEME_AMOLED -> stringResource(R.string.theme_amoled)
    Settings.THEME_DARK_BLUE -> stringResource(R.string.theme_dark_blue)
    Settings.THEME_MIDNIGHT -> stringResource(R.string.theme_midnight)
    Settings.THEME_LIGHT -> stringResource(R.string.theme_light)
    else -> stringResource(R.string.theme_dark)
}

@Composable
private fun tabLabel(key: String): String = when (key) {
    "contacts" -> stringResource(R.string.tab_contacts)
    "messages" -> stringResource(R.string.tab_messages)
    "recent" -> stringResource(R.string.tab_recent)
    else -> stringResource(R.string.tab_phone)
}
