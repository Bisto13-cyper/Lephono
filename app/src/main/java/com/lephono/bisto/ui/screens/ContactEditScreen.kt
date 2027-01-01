package com.lephono.bisto.ui.screens

import android.provider.ContactsContract
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.lephono.bisto.AppModel
import com.lephono.bisto.core.EditorSections
import com.lephono.bisto.R
import com.lephono.bisto.core.ContactStyle
import com.lephono.bisto.data.CallScreenPrefs
import com.lephono.bisto.data.ContactMeta
import com.lephono.bisto.data.ContactTags
import com.lephono.bisto.data.ContactReminders
import com.lephono.bisto.data.ContactsWriter
import com.lephono.bisto.data.GroupPrefs
import com.lephono.bisto.data.PhotoLoader
import com.lephono.bisto.ui.BirthdayField
import com.lephono.bisto.ui.CustomDatesEditor
import com.lephono.bisto.ui.ContactColours
import com.lephono.bisto.ui.DiscardChangesDialog
import com.lephono.bisto.ui.FieldTagSelector
import com.lephono.bisto.ui.Format
import com.lephono.bisto.ui.RelationPickerDialog
import com.lephono.bisto.ui.ReminderPickerDialog
import com.lephono.bisto.ui.relationKindLabel
import com.lephono.bisto.ui.TagSelector
import com.lephono.bisto.ui.retargetFieldAttachments
import com.lephono.bisto.ui.stagedTag
import com.lephono.bisto.ui.toggleFieldAttachment
import com.lephono.bisto.ui.PhotoAvatar
import com.lephono.bisto.ui.groupSourceLabel
import com.lephono.bisto.ui.EditorSection
import com.lephono.bisto.ui.SectionCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.lephono.bisto.ui.lephonoActionIcon

