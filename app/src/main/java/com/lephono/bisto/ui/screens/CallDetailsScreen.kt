package com.lephono.bisto.ui.screens

import android.app.SearchManager
import android.content.Intent
import android.media.MediaPlayer
import android.provider.CallLog
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import com.lephono.bisto.core.CallRow
import com.lephono.bisto.core.CallSim
import com.lephono.bisto.core.NumberKnowledge
import com.lephono.bisto.core.Phones
import com.lephono.bisto.data.CallExtras
import com.lephono.bisto.data.CallNotes
import com.lephono.bisto.data.CallReminders
import com.lephono.bisto.data.ContactsWriter
import com.lephono.bisto.data.PostCall
import com.lephono.bisto.data.RecentActivityLog
import com.lephono.bisto.platform.Share
import com.lephono.bisto.platform.SmsCompose
import com.lephono.bisto.ui.Avatar
import com.lephono.bisto.ui.CallSimBadge
import com.lephono.bisto.ui.rememberCallSimCandidates
import com.lephono.bisto.ui.BlockedLabel
import com.lephono.bisto.ui.ContactColours
import com.lephono.bisto.ui.Format
import com.lephono.bisto.ui.LinkifiedText
import com.lephono.bisto.ui.ReminderPickerDialog
import com.lephono.bisto.ui.PhotoAvatar
import com.lephono.bisto.ui.SectionCard
import com.lephono.bisto.ui.localizeDigits
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import com.lephono.bisto.ui.lephonoActionIcon

/**
 * One call in full: who it was (or what is known about an unknown number),
 * when it ran, on which SIM, the notes and bookmarks taken during it, and
 * the mic-side recording if one was kept for this number.
 */
