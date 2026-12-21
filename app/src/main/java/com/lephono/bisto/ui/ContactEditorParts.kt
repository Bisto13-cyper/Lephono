package com.lephono.bisto.ui

import android.provider.ContactsContract
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.lephono.bisto.R
import com.lephono.bisto.core.Birthday
import com.lephono.bisto.data.ContactTags
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/**
 * Shared pieces of the staged contact editor (add + detail): inline label
 * chips, the tag selector, the birthday picker with its year-optional and
 * reminder toggles, and the discard-unsaved-changes confirmation. Everything
 * here only edits staged state; nothing is written until the owner presses
 * Save on the hosting screen.
 */

val PHONE_TYPE_OPTIONS: List<Pair<Int, Int>> = listOf(
    ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE to R.string.type_mobile,
    ContactsContract.CommonDataKinds.Phone.TYPE_HOME to R.string.type_home,
    ContactsContract.CommonDataKinds.Phone.TYPE_WORK to R.string.type_work,
    ContactsContract.CommonDataKinds.Phone.TYPE_MAIN to R.string.type_main,
    ContactsContract.CommonDataKinds.Phone.TYPE_FAX_WORK to R.string.type_fax,
    ContactsContract.CommonDataKinds.Phone.TYPE_CUSTOM to R.string.type_custom
)

val EMAIL_TYPE_OPTIONS: List<Pair<Int, Int>> = listOf(
    ContactsContract.CommonDataKinds.Email.TYPE_HOME to R.string.type_home,
    ContactsContract.CommonDataKinds.Email.TYPE_WORK to R.string.type_work,
    ContactsContract.CommonDataKinds.Email.TYPE_MOBILE to R.string.type_mobile,
    ContactsContract.CommonDataKinds.Email.TYPE_CUSTOM to R.string.type_custom
)

/** Inline label picker: a scrolling chip row under the field it labels. */
@Composable
fun TypeChipsRow(
    options: List<Pair<Int, Int>>,
    selected: Int,
    onSelect: (Int) -> Unit
) {
    Row(
        Modifier
            .horizontalScroll(rememberScrollState())
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        options.forEach { (type, label) ->
            FilterChip(
                selected = selected == type,
                onClick = { onSelect(type) },
                label = { Text(stringResource(label)) }
            )
        }
    }
}

/** A tag's coloured dot, used in chips and lists. */
@Composable
fun TagDot(color: Int, size: Int = 10) {
    Box(
        Modifier
            .size(size.dp)
            .background(Color(color), CircleShape)
    )
}

/**
 * Tag assignment for the staged editor. [tags] includes any tag invented
 * inline during this edit session (id `staged:<name>`, shown selected);
 * [onAddNewTag] only stages it — the real tag is created at Save time by
 * [ContactTags.resolveStaged], so discarding the edit creates nothing.
 */
@Composable
fun TagSelector(
    tags: List<ContactTags.Tag>,
    selectedIds: Set<String>,
    onToggle: (String) -> Unit,
    onAddNewTag: (String) -> Unit
) {
    var newTagName by remember { mutableStateOf("") }
    Text(
        stringResource(R.string.c19_tags),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    Spacer(Modifier.size(8.dp))
    if (tags.isEmpty()) {
        Text(
            stringResource(R.string.c19_no_tags),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.size(8.dp))
    } else {
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            tags.forEach { tag ->
                FilterChip(
                    selected = tag.id in selectedIds,
                    onClick = { onToggle(tag.id) },
                    leadingIcon = { TagDot(tag.color) },
                    label = { Text(tag.name) }
                )
            }
        }
        Spacer(Modifier.size(8.dp))
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value = newTagName,
            onValueChange = { newTagName = it },
            label = { Text(stringResource(R.string.c19_new_tag_hint)) },
            singleLine = true,
            modifier = Modifier.weight(1f)
        )
        Spacer(Modifier.size(8.dp))
        TextButton(
            enabled = newTagName.isNotBlank(),
            onClick = {
                onAddNewTag(newTagName.trim())
                newTagName = ""
            }
        ) {
            Icon(Icons.Filled.Add, contentDescription = null)
            Spacer(Modifier.size(4.dp))
            Text(stringResource(R.string.c19_add_tag))
        }
    }
    Text(
        stringResource(R.string.c19_tags_hint),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 6.dp)
    )
}

/** Read-only tag chips for the detail header area. */
@Composable
fun TagChips(tags: List<ContactTags.Tag>) {
    if (tags.isEmpty()) return
    Row(
        Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        tags.forEach { tag ->
            FilterChip(
                selected = true,
                onClick = { },
                leadingIcon = { TagDot(tag.color) },
                label = { Text(tag.name) }
            )
        }
    }
}

