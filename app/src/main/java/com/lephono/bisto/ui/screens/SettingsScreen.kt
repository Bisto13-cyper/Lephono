package com.lephono.bisto.ui.screens

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings as AndroidSettings
import android.provider.Telephony
import android.telecom.TelecomManager
import android.text.format.Formatter

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.lephono.bisto.AppModel
import com.lephono.bisto.R
import com.lephono.bisto.core.AccentColor
import com.lephono.bisto.core.NotificationFallback
import com.lephono.bisto.core.NotificationMode
import com.lephono.bisto.core.SectionThemeOverride
import com.lephono.bisto.core.Settings
import com.lephono.bisto.core.ThemeEngine
import com.lephono.bisto.core.ThemeAutomation
import com.lephono.bisto.data.AppLock
import com.lephono.bisto.data.AutoThemeStore
import com.lephono.bisto.data.ThemePresets
import com.lephono.bisto.data.AppLockGate
import com.lephono.bisto.data.AppLockGateScreen
import com.lephono.bisto.data.Backup
import com.lephono.bisto.data.CallScreenPrefs
import com.lephono.bisto.data.ContactTags
import com.lephono.bisto.core.GroupVisibility
import com.lephono.bisto.data.GroupPrefs
import com.lephono.bisto.core.NotificationPrivacy
import com.lephono.bisto.core.SmartKind
import com.lephono.bisto.core.SmartTextRecognizer
import com.lephono.bisto.data.ConversationMeta
import com.lephono.bisto.data.MessageGroups
import com.lephono.bisto.data.MessageMetaStore
import com.lephono.bisto.data.VCard
import com.lephono.bisto.data.NotesStore
import com.lephono.bisto.data.Prefs
import com.lephono.bisto.data.SavedThemes
import com.lephono.bisto.data.ScheduledBackup
import com.lephono.bisto.data.SelfCheckPrefs
import com.lephono.bisto.ui.AppIconSection
import com.lephono.bisto.ui.AutoThemeSection
import com.lephono.bisto.ui.CustomFontSection
import com.lephono.bisto.ui.ThemePresetGallerySection
import com.lephono.bisto.ui.presetNameRes
import com.lephono.bisto.platform.Diagnostics
import com.lephono.bisto.platform.Lines
import com.lephono.bisto.platform.Role
import com.lephono.bisto.platform.SmsBubbles
import com.lephono.bisto.platform.Ussd
import com.lephono.bisto.platform.ScreeningPrefs
import com.lephono.bisto.ui.CallEndButton
import com.lephono.bisto.ui.CsvImportExportActions
import com.lephono.bisto.ui.CallScreenBackground
import com.lephono.bisto.ui.IncomingStylePreview
import com.lephono.bisto.ui.Accents
import com.lephono.bisto.ui.GroupSourceBadge
import com.lephono.bisto.ui.HistoryToggleHeader
import com.lephono.bisto.ui.ReminderPickerDialog
import com.lephono.bisto.ui.RemindersListDialog
import com.lephono.bisto.ui.SectionCard
import com.lephono.bisto.core.TagDefs
import com.lephono.bisto.ui.TagDot
import com.lephono.bisto.ui.tagCategoryLabel
import com.lephono.bisto.ui.groupSavedWhere
import com.lephono.bisto.ui.SettingsRow
import com.lephono.bisto.ui.ThemeBuilderSwatches
import com.lephono.bisto.ui.lephonoFontFamily
import com.lephono.bisto.ui.lephonoTabIcon
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.lephono.bisto.ui.lephonoActionIcon

@Composable
fun SettingsScreen(
    model: AppModel,
    section: String?,
    onRequestRole: () -> Unit,
    onRequestSmsRole: () -> Unit,
    onBack: () -> Unit,
    onRequestScreeningRole: () -> Unit = {},
    onOpenBlocked: () -> Unit = {},
    // 1.9.17: navigation stack + scroll hoisted to MainActivity so Back
    // from a sub-screen returns to Settings exactly as left (category,
    // item, scroll), even if this composable was disposed meanwhile.
    category: String? = null,
    manager: String? = null,
    onCategoryChange: (String?) -> Unit = {},
    onManagerChange: (String?) -> Unit = {},
    mainScroll: ScrollState = rememberScrollState(),
    // 1.9.18: per-screen scroll - each category/item keeps its own
    // position; opening a different one starts at its own place.
    categoryScrolls: MutableMap<String, ScrollState> = remember { mutableMapOf() },
    managerScrolls: MutableMap<String, ScrollState> = remember { mutableMapOf() }
) {
    val settings = model.settings.collectAsState().value

    fun set(block: (Settings) -> Settings) = model.updateSettings(block)

    // 1.9.17 navigation: main Settings (category rows) -> category
    // (item rows) -> item sub-screen (controls). The stack itself is
    // hoisted (see parameters); Back is handled in MainActivity, which
    // walks manager -> category -> close, so Back can never exit the
    // app from a sub-screen. These handlers are a second line only.
    fun setCategory(v: String?) = onCategoryChange(v)
    fun setManager(v: String?) = onManagerChange(v)
    BackHandler(enabled = manager != null) {
        // 1.9.30: Themes/Backup sub-screens return to their hub.
        setManager(
            when {
                manager?.startsWith("theme-") == true -> "theme"
                manager?.startsWith("backup-") == true -> "backup"
                else -> null
            }
        )
    }
    BackHandler(enabled = manager == null && category != null) { setCategory(null) }
    if (manager != null) {

        ManagerScreen(
            manager = manager ?: "",
            model = model,
            settings = settings,
            set = { block -> set(block) },
            onRequestRole = onRequestRole,
            onRequestSmsRole = onRequestSmsRole,
            onRequestScreeningRole = onRequestScreeningRole,
            onOpenBlocked = onOpenBlocked,
            onOpenManager = { setManager(it) },
            scrollState = managerScrolls.getOrPut(manager ?: "") { ScrollState(0) },
            onBack = {
                setManager(
                    when {
                        manager?.startsWith("theme-") == true -> "theme"
                        manager?.startsWith("backup-") == true -> "backup"
                        else -> null
                    }
                )
            }
        )
        return
    }
    if (category != null) {
        SettingsCategoryScreen(
            category = category ?: "",
            model = model,
            onOpenManager = { setManager(it) },
            scrollState = categoryScrolls.getOrPut(category ?: "") { ScrollState(0) },
            onBack = { setCategory(null) }
        )
        return
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(mainScroll)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(lephonoActionIcon("back"), contentDescription = stringResource(R.string.back))
            }
            Text(stringResource(R.string.settings), style = MaterialTheme.typography.titleMedium)
        }

        // 1.9.17: main Settings shows ONLY category tap rows (plus About
        // at the bottom). No toggles, sliders, buttons, lists or long text
        // live here: tapping a category opens its item rows, and tapping
        // an item opens that item's own sub-screen with its controls.
        SectionCard {
            ManagerNavRow(
                titleRes = R.string.settings_app,
                subtitleRes = R.string.settings_cat_app_summary
            ) { setCategory("app") }
            HorizontalDivider()
            ManagerNavRow(
                titleRes = R.string.settings_contacts,
                subtitleRes = R.string.settings_cat_contacts_summary
            ) { setCategory("contacts") }
            HorizontalDivider()
            ManagerNavRow(
                titleRes = R.string.settings_phone,
                subtitleRes = R.string.settings_cat_phone_summary
            ) { setCategory("phone") }
            HorizontalDivider()
            ManagerNavRow(
                titleRes = R.string.settings_messages,
                subtitleRes = R.string.settings_cat_messages_summary
            ) { setCategory("messages") }
            HorizontalDivider()
            ManagerNavRow(
                titleRes = R.string.settings_recent,
                subtitleRes = R.string.settings_cat_recent_summary
            ) { setCategory("recent") }
            HorizontalDivider()
            ManagerNavRow(
                titleRes = R.string.tab_notes,
                subtitleRes = R.string.settings_cat_notes_summary
            ) { setCategory("notes") }
        }

        // About: distinct final tap row at the bottom, outside categories.
        SectionCard {
            ManagerNavRow(
                titleRes = R.string.about,
                subtitleRes = R.string.settings_about_summary
            ) { setManager("about") }
        }

        Spacer(Modifier.size(30.dp))
    }


}


/**
 * 1.9.17: one Settings category = a list of item tap rows only
 * (title + summary + chevron). Every control lives in the item's own
 * sub-screen (see [ManagerScreen]); nothing is edited on this list.
 */
@Composable
private fun SettingsCategoryScreen(
    category: String,
    model: AppModel,
    onOpenManager: (String) -> Unit,
    scrollState: ScrollState = rememberScrollState(),
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val titleRes = when (category) {
        "contacts" -> R.string.settings_contacts
        "phone" -> R.string.settings_phone
        "messages" -> R.string.settings_messages
        "recent" -> R.string.settings_recent
        "notes" -> R.string.tab_notes
        else -> R.string.settings_app
    }
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(lephonoActionIcon("back"), contentDescription = stringResource(R.string.back))
            }
            Text(stringResource(titleRes), style = MaterialTheme.typography.titleMedium)
        }
        SectionCard {
            when (category) {
                "contacts" -> {
                    ManagerNavRow(R.string.settings_contacts_general, R.string.settings_contacts_general_summary) { onOpenManager("contactsgeneral") }
                    HorizontalDivider()
                    val navGroups = model.myGroups.collectAsState().value +
                        model.systemGroups.collectAsState().value
                    val navHiddenKeys = GroupPrefs.hiddenKeys(context)
                    ManagerNavRow(
                        titleRes = R.string.l19_hide_groups,
                        subtitleText = if (navGroups.isEmpty()) {
                            stringResource(R.string.l19_no_groups)
                        } else {
                            stringResource(
                                R.string.b3_groups_visibility_summary,
                                GroupVisibility.shownCount(navGroups.map { it.hideKey }, navHiddenKeys),
                                GroupVisibility.hiddenCount(navGroups.map { it.hideKey }, navHiddenKeys)
                            )
                        }
                    ) { onOpenManager("groupvisibility") }
                    HorizontalDivider()
                    ManagerNavRow(R.string.l19_reminders, R.string.l19_reminders_body) { onOpenManager("reminders") }
                    HorizontalDivider()
                    ManagerNavRow(R.string.c19_tags, R.string.settings_tags_summary) { onOpenManager("tags") }
                    HorizontalDivider()
                    ManagerNavRow(R.string.tb_settings_tree, R.string.tb_settings_tree_summary) { onOpenManager("tree") }
                    HorizontalDivider()
                    ManagerNavRow(R.string.b3_import_export, R.string.import_export_summary) { onOpenManager("importexport") }
                    HorizontalDivider()
                    ManagerNavRow(R.string.s18_theme_title, R.string.section_theme_scoped_body) { onOpenManager("theme:contacts") }
                }
                "phone" -> {
                    ManagerNavRow(R.string.settings_phone_general, R.string.settings_phone_general_summary) { onOpenManager("phonegeneral") }
                    HorizontalDivider()
                    ManagerNavRow(R.string.speed_dial, R.string.speed_dial_body) { onOpenManager("speeddial") }
                    HorizontalDivider()
                    ManagerNavRow(R.string.ft12_dialpad_toolbar_title, R.string.ft12_dialpad_toolbar_summary) { onOpenManager("dialpadtoolbar") }
                    HorizontalDivider()
                    ManagerNavRow(R.string.sms_role, R.string.settings_sms_role_summary) { onOpenManager("smsrole") }
                    HorizontalDivider()
                    ManagerNavRow(R.string.gestures_title, R.string.gestures_body) { onOpenManager("gestures") }
                    HorizontalDivider()
                    ManagerNavRow(R.string.recording_title, R.string.settings_recording_summary) { onOpenManager("recording") }
                    HorizontalDivider()
                    ManagerNavRow(R.string.post_call_bar_setting, R.string.settings_post_call_summary) { onOpenManager("postcall") }
                    HorizontalDivider()
                    ManagerNavRow(R.string.call_screen, R.string.call_screen_body) { onOpenManager("callscreen") }
                    HorizontalDivider()
                    ManagerNavRow(R.string.screening_title, R.string.settings_screening_summary) { onOpenManager("screening") }
                    HorizontalDivider()
                    ManagerNavRow(R.string.s18_sim_title, R.string.settings_sim_summary) { onOpenManager("sim") }
                    HorizontalDivider()
                    ManagerNavRow(R.string.b6_ussd_settings_title, R.string.settings_ussd_summary) { onOpenManager("ussd") }
                    HorizontalDivider()
                    ManagerNavRow(R.string.s18_theme_title, R.string.section_theme_scoped_body) { onOpenManager("theme:phone") }
                }
                "messages" -> {
                    // 1.9.20: every Messages setting is its own tap row
                    // opening its own manager screen; nothing expands here.
                    val rows = listOf(
                        Triple("msgnotif", R.string.mm_set_notifications, R.string.mm_set_notifications_summary),
                        Triple("msgsound", R.string.mm_set_sound, R.string.mm_set_sound_summary),
                        Triple("msgpreview", R.string.mm_set_preview, R.string.mm_set_preview_summary),
                        Triple("msgvibration", R.string.mm_set_vibration, R.string.mm_set_vibration_summary),
                        Triple("msgbubble", R.string.mm_set_bubble_style, R.string.mm_set_bubble_style_summary),
                        Triple("msgtextsize", R.string.mm_set_text_size, R.string.mm_set_text_size_summary),
                        Triple("msgcolors", R.string.mm_set_bubble_colors, R.string.mm_set_bubble_colors_summary),
                        Triple("msgdefaultsim", R.string.mm_set_default_sim, R.string.mm_set_default_sim_summary),
                        Triple("msgdraft", R.string.mm_set_draft, R.string.mm_set_draft_summary),
                        Triple("msgsmart", R.string.mm_set_smart, R.string.mm_set_smart_summary),
                        Triple("msgcopy", R.string.mm_set_copy_selection, R.string.mm_set_copy_selection_summary),
                        Triple("msgprivacy", R.string.mm_set_privacy, R.string.mm_set_privacy_summary),
                        Triple("msgblocked", R.string.mm_set_blocked_senders, R.string.mm_set_blocked_senders_summary),
                        Triple("messagegroups", R.string.mm_set_group_messages, R.string.mm_set_group_messages_summary)
                    )
                    rows.forEachIndexed { index, (key, title, summary) ->
                        if (index > 0) HorizontalDivider()
                        ManagerNavRow(title, summary) { onOpenManager(key) }
                    }
                    HorizontalDivider()
                    ManagerNavRow(R.string.s18_theme_title, R.string.section_theme_scoped_body) { onOpenManager("theme:messages") }
                }
                "recent" -> {
                    ManagerNavRow(R.string.blocked_list, R.string.settings_blocked_summary) { onOpenManager("blockedsettings") }
                    HorizontalDivider()
                    ManagerNavRow(R.string.settings_recent_general, R.string.settings_recent_general_summary) { onOpenManager("recentgeneral") }
                    HorizontalDivider()
                    ManagerNavRow(R.string.s18_theme_title, R.string.section_theme_scoped_body) { onOpenManager("theme:recent") }
                }
                "notes" -> {
                    ManagerNavRow(R.string.settings_notes_general, R.string.settings_cat_notes_summary) { onOpenManager("notesgeneral") }
                    HorizontalDivider()
                    ManagerNavRow(R.string.b7_memory_title, R.string.settings_memory_summary) { onOpenManager("memory") }
                    HorizontalDivider()
                    ManagerNavRow(R.string.s18_theme_title, R.string.section_theme_scoped_body) { onOpenManager("theme:notes") }
                }
                else -> {
                    ManagerNavRow(R.string.settings_app_general, R.string.settings_app_general_summary) { onOpenManager("appgeneral") }
                    HorizontalDivider()
                    ManagerNavRow(R.string.s18_theme_title, R.string.s18_theme_body) { onOpenManager("theme") }
                    HorizontalDivider()
                    ManagerNavRow(R.string.s18_backup_title, R.string.s18_backup_body) { onOpenManager("backup") }
                    // Default-role setting is visible only while a role
                    // is not held (item 8), checked live on open/resume.
                    val roleTick = rememberResumeTick()
                    val anyRoleMissing = remember(roleTick) {
                        !Role.isDialer(context) || !Role.isDefaultSms(context) ||
                            !Role.isCallScreeningActive(context)
                    }
                    listOf(
                        "permissions", "permaudit", "defaults",
                        "notifications", "storage",
                        "memory", "icons", "diagnostics", "features",
                        "applock", "selfcheck"
                    ).filter { it != "defaults" || anyRoleMissing }
                        // Self-check stays hidden until revealed by
                        // tapping the version in About three times.
                        .filter {
                            it != "selfcheck" ||
                                SelfCheckPrefs.isRevealed(context)
                        }
                        .forEach { key ->
                        HorizontalDivider()
                        ManagerNavRow(
                            titleRes = MANAGERS.firstOrNull { it.first == key }?.second
                                ?: R.string.s18_managers,
                            subtitleRes = when (key) {
                                "permissions" -> R.string.s18_perm_body
                                "defaults" -> R.string.s18_defaults_body
                                "notifications" -> R.string.settings_notif_summary
                                "storage" -> R.string.s18_storage_body
                                "memory" -> R.string.settings_memory_summary
                                "icons" -> R.string.s18_icons_body
                                "diagnostics" -> R.string.s18_diag_body
                                "features" -> R.string.s18_features_body
                                "applock" -> R.string.s18_lock_body
                                "permaudit" -> R.string.i28a_permaudit_body
                                "selfcheck" -> R.string.i28a_selfcheck_body
                                else -> null
                            }
                        ) { onOpenManager(key) }
                    }
                }
            }
        }
        Spacer(Modifier.size(30.dp))
    }
}

/**
 * Settings-style navigation row: title, optional subtitle, chevron.
 * Used where a feature's editing lives only in its manager/dedicated
 * screen (items 14/15/17) so the group itself holds no controls.
 */
/**
 * Live-check tick (Batch C item 8): increments every time the app
 * resumes, so role/permission state is re-read from Android when the
 * owner comes back from system settings instead of trusting a stale
 * value. Reading state never requests anything.
 */
@Composable
private fun rememberResumeTick(): Int {
    val context = LocalContext.current
    var tick by remember { mutableStateOf(0) }
    DisposableEffect(context) {
        val activity = context as? androidx.activity.ComponentActivity
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) tick++
        }
        activity?.lifecycle?.addObserver(observer)
        onDispose { activity?.lifecycle?.removeObserver(observer) }
    }
    return tick
}