@Composable
fun CallDetailsScreen(
    model: AppModel,
    call: CallRow,
    onBack: () -> Unit,
    onCall: (String) -> Unit
) {
    val context = LocalContext.current
    val calls = model.calls.collectAsState().value
    val contacts = model.contacts.collectAsState().value
    val blockedNow = model.blocked.collectAsState().value
    val arabic = model.settings.collectAsState().value.arabicDigits

    BackHandler { onBack() }

    val name = model.nameFor(call.number, call.name)
    val knownContact = name != null
    val contact = remember(contacts, call) {
        val tail = Phones.tail(call.normalized)
        contacts.firstOrNull { c ->
            c.numbers.any { it.normalized == call.normalized || Phones.tail(it.normalized) == tail }
        }
    }
    val history = remember(calls, call) {
        val tail = Phones.tail(call.normalized)
        calls.filter {
            it.normalized == call.normalized ||
                (tail.length >= 7 && Phones.tail(it.normalized) == tail)
        }
    }
    val missedCount = history.count { it.type == CallLog.Calls.MISSED_TYPE }
    val knowledge = remember(call, knownContact, history.size, missedCount) {
        NumberKnowledge.analyze(call.number, knownContact, history.size, missedCount)
    }
    val isBlocked = blockedNow.contains(call.normalized) || model.isBlocked(call.number)

    // Notes / bookmarks / recording for THIS call session (data/CallExtras),
    // matched by number + start time (5-minute tolerance covers call-log vs
    // Telecom clock differences) so another call to the same number never
    // lends its marks or recording to this one.
    var extrasTick by remember { mutableStateOf(0) }
    val marks = remember(call.number, call.date, extrasTick) {
        runCatching { CallExtras.marksForCall(context, call.number, call.date) }
            .getOrDefault(emptyList())
    }
    val timedNotes = remember(call.number, call.date, extrasTick) {
        runCatching { CallExtras.notesForCall(context, call.number, call.date) }
            .getOrDefault(emptyList())
    }
    val recordingPath = remember(call.number, call.date, extrasTick, marks) {
        (runCatching { CallExtras.recordingForCall(context, call.number, call.date) }
            .getOrNull()
            ?: marks.firstOrNull { it.recordingPath.isNotBlank() }?.recordingPath)
            ?.takeIf { it.isNotBlank() }
    }
    val callNote = remember(call.id, extrasTick) {
        runCatching { CallNotes.note(context, call.id) }.getOrNull()
    }
    val lastCall = remember(call.number) {
        runCatching { PostCall.lastCall(context) }.getOrNull()
    }
    // SIM from the call log itself (1.9.18): phone-account/subscription
    // recorded for THIS call, mapped to the SIM identity (live or
    // removed). Unresolved stays unavailable — never guessed.
    val simCandidates = rememberCallSimCandidates()
    val simResult = remember(call, simCandidates) {
        CallSim.resolve(call.simRef, simCandidates)
    }
    // Fallback only: the post-call summary label, and only when that
    // summary is this very call (same number, same session) — never
    // borrowed from a later call to the same number.
    val simLabel = lastCall
        ?.takeIf {
            (Phones.normalize(it.number) == call.normalized ||
                Phones.tail(Phones.normalize(it.number)) == Phones.tail(call.normalized)) &&
                CallExtras.sameSession(it.startedAt, call.date)
        }
        ?.simLabel?.takeIf { it.isNotBlank() }

    var noteDraft by remember(call.id) { mutableStateOf("") }
    var remindOpen by remember { mutableStateOf(false) }
    var saveOpen by remember { mutableStateOf(false) }
    var saveName by remember(call.id) { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }

    // ---- Recording player ---------------------------------------------------
    val player = remember(recordingPath) {
        val path = recordingPath ?: return@remember null
        runCatching {
            MediaPlayer().apply {
                setDataSource(path)
                prepare()
            }
        }.getOrNull()
    }
    var playing by remember(player) { mutableStateOf(false) }
    var positionMs by remember(player) { mutableStateOf(0) }
    val durationMs = remember(player) {
        runCatching { player?.duration ?: 0 }.getOrDefault(0).coerceAtLeast(0)
    }
    DisposableEffect(player) {
        onDispose {
            runCatching { player?.stop() }
            runCatching { player?.release() }
        }
    }
    LaunchedEffect(player, playing) {
        while (player != null && playing) {
            positionMs = runCatching { player.currentPosition }.getOrDefault(positionMs)
            if (durationMs > 0 && positionMs >= durationMs) playing = false
            delay(250)
        }
    }
    fun playFrom(offsetMs: Long) {
        val p = player ?: return
        runCatching {
            p.seekTo(offsetMs.coerceIn(0L, durationMs.toLong().coerceAtLeast(0L)).toInt())
            p.start()
            playing = true
            positionMs = offsetMs.toInt()
        }
    }
    fun togglePlay() {
        val p = player ?: return
        runCatching {
            if (p.isPlaying) {
                p.pause()
                playing = false
            } else {
                if (durationMs > 0 && p.currentPosition >= durationMs) p.seekTo(0)
                p.start()
                playing = true
            }
            positionMs = p.currentPosition
        }
    }

    val displayName = name ?: localizeDigits(Phones.format(call.number), arabic)
    val typeLabel = stringResource(
        when (call.type) {
            CallLog.Calls.MISSED_TYPE -> R.string.call_missed
            CallLog.Calls.INCOMING_TYPE -> R.string.call_incoming
            CallLog.Calls.OUTGOING_TYPE -> R.string.call_outgoing
            CallLog.Calls.REJECTED_TYPE -> R.string.call_rejected
            CallLog.Calls.BLOCKED_TYPE -> R.string.call_blocked
            CallLog.Calls.VOICEMAIL_TYPE -> R.string.call_voicemail
            else -> R.string.call_unknown
        }
    )

    Column(
        Modifier
            .fillMaxSize()
            .imePadding()
            .verticalScroll(rememberScrollState())
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(lephonoActionIcon("back"), contentDescription = stringResource(R.string.back))
            }
            Text(
                stringResource(R.string.call_details),
                style = MaterialTheme.typography.titleMedium
            )
        }

        // Header: avatar, name/number, type + when.
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            val colour = ContactColours[
                Math.floorMod(displayName.hashCode(), ContactColours.size)
            ]
            if (contact != null) {
                PhotoAvatar(
                    photoUri = contact.photoUri,
                    initials = contact.initials,
                    colour = colour,
                    size = 72
                )
            } else {
                Avatar(
                    initials = name?.trim()?.split(Regex("\\s+"))
                        ?.filter { it.isNotEmpty() }?.take(2)
                        ?.joinToString("") { it.take(1) }
                        ?.takeIf { it.isNotBlank() } ?: "#",
                    colour = colour,
                    size = 72
                )
            }
            Spacer(Modifier.size(10.dp))
            Text(
                displayName,
                style = MaterialTheme.typography.headlineSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (knownContact) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        localizeDigits(Phones.format(call.number), arabic),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (isBlocked) {
                        Spacer(Modifier.size(8.dp))
                        BlockedLabel()
                    }
                }
            } else if (isBlocked) {
                BlockedLabel()
            } else {
                Text(
                    stringResource(R.string.call_unknown),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.error
                )
            }
            Text(
                localizeDigits(
                    typeLabel + " · " + Format.dayLabel(call.date) + " " + Format.time(call.date),
                    arabic
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.size(6.dp))
            CallSimBadge(result = simResult)
        }

        // Actions: call / message / remind / block.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(onClick = { onCall(call.number) }, modifier = Modifier.weight(1f)) {
                Icon(lephonoActionIcon("call"), contentDescription = null)
                Spacer(Modifier.size(6.dp))
                Text(stringResource(R.string.recall))
            }
            OutlinedButton(
                onClick = { SmsCompose.open(context, call.number) },
                modifier = Modifier.weight(1f)
            ) {
                Icon(lephonoActionIcon("mail"), contentDescription = null)
                Spacer(Modifier.size(6.dp))
                Text(stringResource(R.string.message_action))
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(onClick = { remindOpen = true }, modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.remind_me), maxLines = 1)
            }
            OutlinedButton(
                onClick = {
                    if (isBlocked) model.unblock(call.number) else model.block(call.number)
                },
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    stringResource(
                        if (isBlocked) R.string.unblock_number else R.string.block_number
                    ),
                    maxLines = 1
                )
            }
        }

        // Unknown number: everything known locally about it, plus suggestions.
        if (!knownContact) {
            SectionCard {
                Text(
                    stringResource(R.string.unknown_knowledge),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.size(6.dp))
                DetailRow(
                    stringResource(R.string.country),
                    knowledge.country?.toString()?.takeIf { it.isNotBlank() }
                        ?: stringResource(R.string.call_unknown),
                    arabic
                )
                DetailRow(
                    stringResource(R.string.region),
                    knowledge.region?.toString()?.takeIf { it.isNotBlank() }
                        ?: stringResource(R.string.call_unknown),
                    arabic
                )
                DetailRow(
                    stringResource(R.string.carrier),
                    knowledge.carrier?.toString()?.takeIf { it.isNotBlank() }
                        ?: stringResource(R.string.call_unknown),
                    arabic
                )
                DetailRow(
                    stringResource(R.string.number_type),
                    stringResource(
                        when (knowledge.kind) {
                            NumberKnowledge.KIND_MOBILE -> R.string.type_mobile
                            NumberKnowledge.KIND_LANDLINE -> R.string.type_landline
                            NumberKnowledge.KIND_TOLLFREE -> R.string.type_tollfree
                            NumberKnowledge.KIND_PREMIUM -> R.string.type_premium
                            NumberKnowledge.KIND_SHORT -> R.string.type_short_code
                            NumberKnowledge.KIND_PRIVATE -> R.string.type_private
                            else -> R.string.type_unknown
                        }
                    ),
                    arabic
                )
                val riskPercent = riskPercent(knowledge.riskScore)
                DetailRow(
                    stringResource(R.string.spam_risk),
                    stringResource(
                        when {
                            riskPercent >= 66 -> R.string.risk_high
                            riskPercent >= 33 -> R.string.risk_medium
                            else -> R.string.risk_low
                        }
                    ) + " (" + riskPercent + "%)",
                    arabic
                )
                knowledge.riskReasons.forEach { reason ->
                    Text(
                        "• " + stringResource(
                            when (reason) {
                                NumberKnowledge.REASON_PRIVATE -> R.string.reason_private_number
                                NumberKnowledge.REASON_PREMIUM -> R.string.reason_premium_rate
                                NumberKnowledge.REASON_SHORT -> R.string.reason_short_code
                                NumberKnowledge.REASON_INVALID_LENGTH ->
                                    R.string.reason_invalid_length
                                NumberKnowledge.REASON_REPEATED -> R.string.reason_repeated_digits
                                NumberKnowledge.REASON_SEQUENTIAL ->
                                    R.string.reason_sequential_digits
                                NumberKnowledge.REASON_MANY_MISSED -> R.string.reason_many_missed
                                NumberKnowledge.REASON_FREQUENT_UNKNOWN ->
                                    R.string.reason_frequent_unknown
                                NumberKnowledge.REASON_UNKNOWN_INTERNATIONAL ->
                                    R.string.reason_unknown_international
                                else -> R.string.call_unknown
                            }
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 12.dp, top = 2.dp)
                    )
                }
                DetailRow(
                    stringResource(R.string.first_seen),
                    history.minOfOrNull { it.date }?.let { dateTime(it) }
                        ?: dateTime(call.date),
                    arabic
                )
                DetailRow(
                    stringResource(R.string.times_called),
                    history.size.toString(),
                    arabic
                )
                Spacer(Modifier.size(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { model.block(call.number) }) {
                        Text(stringResource(R.string.suggest_block))
                    }
                    OutlinedButton(onClick = { saveOpen = true }) {
                        Text(stringResource(R.string.suggest_save))
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = {
                        Share.copy(context, call.number)
                        message = context.getString(R.string.copied)
                    }) { Text(stringResource(R.string.copy)) }
                    TextButton(onClick = {
                        try {
                            context.startActivity(
                                Intent(Intent.ACTION_WEB_SEARCH).apply {
                                    putExtra(SearchManager.QUERY, call.number)
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                }
                            )
                        } catch (t: Throwable) {
                        }
                    }) { Text(stringResource(R.string.s18_icon_search)) }
                }
            }
        }

        // Details grid.
        SectionCard {
            Text(
                stringResource(R.string.details),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.size(6.dp))
            DetailRow(stringResource(R.string.started), dateTime(call.date), arabic)
            DetailRow(
                stringResource(R.string.ended),
                dateTime(call.date + call.duration.coerceAtLeast(0) * 1000L),
                arabic
            )
            DetailRow(
                stringResource(R.string.duration),
                if (call.duration > 0) Format.duration(call.duration) else "0s",
                arabic
            )
            DetailRow(stringResource(R.string.call_type), typeLabel, arabic)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    stringResource(R.string.sim_used),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                CallSimBadge(result = simResult)
                Spacer(Modifier.size(8.dp))
                Text(
                    text = localizeDigits(
                        when {
                            simResult != null && !simResult.current ->
                                simResult.label + " · " +
                                    stringResource(R.string.sim_not_inserted)
                            simResult != null -> simResult.label
                            simLabel != null -> simLabel
                            else -> stringResource(R.string.sim_unavailable)
                        },
                        arabic
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
            }
            DetailRow(
                stringResource(R.string.carrier),
                knowledge.carrier.takeIf { it.isNotBlank() }
                    ?: stringResource(R.string.call_unknown),
                arabic
            )
            if (knownContact) {
                DetailRow(
                    stringResource(R.string.first_seen),
                    history.minOfOrNull { it.date }?.let { dateTime(it) }
                        ?: dateTime(call.date),
                    arabic
                )
                DetailRow(
                    stringResource(R.string.times_called),
                    history.size.toString(),
                    arabic
                )
            }
        }

        // Recording player (mic-side recording kept for this number, if any).
        SectionCard {
            Text(
                stringResource(R.string.recording_found),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.size(6.dp))
            if (recordingPath == null || player == null) {
                Text(
                    stringResource(R.string.no_recording),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                Text(
                    java.io.File(recordingPath).name,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (durationMs > 0) {
                    Slider(
                        value = positionMs.coerceIn(0, durationMs).toFloat(),
                        onValueChange = { v ->
                            positionMs = v.toInt()
                            runCatching { player.seekTo(v.toInt()) }
                        },
                        valueRange = 0f..durationMs.toFloat(),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Button(onClick = { togglePlay() }) {
                        Text(
                            stringResource(
                                if (playing) R.string.pause else R.string.play
                            )
                        )
                    }
                    Spacer(Modifier.size(12.dp))
                    Text(
                        localizeDigits(
                            offsetLabel(positionMs.toLong()) + " / " +
                                offsetLabel(durationMs.toLong()),
                            arabic
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Bookmarks taken during the call; tap plays the recording from there.
        if (marks.isNotEmpty()) {
            SectionCard {
                Text(
                    stringResource(R.string.bookmarks),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.size(4.dp))
                marks.sortedBy { it.offsetSec }.forEach { mark ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                localizeDigits(offsetLabel(mark.offsetSec * 1000L), arabic),
                                style = MaterialTheme.typography.bodyMedium
                            )
                            if (mark.label.isNotBlank()) {
                                Text(
                                    mark.label,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        // Seek inside the recording file, not the call:
                        // recording may have started after connect. Legacy
                        // marks (no recording offset, path stamped live)
                        // fall back to the call offset.
                        val seekSec = when {
                            mark.recordingOffsetSec >= 0L -> mark.recordingOffsetSec
                            mark.recordingPath.isNotBlank() &&
                                mark.recordingPath == recordingPath -> mark.offsetSec
                            else -> -1L
                        }
                        TextButton(
                            onClick = { playFrom(seekSec * 1000L) },
                            enabled = player != null && seekSec >= 0L
                        ) { Text(stringResource(R.string.play_from_mark)) }
                        TextButton(onClick = {
                            runCatching { CallExtras.deleteMark(context, mark.id) }
                            extrasTick++
                        }) { Text(stringResource(R.string.delete_mark)) }
                    }
                }
            }
        }

        // Notes: the per-call note plus timed notes for this number.
        SectionCard {
            Text(
                stringResource(R.string.notes_at_time),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.size(4.dp))
            if (!callNote.isNullOrBlank()) {
                Text(callNote, style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.size(4.dp))
            }
            timedNotes.sortedBy { it.offsetSec }.forEach { note ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        LinkifiedText(note.text, style = MaterialTheme.typography.bodyMedium)
                        if (note.offsetSec > 0) {
                            Text(
                                localizeDigits(offsetLabel(note.offsetSec * 1000L), arabic),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    val noteSeekSec = if (note.recordingOffsetSec >= 0L) {
                        note.recordingOffsetSec
                    } else {
                        note.offsetSec
                    }
                    if (player != null && noteSeekSec > 0) {
                        TextButton(onClick = { playFrom(noteSeekSec * 1000L) }) {
                            Text(stringResource(R.string.play_from_mark))
                        }
                    }
                    TextButton(onClick = {
                        runCatching { CallExtras.deleteNote(context, note.id) }
                        extrasTick++
                    }) { Text(stringResource(R.string.delete_note)) }
                }
            }
            Spacer(Modifier.size(6.dp))
            OutlinedTextField(
                value = noteDraft,
                onValueChange = { noteDraft = it },
                modifier = Modifier.fillMaxWidth(),
                minLines = 2,
                label = { Text(stringResource(R.string.write_note)) }
            )
            Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = {
                        val text = noteDraft.trim()
                        if (text.isNotEmpty()) {
                            runCatching {
                                CallExtras.addNote(
                                    context, call.number,
                                    callStart = call.date, offsetSec = 0L, text = text
                                )
                            }
                            noteDraft = ""
                            extrasTick++
                        }
                    },
                    enabled = noteDraft.isNotBlank()
                ) { Text(stringResource(R.string.save_note)) }
            }
        }
        Spacer(Modifier.size(20.dp))
    }

    if (remindOpen) {
        val who = name ?: Phones.format(call.number)
        ReminderPickerDialog(
            title = stringResource(R.string.remind_me),
            subtitle = who,
            quickMinutes = listOf(15, 30, 60),
            onDismiss = { remindOpen = false },
            onConfirm = { _, triggerAt ->
                val body = who + " · " + Phones.format(call.number)
                val code = ("remind" + call.id + triggerAt).hashCode()
                val ok = CallReminders.schedule(
                    context, call.number,
                    context.getString(R.string.remind_me),
                    body,
                    triggerAt,
                    code
                )
                if (ok) {
                    RecentActivityLog.recordReminder(
                        context, call.number, who, triggerAt,
                        requestCode = code, body = body
                    )
                }
                message = context.getString(
                    if (ok) R.string.reminder_set else R.string.reminder_failed
                )
                remindOpen = false
            }
        )
    }

    if (saveOpen) {
        AlertDialog(
            onDismissRequest = { saveOpen = false },
            title = { Text(stringResource(R.string.save_contact)) },
            text = {
                Column {
                    Text(
                        Phones.format(call.number),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Spacer(Modifier.size(8.dp))
                    OutlinedTextField(
                        value = saveName,
                        onValueChange = { saveName = it },
                        label = { Text(stringResource(R.string.contact_name_hint)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = saveName.isNotBlank(),
                    onClick = {
                        val ok = ContactsWriter.add(
                            context, saveName.trim(), call.number
                        )
                        saveOpen = false
                        message = context.getString(
                            if (ok) R.string.saved else R.string.save_failed
                        )
                        if (ok) model.refreshContacts()
                    }
                ) { Text(stringResource(R.string.save_contact)) }
            },
            dismissButton = {
                TextButton(onClick = { saveOpen = false }) {
                    Text(stringResource(R.string.cancel))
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

@Composable
private fun DetailRow(label: String, value: String, arabic: Boolean) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        Text(
            localizeDigits(value, arabic),
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/** riskScore may arrive as 0..100 or 0..1; show a plain percent either way. */
private fun riskPercent(score: Number): Int {
    val v = score.toDouble()
    val percent = if (v in 0.0..1.0 && v != 0.0 && v != 1.0) v * 100 else v
    return percent.toInt().coerceIn(0, 100)
}

private fun offsetLabel(offsetMs: Long): String {
    val totalSec = (offsetMs.coerceAtLeast(0) / 1000).toInt()
    val m = totalSec / 60
    val s = totalSec % 60
    return if (m > 0) m.toString() + ":" + s.toString().padStart(2, '0') else s.toString() + "s"
}

private fun dateTime(ts: Long): String =
    SimpleDateFormat("d MMM yyyy HH:mm", Locale.getDefault()).format(Date(ts))
