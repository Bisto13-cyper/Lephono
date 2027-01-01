package com.lephono.bisto.data

import android.content.Context
import com.lephono.bisto.core.Contact
import com.lephono.bisto.core.ContactCsv
import com.lephono.bisto.core.Group
import com.lephono.bisto.core.Phones
import com.lephono.bisto.core.TagDefs

/**
 * Android side of CSV contact transfer (Batch A): builds export rows from
 * the provider + Lephono extras, and executes the preview decisions
 * (create / merge chosen fields / keep both / delete row). Merges only
 * ever add or explicitly replace the fields the user ticked; existing
 * numbers, emails and values are never deleted. Call on a background
 * dispatcher.
 */
object ContactCsvTransfer {

    data class Result(
        val added: Int,
        val merged: Int,
        val skipped: Int,
        val failed: Int
    )

    /** Full CSV row for every contact in [contacts], keyed by lookup key. */
    fun exportRows(
        context: Context,
        contacts: List<Contact>,
        systemGroups: List<Group>,
        myGroups: List<Group>,
        membership: Map<Long, Set<String>>
    ): Map<String, ContactCsv.Row> {
        val systemTitles = systemGroups.associate { it.id to it.title }
        val out = LinkedHashMap<String, ContactCsv.Row>()
        for (contact in contacts) {
            val extras = ContactExtras.load(context, contact.id)
            val meta = ContactMeta.load(context, contact.lookupKey)
            val groups = ArrayList<String>()
            for (id in contact.groupIds) {
                systemTitles[id]?.let { groups.add(it) }
            }
            for (group in myGroups) {
                if (contact.lookupKey in membership[group.id].orEmpty()) {
                    groups.add(group.title)
                }
            }
            out[contact.lookupKey] = ContactCsv.Row(
                name = contact.name,
                nickname = extras.nickname,
                phones = contact.numbers.map { it.number },
                emails = contact.emails.map { it.address },
                birthday = extras.birthday?.takeIf { it.isNotBlank() }
                    ?: meta.localBirthday.orEmpty(),
                company = extras.company,
                jobTitle = extras.jobTitle,
                department = extras.department,
                address = extras.address,
                street = extras.street, city = extras.city,
                country = extras.country,
                postalCode = extras.postalCode,
                mapLink = meta.mapLink, pinned = meta.pinned,
                note = extras.note,
                websites = extras.websites,
                groups = groups.distinctBy { it.lowercase() },
                tags = ContactTags.tagsFor(context, contact.lookupKey)
                    .map { it.name }
                    .distinctBy { it.lowercase() },
                starred = contact.starred,
                customFields = meta.customFields.map { it.label to it.value }
            )
        }
        return out
    }

    /** A merge target: an existing contact or one created by this import. */
    private class Target(
        val key: String,
        var contactId: Long?,
        var row: ContactCsv.Row
    )

