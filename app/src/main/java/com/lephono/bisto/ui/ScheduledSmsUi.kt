package com.lephono.bisto.ui

import android.text.format.DateFormat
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
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.lephono.bisto.R
import com.lephono.bisto.core.ReminderCore
import com.lephono.bisto.core.ScheduledSmsCore
import com.lephono.bisto.data.ScheduledSmsStore
import com.lephono.bisto.platform.Lines
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Calendar

/**
 * Scheduled SMS UI (#19, 1.9.28): compose/edit dialog with date+time
 * and SIM choice, and the list (pending + history) with edit,
 * cancel, send-now and delete. Timing honesty is in the dialog:
 * alarms are inexact, Doze may delay the send by minutes.
 */

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScheduleSmsDialog(
    initialAddress: String = "",
    initialBody: String = "",
    displayName: String = "",
    threadId: Long = -1L,
    initialSubscriptionId: Int = ScheduledSmsCore.SIM_DEFAULT_SETTING,
    editing: ScheduledSmsCore.ScheduledSms? = null,
    onDismiss: () -> Unit,
    onScheduled: () -> Unit
) {
    val context = LocalContext.current
    val seed = remember(editing?.id) {
        Calendar.getInstance().apply {
            timeInMillis = editing?.triggerAt
                ?: (System.currentTimeMillis() + 60L * 60L * 1000L)
        }
    }
    var address by remember(editing?.id) {
        mutableStateOf(editing?.address ?: initialAddress)
    }
    var body by remember(editing?.id) {
        mutableStateOf(editing?.body ?: initialBody)
    }
    var dayStart by remember(editing?.id) {
        mutableLongStateOf(i28eStartOfDay(seed.timeInMillis))
    }
    var subscriptionId by remember(editing?.id) {
        mutableIntStateOf(editing?.subscriptionId ?: initialSubscriptionId)
    }
    val timeState = rememberTimePickerState(
        initialHour = seed.get(Calendar.HOUR_OF_DAY),
        initialMinute = seed.get(Calendar.MINUTE),
        is24Hour = DateFormat.is24HourFormat(context)
    )
    val lines = remember {
        try {
            Lines.list(context)
        } catch (t: Throwable) {
            emptyList()
        }
    }
    val trigger = ReminderCore.combineDayAndTime(
        dayStart, timeState.hour, timeState.minute
    )
    val errors = ScheduledSmsCore.validate(
        address, body, trigger, System.currentTimeMillis()
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                stringResource(
                    if (editing == null) R.string.i28e_sched_title
                    else R.string.i28e_sched_edit_title
                )
            )
        },
        text = {
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 560.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                OutlinedTextField(
                    value = address,
                    onValueChange = { address = it },
                    label = { Text(stringResource(R.string.i28e_sched_to)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.size(10.dp))
                OutlinedTextField(
                    value = body,
                    onValueChange = { body = it },
                    label = { Text(stringResource(R.string.i28e_sched_body)) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 72.dp)
                )
                Spacer(Modifier.size(14.dp))
                I28eDateTimeFields(
                    dayStart = dayStart,
                    onDayStartChange = { dayStart = it },
                    hour = timeState.hour,
                    minute = timeState.minute,
                    timePicker = {
                        TimePicker(state = timeState)
                    }
                )
                if (ScheduledSmsCore.Error.TRIGGER_NOT_FUTURE in errors) {
                    Text(
                        stringResource(R.string.i28e_sched_past),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                Spacer(Modifier.size(10.dp))
                Text(
                    stringResource(R.string.i28e_sched_sim),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = subscriptionId ==
                            ScheduledSmsCore.SIM_DEFAULT_SETTING,
                        onClick = {
                            subscriptionId =
                                ScheduledSmsCore.SIM_DEFAULT_SETTING
                        },
                        label = {
                            Text(stringResource(R.string.i28e_sched_sim_default))
                        }
                    )
                    lines.forEach { line ->
                        FilterChip(
                            selected = subscriptionId == line.subId,
                            onClick = { subscriptionId = line.subId },
                            label = {
                                Text(
                                    line.label.ifBlank {
                                        Lines.shortLabelForSlot(line.slot)
                                    }
                                )
                            }
                        )
                    }
                }
                Spacer(Modifier.size(8.dp))
                Text(
                    stringResource(R.string.i28e_sched_doze_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = errors.isEmpty(),
                onClick = {
                    val item = ScheduledSmsCore.ScheduledSms(
                        id = editing?.id ?: "",
                        threadId = editing?.threadId ?: threadId,
                        address = address,
                        displayName = editing?.displayName
                            ?.ifBlank { displayName } ?: displayName,
                        body = body,
                        triggerAt = trigger,
                        createdAt = editing?.createdAt
                            ?: System.currentTimeMillis(),
                        subscriptionId = subscriptionId
                    )
                    if (ScheduledSmsStore.schedule(context, item).isEmpty()) {
                        onScheduled()
                    }
                }
            ) { Text(stringResource(R.string.i28e_sched_confirm)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        }
    )
}

@Composable
fun ScheduledSmsListDialog(
    /** When set, only this conversation's scheduled messages. */
    addressFilter: String? = null,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    var editing by remember {
        mutableStateOf<ScheduledSmsCore.ScheduledSms?>(null)
    }
    var composing by remember { mutableStateOf(false) }
    val items = remember(tick) {
        ScheduledSmsStore.reconcile(context)
        ScheduledSmsStore.all(context).filter {
            addressFilter == null ||
                com.lephono.bisto.core.Phones.tail(
                    com.lephono.bisto.core.Phones.normalize(it.address)
                ) == com.lephono.bisto.core.Phones.tail(
                    com.lephono.bisto.core.Phones.normalize(addressFilter)
                )
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.i28e_sched_list_title)) },
        text = {
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 520.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                TextButton(onClick = { composing = true }) {
                    Icon(
                        lephonoActionIcon("add"),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.size(6.dp))
                    Text(stringResource(R.string.i28e_sched_title))
                }
                if (items.isEmpty()) {
                    Text(
                        stringResource(R.string.i28e_sched_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                items.forEach { item ->
                    Column(Modifier.padding(vertical = 6.dp)) {
                        Text(
                            item.displayName.ifBlank { item.address },
                            style = MaterialTheme.typography.bodyLarge
                        )
                        Text(
                            item.body,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            scheduledStatusLine(item),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (
                                item.state ==
                                ScheduledSmsCore.State.FAILED
                            ) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (item.state ==
                                ScheduledSmsCore.State.PENDING
                            ) {
                                TextButton(onClick = {
                                    ScheduledSmsStore.cancel(context, item.id)
                                    tick++
                                }) {
                                    Text(
                                        stringResource(
                                            R.string.i28e_sched_cancel
                                        )
                                    )
                                }
                            }
                            if (item.state ==
                                ScheduledSmsCore.State.PENDING ||
                                item.state == ScheduledSmsCore.State.FAILED ||
                                item.state ==
                                ScheduledSmsCore.State.CANCELLED
                            ) {
                                TextButton(onClick = {
                                    ScheduledSmsStore.sendNow(context, item.id)
                                    tick++
                                }) {
                                    Text(
                                        stringResource(
                                            R.string.i28e_sched_send_now
                                        )
                                    )
                                }
                            }
                            Spacer(Modifier.weight(1f))
                            IconButton(onClick = { editing = item }) {
                                Icon(
                                    lephonoActionIcon("edit"),
                                    contentDescription = stringResource(
                                        R.string.i28e_sched_edit_title
                                    )
                                )
                            }
                            IconButton(onClick = {
                                ScheduledSmsStore.delete(context, item.id)
                                tick++
                            }) {
                                Icon(
                                    lephonoActionIcon("delete"),
                                    contentDescription = stringResource(
                                        R.string.delete
                                    )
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

    if (composing) {
        ScheduleSmsDialog(
            initialAddress = addressFilter ?: "",
            onDismiss = { composing = false },
            onScheduled = {
                composing = false
                tick++
            }
        )
    }
    editing?.let { item ->
        ScheduleSmsDialog(
            editing = item,
            onDismiss = { editing = null },
            onScheduled = {
                editing = null
                tick++
            }
        )
    }
}

@Composable
private fun scheduledStatusLine(
    item: ScheduledSmsCore.ScheduledSms
): String {
    val whenText = Format.dayLabel(item.triggerAt) + " " +
        Format.time(item.triggerAt)
    return when (item.state) {
        ScheduledSmsCore.State.PENDING ->
            stringResource(R.string.i28e_sched_state_pending, whenText)
        ScheduledSmsCore.State.SENDING ->
            stringResource(R.string.i28e_sched_state_sending)
        ScheduledSmsCore.State.SENT -> stringResource(
            R.string.i28e_sched_state_sent,
            Format.dayLabel(item.attemptedAt) + " " +
                Format.time(item.attemptedAt)
        )
        ScheduledSmsCore.State.FAILED -> stringResource(
            R.string.i28e_sched_state_failed, whenText
        )
        ScheduledSmsCore.State.CANCELLED ->
            stringResource(R.string.i28e_sched_state_cancelled, whenText)
    }
}

/**
 * Date chips + date picker + time picker, shared by the #19/#25
 * dialogs. [timePicker] renders the caller's TimePicker so its state
 * stays hoisted there.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun I28eDateTimeFields(
    dayStart: Long,
    onDayStartChange: (Long) -> Unit,
    hour: Int,
    minute: Int,
    timePicker: @Composable () -> Unit
) {
    var showDatePicker by remember { mutableStateOf(false) }
    val today = i28eStartOfDay(System.currentTimeMillis())
    Row(
        Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        listOf(
            0 to R.string.l19_reminder_today,
            1 to R.string.l19_reminder_tomorrow,
            7 to R.string.l19_reminder_next_week
        ).forEach { (days, labelRes) ->
            val target = i28eAddDays(today, days)
            FilterChip(
                selected = dayStart == target,
                onClick = { onDayStartChange(target) },
                label = { Text(stringResource(labelRes)) }
            )
        }
        FilterChip(
            selected = false,
            onClick = { showDatePicker = true },
            label = {
                Text(
                    Format.dayLabel(dayStart) + " · " +
                        stringResource(R.string.ft6_pick_date)
                )
            }
        )
    }
    Spacer(Modifier.size(6.dp))
    Text(
        Format.dayLabel(
            ReminderCore.combineDayAndTime(dayStart, hour, minute)
        ) + " " + Format.time(
            ReminderCore.combineDayAndTime(dayStart, hour, minute)
        ),
        style = MaterialTheme.typography.bodyMedium
    )
    timePicker()
    if (showDatePicker) {
        val state = rememberDatePickerState(
            initialSelectedDateMillis = Instant.ofEpochMilli(dayStart)
                .atZone(ZoneId.systemDefault()).toLocalDate()
                .atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        )
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { utcMillis ->
                        val date = Instant.ofEpochMilli(utcMillis)
                            .atZone(ZoneOffset.UTC).toLocalDate()
                        onDayStartChange(
                            date.atStartOfDay(ZoneId.systemDefault())
                                .toInstant().toEpochMilli()
                        )
                    }
                    showDatePicker = false
                }) { Text(stringResource(R.string.save)) }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        ) {
            DatePicker(state = state)
        }
    }
}

internal fun i28eStartOfDay(millis: Long): Long =
    Calendar.getInstance().apply {
        timeInMillis = millis
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

internal fun i28eAddDays(dayStart: Long, days: Int): Long =
    Calendar.getInstance().apply {
        timeInMillis = dayStart
        add(Calendar.DAY_OF_YEAR, days)
    }.timeInMillis
