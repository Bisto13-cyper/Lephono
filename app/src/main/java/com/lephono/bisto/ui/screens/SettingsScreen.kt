package com.lephono.bisto.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.lephono.bisto.AppModel
import com.lephono.bisto.R
import com.lephono.bisto.core.AccentColor
import com.lephono.bisto.core.Settings
import com.lephono.bisto.data.CallScreenPrefs
import com.lephono.bisto.ui.CallEndButton
import com.lephono.bisto.ui.CallScreenBackground
import com.lephono.bisto.ui.IncomingStylePreview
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
    onRequestScreeningRole: () -> Unit = {},
    onOpenBlocked: () -> Unit = {}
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

            // Mic-side recording only, confirmed + bannered. See the body text.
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
            CallScreenSection(onOpenBlocked = onOpenBlocked)
        }


        if (section == "phone") {
            SectionCard {
                Text(stringResource(R.string.screening_title), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.size(6.dp))
                val screeningActive = com.lephono.bisto.platform.Role.isCallScreeningActive(context)
                Text(
                    stringResource(
                        if (screeningActive) R.string.screening_active
                        else R.string.screening_inactive
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (!screeningActive) {
                    Spacer(Modifier.size(8.dp))
                    Button(onClick = onRequestScreeningRole) { Text(stringResource(R.string.screening_request)) }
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
                SettingsRow(title = stringResource(R.string.screening_enabled), trailing = {
                    Switch(checked = screening.enabled, onCheckedChange = { saveScreening(screening.copy(enabled = it)) })
                })
                listOf(
                    R.string.screening_blocked to screening.blocklistAction,
                    R.string.screening_private to screening.privateAction,
                    R.string.screening_unknown to screening.unknownAction,
                    R.string.screening_spam_prefixes to screening.spamAction,
                    R.string.screening_international to screening.internationalAction
                ).forEach { (label, action) ->
                    SettingsRow(title = stringResource(label), trailing = {
                        TextButton(onClick = {
                            val next = cycle(action)
                            saveScreening(when (label) {
                                R.string.screening_blocked ->
                                    screening.copy(blocklistAction = next)
                                R.string.screening_private ->
                                    screening.copy(privateAction = next)
                                R.string.screening_unknown ->
                                    screening.copy(unknownAction = next)
                                R.string.screening_spam_prefixes ->
                                    screening.copy(spamAction = next)
                                else -> screening.copy(internationalAction = next)
                            })
                        }) {
                            Text(
                                stringResource(
                                    when (action) {
                                        com.lephono.bisto.platform.ScreeningAction.ALLOW ->
                                            R.string.screening_action_allow
                                        com.lephono.bisto.platform.ScreeningAction.SILENCE ->
                                            R.string.screening_action_silence
                                        com.lephono.bisto.platform.ScreeningAction.REJECT ->
                                            R.string.screening_action_reject
                                    }
                                )
                            )
                        }
                    })
                }
                var prefixes by remember { mutableStateOf(screening.spamPrefixes.joinToString(", ")) }
                androidx.compose.material3.OutlinedTextField(
                    value = prefixes,
                    onValueChange = { prefixes = it },
                    singleLine = true,
                    label = { Text(stringResource(R.string.screening_prefixes_label)) },
                    modifier = Modifier.fillMaxWidth()
                )
                TextButton(onClick = {
                    saveScreening(screening.copy(spamPrefixes = prefixes.split(",").map { it.trim() }.filter { it.isNotEmpty() }.toSet()))
                }) { Text(stringResource(R.string.screening_save_prefixes)) }
                val log = com.lephono.bisto.platform.ScreeningPrefs.log(context)
                if (log.isNotEmpty()) {
                    Spacer(Modifier.size(6.dp))
                    Text(stringResource(R.string.screening_recent), style = MaterialTheme.typography.bodyMedium)
                    log.take(10).forEach { e ->
                        Text("${e.number.ifBlank { stringResource(R.string.screening_private_short) }} · ${e.action} · ${e.reason}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    TextButton(onClick = { com.lephono.bisto.platform.ScreeningPrefs.clearLog(context) }) { Text(stringResource(R.string.screening_clear_log)) }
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
                Spacer(Modifier.size(8.dp))
                Button(onClick = onOpenBlocked) {
                    Text(stringResource(R.string.blocked_open))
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
                text = stringResource(R.string.version) + " " + remember {
                    try {
                        context.packageManager
                            .getPackageInfo(context.packageName, 0).versionName ?: ""
                    } catch (t: Throwable) {
                        ""
                    }
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.size(30.dp))
    }
}

/**
 * Call-screen customisation (1.7.0): general background + dim/blur, the end
 * button's shape/colour/size/label/icon with a live preview, grid-button
 * visibility, the incoming-call style picker with preview, and the way into
 * blocked-numbers management. State lives in [CallScreenPrefs] / [Prefs],
 * written through on every change so the next call already uses it.
 */
@Composable
private fun CallScreenSection(onOpenBlocked: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var config by remember { mutableStateOf(CallScreenPrefs.load(context)) }
    var incomingStyle by remember {
        mutableStateOf(com.lephono.bisto.data.Prefs(context).incomingStyle())
    }
    var bgError by remember { mutableStateOf(false) }

    fun update(next: CallScreenPrefs.Config) {
        config = next
        CallScreenPrefs.save(context, next)
    }

    val bgLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val path = CallScreenPrefs.importBackground(context, uri)
                if (path == null) {
                    bgError = true
                } else {
                    bgError = false
                    config = CallScreenPrefs.load(context)
                }
            }
        }
    }

    SectionCard {
        Text(
            stringResource(R.string.call_screen),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary
        )
        Spacer(Modifier.size(6.dp))
        Text(
            stringResource(R.string.call_screen_body),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.size(12.dp))

        // Live preview: the real background + end button over it.
        Text(
            stringResource(R.string.preview_label),
            style = MaterialTheme.typography.bodyMedium
        )
        Spacer(Modifier.size(6.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .height(210.dp)
                .clip(RoundedCornerShape(18.dp))
        ) {
            CallScreenBackground(contactKey = null, config = config) {
                Column(
                    Modifier
                        .fillMaxSize()
                        .padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        stringResource(R.string.sample_caller),
                        style = MaterialTheme.typography.titleLarge,
                        color = Color.White
                    )
                    Text(
                        stringResource(R.string.incoming_call),
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White.copy(alpha = 0.85f)
                    )
                    Spacer(Modifier.weight(1f))
                    CallEndButton(
                        config = config,
                        label = stringResource(R.string.end_call),
                        onClick = {}
                    )
                }
            }
        }
        Spacer(Modifier.size(12.dp))

        // General background pick / remove.
        Text(
            stringResource(R.string.call_background_general),
            style = MaterialTheme.typography.bodyMedium
        )
        if (config.generalBackgroundPath == null) {
            Text(
                stringResource(R.string.call_background_none),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.size(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = { bgLauncher.launch(arrayOf("image/*")) }) {
                Text(
                    stringResource(
                        if (config.generalBackgroundPath == null) {
                            R.string.call_background_set
                        } else {
                            R.string.call_background_change
                        }
                    )
                )
            }
            if (config.generalBackgroundPath != null) {
                TextButton(onClick = {
                    CallScreenPrefs.removeGeneralBackground(context)
                    config = CallScreenPrefs.load(context)
                }) { Text(stringResource(R.string.remove)) }
            }
        }
        if (bgError) {
            Spacer(Modifier.size(4.dp))
            Text(
                stringResource(R.string.call_background_failed),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
        }
        Spacer(Modifier.size(10.dp))

        // Dim + blur.
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.call_dim),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f)
            )
            Text(
                stringResource(
                    R.string.call_percent, (config.dim / 0.8f * 100).toInt()
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Slider(
            value = config.dim,
            onValueChange = { update(config.copy(dim = it)) },
            valueRange = 0f..0.8f
        )
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.call_blur),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f)
            )
            Text(
                stringResource(
                    R.string.call_percent,
                    (config.blurRadiusDp / CallScreenPrefs.MAX_BLUR_DP * 100).toInt()
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Slider(
            value = config.blurRadiusDp,
            onValueChange = { update(config.copy(blurRadiusDp = it)) },
            valueRange = 0f..CallScreenPrefs.MAX_BLUR_DP
        )
        Spacer(Modifier.size(8.dp))

        // End button: shape, colour swatches + custom hex, size, label, icon.
        Text(
            stringResource(R.string.end_button),
            style = MaterialTheme.typography.bodyMedium
        )
        Spacer(Modifier.size(6.dp))
        Text(
            stringResource(R.string.end_style),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = config.endStyle == CallScreenPrefs.EndButtonStyle.CIRCLE,
                onClick = {
                    update(config.copy(endStyle = CallScreenPrefs.EndButtonStyle.CIRCLE))
                },
                label = { Text(stringResource(R.string.end_style_circle)) }
            )
            FilterChip(
                selected = config.endStyle == CallScreenPrefs.EndButtonStyle.PILL,
                onClick = {
                    update(config.copy(endStyle = CallScreenPrefs.EndButtonStyle.PILL))
                },
                label = { Text(stringResource(R.string.end_style_pill)) }
            )
        }
        Spacer(Modifier.size(8.dp))
        Text(
            stringResource(R.string.end_colour),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.size(6.dp))
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            END_COLOUR_SWATCHES.forEach { hex ->
                val selected = config.endColorHex.equals(hex, ignoreCase = true)
                Box(
                    Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(Color(CallScreenPrefs.parseColorHex(hex)))
                        .border(
                            width = if (selected) 3.dp else 1.dp,
                            color = if (selected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.outlineVariant
                            },
                            shape = CircleShape
                        )
                        .clickable { update(config.copy(endColorHex = hex)) }
                )
            }
        }
        Spacer(Modifier.size(8.dp))
        var hexText by remember(config.endColorHex) { mutableStateOf(config.endColorHex) }
        var hexError by remember { mutableStateOf(false) }
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            androidx.compose.material3.OutlinedTextField(
                value = hexText,
                onValueChange = { hexText = it; hexError = false },
                singleLine = true,
                isError = hexError,
                modifier = Modifier.weight(1f),
                label = { Text(stringResource(R.string.end_colour_custom)) },
                placeholder = { Text(stringResource(R.string.accent_custom_hint)) }
            )
            Button(onClick = {
                if (CallScreenPrefs.parseColorHexOrNull(hexText) == null) {
                    hexError = true
                } else {
                    update(config.copy(endColorHex = hexText.trim()))
                }
            }) { Text(stringResource(R.string.accent_apply)) }
        }
        if (hexError) {
            Text(
                stringResource(R.string.accent_invalid),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
        }
        Spacer(Modifier.size(8.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.end_size),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )
            Text(
                stringResource(R.string.end_size_dp, config.endSizeDp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Slider(
            value = config.endSizeDp.toFloat(),
            onValueChange = { update(config.copy(endSizeDp = it.toInt())) },
            valueRange = CallScreenPrefs.MIN_END_SIZE_DP.toFloat()..
                CallScreenPrefs.MAX_END_SIZE_DP.toFloat(),
            steps = (CallScreenPrefs.MAX_END_SIZE_DP -
                CallScreenPrefs.MIN_END_SIZE_DP) / 4 - 1
        )
        SettingsRow(
            title = stringResource(R.string.end_show_label),
            trailing = {
                Switch(
                    checked = config.endShowLabel,
                    onCheckedChange = { update(config.copy(endShowLabel = it)) }
                )
            }
        )
        Text(
            stringResource(R.string.end_icon),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = config.endIcon == CallScreenPrefs.EndButtonIcon.PHONE_DOWN,
                onClick = {
                    update(config.copy(endIcon = CallScreenPrefs.EndButtonIcon.PHONE_DOWN))
                },
                label = { Text(stringResource(R.string.end_icon_phone)) }
            )
            FilterChip(
                selected = config.endIcon == CallScreenPrefs.EndButtonIcon.X,
                onClick = {
                    update(config.copy(endIcon = CallScreenPrefs.EndButtonIcon.X))
                },
                label = { Text(stringResource(R.string.end_icon_x)) }
            )
        }
        Spacer(Modifier.size(10.dp))

        // Grid-button visibility.
        Text(
            stringResource(R.string.call_buttons),
            style = MaterialTheme.typography.bodyMedium
        )
        SettingsRow(
            title = stringResource(R.string.show_record_button),
            trailing = {
                Switch(
                    checked = config.showRecord,
                    onCheckedChange = { update(config.copy(showRecord = it)) }
                )
            }
        )
        SettingsRow(
            title = stringResource(R.string.show_bluetooth_button),
            trailing = {
                Switch(
                    checked = config.showBluetooth,
                    onCheckedChange = { update(config.copy(showBluetooth = it)) }
                )
            }
        )
        SettingsRow(
            title = stringResource(R.string.show_more_button),
            trailing = {
                Switch(
                    checked = config.showMore,
                    onCheckedChange = { update(config.copy(showMore = it)) }
                )
            }
        )
        Spacer(Modifier.size(8.dp))

        // Incoming-call style picker + preview.
        Text(
            stringResource(R.string.incoming_style),
            style = MaterialTheme.typography.bodyMedium
        )
        Text(
            stringResource(R.string.incoming_style_body),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.size(6.dp))
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf(
                com.lephono.bisto.data.IncomingCallStyle.FULL to R.string.incoming_full,
                com.lephono.bisto.data.IncomingCallStyle.TOP to R.string.incoming_top,
                com.lephono.bisto.data.IncomingCallStyle.SQUARE to R.string.incoming_square
            ).forEach { (style, label) ->
                FilterChip(
                    selected = incomingStyle == style,
                    onClick = {
                        incomingStyle = style
                        com.lephono.bisto.data.Prefs(context).setIncomingStyle(style)
                    },
                    label = { Text(stringResource(label)) }
                )
            }
        }
        Spacer(Modifier.size(8.dp))
        IncomingStylePreview(style = incomingStyle)
        Spacer(Modifier.size(12.dp))

        Button(onClick = onOpenBlocked) {
            Text(stringResource(R.string.blocked_open))
        }
    }
}

private val END_COLOUR_SWATCHES = listOf(
    "#E53935", "#FB8C00", "#D81B60", "#8E24AA",
    "#1E88E5", "#00897B", "#43A047", "#37474F"
)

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
