package com.lephono.bisto.ui.screens

import android.provider.ContactsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.lephono.bisto.AppModel
import com.lephono.bisto.R
import com.lephono.bisto.core.ContactStyle
import com.lephono.bisto.data.ContactMeta
import com.lephono.bisto.data.ContactReminders
import com.lephono.bisto.data.ContactsWriter
import com.lephono.bisto.data.PhotoLoader
import com.lephono.bisto.ui.ContactColours
import com.lephono.bisto.ui.PhotoAvatar
import com.lephono.bisto.ui.SectionCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Add-new-contact, with the same fields an existing contact has on its detail /
 * edit surface: photo, name parts, every number with its type/label, emails,
 * birthday, links, company, address, notes, groups (Lephono's and the system's),
 * favourite, colour, ring mode and default line. Saving goes through
 * [ContactsWriter.addFull], so the contact lands in the same account/source as
 * the existing contacts (shown, and changeable, under "Save to") with the same
 * provider rows, and appears in list/detail identically — including when it has
 * no phone number.
 *
 */
@Composable
fun ContactEditScreen(
    model: AppModel,
    onDone: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var givenName by remember { mutableStateOf("") }
    var middleName by remember { mutableStateOf("") }
    var familyName by remember { mutableStateOf("") }
    var nickname by remember { mutableStateOf("") }
    var phones by remember {
        mutableStateOf(listOf(ContactsWriter.PhoneEntry("")))
    }
    var emails by remember {
        mutableStateOf(listOf(ContactsWriter.EmailEntry("")))
    }
    var photoUri by remember { mutableStateOf<String?>(null) }
    var photoJpeg by remember { mutableStateOf<ByteArray?>(null) }
    var birthday by remember { mutableStateOf("") }
    var website by remember { mutableStateOf("") }
    var company by remember { mutableStateOf("") }
    var jobTitle by remember { mutableStateOf("") }
    var address by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var starred by remember { mutableStateOf(false) }
    var colour by remember { mutableStateOf(0) }
    var ringMode by remember { mutableStateOf(ContactStyle.RING_DEFAULT) }
    var lineSubId by remember { mutableStateOf(-1) }
    var myGroupIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var systemGroupIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    // null = auto (same source as existing contacts); set only when the owner picks.
    var chosenAccount by remember {
        mutableStateOf<ContactsWriter.ContactAccount?>(null)
    }
    var accounts by remember {
        mutableStateOf<List<ContactsWriter.ContactAccount>>(emptyList())
    }
    // 1.8: app-private extras applied to the new contact after creation.
    var customFields by remember {
        mutableStateOf(listOf(ContactMeta.CustomField("", "")))
    }
    var hiddenContact by remember { mutableStateOf(false) }
    var birthdayReminder by remember { mutableStateOf(false) }
    var ringtoneUri by remember { mutableStateOf<String?>(null) }
    var ringtoneTitle by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    val myGroups = model.myGroups.collectAsState().value
    val systemGroups = model.systemGroups.collectAsState().value
    val lines = model.lines.collectAsState().value

    LaunchedEffect(Unit) {
        accounts = withContext(Dispatchers.IO) { ContactsWriter.accounts(context) }
    }

    val photoLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val jpeg = PhotoLoader.toJpeg(context, uri)
                if (jpeg != null) {
                    photoJpeg = jpeg
                    photoUri = uri.toString()
                }
            }
        }
    }

    val ringtoneLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == android.app.Activity.RESULT_OK) {
            @Suppress("DEPRECATION")
            val uri = result.data?.getParcelableExtra<android.net.Uri>(
                android.media.RingtoneManager.EXTRA_RINGTONE_PICKED_URI
            )
            ringtoneUri = uri?.toString()
            ringtoneTitle = uri?.let {
                try {
                    android.media.RingtoneManager.getRingtone(context, it)
                        ?.getTitle(context)
                } catch (t: Throwable) {
                    null
                }
            }
        }
    }

    val displayName = listOf(givenName, middleName, familyName)
        .map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" ")
    val canSave = !saving && (
        displayName.isNotBlank() ||
            phones.any { it.number.isNotBlank() } ||
            emails.any { it.address.isNotBlank() }
        )

    val save: () -> Unit = {
                    saving = true
                    error = null
                    val draft = ContactsWriter.NewContact(
                        givenName = givenName,
                        middleName = middleName,
                        familyName = familyName,
                        nickname = nickname,
                        phones = phones,
                        emails = emails,
                        photoJpeg = photoJpeg,
                        // The detail screen's note is the Lephono style note; the
                        // provider Note row is written too so other apps see it.
                        note = note,
                        birthday = birthday,
                        websites = listOf(website),
                        company = company,
                        jobTitle = jobTitle,
                        address = address,
                        starred = starred,
                        systemGroupIds = systemGroupIds.toList(),
                        account = chosenAccount
                    )
                    scope.launch {
                        val created = withContext(Dispatchers.IO) {
                            ContactsWriter.addFull(context, draft)
                        }
                        saving = false
                        if (created == null) {
                            error = context.getString(R.string.save_failed_permission)
                        } else {
                            val lookupKey = created.lookupKey
                            if (lookupKey != null) {
                                for (groupId in myGroupIds) {
                                    model.setMember(groupId, lookupKey, true)
                                }
                                if (note.isNotBlank() || colour != 0 ||
                                    ringMode != ContactStyle.RING_DEFAULT || lineSubId >= 0
                                ) {
                                    model.saveStyle(
                                        ContactStyle(
                                            lookupKey, colour, ringMode, lineSubId, note.trim()
                                        )
                                    )
                                }
                            }
                            if (lookupKey != null) {
                                val fields = customFields.filter {
                                    it.label.isNotBlank() && it.value.isNotBlank()
                                }
                                val reminders = ArrayList<ContactMeta.Reminder>()
                                if (birthdayReminder && birthday.isNotBlank()) {
                                    ContactMeta.nextBirthdayMillis(birthday.trim())
                                        ?.let { next ->
                                            reminders.add(
                                                ContactMeta.Reminder(
                                                    id = System.currentTimeMillis(),
                                                    title = context.getString(
                                                        R.string.c18_birthday_today,
                                                        displayName
                                                    ),
                                                    triggerAt = next,
                                                    kind = ContactMeta.Reminder
                                                        .KIND_BIRTHDAY,
                                                    birthday = birthday.trim()
                                                )
                                            )
                                        }
                                }
                                if (fields.isNotEmpty() || hiddenContact ||
                                    ringtoneUri != null || reminders.isNotEmpty()
                                ) {
                                    ContactMeta.save(
                                        context, lookupKey,
                                        ContactMeta.Meta(
                                            hidden = hiddenContact,
                                            customFields = fields,
                                            reminders = reminders,
                                            ringtoneUri = ringtoneUri,
                                            ringtoneTitle = ringtoneTitle,
                                            contactName = displayName
                                        )
                                    )
                                    reminders.forEach { reminder ->
                                        ContactReminders.schedule(
                                            context, lookupKey, displayName, reminder
                                        )
                                    }
                                }
                                if (ringtoneUri != null && created.contactId != null) {
                                    ContactsWriter.setCustomRingtone(
                                        context, created.contactId, ringtoneUri
                                    )
                                }
                            }
                            model.refreshContacts()
                            model.refreshLocal()
                            onDone()
                        }
                    }
    }

    Column(
        Modifier
            .fillMaxSize()
            .imePadding()
            .verticalScroll(rememberScrollState())
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onDone) {
                Icon(Icons.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
            }
            Text(
                stringResource(R.string.add_contact),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f)
            )
            TextButton(enabled = canSave, onClick = save) {
                Text(stringResource(R.string.save))
            }
        }

        // Photo, exactly like the detail header (tap to pick).
        Column(
            Modifier.fillMaxWidth().padding(vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(Modifier.clickable { photoLauncher.launch("image/*") }) {
                PhotoAvatar(
                    photoUri = photoUri,
                    initials = initialsOf(displayName),
                    colour = ContactColours[Math.floorMod(colour, ContactColours.size)],
                    size = 96
                )
            }
            Row {
                TextButton(onClick = { photoLauncher.launch("image/*") }) {
                    Text(
                        stringResource(
                            if (photoJpeg == null) R.string.add_photo
                            else R.string.change_photo
                        )
                    )
                }
                if (photoJpeg != null) {
                    TextButton(onClick = { photoJpeg = null; photoUri = null }) {
                        Text(stringResource(R.string.delete))
                    }
                }
            }
        }

        SectionCard {
            Field(givenName, { givenName = it }, stringResource(R.string.first_name))
            Field(middleName, { middleName = it }, stringResource(R.string.middle_name))
            Field(familyName, { familyName = it }, stringResource(R.string.last_name))
            Field(nickname, { nickname = it }, stringResource(R.string.nickname))
        }

        SectionCard {
            Text(
                stringResource(R.string.numbers),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            phones.forEachIndexed { index, phone ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = phone.number,
                        onValueChange = { v ->
                            phones = phones.toMutableList()
                                .also { it[index] = phone.copy(number = v) }
                        },
                        label = { Text(stringResource(R.string.phone_label)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        modifier = Modifier.weight(1f)
                    )
                    if (phones.size > 1) {
                        IconButton(onClick = {
                            phones = phones.toMutableList().also { it.removeAt(index) }
                        }) {
                            Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.delete))
                        }
                    }
                }
                TypeChips(
                    options = PHONE_TYPES,
                    selected = phone.type,
                    onSelect = { type ->
                        phones = phones.toMutableList()
                            .also { it[index] = phone.copy(type = type) }
                    }
                )
                if (phone.type == ContactsContract.CommonDataKinds.Phone.TYPE_CUSTOM) {
                    Field(
                        phone.label,
                        { v ->
                            phones = phones.toMutableList()
                                .also { it[index] = phone.copy(label = v) }
                        },
                        stringResource(R.string.label_label)
                    )
                }
            }
            TextButton(onClick = { phones = phones + ContactsWriter.PhoneEntry("") }) {
                Icon(Icons.Filled.Add, contentDescription = null)
                Spacer(Modifier.size(6.dp))
                Text(stringResource(R.string.add_number))
            }
        }

        SectionCard {
            Text(
                stringResource(R.string.email_label),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            emails.forEachIndexed { index, email ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = email.address,
                        onValueChange = { v ->
                            emails = emails.toMutableList()
                                .also { it[index] = email.copy(address = v) }
                        },
                        label = { Text(stringResource(R.string.email_label)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                        modifier = Modifier.weight(1f)
                    )
                    if (emails.size > 1) {
                        IconButton(onClick = {
                            emails = emails.toMutableList().also { it.removeAt(index) }
                        }) {
                            Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.delete))
                        }
                    }
                }
                TypeChips(
                    options = EMAIL_TYPES,
                    selected = email.type,
                    onSelect = { type ->
                        emails = emails.toMutableList()
                            .also { it[index] = email.copy(type = type) }
                    }
                )
                if (email.type == ContactsContract.CommonDataKinds.Email.TYPE_CUSTOM) {
                    Field(
                        email.label,
                        { v ->
                            emails = emails.toMutableList()
                                .also { it[index] = email.copy(label = v) }
                        },
                        stringResource(R.string.label_label)
                    )
                }
            }
            TextButton(onClick = { emails = emails + ContactsWriter.EmailEntry("") }) {
                Icon(Icons.Filled.Add, contentDescription = null)
                Spacer(Modifier.size(6.dp))
                Text(stringResource(R.string.add_email))
            }
        }

        SectionCard {
            Field(birthday, { birthday = it }, stringResource(R.string.birthday) + " (YYYY-MM-DD)")
            Field(website, { website = it }, stringResource(R.string.links))
            Field(company, { company = it }, stringResource(R.string.company))
            Field(jobTitle, { jobTitle = it }, stringResource(R.string.job_title))
            Field(address, { address = it }, stringResource(R.string.address_label))
            OutlinedTextField(
                value = note,
                onValueChange = { note = it },
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                label = { Text(stringResource(R.string.notes)) },
                minLines = 2
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    stringResource(R.string.favourite),
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.weight(1f)
                )
                Switch(checked = starred, onCheckedChange = { starred = it })
            }
        }

        if (myGroups.isNotEmpty() || systemGroups.isNotEmpty()) {
            SectionCard {
                Text(
                    stringResource(R.string.groups),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.size(8.dp))
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    myGroups.forEach { g ->
                        FilterChip(
                            selected = myGroupIds.contains(g.id),
                            onClick = {
                                myGroupIds = if (myGroupIds.contains(g.id)) {
                                    myGroupIds - g.id
                                } else {
                                    myGroupIds + g.id
                                }
                            },
                            label = { Text(g.title) }
                        )
                    }
                    systemGroups.forEach { g ->
                        FilterChip(
                            selected = systemGroupIds.contains(g.id),
                            onClick = {
                                systemGroupIds = if (systemGroupIds.contains(g.id)) {
                                    systemGroupIds - g.id
                                } else {
                                    systemGroupIds + g.id
                                }
                            },
                            label = { Text(g.title) }
                        )
                    }
                }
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
            Spacer(Modifier.size(14.dp))
            Text(
                stringResource(R.string.ring_mode),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.size(8.dp))
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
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
            if (lines.isNotEmpty()) {
                Spacer(Modifier.size(14.dp))
                Text(
                    stringResource(R.string.default_line),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.size(8.dp))
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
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
            Text(
                stringResource(R.string.c18_custom_fields),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            customFields.forEachIndexed { index, field ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = field.label,
                        onValueChange = { v ->
                            customFields = customFields.toMutableList()
                                .also { it[index] = field.copy(label = v) }
                        },
                        label = { Text(stringResource(R.string.c18_field_label)) },
                        singleLine = true,
                        modifier = Modifier.weight(1f).padding(vertical = 4.dp)
                    )
                    Spacer(Modifier.size(8.dp))
                    OutlinedTextField(
                        value = field.value,
                        onValueChange = { v ->
                            customFields = customFields.toMutableList()
                                .also { it[index] = field.copy(value = v) }
                        },
                        label = { Text(stringResource(R.string.c18_field_value)) },
                        singleLine = true,
                        modifier = Modifier.weight(1f).padding(vertical = 4.dp)
                    )
                    if (customFields.size > 1) {
                        IconButton(onClick = {
                            customFields = customFields.toMutableList()
                                .also { it.removeAt(index) }
                        }) {
                            Icon(
                                Icons.Filled.Close,
                                contentDescription = stringResource(R.string.delete)
                            )
                        }
                    }
                }
            }
            TextButton(onClick = {
                customFields = customFields + ContactMeta.CustomField("", "")
            }) {
                Icon(Icons.Filled.Add, contentDescription = null)
                Spacer(Modifier.size(6.dp))
                Text(stringResource(R.string.c18_add_field))
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    stringResource(R.string.c18_birthday_reminder),
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.weight(1f)
                )
                Switch(
                    checked = birthdayReminder,
                    onCheckedChange = { birthdayReminder = it }
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        stringResource(R.string.c18_hide_contact),
                        style = MaterialTheme.typography.bodyLarge
                    )
                    Text(
                        stringResource(R.string.c18_hidden_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = hiddenContact,
                    onCheckedChange = { hiddenContact = it }
                )
            }
            Spacer(Modifier.size(8.dp))
            Text(
                stringResource(R.string.c18_ringtone),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                ringtoneTitle ?: stringResource(R.string.c18_ringtone_default),
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.padding(vertical = 4.dp)
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TextButton(onClick = {
                    val intent = android.content.Intent(
                        android.media.RingtoneManager.ACTION_RINGTONE_PICKER
                    ).apply {
                        putExtra(
                            android.media.RingtoneManager.EXTRA_RINGTONE_TYPE,
                            android.media.RingtoneManager.TYPE_RINGTONE
                        )
                        putExtra(
                            android.media.RingtoneManager.EXTRA_RINGTONE_TITLE,
                            context.getString(R.string.c18_pick_ringtone)
                        )
                    }
                    try {
                        ringtoneLauncher.launch(intent)
                    } catch (t: Throwable) {
                    }
                }) { Text(stringResource(R.string.c18_pick_ringtone)) }
                if (ringtoneUri != null) {
                    TextButton(onClick = {
                        ringtoneUri = null
                        ringtoneTitle = null
                    }) { Text(stringResource(R.string.c18_clear_ringtone)) }
                }
            }
        }

        SectionCard {
            Text(
                stringResource(R.string.save_to),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.size(4.dp))
            Text(
                stringResource(R.string.save_to_body),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.size(8.dp))
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = chosenAccount == null,
                    onClick = { chosenAccount = null },
                    label = {
                        Text(
                            stringResource(
                                R.string.auto_account,
                                accounts.firstOrNull { !it.isLocal }?.label
                                    ?.ifBlank { null }
                                    ?: stringResource(R.string.device_only)
                            )
                        )
                    }
                )
                accounts.forEach { account ->
                    FilterChip(
                        selected = chosenAccount == account,
                        onClick = { chosenAccount = account },
                        label = { Text(account.label.ifBlank { stringResource(R.string.device_only) }) }
                    )
                }
                if (accounts.none { it.isLocal }) {
                    val local = ContactsWriter.ContactAccount(null, null)
                    FilterChip(
                        selected = chosenAccount == local,
                        onClick = { chosenAccount = local },
                        label = { Text(stringResource(R.string.device_only)) }
                    )
                }
            }
        }

        if (error != null) {
            Text(
                error ?: "",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
            )
        }

        Button(
            onClick = save,
            enabled = canSave,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 4.dp)
        ) {
            Text(
                if (saving) stringResource(R.string.saving) else stringResource(R.string.save)
            )
        }
        Spacer(Modifier.size(24.dp))
    }
}