/** Human birthday label: full date with year, or day + month when yearless. */
fun birthdayLabel(value: String): String? {
    val parts = Birthday.parse(value) ?: return null
    val locale = Locale.getDefault()
    return if (parts.year != null) {
        LocalDate.of(parts.year, parts.month, parts.day).format(
            DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(locale)
        )
    } else {
        // 2000 (leap) only as a formatting vehicle; the year is not shown.
        LocalDate.of(2000, parts.month, parts.day).format(
            DateTimeFormatter.ofPattern("d MMMM", locale)
        )
    }
}

/**
 * Birthday editor: easy date picker, a year-optional toggle (off stores
 * `--MM-DD`), the age when the year is known, and the reminder toggle —
 * all inline, all staged until Save.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BirthdayField(
    birthday: String,
    onBirthdayChange: (String) -> Unit,
    reminder: Boolean,
    onReminderChange: (Boolean) -> Unit
) {
    var showPicker by remember { mutableStateOf(false) }
    val parts = Birthday.parse(birthday)
    // The toggle reflects the stored value; for an empty birthday it starts
    // on and only shapes what the picker writes.
    var includeYear by remember(birthday) {
        mutableStateOf(parts == null || parts.year != null)
    }
    val age = Birthday.ageOn(birthday)

    Text(
        stringResource(R.string.birthday),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    Spacer(Modifier.size(4.dp))
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                birthdayLabel(birthday) ?: stringResource(R.string.c19_birthday_none),
                style = MaterialTheme.typography.bodyLarge
            )
            if (age != null) {
                Text(
                    stringResource(R.string.c19_age_years, age),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        TextButton(onClick = { showPicker = true }) {
            Text(
                stringResource(
                    if (parts == null) R.string.c19_birthday_pick
                    else R.string.c19_birthday_change
                )
            )
        }
        if (parts != null) {
            TextButton(onClick = { onBirthdayChange("") }) {
                Text(stringResource(R.string.remove))
            }
        }
    }
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                stringResource(R.string.c19_birthday_include_year),
                style = MaterialTheme.typography.bodyLarge
            )
            Text(
                stringResource(R.string.c19_birthday_year_optional),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = includeYear,
            onCheckedChange = { include ->
                includeYear = include
                if (parts != null) {
                    onBirthdayChange(
                        Birthday.withYear(birthday, include, LocalDate.now().year)
                    )
                }
            }
        )
    }
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            stringResource(R.string.c18_birthday_reminder),
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f)
        )
        Switch(
            checked = reminder,
            enabled = parts != null || reminder,
            onCheckedChange = onReminderChange
        )
    }

    if (showPicker) {
        val initial = when {
            parts?.year != null -> LocalDate.of(parts.year, parts.month, parts.day)
            parts != null -> LocalDate.of(2000, parts.month, parts.day)
            else -> LocalDate.now()
        }
        val pickerState = rememberDatePickerState(
            initialSelectedDateMillis = initial
                .atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
            yearRange = 1900..LocalDate.now().year
        )
        DatePickerDialog(
            onDismissRequest = { showPicker = false },
            confirmButton = {
                TextButton(onClick = {
                    val millis = pickerState.selectedDateMillis
                    if (millis != null) {
                        val picked = Instant.ofEpochMilli(millis)
                            .atZone(ZoneOffset.UTC).toLocalDate()
                        onBirthdayChange(
                            Birthday.format(
                                picked.year, picked.monthValue,
                                picked.dayOfMonth, includeYear
                            )
                        )
                    }
                    showPicker = false
                }) { Text(stringResource(R.string.save)) }
            },
            dismissButton = {
                TextButton(onClick = { showPicker = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        ) {
            DatePicker(state = pickerState)
        }
    }
}

/** Back / discard confirmation for staged editing with unsaved changes. */
@Composable
fun DiscardChangesDialog(
    show: Boolean,
    onDiscard: () -> Unit,
    onKeepEditing: () -> Unit
) {
    if (!show) return
    AlertDialog(
        onDismissRequest = onKeepEditing,
        title = { Text(stringResource(R.string.c19_discard_title)) },
        text = { Text(stringResource(R.string.c19_discard_body)) },
        confirmButton = {
            TextButton(onClick = onDiscard) {
                Text(stringResource(R.string.c19_discard))
            }
        },
        dismissButton = {
            TextButton(onClick = onKeepEditing) {
                Text(stringResource(R.string.c19_keep_editing))
            }
        }
    )
}
