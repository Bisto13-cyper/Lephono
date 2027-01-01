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
import androidx.compose.material3.TimePickerState
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import com.lephono.bisto.core.Contact
import com.lephono.bisto.core.ReminderCore
import com.lephono.bisto.data.ContactMeta
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Calendar

/**
 * Easier reminder creation/editing (1.9): quick day chips — Today, Tomorrow,
 * Next week — plus a real time picker, instead of typing a date and time.
 * Used from a contact, from Recents/call details, and to edit an existing
 * reminder in the reminders list. Item 6 adds a real date picker beside
 * the chips, so any future date can be chosen, not just the chip days.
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
    val seed = remember(initialTriggerAt) { seedCalendar(initialTriggerAt, now) }
    var dayStart by remember { mutableLongStateOf(startOfDay(seed.timeInMillis)) }
    val timeState = rememberTimePickerState(
        initialHour = seed.get(Calendar.HOUR_OF_DAY),
        initialMinute = seed.get(Calendar.MINUTE),
        is24Hour = DateFormat.is24HourFormat(context)
    )
    var titleText by remember { mutableStateOf(initialTitle ?: "") }

    val trigger = ReminderCore.combineDayAndTime(
        dayStart, timeState.hour, timeState.minute
    )
    val inFuture = trigger > System.currentTimeMillis()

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
                if (quickMinutes.isNotEmpty()) {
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
                    Spacer(Modifier.size(6.dp))
                }
                ReminderDateTimeFields(
                    dayStart = dayStart,
                    onDayStartChange = { dayStart = it },
                    timeState = timeState,
                    triggerAt = trigger,
                    inFuture = inFuture
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = inFuture,
                onClick = { onConfirm(titleText.trim(), trigger) }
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
 * The item-6 rich reminder editor: title, at least one contact
 * ("Add contacts" + searchable picker; Save stays disabled with none),
 * optional Actions (+) — call / message / open contact per linked
 * contact, only actions Lephono can really perform — optional Notes
 * (+) — a temporary note that lives in the Notes section while the
 * reminder is active — and a required future date + time.
 *
 * [initial] seeds an edit; null creates. The caller persists through
 * ContactReminders.saveReminder, which re-validates the same rules.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReminderEditorDialog(
    title: String,
    contacts: List<Contact>,
    initial: ContactMeta.Reminder? = null,
    initialContacts: List<ReminderCore.ContactRef> = emptyList(),
    onDismiss: () -> Unit,
    onConfirm: (
        title: String,
        contacts: List<ReminderCore.ContactRef>,
        actions: List<ReminderCore.Action>,
        noteText: String,
        triggerAt: Long,
        recurrence: ReminderCore.Recurrence,
        seriesEndAt: Long
    ) -> Unit
) {
    val context = LocalContext.current
    val now = remember { System.currentTimeMillis() }
    val seed = remember(initial?.id) { seedCalendar(initial?.triggerAt, now) }
    var titleText by remember(initial?.id) { mutableStateOf(initial?.title ?: "") }
    var linked by remember(initial?.id) {
        mutableStateOf(
            ReminderCore.normalizeContacts(
                initial?.contacts?.takeIf { it.isNotEmpty() } ?: initialContacts
            )
        )
    }
    var actions by remember(initial?.id) {
        mutableStateOf(ReminderCore.normalizeActions(initial?.actions ?: emptyList()))
    }
    var noteText by remember(initial?.id) { mutableStateOf(initial?.noteText ?: "") }
    var showActions by remember(initial?.id) {
        mutableStateOf(actions.isNotEmpty())
    }
    var showNotes by remember(initial?.id) { mutableStateOf(noteText.isNotBlank()) }
    var pickingContact by remember { mutableStateOf(false) }
    var dayStart by remember(initial?.id) {
        mutableLongStateOf(startOfDay(seed.timeInMillis))
    }
    // #25 recurrence: repeat choice + optional series end date.
    var recurrence by remember(initial?.id) {
        mutableStateOf(
            initial?.recurrenceKind ?: ReminderCore.Recurrence.NONE
        )
    }
    var seriesEndDay by remember(initial?.id) {
        mutableLongStateOf(
            initial?.seriesEndAt?.takeIf { it > 0L }
                ?.let { startOfDay(it) } ?: 0L
        )
    }
    var pickingSeriesEnd by remember { mutableStateOf(false) }
    val timeState = rememberTimePickerState(
        initialHour = seed.get(Calendar.HOUR_OF_DAY),
        initialMinute = seed.get(Calendar.MINUTE),
        is24Hour = DateFormat.is24HourFormat(context)
    )

    val trigger = ReminderCore.combineDayAndTime(
        dayStart, timeState.hour, timeState.minute
    )
    // Series end = end of the picked day, so an occurrence on that
    // day still counts; 0 = repeats until ended by hand.
    val seriesEndAt = if (
        recurrence == ReminderCore.Recurrence.NONE || seriesEndDay <= 0L
    ) {
        0L
    } else {
        addDays(seriesEndDay, 1) - 1L
    }
    val errors = ReminderCore.validate(
        linked, actions, trigger, System.currentTimeMillis()
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 560.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                OutlinedTextField(
                    value = titleText,
                    onValueChange = { titleText = it },
                    label = { Text(stringResource(R.string.c18_reminder_title)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.size(14.dp))

                // ---- Contacts (at least one, required) ----
                Text(
                    stringResource(R.string.ft6_contacts),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.size(6.dp))
                linked.forEach { ref ->
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                ref.name.ifBlank { ref.number },
                                style = MaterialTheme.typography.bodyLarge
                            )
                            if (ref.number.isNotBlank()) {
                                Text(
                                    com.lephono.bisto.core.Phones.format(ref.number),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme
                                        .onSurfaceVariant
                                )
                            }
                        }
                        IconButton(onClick = {
                            linked = linked.filter {
                                it.lookupKey != ref.lookupKey
                            }
                            actions = actions.filter {
                                it.lookupKey != ref.lookupKey
                            }
                        }) {
                            Icon(
                                lephonoActionIcon("close"),
                                contentDescription = stringResource(
                                    R.string.ft6_remove_contact, ref.name
                                )
                            )
                        }
                    }
                }
                TextButton(onClick = { pickingContact = true }) {
                    Icon(
                        lephonoActionIcon("add"),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.size(6.dp))
                    Text(stringResource(R.string.ft6_add_contacts))
                }
                if (ReminderCore.Error.NO_CONTACT in errors) {
                    Text(
                        stringResource(R.string.ft6_need_contact),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                Spacer(Modifier.size(10.dp))

                // ---- Actions (optional, + to expand) ----
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        stringResource(R.string.ft6_actions),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = { showActions = !showActions }) {
                        Icon(
                            lephonoActionIcon(if (showActions) "close" else "add"),
                            contentDescription = stringResource(
                                R.string.ft6_add_action
                            )
                        )
                    }
                }
                if (showActions) {
                    if (linked.isEmpty()) {
                        Text(
                            stringResource(R.string.ft6_actions_need_contact),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    linked.forEach { ref ->
                        Text(
                            ref.name.ifBlank { ref.number },
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Row(
                            Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf(
                                ReminderCore.ACTION_CALL to R.string.ft6_action_call_short,
                                ReminderCore.ACTION_MESSAGE to
                                    R.string.ft6_action_message_short,
                                ReminderCore.ACTION_OPEN_CONTACT to
                                    R.string.ft6_action_open_short
                            ).forEach { (kind, labelRes) ->
                                val selected = actions.any {
                                    it.kind == kind && it.lookupKey == ref.lookupKey
                                }
                                val needsNumber = kind !=
                                    ReminderCore.ACTION_OPEN_CONTACT &&
                                    ref.number.isBlank()
                                FilterChip(
                                    selected = selected,
                                    enabled = !needsNumber,
                                    onClick = {
                                        actions = if (selected) {
                                            actions.filterNot {
                                                it.kind == kind &&
                                                    it.lookupKey == ref.lookupKey
                                            }
                                        } else {
                                            ReminderCore.normalizeActions(
                                                actions + ReminderCore.Action(
                                                    kind, ref.lookupKey,
                                                    ref.name, ref.number
                                                )
                                            )
                                        }
                                    },
                                    label = { Text(stringResource(labelRes)) }
                                )
                            }
                        }
                        Spacer(Modifier.size(6.dp))
                    }
                    if (ReminderCore.Error.ACTION_NEEDS_NUMBER in errors) {
                        Text(
                            stringResource(R.string.ft6_action_needs_number),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
                Spacer(Modifier.size(10.dp))

                // ---- Notes (optional, + to expand) ----
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        stringResource(R.string.ft6_notes),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = { showNotes = !showNotes }) {
                        Icon(
                            lephonoActionIcon(if (showNotes) "close" else "add"),
                            contentDescription = stringResource(R.string.ft6_add_note)
                        )
                    }
                }
                if (showNotes) {
                    OutlinedTextField(
                        value = noteText,
                        onValueChange = { noteText = it },
                        label = { Text(stringResource(R.string.ft6_note_hint)) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 72.dp)
                    )
                    Spacer(Modifier.size(4.dp))
                    Text(
                        stringResource(R.string.ft6_note_temp_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.size(14.dp))

                // ---- Date + time (required, future) ----
                ReminderDateTimeFields(
                    dayStart = dayStart,
                    onDayStartChange = { dayStart = it },
                    timeState = timeState,
                    triggerAt = trigger,
                    inFuture = ReminderCore.Error.TRIGGER_NOT_FUTURE !in errors
                )
                Spacer(Modifier.size(14.dp))

                // ---- Repeat (#25) ----
                Text(
                    stringResource(R.string.i28e_recur_label),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(
                        ReminderCore.Recurrence.NONE to
                            R.string.i28e_recur_none,
                        ReminderCore.Recurrence.DAILY to
                            R.string.i28e_recur_daily,
                        ReminderCore.Recurrence.WEEKLY to
                            R.string.i28e_recur_weekly,
                        ReminderCore.Recurrence.MONTHLY to
                            R.string.i28e_recur_monthly,
                        ReminderCore.Recurrence.YEARLY to
                            R.string.i28e_recur_yearly
                    ).forEach { (kind, labelRes) ->
                        FilterChip(
                            selected = recurrence == kind,
                            onClick = { recurrence = kind },
                            label = { Text(stringResource(labelRes)) }
                        )
                    }
                }
                if (recurrence != ReminderCore.Recurrence.NONE) {
                    Text(
                        stringResource(R.string.i28e_recur_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = seriesEndDay <= 0L,
                            onClick = { seriesEndDay = 0L },
                            label = {
                                Text(
                                    stringResource(
                                        R.string.i28e_recur_end_never
                                    )
                                )
                            }
                        )
                        FilterChip(
                            selected = seriesEndDay > 0L,
                            onClick = { pickingSeriesEnd = true },
                            label = {
                                Text(
                                    if (seriesEndDay > 0L) {
                                        stringResource(
                                            R.string.i28e_recur_end_on,
                                            Format.dayLabel(seriesEndDay)
                                        )
                                    } else {
                                        stringResource(
                                            R.string.i28e_recur_end_pick
                                        )
                                    }
                                )
                            }
                        )
                    }
                    if (seriesEndAt in 1 until trigger) {
                        Text(
                            stringResource(R.string.i28e_recur_end_before),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = errors.isEmpty() &&
                    !(seriesEndAt in 1 until trigger),
                onClick = {
                    // Collapsing a section is only visual; clearing the
                    // note text is how the temporary note is removed.
                    onConfirm(
                        titleText.trim(), linked, actions,
                        noteText.trim(), trigger,
                        recurrence, seriesEndAt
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

    if (pickingContact) {
        ContactPickerDialog(
            contacts = contacts,
            title = stringResource(R.string.ft6_add_contacts),
            excludeKeys = linked.map { it.lookupKey }.toSet(),
            onPick = { contact ->
                pickingContact = false
                if (contact != null) {
                    linked = ReminderCore.normalizeContacts(
                        linked + ReminderCore.ContactRef(
                            contact.lookupKey, contact.name,
                            contact.primary?.number ?: ""
                        )
                    )
                }
            },
            onDismiss = { pickingContact = false }
        )
    }
    if (pickingSeriesEnd) {
        // #25 series end date (same UTC-millis convention as the
        // trigger date picker in ReminderDateTimeFields).
        val initialDay = if (seriesEndDay > 0L) seriesEndDay else dayStart
        val initial = Instant.ofEpochMilli(initialDay)
            .atZone(ZoneId.systemDefault()).toLocalDate()
        val pickerState = rememberDatePickerState(
            initialSelectedDateMillis = initial
                .atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
            yearRange = LocalDate.now().year..LocalDate.now().year + 10
        )
        DatePickerDialog(
            onDismissRequest = { pickingSeriesEnd = false },
            confirmButton = {
                TextButton(onClick = {
                    pickerState.selectedDateMillis?.let { millis ->
                        val picked = Instant.ofEpochMilli(millis)
                            .atZone(ZoneOffset.UTC).toLocalDate()
                        seriesEndDay = picked
                            .atStartOfDay(ZoneId.systemDefault())
                            .toInstant().toEpochMilli()
                    }
                    pickingSeriesEnd = false
                }) { Text(stringResource(R.string.save)) }
            },
            dismissButton = {
                TextButton(onClick = { pickingSeriesEnd = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        ) {
            DatePicker(state = pickerState)
        }
    }
}

/**
 * Follow-up ("remind again"): quick day chips (1/2/3/7 days later) plus
 * a real date picker and time picker, so the follow-up date+time is
 * fully selectable. Seeded three days after the later of the original
 * trigger and now, at the original time of day.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReminderFollowUpDialog(
    title: String,
    baseTriggerAt: Long,
    onDismiss: () -> Unit,
    onConfirm: (triggerAt: Long) -> Unit
) {
    val context = LocalContext.current
    val now = remember { System.currentTimeMillis() }
    val baseCal = remember(baseTriggerAt) {
        Calendar.getInstance().apply {
            timeInMillis = if (baseTriggerAt > now) baseTriggerAt else now
        }
    }
    var dayStart by remember(baseTriggerAt) {
        mutableLongStateOf(
            ReminderCore.followUpDayStart(baseTriggerAt, now, 3)
        )
    }
    val timeState = rememberTimePickerState(
        initialHour = baseCal.get(Calendar.HOUR_OF_DAY),
        initialMinute = baseCal.get(Calendar.MINUTE),
        is24Hour = DateFormat.is24HourFormat(context)
    )
    val trigger = ReminderCore.combineDayAndTime(
        dayStart, timeState.hour, timeState.minute
    )
    val inFuture = trigger > System.currentTimeMillis()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
            ) {
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(1, 2, 3, 7).forEach { days ->
                        val day = ReminderCore.followUpDayStart(
                            baseTriggerAt, now, days
                        )
                        FilterChip(
                            selected = dayStart == day,
                            onClick = { dayStart = day },
                            label = {
                                Text(stringResource(R.string.ft6_in_days, days))
                            }
                        )
                    }
                }
                Spacer(Modifier.size(10.dp))
                ReminderDateTimeFields(
                    dayStart = dayStart,
                    onDayStartChange = { dayStart = it },
                    timeState = timeState,
                    triggerAt = trigger,
                    inFuture = inFuture,
                    showQuickDays = false
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = inFuture,
                onClick = { onConfirm(trigger) }
            ) { Text(stringResource(R.string.ft6_remind_again)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        }
    )
}

/** Quick day chips + date picker + time picker + chosen-instant label. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReminderDateTimeFields(
    dayStart: Long,
    onDayStartChange: (Long) -> Unit,
    timeState: TimePickerState,
    triggerAt: Long,
    inFuture: Boolean,
    showQuickDays: Boolean = true
) {
    var pickingDate by remember { mutableStateOf(false) }
    val today = startOfDay(System.currentTimeMillis())
    if (showQuickDays) {
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf(
                0 to R.string.l19_reminder_today,
                1 to R.string.l19_reminder_tomorrow,
                7 to R.string.l19_reminder_next_week
            ).forEach { (offset, labelRes) ->
                val day = addDays(today, offset)
                FilterChip(
                    selected = dayStart == day,
                    onClick = { onDayStartChange(day) },
                    label = { Text(stringResource(labelRes)) }
                )
            }
        }
        Spacer(Modifier.size(6.dp))
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            Format.dayLabel(dayStart),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f)
        )
        TextButton(onClick = { pickingDate = true }) {
            Text(stringResource(R.string.ft6_pick_date))
        }
    }
    Spacer(Modifier.size(6.dp))
    Text(
        stringResource(R.string.l19_reminder_time),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    Spacer(Modifier.size(6.dp))
    TimePicker(state = timeState)
    Spacer(Modifier.size(6.dp))
    Text(
        text = Format.dayLabel(triggerAt) + " · " + Format.time(triggerAt),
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

    if (pickingDate) {
        val initial = Instant.ofEpochMilli(dayStart)
            .atZone(ZoneId.systemDefault()).toLocalDate()
        val pickerState = rememberDatePickerState(
            initialSelectedDateMillis = initial
                .atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
            yearRange = LocalDate.now().year..LocalDate.now().year + 10
        )
        DatePickerDialog(
            onDismissRequest = { pickingDate = false },
            confirmButton = {
                TextButton(onClick = {
                    pickerState.selectedDateMillis?.let { millis ->
                        val picked = Instant.ofEpochMilli(millis)
                            .atZone(ZoneOffset.UTC).toLocalDate()
                        onDayStartChange(
                            picked.atStartOfDay(ZoneId.systemDefault())
                                .toInstant().toEpochMilli()
                        )
                    }
                    pickingDate = false
                }) { Text(stringResource(R.string.save)) }
            },
            dismissButton = {
                TextButton(onClick = { pickingDate = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        ) {
            DatePicker(state = pickerState)
        }
    }
}

private fun seedCalendar(initialTriggerAt: Long?, now: Long): Calendar {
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
    return cal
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
