package com.lephono.bisto.ui.screens

import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.lephono.bisto.R
import com.lephono.bisto.core.CallDurationGuard
import com.lephono.bisto.core.CallerReputation
import com.lephono.bisto.core.Group
import com.lephono.bisto.core.LineInfo
import com.lephono.bisto.core.VibrationPattern
import com.lephono.bisto.data.CallDurationGuardPrefs
import com.lephono.bisto.data.ReputationLookup
import com.lephono.bisto.data.RingtonePrefs
import com.lephono.bisto.data.VibrationPrefs
import com.lephono.bisto.ui.SectionCard
import com.lephono.bisto.ui.reputationLabelText
import com.lephono.bisto.ui.reputationReasonText

/**
 * 1.9.28 items 9/47/11/8 settings sections.
 *
 * Ringtone + vibration precedence, stated at the top of the section:
 * contact > group > SIM > system default. The per-contact ringtone is
 * the existing one on the contact screen; per-contact vibration is
 * [ContactVibrationRow] for that same screen. This section tunes the
 * group and SIM layers. Silent mode always wins at ring time.
 */

private sealed class PickTarget {
    data class ForGroup(val groupKey: String) : PickTarget()
    data class ForSim(val subId: Int) : PickTarget()
}

private sealed class PatternTarget {
    data class ForGroup(val groupKey: String, val title: String) : PatternTarget()
    data class ForSim(val subId: Int, val title: String) : PatternTarget()
    data class ForContact(val lookupKey: String) : PatternTarget()
}

@Composable
fun vibrationPatternLabel(pattern: VibrationPattern?): String =
    stringResource(
        when (pattern) {
            null -> R.string.i28c_vib_unset
            VibrationPattern.NONE -> R.string.i28c_vib_none
            VibrationPattern.SINGLE_LONG -> R.string.i28c_vib_single_long
            VibrationPattern.DOUBLE_SHORT -> R.string.i28c_vib_double_short
            VibrationPattern.TRIPLE_SHORT -> R.string.i28c_vib_triple_short
            VibrationPattern.HEARTBEAT -> R.string.i28c_vib_heartbeat
            VibrationPattern.SOS -> R.string.i28c_vib_sos
            VibrationPattern.RISING -> R.string.i28c_vib_rising
        }
    )

/** One-shot preview; an explicit tap in Settings is the consent. */
private fun previewPattern(context: android.content.Context, pattern: VibrationPattern) {
    if (pattern == VibrationPattern.NONE) return
    try {
        val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Vibrator::class.java)
        }
        vibrator?.vibrate(VibrationEffect.createWaveform(pattern.timings, -1))
    } catch (t: Throwable) {
    }
}

