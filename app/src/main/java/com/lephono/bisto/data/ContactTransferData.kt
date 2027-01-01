package com.lephono.bisto.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.lephono.bisto.core.Contact
import com.lephono.bisto.core.ContactCsv
import com.lephono.bisto.core.ContactTransfer
import com.lephono.bisto.core.Group
import com.lephono.bisto.core.Phones
import com.lephono.bisto.core.TagDefs
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction

/**
 * Android side of item 8 import/export: builds the selected export in
 * each format, parses an import file (VCF / CSV / Lephono backup
 * JSON) into candidates with
 * their group and per-field tag associations, and applies a
 * confirmed selection. Duplicates follow the user's policy only:
 * skip leaves the existing contact's fields untouched, merge adds
 * what is missing and never overwrites a differing value, keep-both
 * creates a separate contact. Associations of a chosen candidate are
 * preserved (unioned) in every policy; anything a format cannot map
 * is counted as unmapped and reported, never guessed. Call off the
 * main thread.
 */
object ContactTransferData {

    data class ReadFile(
        val text: String,
        val mime: String?,
        val displayName: String?
    )

    /** Read a picked file with its provider label, for validation. */
    fun readImportFile(context: Context, uri: Uri): ReadFile {
        val bytes = context.contentResolver.openInputStream(uri)
            ?.use { it.readBytes() }
            ?: throw IllegalStateException("no input stream")
        var name: String? = null
        try {
            context.contentResolver.query(
                uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null
            )?.use { cursor ->
                if (cursor.moveToFirst()) name = cursor.getString(0)
            }
        } catch (t: Throwable) {
        }
        return ReadFile(decodeBytes(bytes), context.contentResolver.getType(uri), name)
    }

