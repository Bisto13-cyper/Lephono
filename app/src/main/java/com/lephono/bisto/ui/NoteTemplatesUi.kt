package com.lephono.bisto.ui

import androidx.compose.foundation.clickable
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
import androidx.compose.material3.RadioButton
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
import com.lephono.bisto.core.NoteTemplatesCore
import com.lephono.bisto.data.NoteTemplatesStore
import com.lephono.bisto.data.NotesStore
import com.lephono.bisto.data.PostCall
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Note templates UI (#30, 1.9.28).
 *
 * Normal use (Notes): pick a template, fill its {{fields}}, the
 * result opens as a new note. Manage: create/edit/delete own
 * templates (built-ins are read-only; duplicate to customize).
 *
 * Post-call use: write the text, choose a template, then choose
 * EXACTLY where the text goes inside it (a {{field}}, under a
 * ## section, the title, or the end) with a live preview — the text
 * lands there verbatim and nowhere else.
 */

private fun knownValues(
    contact: String = "",
    number: String = ""
): Map<String, String> {
    val now = Date()
    return mapOf(
        "contact" to contact,
        "number" to number,
        "date" to SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
            .format(now),
        "time" to SimpleDateFormat("HH:mm", Locale.getDefault()).format(now)
    )
}

@Composable
fun NoteTemplatesDialog(
    onUse: (NoteTemplatesCore.FilledNote) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    var filling by remember {
        mutableStateOf<NoteTemplatesCore.Template?>(null)
    }
    var editing by remember {
        mutableStateOf<NoteTemplatesCore.Template?>(null)
    }
    var creating by remember { mutableStateOf(false) }
    val templates = remember(tick) { NoteTemplatesStore.all(context) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.i28e_tpl_title)) },
        text = {
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 520.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    stringResource(R.string.i28e_tpl_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.size(8.dp))
                templates.forEach { template ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { filling = template }
                            .padding(vertical = 6.dp)
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                template.name,
                                style = MaterialTheme.typography.bodyLarge
                            )
                            Text(
                                if (template.builtin) {
                                    stringResource(R.string.i28e_tpl_builtin)
                                } else {
                                    stringResource(R.string.i28e_tpl_mine)
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme
                                    .onSurfaceVariant
                            )
                        }
                        if (!template.builtin) {
                            IconButton(onClick = { editing = template }) {
                                Icon(
                                    lephonoActionIcon("edit"),
                                    contentDescription = stringResource(
                                        R.string.i28e_tpl_edit
                                    )
                                )
                            }
                            IconButton(onClick = {
                                NoteTemplatesStore.delete(context, template.id)
                                tick++
                            }) {
                                Icon(
                                    lephonoActionIcon("delete"),
                                    contentDescription = stringResource(
                                        R.string.delete
                                    )
                                )
                            }
                        } else {
                            TextButton(onClick = {
                                NoteTemplatesStore.upsert(
                                    context,
                                    template.copy(
                                        id = "",
                                        name = template.name + " " +
                                            context.getString(
                                                R.string.i28e_tpl_copy_suffix
                                            ),
                                        builtin = false
                                    )
                                )
                                tick++
                            }) {
                                Text(
                                    stringResource(R.string.i28e_tpl_duplicate)
                                )
                            }
                        }
                    }
                }
                TextButton(onClick = { creating = true }) {
                    Icon(
                        lephonoActionIcon("add"),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.size(6.dp))
                    Text(stringResource(R.string.i28e_tpl_new))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.close))
            }
        }
    )

    filling?.let { template ->
        TemplateFillDialog(
            template = template,
            onDismiss = { filling = null },
            onConfirm = { filled ->
                filling = null
                onUse(filled)
            }
        )
    }
    if (creating) {
        TemplateEditorDialog(
            initial = null,
            onDismiss = { creating = false },
            onSaved = {
                creating = false
                tick++
            }
        )
    }
    editing?.let { template ->
        TemplateEditorDialog(
            initial = template,
            onDismiss = { editing = null },
            onSaved = {
                editing = null
                tick++
            }
        )
    }
}

