package com.lephono.bisto.ui

import android.text.format.DateFormat
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.lephono.bisto.R
import java.util.Calendar

/**
 * Easier reminder creation/editing (1.9): quick day chips — Today, Tomorrow,
 * Next week — plus a real time picker, instead of typing a date and time.
 * Used from a contact, from Recents/call details, and to edit an existing
 * reminder in the reminders list.
 *
 * [initialTriggerAt] seeds the day + time when editing; [initialTitle] shows
 * a title field when non-null. [quickMinutes] adds one-tap "in N minutes"
 * chips (Recents) that confirm immediately. [onConfirm] receives the title
 * ("" when no field) and the chosen trigger time, always in the future.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReminderPickerDialog(
    title: String,
    initialTitle: String? = null,
    subtitle: String? = null,
    initialTriggerAt: Long? = null,
    quickMinutes: List<Int> = emptyList(),
    onDismiss: () -> Unit,
    onConfirm: (title: String, triggerAt: Long) -> Unit
) {
    val context = LocalContext.current
    val now = remember { System.currentTimeMillis() }
    val seed = remember(initialTriggerAt) {
        val cal = Calendar.getInstance()
        if (initialTriggerAt != null && initialTriggerAt > now) {
            cal.timeInMillis = initialTriggerAt
        } else {
            // Default: today, the next whole hour (tomorrow 09:00 late at night).
            cal.add(Calendar.HOUR_OF_DAY, 1)
            cal.set(Calendar.MINUTE, 0)
            if (cal.get(Calendar.HOUR_OF_DAY) < 6) {
                cal.set(Calendar.HOUR_OF_DAY, 9)
            }
        }
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        cal
    }
    var dayStart by remember {
        mutableLongStateOf(startOfDay(seed.timeInMillis))
    }
    val timeState = rememberTimePickerState(
        initialHour = seed.get(Calendar.HOUR_OF_DAY),
        initialMinute = seed.get(Calendar.MINUTE),
        is24Hour = DateFormat.is24HourFormat(context)
    )
    var titleText by remember { mutableStateOf(initialTitle ?: "") }

    fun triggerAt(): Long = Calendar.getInstance().apply {
        timeInMillis = dayStart
        set(Calendar.HOUR_OF_DAY, timeState.hour)
        set(Calendar.MINUTE, timeState.minute)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    val trigger = triggerAt()
    val inFuture = trigger > System.currentTimeMillis()
    val today = startOfDay(now)
    val dayOptions = listOf(
        0 to R.string.l19_reminder_today,
        1 to R.string.l19_reminder_tomorrow,
        7 to R.string.l19_reminder_next_week
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
            ) {
                if (!subtitle.isNullOrBlank()) {
                    Text(subtitle, style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.size(8.dp))
                }
                if (initialTitle != null) {
                    OutlinedTextField(
                        value = titleText,
                        onValueChange = { titleText = it },
                        label = { Text(stringResource(R.string.c18_reminder_title)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.size(10.dp))
                }
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    dayOptions.forEach { (offset, labelRes) ->
                        val day = addDays(today, offset)
                        FilterChip(
                            selected = dayStart == day,
                            onClick = { dayStart = day },
                            label = { Text(stringResource(labelRes)) }
                        )
                    }
                }
                if (quickMinutes.isNotEmpty()) {
                    Spacer(Modifier.size(6.dp))
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        quickMinutes.forEach { minutes ->
                            FilterChip(
                                selected = false,
                                onClick = {
                                    onConfirm(
                                        titleText.trim(),
                                        System.currentTimeMillis() + minutes * 60_000L
                                    )
                                },
                                label = {
                                    Text(
                                        stringResource(
                                            R.string.l19_reminder_in_minutes, minutes
                                        )
                                    )
                                }
                            )
                        }
                    }
                }
                Spacer(Modifier.size(10.dp))
                Text(
                    stringResource(R.string.l19_reminder_time),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.size(6.dp))
                TimePicker(state = timeState)
                Spacer(Modifier.size(6.dp))
                Text(
                    text = Format.dayLabel(trigger) + " · " + Format.time(trigger),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (inFuture) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.error
                )
                if (!inFuture) {
                    Text(
                        stringResource(R.string.l19_reminder_past),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = inFuture,
                onClick = { onConfirm(titleText.trim(), triggerAt()) }
            ) { Text(stringResource(R.string.save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        }
    )
}

private fun startOfDay(millis: Long): Long = Calendar.getInstance().apply {
    timeInMillis = millis
    set(Calendar.HOUR_OF_DAY, 0)
    set(Calendar.MINUTE, 0)
    set(Calendar.SECOND, 0)
    set(Calendar.MILLISECOND, 0)
}.timeInMillis

private fun addDays(dayStart: Long, days: Int): Long =
    Calendar.getInstance().apply {
        timeInMillis = dayStart
        add(Calendar.DAY_OF_YEAR, days)
    }.timeInMillis
