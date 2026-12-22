package com.lephono.bisto.ui.screens

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.media.MediaPlayer
import android.net.Uri
import android.provider.Settings as AndroidSettings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.lephono.bisto.R
import com.lephono.bisto.core.MemoryFormat
import com.lephono.bisto.core.Settings
import com.lephono.bisto.core.WipeCategory
import com.lephono.bisto.core.WipePlan
import com.lephono.bisto.data.AppLock
import com.lephono.bisto.data.MemoryData
import com.lephono.bisto.data.NotesStore
import com.lephono.bisto.data.SavedThemes
import com.lephono.bisto.ui.Format
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.lephono.bisto.ui.lephonoActionIcon

/**
 * Memory Management (enhancement Batch 7, spec §10): Notes / Call
 * Recordings / Storage tabs plus saved-themes access (§10.4).
 *
 * Safety contract: opening this screen deletes nothing. Clearing cache
 * needs an explicit warning+confirm; clearing app data needs warning,
 * confirm AND authentication (biometric, app-lock PIN, device lock, or
 * type-to-confirm when none exists). The warning text and the wipe
 * itself both come from [WipePlan]/[MemoryData], so what is promised
 * is what happens.
 */
@Composable
internal fun MemoryManagerScreen(
    settings: Settings,
    set: ((Settings) -> Settings) -> Unit
) {
    var tab by remember { mutableIntStateOf(0) }
    val tabs = listOf(
        R.string.b7_tab_notes,
        R.string.b7_tab_recordings,
        R.string.b7_tab_storage,
        R.string.b7_tab_themes
    )
    Column(Modifier.fillMaxWidth()) {
        Text(
            stringResource(R.string.b7_memory_body),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.size(10.dp))
        TabRow(selectedTabIndex = tab) {
            tabs.forEachIndexed { index, labelRes ->
                Tab(
                    selected = tab == index,
                    onClick = { tab = index },
                    text = {
                        Text(
                            stringResource(labelRes),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                )
            }
        }
        Spacer(Modifier.size(12.dp))
        when (tab) {
            0 -> MemoryNotesTab()
            1 -> MemoryRecordingsTab()
            2 -> MemoryStorageTab()
            else -> MemoryThemesTab(settings, set)
        }
    }
}

// ---- Notes tab ---------------------------------------------------------------

@Composable
private fun MemoryNotesTab() {
    val context = LocalContext.current
    var notes by remember { mutableStateOf(NotesStore.all(context)) }
    var editing by remember { mutableStateOf<NotesStore.Note?>(null) }
    var deleting by remember { mutableStateOf<NotesStore.Note?>(null) }

    if (notes.isEmpty()) {
        Text(
            stringResource(R.string.b7_notes_empty),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
    notes.forEach { note ->
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 10.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant
            )
        ) {
            Column(Modifier.padding(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        note.title.ifBlank {
                            stringResource(R.string.notes_untitled)
                        },
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (note.pinned) {
                        Icon(
                            lephonoActionIcon("star"),
                            contentDescription = stringResource(R.string.b7_note_pinned),
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    IconButton(onClick = { editing = note }) {
                        Icon(
                            lephonoActionIcon("edit"),
                            contentDescription = stringResource(R.string.notes_edit)
                        )
                    }
                    IconButton(onClick = { deleting = note }) {
                        Icon(
                            lephonoActionIcon("delete"),
                            contentDescription = stringResource(R.string.delete)
                        )
                    }
                }
                if (note.body.isNotBlank()) {
                    Text(
                        note.body,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.size(6.dp))
                }
                val link = listOf(note.contactName, note.number)
                    .filter { it.isNotBlank() }.joinToString(" · ")
                Text(
                    listOf(
                        stringResource(
                            R.string.b7_note_created,
                            Format.dayLabel(note.createdAt) + " " +
                                Format.time(note.createdAt)
                        ),
                        stringResource(
                            R.string.b7_note_updated,
                            Format.dayLabel(note.updatedAt) + " " +
                                Format.time(note.updatedAt)
                        ),
                        if (note.pinned) {
                            stringResource(R.string.b7_note_pinned)
                        } else {
                            ""
                        },
                        if (link.isNotBlank()) {
                            stringResource(R.string.b7_note_linked, link)
                        } else {
                            ""
                        }
                    ).filter { it.isNotBlank() }.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }

    editing?.let { note ->
        NoteEditorDialog(
            note = note,
            onDismiss = { editing = null },
            onSave = { saved ->
                notes = NotesStore.upsert(context, saved)
                editing = null
            },
            onDelete = {
                deleting = note
                editing = null
            }
        )
    }
    deleting?.let { note ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.notes_delete_title)) },
            text = { Text(stringResource(R.string.notes_delete_body)) },
            confirmButton = {
                TextButton(onClick = {
                    notes = NotesStore.delete(context, note.id)
                    deleting = null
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

// ---- Call Recordings tab ------------------------------------------------------

@Composable
private fun MemoryRecordingsTab() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var tick by remember { mutableIntStateOf(0) }
    var items by remember { mutableStateOf<List<MemoryData.RecordingItem>?>(null) }
    var deleting by remember { mutableStateOf<MemoryData.RecordingItem?>(null) }
    var playingPath by remember { mutableStateOf<String?>(null) }
    val player = remember { MediaPlayer() }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { player.stop() }
            runCatching { player.release() }
        }
    }
    LaunchedEffect(tick) {
        items = withContext(Dispatchers.IO) { MemoryData.recordings(context) }
    }

    fun togglePlay(item: MemoryData.RecordingItem) {
        if (playingPath == item.path) {
            runCatching { player.pause() }
            playingPath = null
            return
        }
        runCatching {
            player.reset()
            player.setDataSource(item.path)
            player.setOnCompletionListener { playingPath = null }
            player.prepare()
            player.start()
            playingPath = item.path
        }.onFailure { playingPath = null }
    }

    Text(
        stringResource(R.string.b7_recordings_body),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    Spacer(Modifier.size(10.dp))
    val list = items
    if (list == null) {
        Text(
            stringResource(R.string.s18_refresh),
            style = MaterialTheme.typography.bodySmall
        )
    } else if (list.isEmpty()) {
        Text(
            stringResource(R.string.b7_recordings_empty),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    } else {
        list.forEach { item ->
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 10.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant
                )
            ) {
                Column(Modifier.padding(14.dp)) {
                    Text(
                        item.number.ifBlank {
                            stringResource(R.string.b7_recording_unknown)
                        },
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        listOf(
                            Format.dayLabel(item.dateMs) + " " +
                                Format.time(item.dateMs),
                            MemoryFormat.durationClock(item.durationMs),
                            MemoryFormat.bytes(item.sizeBytes),
                            item.fileName
                        ).filter { it.isNotBlank() }.joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.size(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { togglePlay(item) }) {
                            Icon(
                                lephonoActionIcon("play"),
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.size(6.dp))
                            Text(
                                stringResource(
                                    if (playingPath == item.path) {
                                        R.string.b7_pause
                                    } else {
                                        R.string.b7_play
                                    }
                                )
                            )
                        }
                        OutlinedButton(onClick = { shareRecording(context, item) }) {
                            Icon(
                                lephonoActionIcon("share"),
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.size(6.dp))
                            Text(stringResource(R.string.b7_share_recording))
                        }
                        IconButton(onClick = { deleting = item }) {
                            Icon(
                                lephonoActionIcon("delete"),
                                contentDescription = stringResource(R.string.delete)
                            )
                        }
                    }
                }
            }
        }
    }

    deleting?.let { item ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.b7_delete_recording_title)) },
            text = { Text(stringResource(R.string.b7_delete_recording_body)) },
            confirmButton = {
                TextButton(onClick = {
                    deleting = null
                    if (playingPath == item.path) {
                        runCatching { player.stop() }
                        playingPath = null
                    }
                    scope.launch {
                        withContext(Dispatchers.IO) {
                            MemoryData.deleteRecording(context, item.path)
                        }
                        tick++
                    }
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

private fun shareRecording(context: Context, item: MemoryData.RecordingItem) {
    try {
        val uri = FileProvider.getUriForFile(
            context,
            context.packageName + ".fileprovider",
            File(item.path)
        )
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "audio/*"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(
            Intent.createChooser(
                send,
                context.getString(R.string.b7_share_recording)
            )
        )
    } catch (t: Throwable) {
        // No app can take it, or the file vanished: stay silent, list refreshes.
    }
}

// ---- Storage tab ---------------------------------------------------------------

@Composable
private fun MemoryStorageTab() {
    val context = LocalContext.current
    val activity = context as? Activity
    val scope = rememberCoroutineScope()
    var tick by remember { mutableIntStateOf(0) }
    var inventory by remember {
        mutableStateOf<MemoryData.StorageInventory?>(null)
    }
    var status by remember { mutableStateOf<String?>(null) }
    var confirmCache by remember { mutableStateOf(false) }
    var warnData by remember { mutableStateOf(false) }
    var authData by remember { mutableStateOf(false) }
    var wipeDone by remember { mutableStateOf<Long?>(null) }

    LaunchedEffect(tick) {
        inventory = withContext(Dispatchers.IO) { MemoryData.inventory(context) }
    }

    fun doWipe() {
        authData = false
        scope.launch {
            val report = withContext(Dispatchers.IO) {
                MemoryData.wipeAppData(context)
            }
            wipeDone = report.bytesFreed
            tick++
        }
    }

    val deviceCredentialLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            doWipe()
        } else {
            status = context.getString(R.string.b7_auth_wrong)
        }
    }

    val inv = inventory
    if (inv == null) {
        Text(
            stringResource(R.string.s18_refresh),
            style = MaterialTheme.typography.bodySmall
        )
    } else {
        StorageLine(
            stringResource(R.string.b7_storage_app_data),
            MemoryFormat.bytes(inv.appDataBytes)
        )
        StorageLine(
            stringResource(R.string.s18_storage_files),
            MemoryFormat.bytes(inv.filesBytes)
        )
        StorageLine(
            stringResource(R.string.b7_storage_prefs),
            MemoryFormat.bytes(inv.prefsBytes)
        )
        StorageLine(
            stringResource(R.string.s18_storage_database),
            MemoryFormat.bytes(inv.databaseBytes)
        )
        StorageLine(
            stringResource(R.string.s18_storage_recordings),
            MemoryFormat.bytes(inv.recordingsBytes) + " · " +
                stringResource(R.string.s18_storage_items, inv.recordingsCount)
        )
        StorageLine(
            stringResource(R.string.s18_storage_external),
            MemoryFormat.bytes(inv.externalBytes)
        )
        HorizontalDivider(Modifier.padding(vertical = 8.dp))
        StorageLine(
            stringResource(R.string.b7_storage_cache),
            MemoryFormat.bytes(inv.cacheBytes)
        )
    }
    Spacer(Modifier.size(12.dp))
    Button(
        onClick = { confirmCache = true },
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(stringResource(R.string.b7_clear_cache))
    }
    Spacer(Modifier.size(8.dp))
    OutlinedButton(
        onClick = { warnData = true },
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            stringResource(R.string.b7_clear_data),
            color = MaterialTheme.colorScheme.error
        )
    }
    Spacer(Modifier.size(8.dp))
    TextButton(onClick = { openAppInfo(context) }) {
        Text(stringResource(R.string.b7_open_app_info))
    }
    TextButton(onClick = { tick++ }) {
        Text(stringResource(R.string.s18_refresh))
    }
    if (status != null) {
        Spacer(Modifier.size(8.dp))
        Text(
            status ?: "",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary
        )
    }

    if (confirmCache) {
        // Warning names exactly what goes and what remains (WipePlan).
        check(WipePlan.isCacheOnly(WipePlan.clearCache()))
        AlertDialog(
            onDismissRequest = { confirmCache = false },
            title = { Text(stringResource(R.string.b7_clear_cache_warn_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.b7_clear_cache_warn_body,
                        MemoryFormat.bytes(inventory?.cacheBytes ?: 0L)
                    )
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmCache = false
                    scope.launch {
                        val freed = withContext(Dispatchers.IO) {
                            MemoryData.clearCache(context)
                        }
                        status = context.getString(
                            R.string.b7_cache_done,
                            MemoryFormat.bytes(freed)
                        )
                        tick++
                    }
                }) { Text(stringResource(R.string.b7_clear_cache)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmCache = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    if (warnData) {
        AlertDialog(
            onDismissRequest = { warnData = false },
            title = { Text(stringResource(R.string.b7_clear_data_warn_title)) },
            text = {
                Column {
                    Text(
                        stringResource(
                            R.string.b7_clear_data_warn_body,
                            inventory?.notesCount ?: 0,
                            inventory?.recordingsCount ?: 0,
                            inventory?.savedThemesCount ?: 0
                        )
                    )
                    Spacer(Modifier.size(8.dp))
                    Text(
                        WipePlan.clearAppData()
                            .joinToString(" · ") {
                                context.getString(categoryLabelRes(it))
                            },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    warnData = false
                    authData = true
                }) {
                    Text(
                        stringResource(R.string.b7_clear_data),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            },
            dismissButton = {
                Column {
                    TextButton(onClick = { openAppInfo(context) }) {
                        Text(stringResource(R.string.b7_open_app_info))
                    }
                    TextButton(onClick = { warnData = false }) {
                        Text(stringResource(R.string.cancel))
                    }
                }
            }
        )
    }

    if (authData) {
        MemoryAuthDialog(
            onDismiss = { authData = false },
            onAuthenticated = { doWipe() },
            onDeviceCredential = {
                val keyguard =
                    context.getSystemService(KeyguardManager::class.java)
                val intent = keyguard?.createConfirmDeviceCredentialIntent(
                    context.getString(R.string.b7_auth_title),
                    context.getString(R.string.b7_auth_body)
                )
                if (intent != null) {
                    authData = false
                    deviceCredentialLauncher.launch(intent)
                }
            },
            activity = activity
        )
    }

    wipeDone?.let { freed ->
        AlertDialog(
            onDismissRequest = { wipeDone = null },
            title = { Text(stringResource(R.string.b7_clear_data)) },
            text = {
                Text(
                    stringResource(
                        R.string.b7_wipe_done,
                        MemoryFormat.bytes(freed)
                    )
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    wipeDone = null
                    restartApp(context)
                }) { Text(stringResource(R.string.b7_restart_app)) }
            },
            dismissButton = {
                TextButton(onClick = { wipeDone = null }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }
}

@Composable
private fun StorageLine(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}

private fun categoryLabelRes(category: WipeCategory): Int = when (category) {
    WipeCategory.CACHE -> R.string.b7_cat_cache
    WipeCategory.SETTINGS -> R.string.b7_cat_settings
    WipeCategory.NOTES -> R.string.b7_cat_notes
    WipeCategory.CALL_EXTRAS -> R.string.b7_cat_call_extras
    WipeCategory.RECORDINGS -> R.string.b7_cat_recordings
    WipeCategory.CONTACT_EXTRAS -> R.string.b7_cat_contact_extras
    WipeCategory.MESSAGE_META -> R.string.b7_cat_message_meta
    WipeCategory.SIM_IDENTITIES -> R.string.b7_cat_sim
    WipeCategory.DATABASE -> R.string.b7_cat_database
    WipeCategory.SAVED_THEMES -> R.string.b7_cat_themes
    WipeCategory.LOCAL_BACKUPS -> R.string.b7_cat_backups
    WipeCategory.APP_LOCK_PIN -> R.string.b7_cat_app_lock
    WipeCategory.DIAGNOSTICS -> R.string.b7_cat_diagnostics
}

private fun openAppInfo(context: Context) {
    try {
        context.startActivity(
            Intent(
                AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:" + context.packageName)
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    } catch (t: Throwable) {
    }
}

private fun restartApp(context: Context) {
    try {
        val launch = context.packageManager
            .getLaunchIntentForPackage(context.packageName) ?: return
        val restart = Intent.makeRestartActivityTask(launch.component)
        context.startActivity(restart)
        Runtime.getRuntime().exit(0)
    } catch (t: Throwable) {
    }
}

/**
 * Identity confirmation before clear-data: biometric when enrolled,
 * app-lock PIN when set, device lock when secure, otherwise
 * type-to-confirm. [onAuthenticated] is the only path to the wipe.
 */
@Composable
private fun MemoryAuthDialog(
    activity: Activity?,
    onDismiss: () -> Unit,
    onAuthenticated: () -> Unit,
    onDeviceCredential: () -> Unit
) {
    val context = LocalContext.current
    val biometricReady = remember {
        AppLock.biometricStatus(context) == AppLock.BiometricStatus.AVAILABLE
    }
    val hasPin = remember { AppLock.hasPin(context) }
    val deviceSecure = remember {
        context.getSystemService(KeyguardManager::class.java)
            ?.isDeviceSecure == true
    }
    var pin by remember { mutableStateOf("") }
    var typed by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val typeWord = stringResource(R.string.b7_type_word)
    val wrongText = stringResource(R.string.b7_auth_wrong)
    val promptTitle = stringResource(R.string.b7_auth_title)
    val promptBody = stringResource(R.string.b7_auth_body)
    val usePinText = stringResource(R.string.b7_auth_pin)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(promptTitle) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(promptBody)
                if (biometricReady && activity != null) {
                    Button(
                        onClick = {
                            AppLock.authenticate(
                                activity = activity,
                                title = promptTitle,
                                subtitle = promptBody,
                                negativeText = usePinText,
                                onSuccess = { onAuthenticated() },
                                onError = { error = wrongText }
                            )
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(stringResource(R.string.b7_auth_biometric))
                    }
                }
                if (hasPin) {
                    OutlinedTextField(
                        value = pin,
                        onValueChange = { v ->
                            pin = v.filter { it.isDigit() }
                                .take(AppLock.MAX_PIN_LENGTH)
                            error = null
                        },
                        singleLine = true,
                        label = { Text(stringResource(R.string.b7_auth_pin)) },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.NumberPassword
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        onClick = {
                            if (AppLock.verifyPin(context, pin)) {
                                onAuthenticated()
                            } else {
                                error = wrongText
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(stringResource(R.string.b7_clear_data))
                    }
                }
                if (deviceSecure) {
                    OutlinedButton(
                        onClick = onDeviceCredential,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(stringResource(R.string.b7_auth_device))
                    }
                }
                if (!biometricReady && !hasPin && !deviceSecure) {
                    Text(stringResource(R.string.b7_auth_none, typeWord))
                    OutlinedTextField(
                        value = typed,
                        onValueChange = {
                            typed = it
                            error = null
                        },
                        singleLine = true,
                        label = { Text(typeWord) },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        onClick = {
                            if (typed.trim().equals(typeWord, ignoreCase = true)) {
                                onAuthenticated()
                            } else {
                                error = wrongText
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(stringResource(R.string.b7_clear_data))
                    }
                }
                if (error != null) {
                    Text(
                        error ?: "",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        }
    )
}

// ---- Saved Themes tab -----------------------------------------------------------

@Composable
private fun MemoryThemesTab(
    settings: Settings,
    set: ((Settings) -> Settings) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var themes by remember { mutableStateOf(SavedThemes.all(context)) }
    var status by remember { mutableStateOf<String?>(null) }
    var renaming by remember { mutableStateOf<SavedThemes.SavedTheme?>(null) }
    var deleting by remember { mutableStateOf<SavedThemes.SavedTheme?>(null) }
    var exporting by remember { mutableStateOf<SavedThemes.SavedTheme?>(null) }
    var saving by remember { mutableStateOf(false) }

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
                    status = context.getString(R.string.b8_theme_import_failed)
                } else {
                    val existing = themes.firstOrNull {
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
                    themes = SavedThemes.upsert(context, record)
                    status = context.getString(
                        R.string.b8_theme_imported, record.name
                    )
                }
            }
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        val theme = exporting
        exporting = null
        if (uri != null && theme != null) {
            scope.launch {
                status = try {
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

    Text(
        stringResource(R.string.b7_themes_body),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    Spacer(Modifier.size(10.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = { saving = true }) {
            Text(stringResource(R.string.b8_save_theme))
        }
        OutlinedButton(onClick = { importLauncher.launch(arrayOf("*/*")) }) {
            Text(stringResource(R.string.b8_import_theme))
        }
    }
    Spacer(Modifier.size(10.dp))
    if (themes.isEmpty()) {
        Text(
            stringResource(R.string.b7_themes_empty),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
    themes.forEach { theme ->
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 10.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant
            )
        ) {
            Column(Modifier.padding(14.dp)) {
                Text(
                    theme.name,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    stringResource(
                        R.string.b7_theme_meta,
                        theme.theme,
                        Format.dayLabel(theme.updatedAt) + " " +
                            Format.time(theme.updatedAt)
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.size(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        set { SavedThemes.appliedTo(theme, it) }
                        status = context.getString(
                            R.string.b7_theme_applied, theme.name
                        )
                    }) {
                        Text(stringResource(R.string.b7_theme_apply))
                    }
                    OutlinedButton(onClick = {
                        exporting = theme
                        exportLauncher.launch(SavedThemes.exportFileName(theme))
                    }) {
                        Text(stringResource(R.string.b7_theme_export))
                    }
                    IconButton(onClick = { renaming = theme }) {
                        Icon(
                            lephonoActionIcon("edit"),
                            contentDescription = stringResource(
                                R.string.b7_theme_rename
                            )
                        )
                    }
                    IconButton(onClick = { deleting = theme }) {
                        Icon(
                            lephonoActionIcon("delete"),
                            contentDescription = stringResource(R.string.delete)
                        )
                    }
                }
            }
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

    if (saving) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { saving = false },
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
                    onClick = {
                        val snapshot = SavedThemes.fromSettings(name, settings)
                        val existing = themes.firstOrNull {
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
                        themes = SavedThemes.upsert(context, record)
                        status = context.getString(
                            R.string.b8_theme_saved, record.name
                        )
                        saving = false
                    }
                ) { Text(stringResource(R.string.save)) }
            },
            dismissButton = {
                TextButton(onClick = { saving = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }
    renaming?.let { theme ->
        var name by remember(theme.id) { mutableStateOf(theme.name) }
        AlertDialog(
            onDismissRequest = { renaming = null },
            title = { Text(stringResource(R.string.b7_theme_rename)) },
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
                    onClick = {
                        themes = SavedThemes.rename(context, theme.id, name)
                        renaming = null
                    }
                ) { Text(stringResource(R.string.save)) }
            },
            dismissButton = {
                TextButton(onClick = { renaming = null }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }
    deleting?.let { theme ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.b7_theme_delete_title)) },
            text = {
                Text(
                    stringResource(R.string.b7_theme_delete_body, theme.name)
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    themes = SavedThemes.delete(context, theme.id)
                    deleting = null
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
