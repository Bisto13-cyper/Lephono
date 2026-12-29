package com.lephono.bisto.ui

import android.provider.ContactsContract
import androidx.compose.foundation.background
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.lephono.bisto.R
import com.lephono.bisto.core.Birthday
import com.lephono.bisto.core.TagDefs
import com.lephono.bisto.data.ContactTags
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/**
 * Shared pieces of the staged contact editor (add + detail): the tag
 * selector, the birthday picker with its year-optional and
 * reminder toggles, and the discard-unsaved-changes confirmation. Everything
 * here only edits staged state; nothing is written until the owner presses
 * Save on the hosting screen.
 */

// Provider phone/email types are no longer picked in create/edit (the
// per-field colour-dot tags replaced the type chips); existing rows keep
// their stored type untouched, new rows take the writer defaults
// (Mobile / Home). These lists remain only to label types in View Mode.
val PHONE_TYPE_OPTIONS: List<Pair<Int, Int>> = listOf(
    ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE to R.string.type_mobile,
    ContactsContract.CommonDataKinds.Phone.TYPE_HOME to R.string.type_home,
    ContactsContract.CommonDataKinds.Phone.TYPE_WORK to R.string.type_work,
    ContactsContract.CommonDataKinds.Phone.TYPE_MAIN to R.string.type_main,
    ContactsContract.CommonDataKinds.Phone.TYPE_FAX_WORK to R.string.type_fax,
    ContactsContract.CommonDataKinds.Phone.TYPE_CUSTOM to R.string.type_custom
)

val EMAIL_TYPE_OPTIONS: List<Pair<Int, Int>> = listOf(
    ContactsContract.CommonDataKinds.Email.TYPE_HOME to R.string.type_home,
    ContactsContract.CommonDataKinds.Email.TYPE_WORK to R.string.type_work,
    ContactsContract.CommonDataKinds.Email.TYPE_MOBILE to R.string.type_mobile,
    ContactsContract.CommonDataKinds.Email.TYPE_CUSTOM to R.string.type_custom
)

/** A tag's coloured dot, used in chips and lists. */
@Composable
fun TagDot(color: Int, size: Int = 10) {
    Box(
        Modifier
            .size(size.dp)
            .background(Color(color), CircleShape)
    )
}

/** Display label for a tag category; custom categories show as typed. */
@Composable
fun tagCategoryLabel(category: String): String = when (
    TagDefs.normalizeCategory(category).lowercase()
) {
    TagDefs.GENERAL -> stringResource(R.string.b10_tag_cat_general)
    TagDefs.RELATIONSHIP -> stringResource(R.string.b10_tag_cat_relationship)
    TagDefs.PHONE -> stringResource(R.string.b10_tag_cat_phone)
    TagDefs.EMAIL -> stringResource(R.string.b10_tag_cat_email)
    else -> TagDefs.normalizeCategory(category)
}

/**
 * Tag assignment for the staged editor (Batch 10). Global definitions are
 * grouped by category; this contact's own tags sit in their own group and
 * are marked as such. A newly invented tag is staged (see
 * [TagDefs.encodeStaged]) and only becomes a definition at Save — by
 * default it belongs to this contact only, and joining the global list is
 * an explicit choice, so inventing a tag never alters global definitions.
 * Selected phone/email tags can pin to one specific number/address.
 */
