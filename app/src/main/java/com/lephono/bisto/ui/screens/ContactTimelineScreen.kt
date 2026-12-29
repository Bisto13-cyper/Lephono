package com.lephono.bisto.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lephono.bisto.AppModel
import com.lephono.bisto.R
import com.lephono.bisto.core.CallRow
import com.lephono.bisto.core.Contact
import com.lephono.bisto.core.ContactTimeline
import com.lephono.bisto.core.Phones
import com.lephono.bisto.data.ContactTimelineData
import com.lephono.bisto.ui.Format
import com.lephono.bisto.ui.SectionCard
import com.lephono.bisto.ui.lephonoActionIcon
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Item 3 (1.9.26): one contact's Timeline, opened only from inside
 * that contact's profile (never a global tab). Calls, messages,
 * recorded edits, associated notes and associated reminders in one
 * newest-first stream, filterable per type, each type with its own
 * icon. Tapping a row opens its destination: the conversation (at
 * that message), the note, the reminder details, or the call
 * details. A source without permission is explained in place and
 * the rest stays usable; nothing shown is fabricated — edit history
 * in particular only exists from when recording started.
 */
@Composable
fun ContactTimelineScreen(
    model: AppModel,
    contact: Contact,
    onBack: () -> Unit,
    onCall: (String) -> Unit,
    onOpenThread: (Long, String, String, Long) -> Unit,
    onOpenNote: (String) -> Unit,
    /** Edit an owned custom reminder; false when not editable here. */
    onEditReminder: (Long) -> Boolean
) {
    val context = LocalContext.current
    var result by remember(contact.lookupKey) {
        mutableStateOf<ContactTimelineData.Result?>(null)
    }
    var filter by remember(contact.lookupKey) {
        mutableStateOf(ContactTimeline.Filter.ALL)
    }
    var openCall by remember { mutableStateOf<CallRow?>(null) }
    var reminderDetail by remember {
        mutableStateOf<ContactTimeline.Event?>(null)
    }

    LaunchedEffect(contact.lookupKey) {
        result = withContext(Dispatchers.IO) {
            ContactTimelineData.load(context, contact)
        }
    }
    BackHandler { onBack() }

    val call = openCall
    if (call != null) {
        CallDetailsScreen(
            model = model,
            call = call,
            onBack = { openCall = null },
            onCall = onCall
        )
        return
    }

    val loaded = result
    val events = loaded?.events ?: emptyList()
    val shown = ContactTimeline.applyFilter(events, filter)
    val counts = ContactTimeline.counts(events)

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    lephonoActionIcon("back"),
                    contentDescription = stringResource(R.string.back)
                )
            }
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.timeline),
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    contact.name,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            for (candidate in ContactTimeline.Filter.entries) {
                FilterChip(
                    selected = filter == candidate,
                    onClick = { filter = candidate },
                    label = {
                        Text(
                            timelineFilterLabel(candidate) +
                                " (${counts[candidate] ?: 0})"
                        )
                    }
                )
            }
        }

        if (loaded != null) {
            if (ContactTimeline.Kind.CALL in loaded.unavailable) {
                TimelineNotice(
                    stringResource(R.string.timeline_calls_unavailable)
                )
            }
            if (ContactTimeline.Kind.MESSAGE in loaded.unavailable) {
                TimelineNotice(
                    stringResource(R.string.timeline_messages_unavailable)
                )
            }
            if (!loaded.hasEditHistory &&
                (filter == ContactTimeline.Filter.ALL ||
                    filter == ContactTimeline.Filter.EDITS)
            ) {
                TimelineNotice(
                    stringResource(R.string.timeline_edits_start_now)
                )
            }
        }

        when {
            loaded == null -> TimelineNotice(
                stringResource(R.string.timeline_loading)
            )
            shown.isEmpty() -> TimelineNotice(
                stringResource(
                    if (filter == ContactTimeline.Filter.ALL) {
                        R.string.timeline_empty
                    } else {
                        R.string.timeline_empty_filter
                    }
                )
            )
            else -> SectionCard {
                shown.forEachIndexed { index, event ->
                    if (index > 0) Spacer(Modifier.size(4.dp))
                    TimelineRow(
                        event = event,
                        onClick = {
                            when (event.kind) {
                                ContactTimeline.Kind.CALL -> {
                                    openCall = CallRow(
                                        id = event.targetId.toLongOrNull()
                                            ?: -1L,
                                        number = event.address,
                                        name = contact.name,
                                        date = event.atMillis,
                                        duration = event.durationSec,
                                        type = when (event.detail) {
                                            "incoming" -> android.provider
                                                .CallLog.Calls.INCOMING_TYPE
                                            "outgoing" -> android.provider
                                                .CallLog.Calls.OUTGOING_TYPE
                                            "missed" -> android.provider
                                                .CallLog.Calls.MISSED_TYPE
                                            "rejected" -> android.provider
                                                .CallLog.Calls.REJECTED_TYPE
                                            "blocked" -> android.provider
                                                .CallLog.Calls.BLOCKED_TYPE
                                            "voicemail" -> android.provider
                                                .CallLog.Calls.VOICEMAIL_TYPE
                                            else -> android.provider
                                                .CallLog.Calls.INCOMING_TYPE
                                        },
                                        isNew = false,
                                        normalized = Phones.normalize(
                                            event.address
                                        )
                                    )
                                }
                                ContactTimeline.Kind.MESSAGE -> {
                                    onOpenThread(
                                        event.targetId.toLongOrNull() ?: -1L,
                                        contact.name,
                                        event.address,
                                        event.messageId
                                    )
                                }
                                ContactTimeline.Kind.NOTE -> {
                                    if (event.targetId.isNotBlank()) {
                                        onOpenNote(event.targetId)
                                    }
                                }
                                ContactTimeline.Kind.REMINDER -> {
                                    reminderDetail = event
                                }
                                ContactTimeline.Kind.EDIT -> {
                                    // The row itself shows old → new.
                                }
                            }
                        }
                    )
                }
            }
        }
        Spacer(Modifier.size(24.dp))
    }

    reminderDetail?.let { event ->
        val editable = event.targetId == contact.lookupKey &&
            event.detail != "birthday"
        AlertDialog(
            onDismissRequest = { reminderDetail = null },
            title = {
                Text(event.title.ifBlank { contact.name })
            },
            text = {
                Column {
                    Text(
                        stringResource(
                            when (event.detail) {
                                "upcoming" ->
                                    R.string.timeline_reminder_upcoming
                                "birthday" ->
                                    R.string.timeline_reminder_birthday
                                else -> R.string.timeline_reminder_past
                            }
                        ),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    if (event.atMillis > 0) {
                        Text(
                            Format.dayLabel(event.atMillis) + " · " +
                                Format.time(event.atMillis),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme
                                .onSurfaceVariant
                        )
                    }
                    if (event.body.isNotBlank()) {
                        Spacer(Modifier.size(6.dp))
                        Text(
                            event.body,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            },
            confirmButton = {
                if (editable) {
                    TextButton(onClick = {
                        reminderDetail = null
                        if (onEditReminder(event.messageId)) onBack()
                    }) {
                        Text(stringResource(R.string.l19_edit_reminder))
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { reminderDetail = null }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }
}

@Composable
private fun TimelineNotice(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)
    )
}

@Composable
private fun timelineFilterLabel(filter: ContactTimeline.Filter): String =
    stringResource(
        when (filter) {
            ContactTimeline.Filter.ALL -> R.string.filter_all
            ContactTimeline.Filter.CALLS -> R.string.timeline_filter_calls
            ContactTimeline.Filter.MESSAGES ->
                R.string.timeline_filter_messages
            ContactTimeline.Filter.EDITS -> R.string.timeline_filter_edits
            ContactTimeline.Filter.NOTES -> R.string.timeline_filter_notes
            ContactTimeline.Filter.REMINDERS ->
                R.string.timeline_filter_reminders
        }
    )

/** Distinct icon per event type. */
private fun timelineIcon(kind: ContactTimeline.Kind): String = when (kind) {
    ContactTimeline.Kind.CALL -> "call"
    ContactTimeline.Kind.MESSAGE -> "chat"
    ContactTimeline.Kind.EDIT -> "edit"
    ContactTimeline.Kind.NOTE -> "note"
    ContactTimeline.Kind.REMINDER -> "clock"
}

@Composable
private fun TimelineRow(
    event: ContactTimeline.Event,
    onClick: () -> Unit
) {
    val clickable = event.kind != ContactTimeline.Kind.EDIT &&
        !(event.kind == ContactTimeline.Kind.NOTE &&
            event.targetId.isBlank())
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (clickable) Modifier.clickable(onClick = onClick)
            else Modifier)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.Top
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                lephonoActionIcon(timelineIcon(event.kind)),
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = MaterialTheme.colorScheme.primary
            )
        }
        Spacer(Modifier.size(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    timelineEventTitle(event),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f)
                )
                if (event.atMillis > 0) {
                    Text(
                        Format.dayLabel(event.atMillis) + " · " +
                            Format.time(event.atMillis),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            val body = timelineEventBody(event)
            if (body.isNotBlank()) {
                Text(
                    body,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (event.kind == ContactTimeline.Kind.CALL &&
                event.durationSec > 0
            ) {
                Text(
                    stringResource(
                        R.string.timeline_duration,
                        Format.duration(event.durationSec)
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun timelineEventTitle(event: ContactTimeline.Event): String =
    when (event.kind) {
        ContactTimeline.Kind.CALL -> stringResource(
            when (event.detail) {
                "incoming" -> R.string.c18_call_incoming
                "outgoing" -> R.string.c18_call_outgoing
                "missed" -> R.string.c18_call_missed
                "rejected" -> R.string.c18_call_rejected
                "blocked" -> R.string.blocked_call
                "voicemail" -> R.string.call_voicemail
                else -> R.string.c18_call_generic
            }
        )
        ContactTimeline.Kind.MESSAGE -> stringResource(
            if (event.detail == "sms_out") R.string.c18_sms_out
            else R.string.c18_sms_in
        )
        ContactTimeline.Kind.EDIT -> if (
            event.detail == ContactTimeline.FIELD_CREATED
        ) {
            stringResource(R.string.timeline_edit_created)
        } else {
            stringResource(
                R.string.timeline_edit_field,
                editFieldLabel(event.detail)
            )
        }
        ContactTimeline.Kind.NOTE -> event.title.ifBlank {
            stringResource(R.string.c18_note)
        }
        ContactTimeline.Kind.REMINDER -> event.title
    }

@Composable
private fun timelineEventBody(event: ContactTimeline.Event): String =
    when (event.kind) {
        ContactTimeline.Kind.CALL -> listOf(event.title, event.body)
            .filter { it.isNotBlank() }.joinToString("\n")
        ContactTimeline.Kind.EDIT -> when {
            event.detail == ContactTimeline.FIELD_CREATED -> event.body
            event.title.isNotBlank() && event.body.isNotBlank() ->
                stringResource(
                    R.string.timeline_edit_from_to, event.title, event.body
                )
            event.title.isNotBlank() -> stringResource(
                R.string.timeline_edit_cleared, event.title
            )
            event.body.isNotBlank() -> stringResource(
                R.string.timeline_edit_set, event.body
            )
            else -> ""
        }
        ContactTimeline.Kind.REMINDER -> listOf(
            stringResource(
                when (event.detail) {
                    "upcoming" -> R.string.timeline_reminder_upcoming
                    "birthday" -> R.string.timeline_reminder_birthday
                    else -> R.string.timeline_reminder_past
                }
            ),
            event.body
        ).filter { it.isNotBlank() }.joinToString("\n")
        else -> event.body
    }

@Composable
private fun editFieldLabel(field: String): String = stringResource(
    when (field) {
        "name" -> R.string.edit_field_name
        "phones" -> R.string.edit_field_phones
        "emails" -> R.string.edit_field_emails
        "birthday" -> R.string.edit_field_birthday
        "websites" -> R.string.edit_field_websites
        "job" -> R.string.edit_field_job
        "address" -> R.string.edit_field_address
        "note" -> R.string.edit_field_note
        "photo" -> R.string.edit_field_photo
        "groups" -> R.string.edit_field_groups
        "tags" -> R.string.edit_field_tags
        "relations" -> R.string.edit_field_relations
        "customFields" -> R.string.edit_field_custom_fields
        "hidden" -> R.string.edit_field_hidden
        "ringtone" -> R.string.edit_field_ringtone
        "colour" -> R.string.edit_field_colour
        "ringMode" -> R.string.edit_field_ring_mode
        "line" -> R.string.edit_field_line
        "callBackground" -> R.string.edit_field_call_background
        else -> R.string.timeline_filter_edits
    }
)
