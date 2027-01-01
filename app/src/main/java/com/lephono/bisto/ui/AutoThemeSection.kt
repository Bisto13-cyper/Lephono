package com.lephono.bisto.ui

import android.app.TimePickerDialog
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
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
import androidx.compose.ui.unit.dp
import com.lephono.bisto.R
import com.lephono.bisto.core.AutoTheme
import com.lephono.bisto.core.Settings
import com.lephono.bisto.data.AutoThemeStore
import com.lephono.bisto.data.SavedThemes
import com.lephono.bisto.data.ThemePresets
import java.time.LocalDateTime

/**
 * Auto Theme by Time UI (1.9.28 item 32). Drop into the Theme
 * Manager. Every change saves the config and applies the current
 * slot immediately; afterwards MainActivity's resume check
 * (AutoThemeStore.applyIfDue) does the switching. The body text
 * states the honest limits: device clock only, checked on resume,
 * a manual change is kept until the next switch time.
 */
@Composable
fun AutoThemeSection(
    settings: Settings,
    set: ((Settings) -> Settings) -> Unit
) {
    val context = LocalContext.current
    var config by remember { mutableStateOf(AutoThemeStore.load(context)) }
    var pickingSlot by remember { mutableStateOf<AutoTheme.Slot?>(null) }

    fun saveAndApply(next: AutoTheme.Config) {
        config = next
        AutoThemeStore.save(context, next)
        if (next.enabled && next.isValid) {
            AutoThemeStore.applyNow(context, settings)?.let { applied ->
                set { applied }
            }
        }
    }

    SectionCard {
        Text(
            text = stringResource(R.string.i28f_auto_title),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(Modifier.size(4.dp))
        Text(
            text = stringResource(R.string.i28f_auto_body),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.size(6.dp))

        SettingsRow(
            title = stringResource(R.string.i28f_auto_enable),
            trailing = {
                Switch(
                    checked = config.enabled,
                    onCheckedChange = { enabled ->
                        var next = config.copy(enabled = enabled)
                        if (enabled && next.dayRef.isBlank()) {
                            next = next.copy(
                                dayRef = AutoTheme.presetRef("paper")
                            )
                        }
                        if (enabled && next.nightRef.isBlank()) {
                            next = next.copy(
                                nightRef = AutoTheme.presetRef("graphite")
                            )
                        }
                        saveAndApply(next)
                    }
                )
            }
        )

        SlotRow(
            title = stringResource(R.string.i28f_auto_day_theme),
            refLabel = refLabel(config.dayRef),
            startMinute = config.dayStartMinute,
            arabicDigits = settings.arabicDigits,
            onPickTheme = { pickingSlot = AutoTheme.Slot.DAY },
            onPickTime = {
                showTimePicker(context, config.dayStartMinute) { minute ->
                    saveAndApply(config.copy(dayStartMinute = minute))
                }
            }
        )
        SlotRow(
            title = stringResource(R.string.i28f_auto_night_theme),
            refLabel = refLabel(config.nightRef),
            startMinute = config.nightStartMinute,
            arabicDigits = settings.arabicDigits,
            onPickTheme = { pickingSlot = AutoTheme.Slot.NIGHT },
            onPickTime = {
                showTimePicker(context, config.nightStartMinute) { minute ->
                    saveAndApply(config.copy(nightStartMinute = minute))
                }
            }
        )

        val now = LocalDateTime.now()
        val minuteOfDay = now.hour * 60 + now.minute
        val status = when {
            !config.enabled -> null
            !config.isValid ->
                stringResource(R.string.i28f_auto_choose_both)
            !AutoThemeStore.refExists(
                context,
                AutoTheme.refFor(
                    config,
                    AutoTheme.slotAt(config, minuteOfDay)
                        ?: AutoTheme.Slot.DAY
                )
            ) -> stringResource(R.string.i28f_auto_missing_theme)
            else -> {
                val next = AutoTheme.nextSwitch(config, minuteOfDay)
                if (next == null) {
                    null
                } else {
                    val switchMinute =
                        (minuteOfDay + next.first) % 1440
                    stringResource(
                        R.string.i28f_auto_next_switch,
                        localizeDigits(
                            formatMinute(switchMinute),
                            settings.arabicDigits
                        ),
                        refLabel(AutoTheme.refFor(config, next.second))
                    )
                }
            }
        }
        status?.let {
            Spacer(Modifier.size(6.dp))
            Text(
                text = it,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }

    pickingSlot?.let { slot ->
        ThemeRefPickerDialog(
            onDismiss = { pickingSlot = null },
            onPick = { ref ->
                pickingSlot = null
                saveAndApply(
                    if (slot == AutoTheme.Slot.DAY) {
                        config.copy(dayRef = ref)
                    } else {
                        config.copy(nightRef = ref)
                    }
                )
            }
        )
    }
}

@Composable
private fun SlotRow(
    title: String,
    refLabel: String,
    startMinute: Int,
    arabicDigits: Boolean,
    onPickTheme: () -> Unit,
    onPickTime: () -> Unit
) {
    SettingsRow(
        title = title,
        subtitle = refLabel,
        trailing = {
            Text(
                text = localizeDigits(
                    formatMinute(startMinute), arabicDigits
                ),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .clickable { onPickTime() }
                    .padding(horizontal = 8.dp, vertical = 6.dp)
            )
        }
    )
    Text(
        text = stringResource(R.string.i28f_auto_change_theme),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier
            .clickable { onPickTheme() }
            .padding(vertical = 4.dp)
    )
}

/** Presets first, then the owner's saved themes. */
@Composable
private fun ThemeRefPickerDialog(
    onDismiss: () -> Unit,
    onPick: (String) -> Unit
) {
    val context = LocalContext.current
    val saved = remember { SavedThemes.all(context) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.i28f_auto_pick_theme)) },
        text = {
            Column(
                Modifier
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = stringResource(R.string.i28f_gallery_title),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                ThemePresets.ALL.forEach { preset ->
                    Text(
                        text = stringResource(presetNameRes(preset.id)),
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onPick(preset.ref) }
                            .padding(vertical = 10.dp)
                    )
                }
                if (saved.isNotEmpty()) {
                    Spacer(Modifier.size(8.dp))
                    Text(
                        text = stringResource(
                            R.string.i28f_auto_saved_themes
                        ),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    saved.forEach { theme ->
                        Text(
                            text = theme.name,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onPick(AutoTheme.savedRef(theme.id))
                                }
                                .padding(vertical = 10.dp)
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.i28f_cancel))
            }
        }
    )
}

