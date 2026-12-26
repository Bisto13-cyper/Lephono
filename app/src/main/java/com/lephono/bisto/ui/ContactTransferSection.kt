package com.lephono.bisto.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.lephono.bisto.AppModel
import com.lephono.bisto.R
import com.lephono.bisto.core.Contact
import com.lephono.bisto.core.ContactTransfer
import com.lephono.bisto.data.ContactTransferData
import com.lephono.bisto.ui.screens.DriveBackupSection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Item 8 Import/Export section. Export selection combines all /
 * groups / tags (a contact carrying the tag on ANY field) /
 * individuals by union; import parses first, shows a summary with
 * duplicates, and combines all / groups / tags / individuals the
 * same way before anything is written. The picker is MIME-filtered
 * to the supported formats (VCF, CSV, Lephono backup JSON) and the
 * picked file is still content-validated, so a mislabelled file from
 * any route — including Google Drive chosen inside the system
 * picker, which is a file route, not Drive sign-in — is refused
 * with a clear message instead of being parsed on trust.
 *
 * Signed-in Drive backup is embedded below ([DriveBackupSection]):
 * it backs up everything, and a downloaded backup lands in this
 * section's selective import preview (contacts/groups/tags only;
 * full restore incl. messages/settings stays in Backup Manager).
 * OAuth refusals surface verbatim there; nothing reports success
 * that did not happen. Selected export to Drive goes through the
 * system picker choosing Drive as the destination.
 *
 * Coordinator wiring (Settings): render this inside
 * ImportExportManager, e.g. `ContactTransferSection(model)`, and
 * point the old VCF/CSV launch arrays at
 * [ContactTransfer.VCF_MIMES] / [ContactTransfer.CSV_MIMES] (no
 * wildcard) or remove those buttons in favour of this section.
 */
