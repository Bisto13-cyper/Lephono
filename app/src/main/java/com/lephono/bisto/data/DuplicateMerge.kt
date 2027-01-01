package com.lephono.bisto.data

import android.content.Context
import android.graphics.Bitmap
import com.lephono.bisto.core.Contact
import com.lephono.bisto.core.ContactStyle
import com.lephono.bisto.core.CustomDates
import com.lephono.bisto.core.Duplicates
import com.lephono.bisto.core.Phones
import java.io.ByteArrayOutputStream

/**
 * Item 13 (1.9.28): execute one manually-previewed duplicate merge.
 *
 * Order is the safety story:
 *  1. Every chosen field is written to the keeper through the
 *     existing writers (ContactsWriter / ContactExtras) — no direct
 *     provider writes of our own.
 *  2. If the provider refuses any of those writes, the merge stops
 *     and the other contact is NOT deleted; the refusal is reported
 *     step by step ([Result.Refused]) instead of being dressed up as
 *     success. (The existing writers report refusal as `false` and
 *     swallow the provider exception, so there is no exception text
 *     to quote — the failed steps are named verbatim instead.)
 *  3. Only then is the other contact deleted through the writer.
 *     A refused delete likewise stops the merge with both contacts
 *     still present (the keeper already holds the union).
 *  4. Lephono-local data moves last, from snapshots taken before:
 *     pin/hidden, custom fields, custom dates, reminders, relations
 *     (including third parties pointing at the merged-away contact),
 *     tags + field tags, Lephono groups, tree nodes, style, photo
 *     override and call background. Nothing local is cleared from
 *     the other contact until its provider row is really gone.
 */
object DuplicateMerge {

    /** One provider write the account refused, named for the UI. */
    enum class Step {
        NAME, PHONES, EMAILS, WEBSITES, BIRTHDAY, NOTE, COMPANY,
        JOB_TITLE, DEPARTMENT, NICKNAME, ADDRESS, PHOTO, STARRED,
        SYSTEM_GROUPS, DELETE_OTHER
    }

    sealed class Result {
        /** Merged and the other contact deleted. */
        data class Merged(val keeperKey: String, val keeperName: String) :
            Result()

        /**
         * The provider refused [steps]; the other contact still
         * exists. [keeperUpdated] says the keeper already received
         * the fields that did write, so re-running the preview is
         * safe (every write is a sync/union, never a duplicate).
         */
        data class Refused(
            val steps: List<Step>,
            val keeperUpdated: Boolean
        ) : Result()
    }

    /** Everything the preview needs about both sides, loaded once. */
    data class Preview(
        val keeper: Contact,
        val other: Contact,
        val keeperExtras: ContactExtras.Extras,
        val otherExtras: ContactExtras.Extras,
        val keeperMeta: ContactMeta.Meta,
        val otherMeta: ContactMeta.Meta,
        val keeperBirthday: String,
        val otherBirthday: String
    )

    fun loadPreview(
        context: Context,
        keeper: Contact,
        other: Contact
    ): Preview {
        val keeperExtras = ContactExtras.load(context, keeper.id)
        val otherExtras = ContactExtras.load(context, other.id)
        val keeperMeta = ContactMeta.load(context, keeper.lookupKey)
        val otherMeta = ContactMeta.load(context, other.lookupKey)
        return Preview(
            keeper = keeper,
            other = other,
            keeperExtras = keeperExtras,
            otherExtras = otherExtras,
            keeperMeta = keeperMeta,
            otherMeta = otherMeta,
            keeperBirthday = keeperMeta.localBirthday
                ?: keeperExtras.birthday ?: "",
            otherBirthday = otherMeta.localBirthday
                ?: otherExtras.birthday ?: ""
        )
    }

