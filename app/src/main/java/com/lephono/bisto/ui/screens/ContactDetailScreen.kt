package com.lephono.bisto.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Call
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.lephono.bisto.AppModel
import com.lephono.bisto.R
import com.lephono.bisto.core.Contact
import com.lephono.bisto.core.ContactStyle
import com.lephono.bisto.core.Phones
import com.lephono.bisto.ui.Avatar
import com.lephono.bisto.ui.ContactColours
import com.lephono.bisto.ui.SectionCard
import com.lephono.bisto.ui.SettingsRow

@Composable
fun ContactDetailScreen(
    model: AppModel,
    contact: Contact,
    onBack: () -> Unit,
    onCall: (String) -> Unit
) {
    val style = model.styleFor(contact.lookupKey)
    var colour by remember(contact.lookupKey) { mutableStateOf(style.colour) }
    var ringMode by remember(contact.lookupKey) { mutableStateOf(style.ringMode) }
    var lineSubId by remember(contact.lookupKey) { mutableStateOf(style.lineSubId) }
    var note by remember(contact.lookupKey) { mutableStateOf(style.note) }
    var newGroup by remember { mutableStateOf(false) }
    var groupName by remember { mutableStateOf("") }
    var saved by remember { mutableStateOf(false) }

    val lines = model.lines.collectAsState().value
    val myGroups = model.myGroups.collectAsState().value
    val membership = model.myMembership.collectAsState().value

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
            }
            Text(
                stringResource(R.string.contact_detail),
                style = MaterialTheme.typography.titleMedium
            )
        }

        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Avatar(
                initials = contact.initials,
                colour = ContactColours[Math.floorMod(colour, ContactColours.size)],
                size = 84
            )
            Spacer(Modifier.size(12.dp))
            Text(contact.name, style = MaterialTheme.typography.headlineSmall)
            contact.primary?.let {
                Text(
                    Phones.format(it.number),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.size(14.dp))
            Button(onClick = { contact.primary?.let { onCall(it.number) } }) {
                Icon(Icons.Filled.Call, contentDescription = null)
                Spacer(Modifier.size(8.dp))
                Text(stringResource(R.string.call_contact))
            }
        }

        SectionCard {
            Text(
                stringResource(R.string.colour),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.size(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ContactColours.forEachIndexed { index, c ->
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .background(c, CircleShape)
                            .clickable { colour = index },
                        contentAlignment = Alignment.Center
                    ) {
                        if (index == colour) {
                            Text("✓", color = Color(0xFFE8EAEF))
                        }
                    }
                }
            }
        }

        SectionCard {
            Text(
                stringResource(R.string.ring_mode),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.size(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = ringMode == ContactStyle.RING_DEFAULT,
                    onClick = { ringMode = ContactStyle.RING_DEFAULT },
                    label = { Text(stringResource(R.string.ring_default)) }
                )
                FilterChip(
                    selected = ringMode == ContactStyle.RING_RING,
                    onClick = { ringMode = ContactStyle.RING_RING },
                    label = { Text(stringResource(R.string.ring_ring)) }
                )
                FilterChip(
                    selected = ringMode == ContactStyle.RING_VIBRATE,
                    onClick = { ringMode = ContactStyle.RING_VIBRATE },
                    label = { Text(stringResource(R.string.ring_vibrate)) }
                )
                FilterChip(
                    selected = ringMode == ContactStyle.RING_SILENT,
                    onClick = { ringMode = ContactStyle.RING_SILENT },
                    label = { Text(stringResource(R.string.ring_silent)) }
                )
            }
        }

        if (lines.size > 1) {
            SectionCard {
                Text(
                    stringResource(R.string.default_line),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.size(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = lineSubId < 0,
                        onClick = { lineSubId = -1 },
                        label = { Text(stringResource(R.string.line_default)) }
                    )
                    lines.forEach { line ->
                        FilterChip(
                            selected = lineSubId == line.subId,
                            onClick = { lineSubId = line.subId },
                            label = { Text(line.label) }
                        )
                    }
                }
            }
        }

        SectionCard {
            OutlinedTextField(
                value = note,
                onValueChange = { note = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.notes)) },
                minLines = 2
            )
        }

        SectionCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    stringResource(R.string.groups),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = { newGroup = true }) {
                    Icon(Icons.Filled.Add, contentDescription = null)
                }
            }
            myGroups.forEach { g ->
                val member = membership[g.id]?.contains(contact.lookupKey) == true
                FilterChip(
                    selected = member,
                    onClick = { model.setMember(g.id, contact.lookupKey, !member) },
                    label = { Text(g.title) },
                    modifier = Modifier.padding(end = 8.dp, bottom = 4.dp)
                )
            }
        }

        SectionCard {
            Text(
                stringResource(R.string.not_reachable_title),
                style = MaterialTheme.typography.titleSmall
            )
            Spacer(Modifier.size(6.dp))
            Text(
                stringResource(R.string.not_reachable_body),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Button(
                onClick = {
                    model.saveStyle(
                        ContactStyle(contact.lookupKey, colour, ringMode, lineSubId, note)
                    )
                    saved = true
                },
                modifier = Modifier.weight(1f)
            ) { Text(stringResource(R.string.save_changes)) }
        }
        if (saved) {
            Text(
                stringResource(R.string.saved),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 20.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
        }
        Spacer(Modifier.size(24.dp))
    }

    if (newGroup) {
        AlertDialog(
            onDismissRequest = { newGroup = false },
            title = { Text(stringResource(R.string.groups)) },
            text = {
                OutlinedTextField(
                    value = groupName,
                    onValueChange = { groupName = it },
                    label = { Text(stringResource(R.string.code_label)) },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (groupName.isNotBlank()) model.addGroup(groupName.trim())
                    groupName = ""
                    newGroup = false
                }) { Text(stringResource(R.string.save)) }
            },
            dismissButton = {
                TextButton(onClick = { newGroup = false }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }
}
