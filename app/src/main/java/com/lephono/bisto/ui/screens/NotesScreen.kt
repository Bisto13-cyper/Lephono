package com.lephono.bisto.ui.screens

import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lephono.bisto.AppModel
import com.lephono.bisto.R
import com.lephono.bisto.core.ActivityLog
import com.lephono.bisto.core.Contact
import com.lephono.bisto.data.ActivityLogStore
import com.lephono.bisto.data.ContactReminders
import com.lephono.bisto.data.NotesStore
import com.lephono.bisto.core.NoteFoldersCore
import com.lephono.bisto.data.NoteFoldersStore
import com.lephono.bisto.ui.ContactPickerDialog
import com.lephono.bisto.ui.ManageNoteFoldersDialog
import com.lephono.bisto.ui.NoteFolderChips
import com.lephono.bisto.ui.NoteFolderField
import com.lephono.bisto.ui.NoteTemplatesDialog
import com.lephono.bisto.ui.Format
import com.lephono.bisto.ui.lephonoActionIcon

/**
 * Notes main section (enhancement Batch 1): free-standing notes, pinned
 * first, with search and a create/edit dialog. Call notes stay in Recent;
 * this store is [NotesStore] only.
 */
@Composable
fun NotesScreen(
    model: AppModel? = null,
    openNoteId: String? = null,
    onOpenNoteConsumed: () -> Unit = {}
) {
    val context = LocalContext.current
    val contacts = model?.contacts?.collectAsState()?.value ?: emptyList()
    var notes by remember { mutableStateOf(NotesStore.all(context)) }
    var query by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<NotesStore.Note?>(null) }
    var deleting by remember { mutableStateOf<NotesStore.Note?>(null) }
    // Add flow: pick the contact first, then write the associated note.
    var pickingContact by remember { mutableStateOf(false) }
    // #27 folders + #30 templates.
    var folders by remember { mutableStateOf(NoteFoldersStore.all(context)) }
    var folderSelection by remember {
        mutableStateOf(NoteFoldersCore.ALL)
    }
    var managingFolders by remember { mutableStateOf(false) }
    var showingTemplates by remember { mutableStateOf(false) }

    // Item 6: opening Notes reconciles temporary reminder notes —
    // mirrors for active reminders appear, orphans of completed or
    // deleted reminders go. Normal notes are never touched.
    LaunchedEffect(Unit) {
        ContactReminders.reconcileTempNotes(context)
        notes = NotesStore.all(context)
    }

    LaunchedEffect(openNoteId) {
        val id = openNoteId ?: return@LaunchedEffect
        notes = NotesStore.all(context)
        editing = notes.firstOrNull { it.id == id }
        onOpenNoteConsumed()
    }

    // #27: folder view first (pinned on top inside it), search within.
    val visible = remember(notes, query, folders, folderSelection) {
        NotesStore.filter(
            NoteFoldersCore.visible(notes, folders, folderSelection),
            query
        )
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                placeholder = { Text(stringResource(R.string.notes_search_hint)) },
                leadingIcon = { Icon(lephonoActionIcon("search"), contentDescription = null) },
                singleLine = true,
                shape = RoundedCornerShape(16.dp)
            )
            NoteFolderChips(
                folders = folders,
                notes = notes,
                selection = folderSelection,
                onSelect = { folderSelection = it },
                onManage = { managingFolders = true }
            )
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
            ) {
                TextButton(onClick = { showingTemplates = true }) {
                    Icon(
                        lephonoActionIcon("note"),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.size(6.dp))
                    Text(stringResource(R.string.i28e_tpl_from_template))
                }
            }
            if (visible.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        stringResource(
                            if (notes.isEmpty()) R.string.notes_empty
                            else R.string.notes_no_results
                        ),
                        style = MaterialTheme.typography.titleMedium
                    )
                    if (notes.isEmpty()) {
                        Spacer(Modifier.size(8.dp))
                        Text(
                            stringResource(R.string.notes_empty_body),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(
                        start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(visible, key = { it.id }) { note ->
                        NoteCard(
                            note = note,
                            onOpen = { editing = note },
                            onTogglePin = {
                                notes = NotesStore.upsert(
                                    context,
                                    note.copy(
                                        pinned = !note.pinned,
                                        updatedAt = System.currentTimeMillis()
                                    )
                                )
                            }
                        )
                    }
                }
            }
        }
        FloatingActionButton(
            onClick = { pickingContact = true },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(20.dp)
        ) {
            Icon(
                lephonoActionIcon("add"),
                contentDescription = stringResource(R.string.notes_new)
            )
        }
    }

    if (pickingContact) {
        ContactPickerDialog(
            contacts = contacts,
            title = stringResource(R.string.notes_choose_contact),
            allowNone = true,
            noneLabel = stringResource(R.string.notes_no_contact),
            onPick = { contact ->
                pickingContact = false
                // #27: a note created inside a folder view starts
                // filed in that folder.
                val fresh = NotesStore.newNote().copy(
                    folderId = if (
                        folderSelection == NoteFoldersCore.ALL
                    ) {
                        ""
                    } else {
                        folderSelection
                    }
                )
                editing = if (contact == null) {
                    fresh
                } else {
                    NotesStore.associated(
                        fresh, contact.lookupKey, contact.name,
                        contact.primary?.number ?: ""
                    )
                }
            },
            onDismiss = { pickingContact = false }
        )
    }

    editing?.let { note ->
        NoteEditorDialog(
            note = note,
            contacts = contacts,
            onDismiss = { editing = null },
            onSave = { saved ->
                notes = NotesStore.upsert(context, saved)
                // A reminder's temporary note edits its reminder too
                // (blank text removes both); normal notes skip this.
                if (ContactReminders.onTempNoteEdited(context, saved)) {
                    notes = NotesStore.all(context)
                }
                ActivityLogStore.record(
                    context, ActivityLog.NOTE,
                    saved.title.ifBlank { saved.body.take(60) },
                    subtitle = saved.contactName,
                    route = ActivityLog.ROUTE_NOTE, arg = saved.id,
                    number = saved.number
                )
                editing = null
            },
            onDelete = {
                deleting = note
                editing = null
            }
        )
    }

    if (managingFolders) {
        ManageNoteFoldersDialog(
            onChanged = {
                folders = NoteFoldersStore.all(context)
                notes = NotesStore.all(context)
                if (folderSelection != NoteFoldersCore.ALL &&
                    folderSelection != NoteFoldersCore.NO_FOLDER &&
                    folders.none { it.id == folderSelection }
                ) {
                    folderSelection = NoteFoldersCore.ALL
                }
            },
            onDismiss = { managingFolders = false }
        )
    }

    if (showingTemplates) {
        // #30: a filled template opens as a new note in the editor,
        // filed in the selected folder like any new note.
        NoteTemplatesDialog(
            onUse = { filled ->
                showingTemplates = false
                editing = NotesStore.newNote().copy(
                    title = filled.title,
                    body = filled.body,
                    folderId = if (
                        folderSelection == NoteFoldersCore.ALL
                    ) {
                        ""
                    } else {
                        folderSelection
                    }
                )
            },
            onDismiss = { showingTemplates = false }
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
                    // Deleting a temp note clears its reminder's note,
                    // so reconcile never resurrects it.
                    ContactReminders.onTempNoteDeleted(context, note)
                    ActivityLogStore.record(
                        context, ActivityLog.NOTE,
                        note.title.ifBlank { note.body.take(60) },
                        subtitle = context.getString(R.string.delete),
                        route = ActivityLog.ROUTE_NOTE, arg = note.id,
                        number = note.number
                    )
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

@Composable
private fun NoteCard(
    note: NotesStore.Note,
    onOpen: () -> Unit,
    onTogglePin: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onOpen() },
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant
        )
    ) {
        Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = note.title.ifBlank { stringResource(R.string.notes_untitled) },
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onTogglePin) {
                    Icon(
                        lephonoActionIcon("star"),
                        contentDescription = stringResource(
                            if (note.pinned) R.string.notes_unpin else R.string.notes_pin
                        ),
                        tint = if (note.pinned) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            if (note.body.isNotBlank()) {
                Text(
                    text = note.body,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(end = 8.dp)
                )
                Spacer(Modifier.size(6.dp))
            }
            val link = listOf(note.contactName, note.number)
                .filter { it.isNotBlank() }.joinToString(" · ")
            Text(
                text = listOf(
                    Format.dayLabel(note.updatedAt) + " " + Format.time(note.updatedAt),
                    link,
                    if (NotesStore.isReminderNote(note)) {
                        stringResource(R.string.ft6_temp_note_label)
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

@Composable
internal fun NoteEditorDialog(
    note: NotesStore.Note,
    onDismiss: () -> Unit,
    onSave: (NotesStore.Note) -> Unit,
    onDelete: () -> Unit,
    contacts: List<Contact> = emptyList()
) {
    val context = LocalContext.current
    val isNew = note.title.isBlank() && note.body.isBlank() &&
        note.createdAt == note.updatedAt
    var title by remember(note.id) { mutableStateOf(note.title) }
    var body by remember(note.id) { mutableStateOf(note.body) }
    var pinned by remember(note.id) { mutableStateOf(note.pinned) }
    var contactLookupKey by remember(note.id) {
        mutableStateOf(note.contactLookupKey)
    }
    var contactName by remember(note.id) { mutableStateOf(note.contactName) }
    var number by remember(note.id) { mutableStateOf(note.number) }
    var folderId by remember(note.id) { mutableStateOf(note.folderId) }
    var picking by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                stringResource(
                    if (isNew) R.string.notes_new else R.string.notes_edit
                )
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 520.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.notes_title_hint)) },
                    singleLine = true
                )
                OutlinedTextField(
                    value = body,
                    onValueChange = { body = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 120.dp),
                    label = { Text(stringResource(R.string.notes_body_hint)) }
                )
                if (NotesStore.isReminderNote(note)) {
                    // Temporary reminder note: edits fold back into the
                    // reminder, and completion removes this note.
                    Text(
                        stringResource(R.string.ft6_temp_note_editor_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                // Contact association is a reference picked from Contacts,
                // not free text, so it can never drift or duplicate.
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            stringResource(R.string.notes_linked_contact),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            listOf(contactName, number)
                                .filter { it.isNotBlank() }
                                .joinToString(" \u00b7 ")
                                .ifBlank {
                                    stringResource(R.string.notes_no_contact)
                                },
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                    // A temp reminder note's contact is its reminder's
                    // primary contact; it is not re-pickable here.
                    if (!NotesStore.isReminderNote(note)) {
                        TextButton(onClick = { picking = true }) {
                            Text(
                                stringResource(
                                    if (contactLookupKey.isBlank() &&
                                        contactName.isBlank()
                                    ) {
                                        R.string.notes_choose_contact
                                    } else {
                                        R.string.notes_change_contact
                                    }
                                )
                            )
                        }
                    }
                    if (!NotesStore.isReminderNote(note) &&
                        (contactLookupKey.isNotBlank() ||
                            contactName.isNotBlank() || number.isNotBlank())
                    ) {
                        TextButton(onClick = {
                            contactLookupKey = ""
                            contactName = ""
                            number = ""
                        }) { Text(stringResource(R.string.notes_unlink_contact)) }
                    }
                }
                // #27 folder assignment; contact link above is a
                // separate concept and is not touched by filing.
                NoteFolderField(
                    folderId = folderId,
                    onFolderChange = { folderId = it }
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        stringResource(R.string.notes_pinned),
                        modifier = Modifier.weight(1f)
                    )
                    Switch(checked = pinned, onCheckedChange = { pinned = it })
                }
                if (!isNew) {
                    Row {
                        TextButton(onClick = {
                            val text = NotesStore.shareText(
                                note.copy(
                                    title = title, body = body,
                                    contactName = contactName, number = number
                                )
                            )
                            if (text.isNotBlank()) {
                                val send = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_TEXT, text)
                                }
                                context.startActivity(
                                    Intent.createChooser(
                                        send,
                                        context.getString(R.string.notes_share)
                                    )
                                )
                            }
                        }) {
                            Icon(
                                lephonoActionIcon("share"),
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.size(6.dp))
                            Text(stringResource(R.string.notes_share))
                        }
                        TextButton(onClick = onDelete) {
                            Icon(
                                lephonoActionIcon("delete"),
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.size(6.dp))
                            Text(stringResource(R.string.delete))
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = title.isNotBlank() || body.isNotBlank(),
                onClick = {
                    onSave(
                        NotesStore.associated(
                            note.copy(
                                title = title.trim(),
                                body = body.trim(),
                                pinned = pinned,
                                folderId = folderId,
                                updatedAt = System.currentTimeMillis()
                            ),
                            contactLookupKey, contactName, number
                        )
                    )
                }
            ) { Text(stringResource(R.string.save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        }
    )
    if (picking) {
        ContactPickerDialog(
            contacts = contacts,
            title = stringResource(R.string.notes_choose_contact),
            allowNone = true,
            noneLabel = stringResource(R.string.notes_no_contact),
            onPick = { contact ->
                picking = false
                contactLookupKey = contact?.lookupKey ?: ""
                contactName = contact?.name ?: ""
                number = contact?.primary?.number ?: ""
            },
            onDismiss = { picking = false }
        )
    }
}
