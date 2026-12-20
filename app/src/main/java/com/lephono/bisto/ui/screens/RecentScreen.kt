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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import com.lephono.bisto.core.Phones
import com.lephono.bisto.data.ContactsWriter
import com.lephono.bisto.platform.Share
import com.lephono.bisto.platform.SmsCompose
import com.lephono.bisto.ui.Avatar
import com.lephono.bisto.ui.ContactColours
import com.lephono.bisto.ui.Format
import com.lephono.bisto.ui.localizeDigits

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun RecentScreen(
    model: AppModel,
    onOpenCodes: () -> Unit,
    onCall: (String) -> Unit
) {
    var filter by rememberSaveable { mutableStateOf(0) }
    var selected by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var message by remember { mutableStateOf<String?>(null) }
    var showActions by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val calls = model.calls.collectAsState().value
    val blockedNow = model.blocked.collectAsState().value
    val arabic = model.settings.collectAsState().value.arabicDigits

    val visible = remember(calls, blockedNow) { calls.filter { !blockedNow.contains(it.normalized) } }
    val filtered = remember(visible, filter) {
        when (filter) {
            1 -> calls.filter { it.type == CallLog.Calls.MISSED_TYPE }
            2 -> calls.filter { it.type == CallLog.Calls.INCOMING_TYPE }
            3 -> calls.filter { it.type == CallLog.Calls.OUTGOING_TYPE }
            else -> visible
        }
    }
    val withDays = remember(filtered) { filtered.map { it to Format.dayLabel(it.date) } }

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

        itemsIndexed(withDays, key = { _, item -> item.first.id }) { index, item ->
            val call = item.first
            val day = item.second
            if (index == 0 || withDays[index - 1].second != day) {
                Text(
                    text = day,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 20.dp, top = 14.dp, bottom = 4.dp)
                )
            }
            CallRowItem(
                call = call,
                name = model.nameFor(call.number, call.name),
                selected = selected.contains(call.id),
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
                            val n = chosen.first().number
                            selected = emptySet(); showActions = false
                            onCall(n)
                        }) { Text(stringResource(R.string.call_again)) }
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
    selected: Boolean,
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
            .padding(horizontal = 18.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Avatar(
            initials = initials,
            colour = ContactColours[Math.floorMod(display.hashCode(), ContactColours.size)],
            size = 40
        )
        Spacer(Modifier.size(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = display,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(text = label, style = MaterialTheme.typography.bodySmall, color = labelColour)
                if (call.duration > 0) {
                    Text(
                        text = "  " + localizeDigits(Format.duration(call.duration), arabic),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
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
    }
}
