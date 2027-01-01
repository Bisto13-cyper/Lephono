package com.lephono.bisto.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.lephono.bisto.R
import com.lephono.bisto.core.NoteFoldersCore
import com.lephono.bisto.data.NoteFoldersStore
import com.lephono.bisto.data.NotesStore

/**
 * Note folders UI (#27, 1.9.28): filter chips for the Notes list,
 * the folder field inside the note editor, and folder management
 * (create / rename / delete — deleting unfiles notes, never deletes
 * them). Pinned notes stay on top in every view (NotesStore.sorted).
 */

@Composable
fun NoteFolderChips(
    folders: List<NoteFoldersCore.Folder>,
    notes: List<NotesStore.Note>,
    selection: String,
    onSelect: (String) -> Unit,
    onManage: () -> Unit
) {
    val counts = remember(notes, folders) {
        NoteFoldersCore.counts(notes, folders)
    }
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        FilterChip(
            selected = selection == NoteFoldersCore.ALL,
            onClick = { onSelect(NoteFoldersCore.ALL) },
            label = {
                Text(
                    stringResource(R.string.i28e_folder_all) +
                        " (" + notes.size + ")"
                )
            }
        )
        FilterChip(
            selected = selection == NoteFoldersCore.NO_FOLDER,
            onClick = { onSelect(NoteFoldersCore.NO_FOLDER) },
            label = {
                Text(
                    stringResource(R.string.i28e_folder_none) +
                        " (" + (counts[NoteFoldersCore.NO_FOLDER] ?: 0) + ")"
                )
            }
        )
        folders.forEach { folder ->
            FilterChip(
                selected = selection == folder.id,
                onClick = { onSelect(folder.id) },
                label = {
                    Text(folder.name + " (" + (counts[folder.id] ?: 0) + ")")
                }
            )
        }
        TextButton(onClick = onManage) {
            Icon(
                lephonoActionIcon("edit"),
                contentDescription = null,
                modifier = Modifier.size(16.dp)
            )
            Spacer(Modifier.size(4.dp))
            Text(stringResource(R.string.i28e_folder_manage))
        }
    }
}

/** Folder assignment inside the note editor (chips + inline create). */
@Composable
fun NoteFolderField(
    folderId: String,
    onFolderChange: (String) -> Unit
) {
    val context = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    var creating by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("") }
    val folders = remember(tick) { NoteFoldersStore.all(context) }

    Column {
        Text(
            stringResource(R.string.i28e_folder_label),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = folderId.isBlank(),
                onClick = { onFolderChange("") },
                label = { Text(stringResource(R.string.i28e_folder_none)) }
            )
            folders.forEach { folder ->
                FilterChip(
                    selected = folderId == folder.id,
                    onClick = { onFolderChange(folder.id) },
                    label = { Text(folder.name) }
                )
            }
            FilterChip(
                selected = false,
                onClick = { creating = true },
                label = { Text(stringResource(R.string.i28e_folder_new)) }
            )
        }
    }
    if (creating) {
        AlertDialog(
            onDismissRequest = { creating = false },
            title = { Text(stringResource(R.string.i28e_folder_new)) },
            text = {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    label = { Text(stringResource(R.string.i28e_folder_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    enabled = NoteFoldersCore.nameValid(newName, folders),
                    onClick = {
                        NoteFoldersStore.create(context, newName)?.let {
                            onFolderChange(it.id)
                        }
                        newName = ""
                        creating = false
                        tick++
                    }
                ) { Text(stringResource(R.string.save)) }
            },
            dismissButton = {
                TextButton(onClick = { creating = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }
}

@Composable
fun ManageNoteFoldersDialog(
    onChanged: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    var newName by remember { mutableStateOf("") }
    var renaming by remember { mutableStateOf<NoteFoldersCore.Folder?>(null) }
    var renameText by remember { mutableStateOf("") }
    var deleting by remember { mutableStateOf<NoteFoldersCore.Folder?>(null) }
    val folders = remember(tick) { NoteFoldersStore.all(context) }

    fun changed() {
        tick++
        onChanged()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.i28e_folder_manage)) },
        text = {
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 480.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                if (folders.isEmpty()) {
                    Text(
                        stringResource(R.string.i28e_folder_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                folders.forEach { folder ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            folder.name,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = {
                            renaming = folder
                            renameText = folder.name
                        }) {
                            Icon(
                                lephonoActionIcon("edit"),
                                contentDescription = stringResource(
                                    R.string.i28e_folder_rename
                                )
                            )
                        }
                        IconButton(onClick = { deleting = folder }) {
                            Icon(
                                lephonoActionIcon("delete"),
                                contentDescription = stringResource(
                                    R.string.delete
                                )
                            )
                        }
                    }
                }
                Spacer(Modifier.size(10.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = newName,
                        onValueChange = { newName = it },
                        label = {
                            Text(stringResource(R.string.i28e_folder_name))
                        },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        enabled = NoteFoldersCore.nameValid(newName, folders),
                        onClick = {
                            NoteFoldersStore.create(context, newName)
                            newName = ""
                            changed()
                        }
                    ) { Text(stringResource(R.string.i28e_folder_new)) }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.close))
            }
        }
    )

    renaming?.let { folder ->
        AlertDialog(
            onDismissRequest = { renaming = null },
            title = { Text(stringResource(R.string.i28e_folder_rename)) },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { renameText = it },
                    label = { Text(stringResource(R.string.i28e_folder_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    enabled = NoteFoldersCore.nameValid(
                        renameText, folders, exceptId = folder.id
                    ),
                    onClick = {
                        NoteFoldersStore.rename(context, folder.id, renameText)
                        renaming = null
                        changed()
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
    deleting?.let { folder ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.i28e_folder_delete_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.i28e_folder_delete_body, folder.name
                    )
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    NoteFoldersStore.delete(context, folder.id)
                    deleting = null
                    changed()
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