    /**
     * Run the merge. Call on a background dispatcher (provider IO +
     * photo decode). [anniversaryTitle] localises rebuilt custom-date
     * reminder titles, as in ContactMeta.withCustomDateReminders.
     */
    suspend fun merge(
        context: Context,
        preview: Preview,
        choices: Duplicates.MergeChoices,
        anniversaryTitle: (com.lephono.bisto.core.CustomDateField) -> String
    ): Result {
        val keeper = preview.keeper
        val other = preview.other
        val keeperKey = keeper.lookupKey
        val otherKey = other.lookupKey
        if (keeperKey.isBlank() || otherKey.isBlank() ||
            keeperKey == otherKey
        ) {
            return Result.Refused(listOf(Step.DELETE_OTHER), false)
        }
        fun <T> pick(source: Duplicates.Source, keeperValue: T, otherValue: T): T =
            if (source == Duplicates.Source.OTHER) otherValue else keeperValue

        val chosenName = pick(choices.name, keeper.name, other.name)
            .trim().ifBlank { keeper.name }
        val chosenBirthday = pick(
            choices.birthday, preview.keeperBirthday, preview.otherBirthday
        ).trim()
        val refused = ArrayList<Step>()
        var keeperUpdated = false
        fun attempt(step: Step, write: () -> Boolean) {
            if (write()) keeperUpdated = true else refused.add(step)
        }

        // ---- 1. Provider writes to the keeper, existing writers only ----
        if (chosenName != keeper.name) {
            attempt(Step.NAME) {
                ContactsWriter.rename(context, keeperKey, chosenName)
            }
        }
        attempt(Step.PHONES) {
            ContactsWriter.syncPhones(
                context, keeperKey,
                Duplicates.unionPhones(
                    keeper.numbers, other.numbers, choices.keepNumbers
                ).map {
                    ContactsWriter.PhoneEntry(it.number, it.type, it.label)
                }
            )
        }
        attempt(Step.EMAILS) {
            ContactsWriter.syncEmails(
                context, keeperKey,
                Duplicates.unionEmails(
                    keeper.emails, other.emails, choices.keepEmails
                ).map {
                    ContactsWriter.EmailEntry(it.address, it.type, it.label)
                }
            )
        }
        attempt(Step.WEBSITES) {
            ContactsWriter.syncWebsites(
                context, keeperKey,
                Duplicates.unionWebsites(
                    preview.keeperExtras.websites,
                    preview.otherExtras.websites,
                    choices.keepWebsites
                )
            )
        }
        var birthdayLocal: String? = preview.keeperMeta.localBirthday
        if (chosenBirthday != preview.keeperBirthday.trim() ||
            birthdayLocal != null
        ) {
            val written = ContactExtras.setBirthday(
                context, keeperKey, chosenBirthday
            )
            if (written) {
                birthdayLocal = null
                keeperUpdated = true
            } else if (chosenBirthday.isNotBlank()) {
                // Same fallback as the detail editor: the value is
                // kept Lephono-locally, so the merge loses nothing.
                birthdayLocal = chosenBirthday
                keeperUpdated = true
            } else {
                refused.add(Step.BIRTHDAY)
            }
        }
        val chosenNote = pick(
            choices.note, preview.keeperExtras.note, preview.otherExtras.note
        )
        if (chosenNote != preview.keeperExtras.note) {
            attempt(Step.NOTE) {
                ContactExtras.setNote(context, keeperKey, chosenNote)
            }
        }
        val chosenCompany = pick(
            choices.company,
            preview.keeperExtras.company, preview.otherExtras.company
        )
        if (chosenCompany != preview.keeperExtras.company) {
            attempt(Step.COMPANY) {
                ContactExtras.setCompany(context, keeperKey, chosenCompany)
            }
        }
        val chosenJob = pick(
            choices.jobTitle,
            preview.keeperExtras.jobTitle, preview.otherExtras.jobTitle
        )
        if (chosenJob != preview.keeperExtras.jobTitle) {
            attempt(Step.JOB_TITLE) {
                ContactExtras.setJobTitle(context, keeperKey, chosenJob)
            }
        }
        val chosenDepartment = pick(
            choices.department,
            preview.keeperExtras.department, preview.otherExtras.department
        )
        if (chosenDepartment != preview.keeperExtras.department) {
            attempt(Step.DEPARTMENT) {
                ContactExtras.setDepartment(
                    context, keeperKey, chosenDepartment
                )
            }
        }
        val chosenNickname = pick(
            choices.nickname,
            preview.keeperExtras.nickname, preview.otherExtras.nickname
        )
        if (chosenNickname != preview.keeperExtras.nickname) {
            attempt(Step.NICKNAME) {
                ContactExtras.setNickname(context, keeperKey, chosenNickname)
            }
        }
        val addressFromOther =
            choices.address == Duplicates.Source.OTHER
        val chosenExtras =
            if (addressFromOther) preview.otherExtras else preview.keeperExtras
        if (addressFromOther) {
            attempt(Step.ADDRESS) {
                ContactExtras.setJobAndAddress(
                    context, keeperKey,
                    com.lephono.bisto.core.ContactProfile.JobInfo(
                        chosenJob, chosenCompany, chosenDepartment
                    ),
                    com.lephono.bisto.core.ContactProfile.AddressInfo(
                        street = chosenExtras.street,
                        city = chosenExtras.city,
                        country = chosenExtras.country,
                        postalCode = chosenExtras.postalCode,
                        formatted = chosenExtras.address
                    )
                )
            }
        }
        if (choices.photo == Duplicates.Source.OTHER &&
            !other.photoUri.isNullOrBlank() &&
            other.photoUri != keeper.photoUri
        ) {
            val jpeg = photoJpeg(context, other.photoUri)
            if (jpeg == null) {
                refused.add(Step.PHOTO)
            } else {
                attempt(Step.PHOTO) {
                    ContactExtras.setPhoto(context, keeperKey, jpeg) ||
                        ContactPhotoOverrides.store(
                            context, keeperKey, jpeg
                        ) != null
                }
            }
        }
        if (keeper.starred != (keeper.starred || other.starred)) {
            attempt(Step.STARRED) {
                ContactsWriter.setStarred(context, keeper.id, true)
            }
        }
        val systemGroups = (keeper.groupIds + other.groupIds).toSet()
        if (systemGroups != keeper.groupIds.toSet()) {
            attempt(Step.SYSTEM_GROUPS) {
                ContactsWriter.setSystemGroups(
                    context, keeperKey, systemGroups
                )
            }
        }

        if (refused.isNotEmpty()) {
            return Result.Refused(refused, keeperUpdated)
        }

        // ---- 2. Delete the other contact; refusal stops here ----
        if (!ContactsWriter.delete(context, otherKey)) {
            return Result.Refused(listOf(Step.DELETE_OTHER), keeperUpdated)
        }

        // ---- 3. Lephono-local union onto the keeper ----
        moveLocalData(
            context, preview, chosenName, chosenNote, birthdayLocal,
            anniversaryTitle
        )
        return Result.Merged(keeperKey, chosenName)
    }

