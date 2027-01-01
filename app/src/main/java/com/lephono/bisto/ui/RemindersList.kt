package com.lephono.bisto.ui

import android.content.Intent
import android.net.Uri
import android.provider.ContactsContract
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import com.lephono.bisto.core.Contact
import com.lephono.bisto.core.Phones
import com.lephono.bisto.core.ReminderCore
import com.lephono.bisto.data.CallReminders
import com.lephono.bisto.data.ContactMeta
import com.lephono.bisto.data.ContactReminders
import com.lephono.bisto.data.ContactsRepo
import com.lephono.bisto.data.RecentActivityLog
import com.lephono.bisto.platform.Dialer
import com.lephono.bisto.platform.SmsCompose
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The reminders list (1.9, overhauled item 6): every call reminder
 * (Recents / call details / post-call) and contact reminder in one
 * place. Contact reminders are the rich kind — linked contacts,
 * optional actions, an optional temporary note — created/edited with
 * [ReminderEditorDialog] (at least one contact, future date+time),
 * with details, Done (completion removes the temp note), follow-up
 * ("remind again", selectable date+time), snooze and delete. Legacy
 * reminders read as one-contact reminders for their owner; legacy
 * number-based call reminders keep working as they were.
 *
 * [contacts] feeds the Add-contacts picker; when the caller does not
 * pass it (Settings/Recent today), the list loads contacts itself, so
 * no caller change is needed for the full flow to work.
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

    data class ContactItem(
        val lookupKey: String,
        val contactName: String,
        val reminder: ContactMeta.Reminder
    ) : ReminderItem {
        override val triggerAt: Long get() = reminder.triggerAt
        override val title: String get() = reminder.title
        override val subtitle: String
            get() = reminder.contacts.map { it.name }
                .filter { it.isNotBlank() }
                .joinToString(" · ")
                .ifBlank { contactName }
    }
}