@Composable
fun TagSelector(
    tags: List<ContactTags.Tag>,
    selectedIds: Set<String>,
    onToggle: (String) -> Unit,
    onAddNewTag: (name: String, category: String, global: Boolean) -> Unit,
    phones: List<String> = emptyList(),
    emails: List<String> = emptyList(),
    fieldValues: Map<String, String> = emptyMap(),
    onFieldValue: (tagId: String, value: String?) -> Unit = { _, _ -> },
    // 1.9.14: phone/email-category tags are selected beside each field
    // (FieldTagSelector), so the contact-level selector only offers the
    // remaining categories. Creating a phone/email tag here is still
    // allowed; it then appears beside every matching field.
    contactLevelOnly: Boolean = false
) {
    var newTagName by remember { mutableStateOf("") }
    var newCategory by remember { mutableStateOf(TagDefs.GENERAL) }
    var customCategory by remember { mutableStateOf("") }
    var makeGlobal by remember { mutableStateOf(false) }
    Text(
        stringResource(R.string.c19_tags),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    Spacer(Modifier.size(8.dp))
    val globalTags = tags.filter {
        !it.local && (!contactLevelOnly || !TagDefs.isFieldCategory(it.category))
    }
    val localTags = tags.filter {
        it.local && (!contactLevelOnly || !TagDefs.isFieldCategory(it.category))
    }
    if (tags.isEmpty()) {
        Text(
            stringResource(R.string.c19_no_tags),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.size(8.dp))
    }
    val categories = (TagDefs.BUILT_IN_CATEGORIES +
        tags.filter { !it.local }.map { it.category })
        .distinctBy { it.lowercase() }
    categories.forEach { category ->
        val inCategory = globalTags.filter {
            it.category.equals(category, ignoreCase = true)
        }
        if (inCategory.isEmpty()) return@forEach
        Text(
            tagCategoryLabel(category),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.size(4.dp))
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            inCategory.forEach { tag ->
                FilterChip(
                    selected = tag.id in selectedIds,
                    onClick = { onToggle(tag.id) },
                    leadingIcon = { TagDot(tag.color) },
                    label = { Text(tag.name) }
                )
            }
        }
        Spacer(Modifier.size(8.dp))
    }
    if (localTags.isNotEmpty()) {
        Text(
            stringResource(R.string.b10_tag_local_group),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.size(4.dp))
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            localTags.forEach { tag ->
                FilterChip(
                    selected = tag.id in selectedIds,
                    onClick = { onToggle(tag.id) },
                    leadingIcon = { TagDot(tag.color) },
                    label = {
                        Text(
                            stringResource(
                                R.string.b10_tag_local_chip,
                                tagCategoryLabel(tag.category), tag.name
                            )
                        )
                    }
                )
            }
        }
        Spacer(Modifier.size(8.dp))
    }
    // Pin selected phone/email tags to one field value. (Legacy path; the
    // editors now select field tags beside each field instead.)
    if (!contactLevelOnly) tags.filter {
        it.id in selectedIds && TagDefs.isFieldCategory(it.category)
    }
        .forEach { tag ->
            val kind = TagDefs.fieldKind(tag.category) ?: return@forEach
            val values = (if (kind == TagDefs.PHONE) phones else emails)
                .map { it.trim() }.filter { it.isNotBlank() }.distinct()
            if (values.isEmpty()) return@forEach
            Text(
                stringResource(R.string.b10_tag_attach, tag.name),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.size(4.dp))
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = fieldValues[tag.id].isNullOrBlank(),
                    onClick = { onFieldValue(tag.id, null) },
                    label = { Text(stringResource(R.string.b10_tag_attach_any)) }
                )
                values.forEach { value ->
                    FilterChip(
                        selected = fieldValues[tag.id]?.let {
                            TagDefs.fieldMatches(kind, it, value)
                        } == true,
                        onClick = { onFieldValue(tag.id, value) },
                        label = { Text(value) }
                    )
                }
            }
            Spacer(Modifier.size(8.dp))
        }
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value = newTagName,
            onValueChange = { newTagName = it },
            label = { Text(stringResource(R.string.c19_new_tag_hint)) },
            singleLine = true,
            modifier = Modifier.weight(1f)
        )
        Spacer(Modifier.size(8.dp))
        TextButton(
            enabled = newTagName.isNotBlank(),
            onClick = {
                val category = customCategory.trim()
                    .ifBlank { newCategory }
                onAddNewTag(newTagName.trim(), category, makeGlobal)
                newTagName = ""
                customCategory = ""
            }
        ) {
            Icon(lephonoActionIcon("add"), contentDescription = null)
            Spacer(Modifier.size(4.dp))
            Text(stringResource(R.string.c19_add_tag))
        }
    }
    Spacer(Modifier.size(4.dp))
    Row(
        Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        categories.forEach { category ->
            FilterChip(
                selected = customCategory.isBlank() &&
                    newCategory.equals(category, ignoreCase = true),
                onClick = {
                    newCategory = category
                    customCategory = ""
                },
                label = { Text(tagCategoryLabel(category)) }
            )
        }
    }
    Spacer(Modifier.size(4.dp))
    OutlinedTextField(
        value = customCategory,
        onValueChange = { customCategory = it },
        label = { Text(stringResource(R.string.b10_tag_custom_category)) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth()
    )
    Row(verticalAlignment = Alignment.CenterVertically) {
        Switch(checked = makeGlobal, onCheckedChange = { makeGlobal = it })
        Spacer(Modifier.size(8.dp))
        Text(
            stringResource(
                if (makeGlobal) R.string.b10_tag_scope_global
                else R.string.b10_tag_scope_local
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
    Text(
        stringResource(R.string.b10_tags_hint),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 4.dp)
    )
}

/**
 * Read-only tag chips: category-scoped label and a marker for
 * contact-specific tags. Used for contact-level tags in the detail header
 * and, via [FieldTagChips], beside individual numbers/addresses.
 */
@Composable
fun TagChips(tags: List<ContactTags.Tag>) {
    if (tags.isEmpty()) return
    Row(
        Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        tags.forEach { tag ->
            val base = if (tag.local) {
                stringResource(
                    R.string.b10_tag_local_chip,
                    tagCategoryLabel(tag.category), tag.name
                )
            } else if (tag.category.equals(TagDefs.GENERAL, ignoreCase = true)) {
                tag.name
            } else {
                stringResource(
                    R.string.b10_tag_chip,
                    tagCategoryLabel(tag.category), tag.name
                )
            }
            FilterChip(
                selected = true,
                onClick = { },
                leadingIcon = { TagDot(tag.color) },
                label = { Text(base) }
            )
        }
    }
}

/** Read-only chips for the tags attached to one phone/email field. */
@Composable
fun FieldTagChips(tags: List<ContactTags.Tag>) {
    TagChips(tags)
}

/**
 * Field-level tag selector shown beside one phone number / email address
 * in the editors (1.9.14). Every field selects independently: built-in and
 * custom Settings tags of this field's category, plus general/relationship/
 * custom-category and contact-specific tags, are offered as chips; tapping
 * attaches or detaches the tag for this field only. A new tag can be
 * invented here too (staged until Save, like the contact-level creator).
 */
@Composable
fun FieldTagSelector(
    tags: List<ContactTags.Tag>,
    kind: String,
    value: String,
    attachments: List<ContactTags.FieldTag>,
    onToggle: (tagId: String) -> Unit,
    onCreateTag: (name: String, global: Boolean) -> Unit = { _, _ -> }
) {
    val eligible = tags.filter { TagDefs.eligibleForField(it.category, kind) }
    var creating by remember(kind, value) { mutableStateOf(false) }
    var newName by remember(kind, value) { mutableStateOf("") }
    var makeGlobal by remember(kind, value) { mutableStateOf(false) }
    Row(
        Modifier
            .horizontalScroll(rememberScrollState())
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            stringResource(R.string.c19_tags),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        eligible.forEach { tag ->
            val attached = attachments.any {
                it.tagId == tag.id && it.kind == kind &&
                    TagDefs.fieldMatches(kind, it.value, value)
            }
            FilterChip(
                selected = attached,
                enabled = value.isNotBlank(),
                onClick = { onToggle(tag.id) },
                leadingIcon = { TagDot(tag.color) },
                label = {
                    Text(
                        if (tag.local) {
                            stringResource(
                                R.string.b10_tag_local_chip,
                                tagCategoryLabel(tag.category), tag.name
                            )
                        } else {
                            tag.name
                        }
                    )
                }
            )
        }
        FilterChip(
            selected = creating,
            enabled = value.isNotBlank(),
            onClick = { creating = !creating },
            label = { Text(stringResource(R.string.c19_add_tag)) }
        )
    }
    if (value.isBlank()) {
        Text(
            stringResource(R.string.v1914_field_tag_enter_value),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    } else if (creating) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = newName,
                onValueChange = { newName = it },
                label = { Text(stringResource(R.string.c19_new_tag_hint)) },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.size(8.dp))
            TextButton(
                enabled = newName.isNotBlank(),
                onClick = {
                    onCreateTag(newName.trim(), makeGlobal)
                    newName = ""
                    creating = false
                }
            ) { Text(stringResource(R.string.c19_add_tag)) }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Switch(checked = makeGlobal, onCheckedChange = { makeGlobal = it })
            Spacer(Modifier.size(8.dp))
            Text(
                stringResource(
                    if (makeGlobal) R.string.b10_tag_scope_global
                    else R.string.b10_tag_scope_local
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/** Human birthday label: full date with year, or day + month when yearless. */
fun birthdayLabel(value: String): String? {
    val parts = Birthday.parse(value) ?: return null
    val locale = Locale.getDefault()
    return if (parts.year != null) {
        LocalDate.of(parts.year, parts.month, parts.day).format(
            DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(locale)
        )
    } else {
        // 2000 (leap) only as a formatting vehicle; the year is not shown.
        LocalDate.of(2000, parts.month, parts.day).format(
            DateTimeFormatter.ofPattern("d MMMM", locale)
        )
    }
}

/**
 * Birthday editor: easy date picker, a year-optional toggle (off stores
 * `--MM-DD`), the age when the year is known, and the reminder toggle —
 * all inline, all staged until Save.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BirthdayField(
    birthday: String,
    onBirthdayChange: (String) -> Unit,
    reminder: Boolean,
    onReminderChange: (Boolean) -> Unit
) {
    var showPicker by remember { mutableStateOf(false) }
    val parts = Birthday.parse(birthday)
    // The toggle reflects the stored value; for an empty birthday it starts
    // on and only shapes what the picker writes.
    var includeYear by remember(birthday) {
        mutableStateOf(parts == null || parts.year != null)
    }
    val age = Birthday.ageOn(birthday)

    Text(
        stringResource(R.string.birthday),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    Spacer(Modifier.size(4.dp))
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                birthdayLabel(birthday) ?: stringResource(R.string.c19_birthday_none),
                style = MaterialTheme.typography.bodyLarge
            )
            if (age != null) {
                Text(
                    stringResource(R.string.c19_age_years, age),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        TextButton(onClick = { showPicker = true }) {
            Text(
                stringResource(
                    if (parts == null) R.string.c19_birthday_pick
                    else R.string.c19_birthday_change
                )
            )
        }
        if (parts != null) {
            TextButton(onClick = { onBirthdayChange("") }) {
                Text(stringResource(R.string.remove))
            }
        }
    }
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                stringResource(R.string.c19_birthday_include_year),
                style = MaterialTheme.typography.bodyLarge
            )
            Text(
                stringResource(R.string.c19_birthday_year_optional),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = includeYear,
            onCheckedChange = { include ->
                includeYear = include
                if (parts != null) {
                    onBirthdayChange(
                        Birthday.withYear(birthday, include, LocalDate.now().year)
                    )
                }
            }
        )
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
            checked = reminder,
            enabled = parts != null || reminder,
            onCheckedChange = onReminderChange
        )
    }

    if (showPicker) {
        val initial = when {
            parts?.year != null -> LocalDate.of(parts.year, parts.month, parts.day)
            parts != null -> LocalDate.of(2000, parts.month, parts.day)
            else -> LocalDate.now()
        }
        val pickerState = rememberDatePickerState(
            initialSelectedDateMillis = initial
                .atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
            yearRange = 1900..LocalDate.now().year
        )
        DatePickerDialog(
            onDismissRequest = { showPicker = false },
            confirmButton = {
                TextButton(onClick = {
                    val millis = pickerState.selectedDateMillis
                    if (millis != null) {
                        val picked = Instant.ofEpochMilli(millis)
                            .atZone(ZoneOffset.UTC).toLocalDate()
                        onBirthdayChange(
                            Birthday.format(
                                picked.year, picked.monthValue,
                                picked.dayOfMonth, includeYear
                            )
                        )
                    }
                    showPicker = false
                }) { Text(stringResource(R.string.save)) }
            },
            dismissButton = {
                TextButton(onClick = { showPicker = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        ) {
            DatePicker(state = pickerState)
        }
    }
}

/** Back / discard confirmation for staged editing with unsaved changes. */
@Composable
fun DiscardChangesDialog(
    show: Boolean,
    onDiscard: () -> Unit,
    onKeepEditing: () -> Unit
) {
    if (!show) return
    AlertDialog(
        onDismissRequest = onKeepEditing,
        title = { Text(stringResource(R.string.c19_discard_title)) },
        text = { Text(stringResource(R.string.c19_discard_body)) },
        confirmButton = {
            TextButton(onClick = onDiscard) {
                Text(stringResource(R.string.c19_discard))
            }
        },
        dismissButton = {
            TextButton(onClick = onKeepEditing) {
                Text(stringResource(R.string.c19_keep_editing))
            }
        }
    )
}

/** Toggle one field attachment in staged editor state. */
fun toggleFieldAttachment(
    attachments: List<ContactTags.FieldTag>,
    tagId: String,
    kind: String,
    value: String
): List<ContactTags.FieldTag> {
    val existing = attachments.firstOrNull {
        it.tagId == tagId && it.kind == kind &&
            TagDefs.fieldMatches(kind, it.value, value)
    }
    return if (existing != null) attachments - existing
    else attachments + ContactTags.FieldTag(tagId, kind, value.trim())
}

/**
 * When a field's value is edited, its tags follow the row. Clearing the
 * value drops that row's attachments (the tag stays selected at contact
 * level and re-attaches to the first field at Save if it is a phone/email
 * tag — the legacy migration rule).
 */
fun retargetFieldAttachments(
    attachments: List<ContactTags.FieldTag>,
    kind: String,
    oldValue: String,
    newValue: String
): List<ContactTags.FieldTag> {
    if (oldValue.isBlank()) return attachments
    return attachments.mapNotNull { attachment ->
        if (attachment.kind != kind ||
            !TagDefs.fieldMatches(kind, attachment.value, oldValue)
        ) {
            attachment
        } else if (newValue.isBlank()) {
            null
        } else {
            attachment.copy(value = newValue.trim())
        }
    }.distinctBy { TagDefs.attachmentKey(it.tagId, it.kind, it.value) }
}

/** A staged (not yet saved) tag definition, as shown in the editors. */
fun stagedTag(name: String, category: String, global: Boolean): ContactTags.Tag =
    ContactTags.Tag(
        TagDefs.encodeStaged(name, category, global),
        TagDefs.normalizeName(name),
        ContactTags.PALETTE[Math.floorMod(
            TagDefs.key(category, name).hashCode(), ContactTags.PALETTE.size
        )],
        TagDefs.normalizeCategory(category),
        local = !global
    )

/** Localised wording for a relation kind (custom keeps the user's label). */
@Composable
fun relationKindLabel(kind: String, label: String = ""): String =
    when (kind) {
        com.lephono.bisto.core.Relations.WIFE ->
            stringResource(R.string.rg_kind_wife)
        com.lephono.bisto.core.Relations.HUSBAND ->
            stringResource(R.string.rg_kind_husband)
        com.lephono.bisto.core.Relations.SPOUSE ->
            stringResource(R.string.c18_relation_spouse)
        com.lephono.bisto.core.Relations.FATHER ->
            stringResource(R.string.rg_kind_father)
        com.lephono.bisto.core.Relations.MOTHER ->
            stringResource(R.string.rg_kind_mother)
        com.lephono.bisto.core.Relations.PARENT ->
            stringResource(R.string.rg_kind_parent)
        com.lephono.bisto.core.Relations.SON ->
            stringResource(R.string.rg_kind_son)
        com.lephono.bisto.core.Relations.DAUGHTER ->
            stringResource(R.string.rg_kind_daughter)
        com.lephono.bisto.core.Relations.CHILD ->
            stringResource(R.string.rg_kind_child)
        com.lephono.bisto.core.Relations.BROTHER ->
            stringResource(R.string.rg_kind_brother)
        com.lephono.bisto.core.Relations.SISTER ->
            stringResource(R.string.rg_kind_sister)
        com.lephono.bisto.core.Relations.SIBLING ->
            stringResource(R.string.rg_kind_sibling)
        com.lephono.bisto.core.Relations.FAMILY ->
            stringResource(R.string.c18_relation_family)
        com.lephono.bisto.core.Relations.FRIEND ->
            stringResource(R.string.rg_kind_friend)
        com.lephono.bisto.core.Relations.COLLEAGUE ->
            stringResource(R.string.c18_relation_colleague)
        else -> label.ifBlank { stringResource(R.string.c18_relation_custom) }
    }

/**
 * Add-relation picker shared by create and edit (same kinds, modes and
 * custom forward/reverse wording in both). Only stages the relation via
 * [onAdd]; nothing is written until the hosting editor saves. Hidden
 * contacts stay out of the pool unless hidden contacts are unlocked.
 */
@Composable
fun RelationPickerDialog(
    allContacts: List<com.lephono.bisto.core.Contact>,
    excludeContactId: Long?,
    existing: List<com.lephono.bisto.data.ContactMeta.Relation>,
    isBlockedNumber: (String) -> Boolean = { false },
    onDismiss: () -> Unit,
    onAdd: (com.lephono.bisto.data.ContactMeta.Relation) -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var relationQuery by remember { mutableStateOf("") }
    var relationKind by remember {
        mutableStateOf(com.lephono.bisto.data.ContactMeta.Relation.FAMILY)
    }
    var relationLabel by remember { mutableStateOf("") }
    var relationMode by remember {
        mutableStateOf(com.lephono.bisto.core.Relations.MODE_RECIPROCAL)
    }
    var relationInverseLabel by remember { mutableStateOf("") }
    val hiddenKeys = remember {
        com.lephono.bisto.data.ContactMeta.hiddenKeys(context)
    }
    val unlocked = remember {
        com.lephono.bisto.data.ContactMeta.hiddenUnlocked(context)
    }
    val pool = allContacts.filter { candidate ->
        candidate.id != excludeContactId &&
            (unlocked || candidate.lookupKey !in hiddenKeys) &&
            existing.none { it.lookupKey == candidate.lookupKey } &&
            (relationQuery.isBlank() ||
                candidate.name.contains(relationQuery, ignoreCase = true) ||
                candidate.emails.any {
                    it.address.contains(relationQuery, ignoreCase = true)
                })
    }.take(30)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.c18_add_relation)) },
        text = {
            Column(
                Modifier
                    .fillMaxWidth()
.verticalScroll(rememberScrollState())
            ) {
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    com.lephono.bisto.core.Relations.KINDS.forEach { kind ->
                        FilterChip(
                            selected = relationKind == kind,
                            onClick = { relationKind = kind },
                            label = { Text(relationKindLabel(kind)) }
                        )
                    }
                }
                if (relationKind ==
                    com.lephono.bisto.data.ContactMeta.Relation.CUSTOM ||
                    relationMode ==
                    com.lephono.bisto.core.Relations.MODE_CUSTOM_RECIPROCAL
                ) {
                    OutlinedTextField(
                        value = relationLabel,
                        onValueChange = { relationLabel = it },
                        label = {
                            Text(stringResource(R.string.rg_label_forward))
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                            .padding(vertical = 6.dp)
                    )
                }
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(
                        com.lephono.bisto.core.Relations.MODE_ONEWAY to
                            R.string.rg_mode_oneway,
                        com.lephono.bisto.core.Relations.MODE_RECIPROCAL to
                            R.string.rg_mode_reciprocal,
                        com.lephono.bisto.core.Relations
                            .MODE_CUSTOM_RECIPROCAL to R.string.rg_mode_custom
                    ).forEach { (mode, label) ->
                        FilterChip(
                            selected = relationMode == mode,
                            onClick = { relationMode = mode },
                            label = { Text(stringResource(label)) }
                        )
                    }
                }
                if (relationMode ==
                    com.lephono.bisto.core.Relations.MODE_CUSTOM_RECIPROCAL ||
                    (relationMode ==
                        com.lephono.bisto.core.Relations.MODE_RECIPROCAL &&
                        relationKind ==
                        com.lephono.bisto.data.ContactMeta.Relation.CUSTOM)
                ) {
                    OutlinedTextField(
                        value = relationInverseLabel,
                        onValueChange = { relationInverseLabel = it },
                        label = {
                            Text(stringResource(R.string.rg_label_reverse))
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                            .padding(vertical = 6.dp)
                    )
                }
                OutlinedTextField(
                    value = relationQuery,
                    onValueChange = { relationQuery = it },
                    label = {
                        Text(stringResource(R.string.c18_pick_contact))
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                        .padding(vertical = 6.dp)
                )
                pool.forEach { candidate ->
                    Row(
                        modifier = Modifier.fillMaxWidth()
                            .clickable {
                                onAdd(
                                    com.lephono.bisto.data.ContactMeta
                                        .Relation(
                                            lookupKey = candidate.lookupKey,
                                            nameSnapshot = candidate.name,
                                            kind = if (relationMode ==
                                                com.lephono.bisto.core
                                                    .Relations
                                                    .MODE_CUSTOM_RECIPROCAL
                                            ) {
                                                com.lephono.bisto.data
                                                    .ContactMeta.Relation
                                                    .CUSTOM
                                            } else {
                                                relationKind
                                            },
                                            label = relationLabel.trim(),
                                            mode = relationMode,
                                            inverseLabel =
                                                relationInverseLabel.trim(),
                                            pairId = if (relationMode ==
                                                com.lephono.bisto.core
                                                    .Relations.MODE_ONEWAY
                                            ) {
                                                ""
                                            } else {
                                                java.util.UUID.randomUUID()
                                                    .toString()
                                            }
                                        )
                                )
                                onDismiss()
                            }
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            candidate.name,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.weight(1f)
                        )
                        candidate.primary?.let { primary ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    com.lephono.bisto.core.Phones
                                        .format(primary.number),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme
                                        .onSurfaceVariant
                                )
                                if (isBlockedNumber(primary.number)) {
                                    Spacer(Modifier.size(8.dp))
                                    BlockedLabel()
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.close))
            }
        }
    )
}

/** Localised title for one collapsible editor section (item 5). */
@Composable
fun editorSectionTitle(
    section: com.lephono.bisto.core.EditorSections.Section
): String = stringResource(
    when (section) {
        com.lephono.bisto.core.EditorSections.Section.PERSONAL ->
            R.string.editor_section_personal
        com.lephono.bisto.core.EditorSections.Section.PHONES ->
            R.string.editor_section_phones
        com.lephono.bisto.core.EditorSections.Section.EMAIL ->
            R.string.editor_section_email
        com.lephono.bisto.core.EditorSections.Section.WORK ->
            R.string.editor_section_work
        com.lephono.bisto.core.EditorSections.Section.ADDRESS ->
            R.string.editor_section_address
        com.lephono.bisto.core.EditorSections.Section.RELATIONSHIPS ->
            R.string.editor_section_relationships
        com.lephono.bisto.core.EditorSections.Section.TAGS_GROUPS ->
            R.string.editor_section_tags_groups
        com.lephono.bisto.core.EditorSections.Section.OTHER ->
            R.string.editor_section_other
    }
)

/**
 * One collapsible section of the Create/Edit contact form (item 5).
 * The header (title, summary of what is set inside, expand/collapse
 * indicator) is always visible and tapping it toggles only this
 * section — several can be open at once, and all start collapsed.
 * Field state is hoisted in the hosting screen, so a collapsed
 * section keeps its values and Save includes them; the body is
 * simply not composed while collapsed, which also keeps the scroll
 * position anchored at this header instead of jumping.
 */
@Composable
fun EditorSection(
    section: com.lephono.bisto.core.EditorSections.Section,
    summary: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    content: @Composable () -> Unit
) {
    val title = editorSectionTitle(section)
    SectionCard {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onToggle)
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleSmall
                )
                if (summary.isNotBlank()) {
                    Text(
                        summary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
            }
            Icon(
                lephonoActionIcon("dropdown"),
                contentDescription = stringResource(
                    if (expanded) R.string.editor_section_collapse
                    else R.string.editor_section_expand,
                    title
                ),
                modifier = Modifier
                    .size(24.dp)
                    .rotate(
                        if (expanded) 180f else 0f
                    ),
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (expanded) {
            Spacer(Modifier.size(8.dp))
            content()
        }
    }
}
