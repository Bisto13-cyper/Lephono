package com.lephono.bisto.ui.screens

import android.provider.ContactsContract
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.lephono.bisto.AppModel
import com.lephono.bisto.core.EditorSections
import com.lephono.bisto.R
import com.lephono.bisto.core.Contact
import com.lephono.bisto.core.ContactCopyValues
import com.lephono.bisto.core.ContactProfile
import com.lephono.bisto.core.ContactStyle
import com.lephono.bisto.core.Links
import com.lephono.bisto.core.Phones
import com.lephono.bisto.data.CallScreenPrefs
import com.lephono.bisto.data.ContactExtras
import com.lephono.bisto.data.ContactMeta
import com.lephono.bisto.data.ContactPhotoOverrides
import com.lephono.bisto.data.ContactReminders
import com.lephono.bisto.data.ContactTags
import com.lephono.bisto.data.ContactsWriter
import com.lephono.bisto.data.GroupPrefs
import com.lephono.bisto.data.PhotoLoader
import com.lephono.bisto.platform.Share
import com.lephono.bisto.ui.BirthdayField
import com.lephono.bisto.ui.CustomDatesEditor
import com.lephono.bisto.ui.BlockedLabel
import com.lephono.bisto.ui.FieldTagChips
import com.lephono.bisto.ui.FieldTagSelector
import com.lephono.bisto.ui.birthdayLabel
import com.lephono.bisto.ui.retargetFieldAttachments
import com.lephono.bisto.ui.stagedTag
import com.lephono.bisto.ui.toggleFieldAttachment
import com.lephono.bisto.ui.ContactColours
import com.lephono.bisto.ui.ContactQrDialog
import com.lephono.bisto.ui.DiscardChangesDialog
import com.lephono.bisto.ui.EMAIL_TYPE_OPTIONS
import com.lephono.bisto.ui.Format
import com.lephono.bisto.ui.LinkifiedText
import com.lephono.bisto.ui.ReminderPickerDialog
import com.lephono.bisto.ui.groupSourceLabel
import com.lephono.bisto.ui.openLink
import com.lephono.bisto.ui.PHONE_TYPE_OPTIONS
import com.lephono.bisto.ui.PhotoAvatar
import com.lephono.bisto.ui.EditorSection
import com.lephono.bisto.ui.SectionCard
import com.lephono.bisto.ui.TagChips
import com.lephono.bisto.ui.RelationPickerDialog
import com.lephono.bisto.ui.TagSelector
import com.lephono.bisto.ui.relationKindLabel
import com.lephono.bisto.ui.localizeDigits
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.lephono.bisto.ui.lephonoActionIcon

/**
 * Detail entry point. Related contacts navigate by pushing onto a small stack
 * here, so Back returns to the previous contact instead of the list.
 */
@Composable
fun ContactDetailScreen(
    model: AppModel,
    contact: Contact,
    onBack: () -> Unit,
    onCall: (String) -> Unit,
    onOpenThread: (Long, String, String, Long) -> Unit = { _, _, _, _ -> },
    onOpenNote: (String) -> Unit = {}
) {
    var stack by remember(contact.id) { mutableStateOf(listOf(contact.id)) }
    val all = model.contacts.collectAsState().value
    val shown = all.firstOrNull { it.id == stack.last() } ?: contact
    // Item 2: system Back pops the related-contact stack first.
    BackHandler(enabled = stack.size > 1) { stack = stack.dropLast(1) }
    ContactDetailContent(
        model = model,
        contact = shown,
        onBack = {
            if (stack.size > 1) stack = stack.dropLast(1) else onBack()
        },
        onCall = onCall,
        onOpenThread = onOpenThread,
        onOpenNote = onOpenNote,
        onOpenRelated = { id -> stack = stack + id }
    )
}

private data class PhoneDraft(
    val id: Long, val number: String, val type: Int, val label: String
)

private data class EmailDraft(
    val id: Long, val address: String, val type: Int, val label: String
)

private data class FieldDraft(val id: Long, val label: String, val value: String)

private data class LinkDraft(val id: Long, val url: String)

/**
 * Everything the staged editor can change, in comparable form. Dirty is
 * simply "current snapshot != baseline snapshot"; the baseline only moves
 * when a save succeeds (or when a still-untouched segment finishes loading).
 */
private data class EditorSnapshot(
    val name: String,
    val phones: List<Triple<String, Int, String>>,
    val emails: List<Triple<String, Int, String>>,
    val customFields: List<Pair<String, String>>,
    // Item 17: anniversaries / custom date fields.
    val customDates: List<com.lephono.bisto.core.CustomDateField>,
    val relations: List<ContactMeta.Relation>,
    val customReminders: List<ContactMeta.Reminder>,
    val hidden: Boolean,
    val ringtoneUri: String?,
    val ringtoneTitle: String?,
    val tagIds: Set<String>,
    val fieldAttachments: List<ContactTags.FieldTag>,
    val myGroupIds: Set<Long>,
    val stagedNewGroups: List<String>,
    val systemGroupIds: Set<Long>,
    val colour: Int,
    val ringMode: Int,
    val lineSubId: Int,
    val note: String,
    val birthday: String,
    val birthdayReminder: Boolean,
    val websites: List<String>,
    val photoHash: Int,
    val photoRemoved: Boolean,
    val callBgPath: String?,
    // Item 2.1 Job/Address (map link included; pin is an immediate
    // action like Block, not staged).
    val jobTitle: String,
    val company: String,
    val department: String,
    val street: String,
    val city: String,
    val country: String,
    val postalCode: String,
    val mapLink: String
)

/**
 * Contact detail + staged editor (1.9).
 *
 * Nothing here is written as the owner types: name, numbers, emails, links,
 * custom fields, birthday + reminder, photo, tags, groups, relations,
 * reminders, ringtone, hidden, colour/ring/line/note and the call background
 * all live in local state until Save is pressed. Add buttons append a new
 * inline editable row (never a popup) with its label chips underneath.
 * Leaving with unsaved changes asks first; a successful save confirms with
 * a Saved toast. A photo the contact's account refuses is kept as a
 * Lephono-local override, so the save still succeeds.
 */