@Composable
private fun Field(value: String, onChange: (String) -> Unit, label: String) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
    )
}

@Composable
private fun TypeChips(
    options: List<Pair<Int, Int>>,
    selected: Int,
    onSelect: (Int) -> Unit
) {
    Row(
        Modifier
            .horizontalScroll(rememberScrollState())
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        options.forEach { (type, label) ->
            FilterChip(
                selected = selected == type,
                onClick = { onSelect(type) },
                label = { Text(stringResource(label)) }
            )
        }
    }
}

private fun initialsOf(name: String): String {
    val parts = name.trim().split(" ").filter { it.isNotEmpty() }
    return when {
        parts.isEmpty() -> "+"
        parts.size == 1 -> parts[0].take(1)
        else -> parts[0].take(1) + parts[1].take(1)
    }
}

private val PHONE_TYPES = listOf(
    ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE to R.string.type_mobile,
    ContactsContract.CommonDataKinds.Phone.TYPE_HOME to R.string.type_home,
    ContactsContract.CommonDataKinds.Phone.TYPE_WORK to R.string.type_work,
    ContactsContract.CommonDataKinds.Phone.TYPE_MAIN to R.string.type_main,
    ContactsContract.CommonDataKinds.Phone.TYPE_FAX_WORK to R.string.type_fax,
    ContactsContract.CommonDataKinds.Phone.TYPE_CUSTOM to R.string.type_custom
)

private val EMAIL_TYPES = listOf(
    ContactsContract.CommonDataKinds.Email.TYPE_HOME to R.string.type_home,
    ContactsContract.CommonDataKinds.Email.TYPE_WORK to R.string.type_work,
    ContactsContract.CommonDataKinds.Email.TYPE_MOBILE to R.string.type_mobile,
    ContactsContract.CommonDataKinds.Email.TYPE_CUSTOM to R.string.type_custom
)
