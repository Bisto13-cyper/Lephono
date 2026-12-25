package com.lephono.bisto.ui.screens

import android.Manifest
import android.content.Intent
import android.provider.Settings as AndroidSettings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.lephono.bisto.R
import com.lephono.bisto.core.LineInfo
import com.lephono.bisto.core.Phones
import com.lephono.bisto.core.Settings
import com.lephono.bisto.core.SimBadges
import com.lephono.bisto.core.SimIdentity
import com.lephono.bisto.core.SimManualNumber
import com.lephono.bisto.data.SimIdentities
import com.lephono.bisto.platform.Diagnostics
import com.lephono.bisto.platform.Lines
import com.lephono.bisto.ui.SectionCard
import com.lephono.bisto.ui.SimBadge
import com.lephono.bisto.ui.SimBadgePill

/**
 * Batch 5 (spec §7): SIM Management with two connected views —
 * (a) SIM slots: Slot 1 / Slot 2 status and per-slot defaults;
 * (b) SIM identities: recognized SIMs independent of slot, each with
 * display name, number (OS or manual), description, badge colour +
 * shape (24 styles) and default-SIM preference.
 *
 * Identity edits also mirror into the legacy Settings simLabels/simColors/
 * defaultSimSubId so backups and older surfaces stay consistent; the
 * app-wide call default remains Settings.defaultSimSubId (-1 = Auto).
 */