@Composable
private fun ContactDetailContent(
    model: AppModel,
    contact: Contact,
    onBack: () -> Unit,
    onCall: (String) -> Unit,
    onOpenThread: (Long, String, String, Long) -> Unit,
    onOpenNote: (String) -> Unit,
    onOpenRelated: (Long) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val lookupKey = contact.lookupKey

    // ---- Saved state (what is on disk / in the provider right now) ----
    var metaSaved by remember(lookupKey) {
        mutableStateOf(ContactMeta.load(context, lookupKey))
    }
    var extras by remember(contact.id) {
        mutableStateOf(ContactExtras.Extras(null, emptyList()))
    }
    // Item 3: Timeline is opened from inside this profile only.
    var showTimeline by remember(lookupKey) { mutableStateOf(false) }
    // Item 5: collapsible editor sections, all collapsed on entry.
    var expandedSections by remember(lookupKey) {
        mutableStateOf(
            com.lephono.bisto.core.EditorSections.initialExpanded()
        )
    }
    var savedReminders by remember(lookupKey) { mutableStateOf(metaSaved.reminders) }
    var localBirthday by remember(lookupKey) {
        mutableStateOf(metaSaved.localBirthday)
    }

    // ---- Staged editor state ----
    var name by remember(lookupKey) { mutableStateOf(contact.name) }
    var phoneRows by remember(lookupKey) {
        mutableStateOf(contact.numbers.mapIndexed { i, row ->
            PhoneDraft(i.toLong(), row.number, row.type, row.label)
        })
    }
    var emailRows by remember(lookupKey) {
        mutableStateOf(contact.emails.mapIndexed { i, row ->
            EmailDraft(i.toLong(), row.address, row.type, row.label)
        })
    }
    var customFields by remember(lookupKey) {
        mutableStateOf(metaSaved.customFields.mapIndexed { i, field ->
            FieldDraft(i.toLong(), field.label, field.value)
        })
    }
    var relations by remember(lookupKey) { mutableStateOf(metaSaved.relations) }
    var customDates by remember(lookupKey) {
        mutableStateOf(metaSaved.customDates)
    }
    var customReminders by remember(lookupKey) {
        mutableStateOf(
            metaSaved.reminders.filter {
                it.kind == ContactMeta.Reminder.KIND_CUSTOM
            }
        )
    }
    var birthdayReminder by remember(lookupKey) {
        mutableStateOf(
            metaSaved.reminders.any {
                it.kind == ContactMeta.Reminder.KIND_BIRTHDAY
            }
        )
    }
    var birthday by remember(lookupKey) {
        mutableStateOf(metaSaved.localBirthday ?: "")
    }
    var birthdayTouched by remember(lookupKey) { mutableStateOf(false) }
    var linkRows by remember(lookupKey) { mutableStateOf<List<LinkDraft>>(emptyList()) }
    var websitesTouched by remember(lookupKey) { mutableStateOf(false) }
    // Item 2.1 Job/Address staged state; provider parts sync in from
    // extras on load (below) until touched, map link is local meta.
    var jobTitle by remember(lookupKey) { mutableStateOf("") }
    var company by remember(lookupKey) { mutableStateOf("") }
    var department by remember(lookupKey) { mutableStateOf("") }
    var street by remember(lookupKey) { mutableStateOf("") }
    var city by remember(lookupKey) { mutableStateOf("") }
    var country by remember(lookupKey) { mutableStateOf("") }
    var postalCode by remember(lookupKey) { mutableStateOf("") }
    var mapLink by remember(lookupKey) { mutableStateOf(metaSaved.mapLink) }
    var profileTouched by remember(lookupKey) { mutableStateOf(false) }
    var hidden by remember(lookupKey) { mutableStateOf(metaSaved.hidden) }
    var ringtoneUri by remember(lookupKey) {
        mutableStateOf(metaSaved.ringtoneUri ?: contact.customRingtone)
    }
    var ringtoneTitle by remember(lookupKey) {
        mutableStateOf(metaSaved.ringtoneTitle)
    }
    var allTags by remember(lookupKey) {
        mutableStateOf(ContactTags.allForContact(context, lookupKey))
    }
    var selectedTagIds by remember(lookupKey) {
        mutableStateOf(ContactTags.idsFor(context, lookupKey))
    }
    // 1.9.14: tags attached to individual numbers/addresses. Legacy
    // contact-level phone/email tags migrate onto the first field here.
    var fieldAttachments by remember(lookupKey) {
        mutableStateOf(
            ContactTags.migrateLegacyFieldTags(
                context, lookupKey,
                contact.numbers.map { it.number },
                contact.emails.map { it.address }
            )
        )
    }
    // View Mode is the default; the pencil opens the existing Edit Mode.
    var editMode by remember(lookupKey) { mutableStateOf(false) }
    var myGroupIds by remember(lookupKey) { mutableStateOf<Set<Long>>(emptySet()) }
    var stagedNewGroups by remember(lookupKey) {
        mutableStateOf<List<String>>(emptyList())
    }
    var groupsTouched by remember(lookupKey) { mutableStateOf(false) }
    var systemGroupIds by remember(lookupKey) {
        mutableStateOf(contact.groupIds.toSet())
    }
    val initialStyle = model.styleFor(lookupKey)
    var colour by remember(lookupKey) { mutableStateOf(initialStyle.colour) }
    var ringMode by remember(lookupKey) { mutableStateOf(initialStyle.ringMode) }
    var lineSubId by remember(lookupKey) { mutableStateOf(initialStyle.lineSubId) }
    var note by remember(lookupKey) { mutableStateOf(initialStyle.note) }
    var styleTouched by remember(lookupKey) { mutableStateOf(false) }
    var photoJpeg by remember(lookupKey) { mutableStateOf<ByteArray?>(null) }
    var photoPreviewUri by remember(lookupKey) { mutableStateOf<String?>(null) }
    var photoRemoved by remember(lookupKey) { mutableStateOf(false) }
    var callBgPath by remember(lookupKey) {
        mutableStateOf(CallScreenPrefs.contactBackgroundPath(context, lookupKey))
    }

    var saving by remember { mutableStateOf(false) }
    var savedFlash by remember { mutableStateOf(false) }
    var saveError by remember { mutableStateOf<String?>(null) }
    var confirmingDiscard by remember { mutableStateOf(false) }
    var pendingExit by remember { mutableStateOf<(() -> Unit)?>(null) }
    var showQr by remember { mutableStateOf(false) }
    var newGroup by remember { mutableStateOf(false) }
    var groupName by remember { mutableStateOf("") }
    var addingRelation by remember { mutableStateOf(false) }
    var addingReminder by remember { mutableStateOf(false) }
    var editingReminder by remember {
        mutableStateOf<ContactMeta.Reminder?>(null)
    }
    var focusPhoneIndex by remember { mutableStateOf(-1) }
    var focusEmailIndex by remember { mutableStateOf(-1) }
    var focusFieldIndex by remember { mutableStateOf(-1) }
    var focusLinkIndex by remember { mutableStateOf(-1) }
    var nextRowId by remember { mutableLongStateOf(10_000L) }
    fun rowId(): Long = nextRowId++

    val lines = model.lines.collectAsState().value
    // 1.9: groups hidden in Settings are not offered here either.
    val myGroups = GroupPrefs.visible(
        context, model.myGroups.collectAsState().value
    )
    val systemGroups = GroupPrefs.visible(
        context, model.systemGroups.collectAsState().value
    )
    val membership = model.myMembership.collectAsState().value
    val styles = model.styles.collectAsState().value
    val arabicDigits = model.settings.collectAsState().value.arabicDigits
    val blockedNow = model.blocked.collectAsState().value
    val allContacts = model.contacts.collectAsState().value

    fun snapshot(): EditorSnapshot = EditorSnapshot(
        name = name,
        phones = phoneRows.map { Triple(it.number, it.type, it.label) },
        emails = emailRows.map { Triple(it.address, it.type, it.label) },
        customFields = customFields.map { it.label to it.value },
        customDates = customDates,
        relations = relations,
        customReminders = customReminders,
        hidden = hidden,
        ringtoneUri = ringtoneUri,
        ringtoneTitle = ringtoneTitle,
        tagIds = selectedTagIds,
        fieldAttachments = fieldAttachments,
        myGroupIds = myGroupIds,
        stagedNewGroups = stagedNewGroups,
        systemGroupIds = systemGroupIds,
        colour = colour,
        ringMode = ringMode,
        lineSubId = lineSubId,
        note = note,
        birthday = birthday,
        birthdayReminder = birthdayReminder,
        websites = linkRows.map { it.url },
        photoHash = photoJpeg?.contentHashCode() ?: 0,
        photoRemoved = photoRemoved,
        callBgPath = callBgPath,
        jobTitle = jobTitle,
        company = company,
        department = department,
        street = street,
        city = city,
        country = country,
        postalCode = postalCode,
        mapLink = mapLink
    )

    var baseline by remember(lookupKey) { mutableStateOf(snapshot()) }
    val current = snapshot()
    val dirty = current != baseline
    val canSave = dirty && !saving && (
        name.isNotBlank() ||
            phoneRows.any { it.number.isNotBlank() } ||
            emailRows.any { it.address.isNotBlank() }
        )

    fun requestExit(action: () -> Unit) {
        if (dirty && !saving) {
            pendingExit = action
            confirmingDiscard = true
        } else {
            action()
        }
    }
    BackHandler(enabled = dirty && !saving) { requestExit(onBack) }

    // Segments that load asynchronously sync into the staged state (and the
    // baseline) only while the owner has not touched them.
    LaunchedEffect(contact.id) {
        val loaded = withContext(Dispatchers.IO) {
            ContactExtras.load(context, contact.id)
        }
        extras = loaded
        if (!birthdayTouched && localBirthday == null) {
            birthday = loaded.birthday ?: ""
            baseline = baseline.copy(birthday = birthday)
        }
        if (!websitesTouched) {
            linkRows = loaded.websites.mapIndexed { i, url ->
                LinkDraft(i.toLong(), url)
            }
            baseline = baseline.copy(websites = linkRows.map { it.url })
        }
        if (!profileTouched) {
            jobTitle = loaded.jobTitle
            company = loaded.company
            department = loaded.department
            // A legacy formatted-only address opens in the Street
            // field so it stays visible/editable; saving then writes
            // it structured + formatted, losing nothing.
            street = loaded.street.ifBlank {
                if (loaded.city.isBlank() && loaded.country.isBlank() &&
                    loaded.postalCode.isBlank()
                ) {
                    loaded.address
                } else {
                    ""
                }
            }
            city = loaded.city
            country = loaded.country
            postalCode = loaded.postalCode
            baseline = baseline.copy(
                jobTitle = jobTitle, company = company,
                department = department, street = street, city = city,
                country = country, postalCode = postalCode,
                mapLink = mapLink
            )
        }
    }
    LaunchedEffect(membership) {
        if (!groupsTouched) {
            myGroupIds = membership
                .filterValues { lookupKey in it }.keys.toSet()
            baseline = baseline.copy(myGroupIds = myGroupIds)
        }
    }
    LaunchedEffect(styles) {
        if (!styleTouched) {
            val style = styles[lookupKey]
            if (style != null) {
                colour = style.colour
                ringMode = style.ringMode
                lineSubId = style.lineSubId
                note = style.note
                baseline = baseline.copy(
                    colour = colour, ringMode = ringMode,
                    lineSubId = lineSubId, note = note
                )
            }
        }
    }

    // Photo pick: OpenDocument for a persistable grant; decoded at once and
    // staged as JPEG bytes. Nothing is written until Save.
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
                    photoPreviewUri = uri.toString()
                    photoRemoved = false
                } else {
                    android.widget.Toast.makeText(
                        context, R.string.c19_photo_pick_failed,
                        android.widget.Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    var callBgPreview by remember(lookupKey) {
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
                // Copy into private storage now (the grant may not survive),
                // but only point the contact at it on Save.
                val path = withContext(Dispatchers.IO) {
                    CallScreenPrefs.copyImageToPrivate(context, uri, "contact")
                }
                if (path != null) callBgPath = path
            }
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/x-vcard")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val text = com.lephono.bisto.data.VCard.build(
                    contact, birthday.ifBlank { null },
                    linkRows.map { it.url }.filter { it.isNotBlank() },
                    customFields
                        .filter { it.label.isNotBlank() && it.value.isNotBlank() }
                        .map { ContactMeta.CustomField(it.label, it.value) },
                    note
                )
                try {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(text.toByteArray())
                    }
                } catch (t: Throwable) {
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

    // ---- The one and only write path ----
    fun save() {
        if (!canSave) return
        saving = true
        savedFlash = false
        saveError = null
        val staged = current
        val base = baseline
        scope.launch {
            var partial = false
            var photoLocal = false
            var newLocalBirthday = localBirthday
            val finalMyGroupIds = myGroupIds.toMutableSet()
            var resolvedTagIds = selectedTagIds

            withContext(Dispatchers.IO) {
                if (staged.name.trim() != base.name.trim() &&
                    staged.name.isNotBlank()
                ) {
                    if (!ContactsWriter.rename(context, lookupKey, staged.name)) {
                        partial = true
                    }
                }
                if (staged.phones != base.phones) {
                    val ok = ContactsWriter.syncPhones(
                        context, lookupKey,
                        phoneRows.map {
                            ContactsWriter.PhoneEntry(it.number, it.type, it.label)
                        }
                    )
                    if (!ok) partial = true
                }
                if (staged.emails != base.emails) {
                    val ok = ContactsWriter.syncEmails(
                        context, lookupKey,
                        emailRows.map {
                            ContactsWriter.EmailEntry(it.address, it.type, it.label)
                        }
                    )
                    if (!ok) partial = true
                }
                if (staged.websites != base.websites) {
                    if (!ContactsWriter.syncWebsites(
                            context, lookupKey, staged.websites
                        )
                    ) {
                        partial = true
                    }
                }
                if (staged.jobTitle != base.jobTitle ||
                    staged.company != base.company ||
                    staged.department != base.department ||
                    staged.street != base.street ||
                    staged.city != base.city ||
                    staged.country != base.country ||
                    staged.postalCode != base.postalCode
                ) {
                    if (!ContactExtras.setJobAndAddress(
                            context, lookupKey,
                            ContactProfile.JobInfo(
                                staged.jobTitle, staged.company,
                                staged.department
                            ),
                            ContactProfile.AddressInfo(
                                street = staged.street, city = staged.city,
                                country = staged.country,
                                postalCode = staged.postalCode,
                                mapLink = staged.mapLink
                            )
                        )
                    ) {
                        partial = true
                    }
                }
                if (staged.birthday != base.birthday || newLocalBirthday != null) {
                    newLocalBirthday = if (
                        ContactExtras.setBirthday(context, lookupKey, staged.birthday)
                    ) {
                        null
                    } else {
                        // Account refused: keep it Lephono-local so it sticks.
                        staged.birthday
                    }
                }
                val jpeg = photoJpeg
                if (jpeg != null) {
                    if (ContactExtras.setPhoto(context, lookupKey, jpeg)) {
                        ContactPhotoOverrides.clear(context, lookupKey)
                    } else if (
                        ContactPhotoOverrides.store(context, lookupKey, jpeg) != null
                    ) {
                        photoLocal = true
                    } else {
                        partial = true
                    }
                    PhotoLoader.invalidate(contact.photoUri)
                } else if (staged.photoRemoved && !base.photoRemoved) {
                    if (ContactExtras.clearPhoto(context, lookupKey)) {
                        ContactPhotoOverrides.clear(context, lookupKey)
                    } else {
                        ContactPhotoOverrides.hide(context, lookupKey)
                        photoLocal = true
                    }
                    PhotoLoader.invalidate(contact.photoUri)
                }
                val tagIdMap = ContactTags.resolveStagedMapped(
                    context, lookupKey,
                    selectedTagIds + fieldAttachments.map { it.tagId }
                )
                val resolvedAttachments = fieldAttachments.mapNotNull { a ->
                    tagIdMap[a.tagId]?.let { resolved ->
                        ContactTags.FieldTag(resolved, a.kind, a.value)
                    }
                }
                resolvedTagIds = tagIdMap.values.toSet() +
                    resolvedAttachments.map { it.tagId }
                ContactTags.setFor(context, lookupKey, resolvedTagIds)
                ContactTags.setFieldTags(
                    context, lookupKey, resolvedAttachments
                )
                // Legacy rule: a phone/email tag with no field chosen
                // lands on the first number/address instead of vanishing.
                ContactTags.migrateLegacyFieldTags(
                    context, lookupKey,
                    phoneRows.map { it.number },
                    emailRows.map { it.address }
                )
                if (staged.systemGroupIds != base.systemGroupIds) {
                    if (!ContactsWriter.setSystemGroups(
                            context, lookupKey, staged.systemGroupIds
                        )
                    ) {
                        partial = true
                    }
                }
                if (staged.ringtoneUri != base.ringtoneUri) {
                    ContactsWriter.setCustomRingtone(
                        context, contact.id, staged.ringtoneUri
                    )
                }
                if (staged.callBgPath != base.callBgPath) {
                    if (staged.callBgPath == null) {
                        CallScreenPrefs.removeContactBackground(context, lookupKey)
                    } else {
                        CallScreenPrefs.setContactBackgroundPath(
                            context, lookupKey, staged.callBgPath
                        )
                    }
                }
            }

            // Groups invented while editing are created only now.
            for (title in staged.stagedNewGroups) {
                val id = model.addGroupNow(title)
                if (id > 0) finalMyGroupIds.add(id)
            }
            for (groupId in finalMyGroupIds - base.myGroupIds) {
                model.setMemberNow(groupId, lookupKey, true)
            }
            for (groupId in base.myGroupIds - finalMyGroupIds) {
                model.setMemberNow(groupId, lookupKey, false)
            }
            model.saveStyleNow(
                ContactStyle(lookupKey, colour, ringMode, lineSubId, note)
            )

            val reminders = ArrayList<ContactMeta.Reminder>()
            reminders.addAll(customReminders)
            if (birthdayReminder && birthday.isNotBlank()) {
                ContactMeta.nextBirthdayMillis(birthday.trim())?.let { next ->
                    val existingId = savedReminders.firstOrNull {
                        it.kind == ContactMeta.Reminder.KIND_BIRTHDAY
                    }?.id ?: System.currentTimeMillis()
                    reminders.add(
                        ContactMeta.Reminder(
                            id = existingId,
                            title = context.getString(
                                R.string.c18_birthday_today, name
                            ),
                            triggerAt = next,
                            kind = ContactMeta.Reminder.KIND_BIRTHDAY,
                            birthday = birthday.trim()
                        )
                    )
                }
            }
            // Item 3: record what this save changed (going forward
            // only; earlier edits were never recorded). Comparable
            // old/new display values per field, diffed purely.
            fun joined(values: List<String>): String =
                values.map { it.trim() }.filter { it.isNotEmpty() }
                    .joinToString(", ")
            val editRecords = com.lephono.bisto.core.ContactTimeline
                .diffFields(
                    before = listOf(
                        "name" to base.name,
                        "phones" to joined(base.phones.map { it.first }),
                        "emails" to joined(base.emails.map { it.first }),
                        "birthday" to base.birthday,
                        "websites" to joined(base.websites),
                        "job" to joined(
                            listOf(base.jobTitle, base.company, base.department)
                        ),
                        "address" to joined(
                            listOf(
                                base.street, base.city, base.country,
                                base.postalCode, base.mapLink
                            )
                        ),
                        "note" to base.note,
                        "photo" to if (base.photoRemoved) "" else "photo",
                        "groups" to (base.myGroupIds.size +
                            base.systemGroupIds.size +
                            base.stagedNewGroups.size).toString(),
                        "tags" to base.tagIds.size.toString(),
                        "relations" to joined(
                            base.relations.map { it.nameSnapshot }
                        ),
                        "customFields" to joined(
                            base.customFields.map { "${it.first}: ${it.second}" }
                        ),
                        "customDates" to joined(
                            base.customDates.map {
                                "${it.label}: ${it.date}"
                            }
                        ),
                        "hidden" to base.hidden.toString(),
                        "ringtone" to (base.ringtoneTitle ?: ""),
                        "colour" to base.colour.toString(),
                        "ringMode" to base.ringMode.toString(),
                        "line" to base.lineSubId.toString(),
                        "callBackground" to (base.callBgPath ?: "")
                    ),
                    after = listOf(
                        "name" to staged.name,
                        "phones" to joined(staged.phones.map { it.first }),
                        "emails" to joined(staged.emails.map { it.first }),
                        "birthday" to staged.birthday,
                        "websites" to joined(staged.websites),
                        "job" to joined(
                            listOf(
                                staged.jobTitle, staged.company,
                                staged.department
                            )
                        ),
                        "address" to joined(
                            listOf(
                                staged.street, staged.city, staged.country,
                                staged.postalCode, staged.mapLink
                            )
                        ),
                        "note" to staged.note,
                        "photo" to when {
                            staged.photoRemoved -> ""
                            photoJpeg != null -> "photo (new)"
                            else -> if (base.photoRemoved) "" else "photo"
                        },
                        "groups" to (finalMyGroupIds.size +
                            staged.systemGroupIds.size).toString(),
                        "tags" to resolvedTagIds.size.toString(),
                        "relations" to joined(
                            staged.relations.map { it.nameSnapshot }
                        ),
                        "customFields" to joined(
                            staged.customFields.map {
                                "${it.first}: ${it.second}"
                            }
                        ),
                        "customDates" to joined(
                            staged.customDates.map {
                                "${it.label}: ${it.date}"
                            }
                        ),
                        "hidden" to staged.hidden.toString(),
                        "ringtone" to (staged.ringtoneTitle ?: ""),
                        "colour" to staged.colour.toString(),
                        "ringMode" to staged.ringMode.toString(),
                        "line" to staged.lineSubId.toString(),
                        "callBackground" to (staged.callBgPath ?: "")
                    ),
                    atMillis = System.currentTimeMillis()
                )
            val newMeta = ContactMeta.withCustomDateReminders(
                ContactMeta.Meta(
                hidden = hidden,
                customFields = customFields
                    .filter { it.label.isNotBlank() && it.value.isNotBlank() }
                    .map {
                        ContactMeta.CustomField(it.label.trim(), it.value.trim())
                    },
                relations = relations,
                reminders = reminders,
                ringtoneUri = ringtoneUri,
                ringtoneTitle = ringtoneTitle,
                contactName = name,
                localBirthday = newLocalBirthday,
                pinned = metaSaved.pinned,
                mapLink = mapLink.trim(),
                editHistory = metaSaved.editHistory,
                customDates = customDates
                ),
                lookupKey, name,
                { field ->
                    context.getString(
                        R.string.i28d_anniversary_reminder_title,
                        field.label, name
                    )
                }
            )
            withContext(Dispatchers.IO) {
                ContactMeta.save(context, lookupKey, newMeta)
                ContactMeta.recordEdits(context, lookupKey, editRecords)
                // Batch 4: keep reciprocal pair halves consistent with the
                // staged add/remove that was just saved.
                ContactMeta.syncRelationPairs(
                    context, lookupKey, name, metaSaved.relations, relations
                )
                savedReminders.forEach {
                    ContactReminders.cancel(context, lookupKey, it)
                }
                newMeta.reminders.forEach {
                    ContactReminders.schedule(context, lookupKey, name, it)
                }
            }
            metaSaved = newMeta.copy(
                editHistory = com.lephono.bisto.core.ContactTimeline
                    .appendRecords(newMeta.editHistory, editRecords)
            )
            savedReminders = newMeta.reminders
            localBirthday = newLocalBirthday
            selectedTagIds = resolvedTagIds
            allTags = ContactTags.allForContact(context, lookupKey)
            fieldAttachments = ContactTags.fieldTagsFor(context, lookupKey)
            myGroupIds = finalMyGroupIds
            stagedNewGroups = emptyList()
            groupsTouched = true
            model.refreshContacts()
            model.refreshLocal()
            extras = withContext(Dispatchers.IO) {
                ContactExtras.load(context, contact.id)
            }
            saving = false
            if (partial) {
                // Local parts are saved; provider parts can be retried with
                // another Save press, so the baseline stays put.
                saveError = context.getString(R.string.c19_save_partial)
                android.widget.Toast.makeText(
                    context, R.string.c19_save_partial,
                    android.widget.Toast.LENGTH_LONG
                ).show()
            } else {
                baseline = snapshot()
                savedFlash = true
                editMode = false
                android.widget.Toast.makeText(
                    context,
                    if (photoLocal) R.string.c19_photo_saved_local
                    else R.string.saved,
                    if (photoLocal) android.widget.Toast.LENGTH_LONG
                    else android.widget.Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    val nameFocus = remember { FocusRequester() }
    val displayPhotoUri = when {
        photoRemoved -> null
        photoPreviewUri != null -> photoPreviewUri
        else -> contact.photoUri
    }
    val primaryNumber = phoneRows.firstOrNull { it.number.isNotBlank() }?.number
    val selectedTags = allTags.filter { it.id in selectedTagIds }
    // Header chips are contact-level tags; phone/email tags attached to a
    // field show beside that field instead. A legacy phone/email tag with
    // no field to attach to still shows here (legacy read).
    val headerTags = selectedTags.filter { tag ->
        !com.lephono.bisto.core.TagDefs.isFieldCategory(tag.category) ||
            fieldAttachments.none { it.tagId == tag.id }
    }

    /** Tags to show beside one field, legacy first-field tags included. */
    fun tagsBeside(kind: String, value: String, firstFilled: Boolean):
        List<ContactTags.Tag> {
        val attached = fieldAttachments.filter {
            it.kind == kind &&
                com.lephono.bisto.core.TagDefs.fieldMatches(kind, it.value, value)
        }.map { it.tagId }.toSet()
        val legacy = if (firstFilled) {
            selectedTags.filter { tag ->
                com.lephono.bisto.core.TagDefs.fieldKind(tag.category) == kind &&
                    fieldAttachments.none { it.tagId == tag.id }
            }.map { it.id }.toSet()
        } else {
            emptySet()
        }
        return allTags.filter { it.id in attached || it.id in legacy }
    }

    fun isBlockedNumber(number: String): Boolean =
        com.lephono.bisto.data.BlocklistRepo.matches(number, blockedNow)

    // Back from a clean Edit Mode returns to View Mode.
    BackHandler(enabled = editMode && !dirty && !saving) { editMode = false }

    // Item 5: every entry into Edit Mode starts with all sections
    // collapsed (same as Create); several may then be opened at once.
    LaunchedEffect(editMode) {
        if (editMode) {
            expandedSections =
                com.lephono.bisto.core.EditorSections.initialExpanded()
        }
    }
    val phonesCountSummary = stringResource(
        R.string.editor_summary_count,
        com.lephono.bisto.core.EditorSections.filledCount(
            phoneRows.map { it.number }
        )
    )
    val emailsCountSummary = stringResource(
        R.string.editor_summary_count,
        com.lephono.bisto.core.EditorSections.filledCount(
            emailRows.map { it.address }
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
    if (showTimeline) {
        ContactTimelineScreen(
            model = model,
            contact = contact,
            onBack = { showTimeline = false },
            onCall = onCall,
            onOpenThread = onOpenThread,
            onOpenNote = onOpenNote,
            onEditReminder = { reminderId ->
                val reminder = customReminders.firstOrNull {
                    it.id == reminderId
                }
                if (reminder != null) {
                    editingReminder = reminder
                    showTimeline = false
                    true
                } else {
                    false
                }
            }
        )
        return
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
                if (editMode && !dirty) editMode = false
                else requestExit(onBack)
            }) {
                Icon(
                    lephonoActionIcon("back"),
                    contentDescription = stringResource(R.string.back)
                )
            }
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.contact_detail),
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
            if (editMode) {
                TextButton(enabled = canSave, onClick = { save() }) {
                    Text(
                        if (saving) stringResource(R.string.saving)
                        else stringResource(R.string.save)
                    )
                }
            } else {
                // Pencil: View Mode -> Edit Mode (all fields).
                IconButton(onClick = { editMode = true }) {
                    Icon(
                        lephonoActionIcon("edit"),
                        contentDescription = stringResource(
                            R.string.v1914_edit_contact
                        )
                    )
                }
            }
        }
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
        ) {

        Box(
            Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .padding(vertical = 22.dp)
        ) {
            Column(
                Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(Modifier.clickable(enabled = editMode) {
                    photoLauncher.launch(arrayOf("image/*"))
                }) {
                    PhotoAvatar(
                        photoUri = displayPhotoUri,
                        initials = contact.initials,
                        colour = ContactColours[
                            Math.floorMod(colour, ContactColours.size)
                        ],
                        size = 116
                    )
                }
                if (editMode) Row {
                    TextButton(onClick = {
                        photoLauncher.launch(arrayOf("image/*"))
                    }) {
                        Text(
                            stringResource(
                                if (displayPhotoUri == null) R.string.add_photo
                                else R.string.change_photo
                            )
                        )
                    }
                    if (displayPhotoUri != null) {
                        TextButton(onClick = {
                            photoJpeg = null
                            photoPreviewUri = null
                            photoRemoved = true
                        }) {
                            Text(stringResource(R.string.remove_photo))
                        }
                    }
                }
                if (editMode) {
                    Text(
                        name.ifBlank { contact.name },
                        style = MaterialTheme.typography.headlineMedium,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 24.dp)
                    )
                } else {
                    CopyableField(
                        kind = ContactCopyValues.Kind.NAME,
                        rawValue = name.ifBlank { contact.name },
                        onTap = {}
                    ) {
                        Text(
                            name.ifBlank { contact.name },
                            style = MaterialTheme.typography.headlineMedium,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 24.dp)
                        )
                    }
                }
                primaryNumber?.let { number ->
                    CopyableField(
                        kind = ContactCopyValues.Kind.PHONE,
                        rawValue = number,
                        tapCopies = !editMode,
                        onTap = {}
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                localizeDigits(Phones.format(number), arabicDigits),
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (isBlockedNumber(number)) {
                                Spacer(Modifier.size(8.dp))
                                BlockedLabel()
                            }
                        }
                    }
                }
                if (headerTags.isNotEmpty()) {
                    Spacer(Modifier.size(10.dp))
                    TagChips(headerTags)
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 16.dp),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            QuickAction(
                icon = lephonoActionIcon("call"),
                label = stringResource(R.string.call_contact)
            ) { primaryNumber?.let { onCall(it) } }
            QuickAction(
                icon = lephonoActionIcon("send"),
                label = stringResource(R.string.send_a_message)
            ) {
                primaryNumber?.let {
                    com.lephono.bisto.platform.SmsCompose.open(context, it)
                }
            }
            QuickAction(
                icon = lephonoActionIcon("edit"),
                label = stringResource(R.string.v1914_edit_contact)
            ) { editMode = true }
            QuickAction(
                icon = lephonoActionIcon("share"),
                label = stringResource(R.string.share_contact)
            ) { exportLauncher.launch(name.replace(" ", "-") + ".vcf") }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 18.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            AssistChip(
                onClick = { showQr = true },
                label = { Text(stringResource(R.string.qr_code)) }
            )
            AssistChip(
                onClick = { primaryNumber?.let { Share.whatsapp(context, it) } },
                label = { Text("WhatsApp") }
            )
            AssistChip(
                onClick = { primaryNumber?.let { Share.telegram(context, it) } },
                label = { Text("Telegram") }
            )
            primaryNumber?.let { number ->
                val isBlocked = isBlockedNumber(number)
                AssistChip(
                    onClick = {
                        if (isBlocked) model.unblock(number) else model.block(number)
                    },
                    label = {
                        Text(
                            stringResource(
                                if (isBlocked) R.string.unblock_number
                                else R.string.block_number
                            )
                        )
                    }
                )
            }
            if (contact.starred) {
                AssistChip(
                    onClick = { },
                    label = { Text(stringResource(R.string.favourite)) }
                )
            }
            // Item 6: pin/unpin from contact details. Immediate (like
            // Block above), separate from Favourite, and preserved by
            // the staged save.
            AssistChip(
                onClick = {
                    val next = !metaSaved.pinned
                    ContactMeta.setPinned(context, lookupKey, next, name)
                    metaSaved = metaSaved.copy(pinned = next)
                },
                label = {
                    Text(
                        stringResource(
                            if (metaSaved.pinned) R.string.unpin_contact
                            else R.string.pin_contact
                        )
                    )
                }
            )
        }
        Spacer(Modifier.size(10.dp))


        if (!editMode) {
            // ---- View Mode (default): only filled, actionable fields ----
            val filledPhones = phoneRows.filter { it.number.isNotBlank() }
            if (filledPhones.isNotEmpty()) {
                SectionCard {
                    Text(
                        stringResource(R.string.numbers),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    filledPhones.forEachIndexed { index, row ->
                        Row(
                            modifier = Modifier.fillMaxWidth()
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CopyableField(
                                kind = ContactCopyValues.Kind.PHONE,
                                rawValue = row.number,
                                tapCopies = true,
                                modifier = Modifier.weight(1f)
                            ) {
                            Column {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        localizeDigits(
                                            Phones.format(row.number), arabicDigits
                                        ),
                                        style = MaterialTheme.typography.bodyLarge,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (isBlockedNumber(row.number)) {
                                        Spacer(Modifier.size(8.dp))
                                        BlockedLabel()
                                    }
                                }
                                val typeLabel = if (
                                    row.type == ContactsContract.CommonDataKinds
                                        .Phone.TYPE_CUSTOM && row.label.isNotBlank()
                                ) {
                                    row.label
                                } else {
                                    PHONE_TYPE_OPTIONS.firstOrNull {
                                        it.first == row.type
                                    }?.let { stringResource(it.second) }
                                }
                                if (!typeLabel.isNullOrBlank()) {
                                    Text(
                                        typeLabel,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme
                                            .onSurfaceVariant
                                    )
                                }
                                FieldTagChips(
                                    tagsBeside(
                                        com.lephono.bisto.core.TagDefs.PHONE,
                                        row.number, index == 0
                                    )
                                )
                            }
                            }
                            IconButton(onClick = { onCall(row.number) }) {
                                Icon(
                                    lephonoActionIcon("call"),
                                    contentDescription = stringResource(R.string.call)
                                )
                            }
                            IconButton(onClick = {
                                com.lephono.bisto.platform.SmsCompose
                                    .open(context, row.number)
                            }) {
                                Icon(
                                    lephonoActionIcon("send"),
                                    contentDescription = stringResource(
                                        R.string.send_a_message
                                    )
                                )
                            }
                        }
                    }
                }
            }
            val filledEmails = emailRows.filter { it.address.isNotBlank() }
            if (filledEmails.isNotEmpty()) {
                SectionCard {
                    Text(
                        stringResource(R.string.c18_emails),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    filledEmails.forEachIndexed { index, row ->
                        Row(
                            modifier = Modifier.fillMaxWidth()
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CopyableField(
                                kind = ContactCopyValues.Kind.EMAIL,
                                rawValue = row.address,
                                onTap = {
                                    if (row.address.contains("@")) {
                                        sendEmail(context, row.address)
                                    }
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                            Column {
                                Text(
                                    row.address,
                                    style = MaterialTheme.typography.bodyLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val typeLabel = if (
                                    row.type == ContactsContract.CommonDataKinds
                                        .Email.TYPE_CUSTOM && row.label.isNotBlank()
                                ) {
                                    row.label
                                } else {
                                    EMAIL_TYPE_OPTIONS.firstOrNull {
                                        it.first == row.type
                                    }?.let { stringResource(it.second) }
                                }
                                if (!typeLabel.isNullOrBlank()) {
                                    Text(
                                        typeLabel,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme
                                            .onSurfaceVariant
                                    )
                                }
                                FieldTagChips(
                                    tagsBeside(
                                        com.lephono.bisto.core.TagDefs.EMAIL,
                                        row.address, index == 0
                                    )
                                )
                            }
                            }
                            if (row.address.contains("@")) {
                                IconButton(onClick = {
                                    sendEmail(context, row.address)
                                }) {
                                    Icon(
                                        lephonoActionIcon("mail"),
                                        contentDescription = stringResource(
                                            R.string.c18_send_email
                                        )
                                    )
                                }
                            }
                        }
                    }
                }
            }
            // Item 2.1: Job (title/company/department, filled parts
            // only) and Address (tappable -> maps intent; honest
            // message with the address when no app can open it).
            val jobInfo = ContactProfile.JobInfo(
                jobTitle, company, department
            )
            if (!jobInfo.isEmpty) {
                SectionCard {
                    Text(
                        stringResource(R.string.job_title),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    CopyableField(
                        kind = ContactCopyValues.Kind.OTHER,
                        rawValue = jobInfo.displayLine(),
                        onTap = {}
                    ) {
                        Text(
                            jobInfo.displayLine(),
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                }
            }
            val addressInfo = ContactProfile.AddressInfo(
                street = street, city = city, country = country,
                postalCode = postalCode, mapLink = mapLink,
                formatted = extras.address
            )
            if (!addressInfo.isEmpty) {
                SectionCard {
                    Text(
                        stringResource(R.string.address_label),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    val addressText = addressInfo.displayText()
                        .ifBlank { mapLink.trim() }
                    Text(
                        addressText,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.fillMaxWidth()
                            .clickable {
                                val candidates = listOfNotNull(
                                    ContactProfile.mapUri(addressInfo),
                                    ContactProfile.geoUri(addressInfo)
                                ).distinct()
                                var opened = false
                                for (uri in candidates) {
                                    try {
                                        context.startActivity(
                                            android.content.Intent(
                                                android.content.Intent
                                                    .ACTION_VIEW,
                                                android.net.Uri.parse(uri)
                                            )
                                        )
                                        opened = true
                                        break
                                    } catch (t: Throwable) {
                                        // No handler for this URI: try
                                        // the next (geo: fallback).
                                    }
                                }
                                if (!opened) {
                                    android.widget.Toast.makeText(
                                        context,
                                        context.getString(
                                            R.string.no_maps_app, addressText
                                        ),
                                        android.widget.Toast.LENGTH_LONG
                                    ).show()
                                }
                            }
                            .padding(top = 4.dp, bottom = 4.dp)
                    )
                }
            }
            if (birthday.isNotBlank()) {
                SectionCard {
                    Text(
                        stringResource(R.string.birthday),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    CopyableField(
                        kind = ContactCopyValues.Kind.OTHER,
                        rawValue = birthdayLabel(birthday) ?: birthday,
                        onTap = {}
                    ) {
                        Text(
                            birthdayLabel(birthday) ?: birthday,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                }
            }
            val filledLinks = linkRows.filter { it.url.isNotBlank() }
            if (filledLinks.isNotEmpty()) {
                SectionCard {
                    Text(
                        stringResource(R.string.links),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    filledLinks.forEach { row ->
                        CopyableField(
                            kind = ContactCopyValues.Kind.LINK,
                            rawValue = row.url,
                            onTap = {
                                if (Links.isOpenable(row.url)) {
                                    openLink(context, row.url)
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                row.url,
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.fillMaxWidth()
                                    .padding(vertical = 6.dp)
                            )
                        }
                    }
                }
            }
            val filledFields = customFields.filter {
                it.label.isNotBlank() && it.value.isNotBlank()
            }
            if (filledFields.isNotEmpty()) {
                SectionCard {
                    Text(
                        stringResource(R.string.c18_custom_fields),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    filledFields.forEach { field ->
                        CopyableField(
                            kind = ContactCopyValues.Kind.CUSTOM,
                            rawValue = field.value,
                            label = field.label,
                            onTap = {
                                if (Links.isOpenable(field.value)) {
                                    openLink(context, field.value)
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                        Row(
                            modifier = Modifier.fillMaxWidth()
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                field.label,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(Modifier.size(12.dp))
                            Text(
                                field.value,
                                style = MaterialTheme.typography.bodyLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                        }
                        }
                    }
                }
            }
            val shownCustomDates = customDates.filter {
                it.label.isNotBlank() &&
                    com.lephono.bisto.core.Birthday.parse(it.date) != null
            }
            if (shownCustomDates.isNotEmpty()) {
                SectionCard {
                    Text(
                        stringResource(R.string.i28d_custom_dates),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    shownCustomDates.forEach { field ->
                        Row(
                            modifier = Modifier.fillMaxWidth()
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                field.label,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme
                                    .onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(Modifier.size(12.dp))
                            Text(
                                birthdayLabel(field.date) ?: field.date,
                                style = MaterialTheme.typography.bodyLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                        }
                    }
                }
            }
            val incomingRelations = remember(lookupKey, metaSaved) {
                ContactMeta.incomingRelations(context, lookupKey)
            }
            if (relations.isNotEmpty() || incomingRelations.isNotEmpty()) {
                SectionCard {
                    Text(
                        stringResource(R.string.c18_relations),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    relations.forEach { relation ->
                        val target = allContacts.firstOrNull {
                            it.lookupKey == relation.lookupKey
                        }
                        Column(
                            Modifier.fillMaxWidth()
                                .clickable(enabled = target != null) {
                                    target?.let { onOpenRelated(it.id) }
                                }
                                .padding(vertical = 6.dp)
                        ) {
                            Text(
                                target?.name ?: relation.nameSnapshot,
                                style = MaterialTheme.typography.bodyLarge
                            )
                            Text(
                                relationLabel(relation),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    incomingRelations.forEach { (fromKey, relation) ->
                        val source = allContacts.firstOrNull {
                            it.lookupKey == fromKey
                        }
                        if (source != null &&
                            relations.none { it.lookupKey == fromKey }
                        ) {
                            Column(
                                Modifier.fillMaxWidth()
                                    .clickable { onOpenRelated(source.id) }
                                    .padding(vertical = 6.dp)
                            ) {
                                Text(
                                    source.name,
                                    style = MaterialTheme.typography.bodyLarge
                                )
                                Text(
                                    relationKindLabel(
                                        com.lephono.bisto.core.Relations
                                            .inverseKind(relation.kind),
                                        relation.inverseLabel
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme
                                        .onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
            if (customReminders.isNotEmpty() ||
                (birthdayReminder && birthday.isNotBlank())
            ) {
                SectionCard {
                    Text(
                        stringResource(R.string.c18_reminders),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    customReminders.sortedBy { it.triggerAt }.forEach { reminder ->
                        Column(Modifier.padding(vertical = 6.dp)) {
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
                        }
                    }
                    if (birthdayReminder && birthday.isNotBlank()) {
                        Text(
                            stringResource(R.string.c18_birthday_reminder),
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.padding(vertical = 6.dp)
                        )
                    }
                }
            }
            if (note.isNotBlank()) {
                SectionCard {
                    Text(
                        stringResource(R.string.notes),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.size(4.dp))
                    LinkifiedText(
                        text = note,
                        style = MaterialTheme.typography.bodyLarge
                    )
                }
            }
            val joinedGroups = myGroups.filter { it.id in myGroupIds }
                .map { it.title } + stagedNewGroups +
                systemGroups.filter { it.id in systemGroupIds }
                    .map { it.title + " · " + groupSourceLabel(it) }
            if (joinedGroups.isNotEmpty()) {
                SectionCard {
                    Text(
                        stringResource(R.string.groups),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.size(6.dp))
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        joinedGroups.forEach { title ->
                            FilterChip(
                                selected = true,
                                onClick = { },
                                label = { Text(title) }
                            )
                        }
                    }
                }
            }
            // Item 3: Timeline lives inside this profile only; it
            // replaces the old inline history card (calls/messages
            // plus edits, notes and reminders, filterable).
            SectionCard {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showTimeline = true }
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        lephonoActionIcon("history"),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.size(12.dp))
                    Text(
                        stringResource(R.string.timeline),
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.weight(1f)
                    )
                    Icon(
                        lephonoActionIcon("dropdown"),
                        contentDescription = stringResource(
                            R.string.timeline
                        ),
                        modifier = Modifier
                            .size(24.dp)
                            .rotate(-90f),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
        // ---- Edit Mode: the existing staged editor, all fields ----
        // ---- Inline staged editor: Add appends a row, never a popup ----
        EditorSection(
            section = EditorSections.Section.PERSONAL,
            summary = EditorSections.summary(listOf(name, birthday)),
            expanded = EditorSections.isExpanded(expandedSections, EditorSections.Section.PERSONAL),
            onToggle = {
                expandedSections = EditorSections.toggled(
                    expandedSections, EditorSections.Section.PERSONAL
                )
            }
        ) {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(stringResource(R.string.c19_name)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().focusRequester(nameFocus)
            )
            Spacer(Modifier.size(12.dp))
            BirthdayField(
                birthday = birthday,
                onBirthdayChange = {
                    birthday = it
                    birthdayTouched = true
                },
                reminder = birthdayReminder,
                onReminderChange = { birthdayReminder = it }
            )
        }

        EditorSection(
            section = EditorSections.Section.PHONES,
            summary = EditorSections.summary(listOf(EditorSections.firstFilled(phoneRows.map { it.number }), phonesCountSummary)),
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
            val phoneFocus = remember(phoneRows.size) {
                List(phoneRows.size) { FocusRequester() }
            }
            LaunchedEffect(focusPhoneIndex, phoneRows.size) {
                if (focusPhoneIndex in phoneFocus.indices) {
                    try {
                        phoneFocus[focusPhoneIndex].requestFocus()
                    } catch (t: Throwable) {
                    }
                    focusPhoneIndex = -1
                }
            }
            phoneRows.forEachIndexed { index, row ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = row.number,
                        onValueChange = { v ->
                            fieldAttachments = retargetFieldAttachments(
                                fieldAttachments,
                                com.lephono.bisto.core.TagDefs.PHONE,
                                row.number, v
                            )
                            phoneRows = phoneRows.toMutableList()
                                .also { it[index] = row.copy(number = v) }
                        },
                        label = { Text(stringResource(R.string.phone_label)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Phone
                        ),
                        modifier = Modifier.weight(1f)
                            .focusRequester(phoneFocus[index])
                    )
                    if (row.number.isNotBlank() && isBlockedNumber(row.number)) {
                        Spacer(Modifier.size(8.dp))
                        BlockedLabel()
                    }
                    if (row.number.isNotBlank()) {
                        IconButton(onClick = { onCall(row.number) }) {
                            Icon(lephonoActionIcon("call"), contentDescription = null)
                        }
                    }
                    IconButton(onClick = {
                        fieldAttachments = retargetFieldAttachments(
                            fieldAttachments,
                            com.lephono.bisto.core.TagDefs.PHONE,
                            row.number, ""
                        )
                        phoneRows = phoneRows.toMutableList()
                            .also { it.removeAt(index) }
                    }) {
                        Icon(
                            lephonoActionIcon("close"),
                            contentDescription = stringResource(R.string.delete)
                        )
                    }
                }
                if (row.type ==
                    ContactsContract.CommonDataKinds.Phone.TYPE_CUSTOM
                ) {
                    OutlinedTextField(
                        value = row.label,
                        onValueChange = { v ->
                            phoneRows = phoneRows.toMutableList()
                                .also { it[index] = row.copy(label = v) }
                        },
                        label = { Text(stringResource(R.string.label_label)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                    )
                }
                FieldTagSelector(
                    tags = allTags,
                    kind = com.lephono.bisto.core.TagDefs.PHONE,
                    value = row.number,
                    attachments = fieldAttachments,
                    onToggle = { tagId ->
                        val kind = com.lephono.bisto.core.TagDefs.PHONE
                        val wasAttached = fieldAttachments.any {
                            it.tagId == tagId && it.kind == kind &&
                                com.lephono.bisto.core.TagDefs.fieldMatches(
                                    kind, it.value, row.number
                                )
                        }
                        fieldAttachments = toggleFieldAttachment(
                            fieldAttachments, tagId, kind, row.number
                        )
                        val tag = allTags.firstOrNull { it.id == tagId }
                        selectedTagIds = if (
                            wasAttached && tag != null &&
                            com.lephono.bisto.core.TagDefs
                                .isFieldCategory(tag.category) &&
                            fieldAttachments.none { it.tagId == tagId }
                        ) selectedTagIds - tagId else selectedTagIds + tagId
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
                                it.tagId == tag.id && it.kind == category &&
                                    com.lephono.bisto.core.TagDefs.fieldMatches(
                                        category, it.value, row.number
                                    )
                            }
                        ) {
                            fieldAttachments = toggleFieldAttachment(
                                fieldAttachments, tag.id, category, row.number
                            )
                        }
                    }
                )
            }
            TextButton(onClick = {
                phoneRows = phoneRows + PhoneDraft(
                    rowId(), "",
                    ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE, ""
                )
                focusPhoneIndex = phoneRows.lastIndex
            }) {
                Icon(lephonoActionIcon("add"), contentDescription = null)
                Spacer(Modifier.size(6.dp))
                Text(stringResource(R.string.add_number))
            }
        }

        EditorSection(
            section = EditorSections.Section.EMAIL,
            summary = EditorSections.summary(listOf(EditorSections.firstFilled(emailRows.map { it.address }), emailsCountSummary)),
            expanded = EditorSections.isExpanded(expandedSections, EditorSections.Section.EMAIL),
            onToggle = {
                expandedSections = EditorSections.toggled(
                    expandedSections, EditorSections.Section.EMAIL
                )
            }
        ) {
            Text(
                stringResource(R.string.c18_emails),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            val emailFocus = remember(emailRows.size) {
                List(emailRows.size) { FocusRequester() }
            }
            LaunchedEffect(focusEmailIndex, emailRows.size) {
                if (focusEmailIndex in emailFocus.indices) {
                    try {
                        emailFocus[focusEmailIndex].requestFocus()
                    } catch (t: Throwable) {
                    }
                    focusEmailIndex = -1
                }
            }
            emailRows.forEachIndexed { index, row ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = row.address,
                        onValueChange = { v ->
                            fieldAttachments = retargetFieldAttachments(
                                fieldAttachments,
                                com.lephono.bisto.core.TagDefs.EMAIL,
                                row.address, v
                            )
                            emailRows = emailRows.toMutableList()
                                .also { it[index] = row.copy(address = v) }
                        },
                        label = { Text(stringResource(R.string.email_label)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Email
                        ),
                        modifier = Modifier.weight(1f)
                            .focusRequester(emailFocus[index])
                    )
                    if (row.address.contains("@")) {
                        IconButton(onClick = { sendEmail(context, row.address) }) {
                            Icon(
                                lephonoActionIcon("mail"),
                                contentDescription = stringResource(
                                    R.string.c18_send_email
                                )
                            )
                        }
                    }
                    IconButton(onClick = {
                        fieldAttachments = retargetFieldAttachments(
                            fieldAttachments,
                            com.lephono.bisto.core.TagDefs.EMAIL,
                            row.address, ""
                        )
                        emailRows = emailRows.toMutableList()
                            .also { it.removeAt(index) }
                    }) {
                        Icon(
                            lephonoActionIcon("close"),
                            contentDescription = stringResource(R.string.delete)
                        )
                    }
                }
                if (row.type ==
                    ContactsContract.CommonDataKinds.Email.TYPE_CUSTOM
                ) {
                    OutlinedTextField(
                        value = row.label,
                        onValueChange = { v ->
                            emailRows = emailRows.toMutableList()
                                .also { it[index] = row.copy(label = v) }
                        },
                        label = { Text(stringResource(R.string.label_label)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                    )
                }
                FieldTagSelector(
                    tags = allTags,
                    kind = com.lephono.bisto.core.TagDefs.EMAIL,
                    value = row.address,
                    attachments = fieldAttachments,
                    onToggle = { tagId ->
                        val kind = com.lephono.bisto.core.TagDefs.EMAIL
                        val wasAttached = fieldAttachments.any {
                            it.tagId == tagId && it.kind == kind &&
                                com.lephono.bisto.core.TagDefs.fieldMatches(
                                    kind, it.value, row.address
                                )
                        }
                        fieldAttachments = toggleFieldAttachment(
                            fieldAttachments, tagId, kind, row.address
                        )
                        val tag = allTags.firstOrNull { it.id == tagId }
                        selectedTagIds = if (
                            wasAttached && tag != null &&
                            com.lephono.bisto.core.TagDefs
                                .isFieldCategory(tag.category) &&
                            fieldAttachments.none { it.tagId == tagId }
                        ) selectedTagIds - tagId else selectedTagIds + tagId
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
                                it.tagId == tag.id && it.kind == category &&
                                    com.lephono.bisto.core.TagDefs.fieldMatches(
                                        category, it.value, row.address
                                    )
                            }
                        ) {
                            fieldAttachments = toggleFieldAttachment(
                                fieldAttachments, tag.id, category, row.address
                            )
                        }
                    }
                )
            }
            TextButton(onClick = {
                emailRows = emailRows + EmailDraft(
                    rowId(), "",
                    ContactsContract.CommonDataKinds.Email.TYPE_HOME, ""
                )
                focusEmailIndex = emailRows.lastIndex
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
            Text(
                stringResource(R.string.job_title),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlinedTextField(
                value = jobTitle,
                onValueChange = { jobTitle = it; profileTouched = true },
                label = { Text(stringResource(R.string.job_title)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = company,
                onValueChange = { company = it; profileTouched = true },
                label = { Text(stringResource(R.string.company)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = department,
                onValueChange = { department = it; profileTouched = true },
                label = { Text(stringResource(R.string.department)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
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
            Text(
                stringResource(R.string.address_label),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlinedTextField(
                value = street,
                onValueChange = { street = it; profileTouched = true },
                label = { Text(stringResource(R.string.street)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = city,
                onValueChange = { city = it; profileTouched = true },
                label = { Text(stringResource(R.string.city)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = country,
                onValueChange = { country = it; profileTouched = true },
                label = { Text(stringResource(R.string.country)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = postalCode,
                onValueChange = { postalCode = it; profileTouched = true },
                label = { Text(stringResource(R.string.postal_code)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = mapLink,
                onValueChange = { mapLink = it; profileTouched = true },
                label = { Text(stringResource(R.string.map_link)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Uri
                ),
                modifier = Modifier.fillMaxWidth()
            )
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
            val incoming = remember(lookupKey, metaSaved) {
                ContactMeta.incomingRelations(context, lookupKey)
            }
            if (relations.isEmpty() && incoming.isEmpty()) {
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
                    Column(
                        Modifier.weight(1f).clickable(enabled = target != null) {
                            target?.let { t -> requestExit { onOpenRelated(t.id) } }
                        }
                    ) {
                        Text(
                            target?.name ?: relation.nameSnapshot,
                            style = MaterialTheme.typography.bodyLarge
                        )
                        Text(
                            relationLabel(relation),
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
            incoming.forEach { (fromKey, relation) ->
                val source = allContacts.firstOrNull { it.lookupKey == fromKey }
                if (source != null && relations.none { it.lookupKey == fromKey }) {
                    Row(
                        modifier = Modifier.fillMaxWidth()
                            .clickable { requestExit { onOpenRelated(source.id) } }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                source.name,
                                style = MaterialTheme.typography.bodyLarge
                            )
                            Text(
                                relationKindLabel(
                                    com.lephono.bisto.core.Relations
                                        .inverseKind(relation.kind),
                                    relation.inverseLabel
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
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
                onAddNewTag = { tagName, category, global ->
                    val existing = allTags.firstOrNull {
                        it.local == !global &&
                            com.lephono.bisto.core.TagDefs.sameDefinition(
                                it.category, it.name, category, tagName
                            )
                    }
                    if (existing != null) {
                        selectedTagIds = selectedTagIds + existing.id
                    } else {
                        val stagedId = com.lephono.bisto.core.TagDefs
                            .encodeStaged(tagName, category, global)
                        val staged = ContactTags.Tag(
                            stagedId, tagName,
                            ContactTags.PALETTE[Math.floorMod(
                                com.lephono.bisto.core.TagDefs
                                    .key(category, tagName).hashCode(),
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
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                myGroups.forEach { g ->
                    FilterChip(
                        selected = g.id in myGroupIds,
                        onClick = {
                            groupsTouched = true
                            myGroupIds = if (g.id in myGroupIds) {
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
                        selected = g.id in systemGroupIds,
                        onClick = {
                            systemGroupIds = if (g.id in systemGroupIds) {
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
            Text(
                stringResource(R.string.links),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            val linkFocus = remember(linkRows.size) {
                List(linkRows.size) { FocusRequester() }
            }
            LaunchedEffect(focusLinkIndex, linkRows.size) {
                if (focusLinkIndex in linkFocus.indices) {
                    try {
                        linkFocus[focusLinkIndex].requestFocus()
                    } catch (t: Throwable) {
                    }
                    focusLinkIndex = -1
                }
            }
            linkRows.forEachIndexed { index, row ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = row.url,
                        onValueChange = { v ->
                            websitesTouched = true
                            linkRows = linkRows.toMutableList()
                                .also { it[index] = row.copy(url = v) }
                        },
                        label = { Text(stringResource(R.string.links)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Uri
                        ),
                        modifier = Modifier.weight(1f)
                            .focusRequester(linkFocus[index])
                    )
                    if (Links.isOpenable(row.url)) {
                        TextButton(onClick = { openLink(context, row.url) }) {
                            Text("↗")
                        }
                    }
                    IconButton(onClick = {
                        websitesTouched = true
                        linkRows = linkRows.toMutableList()
                            .also { it.removeAt(index) }
                    }) {
                        Icon(
                            lephonoActionIcon("close"),
                            contentDescription = stringResource(R.string.delete)
                        )
                    }
                }
            }
            TextButton(onClick = {
                websitesTouched = true
                linkRows = linkRows + LinkDraft(rowId(), "")
                focusLinkIndex = linkRows.lastIndex
            }) {
                Icon(lephonoActionIcon("add"), contentDescription = null)
                Spacer(Modifier.size(6.dp))
                Text(stringResource(R.string.add_link))
            }
            Spacer(Modifier.size(12.dp))
            Text(
                stringResource(R.string.c18_custom_fields),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (customFields.isEmpty()) {
                Text(
                    stringResource(R.string.c18_no_custom_fields),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 6.dp)
                )
            }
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
                    if (Links.isOpenable(field.value)) {
                        TextButton(onClick = { openLink(context, field.value) }) {
                            Text("↗")
                        }
                    }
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
            TextButton(onClick = {
                customFields = customFields + FieldDraft(rowId(), "", "")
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
                stringResource(R.string.c18_ringtone),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.size(6.dp))
            Text(
                ringtoneTitle
                    ?: ringtoneUri?.let { stringResource(R.string.c18_ringtone) }
                    ?: stringResource(R.string.c18_ringtone_default),
                style = MaterialTheme.typography.bodyLarge
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = {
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
                        if (!ringtoneUri.isNullOrBlank()) {
                            putExtra(
                                android.media.RingtoneManager
                                    .EXTRA_RINGTONE_EXISTING_URI,
                                android.net.Uri.parse(ringtoneUri)
                            )
                        }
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
            Spacer(Modifier.size(10.dp))
            // 1.9.28: per-contact vibration pattern, beside ringtone.
            ContactVibrationRow(lookupKey)
            Spacer(Modifier.size(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        stringResource(
                            if (hidden) R.string.c18_unhide_contact
                            else R.string.c18_hide_contact
                        ),
                        style = MaterialTheme.typography.bodyLarge
                    )
                    Text(
                        stringResource(R.string.c18_hidden_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(checked = hidden, onCheckedChange = { hidden = it })
            }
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
                            .clickable {
                                colour = index
                                styleTouched = true
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        if (index == colour) Text("✓", color = Color(0xFFE8EAEF))
                    }
                }
            }
            Spacer(Modifier.size(12.dp))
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
                    onClick = {
                        ringMode = ContactStyle.RING_DEFAULT
                        styleTouched = true
                    },
                    label = { Text(stringResource(R.string.ring_default)) }
                )
                FilterChip(
                    selected = ringMode == ContactStyle.RING_RING,
                    onClick = {
                        ringMode = ContactStyle.RING_RING
                        styleTouched = true
                    },
                    label = { Text(stringResource(R.string.ring_ring)) }
                )
                FilterChip(
                    selected = ringMode == ContactStyle.RING_VIBRATE,
                    onClick = {
                        ringMode = ContactStyle.RING_VIBRATE
                        styleTouched = true
                    },
                    label = { Text(stringResource(R.string.ring_vibrate)) }
                )
                FilterChip(
                    selected = ringMode == ContactStyle.RING_SILENT,
                    onClick = {
                        ringMode = ContactStyle.RING_SILENT
                        styleTouched = true
                    },
                    label = { Text(stringResource(R.string.ring_silent)) }
                )
            }
            Spacer(Modifier.size(12.dp))
        if (lines.isNotEmpty()) {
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
                        onClick = {
                            lineSubId = -1
                            styleTouched = true
                        },
                        label = { Text(stringResource(R.string.line_default)) }
                    )
                    lines.forEach { line ->
                        FilterChip(
                            selected = lineSubId == line.subId,
                            onClick = {
                                lineSubId = line.subId
                                styleTouched = true
                            },
                            label = { Text(com.lephono.bisto.platform.Lines.labelFor(context, line.subId, line.label)) }
                        )
                    }
                }
            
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
                    name.ifBlank { contact.name }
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
                            if (callBgPath == null) R.string.call_background_set
                            else R.string.call_background_change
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
            OutlinedTextField(
                value = note,
                onValueChange = {
                    note = it
                    styleTouched = true
                },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.notes)) },
                minLines = 2
            )
            if (Links.find(note).isNotEmpty()) {
                Spacer(Modifier.size(8.dp))
                LinkifiedText(
                    text = note,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
            Spacer(Modifier.size(12.dp))
            TextButton(onClick = {
                exportLauncher.launch(name.replace(" ", "_") + ".vcf")
            }) { Text(stringResource(R.string.export_contact)) }
            Spacer(Modifier.size(12.dp))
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

        }

        if (saveError != null) {
            Text(
                saveError ?: "",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Button(
                onClick = { save() },
                enabled = canSave,
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    if (saving) stringResource(R.string.saving)
                    else stringResource(R.string.save_changes)
                )
            }
        }
        if (savedFlash && !dirty) {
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
    }

    DiscardChangesDialog(
        show = confirmingDiscard,
        onDiscard = {
            confirmingDiscard = false
            val action = pendingExit
            pendingExit = null
            action?.invoke()
        },
        onKeepEditing = {
            confirmingDiscard = false
            pendingExit = null
        }
    )

    if (showQr) {
        ContactQrDialog(
            name = name.ifBlank { contact.name },
            vcard = com.lephono.bisto.data.VCard.build(
                contact, birthday.ifBlank { null },
                linkRows.map { it.url }.filter { it.isNotBlank() },
                customFields
                    .filter { it.label.isNotBlank() && it.value.isNotBlank() }
                    .map { ContactMeta.CustomField(it.label, it.value) },
                note
            ),
            onDismiss = { showQr = false }
        )
    }

    if (addingRelation) {
        RelationPickerDialog(
            allContacts = allContacts,
            excludeContactId = contact.id,
            existing = relations,
            isBlockedNumber = { isBlockedNumber(it) },
            onDismiss = { addingRelation = false },
            onAdd = { relations = relations + it }
        )
    }

    if (addingReminder) {
        ReminderPickerDialog(
            title = stringResource(R.string.c18_add_reminder),
            initialTitle = "",
            subtitle = name,
            onDismiss = { addingReminder = false },
            onConfirm = { title, trigger ->
                // Staged only; scheduled when Save is pressed.
                customReminders = customReminders + ContactMeta.Reminder(
                    id = System.currentTimeMillis(),
                    title = title.ifBlank { name },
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
            subtitle = name,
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
                            groupsTouched = true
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
}

@Composable
private fun QuickAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.width(78.dp)
    ) {
        Box(
            modifier = Modifier
                .size(54.dp)
                .background(MaterialTheme.colorScheme.surface, CircleShape)
                .clickable { onClick() },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                icon, contentDescription = label,
                tint = MaterialTheme.colorScheme.primary
            )
        }
        Spacer(Modifier.size(4.dp))
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun relationLabel(relation: ContactMeta.Relation): String =
    relationKindLabel(relation.kind, relation.label)

/**
 * 1.9.18 contact-field copy: long-press opens a Copy menu for every
 * field; phone numbers also copy on tap ([tapCopies]) while calling
 * stays on its own separate button. Email/link fields keep their tap
 * action (open) via [onTap]. Only the field's own value reaches the
 * clipboard (core.ContactCopyValues strips labels/formatting), via
 * the Compose clipboard API, with a Toast as feedback. The copied
 * value is never logged.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CopyableField(
    kind: ContactCopyValues.Kind,
    rawValue: String,
    label: String = "",
    tapCopies: Boolean = false,
    onTap: () -> Unit = {},
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var menuOpen by remember(rawValue) { mutableStateOf(false) }
    fun copy() {
        val value = ContactCopyValues.value(kind, rawValue, label) ?: return
        clipboard.setText(AnnotatedString(value))
        android.widget.Toast.makeText(
            context, R.string.copied_value, android.widget.Toast.LENGTH_SHORT
        ).show()
    }
    val copyLabel = stringResource(R.string.copy)
    val tapCopyLabel = stringResource(R.string.tap_to_copy)
    Box(
        modifier.combinedClickable(
            onClick = { if (tapCopies) copy() else onTap() },
            onClickLabel = if (tapCopies) tapCopyLabel else null,
            onLongClick = { menuOpen = true },
            onLongClickLabel = copyLabel
        )
    ) {
        content()
        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.copy)) },
                onClick = {
                    menuOpen = false
                    copy()
                }
            )
        }
    }
}
