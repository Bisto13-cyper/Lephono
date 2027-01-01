package com.lephono.bisto.ui

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.MediaPlayer
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.lephono.bisto.AppModel
import com.lephono.bisto.R
import com.lephono.bisto.data.BlocklistRepo
import com.lephono.bisto.data.CallExtras
import com.lephono.bisto.data.CallReminders
import com.lephono.bisto.data.Db
import com.lephono.bisto.data.PostCall
import com.lephono.bisto.data.RecentActivityLog
import com.lephono.bisto.platform.Dialer
import java.io.File
import java.util.Calendar
import kotlinx.coroutines.delay

/**
 * 1.9 post-call bar: a bottom sheet over the main UI after a call ends
 * (state owned by [PostCall], filled by the in-call service). Recall on the
 * same SIM, block, timed notes/callmarks, the mic recording, remind-me, and
 * — when the call dropped — a fast-reconnect countdown that redials on its
 * own unless cancelled.
 *
 * INTEGRATION (MainActivity): place [PostCallBarOverlay] as the last child
 * of the root Box, with onCall wired to the usual Dialer.place path.
 */
@Composable
fun PostCallBarOverlay(model: AppModel, onCall: (String, Int?) -> Unit) {
    val info by PostCall.state.collectAsState()
    val settings by model.settings.collectAsState()
    val current = info ?: return
    // Bar off still shows a dropped call when the reconnect prompt is on.
    if (!settings.postCallBar &&
        !(current.dropped && settings.reconnectPrompt)
    ) return
    // Fresh timers / player / dialogs for each ended call.
    key(current.startedAt, current.number) {
        PostCallBarContent(
            model = model,
            info = current,
            dismissSec = settings.postCallDismissSec,
            reconnectPrompt = settings.reconnectPrompt,
            reconnectCountdownSec = settings.reconnectCountdownSec,
            onCall = onCall
        )
    }
}