/**
 * Add-new-contact, with the same options an existing contact has on its
 * detail / edit surface, starting empty: photo, name parts, numbers and
 * emails with their per-field colour-dot tags (no type chips — new rows
 * take the writer defaults, Mobile/Home), birthday, links, company,
 * address, notes, groups (Lephono's, incl. inventing one inline, and the
 * system's), relations, custom reminders, favourite, colour, ring mode,
 * default line (SIM), custom fields, hidden, ringtone and call
 * background — plus the create-only save-to account choice. The shared
 * editor pieces (tag selectors, birthday field, relation picker,
 * reminder picker) are the same components edit uses. Saving goes through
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
    var websites by remember { mutableStateOf(listOf("")) }
    var company by remember { mutableStateOf("") }
    var jobTitle by remember { mutableStateOf("") }
    // Item 2.1: Job department + structured Address, all optional.
    var department by remember { mutableStateOf("") }
    var street by remember { mutableStateOf("") }
    var city by remember { mutableStateOf("") }
    var country by remember { mutableStateOf("") }
    var postalCode by remember { mutableStateOf("") }
    var mapLink by remember { mutableStateOf("") }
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
    // Item 17: anniversaries / custom date fields, staged like the rest.
    var customDates by remember {
        mutableStateOf<List<com.lephono.bisto.core.CustomDateField>>(
            emptyList()
        )
    }
    var hiddenContact by remember { mutableStateOf(false) }
    var birthdayReminder by remember { mutableStateOf(false) }
    var ringtoneUri by remember { mutableStateOf<String?>(null) }
    var ringtoneTitle by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    // 1.9 tags: existing definitions plus any invented inline, staged until Save.
    var allTags by remember { mutableStateOf(ContactTags.all(context)) }
    var selectedTagIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    // 1.9.14: tags attached to individual numbers/addresses.
    var fieldAttachments by remember {
        mutableStateOf<List<ContactTags.FieldTag>>(emptyList())
    }
    // Same options as edit: relations, custom reminders, call background,
    // and a Lephono group invented inline (created only at Save).
    var relations by remember {
        mutableStateOf<List<ContactMeta.Relation>>(emptyList())
    }
    var customReminders by remember {
        mutableStateOf<List<ContactMeta.Reminder>>(emptyList())
    }
    var addingRelation by remember { mutableStateOf(false) }
    var addingReminder by remember { mutableStateOf(false) }
    var editingReminder by remember {
        mutableStateOf<ContactMeta.Reminder?>(null)
    }
    var stagedNewGroups by remember { mutableStateOf<List<String>>(emptyList()) }
    var newGroup by remember { mutableStateOf(false) }
    var groupName by remember { mutableStateOf("") }
    var callBgPath by remember { mutableStateOf<String?>(null) }
    var confirmingDiscard by remember { mutableStateOf(false) }
    // Item 5: collapsible sections, all collapsed initially (same
    // organisation and behaviour as Edit), several open at once.
    var expandedSections by remember {
        mutableStateOf(
            com.lephono.bisto.core.EditorSections.initialExpanded()
        )
    }
    // Inline rows: Add appends a blank editable row and focuses it.
    var focusPhoneIndex by remember { mutableStateOf(-1) }
    var focusEmailIndex by remember { mutableStateOf(-1) }
    var focusFieldIndex by remember { mutableStateOf(-1) }
    var focusLinkIndex by remember { mutableStateOf(-1) }

    // 1.9: groups hidden in Settings are not offered here either.
    val myGroups = GroupPrefs.visible(
        context, model.myGroups.collectAsState().value
    )
    val systemGroups = GroupPrefs.visible(
        context, model.systemGroups.collectAsState().value
    )
    val lines = model.lines.collectAsState().value
    val allContacts = model.contacts.collectAsState().value
    val blockedNow = model.blocked.collectAsState().value

    LaunchedEffect(Unit) {
        accounts = withContext(Dispatchers.IO) { ContactsWriter.accounts(context) }
    }

    // OpenDocument (not GetContent) so a persistable read grant can be taken:
    // the picked URI stays readable for the staged preview, and the JPEG is
    // decoded immediately while the grant is unquestionably alive. The photo
    // itself is only staged here; nothing is written until Save.
    val photoLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (t: Throwable) {
            }
            scope.launch {
                val jpeg = PhotoLoader.toJpeg(context, uri)
                if (jpeg != null) {
                    photoJpeg = jpeg
                    photoUri = uri.toString()
                } else {
                    android.widget.Toast.makeText(
                        context, R.string.c19_photo_pick_failed,
                        android.widget.Toast.LENGTH_LONG
                    ).show()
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

    var callBgPreview by remember {
        mutableStateOf<android.graphics.Bitmap?>(null)
    }
    LaunchedEffect(callBgPath) {
        callBgPreview = if (callBgPath == null) {
            null
        } else {
            withContext(Dispatchers.IO) {
                CallScreenPrefs.loadCenterCropBitmap(callBgPath, 720, 360)
            }
        }
    }
    val callBgLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                // Copy into private storage now (the grant may not
                // survive), but only point the contact at it on Save —
                // exactly like edit.
                val path = withContext(Dispatchers.IO) {
                    CallScreenPrefs.copyImageToPrivate(context, uri, "contact")
                }
                if (path != null) callBgPath = path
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

    // Staged editing: every field above is local state, so dirty is simply
    // "differs from the blank form". Back asks before discarding.
    val fingerprint = listOf(
        givenName, middleName, familyName, nickname, phones.toString(),
        emails.toString(), photoJpeg?.contentHashCode().toString(), birthday,
        websites.toString(), company, jobTitle, department, street,
        city, country, postalCode, mapLink, note,
        starred.toString(),
        colour.toString(), ringMode.toString(), lineSubId.toString(),
        myGroupIds.toString(), systemGroupIds.toString(),
        chosenAccount.toString(), customFields.toString(),
        customDates.toString(),
        hiddenContact.toString(), birthdayReminder.toString(),
        ringtoneUri ?: "", selectedTagIds.toString(),
        fieldAttachments.toString(), relations.toString(),
        customReminders.toString(), stagedNewGroups.toString(),
        callBgPath ?: ""
    ).joinToString("|")
    val initialFingerprint = remember { fingerprint }
    val dirty = fingerprint != initialFingerprint
    BackHandler(enabled = dirty && !saving) { confirmingDiscard = true }
    val phonesCountSummary = stringResource(
        R.string.editor_summary_count,
        com.lephono.bisto.core.EditorSections.filledCount(
            phones.map { it.number }
        )
    )
    val emailsCountSummary = stringResource(
        R.string.editor_summary_count,
        com.lephono.bisto.core.EditorSections.filledCount(
            emails.map { it.address }
        )
    )
    val relationsCountSummary = stringResource(
        R.string.editor_summary_count, relations.size
    )
    val tagsCountSummary = stringResource(
        R.string.editor_summary_count, selectedTagIds.size
    )
    val groupsCountSummary = stringResource(
        R.string.editor_summary_count,
        myGroupIds.size + systemGroupIds.size + stagedNewGroups.size
    )
    val remindersCountSummary = stringResource(
        R.string.editor_summary_count, customReminders.size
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
                        websites = websites,
                        company = company,
                        jobTitle = jobTitle,
                        department = department,
                        street = street,
                        city = city,
                        country = country,
                        postalCode = postalCode,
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
                                // Tags (including any created inline) are only
                                // persisted now, at Save.
                                val tagIdMap =
                                    ContactTags.resolveStagedMapped(
                                        context, lookupKey,
                                        selectedTagIds +
                                            fieldAttachments.map { it.tagId }
                                    )
                                val resolvedAttachments =
                                    fieldAttachments.mapNotNull { a ->
                                        tagIdMap[a.tagId]?.let { resolved ->
                                            ContactTags.FieldTag(
                                                resolved, a.kind, a.value
                                            )
                                        }
                                    }
                                ContactTags.setFor(
                                    context, lookupKey,
                                    tagIdMap.values.toSet() +
                                        resolvedAttachments.map { it.tagId }
                                )
                                ContactTags.setFieldTags(
                                    context, lookupKey, resolvedAttachments
                                )
                                // A phone/email tag created at contact
                                // level with no field chosen lands on the
                                // first number/address (legacy rule).
                                ContactTags.migrateLegacyFieldTags(
                                    context, lookupKey,
                                    phones.map { it.number },
                                    emails.map { it.address }
                                )
                                val finalGroupIds = myGroupIds.toMutableSet()
                                for (title in stagedNewGroups) {
                                    val id = model.addGroupNow(title)
                                    if (id > 0) finalGroupIds.add(id)
                                }
                                for (groupId in finalGroupIds) {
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
                                reminders.addAll(customReminders)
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
                                // Item 3: always write the meta so
                                // the creation is recorded in the
                                // contact's Timeline edit history.
                                if (true) {
                                    val metaToSave = ContactMeta
                                        .withCustomDateReminders(
                                            ContactMeta.Meta(
                                            hidden = hiddenContact,
                                            customFields = fields,
                                            customDates = customDates,
                                            relations = relations,
                                            reminders = reminders,
                                            ringtoneUri = ringtoneUri,
                                            ringtoneTitle = ringtoneTitle,
                                            contactName = displayName,
                                            mapLink = mapLink.trim(),
                                            editHistory = listOf(
                                                com.lephono.bisto.core
                                                    .ContactTimeline
                                                    .createdRecord(
                                                        System
                                                            .currentTimeMillis(),
                                                        displayName.ifBlank {
                                                            phones.firstOrNull {
                                                                it.number
                                                                    .isNotBlank()
                                                            }?.number ?: ""
                                                        }
                                                    )
                                            )
                                            ),
                                            lookupKey, displayName,
                                            { field ->
                                                context.getString(
                                                    R.string
                                                        .i28d_anniversary_reminder_title,
                                                    field.label, displayName
                                                )
                                            }
                                        )
                                    ContactMeta.save(
                                        context, lookupKey, metaToSave
                                    )
                                    metaToSave.reminders.forEach { reminder ->
                                        ContactReminders.schedule(
                                            context, lookupKey, displayName, reminder
                                        )
                                    }
                                    // Reciprocal halves on the other
                                    // contacts, same as an edit save.
                                    ContactMeta.syncRelationPairs(
                                        context, lookupKey, displayName,
                                        emptyList(), relations
                                    )
                                }
                                if (callBgPath != null) {
                                    CallScreenPrefs
                                        .setContactBackgroundPath(
                                            context, lookupKey, callBgPath
                                        )
                                }
                                if (ringtoneUri != null && created.contactId != null) {
                                    ContactsWriter.setCustomRingtone(
                                        context, created.contactId, ringtoneUri
                                    )
                                }
                            }
                            model.refreshContacts()
                            model.refreshLocal()
                            android.widget.Toast.makeText(
                                context, R.string.saved,
                                android.widget.Toast.LENGTH_SHORT
                            ).show()
                            onDone()
                        }
                    }
    }

    // Item 5: header (with Save) stays fixed above the scrolling
    // sections, so Save is always accessible however many sections
    // are open.
    Column(
        Modifier
            .fillMaxSize()
            .imePadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = {
                if (dirty && !saving) confirmingDiscard = true else onDone()
            }) {
                Icon(lephonoActionIcon("back"), contentDescription = stringResource(R.string.back))
            }
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.add_contact),
                    style = MaterialTheme.typography.titleMedium
                )
                if (dirty) {
                    Text(
                        stringResource(R.string.c19_unsaved),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            TextButton(enabled = canSave, onClick = save) {
                Text(stringResource(R.string.save))
            }
        }
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
        ) {

        // Photo, exactly like the detail header (tap to pick).
        Column(
            Modifier.fillMaxWidth().padding(vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(Modifier.clickable { photoLauncher.launch(arrayOf("image/*")) }) {
                PhotoAvatar(
                    photoUri = photoUri,
                    initials = initialsOf(displayName),
                    colour = ContactColours[Math.floorMod(colour, ContactColours.size)],
                    size = 96
                )
            }
            Row {
                TextButton(onClick = { photoLauncher.launch(arrayOf("image/*")) }) {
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

        EditorSection(
            section = EditorSections.Section.PERSONAL,
            summary = EditorSections.summary(listOf(displayName, nickname, birthday)),
            expanded = EditorSections.isExpanded(expandedSections, EditorSections.Section.PERSONAL),
            onToggle = {
                expandedSections = EditorSections.toggled(
                    expandedSections, EditorSections.Section.PERSONAL
                )
            }
        ) {
            Field(givenName, { givenName = it }, stringResource(R.string.first_name))
            Field(middleName, { middleName = it }, stringResource(R.string.middle_name))
            Field(familyName, { familyName = it }, stringResource(R.string.last_name))
            Field(nickname, { nickname = it }, stringResource(R.string.nickname))
            Spacer(Modifier.size(12.dp))
            BirthdayField(
                birthday = birthday,
                onBirthdayChange = { birthday = it },
                reminder = birthdayReminder,
                onReminderChange = { birthdayReminder = it }
            )
            Spacer(Modifier.size(12.dp))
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

        EditorSection(
            section = EditorSections.Section.PHONES,
            summary = EditorSections.summary(listOf(EditorSections.firstFilled(phones.map { it.number }), phonesCountSummary)),
            expanded = EditorSections.isExpanded(expandedSections, EditorSections.Section.PHONES),
            onToggle = {
                expandedSections = EditorSections.toggled(
                    expandedSections, EditorSections.Section.PHONES
                )
            }
        ) {
            Text(
                stringResource(R.string.numbers),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            val phoneFocus = remember(phones.size) {
                List(phones.size) { FocusRequester() }
            }
            LaunchedEffect(focusPhoneIndex, phones.size) {
                if (focusPhoneIndex in phoneFocus.indices) {
                    try {
                        phoneFocus[focusPhoneIndex].requestFocus()
                    } catch (t: Throwable) {
                    }
                    focusPhoneIndex = -1
                }
            }
            phones.forEachIndexed { index, phone ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = phone.number,
                        onValueChange = { v ->
                            fieldAttachments = retargetFieldAttachments(
                                fieldAttachments,
                                com.lephono.bisto.core.TagDefs.PHONE,
                                phone.number, v
                            )
                            phones = phones.toMutableList()
                                .also { it[index] = phone.copy(number = v) }
                        },
                        label = { Text(stringResource(R.string.phone_label)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        modifier = Modifier.weight(1f)
                            .focusRequester(phoneFocus[index])
                    )
                    if (phones.size > 1) {
                        IconButton(onClick = {
                            fieldAttachments = retargetFieldAttachments(
                                fieldAttachments,
                                com.lephono.bisto.core.TagDefs.PHONE,
                                phone.number, ""
                            )
                            phones = phones.toMutableList().also { it.removeAt(index) }
                        }) {
                            Icon(lephonoActionIcon("close"), contentDescription = stringResource(R.string.delete))
                        }
                    }
                }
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
                FieldTagSelector(
                    tags = allTags,
                    kind = com.lephono.bisto.core.TagDefs.PHONE,
                    value = phone.number,
                    attachments = fieldAttachments,
                    onToggle = { tagId ->
                        val wasAttached = fieldAttachments.any {
                            it.tagId == tagId &&
                                it.kind == com.lephono.bisto.core.TagDefs.PHONE &&
                                com.lephono.bisto.core.TagDefs.fieldMatches(
                                    com.lephono.bisto.core.TagDefs.PHONE,
                                    it.value, phone.number
                                )
                        }
                        fieldAttachments = toggleFieldAttachment(
                            fieldAttachments, tagId,
                            com.lephono.bisto.core.TagDefs.PHONE, phone.number
                        )
                        val tag = allTags.firstOrNull { it.id == tagId }
                        selectedTagIds = if (
                            wasAttached && tag != null &&
                            com.lephono.bisto.core.TagDefs
                                .isFieldCategory(tag.category) &&
                            fieldAttachments.none { it.tagId == tagId }
                        ) {
                            // Detached from its last field: a phone/email
                            // tag does not linger at contact level.
                            selectedTagIds - tagId
                        } else {
                            selectedTagIds + tagId
                        }
                    },
                    onCreateTag = { tagName, global ->
                        val category = com.lephono.bisto.core.TagDefs.PHONE
                        val existing = allTags.firstOrNull {
                            it.local == !global &&
                                com.lephono.bisto.core.TagDefs.sameDefinition(
                                    it.category, it.name, category, tagName
                                )
                        }
                        val tag = existing ?: stagedTag(tagName, category, global)
                            .also { allTags = allTags + it }
                        selectedTagIds = selectedTagIds + tag.id
                        if (fieldAttachments.none {
                                it.tagId == tag.id &&
                                    it.kind == category &&
                                    com.lephono.bisto.core.TagDefs.fieldMatches(
                                        category, it.value, phone.number
                                    )
                            }
                        ) {
                            fieldAttachments = toggleFieldAttachment(
                                fieldAttachments, tag.id, category, phone.number
                            )
                        }
                    }
                )
            }
            TextButton(onClick = {
                phones = phones + ContactsWriter.PhoneEntry("")
                focusPhoneIndex = phones.lastIndex
            }) {
                Icon(lephonoActionIcon("add"), contentDescription = null)
                Spacer(Modifier.size(6.dp))
                Text(stringResource(R.string.add_number))
            }
        }

        EditorSection(
            section = EditorSections.Section.EMAIL,
            summary = EditorSections.summary(listOf(EditorSections.firstFilled(emails.map { it.address }), emailsCountSummary)),
            expanded = EditorSections.isExpanded(expandedSections, EditorSections.Section.EMAIL),
            onToggle = {
                expandedSections = EditorSections.toggled(
                    expandedSections, EditorSections.Section.EMAIL
                )
            }
        ) {
            Text(
                stringResource(R.string.email_label),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            val emailFocus = remember(emails.size) {
                List(emails.size) { FocusRequester() }
            }
            LaunchedEffect(focusEmailIndex, emails.size) {
                if (focusEmailIndex in emailFocus.indices) {
                    try {
                        emailFocus[focusEmailIndex].requestFocus()
                    } catch (t: Throwable) {
                    }
                    focusEmailIndex = -1
                }
            }
            emails.forEachIndexed { index, email ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = email.address,
                        onValueChange = { v ->
                            fieldAttachments = retargetFieldAttachments(
                                fieldAttachments,
                                com.lephono.bisto.core.TagDefs.EMAIL,
                                email.address, v
                            )
                            emails = emails.toMutableList()
                                .also { it[index] = email.copy(address = v) }
                        },
                        label = { Text(stringResource(R.string.email_label)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                        modifier = Modifier.weight(1f)
                            .focusRequester(emailFocus[index])
                    )
                    if (emails.size > 1) {
                        IconButton(onClick = {
                            fieldAttachments = retargetFieldAttachments(
                                fieldAttachments,
                                com.lephono.bisto.core.TagDefs.EMAIL,
                                email.address, ""
                            )
                            emails = emails.toMutableList().also { it.removeAt(index) }
                        }) {
                            Icon(lephonoActionIcon("close"), contentDescription = stringResource(R.string.delete))
                        }
                    }
                }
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
                FieldTagSelector(
                    tags = allTags,
                    kind = com.lephono.bisto.core.TagDefs.EMAIL,
                    value = email.address,
                    attachments = fieldAttachments,
                    onToggle = { tagId ->
                        val wasAttached = fieldAttachments.any {
                            it.tagId == tagId &&
                                it.kind == com.lephono.bisto.core.TagDefs.EMAIL &&
                                com.lephono.bisto.core.TagDefs.fieldMatches(
                                    com.lephono.bisto.core.TagDefs.EMAIL,
                                    it.value, email.address
                                )
                        }
                        fieldAttachments = toggleFieldAttachment(
                            fieldAttachments, tagId,
                            com.lephono.bisto.core.TagDefs.EMAIL, email.address
                        )
                        val tag = allTags.firstOrNull { it.id == tagId }
                        selectedTagIds = if (
                            wasAttached && tag != null &&
                            com.lephono.bisto.core.TagDefs
                                .isFieldCategory(tag.category) &&
                            fieldAttachments.none { it.tagId == tagId }
                        ) {
                            // Detached from its last field: a phone/email
                            // tag does not linger at contact level.
                            selectedTagIds - tagId
                        } else {
                            selectedTagIds + tagId
                        }
                    },
                    onCreateTag = { tagName, global ->
                        val category = com.lephono.bisto.core.TagDefs.EMAIL
                        val existing = allTags.firstOrNull {
                            it.local == !global &&
                                com.lephono.bisto.core.TagDefs.sameDefinition(
                                    it.category, it.name, category, tagName
                                )
                        }
                        val tag = existing ?: stagedTag(tagName, category, global)
                            .also { allTags = allTags + it }
                        selectedTagIds = selectedTagIds + tag.id
                        if (fieldAttachments.none {
                                it.tagId == tag.id &&
                                    it.kind == category &&
                                    com.lephono.bisto.core.TagDefs.fieldMatches(
                                        category, it.value, email.address
                                    )
                            }
                        ) {
                            fieldAttachments = toggleFieldAttachment(
                                fieldAttachments, tag.id, category, email.address
                            )
                        }
                    }
                )
            }
            TextButton(onClick = {
                emails = emails + ContactsWriter.EmailEntry("")
                focusEmailIndex = emails.lastIndex
            }) {
                Icon(lephonoActionIcon("add"), contentDescription = null)
                Spacer(Modifier.size(6.dp))
                Text(stringResource(R.string.add_email))
            }
        }

        EditorSection(
            section = EditorSections.Section.WORK,
            summary = EditorSections.summary(listOf(jobTitle, company, department)),
            expanded = EditorSections.isExpanded(expandedSections, EditorSections.Section.WORK),
            onToggle = {
                expandedSections = EditorSections.toggled(
                    expandedSections, EditorSections.Section.WORK
                )
            }
        ) {
            Field(jobTitle, { jobTitle = it }, stringResource(R.string.job_title))
            Field(company, { company = it }, stringResource(R.string.company))
            Field(department, { department = it }, stringResource(R.string.department))
        }

        EditorSection(
            section = EditorSections.Section.ADDRESS,
            summary = EditorSections.summary(listOf(street, city, country)),
            expanded = EditorSections.isExpanded(expandedSections, EditorSections.Section.ADDRESS),
            onToggle = {
                expandedSections = EditorSections.toggled(
                    expandedSections, EditorSections.Section.ADDRESS
                )
            }
        ) {
            Field(street, { street = it }, stringResource(R.string.street))
            Field(city, { city = it }, stringResource(R.string.city))
            Field(country, { country = it }, stringResource(R.string.country))
            Field(postalCode, { postalCode = it }, stringResource(R.string.postal_code))
            Field(mapLink, { mapLink = it }, stringResource(R.string.map_link))
        }

        EditorSection(
            section = EditorSections.Section.RELATIONSHIPS,
            summary = EditorSections.summary(listOf(relations.firstOrNull()?.nameSnapshot ?: "", relationsCountSummary)),
            expanded = EditorSections.isExpanded(expandedSections, EditorSections.Section.RELATIONSHIPS),
            onToggle = {
                expandedSections = EditorSections.toggled(
                    expandedSections, EditorSections.Section.RELATIONSHIPS
                )
            }
        ) {
            Text(
                stringResource(R.string.c18_relations),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (relations.isEmpty()) {
                Text(
                    stringResource(R.string.c18_no_relations),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 6.dp)
                )
            }
            relations.forEach { relation ->
                val target = allContacts.firstOrNull {
                    it.lookupKey == relation.lookupKey
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            target?.name ?: relation.nameSnapshot,
                            style = MaterialTheme.typography.bodyLarge
                        )
                        Text(
                            relationKindLabel(relation.kind, relation.label),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = {
                        relations = relations.filter {
                            it.lookupKey != relation.lookupKey
                        }
                    }) {
                        Icon(
                            lephonoActionIcon("delete"),
                            contentDescription = stringResource(R.string.remove)
                        )
                    }
                }
            }
            TextButton(onClick = { addingRelation = true }) {
                Icon(lephonoActionIcon("add"), contentDescription = null)
                Spacer(Modifier.size(6.dp))
                Text(stringResource(R.string.c18_add_relation))
            }
        }

        EditorSection(
            section = EditorSections.Section.TAGS_GROUPS,
            summary = EditorSections.summary(listOf(tagsCountSummary, groupsCountSummary)),
            expanded = EditorSections.isExpanded(expandedSections, EditorSections.Section.TAGS_GROUPS),
            onToggle = {
                expandedSections = EditorSections.toggled(
                    expandedSections, EditorSections.Section.TAGS_GROUPS
                )
            }
        ) {
            TagSelector(
                tags = allTags,
                selectedIds = selectedTagIds,
                onToggle = { id ->
                    selectedTagIds = if (id in selectedTagIds) {
                        selectedTagIds - id
                    } else {
                        selectedTagIds + id
                    }
                    if (id !in selectedTagIds) {
                        fieldAttachments =
                            fieldAttachments.filter { it.tagId != id }
                    }
                },
                onAddNewTag = { name, category, global ->
                    val existing = allTags.firstOrNull {
                        !it.local == global &&
                            com.lephono.bisto.core.TagDefs.sameDefinition(
                                it.category, it.name, category, name
                            )
                    }
                    if (existing != null) {
                        selectedTagIds = selectedTagIds + existing.id
                    } else {
                        val stagedId = com.lephono.bisto.core.TagDefs
                            .encodeStaged(name, category, global)
                        val staged = ContactTags.Tag(
                            stagedId, name,
                            ContactTags.PALETTE[Math.floorMod(
                                com.lephono.bisto.core.TagDefs
                                    .key(category, name).hashCode(),
                                ContactTags.PALETTE.size
                            )],
                            com.lephono.bisto.core.TagDefs
                                .normalizeCategory(category),
                            local = !global
                        )
                        allTags = allTags + staged
                        selectedTagIds = selectedTagIds + staged.id
                    }
                },
                contactLevelOnly = true
            )
            Spacer(Modifier.size(12.dp))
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
                    Icon(lephonoActionIcon("add"), contentDescription = null)
                }
            }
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
                    stagedNewGroups.forEach { title ->
                        FilterChip(
                            selected = true,
                            onClick = {
                                stagedNewGroups = stagedNewGroups - title
                            },
                            label = { Text(title) }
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
                            label = {
                                Text(g.title + " · " + groupSourceLabel(g))
                            }
                        )
                    }
                }
        }

        EditorSection(
            section = EditorSections.Section.OTHER,
            summary = EditorSections.summary(listOf(note.lineSequence().firstOrNull() ?: "", remindersCountSummary)),
            expanded = EditorSections.isExpanded(expandedSections, EditorSections.Section.OTHER),
            onToggle = {
                expandedSections = EditorSections.toggled(
                    expandedSections, EditorSections.Section.OTHER
                )
            }
        ) {
            // Links: as many rows as edit allows, Add appends a blank row.
            Text(
                stringResource(R.string.links),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp)
            )
            val linkFocus = remember(websites.size) {
                List(websites.size) { FocusRequester() }
            }
            LaunchedEffect(focusLinkIndex, websites.size) {
                if (focusLinkIndex in linkFocus.indices) {
                    try {
                        linkFocus[focusLinkIndex].requestFocus()
                    } catch (t: Throwable) {
                    }
                    focusLinkIndex = -1
                }
            }
            websites.forEachIndexed { index, site ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = site,
                        onValueChange = { v ->
                            websites = websites.toMutableList()
                                .also { it[index] = v }
                        },
                        label = { Text(stringResource(R.string.links)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Uri
                        ),
                        modifier = Modifier.weight(1f)
                            .padding(vertical = 4.dp)
                            .focusRequester(linkFocus[index])
                    )
                    if (websites.size > 1) {
                        IconButton(onClick = {
                            websites = websites.toMutableList()
                                .also { it.removeAt(index) }
                        }) {
                            Icon(
                                lephonoActionIcon("close"),
                                contentDescription =
                                    stringResource(R.string.delete)
                            )
                        }
                    }
                }
            }
            TextButton(onClick = {
                websites = websites + ""
                focusLinkIndex = websites.lastIndex
            }) {
                Icon(lephonoActionIcon("add"), contentDescription = null)
                Spacer(Modifier.size(6.dp))
                Text(stringResource(R.string.add_link))
            }
            Spacer(Modifier.size(12.dp))
            OutlinedTextField(
                value = note,
                onValueChange = { note = it },
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                label = { Text(stringResource(R.string.notes)) },
                minLines = 2
            )
            Spacer(Modifier.size(12.dp))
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
                            label = { Text(com.lephono.bisto.platform.Lines.labelFor(context, line.subId, line.label)) }
                        )
                    }
                }
            }
            Spacer(Modifier.size(12.dp))
            Text(
                stringResource(R.string.c18_custom_fields),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            val fieldFocus = remember(customFields.size) {
                List(customFields.size) { FocusRequester() }
            }
            LaunchedEffect(focusFieldIndex, customFields.size) {
                if (focusFieldIndex in fieldFocus.indices) {
                    try {
                        fieldFocus[focusFieldIndex].requestFocus()
                    } catch (t: Throwable) {
                    }
                    focusFieldIndex = -1
                }
            }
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
                            .focusRequester(fieldFocus[index])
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
                                lephonoActionIcon("close"),
                                contentDescription = stringResource(R.string.delete)
                            )
                        }
                    }
                }
            }
            TextButton(onClick = {
                customFields = customFields + ContactMeta.CustomField("", "")
                focusFieldIndex = customFields.lastIndex
            }) {
                Icon(lephonoActionIcon("add"), contentDescription = null)
                Spacer(Modifier.size(6.dp))
                Text(stringResource(R.string.c18_add_field))
            }
            CustomDatesEditor(
                dates = customDates,
                onChange = { customDates = it }
            )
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
            Spacer(Modifier.size(12.dp))
            Text(
                stringResource(R.string.c18_reminders),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (customReminders.isEmpty() && !birthdayReminder) {
                Text(
                    stringResource(R.string.c18_no_reminders),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            customReminders.sortedBy { it.triggerAt }.forEach { reminder ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            reminder.title,
                            style = MaterialTheme.typography.bodyLarge
                        )
                        Text(
                            Format.dayLabel(reminder.triggerAt) + " · " +
                                Format.time(reminder.triggerAt),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            TextButton(onClick = { editingReminder = reminder }) {
                                Text(stringResource(R.string.l19_edit_reminder))
                            }
                            TextButton(onClick = {
                                customReminders = customReminders.map {
                                    if (it.id == reminder.id) {
                                        it.copy(
                                            triggerAt = maxOf(
                                                it.triggerAt,
                                                System.currentTimeMillis()
                                            ) + 10 * 60_000L
                                        )
                                    } else {
                                        it
                                    }
                                }
                            }) {
                                Text(stringResource(R.string.reminder_snooze))
                            }
                        }
                    }
                    IconButton(onClick = {
                        customReminders = customReminders.filter {
                            it.id != reminder.id
                        }
                    }) {
                        Icon(
                            lephonoActionIcon("delete"),
                            contentDescription = stringResource(R.string.delete)
                        )
                    }
                }
            }
            TextButton(onClick = { addingReminder = true }) {
                Icon(lephonoActionIcon("add"), contentDescription = null)
                Spacer(Modifier.size(6.dp))
                Text(stringResource(R.string.c18_add_reminder))
            }
            Spacer(Modifier.size(12.dp))
            Text(
                stringResource(R.string.call_background),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.size(6.dp))
            Text(
                stringResource(
                    if (callBgPath == null) {
                        R.string.call_background_contact_general
                    } else {
                        R.string.call_background_contact_own
                    },
                    displayName
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            callBgPreview?.let { preview ->
                Spacer(Modifier.size(10.dp))
                Image(
                    bitmap = preview.asImageBitmap(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .size(120.dp)
                        .clip(RoundedCornerShape(14.dp))
                )
            }
            Spacer(Modifier.size(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = { callBgLauncher.launch(arrayOf("image/*")) }) {
                    Text(
                        stringResource(
                            if (callBgPath == null) {
                                R.string.call_background_set
                            } else {
                                R.string.call_background_change
                            }
                        )
                    )
                }
                if (callBgPath != null) {
                    TextButton(onClick = { callBgPath = null }) {
                        Text(stringResource(R.string.remove))
                    }
                }
            }
            Spacer(Modifier.size(12.dp))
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

    if (addingRelation) {
        RelationPickerDialog(
            allContacts = allContacts,
            excludeContactId = null,
            existing = relations,
            isBlockedNumber = { number ->
                com.lephono.bisto.data.BlocklistRepo.matches(
                    number, blockedNow
                )
            },
            onDismiss = { addingRelation = false },
            onAdd = { relations = relations + it }
        )
    }

    if (addingReminder) {
        ReminderPickerDialog(
            title = stringResource(R.string.c18_add_reminder),
            initialTitle = "",
            subtitle = displayName,
            onDismiss = { addingReminder = false },
            onConfirm = { title, trigger ->
                // Staged only; scheduled when Save is pressed.
                customReminders = customReminders + ContactMeta.Reminder(
                    id = System.currentTimeMillis(),
                    title = title.ifBlank { displayName },
                    triggerAt = trigger,
                    kind = ContactMeta.Reminder.KIND_CUSTOM
                )
                addingReminder = false
            }
        )
    }

    editingReminder?.let { existing ->
        ReminderPickerDialog(
            title = stringResource(R.string.l19_edit_reminder),
            initialTitle = existing.title,
            subtitle = displayName,
            initialTriggerAt = existing.triggerAt,
            onDismiss = { editingReminder = null },
            onConfirm = { title, trigger ->
                customReminders = customReminders.map {
                    if (it.id == existing.id) {
                        it.copy(
                            title = title.ifBlank { existing.title },
                            triggerAt = trigger
                        )
                    } else {
                        it
                    }
                }
                editingReminder = null
            }
        )
    }

    if (newGroup) {
        AlertDialog(
            onDismissRequest = { newGroup = false },
            title = { Text(stringResource(R.string.groups)) },
            text = {
                OutlinedTextField(
                    value = groupName,
                    onValueChange = { groupName = it },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp)
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val title = groupName.trim()
                    if (title.isNotBlank()) {
                        val existing = myGroups.firstOrNull {
                            it.title.equals(title, ignoreCase = true)
                        }
                        if (existing != null) {
                            myGroupIds = myGroupIds + existing.id
                        } else if (title !in stagedNewGroups) {
                            stagedNewGroups = stagedNewGroups + title
                        }
                    }
                    groupName = ""
                    newGroup = false
                }) { Text(stringResource(R.string.save)) }
            },
            dismissButton = {
                TextButton(onClick = { newGroup = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    DiscardChangesDialog(
        show = confirmingDiscard,
        onDiscard = {
            confirmingDiscard = false
            onDone()
        },
        onKeepEditing = { confirmingDiscard = false }
    )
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

private fun initialsOf(name: String): String {
    val parts = name.trim().split(" ").filter { it.isNotEmpty() }
    return when {
        parts.isEmpty() -> "+"
        parts.size == 1 -> parts[0].take(1)
        else -> parts[0].take(1) + parts[1].take(1)
    }
}
