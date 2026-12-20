package com.lephono.bisto.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lephono.bisto.R
import com.lephono.bisto.core.Phones
import com.lephono.bisto.data.IncomingCallStyle
import com.lephono.bisto.data.Prefs
import com.lephono.bisto.platform.CallSnapshot
import com.lephono.bisto.platform.LephonoInCallService

/**
 * SQUARE incoming-call style: a centered card over whatever the owner is doing,
 * instead of taking the whole screen. Only ever launched while unlocked — on the
 * lock screen the full-screen call UI always wins (CallNotification.effectiveStyle).
 * Answer hands over to the full in-call screen; Reject ends the ringing call;
 * if the call state moves on without this card (answered/rejected elsewhere,
 * caller hung up) the card closes itself.
 */
class IncomingSquareActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Deliberately NOT showWhenLocked / turnScreenOn: locked = full-screen.
        setShowWhenLocked(false)
        setTurnScreenOn(false)
        val settings = try {
            Prefs(applicationContext).load()
        } catch (t: Throwable) {
            null
        }
        setContent {
            LephonoTheme(
                theme = settings?.theme ?: "dark",
                accentIndex = settings?.accent ?: 0,
                customAccent = settings?.customAccent ?: 0
            ) {
                IncomingSquareScreen(
                    onAnswered = {
                        try {
                            startActivity(
                                LephonoInCallService.inCallIntent(applicationContext)
                            )
                        } catch (t: Throwable) {
                        }
                        finish()
                    },
                    onClose = { finish() }
                )
            }
        }
    }

    companion object {
        const val EXTRA_CALL_ID = "com.lephono.bisto.extra.SQUARE_CALL_ID"

        fun intent(context: Context, callId: String? = null): Intent =
            Intent(context, IncomingSquareActivity::class.java)
                .addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP
                )
                .apply { if (callId != null) putExtra(EXTRA_CALL_ID, callId) }
    }
}

@Composable
private fun IncomingSquareScreen(onAnswered: () -> Unit, onClose: () -> Unit) {
    val snapshots = LephonoInCallService.snapshots.collectAsState().value
    val ringing = snapshots.firstOrNull { it.isRinging }
    var seenRinging by remember { mutableStateOf(false) }

    LaunchedEffect(ringing?.id, snapshots.size) {
        if (ringing != null) {
            seenRinging = true
        } else if (seenRinging) {
            // Answered elsewhere -> full UI; gone -> just close.
            if (snapshots.any { it.isActive || it.isDialingOrConnecting }) {
                onAnswered()
            } else {
                onClose()
            }
        }
    }

    // Back dismisses the card only; the call keeps ringing and the notification
    // (with Answer/Reject) is still there.
    BackHandler { onClose() }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.45f))
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        val call = ringing ?: snapshots.firstOrNull()
        if (call != null) {
            IncomingSquareCard(
                name = call.headline,
                number = call.number,
                lineLabel = call.lineLabel,
                photoUri = call.contactPhotoUri.ifBlank { null },
                onAnswer = {
                    val ok = if (LephonoInCallService.hasMultipleCalls()) {
                        LephonoInCallService.answerWaiting()
                    } else {
                        LephonoInCallService.answerById(call.id)
                    }
                    if (ok) onAnswered() else onClose()
                },
                onReject = {
                    LephonoInCallService.rejectById(call.id)
                    onClose()
                }
            )
        }
    }
}