@Composable
private fun ManagerNavRow(
    titleRes: Int,
    subtitleRes: Int? = null,
    subtitleText: String? = null,
    enabled: Boolean = true,
    titleArg: String? = null,
    onClick: () -> Unit
) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled) { onClick() }
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                if (titleArg != null) {
                    stringResource(titleRes, titleArg)
                } else {
                    stringResource(titleRes)
                },
                style = MaterialTheme.typography.bodyLarge,
                color = if (enabled) MaterialTheme.colorScheme.onSurface
                else MaterialTheme.colorScheme.onSurfaceVariant
            )
            val subtitle = subtitleText ?: subtitleRes?.let { stringResource(it) }
            if (subtitle != null) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Icon(
            lephonoActionIcon("dropdown"),
            contentDescription = null,
            modifier = Modifier.rotate(if (rtl) 90f else -90f)
        )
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
            FilterChip(
                selected = config.endStyle == CallScreenPrefs.EndButtonStyle.SQUARE,
                onClick = {
                    update(config.copy(endStyle = CallScreenPrefs.EndButtonStyle.SQUARE))
                },
                label = { Text(stringResource(R.string.end_style_square)) }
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
        var hexText by remember { mutableStateOf(config.endColorHex) }
        var hexError by remember { mutableStateOf(false) }
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            androidx.compose.material3.OutlinedTextField(
                value = hexText,
                onValueChange = { v ->
                    hexText = v; hexError = false
                    if (CallScreenPrefs.parseColorHexOrNull(v) != null) {
                        update(config.copy(endColorHex = v.trim()))
                    }
                },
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
    Settings.THEME_CUSTOM -> stringResource(R.string.s18_theme_custom_name)
    else -> stringResource(R.string.theme_dark)
}

@Composable
private fun tabLabel(key: String): String = when (key) {
    "contacts" -> stringResource(R.string.tab_contacts)
    "messages" -> stringResource(R.string.tab_messages)
    "recent" -> stringResource(R.string.tab_recent)
    "notes" -> stringResource(R.string.tab_notes)
    "groups" -> stringResource(R.string.b8_groups)
    "messages_groups" -> stringResource(R.string.b8_messages_groups)
    else -> stringResource(R.string.tab_phone)
}

@Composable
private fun fontStyleLabel(style: String): String = stringResource(
    when (style) {
        Settings.FONT_SANS -> R.string.b8_font_sans
        Settings.FONT_SERIF -> R.string.b8_font_serif
        Settings.FONT_MONO -> R.string.b8_font_mono
        Settings.FONT_CURSIVE -> R.string.b8_font_cursive
        else -> R.string.b8_font_default
    }
)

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
            label = { Text(stringResource(R.string.app_theme)) }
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

// ============================================================================
// 1.8 managers. Each is a sub-screen inside Settings (see ManagerScreen).
// INTEGRATION NOTES for parent (surfaces outside this slice):
//  - Icons: MainActivity bottom bar -> lephonoTabIcon(tab.key,
//    settings.iconStyle, settings.tabIcons[tab.key]) (ui/Theme.kt).
//  - Custom theme: MainActivity -> LephonoTheme(settings, themeFor(tab)).
//  - SIM defaults/labels/colours: Dialer/SmsSender/Lines badges should read
//    settings.defaultSimSubId / defaultSmsSimSubId / simLabel() / simColor().
//  - Feature gates: surfaces check settings.featureEnabled(key);
//    toggles here only store the flags.
//  - App lock / hide contacts: gate tabs+vault with AppLock.shouldLock +
//    AppLockGateScreen, AppLock.lockAll() on background.
//  - Diagnostics crash log: Diagnostics.installCrashHandler(context) early.
// ============================================================================

private val MANAGERS: List<Pair<String, Int>> = listOf(
    "permissions" to R.string.s18_perm_title,
    "defaults" to R.string.s18_defaults_title,
    "sim" to R.string.s18_sim_title,
    "ussd" to R.string.b6_ussd_settings_title,
    "notifications" to R.string.s18_notif_title,
    "storage" to R.string.s18_storage_title,
    "memory" to R.string.b7_memory_title,
    "theme" to R.string.s18_theme_title,
    "theme-manual" to R.string.i30_manual_theme,
    "theme-gallery" to R.string.i28f_gallery_title,
    "theme-automation" to R.string.i30_auto_title,
    "theme-icons" to R.string.i28f_icon_title,
    "backup-complete" to R.string.i30_backup_complete,
    "backup-themes" to R.string.bk6_section_themes,
    "backup-app" to R.string.settings_app,
    "backup-phone" to R.string.settings_phone,
    "backup-contacts" to R.string.settings_contacts,
    "backup-messages" to R.string.settings_messages,
    "backup-notes" to R.string.tab_notes,
    "icons" to R.string.s18_icons_title,
    "backup" to R.string.s18_backup_title,
    "speeddial" to R.string.speed_dial,
    "dialpadtoolbar" to R.string.ft12_dialpad_toolbar_title,
    "diagnostics" to R.string.s18_diag_title,
    "features" to R.string.s18_features_title,
    "applock" to R.string.s18_lock_title,
    "tags" to R.string.c19_tags,
    "tree" to R.string.tb_settings_tree,
    "groupvisibility" to R.string.l19_hide_groups,
    "importexport" to R.string.b3_import_export,
    "appgeneral" to R.string.settings_app_general,
    "contactsgeneral" to R.string.settings_contacts_general,
    "reminders" to R.string.l19_reminders,
    "phonegeneral" to R.string.settings_phone_general,
    "smsrole" to R.string.sms_role,
    "gestures" to R.string.gestures_title,
    "recording" to R.string.recording_title,
    "postcall" to R.string.post_call_bar_setting,
    "callscreen" to R.string.call_screen,
    "screening" to R.string.screening_title,
    "messagesgeneral" to R.string.settings_messages,
    "msgnotif" to R.string.mm_set_notifications,
    "msgsound" to R.string.mm_set_sound,
    "msgpreview" to R.string.mm_set_preview,
    "msgvibration" to R.string.mm_set_vibration,
    "msgbubble" to R.string.mm_set_bubble_style,
    "msgtextsize" to R.string.mm_set_text_size,
    "msgcolors" to R.string.mm_set_bubble_colors,
    "msgdefaultsim" to R.string.mm_set_default_sim,
    "msgdraft" to R.string.mm_set_draft,
    "msgsmart" to R.string.mm_set_smart,
    "msgcopy" to R.string.mm_set_copy_selection,
    "msgprivacy" to R.string.mm_set_privacy,
    "msgblocked" to R.string.mm_set_blocked_senders,
    "messagegroups" to R.string.settings_messages_groups,
    "blockedsettings" to R.string.blocked_list,
    "recentgeneral" to R.string.settings_recent_general,
    "notesgeneral" to R.string.settings_notes_general,
    "permaudit" to R.string.i28a_permaudit_title,
    "selfcheck" to R.string.i28a_selfcheck_title,
    "about" to R.string.about
)

@Composable
private fun ManagerScreen(
    manager: String,
    model: AppModel,
    settings: Settings,
    set: ((Settings) -> Settings) -> Unit,
    onRequestRole: () -> Unit,
    onRequestSmsRole: () -> Unit,
    onRequestScreeningRole: () -> Unit,
    onOpenBlocked: () -> Unit = {},
    onOpenManager: (String) -> Unit = {},
    scrollState: ScrollState = rememberScrollState(),
    onBack: () -> Unit
) {
    val titleRes = MANAGERS.firstOrNull { it.first == manager }?.second
        ?: if (manager.startsWith("theme:")) R.string.s18_theme_title
        else R.string.s18_managers
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(lephonoActionIcon("back"), contentDescription = stringResource(R.string.back))
            }
            Text(stringResource(titleRes), style = MaterialTheme.typography.titleMedium)
        }
        when (manager) {
            "permissions" -> PermissionManager()
            "defaults" -> DefaultsManager(onRequestRole, onRequestSmsRole, onRequestScreeningRole)
            "sim" -> SimManager(settings, set)
            "ussd" -> UssdManager()
            "notifications" -> NotificationManagerSection()
            "storage" -> StorageManager()
            "memory" -> MemoryManagerScreen(settings, set)
            "theme" -> ThemeHub(settings, onOpenManager)
            "theme-manual" -> ManualThemeManager(settings, set)
            "theme-gallery" -> ThemeGalleryManager(settings, set)
            "theme-automation" -> AutoThemeSection(settings, set) { ed, edSet ->
                ManualThemeEditor(ed, edSet, full = false)
            }
            "theme-icons" -> AppIconSection()
            "icons" -> IconManager(settings, set)
            "backup" -> BackupManager(model, settings, null, onOpenManager)
            "backup-complete" ->
                BackupManager(model, settings, "complete", onOpenManager)
            "backup-themes" ->
                BackupManager(model, settings, "themes", onOpenManager)
            "backup-app" ->
                BackupManager(model, settings, "app", onOpenManager)
            "backup-phone" ->
                BackupManager(model, settings, "phone", onOpenManager)
            "backup-contacts" ->
                BackupManager(model, settings, "contacts", onOpenManager)
            "backup-messages" ->
                BackupManager(model, settings, "messages", onOpenManager)
            "backup-notes" ->
                BackupManager(model, settings, "notes", onOpenManager)
            "speeddial" -> SpeedDialManager(model, settings, set)
            "dialpadtoolbar" -> DialpadToolbarManager(settings, set)
            "diagnostics" -> DiagnosticsManager()
            "features" -> FeatureTogglesManager(settings, set)
            "applock" -> AppLockManager(settings, set)
            "tags" -> TagsManager()
            "tree" -> TreeSettingsManager()
            "groupvisibility" -> GroupVisibilityManager(model)
            "importexport" -> ImportExportManager(model)
            "appgeneral" -> AppGeneralManager(settings, set)
            "contactsgeneral" -> ContactsGeneralManager(settings, set)
            "reminders" -> RemindersManager(model)
            "phonegeneral" -> PhoneGeneralManager(model, settings, set, onRequestRole)
            "smsrole" -> SmsRoleManager(model, onRequestSmsRole)
            "gestures" -> GesturesManager(settings, set)
            "recording" -> RecordingManager(settings, set)
            "postcall" -> PostCallManager(settings, set)
            "callscreen" -> CallScreenSection(onOpenBlocked = onOpenBlocked)
            "screening" -> ScreeningManager(onRequestScreeningRole)
            "messagesgeneral" -> MessagesGeneralManager()
            "msgnotif" -> MessagesNotificationsManager()
            "msgsound" -> MessagesSoundManager()
            "msgpreview" -> MessagesPreviewManager()
            "msgvibration" -> MessagesVibrationManager()
            "msgbubble" -> MessagesBubbleStyleManager()
            "msgtextsize" -> MessagesTextSizeManager()
            "msgcolors" -> MessagesBubbleColorsManager()
            "msgdefaultsim" -> MessagesDefaultSimManager(settings, set)
            "msgdraft" -> MessagesDraftManager()
            "msgsmart" -> MessagesSmartManager()
            "msgcopy" -> MessagesCopySelectionManager()
            "msgprivacy" -> MessagesPrivacyManager()
            "msgblocked" -> BlockedSettingsManager(model, onOpenBlocked)
            "messagegroups" -> MessageGroupsSettingsManager()
            "blockedsettings" -> BlockedSettingsManager(model, onOpenBlocked)
            "recentgeneral" -> RecentGeneralManager(model, settings, set)
            "notesgeneral" -> NotesGeneralManager(onOpenManager)
            "permaudit" -> PermissionAuditManager()
            "selfcheck" -> SelfCheckManager(
                onHidden = onBack,
                onOpenPermissionAudit = { onOpenManager("permaudit") }
            )
            "about" -> AboutManager()
            else -> if (manager.startsWith("theme:")) {
                ThemeManager(
                    settings, set,
                    scopedSection = manager.removePrefix("theme:")
                )
            }
        }
        Spacer(Modifier.size(30.dp))
    }
}

@Composable
private fun ManagerTitle(titleRes: Int) {
    Text(
        stringResource(titleRes),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary
    )
    Spacer(Modifier.size(6.dp))
}

@Composable
private fun ManagerBody(bodyRes: Int) {
    Text(
        stringResource(bodyRes),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    Spacer(Modifier.size(8.dp))
}

@Composable
private fun ToggleRow(
    titleRes: Int,
    checked: Boolean,
    subtitleRes: Int? = null,
    onChange: (Boolean) -> Unit
) {
    SettingsRow(
        title = stringResource(titleRes),
        subtitle = subtitleRes?.let { stringResource(it) },
        trailing = { Switch(checked = checked, onCheckedChange = onChange) }
    )
}

@Composable
private fun AccentSwatch(color: Color, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(color)
            .border(
                width = if (selected) 3.dp else 1.dp,
                color = if (selected) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.outlineVariant,
                shape = CircleShape
            )
            .clickable { onClick() }
    )
}


/**
 * Show or hide groups (1.9.17): dedicated sub-screen inside Settings.
 * The Contacts settings group holds only a tappable row (title + shown/
 * hidden summary + chevron); the full per-group switches and multi-select
 * controls live here, so the long group list never expands inline in
 * Settings. Back returns to Settings (ManagerScreen / BackHandler).
 */
