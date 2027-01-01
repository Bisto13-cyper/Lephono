package com.lephono.bisto.ui.screens

import android.content.Context
import android.provider.ContactsContract
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lephono.bisto.AppModel
import com.lephono.bisto.R
import com.lephono.bisto.core.Contact
import com.lephono.bisto.core.Phones
import com.lephono.bisto.core.UpcomingEvents
import com.lephono.bisto.data.ContactMeta
import com.lephono.bisto.data.RecentActivityLog
import com.lephono.bisto.ui.ContactColours
import com.lephono.bisto.ui.Format
import com.lephono.bisto.ui.PhotoAvatar
import com.lephono.bisto.ui.RemindersListDialog
import com.lephono.bisto.ui.localizeDigits
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Recent > Events (1.9.23 item 1, windowed in 1.9.24 item 1):
 * birthdays and reminders due today or within the next 7 days — plus
 * overdue active reminders, which stay until dealt with — as
 * chronological cards. Birthdays come from the contacts provider Event
 * rows with the Lephono-local override (ContactMeta.localBirthday) taking
 * precedence exactly as the contact screen resolves it; reminders come
 * from the existing ContactMeta and RecentActivityLog stores. Nothing is
 * copied into a new store. Hidden contacts stay hidden here too.
 *
 * Tapping a birthday opens the contact; tapping a reminder opens its
 * details, from where the contact (when known) or the reminders manager
 * can be opened.
 */