@Composable
private fun PostCallBarContent(
    model: AppModel,
    info: PostCall.Info,
    dismissSec: Int,
    reconnectPrompt: Boolean,
    reconnectCountdownSec: Int,
    onCall: (String, Int?) -> Unit
) {
    val context = LocalContext.current
    var showNotes by remember { mutableStateOf(false) }
    var showRemind by remember { mutableStateOf(false) }
    var showBlockConfirm by remember { mutableStateOf(false) }
    var reconnectCancelled by remember { mutableStateOf(false) }
    var countdown by remember { mutableIntStateOf(reconnectCountdownSec) }

    val canRecall = info.number.isNotBlank()
    val reconnectArmed = info.dropped && reconnectPrompt && canRecall &&
        reconnectCountdownSec > 0 && !reconnectCancelled
    val dialogOpen = showNotes || showRemind || showBlockConfirm

    // The data-layer auto-dismiss must not fire under an open dialog.
    LaunchedEffect(dialogOpen) {
        try {
            PostCall.setAutoDismissPaused(context, dialogOpen)
        } catch (t: Throwable) {
        }
    }

    fun dismiss() {
        try {
            PostCall.dismiss(context)
        } catch (t: Throwable) {
        }
    }

    fun recall() {
        if (!canRecall) return
        dismiss()
        onCall(info.number, info.subId.takeIf { it >= 0 })
    }

    // Fast reconnect: count down, then redial the same number on the same
    // SIM unless the owner cancelled (or opened a dialog, which pauses it).
    LaunchedEffect(reconnectArmed, dialogOpen) {
        if (!reconnectArmed || dialogOpen) return@LaunchedEffect
        while (countdown > 0) {
            delay(1000)
            countdown -= 1
        }
        recall()
    }

    // Auto-dismiss (0 = stay until closed). Paused while a dialog is open or
    // the reconnect countdown is running; cancelling the countdown or
    // closing a dialog restarts this timer.
    LaunchedEffect(dialogOpen, reconnectArmed) {
        if (dismissSec <= 0 || dialogOpen || reconnectArmed) {
            return@LaunchedEffect
        }
        delay(dismissSec * 1000L)
        dismiss()
    }

    // fillMaxWidth, not fillMaxSize: this sits in MainActivity's bottomBar
    // column above the tab bar and must only take its own height.
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surface,
                contentColor = MaterialTheme.colorScheme.onSurface
            ),
            elevation = CardDefaults.cardElevation(defaultElevation = 8.dp)
        ) {
            Column(Modifier.padding(horizontal = 18.dp, vertical = 14.dp)) {
                Text(
                    text = stringResource(
                        when {
                            info.dropped -> R.string.call_dropped
                            else -> R.string.post_call_title
                        }
                    ),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = info.name.ifBlank { info.number },
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1
                )
                val detail = buildString {
                    if (info.name.isNotBlank() && info.number.isNotBlank()) {
                        append(info.number)
                    }
                    if (info.simLabel.isNotBlank()) {
                        if (isNotEmpty()) append(" · ")
                        append(info.simLabel)
                    }
                    if (info.durationSec.toLong() > 0L) {
                        if (isNotEmpty()) append(" · ")
                        append(formatPostCallDuration(info.durationSec.toLong()))
                    }
                }
                if (detail.isNotBlank()) {
                    Text(
                        text = detail,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (info.dropped && reconnectPrompt && canRecall) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = stringResource(R.string.fast_reconnect),
                        style = MaterialTheme.typography.titleMedium
                    )
                    if (reconnectArmed) {
                        Text(
                            text = stringResource(
                                R.string.reconnecting_in, countdown
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(top = 6.dp)
                    ) {
                        Button(onClick = { recall() }) {
                            Text(stringResource(R.string.reconnect_now))
                        }
                        if (reconnectArmed) {
                            OutlinedButton(
                                onClick = { reconnectCancelled = true }
                            ) {
                                Text(stringResource(R.string.cancel))
                            }
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (canRecall && !(info.dropped && reconnectPrompt)) {
                        Button(
                            onClick = { recall() },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(stringResource(R.string.recall))
                        }
                    }
                    OutlinedButton(
                        onClick = { dismiss() },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(stringResource(R.string.close_bar))
                    }
                }
                Spacer(Modifier.height(4.dp))
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (canRecall) {
                        TextButton(onClick = { showBlockConfirm = true }) {
                            Text(stringResource(R.string.block_number))
                        }
                    }
                    TextButton(onClick = { showNotes = true }) {
                        Text(stringResource(R.string.see_notes))
                    }
                    if (canRecall) {
                        TextButton(onClick = { showRemind = true }) {
                            Text(stringResource(R.string.remind_me))
                        }
                    }
                }
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    RecordingButton(info = info)
                    TextButton(onClick = {
                        dismiss()
                        // Back to whatever app was in front before the call.
                        try {
                            (context as? Activity)?.moveTaskToBack(true)
                        } catch (t: Throwable) {
                        }
                    }) {
                        Text(stringResource(R.string.return_to_app))
                    }
                }
            }
        }
    }

    if (showBlockConfirm) {
        AlertDialog(
            onDismissRequest = { showBlockConfirm = false },
            title = { Text(stringResource(R.string.block_number)) },
            text = { Text(info.name.ifBlank { info.number }) },
            confirmButton = {
                TextButton(onClick = {
                    showBlockConfirm = false
                    model.block(info.number)
                    dismiss()
                }) { Text(stringResource(R.string.block_number)) }
            },
            dismissButton = {
                TextButton(onClick = { showBlockConfirm = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    if (showRemind) {
        AlertDialog(
            onDismissRequest = { showRemind = false },
            title = { Text(stringResource(R.string.remind_me)) },
            text = {
                Column {
                    TextButton(onClick = {
                        showRemind = false
                        remindInMinutes(context, info, 15)
                        dismiss()
                    }) { Text(stringResource(R.string.remind_in_15)) }
                    TextButton(onClick = {
                        showRemind = false
                        remindInMinutes(context, info, 60)
                        dismiss()
                    }) { Text(stringResource(R.string.remind_in_60)) }
                    TextButton(onClick = {
                        showRemind = false
                        val trigger = tomorrowMorningMillis()
                        val code = ("postcall-remind" + info.number + trigger).hashCode()
                        val ok = CallReminders.schedule(
                            context, info.number,
                            context.getString(R.string.remind_me),
                            reminderBody(info),
                            trigger,
                            code
                        )
                        if (ok) {
                            RecentActivityLog.recordReminder(
                                context, info.number,
                                info.name.ifBlank { info.number }, trigger,
                                requestCode = code, body = reminderBody(info)
                            )
                        }
                        toastReminder(context, ok)
                        dismiss()
                    }) { Text(stringResource(R.string.remind_tomorrow)) }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showRemind = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    if (showNotes) {
        PostCallNotesDialog(info = info, onClose = { showNotes = false })
    }
}

/** Play/pause for the mic recording of this call, when one was filed. */
@Composable
private fun RecordingButton(info: PostCall.Info) {
    val path = info.recordingPath
    if (path.isNullOrBlank() || !File(path).isFile) return
    var playing by remember(path) { mutableStateOf(false) }
    var prepared by remember(path) { mutableStateOf(false) }
    val player = remember(path) { MediaPlayer() }
    DisposableEffect(path) {
        onDispose {
            try {
                player.release()
            } catch (t: Throwable) {
            }
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = stringResource(R.string.see_recording),
            style = MaterialTheme.typography.bodyMedium
        )
        Spacer(Modifier.width(4.dp))
        TextButton(onClick = {
            try {
                if (playing) {
                    player.pause()
                    playing = false
                } else {
                    if (!prepared) {
                        player.reset()
                        player.setDataSource(path)
                        player.prepare()
                        player.setOnCompletionListener {
                            playing = false
                            try {
                                it.seekTo(0)
                            } catch (t: Throwable) {
                            }
                        }
                        prepared = true
                    }
                    player.start()
                    playing = true
                }
            } catch (t: Throwable) {
                playing = false
            }
        }) {
            Text(
                stringResource(
                    if (playing) R.string.pause else R.string.play
                )
            )
        }
    }
}

/** Timed notes + callmarks for the ended call, with add-note. */
@Composable
private fun PostCallNotesDialog(info: PostCall.Info, onClose: () -> Unit) {
    val context = LocalContext.current
    var draft by remember { mutableStateOf("") }
    var refreshTick by remember { mutableIntStateOf(0) }
    // #30: template note with exact placement, beside timed notes.
    var showTemplateNote by remember { mutableStateOf(false) }
    val notes = remember(refreshTick) {
        try {
            CallExtras.notesForCall(context, info.number, info.startedAt)
        } catch (t: Throwable) {
            emptyList()
        }
    }
    val marks = remember(refreshTick) {
        try {
            CallExtras.marksForCall(context, info.number, info.startedAt)
        } catch (t: Throwable) {
            emptyList()
        }
    }
    // Tap a mark/note to play the recording from that offset.
    val recordingPath = info.recordingPath.takeIf { it.isNotBlank() }
        ?: remember(refreshTick) {
            try {
                CallExtras.recordingForCall(context, info.number, info.startedAt)
            } catch (t: Throwable) {
                null
            }
        }
    val seekPlayer = remember(recordingPath) { MediaPlayer() }
    var seekPrepared by remember(recordingPath) { mutableStateOf(false) }
    DisposableEffect(recordingPath) {
        onDispose {
            try {
                seekPlayer.release()
            } catch (t: Throwable) {
            }
        }
    }
    fun playFrom(offsetSec: Long) {
        val path = recordingPath ?: return
        if (offsetSec < 0L || !File(path).isFile) return
        try {
            if (!seekPrepared) {
                seekPlayer.reset()
                seekPlayer.setDataSource(path)
                seekPlayer.prepare()
                seekPrepared = true
            }
            seekPlayer.seekTo((offsetSec * 1000L).toInt())
            seekPlayer.start()
        } catch (t: Throwable) {
        }
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.see_notes)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (notes.isEmpty() && marks.isEmpty()) {
                    Text(
                        text = stringResource(R.string.notes_at_time),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                for (mark in marks) {
                    val seekSec = when {
                        mark.recordingOffsetSec >= 0L -> mark.recordingOffsetSec
                        mark.recordingPath.isNotBlank() &&
                            mark.recordingPath == recordingPath -> mark.offsetSec
                        else -> -1L
                    }
                    Row(
                        Modifier.fillMaxWidth()
                            .clickable(enabled = seekSec >= 0L) { playFrom(seekSec) }
                            .padding(vertical = 3.dp)
                    ) {
                        Text(
                            text = formatPostCallDuration(mark.offsetSec.toLong()),
                            fontWeight = FontWeight.Medium
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = mark.label.ifBlank {
                                stringResource(R.string.callmark)
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                for (note in notes) {
                    val seekSec = if (note.recordingOffsetSec >= 0L) {
                        note.recordingOffsetSec
                    } else {
                        note.offsetSec
                    }
                    Row(
                        Modifier.fillMaxWidth()
                            .clickable(enabled = recordingPath != null) {
                                playFrom(seekSec)
                            }
                            .padding(vertical = 3.dp)
                    ) {
                        Text(
                            text = formatPostCallDuration(note.offsetSec.toLong()),
                            fontWeight = FontWeight.Medium
                        )
                        Spacer(Modifier.width(10.dp))
                        LinkifiedText(text = note.text, modifier = Modifier.weight(1f))
                    }
                }
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    label = { Text(stringResource(R.string.write_note)) },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
                TextButton(onClick = { showTemplateNote = true }) {
                    Text(
                        stringResource(R.string.i28e_tpl_postcall_title)
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = draft.isNotBlank(),
                onClick = {
                    try {
                        CallExtras.addNote(
                            context, info.number, info.startedAt,
                            info.durationSec.toLong(), draft.trim(),
                            info.simLabel, info.durationSec.toLong()
                        )
                    } catch (t: Throwable) {
                    }
                    draft = ""
                    refreshTick++
                }
            ) { Text(stringResource(R.string.save_note)) }
        },
        dismissButton = {
            TextButton(onClick = onClose) {
                Text(stringResource(R.string.close))
            }
        }
    )
    if (showTemplateNote) {
        PostCallTemplateNoteDialog(
            info = info,
            onDismiss = { showTemplateNote = false },
            onSaved = { showTemplateNote = false }
        )
    }
}

private fun reminderBody(info: PostCall.Info): String =
    if (info.name.isNotBlank() && info.name != info.number) {
        "${info.name} · ${info.number}"
    } else {
        info.number
    }

private fun remindInMinutes(context: Context, info: PostCall.Info, minutes: Int) {
    val code = ("postcall-remind" + info.number + minutes).hashCode()
    val ok = CallReminders.scheduleInMinutes(
        context, info.number,
        context.getString(R.string.remind_me),
        reminderBody(info),
        minutes,
        code
    )
    if (ok) {
        RecentActivityLog.recordReminder(
            context, info.number, info.name.ifBlank { info.number },
            System.currentTimeMillis() + minutes.coerceAtLeast(1) * 60_000L,
            requestCode = code, body = reminderBody(info)
        )
    }
    toastReminder(context, ok)
}

private fun toastReminder(context: Context, ok: Boolean) {
    Toast.makeText(
        context,
        context.getString(
            if (ok) R.string.reminder_set else R.string.reminder_failed
        ),
        Toast.LENGTH_SHORT
    ).show()
}

/** Tomorrow at 09:00 local, for the remind-me pickers. */
private fun tomorrowMorningMillis(): Long {
    val cal = Calendar.getInstance()
    cal.add(Calendar.DAY_OF_YEAR, 1)
    cal.set(Calendar.HOUR_OF_DAY, 9)
    cal.set(Calendar.MINUTE, 0)
    cal.set(Calendar.SECOND, 0)
    cal.set(Calendar.MILLISECOND, 0)
    return cal.timeInMillis
}

private fun formatPostCallDuration(totalSeconds: Long): String {
    val s = totalSeconds.coerceAtLeast(0L)
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    return if (h > 0) {
        "%d:%02d:%02d".format(h, m, sec)
    } else {
        "%d:%02d".format(m, sec)
    }
}

/**
 * Post-call notification actions. Declared in the manifest with
 * exported=false; the notification (data/PostCall.kt) sends these actions
 * with [EXTRA_NUMBER] / [EXTRA_SUB_ID], falling back to
 * [PostCall.lastCall] when the extras are absent. Every action dismisses
 * the bar/notification state except where noted.
 */
class PostCallReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val last = try {
            PostCall.lastCall(context)
        } catch (t: Throwable) {
            null
        }
        val number = intent.getStringExtra(EXTRA_NUMBER)
            ?.takeIf { it.isNotBlank() } ?: last?.number.orEmpty()
        val subId = intent.getIntExtra(EXTRA_SUB_ID, last?.subId ?: -1)
            .takeIf { it >= 0 }
        when (intent.action) {
            ACTION_RECALL -> {
                dismiss(context)
                if (number.isNotBlank()) {
                    // Explicit same-SIM recall > app default > system picker
                    // (a notification cannot show Lephono's ask dialog).
                    val decision = com.lephono.bisto.core.SimSelection.resolve(
                        explicitSubId = subId,
                        contactSubId = -1,
                        appSubId = try {
                            com.lephono.bisto.data.Prefs(context).load().defaultSimSubId
                        } catch (t: Throwable) {
                            -1
                        },
                        available = com.lephono.bisto.platform.Lines.list(context)
                            .map { it.subId }
                    )
                    Dialer.place(context, number, subId = decision.subId)
                }
            }
            ACTION_BLOCK -> {
                if (number.isNotBlank()) {
                    // SQLite write off the main thread; goAsync keeps the
                    // process alive until it lands.
                    val pending = goAsync()
                    Thread {
                        try {
                            BlocklistRepo(Db(context.applicationContext))
                                .add(number)
                        } catch (t: Throwable) {
                        } finally {
                            pending.finish()
                        }
                    }.start()
                }
                dismiss(context)
            }
            ACTION_REMIND -> {
                if (number.isNotBlank()) {
                    val info = last?.takeIf { it.number == number }
                    val code = ("postcall-remind" + number + 15).hashCode()
                    val body = info?.let { reminderBody(it) } ?: number
                    val ok = CallReminders.scheduleInMinutes(
                        context, number,
                        context.getString(R.string.remind_me),
                        body,
                        15,
                        code
                    )
                    if (ok) {
                        RecentActivityLog.recordReminder(
                            context, number,
                            info?.name?.ifBlank { number } ?: number,
                            System.currentTimeMillis() + 15 * 60_000L,
                            requestCode = code, body = body
                        )
                    }
                    toastReminder(context, ok)
                }
                dismiss(context)
            }
            ACTION_CLOSE -> dismiss(context)
        }
    }

    private fun dismiss(context: Context) {
        try {
            PostCall.dismiss(context)
        } catch (t: Throwable) {
        }
    }

    companion object {
        const val ACTION_RECALL = "com.lephono.bisto.POSTCALL_RECALL"
        const val ACTION_BLOCK = "com.lephono.bisto.POSTCALL_BLOCK"
        const val ACTION_REMIND = "com.lephono.bisto.POSTCALL_REMIND"
        const val ACTION_CLOSE = "com.lephono.bisto.POSTCALL_CLOSE"
        const val EXTRA_NUMBER = "number"
        const val EXTRA_SUB_ID = "subId"
    }
}