    private suspend fun photoJpeg(
        context: Context,
        photoUri: String?
    ): ByteArray? {
        val bitmap = PhotoLoader.load(context, photoUri) ?: return null
        return try {
            val out = ByteArrayOutputStream()
            if (bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out)) {
                out.toByteArray().takeIf { it.isNotEmpty() }
            } else {
                null
            }
        } catch (t: Throwable) {
            null
        }
    }

    private fun moveLocalData(
        context: Context,
        preview: Preview,
        chosenName: String,
        chosenNote: String,
        birthdayLocal: String?,
        anniversaryTitle: (com.lephono.bisto.core.CustomDateField) -> String
    ) {
        val keeperKey = preview.keeper.lookupKey
        val otherKey = preview.other.lookupKey
        val keeperMeta = preview.keeperMeta
        val otherMeta = preview.otherMeta

        // Relations: keeper's + other's, retargeted off the merged
        // contact, self-edges dropped, one edge per target (the
        // keeper's own wording wins a clash).
        fun retarget(relation: ContactMeta.Relation): ContactMeta.Relation? {
            val target = if (relation.lookupKey == otherKey) {
                keeperKey
            } else {
                relation.lookupKey
            }
            if (target == keeperKey) return null
            return relation.copy(
                lookupKey = target,
                nameSnapshot = if (relation.lookupKey == otherKey) {
                    chosenName
                } else {
                    relation.nameSnapshot
                }
            )
        }
        val relations = (keeperMeta.relations + otherMeta.relations)
            .mapNotNull(::retarget)
            .distinctBy { it.lookupKey }

        // Reminders union; colliding one-shot ids are renumbered so
        // neither reminder's alarm/temp-note identity is stolen.
        // Birthday/anniversary reminders are rebuilt below from the
        // merged fields instead of unioned (one per event).
        val reminders = ArrayList<ContactMeta.Reminder>()
        val usedIds = HashSet<Long>()
        for (reminder in keeperMeta.reminders + otherMeta.reminders) {
            if (reminder.kind == ContactMeta.Reminder.KIND_ANNIVERSARY) {
                continue
            }
            var candidate = reminder
            if (candidate.id in usedIds) {
                var next = System.currentTimeMillis()
                while (next in usedIds) next++
                candidate = candidate.copy(id = next)
            }
            usedIds.add(candidate.id)
            reminders.add(candidate)
        }

        var mergedMeta = ContactMeta.Meta(
            // Hidden stays the keeper's: merging a hidden duplicate
            // into a visible contact must not hide the result, and
            // merging into a hidden keeper stays hidden.
            hidden = keeperMeta.hidden,
            customFields = (keeperMeta.customFields +
                otherMeta.customFields)
                .filter { it.label.isNotBlank() && it.value.isNotBlank() }
                .distinctBy { it.label.lowercase() to it.value },
            relations = relations,
            reminders = reminders,
            ringtoneUri = keeperMeta.ringtoneUri ?: otherMeta.ringtoneUri,
            ringtoneTitle = keeperMeta.ringtoneTitle
                ?: otherMeta.ringtoneTitle,
            contactName = chosenName,
            localBirthday = birthdayLocal,
            pinned = keeperMeta.pinned || otherMeta.pinned,
            mapLink = keeperMeta.mapLink.ifBlank { otherMeta.mapLink },
            editHistory = com.lephono.bisto.core.ContactTimeline
                .appendRecords(
                    keeperMeta.editHistory,
                    otherMeta.editHistory +
                        com.lephono.bisto.core.ContactTimeline.EditRecord(
                            atMillis = System.currentTimeMillis(),
                            field = "merged",
                            oldValue = preview.other.name,
                            newValue = chosenName
                        )
                ),
            customDates = CustomDates.union(
                keeperMeta.customDates, otherMeta.customDates
            )
        )
        mergedMeta = ContactMeta.withCustomDateReminders(
            mergedMeta, keeperKey, chosenName, anniversaryTitle
        )
        // Cancel the merged-away contact's alarms before its meta goes.
        otherMeta.reminders.forEach {
            ContactReminders.cancel(context, otherKey, it)
        }
        keeperMeta.reminders.forEach {
            ContactReminders.cancel(context, keeperKey, it)
        }
        ContactMeta.save(context, keeperKey, mergedMeta)
        mergedMeta.reminders.forEach {
            ContactReminders.schedule(context, keeperKey, chosenName, it)
        }
        // Third parties who related to the merged-away contact now
        // relate to the keeper (unless they already do).
        for ((fromKey, meta) in ContactMeta.all(context)) {
            if (fromKey == keeperKey || fromKey == otherKey) continue
            if (meta.relations.none { it.lookupKey == otherKey }) continue
            val alreadyKeeper =
                meta.relations.any { it.lookupKey == keeperKey }
            val next = meta.relations.mapNotNull { relation ->
                when {
                    relation.lookupKey != otherKey -> relation
                    alreadyKeeper -> null
                    else -> relation.copy(
                        lookupKey = keeperKey,
                        nameSnapshot = chosenName
                    )
                }
            }
            ContactMeta.save(context, fromKey, meta.copy(relations = next))
        }
        // The merged-away meta is cleared only now that the provider
        // row is gone and everything above has landed on the keeper.
        ContactMeta.save(context, otherKey, ContactMeta.Meta())

        moveTags(context, keeperKey, otherKey)
        moveGroups(context, keeperKey, otherKey)
        moveTrees(context, keeperKey, otherKey, chosenName)
        moveStyleAndMedia(context, preview, chosenNote)
    }

    private fun moveTags(context: Context, keeperKey: String, otherKey: String) {
        // Contact-local definitions of the other contact are recreated
        // on the keeper (new ids); global ids union as-is.
        val remap = HashMap<String, String>()
        for (tag in ContactTags.localFor(context, otherKey)) {
            ContactTags.createLocal(
                context, keeperKey, tag.name, tag.color, tag.category
            )?.let { remap[tag.id] = it.id }
        }
        fun mapId(id: String): String = remap[id] ?: id
        val keeperIds = ContactTags.idsFor(context, keeperKey)
        val otherIds = ContactTags.idsFor(context, otherKey).map(::mapId)
        val fieldTags = (
            ContactTags.fieldTagsFor(context, keeperKey) +
                ContactTags.fieldTagsFor(context, otherKey).map {
                    it.copy(tagId = mapId(it.tagId))
                }
            ).distinctBy {
            Triple(it.tagId, it.kind, Phones.normalize(it.value))
        }
        // setFor prunes field tags outside the assignment set, so the
        // assignments land first and the attachments right after.
        ContactTags.setFor(
            context, keeperKey,
            keeperIds + otherIds + fieldTags.map { it.tagId }
        )
        ContactTags.setFieldTags(context, keeperKey, fieldTags)
        ContactTags.setFor(context, otherKey, emptySet())
        ContactTags.setFieldTags(context, otherKey, emptyList())
    }

    private fun moveGroups(
        context: Context,
        keeperKey: String,
        otherKey: String
    ) {
        try {
            val repo = GroupsRepo(Db(context))
            for ((groupId, members) in repo.membership()) {
                if (otherKey in members) {
                    repo.setMember(groupId, keeperKey, true)
                    repo.setMember(groupId, otherKey, false)
                }
            }
        } catch (t: Throwable) {
        }
    }

    private fun moveTrees(
        context: Context,
        keeperKey: String,
        otherKey: String,
        chosenName: String
    ) {
        try {
            val workspace = TreeStore.load(
                context,
                context.getString(com.lephono.bisto.R.string.family_tree_title)
            )
            var changed = false
            val trees = workspace.trees.map { tree ->
                tree.copy(nodes = tree.nodes.mapValues { (_, node) ->
                    if (node.contactKey == otherKey) {
                        changed = true
                        node.copy(contactKey = keeperKey, name = chosenName)
                    } else {
                        node
                    }
                })
            }
            if (changed) TreeStore.save(context, workspace.copy(trees = trees))
        } catch (t: Throwable) {
        }
        // Legacy single tree: keep it from resurrecting the merged
        // contact if it is ever migrated again.
        try {
            val legacy = FamilyTreeStore.load(context)
            if (otherKey in legacy.members) {
                val members = LinkedHashMap(legacy.members)
                val moved = members.remove(otherKey)
                if (keeperKey !in members && moved != null) {
                    members[keeperKey] = moved.copy(
                        lookupKey = keeperKey, name = chosenName
                    )
                }
                val edges = legacy.edges.map { edge ->
                    edge.copy(
                        fromKey = if (edge.fromKey == otherKey) {
                            keeperKey
                        } else {
                            edge.fromKey
                        },
                        toKey = if (edge.toKey == otherKey) {
                            keeperKey
                        } else {
                            edge.toKey
                        }
                    )
                }.filter { it.fromKey != it.toKey }
                    .distinctBy { it.fromKey to it.toKey }
                FamilyTreeStore.save(
                    context,
                    legacy.copy(
                        members = members,
                        edges = edges,
                        rootKey = if (legacy.rootKey == otherKey) {
                            keeperKey
                        } else {
                            legacy.rootKey
                        }
                    )
                )
            }
        } catch (t: Throwable) {
        }
    }

    private fun moveStyleAndMedia(
        context: Context,
        preview: Preview,
        chosenNote: String
    ) {
        val keeperKey = preview.keeper.lookupKey
        val otherKey = preview.other.lookupKey
        try {
            val repo = StylesRepo(Db(context))
            val styles = repo.all()
            val keeperStyle = styles[keeperKey]
            val otherStyle = styles[otherKey]
            val base = when {
                keeperStyle != null &&
                    (keeperStyle.colour != 0 ||
                        keeperStyle.ringMode != ContactStyle.RING_DEFAULT ||
                        keeperStyle.lineSubId >= 0) -> keeperStyle
                otherStyle != null -> otherStyle.copy(lookupKey = keeperKey)
                else -> keeperStyle
            }
            if (base != null) {
                repo.put(base.copy(note = chosenNote))
            } else if (chosenNote.isNotBlank()) {
                repo.put(
                    ContactStyle(
                        keeperKey, 0, ContactStyle.RING_DEFAULT, -1, chosenNote
                    )
                )
            }
        } catch (t: Throwable) {
        }
        // Photo override / call background: only fill a gap on the
        // keeper, never overwrite the keeper's own.
        try {
            val overrides = ContactPhotoOverrides.all(context)
            if (keeperKey !in overrides && otherKey in overrides) {
                val otherUri = overrides[otherKey]
                if (otherUri == null) {
                    ContactPhotoOverrides.hide(context, keeperKey)
                }
                // A file override was already copied to the provider
                // (or refused) in the photo step when chosen; the
                // other contact's private file is cleared with it.
            }
            ContactPhotoOverrides.clear(context, otherKey)
        } catch (t: Throwable) {
        }
        try {
            val keeperBg = CallScreenPrefs.contactBackgroundPath(
                context, keeperKey
            )
            val otherBg = CallScreenPrefs.contactBackgroundPath(
                context, otherKey
            )
            if (keeperBg == null && otherBg != null) {
                CallScreenPrefs.setContactBackgroundPath(
                    context, keeperKey, otherBg
                )
            } else if (otherBg != null) {
                CallScreenPrefs.removeContactBackground(context, otherKey)
            }
        } catch (t: Throwable) {
        }
    }
}