@Composable
fun ContactTransferSection(
    model: AppModel,
    onStatus: (String) -> Unit = {},
    showDrive: Boolean = true
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val contacts = model.contacts.collectAsState().value
    val systemGroups = model.systemGroups.collectAsState().value
    val myGroups = model.myGroups.collectAsState().value
    val membership = model.myMembership.collectAsState().value
    val settings = model.settings.collectAsState().value

    var tick by remember { mutableStateOf(0) }
    var status by remember { mutableStateOf<String?>(null) }
    fun report(message: String) {
        status = message
        onStatus(message)
    }

    var exportTab by remember { mutableStateOf(true) }

    // ---- Export selection state ---------------------------------------
    var exportAll by remember { mutableStateOf(false) }
    var exportGroupKeys by remember { mutableStateOf<Set<String>>(emptySet()) }
    var exportTagIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var exportIndividuals by remember { mutableStateOf<Set<String>>(emptySet()) }
    var exportFormat by remember {
        mutableStateOf(ContactTransfer.Format.VCF)
    }
    var exportQuery by remember { mutableStateOf("") }
    var confirmingExport by remember { mutableStateOf(false) }
    var pendingExport by remember {
        mutableStateOf<Pair<List<Contact>, ContactTransfer.Format>?>(null)
    }

    val refs = remember(contacts, systemGroups, myGroups, membership, tick) {
        ContactTransferData.contactRefs(
            context, contacts, systemGroups, myGroups, membership
        )
    }
    val tagOptions = remember(contacts, tick) {
        ContactTransferData.tagOptions(context, contacts)
    }
    val exportSelection = ContactTransfer.ExportSelection(
        all = exportAll,
        groupKeys = exportGroupKeys,
        tagIds = exportTagIds,
        individualKeys = exportIndividuals
    )
    val selectedKeys = remember(refs, exportSelection) {
        ContactTransfer.resolveExport(refs, exportSelection).toSet()
    }
    val selectedContacts = contacts.filter { it.lookupKey in selectedKeys }
    val bareMembers = ContactTransferData.bareMemberCount(
        myGroups, membership, exportGroupKeys, exportAll
    )

    fun handleExportResult(
        uri: android.net.Uri?,
        format: ContactTransfer.Format
    ) {
        val pending = pendingExport
        pendingExport = null
        if (uri == null) {
            report(context.getString(R.string.ft8_cancelled))
            return
        }
        if (pending == null || pending.second != format) return
        val chosen = pending.first
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val text = ContactTransferData.buildExport(
                        context, format, chosen, systemGroups, myGroups,
                        membership,
                        includeBareGroupKeys = if (exportAll) {
                            myGroups.map { it.hideKey }.toSet()
                        } else {
                            exportGroupKeys
                        }
                    )
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(text.toByteArray(Charsets.UTF_8))
                    } ?: throw IllegalStateException("no output stream")
                }
                report(
                    context.getString(
                        R.string.ft8_export_done, chosen.size,
                        format.name
                    )
                )
            } catch (t: Throwable) {
                report(
                    context.getString(
                        R.string.ft8_export_failed,
                        t.message ?: t.javaClass.simpleName
                    )
                )
            }
        }
    }

    val exportVcfLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(
            ContactTransfer.mimeFor(ContactTransfer.Format.VCF)
        )
    ) { uri -> handleExportResult(uri, ContactTransfer.Format.VCF) }
    val exportCsvLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(
            ContactTransfer.mimeFor(ContactTransfer.Format.CSV)
        )
    ) { uri -> handleExportResult(uri, ContactTransfer.Format.CSV) }
    val exportJsonLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(
            ContactTransfer.mimeFor(ContactTransfer.Format.BACKUP_JSON)
        )
    ) { uri -> handleExportResult(uri, ContactTransfer.Format.BACKUP_JSON) }

    // ---- Import state ---------------------------------------------------
    var plan by remember {
        mutableStateOf<ContactTransferData.ImportPlan?>(null)
    }
    var importAll by remember { mutableStateOf(true) }
    var importGroupLabels by remember { mutableStateOf<Set<String>>(emptySet()) }
    var importTagLabels by remember { mutableStateOf<Set<String>>(emptySet()) }
    var importIndices by remember { mutableStateOf<Set<Int>>(emptySet()) }
    var policy by remember {
        mutableStateOf(ContactTransfer.DuplicatePolicy.SKIP)
    }
    var applying by remember { mutableStateOf(false) }

    fun showPlan(newPlan: ContactTransferData.ImportPlan) {
        plan = newPlan
        importAll = true
        importGroupLabels = emptySet()
        importTagLabels = emptySet()
        importIndices = emptySet()
        policy = ContactTransfer.DuplicatePolicy.SKIP
        exportTab = false
    }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) {
            report(context.getString(R.string.ft8_cancelled))
        } else {
            scope.launch {
                try {
                    val parsed = withContext(Dispatchers.IO) {
                        val file = ContactTransferData.readImportFile(
                            context, uri
                        )
                        when (val validation = ContactTransfer.validate(
                            file.mime, file.displayName, file.text
                        )) {
                            is ContactTransfer.Validation.Accepted ->
                                ContactTransferData.parseImport(
                                    file.text, validation.format, contacts
                                )
                            is ContactTransfer.Validation.Rejected ->
                                throw IllegalStateException(
                                    context.getString(
                                        when (validation.reason) {
                                            ContactTransfer.Reject.EMPTY ->
                                                R.string.ft8_empty_file
                                            else -> R.string.ft8_unsupported
                                        },
                                        file.displayName ?: file.mime ?: ""
                                    )
                                )
                        }
                    }
                    showPlan(parsed)
                    report(
                        context.getString(
                            R.string.ft8_import_summary,
                            parsed.candidates.size,
                            parsed.duplicateCount,
                            parsed.badCount
                        )
                    )
                } catch (t: Throwable) {
                    report(
                        context.getString(
                            R.string.ft8_import_failed,
                            t.message ?: t.javaClass.simpleName
                        )
                    )
                }
            }
        }
    }

    SectionCard {
        Text(
            stringResource(R.string.ft8_title),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary
        )
        Text(
            stringResource(R.string.ft8_body),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.size(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = exportTab,
                onClick = { exportTab = true },
                label = { Text(stringResource(R.string.ft8_export_tab)) }
            )
            FilterChip(
                selected = !exportTab,
                onClick = { exportTab = false },
                label = { Text(stringResource(R.string.ft8_import_tab)) }
            )
        }
        Spacer(Modifier.size(8.dp))

        if (exportTab) {
            Text(
                stringResource(
                    R.string.ft8_selected_count,
                    selectedContacts.size, contacts.size
                ),
                style = MaterialTheme.typography.bodyMedium
            )
            CheckRow(
                label = stringResource(R.string.ft8_export_all),
                checked = exportAll,
                onChange = { exportAll = it }
            )
            if (!exportAll) {
                SectionLabel(stringResource(R.string.groups))
                LazyColumn(Modifier.heightIn(max = 180.dp)) {
                    items(systemGroups + myGroups, key = { it.hideKey }) { group ->
                        val count = refs.count { group.hideKey in it.groupKeys }
                        CheckRow(
                            label = "${group.title} ($count)",
                            checked = group.hideKey in exportGroupKeys,
                            onChange = { checked ->
                                exportGroupKeys = if (checked) {
                                    exportGroupKeys + group.hideKey
                                } else {
                                    exportGroupKeys - group.hideKey
                                }
                            }
                        )
                    }
                }
                SectionLabel(stringResource(R.string.c19_tags))
                Text(
                    stringResource(R.string.ft8_tag_filter_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                LazyColumn(Modifier.heightIn(max = 180.dp)) {
                    items(tagOptions, key = { it.id }) { tag ->
                        val count = refs.count { tag.id in it.tagIds }
                        CheckRow(
                            label = "${tag.name} · ${tag.category} ($count)",
                            checked = tag.id in exportTagIds,
                            onChange = { checked ->
                                exportTagIds = if (checked) {
                                    exportTagIds + tag.id
                                } else {
                                    exportTagIds - tag.id
                                }
                            }
                        )
                    }
                }
                SectionLabel(stringResource(R.string.ft8_individuals))
                OutlinedTextField(
                    value = exportQuery,
                    onValueChange = { exportQuery = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = {
                        Text(stringResource(R.string.search_contacts))
                    },
                    singleLine = true
                )
                val shown = contacts.filter { contact ->
                    exportQuery.isBlank() ||
                        contact.name.contains(exportQuery, ignoreCase = true) ||
                        contact.numbers.any {
                            it.number.contains(exportQuery)
                        }
                }
                LazyColumn(Modifier.heightIn(max = 240.dp)) {
                    items(shown, key = { it.lookupKey }) { contact ->
                        CheckRow(
                            label = contact.name.ifBlank {
                                contact.primary?.number ?: ""
                            },
                            checked = contact.lookupKey in exportIndividuals,
                            onChange = { checked ->
                                exportIndividuals = if (checked) {
                                    exportIndividuals + contact.lookupKey
                                } else {
                                    exportIndividuals - contact.lookupKey
                                }
                            }
                        )
                    }
                }
            }
            Spacer(Modifier.size(8.dp))
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(
                    ContactTransfer.Format.VCF to R.string.ft8_format_vcf,
                    ContactTransfer.Format.CSV to R.string.ft8_format_csv,
                    ContactTransfer.Format.BACKUP_JSON to
                        R.string.ft8_format_json
                ).forEach { (format, labelRes) ->
                    FilterChip(
                        selected = exportFormat == format,
                        onClick = { exportFormat = format },
                        label = { Text(stringResource(labelRes)) }
                    )
                }
            }
            Text(
                stringResource(
                    when (exportFormat) {
                        ContactTransfer.Format.VCF -> R.string.ft8_note_vcf
                        ContactTransfer.Format.CSV -> R.string.ft8_note_csv
                        ContactTransfer.Format.BACKUP_JSON ->
                            R.string.ft8_note_json
                    }
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (bareMembers > 0 &&
                exportFormat != ContactTransfer.Format.BACKUP_JSON
            ) {
                Text(
                    stringResource(R.string.ft8_bare_members, bareMembers),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
            Spacer(Modifier.size(8.dp))
            Button(
                onClick = { confirmingExport = true },
                enabled = selectedContacts.isNotEmpty() ||
                    (bareMembers > 0 &&
                        exportFormat ==
                        ContactTransfer.Format.BACKUP_JSON)
            ) { Text(stringResource(R.string.ft8_export_action)) }
            if (selectedContacts.isEmpty() && bareMembers == 0) {
                Text(
                    stringResource(R.string.ft8_no_selection),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            Button(onClick = {
                importLauncher.launch(ContactTransfer.IMPORT_MIMES)
            }) { Text(stringResource(R.string.ft8_import_action)) }
            Text(
                stringResource(R.string.ft8_import_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            val currentPlan = plan
            if (currentPlan != null) {
                val selection = ContactTransfer.ImportSelection(
                    all = importAll,
                    groupLabels = importGroupLabels,
                    tagLabelKeys = importTagLabels,
                    indices = importIndices
                )
                val selectedIndices = ContactTransfer.resolveImport(
                    currentPlan.candidates, selection
                )
                Spacer(Modifier.size(8.dp))
                Text(
                    stringResource(
                        R.string.ft8_import_summary,
                        currentPlan.candidates.size,
                        currentPlan.duplicateCount,
                        currentPlan.badCount
                    ),
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    stringResource(
                        R.string.ft8_selected_count,
                        selectedIndices.size, currentPlan.candidates.size
                    ),
                    style = MaterialTheme.typography.bodySmall
                )
                if (currentPlan.unknownColumns.isNotEmpty()) {
                    Text(
                        stringResource(
                            R.string.ft8_unknown_columns,
                            currentPlan.unknownColumns.joinToString(", ")
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                val unmappedInFile =
                    currentPlan.unmappedGroupCounts.values.sum() +
                        currentPlan.unmappedTagCounts.values.sum()
                if (unmappedInFile > 0) {
                    Text(
                        stringResource(
                            R.string.ft8_unmapped, unmappedInFile
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                CheckRow(
                    label = stringResource(R.string.ft8_import_all),
                    checked = importAll,
                    onChange = { importAll = it }
                )
                if (!importAll) {
                    if (currentPlan.groupTitles.isNotEmpty()) {
                        SectionLabel(stringResource(R.string.groups))
                        LazyColumn(Modifier.heightIn(max = 160.dp)) {
                            items(currentPlan.groupTitles) { title ->
                                val key =
                                    ContactTransfer.groupLabelKey(title)
                                val count = currentPlan.candidates.count {
                                    candidate ->
                                    candidate.groups.any {
                                        ContactTransfer.groupLabelKey(it) ==
                                            key
                                    }
                                }
                                CheckRow(
                                    label = "$title ($count)",
                                    checked = key in importGroupLabels,
                                    onChange = { checked ->
                                        importGroupLabels = if (checked) {
                                            importGroupLabels + key
                                        } else {
                                            importGroupLabels - key
                                        }
                                    }
                                )
                            }
                        }
                    }
                    if (currentPlan.tagRefs.isNotEmpty()) {
                        SectionLabel(stringResource(R.string.c19_tags))
                        LazyColumn(Modifier.heightIn(max = 160.dp)) {
                            items(
                                currentPlan.tagRefs,
                                key = { it.labelKey }
                            ) { tag ->
                                val count = currentPlan.candidates.count {
                                    candidate ->
                                    candidate.tags.any {
                                        it.labelKey == tag.labelKey
                                    }
                                }
                                CheckRow(
                                    label = "${tag.name} · " +
                                        "${tag.category} ($count)",
                                    checked = tag.labelKey in importTagLabels,
                                    onChange = { checked ->
                                        importTagLabels = if (checked) {
                                            importTagLabels + tag.labelKey
                                        } else {
                                            importTagLabels - tag.labelKey
                                        }
                                    }
                                )
                            }
                        }
                    }
                    SectionLabel(stringResource(R.string.ft8_individuals))
                    val classifiedByIndex =
                        currentPlan.classified.associateBy { it.index }
                    LazyColumn(Modifier.heightIn(max = 260.dp)) {
                        items(
                            currentPlan.candidates,
                            key = { it.index }
                        ) { candidate ->
                            val classified = classifiedByIndex[candidate.index]
                            val duplicateLabel = when (
                                classified?.classification
                            ) {
                                ContactTransfer.DuplicateClass
                                    .DUPLICATE_EXISTING ->
                                    stringResource(
                                        R.string.ft8_duplicate_existing,
                                        classified.existingName
                                    )
                                ContactTransfer.DuplicateClass
                                    .DUPLICATE_IN_FILE ->
                                    stringResource(
                                        R.string.ft8_duplicate_in_file
                                    )
                                else -> ""
                            }
                            CheckRow(
                                label = candidate.displayName +
                                    (candidate.numbers.firstOrNull()
                                        ?.let { " · $it" } ?: "") +
                                    if (duplicateLabel.isNotEmpty()) {
                                        " · $duplicateLabel"
                                    } else {
                                        ""
                                    },
                                checked = candidate.index in importIndices,
                                onChange = { checked ->
                                    importIndices = if (checked) {
                                        importIndices + candidate.index
                                    } else {
                                        importIndices - candidate.index
                                    }
                                }
                            )
                        }
                    }
                }
                Spacer(Modifier.size(8.dp))
                Text(
                    stringResource(R.string.ft8_policy_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(
                        ContactTransfer.DuplicatePolicy.SKIP to
                            R.string.ft8_policy_skip,
                        ContactTransfer.DuplicatePolicy.MERGE to
                            R.string.ft8_policy_merge,
                        ContactTransfer.DuplicatePolicy.KEEP_BOTH to
                            R.string.ft8_policy_keep_both
                    ).forEach { (value, labelRes) ->
                        FilterChip(
                            selected = policy == value,
                            onClick = { policy = value },
                            label = { Text(stringResource(labelRes)) }
                        )
                    }
                }
                Spacer(Modifier.size(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            if (applying) return@Button
                            applying = true
                            val chosenPlan = currentPlan
                            val chosenSelection = selection
                            val chosenPolicy = policy
                            scope.launch {
                                try {
                                    val result = withContext(
                                        Dispatchers.IO
                                    ) {
                                        ContactTransferData.applyImport(
                                            context, chosenPlan,
                                            chosenSelection, chosenPolicy,
                                            contacts, systemGroups
                                        )
                                    }
                                    val outcomeLabel = context.getString(
                                        when (result.outcome) {
                                            ContactTransfer.Outcome.SUCCESS ->
                                                R.string.ft8_result_success
                                            ContactTransfer.Outcome.PARTIAL ->
                                                R.string.ft8_result_partial
                                            ContactTransfer.Outcome.CANCELLED ->
                                                R.string.ft8_cancelled
                                            ContactTransfer.Outcome.FAILURE ->
                                                R.string.ft8_result_failure
                                        }
                                    )
                                    report(
                                        outcomeLabel + " · " +
                                            context.getString(
                                                R.string.ft8_import_result,
                                                result.added, result.merged,
                                                result.skipped, result.failed,
                                                result.associationsApplied,
                                                result.associationsUnmapped
                                            )
                                    )
                                    plan = null
                                    tick++
                                    model.refreshContacts()
                                    model.refreshLocal()
                                } catch (t: Throwable) {
                                    report(
                                        context.getString(
                                            R.string.ft8_import_failed,
                                            t.message
                                                ?: t.javaClass.simpleName
                                        )
                                    )
                                } finally {
                                    applying = false
                                }
                            }
                        },
                        enabled = !applying &&
                            (selectedIndices.isNotEmpty() ||
                                importGroupLabels.isNotEmpty() ||
                                importTagLabels.isNotEmpty() ||
                                (importAll &&
                                    (currentPlan.groupTitles.isNotEmpty() ||
                                        currentPlan.tagRefs.isNotEmpty())))
                    ) {
                        Text(
                            stringResource(
                                R.string.ft8_import_confirm,
                                selectedIndices.size
                            )
                        )
                    }
                    TextButton(
                        onClick = {
                            plan = null
                            report(
                                context.getString(R.string.ft8_cancelled)
                            )
                        },
                        enabled = !applying
                    ) { Text(stringResource(R.string.cancel)) }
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
    }

    if (showDrive) {
        Text(
            stringResource(R.string.ft8_drive_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
        )
        DriveBackupSection(settings) { restored ->
            scope.launch {
                try {
                    val parsed = withContext(Dispatchers.IO) {
                        ContactTransferData.fromRestored(restored, contacts)
                    }
                    showPlan(parsed)
                    report(
                        context.getString(
                            R.string.ft8_import_summary,
                            parsed.candidates.size,
                            parsed.duplicateCount,
                            parsed.badCount
                        )
                    )
                } catch (t: Throwable) {
                    report(
                        context.getString(
                            R.string.ft8_import_failed,
                            t.message ?: t.javaClass.simpleName
                        )
                    )
                }
            }
        }
    }

    if (confirmingExport) {
        AlertDialog(
            onDismissRequest = { confirmingExport = false },
            title = { Text(stringResource(R.string.ft8_export_confirm_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.ft8_export_confirm_body,
                        selectedContacts.size, exportFormat.name
                    )
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmingExport = false
                    pendingExport = selectedContacts to exportFormat
                    val fileName = "lephono-contacts." +
                        ContactTransfer.extensionFor(exportFormat)
                    when (exportFormat) {
                        ContactTransfer.Format.VCF ->
                            exportVcfLauncher.launch(fileName)
                        ContactTransfer.Format.CSV ->
                            exportCsvLauncher.launch(fileName)
                        ContactTransfer.Format.BACKUP_JSON ->
                            exportJsonLauncher.launch(fileName)
                    }
                }) { Text(stringResource(R.string.ft8_export_action)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmingExport = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }
}

/** Full-screen wrapper for the Contacts entry point. */
@Composable
fun ContactTransferDialog(model: AppModel, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.94f),
            shape = MaterialTheme.shapes.large
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(vertical = 8.dp)
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        stringResource(R.string.ft8_title),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = onDismiss) {
                        Text(stringResource(R.string.close))
                    }
                }
                ContactTransferSection(model)
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        modifier = Modifier.padding(top = 10.dp, bottom = 2.dp)
    )
}

@Composable
private fun CheckRow(
    label: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { onChange(!checked) }
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Checkbox(checked = checked, onCheckedChange = onChange)
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}