@Composable
private fun GroupVisibilityManager(model: AppModel) {
    val context = LocalContext.current
    var hiddenGroupsTick by remember { mutableStateOf(0) }
    var selectedGroupKeysCsv by rememberSaveable { mutableStateOf("") }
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
}
    SectionCard {
        Text(
            stringResource(R.string.l19_hide_groups),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary
        )
        Text(
            stringResource(R.string.l19_hide_groups_body),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        val allGroups = model.myGroups.collectAsState().value +
            model.systemGroups.collectAsState().value
        val hiddenKeys = remember(hiddenGroupsTick) {
            GroupPrefs.hiddenKeys(context)
        }
        val selectedGroupKeys = selectedGroupKeysCsv
            .split(",").filter { it.isNotEmpty() }.toSet()
            .intersect(allGroups.map { it.hideKey }.toSet())
        if (allGroups.isEmpty()) {
            Spacer(Modifier.size(6.dp))
            Text(
                stringResource(R.string.l19_no_groups),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            Spacer(Modifier.size(6.dp))
            Text(
                stringResource(
                    R.string.b3_groups_visibility_summary,
                    GroupVisibility.shownCount(
                        allGroups.map { it.hideKey }, hiddenKeys
                    ),
                    GroupVisibility.hiddenCount(
                        allGroups.map { it.hideKey }, hiddenKeys
                    )
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TextButton(onClick = {
                    selectedGroupKeysCsv =
                        allGroups.joinToString(",") { it.hideKey }
                }) { Text(stringResource(R.string.b3_select_all)) }
                TextButton(
                    enabled = selectedGroupKeys.isNotEmpty(),
                    onClick = { selectedGroupKeysCsv = "" }
                ) { Text(stringResource(R.string.b3_clear_selection)) }
                if (selectedGroupKeys.isNotEmpty()) {
                    Text(
                        stringResource(
                            R.string.b3_selected_count,
                            selectedGroupKeys.size
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    enabled = GroupVisibility.selectedShown(
                        selectedGroupKeys, hiddenKeys
                    ) > 0,
                    onClick = {
                        GroupPrefs.setHiddenKeys(
                            context, selectedGroupKeys, true
                        )
                        hiddenGroupsTick++
                    }
                ) { Text(stringResource(R.string.b3_hide_selected)) }
                Button(
                    enabled = GroupVisibility.selectedHidden(
                        selectedGroupKeys, hiddenKeys
                    ) > 0,
                    onClick = {
                        GroupPrefs.setHiddenKeys(
                            context, selectedGroupKeys, false
                        )
                        hiddenGroupsTick++
                    }
                ) { Text(stringResource(R.string.b3_show_selected)) }
            }
        }
        allGroups.forEach { group ->
            val shown = group.hideKey !in hiddenKeys
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Checkbox(
                    checked = group.hideKey in selectedGroupKeys,
                    onCheckedChange = {
                        selectedGroupKeysCsv = GroupVisibility
                            .toggleSelection(selectedGroupKeys, group.hideKey)
                            .joinToString(",")
                    }
                )
                Column(Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            group.title + " (" + group.count + ")",
                            style = MaterialTheme.typography.bodyLarge
                        )
                        GroupSourceBadge(group)
                    }
                    Text(
                        groupSavedWhere(group),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        stringResource(
                            if (shown) R.string.b3_group_shown
                            else R.string.b3_group_hidden
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (shown) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.error
                        }
                    )
                }
                Switch(
                    checked = shown,
                    onCheckedChange = { show ->
                        GroupPrefs.setHidden(context, group, !show)
                        hiddenGroupsTick++
                    }
                )
            }
        }
    }
}

/**
 * Import/Export (1.9.17): dedicated sub-screen inside Settings.
 * The Contacts settings group holds only a tappable row; the VCF export/
 * import actions (system file picker; local files only — item 1.3
 * removed Google Drive completely), the explanatory notes,
 * status and the duplicate-confirmation dialog all live here. Import
 * parses first and asks before writing; nothing is overwritten.
 * Back returns to Settings (ManagerScreen / BackHandler).
 */
@Composable
private fun ImportExportManager(model: AppModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<String?>(null) }

    // Batch 3 (spec §5): picking a file never writes anything. The file is
    // parsed first; invalid/unsupported files fail with a clear message,
    // valid ones wait in [pendingImport] for the confirmation dialog where
    // the user chooses how duplicates are handled.
    var pendingImport by remember { mutableStateOf<List<VCard.Parsed>?>(null) }
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                try {
                    val parsed = withContext(Dispatchers.IO) {
                        val text = context.contentResolver.openInputStream(uri)
                        ?.bufferedReader()?.use { it.readText() } ?: ""
                        VCard.parse(text)
                    }
                    if (parsed.isEmpty()) {
                        status = context.getString(R.string.b3_import_invalid)
                        pendingImport = null
                    } else {
                        status = null
                        pendingImport = parsed
                    }
                } catch (t: Throwable) {
                    status = context.getString(R.string.b3_import_invalid)
                    pendingImport = null
                }
            }
        }
    }

    // 1.9 Settings > Contacts data: export every contact to one .vcf.
    // (The import entry in the Backup card and in Contacts stays as it was.)
    val vcfExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/x-vcard")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                try {
                    val count = withContext(Dispatchers.IO) {
                        val (text, total) = model.exportAllContactsText()
                        if (total > 0) {
                            context.contentResolver.openOutputStream(uri)?.use { out ->
                                out.write(text.toByteArray(Charsets.UTF_8))
                            } ?: throw IllegalStateException("no output stream")
                        }
                        total
                    }
                    status = if (count > 0) {
                        context.getString(R.string.l19_export_vcf_done, count)
                    } else {
                        context.getString(R.string.l19_export_vcf_none)
                    }
                } catch (t: Throwable) {
                    status = context.getString(R.string.backup_failed)
                }
            }
        }
    }
    // Batch 3 (spec §5): Import/Export is the last area in Contacts
    // settings. VCF/vCard via the system file picker (local files
    // only). Import parses first and asks before writing.
    com.lephono.bisto.ui.ContactTransferSection(model)
    Spacer(Modifier.size(12.dp))
    SectionCard {
        Text(
            stringResource(R.string.b3_import_export),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary
        )
        Text(
            stringResource(R.string.b3_import_export_body),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.size(8.dp))
        Button(onClick = { vcfExportLauncher.launch("lephono-contacts.vcf") }) {
            Text(stringResource(R.string.b3_export_contacts))
        }
        Spacer(Modifier.size(6.dp))
        Button(onClick = {
                importLauncher.launch(
                    com.lephono.bisto.core.ContactTransfer.VCF_MIMES
                )
            }) {
            Text(stringResource(R.string.b3_import_contacts))
        }
        Spacer(Modifier.size(6.dp))
        CsvImportExportActions(
            model = model,
            exportContacts = model.contacts.collectAsState().value,
            compact = false,
            onStatus = { status = it }
        )
        Spacer(Modifier.size(6.dp))
        Text(
            stringResource(R.string.b3_import_duplicates_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (status != null) {
            Spacer(Modifier.size(8.dp))
            Text(
                text = status ?: "",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
    // Batch 3 import confirmation: nothing is written until the user picks
    // how duplicates are handled. Skip is the safe choice; merge only adds
    // missing fields; nothing is overwritten or deleted in any mode.
    val pending = pendingImport
    if (pending != null) {
        val duplicateCount = model.duplicateCount(pending)
        AlertDialog(
            onDismissRequest = { pendingImport = null },
            title = { Text(stringResource(R.string.c18_import_title)) },
            text = {
                Column {
                    Text(
                        stringResource(
                            R.string.c18_import_body, pending.size, duplicateCount
                        )
                    )
                    Spacer(Modifier.size(8.dp))
                    Text(
                        stringResource(R.string.b3_import_duplicates_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.size(8.dp))
                    pending.take(8).forEach { card ->
                        Text(
                            card.name +
                            (card.numbers.firstOrNull()?.let { " \u00b7 $it" } ?: ""),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            },
            confirmButton = {
                Column {
                    listOf(
                        "skip" to R.string.c18_skip_duplicates,
                        "merge" to R.string.c18_merge_duplicates,
                        "new" to R.string.c18_import_all_new
                    ).forEach { (mode, labelRes) ->
                        TextButton(onClick = {
                                pendingImport = null
                                scope.launch {
                                    try {
                                        val (added, merged, skipped) =
                                        withContext(Dispatchers.IO) {
                                            model.importParsed(pending, mode)
                                        }
                                        status = context.getString(
                                            R.string.c18_import_done,
                                            added, merged, skipped
                                        )
                                    } catch (t: Throwable) {
                                        status = context.getString(
                                            R.string.b3_import_invalid
                                        )
                                    }
                                }
                            }) { Text(stringResource(labelRes)) }
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingImport = null }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }}

@Composable
private fun AppGeneralManager(settings: Settings, set: ((Settings) -> Settings) -> Unit) {
    val context = LocalContext.current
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
}

@Composable
private fun ContactsGeneralManager(settings: Settings, set: ((Settings) -> Settings) -> Unit) {
    val context = LocalContext.current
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

@Composable
private fun RemindersManager(model: AppModel) {
    val context = LocalContext.current
    var showReminders by remember { mutableStateOf(false) }
    var addingReminder by remember { mutableStateOf(false) }
    var reminderStatus by remember { mutableStateOf<String?>(null) }
SectionCard {
    Text(
        stringResource(R.string.l19_reminders),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary
    )
    Text(
        stringResource(R.string.l19_reminders_body),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    Spacer(Modifier.size(8.dp))
    Button(onClick = { showReminders = true }) {
        Text(stringResource(R.string.c18_add_reminder))
    }
    Spacer(Modifier.size(8.dp))
    Button(onClick = { showReminders = true }) {
        Text(stringResource(R.string.l19_reminders))
    }
    if (reminderStatus != null) {
        Spacer(Modifier.size(8.dp))
        Text(
            reminderStatus ?: "",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary
        )
    }
}
if (addingReminder) {
    ReminderPickerDialog(
        title = stringResource(R.string.c18_add_reminder),
        initialTitle = "",
        quickMinutes = listOf(5, 15, 30, 60, 120),
        onDismiss = { addingReminder = false },
        onConfirm = { title, triggerAt ->
            val name = title.ifBlank {
                context.getString(R.string.l19_reminders)
            }
            val code = ("settings-reminder" + triggerAt + name).hashCode()
            val ok = com.lephono.bisto.data.CallReminders.schedule(
                context, "", name, name, triggerAt, code
            )
            if (ok) {
                com.lephono.bisto.data.RecentActivityLog.recordReminder(
                    context, "", name, triggerAt,
                    requestCode = code, body = name
                )
            }
            reminderStatus = context.getString(
                if (ok) R.string.reminder_set else R.string.reminder_failed
            )
            addingReminder = false
        }
    )
}
if (showReminders) {
    val contactsNow = model.contacts.collectAsState().value
    RemindersListDialog(
        nameForLookup = { key ->
            contactsNow.firstOrNull { it.lookupKey == key }?.name
        },
        onDismiss = { showReminders = false }
    )
}
}

@Composable
private fun PhoneGeneralManager(model: AppModel, settings: Settings, set: ((Settings) -> Settings) -> Unit, onRequestRole: () -> Unit) {
    val context = LocalContext.current
    val roleHeld = model.roleHeld.collectAsState().value
    val roleAvailable = model.roleAvailable.collectAsState().value
    var showDiag by remember { mutableStateOf(false) }
    // Live check on open/resume (item 8); never auto-requests the role.
    val resumeTick = rememberResumeTick()
    androidx.compose.runtime.LaunchedEffect(resumeTick) { model.refreshRole() }
SectionCard {
    Text(
        stringResource(R.string.settings_phone),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary
    )
    // Default-role setting: visible only while the role is NOT held
    // (item 8). Once Lephono is the phone app this whole block is gone.
    if (!roleHeld) {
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
    // 1.9.28 phone sections: call forwarding, ringtone/vibration per
    // group and SIM, call-duration guard, caller reputation.
    val phoneLines = model.lines.collectAsState().value
    val phoneGroups = model.myGroups.collectAsState().value +
        model.systemGroups.collectAsState().value
    CallForwardingSection(phoneLines)
    RingtoneVibrationSection(phoneGroups, phoneLines)
    CallDurationGuardSection()
    ReputationInfoSection()
}

@Composable
private fun SmsRoleManager(model: AppModel, onRequestSmsRole: () -> Unit) {
    val context = LocalContext.current
    val smsHeld = model.smsRoleHeld.collectAsState().value
    val smsAvailable = model.smsRoleAvailable.collectAsState().value
    val resumeTick = rememberResumeTick()
    androidx.compose.runtime.LaunchedEffect(resumeTick) { model.refreshRole() }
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

@Composable
private fun GesturesManager(settings: Settings, set: ((Settings) -> Settings) -> Unit) {
    val context = LocalContext.current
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
}

@Composable
private fun RecordingManager(settings: Settings, set: ((Settings) -> Settings) -> Unit) {
    val context = LocalContext.current
    val resumeTick = rememberResumeTick()
    val micGranted = remember(resumeTick) {
        androidx.core.content.ContextCompat.checkSelfPermission(
            context, Manifest.permission.RECORD_AUDIO
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
    }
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
        Spacer(Modifier.size(10.dp))
        // Honest status (Batch C item 9): mic-side only, no fake
        // full-call recording, and no stock-dialer delegation button —
        // Android exposes no public API for it, so it is stated, not
        // simulated.
        Text(
            stringResource(R.string.recording_mic_only_status),
            style = MaterialTheme.typography.bodyMedium
        )
        Spacer(Modifier.size(6.dp))
        Text(
            stringResource(R.string.recording_stock_unavailable),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.size(6.dp))
        Text(
            stringResource(
                if (micGranted) R.string.recording_permission_granted
                else R.string.recording_permission_missing
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.size(6.dp))
        Text(
            stringResource(R.string.recording_legal),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error
        )
        Spacer(Modifier.size(6.dp))
        SettingsRow(
            title = stringResource(R.string.recording_enable),
            trailing = {
                Switch(
                    checked = settings.featureEnabled(
                        Settings.FEATURE_CALL_RECORDING
                    ),
                    onCheckedChange = { v ->
                        set {
                            it.copy(
                                featureToggles = it.featureToggles +
                                    (Settings.FEATURE_CALL_RECORDING to v)
                            )
                        }
                    }
                )
            }
        )
    }
}

@Composable
private fun PostCallManager(settings: Settings, set: ((Settings) -> Settings) -> Unit) {
    val context = LocalContext.current
SectionCard {
    Text(
        stringResource(R.string.post_call_bar_setting),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary
    )
    SettingsRow(
        title = stringResource(R.string.post_call_bar_setting),
        trailing = {
            Switch(
                checked = settings.postCallBar,
                onCheckedChange = { v -> set { it.copy(postCallBar = v) } }
            )
        }
    )
    if (settings.postCallBar) {
        Text(
            stringResource(R.string.post_call_dismiss),
            style = MaterialTheme.typography.bodyMedium
        )
        Spacer(Modifier.size(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(5, 12, 20, 30, 0).forEach { seconds ->
                FilterChip(
                    selected = settings.postCallDismissSec == seconds,
                    onClick = { set { it.copy(postCallDismissSec = seconds) } },
                    label = {
                        Text(
                            if (seconds == 0) {
                                stringResource(R.string.post_call_never)
                            } else {
                                seconds.toString() + "s"
                            }
                        )
                    }
                )
            }
        }
        SettingsRow(
            title = stringResource(R.string.skip_short_calls),
            trailing = {
                Switch(
                    checked = settings.postCallSkipShort,
                    onCheckedChange = { v -> set { it.copy(postCallSkipShort = v) } }
                )
            }
        )
        SettingsRow(
            title = stringResource(R.string.skip_blocked_calls),
            trailing = {
                Switch(
                    checked = settings.postCallSkipBlocked,
                    onCheckedChange = { v -> set { it.copy(postCallSkipBlocked = v) } }
                )
            }
        )
    }
    SettingsRow(
        title = stringResource(R.string.reconnect_prompt_setting),
        trailing = {
            Switch(
                checked = settings.reconnectPrompt,
                onCheckedChange = { v -> set { it.copy(reconnectPrompt = v) } }
            )
        }
    )
    if (settings.reconnectPrompt) {
        Text(
            stringResource(R.string.reconnect_countdown),
            style = MaterialTheme.typography.bodyMedium
        )
        Spacer(Modifier.size(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(5, 10, 15, 30, 0).forEach { seconds ->
                FilterChip(
                    selected = settings.reconnectCountdownSec == seconds,
                    onClick = { set { it.copy(reconnectCountdownSec = seconds) } },
                    label = {
                        Text(
                            if (seconds == 0) {
                                stringResource(
                                    R.string.reconnect_manual_only
                                )
                            } else {
                                seconds.toString() + "s"
                            }
                        )
                    }
                )
            }
        }
    }
}
}

@Composable
private fun ScreeningManager(onRequestScreeningRole: () -> Unit) {
    val context = LocalContext.current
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

@Composable
private fun MessagesGeneralManager() {
    val context = LocalContext.current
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

@Composable
private fun MessageGroupsSettingsManager() {
    val context = LocalContext.current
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
    Spacer(Modifier.size(6.dp))
    Text(
        stringResource(R.string.mm_set_group_body),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    Spacer(Modifier.size(6.dp))
    Text(
        stringResource(R.string.mm_mms_not_supported),
        style = MaterialTheme.typography.bodyMedium
    )
    Text(
        stringResource(R.string.mm_mms_not_supported_body),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    // Batch 3: message groups live in their own store, managed
    // in Messages; listed here read-only so the separation from
    // Contact Groups is visible in Settings too.
    val messageGroupsNow = MessageGroups.all(context)
    Spacer(Modifier.size(6.dp))
    if (messageGroupsNow.isEmpty()) {
        Text(
            stringResource(R.string.b3_no_message_groups),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    } else {
        messageGroupsNow.forEach { mg ->
            Text(
                mg.title + " (" + mg.addresses.size + ")",
                style = MaterialTheme.typography.bodyMedium
            )
        }
    }
}
}

// ---- Settings > Messages managers (1.9.20) ---------------------------------
// Each row in the Messages category opens one of these screens. Preferences
// live in MessageMetaStore (or ConversationMeta / Settings where they
// already did); anything Android controls (channel sound/vibration,
// permission) is labelled as system-controlled with a way into system
// settings instead of a fake in-app toggle.

private fun openMessageChannelSettings(context: Context) {
    SmsBubbles.ensureChannel(context)
    openIntent(
        context,
        Intent(AndroidSettings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
            .putExtra(AndroidSettings.EXTRA_APP_PACKAGE, context.packageName)
            .putExtra(AndroidSettings.EXTRA_CHANNEL_ID, SmsBubbles.CHANNEL_ID)
    )
}

@Composable
private fun MsgToggle(
    titleRes: Int,
    bodyRes: Int?,
    checked: Boolean,
    onChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onChange(!checked) }
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                stringResource(titleRes),
                style = MaterialTheme.typography.bodyLarge
            )
            if (bodyRes != null) {
                Text(
                    stringResource(bodyRes),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun MsgRadio(
    titleRes: Int,
    bodyRes: Int?,
    selected: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Column(Modifier.weight(1f)) {
            Text(
                stringResource(titleRes),
                style = MaterialTheme.typography.bodyLarge
            )
            if (bodyRes != null) {
                Text(
                    stringResource(bodyRes),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun MsgColourSwatches(selected: Int, onPick: (Int) -> Unit) {
    Row(
        modifier = Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .border(
                    width = if (selected == 0) 3.dp else 1.dp,
                    color = if (selected == 0) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.outline
                    },
                    shape = CircleShape
                )
                .clickable { onPick(0) },
            contentAlignment = Alignment.Center
        ) {
            Text(
                stringResource(R.string.m18_colour_default).take(1),
                style = MaterialTheme.typography.labelSmall
            )
        }
        for (colour in ConversationMeta.PALETTE) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(Color(colour))
                    .border(
                        width = if (selected == colour) 3.dp else 0.dp,
                        color = MaterialTheme.colorScheme.onSurface,
                        shape = CircleShape
                    )
                    .clickable { onPick(colour) }
            )
        }
    }
}

@Composable
private fun MessagesNotificationsManager() {
    val context = LocalContext.current
    var tick by remember { mutableStateOf(0) }
    var delivery by remember(tick) {
        mutableStateOf(MessageMetaStore.deliveryReports(context))
    }
    SectionCard {
        ManagerTitle(R.string.mm_set_notifications)
        ManagerBody(R.string.mm_set_notifications_body)
        NotificationModePicker(tick) { tick++ }
        Spacer(Modifier.size(10.dp))
        MsgToggle(
            R.string.mm_set_delivery_reports,
            R.string.mm_set_delivery_reports_body,
            delivery
        ) {
            delivery = it
            MessageMetaStore.setDeliveryReports(context, it)
        }
        Spacer(Modifier.size(8.dp))
        Button(onClick = {
            openIntent(
                context,
                Intent(AndroidSettings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(
                        AndroidSettings.EXTRA_APP_PACKAGE, context.packageName
                    )
            )
        }) { Text(stringResource(R.string.s18_notif_open_settings)) }
        Spacer(Modifier.size(6.dp))
        TextButton(onClick = { openMessageChannelSettings(context) }) {
            Text(stringResource(R.string.mm_set_open_channel))
        }
    }
}

@Composable
private fun MessagesSoundManager() {
    val context = LocalContext.current
    var sound by remember {
        mutableStateOf(MessageMetaStore.notificationSound(context))
    }
    SectionCard {
        ManagerTitle(R.string.mm_set_sound)
        MsgToggle(
            R.string.mm_set_sound_toggle, R.string.mm_set_sound_body, sound
        ) {
            sound = it
            MessageMetaStore.setNotificationSound(context, it)
        }
        Spacer(Modifier.size(8.dp))
        Button(onClick = { openMessageChannelSettings(context) }) {
            Text(stringResource(R.string.mm_set_open_channel))
        }
    }
}

@Composable
private fun MessagesPreviewManager() {
    val context = LocalContext.current
    var preview by remember {
        mutableStateOf(MessageMetaStore.showNotificationPreview(context))
    }
    SectionCard {
        ManagerTitle(R.string.mm_set_preview)
        MsgToggle(
            R.string.mm_set_preview_toggle, R.string.mm_set_preview_body,
            preview
        ) {
            preview = it
            MessageMetaStore.setShowNotificationPreview(context, it)
        }
    }
}

@Composable
private fun MessagesVibrationManager() {
    val context = LocalContext.current
    SectionCard {
        ManagerTitle(R.string.mm_set_vibration)
        ManagerBody(R.string.mm_set_vibration_body)
        Button(onClick = { openMessageChannelSettings(context) }) {
            Text(stringResource(R.string.mm_set_open_channel))
        }
    }
}

@Composable
private fun MessagesBubbleStyleManager() {
    val context = LocalContext.current
    var shape by remember { mutableStateOf(ConversationMeta.bubbleShape(context)) }
    var bubbles by remember {
        mutableStateOf(
            Prefs(context).notificationMode() == NotificationMode.BUBBLES
        )
    }
    val shapes = listOf(
        ConversationMeta.BubbleShape.ROUNDED to R.string.m18_bubble_shape_rounded,
        ConversationMeta.BubbleShape.SQUARE to R.string.m18_bubble_shape_square,
        ConversationMeta.BubbleShape.PILL to R.string.m18_bubble_shape_pill,
        ConversationMeta.BubbleShape.TAIL to R.string.m18_bubble_shape_tail
    )
    SectionCard {
        ManagerTitle(R.string.mm_set_bubble_style)
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            for ((value, label) in shapes) {
                FilterChip(
                    selected = shape == value,
                    onClick = {
                        shape = value
                        ConversationMeta.setBubbleShape(context, value)
                    },
                    label = { Text(stringResource(label)) }
                )
            }
        }
        Spacer(Modifier.size(12.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Box(
                Modifier
                    .background(
                        MaterialTheme.colorScheme.primary,
                        RoundedCornerShape(
                            when (shape) {
                                ConversationMeta.BubbleShape.SQUARE -> 4.dp
                                ConversationMeta.BubbleShape.PILL -> 24.dp
                                else -> 16.dp
                            }
                        )
                    )
                    .padding(horizontal = 14.dp, vertical = 9.dp)
            ) {
                Text(
                    stringResource(R.string.m18_new_message_from),
                    color = MaterialTheme.colorScheme.onPrimary,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }
        Spacer(Modifier.size(10.dp))
        MsgToggle(
            R.string.m18_android_bubbles, R.string.m18_android_bubbles_body,
            bubbles
        ) {
            bubbles = it
            Prefs(context).setNotificationMode(
                if (it) NotificationMode.BUBBLES else NotificationMode.STANDARD
            )
        }
    }
}

@Composable
private fun MessagesTextSizeManager() {
    val context = LocalContext.current
    var percent by remember {
        mutableStateOf(MessageMetaStore.messageTextSizePercent(context))
    }
    SectionCard {
        ManagerTitle(R.string.mm_set_text_size)
        ManagerBody(R.string.mm_set_text_size_body)
        Text(
            stringResource(R.string.mm_set_text_size_value, percent),
            style = MaterialTheme.typography.bodyLarge
        )
        Slider(
            value = percent.toFloat(),
            onValueChange = {
                percent = it.toInt()
                MessageMetaStore.setMessageTextSizePercent(context, percent)
            },
            valueRange = 80f..140f,
            steps = 5
        )
        Spacer(Modifier.size(8.dp))
        Box(
            Modifier
                .background(
                    MaterialTheme.colorScheme.surfaceVariant,
                    RoundedCornerShape(16.dp)
                )
                .padding(horizontal = 14.dp, vertical = 9.dp)
        ) {
            Text(
                stringResource(R.string.m18_new_message_from),
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = MaterialTheme.typography.bodyMedium.fontSize *
                        (percent / 100f)
                )
            )
        }
    }
}

@Composable
private fun MessagesBubbleColorsManager() {
    val context = LocalContext.current
    var own by remember {
        mutableStateOf(ConversationMeta.defaultBubbleColor(context))
    }
    var incoming by remember {
        mutableStateOf(MessageMetaStore.incomingBubbleColor(context))
    }
    SectionCard {
        ManagerTitle(R.string.mm_set_bubble_colors)
        ManagerBody(R.string.mm_set_bubble_colors_body)
        Text(
            stringResource(R.string.mm_set_bubble_own_color),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.size(6.dp))
        MsgColourSwatches(own) {
            own = it
            ConversationMeta.setDefaultBubbleColor(context, it)
        }
        Spacer(Modifier.size(14.dp))
        Text(
            stringResource(R.string.mm_set_bubble_incoming_color),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.size(6.dp))
        MsgColourSwatches(incoming) {
            incoming = it
            MessageMetaStore.setIncomingBubbleColor(context, it)
        }
    }
}

@Composable
private fun MessagesDefaultSimManager(
    settings: Settings,
    set: ((Settings) -> Settings) -> Unit
) {
    val context = LocalContext.current
    val lines = remember {
        try {
            Lines.list(context)
        } catch (t: Throwable) {
            emptyList()
        }
    }
    SectionCard {
        ManagerTitle(R.string.mm_set_default_sim)
        ManagerBody(R.string.mm_set_default_sim_body)
        MsgRadio(
            R.string.mm_sim_auto, null,
            selected = settings.defaultSmsSimSubId < 0
        ) { set { it.copy(defaultSmsSimSubId = -1) } }
        if (lines.isEmpty()) {
            ManagerBody(R.string.mm_set_no_sims)
        }
        lines.forEach { line ->
            val badge = Lines.badgeFor(context, line)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        set { it.copy(defaultSmsSimSubId = line.subId) }
                    }
                    .padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RadioButton(
                    selected = settings.defaultSmsSimSubId == line.subId,
                    onClick = {
                        set { it.copy(defaultSmsSimSubId = line.subId) }
                    }
                )
                Column(Modifier.weight(1f)) {
                    Text(
                        badge.shortLabel +
                            if (badge.label.isNotBlank() &&
                                badge.label != badge.shortLabel
                            ) {
                                " · " + badge.label
                            } else {
                                ""
                            },
                        style = MaterialTheme.typography.bodyLarge
                    )
                    if (line.number.isNotBlank()) {
                        Text(
                            line.number,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MessagesDraftManager() {
    val context = LocalContext.current
    var save by remember { mutableStateOf(MessageMetaStore.saveDrafts(context)) }
    SectionCard {
        ManagerTitle(R.string.mm_set_draft)
        MsgToggle(
            R.string.mm_set_save_drafts, R.string.mm_set_save_drafts_body, save
        ) {
            save = it
            MessageMetaStore.setSaveDrafts(context, it)
        }
    }
}

private fun smartKindSettingsLabelRes(kind: SmartKind): Int = when (kind) {
    SmartKind.OTP -> R.string.mm_smart_otp
    SmartKind.PHONE -> R.string.mm_smart_phone
    SmartKind.URL -> R.string.mm_smart_url
    SmartKind.EMAIL -> R.string.mm_smart_email
    SmartKind.TRACKING -> R.string.mm_smart_tracking
    SmartKind.DATE_TIME -> R.string.mm_smart_datetime
    SmartKind.CURRENCY -> R.string.mm_smart_currency
    SmartKind.USSD -> R.string.mm_smart_ussd
    SmartKind.ADDRESS -> R.string.mm_smart_address
    SmartKind.TECH_CODE -> R.string.mm_smart_tech
}

@Composable
private fun MessagesSmartManager() {
    val context = LocalContext.current
    var tick by remember { mutableStateOf(0) }
    val master = remember(tick) { MessageMetaStore.smartRecognition(context) }
    val disabled = remember(tick) { MessageMetaStore.smartDisabledKinds(context) }
    SectionCard {
        ManagerTitle(R.string.mm_set_smart)
        MsgToggle(
            R.string.mm_set_smart_toggle, R.string.mm_set_smart_body, master
        ) {
            MessageMetaStore.setSmartRecognition(context, it)
            tick++
        }
        if (master) {
            // Phone numbers and USSD codes are always recognized in
            // bubbles (dial targets, like links); the toggles govern
            // the other kinds. Offering phone/USSD toggles here made
            // codes silently untappable when one was off.
            SmartKind.entries
                .filter { it !in SmartTextRecognizer.BUBBLE_ALWAYS_KINDS }
                .forEach { kind ->
                    MsgToggle(
                        smartKindSettingsLabelRes(kind), null,
                        checked = kind !in disabled
                    ) {
                        MessageMetaStore.setSmartKindEnabled(context, kind, it)
                        tick++
                    }
                }
        }
    }
}

@Composable
private fun MessagesCopySelectionManager() {
    val context = LocalContext.current
    var partial by remember {
        mutableStateOf(MessageMetaStore.partialSelection(context))
    }
    var sender by remember {
        mutableStateOf(MessageMetaStore.copyIncludesSender(context))
    }
    SectionCard {
        ManagerTitle(R.string.mm_set_copy_selection)
        MsgToggle(
            R.string.mm_set_partial_selection,
            R.string.mm_set_partial_selection_body,
            partial
        ) {
            partial = it
            MessageMetaStore.setPartialSelection(context, it)
        }
        MsgToggle(
            R.string.mm_set_copy_sender, R.string.mm_set_copy_sender_body,
            sender
        ) {
            sender = it
            MessageMetaStore.setCopyIncludesSender(context, it)
        }
    }
}

@Composable
private fun MessagesPrivacyManager() {
    val context = LocalContext.current
    var privacy by remember {
        mutableStateOf(MessageMetaStore.notificationPrivacy(context))
    }
    SectionCard {
        ManagerTitle(R.string.mm_set_privacy)
        MsgRadio(
            R.string.mm_set_privacy_full, R.string.mm_set_privacy_full_body,
            selected = privacy == NotificationPrivacy.FULL
        ) {
            privacy = NotificationPrivacy.FULL
            MessageMetaStore.setNotificationPrivacy(context, privacy)
        }
        MsgRadio(
            R.string.mm_set_privacy_sender,
            R.string.mm_set_privacy_sender_body,
            selected = privacy == NotificationPrivacy.SENDER_ONLY
        ) {
            privacy = NotificationPrivacy.SENDER_ONLY
            MessageMetaStore.setNotificationPrivacy(context, privacy)
        }
        MsgRadio(
            R.string.mm_set_privacy_hidden, R.string.mm_set_privacy_hidden_body,
            selected = privacy == NotificationPrivacy.HIDDEN
        ) {
            privacy = NotificationPrivacy.HIDDEN
            MessageMetaStore.setNotificationPrivacy(context, privacy)
        }
        Spacer(Modifier.size(8.dp))
        ManagerBody(R.string.mm_set_privacy_note)
    }
}

@Composable
private fun BlockedSettingsManager(model: AppModel, onOpenBlocked: () -> Unit) {
    val context = LocalContext.current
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
}

@Composable
private fun RecentGeneralManager(model: AppModel, settings: Settings, set: ((Settings) -> Settings) -> Unit) {
    val context = LocalContext.current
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
    // Clear History (item 13): call log only, confirmed, verified.
    // This entry point never requested WRITE_CALL_LOG before, so on a
    // phone where it was not already granted the delete was refused
    // every time; it now asks first, like Recent does.
    var confirmClear by remember { mutableStateOf(false) }
    var clearStatus by remember { mutableStateOf<String?>(null) }
    var clearing by remember { mutableStateOf(false) }
    val clearScope = rememberCoroutineScope()
    fun doClearHistory() {
        if (clearing) return
        clearing = true
        clearScope.launch {
            val result = withContext(Dispatchers.IO) {
                com.lephono.bisto.data.CallLogRepo(context)
                    .clearHistoryResult()
            }
            clearing = false
            confirmClear = false
            if (result.outcome ==
                com.lephono.bisto.core.CallHistoryClear.Outcome.SUCCESS
            ) {
                // Verified empty: clear the visible list at once,
                // then refresh from the provider.
                model.calls.value = emptyList()
            }
            model.refreshCalls()
            clearStatus = when (result.outcome) {
                com.lephono.bisto.core.CallHistoryClear.Outcome.SUCCESS ->
                    context.getString(
                        R.string.clear_call_history_done, result.deleted
                    )
                com.lephono.bisto.core.CallHistoryClear.Outcome.PARTIAL ->
                    context.getString(
                        R.string.ft13_clear_partial, result.remaining
                    )
                com.lephono.bisto.core.CallHistoryClear.Outcome.FAILED ->
                    context.getString(R.string.clear_call_history_failed)
            }
        }
    }
    val clearPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { doClearHistory() }
    Spacer(Modifier.size(8.dp))
    Button(
        onClick = { confirmClear = true },
        enabled = !clearing &&
            model.calls.collectAsState().value.isNotEmpty()
    ) {
        Text(stringResource(R.string.clear_call_history))
    }
    if (clearStatus != null) {
        Spacer(Modifier.size(6.dp))
        Text(
            clearStatus ?: "",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { if (!clearing) confirmClear = false },
            title = { Text(stringResource(R.string.clear_call_history)) },
            text = { Text(stringResource(R.string.clear_call_history_body)) },
            confirmButton = {
                TextButton(
                    enabled = !clearing,
                    onClick = {
                        val granted = androidx.core.content.ContextCompat
                            .checkSelfPermission(
                                context,
                                Manifest.permission.WRITE_CALL_LOG
                            ) == android.content.pm.PackageManager
                            .PERMISSION_GRANTED
                        if (granted) {
                            doClearHistory()
                        } else {
                            // Ask once, then attempt either way: a
                            // refusal lands in the honest failure
                            // status, never a silent success.
                            clearPermissionLauncher.launch(
                                Manifest.permission.WRITE_CALL_LOG
                            )
                        }
                    }
                ) {
                    Text(
                        stringResource(R.string.clear_call_history),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !clearing,
                    onClick = { confirmClear = false }
                ) { Text(stringResource(R.string.cancel)) }
            }
        )
    }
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

@Composable
private fun NotesGeneralManager(onOpenManager: (String) -> Unit) {
    val context = LocalContext.current
SectionCard {
    var notesTick by remember { mutableStateOf(0) }
    var confirmClearNotes by remember { mutableStateOf(false) }
    val notesNow = remember(notesTick) { NotesStore.all(context) }
    Text(
        stringResource(R.string.notes_count, notesNow.size),
        style = MaterialTheme.typography.bodyLarge
    )
    Text(
        stringResource(
            R.string.notes_pinned_count,
            notesNow.count { it.pinned }
        ),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    Spacer(Modifier.size(8.dp))
    OutlinedButton(onClick = { onOpenManager("memory") }) {
        Text(stringResource(R.string.b7_memory_title))
    }
    Spacer(Modifier.size(8.dp))
    Button(
        onClick = { confirmClearNotes = true },
        enabled = notesNow.isNotEmpty()
    ) {
        Text(stringResource(R.string.notes_clear_all))
    }
    if (confirmClearNotes) {
        AlertDialog(
            onDismissRequest = { confirmClearNotes = false },
            title = { Text(stringResource(R.string.notes_clear_all)) },
            text = { Text(stringResource(R.string.notes_clear_all_body)) },
            confirmButton = {
                TextButton(onClick = {
                    NotesStore.all(context).forEach { NotesStore.delete(context, it.id) }
                    confirmClearNotes = false
                    notesTick++
                }) { Text(stringResource(R.string.notes_clear_all)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmClearNotes = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }
}
}

@Composable
private fun AboutManager() {
    val context = LocalContext.current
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
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        // 1.9.28: three taps reveal the hidden self-check row.
        modifier = Modifier.clickable {
            val outcome = SelfCheckPrefs.onVersionTap(context)
            if (outcome.revealedNow) {
                android.widget.Toast.makeText(
                    context,
                    R.string.i28a_selfcheck_revealed,
                    android.widget.Toast.LENGTH_LONG
                ).show()
            }
        }
    )
}
}

// ---- Tree settings (Batch B) --------------------------------------------------
// Settings > Contacts > Tree: one tap row into the Relationship Manager
// (default + custom relation types with repeatable flags), which edits
// the same workspace the Tree Builder reads. Back from the Relationship
// Manager returns here, then to Contacts settings.

@Composable
private fun TreeSettingsManager() {
    var showRelationships by remember { mutableStateOf(false) }
    BackHandler(enabled = showRelationships) { showRelationships = false }
    if (showRelationships) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = { showRelationships = false }) {
                Icon(
                    lephonoActionIcon("back"),
                    contentDescription = stringResource(R.string.back)
                )
            }
            Text(
                stringResource(R.string.tb_rel_manager),
                style = MaterialTheme.typography.titleMedium
            )
        }
        RelationshipManagerScreen()
    } else {
        SectionCard {
            ManagerTitle(R.string.tb_settings_tree)
            ManagerBody(R.string.tb_settings_tree_summary)
            ManagerNavRow(
                R.string.tb_rel_manager, R.string.tb_settings_rel_summary
            ) { showRelationships = true }
        }
    }
}

// ---- Tags Manager (1.9) -------------------------------------------------------
// Global tag definitions (Batch 10, spec §13): create / rename / recolour /
// recategorise / delete, grouped by category. Contact-specific tags live on
// their contact and never appear here. Deleting a tag strips it from every
// contact; contacts themselves are never touched. Tags are labels, not
// relationship links.

@Composable
private fun TagsManager() {
    val context = LocalContext.current
    var tags by remember { mutableStateOf(ContactTags.all(context)) }
    var assignments by remember { mutableStateOf(ContactTags.assignments(context)) }
    var newName by remember { mutableStateOf("") }
    var newCategory by remember { mutableStateOf(TagDefs.GENERAL) }
    var customCategory by remember { mutableStateOf("") }
    var newColor by remember { mutableStateOf(ContactTags.PALETTE[0]) }
    var error by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf<ContactTags.Tag?>(null) }

    fun refresh() {
        tags = ContactTags.all(context)
        assignments = ContactTags.assignments(context)
    }

    SectionCard {
        ManagerTitle(R.string.c19_tags)
        ManagerBody(R.string.c19_tags_body)
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = newName,
                onValueChange = { newName = it },
                label = { Text(stringResource(R.string.c19_tag_name)) },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.size(8.dp))
            Button(
                enabled = newName.isNotBlank(),
                onClick = {
                    val name = newName.trim()
                    val category = customCategory.trim()
                        .ifBlank { newCategory }
                    if (tags.any {
                            TagDefs.sameDefinition(
                                it.category, it.name, category, name
                            )
                        }
                    ) {
                        error = context.getString(R.string.b10_tag_exists_cat)
                    } else {
                        ContactTags.create(context, name, newColor, category)
                        newName = ""
                        customCategory = ""
                        error = null
                        refresh()
                    }
                }
            ) { Text(stringResource(R.string.c19_create_tag)) }
        }
        Spacer(Modifier.size(8.dp))
        Text(
            stringResource(R.string.b10_tag_category),
            style = MaterialTheme.typography.bodyMedium
        )
        Spacer(Modifier.size(6.dp))
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ContactTags.categories(context).forEach { category ->
                FilterChip(
                    selected = customCategory.isBlank() &&
                        newCategory.equals(category, ignoreCase = true),
                    onClick = {
                        newCategory = category
                        customCategory = ""
                    },
                    label = { Text(tagCategoryLabel(category)) }
                )
            }
        }
        Spacer(Modifier.size(6.dp))
        OutlinedTextField(
            value = customCategory,
            onValueChange = { customCategory = it },
            label = { Text(stringResource(R.string.b10_tag_custom_category)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.size(8.dp))
        Text(
            stringResource(R.string.c19_tag_colour),
            style = MaterialTheme.typography.bodyMedium
        )
        Spacer(Modifier.size(6.dp))
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            ContactTags.PALETTE.forEach { color ->
                AccentSwatch(
                    color = Color(color),
                    selected = newColor == color,
                    onClick = { newColor = color }
                )
            }
        }
        if (error != null) {
            Spacer(Modifier.size(8.dp))
            Text(
                error ?: "",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
        }
    }

    SectionCard {
        if (tags.isEmpty()) {
            Text(
                stringResource(R.string.c19_no_tags),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        tags.forEachIndexed { index, tag ->
            if (index == 0 ||
                !tag.category.equals(tags[index - 1].category, ignoreCase = true)
            ) {
                Text(
                    tagCategoryLabel(tag.category),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 12.dp, bottom = 2.dp)
                )
            }
            var draftName by remember(tag.id, tag.name) {
                mutableStateOf(tag.name)
            }
            Column(Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TagDot(tag.color, size = 14)
                    Spacer(Modifier.size(10.dp))
                    OutlinedTextField(
                        value = draftName,
                        onValueChange = { draftName = it },
                        label = { Text(stringResource(R.string.c19_tag_name)) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.size(8.dp))
                    TextButton(
                        enabled = draftName.isNotBlank() &&
                            draftName.trim() != tag.name,
                        onClick = {
                            if (ContactTags.rename(context, tag.id, draftName)) {
                                error = null
                                refresh()
                            } else {
                                error = context.getString(
                                    R.string.b10_tag_exists_cat
                                )
                                draftName = tag.name
                            }
                        }
                    ) { Text(stringResource(R.string.c19_rename_tag)) }
                    TextButton(onClick = { deleting = tag }) {
                        Text(stringResource(R.string.delete))
                    }
                }
                Text(
                    stringResource(
                        R.string.c19_tag_count,
                        assignments.values.count { tag.id in it }
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 24.dp, top = 4.dp)
                )
                Spacer(Modifier.size(6.dp))
                Row(
                    Modifier
                        .horizontalScroll(rememberScrollState())
                        .padding(start = 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    ContactTags.PALETTE.forEach { color ->
                        AccentSwatch(
                            color = Color(color),
                            selected = tag.color == color,
                            onClick = {
                                ContactTags.recolor(context, tag.id, color)
                                refresh()
                            }
                        )
                    }
                }
                Spacer(Modifier.size(6.dp))
                Row(
                    Modifier
                        .horizontalScroll(rememberScrollState())
                        .padding(start = 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ContactTags.categories(context).forEach { category ->
                        FilterChip(
                            selected = tag.category.equals(
                                category, ignoreCase = true
                            ),
                            onClick = {
                                if (ContactTags.recategorize(
                                        context, tag.id, category
                                    )
                                ) {
                                    error = null
                                    refresh()
                                } else {
                                    error = context.getString(
                                        R.string.b10_tag_exists_cat
                                    )
                                }
                            },
                            label = { Text(tagCategoryLabel(category)) }
                        )
                    }
                }
            }
        }
    }

    deleting?.let { tag ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.c19_delete_tag)) },
            text = {
                Text(
                    stringResource(
                        R.string.c19_delete_tag_body, tag.name,
                        assignments.values.count { tag.id in it }
                    )
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    ContactTags.delete(context, tag.id)
                    deleting = null
                    refresh()
                }) { Text(stringResource(R.string.delete)) }
            },
            dismissButton = {
                TextButton(onClick = { deleting = null }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }
}

private fun openIntent(context: Context, intent: Intent) {
    try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (t: Throwable) {
        try {
            context.startActivity(
                Intent(AndroidSettings.ACTION_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (t2: Throwable) {
        }
    }
}

private fun appSettingsIntent(context: Context): Intent =
    Intent(
        AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS,
        Uri.fromParts("package", context.packageName, null)
    )

private fun formatBytes(context: Context, bytes: Long): String =
    Formatter.formatFileSize(context, bytes)

private fun formatTime(millis: Long): String =
    if (millis <= 0L) "" else java.text.SimpleDateFormat(
        "yyyy-MM-dd HH:mm", java.util.Locale.US
    ).format(java.util.Date(millis))

// ---- Permission Manager ------------------------------------------------------

@Composable
private fun PermissionManager() {
    val context = LocalContext.current
    var tick by remember { mutableStateOf(0) }
    val singleLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { tick++ }
    val multiLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { tick++ }

    val permissions: List<Pair<String, Int>> = buildList {
        add(Manifest.permission.READ_CONTACTS to R.string.s18_perm_contacts)
        add(Manifest.permission.WRITE_CONTACTS to R.string.s18_perm_write_contacts)
        add(Manifest.permission.READ_CALL_LOG to R.string.s18_perm_call_log)
        add(Manifest.permission.WRITE_CALL_LOG to R.string.s18_perm_write_call_log)
        add(Manifest.permission.READ_PHONE_STATE to R.string.s18_perm_phone_state)
        add(Manifest.permission.READ_PHONE_NUMBERS to R.string.s18_perm_phone_numbers)
        add(Manifest.permission.CALL_PHONE to R.string.s18_perm_call_phone)
        add(Manifest.permission.ANSWER_PHONE_CALLS to R.string.s18_perm_answer)
        add(Manifest.permission.READ_SMS to R.string.s18_perm_read_sms)
        add(Manifest.permission.SEND_SMS to R.string.s18_perm_send_sms)
        add(Manifest.permission.RECEIVE_SMS to R.string.s18_perm_receive_sms)
        add(Manifest.permission.RECORD_AUDIO to R.string.s18_perm_record_audio)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            add(Manifest.permission.BLUETOOTH_CONNECT to R.string.s18_perm_bluetooth)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            add(Manifest.permission.POST_NOTIFICATIONS to R.string.s18_perm_notifications)
        }
    }
    // tick is read so the list re-checks after a permission result.
    val missing = remember(tick) {
        permissions.map { it.first }.filter { !Diagnostics.isGranted(context, it) }
    }

    SectionCard {
        ManagerTitle(R.string.s18_perm_title)
        ManagerBody(R.string.s18_perm_body)
        if (missing.isNotEmpty()) {
            Button(onClick = { multiLauncher.launch(missing.toTypedArray()) }) {
                Text(stringResource(R.string.s18_perm_request_all))
            }
            Spacer(Modifier.size(8.dp))
        }
        permissions.forEach { (permission, labelRes) ->
            val granted = remember(tick, permission) {
                Diagnostics.isGranted(context, permission)
            }
            SettingsRow(
                title = stringResource(labelRes),
                subtitle = stringResource(
                    if (granted) R.string.s18_granted else R.string.s18_denied
                ),
                trailing = {
                    if (!granted) {
                        TextButton(onClick = { singleLauncher.launch(permission) }) {
                            Text(stringResource(R.string.s18_request))
                        }
                    } else {
                        Text(
                            "✓",
                            color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.titleMedium
                        )
                    }
                }
            )
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val nm = context.getSystemService(NotificationManager::class.java)
            val fullScreenOk = remember(tick) { nm?.canUseFullScreenIntent() == true }
            SettingsRow(
                title = stringResource(R.string.s18_perm_full_screen),
                subtitle = stringResource(
                    if (fullScreenOk) R.string.s18_granted else R.string.s18_denied
                ),
                trailing = {
                    if (!fullScreenOk) {
                        TextButton(onClick = {
                            openIntent(
                                context,
                                Intent(
                                    AndroidSettings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,
                                    Uri.fromParts("package", context.packageName, null)
                                )
                            )
                        }) { Text(stringResource(R.string.s18_open)) }
                    }
                }
            )
            ManagerBody(R.string.s18_perm_full_screen_body)
        }
        Spacer(Modifier.size(6.dp))
        Button(onClick = { openIntent(context, appSettingsIntent(context)) }) {
            Text(stringResource(R.string.s18_perm_open_app_settings))
        }
        Spacer(Modifier.size(6.dp))
        TextButton(onClick = { tick++ }) { Text(stringResource(R.string.s18_refresh)) }
    }
}

// ---- Default Apps Status ------------------------------------------------------

@Composable
private fun DefaultsManager(
    onRequestRole: () -> Unit,
    onRequestSmsRole: () -> Unit,
    onRequestScreeningRole: () -> Unit
) {
    val context = LocalContext.current
    var tick by remember { mutableStateOf(0) }
    // Live check on open and on resume (item 8): returning from Android's
    // default-apps screen re-reads every role. Nothing auto-requests.
    val resumeTick = rememberResumeTick()
    androidx.compose.runtime.LaunchedEffect(resumeTick) { tick++ }
    val dialerHeld = remember(tick) { Role.isDialer(context) }
    val dialerAvailable = remember(tick) { Role.isAvailable(context) }
    val smsHeld = remember(tick) { Role.isDefaultSms(context) }
    val smsAvailable = remember(tick) { Role.smsRoleAvailable(context) }
    val screeningHeld = remember(tick) { Role.isCallScreeningHeld(context) }
    val screeningActive = remember(tick) { Role.isCallScreeningActive(context) }
    val screeningAvailable = remember(tick) { Role.isCallScreeningAvailable(context) }
    val defaultDialerPkg = remember(tick) {
        try {
            context.getSystemService(TelecomManager::class.java)?.defaultDialerPackage
        } catch (t: Throwable) {
            null
        }
    }
    val defaultSmsPkg = remember(tick) {
        try {
            Telephony.Sms.getDefaultSmsPackage(context)
        } catch (t: Throwable) {
            null
        }
    }

    SectionCard {
        ManagerTitle(R.string.s18_defaults_title)
        ManagerBody(R.string.s18_defaults_body)

        // Only roles Lephono does NOT hold are shown (item 8).
        if (!dialerHeld) {
            DefaultRoleRow(
                titleRes = R.string.s18_defaults_dialer,
                held = dialerHeld,
                available = dialerAvailable,
                currentPackage = defaultDialerPkg,
                onRequest = onRequestRole
            )
        }
        if (!smsHeld) {
            DefaultRoleRow(
                titleRes = R.string.s18_defaults_sms,
                held = smsHeld,
                available = smsAvailable,
                currentPackage = defaultSmsPkg,
                onRequest = onRequestSmsRole
            )
        }
        if (dialerHeld && smsHeld && screeningActive) {
            Text(
                stringResource(R.string.defaults_all_held),
                style = MaterialTheme.typography.bodyMedium
            )
        }
        // Screening can be active via the dialer role without holding its own.
        if (!screeningActive) SettingsRow(
            title = stringResource(R.string.s18_defaults_screening),
            subtitle = stringResource(
                when {
                    screeningActive -> R.string.screening_active
                    !screeningAvailable -> R.string.s18_unavailable
                    else -> R.string.s18_not_held
                }
            ),
            trailing = {
                if (!screeningHeld && screeningAvailable) {
                    TextButton(onClick = onRequestScreeningRole) {
                        Text(stringResource(R.string.s18_request))
                    }
                }
            }
        )
        Spacer(Modifier.size(8.dp))
        Button(onClick = { Role.openDefaultApps(context) }) {
            Text(stringResource(R.string.s18_open_default_apps))
        }
        Spacer(Modifier.size(6.dp))
        TextButton(onClick = { tick++ }) { Text(stringResource(R.string.s18_refresh)) }
    }
}

@Composable
private fun DefaultRoleRow(
    titleRes: Int,
    held: Boolean,
    available: Boolean,
    currentPackage: String?,
    onRequest: () -> Unit
) {
    Column {
        SettingsRow(
            title = stringResource(titleRes),
            subtitle = stringResource(
                when {
                    held -> R.string.s18_held
                    !available -> R.string.s18_unavailable
                    else -> R.string.s18_not_held
                }
            ),
            trailing = {
                if (!held && available) {
                    TextButton(onClick = onRequest) {
                        Text(stringResource(R.string.s18_request))
                    }
                } else if (held) {
                    Text(
                        "✓",
                        color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.titleMedium
                    )
                }
            }
        )
        if (!currentPackage.isNullOrBlank()) {
            Text(
                stringResource(R.string.s18_current_default, currentPackage),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

// ---- SIM Management (Batch 5: slots + identities, SimManagerScreen.kt) ----

@Composable
private fun SimManager(settings: Settings, set: ((Settings) -> Settings) -> Unit) {
    SimManagementSection(settings, set)
}

// ---- Notification Management -----------------------------------------------------

@Composable
private fun NotificationManagerSection() {
    val context = LocalContext.current
    var tick by remember { mutableStateOf(0) }
    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { tick++ }
    // Item 18: coming back from Android's notification/bubble settings
    // re-reads permission, channels and bubble preference, so the UI
    // never keeps claiming a state Android has since changed.
    DisposableEffect(context) {
        val activity = context as? androidx.activity.ComponentActivity
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) tick++
        }
        activity?.lifecycle?.addObserver(observer)
        onDispose { activity?.lifecycle?.removeObserver(observer) }
    }
    val nm = context.getSystemService(NotificationManager::class.java)
    val enabled = remember(tick) { nm?.areNotificationsEnabled() == true }
    val channels = remember(tick) {
        try {
            nm?.notificationChannels.orEmpty()
        } catch (t: Throwable) {
            emptyList()
        }
    }

    SectionCard {
        ManagerTitle(R.string.s18_notif_title)
        ManagerBody(R.string.s18_notif_body)
        Text(
            stringResource(if (enabled) R.string.s18_notif_enabled else R.string.s18_notif_disabled),
            style = MaterialTheme.typography.bodyLarge,
            color = if (enabled) MaterialTheme.colorScheme.onSurface
            else MaterialTheme.colorScheme.error
        )
        Spacer(Modifier.size(8.dp))
        if (!enabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Button(onClick = { permLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }) {
                Text(stringResource(R.string.s18_request))
            }
            Spacer(Modifier.size(6.dp))
        }
        Button(onClick = {
            openIntent(
                context,
                Intent(AndroidSettings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(AndroidSettings.EXTRA_APP_PACKAGE, context.packageName)
            )
        }) {
            Text(stringResource(R.string.s18_notif_open_settings))
        }
        Spacer(Modifier.size(12.dp))
        NotificationModePicker(tick) { tick++ }
        Spacer(Modifier.size(12.dp))
        Text(
            stringResource(R.string.s18_notif_channels),
            style = MaterialTheme.typography.bodyMedium
        )
        if (channels.isEmpty()) {
            ManagerBody(R.string.s18_notif_no_channels)
        }
        channels.forEach { channel ->
            SettingsRow(
                title = channel.name?.toString() ?: channel.id,
                subtitle = stringResource(
                    R.string.s18_notif_importance,
                    stringResource(importanceLabelRes(channel.importance))
                ),
                trailing = {
                    TextButton(onClick = {
                        openIntent(
                            context,
                            Intent(AndroidSettings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                                .putExtra(AndroidSettings.EXTRA_APP_PACKAGE, context.packageName)
                                .putExtra(AndroidSettings.EXTRA_CHANNEL_ID, channel.id)
                        )
                    }) { Text(stringResource(R.string.s18_open)) }
                }
            )
        }
        Spacer(Modifier.size(6.dp))
        Button(onClick = {
            ensureKnownChannels(context)
            tick++
        }) {
            Text(stringResource(R.string.s18_notif_ensure))
        }
        Spacer(Modifier.size(6.dp))
        TextButton(onClick = { tick++ }) { Text(stringResource(R.string.s18_refresh)) }
    }
}

private fun importanceLabelRes(importance: Int): Int = when (importance) {
    NotificationManager.IMPORTANCE_NONE -> R.string.s18_imp_none
    NotificationManager.IMPORTANCE_MIN -> R.string.s18_imp_min
    NotificationManager.IMPORTANCE_LOW -> R.string.s18_imp_low
    NotificationManager.IMPORTANCE_HIGH -> R.string.s18_imp_high
    NotificationManager.IMPORTANCE_MAX -> R.string.s18_imp_max
    else -> R.string.s18_imp_default
}

/** Create Lephono channels that do not exist yet (ids match their owners). */
private fun ensureKnownChannels(context: Context) {
    try {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        fun ensure(id: String, nameRes: Int, importance: Int) {
            if (nm.getNotificationChannel(id) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(id, context.getString(nameRes), importance)
                )
            }
        }
        ensure("lephono_calls_incoming", R.string.channel_incoming, NotificationManager.IMPORTANCE_HIGH)
        ensure("lephono_calls_incoming_top", R.string.channel_top, NotificationManager.IMPORTANCE_HIGH)
        ensure("lephono_calls_ongoing", R.string.channel_ongoing, NotificationManager.IMPORTANCE_LOW)
        SmsBubbles.ensureChannel(context)
        ScheduledBackup.ensureChannel(context)
    } catch (t: Throwable) {
    }
}


/**
 * Batch 6 (spec §9): message-notification presentation mode — pop-up /
 * floating bubbles / standard — with the live fallback resolution shown,
 * so an unavailable mode is explained instead of silently not happening.
 * Calls keep their own incoming styles; this governs messages.
 */
@Composable
private fun NotificationModePicker(tick: Int, onChanged: () -> Unit) {
    val context = LocalContext.current
    var mode by remember(tick) { mutableStateOf(Prefs(context).notificationMode()) }
    val resolution = remember(tick, mode) {
        SmsBubbles.ensureChannel(context)
        SmsBubbles.currentResolution(context)
    }
    Spacer(Modifier.size(12.dp))
    Text(
        stringResource(R.string.b6_notif_mode_title),
        style = MaterialTheme.typography.bodyMedium
    )
    ManagerBody(R.string.b6_notif_mode_body)
    // Item 18: the radio selection and this line show the mode Android
    // will actually use right now. A chosen mode Android rejects (e.g.
    // bubbles not allowed yet) is stored as the preference and explained
    // below, but is never shown as the active/enabled one.
    Text(
        stringResource(
            R.string.b6_notif_active_now,
            stringResource(
                when (resolution.effective) {
                    NotificationMode.POPUP -> R.string.b6_notif_mode_popup
                    NotificationMode.BUBBLES -> R.string.b6_notif_mode_bubbles
                    NotificationMode.STANDARD -> R.string.b6_notif_mode_standard
                }
            )
        ),
        style = MaterialTheme.typography.bodyMedium,
        color = if (resolution.fellBack) {
            MaterialTheme.colorScheme.error
        } else {
            MaterialTheme.colorScheme.primary
        }
    )
    Spacer(Modifier.size(6.dp))
    val options = listOf(
        Triple(
            NotificationMode.POPUP,
            R.string.b6_notif_mode_popup,
            R.string.b6_notif_mode_popup_body
        ),
        Triple(
            NotificationMode.BUBBLES,
            R.string.b6_notif_mode_bubbles,
            R.string.b6_notif_mode_bubbles_body
        ),
        Triple(
            NotificationMode.STANDARD,
            R.string.b6_notif_mode_standard,
            R.string.b6_notif_mode_standard_body
        )
    )
    options.forEach { (value, titleRes, bodyRes) ->
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable {
                    mode = value
                    Prefs(context).setNotificationMode(value)
                    onChanged()
                }
                .padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            RadioButton(
                selected = resolution.effective == value,
                onClick = {
                    mode = value
                    Prefs(context).setNotificationMode(value)
                    onChanged()
                }
            )
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(titleRes),
                    style = MaterialTheme.typography.bodyLarge
                )
                Text(
                    stringResource(bodyRes),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
    if (resolution.fellBack) {
        Spacer(Modifier.size(6.dp))
        Text(
            stringResource(
                when (resolution.fallback) {
                    NotificationFallback.NOTIFICATIONS_DISABLED ->
                        R.string.b6_notif_fallback_disabled
                    NotificationFallback.BUBBLES_UNSUPPORTED_API ->
                        R.string.b6_notif_fallback_bubbles_api
                    NotificationFallback.BUBBLES_DISABLED_SYSTEM ->
                        R.string.b6_notif_bubbles_pending
                    NotificationFallback.POPUP_CHANNEL_QUIET ->
                        R.string.b6_notif_fallback_popup_quiet
                    NotificationFallback.NONE -> R.string.b6_notif_mode_standard
                }
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error
        )
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        Spacer(Modifier.size(6.dp))
        TextButton(onClick = {
            openIntent(
                context,
                Intent(AndroidSettings.ACTION_APP_NOTIFICATION_BUBBLE_SETTINGS)
                    .putExtra(AndroidSettings.EXTRA_APP_PACKAGE, context.packageName)
            )
        }) {
            Text(stringResource(R.string.b6_notif_open_bubble_settings))
        }
    }
    Spacer(Modifier.size(10.dp))
    Text(
        stringResource(R.string.b6_notif_calls_title),
        style = MaterialTheme.typography.bodyMedium
    )
    ManagerBody(R.string.b6_notif_calls_body)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        val nm = context.getSystemService(NotificationManager::class.java)
        val fullScreenOk = remember(tick) { nm?.canUseFullScreenIntent() == true }
        SettingsRow(
            title = stringResource(R.string.s18_perm_full_screen),
            subtitle = stringResource(
                if (fullScreenOk) R.string.s18_granted else R.string.s18_denied
            ),
            trailing = {
                if (!fullScreenOk) {
                    TextButton(onClick = {
                        openIntent(
                            context,
                            Intent(
                                AndroidSettings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,
                                Uri.fromParts("package", context.packageName, null)
                            )
                        )
                    }) { Text(stringResource(R.string.s18_open)) }
                }
            }
        )
    }
}

// ---- USSD Settings (Batch 6, spec §8) ---------------------------------------

/**
 * USSD limits and history, stated plainly: single-shot public API, service
 * codes handed to the system dialer, per-SIM sending, and what each failure
 * diagnosis means. History is the same store the dialpad writes.
 */
@Composable
private fun UssdManager() {
    val context = LocalContext.current
    var tick by remember { mutableStateOf(0) }
    var historyExpanded by remember { mutableStateOf(true) }
    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { tick++ }
    val hasPermission = remember(tick) { Ussd.hasCallPermission(context) }
    val hasTelephony = remember { Ussd.hasTelephony(context) }
    val history = remember(tick) {
        com.lephono.bisto.data.UssdHistoryStore.all(context)
    }
    SectionCard {
        ManagerTitle(R.string.b6_ussd_settings_title)
        ManagerBody(R.string.b6_ussd_manager_body)
        if (!hasTelephony) {
            Text(
                stringResource(R.string.b6_ussd_no_telephony),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error
            )
            Spacer(Modifier.size(8.dp))
        }
        SettingsRow(
            title = stringResource(R.string.s18_perm_call_phone),
            subtitle = stringResource(
                if (hasPermission) R.string.s18_granted else R.string.s18_denied
            ),
            trailing = {
                if (!hasPermission) {
                    TextButton(onClick = {
                        permLauncher.launch(Manifest.permission.CALL_PHONE)
                    }) { Text(stringResource(R.string.s18_request)) }
                }
            }
        )
        ManagerBody(R.string.b6_ussd_limit_single_shot)
        ManagerBody(R.string.b6_ussd_limit_service_codes)
        ManagerBody(R.string.b6_ussd_limit_dual_sim)
        ManagerBody(R.string.b6_ussd_failure_meanings)
        Spacer(Modifier.size(6.dp))
        HistoryToggleHeader(
            title = stringResource(R.string.ussd_history),
            expanded = historyExpanded,
            onToggle = { historyExpanded = !historyExpanded }
        )
        if (!historyExpanded) {
            // Closed by one click.
        } else if (history.isEmpty()) {
            ManagerBody(R.string.ussd_history_empty)
        } else {
            history.take(20).forEach { entry ->
                SettingsRow(
                    title = entry.code + "  ·  " + entry.simLabel,
                    subtitle = entry.result
                )
            }
            TextButton(onClick = {
                com.lephono.bisto.data.UssdHistoryStore.clear(context)
                tick++
            }) {
                Text(stringResource(R.string.ussd_clear_history))
            }
        }
    }
}

// ---- Storage Management ------------------------------------------------------------

@Composable
private fun StorageManager() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var tick by remember { mutableStateOf(0) }
    var sizes by remember { mutableStateOf<Diagnostics.StorageSizes?>(null) }
    var status by remember { mutableStateOf<String?>(null) }
    var confirmClear by remember { mutableStateOf<String?>(null) }

    androidx.compose.runtime.LaunchedEffect(tick) {
        sizes = withContext(Dispatchers.IO) { Diagnostics.storageSizes(context) }
    }

    val clearTitleRes = when (confirmClear) {
        "cache" -> R.string.s18_clear_cache
        "recordings" -> R.string.s18_clear_recordings
        "backups" -> R.string.s18_clear_backups
        else -> R.string.s18_storage_title
    }
    if (confirmClear != null) {
        AlertDialog(
            onDismissRequest = { confirmClear = null },
            title = {
                Text(
                    stringResource(
                        R.string.s18_clear_confirm_title,
                        stringResource(clearTitleRes)
                    )
                )
            },
            text = { Text(stringResource(R.string.s18_clear_confirm_body)) },
            confirmButton = {
                TextButton(onClick = {
                    val what = confirmClear
                    confirmClear = null
                    scope.launch {
                        val freed = withContext(Dispatchers.IO) {
                            when (what) {
                                "cache" -> Diagnostics.clearCache(context)
                                "recordings" -> Diagnostics.clearRecordings(context)
                                else -> Diagnostics.clearLocalBackups(context)
                            }
                        }
                        status = context.getString(
                            R.string.s18_freed, formatBytes(context, freed)
                        )
                        tick++
                    }
                }) { Text(stringResource(R.string.delete)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = null }) {
                    Text(stringResource(R.string.s18_cancel))
                }
            }
        )
    }

    SectionCard {
        ManagerTitle(R.string.s18_storage_title)
        ManagerBody(R.string.s18_storage_body)
        val s = sizes
        if (s == null) {
            Text(stringResource(R.string.s18_refresh), style = MaterialTheme.typography.bodySmall)
        } else {
            StorageRow(R.string.s18_storage_total, formatBytes(context, s.totalBytes))
            StorageRow(R.string.s18_storage_cache, formatBytes(context, s.cacheBytes))
            StorageRow(R.string.s18_storage_files, formatBytes(context, s.filesBytes))
            StorageRow(
                R.string.s18_storage_recordings,
                formatBytes(context, s.recordingsBytes) + " · " +
                    stringResource(R.string.s18_storage_items, s.recordingsCount)
            )
            StorageRow(
                R.string.s18_storage_local_backups,
                formatBytes(context, s.localBackupsBytes) + " · " +
                    stringResource(R.string.s18_storage_items, s.localBackupsCount)
            )
            StorageRow(R.string.s18_storage_database, formatBytes(context, s.databaseBytes))
            StorageRow(R.string.s18_storage_external, formatBytes(context, s.externalBytes))
        }
        Spacer(Modifier.size(10.dp))
        Button(onClick = { confirmClear = "cache" }) {
            Text(stringResource(R.string.s18_clear_cache))
        }
        Spacer(Modifier.size(6.dp))
        Button(onClick = { confirmClear = "recordings" }) {
            Text(stringResource(R.string.s18_clear_recordings))
        }
        Spacer(Modifier.size(6.dp))
        Button(onClick = { confirmClear = "backups" }) {
            Text(stringResource(R.string.s18_clear_backups))
        }
        if (status != null) {
            Spacer(Modifier.size(8.dp))
            Text(
                status ?: "",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary
            )
        }
        Spacer(Modifier.size(6.dp))
        TextButton(onClick = { tick++ }) { Text(stringResource(R.string.s18_refresh)) }
    }
}

@Composable
private fun StorageRow(labelRes: Int, value: String) {
    SettingsRow(
        title = stringResource(labelRes),
        trailing = {
            Text(value, style = MaterialTheme.typography.bodyMedium)
        }
    )
}

// ---- Theme Manager ------------------------------------------------------------------

/**
 * One section's theme editor (item 5), shared by the App Theme Manager
 * and each section's own Theme Manager. Writes only [sectionKey]'s
 * entries in tabThemes/sectionThemes, so sections are independent and
 * remembered separately; picking App theme clears the section preset.
 */
@Composable
private fun SectionThemeEditor(
    sectionKey: String,
    settings: Settings,
    set: ((Settings) -> Settings) -> Unit
) {
    TabThemeRow(sectionKey, settings) { v ->
        set { st ->
            st.copy(
                tabThemes = if (v == null) st.tabThemes - sectionKey
                else st.tabThemes + (sectionKey to v)
            )
        }
    }
    val override = settings.sectionThemes[sectionKey] ?: SectionThemeOverride()
    fun updateOverride(next: SectionThemeOverride) {
        set { st ->
            st.copy(
                sectionThemes = if (next.isEmpty) st.sectionThemes - sectionKey
                else st.sectionThemes + (sectionKey to next)
            )
        }
    }
    ColorPickerField(
        labelRes = R.string.s18_theme_background,
        argb = override.background,
        onPick = { c -> updateOverride(override.copy(background = c)) },
        onClear = { updateOverride(override.copy(background = 0)) }
    )
    ColorPickerField(
        labelRes = R.string.s18_theme_text,
        argb = override.text,
        onPick = { c -> updateOverride(override.copy(text = c)) },
        onClear = { updateOverride(override.copy(text = 0)) }
    )
    ColorPickerField(
        labelRes = R.string.accent,
        argb = override.accent,
        onPick = { c -> updateOverride(override.copy(accent = c)) },
        onClear = { updateOverride(override.copy(accent = 0)) }
    )
    ColorPickerField(
        labelRes = R.string.b8_shadow,
        argb = override.shadow,
        onPick = { c -> updateOverride(override.copy(shadow = c)) },
        onClear = { updateOverride(override.copy(shadow = 0)) }
    )
    Spacer(Modifier.size(10.dp))
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            stringResource(R.string.b8_font_size),
            style = MaterialTheme.typography.bodyMedium
        )
        Text(
            if (override.fontScale == 0f) {
                stringResource(R.string.b8_inherit)
            } else {
                stringResource(
                    R.string.b8_font_size_value,
                    (override.fontScale * 100).toInt()
                )
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.primary
        )
    }
    Slider(
        value = if (override.fontScale == 0f) {
            ThemeEngine.clampFontScale(settings.fontScale)
        } else {
            override.fontScale
        },
        onValueChange = { v ->
            updateOverride(
                override.copy(fontScale = ThemeEngine.clampFontScale(v))
            )
        },
        valueRange = ThemeEngine.FONT_SCALE_MIN..ThemeEngine.FONT_SCALE_MAX,
        steps = 8
    )
    Row(
        Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        FilterChip(
            selected = override.fontScale == 0f,
            onClick = { updateOverride(override.copy(fontScale = 0f)) },
            label = { Text(stringResource(R.string.b8_inherit)) }
        )
        FilterChip(
            selected = override.fontStyle.isEmpty(),
            onClick = { updateOverride(override.copy(fontStyle = "")) },
            label = {
                Text(
                    stringResource(R.string.b8_font_style) + ": " +
                        stringResource(R.string.b8_inherit)
                )
            }
        )
        Settings.FONT_STYLES.forEach { style ->
            FilterChip(
                selected = override.fontStyle == style,
                onClick = { updateOverride(override.copy(fontStyle = style)) },
                label = {
                    Text(
                        fontStyleLabel(style),
                        fontFamily = lephonoFontFamily(style)
                    )
                }
            )
        }
    }
    Spacer(Modifier.size(8.dp))
    TextButton(onClick = {
        set { st ->
            st.copy(
                sectionThemes = st.sectionThemes - sectionKey,
                tabThemes = st.tabThemes - sectionKey
            )
        }
    }) {
        Text(stringResource(R.string.b8_section_reset))
    }
}

/** Name prompt shared by global and per-section "Save current theme". */
@Composable
private fun SaveThemeDialog(onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var name by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.b8_save_theme)) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                singleLine = true,
                label = { Text(stringResource(R.string.b7_theme_name)) },
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank(),
                onClick = { onSave(name) }
            ) { Text(stringResource(R.string.save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        }
    )
}

/**
 * Themes hub (1.9.30): exactly four tap rows — Manual theme,
 * Theme Gallery, Automation themes, App icons. Nothing is edited
 * here; each row opens its own screen, Back returns here.
 */
@Composable
private fun ThemeHub(settings: Settings, onOpenManager: (String) -> Unit) {
    val context = LocalContext.current
    val config = remember {
        AutoThemeStore.ensure(context, settings)
    }
    SectionCard {
        ManagerTitle(R.string.s18_theme_title)
        ManagerBody(R.string.i30_themes_body)
        ManagerNavRow(
            titleRes = R.string.i30_manual_theme,
            subtitleText = stringResource(
                if (config.manualEnabled) {
                    R.string.i30_manual_on_summary
                } else {
                    R.string.i30_manual_off_summary
                }
            )
        ) { onOpenManager("theme-manual") }
        HorizontalDivider()
        ManagerNavRow(
            R.string.i28f_gallery_title,
            R.string.i30_gallery_summary
        ) { onOpenManager("theme-gallery") }
        HorizontalDivider()
        ManagerNavRow(
            titleRes = R.string.i30_auto_title,
            subtitleText = stringResource(
                if (config.automationEnabled) {
                    R.string.i30_auto_on_summary
                } else {
                    R.string.i30_auto_off_summary
                },
                config.slots.size
            )
        ) { onOpenManager("theme-automation") }
        HorizontalDivider()
        ManagerNavRow(
            R.string.i28f_icon_title,
            R.string.i28f_icon_body
        ) { onOpenManager("theme-icons") }
    }
}

/** Apply a gallery preset into Manual and enable it (1.9.30). */
private fun applyPresetToManual(
    context: android.content.Context,
    settings: Settings,
    set: ((Settings) -> Settings) -> Unit,
    preset: ThemePresets.Preset
): ThemeAutomation.Config {
    val config = AutoThemeStore.ensure(context, settings).copy(
        manualEnabled = true,
        manual = AutoThemeStore.specOf(
            ThemePresets.asSavedTheme(preset)
        )
    )
    AutoThemeStore.save(context, config)
    AutoThemeStore.applyEffective(context, settings, force = true)
        ?.let { applied -> set { applied } }
    return config
}

/**
 * Manual theme (1.9.30): the old hand customization, with an
 * enable/disable switch and choose-from-gallery. While enabled it
 * is the default theme; while disabled the edits stay stored and
 * the gallery default shows. An active automation slot still wins
 * over the default until its range ends — the body text says so.
 */
@Composable
private fun ManualThemeManager(
    settings: Settings,
    set: ((Settings) -> Settings) -> Unit
) {
    val context = LocalContext.current
    var config by remember {
        mutableStateOf(AutoThemeStore.ensure(context, settings))
    }
    var pickingGallery by remember { mutableStateOf(false) }

    fun saveAndApply(next: ThemeAutomation.Config) {
        config = next
        AutoThemeStore.save(context, next)
        AutoThemeStore.applyEffective(context, settings, force = true)
            ?.let { applied -> set { applied } }
    }

    SectionCard {
        ManagerTitle(R.string.i30_manual_theme)
        ManagerBody(R.string.i30_manual_body)
        ToggleRow(
            titleRes = R.string.i30_manual_enable,
            subtitleRes = R.string.i30_manual_enable_body,
            checked = config.manualEnabled,
            onChange = { enabled ->
                saveAndApply(config.copy(manualEnabled = enabled))
            }
        )
        HorizontalDivider()
        ManagerNavRow(
            R.string.i30_choose_from_gallery,
            R.string.i30_choose_from_gallery_body
        ) { pickingGallery = true }
    }

    val editorSettings = config.manual.appliedTo(settings)
    ManualThemeEditor(editorSettings, { block ->
        val next = block(editorSettings)
        val nextConfig = config.copy(
            manual = ThemeAutomation.specFrom(next)
        )
        config = nextConfig
        AutoThemeStore.save(context, nextConfig)
        // Density and per-section choices are global and apply at
        // once; the base theme applies through the effective-theme
        // rule (manual = default unless a slot is active).
        set { base ->
            val withExtras = base.copy(
                density = next.density,
                tabThemes = next.tabThemes,
                sectionThemes = next.sectionThemes
            )
            AutoThemeStore.applyEffective(
                context, withExtras, force = true
            ) ?: withExtras
        }
    }, full = true)

    if (pickingGallery) {
        AlertDialog(
            onDismissRequest = { pickingGallery = false },
            title = { Text(stringResource(R.string.i28f_gallery_title)) },
            text = {
                Column(
                    Modifier
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    ThemePresets.ALL.forEach { preset ->
                        Text(
                            text = stringResource(
                                presetNameRes(preset.id)
                            ),
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    config = applyPresetToManual(
                                        context, settings, set, preset
                                    )
                                    pickingGallery = false
                                }
                                .padding(vertical = 10.dp)
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { pickingGallery = false }) {
                    Text(stringResource(R.string.i28f_cancel))
                }
            }
        )
    }
}

/**
 * Theme Gallery (1.9.30): tapping a preset applies it into the
 * Manual theme and enables Manual, so it shows at once (unless an
 * automation slot is active) and can then be tweaked by hand.
 */
@Composable
private fun ThemeGalleryManager(
    settings: Settings,
    set: ((Settings) -> Settings) -> Unit
) {
    val context = LocalContext.current
    var config by remember {
        mutableStateOf(AutoThemeStore.ensure(context, settings))
    }
    SectionCard {
        ManagerTitle(R.string.i28f_gallery_title)
        ManagerBody(R.string.i30_gallery_body)
    }
    ThemePresetGallerySection(
        settings = settings,
        set = set,
        onApplyPreset = { preset ->
            config = applyPresetToManual(
                context, settings, set, preset
            )
        },
        currentCheck = { preset ->
            config.manualEnabled &&
                ThemeAutomation.specFrom(
                    ThemePresets.applyTo(preset, settings)
                ) == config.manual
        }
    )
}

@Composable
private fun ThemeManager(
    settings: Settings,
    set: ((Settings) -> Settings) -> Unit,
    scopedSection: String? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var savedThemes by remember { mutableStateOf(SavedThemes.all(context)) }
    var themeStatus by remember { mutableStateOf<String?>(null) }
    var savingTheme by remember { mutableStateOf(false) }
    var exportingTheme by remember { mutableStateOf<SavedThemes.SavedTheme?>(null) }
    var section by remember(scopedSection) {
        mutableStateOf(scopedSection ?: "contacts")
    }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        val theme = exportingTheme
        exportingTheme = null
        if (uri != null && theme != null) {
            scope.launch {
                themeStatus = try {
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openOutputStream(uri)?.use {
                            it.write(
                                SavedThemes.exportJson(theme)
                                    .toByteArray(Charsets.UTF_8)
                            )
                        } ?: throw IllegalStateException("no stream")
                    }
                    context.getString(R.string.b7_theme_exported)
                } catch (t: Throwable) {
                    context.getString(R.string.b7_theme_export_failed)
                }
            }
        }
    }
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val imported = try {
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openInputStream(uri)?.use {
                            it.readBytes().toString(Charsets.UTF_8)
                        }
                    }?.let { SavedThemes.decodeExport(it) }
                } catch (t: Throwable) {
                    null
                }
                if (imported == null) {
                    themeStatus = context.getString(R.string.b8_theme_import_failed)
                } else {
                    // Same name replaces the older save instead of piling up.
                    val existing = savedThemes.firstOrNull {
                        it.name.equals(imported.name, ignoreCase = true)
                    }
                    val record = if (existing != null) {
                        imported.copy(
                            id = existing.id,
                            createdAt = existing.createdAt,
                            updatedAt = System.currentTimeMillis()
                        )
                    } else {
                        imported.copy(
                            id = java.util.UUID.randomUUID().toString(),
                            updatedAt = System.currentTimeMillis()
                        )
                    }
                    savedThemes = SavedThemes.upsert(context, record)
                    themeStatus = context.getString(
                        R.string.b8_theme_imported, record.name
                    )
                }
            }
        }
    }

    if (scopedSection != null) {
        // Per-section Theme Manager (item 5): edits only this section.
        // "App theme" removes the section choice so it follows the app
        // again; every other section keeps its own remembered choice.
        SectionCard {
            ManagerTitle(R.string.s18_theme_title)
            Text(
                tabLabel(scopedSection),
                style = MaterialTheme.typography.titleMedium
            )
            Spacer(Modifier.size(6.dp))
            ManagerBody(R.string.section_theme_scoped_body)
            SectionThemeEditor(scopedSection, settings, set)

            // Saved themes, same store as the global Theme Manager:
            // save this section's current theme, or apply a saved one
            // to this section only (global/other sections untouched).
            Spacer(Modifier.size(18.dp))
            Text(
                stringResource(R.string.b8_saved_themes),
                style = MaterialTheme.typography.bodyMedium
            )
            Text(
                stringResource(R.string.section_theme_saved_body),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.size(8.dp))
            Button(onClick = { savingTheme = true }) {
                Text(stringResource(R.string.b8_save_theme))
            }
            if (savedThemes.isEmpty()) {
                Spacer(Modifier.size(8.dp))
                Text(
                    stringResource(R.string.b7_themes_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            savedThemes.forEach { theme ->
                Spacer(Modifier.size(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            theme.name,
                            style = MaterialTheme.typography.bodyLarge
                        )
                        Text(
                            themeName(theme.theme),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Button(onClick = {
                        set {
                            SavedThemes.appliedToSection(
                                theme, scopedSection, it
                            )
                        }
                        themeStatus = context.getString(
                            R.string.section_theme_applied, theme.name
                        )
                    }) {
                        Text(stringResource(R.string.section_theme_apply))
                    }
                    TextButton(onClick = {
                        savedThemes = SavedThemes.delete(context, theme.id)
                    }) {
                        Text(stringResource(R.string.delete))
                    }
                }
            }
            if (themeStatus != null) {
                Spacer(Modifier.size(8.dp))
                Text(
                    themeStatus ?: "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
        if (savingTheme) {
            SaveThemeDialog(
                onDismiss = { savingTheme = false },
                onSave = { name ->
                    val snapshot = SavedThemes.fromSection(
                        name, scopedSection, settings
                    )
                    val existing = savedThemes.firstOrNull {
                        it.name.equals(snapshot.name, ignoreCase = true)
                    }
                    val record = if (existing != null) {
                        snapshot.copy(
                            id = existing.id,
                            createdAt = existing.createdAt
                        )
                    } else {
                        snapshot
                    }
                    savedThemes = SavedThemes.upsert(context, record)
                    themeStatus = context.getString(
                        R.string.b8_theme_saved, record.name
                    )
                    savingTheme = false
                }
            )
        }
        // 1.9.28 scoped: preset gallery + custom font for this section.
        ThemePresetGallerySection(settings, set, scopedSection)
        CustomFontSection(settings, set, scopedSection)
        return
    }
}

/**
 * The hand theme editor (old Theme Manager body). [full] adds
 * density, per-section themes, saved themes and custom fonts for
 * the global Manual theme; a slot's manual theme edits only the
 * base fields, so it cannot touch global sections by accident.
 * The caller binds [settings]/[set] to the snapshot being edited.
 */
@Composable
private fun ManualThemeEditor(
    settings: Settings,
    set: ((Settings) -> Settings) -> Unit,
    full: Boolean
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var savedThemes by remember { mutableStateOf(SavedThemes.all(context)) }
    var themeStatus by remember { mutableStateOf<String?>(null) }
    var savingTheme by remember { mutableStateOf(false) }
    var exportingTheme by remember { mutableStateOf<SavedThemes.SavedTheme?>(null) }
    var section by remember { mutableStateOf("contacts") }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        val theme = exportingTheme
        exportingTheme = null
        if (uri != null && theme != null) {
            scope.launch {
                themeStatus = try {
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openOutputStream(uri)?.use {
                            it.write(
                                SavedThemes.exportJson(theme)
                                    .toByteArray(Charsets.UTF_8)
                            )
                        } ?: throw IllegalStateException("no stream")
                    }
                    context.getString(R.string.b7_theme_exported)
                } catch (t: Throwable) {
                    context.getString(R.string.b7_theme_export_failed)
                }
            }
        }
    }
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val imported = try {
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openInputStream(uri)?.use {
                            it.readBytes().toString(Charsets.UTF_8)
                        }
                    }?.let { SavedThemes.decodeExport(it) }
                } catch (t: Throwable) {
                    null
                }
                if (imported == null) {
                    themeStatus = context.getString(R.string.b8_theme_import_failed)
                } else {
                    // Same name replaces the older save instead of piling up.
                    val existing = savedThemes.firstOrNull {
                        it.name.equals(imported.name, ignoreCase = true)
                    }
                    val record = if (existing != null) {
                        imported.copy(
                            id = existing.id,
                            createdAt = existing.createdAt,
                            updatedAt = System.currentTimeMillis()
                        )
                    } else {
                        imported.copy(
                            id = java.util.UUID.randomUUID().toString(),
                            updatedAt = System.currentTimeMillis()
                        )
                    }
                    savedThemes = SavedThemes.upsert(context, record)
                    themeStatus = context.getString(
                        R.string.b8_theme_imported, record.name
                    )
                }
            }
        }
    }

    SectionCard {
        ManagerTitle(R.string.s18_theme_title)
        ManagerBody(R.string.s18_theme_body)
        Text(
            stringResource(R.string.s18_theme_presets),
            style = MaterialTheme.typography.bodyMedium
        )
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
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
        Spacer(Modifier.size(12.dp))
        Text(
            stringResource(R.string.s18_theme_builder),
            style = MaterialTheme.typography.bodyMedium
        )
        ColorPickerField(
            labelRes = R.string.s18_theme_background,
            argb = settings.customThemeBackground,
            onPick = { c -> set { it.copy(theme = Settings.THEME_CUSTOM, customThemeBackground = c) } }
        )
        ColorPickerField(
            labelRes = R.string.s18_theme_surface,
            argb = settings.customThemeSurface,
            onPick = { c -> set { it.copy(theme = Settings.THEME_CUSTOM, customThemeSurface = c) } }
        )
        ColorPickerField(
            labelRes = R.string.s18_theme_text,
            argb = settings.customThemeText,
            onPick = { c -> set { it.copy(theme = Settings.THEME_CUSTOM, customThemeText = c) } }
        )
        ColorPickerField(
            labelRes = R.string.b8_shadow,
            argb = settings.customThemeShadow,
            onPick = { c -> set { it.copy(customThemeShadow = c) } },
            onClear = { set { it.copy(customThemeShadow = 0) } }
        )
        Text(
            stringResource(R.string.b8_shadow_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        ColorPickerField(
            labelRes = R.string.accent,
            argb = settings.customAccent,
            onPick = { c ->
                set { it.copy(accent = Settings.ACCENT_CUSTOM, customAccent = c) }
            }
        )
        Spacer(Modifier.size(12.dp))
        // Font size/style apply on top of every preset (ThemeEngine), so
        // these controls are never dead while a preset is active.
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                stringResource(R.string.b8_font_size),
                style = MaterialTheme.typography.bodyMedium
            )
            Text(
                stringResource(
                    R.string.b8_font_size_value,
                    (ThemeEngine.clampFontScale(settings.fontScale) * 100).toInt()
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary
            )
        }
        Slider(
            value = ThemeEngine.clampFontScale(settings.fontScale),
            onValueChange = { v ->
                set { it.copy(fontScale = ThemeEngine.clampFontScale(v)) }
            },
            valueRange = ThemeEngine.FONT_SCALE_MIN..ThemeEngine.FONT_SCALE_MAX,
            steps = 8
        )
        Text(
            stringResource(R.string.b8_font_style),
            style = MaterialTheme.typography.bodyMedium
        )
        Spacer(Modifier.size(6.dp))
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Settings.FONT_STYLES.forEach { style ->
                FilterChip(
                    selected = settings.fontStyle == style,
                    onClick = { set { it.copy(fontStyle = style) } },
                    label = {
                        Text(
                            fontStyleLabel(style),
                            fontFamily = lephonoFontFamily(style)
                        )
                    }
                )
            }
        }
        Spacer(Modifier.size(8.dp))
        Text(
            stringResource(R.string.s18_theme_preview),
            style = MaterialTheme.typography.bodyMedium
        )
        Spacer(Modifier.size(6.dp))
        val previewBg = if (settings.customThemeBackground != 0) {
            Color(settings.customThemeBackground)
        } else {
            MaterialTheme.colorScheme.background
        }
        val previewSurface = if (settings.customThemeSurface != 0) {
            Color(settings.customThemeSurface)
        } else {
            MaterialTheme.colorScheme.surface
        }
        val previewText = if (settings.customThemeText != 0) {
            Color(settings.customThemeText)
        } else {
            MaterialTheme.colorScheme.onSurface
        }
        val previewAccent = if (settings.accent == Settings.ACCENT_CUSTOM &&
            settings.customAccent != 0
        ) {
            Color(settings.customAccent)
        } else {
            Accents.getOrElse(settings.accent) { Accents[0] }
        }
        val previewShadow = if (settings.customThemeShadow != 0) {
            Color(settings.customThemeShadow)
        } else {
            Color.Unspecified
        }
        Box(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(previewBg)
                .padding(14.dp)
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .then(
                        if (previewShadow == Color.Unspecified) Modifier
                        else Modifier.shadow(
                            elevation = 8.dp,
                            shape = RoundedCornerShape(12.dp),
                            ambientColor = previewShadow,
                            spotColor = previewShadow
                        )
                    )
                    .clip(RoundedCornerShape(12.dp))
                    .background(previewSurface)
                    .padding(14.dp)
            ) {
                Text(
                    stringResource(R.string.app_name),
                    style = MaterialTheme.typography.titleMedium,
                    color = previewText
                )
                Text(
                    stringResource(R.string.s18_theme_preview_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = previewText
                )
                Spacer(Modifier.size(10.dp))
                Box(
                    Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .background(previewAccent)
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    Text(
                        stringResource(R.string.s18_theme_apply_custom),
                        style = MaterialTheme.typography.labelLarge,
                        color = if (previewAccent.luminance() <= 0.5f) {
                            Color.White
                        } else {
                            Color(0xFF06121C)
                        }
                    )
                }
            }
        }
        Spacer(Modifier.size(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { set { it.copy(theme = Settings.THEME_CUSTOM) } }) {
                Text(stringResource(R.string.s18_theme_apply_custom))
            }
            TextButton(onClick = {
                set {
                    it.copy(
                        customThemeBackground = 0,
                        customThemeSurface = 0,
                        customThemeText = 0,
                        customThemeShadow = 0,
                        fontScale = 1f,
                        fontStyle = Settings.FONT_DEFAULT
                    )
                }
            }) {
                Text(stringResource(R.string.s18_theme_reset_custom))
            }
        }
        Spacer(Modifier.size(14.dp))
        Text(
            stringResource(R.string.s18_theme_accent_palette),
            style = MaterialTheme.typography.bodyMedium
        )
        Spacer(Modifier.size(6.dp))
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Settings.ACCENT_PRESET_INDICES.forEach { i ->
                AccentSwatch(
                    color = Accents[i],
                    selected = settings.accent == i,
                    onClick = { set { it.copy(accent = i) } }
                )
            }
            FilterChip(
                selected = settings.accent == Settings.ACCENT_CUSTOM,
                onClick = { set { it.copy(accent = Settings.ACCENT_CUSTOM) } },
                label = { Text(stringResource(R.string.accent_custom)) }
            )
        }

        if (full) {
        // Density is appearance, so it is edited here with the rest of
        // the theme (item 14) instead of in the App group.
        Spacer(Modifier.size(18.dp))
        Text(
            stringResource(R.string.density),
            style = MaterialTheme.typography.bodyMedium
        )
        Spacer(Modifier.size(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                "compact" to R.string.density_compact,
                "comfortable" to R.string.density_comfortable,
                "large" to R.string.density_large
            ).forEach { (key, label) ->
                FilterChip(
                    selected = settings.density == key,
                    onClick = { set { it.copy(density = key) } },
                    label = { Text(stringResource(label)) }
                )
            }
        }

        // ---- Per-section overrides (spec §11.2) ----
        Spacer(Modifier.size(18.dp))
        Text(
            stringResource(R.string.b8_section_themes),
            style = MaterialTheme.typography.bodyMedium
        )
        Text(
            stringResource(R.string.b8_section_body),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.size(8.dp))
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ThemeEngine.SECTIONS.forEach { key ->
                FilterChip(
                    selected = section == key,
                    onClick = { section = key },
                    label = { Text(tabLabel(key)) }
                )
            }
        }
        Spacer(Modifier.size(8.dp))
        SectionThemeEditor(section, settings, set)

        // ---- Saved themes (spec §11.3; also in Memory Management) ----
        Spacer(Modifier.size(18.dp))
        Text(
            stringResource(R.string.b8_saved_themes),
            style = MaterialTheme.typography.bodyMedium
        )
        Spacer(Modifier.size(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { savingTheme = true }) {
                Text(stringResource(R.string.b8_save_theme))
            }
            OutlinedButton(onClick = {
                importLauncher.launch(arrayOf("*/*"))
            }) {
                Text(stringResource(R.string.b8_import_theme))
            }
        }
        if (savedThemes.isEmpty()) {
            Spacer(Modifier.size(8.dp))
            Text(
                stringResource(R.string.b7_themes_empty),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        savedThemes.forEach { theme ->
            Spacer(Modifier.size(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        theme.name,
                        style = MaterialTheme.typography.bodyLarge
                    )
                    Text(
                        themeName(theme.theme),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Button(onClick = {
                    set { SavedThemes.appliedTo(theme, it) }
                    themeStatus = context.getString(
                        R.string.b7_theme_applied, theme.name
                    )
                }) {
                    Text(stringResource(R.string.b7_theme_apply))
                }
                OutlinedButton(onClick = {
                    exportingTheme = theme
                    exportLauncher.launch(SavedThemes.exportFileName(theme))
                }) {
                    Text(stringResource(R.string.b7_theme_export))
                }
                TextButton(onClick = {
                    savedThemes = SavedThemes.delete(context, theme.id)
                }) {
                    Text(stringResource(R.string.delete))
                }
            }
        }
        if (themeStatus != null) {
            Spacer(Modifier.size(8.dp))
            Text(
                themeStatus ?: "",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary
            )
        }
        }
    }

    if (full) {
        CustomFontSection(settings, set)
    }

    if (savingTheme) {
        SaveThemeDialog(
            onDismiss = { savingTheme = false },
            onSave = { name ->
                val snapshot = SavedThemes.fromSettings(name, settings)
                val existing = savedThemes.firstOrNull {
                    it.name.equals(snapshot.name, ignoreCase = true)
                }
                val record = if (existing != null) {
                    snapshot.copy(
                        id = existing.id,
                        createdAt = existing.createdAt
                    )
                } else {
                    snapshot
                }
                savedThemes = SavedThemes.upsert(context, record)
                themeStatus = context.getString(
                    R.string.b8_theme_saved, record.name
                )
                savingTheme = false
            }
        )
    }
}

@Composable
private fun ColorPickerField(
    labelRes: Int,
    argb: Int,
    onPick: (Int) -> Unit,
    onClear: (() -> Unit)? = null
) {
    // Keyed on argb: an unkeyed remember kept the first hex forever, so
    // swatch picks and resets never showed in the field (Batch 8 audit).
    var hexText by remember(argb) {
        mutableStateOf(if (argb != 0) AccentColor.formatHex(argb) else "")
    }
    var hexError by remember { mutableStateOf(false) }
    Spacer(Modifier.size(8.dp))
    Text(stringResource(labelRes), style = MaterialTheme.typography.bodySmall)
    Spacer(Modifier.size(4.dp))
    Row(
        Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        (ThemeBuilderSwatches + Accents.map { it.toArgb() }).distinct().forEach { swatch ->
            AccentSwatch(
                color = Color(swatch),
                selected = argb == swatch,
                onClick = { onPick(swatch) }
            )
        }
    }
    Spacer(Modifier.size(6.dp))
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        androidx.compose.material3.OutlinedTextField(
            value = hexText,
            onValueChange = { v ->
                hexText = v; hexError = false
                // Live preview: a complete valid hex applies at once instead
                // of waiting for Apply (which read as "colour doesn't work").
                AccentColor.parseHex(v)?.let { onPick(it) }
            },
            singleLine = true,
            isError = hexError,
            modifier = Modifier.weight(1f),
            placeholder = { Text(stringResource(R.string.accent_custom_hint)) }
        )
        Button(onClick = {
            val parsed = AccentColor.parseHex(hexText)
            if (parsed == null) hexError = true else onPick(parsed)
        }) {
            Text(stringResource(R.string.accent_apply))
        }
        if (onClear != null && argb != 0) {
            TextButton(onClick = onClear) {
                Text(stringResource(R.string.b8_inherit))
            }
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

// ---- Icon style packs -----------------------------------------------------------------

@Composable
private fun iconChoiceLabel(choice: String): String = stringResource(
    when (choice) {
        "person" -> R.string.s18_icon_person
        "person_hair" -> R.string.b9_icon_person_hair
        "person_phone" -> R.string.b9_icon_person_phone
        "call" -> R.string.s18_icon_call
        "dialpad" -> R.string.b9_icon_dialpad
        "phone_wave" -> R.string.b9_icon_phone_wave
        "mail" -> R.string.s18_icon_mail
        "mail_open" -> R.string.b9_icon_mail_open
        "mail_half" -> R.string.b9_icon_mail_half
        "chat" -> R.string.b9_icon_chat
        "list" -> R.string.s18_icon_list
        "clock" -> R.string.b9_icon_clock
        "history" -> R.string.b9_icon_history
        "star" -> R.string.s18_icon_star
        "search" -> R.string.s18_icon_search
        "lock" -> R.string.s18_icon_lock
        "settings" -> R.string.s18_icon_settings
        "note" -> R.string.tab_notes
        "note_page" -> R.string.b9_icon_note_page
        "note_sticky" -> R.string.b9_icon_note_sticky
        else -> R.string.s18_icon_default
    }
)

@Composable
private fun IconManager(settings: Settings, set: ((Settings) -> Settings) -> Unit) {
    SectionCard {
        ManagerTitle(R.string.s18_icons_title)
        ManagerBody(R.string.s18_icons_body)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                Settings.ICON_FILLED to R.string.s18_icon_filled,
                Settings.ICON_OUTLINE to R.string.s18_icon_outline,
                Settings.ICON_ROUNDED to R.string.s18_icon_rounded
            ).forEach { (style, labelRes) ->
                FilterChip(
                    selected = settings.iconStyle == style,
                    onClick = { set { it.copy(iconStyle = style) } },
                    label = { Text(stringResource(labelRes)) }
                )
            }
        }
        Spacer(Modifier.size(10.dp))
        // Live preview of both states exactly as the bottom bar draws
        // them: selected on top, unselected below (Batch 9).
        val fillTint = if (settings.iconFillColor != 0) {
            Color(settings.iconFillColor)
        } else {
            MaterialTheme.colorScheme.primary
        }
        Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            Settings.TABS.forEach { tab ->
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    val selectedState = com.lephono.bisto.core.IconSystem.resolveState(
                        settings.iconStyle, settings.iconStateMode, selected = true
                    )
                    val unselectedState = com.lephono.bisto.core.IconSystem.resolveState(
                        settings.iconStyle, settings.iconStateMode, selected = false
                    )
                    Icon(
                        lephonoTabIcon(tab, selectedState.style, settings.tabIcons[tab]),
                        contentDescription = null,
                        tint = fillTint
                    )
                    Spacer(Modifier.size(4.dp))
                    Icon(
                        lephonoTabIcon(tab, unselectedState.style, settings.tabIcons[tab]),
                        contentDescription = null,
                        tint = when (unselectedState.tint) {
                            com.lephono.bisto.core.IconSystem.TintRole.FILL -> fillTint
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                    Text(
                        tabLabel(tab),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        Spacer(Modifier.size(14.dp))
        Text(
            stringResource(R.string.b9_icon_state_mode),
            style = MaterialTheme.typography.bodyMedium
        )
        Text(
            stringResource(R.string.b9_icon_state_mode_body),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.size(6.dp))
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf(
                Settings.ICON_STATE_CONTRAST to R.string.b9_icon_state_contrast,
                Settings.ICON_STATE_CLASSIC to R.string.b9_icon_state_classic,
                Settings.ICON_STATE_UNIFORM to R.string.b9_icon_state_uniform
            ).forEach { (mode, labelRes) ->
                FilterChip(
                    selected = settings.iconStateMode == mode,
                    onClick = { set { it.copy(iconStateMode = mode) } },
                    label = { Text(stringResource(labelRes)) }
                )
            }
        }
        ColorPickerField(
            labelRes = R.string.b9_icon_fill_colour,
            argb = settings.iconFillColor,
            onPick = { picked -> set { it.copy(iconFillColor = picked) } },
            onClear = { set { it.copy(iconFillColor = 0) } }
        )
        Text(
            stringResource(R.string.b9_icon_fill_colour_body),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.size(14.dp))
        Text(
            stringResource(R.string.s18_icons_per_tab),
            style = MaterialTheme.typography.bodyMedium
        )
        Settings.TABS.forEach { tab ->
            Spacer(Modifier.size(8.dp))
            Text(tabLabel(tab), style = MaterialTheme.typography.bodySmall)
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                com.lephono.bisto.core.IconSystem.choicesForTab(tab).forEach { choice ->
                    val selected = (settings.tabIcons[tab] ?: "default") == choice
                    FilterChip(
                        selected = selected,
                        onClick = {
                            set { st ->
                                st.copy(
                                    tabIcons = if (choice == "default") st.tabIcons - tab
                                    else st.tabIcons + (tab to choice)
                                )
                            }
                        },
                        label = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    lephonoTabIcon(tab, settings.iconStyle, choice),
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.size(4.dp))
                                Text(iconChoiceLabel(choice))
                            }
                        }
                    )
                }
            }
        }
        Spacer(Modifier.size(10.dp))
        TextButton(
            onClick = {
                set {
                    it.copy(
                        tabIcons = emptyMap(),
                        iconFillColor = 0,
                        iconStateMode = Settings.ICON_STATE_CONTRAST
                    )
                }
            }
        ) {
            Text(stringResource(R.string.s18_icons_reset))
        }
    }
}

// ---- Backup Manager ---------------------------------------------------------------------

/**
 * Item 12: show/hide the Copy / Select all / Paste row under the
 * dialpad entry, in its own screen. Hiding it leaves system text
 * selection on the entry field untouched.
 */
@Composable
private fun DialpadToolbarManager(
    settings: Settings,
    set: ((Settings) -> Settings) -> Unit
) {
    SectionCard {
        ManagerTitle(R.string.ft12_dialpad_toolbar_title)
        ManagerBody(R.string.ft12_dialpad_toolbar_body)
        ToggleRow(
            titleRes = R.string.ft12_dialpad_toolbar_toggle,
            checked = settings.showDialpadEditToolbar
        ) { v -> set { it.copy(showDialpadEditToolbar = v) } }
    }
}

/**
 * Item 17: the one place speed-dial numbers are edited (keys 1-9, long
 * press on the dialpad). Reached from Phone settings; no copy of these
 * fields lives anywhere else. Since 1.9.24 item 3 the show/hide strip
 * toggle (item 12) also lives here, as the canonical place for it —
 * UI only: hiding never clears slots and long-pressing a dialpad digit
 * keeps working (PhoneScreen gates only the strip).
 */
@Composable
private fun SpeedDialManager(
    model: AppModel,
    settings: Settings,
    set: ((Settings) -> Settings) -> Unit
) {
    val context = LocalContext.current
    var pickerSlot by remember { mutableStateOf<String?>(null) }
    var numberChoice by remember {
        mutableStateOf<Pair<String, com.lephono.bisto.core.Contact>?>(null)
    }
    var status by remember { mutableStateOf<String?>(null) }

    fun put(slot: String, value: String) {
        set { st ->
            st.copy(
                speedDial = com.lephono.bisto.core.SpeedDial
                    .withSlot(st.speedDial, slot, value)
            )
        }
    }

    SectionCard {
        ManagerTitle(R.string.speed_dial)
        ManagerBody(R.string.speed_dial_body)
        ToggleRow(
            titleRes = R.string.ft12_show_speed_dial_toggle,
            checked = settings.showSpeedDialStrip
        ) { v -> set { it.copy(showSpeedDialStrip = v) } }
        ManagerBody(R.string.ft12_show_speed_dial_body)
        // Nine slots, empty by default (item 7). Each slot: edit the
        // number/USSD code, pick a person, tap to call/run, or clear.
        // Every change persists immediately through Settings/Prefs.
        for (slot in com.lephono.bisto.core.SpeedDial.SLOTS) {
            val value = settings.speedDial[slot] ?: ""
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    if (settings.arabicDigits) {
                        com.lephono.bisto.ui.toArabicDigits(slot)
                    } else {
                        slot
                    },
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.width(30.dp)
                )
                OutlinedTextField(
                    value = value,
                    onValueChange = { v -> put(slot, v) },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                    placeholder = { Text(stringResource(R.string.code_value)) },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Phone
                    )
                )
                IconButton(onClick = { pickerSlot = slot }) {
                    Icon(
                        lephonoTabIcon("contacts", settings.iconStyle, "person"),
                        contentDescription = stringResource(
                            R.string.speed_dial_pick_contact, slot
                        )
                    )
                }
                IconButton(
                    enabled = value.isNotBlank(),
                    onClick = {
                        when (
                            com.lephono.bisto.core.SpeedDial.actionFor(value)
                        ) {
                            com.lephono.bisto.core.SpeedDial.Action.USSD -> {
                                val code = com.lephono.bisto.core.Phones
                                    .ussdCode(value)
                                if (code != null) {
                                    status = context.getString(
                                        R.string.speed_dial_ussd_sent, code
                                    )
                                    Ussd.send(context, code, null) { result ->
                                        status = when (result) {
                                            is Ussd.Result.Response ->
                                                result.text
                                            // Auto, no reliable SIM:
                                            // name it, never dial (1.5).
                                            Ussd.Result.NeedsSimChoice ->
                                                context.getString(
                                                    R.string.ussd_choose_sim_body
                                                )
                                            else -> context.getString(
                                                R.string.ussd_failed
                                            )
                                        }
                                    }
                                }
                            }
                            com.lephono.bisto.core.SpeedDial.Action.CALL ->
                                com.lephono.bisto.platform.Dialer
                                    .place(context, value)
                            com.lephono.bisto.core.SpeedDial.Action.INVALID_CODE ->
                                status = context.getString(
                                    R.string.speed_dial_invalid
                                )
                            com.lephono.bisto.core.SpeedDial.Action.EMPTY ->
                                status = context.getString(
                                    R.string.speed_dial_unset, slot
                                )
                        }
                    }
                ) {
                    Icon(
                        lephonoActionIcon("call"),
                        contentDescription = stringResource(
                            R.string.speed_dial_tap_slot, slot
                        )
                    )
                }
                IconButton(
                    enabled = value.isNotBlank(),
                    onClick = { put(slot, "") }
                ) {
                    Icon(
                        lephonoActionIcon("delete"),
                        contentDescription = stringResource(
                            R.string.speed_dial_clear_slot, slot
                        )
                    )
                }
            }
            val who = if (value.isBlank()) {
                null
            } else {
                model.nameFor(value)
            }
            if (who != null) {
                Text(
                    who,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 30.dp)
                )
            }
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

    pickerSlot?.let { slot ->
        com.lephono.bisto.ui.ContactPickerDialog(
            contacts = model.contacts.collectAsState().value
                .filter { it.numbers.isNotEmpty() },
            title = stringResource(R.string.speed_dial_pick_contact, slot),
            onPick = { contact ->
                pickerSlot = null
                if (contact != null) {
                    if (contact.numbers.size > 1) {
                        numberChoice = slot to contact
                    } else {
                        contact.primary?.let { put(slot, it.number) }
                    }
                }
            },
            onDismiss = { pickerSlot = null }
        )
    }
    numberChoice?.let { (slot, contact) ->
        AlertDialog(
            onDismissRequest = { numberChoice = null },
            title = { Text(contact.name) },
            text = {
                Column {
                    contact.numbers.forEach { row ->
                        TextButton(onClick = {
                            put(slot, row.number)
                            numberChoice = null
                        }) {
                            Text(
                                listOf(row.label, row.number)
                                    .filter { it.isNotBlank() }
                                    .joinToString(" · ")
                            )
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { numberChoice = null }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }
}

private fun backupSectionTitleRes(kind: Backup.SectionKind): Int = when (kind) {
    Backup.SectionKind.GRAPH -> R.string.bk6_section_graph
    Backup.SectionKind.TREE -> R.string.bk6_section_tree
    Backup.SectionKind.CONTACTS -> R.string.bk6_section_contacts
    Backup.SectionKind.THEMES -> R.string.bk6_section_themes
    Backup.SectionKind.MESSAGES -> R.string.bk6_section_messages
    Backup.SectionKind.NOTES -> R.string.bk6_section_notes
    Backup.SectionKind.APP_SETTINGS -> R.string.bk6_section_app_settings
    Backup.SectionKind.RECENTS -> R.string.bk6_section_recents
}

private fun backupSectionBodyRes(kind: Backup.SectionKind): Int = when (kind) {
    Backup.SectionKind.GRAPH -> R.string.bk6_section_graph_body
    Backup.SectionKind.TREE -> R.string.bk6_section_tree_body
    Backup.SectionKind.CONTACTS -> R.string.bk6_section_contacts_body
    Backup.SectionKind.THEMES -> R.string.bk6_section_themes_body
    Backup.SectionKind.MESSAGES -> R.string.bk6_section_messages_body
    Backup.SectionKind.NOTES -> R.string.bk6_section_notes_body
    Backup.SectionKind.APP_SETTINGS -> R.string.bk6_section_app_settings_body
    Backup.SectionKind.RECENTS -> R.string.bk6_section_recents_body
}

/**
 * App backup (item 6): full backup/restore plus eight sections —
 * Graph / Tree / Contacts / Themes / Messages / Notes / App
 * settings / Recents — each with its own export and import. A
 * section import accepts a section file or an old full backup and
 * applies only that section's slice; the full restore picks from
 * the same eight sections. Backup is local only (item 1.3 removed
 * Google Drive completely); old backup files still restore here.
 */
@Composable
private fun BackupManager(
    model: AppModel,
    settings: Settings,
    // 1.9.30: null = section hub; otherwise one section screen
    // (complete/themes/app/phone/contacts/messages/notes), each
    // holding only its own items, like the main Settings groups.
    part: String?,
    onOpenManager: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<String?>(null) }
    var statusScheduled by remember { mutableStateOf<String?>(null) }
    var pendingRestore by remember { mutableStateOf<Backup.Restored?>(null) }
    var selectedKinds by remember {
        mutableStateOf(Backup.SectionKind.entries.toSet())
    }
    var pendingSection by remember {
        mutableStateOf<Pair<Backup.SectionKind, Backup.Restored>?>(null)
    }
    var exportKind by remember { mutableStateOf(Backup.SectionKind.GRAPH) }
    var importKind by remember { mutableStateOf(Backup.SectionKind.GRAPH) }
    var applying by remember { mutableStateOf(false) }
    // 1.9.28 backup encryption / secrets / verify state.
    var exportOptions by remember {
        mutableStateOf(Backup.ExportOptions())
    }
    var showEncryptDialog by remember { mutableStateOf(false) }
    var showPlainSecretsDialog by remember { mutableStateOf(false) }
    var pendingEncrypted by remember {
        mutableStateOf<Pair<String, Backup.SectionKind?>?>(null)
    }
    var pendingPlainSecrets by remember {
        mutableStateOf<Pair<Backup.Restored, Backup.SectionKind?>?>(null)
    }
    var pendingAllowSecrets by remember { mutableStateOf(false) }
    var keepCount by remember {
        mutableStateOf(ScheduledBackup.keepCount(context))
    }

    val prefs = remember { Prefs(context) }
    var folderUri by remember { mutableStateOf(prefs.backupFolderUri()) }
    var scheduledEnabled by remember { mutableStateOf(prefs.scheduledBackupEnabled()) }
    var intervalDays by remember { mutableStateOf(prefs.scheduledBackupIntervalDays()) }
    var scheduleTick by remember { mutableStateOf(0) }

    fun showPending(restored: Backup.Restored) {
        pendingRestore = restored
        selectedKinds = Backup.SectionKind.entries
            .filter { Backup.hasSectionData(it, restored) }.toSet()
        status = null
    }

    /** Route a parsed backup to full preview or one section. */
    fun routeParsed(restored: Backup.Restored, kind: Backup.SectionKind?) {
        if (kind == null) {
            showPending(restored)
        } else if (!Backup.hasSectionData(kind, restored)) {
            status = context.getString(
                R.string.bk6_import_no_data,
                context.getString(backupSectionTitleRes(kind))
            )
            pendingSection = null
        } else {
            pendingSection = kind to Backup.sliceForSection(kind, restored)
            status = null
        }
    }

    /**
     * Import gate (1.9.28): encrypted files ask for the password,
     * checksum mismatches are refused, plaintext secrets need an
     * explicit confirmation before they may be restored.
     */
    fun handleImportText(text: String, kind: Backup.SectionKind?) {
        pendingAllowSecrets = false
        if (Backup.isEncrypted(text)) {
            pendingEncrypted = text to kind
            return
        }
        if (Backup.checksumState(text) == Backup.Checksum.MISMATCH) {
            status = context.getString(R.string.i28b_checksum_mismatch)
            pendingRestore = null
            pendingSection = null
            return
        }
        val restored = Backup.parse(text)
        if (restored.isEmpty) {
            status = context.getString(
                when (Backup.inspect(text)) {
                    Backup.Inspection.TOO_NEW -> R.string.backup_too_new
                    Backup.Inspection.NOT_A_BACKUP,
                    Backup.Inspection.EMPTY ->
                        R.string.backup_not_importable
                    Backup.Inspection.OK -> R.string.backup_failed
                }
            )
            pendingRestore = null
            pendingSection = null
            return
        }
        if (restored.secrets?.isEmpty == false && !restored.fromEncrypted) {
            pendingPlainSecrets = restored to kind
            return
        }
        routeParsed(restored, kind)
    }

    fun writeExport(
        uri: android.net.Uri,
        options: Backup.ExportOptions,
        produce: () -> String
    ) {
        scope.launch {
            status = try {
                val text = withContext(Dispatchers.IO) { produce() }
                // Verify before write (item 38): test-read the exact
                // bytes; a backup that does not verify is not written.
                val verification = withContext(Dispatchers.IO) {
                    Backup.verify(text, options.password)
                }
                if (!verification.ok) {
                    context.getString(R.string.i28b_verify_failed)
                } else {
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openOutputStream(uri)
                            ?.use { out ->
                                out.write(text.toByteArray(Charsets.UTF_8))
                            } ?: throw IllegalStateException("no output stream")
                    }
                    context.getString(R.string.backup_done)
                }
            } catch (t: Throwable) {
                context.getString(R.string.backup_failed)
            } finally {
                exportOptions = Backup.ExportOptions()
            }
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            val options = exportOptions
            writeExport(uri, options) {
                Backup.collectFull(context, settings, options)
            }
        }
    }

    val sectionExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            val kind = exportKind
            // Section exports stay plain and secret-free.
            writeExport(uri, Backup.ExportOptions()) {
                Backup.collectSection(context, settings, kind)
            }
        }
    }

    val restoreLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                try {
                    val text = withContext(Dispatchers.IO) {
                        context.contentResolver.openInputStream(uri)
                            ?.bufferedReader()?.use { it.readText() } ?: ""
                    }
                    handleImportText(text, null)
                } catch (t: Throwable) {
                    status = context.getString(R.string.backup_failed)
                }
            }
        }
    }

    val sectionImportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val kind = importKind
            scope.launch {
                try {
                    val text = withContext(Dispatchers.IO) {
                        context.contentResolver.openInputStream(uri)
                            ?.bufferedReader()?.use { it.readText() } ?: ""
                    }
                    handleImportText(text, kind)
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
                    val text = withContext(Dispatchers.IO) {
                        context.contentResolver.openInputStream(uri)
                            ?.bufferedReader()?.use { it.readText() } ?: ""
                    }
                    val count = withContext(Dispatchers.IO) { model.importContacts(text) }
                    status = if (count > 0) context.getString(R.string.import_done)
                    else context.getString(R.string.backup_failed)
                } catch (t: Throwable) {
                    status = context.getString(R.string.backup_failed)
                }
            }
        }
    }

    val folderLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or
                        Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            } catch (t: Throwable) {
            }
            prefs.setBackupFolderUri(uri.toString())
            folderUri = uri.toString()
            ScheduledBackup.schedule(context)
            scheduleTick++
        }
    }

    if (part == null) {
        SectionCard {
            ManagerTitle(R.string.s18_backup_title)
            ManagerBody(R.string.i28b_backup_body)
            ManagerNavRow(
                R.string.i30_backup_complete,
                R.string.i30_backup_complete_summary
            ) { onOpenManager("backup-complete") }
            HorizontalDivider()
            ManagerNavRow(
                R.string.bk6_section_themes,
                R.string.bk6_section_themes_body
            ) { onOpenManager("backup-themes") }
            HorizontalDivider()
            ManagerNavRow(
                R.string.settings_app,
                R.string.i30_backup_app_summary
            ) { onOpenManager("backup-app") }
            HorizontalDivider()
            ManagerNavRow(
                R.string.settings_phone,
                R.string.i30_backup_phone_summary
            ) { onOpenManager("backup-phone") }
            HorizontalDivider()
            ManagerNavRow(
                R.string.settings_contacts,
                R.string.i30_backup_contacts_summary
            ) { onOpenManager("backup-contacts") }
            HorizontalDivider()
            ManagerNavRow(
                R.string.settings_messages,
                R.string.bk6_section_messages_body
            ) { onOpenManager("backup-messages") }
            HorizontalDivider()
            ManagerNavRow(
                R.string.tab_notes,
                R.string.bk6_section_notes_body
            ) { onOpenManager("backup-notes") }
        }
        return
    }

    val partKinds: List<Backup.SectionKind> = when (part) {
        "themes" -> listOf(Backup.SectionKind.THEMES)
        "app" -> listOf(Backup.SectionKind.APP_SETTINGS)
        "phone" -> listOf(Backup.SectionKind.RECENTS)
        "contacts" -> listOf(
            Backup.SectionKind.CONTACTS,
            Backup.SectionKind.GRAPH,
            Backup.SectionKind.TREE
        )
        "messages" -> listOf(Backup.SectionKind.MESSAGES)
        "notes" -> listOf(Backup.SectionKind.NOTES)
        else -> emptyList()
    }

    if (part == "complete") {
    SectionCard {
        ManagerTitle(R.string.backup)
        ManagerBody(R.string.backup_body)
        ManagerNavRow(titleRes = R.string.s18_backup_export_full) {
            exportOptions = Backup.ExportOptions()
            exportLauncher.launch("lephono-backup.json")
        }
        HorizontalDivider()
        ManagerNavRow(titleRes = R.string.i28b_export_encrypted_row) {
            showEncryptDialog = true
        }
        HorizontalDivider()
        ManagerNavRow(titleRes = R.string.i28b_export_plain_secrets_row) {
            showPlainSecretsDialog = true
        }
        HorizontalDivider()
        ManagerNavRow(titleRes = R.string.s18_backup_restore_pick) {
            restoreLauncher.launch(com.lephono.bisto.core.ContactTransfer.BACKUP_MIMES)
        }

        val pending = pendingRestore
        if (pending != null) {
            Spacer(Modifier.size(14.dp))
            Text(
                stringResource(R.string.s18_backup_restore_choose),
                style = MaterialTheme.typography.bodyMedium
            )
            for (kind in Backup.SectionKind.entries) {
                val count = Backup.sectionCount(kind, pending)
                RestoreCheckRow(
                    label = stringResource(
                        R.string.bk6_section_count,
                        stringResource(backupSectionTitleRes(kind)),
                        count
                    ),
                    checked = kind in selectedKinds,
                    enabled = count > 0,
                    onChange = { checked ->
                        selectedKinds = if (checked) {
                            selectedKinds + kind
                        } else {
                            selectedKinds - kind
                        }
                    }
                )
            }
            ManagerBody(R.string.s18_backup_messages_note)
            if (pendingAllowSecrets &&
                pending.secrets?.isEmpty == false
            ) {
                ManagerBody(R.string.i28b_restore_secrets_note)
            }
            Button(
                onClick = {
                    if (!applying && selectedKinds.isNotEmpty()) {
                        applying = true
                        val kinds = selectedKinds
                        scope.launch {
                            try {
                                val applied = withContext(Dispatchers.IO) {
                                    Backup.applySelective(
                                        context = context,
                                        restored = Backup.mergeSlices(
                                            kinds.map {
                                                Backup.sliceForSection(it, pending)
                                            }
                                        ),
                                        selection =
                                            Backup.selectionForSections(kinds),
                                        applySettings = { st ->
                                            model.updateSettings { st }
                                        },
                                        currentSettings = settings,
                                        allowSecrets = pendingAllowSecrets
                                    )
                                }
                                model.refreshEverything()
                                status = context.getString(
                                    R.string.s18_backup_restore_summary,
                                    applied.contactsAdded,
                                    applied.messagesAdded,
                                    applied.blocklistAdded,
                                    applied.contactsSkipped,
                                    applied.messagesFailed,
                                    applied.recentsAdded,
                                    applied.recentsSkipped +
                                        applied.recentsFailed
                                )
                                pendingRestore = null
                            } catch (t: Throwable) {
                                status = context.getString(R.string.backup_failed)
                            } finally {
                                applying = false
                            }
                        }
                    }
                },
                enabled = !applying && selectedKinds.isNotEmpty()
            ) {
                Text(stringResource(R.string.s18_backup_apply_restore))
            }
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

    if (partKinds.isNotEmpty()) {
    SectionCard {
        ManagerTitle(R.string.bk6_sections_title)
        ManagerBody(R.string.bk6_sections_body)
        if (status != null) {
            Spacer(Modifier.size(8.dp))
            Text(
                status ?: "",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
    for (kind in partKinds) {
        SectionCard {
            ManagerTitle(backupSectionTitleRes(kind))
            ManagerBody(backupSectionBodyRes(kind))
            ManagerNavRow(
                titleRes = R.string.bk6_export_section,
                titleArg = stringResource(backupSectionTitleRes(kind))
            ) {
                exportKind = kind
                sectionExportLauncher.launch(kind.fileName)
            }
            HorizontalDivider()
            ManagerNavRow(
                titleRes = R.string.bk6_import_section,
                titleArg = stringResource(backupSectionTitleRes(kind))
            ) {
                importKind = kind
                sectionImportLauncher.launch(
                    com.lephono.bisto.core.ContactTransfer.BACKUP_MIMES
                )
            }
        }
    }

    if (part == "contacts") {
        SectionCard {
            ManagerTitle(R.string.import_contacts)
            ManagerBody(R.string.i30_backup_import_contacts_body)
            ManagerNavRow(titleRes = R.string.import_contacts) {
                importLauncher.launch(
                    com.lephono.bisto.core.ContactTransfer.VCF_MIMES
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
    }

    val sectionPending = pendingSection
    if (sectionPending != null) {
        val (kind, slice) = sectionPending
        AlertDialog(
            onDismissRequest = { pendingSection = null },
            title = {
                Text(
                    stringResource(
                        R.string.bk6_import_confirm_title,
                        stringResource(backupSectionTitleRes(kind))
                    )
                )
            },
            text = {
                Text(
                    stringResource(
                        R.string.bk6_import_confirm_body,
                        Backup.sectionCount(kind, slice)
                    )
                )
            },
            confirmButton = {
                TextButton(
                    enabled = !applying,
                    onClick = {
                        applying = true
                        scope.launch {
                            try {
                                val applied = withContext(Dispatchers.IO) {
                                    Backup.applySelective(
                                        context = context,
                                        restored = slice,
                                        selection =
                                            Backup.selectionForSection(kind),
                                        applySettings = { st ->
                                            model.updateSettings { st }
                                        },
                                        currentSettings = settings,
                                        allowSecrets = pendingAllowSecrets
                                    )
                                }
                                model.refreshEverything()
                                val appliedCount = applied.contactsAdded +
                                    applied.messagesAdded +
                                    applied.blocklistAdded +
                                    applied.tagsAdded + applied.notesAdded +
                                    applied.simsApplied +
                                    applied.messageMetaApplied +
                                    applied.treesApplied +
                                    applied.draftsApplied +
                                    applied.appDataApplied +
                                    applied.recentsAdded +
                                    (if (applied.settingsApplied) 1 else 0)
                                status = context.getString(
                                    R.string.bk6_import_done,
                                    context.getString(
                                        backupSectionTitleRes(kind)
                                    ),
                                    appliedCount,
                                    applied.contactsSkipped +
                                        applied.recentsSkipped,
                                    applied.messagesFailed +
                                        applied.recentsFailed
                                )
                                pendingSection = null
                            } catch (t: Throwable) {
                                status = context.getString(R.string.backup_failed)
                            } finally {
                                applying = false
                            }
                        }
                    }
                ) { Text(stringResource(R.string.bk6_import_section, stringResource(backupSectionTitleRes(kind)))) }
            },
            dismissButton = {
                TextButton(onClick = { pendingSection = null }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    if (part == "app") {
    SectionCard {
        ManagerTitle(R.string.s18_backup_scheduled)
        ManagerBody(R.string.s18_backup_scheduled_body)
        ManagerNavRow(
            titleRes = R.string.s18_backup_choose_folder,
            subtitleRes = if (folderUri != null) {
                R.string.s18_backup_folder_chosen
            } else {
                R.string.s18_backup_folder_none
            }
        ) { folderLauncher.launch(null) }
        HorizontalDivider()
        ToggleRow(
            titleRes = R.string.s18_backup_enable_scheduled,
            checked = scheduledEnabled,
            onChange = { enabled ->
                if (enabled && folderUri == null) {
                    statusScheduled = context.getString(R.string.s18_backup_folder_none)
                } else {
                    scheduledEnabled = enabled
                    prefs.setScheduledBackupEnabled(enabled)
                    ScheduledBackup.schedule(context)
                }
            }
        )
        Text(
            stringResource(R.string.s18_backup_interval),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(1, 7, 14, 30).forEach { days ->
                FilterChip(
                    selected = intervalDays == days,
                    onClick = {
                        intervalDays = days
                        prefs.setScheduledBackupIntervalDays(days)
                        ScheduledBackup.schedule(context)
                    },
                    label = {
                        Text(
                            if (days == 1) stringResource(R.string.s18_backup_interval_day)
                            else stringResource(R.string.s18_backup_interval_days, days)
                        )
                    }
                )
            }
        }
        Spacer(Modifier.size(8.dp))
        Text(
            stringResource(R.string.i28b_keep_backups),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            stringResource(R.string.i28b_keep_backups_body),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(1, 3, 5, 10, 20).forEach { keep ->
                FilterChip(
                    selected = keepCount == keep,
                    onClick = {
                        keepCount = keep
                        ScheduledBackup.setKeepCount(context, keep)
                    },
                    label = {
                        Text(stringResource(R.string.i28b_keep_count, keep))
                    }
                )
            }
        }
        Spacer(Modifier.size(8.dp))
        // scheduleTick read: last-run lines refresh after run/folder change.
        val lastOk = remember(scheduleTick) { prefs.lastBackupSuccessAt() }
        val lastError = remember(scheduleTick) { prefs.lastBackupError() }
        Text(
            stringResource(
                R.string.s18_backup_last_success,
                if (lastOk > 0) formatTime(lastOk)
                else stringResource(R.string.s18_backup_never)
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (lastError != null) {
            Text(
                stringResource(R.string.s18_backup_last_error, lastError),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
        }
        HorizontalDivider()
        ManagerNavRow(
            titleRes = R.string.s18_backup_run_now,
            enabled = folderUri != null
        ) {
            scope.launch {
                val error = withContext(Dispatchers.IO) {
                    ScheduledBackup.runNow(context, notifyOnFailure = false)
                }
                statusScheduled = if (error == null) {
                    context.getString(R.string.backup_done)
                } else {
                    context.getString(R.string.s18_backup_last_error, error)
                }
                scheduleTick++
            }
        }
        if (statusScheduled != null) {
            Spacer(Modifier.size(8.dp))
            Text(
                statusScheduled ?: "",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
    }
    // ---- 1.9.28 backup dialogs ----
    if (showEncryptDialog) {
        var password by remember { mutableStateOf("") }
        var confirm by remember { mutableStateOf("") }
        var error by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { showEncryptDialog = false },
            title = { Text(stringResource(R.string.i28b_encrypt_title)) },
            text = {
                Column {
                    Text(stringResource(R.string.i28b_encrypt_body))
                    Spacer(Modifier.size(8.dp))
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = {
                            Text(stringResource(R.string.i28b_encrypt_password))
                        },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.size(8.dp))
                    OutlinedTextField(
                        value = confirm,
                        onValueChange = { confirm = it },
                        label = {
                            Text(stringResource(R.string.i28b_encrypt_confirm))
                        },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.size(8.dp))
                    Text(
                        stringResource(
                            R.string.i28b_encrypt_forgotten_warning
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                    if (error != null) {
                        Spacer(Modifier.size(8.dp))
                        Text(
                            error ?: "",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    when {
                        password.length < 4 -> error = context.getString(
                            R.string.i28b_encrypt_too_short
                        )
                        password != confirm -> error = context.getString(
                            R.string.i28b_encrypt_mismatch
                        )
                        else -> {
                            exportOptions = Backup.ExportOptions(
                                password = password.toCharArray()
                            )
                            showEncryptDialog = false
                            exportLauncher.launch(
                                "lephono-backup.lephonoenc"
                            )
                        }
                    }
                }) {
                    Text(stringResource(R.string.i28b_encrypt_export))
                }
            },
            dismissButton = {
                TextButton(onClick = { showEncryptDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    if (showPlainSecretsDialog) {
        AlertDialog(
            onDismissRequest = { showPlainSecretsDialog = false },
            title = {
                Text(stringResource(R.string.i28b_plain_secrets_title))
            },
            text = {
                Text(
                    stringResource(R.string.i28b_plain_secrets_warning)
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    exportOptions = Backup.ExportOptions(
                        includeSecretsPlaintextWarned = true
                    )
                    showPlainSecretsDialog = false
                    exportLauncher.launch("lephono-backup.json")
                }) {
                    Text(
                        stringResource(R.string.i28b_plain_secrets_export)
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showPlainSecretsDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    pendingEncrypted?.let { (text, kind) ->
        var password by remember(text) { mutableStateOf("") }
        var error by remember(text) { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { pendingEncrypted = null },
            title = {
                Text(stringResource(R.string.i28b_import_password_title))
            },
            text = {
                Column {
                    Text(
                        stringResource(R.string.i28b_import_password_body)
                    )
                    Spacer(Modifier.size(8.dp))
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = {
                            Text(
                                stringResource(R.string.i28b_encrypt_password)
                            )
                        },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (error != null) {
                        Spacer(Modifier.size(8.dp))
                        Text(
                            error ?: "",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        val opened = withContext(Dispatchers.IO) {
                            Backup.parseEncrypted(
                                text, password.toCharArray()
                            )
                        }
                        when (opened) {
                            is Backup.EncryptedOpen.Ok -> {
                                if (Backup.checksumState(opened.plainText) ==
                                    Backup.Checksum.MISMATCH
                                ) {
                                    status = context.getString(
                                        R.string.i28b_checksum_mismatch
                                    )
                                    pendingEncrypted = null
                                } else if (opened.restored.isEmpty) {
                                    status = context.getString(
                                        R.string.backup_not_importable
                                    )
                                    pendingEncrypted = null
                                } else {
                                    // Decrypted with its password:
                                    // secrets may be restored.
                                    pendingAllowSecrets = true
                                    pendingEncrypted = null
                                    routeParsed(opened.restored, kind)
                                }
                            }
                            Backup.EncryptedOpen.WrongPasswordOrCorrupt ->
                                error = context.getString(
                                    R.string.i28b_wrong_password
                                )
                            else -> {
                                status = context.getString(
                                    R.string.backup_not_importable
                                )
                                pendingEncrypted = null
                            }
                        }
                    }
                }) {
                    Text(stringResource(R.string.s18_backup_restore_pick))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingEncrypted = null }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    pendingPlainSecrets?.let { (restored, kind) ->
        AlertDialog(
            onDismissRequest = {
                // Declining secrets still previews the rest.
                pendingPlainSecrets = null
                pendingAllowSecrets = false
                routeParsed(restored, kind)
            },
            title = {
                Text(stringResource(R.string.i28b_plain_secrets_title))
            },
            text = {
                Text(
                    stringResource(R.string.i28b_plain_secrets_confirm)
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingPlainSecrets = null
                    pendingAllowSecrets = true
                    routeParsed(restored, kind)
                }) {
                    Text(stringResource(R.string.s18_backup_apply_restore))
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    pendingPlainSecrets = null
                    pendingAllowSecrets = false
                    routeParsed(restored, kind)
                }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }
}

@Composable
private fun RestoreCheckRow(
    label: String,
    checked: Boolean,
    enabled: Boolean,
    onChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled) { onChange(!checked) }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Checkbox(checked = checked, onCheckedChange = onChange, enabled = enabled)
        Spacer(Modifier.size(8.dp))
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            color = if (enabled) MaterialTheme.colorScheme.onSurface
            else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

// ---- Diagnostics Center -------------------------------------------------------------------

@Composable
private fun DiagnosticsManager() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var tick by remember { mutableStateOf(0) }
    var historyExpanded by remember { mutableStateOf(true) }
    var status by remember { mutableStateOf<String?>(null) }
    val role = remember(tick) { Role.diagnose(context) }
    val screeningLog = remember(tick) { ScreeningPrefs.log(context) }
    val crashLog = remember(tick) { Diagnostics.crashLog(context) }
    val ussdHistory = remember(tick) {
        com.lephono.bisto.data.UssdHistoryStore.all(context)
    }

    val saveLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                status = try {
                    val report = withContext(Dispatchers.IO) { Diagnostics.report(context) }
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openOutputStream(uri)?.use { out ->
                            out.write(report.toByteArray(Charsets.UTF_8))
                        } ?: throw IllegalStateException("no output stream")
                    }
                    context.getString(R.string.backup_done)
                } catch (t: Throwable) {
                    context.getString(R.string.backup_failed)
                }
            }
        }
    }

    SectionCard {
        ManagerTitle(R.string.s18_diag_title)
        ManagerBody(R.string.s18_diag_body)
        Text(
            stringResource(R.string.s18_diag_roles),
            style = MaterialTheme.typography.bodyMedium
        )
        DiagLine(R.string.diag_available, role.available)
        DiagLine(R.string.diag_held, role.held)
        DiagLine(R.string.s18_defaults_sms, Role.isDefaultSms(context))
        DiagLine(R.string.s18_defaults_screening, role.callScreeningActive)
        DiagLine(R.string.diag_handles_dial, role.handlesDial)
        DiagLine(R.string.diag_incall, role.hasInCallService)
        DiagLine(R.string.diag_call_perm, role.callPermission)
        DiagLine(R.string.diag_phone_state, role.phoneStatePermission)
        DiagLine(R.string.diag_call_log, role.callLogPermission)
        DiagLine(R.string.s18_perm_full_screen, role.fullScreenIntentAllowed)
        if (!role.defaultDialerPackage.isNullOrBlank()) {
            Text(
                stringResource(R.string.s18_current_default, role.defaultDialerPackage),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.size(12.dp))
        Text(
            stringResource(R.string.s18_diag_screening_log),
            style = MaterialTheme.typography.bodyMedium
        )
        if (screeningLog.isEmpty()) {
            ManagerBody(R.string.s18_diag_empty_log)
        } else {
            screeningLog.take(20).forEach { entry ->
                Text(
                    formatTime(entry.timeMillis) + " · " +
                        Diagnostics.maskNumber(entry.number).ifBlank {
                            stringResource(R.string.screening_private_short)
                        } + " · " + entry.action + " · " + entry.reason,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Spacer(Modifier.size(12.dp))
        HistoryToggleHeader(
            title = stringResource(R.string.ussd_history),
            expanded = historyExpanded,
            onToggle = { historyExpanded = !historyExpanded }
        )
        if (!historyExpanded) {
            // Closed by one click.
        } else if (ussdHistory.isEmpty()) {
            ManagerBody(R.string.ussd_history_empty)
        } else {
            ussdHistory.take(20).forEach { entry ->
                Text(
                    formatTime(entry.timeMillis) + " · " + entry.code + " · " +
                        entry.simLabel + " · " + entry.result,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            TextButton(onClick = {
                com.lephono.bisto.data.UssdHistoryStore.clear(context)
                tick++
            }) {
                Text(stringResource(R.string.ussd_clear_history))
            }
        }
        Spacer(Modifier.size(12.dp))
        Text(
            stringResource(R.string.s18_diag_crash_log),
            style = MaterialTheme.typography.bodyMedium
        )
        if (crashLog.isBlank()) {
            ManagerBody(R.string.s18_diag_crash_empty)
        } else {
            Text(
                crashLog.takeLast(4000),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            TextButton(onClick = {
                Diagnostics.clearCrashLog(context)
                tick++
            }) {
                Text(stringResource(R.string.s18_diag_clear_crash))
            }
        }
        Spacer(Modifier.size(10.dp))
        Button(onClick = {
            scope.launch {
                withContext(Dispatchers.IO) {
                    Diagnostics.shareReport(
                        context,
                        context.getString(R.string.s18_diag_export)
                    )
                }
            }
        }) {
            Text(stringResource(R.string.s18_diag_export))
        }
        Spacer(Modifier.size(6.dp))
        Button(onClick = { saveLauncher.launch("lephono-diagnostics.txt") }) {
            Text(stringResource(R.string.s18_diag_save))
        }
        if (status != null) {
            Spacer(Modifier.size(8.dp))
            Text(
                status ?: "",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary
            )
        }
        Spacer(Modifier.size(6.dp))
        TextButton(onClick = { tick++ }) { Text(stringResource(R.string.s18_refresh)) }
    }
}

// ---- Feature Toggles ---------------------------------------------------------------------

@Composable
private fun FeatureTogglesManager(settings: Settings, set: ((Settings) -> Settings) -> Unit) {
    SectionCard {
        ManagerTitle(R.string.s18_features_title)
        ManagerBody(R.string.s18_features_body)
        ToggleRow(
            titleRes = R.string.show_groups,
            checked = settings.showGroups,
            onChange = { v -> set { it.copy(showGroups = v) } }
        )
        ToggleRow(
            titleRes = R.string.show_favourites,
            checked = settings.favouritesFirst,
            onChange = { v -> set { it.copy(favouritesFirst = v) } }
        )
        ToggleRow(
            titleRes = R.string.group_recents,
            checked = settings.groupRecents,
            subtitleRes = R.string.group_recents_body,
            onChange = { v -> set { it.copy(groupRecents = v) } }
        )
        ToggleRow(
            titleRes = R.string.missed_reminder,
            checked = settings.missedCallReminder,
            subtitleRes = R.string.missed_reminder_body,
            onChange = { v -> set { it.copy(missedCallReminder = v) } }
        )
        ToggleRow(
            titleRes = R.string.keep_screen_awake,
            checked = settings.keepAwake,
            onChange = { v -> set { it.copy(keepAwake = v) } }
        )
        Spacer(Modifier.size(8.dp))
        val features = listOf(
            Triple(
                Settings.FEATURE_CALL_RECORDING,
                R.string.s18_feature_call_recording,
                R.string.s18_feature_call_recording_body
            ),
            Triple(
                Settings.FEATURE_SCREENING,
                R.string.s18_feature_screening,
                R.string.s18_feature_screening_body
            ),
            Triple(
                Settings.FEATURE_SPEED_DIAL,
                R.string.s18_feature_speed_dial,
                R.string.s18_feature_speed_dial_body
            ),
            Triple(
                Settings.FEATURE_CODES_VAULT,
                R.string.s18_feature_codes_vault,
                R.string.s18_feature_codes_vault_body
            ),
            Triple(
                Settings.FEATURE_SMART_SEARCH,
                R.string.s18_feature_smart_search,
                R.string.s18_feature_smart_search_body
            ),
            Triple(
                Settings.FEATURE_GROUP_MESSAGING,
                R.string.s18_feature_group_messaging,
                R.string.s18_feature_group_messaging_body
            )
        )
        features.forEach { (key, titleRes, bodyRes) ->
            ToggleRow(
                titleRes = titleRes,
                checked = settings.featureEnabled(key),
                subtitleRes = bodyRes,
                onChange = { v ->
                    set { st -> st.copy(featureToggles = st.featureToggles + (key to v)) }
                }
            )
        }
    }
}

// ---- App Lock --------------------------------------------------------------------------------

@Composable
private fun AppLockManager(settings: Settings, set: ((Settings) -> Settings) -> Unit) {
    val context = LocalContext.current
    var tick by remember { mutableStateOf(0) }
    var status by remember { mutableStateOf<String?>(null) }
    var testing by remember { mutableStateOf(false) }
    var newPin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }
    val hasPin = remember(tick) { AppLock.hasPin(context) }
    val biometric = remember(tick) { AppLock.biometricStatus(context) }

    if (testing) {
        AppLockGateScreen(
            gate = AppLockGate.VAULT,
            title = stringResource(R.string.s18_lock_title),
            onUnlocked = {
                testing = false
                status = context.getString(R.string.s18_lock_unlock)
            },
            onCancel = { testing = false }
        )
        return
    }

    SectionCard {
        ManagerTitle(R.string.s18_lock_title)
        ManagerBody(R.string.s18_lock_body)
        Text(
            stringResource(
                R.string.s18_lock_biometric_status,
                stringResource(
                    when (biometric) {
                        AppLock.BiometricStatus.AVAILABLE -> R.string.s18_lock_bio_available
                        AppLock.BiometricStatus.NONE_ENROLLED -> R.string.s18_lock_bio_none
                        AppLock.BiometricStatus.NO_HARDWARE -> R.string.s18_lock_bio_no_hardware
                        AppLock.BiometricStatus.UNAVAILABLE -> R.string.s18_lock_bio_unavailable
                    }
                )
            ),
            style = MaterialTheme.typography.bodyMedium
        )
        ToggleRow(
            titleRes = R.string.s18_lock_enable,
            checked = settings.appLockEnabled,
            onChange = { enabled ->
                if (enabled && !hasPin &&
                    biometric != AppLock.BiometricStatus.AVAILABLE
                ) {
                    status = context.getString(R.string.s18_lock_needs_pin)
                } else {
                    set { it.copy(appLockEnabled = enabled) }
                    if (!enabled) AppLock.lockAll()
                }
            }
        )
        ToggleRow(
            titleRes = R.string.s18_lock_gate_contacts,
            checked = settings.appLockContacts,
            onChange = { v -> set { it.copy(appLockContacts = v) } }
        )
        ToggleRow(
            titleRes = R.string.s18_lock_gate_messages,
            checked = settings.appLockMessages,
            onChange = { v -> set { it.copy(appLockMessages = v) } }
        )
        ToggleRow(
            titleRes = R.string.s18_lock_gate_vault,
            checked = settings.appLockVault,
            onChange = { v -> set { it.copy(appLockVault = v) } }
        )
        ToggleRow(
            titleRes = R.string.s18_hide_contacts,
            checked = settings.hideContacts,
            subtitleRes = R.string.s18_hide_contacts_body,
            onChange = { v ->
                // Hiding contacts gates them behind the lock; with no
                // PIN and no biometrics the gate could only fail open,
                // so refuse instead of pretending they are hidden.
                if (v && !hasPin &&
                    biometric != AppLock.BiometricStatus.AVAILABLE
                ) {
                    status = context.getString(R.string.s18_lock_needs_pin)
                } else {
                    set { it.copy(hideContacts = v) }
                }
            }
        )
        Spacer(Modifier.size(12.dp))
        Text(
            stringResource(if (hasPin) R.string.s18_lock_pin_change else R.string.s18_lock_pin_set),
            style = MaterialTheme.typography.bodyMedium
        )
        Spacer(Modifier.size(6.dp))
        androidx.compose.material3.OutlinedTextField(
            value = newPin,
            onValueChange = { v ->
                newPin = v.filter { it.isDigit() }.take(AppLock.MAX_PIN_LENGTH)
            },
            singleLine = true,
            label = { Text(stringResource(R.string.s18_lock_pin_new)) },
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.size(6.dp))
        androidx.compose.material3.OutlinedTextField(
            value = confirmPin,
            onValueChange = { v ->
                confirmPin = v.filter { it.isDigit() }.take(AppLock.MAX_PIN_LENGTH)
            },
            singleLine = true,
            label = { Text(stringResource(R.string.s18_lock_pin_confirm)) },
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.size(8.dp))
        Button(onClick = {
            status = when {
                newPin.length < AppLock.MIN_PIN_LENGTH ->
                    context.getString(R.string.s18_lock_pin_invalid)
                newPin != confirmPin ->
                    context.getString(R.string.s18_lock_pin_mismatch)
                AppLock.setPin(context, newPin) -> {
                    newPin = ""
                    confirmPin = ""
                    tick++
                    context.getString(R.string.s18_lock_pin_saved)
                }
                else -> context.getString(R.string.s18_lock_pin_invalid)
            }
        }) {
            Text(stringResource(R.string.s18_lock_pin_save))
        }
        if (hasPin) {
            Spacer(Modifier.size(6.dp))
            TextButton(onClick = {
                AppLock.clearPin(context)
                set { it.copy(appLockEnabled = false) }
                tick++
            }) {
                Text(stringResource(R.string.s18_lock_pin_remove))
            }
        }
        Spacer(Modifier.size(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { testing = true }) {
                Text(stringResource(R.string.s18_lock_test))
            }
            TextButton(onClick = {
                AppLock.lockAll()
                status = context.getString(R.string.s18_lock_now)
            }) {
                Text(stringResource(R.string.s18_lock_now))
            }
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