/** The square card itself, shared by the activity and the Settings preview. */
@Composable
fun IncomingSquareCard(
    name: String,
    number: String,
    lineLabel: String,
    photoUri: String?,
    onAnswer: () -> Unit,
    onReject: () -> Unit
) {
    Card(
        modifier = Modifier.widthIn(max = 340.dp).fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        )
    ) {
        Column(
            Modifier.padding(horizontal = 24.dp, vertical = 26.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                stringResource(R.string.incoming_call),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.size(16.dp))
            PhotoAvatar(
                photoUri = photoUri,
                initials = initialsOf(name),
                colour = ContactColours[0],
                size = 88
            )
            Spacer(Modifier.size(14.dp))
            Text(
                name,
                style = MaterialTheme.typography.headlineSmall,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (number.isNotBlank() && number != name) {
                Text(
                    Phones.format(number),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
            if (lineLabel.isNotBlank()) {
                Spacer(Modifier.size(4.dp))
                Text(
                    lineLabel,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    textAlign = TextAlign.Center
                )
            }
            Spacer(Modifier.size(22.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Button(
                    onClick = onReject,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = Color.White
                    )
                ) {
                    Icon(Icons.Filled.Close, contentDescription = null)
                    Spacer(Modifier.size(6.dp))
                    Text(stringResource(R.string.reject))
                }
                Button(
                    onClick = onAnswer,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFF2E9E5B),
                        contentColor = Color.White
                    )
                ) {
                    Icon(Icons.Filled.Call, contentDescription = null)
                    Spacer(Modifier.size(6.dp))
                    Text(stringResource(R.string.answer))
                }
            }
        }
    }
}

/**
 * Settings preview for the three incoming-call styles. Integration: show one of
 * these under the style picker (Prefs.KEY_INCOMING_STYLE / Prefs.incomingStyle).
 * Non-interactive mock except SQUARE, which reuses the real card.
 */
@Composable
fun IncomingStylePreview(
    style: IncomingCallStyle,
    name: String? = null, // sample caller; defaults to R.string.sample_caller
    number: String = "+20 100 123 4567",
    lineLabel: String = "SIM 1",
    photoUri: String? = null
) {
    val sampleName = name ?: stringResource(R.string.sample_caller)
    when (style) {
        IncomingCallStyle.SQUARE -> Box(
            Modifier
                .fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.35f), RoundedCornerShape(18.dp))
                .padding(18.dp),
            contentAlignment = Alignment.Center
        ) {
            IncomingSquareCard(
                name = sampleName,
                number = number,
                lineLabel = lineLabel,
                photoUri = photoUri,
                onAnswer = {},
                onReject = {}
            )
        }
        IncomingCallStyle.TOP -> Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surfaceVariant
        ) {
            Row(
                Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                PhotoAvatar(
                    photoUri = photoUri,
                    initials = initialsOf(sampleName),
                    colour = ContactColours[0],
                    size = 44
                )
                Spacer(Modifier.size(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        sampleName,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        stringResource(
                            R.string.incoming_preview_line,
                            Phones.format(number), lineLabel
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                TextButton(onClick = {}) { Text(stringResource(R.string.reject)) }
                TextButton(onClick = {}) { Text(stringResource(R.string.answer)) }
            }
        }
        IncomingCallStyle.FULL -> Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.background
        ) {
            Column(
                Modifier.padding(vertical = 26.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                PhotoAvatar(
                    photoUri = photoUri,
                    initials = initialsOf(sampleName),
                    colour = ContactColours[0],
                    size = 72
                )
                Spacer(Modifier.size(12.dp))
                Text(sampleName, style = MaterialTheme.typography.titleLarge)
                Text(
                    Phones.format(number),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    lineLabel,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.size(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                    Button(
                        onClick = {},
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = Color.White
                        )
                    ) { Text(stringResource(R.string.reject)) }
                    Button(
                        onClick = {},
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFF2E9E5B),
                            contentColor = Color.White
                        )
                    ) { Text(stringResource(R.string.answer)) }
                }
            }
        }
    }
}

private fun initialsOf(name: String): String {
    val parts = name.trim().split(" ").filter { it.isNotEmpty() }
    return when {
        parts.isEmpty() -> "#"
        parts.size == 1 -> parts[0].take(1)
        else -> parts[0].take(1) + parts[1].take(1)
    }
}

/** Snapshot -> square-card fields, for callers that already hold a snapshot. */
fun CallSnapshot.squareFields(): Triple<String, String, String> =
    Triple(headline, number, lineLabel)

