package com.lephono.bisto.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.PowerManager
import android.provider.CallLog
import android.telecom.Call
import android.telecom.CallAudioState
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.lephono.bisto.R
import com.lephono.bisto.core.Phones
import com.lephono.bisto.data.CallExtras
import com.lephono.bisto.data.CallNotes
import com.lephono.bisto.data.CallReminders
import com.lephono.bisto.core.ActivityLog
import com.lephono.bisto.data.ActivityLogStore
import com.lephono.bisto.data.CallScreenPrefs
import com.lephono.bisto.data.NotesStore
import com.lephono.bisto.data.RecentActivityLog
import com.lephono.bisto.platform.CallMicRecorder
import com.lephono.bisto.platform.CallSnapshot
import com.lephono.bisto.platform.LephonoInCallService
import com.lephono.bisto.platform.Lines
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Samsung-style in-call screen: full-screen background photo (per-contact, then
 * general, then gradient — see [CallScreenPrefs] / [CallScreenBackground]) under
 * a dark scrim, status + avatar + big name at the top, a Record/Mute/Bluetooth,
 * Speaker/Keypad/More grid, and the customisable end button bottom-centre.
 * Incoming calls get big answer/reject buttons (tap, or swipe right/left).
 *
 * State comes from [LephonoInCallService.snapshots] / [LephonoInCallService.audioState];
 * every button is a guarded service helper addressed by call id, so call waiting,
 * held calls and conferences keep working exactly as before. Gestures
 * (flash/flip/shake) and the proximity lock are unchanged.
 *
 * All labels come from string resources (en/ar/de).
 */
class InCallActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        // The call backdrop stays dark by design, but the glyphs follow
        // the owner's icon pack (Batch 9), so provide the appearance
        // without switching the whole call theme.
        val iconSettings = try {
            com.lephono.bisto.data.Prefs(applicationContext).load()
        } catch (t: Throwable) {
            null
        }
        setContent {
            LephonoTheme(theme = "dark", accentIndex = 0) {
                androidx.compose.runtime.CompositionLocalProvider(
                    LocalLephonoIconAppearance provides LephonoIconAppearance(
                        style = com.lephono.bisto.core.Settings.sanitizedIconStyle(
                            iconSettings?.iconStyle
                        ),
                        fillColor = iconSettings?.iconFillColor ?: 0,
                        stateMode = com.lephono.bisto.core.IconSystem
                            .sanitizedStateMode(iconSettings?.iconStateMode)
                    )
                ) {
                    Surface(color = MaterialTheme.colorScheme.background) {
                        InCallScreen(
                            onFinish = { finish() },
                            onBackground = { moveTaskToBack(true) }
                        )
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        // If the call already ended but the UI never got to file the note /
        // recording (activity torn down first), do it here. Mid-call destruction
        // (system reclaim) must not stop a recording or file anything early.
        try {
            if (LephonoInCallService.snapshots.value.isEmpty()) {
                val stopped = if (CallMicRecorder.isRecording) {
                    CallMicRecorder.stop()?.absolutePath
                } else {
                    null
                }
                val consumed = LephonoInCallService.consumeLastRecording()
                val pending = PendingCallArtifacts.take(applicationContext, null)
                fileCallArtifacts(
                    context = applicationContext,
                    number = pending.number.ifBlank { consumed?.second.orEmpty() },
                    note = pending.note,
                    recordingPath = stopped ?: consumed?.first ?: pending.recordingPath
                )
            }
        } catch (t: Throwable) {
        }
        super.onDestroy()
    }
}

/** Which expandable panel is open under the header (keypad replaces the grid). */
private enum class CallPanel { NONE, KEYPAD, ROUTES, MORE, ADD_CALL, NOTES }

@Composable
private fun InCallScreen(onFinish: () -> Unit, onBackground: () -> Unit) {
    val context = LocalContext.current
    val snapshots by LephonoInCallService.snapshots.collectAsState()
    val audioState by LephonoInCallService.audioState.collectAsState()
    val canAddCall by LephonoInCallService.canAddCall.collectAsState()

    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    var seenCall by remember { mutableStateOf(snapshots.isNotEmpty()) }
    var panel by remember { mutableStateOf(CallPanel.NONE) }
    var dtmfDigits by remember { mutableStateOf("") }
    var lastNumber by remember { mutableStateOf("") }
    var callNote by remember { mutableStateOf("") }
    var recording by remember { mutableStateOf(CallMicRecorder.isRecording) }
    var recordError by remember { mutableStateOf<String?>(null) }
    var showRecordDisclosure by remember { mutableStateOf(false) }
    var simTarget by remember { mutableStateOf<Lines.LineBadge?>(null) }
    var showSimPicker by remember { mutableStateOf(false) }
    // Timed notes saved during this call (offset seconds -> text), listed in
    // the notes panel; the durable copy is CallExtras.addNote.
    var savedTimedNotes by remember {
        mutableStateOf<List<Pair<Long, String>>>(emptyList())
    }
    // Contact context captured while the call is live, so a note saved at
    // (or after) disconnect still associates correctly; "" = unknown.
    var lastContactLookupKey by remember { mutableStateOf("") }
    var lastContactName by remember { mutableStateOf("") }
    var lastSavedNoteText by remember { mutableStateOf("") }
    var showRemindPicker by remember { mutableStateOf(false) }

    val primary = snapshots.firstOrNull { it.isRinging }
        ?: snapshots.firstOrNull { it.state == Call.STATE_SELECT_PHONE_ACCOUNT }
        ?: snapshots.firstOrNull { it.isDialingOrConnecting }
        ?: snapshots.firstOrNull { it.isActive }
        ?: snapshots.firstOrNull { it.isHolding }
        ?: snapshots.firstOrNull()
    val others = snapshots.filter { it.id != primary?.id }
    val route = audioState?.route ?: CallAudioState.ROUTE_EARPIECE
    val muted = audioState?.isMuted == true
    val config = remember(primary?.contactLookupKey) { CallScreenPrefs.load(context) }
    // Recording feature gate (Batch C item 9): when the owner turned
    // microphone-side recording off, no Record button is offered.
    val recordingAllowed = remember {
        try {
            com.lephono.bisto.data.Prefs(context).load()
                .featureEnabled(
                    com.lephono.bisto.core.Settings.FEATURE_CALL_RECORDING
                )
        } catch (t: Throwable) {
            true
        }
    }

    LaunchedEffect(snapshots.isNotEmpty()) {
        if (snapshots.isNotEmpty()) seenCall = true
    }
    LaunchedEffect(primary?.number) {
        val number = primary?.number.orEmpty()
        if (number.isNotBlank()) lastNumber = number
    }
    LaunchedEffect(primary?.contactLookupKey, primary?.contactName) {
        val snapshot = primary ?: return@LaunchedEffect
        if (snapshot.contactLookupKey.isNotBlank()) {
            lastContactLookupKey = snapshot.contactLookupKey
        }
        if (snapshot.contactName.isNotBlank()) {
            lastContactName = snapshot.contactName
        }
    }

    // Finish when the last call goes away, filing any note/recording first.
    // If we were launched with no call at all (stale full-screen intent), give
    // Telecom a few seconds to deliver one first.
    LaunchedEffect(snapshots.isEmpty(), seenCall) {
        if (snapshots.isEmpty()) {
            if (seenCall) {
                val stopped = if (CallMicRecorder.isRecording) {
                    CallMicRecorder.stop()?.absolutePath
                } else {
                    null
                }
                recording = false
                val consumed = LephonoInCallService.consumeLastRecording()
                val pending = PendingCallArtifacts.take(context, lastNumber)
                val draft = callNote.trim()
                if (draft.isNotBlank() && draft != lastSavedNoteText) {
                    NotesStore.upsertVerified(
                        context,
                        NotesStore.callNote(
                            text = draft,
                            contactLookupKey = lastContactLookupKey,
                            contactName = lastContactName,
                            number = lastNumber,
                            callStart = System.currentTimeMillis(),
                            offsetSec = -1L
                        )
                    )
                }
                fileCallArtifacts(
                    context = context.applicationContext,
                    number = lastNumber.ifBlank { pending.number }
                        .ifBlank { consumed?.second.orEmpty() },
                    note = pending.note.ifBlank { callNote },
                    recordingPath = stopped ?: consumed?.first ?: pending.recordingPath
                )
                callNote = ""
                delay(600)
                // Change-SIM: stay up while the redial is queued so the new
                // call lands on this screen; give up if it never arrives.
                var waitedMs = 0
                while (LephonoInCallService.snapshots.value.isEmpty() &&
                    LephonoInCallService.hasPendingRedial() && waitedMs < 20_000
                ) {
                    delay(1000)
                    waitedMs += 1000
                }
                if (LephonoInCallService.snapshots.value.isEmpty()) onFinish()
            } else {
                delay(5000)
                if (LephonoInCallService.snapshots.value.isEmpty()) onFinish()
            }
        }
    }

    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            recording = CallMicRecorder.isRecording
            delay(500)
        }
    }

    CallGesturesEffect(
        settings = remember { com.lephono.bisto.data.Prefs(context).load() },
        ringing = snapshots.any { it.isRinging },
        onFlipToSilence = { LephonoInCallService.silenceRinger(context) },
        onShakeToAnswer = {
            snapshots.firstOrNull { it.isRinging }?.let {
                LephonoInCallService.answerById(it.id)
            }
        }
    )

    ProximityEffect(
        active = primary != null && (primary.isActive || primary.isDialingOrConnecting),
        route = route
    )

    // Keep the screen on while ringing or on speaker/Bluetooth, where the owner is
    // looking at it; at the ear the proximity lock above owns the screen instead.
    LaunchedEffect(route, primary?.state) {
        val activity = context as? ComponentActivity ?: return@LaunchedEffect
        val keepOn = primary?.isRinging == true ||
            route == CallAudioState.ROUTE_SPEAKER ||
            route == CallAudioState.ROUTE_BLUETOOTH
        try {
            if (keepOn) {
                activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            } else {
                activity.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        } catch (t: Throwable) {
        }
    }

    // Back during a call backgrounds the screen instead of ending anything.
    BackHandler(enabled = snapshots.isNotEmpty()) { onBackground() }

    // ---- Recording ------------------------------------------------------------
    fun startRecording() {
        val number = primary?.number?.ifBlank { lastNumber } ?: lastNumber
        val file = CallMicRecorder.start(context, number)
        recording = CallMicRecorder.isRecording
        recordError = if (file == null) {
            context.getString(R.string.record_start_failed)
        } else {
            null
        }
    }

    val recordPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            startRecording()
        } else {
            recordError = context.getString(R.string.record_permission_needed)
        }
    }

    fun onRecordTapped() {
        if (recording) {
            val file = CallMicRecorder.stop()
            recording = false
            if (file != null) {
                PendingCallArtifacts.saveRecording(
                    context, lastNumber, file.absolutePath
                )
                LephonoInCallService.noteRecordingFinished(
                    lastNumber, file.absolutePath
                )
            }
        } else {
            showRecordDisclosure = true
        }
    }

    // ---- Callmarks, timed notes, remind-me (1.9) ------------------------------
    // callStart is the same key the service files the post-call summary and
    // recording under (creation time), so marks/notes line up afterwards.
    fun callStartOf(snapshot: CallSnapshot?): Long = when {
        snapshot == null -> System.currentTimeMillis()
        snapshot.creationTimeMillis > 0L -> snapshot.creationTimeMillis
        snapshot.connectTimeMillis > 0L -> snapshot.connectTimeMillis
        else -> System.currentTimeMillis()
    }

    /** Seconds into the conversation (from connect, else from creation). */
    fun offsetSecOf(snapshot: CallSnapshot?): Long {
        if (snapshot == null) return 0L
        val base = when {
            snapshot.connectTimeMillis > 0L -> snapshot.connectTimeMillis
            snapshot.creationTimeMillis > 0L -> snapshot.creationTimeMillis
            else -> return 0L
        }
        return ((System.currentTimeMillis() - base) / 1000L).coerceAtLeast(0L)
    }

    /** Seconds into the live recording file, or -1 when not recording. */
    fun recordingOffsetSec(): Long =
        if (recording && CallMicRecorder.startedAtMillis > 0L) {
            ((System.currentTimeMillis() - CallMicRecorder.startedAtMillis) / 1000L)
                .coerceAtLeast(0L)
        } else {
            -1L
        }

    fun onCallmark() {
        val snapshot = primary ?: return
        val number = snapshot.number.ifBlank { lastNumber }
        if (number.isBlank()) return
        val offset = offsetSecOf(snapshot)
        try {
            CallExtras.addMark(
                context, number, callStartOf(snapshot), offset, "",
                // Live recording file if there is one; blank otherwise and
                // the service backfills it via setRecordingForCall at the end.
                if (recording) CallMicRecorder.currentPath.orEmpty() else "",
                recordingOffsetSec()
            )
        } catch (t: Throwable) {
        }
        ActivityLogStore.record(
            context, ActivityLog.CALL,
            snapshot.headline.ifBlank { number },
            subtitle = context.getString(R.string.callmark_saved),
            route = ActivityLog.ROUTE_PHONE_INPUT, arg = number,
            number = number
        )
        Toast.makeText(
            context,
            context.getString(R.string.callmark_saved) + " · " +
                formatDuration(offset),
            Toast.LENGTH_SHORT
        ).show()
        panel = CallPanel.NONE
    }

    fun onSaveTimedNote() {
        val snapshot = primary
        val number = snapshot?.number?.ifBlank { lastNumber } ?: lastNumber
        val text = callNote.trim()
        if (text.isBlank()) {
            Toast.makeText(
                context, R.string.in_call_note_empty, Toast.LENGTH_SHORT
            ).show()
            return
        }
        val offset = offsetSecOf(snapshot)
        val callStart = callStartOf(snapshot)
        // Root-cause fix (1.9.14): Save used to write only CallExtras +
        // the pending Recents stash and then claim success unconditionally
        // — the Notes section (NotesStore) was never written, and an
        // unknown/private number silently dropped the note. Now the
        // Notes-section note is written first and verified (commit +
        // read-back); only then is success shown. Unknown numbers keep
        // the note with whatever context exists.
        val note = NotesStore.callNote(
            text = text,
            contactLookupKey = snapshot?.contactLookupKey
                ?.ifBlank { lastContactLookupKey } ?: lastContactLookupKey,
            contactName = snapshot?.contactName
                ?.ifBlank { lastContactName } ?: lastContactName,
            number = number,
            callStart = callStart,
            offsetSec = offset
        )
        if (!NotesStore.upsertVerified(context, note)) {
            // Keep the draft so the user can retry; say so plainly.
            Toast.makeText(
                context, R.string.in_call_note_save_failed, Toast.LENGTH_LONG
            ).show()
            return
        }
        // Best-effort extras: timed-note index + Recents call note. These
        // need a number; without one the Notes copy above is the record.
        if (number.isNotBlank()) {
            try {
                CallExtras.addNote(
                    context, number, callStart, offset, text,
                    snapshot?.lineLabel ?: "", offset, recordingOffsetSec()
                )
            } catch (t: Throwable) {
            }
            PendingCallArtifacts.saveNote(context, number, text)
        }
        savedTimedNotes = savedTimedNotes + (offset to text)
        lastSavedNoteText = text
        callNote = ""
        ActivityLogStore.record(
            context, ActivityLog.NOTE,
            note.title.ifBlank { text.take(60) },
            subtitle = text.take(80),
            route = ActivityLog.ROUTE_NOTE, arg = note.id,
            number = number
        )
        Toast.makeText(
            context,
            context.getString(R.string.note_saved_at, formatDuration(offset)),
            Toast.LENGTH_SHORT
        ).show()
    }

    fun scheduleReminder(triggerAtMillis: Long, minutes: Int?) {
        val snapshot = primary ?: return
        val number = snapshot.number.ifBlank { lastNumber }
        if (number.isBlank()) return
        val who = snapshot.headline
        val body = if (who.isNotBlank() && who != number) "$who · $number" else number
        val requestCode = ("incall-remind" + number + triggerAtMillis).hashCode()
        val ok = if (minutes != null) {
            CallReminders.scheduleInMinutes(
                context, number, context.getString(R.string.remind_me), body,
                minutes, requestCode
            )
        } else {
            CallReminders.schedule(
                context, number, context.getString(R.string.remind_me), body,
                triggerAtMillis, requestCode
            )
        }
        if (ok) {
            RecentActivityLog.recordReminder(
                context, number, who.ifBlank { number },
                if (minutes != null) {
                    System.currentTimeMillis() + minutes.coerceAtLeast(1) * 60_000L
                } else {
                    triggerAtMillis
                },
                requestCode = requestCode, body = body
            )
        }
        Toast.makeText(
            context,
            context.getString(
                if (ok) R.string.reminder_set else R.string.reminder_failed
            ),
            Toast.LENGTH_SHORT
        ).show()
        showRemindPicker = false
        panel = CallPanel.NONE
    }

    if (showRemindPicker) {
        AlertDialog(
            onDismissRequest = { showRemindPicker = false },
            title = { Text(stringResource(R.string.remind_me)) },
            text = {
                Column {
                    TextButton(onClick = {
                        scheduleReminder(
                            System.currentTimeMillis() + 15 * 60_000L, 15
                        )
                    }) { Text(stringResource(R.string.remind_in_15)) }
                    TextButton(onClick = {
                        scheduleReminder(
                            System.currentTimeMillis() + 60 * 60_000L, 60
                        )
                    }) { Text(stringResource(R.string.remind_in_60)) }
                    TextButton(onClick = {
                        scheduleReminder(tomorrowMorningMillis(), null)
                    }) { Text(stringResource(R.string.remind_tomorrow)) }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showRemindPicker = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    if (showRecordDisclosure) {
        AlertDialog(
            onDismissRequest = { showRecordDisclosure = false },
            title = { Text(stringResource(R.string.record_title)) },
            text = { Text(stringResource(R.string.record_disclosure)) },
            confirmButton = {
                TextButton(onClick = {
                    showRecordDisclosure = false
                    val granted = ContextCompat.checkSelfPermission(
                        context, Manifest.permission.RECORD_AUDIO
                    ) == PackageManager.PERMISSION_GRANTED
                    if (granted) {
                        startRecording()
                    } else {
                        try {
                            recordPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        } catch (t: Throwable) {
                            recordError =
                                context.getString(R.string.record_permission_needed)
                        }
                    }
                }) { Text(stringResource(R.string.record)) }
            },
            dismissButton = {
                TextButton(onClick = { showRecordDisclosure = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    // ---- Change SIM -------------------------------------------------------------
    val simBadges = remember(panel, showSimPicker) { Lines.badges(context) }
    if (showSimPicker && primary != null) {
        val targets = simBadges.filter { it.subId != primary.simSubId }
        AlertDialog(
            onDismissRequest = { showSimPicker = false },
            title = { Text(stringResource(R.string.change_sim)) },
            text = {
                Column {
                    Text(stringResource(R.string.change_sim_body))
                    Spacer(Modifier.height(12.dp))
                    if (targets.isEmpty()) {
                        Text(stringResource(R.string.no_other_sim))
                    }
                    for (target in targets) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    showSimPicker = false
                                    simTarget = target
                                }
                                .padding(vertical = 10.dp)
                        ) {
                            Box(
                                Modifier
                                    .size(12.dp)
                                    .background(Color(target.colourArgb), CircleShape)
                            )
                            Spacer(Modifier.width(10.dp))
                            Text("${target.shortLabel} · ${target.label}")
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showSimPicker = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }
    val target = simTarget
    if (target != null && primary != null) {
        AlertDialog(
            onDismissRequest = { simTarget = null },
            title = { Text(stringResource(R.string.redial_on, target.shortLabel)) },
            text = {
                Text(
                    stringResource(
                        R.string.redial_body,
                        primary.number, target.shortLabel, target.label
                    )
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val fromId = primary.id
                    val number = primary.number
                    simTarget = null
                    LephonoInCallService.requestSimChange(
                        context, fromId, number, target.subId
                    )
                }) { Text(stringResource(R.string.end_redial)) }
            },
            dismissButton = {
                TextButton(onClick = { simTarget = null }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    CallScreenBackground(contactKey = primary?.contactLookupKey, config = config) {
        Column(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (primary == null) {
                Spacer(Modifier.weight(1f))
                Text(
                    text = stringResource(
                        if (LephonoInCallService.hasPendingRedial()) {
                            R.string.redialling_other_sim
                        } else {
                            R.string.call_ended
                        }
                    ),
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Light,
                    color = Color.White
                )
                Spacer(Modifier.weight(1f))
                return@Column
            }

            // ---- Status, avatar, name ---------------------------------------
            Text(
                text = headerStatus(primary),
                style = MaterialTheme.typography.titleMedium,
                color = Color.White.copy(alpha = 0.85f)
            )
            // Compact header while the keypad is up so it never pushes the
            // end button off a short screen.
            val compactHeader = panel == CallPanel.KEYPAD
            Spacer(Modifier.height(if (compactHeader) 8.dp else 18.dp))
            PhotoAvatar(
                photoUri = primary.contactPhotoUri.ifBlank { null },
                initials = initialsOf(primary.contactName.ifBlank { primary.displayName }),
                colour = ContactColours[
                    Math.floorMod(primary.headline.hashCode(), ContactColours.size)
                ],
                size = if (compactHeader) 56 else 108
            )
            Spacer(Modifier.height(if (compactHeader) 6.dp else 14.dp))
            Text(
                text = primary.headline,
                fontSize = if (compactHeader) 24.sp else 34.sp,
                fontWeight = FontWeight.Medium,
                color = Color.White,
                textAlign = TextAlign.Center,
                maxLines = 2
            )
            val typeLabel = primary.numberTypeLabel.ifBlank {
                stringResource(R.string.type_mobile)
            }
            val subLine = when {
                primary.displayName.isNotBlank() && primary.number.isNotBlank() ->
                    "$typeLabel · ${primary.number}"
                primary.number.isNotBlank() -> typeLabel
                else -> ""
            }
            if (subLine.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = subLine,
                    style = MaterialTheme.typography.bodyLarge,
                    color = Color.White.copy(alpha = 0.8f)
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = stateLabel(primary, now),
                style = MaterialTheme.typography.bodyLarge,
                color = Color.White.copy(alpha = 0.85f)
            )
            if (primary.isConference) {
                Text(
                    text = if (primary.childCount > 0) {
                        stringResource(
                            R.string.conference_participants, primary.childCount
                        )
                    } else {
                        stringResource(R.string.conference)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.75f)
                )
            }
            if (primary.lineLabel.isNotBlank()) {
                Spacer(Modifier.height(10.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .background(Color.White.copy(alpha = 0.16f), RoundedCornerShape(50))
                        .padding(horizontal = 12.dp, vertical = 5.dp)
                ) {
                    Box(
                        Modifier
                            .size(10.dp)
                            .background(Color(primary.lineColourArgb), CircleShape)
                    )
                    Spacer(Modifier.width(7.dp))
                    Text(
                        text = primary.lineLabel,
                        style = MaterialTheme.typography.labelLarge,
                        color = Color.White
                    )
                }
            }

            // 1.9.28 item 8: unknown-caller reputation (own history /
            // blocklist only). Renders nothing for saved contacts and
            // numbers with no history.
            if (primary.contactName.isBlank() && primary.number.isNotBlank()) {
                Spacer(Modifier.height(10.dp))
                ReputationChip(
                    number = primary.number,
                    isContact = false
                )
            }

            // ---- Recording banner ---------------------------------------------
            if (recording) {
                Spacer(Modifier.height(12.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .background(Color(0xFFB71C1C).copy(alpha = 0.85f), RoundedCornerShape(50))
                        .padding(horizontal = 14.dp, vertical = 6.dp)
                ) {
                    Box(Modifier.size(9.dp).background(Color.White, CircleShape))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        // Disclosure stays visible while recording.
                        text = stringResource(
                            R.string.recording_banner,
                            formatDuration(
                                ((now - CallMicRecorder.startedAtMillis)
                                    .coerceAtLeast(0L)) / 1000
                            )
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White
                    )
                }
            } else if (recordError != null) {
                Spacer(Modifier.height(12.dp))
                Text(
                    text = recordError.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFFFFCDD2),
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .background(Color.Black.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                        .clickable { recordError = null }
                )
            }

            // ---- Scrollable middle: account picker / other calls / panels -----
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (primary.state == Call.STATE_SELECT_PHONE_ACCOUNT) {
                    Spacer(Modifier.height(20.dp))
                    AccountPicker(
                        context = context,
                        onPick = { option ->
                            LephonoInCallService.selectPhoneAccountById(
                                primary.id, option.handle
                            )
                        }
                    )
                }

                if (others.isNotEmpty()) {
                    Spacer(Modifier.height(20.dp))
                    for (other in others) {
                        OtherCallCard(other = other, now = now)
                        Spacer(Modifier.height(10.dp))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(onClick = { LephonoInCallService.merge() }) {
                            Text(stringResource(R.string.merge))
                        }
                        Button(onClick = { LephonoInCallService.swap() }) {
                            Text(stringResource(R.string.swap))
                        }
                    }
                }

                when (panel) {
                    CallPanel.ROUTES -> {
                        Spacer(Modifier.height(18.dp))
                        RoutePicker(currentRoute = route)
                    }
                    CallPanel.ADD_CALL -> {
                        Spacer(Modifier.height(18.dp))
                        AddCallPanel(
                            context = context,
                            onPlaced = { panel = CallPanel.NONE }
                        )
                    }
                    CallPanel.NOTES -> {
                        Spacer(Modifier.height(18.dp))
                        NotesPanel(
                            details = listOf(
                                primary.headline,
                                primary.number,
                                primary.lineLabel
                            ).filter { it.isNotBlank() }.distinct()
                                .joinToString(" · "),
                            value = callNote,
                            onChange = { callNote = it },
                            savedNotes = savedTimedNotes,
                            onSave = { onSaveTimedNote() },
                            onClose = { panel = CallPanel.NONE }
                        )
                    }
                    CallPanel.MORE -> {
                        Spacer(Modifier.height(18.dp))
                        MorePanel(
                            primary = primary,
                            callCount = snapshots.size,
                            canAddCall = canAddCall,
                            canChangeSim = simBadges.size > 1 &&
                                primary.number.isNotBlank() && !primary.isConference &&
                                !primary.isRinging,
                            onHoldToggle = {
                                LephonoInCallService.toggleHoldById(primary.id)
                                panel = CallPanel.NONE
                            },
                            onAddCall = { panel = CallPanel.ADD_CALL },
                            onMerge = {
                                LephonoInCallService.merge()
                                panel = CallPanel.NONE
                            },
                            onSwap = {
                                LephonoInCallService.swap()
                                panel = CallPanel.NONE
                            },
                            onChangeSim = {
                                panel = CallPanel.NONE
                                showSimPicker = true
                            },
                            onNotes = { panel = CallPanel.NOTES },
                            onCallmark = { onCallmark() },
                            onRemind = { showRemindPicker = true },
                            onRoutes = { panel = CallPanel.ROUTES }
                        )
                    }
                    else -> Unit
                }
                Spacer(Modifier.height(12.dp))
            }

            // ---- Keypad replaces the grid --------------------------------------
            if (panel == CallPanel.KEYPAD) {
                if (dtmfDigits.isNotEmpty()) {
                    Text(
                        text = dtmfDigits,
                        style = MaterialTheme.typography.titleLarge,
                        color = Color.White.copy(alpha = 0.85f)
                    )
                    Spacer(Modifier.height(8.dp))
                }
                val rows = listOf(
                    listOf('1', '2', '3'),
                    listOf('4', '5', '6'),
                    listOf('7', '8', '9'),
                    listOf('*', '0', '#')
                )
                for (row in rows) {
                    Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                        for (digit in row) {
                            Box(
                                modifier = Modifier
                                    .size(64.dp)
                                    .background(
                                        Color.White.copy(alpha = 0.16f), CircleShape
                                    )
                                    .clickable {
                                        dtmfDigits += digit
                                        LephonoInCallService.sendDtmfById(primary.id, digit)
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(digit.toString(), fontSize = 24.sp, color = Color.White)
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                }
                TextButton(onClick = { panel = CallPanel.NONE }) {
                    Text(stringResource(R.string.hide_keypad), color = Color.White)
                }
                Spacer(Modifier.height(8.dp))
            } else if (!primary.isRinging) {
                // ---- Action grid ------------------------------------------------
                val bluetoothSupported =
                    LephonoInCallService.supportedRoutes()
                        .contains(CallAudioState.ROUTE_BLUETOOTH) ||
                        LephonoInCallService.bluetoothDevices().isNotEmpty()
                val grid = buildList {
                    if (config.showRecord && recordingAllowed) {
                        add(
                            GridItem(
                                glyph = CallGlyph.RECORD,
                                label = stringResource(R.string.record),
                                active = recording,
                                accent = if (recording) Color(0xFFE53935) else null
                            ) { onRecordTapped() }
                        )
                    }
                    add(
                        GridItem(
                            glyph = if (muted) CallGlyph.MIC_OFF else CallGlyph.MIC,
                            label = stringResource(
                                if (muted) R.string.unmute else R.string.mute
                            ),
                            active = muted
                        ) { LephonoInCallService.toggleMuted() }
                    )
                    if (config.showBluetooth) {
                        add(
                            GridItem(
                                glyph = CallGlyph.BLUETOOTH,
                                label = stringResource(R.string.bluetooth),
                                active = route == CallAudioState.ROUTE_BLUETOOTH,
                                enabled = bluetoothSupported
                            ) {
                                if (route == CallAudioState.ROUTE_BLUETOOTH) {
                                    LephonoInCallService.setAudioRoute(
                                        CallAudioState.ROUTE_EARPIECE
                                    )
                                } else if (!LephonoInCallService.requestBluetooth()) {
                                    panel = CallPanel.ROUTES
                                }
                            }
                        )
                    }
                    add(
                        GridItem(
                            glyph = CallGlyph.SPEAKER,
                            label = stringResource(R.string.speaker),
                            active = route == CallAudioState.ROUTE_SPEAKER
                        ) {
                            LephonoInCallService.setSpeaker(
                                route != CallAudioState.ROUTE_SPEAKER
                            )
                        }
                    )
                    add(
                        GridItem(
                            glyph = CallGlyph.KEYPAD,
                            label = stringResource(R.string.keypad),
                            active = panel == CallPanel.KEYPAD
                        ) {
                            panel = if (panel == CallPanel.KEYPAD) {
                                CallPanel.NONE
                            } else {
                                CallPanel.KEYPAD
                            }
                        }
                    )
                    if (config.showMore) {
                        add(
                            GridItem(
                                glyph = CallGlyph.MORE,
                                label = stringResource(R.string.more),
                                active = panel == CallPanel.MORE
                            ) {
                                panel = if (panel == CallPanel.MORE) {
                                    CallPanel.NONE
                                } else {
                                    CallPanel.MORE
                                }
                            }
                        )
                    }
                }
                for (rowItems in grid.chunked(3)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        for (item in rowItems) {
                            CallActionButton(
                                glyph = item.glyph,
                                label = item.label,
                                active = item.active,
                                enabled = item.enabled,
                                accent = item.accent,
                                onClick = item.onClick,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        repeat(3 - rowItems.size) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                }
            }

            Spacer(Modifier.height(14.dp))

            // ---- Answer / reject / end -------------------------------------------
            if (primary.isRinging) {
                var dragPx by remember(primary.id) { mutableFloatStateOf(0f) }
                val density = LocalDensity.current
                val thresholdPx = with(density) { 110.dp.toPx() }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(56.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .offset(x = with(density) { dragPx.toDp() })
                            .pointerInput(primary.id) {
                                detectHorizontalDragGestures(
                                    onDragEnd = {
                                        when {
                                            dragPx > thresholdPx -> answerPrimary(
                                                snapshots.size, primary.id
                                            )
                                            dragPx < -thresholdPx ->
                                                LephonoInCallService.rejectById(primary.id)
                                        }
                                        dragPx = 0f
                                    },
                                    onDragCancel = { dragPx = 0f }
                                ) { change, dragAmount ->
                                    change.consume()
                                    dragPx = (dragPx + dragAmount)
                                        .coerceIn(-thresholdPx * 1.4f, thresholdPx * 1.4f)
                                }
                            }
                    ) {
                        CallEndButton(
                            config = config,
                            label = stringResource(R.string.reject),
                            onClick = { LephonoInCallService.rejectById(primary.id) }
                        )
                        CallAnswerButton(
                            label = stringResource(R.string.answer),
                            sizeDp = config.endSizeDp,
                            showLabel = config.endShowLabel,
                            onClick = { answerPrimary(snapshots.size, primary.id) }
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = stringResource(R.string.swipe_answer),
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White.copy(alpha = 0.65f)
                    )
                }
            } else {
                CallEndButton(
                    config = config,
                    label = stringResource(R.string.end_call),
                    onClick = { LephonoInCallService.disconnectById(primary.id) }
                )
            }
            Spacer(Modifier.height(10.dp))
        }
    }
}

private fun answerPrimary(callCount: Int, primaryId: String) {
    if (callCount > 1) {
        LephonoInCallService.answerWaiting()
    } else {
        LephonoInCallService.answerById(primaryId)
    }
}

private data class GridItem(
    val glyph: CallGlyph,
    val label: String,
    val active: Boolean = false,
    val enabled: Boolean = true,
    val accent: Color? = null,
    val onClick: () -> Unit
)

@Composable
private fun MorePanel(
    primary: CallSnapshot,
    callCount: Int,
    canAddCall: Boolean,
    canChangeSim: Boolean,
    onHoldToggle: () -> Unit,
    onAddCall: () -> Unit,
    onMerge: () -> Unit,
    onSwap: () -> Unit,
    onChangeSim: () -> Unit,
    onNotes: () -> Unit,
    onCallmark: () -> Unit,
    onRemind: () -> Unit,
    onRoutes: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = Color.Black.copy(alpha = 0.45f),
            contentColor = Color.White
        )
    ) {
        Column(Modifier.padding(vertical = 8.dp)) {
            if (primary.isActive || primary.isHolding) {
                MoreRow(
                    CallGlyph.HOLD,
                    stringResource(
                        if (primary.isHolding) R.string.unhold else R.string.hold
                    ),
                    onHoldToggle
                )
            }
            if (canAddCall || callCount < 2) {
                MoreRow(CallGlyph.ADD_CALL, stringResource(R.string.add_call), onAddCall)
            }
            if (callCount > 1) {
                MoreRow(CallGlyph.MERGE, stringResource(R.string.merge_calls), onMerge)
                MoreRow(CallGlyph.SWAP, stringResource(R.string.swap_calls), onSwap)
            }
            if (canChangeSim) {
                MoreRow(CallGlyph.SIM, stringResource(R.string.change_sim), onChangeSim)
            }
            MoreRow(CallGlyph.NOTE, stringResource(R.string.add_callmark), onCallmark)
            MoreRow(CallGlyph.NOTE, stringResource(R.string.notes), onNotes)
            MoreRow(CallGlyph.HOLD, stringResource(R.string.remind_me), onRemind)
            MoreRow(CallGlyph.ROUTE, stringResource(R.string.audio_route), onRoutes)
        }
    }
}

@Composable
private fun MoreRow(glyph: CallGlyph, label: String, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(horizontal = 18.dp, vertical = 13.dp)
    ) {
        CallGlyphIcon(glyph, Color.White, Modifier.size(24.dp))
        Spacer(Modifier.width(16.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge, color = Color.White)
    }
}

@Composable
private fun NotesPanel(
    details: String,
    value: String,
    onChange: (String) -> Unit,
    savedNotes: List<Pair<Long, String>>,
    onSave: () -> Unit,
    onClose: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = Color.Black.copy(alpha = 0.45f),
            contentColor = Color.White
        )
    ) {
        Column(Modifier.padding(16.dp)) {
            if (details.isNotBlank()) {
                Text(
                    text = details,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.75f)
                )
                Spacer(Modifier.height(8.dp))
            }
            if (savedNotes.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.notes_at_time),
                    style = MaterialTheme.typography.labelLarge,
                    color = Color.White.copy(alpha = 0.85f)
                )
                Spacer(Modifier.height(6.dp))
                for ((offsetSec, text) in savedNotes) {
                    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                        Text(
                            text = formatDuration(offsetSec),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = Color.White
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = text,
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White.copy(alpha = 0.9f),
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
            }
            OutlinedTextField(
                value = value,
                onValueChange = onChange,
                label = { Text(stringResource(R.string.write_note)) },
                minLines = 2,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(6.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = stringResource(R.string.note_attached),
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.75f),
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = onClose) {
                    Text(stringResource(R.string.close), color = Color.White)
                }
                Button(onClick = onSave, enabled = value.isNotBlank()) {
                    Text(stringResource(R.string.save_note))
                }
            }
        }
    }
}

/** Tomorrow at 09:00 local, for the remind-me pickers. */
private fun tomorrowMorningMillis(): Long {
    val cal = java.util.Calendar.getInstance()
    cal.add(java.util.Calendar.DAY_OF_YEAR, 1)
    cal.set(java.util.Calendar.HOUR_OF_DAY, 9)
    cal.set(java.util.Calendar.MINUTE, 0)
    cal.set(java.util.Calendar.SECOND, 0)
    cal.set(java.util.Calendar.MILLISECOND, 0)
    return cal.timeInMillis
}

@Composable
private fun OtherCallCard(other: CallSnapshot, now: Long) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = Color.Black.copy(alpha = 0.45f),
            contentColor = Color.White
        )
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(
                text = other.headline,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Medium,
                color = Color.White
            )
            Text(
                text = buildString {
                    append(stateLabel(other, now))
                    if (other.lineLabel.isNotBlank()) append(" · ").append(other.lineLabel)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White.copy(alpha = 0.8f)
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                when {
                    other.isRinging -> {
                        Button(onClick = { LephonoInCallService.answerWaiting() }) {
                            Text(stringResource(R.string.answer_hold))
                        }
                        Button(onClick = { LephonoInCallService.rejectById(other.id) }) {
                            Text(stringResource(R.string.reject))
                        }
                    }
                    other.isHolding -> {
                        Button(onClick = { LephonoInCallService.swap() }) {
                            Text(stringResource(R.string.swap))
                        }
                        Button(onClick = { LephonoInCallService.unholdById(other.id) }) {
                            Text(stringResource(R.string.unhold))
                        }
                        TextButton(
                            onClick = { LephonoInCallService.disconnectById(other.id) }
                        ) { Text(stringResource(R.string.end_call), color = Color.White) }
                    }
                    other.isActive -> {
                        Button(onClick = { LephonoInCallService.holdById(other.id) }) {
                            Text(stringResource(R.string.hold))
                        }
                        TextButton(
                            onClick = { LephonoInCallService.disconnectById(other.id) }
                        ) { Text(stringResource(R.string.end_call), color = Color.White) }
                    }
                    else -> {
                        TextButton(
                            onClick = { LephonoInCallService.disconnectById(other.id) }
                        ) { Text(stringResource(R.string.end_call), color = Color.White) }
                    }
                }
            }
        }
    }
}

@Composable
private fun routeLabel(route: Int): String = stringResource(
    when (route) {
        CallAudioState.ROUTE_SPEAKER -> R.string.speaker
        CallAudioState.ROUTE_WIRED_HEADSET -> R.string.route_wired
        CallAudioState.ROUTE_BLUETOOTH -> R.string.bluetooth
        CallAudioState.ROUTE_STREAMING -> R.string.route_streaming
        CallAudioState.ROUTE_EARPIECE,
        CallAudioState.ROUTE_WIRED_OR_EARPIECE -> R.string.route_earpiece
        else -> R.string.route_audio
    }
)

@Composable
private fun RoutePicker(currentRoute: Int) {
    val supported = LephonoInCallService.supportedRoutes()
        .ifEmpty {
            listOf(CallAudioState.ROUTE_EARPIECE, CallAudioState.ROUTE_SPEAKER)
        }
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = Color.Black.copy(alpha = 0.45f),
            contentColor = Color.White
        )
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(16.dp)
        ) {
            Text(
                text = stringResource(R.string.audio_route),
                style = MaterialTheme.typography.labelLarge,
                color = Color.White.copy(alpha = 0.85f)
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (route in supported) {
                    FilterChip(
                        selected = route == currentRoute ||
                            (route == CallAudioState.ROUTE_EARPIECE &&
                                currentRoute == CallAudioState.ROUTE_WIRED_OR_EARPIECE),
                        onClick = {
                            if (route == CallAudioState.ROUTE_BLUETOOTH) {
                                LephonoInCallService.requestBluetooth()
                            } else {
                                LephonoInCallService.setAudioRoute(route)
                            }
                        },
                        label = { Text(routeLabel(route)) }
                    )
                }
            }
            val devices = LephonoInCallService.bluetoothDevices()
            if (devices.size > 1) {
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (device in devices) {
                        FilterChip(
                            selected = currentRoute == CallAudioState.ROUTE_BLUETOOTH,
                            onClick = { LephonoInCallService.requestBluetooth(device) },
                            label = {
                                Text(LephonoInCallService.bluetoothDeviceLabel(device))
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AccountPicker(
    context: Context,
    onPick: (Lines.AccountOption) -> Unit
) {
    val options = remember { Lines.accountOptions(context) }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = stringResource(R.string.call_using),
            style = MaterialTheme.typography.labelLarge,
            color = Color.White.copy(alpha = 0.85f)
        )
        Spacer(Modifier.height(8.dp))
        if (options.isEmpty()) {
            Text(
                text = stringResource(R.string.no_lines),
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White.copy(alpha = 0.8f)
            )
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (option in options) {
                    FilterChip(
                        selected = false,
                        onClick = { onPick(option) },
                        label = {
                            Text(
                                if (option.slot >= 0) {
                                    "${Lines.shortLabelForSlot(option.slot)} · ${option.label}"
                                } else {
                                    option.label
                                }
                            )
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun AddCallPanel(context: Context, onPlaced: () -> Unit) {
    var number by remember { mutableStateOf("") }
    var subId by remember { mutableStateOf(-1) }
    val badges = remember { Lines.badges(context) }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = Color.Black.copy(alpha = 0.45f),
            contentColor = Color.White
        )
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            OutlinedTextField(
                value = number,
                onValueChange = { number = it },
                label = { Text(stringResource(R.string.number_to_add)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            if (badges.size > 1) {
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = subId < 0,
                        onClick = { subId = -1 },
                        label = { Text(stringResource(R.string.default_line)) }
                    )
                    for (badge in badges) {
                        FilterChip(
                            selected = subId == badge.subId,
                            onClick = { subId = badge.subId },
                            label = { Text("${badge.shortLabel} · ${badge.label}") }
                        )
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = {
                        if (number.isNotBlank()) {
                            LephonoInCallService.addCall(
                                context, number,
                                subId = subId.takeIf { it >= 0 }
                            )
                            onPlaced()
                        }
                    }
                ) { Text(stringResource(R.string.call)) }
                TextButton(onClick = { LephonoInCallService.openAddCall(context) }) {
                    Text(stringResource(R.string.open_dialpad), color = Color.White)
                }
            }
        }
    }
}

/**
 * Blank the screen at the owner's ear (earpiece / wired routes only; speaker and
 * Bluetooth calls keep the screen usable). Released on dispose / route change.
 */
@Composable
private fun ProximityEffect(active: Boolean, route: Int) {
    val context = LocalContext.current
    val atEar = route == CallAudioState.ROUTE_EARPIECE ||
        route == CallAudioState.ROUTE_WIRED_HEADSET ||
        route == CallAudioState.ROUTE_WIRED_OR_EARPIECE
    DisposableEffect(active, atEar) {
        var wakeLock: PowerManager.WakeLock? = null
        if (active && atEar) {
            try {
                val pm = context.getSystemService(PowerManager::class.java)
                if (pm != null &&
                    pm.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK)
                ) {
                    wakeLock = pm.newWakeLock(
                        PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK,
                        "lephono:proximity"
                    ).apply {
                        setReferenceCounted(false)
                        // Safety timeout: never hold the screen off forever.
                        acquire(30 * 60 * 1000L)
                    }
                }
            } catch (t: Throwable) {
                wakeLock = null
            }
        }
        onDispose {
            try {
                wakeLock?.let { if (it.isHeld) it.release() }
            } catch (t: Throwable) {
            }
        }
    }
}

// ---- Note / recording filing ----------------------------------------------------

/**
 * A note or finished recording waiting for its call to end, stashed in prefs so
 * it survives the in-call activity being recreated or destroyed mid-call.
 * Consumed (and cleared) when the call ends; stale entries are dropped.
 */
private object PendingCallArtifacts {
    private const val PREFS = "lephono_pending_call_artifacts"
    private const val MAX_AGE_MS = 6 * 60 * 60 * 1000L

    data class Pending(
        val number: String = "",
        val note: String = "",
        val recordingPath: String? = null
    )

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun saveNote(context: Context, number: String, note: String) {
        try {
            val sp = prefs(context)
            // Several notes in one call: keep them all, in order, instead
            // of each Save overwriting the previous one.
            val existing = sp.getString("note", "").orEmpty()
            val sameCall = sp.getString("number", "").orEmpty()
                .let { it.isBlank() || it == number }
            val merged = if (existing.isNotBlank() && sameCall) {
                existing + "\n" + note
            } else {
                note
            }
            sp.edit()
                .putString("number", number)
                .putString("note", merged)
                .putLong("ts", System.currentTimeMillis())
                .apply()
        } catch (t: Throwable) {
        }
    }

    fun saveRecording(context: Context, number: String, path: String) {
        try {
            prefs(context).edit()
                .putString("number", number)
                .putString("recording", path)
                .putLong("ts", System.currentTimeMillis())
                .apply()
        } catch (t: Throwable) {
        }
    }

    /** Take the stash if it belongs to [number] (or [number] is null = any). */
    fun take(context: Context, number: String?): Pending {
        return try {
            val sp = prefs(context)
            val ts = sp.getLong("ts", 0L)
            val stashedNumber = sp.getString("number", "").orEmpty()
            val fresh = System.currentTimeMillis() - ts in 0..MAX_AGE_MS
            val matches = number.isNullOrBlank() || stashedNumber.isBlank() ||
                Phones.digits(stashedNumber).takeLast(7) ==
                Phones.digits(number).takeLast(7)
            val pending = if (fresh && matches) {
                Pending(
                    number = stashedNumber,
                    note = sp.getString("note", "").orEmpty(),
                    recordingPath = sp.getString("recording", null)
                )
            } else {
                Pending()
            }
            sp.edit().clear().apply()
            pending
        } catch (t: Throwable) {
            Pending()
        }
    }
}

/**
 * Attach the call note and/or recording path to this call's Recents entry via
 * [CallNotes]. The call-log row can lag the disconnect by a moment, so this
 * retries briefly on a detached IO scope (the activity is already finishing).
 * If no row is ever found the text is kept in a pending prefs entry rather
 * than silently lost. Never throws into the call flow.
 */
private fun fileCallArtifacts(
    context: Context,
    number: String,
    note: String,
    recordingPath: String?
) {
    val parts = buildList {
        if (note.isNotBlank()) add(note.trim())
        if (!recordingPath.isNullOrBlank()) {
            add(context.getString(R.string.recording_note_path, recordingPath))
        }
    }
    if (parts.isEmpty()) return
    val appContext = context.applicationContext
    CoroutineScope(Dispatchers.IO + SupervisorJob()).launch {
        try {
            var callId: Long? = null
            repeat(6) { attempt ->
                if (callId == null) {
                    if (attempt > 0) delay(2000)
                    callId = latestCallLogId(appContext, number)
                }
            }
            val id = callId
            if (id != null) {
                val existing = CallNotes.note(appContext, id)
                val merged = listOfNotNull(existing?.takeIf { it.isNotBlank() })
                    .plus(parts)
                    .joinToString("\n")
                CallNotes.setNote(appContext, id, merged)
            } else {
                appContext.getSharedPreferences(
                    "lephono_pending_call_artifacts", Context.MODE_PRIVATE
                ).edit()
                    .putString(
                        "unfiled_${System.currentTimeMillis()}",
                        (listOf(number) + parts).joinToString("\n")
                    )
                    .apply()
            }
        } catch (t: Throwable) {
        }
    }
}

private fun latestCallLogId(context: Context, number: String): Long? {
    if (number.isBlank()) return null
    if (ContextCompat.checkSelfPermission(
            context, Manifest.permission.READ_CALL_LOG
        ) != PackageManager.PERMISSION_GRANTED
    ) {
        return null
    }
    val wantedTail = Phones.digits(number).takeLast(7)
    if (wantedTail.length < 3) return null
    return try {
        context.contentResolver.query(
            CallLog.Calls.CONTENT_URI,
            arrayOf(CallLog.Calls._ID, CallLog.Calls.NUMBER),
            null,
            null,
            "${CallLog.Calls.DATE} DESC"
        )?.use { cursor ->
            var scanned = 0
            while (cursor.moveToNext() && scanned < 30) {
                scanned++
                val rowNumber = cursor.getString(1).orEmpty()
                if (Phones.digits(rowNumber).takeLast(7) == wantedTail) {
                    return@use cursor.getLong(0)
                }
            }
            null
        }
    } catch (t: Throwable) {
        null
    }
}

// ---- Labels -----------------------------------------------------------------------

/** Top-of-screen status line, Samsung style. */
@Composable
private fun headerStatus(snapshot: CallSnapshot): String {
    val res = when (snapshot.state) {
        Call.STATE_RINGING -> R.string.incoming_call
        Call.STATE_DIALING -> R.string.calling
        Call.STATE_CONNECTING -> R.string.connecting
        Call.STATE_SELECT_PHONE_ACCOUNT -> R.string.choose_line
        Call.STATE_HOLDING -> R.string.on_hold
        Call.STATE_ACTIVE -> R.string.ongoing_call
        Call.STATE_DISCONNECTING -> R.string.ending
        Call.STATE_DISCONNECTED -> R.string.ended
        else -> return ""
    }
    return stringResource(res)
}

@Composable
private fun stateLabel(snapshot: CallSnapshot, now: Long): String {
    if (snapshot.state == Call.STATE_ACTIVE) {
        val start = snapshot.connectTimeMillis
        return if (start > 0L) {
            formatDuration((now - start).coerceAtLeast(0L) / 1000)
        } else {
            stringResource(R.string.ongoing)
        }
    }
    val res = when (snapshot.state) {
        Call.STATE_RINGING -> R.string.incoming_call
        Call.STATE_DIALING -> R.string.dialling
        Call.STATE_CONNECTING -> R.string.connecting
        Call.STATE_SELECT_PHONE_ACCOUNT -> R.string.choose_line
        Call.STATE_HOLDING -> R.string.on_hold
        Call.STATE_DISCONNECTING -> R.string.ending
        Call.STATE_DISCONNECTED -> R.string.ended
        else -> return ""
    }
    return stringResource(res)
}

private fun initialsOf(name: String): String {
    val parts = name.trim().split(" ").filter { it.isNotEmpty() }
    return when {
        parts.isEmpty() -> "#"
        parts.size == 1 -> parts[0].take(1).uppercase()
        else -> (parts[0].take(1) + parts[1].take(1)).uppercase()
    }
}

private fun formatDuration(totalSeconds: Long): String {
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) {
        String.format(java.util.Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(java.util.Locale.US, "%02d:%02d", minutes, seconds)
    }
}
