package com.lephono.bisto.ui

import androidx.compose.foundation.clickable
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
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import com.lephono.bisto.R
import com.lephono.bisto.core.Contact
import com.lephono.bisto.core.Duplicates
import com.lephono.bisto.core.Phones
import com.lephono.bisto.data.ContactMeta
import com.lephono.bisto.data.DuplicateMerge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Item 13 (1.9.28): Duplicate Finder + merge preview. Candidates
 * (same normalised number/email, same or similar name) are listed
 * strongest-first; tapping one opens a preview where the owner
 * picks which contact is kept, which single-value fields win, and
 * which numbers/emails/websites survive. Nothing merges until the
 * owner confirms the preview, and a provider refusal is shown
 * step-by-step with the other contact explicitly NOT deleted.
 * Hidden contacts only take part when hidden contacts are unlocked.
 */
@Composable
fun DuplicateFinderDialog(
    contacts: List<Contact>,
    onMerged: () -> Unit = {},
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var candidates by remember {
        mutableStateOf<List<Duplicates.Candidate>?>(null)
    }
    var selected by remember { mutableStateOf<Duplicates.Candidate?>(null) }

    LaunchedEffect(contacts) {
        candidates = withContext(Dispatchers.Default) {
            val hidden = ContactMeta.hiddenKeys(context)
            val unlocked = ContactMeta.hiddenUnlocked(context)
            val visible = if (unlocked) {
                contacts
            } else {
                contacts.filter { it.lookupKey !in hidden }
            }
            Duplicates.find(visible)
        }
    }

    val current = selected
    if (current != null) {
        DuplicateMergePreviewDialog(
            candidate = current,
            onBack = { selected = null },
            onMerged = {
                selected = null
                onMerged()
                // Re-scan against the refreshed contact list the
                // host passes in; until then drop the merged pair.
                candidates = candidates?.filter {
                    it.first.lookupKey != current.first.lookupKey &&
                        it.second.lookupKey != current.second.lookupKey &&
                        it.first.lookupKey != current.second.lookupKey &&
                        it.second.lookupKey != current.first.lookupKey
                }
            }
        )
        return
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.i28d_dup_title)) },
        text = {
            Column(
                Modifier
                    .heightIn(max = 540.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    stringResource(R.string.i28d_dup_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.size(10.dp))
                val loaded = candidates
                when {
                    loaded == null -> Text(
                        stringResource(R.string.i28d_dup_scanning),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    loaded.isEmpty() -> Text(
                        stringResource(R.string.i28d_dup_none),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    else -> loaded.forEach { candidate ->
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clickable { selected = candidate }
                                .padding(vertical = 10.dp)
                        ) {
                            Text(
                                candidate.first.name + "  ·  " +
                                    candidate.second.name,
                                style = MaterialTheme.typography.bodyLarge,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                reasonText(candidate),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                            val numbers = (
                                candidate.first.numbers.map { it.number } +
                                    candidate.second.numbers.map { it.number }
                                ).distinct()
                            if (numbers.isNotEmpty()) {
                                Text(
                                    numbers.joinToString(" · ") {
                                        Phones.format(it)
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme
                                        .onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.close))
            }
        }
    )
}

@Composable
private fun reasonText(candidate: Duplicates.Candidate): String {
    val parts = ArrayList<String>()
    if (Duplicates.Reason.SAME_NUMBER in candidate.reasons) {
        parts.add(
            stringResource(
                R.string.i28d_dup_reason_number,
                candidate.sharedNumbers.joinToString(", ") {
                    Phones.format(it)
                }
            )
        )
    }
    if (Duplicates.Reason.SAME_EMAIL in candidate.reasons) {
        parts.add(
            stringResource(
                R.string.i28d_dup_reason_email,
                candidate.sharedEmails.joinToString(", ")
            )
        )
    }
    if (Duplicates.Reason.SAME_NAME in candidate.reasons) {
        parts.add(stringResource(R.string.i28d_dup_reason_name))
    } else if (Duplicates.Reason.SIMILAR_NAME in candidate.reasons) {
        parts.add(
            stringResource(
                R.string.i28d_dup_reason_similar,
                (candidate.nameSimilarity * 100).toInt()
            )
        )
    }
    return parts.joinToString(" · ")
}

@Composable
private fun DuplicateMergePreviewDialog(
    candidate: Duplicates.Candidate,
    onBack: () -> Unit,
    onMerged: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // Keeper defaults to the contact holding more data.
    var keeperIsFirst by remember(candidate) {
        mutableStateOf(
            candidate.first.numbers.size + candidate.first.emails.size >=
                candidate.second.numbers.size + candidate.second.emails.size
        )
    }
    val keeper = if (keeperIsFirst) candidate.first else candidate.second
    val other = if (keeperIsFirst) candidate.second else candidate.first
    var preview by remember { mutableStateOf<DuplicateMerge.Preview?>(null) }
    var choices by remember(candidate) {
        mutableStateOf(Duplicates.MergeChoices())
    }
    var keepNumbers by remember(candidate) {
        mutableStateOf<Set<String>?>(null)
    }
    var keepEmails by remember(candidate) {
        mutableStateOf<Set<String>?>(null)
    }
    var keepWebsites by remember(candidate) {
        mutableStateOf<Set<String>?>(null)
    }
    var merging by remember { mutableStateOf(false) }
    var refusal by remember {
        mutableStateOf<DuplicateMerge.Result.Refused?>(null)
    }
    var confirming by remember { mutableStateOf(false) }

    LaunchedEffect(keeper.lookupKey, other.lookupKey) {
        preview = withContext(Dispatchers.IO) {
            DuplicateMerge.loadPreview(context, keeper, other)
        }
        // Photo default: the side that has one.
        choices = choices.copy(
            photo = if (keeper.photoUri.isNullOrBlank() &&
                !other.photoUri.isNullOrBlank()
            ) {
                Duplicates.Source.OTHER
            } else {
                Duplicates.Source.KEEPER
            }
        )
    }

    AlertDialog(
        onDismissRequest = { if (!merging) onBack() },
        title = { Text(stringResource(R.string.i28d_merge_title)) },
        text = {
            Column(
                Modifier
                    .heightIn(max = 560.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    stringResource(R.string.i28d_merge_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.size(10.dp))
                Text(
                    stringResource(R.string.i28d_merge_keep_contact),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                KeeperRow(
                    contact = candidate.first,
                    selected = keeperIsFirst,
                    onSelect = { keeperIsFirst = true }
                )
                KeeperRow(
                    contact = candidate.second,
                    selected = !keeperIsFirst,
                    onSelect = { keeperIsFirst = false }
                )

                val loaded = preview
                if (loaded == null) {
                    Spacer(Modifier.size(10.dp))
                    Text(
                        stringResource(R.string.i28d_dup_scanning),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Spacer(Modifier.size(6.dp))
                    ChoiceRow(
                        label = stringResource(R.string.i28d_merge_field_name),
                        keeperValue = keeper.name,
                        otherValue = other.name,
                        source = choices.name,
                        onSource = { choices = choices.copy(name = it) }
                    )
                    if (!keeper.photoUri.isNullOrBlank() ||
                        !other.photoUri.isNullOrBlank()
                    ) {
                        ChoiceRow(
                            label = stringResource(
                                R.string.i28d_merge_field_photo
                            ),
                            keeperValue = if (keeper.photoUri.isNullOrBlank()) {
                                stringResource(R.string.i28d_merge_no_photo)
                            } else {
                                stringResource(R.string.i28d_merge_has_photo)
                            },
                            otherValue = if (other.photoUri.isNullOrBlank()) {
                                stringResource(R.string.i28d_merge_no_photo)
                            } else {
                                stringResource(R.string.i28d_merge_has_photo)
                            },
                            source = choices.photo,
                            onSource = { choices = choices.copy(photo = it) }
                        )
                    }
                    ChoiceRow(
                        label = stringResource(R.string.birthday),
                        keeperValue = birthdayLabel(loaded.keeperBirthday)
                            ?: "",
                        otherValue = birthdayLabel(loaded.otherBirthday)
                            ?: "",
                        source = choices.birthday,
                        onSource = { choices = choices.copy(birthday = it) }
                    )
                    ChoiceRow(
                        label = stringResource(R.string.notes),
                        keeperValue = loaded.keeperExtras.note,
                        otherValue = loaded.otherExtras.note,
                        source = choices.note,
                        onSource = { choices = choices.copy(note = it) }
                    )
                    ChoiceRow(
                        label = stringResource(R.string.i28d_merge_field_company),
                        keeperValue = loaded.keeperExtras.company,
                        otherValue = loaded.otherExtras.company,
                        source = choices.company,
                        onSource = { choices = choices.copy(company = it) }
                    )
                    ChoiceRow(
                        label = stringResource(R.string.i28d_merge_field_job),
                        keeperValue = loaded.keeperExtras.jobTitle,
                        otherValue = loaded.otherExtras.jobTitle,
                        source = choices.jobTitle,
                        onSource = { choices = choices.copy(jobTitle = it) }
                    )
                    ChoiceRow(
                        label = stringResource(
                            R.string.i28d_merge_field_department
                        ),
                        keeperValue = loaded.keeperExtras.department,
                        otherValue = loaded.otherExtras.department,
                        source = choices.department,
                        onSource = {
                            choices = choices.copy(department = it)
                        }
                    )
                    ChoiceRow(
                        label = stringResource(
                            R.string.i28d_merge_field_nickname
                        ),
                        keeperValue = loaded.keeperExtras.nickname,
                        otherValue = loaded.otherExtras.nickname,
                        source = choices.nickname,
                        onSource = { choices = choices.copy(nickname = it) }
                    )
                    ChoiceRow(
                        label = stringResource(R.string.i28d_merge_field_address),
                        keeperValue = loaded.keeperExtras.addressInfo()
                            .displayText(),
                        otherValue = loaded.otherExtras.addressInfo()
                            .displayText(),
                        source = choices.address,
                        onSource = { choices = choices.copy(address = it) }
                    )

                    KeepList(
                        title = stringResource(R.string.i28d_merge_numbers),
                        values = (keeper.numbers + other.numbers)
                            .map { Phones.normalize(it.number) }
                            .filter { it.isNotBlank() }.distinct(),
                        display = { Phones.format(it) },
                        kept = keepNumbers,
                        onKept = { keepNumbers = it }
                    )
                    KeepList(
                        title = stringResource(R.string.i28d_merge_emails),
                        values = (keeper.emails + other.emails)
                            .map { it.address.trim().lowercase() }
                            .filter { it.isNotBlank() }.distinct(),
                        display = { it },
                        kept = keepEmails,
                        onKept = { keepEmails = it }
                    )
                    KeepList(
                        title = stringResource(R.string.links),
                        values = Duplicates.unionWebsites(
                            loaded.keeperExtras.websites,
                            loaded.otherExtras.websites
                        ),
                        display = { it },
                        kept = keepWebsites,
                        onKept = { keepWebsites = it }
                    )

                    Spacer(Modifier.size(8.dp))
                    Text(
                        stringResource(R.string.i28d_merge_local_union),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                refusal?.let { refused ->
                    Spacer(Modifier.size(12.dp))
                    val stepNames = mutableListOf<String>()
                    for (step in refused.steps) stepNames += stepName(step)
                    Text(
                        stringResource(
                            R.string.i28d_merge_refused,
                            stepNames.joinToString(", ")
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                    Text(
                        stringResource(
                            if (refused.keeperUpdated) {
                                R.string.i28d_merge_refused_kept
                            } else {
                                R.string.i28d_merge_refused_untouched
                            },
                            other.name
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !merging && preview != null,
                onClick = { confirming = true }
            ) {
                Text(
                    stringResource(
                        if (merging) {
                            R.string.i28d_merge_working
                        } else {
                            R.string.i28d_merge_action
                        }
                    )
                )
            }
        },
        dismissButton = {
            TextButton(enabled = !merging, onClick = onBack) {
                Text(stringResource(R.string.back))
            }
        }
    )

    if (confirming) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text(stringResource(R.string.i28d_merge_confirm_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.i28d_merge_confirm_body,
                        other.name, keeper.name
                    )
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirming = false
                    val loaded = preview ?: return@TextButton
                    merging = true
                    refusal = null
                    scope.launch {
                        val result = withContext(Dispatchers.IO) {
                            DuplicateMerge.merge(
                                context, loaded,
                                choices.copy(
                                    keepNumbers = keepNumbers,
                                    keepEmails = keepEmails,
                                    keepWebsites = keepWebsites
                                )
                            ) { field ->
                                context.getString(
                                    R.string.i28d_anniversary_reminder_title,
                                    field.label, keeper.name
                                )
                            }
                        }
                        merging = false
                        when (result) {
                            is DuplicateMerge.Result.Merged -> {
                                android.widget.Toast.makeText(
                                    context,
                                    context.getString(
                                        R.string.i28d_merge_done,
                                        result.keeperName
                                    ),
                                    android.widget.Toast.LENGTH_LONG
                                ).show()
                                onMerged()
                            }
                            is DuplicateMerge.Result.Refused ->
                                refusal = result
                        }
                    }
                }) { Text(stringResource(R.string.i28d_merge_action)) }
            },
            dismissButton = {
                TextButton(onClick = { confirming = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }
}

@Composable
private fun KeeperRow(
    contact: Contact,
    selected: Boolean,
    onSelect: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onSelect() }
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = onSelect)
        Column(Modifier.weight(1f)) {
            Text(
                contact.name,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                contact.numbers.joinToString(" · ") {
                    Phones.format(it.number)
                }.ifBlank {
                    stringResource(R.string.i28d_merge_no_number)
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (selected) {
            Text(
                stringResource(R.string.i28d_merge_kept_badge),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}

/** One single-value field: keeper value vs other value, radio pick. */
@Composable
private fun ChoiceRow(
    label: String,
    keeperValue: String,
    otherValue: String,
    source: Duplicates.Source,
    onSource: (Duplicates.Source) -> Unit
) {
    if (keeperValue.isBlank() && otherValue.isBlank()) return
    if (keeperValue.trim() == otherValue.trim()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                label,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )
            Text(
                keeperValue,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1.4f)
            )
        }
        return
    }
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        listOf(
            Duplicates.Source.KEEPER to keeperValue,
            Duplicates.Source.OTHER to otherValue
        ).forEach { (side, value) ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onSource(side) }
                    .padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RadioButton(
                    selected = source == side,
                    onClick = { onSource(side) }
                )
                Text(
                    value.ifBlank {
                        stringResource(R.string.i28d_merge_empty_value)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

/** Keep/drop checkboxes for a union list; null kept = keep all. */
@Composable
private fun KeepList(
    title: String,
    values: List<String>,
    display: (String) -> String,
    kept: Set<String>?,
    onKept: (Set<String>?) -> Unit
) {
    if (values.isEmpty()) return
    Spacer(Modifier.size(8.dp))
    Text(
        title,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    values.forEach { value ->
        val checked = kept == null || value in kept
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable {
                    val current = kept ?: values.toSet()
                    onKept(
                        if (checked) current - value else current + value
                    )
                }
                .padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Checkbox(
                checked = checked,
                onCheckedChange = { nowChecked ->
                    val current = kept ?: values.toSet()
                    onKept(
                        if (nowChecked) current + value else current - value
                    )
                }
            )
            Text(
                display(value),
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun stepName(step: DuplicateMerge.Step): String = stringResource(
    when (step) {
        DuplicateMerge.Step.NAME -> R.string.i28d_merge_step_name
        DuplicateMerge.Step.PHONES -> R.string.i28d_merge_step_phones
        DuplicateMerge.Step.EMAILS -> R.string.i28d_merge_step_emails
        DuplicateMerge.Step.WEBSITES -> R.string.i28d_merge_step_websites
        DuplicateMerge.Step.BIRTHDAY -> R.string.birthday
        DuplicateMerge.Step.NOTE -> R.string.notes
        DuplicateMerge.Step.COMPANY -> R.string.i28d_merge_field_company
        DuplicateMerge.Step.JOB_TITLE -> R.string.i28d_merge_field_job
        DuplicateMerge.Step.DEPARTMENT ->
            R.string.i28d_merge_field_department
        DuplicateMerge.Step.NICKNAME -> R.string.i28d_merge_field_nickname
        DuplicateMerge.Step.ADDRESS -> R.string.i28d_merge_field_address
        DuplicateMerge.Step.PHOTO -> R.string.i28d_merge_field_photo
        DuplicateMerge.Step.STARRED -> R.string.i28d_merge_step_starred
        DuplicateMerge.Step.SYSTEM_GROUPS ->
            R.string.i28d_merge_step_groups
        DuplicateMerge.Step.DELETE_OTHER ->
            R.string.i28d_merge_step_delete
    }
)
