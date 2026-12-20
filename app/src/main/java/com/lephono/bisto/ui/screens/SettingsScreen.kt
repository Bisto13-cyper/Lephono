package com.lephono.bisto.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.material3.TextButton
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
import com.lephono.bisto.core.AccentColor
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
    onBack: () -> Unit,
    onRequestScreeningRole: () -> Unit = {}
) {
    val settings = model.settings.collectAsState().value
    val roleHeld = model.roleHeld.collectAsState().value
    val roleAvailable = model.roleAvailable.collectAsState().value
    val smsHeld = model.smsRoleHeld.collectAsState().value
    val smsAvailable = model.smsRoleAvailable.collectAsState().value

    fun set(block: (Settings) -> Settings) = model.updateSettings(block)

    val context = LocalContext.current
    var showDiag by remember { mutableStateOf(false) }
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

        if (section == "phone") {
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
                Spacer(Modifier.size(6.dp))
                Text(
                    stringResource(R.string.diag_check),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.clickable { showDiag = !showDiag }
                )
                if (showDiag) {
                    val report = com.lephono.bisto.platform.Role.diagnose(context)
                    Spacer(Modifier.size(6.dp))
                    Text(
                        stringResource(R.string.diag_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    DiagLine(R.string.diag_available, report.available)
                    DiagLine(R.string.diag_held, report.held)
                    DiagLine(R.string.diag_handles_dial, report.handlesDial)
                    DiagLine(R.string.diag_incall, report.hasInCallService)
                    DiagLine(R.string.diag_call_perm, report.callPermission)
                    DiagLine(R.string.diag_phone_state, report.phoneStatePermission)
                    DiagLine(R.string.diag_call_log, report.callLogPermission)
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
                Spacer(Modifier.size(8.dp))
                Text(stringResource(R.string.tab_theme_here), style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.size(4.dp))
                Spacer(Modifier.size(10.dp))
                Text(stringResource(R.string.speed_dial), style = MaterialTheme.typography.bodyMedium)
                Text(
                    stringResource(R.string.speed_dial_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                for (d in 1..9) {
                    val key = d.toString()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            if (settings.arabicDigits) com.lephono.bisto.ui.toArabicDigits(key) else key,
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.width(30.dp)
                        )
                        androidx.compose.material3.OutlinedTextField(
                            value = settings.speedDial[key] ?: "",
                            onValueChange = { v ->
                                set { st ->
                                    st.copy(
                                        speedDial = if (v.isBlank()) st.speedDial - key
                                        else st.speedDial + (key to v)
                                    )
                                }
                            },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                            placeholder = { Text(stringResource(R.string.code_value)) }
                        )
                    }
                }
                Spacer(Modifier.size(10.dp))
                TabThemeRow("phone", settings) { v ->
                    set { st ->
                        st.copy(tabThemes = if (v == null) st.tabThemes - "phone" else st.tabThemes + ("phone" to v))
                    }
                }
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
            SectionCard {
                Text(
                    stringResource(R.string.gestures_title),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    stringResource(R.string.gestures_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                SettingsRow(
                    title = stringResource(R.string.flash_on_incoming),
                    trailing = {
                        Switch(
                            checked = settings.flashOnIncoming,
                            onCheckedChange = { v -> set { it.copy(flashOnIncoming = v) } }
                        )
                    }
                )
                SettingsRow(
                    title = stringResource(R.string.flip_to_silence),
                    trailing = {
                        Switch(
                            checked = settings.flipToSilence,
                            onCheckedChange = { v -> set { it.copy(flipToSilence = v) } }
                        )
                    }
                )
                SettingsRow(
                    title = stringResource(R.string.shake_to_answer),
                    trailing = {
                        Switch(
                            checked = settings.shakeToAnswer,
                            onCheckedChange = { v -> set { it.copy(shakeToAnswer = v) } }
                        )
                    }
                )
            }

            // Document-only: no recording, no stealth capture. See the body text.
            SectionCard {
                Text(
                    stringResource(R.string.recording_title),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.size(6.dp))
                Text(
                    stringResource(R.string.recording_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }


        if (section == "phone") {
            SectionCard {
                Text("Call screening & spam blocking", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.size(6.dp))
                val screeningActive = com.lephono.bisto.platform.Role.isCallScreeningActive(context)
                Text(
                    if (screeningActive) "Screening is active: blocked numbers are rejected before ringing."
                    else "Grant the Caller ID & spam role (or the dialer role) so blocked/spam calls are stopped before ringing.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (!screeningActive) {
                    Spacer(Modifier.size(8.dp))
                    Button(onClick = onRequestScreeningRole) { Text("Request screening role") }
                }
                var screening by remember { mutableStateOf(com.lephono.bisto.platform.ScreeningPrefs.load(context)) }
                fun saveScreening(cfg: com.lephono.bisto.platform.ScreeningConfig) {
                    screening = cfg
                    com.lephono.bisto.platform.ScreeningPrefs.save(context, cfg)
                }
                fun cycle(a: com.lephono.bisto.platform.ScreeningAction) = when (a) {
                    com.lephono.bisto.platform.ScreeningAction.ALLOW -> com.lephono.bisto.platform.ScreeningAction.SILENCE
                    com.lephono.bisto.platform.ScreeningAction.SILENCE -> com.lephono.bisto.platform.ScreeningAction.REJECT
                    com.lephono.bisto.platform.ScreeningAction.REJECT -> com.lephono.bisto.platform.ScreeningAction.ALLOW
                }
                SettingsRow(title = "Screening enabled", trailing = {
                    Switch(checked = screening.enabled, onCheckedChange = { saveScreening(screening.copy(enabled = it)) })
                })
                listOf(
                    "Blocked numbers" to screening.blocklistAction,
                    "Private / withheld" to screening.privateAction,
                    "Unknown numbers" to screening.unknownAction,
                    "Spam prefixes" to screening.spamAction,
                    "International" to screening.internationalAction
                ).forEach { (label, action) ->
                    SettingsRow(title = label, trailing = {
                        TextButton(onClick = {
                            val next = cycle(action)
                            saveScreening(when (label) {
                                "Blocked numbers" -> screening.copy(blocklistAction = next)
                                "Private / withheld" -> screening.copy(privateAction = next)
                                "Unknown numbers" -> screening.copy(unknownAction = next)
                                "Spam prefixes" -> screening.copy(spamAction = next)
                                else -> screening.copy(internationalAction = next)
                            })
                        }) { Text(action.name) }
                    })
                }
                var prefixes by remember { mutableStateOf(screening.spamPrefixes.joinToString(", ")) }
                androidx.compose.material3.OutlinedTextField(
                    value = prefixes,
                    onValueChange = { prefixes = it },
                    singleLine = true,
                    label = { Text("Spam prefixes, comma separated") },
                    modifier = Modifier.fillMaxWidth()
                )
                TextButton(onClick = {
                    saveScreening(screening.copy(spamPrefixes = prefixes.split(",").map { it.trim() }.filter { it.isNotEmpty() }.toSet()))
                }) { Text("Save prefixes") }
                val log = com.lephono.bisto.platform.ScreeningPrefs.log(context)
                if (log.isNotEmpty()) {
                    Spacer(Modifier.size(6.dp))
                    Text("Recent screening", style = MaterialTheme.typography.bodyMedium)
                    log.take(10).forEach { e ->
                        Text("${e.number.ifBlank { "private" }} · ${e.action} · ${e.reason}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    TextButton(onClick = { com.lephono.bisto.platform.ScreeningPrefs.clearLog(context) }) { Text("Clear log") }
                }
            }
        }

        if (section == "contacts") {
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
                Spacer(Modifier.size(8.dp))
                Text(stringResource(R.string.tab_theme_here), style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.size(4.dp))
                TabThemeRow("contacts", settings) { v ->
                    set { st ->
                        st.copy(tabThemes = if (v == null) st.tabThemes - "contacts" else st.tabThemes + ("contacts" to v))
                    }
                }
            }
        }

        if (section == "recent") {
            val blockedNow = model.blocked.collectAsState().value
            SectionCard {
                Text(
                    stringResource(R.string.blocked_list),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    stringResource(R.string.blocked_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (blockedNow.isEmpty()) {
                    Text(
                        stringResource(R.string.no_blocked),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    blockedNow.sorted().forEach { n ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                com.lephono.bisto.core.Phones.format(n),
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = { model.unblock(n) }) {
                                Text(stringResource(R.string.unblock_number))
                            }
                        }
                    }
                }
            }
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
                Spacer(Modifier.size(8.dp))
                Text(stringResource(R.string.tab_theme_here), style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.size(4.dp))
                TabThemeRow("recent", settings) { v ->
                    set { st ->
                        st.copy(tabThemes = if (v == null) st.tabThemes - "recent" else st.tabThemes + ("recent" to v))
                    }
                }
                Spacer(Modifier.size(8.dp))
                SettingsRow(
                    title = stringResource(R.string.group_recents),
                    subtitle = stringResource(R.string.group_recents_body),
                    trailing = {
                        Switch(
                            checked = settings.groupRecents,
                            onCheckedChange = { v -> set { it.copy(groupRecents = v) } }
                        )
                    }
                )
                SettingsRow(
                    title = stringResource(R.string.missed_reminder),
                    subtitle = stringResource(R.string.missed_reminder_body),
                    trailing = {
                        Switch(
                            checked = settings.missedCallReminder,
                            onCheckedChange = { v -> set { it.copy(missedCallReminder = v) } }
                        )
                    }
                )
                if (settings.missedCallReminder) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(5, 15, 30, 60).forEach { minutes ->
                            FilterChip(
                                selected = settings.missedReminderMinutes == minutes,
                                onClick = { set { it.copy(missedReminderMinutes = minutes) } },
                                label = { Text(minutes.toString() + "m") }
                            )
                        }
                    }
                }
            }
        }

        if (section == "groups") {
            SectionCard {
                Text(
                    stringResource(R.string.settings_groups),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    stringResource(R.string.settings_groups_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.size(8.dp))
                Text(stringResource(R.string.tab_theme_here), style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.size(4.dp))
                TabThemeRow("groups", settings) { v ->
                    set { st ->
                        st.copy(tabThemes = if (v == null) st.tabThemes - "groups" else st.tabThemes + ("groups" to v))
                    }
                }
            }
        }

        if (section == "messages_groups") {
            SectionCard {
                Text(
                    stringResource(R.string.settings_messages_groups),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    stringResource(R.string.messages_groups_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.size(8.dp))
                Text(stringResource(R.string.tab_theme_here), style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.size(4.dp))
                TabThemeRow("messages_groups", settings) { v ->
                    set { st ->
                        st.copy(tabThemes = if (v == null) st.tabThemes - "messages_groups" else st.tabThemes + ("messages_groups" to v))
                    }
                }
            }
        }

        if (section == "messages") {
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
                Spacer(Modifier.size(8.dp))
                Text(stringResource(R.string.tab_theme_here), style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.size(4.dp))
                TabThemeRow("messages", settings) { v ->
                    set { st ->
                        st.copy(tabThemes = if (v == null) st.tabThemes - "messages" else st.tabThemes + ("messages" to v))
                    }
                }
            }
        }

        SectionCard {
            Text(
                stringResource(R.string.settings_app),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.size(8.dp))
            Text(stringResource(R.string.language), style = MaterialTheme.typography.bodyMedium)
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Language names are autonyms: each is written in its own language
                // in every locale, so they are deliberately not string resources.
                listOf(
                    Settings.LANG_SYSTEM to stringResource(R.string.language_system),
                    Settings.LANG_EN to "English",
                    Settings.LANG_AR to "العربية",
                    Settings.LANG_DE to "Deutsch"
                ).forEach { (key, label) ->
                    FilterChip(
                        selected = settings.language == key,
                        onClick = {
                            if (settings.language != key) {
                                set { it.copy(language = key) }
                                // Locale is applied in attachBaseContext, so the
                                // activity has to restart to pick the new one up.
                                (context as? android.app.Activity)?.recreate()
                            }
                        },
                        label = { Text(label) }
                    )
                }
            }
            Spacer(Modifier.size(10.dp))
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
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                for (i in 0 until 5) {
                    FilterChip(
                        selected = settings.accent == i,
                        onClick = { set { it.copy(accent = i) } },
                        label = { Text("${i + 1}") }
                    )
                }
                FilterChip(
                    selected = settings.accent == Settings.ACCENT_CUSTOM,
                    onClick = { set { it.copy(accent = Settings.ACCENT_CUSTOM) } },
                    label = { Text(stringResource(R.string.accent_custom)) }
                )
            }
            if (settings.accent == Settings.ACCENT_CUSTOM) {
                var hexText by remember(settings.customAccent) {
                    mutableStateOf(
                        if (settings.customAccent != 0) AccentColor.formatHex(settings.customAccent)
                        else ""
                    )
                }
                var hexError by remember { mutableStateOf(false) }
                Spacer(Modifier.size(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    androidx.compose.material3.OutlinedTextField(
                        value = hexText,
                        onValueChange = { hexText = it; hexError = false },
                        singleLine = true,
                        isError = hexError,
                        modifier = Modifier.weight(1f),
                        placeholder = { Text(stringResource(R.string.accent_custom_hint)) }
                    )
                    Button(onClick = {
                        val parsed = AccentColor.parseHex(hexText)
                        if (parsed == null) {
                            hexError = true
                        } else {
                            set { it.copy(accent = Settings.ACCENT_CUSTOM, customAccent = parsed) }
                        }
                    }) {
                        Text(stringResource(R.string.accent_apply))
                    }
                }
                if (hexError) {
                    Text(
                        stringResource(R.string.accent_invalid),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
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

@Composable
private fun DiagLine(label: Int, ok: Boolean) {
    Text(
        text = (if (ok) "\u2713 " else "\u2717 ") + stringResource(label),
        style = MaterialTheme.typography.bodySmall,
        color = if (ok) MaterialTheme.colorScheme.onSurface
        else MaterialTheme.colorScheme.error
    )
}

@Composable
private fun TabThemeRow(tabKey: String, settings: Settings, onPick: (String?) -> Unit) {
    Row(
        modifier = Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        FilterChip(
            selected = settings.tabThemes[tabKey] == null,
            onClick = { onPick(null) },
            label = { Text(stringResource(R.string.follow_app)) }
        )
        Settings.THEMES.forEach { t ->
            FilterChip(
                selected = settings.tabThemes[tabKey] == t,
                onClick = { onPick(t) },
                label = { Text(themeName(t)) }
            )
        }
    }
}