    /** Strict UTF-8 first, then Windows-1256 (Arabic Excel exports). */
    fun decodeBytes(bytes: ByteArray): String = try {
        Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes)).toString()
    } catch (t: Throwable) {
        String(bytes, charset("windows-1256"))
    }

    // ---- Export ----------------------------------------------------------

    /** Selection refs: group hide-keys + tag ids pinned to any field. */
    fun contactRefs(
        context: Context,
        contacts: List<Contact>,
        systemGroups: List<Group>,
        myGroups: List<Group>,
        membership: Map<Long, Set<String>>
    ): List<ContactTransfer.ContactRef> {
        val systemIds = systemGroups.map { it.id }.toSet()
        return contacts.map { contact ->
            val groupKeys = HashSet<String>()
            contact.groupIds.filter { it in systemIds }
                .forEach { groupKeys.add("sys:$it") }
            myGroups.filter { contact.lookupKey in membership[it.id].orEmpty() }
                .forEach { groupKeys.add("my:${it.id}") }
            ContactTransfer.ContactRef(
                key = contact.lookupKey,
                groupKeys = groupKeys,
                fieldTagIds = ContactTags.fieldTagsFor(context, contact.lookupKey)
                    .map { it.tagId }.toSet(),
                assignedTagIds = ContactTags.idsFor(context, contact.lookupKey)
            )
        }
    }

    /** Tag definitions actually carried by [contacts] (global + local). */
    fun tagOptions(
        context: Context,
        contacts: List<Contact>
    ): List<ContactTags.Tag> {
        val carried = HashSet<String>()
        contacts.forEach { contact ->
            carried.addAll(ContactTags.idsFor(context, contact.lookupKey))
            carried.addAll(
                ContactTags.fieldTagsFor(context, contact.lookupKey)
                    .map { it.tagId }
            )
        }
        val out = ArrayList<ContactTags.Tag>()
        out.addAll(ContactTags.all(context).filter { it.id in carried })
        contacts.forEach { contact ->
            out.addAll(
                ContactTags.localFor(context, contact.lookupKey)
                    .filter { it.id in carried }
            )
        }
        return out.distinctBy { it.id }
            .sortedWith(compareBy({ it.category.lowercase() }, { it.name.lowercase() }))
    }

    /** Group titles + per-field tag refs carried by one contact. */
    fun associations(
        context: Context,
        contact: Contact,
        systemGroups: List<Group>,
        myGroups: List<Group>,
        membership: Map<Long, Set<String>>
    ): Pair<List<String>, List<ContactTransfer.TagRef>> {
        val groups = ArrayList<String>()
        val systemTitles = systemGroups.associate { it.id to it.title }
        contact.groupIds.forEach { id -> systemTitles[id]?.let { groups.add(it) } }
        myGroups.filter { contact.lookupKey in membership[it.id].orEmpty() }
            .forEach { groups.add(it.title) }

        val defs = ContactTags.allForContact(context, contact.lookupKey)
            .associateBy { it.id }
        val tags = ArrayList<ContactTransfer.TagRef>()
        val pinnedIds = HashSet<String>()
        for (field in ContactTags.fieldTagsFor(context, contact.lookupKey)) {
            val def = defs[field.tagId] ?: continue
            pinnedIds.add(field.tagId)
            tags.add(
                ContactTransfer.TagRef(
                    name = def.name, category = def.category,
                    kind = field.kind, value = field.value,
                    local = def.local, sourceId = def.id
                )
            )
        }
        for (id in ContactTags.idsFor(context, contact.lookupKey)) {
            if (id in pinnedIds) continue
            val def = defs[id] ?: continue
            tags.add(
                ContactTransfer.TagRef(
                    name = def.name, category = def.category,
                    local = def.local, sourceId = def.id
                )
            )
        }
        return groups.distinctBy { it.lowercase() } to tags
    }

    /**
     * Bare-number group members in the chosen Lephono groups. Only the
     * backup-JSON export can carry them; VCF/CSV have no contact to
     * attach them to, so the UI warns with this count.
     */
    fun bareMemberCount(
        myGroups: List<Group>,
        membership: Map<Long, Set<String>>,
        selectedGroupKeys: Set<String>,
        all: Boolean
    ): Int = myGroups
        .filter { all || it.hideKey in selectedGroupKeys }
        .sumOf { group ->
            membership[group.id].orEmpty()
                .count { GroupsRepo.isNumberKey(it) }
        }

    /**
     * Export text for exactly [selected] contacts. [includeBareGroupKeys]
     * are Lephono groups whose bare-number members ride along (JSON
     * only). Format fidelity, honestly: JSON keeps lookup keys, group
     * membership incl. bare numbers, tag definitions (global/local),
     * assignments and field pins; VCF keeps groups (CATEGORIES) and
     * field pins (X-LEPHONO-*) but not local/global or bare members;
     * CSV keeps group and tag names only — category and field pin are
     * lost, so a re-import pins each tag to the first phone/email.
     */
    fun buildExport(
        context: Context,
        format: ContactTransfer.Format,
        selected: List<Contact>,
        systemGroups: List<Group>,
        myGroups: List<Group>,
        membership: Map<Long, Set<String>>,
        includeBareGroupKeys: Set<String> = emptySet()
    ): String = when (format) {
        ContactTransfer.Format.VCF -> selected.joinToString("") { contact ->
            val extras = ContactExtras.load(context, contact.id)
            val (groups, tags) = associations(
                context, contact, systemGroups, myGroups, membership
            )
            val meta = ContactMeta.load(context, contact.lookupKey)
            VCard.build(
                contact, extras.birthday, extras.websites,
                meta.customFields, extras.note,
                extras.job, extras.addressInfo(meta.mapLink),
                meta.pinned, groups, tags
            )
        }
        ContactTransfer.Format.CSV -> {
            val rows = ContactCsvTransfer.exportRows(
                context, selected, systemGroups, myGroups, membership
            ).values.toList()
            ContactCsv.build(rows, ContactCsv.EXPORT_FIELDS.toSet())
        }
        ContactTransfer.Format.BACKUP_JSON -> {
            val keys = selected.map { it.lookupKey }.toSet()
            val groups = ArrayList<Pair<String, List<String>>>()
            for (group in systemGroups) {
                val members = selected
                    .filter { group.id in it.groupIds }
                    .map { it.lookupKey }
                if (members.isNotEmpty()) groups.add(group.title to members)
            }
            for (group in myGroups) {
                val allMembers = membership[group.id].orEmpty()
                val members = allMembers.filter { member ->
                    member in keys ||
                        (group.hideKey in includeBareGroupKeys &&
                            GroupsRepo.isNumberKey(member))
                }
                if (members.isNotEmpty()) groups.add(group.title to members)
            }
            val carriedIds = HashSet<String>()
            selected.forEach { contact ->
                carriedIds.addAll(ContactTags.idsFor(context, contact.lookupKey))
                carriedIds.addAll(
                    ContactTags.fieldTagsFor(context, contact.lookupKey)
                        .map { it.tagId }
                )
            }
            val tags = Backup.BackupTags(
                global = ContactTags.all(context).filter { it.id in carriedIds },
                locals = ContactTags.locals(context)
                    .filterKeys { it in keys }
                    .mapValues { (_, defs) ->
                        defs.filter { it.id in carriedIds }
                    }
                    .filterValues { it.isNotEmpty() },
                assignments = ContactTags.assignments(context)
                    .filterKeys { it in keys },
                fieldTags = ContactTags.allFieldTags(context)
                    .filterKeys { it in keys }
            )
            Backup.exportSelectedContacts(
                contacts = selected.map { contact ->
                    // Items 2.1/6 ride the selected-contacts backup too.
                    val extra = ContactExtras.load(context, contact.id)
                    val meta = ContactMeta.load(context, contact.lookupKey)
                    Backup.BackupContact(
                        name = contact.name,
                        numbers = contact.numbers.map { it.number }
                            .filter { it.isNotBlank() },
                        starred = contact.starred,
                        lookupKey = contact.lookupKey,
                        emails = contact.emails.map { it.address }
                            .filter { it.isNotBlank() },
                        jobTitle = extra.jobTitle,
                        company = extra.company,
                        department = extra.department,
                        street = extra.street,
                        city = extra.city,
                        country = extra.country,
                        postalCode = extra.postalCode,
                        address = extra.address,
                        mapLink = meta.mapLink,
                        pinned = meta.pinned
                    )
                },
                groups = groups,
                tags = tags
            )
        }
    }

    // ---- Import plan -------------------------------------------------------

    data class ImportPlan(
        val format: ContactTransfer.Format,
        val candidates: List<ContactTransfer.Candidate>,
        val classified: List<ContactTransfer.Classified>,
        val badCount: Int = 0,
        val unknownColumns: List<String> = emptyList(),
        /** Group label-key -> members that map to no candidate. */
        val unmappedGroupCounts: Map<String, Int> = emptyMap(),
        /** Tag label-key -> attachments that map to no candidate. */
        val unmappedTagCounts: Map<String, Int> = emptyMap(),
        /** (title, bare-number members) for every group in the file. */
        val standaloneGroups: List<Pair<String, List<String>>> = emptyList(),
        val tagDefinitions: List<ContactTransfer.TagRef> = emptyList()
    ) {
        val groupTitles: List<String>
            get() = (candidates.flatMap { it.groups } +
                standaloneGroups.map { it.first })
                .distinctBy { it.lowercase() }.sortedBy { it.lowercase() }
        val tagRefs: List<ContactTransfer.TagRef>
            get() = (tagDefinitions + candidates.flatMap { it.tags })
                .distinctBy { it.labelKey }
                .sortedWith(
                    compareBy({ it.category.lowercase() }, { it.name.lowercase() })
                )
        val duplicateCount: Int
            get() = classified.count {
                it.classification != ContactTransfer.DuplicateClass.NEW
            }
    }

    private fun plan(
        format: ContactTransfer.Format,
        candidates: List<ContactTransfer.Candidate>,
        existing: List<Contact>,
        badCount: Int = 0,
        unknownColumns: List<String> = emptyList(),
        unmappedGroupCounts: Map<String, Int> = emptyMap(),
        unmappedTagCounts: Map<String, Int> = emptyMap(),
        standaloneGroups: List<Pair<String, List<String>>> = emptyList(),
        tagDefinitions: List<ContactTransfer.TagRef> = emptyList()
    ): ImportPlan = ImportPlan(
        format = format,
        candidates = candidates,
        classified = ContactTransfer.classify(
            candidates,
            existing.map { contact ->
                ContactTransfer.ExistingRef(
                    contact.lookupKey, contact.name,
                    contact.numbers.map { it.number },
                    contact.emails.map { it.address }
                )
            }
        ),
        badCount = badCount,
        unknownColumns = unknownColumns,
        unmappedGroupCounts = unmappedGroupCounts,
        unmappedTagCounts = unmappedTagCounts,
        standaloneGroups = standaloneGroups,
        tagDefinitions = tagDefinitions
    )

    /** Parse validated [text] into a preview plan; writes nothing. */
    fun parseImport(
        text: String,
        format: ContactTransfer.Format,
        existing: List<Contact>
    ): ImportPlan = when (format) {
        ContactTransfer.Format.VCF -> {
            val parsed = VCard.parse(text)
            if (parsed.isEmpty()) {
                throw IllegalStateException("no vCard contacts in file")
            }
            plan(
                format,
                parsed.mapIndexed { index, card ->
                    ContactTransfer.Candidate(
                        index = index, name = card.name,
                        numbers = card.numbers, emails = card.emails,
                        groups = card.groups, tags = card.tags,
                        birthday = card.birthday.orEmpty(),
                        note = card.note, company = card.company,
                        jobTitle = card.jobTitle,
                        address = card.address,
                        department = card.department,
                        street = card.street, city = card.city,
                        country = card.country,
                        postalCode = card.postalCode,
                        mapLink = card.mapLink, pinned = card.pinned,
                        urls = card.urls,
                        customFields = card.customFields
                            .map { it.label to it.value }
                    )
                },
                existing,
                standaloneGroups = parsed.flatMap { it.groups }
                    .distinctBy { it.lowercase() }
                    .map { it to emptyList() },
                tagDefinitions = parsed.flatMap { it.tags }
            )
        }
        ContactTransfer.Format.CSV -> {
            val parsed = ContactCsv.parse(text)
            if (parsed.rows.isEmpty() && parsed.badRows.isEmpty()) {
                throw IllegalStateException("no CSV contacts in file")
            }
            plan(
                format,
                parsed.rows.mapIndexed { index, row ->
                    // CSV carries tag names only: pin each to the first
                    // phone (else first email) on import, as the
                    // export warning says.
                    val pinKind = when {
                        row.phones.isNotEmpty() -> TagDefs.PHONE
                        row.emails.isNotEmpty() -> TagDefs.EMAIL
                        else -> null
                    }
                    val pinValue = row.phones.firstOrNull()
                        ?: row.emails.firstOrNull() ?: ""
                    ContactTransfer.Candidate(
                        index = index, name = row.name,
                        numbers = row.phones, emails = row.emails,
                        groups = row.groups,
                        tags = row.tags.map { name ->
                            ContactTransfer.TagRef(
                                name = name, kind = pinKind, value = pinValue
                            )
                        },
                        starred = row.starred, birthday = row.birthday,
                        note = row.note, company = row.company,
                        nickname = row.nickname, jobTitle = row.jobTitle,
                        address = row.address,
                        department = row.department,
                        street = row.street, city = row.city,
                        country = row.country,
                        postalCode = row.postalCode,
                        mapLink = row.mapLink, pinned = row.pinned,
                        urls = row.websites,
                        customFields = row.customFields
                    )
                },
                existing,
                badCount = parsed.badRows.size,
                unknownColumns = parsed.unknownColumns,
                standaloneGroups = parsed.rows.flatMap { it.groups }
                    .distinctBy { it.lowercase() }
                    .map { it to emptyList() },
                tagDefinitions = parsed.rows.flatMap { it.tags }
                    .distinctBy { it.lowercase() }
                    .map { ContactTransfer.TagRef(name = it) }
            )
        }
        ContactTransfer.Format.BACKUP_JSON -> {
            when (Backup.inspect(text)) {
                Backup.Inspection.OK -> fromRestored(Backup.parse(text), existing)
                Backup.Inspection.TOO_NEW ->
                    throw IllegalStateException(
                        "backup was made by a newer Lephono"
                    )
                else -> throw IllegalStateException("not a Lephono backup")
            }
        }
    }

    /**
     * Plan from a parsed backup file. Group/tag
     * associations map by source lookup key when the file carries one;
     * older files map only unambiguous bare-number members and
     * field-tag values, the rest counted unmapped per group/tag.
     */
    fun fromRestored(
        restored: Backup.Restored,
        existing: List<Contact>
    ): ImportPlan {
        val groupsByIndex = restored.contacts.indices
            .associateWith { ArrayList<String>() }
        val tagsByIndex = restored.contacts.indices
            .associateWith { ArrayList<ContactTransfer.TagRef>() }
        val indexBySourceKey = HashMap<String, Int>()
        restored.contacts.forEachIndexed { index, contact ->
            if (contact.lookupKey.isNotBlank() &&
                contact.lookupKey !in indexBySourceKey
            ) {
                indexBySourceKey[contact.lookupKey] = index
            }
        }
        fun indexByNumber(number: String): Int? {
            val normalized = Phones.normalize(number)
            val matches = restored.contacts.indices.filter { index ->
                restored.contacts[index].numbers.any {
                    Phones.normalize(it) == normalized
                }
            }
            return matches.singleOrNull()
        }
        fun indexByEmail(email: String): Int? {
            val matches = restored.contacts.indices.filter { index ->
                restored.contacts[index].emails.any {
                    it.equals(email, ignoreCase = true)
                }
            }
            return matches.singleOrNull()
        }

        val unmappedGroups = HashMap<String, Int>()
        val standalone = ArrayList<Pair<String, List<String>>>()
        for ((title, members) in restored.groups) {
            if (title.isBlank()) continue
            val bare = ArrayList<String>()
            for (member in members) {
                val number = GroupsRepo.numberFromKey(member)
                val index = indexBySourceKey[member]
                    ?: number?.let { indexByNumber(it) }
                when {
                    index != null -> groupsByIndex[index]?.add(title)
                    number != null -> bare.add(number)
                    else -> {
                        val key = ContactTransfer.groupLabelKey(title)
                        unmappedGroups[key] = (unmappedGroups[key] ?: 0) + 1
                    }
                }
            }
            standalone.add(title to bare)
        }

        val definitionsById = HashMap<String, ContactTransfer.TagRef>()
        val tagDefinitions = ArrayList<ContactTransfer.TagRef>()
        for (tag in restored.tags.global) {
            val ref = ContactTransfer.TagRef(
                tag.name, tag.category, local = false, sourceId = tag.id
            )
            definitionsById[tag.id] = ref
            tagDefinitions.add(ref)
        }
        for ((_, defs) in restored.tags.locals) {
            for (tag in defs) {
                val ref = ContactTransfer.TagRef(
                    tag.name, tag.category, local = true, sourceId = tag.id
                )
                definitionsById[tag.id] = ref
                tagDefinitions.add(ref)
            }
        }
        // Contact-local definitions belong to their contact even when
        // the assignment list is missing.
        for ((sourceKey, defs) in restored.tags.locals) {
            val index = indexBySourceKey[sourceKey] ?: continue
            defs.forEach { tag ->
                tagsByIndex[index]?.add(
                    ContactTransfer.TagRef(
                        tag.name, tag.category, local = true,
                        sourceId = tag.id
                    )
                )
            }
        }
        val unmappedTags = HashMap<String, Int>()
        fun countUnmappedTag(ref: ContactTransfer.TagRef?) {
            val key = ref?.labelKey ?: ""
            unmappedTags[key] = (unmappedTags[key] ?: 0) + 1
        }
        for ((sourceKey, ids) in restored.tags.assignments) {
            val index = indexBySourceKey[sourceKey]
            for (id in ids) {
                val ref = definitionsById[id]
                if (index == null || ref == null) {
                    countUnmappedTag(ref)
                } else {
                    tagsByIndex[index]?.add(ref)
                }
            }
        }
        for ((sourceKey, fields) in restored.tags.fieldTags) {
            for (field in fields) {
                val ref = definitionsById[field.tagId]
                val index = indexBySourceKey[sourceKey]
                    ?: if (field.kind == TagDefs.PHONE) {
                        indexByNumber(field.value)
                    } else {
                        indexByEmail(field.value)
                    }
                if (index == null || ref == null) {
                    countUnmappedTag(ref)
                } else {
                    tagsByIndex[index]?.add(
                        ref.copy(kind = field.kind, value = field.value)
                    )
                }
            }
        }

        val candidates = restored.contacts.mapIndexed { index, contact ->
            ContactTransfer.Candidate(
                index = index, name = contact.name,
                numbers = contact.numbers, emails = contact.emails,
                groups = groupsByIndex[index].orEmpty()
                    .distinctBy { it.lowercase() },
                tags = tagsByIndex[index].orEmpty().distinctBy { tag ->
                    tag.labelKey + "|" + tag.kind + "|" +
                        TagDefs.normalizeFieldValue(
                            tag.kind ?: "", tag.value
                        )
                },
                sourceKey = contact.lookupKey,
                starred = contact.starred,
                jobTitle = contact.jobTitle,
                address = contact.address,
                department = contact.department,
                street = contact.street, city = contact.city,
                country = contact.country,
                postalCode = contact.postalCode,
                mapLink = contact.mapLink, pinned = contact.pinned,
                company = contact.company
            )
        }
        return plan(
            ContactTransfer.Format.BACKUP_JSON, candidates, existing,
            unmappedGroupCounts = unmappedGroups,
            unmappedTagCounts = unmappedTags,
            standaloneGroups = standalone,
            tagDefinitions = tagDefinitions
        )
    }

    // ---- Apply -------------------------------------------------------------

    data class AssociationResult(val applied: Int, val unmapped: Int)

    data class ImportResult(
        val added: Int,
        val merged: Int,
        val skipped: Int,
        val failed: Int,
        val associationsApplied: Int,
        val associationsUnmapped: Int,
        val outcome: ContactTransfer.Outcome
    )

    /** Group/tag writing session with caches, shared by one import. */
    private class AssocSession(
        private val context: Context,
        private val systemGroups: List<Group>
    ) {
        private val groupsRepo = GroupsRepo(Db(context))
        private val myGroups = groupsRepo.all().toMutableList()
        val ensuredGroupLabels = HashSet<String>()
        val ensuredTagLabels = HashSet<String>()
        private val bareApplied = HashSet<String>()

        fun ensureGroup(
            title: String,
            bareNumbers: List<String>,
            countCreation: Boolean = true
        ): AssociationResult {
            var applied = 0
            var unmapped = 0
            val label = ContactTransfer.groupLabelKey(title)
            val system = systemGroups.firstOrNull {
                it.title.equals(title, ignoreCase = true)
            }
            if (system != null) {
                // Bare numbers cannot join a provider group.
                unmapped += bareNumbers.size
                ensuredGroupLabels.add(label)
                return AssociationResult(applied, unmapped)
            }
            var group = myGroups.firstOrNull {
                it.title.equals(title, ignoreCase = true)
            }
            if (group == null) {
                val id = groupsRepo.add(title)
                if (id <= 0) return AssociationResult(0, 1 + bareNumbers.size)
                group = Group(id, title, system = false, count = 0)
                myGroups.add(group)
            }
            if (ensuredGroupLabels.add(label) && countCreation) applied++
            for (number in bareNumbers) {
                val bareKey = label + "|" + Phones.normalize(number)
                if (bareApplied.add(bareKey)) {
                    groupsRepo.setMemberNumber(group.id, number, true)
                    applied++
                }
            }
            return AssociationResult(applied, unmapped)
        }

        fun applyToContact(
            lookupKey: String,
            rawContactId: Long?,
            groups: List<String>,
            tags: List<ContactTransfer.TagRef>,
            numbers: List<String>,
            emails: List<String>
        ): AssociationResult {
            var applied = 0
            var unmapped = 0
            for (title in groups.distinctBy { it.lowercase() }) {
                val system = systemGroups.firstOrNull {
                    it.title.equals(title, ignoreCase = true)
                }
                if (system != null) {
                    val rawId = rawContactId
                        ?: ContactsWriter.bestRawContactId(context, lookupKey)
                    if (rawId != null && ContactsWriter.addToSystemGroups(
                            context, rawId, listOf(system.id)
                        )
                    ) {
                        applied++
                        ensuredGroupLabels.add(
                            ContactTransfer.groupLabelKey(title)
                        )
                    } else {
                        unmapped++
                    }
                    continue
                }
                val ensured = ensureGroup(
                    title, emptyList(), countCreation = false
                )
                unmapped += ensured.unmapped
                val group = myGroups.firstOrNull {
                    it.title.equals(title, ignoreCase = true)
                }
                if (group == null) {
                    unmapped++
                } else {
                    groupsRepo.setMember(group.id, lookupKey, true)
                    applied++
                }
            }
            for (tag in tags) {
                val result = applyTag(lookupKey, tag, numbers, emails)
                applied += result.applied
                unmapped += result.unmapped
            }
            return AssociationResult(applied, unmapped)
        }

        fun ensureTagDefinition(
            tag: ContactTransfer.TagRef
        ): AssociationResult {
            if (tag.local) {
                // A contact-local definition with no contact to belong
                // to cannot be preserved as local.
                return AssociationResult(0, 1)
            }
            val existing = ContactTags.all(context).firstOrNull {
                TagDefs.sameDefinition(it.category, it.name, tag.category, tag.name)
            }
            if (existing != null) {
                ensuredTagLabels.add(tag.labelKey)
                return AssociationResult(0, 0)
            }
            val created = ContactTags.create(context, tag.name, category = tag.category)
            return if (created != null) {
                ensuredTagLabels.add(tag.labelKey)
                AssociationResult(1, 0)
            } else {
                AssociationResult(0, 1)
            }
        }

        private fun applyTag(
            lookupKey: String,
            tag: ContactTransfer.TagRef,
            numbers: List<String>,
            emails: List<String>
        ): AssociationResult {
            val def = if (tag.local) {
                ContactTags.localFor(context, lookupKey).firstOrNull {
                    TagDefs.sameDefinition(
                        it.category, it.name, tag.category, tag.name
                    )
                } ?: ContactTags.createLocal(
                    context, lookupKey, tag.name, category = tag.category
                )
            } else {
                ContactTags.all(context).firstOrNull {
                    TagDefs.sameDefinition(
                        it.category, it.name, tag.category, tag.name
                    )
                } ?: ContactTags.create(
                    context, tag.name, category = tag.category
                )
            } ?: return AssociationResult(0, 1)
            ensuredTagLabels.add(tag.labelKey)

            val priorFields = ContactTags.fieldTagsFor(context, lookupKey)
            val ids = ContactTags.idsFor(context, lookupKey) + def.id
            ContactTags.setFor(context, lookupKey, ids)
            // setFor prunes pins whose tag is unassigned; restore any
            // pre-existing pin rather than losing it to this import.
            if (priorFields.isNotEmpty()) {
                ContactTags.setFieldTags(context, lookupKey, priorFields)
            }

            // Per-field pin: the file's exact field when it has one,
            // else the candidate's first phone/email.
            val kind = tag.kind ?: when {
                numbers.isNotEmpty() -> TagDefs.PHONE
                emails.isNotEmpty() -> TagDefs.EMAIL
                else -> null
            }
            val value = tag.value.ifBlank {
                numbers.firstOrNull() ?: emails.firstOrNull() ?: ""
            }
            if (kind == null || value.isBlank()) {
                // Assignment preserved; no field exists to pin to.
                return AssociationResult(1, 0)
            }
            val fieldExists = if (kind == TagDefs.PHONE) {
                numbers.any {
                    TagDefs.fieldMatches(kind, it, value)
                }
            } else {
                emails.any { TagDefs.fieldMatches(kind, it, value) }
            }
            if (!fieldExists) {
                // Assignment kept, pin target absent: reported partial.
                return AssociationResult(0, 1)
            }
            val existingFields = ContactTags.fieldTagsFor(context, lookupKey)
            ContactTags.setFieldTags(
                context, lookupKey,
                existingFields + ContactTags.FieldTag(def.id, kind, value)
            )
            return AssociationResult(1, 0)
        }
    }

    /** Preserve one contact's groups/tags (used by the VCF routes). */
    fun applyAssociations(
        context: Context,
        lookupKey: String,
        rawContactId: Long?,
        groups: List<String>,
        tags: List<ContactTransfer.TagRef>,
        systemGroups: List<Group>,
        numbers: List<String>,
        emails: List<String>
    ): AssociationResult = AssocSession(context, systemGroups)
        .applyToContact(lookupKey, rawContactId, groups, tags, numbers, emails)

    private fun createCandidate(
        context: Context,
        candidate: ContactTransfer.Candidate
    ): ContactsWriter.CreatedContact? {
        val parts = candidate.name.trim().split(Regex("\\s+"))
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
                nickname = candidate.nickname,
                phones = candidate.numbers.map {
                    ContactsWriter.PhoneEntry(it)
                },
                emails = candidate.emails.map {
                    ContactsWriter.EmailEntry(it)
                },
                note = candidate.note,
                birthday = candidate.birthday,
                websites = candidate.urls,
                company = candidate.company,
                jobTitle = candidate.jobTitle,
                address = candidate.address,
                starred = candidate.starred
            )
        ) ?: return null
        val key = created.lookupKey
        if (key != null) {
            // Structured job/address parts (addFull carried only the
            // flat company/title/formatted address).
            ContactExtras.setJobAndAddress(
                context, key,
                com.lephono.bisto.core.ContactProfile.JobInfo(
                    candidate.jobTitle, candidate.company,
                    candidate.department
                ),
                com.lephono.bisto.core.ContactProfile.AddressInfo(
                    street = candidate.street, city = candidate.city,
                    country = candidate.country,
                    postalCode = candidate.postalCode,
                    mapLink = candidate.mapLink,
                    formatted = candidate.address
                )
            )
            if (candidate.customFields.isNotEmpty() ||
                candidate.pinned || candidate.mapLink.isNotBlank()
            ) {
                ContactMeta.update(context, key) { meta ->
                    meta.copy(
                        customFields = (meta.customFields +
                            candidate.customFields.map {
                                ContactMeta.CustomField(it.first, it.second)
                            }).distinctBy {
                                it.label.lowercase() to it.value
                            },
                        pinned = meta.pinned || candidate.pinned,
                        mapLink = meta.mapLink.ifBlank {
                            candidate.mapLink
                        },
                        contactName = meta.contactName.ifBlank {
                            candidate.displayName
                        }
                    )
                }
            }
        }
        return created
    }

    /** Additive merge only: fill blanks, add missing, never overwrite. */
    private fun mergeCandidate(
        context: Context,
        lookupKey: String,
        existing: Contact?,
        candidate: ContactTransfer.Candidate
    ): Boolean {
        var changed = false
        val haveNumbers = existing?.numbers.orEmpty()
            .map { Phones.normalize(it.number) }.toSet()
        for (number in candidate.numbers) {
            if (Phones.normalize(number) !in haveNumbers &&
                ContactsWriter.addNumber(context, lookupKey, number)
            ) {
                changed = true
            }
        }
        val haveEmails = existing?.emails.orEmpty()
            .map { it.address.lowercase() }.toSet()
        for (email in candidate.emails) {
            if (email.lowercase() !in haveEmails &&
                ContactsWriter.addEmail(context, lookupKey, email)
            ) {
                changed = true
            }
        }
        for (url in candidate.urls) {
            if (ContactExtras.addWebsite(context, lookupKey, url)) {
                changed = true
            }
        }
        val contactId = existing?.id
            ?: ContactsWriter.contactId(context, lookupKey)
        val extras = contactId?.let { ContactExtras.load(context, it) }
        if (extras != null) {
            if (candidate.birthday.isNotBlank() &&
                extras.birthday.isNullOrBlank() &&
                ContactExtras.setBirthday(context, lookupKey, candidate.birthday)
            ) {
                changed = true
            }
            if (candidate.company.isNotBlank() && extras.company.isBlank() &&
                ContactExtras.setCompany(context, lookupKey, candidate.company)
            ) {
                changed = true
            }
            if (candidate.nickname.isNotBlank() && extras.nickname.isBlank() &&
                ContactExtras.setNickname(context, lookupKey, candidate.nickname)
            ) {
                changed = true
            }
            if (candidate.jobTitle.isNotBlank() && extras.jobTitle.isBlank() &&
                ContactExtras.setJobTitle(context, lookupKey, candidate.jobTitle)
            ) {
                changed = true
            }
            if (candidate.address.isNotBlank() && extras.address.isBlank() &&
                ContactExtras.setAddress(context, lookupKey, candidate.address)
            ) {
                changed = true
            }
            // Structured parts fill blanks only, never overwrite.
            val mergedJob = com.lephono.bisto.core.ContactProfile.JobInfo(
                title = extras.jobTitle.ifBlank { candidate.jobTitle },
                company = extras.company.ifBlank { candidate.company },
                department = extras.department.ifBlank {
                    candidate.department
                }
            )
            val mergedAddress =
                com.lephono.bisto.core.ContactProfile.AddressInfo(
                    street = extras.street.ifBlank { candidate.street },
                    city = extras.city.ifBlank { candidate.city },
                    country = extras.country.ifBlank { candidate.country },
                    postalCode = extras.postalCode.ifBlank {
                        candidate.postalCode
                    },
                    mapLink = candidate.mapLink,
                    formatted = extras.address.ifBlank { candidate.address }
                )
            if ((mergedJob != extras.job ||
                    mergedAddress.hasStructured !=
                    extras.addressInfo().hasStructured ||
                    mergedAddress.street != extras.street ||
                    mergedAddress.city != extras.city ||
                    mergedAddress.country != extras.country ||
                    mergedAddress.postalCode != extras.postalCode) &&
                ContactExtras.setJobAndAddress(
                    context, lookupKey, mergedJob, mergedAddress
                )
            ) {
                changed = true
            }
            if (candidate.note.isNotBlank() &&
                !extras.note.contains(candidate.note)
            ) {
                val combined = listOf(extras.note, candidate.note)
                    .filter { it.isNotBlank() }.joinToString("\n")
                if (ContactExtras.setNote(context, lookupKey, combined)) {
                    changed = true
                }
            }
        }
        if (candidate.starred && existing?.starred != true &&
            contactId != null &&
            ContactsWriter.setStarred(context, contactId, true)
        ) {
            changed = true
        }
        if (candidate.customFields.isNotEmpty() || candidate.pinned ||
            candidate.mapLink.isNotBlank()
        ) {
            var customChanged = false
            ContactMeta.update(context, lookupKey) { meta ->
                val merged = (meta.customFields +
                    candidate.customFields.map {
                        ContactMeta.CustomField(it.first, it.second)
                    }).distinctBy { it.label.lowercase() to it.value }
                val next = meta.copy(
                    customFields = merged,
                    pinned = meta.pinned || candidate.pinned,
                    mapLink = meta.mapLink.ifBlank { candidate.mapLink }
                )
                customChanged = next != meta
                next
            }
            if (customChanged) changed = true
        }
        return changed
    }

    /**
     * Apply a confirmed selection. Selected groups/tags also create
     * their group/definition (and bare-number members) even when
     * every member candidate is a skipped duplicate.
     */
    fun applyImport(
        context: Context,
        plan: ImportPlan,
        selection: ContactTransfer.ImportSelection,
        policy: ContactTransfer.DuplicatePolicy,
        existing: List<Contact>,
        systemGroups: List<Group>
    ): ImportResult {
        val selectedIndices = ContactTransfer.resolveImport(
            plan.candidates, selection
        ).toSet()
        val selectedGroupLabels = if (selection.all) {
            plan.groupTitles.map { ContactTransfer.groupLabelKey(it) }.toSet()
        } else {
            selection.groupLabels
        }
        val selectedTagLabels = if (selection.all) {
            plan.tagRefs.map { it.labelKey }.toSet()
        } else {
            selection.tagLabelKeys
        }
        val session = AssocSession(context, systemGroups)
        val existingByKey = existing.associateBy { it.lookupKey }
        val classifiedByIndex = plan.classified.associateBy { it.index }
        val targetKeyByIndex = HashMap<Int, String>()
        val targetRawByIndex = HashMap<Int, Long?>()
        var added = 0
        var merged = 0
        var skipped = 0
        var failed = 0
        var associationsApplied = 0
        var associationsUnmapped = 0

        for (candidate in plan.candidates) {
            if (candidate.index !in selectedIndices) continue
            val classified = classifiedByIndex[candidate.index]
            var targetKey: String? = null
            var targetRaw: Long? = null
            var create = false
            when (classified?.classification) {
                ContactTransfer.DuplicateClass.DUPLICATE_EXISTING -> {
                    targetKey = classified.existingKey
                    when (policy) {
                        ContactTransfer.DuplicatePolicy.SKIP -> skipped++
                        ContactTransfer.DuplicatePolicy.MERGE -> {
                            val key = targetKey
                            if (key != null && mergeCandidate(
                                    context, key, existingByKey[key], candidate
                                )
                            ) {
                                merged++
                            } else {
                                skipped++
                            }
                        }
                        ContactTransfer.DuplicatePolicy.KEEP_BOTH -> {
                            targetKey = null
                            create = true
                        }
                    }
                }
                ContactTransfer.DuplicateClass.DUPLICATE_IN_FILE -> {
                    val earlier = classified.earlierIndex
                    val earlierTarget = targetKeyByIndex[earlier]
                    when {
                        policy == ContactTransfer.DuplicatePolicy.KEEP_BOTH ||
                            earlier !in selectedIndices -> create = true
                        policy == ContactTransfer.DuplicatePolicy.MERGE &&
                            earlierTarget != null -> {
                            targetKey = earlierTarget
                            targetRaw = targetRawByIndex[earlier]
                            if (mergeCandidate(
                                    context, earlierTarget,
                                    existingByKey[earlierTarget], candidate
                                )
                            ) {
                                merged++
                            } else {
                                skipped++
                            }
                        }
                        else -> {
                            skipped++
                            targetKey = earlierTarget
                            targetRaw = targetRawByIndex[earlier]
                        }
                    }
                }
                else -> create = true
            }
            if (create) {
                val created = createCandidate(context, candidate)
                if (created == null) {
                    failed++
                    continue
                }
                added++
                targetKey = created.lookupKey
                targetRaw = created.rawContactId
                if (targetKey == null) {
                    associationsUnmapped +=
                        candidate.groups.size + candidate.tags.size
                }
            }
            if (targetKey != null) {
                targetKeyByIndex[candidate.index] = targetKey
                targetRawByIndex[candidate.index] = targetRaw
                // Associations union in every policy, including a
                // skipped duplicate: its fields stay untouched, its
                // group/tag membership is what the user selected.
                val numbers = (existingByKey[targetKey]?.numbers
                    ?.map { it.number }.orEmpty() + candidate.numbers)
                    .distinctBy { Phones.normalize(it) }
                val emails = (existingByKey[targetKey]?.emails
                    ?.map { it.address }.orEmpty() + candidate.emails)
                    .distinctBy { it.lowercase() }
                val result = session.applyToContact(
                    targetKey, targetRaw, candidate.groups,
                    candidate.tags, numbers, emails
                )
                associationsApplied += result.applied
                associationsUnmapped += result.unmapped
            }
        }

        for ((title, bare) in plan.standaloneGroups) {
            if (ContactTransfer.groupLabelKey(title) !in selectedGroupLabels) {
                continue
            }
            val result = session.ensureGroup(title, bare)
            associationsApplied += result.applied
            associationsUnmapped += result.unmapped
        }
        for (tag in plan.tagDefinitions) {
            if (tag.labelKey !in selectedTagLabels) continue
            if (tag.labelKey in session.ensuredTagLabels) continue
            val result = session.ensureTagDefinition(tag)
            associationsApplied += result.applied
            associationsUnmapped += result.unmapped
        }
        associationsUnmapped += plan.unmappedGroupCounts
            .filterKeys { it in selectedGroupLabels }.values.sum()
        associationsUnmapped += plan.unmappedTagCounts
            .filterKeys { it in selectedTagLabels }.values.sum()

        val selectedTotal = selectedIndices.size +
            plan.standaloneGroups.count {
                ContactTransfer.groupLabelKey(it.first) in selectedGroupLabels
            } +
            plan.tagDefinitions.count { it.labelKey in selectedTagLabels }
        return ImportResult(
            added = added,
            merged = merged,
            skipped = skipped,
            failed = failed,
            associationsApplied = associationsApplied,
            associationsUnmapped = associationsUnmapped,
            outcome = ContactTransfer.outcome(
                selected = selectedTotal,
                added = added,
                merged = merged,
                failed = failed,
                associationsUnmapped = associationsUnmapped
            )
        )
    }
}
