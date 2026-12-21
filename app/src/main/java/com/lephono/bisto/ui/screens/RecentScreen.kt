package com.lephono.bisto.ui.screens

import androidx.compose.foundation.layout.imePadding

import android.provider.CallLog
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.produceState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lephono.bisto.AppModel
import com.lephono.bisto.R
import com.lephono.bisto.core.CallRow
import com.lephono.bisto.core.SmsMessage
import com.lephono.bisto.core.Phones
import com.lephono.bisto.data.CallNotes
import com.lephono.bisto.data.CallReminders
import com.lephono.bisto.data.ContactsWriter
import com.lephono.bisto.data.RecentActivityLog
import com.lephono.bisto.data.SmsRepo
import com.lephono.bisto.data.VoicemailRepo
import com.lephono.bisto.platform.Share
import com.lephono.bisto.platform.SmsCompose
import com.lephono.bisto.ui.Avatar
import com.lephono.bisto.ui.ContactColours
import com.lephono.bisto.ui.Format
import com.lephono.bisto.ui.LinkifiedText
import com.lephono.bisto.ui.ReminderPickerDialog
import com.lephono.bisto.ui.RemindersListDialog
import com.lephono.bisto.ui.localizeDigits
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Calendar

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun RecentScreen(
    model: AppModel,
    onOpenCodes: () -> Unit,
    onCall: (String) -> Unit,
    // Integration: wire to BlockedScreen. Null hides the entry point.
    onOpenBlocked: (() -> Unit)? = null
) {
    var filter by rememberSaveable { mutableStateOf(0) }
    var selected by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var message by remember { mutableStateOf<String?>(null) }
    var showActions by remember { mutableStateOf(false) }
    var expanded by remember { mutableStateOf<Set<String>>(emptySet()) }
    var noteFor by remember { mutableStateOf<CallRow?>(null) }
    var remindFor by remember { mutableStateOf<CallRow?>(null) }
    var showReminders by remember { mutableStateOf(false) }
    var detailsFor by remember { mutableStateOf<CallRow?>(null) }
    var noteDraft by remember { mutableStateOf("") }
    val context = LocalContext.current
    val calls = model.calls.collectAsState().value
    val blockedNow = model.blocked.collectAsState().value
    val settings = model.settings.collectAsState().value
    val arabic = settings.arabicDigits
    var notes by remember { mutableStateOf<Map<Long, String>>(emptyMap()) }
    var recentSms by remember { mutableStateOf<List<SmsMessage>>(emptyList()) }
    var reminderLog by remember {
        mutableStateOf<List<RecentActivityLog.ReminderEntry>>(emptyList())
    }
    var activityTick by remember { mutableStateOf(0) }
    LaunchedEffect(activityTick) {
        notes = withContext(Dispatchers.IO) { CallNotes.all(context) }
        recentSms = withContext(Dispatchers.IO) { SmsRepo(context).recentMessages(20) }
        reminderLog = withContext(Dispatchers.IO) { RecentActivityLog.reminders(context) }
    }

    val visible = remember(calls, blockedNow) { calls.filter { !blockedNow.contains(it.normalized) } }
    val filtered = remember(visible, filter) {
        when (filter) {
            1 -> visible.filter { it.type == CallLog.Calls.MISSED_TYPE }
            2 -> visible.filter { it.type == CallLog.Calls.INCOMING_TYPE }
            3 -> visible.filter { it.type == CallLog.Calls.OUTGOING_TYPE }
            else -> visible
        }
    }
    val groups = remember(filtered, settings.groupRecents) {
        if (!settings.groupRecents) {
            filtered.map { CallGroup(it.normalized.ifBlank { it.number } + "|" + it.id, listOf(it)) }
        } else {
            // Same number, same calendar day -> one row. Order follows the
            // newest call in each group because the log arrives newest-first.
            val byKey = LinkedHashMap<String, MutableList<CallRow>>()
            for (call in filtered) {
                val day = Calendar.getInstance().apply { timeInMillis = call.date }
                val key = (call.normalized.ifBlank { call.number }) + "|" +
                    day.get(Calendar.YEAR) + "-" + day.get(Calendar.DAY_OF_YEAR)
                byKey.getOrPut(key) { ArrayList() }.add(call)
            }
            byKey.map { (key, rows) -> CallGroup(key, rows) }
        }
    }
    val withDays = remember(groups) { groups.map { it to Format.dayLabel(it.latest.date) } }

    // Missed-call repeat reminder: once per missed call (watermark in
    // CallNotes), scheduled when Recent is opened. The in-call service could
    // schedule this at ring time instead; see CallReminders.
    LaunchedEffect(calls, settings.missedCallReminder, settings.missedReminderMinutes) {
        if (!settings.missedCallReminder) return@LaunchedEffect
        val missed = calls.firstOrNull {
            it.type == CallLog.Calls.MISSED_TYPE && it.isNew &&
                !blockedNow.contains(it.normalized)
        } ?: return@LaunchedEffect
        withContext(Dispatchers.IO) {
            if (CallNotes.lastMissedReminded(context) != missed.id) {
                val who = model.nameFor(missed.number, missed.name) ?: missed.number
                val code = ("missed" + missed.id).hashCode()
                val body = who + " · " + Phones.format(missed.number)
                val ok = CallReminders.scheduleInMinutes(
                    context, missed.number,
                    context.getString(R.string.missed_reminder),
                    body,
                    settings.missedReminderMinutes,
                    code
                )
                if (ok) {
                    CallNotes.markMissedReminded(context, missed.id)
                    RecentActivityLog.recordReminder(
                        context, missed.number, who,
                        System.currentTimeMillis() +
                            settings.missedReminderMinutes.coerceAtLeast(1) * 60_000L,
                        requestCode = code,
                        body = body
                    )
                }
            }
        }
    }

    // Call details replaces the list (internal state; back returns here).
    val details = detailsFor
    if (details != null) {
        CallDetailsScreen(
            model = model,
            call = details,
            onBack = { detailsFor = null },
            onCall = onCall
        )
        return
    }

    LazyColumn(Modifier.fillMaxSize().imePadding()) {
        if (selected.isNotEmpty()) {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 6.dp, top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = localizeDigits(selected.size.toString(), arabic) + " " +
                            stringResource(R.string.selected),
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = { showActions = true }) {
                        Text(stringResource(R.string.actions))
                    }
                    TextButton(onClick = { selected = emptySet() }) {
                        Text(stringResource(R.string.close))
                    }
                }
            }
        }
        if (selected.isEmpty()) {
            item {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                        .clickable { onOpenCodes() },
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant
                    )
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Filled.Lock,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.size(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                stringResource(R.string.important_codes),
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                stringResource(R.string.codes_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            model.codes.collectAsState().value.size.toString(),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = filter == 0,
                        onClick = { filter = 0 },
                        label = { Text(stringResource(R.string.filter_all)) }
                    )
                    FilterChip(
                        selected = filter == 1,
                        onClick = { filter = 1 },
                        label = { Text(stringResource(R.string.filter_missed)) }
                    )
                    FilterChip(
                        selected = filter == 2,
                        onClick = { filter = 2 },
                        label = { Text(stringResource(R.string.filter_incoming)) }
                    )
                    FilterChip(
                        selected = filter == 3,
                        onClick = { filter = 3 },
                        label = { Text(stringResource(R.string.filter_outgoing)) }
                    )
                }
            }
            if (onOpenBlocked != null) {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 2.dp)
                    ) {
                        // Blocked rows are hidden from this list, so this is the
                        // way back to unblock / manual entry from Recent.
                        FilterChip(
                            selected = false,
                            onClick = onOpenBlocked,
                            label = {
                                Text(
                                    stringResource(R.string.blocked_list) +
                                        if (blockedNow.isEmpty()) ""
                                        else " (" + localizeDigits(
                                            blockedNow.size.toString(), arabic
                                        ) + ")"
                                )
                            }
                        )
                    }
                }
            }
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 2.dp)
                ) {
                    val upcoming = reminderLog.count {
                        it.triggerAt > System.currentTimeMillis()
                    }
                    FilterChip(
                        selected = false,
                        onClick = { showReminders = true },
                        label = {
                            Text(
                                stringResource(R.string.l19_reminders) +
                                    if (upcoming == 0) ""
                                    else " (" + localizeDigits(
                                        upcoming.toString(), arabic
                                    ) + ")"
                            )
                        }
                    )
                }
            }
            item {
                QuickContactsStrip(
                    model = model,
                    onCall = onCall,
                    onMessage = { SmsCompose.open(context, it) }
                )
            }
            item {
                RecentActivityFeed(
                    model = model,
                    calls = visible,
                    messages = recentSms,
                    reminders = reminderLog,
                    arabic = arabic,
                    onCall = onCall,
                    onMessage = { SmsCompose.open(context, it) }
                )
            }
            item { TalkTimeCard(model = model, calls = visible, arabic = arabic) }
            item { VoicemailCard(model = model, onCall = onCall, arabic = arabic) }
            item {
                Text(
                    stringResource(R.string.swipe_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp)
                )
            }
        } else {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = localizeDigits(selected.size.toString(), arabic),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = { selected = emptySet() }) {
                        Text(stringResource(R.string.cancel))
                    }
                }
            }
        }

        if (filtered.isEmpty()) {
            item {
                Text(
                    stringResource(R.string.no_calls_body),
                    modifier = Modifier.padding(24.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        itemsIndexed(withDays, key = { _, item -> item.first.key }) { index, item ->
            val group = item.first
            val call = group.latest
            val day = item.second
            if (index == 0 || withDays[index - 1].second != day) {
                Text(
                    text = day,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 20.dp, top = 14.dp, bottom = 4.dp)
                )
            }
            val isExpanded = expanded.contains(group.key)
            SwipeCallRow(
                enabled = selected.isEmpty(),
                onSwipeCall = { onCall(call.number) },
                onSwipeMessage = { SmsCompose.open(context, call.number) }
            ) {
                val rowName = model.nameFor(call.number, call.name)
                CallRowItem(
                    call = call,
                    name = rowName,
                    unknown = rowName == null,
                    onDetails = { detailsFor = call },
                    selected = selected.contains(call.id),
                    count = group.calls.size,
                    expanded = isExpanded,
                    note = notes[call.id],
                    onToggleExpand = {
                        expanded = if (isExpanded) expanded - group.key else expanded + group.key
                    },
                    onClick = {
                        if (selected.isEmpty()) {
                            onCall(call.number)
                        } else {
                            selected = if (selected.contains(call.id)) selected - call.id
                            else selected + call.id
                        }
                    },
                    onLongClick = {
                        selected = if (selected.contains(call.id)) selected - call.id
                        else selected + call.id
                    }
                )
            }
            if (isExpanded && group.calls.size > 1) {
                group.calls.drop(1).forEach { sub ->
                    val subName = model.nameFor(sub.number, sub.name)
                    CallRowItem(
                        call = sub,
                        name = subName,
                        unknown = subName == null,
                        onDetails = { detailsFor = sub },
                        selected = selected.contains(sub.id),
                        count = 1,
                        expanded = false,
                        note = notes[sub.id],
                        indent = true,
                        onToggleExpand = { },
                        onClick = {
                            if (selected.isEmpty()) {
                                onCall(sub.number)
                            } else {
                                selected = if (selected.contains(sub.id)) selected - sub.id
                                else selected + sub.id
                            }
                        },
                        onLongClick = {
                            selected = if (selected.contains(sub.id)) selected - sub.id
                            else selected + sub.id
                        }
                    )
                }
            }
        }
    }

    val chosen = calls.filter { selected.contains(it.id) }
    if (chosen.isNotEmpty() && showActions) {
        AlertDialog(
            onDismissRequest = { selected = emptySet(); showActions = false },
            title = {
                Text(
                    text = localizeDigits(chosen.size.toString(), arabic) + " " +
                        stringResource(R.string.selected)
                )
            },
            text = {
                Column {
                    if (chosen.size == 1) {
                        TextButton(onClick = {
                            detailsFor = chosen.first()
                            selected = emptySet(); showActions = false
                        }) { Text(stringResource(R.string.details)) }
                        TextButton(onClick = {
                            val n = chosen.first().number
                            selected = emptySet(); showActions = false
                            onCall(n)
                        }) { Text(stringResource(R.string.call_again)) }
                        TextButton(onClick = {
                            noteFor = chosen.first()
                            noteDraft = notes[chosen.first().id] ?: ""
                            showActions = false
                        }) { Text(stringResource(R.string.add_note)) }
                        TextButton(onClick = {
                            remindFor = chosen.first()
                            showActions = false
                        }) { Text(stringResource(R.string.remind_me)) }
                    }
                    TextButton(onClick = {
                        var saved = 0
                        for (c in chosen) {
                            if (ContactsWriter.add(context, Phones.format(c.number), c.number)) saved++
                        }
                        message = if (saved > 0) context.getString(R.string.saved)
                        else context.getString(R.string.save_failed)
                        selected = emptySet(); showActions = false
                        model.refreshContacts()
                    }) { Text(stringResource(R.string.save_to_contacts)) }
                    TextButton(onClick = {
                        val n = chosen.first().number
                        selected = emptySet(); showActions = false
                        SmsCompose.open(context, n)
                    }) { Text(stringResource(R.string.send_a_message)) }
                    if (chosen.size == 1) {
                        TextButton(onClick = {
                            val n = chosen.first().number
                            selected = emptySet(); showActions = false
                            Share.whatsapp(context, n)
                        }) { Text("WhatsApp") }
                        TextButton(onClick = {
                            val n = chosen.first().number
                            selected = emptySet(); showActions = false
                            Share.telegram(context, n)
                        }) { Text("Telegram") }
                    }
                    TextButton(onClick = {
                        Share.copy(context, chosen.joinToString(" ") { it.number })
                        message = context.getString(R.string.copied)
                        selected = emptySet(); showActions = false
                    }) { Text(stringResource(R.string.copy_numbers)) }
                    TextButton(onClick = {
                        chosen.forEach { model.block(it.number) }
                        message = context.getString(R.string.blocked_count, chosen.size)
                        selected = emptySet(); showActions = false
                    }) { Text(stringResource(R.string.block_number)) }
                    TextButton(onClick = {
                        var removed = 0
                        for (c in chosen) {
                            try {
                                val ok = context.contentResolver.delete(
                                    CallLog.Calls.CONTENT_URI,
                                    "${CallLog.Calls._ID} = ?",
                                    arrayOf(c.id.toString())
                                ) > 0
                                if (ok) removed++
                            } catch (t: Throwable) {
                            }
                        }
                        message = if (removed > 0) context.getString(R.string.deleted_count, removed)
                        else context.getString(R.string.call_log_read_only)
                        selected = emptySet(); showActions = false
                        model.refreshCalls()
                    }) { Text(stringResource(R.string.delete)) }
                }
            },
            confirmButton = {
                TextButton(onClick = { selected = emptySet() }) {
                    Text(stringResource(R.string.close))
                }
            }
        )
    }

    noteFor?.let { target ->
        AlertDialog(
            onDismissRequest = { noteFor = null; selected = emptySet() },
            title = { Text(stringResource(R.string.call_note)) },
            text = {
                OutlinedTextField(
                    value = noteDraft,
                    onValueChange = { noteDraft = it },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2,
                    label = {
                        Text(model.nameFor(target.number, target.name) ?: Phones.format(target.number))
                    }
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    CallNotes.setNote(context, target.id, noteDraft)
                    notes = CallNotes.all(context)
                    noteFor = null; selected = emptySet()
                    message = context.getString(R.string.saved)
                }) { Text(stringResource(R.string.save)) }
            },
            dismissButton = {
                TextButton(onClick = { noteFor = null; selected = emptySet() }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    remindFor?.let { target ->
        val who = model.nameFor(target.number, target.name) ?: Phones.format(target.number)
        ReminderPickerDialog(
            title = stringResource(R.string.remind_me),
            subtitle = who,
            quickMinutes = listOf(5, 15, 30, 60, 120),
            onDismiss = { remindFor = null; selected = emptySet() },
            onConfirm = { _, triggerAt ->
                val body = who + " · " + Phones.format(target.number) +
                    (notes[target.id]?.let { "\n" + it } ?: "")
                val code = ("remind" + target.id + triggerAt).hashCode()
                val ok = CallReminders.schedule(
                    context, target.number,
                    context.getString(R.string.remind_me),
                    body,
                    triggerAt,
                    code
                )
                if (ok) {
                    RecentActivityLog.recordReminder(
                        context, target.number, who, triggerAt,
                        requestCode = code, body = body
                    )
                    activityTick++
                }
                message = context.getString(
                    if (ok) R.string.reminder_set else R.string.reminder_failed
                )
                remindFor = null; selected = emptySet()
            }
        )
    }

    if (showReminders) {
        val contactsNow = model.contacts.collectAsState().value
        RemindersListDialog(
            nameForLookup = { key ->
                contactsNow.firstOrNull { it.lookupKey == key }?.name
            },
            onChanged = { activityTick++ },
            onDismiss = { showReminders = false }
        )
    }

    if (message != null) {
        AlertDialog(
            onDismissRequest = { message = null },
            text = { Text(message ?: "") },
            confirmButton = {
                TextButton(onClick = { message = null }) { Text(stringResource(R.string.ok)) }
            }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CallRowItem(
    call: CallRow,
    name: String?,
    unknown: Boolean = false,
    onDetails: (() -> Unit)? = null,
    selected: Boolean,
    count: Int = 1,
    expanded: Boolean = false,
    note: String? = null,
    indent: Boolean = false,
    onToggleExpand: () -> Unit = { },
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val label = when (call.type) {
        CallLog.Calls.MISSED_TYPE -> stringResource(R.string.call_missed)
        CallLog.Calls.INCOMING_TYPE -> stringResource(R.string.call_incoming)
        CallLog.Calls.OUTGOING_TYPE -> stringResource(R.string.call_outgoing)
        CallLog.Calls.REJECTED_TYPE -> stringResource(R.string.call_rejected)
        CallLog.Calls.BLOCKED_TYPE -> stringResource(R.string.call_blocked)
        CallLog.Calls.VOICEMAIL_TYPE -> stringResource(R.string.call_voicemail)
        else -> ""
    }
    val labelColour = when (call.type) {
        CallLog.Calls.MISSED_TYPE -> MaterialTheme.colorScheme.error
        CallLog.Calls.INCOMING_TYPE -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val arabic = com.lephono.bisto.ui.LocalDigits.current
    val display = name ?: localizeDigits(Phones.format(call.number), arabic)
    val initials = display.take(2)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                if (selected) MaterialTheme.colorScheme.surfaceVariant else Color.Transparent
            )
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(start = if (indent) 72.dp else 18.dp, end = 18.dp, top = 9.dp, bottom = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Avatar(
            initials = initials,
            colour = ContactColours[Math.floorMod(display.hashCode(), ContactColours.size)],
            size = 40
        )
        Spacer(Modifier.size(14.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = display,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (unknown) {
                    Spacer(Modifier.size(8.dp))
                    Text(
                        text = stringResource(R.string.call_unknown),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier
                            .background(
                                MaterialTheme.colorScheme.errorContainer,
                                RoundedCornerShape(8.dp)
                            )
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(text = label, style = MaterialTheme.typography.bodySmall, color = labelColour)
                if (call.duration > 0) {
                    Text(
                        text = "  " + localizeDigits(Format.duration(call.duration), arabic),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (count > 1) {
                    Text(
                        text = "  (" + localizeDigits(count.toString(), arabic) + ") " +
                            if (expanded) "\u25B2" else "\u25BC",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.clickable { onToggleExpand() }
                    )
                }
            }
            if (!note.isNullOrBlank()) {
                LinkifiedText(
                    text = note,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = localizeDigits(Format.time(call.date), arabic),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (call.isNew) {
                Box(
                    Modifier
                        .padding(top = 4.dp)
                        .size(8.dp)
                        .background(MaterialTheme.colorScheme.primary, CircleShape)
                )
            }
        }
        if (onDetails != null) {
            IconButton(onClick = onDetails) {
                Icon(
                    Icons.Filled.Info,
                    contentDescription = stringResource(R.string.details),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/** Same number on the same day, newest first; [latest] is the visible row. */
private data class CallGroup(val key: String, val calls: List<CallRow>) {
    val latest: CallRow get() = calls.first()
}

/**
 * Swipe one way to call, the other to message. The row is never actually
 * dismissed (confirmValueChange returns false), it just snaps back after
 * firing the action. SwipeToDismissBox ships in Material3 1.2+, and the
 * Compose BOM here (2024.09.03, Material3 1.3) has it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SwipeCallRow(
    enabled: Boolean,
    onSwipeCall: () -> Unit,
    onSwipeMessage: () -> Unit,
    content: @Composable () -> Unit
) {
    val state = rememberSwipeToDismissBoxState(
        confirmValueChange = { value ->
            when (value) {
                SwipeToDismissBoxValue.StartToEnd -> onSwipeCall()
                SwipeToDismissBoxValue.EndToStart -> onSwipeMessage()
                SwipeToDismissBoxValue.Settled -> Unit
            }
            false
        },
        positionalThreshold = { it * 0.35f }
    )
    SwipeToDismissBox(
        state = state,
        gesturesEnabled = enabled,
        backgroundContent = {
            val calling = state.dismissDirection == SwipeToDismissBoxValue.StartToEnd
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        if (calling) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.secondaryContainer
                    )
                    .padding(horizontal = 20.dp),
                contentAlignment = if (calling) Alignment.CenterStart else Alignment.CenterEnd
            ) {
                Text(
                    text = stringResource(
                        if (calling) R.string.call else R.string.send_a_message
                    ),
                    style = MaterialTheme.typography.labelLarge,
                    color = if (calling) MaterialTheme.colorScheme.onPrimaryContainer
                    else MaterialTheme.colorScheme.onSecondaryContainer
                )
            }
        },
        content = { content() }
    )
}

@Composable
private fun TalkTimeCard(model: AppModel, calls: List<CallRow>, arabic: Boolean) {
    if (calls.isEmpty()) return
    val stats = remember(calls) {
        val talked = calls.filter { it.duration > 0 }
        val total = talked.sumOf { it.duration }
        val missed = calls.count { it.type == CallLog.Calls.MISSED_TYPE }
        val top = talked.groupBy { it.normalized.ifBlank { it.number } }
            .maxByOrNull { entry -> entry.value.sumOf { it.duration } }
        Triple(total, missed, top)
    }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(
                stringResource(R.string.talk_time),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.size(4.dp))
            Text(
                text = localizeDigits(
                    stringResource(
                        R.string.talk_time_body,
                        Format.talkTime(stats.first), calls.size, stats.second
                    ),
                    arabic
                ),
                style = MaterialTheme.typography.bodyMedium
            )
            stats.third?.let { top ->
                val sample = top.value.first()
                val who = model.nameFor(sample.number, sample.name)
                    ?: Phones.format(sample.number)
                Text(
                    text = localizeDigits(
                        stringResource(
                            R.string.top_caller, who,
                            Format.talkTime(top.value.sumOf { it.duration })
                        ),
                        arabic
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/**
 * Voicemail section. Lists visual-voicemail rows when the platform actually
 * serves them (rare; see VoicemailRepo), otherwise explains the limit and
 * offers to call the carrier number / speed-dial 1.
 */
@Composable
private fun VoicemailCard(model: AppModel, onCall: (String) -> Unit, arabic: Boolean) {
    val context = LocalContext.current
    val data by produceState<Pair<List<com.lephono.bisto.data.VoicemailRow>, String?>>(
        initialValue = emptyList<com.lephono.bisto.data.VoicemailRow>() to null
    ) {
        value = withContext(Dispatchers.IO) {
            VoicemailRepo.load(context) to VoicemailRepo.carrierNumber(context)
        }
    }
    val rows = data.first
    val number = data.second ?: model.voicemailNumber
    val unread = rows.count { !it.isRead }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.call_voicemail),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f)
                )
                if (unread > 0) {
                    Text(
                        localizeDigits(stringResource(R.string.voicemail_unread, unread), arabic),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
            Spacer(Modifier.size(4.dp))
            if (rows.isEmpty()) {
                Text(
                    stringResource(R.string.voicemail_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                rows.take(5).forEach { row ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { number?.let(onCall) }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                model.nameFor(row.number) ?: Phones.format(row.number),
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = localizeDigits(
                                    Format.dayLabel(row.date) + " " + Format.time(row.date) +
                                        if (row.durationSeconds > 0) {
                                            " · " + Format.duration(row.durationSeconds)
                                        } else {
                                            ""
                                        },
                                    arabic
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (!row.isRead) {
                            Box(
                                Modifier
                                    .size(8.dp)
                                    .background(MaterialTheme.colorScheme.primary, CircleShape)
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.size(8.dp))
            if (number != null) {
                Button(onClick = { onCall(number) }) {
                    Text(
                        stringResource(R.string.voicemail_call) + " · " +
                            localizeDigits(Phones.format(number), arabic)
                    )
                }
            } else {
                Text(
                    stringResource(R.string.voicemail_no_number),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}


/**
 * Favourite (starred) contacts as a horizontal strip: tap to call, long-press
 * to message. Same favourites the Phone tab shows; repeated here so Recent
 * is a one-tap launchpad too.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun QuickContactsStrip(
    model: AppModel,
    onCall: (String) -> Unit,
    onMessage: (String) -> Unit
) {
    val favourites = model.contacts.collectAsState().value
        .filter { it.starred && it.primary != null }
        .take(12)
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Text(
            stringResource(R.string.m18_quick_contacts),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = 20.dp)
        )
        if (favourites.isEmpty()) {
            Text(
                stringResource(R.string.m18_no_favourites),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)
            )
        } else {
            LazyRow(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                items(favourites, key = { it.lookupKey }) { c ->
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .combinedClickable(
                                onClick = { c.primary?.let { onCall(it.number) } },
                                onLongClick = { c.primary?.let { onMessage(it.number) } }
                            )
                            .padding(vertical = 4.dp)
                    ) {
                        com.lephono.bisto.ui.PhotoAvatar(
                            photoUri = c.photoUri,
                            initials = c.initials,
                            colour = ContactColours[
                                Math.floorMod(c.name.hashCode(), ContactColours.size)
                            ],
                            size = 52
                        )
                        Spacer(Modifier.size(4.dp))
                        Text(
                            c.name.substringBefore(" "),
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

private data class ActivityItem(
    val kind: Int, // 0 call, 1 message, 2 reminder
    val date: Long,
    val title: String,
    val subtitle: String,
    val number: String
)

/**
 * One merged feed of what happened lately: calls, SMS and reminders set from
 * this tab, newest first (upcoming reminders sort to the top by trigger
 * time). Tap a call/reminder to call back, a message to open the composer.
 */
@Composable
private fun RecentActivityFeed(
    model: AppModel,
    calls: List<CallRow>,
    messages: List<SmsMessage>,
    reminders: List<RecentActivityLog.ReminderEntry>,
    arabic: Boolean,
    onCall: (String) -> Unit,
    onMessage: (String) -> Unit
) {
    val items = remember(calls, messages, reminders) {
        val out = ArrayList<ActivityItem>()
        for (call in calls.take(15)) {
            out.add(
                ActivityItem(
                    kind = 0, date = call.date,
                    title = model.nameFor(call.number, call.name)
                        ?: Phones.format(call.number),
                    subtitle = Phones.format(call.number),
                    number = call.number
                )
            )
        }
        for (sms in messages.take(15)) {
            out.add(
                ActivityItem(
                    kind = 1, date = sms.date,
                    title = model.nameFor(sms.address) ?: Phones.format(sms.address),
                    subtitle = sms.body.replace('\n', ' ').take(80),
                    number = sms.address
                )
            )
        }
        for (reminder in reminders) {
            out.add(
                ActivityItem(
                    kind = 2, date = reminder.triggerAt,
                    title = reminder.title,
                    subtitle = Phones.format(reminder.number),
                    number = reminder.number
                )
            )
        }
        out.sortedByDescending { it.date }.take(12)
    }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(
                stringResource(R.string.m18_recent_activity),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.size(4.dp))
            if (items.isEmpty()) {
                Text(
                    stringResource(R.string.m18_activity_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            for (item in items) {
                val kindLabel = stringResource(
                    when (item.kind) {
                        1 -> R.string.m18_activity_message
                        2 -> R.string.m18_activity_reminder
                        else -> R.string.m18_activity_call
                    }
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            if (item.kind == 1) onMessage(item.number)
                            else onCall(item.number)
                        }
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        kindLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .background(
                                MaterialTheme.colorScheme.surfaceVariant,
                                RoundedCornerShape(8.dp)
                            )
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                    Spacer(Modifier.size(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            item.title,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (item.subtitle.isNotBlank()) {
                            Text(
                                item.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Text(
                        localizeDigits(
                            Format.dayLabel(item.date) + " " + Format.time(item.date),
                            arabic
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
