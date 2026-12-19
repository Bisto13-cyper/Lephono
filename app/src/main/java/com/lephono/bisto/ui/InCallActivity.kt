package com.lephono.bisto.ui

import android.os.Bundle
import android.telecom.Call
import androidx.activity.ComponentActivity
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lephono.bisto.platform.LephonoInCallService
import kotlinx.coroutines.delay

class InCallActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        setContent {
            LephonoTheme(theme = "dark", accentIndex = 0) {
                Surface(color = MaterialTheme.colorScheme.background) {
                    InCallScreen(onFinish = { finish() })
                }
            }
        }
    }
}

@Composable
private fun InCallScreen(onFinish: () -> Unit) {
    var state by remember { mutableStateOf(LephonoInCallService.current?.state ?: Call.STATE_DISCONNECTED) }
    var number by remember { mutableStateOf("") }
    var seconds by remember { mutableStateOf(0L) }
    var muted by remember { mutableStateOf(false) }
    var speaker by remember { mutableStateOf(false) }
    var keypad by remember { mutableStateOf(false) }
    var held by remember { mutableStateOf(false) }

    androidx.compose.runtime.LaunchedEffect(Unit) {
        var connectedAt = 0L
        while (true) {
            val call = LephonoInCallService.current
            state = call?.state ?: Call.STATE_DISCONNECTED
            val handle = call?.details?.handle?.schemeSpecificPart
            if (!handle.isNullOrBlank()) number = handle
            if (state == Call.STATE_ACTIVE && connectedAt == 0L) connectedAt = System.currentTimeMillis()
            if (connectedAt > 0L) seconds = (System.currentTimeMillis() - connectedAt) / 1000
            if (state == Call.STATE_DISCONNECTED) {
                onFinish()
                break
            }
            delay(400)
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = if (number.isBlank()) "" else number,
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Light
        )
        Spacer(Modifier.size(8.dp))
        Text(
            text = when (state) {
                Call.STATE_RINGING -> "Incoming"
                Call.STATE_DIALING -> "Dialling"
                Call.STATE_ACTIVE -> String.format(java.util.Locale.US, "%02d:%02d", seconds / 60, seconds % 60)
                Call.STATE_HOLDING -> "On hold"
                else -> ""
            },
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Spacer(Modifier.size(40.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = {
                muted = !muted
                LephonoInCallService.setMuted(muted)
            }) { Text(if (muted) "Unmute" else "Mute") }
            Button(onClick = {
                speaker = !speaker
                LephonoInCallService.setSpeaker(speaker)
            }) { Text(if (speaker) "Earpiece" else "Speaker") }
            Button(onClick = { keypad = !keypad }) { Text("Keypad") }
            Button(onClick = {
                held = !held
                try {
                    if (held) LephonoInCallService.current?.hold()
                    else LephonoInCallService.current?.unhold()
                } catch (t: Throwable) {
                }
            }) { Text(if (held) "Unhold" else "Hold") }
        }

        if (keypad) {
            Spacer(Modifier.size(16.dp))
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
                            try {
                                LephonoInCallService.current?.playDtmfTone(digit)
                                LephonoInCallService.current?.stopDtmfTone()
                            } catch (t: Throwable) {
                            }
                        }) { Text(digit.toString()) }
                    }
                }
            }
        }

        Spacer(Modifier.size(40.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
            if (state == Call.STATE_RINGING) {
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .background(MaterialTheme.colorScheme.primary, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    TextButton(onClick = {
                        try {
                            LephonoInCallService.current?.answer(0)
                        } catch (t: Throwable) {
                        }
                    }) { Text("Answer") }
                }
            }
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .background(MaterialTheme.colorScheme.error, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                TextButton(onClick = {
                    try {
                        LephonoInCallService.current?.disconnect()
                    } catch (t: Throwable) {
                    }
                    onFinish()
                }) { Text("End", fontSize = 14.sp) }
            }
        }
    }
}