@Composable
private fun TemplateFillDialog(
    template: NoteTemplatesCore.Template,
    onDismiss: () -> Unit,
    onConfirm: (NoteTemplatesCore.FilledNote) -> Unit
) {
    val fields = remember(template.id) {
        NoteTemplatesCore.userFields(template)
    }
    var values by remember(template.id) {
        mutableStateOf(fields.associateWith { "" })
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(template.name) },
        text = {
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 480.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (fields.isEmpty()) {
                    Text(
                        stringResource(R.string.i28e_tpl_no_fields),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                fields.forEach { field ->
                    OutlinedTextField(
                        value = values[field] ?: "",
                        onValueChange = { input ->
                            values = values + (field to input)
                        },
                        label = { Text(field) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onConfirm(
                    NoteTemplatesCore.instantiate(
                        template,
                        knownValues = knownValues(),
                        fieldValues = values
                    )
                )
            }) { Text(stringResource(R.string.i28e_tpl_use)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        }
    )
}

@Composable
private fun TemplateEditorDialog(
    initial: NoteTemplatesCore.Template?,
    onDismiss: () -> Unit,
    onSaved: () -> Unit
) {
    val context = LocalContext.current
    var name by remember(initial?.id) { mutableStateOf(initial?.name ?: "") }
    var title by remember(initial?.id) {
        mutableStateOf(initial?.titleTemplate ?: "")
    }
    var body by remember(initial?.id) {
        mutableStateOf(initial?.bodyTemplate ?: "")
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                stringResource(
                    if (initial == null) R.string.i28e_tpl_new
                    else R.string.i28e_tpl_edit
                )
            )
        },
        text = {
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 520.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    stringResource(R.string.i28e_tpl_editor_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.i28e_tpl_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text(stringResource(R.string.notes_title_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = body,
                    onValueChange = { body = it },
                    label = { Text(stringResource(R.string.notes_body_hint)) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 140.dp)
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank(),
                onClick = {
                    NoteTemplatesStore.upsert(
                        context,
                        NoteTemplatesCore.Template(
                            id = initial?.id ?: "",
                            name = name,
                            titleTemplate = title,
                            bodyTemplate = body,
                            builtin = false
                        )
                    )
                    onSaved()
                }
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
 * Post-call template note (#30): the written text + chosen template
 * + chosen exact destination inside it, previewed before saving.
 * Saves a Notes-section note linked by name/number to the call.
 */
@Composable
fun PostCallTemplateNoteDialog(
    info: PostCall.Info,
    onDismiss: () -> Unit,
    onSaved: () -> Unit
) {
    val context = LocalContext.current
    val templates = remember { NoteTemplatesStore.all(context) }
    var text by remember { mutableStateOf("") }
    var template by remember {
        mutableStateOf<NoteTemplatesCore.Template?>(templates.firstOrNull())
    }
    var target by remember {
        mutableStateOf<NoteTemplatesCore.Target?>(null)
    }
    val targets = remember(template?.id) {
        template?.let { NoteTemplatesCore.placementTargets(it) }
            ?: emptyList()
    }
    // Keep the chosen destination valid for the chosen template.
    val effectiveTarget = target?.takeIf { it in targets }
        ?: targets.firstOrNull()
    val preview = remember(template?.id, effectiveTarget, text) {
        val chosen = template
        val destination = effectiveTarget
        if (chosen == null || destination == null) {
            null
        } else {
            NoteTemplatesCore.applyPlacement(
                chosen, destination, text,
                knownValues = knownValues(info.name, info.number)
            )
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.i28e_tpl_postcall_title)) },
        text = {
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 560.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = {
                        Text(stringResource(R.string.i28e_tpl_postcall_text))
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 72.dp)
                )
                Spacer(Modifier.size(12.dp))
                Text(
                    stringResource(R.string.i28e_tpl_choose_template),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    templates.forEach { candidate ->
                        FilterChip(
                            selected = template?.id == candidate.id,
                            onClick = {
                                template = candidate
                                target = null
                            },
                            label = { Text(candidate.name) }
                        )
                    }
                }
                Spacer(Modifier.size(12.dp))
                Text(
                    stringResource(R.string.i28e_tpl_choose_destination),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                targets.forEach { candidate ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { target = candidate }
                            .padding(vertical = 2.dp)
                    ) {
                        RadioButton(
                            selected = effectiveTarget == candidate,
                            onClick = { target = candidate }
                        )
                        Text(
                            targetLabel(candidate),
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
                if (preview != null && text.isNotBlank()) {
                    Spacer(Modifier.size(12.dp))
                    Text(
                        stringResource(R.string.i28e_tpl_preview),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (preview.title.isNotBlank()) {
                        Text(
                            preview.title,
                            style = MaterialTheme.typography.titleSmall
                        )
                    }
                    Text(
                        preview.body,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = text.isNotBlank() && preview != null,
                onClick = {
                    val filled = preview ?: return@TextButton
                    val now = System.currentTimeMillis()
                    val note = NotesStore.Note(
                        id = "call-template-" + now.toString(36) + "-" +
                            (0..0xFFFFFF).random().toString(36),
                        title = filled.title.ifBlank {
                            info.name.ifBlank { info.number }
                        },
                        body = filled.body,
                        createdAt = now,
                        updatedAt = now,
                        contactName = info.name,
                        number = info.number,
                        source = "call",
                        callStart = info.startedAt
                    )
                    NotesStore.upsert(context, note)
                    onSaved()
                }
            ) { Text(stringResource(R.string.save_note)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        }
    )
}

@Composable
private fun targetLabel(target: NoteTemplatesCore.Target): String =
    when (target) {
        is NoteTemplatesCore.Target.Placeholder -> stringResource(
            R.string.i28e_tpl_target_field, target.field
        )
        is NoteTemplatesCore.Target.UnderSection -> stringResource(
            R.string.i28e_tpl_target_section, target.heading
        )
        NoteTemplatesCore.Target.Title ->
            stringResource(R.string.i28e_tpl_target_title)
        NoteTemplatesCore.Target.EndOfNote ->
            stringResource(R.string.i28e_tpl_target_end)
    }