@Composable
fun RemindersListDialog(
    nameForLookup: (String) -> String? = { null },
    contacts: List<Contact> = emptyList(),
    onChanged: () -> Unit = {},
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var tick by remember { mutableStateOf(0) }
    var editing by remember { mutableStateOf<ReminderItem?>(null) }
    var details by remember { mutableStateOf<ReminderItem?>(null) }
    var followingUp by remember { mutableStateOf<ReminderItem?>(null) }
    var adding by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var loadedContacts by remember { mutableStateOf<List<Contact>>(emptyList()) }
    val allContacts = contacts.ifEmpty { loadedContacts }

    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            // Opening the list is a reconcile point: temp notes match
            // their reminders even after a restore or a contact-edit
            // deletion that bypassed this screen.
            ContactReminders.reconcileTempNotes(context)
            if (contacts.isEmpty()) {
                loadedContacts = try {
                    ContactsRepo(context).load().contacts
                } catch (t: Throwable) {
                    emptyList()
                }
            }
        }
        tick++
    }

    val items = remember(tick) {
        val now = System.currentTimeMillis()
        val calls = RecentActivityLog.reminders(context)
            .filter { it.triggerAt > now - 24L * 60 * 60 * 1000 }
            .map { ReminderItem.Call(it) }
        val contactItems = ContactMeta.all(context).flatMap { (lookupKey, meta) ->
            meta.reminders.map { reminder ->
                ReminderItem.ContactItem(
                    lookupKey = lookupKey,
                    contactName = nameForLookup(lookupKey)
                        ?: meta.contactName.ifBlank { reminder.title },
                    reminder = reminder
                )
            }
        }
        (calls + contactItems).sortedBy { it.triggerAt }
    }

    fun changed(messageRes: Int) {
        status = context.getString(messageRes)
        tick++
        onChanged()
    }

    fun rescheduleCall(
        item: ReminderItem.Call,
        newTitle: String,
        newTrigger: Long
    ): Boolean {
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
        return ok
    }

    fun complete(item: ReminderItem) {
        // #25: completing a recurring occurrence advances the series;
        // the status says so instead of claiming it is gone.
        var advanced = false
        when (item) {
            is ReminderItem.Call -> {
                CallReminders.cancel(context, item.entry.requestCode)
                RecentActivityLog.deleteReminder(context, item.entry.id)
            }
            is ReminderItem.ContactItem ->
                advanced = ContactReminders.completeReminder(
                    context, item.lookupKey, item.reminder.id
                )
        }
        details = null
        changed(
            if (advanced) R.string.i28e_recur_advanced_status
            else R.string.ft6_done_status
        )
    }

    fun delete(item: ReminderItem) {
        // Deletion = end series (#25): alarm + temp note cleaned up,
        // a recurring reminder does NOT advance.
        when (item) {
            is ReminderItem.Call -> {
                CallReminders.cancel(context, item.entry.requestCode)
                RecentActivityLog.deleteReminder(context, item.entry.id)
            }
            is ReminderItem.ContactItem ->
                ContactReminders.endSeriesReminder(
                    context, item.lookupKey, item.reminder.id
                )
        }
        details = null
        changed(R.string.l19_reminder_deleted)
    }

    fun snooze(item: ReminderItem) {
        val base = maxOf(item.triggerAt, System.currentTimeMillis())
        val newTrigger = base + CallReminders.SNOOZE_MINUTES * 60_000L
        when (item) {
            is ReminderItem.Call -> rescheduleCall(item, item.title, newTrigger)
            is ReminderItem.ContactItem -> ContactReminders.saveReminder(
                context, item.lookupKey, item.contactName,
                item.reminder.copy(triggerAt = newTrigger)
            )
        }
        details = null
        changed(R.string.l19_reminder_snoozed)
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
                TextButton(onClick = { adding = true }) {
                    Icon(
                        lephonoActionIcon("add"),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.size(6.dp))
                    Text(stringResource(R.string.c18_add_reminder))
                }
                if (items.isEmpty()) {
                    Text(
                        stringResource(R.string.l19_no_reminders),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                items.forEach { item ->
                    val due = item.triggerAt <= System.currentTimeMillis()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { details = item }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(item.title, style = MaterialTheme.typography.bodyLarge)
                            Text(
                                item.subtitle + " · " +
                                    Format.dayLabel(item.triggerAt) +
                                    " · " + Format.time(item.triggerAt) +
                                    if (due) {
                                        " · " + stringResource(R.string.ft6_due)
                                    } else {
                                        ""
                                    } +
                                    if (item is ReminderItem.ContactItem &&
                                        item.reminder.isRecurring
                                    ) {
                                        " · " + stringResource(
                                            when (
                                                item.reminder.recurrenceKind
                                            ) {
                                                com.lephono.bisto.core
                                                    .ReminderCore.Recurrence
                                                    .DAILY ->
                                                    R.string.i28e_recur_daily
                                                com.lephono.bisto.core
                                                    .ReminderCore.Recurrence
                                                    .WEEKLY ->
                                                    R.string.i28e_recur_weekly
                                                com.lephono.bisto.core
                                                    .ReminderCore.Recurrence
                                                    .MONTHLY ->
                                                    R.string.i28e_recur_monthly
                                                else ->
                                                    R.string.i28e_recur_yearly
                                            }
                                        )
                                    } else {
                                        ""
                                    },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (due) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                TextButton(onClick = { snooze(item) }) {
                                    Text(stringResource(R.string.reminder_snooze))
                                }
                                TextButton(onClick = { followingUp = item }) {
                                    Text(stringResource(R.string.ft6_remind_again))
                                }
                                if (item !is ReminderItem.ContactItem ||
                                    (item.reminder.kind !=
                                        ContactMeta.Reminder.KIND_BIRTHDAY &&
                                        item.reminder.kind !=
                                        ContactMeta.Reminder
                                            .KIND_ANNIVERSARY)
                                ) {
                                    TextButton(onClick = { complete(item) }) {
                                        Text(stringResource(R.string.ft6_done))
                                    }
                                }
                                // #25: ending the series is its own
                                // explicit action beside Done (which
                                // only completes this occurrence).
                                if (item is ReminderItem.ContactItem &&
                                    item.reminder.isRecurring
                                ) {
                                    TextButton(onClick = { delete(item) }) {
                                        Text(
                                            stringResource(
                                                R.string.i28e_recur_end_series
                                            )
                                        )
                                    }
                                }
                            }
                        }
                        IconButton(onClick = { editing = item }) {
                            Icon(
                                lephonoActionIcon("edit"),
                                contentDescription = stringResource(
                                    R.string.l19_edit_reminder
                                )
                            )
                        }
                        IconButton(onClick = { delete(item) }) {
                            Icon(
                                lephonoActionIcon("delete"),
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

    if (adding) {
        ReminderEditorDialog(
            title = stringResource(R.string.c18_add_reminder),
            contacts = allContacts,
            onDismiss = { adding = false },
            onConfirm = { title, linked, actions, noteText, trigger,
                    recurrence, seriesEndAt ->
                val primary = linked.first()
                val reminder = ContactMeta.Reminder(
                    id = System.currentTimeMillis(),
                    title = title.ifBlank { primary.name },
                    triggerAt = trigger,
                    kind = ContactMeta.Reminder.KIND_CUSTOM,
                    contacts = linked,
                    actions = actions,
                    noteText = noteText,
                    recurrence = recurrence.stored,
                    seriesEndAt = seriesEndAt
                )
                val errors = ContactReminders.saveReminder(
                    context, primary.lookupKey, primary.name, reminder
                )
                adding = false
                if (errors.isEmpty()) changed(R.string.ft6_saved)
                else status = context.getString(R.string.reminder_failed)
            }
        )
    }

    details?.let { item ->
        ReminderDetailsDialog(
            item = item,
            onDismiss = { details = null },
            onEdit = { details = null; editing = item },
            onDone = { complete(item) },
            onDelete = { delete(item) },
            onSnooze = { snooze(item) },
            onFollowUp = { details = null; followingUp = item }
        )
    }

    followingUp?.let { item ->
        ReminderFollowUpDialog(
            title = stringResource(R.string.ft6_remind_again),
            baseTriggerAt = item.triggerAt,
            onDismiss = { followingUp = null },
            onConfirm = { trigger ->
                val ok = when (item) {
                    is ReminderItem.Call ->
                        rescheduleCall(item, item.title, trigger)
                    is ReminderItem.ContactItem ->
                        ContactReminders.followUpReminder(
                            context, item.lookupKey, item.contactName,
                            item.reminder, trigger
                        ) != null
                }
                followingUp = null
                if (ok) changed(R.string.ft6_followup_set)
                else status = context.getString(R.string.reminder_failed)
            }
        )
    }

    editing?.let { item ->
        when (item) {
            is ReminderItem.Call -> ReminderPickerDialog(
                title = stringResource(R.string.l19_edit_reminder),
                initialTitle = item.title,
                subtitle = item.subtitle,
                initialTriggerAt = item.triggerAt,
                onDismiss = { editing = null },
                onConfirm = { newTitle, newTrigger ->
                    rescheduleCall(item, newTitle, newTrigger)
                    editing = null
                    changed(R.string.l19_reminder_updated)
                }
            )
            is ReminderItem.ContactItem -> ReminderEditorDialog(
                title = stringResource(R.string.l19_edit_reminder),
                contacts = allContacts,
                initial = item.reminder,
                onDismiss = { editing = null },
                onConfirm = { title, linked, actions, noteText, trigger,
                        recurrence, seriesEndAt ->
                    val primary = linked.first()
                    val updated = item.reminder.copy(
                        title = title.ifBlank { primary.name },
                        triggerAt = trigger,
                        contacts = linked,
                        actions = actions,
                        noteText = noteText,
                        recurrence = recurrence.stored,
                        seriesEndAt = seriesEndAt,
                        // Re-anchor when the repeat kind changes; a
                        // same-kind edit keeps the original anchor
                        // day even if this occurrence was clamped.
                        anchorMonth = if (
                            recurrence == item.reminder.recurrenceKind
                        ) {
                            item.reminder.anchorMonth
                        } else {
                            0
                        },
                        anchorDay = if (
                            recurrence == item.reminder.recurrenceKind
                        ) {
                            item.reminder.anchorDay
                        } else {
                            0
                        }
                    )
                    val errors = ContactReminders.saveReminder(
                        context, primary.lookupKey, primary.name, updated,
                        previousOwnerKey = item.lookupKey
                    )
                    editing = null
                    if (errors.isEmpty()) {
                        changed(R.string.l19_reminder_updated)
                    } else {
                        status = context.getString(R.string.reminder_failed)
                    }
                }
            )
        }
    }
}

/** Details: when, linked contacts, actions (runnable), temporary note. */
@Composable
private fun ReminderDetailsDialog(
    item: ReminderItem,
    onDismiss: () -> Unit,
    onEdit: () -> Unit,
    onDone: () -> Unit,
    onDelete: () -> Unit,
    onSnooze: () -> Unit,
    onFollowUp: () -> Unit
) {
    val context = LocalContext.current
    // Birthday and anniversary (custom-date) reminders re-arm yearly
    // and are not completable: no Done, like each other.
    val isBirthday = item is ReminderItem.ContactItem &&
        (item.reminder.kind == ContactMeta.Reminder.KIND_BIRTHDAY ||
            item.reminder.kind == ContactMeta.Reminder.KIND_ANNIVERSARY)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(item.title) },
        text = {
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 520.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    Format.dayLabel(item.triggerAt) + " · " +
                        Format.time(item.triggerAt),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.size(12.dp))
                when (item) {
                    is ReminderItem.Call -> {
                        Text(
                            stringResource(R.string.ft6_contacts),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            Phones.format(item.entry.number),
                            style = MaterialTheme.typography.bodyLarge
                        )
                        if (item.entry.body.isNotBlank()) {
                            Spacer(Modifier.size(10.dp))
                            Text(
                                stringResource(R.string.ft6_notes),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                item.entry.body,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                    is ReminderItem.ContactItem -> {
                        Text(
                            stringResource(R.string.ft6_contacts),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        item.reminder.contacts.forEach { ref ->
                            Text(
                                listOf(
                                    ref.name,
                                    Phones.format(ref.number)
                                ).filter { it.isNotBlank() }
                                    .joinToString(" · "),
                                style = MaterialTheme.typography.bodyLarge
                            )
                        }
                        if (item.reminder.actions.isNotEmpty()) {
                            Spacer(Modifier.size(12.dp))
                            Text(
                                stringResource(R.string.ft6_actions),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            item.reminder.actions.forEach { action ->
                                TextButton(onClick = {
                                    runReminderAction(context, action)
                                }) {
                                    Text(
                                        stringResource(
                                            when (action.kind) {
                                                ReminderCore.ACTION_CALL ->
                                                    R.string.ft6_action_call
                                                ReminderCore.ACTION_MESSAGE ->
                                                    R.string.ft6_action_message
                                                else ->
                                                    R.string.ft6_action_open_contact
                                            },
                                            action.name
                                        )
                                    )
                                }
                            }
                        }
                        if (item.reminder.noteText.isNotBlank()) {
                            Spacer(Modifier.size(12.dp))
                            Text(
                                stringResource(R.string.ft6_notes),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                item.reminder.noteText,
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Text(
                                stringResource(R.string.ft6_note_temp_hint),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme
                                    .onSurfaceVariant
                            )
                        }
                    }
                }
                Spacer(Modifier.size(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (!isBirthday) {
                        TextButton(onClick = onDone) {
                            Text(stringResource(R.string.ft6_done))
                        }
                    }
                    TextButton(onClick = onFollowUp) {
                        Text(stringResource(R.string.ft6_remind_again))
                    }
                    TextButton(onClick = onSnooze) {
                        Text(stringResource(R.string.reminder_snooze))
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = onEdit) {
                        Text(stringResource(R.string.l19_edit_reminder))
                    }
                    TextButton(onClick = onDelete) {
                        Text(stringResource(R.string.delete))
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

/** Run one reminder action for real: dial, message, or open the contact. */
private fun runReminderAction(
    context: android.content.Context,
    action: ReminderCore.Action
) {
    try {
        when (action.kind) {
            ReminderCore.ACTION_CALL ->
                if (action.number.isNotBlank()) {
                    Dialer.place(context, action.number)
                }
            ReminderCore.ACTION_MESSAGE ->
                if (action.number.isNotBlank()) {
                    SmsCompose.open(context, action.number)
                }
            ReminderCore.ACTION_OPEN_CONTACT -> {
                val uri = Uri.withAppendedPath(
                    ContactsContract.Contacts.CONTENT_LOOKUP_URI,
                    Uri.encode(action.lookupKey)
                )
                context.startActivity(
                    Intent(Intent.ACTION_VIEW, uri)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
        }
    } catch (t: Throwable) {
    }
}
