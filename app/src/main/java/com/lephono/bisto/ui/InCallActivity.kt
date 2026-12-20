package com.lephono.bisto.ui

import android.content.Context
import android.os.Bundle
import android.os.PowerManager
import android.telecom.Call
import android.telecom.CallAudioState
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lephono.bisto.platform.CallSnapshot
import com.lephono.bisto.platform.LephonoInCallService
import com.lephono.bisto.platform.Lines
import kotlinx.coroutines.delay

/**
 * In-call screen for one call, call waiting, held calls and conferences.
 *
 * State comes from [LephonoInCallService.snapshots] / [LephonoInCallService.audioState]
 * (no polling of a single "current" call any more); every button is a guarded service
 * helper addressed by call id, so the second call can be answered / held / rejected
 * without disturbing the first.
 *
 * Labels are hardcoded English, as this screen already was; string resources /
 * translations are the coordinator's slice.
 */
class InCallActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        setContent {
            LephonoTheme(theme = "dark", accentIndex = 0) {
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

@Composable
private fun InCallScreen(onFinish: () -> Unit, onBackground: () -> Unit) {
    val context = LocalContext.current
    val snapshots by LephonoInCallService.snapshots.collectAsState()
    val audioState by LephonoInCallService.audioState.collectAsState()
    val canAddCall by LephonoInCallService.canAddCall.collectAsState()

    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    var seenCall by remember { mutableStateOf(snapshots.isNotEmpty()) }
    var showKeypad by remember { mutableStateOf(false) }
    var showRoutes by remember { mutableStateOf(false) }
    var showAddCall by remember { mutableStateOf(false) }
    var dtmfDigits by remember { mutableStateOf("") }

    LaunchedEffect(snapshots.isNotEmpty()) {
        if (snapshots.isNotEmpty()) seenCall = true
    }

    // Finish when the last call goes away. If we were launched with no call at all
    // (stale full-screen intent), give Telecom a few seconds to deliver one first.
    LaunchedEffect(snapshots.isEmpty(), seenCall) {
        if (snapshots.isEmpty()) {
            if (seenCall) {
                delay(600)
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

    val primary = snapshots.firstOrNull { it.isRinging }
        ?: snapshots.firstOrNull { it.state == Call.STATE_SELECT_PHONE_ACCOUNT }
        ?: snapshots.firstOrNull { it.isDialingOrConnecting }
        ?: snapshots.firstOrNull { it.isActive }
        ?: snapshots.firstOrNull { it.isHolding }
        ?: snapshots.firstOrNull()
    val others = snapshots.filter { it.id != primary?.id }
    val route = audioState?.route ?: CallAudioState.ROUTE_EARPIECE
    val muted = audioState?.isMuted == true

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

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.size(24.dp))

        if (primary == null) {
            Text(
                text = "Call ended",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Light
            )
            return@Column
        }

        // ---- Primary call ---------------------------------------------------
        Text(
            text = primary.headline,
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Light
        )
        if (primary.displayName.isNotBlank() && primary.number.isNotBlank()) {
            Text(
                text = primary.number,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.size(8.dp))
        Text(
            text = stateLabel(primary, now),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (primary.lineLabel.isNotBlank()) {
            Spacer(Modifier.size(4.dp))
            Text(
                text = primary.lineLabel,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary
            )
        }
        if (primary.isConference) {
            Spacer(Modifier.size(4.dp))
            Text(
                text = if (primary.childCount > 0) {
                    "Conference · ${primary.childCount} participants"
                } else {
                    "Conference"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // ---- Choose a line (STATE_SELECT_PHONE_ACCOUNT) ----------------------
        if (primary.state == Call.STATE_SELECT_PHONE_ACCOUNT) {
            Spacer(Modifier.size(20.dp))
            AccountPicker(
                context = context,
                onPick = { option ->
                    LephonoInCallService.selectPhoneAccountById(primary.id, option.handle)
                }
            )
        }

        // ---- Other calls (waiting / held) -------------------------------------
        if (others.isNotEmpty()) {
            Spacer(Modifier.size(24.dp))
            for (other in others) {
                OtherCallCard(other = other, now = now)
                Spacer(Modifier.size(10.dp))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = { LephonoInCallService.merge() }) { Text("Merge") }
                Button(onClick = { LephonoInCallService.swap() }) { Text("Swap") }
            }
        }

        Spacer(Modifier.size(32.dp))

        // ---- In-call controls ---------------------------------------------------
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = { LephonoInCallService.toggleMuted() }) {
                Text(if (muted) "Unmute" else "Mute")
            }
            Button(onClick = { showRoutes = !showRoutes }) {
                Text(LephonoInCallService.routeLabel(route))
            }
            Button(onClick = { showKeypad = !showKeypad }) { Text("Keypad") }
        }
        Spacer(Modifier.size(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (primary.isActive || primary.isHolding) {
                Button(onClick = { LephonoInCallService.toggleHoldById(primary.id) }) {
                    Text(if (primary.isHolding) "Unhold" else "Hold")
                }
            }
            if (canAddCall || snapshots.size < 2) {
                Button(onClick = { showAddCall = !showAddCall }) { Text("Add call") }
            }
            if (snapshots.size > 1) {
                Button(onClick = { LephonoInCallService.merge() }) { Text("Merge") }
                Button(onClick = { LephonoInCallService.swap() }) { Text("Swap") }
            }
        }

        // ---- Audio route picker --------------------------------------------------
        if (showRoutes) {
            Spacer(Modifier.size(16.dp))
            RoutePicker(currentRoute = route)
        }

        // ---- DTMF keypad -----------------------------------------------------------
        if (showKeypad) {
            Spacer(Modifier.size(16.dp))
            if (dtmfDigits.isNotEmpty()) {
                Text(
                    text = dtmfDigits,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.size(8.dp))
            }
            val rows = listOf(
                listOf('1', '2', '3'),
                listOf('4', '5', '6'),
                listOf('7', '8', '9'),
                listOf('*', '0', '#')
            )
            for (row in rows) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    for (digit in row) {
                        Button(onClick = {
                            dtmfDigits += digit
                            LephonoInCallService.sendDtmfById(primary.id, digit)
                        }) { Text(digit.toString(), fontSize = 18.sp) }
                    }
                }
                Spacer(Modifier.size(8.dp))
            }
        }

        // ---- Add a second call -------------------------------------------------------
        if (showAddCall) {
            Spacer(Modifier.size(16.dp))
            AddCallPanel(
                context = context,
                onPlaced = { showAddCall = false }
            )
        }

        Spacer(Modifier.size(40.dp))

        // ---- Answer / reject / end -----------------------------------------------------
        Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
            if (primary.isRinging) {
                RoundCallButton(
                    label = "Reject",
                    colour = MaterialTheme.colorScheme.error,
                    onClick = { LephonoInCallService.rejectById(primary.id) }
                )
                RoundCallButton(
                    label = "Answer",
                    colour = MaterialTheme.colorScheme.primary,
                    onClick = {
                        if (snapshots.size > 1) {
                            LephonoInCallService.answerWaiting()
                        } else {
                            LephonoInCallService.answerById(primary.id)
                        }
                    }
                )
            } else {
                RoundCallButton(
                    label = "End",
                    colour = MaterialTheme.colorScheme.error,
                    onClick = { LephonoInCallService.disconnectById(primary.id) }
                )
            }
        }
        Spacer(Modifier.size(24.dp))
    }
}

@Composable
private fun RoundCallButton(label: String, colour: Color, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(76.dp)
            .background(colour, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        TextButton(onClick = onClick) {
            Text(label, fontSize = 14.sp, color = MaterialTheme.colorScheme.onPrimary)
        }
    }
}

@Composable
private fun OtherCallCard(other: CallSnapshot, now: Long) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(
                text = other.headline,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = buildString {
                    append(stateLabel(other, now))
                    if (other.lineLabel.isNotBlank()) append(" · ").append(other.lineLabel)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.size(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                when {
                    other.isRinging -> {
                        Button(onClick = { LephonoInCallService.answerWaiting() }) {
                            Text("Answer & hold")
                        }
                        Button(onClick = { LephonoInCallService.rejectById(other.id) }) {
                            Text("Reject")
                        }
                    }
                    other.isHolding -> {
                        Button(onClick = { LephonoInCallService.swap() }) { Text("Swap") }
                        Button(onClick = { LephonoInCallService.unholdById(other.id) }) {
                            Text("Unhold")
                        }
                        TextButton(onClick = { LephonoInCallService.disconnectById(other.id) }) {
                            Text("End")
                        }
                    }
                    other.isActive -> {
                        Button(onClick = { LephonoInCallService.holdById(other.id) }) {
                            Text("Hold")
                        }
                        TextButton(onClick = { LephonoInCallService.disconnectById(other.id) }) {
                            Text("End")
                        }
                    }
                    else -> {
                        TextButton(onClick = { LephonoInCallService.disconnectById(other.id) }) {
                            Text("End")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RoutePicker(currentRoute: Int) {
    val supported = LephonoInCallService.supportedRoutes()
        .ifEmpty {
            listOf(CallAudioState.ROUTE_EARPIECE, CallAudioState.ROUTE_SPEAKER)
        }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = "Audio route",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.size(8.dp))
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
                    label = { Text(LephonoInCallService.routeLabel(route)) }
                )
            }
        }
        val devices = LephonoInCallService.bluetoothDevices()
        if (devices.size > 1) {
            Spacer(Modifier.size(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (device in devices) {
                    FilterChip(
                        selected = currentRoute == CallAudioState.ROUTE_BLUETOOTH,
                        onClick = { LephonoInCallService.requestBluetooth(device) },
                        label = { Text(LephonoInCallService.bluetoothDeviceLabel(device)) }
                    )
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
            text = "Call using",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.size(8.dp))
        if (options.isEmpty()) {
            Text(
                text = "No lines available",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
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

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        OutlinedTextField(
            value = number,
            onValueChange = { number = it },
            label = { Text("Number to add") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        if (badges.size > 1) {
            Spacer(Modifier.size(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = subId < 0,
                    onClick = { subId = -1 },
                    label = { Text("Default line") }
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
        Spacer(Modifier.size(10.dp))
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
            ) { Text("Call") }
            TextButton(onClick = { LephonoInCallService.openAddCall(context) }) {
                Text("Open dialpad")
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

private fun stateLabel(snapshot: CallSnapshot, now: Long): String = when (snapshot.state) {
    Call.STATE_RINGING -> "Incoming call"
    Call.STATE_DIALING -> "Dialling…"
    Call.STATE_CONNECTING -> "Connecting…"
    Call.STATE_SELECT_PHONE_ACCOUNT -> "Choose a line"
    Call.STATE_HOLDING -> "On hold"
    Call.STATE_ACTIVE -> {
        val start = snapshot.connectTimeMillis
        if (start > 0L) formatDuration((now - start).coerceAtLeast(0L) / 1000) else "Ongoing"
    }
    Call.STATE_DISCONNECTING -> "Ending…"
    Call.STATE_DISCONNECTED -> "Ended"
    else -> ""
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