@Composable
fun RecentEventsTab(
    model: AppModel,
    arabic: Boolean,
    onOpenContact: (Long) -> Unit,
    header: @Composable () -> Unit
) {
    val context = LocalContext.current
    val contacts = model.contacts.collectAsState().value
    var tick by remember { mutableStateOf(0) }
    var events by remember {
        mutableStateOf<List<UpcomingEvents.Event>?>(null)
    }
    var detail by remember { mutableStateOf<UpcomingEvents.Event?>(null) }
    var showManage by remember { mutableStateOf(false) }

    LaunchedEffect(contacts, tick) {
        events = withContext(Dispatchers.IO) {
            loadUpcomingEvents(context, contacts)
        }
    }

    LazyColumn(Modifier.fillMaxSize().imePadding()) {
        item { header() }
        item {
            Text(
                stringResource(R.string.ft1_events_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)
            )
        }
        val loaded = events
        when {
            loaded == null -> item {
                Text(
                    stringResource(R.string.ft1_events_loading),
                    modifier = Modifier.padding(24.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            loaded.isEmpty() -> item {
                Text(
                    stringResource(R.string.ft1_events_empty),
                    modifier = Modifier.padding(24.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            else -> items(loaded, key = { it.id }) { event ->
                EventCard(
                    event = event,
                    arabic = arabic,
                    onClick = {
                        when {
                            event.kind == UpcomingEvents.Kind.BIRTHDAY ||
                                event.kind ==
                                UpcomingEvents.Kind.CUSTOM_DATE ->
                                event.contactId?.let(onOpenContact)
                            else -> detail = event
                        }
                    }
                )
            }
        }
    }

    detail?.let { event ->
        AlertDialog(
            onDismissRequest = { detail = null },
            title = { Text(stringResource(R.string.ft1_reminder_details)) },
            text = {
                Column {
                    Text(event.title, style = MaterialTheme.typography.titleMedium)
                    if (event.subtitle.isNotBlank() && event.subtitle != event.title) {
                        Text(
                            localizeDigits(event.subtitle, arabic),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.size(6.dp))
                    Text(
                        eventDateLine(event, arabic),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        reasonLabel(event.kind),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            },
            confirmButton = {
                Row {
                    event.contactId?.let { contactId ->
                        TextButton(onClick = {
                            detail = null
                            onOpenContact(contactId)
                        }) {
                            Text(stringResource(R.string.ft1_open_contact))
                        }
                    }
                    TextButton(onClick = {
                        detail = null
                        showManage = true
                    }) {
                        Text(stringResource(R.string.ft1_manage_reminders))
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { detail = null }) {
                    Text(stringResource(R.string.close))
                }
            }
        )
    }

    if (showManage) {
        RemindersListDialog(
            nameForLookup = { key ->
                contacts.firstOrNull { it.lookupKey == key }?.name
            },
            onChanged = { tick++ },
            onDismiss = { showManage = false }
        )
    }
}

@Composable
private fun EventCard(
    event: UpcomingEvents.Event,
    arabic: Boolean,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 5.dp)
            .clickable { onClick() },
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        )
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PhotoAvatar(
                photoUri = event.photoUri,
                initials = event.initials,
                colour = ContactColours[
                    Math.floorMod(event.title.hashCode(), ContactColours.size)
                ],
                size = 48
            )
            Spacer(Modifier.size(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    event.title,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (event.subtitle.isNotBlank() && event.subtitle != event.title) {
                    Text(
                        localizeDigits(event.subtitle, arabic),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    eventDateLine(event, arabic),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.size(8.dp))
            Box(
                modifier = Modifier
                    .background(
                        MaterialTheme.colorScheme.primaryContainer,
                        RoundedCornerShape(8.dp)
                    )
                    .padding(horizontal = 8.dp, vertical = 3.dp)
            ) {
                Text(
                    reasonLabel(event.kind),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}

@Composable
private fun reasonLabel(kind: UpcomingEvents.Kind): String =
    stringResource(
        when (kind) {
            UpcomingEvents.Kind.BIRTHDAY -> R.string.birthday
            UpcomingEvents.Kind.REMINDER -> R.string.ft1_reason_reminder
            UpcomingEvents.Kind.CALL_REMINDER ->
                R.string.ft1_reason_call_reminder
            UpcomingEvents.Kind.CUSTOM_DATE ->
                R.string.i28d_custom_dates
        }
    )

/** "Today · Monday 29 December 2026 · Turns 37" / reminder with its time. */
@Composable
private fun eventDateLine(
    event: UpcomingEvents.Event,
    arabic: Boolean
): String {
    val relative = when {
        event.daysUntil < 0 -> stringResource(R.string.ft1_overdue)
        event.daysUntil == 0L -> stringResource(R.string.ft1_today)
        event.daysUntil == 1L -> stringResource(R.string.ft1_tomorrow)
        else -> stringResource(
            R.string.ft1_in_days, event.daysUntil.toInt()
        )
    }
    val dateText = event.date.format(
        DateTimeFormatter.ofPattern("EEEE d MMMM yyyy", Locale.getDefault())
    )
    val parts = ArrayList<String>()
    parts.add(relative)
    parts.add(dateText)
    event.triggerAt?.let { parts.add(Format.time(it)) }
    if (event.kind == UpcomingEvents.Kind.BIRTHDAY) {
        event.turningAge?.let {
            parts.add(stringResource(R.string.ft1_turning_age, it))
        }
    }
    return localizeDigits(parts.joinToString(" · "), arabic)
}

/**
 * Read every source store once (call on IO) and merge purely. Provider
 * birthdays are one bulk query, not one ContactExtras.load per contact.
 */
private fun loadUpcomingEvents(
    context: Context,
    contacts: List<Contact>
): List<UpcomingEvents.Event> {
    val metaByKey = ContactMeta.all(context)
    val hiddenUnlocked = ContactMeta.hiddenUnlocked(context)
    val visible = contacts.filter { contact ->
        hiddenUnlocked || metaByKey[contact.lookupKey]?.hidden != true
    }
    val byKey = visible.associateBy { it.lookupKey }
    val providerBirthdays = providerBirthdays(context)

    val birthdayInputs = visible.mapNotNull { contact ->
        // Same precedence as ContactDetailScreen: a local value (even a
        // blank "cleared" one) overrides the provider row.
        val stored = metaByKey[contact.lookupKey]?.localBirthday
            ?: providerBirthdays[contact.id]
        if (stored.isNullOrBlank()) {
            null
        } else {
            UpcomingEvents.BirthdayInput(
                contactId = contact.id,
                lookupKey = contact.lookupKey,
                name = contact.name,
                photoUri = contact.photoUri,
                initials = contact.initials,
                birthday = stored
            )
        }
    }

    val reminderInputs = ArrayList<UpcomingEvents.ReminderInput>()
    for ((lookupKey, meta) in metaByKey) {
        if (!hiddenUnlocked && meta.hidden) continue
        val contact = byKey[lookupKey]
        // A reminder whose contact was deleted still matters; a hidden
        // contact's reminder does not leak (handled above). When the
        // contact list has simply not loaded yet, contact is null and
        // the stored name snapshot carries the card.
        for (reminder in meta.reminders) {
            reminderInputs.add(
                UpcomingEvents.ReminderInput(
                    id = "contact-" + lookupKey + "-" + reminder.id,
                    kind = UpcomingEvents.Kind.REMINDER,
                    title = reminder.title.ifBlank {
                        contact?.name ?: meta.contactName
                    },
                    subtitle = contact?.name ?: meta.contactName,
                    triggerAt = reminder.triggerAt,
                    contactId = contact?.id,
                    lookupKey = lookupKey,
                    photoUri = contact?.photoUri,
                    initials = contact?.initials ?: "#",
                    isBirthdayReminder =
                        reminder.kind == ContactMeta.Reminder.KIND_BIRTHDAY,
                    annualKey = when (reminder.kind) {
                        ContactMeta.Reminder.KIND_BIRTHDAY ->
                            "birthday:" + lookupKey
                        ContactMeta.Reminder.KIND_ANNIVERSARY ->
                            "date:" + lookupKey + ":" + (-reminder.id)
                        else -> ""
                    }
                )
            )
        }
    }
    for (entry in RecentActivityLog.reminders(context)) {
        val tail = Phones.tail(Phones.normalize(entry.number))
        val contact = if (tail.length >= 7) {
            visible.firstOrNull { candidate ->
                candidate.numbers.any { phone ->
                    Phones.tail(Phones.normalize(phone.number)) == tail
                }
            }
        } else {
            null
        }
        reminderInputs.add(
            UpcomingEvents.ReminderInput(
                id = "call-" + entry.id,
                kind = UpcomingEvents.Kind.CALL_REMINDER,
                title = entry.title.ifBlank {
                    contact?.name ?: Phones.format(entry.number)
                },
                subtitle = Phones.format(entry.number),
                triggerAt = entry.triggerAt,
                contactId = contact?.id,
                lookupKey = contact?.lookupKey ?: "",
                number = entry.number,
                photoUri = contact?.photoUri,
                initials = contact?.initials ?: "#"
            )
        )
    }

    val customDateInputs = ArrayList<UpcomingEvents.CustomDateInput>()
    for (contact in visible) {
        val meta = metaByKey[contact.lookupKey] ?: continue
        for (field in meta.customDates) {
            customDateInputs.add(
                UpcomingEvents.CustomDateInput(
                    contactId = contact.id,
                    lookupKey = contact.lookupKey,
                    name = contact.name,
                    photoUri = contact.photoUri,
                    initials = contact.initials,
                    fieldId = field.id,
                    label = field.label,
                    date = field.date
                )
            )
        }
    }

    return UpcomingEvents.build(
        today = LocalDate.now(),
        zone = ZoneId.systemDefault(),
        birthdays = birthdayInputs,
        reminders = reminderInputs,
        customDates = customDateInputs
    )
}

/** Contact id -> stored birthday, one provider query for everyone. */
private fun providerBirthdays(context: Context): Map<Long, String> {
    val out = HashMap<Long, String>()
    try {
        context.contentResolver.query(
            ContactsContract.Data.CONTENT_URI,
            arrayOf(
                ContactsContract.Data.CONTACT_ID,
                ContactsContract.CommonDataKinds.Event.START_DATE
            ),
            ContactsContract.Data.MIMETYPE + " = ? AND " +
                ContactsContract.CommonDataKinds.Event.TYPE + " = ?",
            arrayOf(
                ContactsContract.CommonDataKinds.Event.CONTENT_ITEM_TYPE,
                ContactsContract.CommonDataKinds.Event.TYPE_BIRTHDAY
                    .toString()
            ),
            null
        )?.use { cursor ->
            while (cursor.moveToNext()) {
                val value = cursor.getString(1)
                if (!value.isNullOrBlank()) {
                    out[cursor.getLong(0)] = value
                }
            }
        }
    } catch (t: Throwable) {
        // No contacts permission / provider refusal: local birthdays and
        // reminders still list; nothing is invented.
    }
    return out
}
