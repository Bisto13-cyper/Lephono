package com.lephono.bisto.ui.screens

import android.provider.ContactsContract.CommonDataKinds.Phone
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Call
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.lephono.bisto.AppModel
import com.lephono.bisto.R
import com.lephono.bisto.core.Contact
import com.lephono.bisto.core.ContactStyle
import com.lephono.bisto.core.PhoneRow
import com.lephono.bisto.core.Phones
import com.lephono.bisto.data.ContactExtras
import com.lephono.bisto.data.ContactsWriter
import com.lephono.bisto.data.PhotoLoader
import com.lephono.bisto.platform.Share
import com.lephono.bisto.ui.ContactColours
import com.lephono.bisto.ui.PhotoAvatar
import com.lephono.bisto.ui.SectionCard
import com.lephono.bisto.ui.localizeDigits
import kotlinx.coroutines.launch

@Composable
fun ContactDetailScreen(
    model: AppModel,
    contact: Contact,
    onBack: () -> Unit,
    onCall: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val style = model.styleFor(contact.lookupKey)
    var colour by remember(contact.lookupKey) { mutableStateOf(style.colour) }
    var ringMode by remember(contact.lookupKey) { mutableStateOf(style.ringMode) }
    var lineSubId by remember(contact.lookupKey) { mutableStateOf(style.lineSubId) }
    var note by remember(contact.lookupKey) { mutableStateOf(style.note) }
    var newGroup by remember { mutableStateOf(false) }
    var groupName by remember { mutableStateOf("") }
    var renaming by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf(contact.name) }
    var addingNumber by remember { mutableStateOf(false) }
    var numberDraft by remember { mutableStateOf("") }
    var addingLink by remember { mutableStateOf(false) }
    var linkDraft by remember { mutableStateOf("") }
    var editingBirthday by remember { mutableStateOf(false) }
    var birthdayDraft by remember { mutableStateOf("") }
    var saved by remember { mutableStateOf(false) }
    var extras by remember(contact.id) { mutableStateOf(ContactExtras.Extras(null, emptyList())) }

    val lines = model.lines.collectAsState().value
    val myGroups = model.myGroups.collectAsState().value
    val membership = model.myMembership.collectAsState().value
    val arabicDigits = model.settings.collectAsState().value.arabicDigits

    LaunchedEffect(contact.id) {
        extras = ContactExtras.load(context, contact.id)
        birthdayDraft = extras.birthday ?: ""
    }

    val photoLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val jpeg = PhotoLoader.toJpeg(context, uri)
                if (jpeg != null) {
                    ContactExtras.setPhoto(context, contact.lookupKey, jpeg)
                    model.refreshContacts()
                }
            }
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/x-vcard")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val text = model.exportContactText(contact.lookupKey) ?: ""
                try {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(text.toByteArray())
                    }
                } catch (t: Throwable) {
                }
            }
        }
    }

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
            Text(stringResource(R.string.contact_detail), style = MaterialTheme.typography.titleMedium)
        }

        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(Modifier.clickable { photoLauncher.launch("image/*") }) {
                PhotoAvatar(
                    photoUri = contact.photoUri,
                    initials = contact.initials,
                    colour = ContactColours[Math.floorMod(colour, ContactColours.size)],
                    size = 88
                )
            }
            Text(
                stringResource(R.string.photo),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp)
            )
            Spacer(Modifier.size(8.dp))
            Text(contact.name, style = MaterialTheme.typography.headlineSmall)
            contact.primary?.let {
                Text(
                    localizeDigits(Phones.format(it.number), arabicDigits),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Row(
                modifier = Modifier.padding(top = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(onClick = { contact.primary?.let { onCall(it.number) } }) {
                    Icon(Icons.Filled.Call, contentDescription = null)
                    Spacer(Modifier.size(6.dp))
                    Text(stringResource(R.string.call_contact))
                }
                TextButton(onClick = { contact.primary?.let { Share.whatsapp(context, it.number) } }) {
                    Text("WhatsApp")
                }
                TextButton(onClick = { contact.primary?.let { Share.telegram(context, it.number) } }) {
                    Text("Telegram")
                }
            }
            TextButton(onClick = { renaming = true }) {
                Text(stringResource(R.string.rename_contact))
            }
        }

        SectionCard {
            Text(
                stringResource(R.string.numbers),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            contact.numbers.forEach { n ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AssistChip(onClick = { }, label = { Text(typeLabel(n)) })
                    Spacer(Modifier.size(10.dp))
                    Text(
                        localizeDigits(Phones.format(n.number), arabicDigits),
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = { onCall(n.number) }) {
                        Icon(Icons.Filled.Call, contentDescription = null)
                    }
                }
            }
            TextButton(onClick = { addingNumber = true }) {
                Icon(Icons.Filled.Add, contentDescription = null)
                Spacer(Modifier.size(6.dp))
                Text(stringResource(R.string.add_number))
            }
        }

        SectionCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        stringResource(R.string.birthday),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = extras.birthday ?: "0000-00-00",
                        style = MaterialTheme.typography.bodyLarge
                    )
                }
                TextButton(onClick = { editingBirthday = true }) {
                    Text(stringResource(R.string.save_changes))
                }
            }
        }

        SectionCard {
            Text(
                stringResource(R.string.links),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            extras.websites.forEach { w ->
                Text(
                    text = w,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { Share.copy(context, w) }
                        .padding(vertical = 6.dp)
                )
            }
            TextButton(onClick = { addingLink = true }) {
                Icon(Icons.Filled.Add, contentDescription = null)
                Spacer(Modifier.size(6.dp))
                Text(stringResource(R.string.add_link))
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
                        if (index == colour) Text("✓", color = Color(0xFFE8EAEF))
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
            TextButton(onClick = {
                exportLauncher.launch(contact.name.replace(" ", "_") + ".vcf")
            }) { Text(stringResource(R.string.export_contact)) }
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
                    model.saveStyle(ContactStyle(contact.lookupKey, colour, ringMode, lineSubId, note))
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
                textAlign = TextAlign.Center
            )
        }
        Spacer(Modifier.size(24.dp))
    }

    if (renaming) {
        TextDialog(
            title = stringResource(R.string.rename_contact),
            value = newName,
            onChange = { newName = it },
            onDismiss = { renaming = false },
            onConfirm = {
                if (newName.isNotBlank()) {
                    ContactsWriter.rename(context, contact.lookupKey, newName.trim())
                    model.refreshContacts()
                }
                renaming = false
            }
        )
    }

    if (addingNumber) {
        TextDialog(
            title = stringResource(R.string.add_number),
            value = numberDraft,
            onChange = { numberDraft = it },
            onDismiss = { addingNumber = false },
            onConfirm = {
                if (numberDraft.isNotBlank()) {
                    ContactsWriter.addNumber(context, contact.lookupKey, numberDraft.trim())
                    numberDraft = ""
                    model.refreshContacts()
                }
                addingNumber = false
            }
        )
    }

    if (addingLink) {
        TextDialog(
            title = stringResource(R.string.add_link),
            value = linkDraft,
            onChange = { linkDraft = it },
            onDismiss = { addingLink = false },
            onConfirm = {
                if (linkDraft.isNotBlank()) {
                    ContactExtras.addWebsite(context, contact.lookupKey, linkDraft.trim())
                    linkDraft = ""
                    extras = ContactExtras.load(context, contact.id)
                }
                addingLink = false
            }
        )
    }

    if (editingBirthday) {
        TextDialog(
            title = stringResource(R.string.birthday),
            value = birthdayDraft,
            onChange = { birthdayDraft = it },
            onDismiss = { editingBirthday = false },
            onConfirm = {
                ContactExtras.setBirthday(context, contact.lookupKey, birthdayDraft.trim())
                extras = ContactExtras.load(context, contact.id)
                editingBirthday = false
            }
        )
    }

    if (newGroup) {
        TextDialog(
            title = stringResource(R.string.groups),
            value = groupName,
            onChange = { groupName = it },
            onDismiss = { newGroup = false },
            onConfirm = {
                if (groupName.isNotBlank()) model.addGroup(groupName.trim())
                groupName = ""
                newGroup = false
            }
        )
    }
}

@Composable
private fun TextDialog(
    title: String,
    value: String,
    onChange: (String) -> Unit,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = onChange,
                singleLine = true,
                shape = RoundedCornerShape(12.dp)
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text(stringResource(R.string.save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        }
    )
}

private fun typeLabel(row: PhoneRow): String = when (row.type) {
    Phone.TYPE_HOME -> "Home"
    Phone.TYPE_WORK -> "Work"
    Phone.TYPE_MOBILE -> "Mobile"
    Phone.TYPE_FAX_WORK -> "Fax"
    else -> if (row.label.isNotBlank()) row.label else "Other"
}