/** Human label for a theme reference, for rows and status. */
@Composable
private fun refLabel(ref: String): String {
    val context = LocalContext.current
    val savedName = remember(ref) {
        if (ref.startsWith(AutoTheme.REF_SAVED_PREFIX)) {
            val id = ref.removePrefix(AutoTheme.REF_SAVED_PREFIX)
            SavedThemes.all(context).firstOrNull { it.id == id }?.name
        } else {
            null
        }
    }
    return when {
        ref.startsWith(AutoTheme.REF_PRESET_PREFIX) ->
            stringResource(
                presetNameRes(ref.removePrefix(AutoTheme.REF_PRESET_PREFIX))
            )
        ref.startsWith(AutoTheme.REF_SAVED_PREFIX) ->
            savedName ?: stringResource(R.string.i28f_auto_missing_theme)
        else -> stringResource(R.string.i28f_auto_not_chosen)
    }
}

private fun formatMinute(minuteOfDay: Int): String =
    "%02d:%02d".format(minuteOfDay / 60, minuteOfDay % 60)

private fun showTimePicker(
    context: android.content.Context,
    initialMinute: Int,
    onPicked: (Int) -> Unit
) {
    TimePickerDialog(
        context,
        { _, hour, minute -> onPicked(hour * 60 + minute) },
        initialMinute / 60,
        initialMinute % 60,
        true
    ).show()
}
