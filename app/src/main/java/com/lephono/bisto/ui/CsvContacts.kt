package com.lephono.bisto.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lephono.bisto.AppModel
import com.lephono.bisto.R
import com.lephono.bisto.core.Contact
import com.lephono.bisto.core.ContactCsv
import com.lephono.bisto.core.ContactTransfer
import com.lephono.bisto.data.ContactCsvTransfer
import com.lephono.bisto.data.ContactTransferData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * CSV import/export actions shared by Contacts and Settings > Import/Export
 * (Batch A). Import is preview-first: rows can be selected, duplicates show
 * their reason with Merge (field choice) / Keep both / Delete row, bad rows
 * are listed as skipped, and unknown columns are named — nothing is written
 * until the user confirms. Export shows its fields first and writes UTF-8
 * with BOM so Arabic names open correctly in Excel.
 */
@Composable
fun CsvImportExportActions(
    model: AppModel,
    exportContacts: List<Contact>,
    compact: Boolean,
    onStatus: (String) -> Unit,
    onImported: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var preview by remember { mutableStateOf<ContactCsv.ParseResult?>(null) }
    var decisions by remember {
        mutableStateOf<List<ContactCsv.Decision>>(emptyList())
    }
    var choosingExportFields by remember { mutableStateOf(false) }
    var exportFields by remember {
        mutableStateOf(ContactCsv.EXPORT_FIELDS.toSet())
    }
    var pendingExportFields by remember {
        mutableStateOf(ContactCsv.EXPORT_FIELDS.toSet())
    }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) {
            onStatus(context.getString(R.string.ft8_cancelled))
        } else {
            scope.launch {
                try {
                    val parsed = withContext(Dispatchers.IO) {
                        // Picker is MIME-filtered, but a provider can
                        // still mislabel: validate content as CSV
                        // before parsing, never on trust.
                        val file = ContactTransferData.readImportFile(
                            context, uri
                        )
                        when (ContactTransfer.validate(
                            file.mime, file.displayName, file.text,
                            setOf(ContactTransfer.Format.CSV)
                        )) {
                            is ContactTransfer.Validation.Accepted ->
                                ContactCsv.parse(file.text)
                            is ContactTransfer.Validation.Rejected ->
                                throw IllegalStateException(
                                    context.getString(
                                        R.string.ft8_unsupported,
                                        file.displayName ?: file.mime ?: ""
                                    )
                                )
                        }
                    }
                    if (parsed.rows.isEmpty() && parsed.badRows.isEmpty()) {
                        onStatus(context.getString(R.string.c18_import_none))
                    } else {
                        val annotated = withContext(Dispatchers.IO) {
                            val existing = model.contacts.value
                            val existingRows = ContactCsvTransfer.exportRows(
                                context, existing, model.systemGroups.value,
                                model.myGroups.value, model.myMembership.value
                            )
                            ContactCsv.annotate(
                                parsed.rows,
                                existing.mapNotNull { contact ->
                                    existingRows[contact.lookupKey]?.let { row ->
                                        ContactCsv.Existing(
                                            contact.lookupKey, row
                                        )
                                    }
                                }
                            )
                        }
                        decisions = annotated.map { item ->
                            ContactCsv.Decision(
                                row = item.row,
                                selected = true,
                                duplicate = item.duplicate,
                                action =
                                    ContactCsv.DuplicateAction.DELETE_ROW,
                                mergeFields = item.duplicate?.let { dup ->
                                    ContactCsv.defaultMergeFields(
                                        item.row, dup.existingRow
                                    )
                                } ?: emptySet()
                            )
                        }
                        preview = parsed
                    }
                } catch (t: Throwable) {
                    onStatus(
                        t.message
                            ?: context.getString(R.string.csv_read_failed)
                    )
                }
            }
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv")
    ) { uri ->
        if (uri == null) {
            onStatus(context.getString(R.string.ft8_cancelled))
        } else {
            scope.launch {
                try {
                    val count = withContext(Dispatchers.IO) {
                        if (exportContacts.isEmpty()) {
                            0
                        } else {
                            val rows = ContactCsvTransfer.exportRows(
                                context, exportContacts,
                                model.systemGroups.value,
                                model.myGroups.value,
                                model.myMembership.value
                            ).values.toList()
                            val text = ContactCsv.build(
                                rows, pendingExportFields
                            )
                            context.contentResolver.openOutputStream(uri)
                                ?.use { out ->
                                    // build() prefixes U+FEFF; encoding it
                                    // as UTF-8 writes the EF BB BF BOM.
                                    out.write(text.toByteArray(Charsets.UTF_8))
                                } ?: throw IllegalStateException(
                                "no output stream"
                            )
                            rows.size
                        }
                    }
                    onStatus(
                        if (count > 0) {
                            context.getString(R.string.csv_export_done, count)
                        } else {
                            context.getString(R.string.csv_export_none)
                        }
                    )
                } catch (t: Throwable) {
                    onStatus(
                        context.getString(
                            R.string.ft8_export_failed,
                            t.message ?: t.javaClass.simpleName
                        )
                    )
                }
            }
        }
    }

    if (compact) {
        TextButton(onClick = {
            importLauncher.launch(
                ContactTransfer.CSV_MIMES
            )
        }) { Text(stringResource(R.string.csv_import)) }
        TextButton(onClick = { choosingExportFields = true }) {
            Text(stringResource(R.string.csv_export))
        }
    } else {
        Button(onClick = { choosingExportFields = true }) {
            Text(stringResource(R.string.csv_export))
        }
        Spacer(Modifier.size(6.dp))
        Button(onClick = {
            importLauncher.launch(
                ContactTransfer.CSV_MIMES
            )
        }) { Text(stringResource(R.string.csv_import)) }
    }

    // ---- Export: fields shown (and chosen) before the file is created ----
    if (choosingExportFields) {
        AlertDialog(
            onDismissRequest = { choosingExportFields = false },
            title = { Text(stringResource(R.string.csv_export_title)) },
            text = {
                Column {
                    Text(
                        stringResource(
                            R.string.csv_export_body, exportContacts.size
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.size(8.dp))
                    LazyColumn(Modifier.heightIn(max = 420.dp)) {
                        items(ContactCsv.EXPORT_FIELDS) { field ->
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = field == ContactCsv.Field.NAME ||
                                        field in exportFields,
                                    enabled = field != ContactCsv.Field.NAME,
                                    onCheckedChange = { checked ->
                                        exportFields = if (checked) {
                                            exportFields + field
                                        } else {
                                            exportFields - field
                                        }
                                    }
                                )
                                Text(csvFieldLabel(field))
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = exportContacts.isNotEmpty(),
                    onClick = {
                        pendingExportFields = exportFields
                        choosingExportFields = false
                        exportLauncher.launch("lephono-contacts.csv")
                    }
                ) { Text(stringResource(R.string.csv_export)) }
            },
            dismissButton = {
                TextButton(onClick = { choosingExportFields = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    // ---- Import preview ---------------------------------------------------
    val parsed = preview
    if (parsed != null) {
        val duplicateCount = decisions.count { it.duplicate != null }
        val selectedCount = decisions.count { it.selected }
        AlertDialog(
            onDismissRequest = { preview = null },
            title = { Text(stringResource(R.string.csv_import_title)) },
            text = {
                LazyColumn(Modifier.heightIn(max = 560.dp)) {
                    item {
                        Text(
                            stringResource(
                                R.string.csv_preview_summary,
                                parsed.rows.size, duplicateCount,
                                parsed.badRows.size
                            ),
                            style = MaterialTheme.typography.bodySmall
                        )
                        if (!parsed.hasRecognizedColumns) {
                            Text(
                                stringResource(R.string.csv_no_recognized),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.padding(top = 6.dp)
                            )
                        }
                        if (parsed.unknownColumns.isNotEmpty()) {
                            Text(
                                stringResource(
                                    R.string.csv_unknown_columns,
                                    parsed.unknownColumns.joinToString(", ")
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.padding(top = 6.dp)
                            )
                        }
                        if (parsed.ignoredColumns.isNotEmpty()) {
                            Text(
                                stringResource(
                                    R.string.csv_ignored_columns,
                                    parsed.ignoredColumns.joinToString(", ")
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme
                                    .onSurfaceVariant,
                                modifier = Modifier.padding(top = 6.dp)
                            )
                        }
                        if (decisions.isNotEmpty()) {
                            Row(
                                horizontalArrangement =
                                    Arrangement.spacedBy(8.dp)
                            ) {
                                TextButton(onClick = {
                                    decisions = decisions.map {
                                        it.copy(selected = true)
                                    }
                                }) {
                                    Text(stringResource(R.string.csv_select_all))
                                }
                                TextButton(onClick = {
                                    decisions = decisions.map {
                                        it.copy(selected = false)
                                    }
                                }) {
                                    Text(
                                        stringResource(R.string.csv_select_none)
                                    )
                                }
                            }
                        }
                    }

                    items(decisions, key = { it.row.rowNumber }) { decision ->
                        CsvPreviewRow(
                            decision = decision,
                            onChange = { updated ->
                                decisions = decisions.map {
                                    if (it.row.rowNumber ==
                                        updated.row.rowNumber
                                    ) {
                                        updated
                                    } else {
                                        it
                                    }
                                }
                            }
                        )
                    }

                    if (parsed.badRows.isNotEmpty()) {
                        item {
                            Spacer(Modifier.size(10.dp))
                            Text(
                                stringResource(
                                    R.string.csv_bad_rows,
                                    parsed.badRows.size
                                ),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                        items(parsed.badRows, key = { it.rowNumber }) { bad ->
                            Text(
                                stringResource(
                                    R.string.csv_row_number, bad.rowNumber
                                ) + " · " + csvBadReasonLabel(bad.reason) +
                                    if (bad.preview.isNotBlank()) {
                                        " · " + bad.preview
                                    } else {
                                        ""
                                    },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme
                                    .onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(vertical = 3.dp)
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = selectedCount > 0,
                    onClick = {
                        val chosen = decisions
                        val badCount = parsed.badRows.size
                        preview = null
                        scope.launch {
                            try {
                                val result = withContext(Dispatchers.IO) {
                                    ContactCsvTransfer.importDecisions(
                                        context, model.contacts.value,
                                        model.systemGroups.value,
                                        model.myGroups.value,
                                        model.myMembership.value,
                                        chosen
                                    )
                                }
                                val summary = context.getString(
                                    R.string.csv_import_done,
                                    result.added, result.merged,
                                    result.skipped + badCount,
                                    result.failed
                                )
                                onStatus(
                                    if (result.failed > 0) {
                                        context.getString(
                                            R.string.ft8_result_partial
                                        ) + " · " + summary
                                    } else {
                                        summary
                                    }
                                )
                                model.refreshContacts()
                                model.refreshLocal()
                                onImported()
                            } catch (t: Throwable) {
                                onStatus(
                                    context.getString(R.string.csv_read_failed)
                                )
                            }
                        }
                    }
                ) {
                    Text(
                        stringResource(
                            R.string.csv_import_selected, selectedCount
                        )
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { preview = null }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }
}

@Composable
private fun CsvPreviewRow(
    decision: ContactCsv.Decision,
    onChange: (ContactCsv.Decision) -> Unit
) {
    val row = decision.row
    val duplicate = decision.duplicate
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(
                checked = decision.selected,
                onCheckedChange = { onChange(decision.copy(selected = it)) }
            )
            Column(Modifier.weight(1f)) {
                Text(
                    row.displayName,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    stringResource(R.string.csv_row_number, row.rowNumber) +
                        listOf(row.phones.firstOrNull(), row.emails.firstOrNull())
                            .filterNotNull()
                            .joinToString("") { " · $it" },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (duplicate != null) {
            // stringResource cannot be called inside joinToString's
            // lambda; resolve the labels in a plain loop first.
            val reasonLabels = ArrayList<String>()
            for (reason in duplicate.reasons) {
                reasonLabels.add(
                    stringResource(
                        when (reason) {
                            ContactCsv.DuplicateReason.SAME_PHONE ->
                                R.string.csv_reason_phone
                            ContactCsv.DuplicateReason.SAME_EMAIL ->
                                R.string.csv_reason_email
                            ContactCsv.DuplicateReason.SAME_NAME ->
                                R.string.csv_reason_name
                        }
                    )
                )
            }
            val reasons = reasonLabels.joinToString(" · ")
            Text(
                stringResource(
                    R.string.csv_duplicate_of, duplicate.existingName
                ) + " · " + reasons,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(start = 48.dp)
            )
            Row(
                Modifier.padding(start = 48.dp)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(
                    ContactCsv.DuplicateAction.MERGE to R.string.csv_merge,
                    ContactCsv.DuplicateAction.KEEP_BOTH to
                        R.string.csv_keep_both,
                    ContactCsv.DuplicateAction.DELETE_ROW to
                        R.string.csv_delete_row
                ).forEach { (action, labelRes) ->
                    FilterChip(
                        selected = decision.action == action,
                        onClick = { onChange(decision.copy(action = action)) },
                        label = { Text(stringResource(labelRes)) }
                    )
                }
            }
            if (decision.action == ContactCsv.DuplicateAction.MERGE) {
                val available = ContactCsv.availableMergeFields(
                    row, duplicate.existingRow
                )
                Text(
                    stringResource(R.string.csv_merge_fields),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 48.dp, top = 4.dp)
                )
                available.forEach { field ->
                    Row(
                        Modifier.padding(start = 48.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = field in decision.mergeFields,
                            onCheckedChange = { checked ->
                                onChange(
                                    decision.copy(
                                        mergeFields = if (checked) {
                                            decision.mergeFields + field
                                        } else {
                                            decision.mergeFields - field
                                        }
                                    )
                                )
                            }
                        )
                        Text(
                            stringResource(
                                R.string.csv_field_choice,
                                csvFieldLabel(field),
                                csvFieldValue(row, field),
                                csvFieldValue(duplicate.existingRow, field)
                                    .ifBlank { "—" }
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun csvFieldLabel(field: ContactCsv.Field): String = stringResource(
    when (field) {
        ContactCsv.Field.NAME -> R.string.csv_field_name
        ContactCsv.Field.NICKNAME -> R.string.csv_field_nickname
        ContactCsv.Field.PHONES -> R.string.csv_field_phones
        ContactCsv.Field.EMAILS -> R.string.csv_field_emails
        ContactCsv.Field.BIRTHDAY -> R.string.birthday
        ContactCsv.Field.COMPANY -> R.string.company
        ContactCsv.Field.JOB_TITLE -> R.string.csv_field_job_title
        ContactCsv.Field.DEPARTMENT -> R.string.department
        ContactCsv.Field.ADDRESS -> R.string.csv_field_address
        ContactCsv.Field.STREET -> R.string.street
        ContactCsv.Field.CITY -> R.string.city
        ContactCsv.Field.COUNTRY -> R.string.country
        ContactCsv.Field.POSTAL_CODE -> R.string.postal_code
        ContactCsv.Field.MAP_LINK -> R.string.map_link
        ContactCsv.Field.PINNED -> R.string.pinned_label
        ContactCsv.Field.NOTE -> R.string.notes
        ContactCsv.Field.WEBSITES -> R.string.csv_field_websites
        ContactCsv.Field.GROUPS -> R.string.groups
        ContactCsv.Field.TAGS -> R.string.c19_tags
        ContactCsv.Field.STARRED -> R.string.csv_field_starred
        ContactCsv.Field.CUSTOM_FIELDS -> R.string.csv_field_custom
    }
)

private fun csvFieldValue(
    row: ContactCsv.Row,
    field: ContactCsv.Field
): String = when (field) {
    ContactCsv.Field.NAME -> row.name
    ContactCsv.Field.NICKNAME -> row.nickname
    ContactCsv.Field.PHONES -> row.phones.joinToString(", ")
    ContactCsv.Field.EMAILS -> row.emails.joinToString(", ")
    ContactCsv.Field.BIRTHDAY -> row.birthday
    ContactCsv.Field.COMPANY -> row.company
    ContactCsv.Field.JOB_TITLE -> row.jobTitle
    ContactCsv.Field.DEPARTMENT -> row.department
    ContactCsv.Field.ADDRESS -> row.address
    ContactCsv.Field.STREET -> row.street
    ContactCsv.Field.CITY -> row.city
    ContactCsv.Field.COUNTRY -> row.country
    ContactCsv.Field.POSTAL_CODE -> row.postalCode
    ContactCsv.Field.MAP_LINK -> row.mapLink
    ContactCsv.Field.PINNED -> if (row.pinned) "✓" else ""
    ContactCsv.Field.NOTE -> row.note
    ContactCsv.Field.WEBSITES -> row.websites.joinToString(", ")
    ContactCsv.Field.GROUPS -> row.groups.joinToString(", ")
    ContactCsv.Field.TAGS -> row.tags.joinToString(", ")
    ContactCsv.Field.STARRED -> if (row.starred) "★" else ""
    ContactCsv.Field.CUSTOM_FIELDS ->
        row.customFields.joinToString(", ") { "${it.first}: ${it.second}" }
}

@Composable
private fun csvBadReasonLabel(reason: ContactCsv.BadReason): String =
    stringResource(
        when (reason) {
            ContactCsv.BadReason.NO_IDENTITY -> R.string.csv_bad_no_identity
            ContactCsv.BadReason.COLUMN_COUNT -> R.string.csv_bad_column_count
            ContactCsv.BadReason.INVALID_PHONE -> R.string.csv_bad_invalid_phone
            ContactCsv.BadReason.INVALID_EMAIL -> R.string.csv_bad_invalid_email
            ContactCsv.BadReason.INVALID_BIRTHDAY ->
                R.string.csv_bad_invalid_birthday
            ContactCsv.BadReason.UNTERMINATED_QUOTE ->
                R.string.csv_bad_unterminated
            ContactCsv.BadReason.NO_RECOGNIZED_COLUMNS ->
                R.string.csv_bad_no_recognized
        }
    )
