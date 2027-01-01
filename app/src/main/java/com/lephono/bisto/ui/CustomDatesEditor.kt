package com.lephono.bisto.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.lephono.bisto.R
import com.lephono.bisto.core.Birthday
import com.lephono.bisto.core.CustomDateField
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * Item 17 (1.9.28): anniversaries / custom date fields editor, shared
 * by Create and Edit (staged state hoisted by the hosting screen,
 * exactly like custom fields). Each row: owner label, date (year
 * optional, same stored form as birthdays), yearly-reminder switch,
 * remove. Add appends a blank row; rows with no label or no date are
 * dropped at Save by core.CustomDates.sanitize.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CustomDatesEditor(
    dates: List<CustomDateField>,
    onChange: (List<CustomDateField>) -> Unit
) {
    var pickingIndex by remember { mutableStateOf(-1) }

    Spacer(Modifier.size(12.dp))
    Text(
        stringResource(R.string.i28d_custom_dates),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    Text(
        stringResource(R.string.i28d_custom_dates_hint),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    if (dates.isEmpty()) {
        Text(
            stringResource(R.string.i28d_no_custom_dates),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(vertical = 6.dp)
        )
    }
    dates.forEachIndexed { index, field ->
        Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = field.label,
                    onValueChange = { value ->
                        onChange(dates.toMutableList().also {
                            it[index] = field.copy(label = value)
                        })
                    },
                    label = { Text(stringResource(R.string.i28d_date_label)) },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = {
                    onChange(dates.toMutableList().also { it.removeAt(index) })
                }) {
                    Icon(
                        lephonoActionIcon("close"),
                        contentDescription = stringResource(R.string.delete)
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    birthdayLabel(field.date)
                        ?: stringResource(R.string.i28d_date_none),
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = { pickingIndex = index }) {
                    Text(
                        stringResource(
                            if (Birthday.parse(field.date) == null) {
                                R.string.i28d_date_pick
                            } else {
                                R.string.i28d_date_change
                            }
                        )
                    )
                }
                if (Birthday.parse(field.date) != null) {
                    TextButton(onClick = {
                        onChange(dates.toMutableList().also {
                            it[index] = field.copy(date = "", remind = false)
                        })
                    }) {
                        Text(stringResource(R.string.remove))
                    }
                }
            }
            val parts = Birthday.parse(field.date)
            if (parts != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        stringResource(R.string.i28d_date_include_year),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(
                        checked = parts.year != null,
                        onCheckedChange = { include ->
                            onChange(dates.toMutableList().also {
                                it[index] = field.copy(
                                    date = Birthday.withYear(
                                        field.date, include,
                                        LocalDate.now().year
                                    )
                                )
                            })
                        }
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        stringResource(R.string.i28d_date_reminder),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        stringResource(R.string.i28d_date_reminder_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = field.remind,
                    enabled = parts != null || field.remind,
                    onCheckedChange = { remind ->
                        onChange(dates.toMutableList().also {
                            it[index] = field.copy(remind = remind)
                        })
                    }
                )
            }
        }
    }
    TextButton(onClick = {
        val nextId = (dates.maxOfOrNull { it.id } ?: 0L) + 1L
        onChange(
            dates + CustomDateField(
                id = maxOf(nextId, System.currentTimeMillis() % 1_000_000_000L),
                label = "",
                date = ""
            )
        )
    }) {
        Icon(lephonoActionIcon("add"), contentDescription = null)
        Spacer(Modifier.size(6.dp))
        Text(stringResource(R.string.i28d_add_custom_date))
    }

    if (pickingIndex in dates.indices) {
        val field = dates[pickingIndex]
        val parts = Birthday.parse(field.date)
        val initial = when {
            parts?.year != null ->
                LocalDate.of(parts.year, parts.month, parts.day)
            parts != null -> LocalDate.of(2000, parts.month, parts.day)
            else -> LocalDate.now()
        }
        val pickerState = rememberDatePickerState(
            initialSelectedDateMillis = initial
                .atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
            yearRange = 1900..(LocalDate.now().year + 5)
        )
        DatePickerDialog(
            onDismissRequest = { pickingIndex = -1 },
            confirmButton = {
                TextButton(onClick = {
                    val millis = pickerState.selectedDateMillis
                    if (millis != null && pickingIndex in dates.indices) {
                        val picked = Instant.ofEpochMilli(millis)
                            .atZone(ZoneOffset.UTC).toLocalDate()
                        val includeYear = parts == null || parts.year != null
                        onChange(dates.toMutableList().also {
                            it[pickingIndex] = field.copy(
                                date = Birthday.format(
                                    picked.year, picked.monthValue,
                                    picked.dayOfMonth, includeYear
                                )
                            )
                        })
                    }
                    pickingIndex = -1
                }) { Text(stringResource(R.string.save)) }
            },
            dismissButton = {
                TextButton(onClick = { pickingIndex = -1 }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        ) {
            DatePicker(state = pickerState)
        }
    }
}
