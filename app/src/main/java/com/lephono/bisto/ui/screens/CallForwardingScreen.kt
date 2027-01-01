package com.lephono.bisto.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.lephono.bisto.R
import com.lephono.bisto.core.CallForwarding
import com.lephono.bisto.core.LineInfo
import com.lephono.bisto.data.CallForwardingStore
import com.lephono.bisto.platform.Ussd
import com.lephono.bisto.ui.SectionCard
import java.text.DateFormat
import java.util.Date

/**
 * 1.9.28 item 7: call-forwarding manager section.
 *
 * Per SIM, per kind (unconditional / busy / no-reply / unreachable):
 * activate (register + activate with a target number), deactivate,
 * erase and status query, each behind a confirmation that shows the
 * exact MMI code and SIM before anything is sent.
 *
 * The state shown is honest: Android gives no public API to read
 * forwarding back and the network's answer appears in the system's
 * MMI dialog, so this section shows "last sent from Lephono" (with
 * time) and sends the query code for the real answer — it never
 * claims forwarding is on or off from having sent a code. If a
 * carrier does return a text response, it is classified by
 * [CallForwarding.parseResponse] and shown verbatim.
 */
@Composable
fun CallForwardingSection(lines: List<LineInfo>) {
    val context = LocalContext.current
    var tick by remember { mutableStateOf(0) }
    var subId by remember(lines) {
        mutableStateOf(lines.firstOrNull()?.subId ?: -1)
    }
    var kind by remember { mutableStateOf(CallForwarding.Kind.UNCONDITIONAL) }
    var target by remember { mutableStateOf("") }
    var delaySeconds by remember { mutableStateOf<Int?>(null) }
    var targetError by remember { mutableStateOf(false) }
    var pending by remember {
        mutableStateOf<Pair<CallForwarding.Action, String>?>(null)
    }
    var message by remember { mutableStateOf<String?>(null) }

    val simLabel = lines.firstOrNull { it.subId == subId }?.let {
        it.label.ifBlank { it.carrier }.ifBlank { "SIM ${it.slot + 1}" }
    } ?: stringResource(R.string.i28c_fwd_no_sim)

    fun kindLabel(k: CallForwarding.Kind): Int = when (k) {
        CallForwarding.Kind.UNCONDITIONAL -> R.string.i28c_fwd_unconditional
        CallForwarding.Kind.BUSY -> R.string.i28c_fwd_busy
        CallForwarding.Kind.NO_REPLY -> R.string.i28c_fwd_no_reply
        CallForwarding.Kind.UNREACHABLE -> R.string.i28c_fwd_unreachable
    }

    fun request(action: CallForwarding.Action) {
        val needsTarget =
            action == CallForwarding.Action.REGISTER_AND_ACTIVATE
        val normalized = if (needsTarget) {
            CallForwarding.normalizeTarget(target)
        } else {
            null
        }
        if (needsTarget && normalized == null) {
            targetError = true
            return
        }
        targetError = false
        val code = CallForwarding.code(
            kind = kind,
            action = action,
            target = normalized,
            delaySeconds = if (kind == CallForwarding.Kind.NO_REPLY &&
                needsTarget
            ) {
                delaySeconds
            } else {
                null
            }
        )
        if (code == null) {
            targetError = needsTarget
            message = context.getString(R.string.i28c_fwd_bad_code)
            return
        }
        message = null
        pending = action to code
    }

    SectionCard {
        Text(
            stringResource(R.string.i28c_fwd_title),
            style = MaterialTheme.typography.titleMedium
        )
        Text(
            stringResource(R.string.i28c_fwd_body),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.size(10.dp))

        if (lines.isEmpty()) {
            Text(
                stringResource(R.string.i28c_fwd_no_sim),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error
            )
            return@SectionCard
        }

        // SIM picker: forwarding is per line, never Auto.
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.horizontalScroll(rememberScrollState())
        ) {
            for (line in lines) {
                FilterChip(
                    selected = subId == line.subId,
                    onClick = { subId = line.subId; message = null },
                    label = {
                        Text(
                            line.label.ifBlank { line.carrier }
                                .ifBlank { "SIM ${line.slot + 1}" }
                        )
                    }
                )
            }
        }
        Spacer(Modifier.size(8.dp))

        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.horizontalScroll(rememberScrollState())
        ) {
            for (k in CallForwarding.Kind.entries) {
                FilterChip(
                    selected = kind == k,
                    onClick = { kind = k; message = null },
                    label = { Text(stringResource(kindLabel(k))) }
                )
            }
        }
        Spacer(Modifier.size(8.dp))
        Text(
            stringResource(
                when (kind) {
                    CallForwarding.Kind.UNCONDITIONAL ->
                        R.string.i28c_fwd_unconditional_desc
                    CallForwarding.Kind.BUSY -> R.string.i28c_fwd_busy_desc
                    CallForwarding.Kind.NO_REPLY ->
                        R.string.i28c_fwd_no_reply_desc
                    CallForwarding.Kind.UNREACHABLE ->
                        R.string.i28c_fwd_unreachable_desc
                }
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.size(10.dp))

        OutlinedTextField(
            value = target,
            onValueChange = { target = it; targetError = false },
            label = { Text(stringResource(R.string.i28c_fwd_target)) },
            placeholder = { Text(stringResource(R.string.i28c_fwd_target_hint)) },
            singleLine = true,
            isError = targetError,
            supportingText = if (targetError) {
                { Text(stringResource(R.string.i28c_fwd_target_error)) }
            } else {
                null
            },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
            modifier = Modifier.fillMaxWidth()
        )

        if (kind == CallForwarding.Kind.NO_REPLY) {
            Spacer(Modifier.size(8.dp))
            Text(
                stringResource(R.string.i28c_fwd_delay),
                style = MaterialTheme.typography.bodyMedium
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.horizontalScroll(rememberScrollState())
            ) {
                FilterChip(
                    selected = delaySeconds == null,
                    onClick = { delaySeconds = null },
                    label = { Text(stringResource(R.string.i28c_fwd_delay_default)) }
                )
                for (seconds in CallForwarding.NO_REPLY_DELAYS) {
                    FilterChip(
                        selected = delaySeconds == seconds,
                        onClick = { delaySeconds = seconds },
                        label = {
                            Text(
                                stringResource(
                                    R.string.i28c_fwd_delay_seconds, seconds
                                )
                            )
                        }
                    )
                }
            }
        }

        Spacer(Modifier.size(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = {
                    request(CallForwarding.Action.REGISTER_AND_ACTIVATE)
                }
            ) { Text(stringResource(R.string.i28c_fwd_activate)) }
            OutlinedButton(
                onClick = { request(CallForwarding.Action.DEACTIVATE) }
            ) { Text(stringResource(R.string.i28c_fwd_deactivate)) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = { request(CallForwarding.Action.QUERY) }
            ) { Text(stringResource(R.string.i28c_fwd_query)) }
            TextButton(
                onClick = { request(CallForwarding.Action.ERASE) }
            ) { Text(stringResource(R.string.i28c_fwd_erase)) }
        }

        val last = remember(tick, subId, kind) {
            CallForwardingStore.lastSent(context, subId, kind)
        }
        if (last != null) {
            Spacer(Modifier.size(8.dp))
            HorizontalDivider()
            Spacer(Modifier.size(8.dp))
            val whenText = remember(last.sentAtMillis) {
                DateFormat.getDateTimeInstance(
                    DateFormat.MEDIUM, DateFormat.SHORT
                ).format(Date(last.sentAtMillis))
            }
            Text(
                stringResource(
                    R.string.i28c_fwd_last_sent,
                    stringResource(
                        when (last.action) {
                            CallForwarding.Action.REGISTER_AND_ACTIVATE,
                            CallForwarding.Action.ACTIVATE ->
                                R.string.i28c_fwd_activate
                            CallForwarding.Action.DEACTIVATE ->
                                R.string.i28c_fwd_deactivate
                            CallForwarding.Action.ERASE ->
                                R.string.i28c_fwd_erase
                            CallForwarding.Action.QUERY ->
                                R.string.i28c_fwd_query
                        }
                    ),
                    last.code,
                    whenText
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                stringResource(R.string.i28c_fwd_last_sent_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        message?.let {
            Spacer(Modifier.size(8.dp))
            Text(it, style = MaterialTheme.typography.bodyMedium)
        }
    }

    pending?.let { (action, code) ->
        AlertDialog(
            onDismissRequest = { pending = null },
            title = {
                Text(
                    stringResource(
                        when (action) {
                            CallForwarding.Action.REGISTER_AND_ACTIVATE,
                            CallForwarding.Action.ACTIVATE ->
                                R.string.i28c_fwd_confirm_activate
                            CallForwarding.Action.DEACTIVATE ->
                                R.string.i28c_fwd_confirm_deactivate
                            CallForwarding.Action.ERASE ->
                                R.string.i28c_fwd_confirm_erase
                            CallForwarding.Action.QUERY ->
                                R.string.i28c_fwd_confirm_query
                        }
                    )
                )
            },
            text = {
                Column {
                    Text(
                        stringResource(
                            R.string.i28c_fwd_confirm_body,
                            stringResource(kindLabel(kind)),
                            simLabel,
                            code
                        )
                    )
                    Spacer(Modifier.size(8.dp))
                    Text(
                        stringResource(R.string.i28c_fwd_confirm_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    pending = null
                    val sentKind = kind
                    val sentSubId = subId
                    val sentTarget =
                        if (action ==
                            CallForwarding.Action.REGISTER_AND_ACTIVATE
                        ) {
                            CallForwarding.normalizeTarget(target) ?: ""
                        } else {
                            ""
                        }
                    Ussd.send(context, code, sentSubId) { result ->
                        when (result) {
                            Ussd.Result.HandedOff -> {
                                CallForwardingStore.record(
                                    context,
                                    CallForwardingStore.LastSent(
                                        subId = sentSubId,
                                        kind = sentKind,
                                        action = action,
                                        target = sentTarget,
                                        code = code,
                                        sentAtMillis =
                                            System.currentTimeMillis()
                                    )
                                )
                                tick++
                                message = context.getString(
                                    R.string.i28c_fwd_sent_system
                                )
                            }
                            is Ussd.Result.Response -> {
                                CallForwardingStore.record(
                                    context,
                                    CallForwardingStore.LastSent(
                                        subId = sentSubId,
                                        kind = sentKind,
                                        action = action,
                                        target = sentTarget,
                                        code = code,
                                        sentAtMillis =
                                            System.currentTimeMillis()
                                    )
                                )
                                tick++
                                val parsed = CallForwarding
                                    .parseResponse(result.text)
                                message = context.getString(
                                    when (parsed.state) {
                                        CallForwarding.NetworkState.ACTIVE ->
                                            R.string.i28c_fwd_state_active
                                        CallForwarding.NetworkState.INACTIVE ->
                                            R.string.i28c_fwd_state_inactive
                                        CallForwarding.NetworkState.UNKNOWN ->
                                            R.string.i28c_fwd_state_unknown
                                    }
                                ) + if (parsed.raw.isNotBlank()) {
                                    "\n" + parsed.raw
                                } else {
                                    ""
                                }
                            }
                            Ussd.Result.NeedsSimChoice ->
                                message = context.getString(
                                    R.string.i28c_fwd_pick_sim
                                )
                            Ussd.Result.PermissionDenied ->
                                message = context.getString(
                                    R.string.i28c_fwd_no_permission
                                )
                            Ussd.Result.TimedOut ->
                                message = context.getString(
                                    R.string.i28c_fwd_timed_out
                                )
                            else ->
                                message = context.getString(
                                    R.string.i28c_fwd_failed
                                )
                        }
                    }
                }) { Text(stringResource(R.string.i28c_fwd_send)) }
            },
            dismissButton = {
                TextButton(onClick = { pending = null }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }
}