    fun importDecisions(
        context: Context,
        existingContacts: List<Contact>,
        systemGroups: List<Group>,
        myGroups: List<Group>,
        membership: Map<Long, Set<String>>,
        decisions: List<ContactCsv.Decision>
    ): Result {
        val groupsRepo = GroupsRepo(Db(context))
        // Working copies so groups/tags created mid-import are reused and
        // later rows merge against up-to-date values.
        val lephonoGroups = groupsRepo.all().toMutableList()
        val workingMembership = membership
            .mapValues { it.value.toMutableSet() }.toMutableMap()

        val existingRows = exportRows(
            context, existingContacts, systemGroups, myGroups, membership
        )
        val targetsByKey = HashMap<String, Target>()
        for (contact in existingContacts) {
            val row = existingRows[contact.lookupKey] ?: continue
            targetsByKey[contact.lookupKey] =
                Target(contact.lookupKey, contact.id, row)
        }
        val targetsByRow = HashMap<Int, Target>()

        var added = 0
        var merged = 0
        var skipped = 0
        var failed = 0

        fun applyGroups(
            key: String,
            rawContactId: Long?,
            names: List<String>
        ): Boolean {
            var changed = false
            for (name in names) {
                val system = systemGroups.firstOrNull {
                    it.title.equals(name, ignoreCase = true)
                }
                if (system != null) {
                    val rawId = rawContactId
                        ?: ContactsWriter.bestRawContactId(context, key)
                    if (rawId != null && ContactsWriter.addToSystemGroups(
                            context, rawId, listOf(system.id)
                        )
                    ) {
                        changed = true
                    }
                    continue
                }
                var group = lephonoGroups.firstOrNull {
                    it.title.equals(name, ignoreCase = true)
                }
                if (group == null) {
                    val id = groupsRepo.add(name)
                    if (id <= 0) continue
                    group = Group(id, name, system = false, count = 0)
                    lephonoGroups.add(group)
                }
                val members = workingMembership.getOrPut(group.id) {
                    HashSet()
                }
                if (members.add(key)) {
                    groupsRepo.setMember(group.id, key, true)
                    changed = true
                }
            }
            return changed
        }

        fun applyTags(
            key: String,
            names: List<String>,
            phones: List<String> = emptyList(),
            emails: List<String> = emptyList()
        ): Boolean {
            if (names.isEmpty()) return false
            val existingIds = ContactTags.idsFor(context, key)
            val priorFields = ContactTags.fieldTagsFor(context, key)
            val ids = existingIds.toMutableSet()
            val resolved = ArrayList<ContactTags.Tag>()
            for (name in names) {
                val tag = ContactTags.all(context).firstOrNull {
                    it.name.equals(name, ignoreCase = true) &&
                        it.category.equals(TagDefs.GENERAL, ignoreCase = true)
                } ?: ContactTags.all(context).firstOrNull {
                    it.name.equals(name, ignoreCase = true)
                } ?: ContactTags.create(context, name)
                if (tag != null) {
                    ids.add(tag.id)
                    resolved.add(tag)
                }
            }
            // CSV carries tag names only (no category, no field pin):
            // pin each to the first phone, else first email, so the
            // per-field model holds instead of a bare assignment.
            val pinKind = when {
                phones.isNotEmpty() -> TagDefs.PHONE
                emails.isNotEmpty() -> TagDefs.EMAIL
                else -> null
            }
            val pinValue = phones.firstOrNull() ?: emails.firstOrNull()
            val newFields = if (pinKind != null && pinValue != null) {
                resolved.map {
                    ContactTags.FieldTag(it.id, pinKind, pinValue)
                }
            } else {
                emptyList()
            }
            val fieldsChanged = newFields.any { field ->
                priorFields.none {
                    TagDefs.attachmentKey(it.tagId, it.kind, it.value) ==
                        TagDefs.attachmentKey(
                            field.tagId, field.kind, field.value
                        )
                }
            }
            if (ids == existingIds && !fieldsChanged) return false
            ContactTags.setFor(context, key, ids)
            ContactTags.setFieldTags(
                context, key, priorFields + newFields
            )
            return true
        }

        fun applyCustomFields(
            key: String,
            fields: List<Pair<String, String>>,
            contactName: String
        ): Boolean {
            if (fields.isEmpty()) return false
            var changed = false
            ContactMeta.update(context, key) { meta ->
                val mergedFields = (meta.customFields +
                    fields.map { ContactMeta.CustomField(it.first, it.second) })
                    .distinctBy { it.label.lowercase() to it.value }
                changed = mergedFields.size != meta.customFields.size
                meta.copy(
                    customFields = mergedFields,
                    contactName = meta.contactName.ifBlank { contactName }
                )
            }
            return changed
        }

        fun create(row: ContactCsv.Row): Target? {
            val parts = row.name.trim().split(Regex("\\s+"))
                .filter { it.isNotEmpty() }
            val created = ContactsWriter.addFull(
                context,
                ContactsWriter.NewContact(
                    givenName = parts.firstOrNull() ?: "",
                    middleName = if (parts.size > 2) {
                        parts.subList(1, parts.size - 1).joinToString(" ")
                    } else {
                        ""
                    },
                    familyName = if (parts.size > 1) parts.last() else "",
                    nickname = row.nickname,
                    phones = row.phones.map { ContactsWriter.PhoneEntry(it) },
                    emails = row.emails.map { ContactsWriter.EmailEntry(it) },
                    note = row.note,
                    birthday = row.birthday,
                    websites = row.websites,
                    company = row.company,
                    jobTitle = row.jobTitle,
                    address = row.address,
                    starred = row.starred
                )
            ) ?: return null
            val key = created.lookupKey ?: return Target(
                // Created but unkeyed: counts as added; groups/tags/custom
                // fields cannot attach without a lookup key.
                key = "",
                contactId = created.contactId,
                row = row
            )
            ContactExtras.setJobAndAddress(
                context, key,
                com.lephono.bisto.core.ContactProfile.JobInfo(
                    row.jobTitle, row.company, row.department
                ),
                com.lephono.bisto.core.ContactProfile.AddressInfo(
                    street = row.street, city = row.city,
                    country = row.country, postalCode = row.postalCode,
                    mapLink = row.mapLink, formatted = row.address
                )
            )
            if (row.pinned || row.mapLink.isNotBlank()) {
                ContactMeta.update(context, key) { meta ->
                    meta.copy(
                        pinned = meta.pinned || row.pinned,
                        mapLink = meta.mapLink.ifBlank { row.mapLink },
                        contactName = meta.contactName.ifBlank {
                            row.displayName
                        }
                    )
                }
            }
            applyCustomFields(key, row.customFields, row.displayName)
            applyGroups(key, created.rawContactId, row.groups)
            applyTags(key, row.tags, row.phones, row.emails)
            return Target(key, created.contactId, row)
        }

        fun merge(
            target: Target,
            row: ContactCsv.Row,
            fields: Set<ContactCsv.Field>
        ): Boolean {
            val key = target.key
            if (key.isBlank() || fields.isEmpty()) return false
            val existing = target.row
            var changed = false
            var updated = existing

            if (ContactCsv.Field.NAME in fields &&
                row.name.isNotBlank() && row.name != existing.name &&
                ContactsWriter.rename(context, key, row.name)
            ) {
                changed = true
                updated = updated.copy(name = row.name)
            }
            if (ContactCsv.Field.NICKNAME in fields &&
                row.nickname.isNotBlank() &&
                ContactExtras.setNickname(context, key, row.nickname)
            ) {
                changed = true
                updated = updated.copy(nickname = row.nickname)
            }
            if (ContactCsv.Field.PHONES in fields) {
                val have = existing.phones
                    .map { Phones.normalize(it) }.toMutableSet()
                for (number in row.phones) {
                    if (Phones.normalize(number) !in have &&
                        ContactsWriter.addNumber(context, key, number)
                    ) {
                        have.add(Phones.normalize(number))
                        changed = true
                        updated = updated.copy(
                            phones = updated.phones + number
                        )
                    }
                }
            }
            if (ContactCsv.Field.EMAILS in fields) {
                val have = existing.emails
                    .map { it.lowercase() }.toMutableSet()
                for (email in row.emails) {
                    if (email.lowercase() !in have &&
                        ContactsWriter.addEmail(context, key, email)
                    ) {
                        have.add(email.lowercase())
                        changed = true
                        updated = updated.copy(
                            emails = updated.emails + email
                        )
                    }
                }
            }
            if (ContactCsv.Field.BIRTHDAY in fields &&
                row.birthday.isNotBlank() && row.birthday != existing.birthday
            ) {
                val ok = ContactExtras.setBirthday(context, key, row.birthday)
                if (!ok) {
                    // Provider refused (read-only account): keep it
                    // Lephono-locally, exactly like the editor does.
                    ContactMeta.update(context, key) {
                        it.copy(localBirthday = row.birthday)
                    }
                }
                changed = true
                updated = updated.copy(birthday = row.birthday)
            }
            if (ContactCsv.Field.COMPANY in fields &&
                row.company.isNotBlank() &&
                ContactExtras.setCompany(context, key, row.company)
            ) {
                changed = true
                updated = updated.copy(company = row.company)
            }
            if (ContactCsv.Field.JOB_TITLE in fields &&
                row.jobTitle.isNotBlank() &&
                ContactExtras.setJobTitle(context, key, row.jobTitle)
            ) {
                changed = true
                updated = updated.copy(jobTitle = row.jobTitle)
            }
            if (ContactCsv.Field.ADDRESS in fields &&
                row.address.isNotBlank() &&
                ContactExtras.setAddress(context, key, row.address)
            ) {
                changed = true
                updated = updated.copy(address = row.address)
            }
            // 1.9.28 structured parts: each applied only when its
            // field was ticked for this merge.
            val structuredFields = setOf(
                ContactCsv.Field.DEPARTMENT, ContactCsv.Field.STREET,
                ContactCsv.Field.CITY, ContactCsv.Field.COUNTRY,
                ContactCsv.Field.POSTAL_CODE
            )
            if (fields.any { it in structuredFields }) {
                val job = com.lephono.bisto.core.ContactProfile.JobInfo(
                    title = updated.jobTitle,
                    company = updated.company,
                    department = if (
                        ContactCsv.Field.DEPARTMENT in fields
                    ) {
                        row.department
                    } else {
                        updated.department
                    }
                )
                val address =
                    com.lephono.bisto.core.ContactProfile.AddressInfo(
                        street = if (ContactCsv.Field.STREET in fields) {
                            row.street
                        } else {
                            updated.street
                        },
                        city = if (ContactCsv.Field.CITY in fields) {
                            row.city
                        } else {
                            updated.city
                        },
                        country = if (ContactCsv.Field.COUNTRY in fields) {
                            row.country
                        } else {
                            updated.country
                        },
                        postalCode = if (
                            ContactCsv.Field.POSTAL_CODE in fields
                        ) {
                            row.postalCode
                        } else {
                            updated.postalCode
                        },
                        mapLink = updated.mapLink,
                        formatted = updated.address
                    )
                if (ContactExtras.setJobAndAddress(
                        context, key, job, address
                    )
                ) {
                    changed = true
                    updated = updated.copy(
                        department = job.department,
                        street = address.street, city = address.city,
                        country = address.country,
                        postalCode = address.postalCode,
                        address = address.displayText()
                            .ifBlank { updated.address }
                    )
                }
            }
            if ((ContactCsv.Field.MAP_LINK in fields &&
                    row.mapLink.isNotBlank()) ||
                (ContactCsv.Field.PINNED in fields && row.pinned)
            ) {
                var metaChanged = false
                ContactMeta.update(context, key) { meta ->
                    val next = meta.copy(
                        mapLink = if (
                            ContactCsv.Field.MAP_LINK in fields &&
                            row.mapLink.isNotBlank()
                        ) {
                            row.mapLink
                        } else {
                            meta.mapLink
                        },
                        pinned = meta.pinned ||
                            (ContactCsv.Field.PINNED in fields && row.pinned)
                    )
                    metaChanged = next != meta
                    next
                }
                if (metaChanged) {
                    changed = true
                    updated = updated.copy(
                        mapLink = if (
                            ContactCsv.Field.MAP_LINK in fields &&
                            row.mapLink.isNotBlank()
                        ) {
                            row.mapLink
                        } else {
                            updated.mapLink
                        },
                        pinned = updated.pinned ||
                            (ContactCsv.Field.PINNED in fields && row.pinned)
                    )
                }
            }
            if (ContactCsv.Field.NOTE in fields &&
                row.note.isNotBlank() && !existing.note.contains(row.note)
            ) {
                // Append, never replace: the existing note survives.
                val combined = listOf(existing.note, row.note)
                    .filter { it.isNotBlank() }.joinToString("\n")
                if (ContactExtras.setNote(context, key, combined)) {
                    changed = true
                    updated = updated.copy(note = combined)
                }
            }
            if (ContactCsv.Field.WEBSITES in fields) {
                for (url in row.websites) {
                    if (url !in existing.websites &&
                        ContactExtras.addWebsite(context, key, url)
                    ) {
                        changed = true
                        updated = updated.copy(
                            websites = updated.websites + url
                        )
                    }
                }
            }
            if (ContactCsv.Field.GROUPS in fields &&
                applyGroups(key, null, row.groups)
            ) {
                changed = true
                updated = updated.copy(
                    groups = (updated.groups + row.groups)
                        .distinctBy { it.lowercase() }
                )
            }
            if (ContactCsv.Field.TAGS in fields &&
                applyTags(
                    key, row.tags,
                    updated.phones, updated.emails
                )
            ) {
                changed = true
                updated = updated.copy(
                    tags = (updated.tags + row.tags)
                        .distinctBy { it.lowercase() }
                )
            }
            if (ContactCsv.Field.STARRED in fields &&
                row.starred && !existing.starred
            ) {
                val id = target.contactId
                    ?: ContactsWriter.contactId(context, key)
                if (id != null &&
                    ContactsWriter.setStarred(context, id, true)
                ) {
                    target.contactId = id
                    changed = true
                    updated = updated.copy(starred = true)
                }
            }
            if (ContactCsv.Field.CUSTOM_FIELDS in fields &&
                applyCustomFields(key, row.customFields, existing.displayName)
            ) {
                changed = true
                updated = updated.copy(
                    customFields = (updated.customFields + row.customFields)
                        .distinct()
                )
            }
            target.row = updated
            return changed
        }

        for (decision in decisions) {
            val row = decision.row
            if (!decision.selected) {
                skipped++
                continue
            }
            val duplicate = decision.duplicate
            when {
                duplicate == null ||
                    decision.action == ContactCsv.DuplicateAction.KEEP_BOTH -> {
                    val target = create(row)
                    if (target == null) {
                        failed++
                    } else {
                        added++
                        targetsByRow[row.rowNumber] = target
                        if (target.key.isNotBlank()) {
                            targetsByKey[target.key] = target
                        }
                    }
                }
                decision.action == ContactCsv.DuplicateAction.DELETE_ROW -> {
                    // Delete the imported row only; existing data untouched.
                    skipped++
                }
                else -> {
                    val target = duplicate.existingKey
                        ?.let { targetsByKey[it] }
                        ?: targetsByRow[duplicate.earlierRowNumber]
                    if (target == null) {
                        // The duplicate target vanished (deleted since the
                        // preview, or its row was not imported): import as
                        // new rather than losing the row.
                        val created = create(row)
                        if (created == null) {
                            failed++
                        } else {
                            added++
                            targetsByRow[row.rowNumber] = created
                            if (created.key.isNotBlank()) {
                                targetsByKey[created.key] = created
                            }
                        }
                    } else if (merge(target, row, decision.mergeFields)) {
                        merged++
                        targetsByRow[row.rowNumber] = target
                    } else {
                        skipped++
                    }
                }
            }
        }
        return Result(added, merged, skipped, failed)
    }
}
