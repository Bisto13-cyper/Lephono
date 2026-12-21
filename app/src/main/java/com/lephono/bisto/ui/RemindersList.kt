package com.lephono.bisto.ui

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.lephono.bisto.R
import com.lephono.bisto.core.Phones
import com.lephono.bisto.data.CallReminders
import com.lephono.bisto.data.ContactMeta
import com.lephono.bisto.data.ContactReminders
import com.lephono.bisto.data.RecentActivityLog

/**
 * The reminders list (1.9): every upcoming call reminder (Recents / call
 * details / post-call) and contact reminder in one place, each editable
 * (quick chips + time picker), snoozable by 10 minutes, and deletable.
 * Editing or deleting cancels the armed alarm first, so no ghost reminder
 * fires at the old time.
 */
private sealed interface ReminderItem {
    val triggerAt: Long
    val title: String
    val subtitle: String

    data class Call(
        val entry: RecentActivityLog.ReminderEntry
    ) : ReminderItem {
        override val triggerAt: Long get() = entry.triggerAt
        override val title: String get() = entry.title
        override val subtitle: String get() = Phones.format(entry.number)
    }

    data class Contact(
        val lookupKey: String,
        val contactName: String,
        val reminder: ContactMeta.Reminder
    ) : ReminderItem {
        override val triggerAt: Long get() = reminder.triggerAt
        override val title: String get() = reminder.title
        override val subtitle: String get() = contactName
    }
}

@Composable
fun RemindersListDialog(
    nameForLookup: (String) -> String? = { null },
    onChanged: () -> Unit = {},
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var tick by remember { mutableStateOf(0) }
    var editing by remember { mutableStateOf<ReminderItem?>(null) }
    var status by remember { mutableStateOf<String?>(null) }

    val items = remember(tick) {
        val now = System.currentTimeMillis()
        val calls = RecentActivityLog.reminders(context)
            .filter { it.triggerAt > now - 24L * 60 * 60 * 1000 }
            .map { ReminderItem.Call(it) }
        val contacts = ContactMeta.all(context).flatMap { (lookupKey, meta) ->
            meta.reminders.map { reminder ->
                ReminderItem.Contact(
                    lookupKey = lookupKey,
                    contactName = nameForLookup(lookupKey)
                        ?: meta.contactName.ifBlank { reminder.title },
                    reminder = reminder
                )
            }
        }
        (calls + contacts).sortedBy { it.triggerAt }
    }

    fun changed(messageRes: Int) {
        status = context.getString(messageRes)
        tick++
        onChanged()
    }

    fun reschedule(item: ReminderItem, newTitle: String, newTrigger: Long) {
        when (item) {
            is ReminderItem.Call -> {
                CallReminders.cancel(context, item.entry.requestCode)
                val title = newTitle.ifBlank { item.entry.title }
                val body = title + " · " + Phones.format(item.entry.number)
                val code = ("remind-list" + item.entry.id + newTrigger).hashCode()
                val ok = CallReminders.schedule(
                    context, item.entry.number,
                    context.getString(R.string.remind_me), body, newTrigger, code
                )
                if (ok) {
                    RecentActivityLog.updateReminder(
                        context,
                        item.entry.copy(
                            title = title, triggerAt = newTrigger,
                            requestCode = code, body = body
                        )
                    )
                }
            }
            is ReminderItem.Contact -> {
                ContactReminders.cancel(context, item.lookupKey, item.reminder)
                val updated = item.reminder.copy(
                    title = newTitle.ifBlank { item.reminder.title },
                    triggerAt = newTrigger
                )
                ContactMeta.update(context, item.lookupKey) { meta ->
                    meta.copy(
                        reminders = meta.reminders.map {
                            if (it.id == updated.id) updated else it
                        },
                        contactName = item.contactName
                    )
                }
                ContactReminders.schedule(
                    context, item.lookupKey, item.contactName, updated
                )
            }
        }
    }

    fun delete(item: ReminderItem) {
        when (item) {
            is ReminderItem.Call -> {
                CallReminders.cancel(context, item.entry.requestCode)
                RecentActivityLog.deleteReminder(context, item.entry.id)
            }
            is ReminderItem.Contact -> {
                ContactReminders.cancel(context, item.lookupKey, item.reminder)
                ContactMeta.update(context, item.lookupKey) { meta ->
                    meta.copy(
                        reminders = meta.reminders.filter { it.id != item.reminder.id }
                    )
                }
            }
        }
        changed(R.string.l19_reminder_deleted)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.l19_reminders)) },
        text = {
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 520.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                if (items.isEmpty()) {
                    Text(
                        stringResource(R.string.l19_no_reminders),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                items.forEach { item ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(item.title, style = MaterialTheme.typography.bodyLarge)
                            Text(
                                item.subtitle + " · " + Format.dayLabel(item.triggerAt) +
                                    " · " + Format.time(item.triggerAt),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                TextButton(onClick = {
                                    val base = maxOf(
                                        item.triggerAt, System.currentTimeMillis()
                                    )
                                    reschedule(
                                        item, item.title,
                                        base + CallReminders.SNOOZE_MINUTES * 60_000L
                                    )
                                    changed(R.string.l19_reminder_snoozed)
                                }) {
                                    Text(stringResource(R.string.reminder_snooze))
                                }
                            }
                        }
                        IconButton(onClick = { editing = item }) {
                            Icon(
                                Icons.Filled.Edit,
                                contentDescription = stringResource(
                                    R.string.l19_edit_reminder
                                )
                            )
                        }
                        IconButton(onClick = { delete(item) }) {
                            Icon(
                                Icons.Filled.Delete,
                                contentDescription = stringResource(R.string.delete)
                            )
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
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.close))
            }
        }
    )

    editing?.let { item ->
        ReminderPickerDialog(
            title = stringResource(R.string.l19_edit_reminder),
            initialTitle = item.title,
            subtitle = item.subtitle,
            initialTriggerAt = item.triggerAt,
            onDismiss = { editing = null },
            onConfirm = { newTitle, newTrigger ->
                reschedule(item, newTitle, newTrigger)
                editing = null
                changed(R.string.l19_reminder_updated)
            }
        )
    }
}