@Composable
private fun PatternPickerDialog(
    title: String,
    current: VibrationPattern?,
    onPick: (VibrationPattern?) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                val options: List<VibrationPattern?> =
                    listOf(null) + VibrationPattern.entries
                for (option in options) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                if (option != null) {
                                    previewPattern(context, option)
                                }
                                onPick(option)
                            }
                            .padding(vertical = 10.dp)
                    ) {
                        Text(
                            vibrationPatternLabel(option),
                            style = MaterialTheme.typography.bodyLarge,
                            color = if (option == current) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                            modifier = Modifier.weight(1f)
                        )
                        if (option == current) {
                            Text(
                                stringResource(R.string.i28c_vib_current),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
                Text(
                    stringResource(R.string.i28c_vib_silent_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        }
    )
}

@Composable
fun RingtoneVibrationSection(groups: List<Group>, lines: List<LineInfo>) {
    val context = LocalContext.current
    var tick by remember { mutableStateOf(0) }
    var pickTarget by remember { mutableStateOf<PickTarget?>(null) }
    var patternTarget by remember { mutableStateOf<PatternTarget?>(null) }

    val ringtoneLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val target = pickTarget
        pickTarget = null
        if (result.resultCode == android.app.Activity.RESULT_OK &&
            target != null
        ) {
            @Suppress("DEPRECATION")
            val uri = result.data?.getParcelableExtra<Uri>(
                RingtoneManager.EXTRA_RINGTONE_PICKED_URI
            )
            if (uri != null) {
                val title = try {
                    RingtoneManager.getRingtone(context, uri)
                        ?.getTitle(context) ?: ""
                } catch (t: Throwable) {
                    ""
                }
                val choice = RingtonePrefs.Choice(uri.toString(), title)
                when (target) {
                    is PickTarget.ForGroup ->
                        RingtonePrefs.setGroupChoice(
                            context, target.groupKey, choice
                        )
                    is PickTarget.ForSim ->
                        RingtonePrefs.setSimChoice(
                            context, target.subId, choice
                        )
                }
                tick++
            }
        }
    }

    fun launchPicker(target: PickTarget, existingUri: String?) {
        pickTarget = target
        val intent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
            putExtra(
                RingtoneManager.EXTRA_RINGTONE_TYPE,
                RingtoneManager.TYPE_RINGTONE
            )
            putExtra(
                RingtoneManager.EXTRA_RINGTONE_TITLE,
                context.getString(R.string.i28c_ring_pick)
            )
            putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
            putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
            if (!existingUri.isNullOrBlank()) {
                putExtra(
                    RingtoneManager.EXTRA_RINGTONE_EXISTING_URI,
                    Uri.parse(existingUri)
                )
            }
        }
        try {
            ringtoneLauncher.launch(intent)
        } catch (t: Throwable) {
            pickTarget = null
        }
    }

    SectionCard {
        Text(
            stringResource(R.string.i28c_ring_title),
            style = MaterialTheme.typography.titleMedium
        )
        Text(
            stringResource(R.string.i28c_ring_precedence),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.size(6.dp))
        Text(
            stringResource(R.string.i28c_ring_telecom_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Spacer(Modifier.size(12.dp))
        Text(
            stringResource(R.string.i28c_ring_groups),
            style = MaterialTheme.typography.titleSmall
        )
        if (groups.isEmpty()) {
            Text(
                stringResource(R.string.i28c_ring_no_groups),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        val groupChoices = remember(tick) {
            RingtonePrefs.groupChoices(context)
        }
        val groupPatterns = remember(tick) {
            VibrationPrefs.groupPatterns(context)
        }
        for (group in groups) {
            val choice = groupChoices[group.hideKey]
            val pattern = groupPatterns[group.hideKey]
            HorizontalDivider(Modifier.padding(vertical = 6.dp))
            Text(group.title, style = MaterialTheme.typography.bodyLarge)
            Text(
                stringResource(
                    R.string.i28c_ring_current,
                    choice?.title?.ifBlank { null }
                        ?: choice?.let {
                            stringResource(R.string.i28c_ring_custom)
                        }
                        ?: stringResource(R.string.i28c_ring_default)
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    launchPicker(PickTarget.ForGroup(group.hideKey), choice?.uri)
                }) { Text(stringResource(R.string.i28c_ring_pick)) }
                if (choice != null) {
                    TextButton(onClick = {
                        RingtonePrefs.setGroupChoice(
                            context, group.hideKey, null
                        )
                        tick++
                    }) { Text(stringResource(R.string.i28c_ring_clear)) }
                }
                TextButton(onClick = {
                    patternTarget = PatternTarget.ForGroup(
                        group.hideKey, group.title
                    )
                }) {
                    Text(
                        stringResource(
                            R.string.i28c_vib_row,
                            vibrationPatternLabel(pattern)
                        )
                    )
                }
            }
        }

        Spacer(Modifier.size(12.dp))
        Text(
            stringResource(R.string.i28c_ring_sims),
            style = MaterialTheme.typography.titleSmall
        )
        if (lines.isEmpty()) {
            Text(
                stringResource(R.string.i28c_fwd_no_sim),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        val simChoices = remember(tick) { RingtonePrefs.simChoices(context) }
        for (line in lines) {
            val label = line.label.ifBlank { line.carrier }
                .ifBlank { "SIM ${line.slot + 1}" }
            val choice = simChoices[line.subId]
            val pattern = VibrationPrefs.simPattern(context, line.subId)
            HorizontalDivider(Modifier.padding(vertical = 6.dp))
            Text(label, style = MaterialTheme.typography.bodyLarge)
            Text(
                stringResource(
                    R.string.i28c_ring_current,
                    choice?.title?.ifBlank { null }
                        ?: choice?.let {
                            stringResource(R.string.i28c_ring_custom)
                        }
                        ?: stringResource(R.string.i28c_ring_default)
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    launchPicker(PickTarget.ForSim(line.subId), choice?.uri)
                }) { Text(stringResource(R.string.i28c_ring_pick)) }
                if (choice != null) {
                    TextButton(onClick = {
                        RingtonePrefs.setSimChoice(context, line.subId, null)
                        tick++
                    }) { Text(stringResource(R.string.i28c_ring_clear)) }
                }
                TextButton(onClick = {
                    patternTarget = PatternTarget.ForSim(line.subId, label)
                }) {
                    Text(
                        stringResource(
                            R.string.i28c_vib_row,
                            vibrationPatternLabel(pattern)
                        )
                    )
                }
            }
        }
    }

    patternTarget?.let { target ->
        val current = when (target) {
            is PatternTarget.ForGroup ->
                VibrationPrefs.groupPattern(context, target.groupKey)
            is PatternTarget.ForSim ->
                VibrationPrefs.simPattern(context, target.subId)
            is PatternTarget.ForContact ->
                VibrationPrefs.contactPattern(context, target.lookupKey)
        }
        val title = when (target) {
            is PatternTarget.ForGroup -> target.title
            is PatternTarget.ForSim -> target.title
            is PatternTarget.ForContact ->
                stringResource(R.string.i28c_vib_contact_title)
        }
        PatternPickerDialog(
            title = stringResource(R.string.i28c_vib_pick_title, title),
            current = current,
            onPick = { pattern ->
                when (target) {
                    is PatternTarget.ForGroup -> VibrationPrefs
                        .setGroupPattern(context, target.groupKey, pattern)
                    is PatternTarget.ForSim -> VibrationPrefs
                        .setSimPattern(context, target.subId, pattern)
                    is PatternTarget.ForContact -> VibrationPrefs
                        .setContactPattern(context, target.lookupKey, pattern)
                }
                patternTarget = null
                tick++
            },
            onDismiss = { patternTarget = null }
        )
    }
}

/**
 * Per-contact vibration pattern row for the contact screen (item 47's
 * top layer). Coordinator: place beside the existing per-contact
 * ringtone row in ContactDetailScreen.
 */
@Composable
fun ContactVibrationRow(lookupKey: String) {
    val context = LocalContext.current
    var tick by remember { mutableStateOf(0) }
    var picking by remember { mutableStateOf(false) }
    val pattern = remember(tick, lookupKey) {
        VibrationPrefs.contactPattern(context, lookupKey)
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                stringResource(R.string.i28c_vib_contact_title),
                style = MaterialTheme.typography.bodyLarge
            )
            Text(
                vibrationPatternLabel(pattern),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        OutlinedButton(onClick = { picking = true }) {
            Text(stringResource(R.string.i28c_vib_pick))
        }
    }
    if (picking) {
        PatternPickerDialog(
            title = stringResource(
                R.string.i28c_vib_pick_title,
                stringResource(R.string.i28c_vib_contact_title)
            ),
            current = pattern,
            onPick = {
                VibrationPrefs.setContactPattern(context, lookupKey, it)
                picking = false
                tick++
            },
            onDismiss = { picking = false }
        )
    }
}

/** Item 11: duration-guard settings. Alert once; never ends the call. */
@Composable
fun CallDurationGuardSection() {
    val context = LocalContext.current
    var config by remember {
        mutableStateOf(CallDurationGuardPrefs.load(context))
    }
    var thresholdText by remember(config.thresholdMinutes) {
        mutableStateOf(config.thresholdMinutes.toString())
    }

    fun save(next: CallDurationGuard.Config) {
        config = next
        CallDurationGuardPrefs.save(context, next)
    }

    SectionCard {
        Text(
            stringResource(R.string.i28c_guard_title),
            style = MaterialTheme.typography.titleMedium
        )
        Text(
            stringResource(R.string.i28c_guard_body),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.size(8.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                stringResource(R.string.i28c_guard_enable),
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.weight(1f)
            )
            Switch(
                checked = config.enabled,
                onCheckedChange = { save(config.copy(enabled = it)) }
            )
        }
        if (config.enabled) {
            Spacer(Modifier.size(8.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                for (preset in listOf(5, 15, 30, 60)) {
                    FilterChip(
                        selected = config.thresholdMinutes == preset,
                        onClick = {
                            save(config.copy(thresholdMinutes = preset))
                        },
                        label = {
                            Text(
                                stringResource(
                                    R.string.i28c_guard_minutes, preset
                                )
                            )
                        }
                    )
                }
            }
            Spacer(Modifier.size(8.dp))
            OutlinedTextField(
                value = thresholdText,
                onValueChange = { text ->
                    thresholdText = text.filter { it.isDigit() }.take(3)
                    thresholdText.toIntOrNull()?.let { minutes ->
                        save(
                            config.copy(
                                thresholdMinutes = CallDurationGuard
                                    .clampThreshold(minutes)
                            )
                        )
                    }
                },
                label = { Text(stringResource(R.string.i28c_guard_threshold)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Number
                ),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.size(8.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    stringResource(R.string.i28c_guard_vibrate),
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.weight(1f)
                )
                Switch(
                    checked = config.vibrate,
                    onCheckedChange = { save(config.copy(vibrate = it)) }
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    stringResource(R.string.i28c_guard_notify),
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.weight(1f)
                )
                Switch(
                    checked = config.notify,
                    onCheckedChange = { save(config.copy(notify = it)) }
                )
            }
            Text(
                stringResource(R.string.i28c_guard_never_ends),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/**
 * Item 8: what the reputation label means, plus a check-a-number tool
 * so the owner can see the score and its reasons for any number.
 */
@Composable
fun ReputationInfoSection() {
    val context = LocalContext.current
    var number by remember { mutableStateOf("") }
    var assessment by remember {
        mutableStateOf<CallerReputation.Assessment?>(null)
    }

    SectionCard {
        Text(
            stringResource(R.string.i28c_rep_title),
            style = MaterialTheme.typography.titleMedium
        )
        Text(
            stringResource(R.string.i28c_rep_body),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.size(10.dp))
        OutlinedTextField(
            value = number,
            onValueChange = { number = it },
            label = { Text(stringResource(R.string.i28c_rep_check_number)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.size(8.dp))
        Button(
            onClick = {
                assessment = try {
                    ReputationLookup.assess(
                        context, number.trim(), isContact = false
                    )
                } catch (t: Throwable) {
                    null
                }
            },
            enabled = number.isNotBlank()
        ) { Text(stringResource(R.string.i28c_rep_check)) }

        assessment?.let { result ->
            Spacer(Modifier.size(10.dp))
            val label = reputationLabelText(result)
                ?: stringResource(R.string.i28c_rep_unknown)
            Text(
                stringResource(R.string.i28c_rep_chip, label, result.score),
                style = MaterialTheme.typography.titleSmall
            )
            Text(
                stringResource(
                    R.string.i28c_rep_history_count, result.totalCalls
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            for ((reason, count) in result.reasons) {
                Text(
                    "• " + reputationReasonText(reason, count),
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }
    }
}
