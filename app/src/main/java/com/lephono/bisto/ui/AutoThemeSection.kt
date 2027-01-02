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
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import com.lephono.bisto.core.ThemeAutomation
import com.lephono.bisto.data.AutoThemeStore
import com.lephono.bisto.data.SavedThemes
import com.lephono.bisto.data.ThemePresets
import java.time.LocalDateTime
import java.util.UUID

/**
 * Automation themes UI (1.9.30). Free time ranges over an always-on
 * default theme. Tapping a range offers exactly three choices:
 * use the default, make a manual theme for this range only, or
 * pick from the gallery. Overlapping ranges are refused on
 * add/edit with the exact overlapping time shown — no silent
 * priority. [slotManualEditor] renders the hand editor bound to a
 * slot's own snapshot (supplied by SettingsScreen).
 */
@Composable
fun AutoThemeSection(
    settings: Settings,
    set: ((Settings) -> Settings) -> Unit,
    slotManualEditor: @Composable (
        Settings,
        ((Settings) -> Settings) -> Unit
    ) -> Unit
) {
    val context = LocalContext.current
    var config by remember {
        mutableStateOf(AutoThemeStore.ensure(context, settings))
    }
    var choiceSlotId by remember { mutableStateOf<String?>(null) }
    var gallerySlotId by remember { mutableStateOf<String?>(null) }
    var manualSlotId by remember { mutableStateOf<String?>(null) }
    var showDefaultChoice by remember { mutableStateOf(false) }
    var galleryForDefault by remember { mutableStateOf(false) }
    var overlapError by remember {
        mutableStateOf<List<ThemeAutomation.Overlap>?>(null)
    }
    var invalidRange by remember { mutableStateOf(false) }

    fun saveAndApply(next: ThemeAutomation.Config) {
        config = next
        AutoThemeStore.save(context, next)
        AutoThemeStore.applyEffective(context, settings, force = true)
            ?.let { applied -> set { applied } }
    }

    fun updateSlot(slot: ThemeAutomation.Slot) {
        saveAndApply(
            config.copy(
                slots = config.slots.map {
                    if (it.id == slot.id) slot else it
                }
            )
        )
    }

    /** Add/edit gate: overlap or empty range is refused, shown. */
    fun trySaveSlot(candidate: ThemeAutomation.Slot): Boolean {
        if (!candidate.isValid) {
            invalidRange = true
            return false
        }
        val overlaps = ThemeAutomation.overlaps(config, candidate)
        if (overlaps.isNotEmpty()) {
            overlapError = overlaps
            return false
        }
        if (config.slots.any { it.id == candidate.id }) {
            updateSlot(candidate)
        } else {
            saveAndApply(config.copy(slots = config.slots + candidate))
        }
        return true
    }

    fun pickRange(
        initialStart: Int,
        initialEnd: Int,
        onPicked: (Int, Int) -> Unit
    ) {
        showTimePicker(context, initialStart) { start ->
            showTimePicker(context, initialEnd) { end ->
                onPicked(start, end)
            }
        }
    }

    // Slot manual editor replaces the list while open.
    val manualSlot = config.slots.firstOrNull { it.id == manualSlotId }
    if (manualSlot != null) {
        SectionCard {
            Text(
                text = stringResource(
                    R.string.i30_slot_manual_title,
                    rangeLabel(manualSlot, settings.arabicDigits)
                ),
                style = MaterialTheme.typography.titleMedium
            )
            Spacer(Modifier.size(4.dp))
            Text(
                text = stringResource(R.string.i30_slot_manual_body),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.size(8.dp))
            OutlinedButton(onClick = { manualSlotId = null }) {
                Text(stringResource(R.string.back))
            }
        }
        val editorSettings = manualSlot.manual.appliedTo(settings)
        slotManualEditor(editorSettings) { block ->
            val next = block(editorSettings)
            updateSlot(
                manualSlot.copy(
                    source = ThemeAutomation.Source.MANUAL,
                    manual = ThemeAutomation.specFrom(next)
                )
            )
        }
        return
    }

    SectionCard {
        Text(
            text = stringResource(R.string.i30_auto_title),
            style = MaterialTheme.typography.titleMedium
        )
        Spacer(Modifier.size(4.dp))
        Text(
            text = stringResource(R.string.i30_auto_body),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.size(6.dp))
        SettingsRow(
            title = stringResource(R.string.i28f_auto_enable),
            trailing = {
                Switch(
                    checked = config.automationEnabled,
                    onCheckedChange = { enabled ->
                        // Disabling returns to the default at once.
                        saveAndApply(
                            config.copy(automationEnabled = enabled)
                        )
                    }
                )
            }
        )
        HorizontalDivider()
        SettingsRow(
            title = stringResource(R.string.i30_default_theme),
            subtitle = defaultLabel(config),
            trailing = { Text("›") },
            onClick = { showDefaultChoice = true }
        )
        Text(
            text = stringResource(R.string.i30_default_body),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        val now = LocalDateTime.now()
        val minute = now.hour * 60 + now.minute
        val active = ThemeAutomation.activeSlot(config, minute)
        Spacer(Modifier.size(10.dp))
        Text(
            text = when {
                !config.automationEnabled ->
                    stringResource(R.string.i30_auto_off_status)
                active != null -> stringResource(
                    R.string.i30_auto_active_status,
                    rangeLabel(active, settings.arabicDigits)
                )
                else -> stringResource(R.string.i30_auto_default_status)
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary
        )
        if (config.automationEnabled) {
            ThemeAutomation.minutesToNextBoundary(config, minute)
                ?.let { mins ->
                    Text(
                        text = stringResource(
                            R.string.i30_auto_next_boundary,
                            localizeDigits(
                                formatMinute((minute + mins) % 1440),
                                settings.arabicDigits
                            )
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
        }
    }

    SectionCard {
        Text(
            text = stringResource(R.string.i30_slots_title),
            style = MaterialTheme.typography.titleMedium
        )
        Spacer(Modifier.size(4.dp))
        Text(
            text = stringResource(R.string.i30_slots_body),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (config.slots.isEmpty()) {
            Spacer(Modifier.size(8.dp))
            Text(
                text = stringResource(R.string.i30_slots_empty),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        config.slots
            .sortedBy { it.startMinute }
            .forEach { slot ->
                HorizontalDivider()
                val isActive = ThemeAutomation.activeSlot(
                    config,
                    LocalDateTime.now().let { it.hour * 60 + it.minute }
                )?.id == slot.id
                SettingsRow(
                    title = rangeLabel(slot, settings.arabicDigits) +
                        if (isActive) {
                            " • " + stringResource(R.string.i30_active_now)
                        } else {
                            ""
                        },
                    subtitle = slotSourceLabel(slot),
                    trailing = { Text("›") },
                    onClick = { choiceSlotId = slot.id }
                )
            }
        Spacer(Modifier.size(10.dp))
        Button(onClick = {
            pickRange(9 * 60, 17 * 60) { start, end ->
                val candidate = ThemeAutomation.Slot(
                    id = UUID.randomUUID().toString(),
                    startMinute = start,
                    endMinute = end,
                    source = ThemeAutomation.Source.DEFAULT,
                    manual = config.effectiveDefault
                )
                if (trySaveSlot(candidate)) {
                    choiceSlotId = candidate.id
                }
            }
        }) {
            Text(stringResource(R.string.i30_add_slot))
        }
    }

    // ---- Three choices for a tapped range -------------------------
    val choiceSlot = config.slots.firstOrNull { it.id == choiceSlotId }
    if (choiceSlot != null) {
        AlertDialog(
            onDismissRequest = { choiceSlotId = null },
            title = {
                Text(
                    rangeLabel(choiceSlot, settings.arabicDigits)
                )
            },
            text = {
                Column {
                    ChoiceRow(
                        stringResource(R.string.i30_choice_default),
                        choiceSlot.source ==
                            ThemeAutomation.Source.DEFAULT
                    ) {
                        updateSlot(
                            choiceSlot.copy(
                                source = ThemeAutomation.Source.DEFAULT
                            )
                        )
                        choiceSlotId = null
                    }
                    ChoiceRow(
                        stringResource(R.string.i30_choice_manual),
                        choiceSlot.source ==
                            ThemeAutomation.Source.MANUAL
                    ) {
                        updateSlot(
                            choiceSlot.copy(
                                source = ThemeAutomation.Source.MANUAL
                            )
                        )
                        choiceSlotId = null
                        manualSlotId = choiceSlot.id
                    }
                    ChoiceRow(
                        stringResource(R.string.i30_choice_gallery),
                        choiceSlot.source ==
                            ThemeAutomation.Source.GALLERY
                    ) {
                        choiceSlotId = null
                        gallerySlotId = choiceSlot.id
                    }
                    HorizontalDivider()
                    ChoiceRow(
                        stringResource(R.string.i30_edit_times), false
                    ) {
                        choiceSlotId = null
                        pickRange(
                            choiceSlot.startMinute, choiceSlot.endMinute
                        ) { start, end ->
                            trySaveSlot(
                                choiceSlot.copy(
                                    startMinute = start, endMinute = end
                                )
                            )
                        }
                    }
                    ChoiceRow(
                        stringResource(R.string.delete), false
                    ) {
                        saveAndApply(
                            config.copy(
                                slots = config.slots.filter {
                                    it.id != choiceSlot.id
                                }
                            )
                        )
                        choiceSlotId = null
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { choiceSlotId = null }) {
                    Text(stringResource(R.string.i28f_cancel))
                }
            }
        )
    }

    // ---- Default theme choices ------------------------------------
    if (showDefaultChoice) {
        AlertDialog(
            onDismissRequest = { showDefaultChoice = false },
            title = { Text(stringResource(R.string.i30_default_theme)) },
            text = {
                Column {
                    ChoiceRow(
                        stringResource(R.string.i30_default_use_manual),
                        config.manualEnabled
                    ) {
                        saveAndApply(config.copy(manualEnabled = true))
                        showDefaultChoice = false
                    }
                    ChoiceRow(
                        stringResource(R.string.i30_choice_gallery),
                        !config.manualEnabled
                    ) {
                        showDefaultChoice = false
                        galleryForDefault = true
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showDefaultChoice = false }) {
                    Text(stringResource(R.string.i28f_cancel))
                }
            }
        )
    }

    // ---- Gallery pickers ------------------------------------------
    val gallerySlot = config.slots.firstOrNull { it.id == gallerySlotId }
    if (gallerySlot != null) {
        ThemeRefPickerDialog(
            onDismiss = { gallerySlotId = null },
            onPick = { ref ->
                updateSlot(
                    gallerySlot.copy(
                        source = ThemeAutomation.Source.GALLERY,
                        ref = ref
                    )
                )
                gallerySlotId = null
            }
        )
    }
    if (galleryForDefault) {
        ThemeRefPickerDialog(
            onDismiss = { galleryForDefault = false },
            onPick = { ref ->
                val theme = AutoThemeStore.resolve(context, ref)
                if (theme != null) {
                    saveAndApply(
                        config.copy(
                            manualEnabled = false,
                            defaultSpec = AutoThemeStore.specOf(theme),
                            defaultRef = ref
                        )
                    )
                }
                galleryForDefault = false
            }
        )
    }

    // ---- Refusals, with the exact conflict ------------------------
    overlapError?.let { overlaps ->
        AlertDialog(
            onDismissRequest = { overlapError = null },
            title = { Text(stringResource(R.string.i30_overlap_title)) },
            text = {
                Column {
                    Text(stringResource(R.string.i30_overlap_body))
                    overlaps.forEach { overlap ->
                        Spacer(Modifier.size(8.dp))
                        Text(
                            text = stringResource(
                                R.string.i30_overlap_line,
                                localizeDigits(
                                    formatMinute(overlap.startMinute) +
                                        "–" + formatMinute(
                                            overlap.endMinute % 1440
                                        ),
                                    settings.arabicDigits
                                ),
                                rangeLabel(
                                    overlap.slot, settings.arabicDigits
                                ),
                                slotSourceLabel(overlap.slot)
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { overlapError = null }) {
                    Text(stringResource(R.string.i30_overlap_ok))
                }
            }
        )
    }
    if (invalidRange) {
        AlertDialog(
            onDismissRequest = { invalidRange = false },
            title = { Text(stringResource(R.string.i30_invalid_range_title)) },
            text = { Text(stringResource(R.string.i30_invalid_range_body)) },
            confirmButton = {
                TextButton(onClick = { invalidRange = false }) {
                    Text(stringResource(R.string.i30_overlap_ok))
                }
            }
        )
    }
}

@Composable
private fun ChoiceRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Text(
        text = (if (selected) "✓ " else "") + label,
        style = MaterialTheme.typography.bodyLarge,
        color = if (selected) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.onSurface
        },
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(vertical = 12.dp)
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

@Composable
private fun defaultLabel(config: ThemeAutomation.Config): String =
    if (config.manualEnabled) {
        stringResource(R.string.i30_manual_theme)
    } else {
        refLabel(config.defaultRef)
    }

@Composable
private fun slotSourceLabel(slot: ThemeAutomation.Slot): String =
    when (slot.source) {
        ThemeAutomation.Source.DEFAULT ->
            stringResource(R.string.i30_choice_default)
        ThemeAutomation.Source.MANUAL ->
            stringResource(R.string.i30_choice_manual)
        ThemeAutomation.Source.GALLERY -> stringResource(
            R.string.i30_source_gallery, refLabel(slot.ref)
        )
    }

/** Human label for a theme reference. */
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

private fun rangeLabel(
    slot: ThemeAutomation.Slot,
    arabicDigits: Boolean
): String = localizeDigits(
    formatMinute(slot.startMinute) + "–" + formatMinute(slot.endMinute),
    arabicDigits
)

private fun formatMinute(minuteOfDay: Int): String =
    "%02d:%02d".format(
        (minuteOfDay % 1440) / 60, (minuteOfDay % 1440) % 60
    )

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