@Composable
fun SimManagementSection(settings: Settings, set: ((Settings) -> Settings) -> Unit) {
    val context = LocalContext.current
    var tick by remember { mutableStateOf(0) }
    var tab by remember { mutableStateOf(0) } // 0 slots, 1 identities
    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { tick++ }
    val lines = remember(tick) { Lines.list(context) }
    val identities = remember(tick, lines) { SimIdentities.sync(context, lines) }
    val systemDefaultSubId = remember(tick) { Lines.defaultSubId(context) }

    SectionCard {
        Text(
            stringResource(R.string.s18_sim_title),
            style = MaterialTheme.typography.titleMedium
        )
        Text(
            stringResource(R.string.s18_sim_body),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.size(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = tab == 0,
                onClick = { tab = 0 },
                label = { Text(stringResource(R.string.sim5_tab_slots)) }
            )
            FilterChip(
                selected = tab == 1,
                onClick = { tab = 1 },
                label = { Text(stringResource(R.string.sim5_tab_identities)) }
            )
        }
        Spacer(Modifier.size(8.dp))
        Text(
            stringResource(R.string.sim5_priority_body),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.size(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = settings.defaultSimSubId < 0,
                onClick = {
                    set { it.copy(defaultSimSubId = -1) }
                    SimIdentities.setDefault(context, null)
                    tick++
                },
                label = {
                    Text(
                        stringResource(R.string.s18_sim_default_call) + ": " +
                            stringResource(R.string.sim5_auto)
                    )
                }
            )
            FilterChip(
                selected = settings.defaultSmsSimSubId < 0,
                onClick = { set { it.copy(defaultSmsSimSubId = -1) } },
                label = {
                    Text(
                        stringResource(R.string.s18_sim_default_sms) + ": " +
                            stringResource(R.string.sim5_auto)
                    )
                }
            )
        }
        if (lines.isEmpty()) {
            Spacer(Modifier.size(10.dp))
            Text(stringResource(R.string.s18_sim_none), style = MaterialTheme.typography.bodyLarge)
            Text(
                stringResource(R.string.s18_sim_none_body),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Button(onClick = { permLauncher.launch(Manifest.permission.READ_PHONE_STATE) }) {
                Text(stringResource(R.string.s18_request))
            }
        } else if (tab == 0) {
            SimSlotsTab(lines, identities, systemDefaultSubId, settings, set) { tick++ }
        } else {
            SimIdentitiesTab(lines, identities, settings, set) { tick++ }
        }
        Spacer(Modifier.size(12.dp))
        Text(
            stringResource(R.string.sim5_system_may_ask),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.size(6.dp))
        Button(onClick = {
            try {
                context.startActivity(
                    Intent(AndroidSettings.ACTION_WIRELESS_SETTINGS)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            } catch (t: Throwable) {
            }
        }) {
            Text(stringResource(R.string.s18_sim_open_system))
        }
        TextButton(onClick = { tick++ }) { Text(stringResource(R.string.s18_refresh)) }
    }
}

@Composable
private fun SimSlotsTab(
    lines: List<LineInfo>,
    identities: Map<Int, SimIdentity>,
    systemDefaultSubId: Int,
    settings: Settings,
    set: ((Settings) -> Settings) -> Unit,
    onChanged: () -> Unit
) {
    val context = LocalContext.current
    val slotCount = maxOf(2, (lines.maxOfOrNull { it.slot } ?: 0) + 1)
    for (slot in 0 until slotCount) {
        val line = lines.firstOrNull { it.slot == slot }
        Spacer(Modifier.size(10.dp))
        HorizontalDivider()
        Spacer(Modifier.size(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (line != null) {
                val badge = Lines.badgeFor(context, line)
                SimBadgePill(badge.shape, Color(badge.colourArgb), badge.badgeLabel)
                Spacer(Modifier.size(8.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.s18_sim_slot, slot + 1) + " · " +
                        stringResource(
                            if (line != null) R.string.sim5_slot_present
                            else R.string.sim5_slot_empty
                        ),
                    style = MaterialTheme.typography.bodyLarge
                )
                if (line != null) {
                    val identity = identities[line.subId]
                    Text(
                        (identity?.displayName?.ifBlank { null } ?: line.label) +
                            if (line.carrier.isNotBlank()) " · " + line.carrier else "",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    // Batch D item 11: manual number wins, source labelled.
                    val effective = SimManualNumber.effective(
                        identity?.manualNumber.orEmpty(), line.number
                    )
                    if (effective.number.isNotBlank()) {
                        Text(
                            stringResource(
                                if (effective.source ==
                                    SimManualNumber.Source.MANUAL
                                ) {
                                    R.string.simd_number_shown_manual
                                } else {
                                    R.string.simd_number_shown_os
                                },
                                Diagnostics.maskNumber(effective.number)
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    // Batch D item 10: OS-detected facts, separate from
                    // the owner's pinned badge label.
                    val detected = listOfNotNull(
                        SimBadges.detectedLabel(line.isEmbedded, lines.size)
                            .takeIf { it.isNotBlank() },
                        line.networkLabel.takeIf { it.isNotBlank() }
                    )
                    if (detected.isNotEmpty()) {
                        Text(
                            stringResource(
                                R.string.simd_detected,
                                detected.joinToString(" · ")
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (line.subId == systemDefaultSubId) {
                        Text(
                            stringResource(R.string.s18_sim_system_default),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }
        if (line != null) {
            Spacer(Modifier.size(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = settings.defaultSimSubId == line.subId,
                    onClick = {
                        val nowDefault = settings.defaultSimSubId != line.subId
                        set {
                            it.copy(defaultSimSubId = if (nowDefault) line.subId else -1)
                        }
                        SimIdentities.setDefault(
                            context,
                            if (nowDefault) identities[line.subId]?.key else null
                        )
                        onChanged()
                    },
                    label = { Text(stringResource(R.string.s18_sim_default_call)) }
                )
                FilterChip(
                    selected = settings.defaultSmsSimSubId == line.subId,
                    onClick = {
                        set {
                            it.copy(
                                defaultSmsSimSubId = if (it.defaultSmsSimSubId == line.subId) -1
                                else line.subId
                            )
                        }
                    },
                    label = { Text(stringResource(R.string.s18_sim_default_sms)) }
                )
            }
        }
    }
}

@Composable
private fun SimIdentitiesTab(
    lines: List<LineInfo>,
    identities: Map<Int, SimIdentity>,
    settings: Settings,
    set: ((Settings) -> Settings) -> Unit,
    onChanged: () -> Unit
) {
    val context = LocalContext.current
    Text(
        stringResource(R.string.sim5_identity_body),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    Spacer(Modifier.size(4.dp))
    Text(
        stringResource(R.string.sim5_identity_limit),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    val badgeColors = listOf(
        0xFF7CC4FF.toInt(), 0xFFFFC98B.toInt(), 0xFF9BE7B0.toInt(), 0xFFC9B6FF.toInt(),
        0xFFFF9BA8.toInt(), 0xFF6FE3D4.toInt(), 0xFFFFD76F.toInt(), 0xFF9AA2AE.toInt(),
        0xFF5B8DEF.toInt(), 0xFF34A853.toInt(), 0xFFE8710A.toInt(), 0xFFE91E63.toInt()
    )
    lines.forEach { line ->
        val identity = identities[line.subId] ?: return@forEach
        var name by remember(identity.key) { mutableStateOf(identity.displayName) }
        var manualNumber by remember(identity.key) { mutableStateOf(identity.manualNumber) }
        var description by remember(identity.key) { mutableStateOf(identity.description) }

        fun save(updated: SimIdentity) {
            SimIdentities.put(context, updated)
            // Mirror name/colour into legacy Settings for backup compat.
            set { st ->
                st.copy(
                    simLabels = if (updated.displayName.isBlank()) {
                        st.simLabels - line.subId.toString()
                    } else {
                        st.simLabels + (line.subId.toString() to updated.displayName)
                    },
                    simColors = if (updated.badgeColor == 0) {
                        st.simColors - line.subId.toString()
                    } else {
                        st.simColors + (line.subId.toString() to updated.badgeColor)
                    }
                )
            }
            onChanged()
        }

        Spacer(Modifier.size(12.dp))
        HorizontalDivider()
        Spacer(Modifier.size(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            SimBadgePill(
                identity.badgeShape,
                Color(identity.badgeColor.takeIf { it != 0 } ?: Lines.colourForSlot(line.slot)),
                identity.badgeLabel
            )
            Spacer(Modifier.size(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    identity.displayName.ifBlank { line.label },
                    style = MaterialTheme.typography.bodyLarge
                )
                Text(
                    stringResource(R.string.sim5_now_in_slot, line.slot + 1) +
                        if (line.carrier.isNotBlank()) {
                            " · " + stringResource(R.string.sim5_carrier, line.carrier)
                        } else {
                            ""
                        },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (identity.slotHistory.isNotEmpty()) {
                    Text(
                        stringResource(
                            R.string.sim5_slot_history,
                            identity.slotHistory.joinToString(", ") { (it + 1).toString() }
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        Spacer(Modifier.size(6.dp))
        OutlinedTextField(
            value = name,
            onValueChange = { v ->
                name = v
                save(identity.copy(displayName = v))
            },
            singleLine = true,
            label = { Text(stringResource(R.string.sim5_name_hint)) },
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.size(6.dp))
        // Batch D item 11: the manual number is always editable — the OS
        // number is often empty and sometimes wrong, so it never hides
        // or overwrites the owner's entry. Invalid entries are shown
        // but not saved.
        OutlinedTextField(
            value = manualNumber,
            onValueChange = { v ->
                manualNumber = v
                if (SimManualNumber.isValid(v)) {
                    save(identity.copy(manualNumber = v.trim()))
                }
            },
            singleLine = true,
            isError = !SimManualNumber.isValid(manualNumber),
            label = { Text(stringResource(R.string.simd_number_manual_hint)) },
            modifier = Modifier.fillMaxWidth()
        )
        Text(
            stringResource(
                if (SimManualNumber.isValid(manualNumber)) {
                    R.string.simd_number_manual_source
                } else {
                    R.string.simd_number_invalid
                }
            ),
            style = MaterialTheme.typography.bodySmall,
            color = if (SimManualNumber.isValid(manualNumber)) {
                MaterialTheme.colorScheme.onSurfaceVariant
            } else {
                MaterialTheme.colorScheme.error
            }
        )
        if (line.number.isNotBlank()) {
            Text(
                stringResource(R.string.sim5_number_os) + ": " +
                    Phones.format(line.number),
                style = MaterialTheme.typography.bodyMedium
            )
            Text(
                stringResource(R.string.simd_number_os_source),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        val detectedIdentity = listOfNotNull(
            SimBadges.detectedLabel(line.isEmbedded, lines.size)
                .takeIf { it.isNotBlank() },
            line.networkLabel.takeIf { it.isNotBlank() }
        )
        if (detectedIdentity.isNotEmpty()) {
            Text(
                stringResource(
                    R.string.simd_detected,
                    detectedIdentity.joinToString(" · ")
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.size(6.dp))
        OutlinedTextField(
            value = description,
            onValueChange = { v ->
                description = v
                save(identity.copy(description = v))
            },
            singleLine = true,
            label = { Text(stringResource(R.string.sim5_description_hint)) },
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.size(8.dp))
        Text(
            stringResource(R.string.sim5_badge_color),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Back to the slot colour (badgeColor 0).
            FilterChip(
                selected = identity.badgeColor == 0,
                onClick = { save(identity.copy(badgeColor = 0)) },
                label = { Text(stringResource(R.string.simd_badge_none)) }
            )
            badgeColors.forEach { argb ->
                Box(
                    Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(Color(argb))
                        .border(
                            width = if (identity.badgeColor == argb) 3.dp else 0.dp,
                            color = MaterialTheme.colorScheme.onSurface,
                            shape = CircleShape
                        )
                        .clickable { save(identity.copy(badgeColor = argb)) }
                )
            }
        }
        Spacer(Modifier.size(8.dp))
        Text(
            stringResource(R.string.sim5_badge_shape),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        // 24 shapes in rows of 8.
        SimBadges.SHAPES.chunked(8).forEach { rowShapes ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                rowShapes.forEach { shape ->
                    Box(
                        Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(
                                if (identity.badgeShape == shape) {
                                    MaterialTheme.colorScheme.surfaceVariant
                                } else {
                                    Color.Transparent
                                }
                            )
                            .border(
                                width = if (identity.badgeShape == shape) 2.dp else 0.dp,
                                color = MaterialTheme.colorScheme.primary,
                                shape = RoundedCornerShape(10.dp)
                            )
                            .clickable { save(identity.copy(badgeShape = shape)) }
                            .padding(8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        SimBadge(
                            shape,
                            Color(
                                identity.badgeColor.takeIf { it != 0 }
                                    ?: Lines.colourForSlot(line.slot)
                            ),
                            24.dp
                        )
                    }
                }
            }
            Spacer(Modifier.size(4.dp))
        }
        Spacer(Modifier.size(8.dp))
        Text(
            stringResource(R.string.simd_badge_label),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            stringResource(R.string.simd_badge_label_body),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        // Batch D item 10: SIM/eSIM/Dual/2G-5G/LTE/VoLTE/Calls/Data/
        // Internet/Personal/Work/Travel, previewed in this SIM's
        // shape+colour; None clears the pill.
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            FilterChip(
                selected = identity.badgeLabel.isBlank(),
                onClick = { save(identity.copy(badgeLabel = "")) },
                label = { Text(stringResource(R.string.simd_badge_none)) }
            )
            SimBadges.LABELS.forEach { label ->
                FilterChip(
                    selected = identity.badgeLabel == label,
                    onClick = { save(identity.copy(badgeLabel = label)) },
                    label = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            SimBadge(
                                identity.badgeShape,
                                Color(
                                    identity.badgeColor.takeIf { it != 0 }
                                        ?: Lines.colourForSlot(line.slot)
                                ),
                                13.dp
                            )
                            Spacer(Modifier.size(5.dp))
                            Text(label)
                        }
                    }
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.sim5_default_identity),
                modifier = Modifier.weight(1f)
            )
            Switch(
                checked = settings.defaultSimSubId == line.subId,
                onCheckedChange = { on ->
                    set { it.copy(defaultSimSubId = if (on) line.subId else -1) }
                    SimIdentities.setDefault(context, if (on) identity.key else null)
                    onChanged()
                }
            )
        }
    }

    // Remembered identities whose SIM is not currently inserted.
    val remembered = remember(lines) {
        SimIdentities.all(context).filter { id -> lines.none { it.subId == id.subId } }
    }
    if (remembered.isNotEmpty()) {
        Spacer(Modifier.size(12.dp))
        HorizontalDivider()
        Spacer(Modifier.size(8.dp))
        Text(
            stringResource(R.string.sim5_remembered),
            style = MaterialTheme.typography.bodyLarge
        )
        remembered.forEach { identity ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                SimBadgePill(
                    identity.badgeShape,
                    Color(identity.badgeColor.takeIf { it != 0 } ?: Lines.colourForSlot(-1)),
                    identity.badgeLabel
                )
                Spacer(Modifier.size(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(identity.displayName.ifBlank { identity.carrier })
                    if (identity.manualNumber.isNotBlank()) {
                        Text(
                            stringResource(
                                R.string.simd_number_shown_manual,
                                Diagnostics.maskNumber(identity.manualNumber)
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                TextButton(onClick = {
                    SimIdentities.remove(context, identity.key)
                    onChanged()
                }) {
                    Text(stringResource(R.string.sim5_forget))
                }
            }
        }
    }
}
