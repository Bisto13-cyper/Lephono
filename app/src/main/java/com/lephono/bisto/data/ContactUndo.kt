package com.lephono.bisto.data

import android.content.Context
import android.net.Uri
import com.lephono.bisto.core.Contact
import com.lephono.bisto.core.ContactStyle

/**
 * 1.9.28 item 4: undoing a contact delete restores the contact AND its
 * Lephono-local data, not just name + primary number.
 *
 * Before this, delete kept `name to primaryNumber` and explicitly
 * cleared the pin, so undo lost: every other number/email, starred,
 * birthday/nickname/note/websites, job/address, photo, the pin,
 * ContactMeta (hidden, custom fields, relations, reminders, ringtone,
 * local birthday, map link, edit history), the per-contact style
 * (colour/ring mode/line/note), tag assignments + contact-local tags +
 * field tags, Lephono group membership, and the local photo override
 * (or its hide tombstone).
 *
 * [capture] snapshots all of that BEFORE the provider delete (local
 * stores are keyed by the old lookup key, which dies with the contact);
 * [restore] re-creates the contact through [ContactsWriter.addFull]
 * and re-applies every local piece onto the NEW lookup key. Relations
 * pointing at other contacts keep their targets; other contacts'
 * relations pointing at the deleted contact are not rewritten (their
 * stored lookup key is stale after undo — same limitation as a backup
 * restore onto a new device).
 */
object ContactUndo {

    data class Snapshot(
        val contact: Contact,
        val extras: ContactExtras.Extras,
        val meta: ContactMeta.Meta,
        val style: ContactStyle?,
        val tagIds: Set<String>,
        val localTags: List<ContactTags.Tag>,
        val fieldTags: List<ContactTags.FieldTag>,
        /** Lephono group ids the contact belonged to. */
        val groupIds: List<Long>,
        /** Photo override file bytes; null = none or hide tombstone. */
        val photoOverrideJpeg: ByteArray?,
        val photoHidden: Boolean,
        /** Provider photo bytes when there is no local override. */
        val providerPhotoJpeg: ByteArray?
    ) {
        // ByteArray fields: identity equality is fine for a one-shot
        // undo snapshot held in UI state.
        override fun equals(other: Any?): Boolean = this === other
        override fun hashCode(): Int = System.identityHashCode(this)
    }

    /** Snapshot [contact] and all its local data. Call before delete. */
    fun capture(context: Context, contact: Contact): Snapshot {
        val app = context.applicationContext
        val key = contact.lookupKey
        val overrides = try {
            ContactPhotoOverrides.all(app)
        } catch (t: Throwable) {
            emptyMap()
        }
        val overrideUri = overrides[key]
        val photoHidden = overrides.containsKey(key) && overrideUri == null
        return Snapshot(
            contact = contact,
            extras = try {
                ContactExtras.load(app, contact.id)
            } catch (t: Throwable) {
                ContactExtras.Extras(null, emptyList())
            },
            meta = try {
                ContactMeta.load(app, key)
            } catch (t: Throwable) {
                ContactMeta.Meta()
            },
            style = try {
                StylesRepo(Db(app)).all()[key]
            } catch (t: Throwable) {
                null
            },
            tagIds = try {
                ContactTags.idsFor(app, key)
            } catch (t: Throwable) {
                emptySet()
            },
            localTags = try {
                ContactTags.localFor(app, key)
            } catch (t: Throwable) {
                emptyList()
            },
            fieldTags = try {
                ContactTags.fieldTagsFor(app, key)
            } catch (t: Throwable) {
                emptyList()
            },
            groupIds = try {
                GroupsRepo(Db(app)).membership()
                    .filterValues { key in it }.keys.toList()
            } catch (t: Throwable) {
                emptyList()
            },
            photoOverrideJpeg = overrideUri?.let { readBytes(app, it) },
            photoHidden = photoHidden,
            providerPhotoJpeg = if (overrideUri == null && !photoHidden) {
                contact.photoUri?.let { readBytes(app, it) }
            } else {
                null
            }
        )
    }

    /**
     * Re-create the contact and re-apply its local data (pin included)
     * onto the new lookup key. Returns the new lookup key, or null
     * when the provider refused the insert (nothing local is applied
     * then, so no ghost meta is left behind).
     */
    fun restore(context: Context, snapshot: Snapshot): String? {
        val app = context.applicationContext
        val contact = snapshot.contact
        val extras = snapshot.extras
        val parts = contact.name.trim().split(Regex("\\s+"))
            .filter { it.isNotEmpty() }
        val created = ContactsWriter.addFull(
            app,
            ContactsWriter.NewContact(
                givenName = parts.firstOrNull() ?: contact.name.trim(),
                familyName = parts.drop(1).joinToString(" "),
                nickname = extras.nickname,
                phones = contact.numbers.map {
                    ContactsWriter.PhoneEntry(it.number, it.type, it.label)
                },
                emails = contact.emails.map {
                    ContactsWriter.EmailEntry(it.address, it.type, it.label)
                },
                photoJpeg = snapshot.providerPhotoJpeg,
                note = extras.note,
                birthday = extras.birthday.orEmpty(),
                websites = extras.websites,
                company = extras.company,
                jobTitle = extras.jobTitle,
                department = extras.department,
                address = extras.address,
                street = extras.street,
                city = extras.city,
                country = extras.country,
                postalCode = extras.postalCode,
                starred = contact.starred,
                systemGroupIds = contact.groupIds
            )
        ) ?: return null
        val newKey = created.lookupKey ?: return null

        // Local meta wholesale: pin, hidden, custom fields, relations,
        // reminders, ringtone, local birthday, map link, edit history.
        try {
            ContactMeta.save(
                app, newKey,
                snapshot.meta.copy(
                    contactName = snapshot.meta.contactName
                        .ifBlank { contact.name }
                )
            )
            if (snapshot.meta.reminders.isNotEmpty()) {
                ContactReminders.rescheduleAll(app)
            }
        } catch (t: Throwable) {
        }
        try {
            snapshot.style?.let {
                StylesRepo(Db(app)).put(it.copy(lookupKey = newKey))
            }
        } catch (t: Throwable) {
        }
        try {
            if (snapshot.localTags.isNotEmpty() ||
                snapshot.tagIds.isNotEmpty() ||
                snapshot.fieldTags.isNotEmpty()
            ) {
                // importAll recreates local tag definitions under the
                // new key and merges assignments/field tags.
                ContactTags.importAll(
                    app,
                    global = emptyList(),
                    locals = mapOf(newKey to snapshot.localTags),
                    assignments = mapOf(newKey to snapshot.tagIds),
                    fieldTags = mapOf(newKey to snapshot.fieldTags)
                )
            }
        } catch (t: Throwable) {
        }
        try {
            val groupsRepo = GroupsRepo(Db(app))
            for (groupId in snapshot.groupIds) {
                groupsRepo.setMember(groupId, newKey, true)
            }
        } catch (t: Throwable) {
        }
        try {
            when {
                snapshot.photoOverrideJpeg != null ->
                    ContactPhotoOverrides.store(
                        app, newKey, snapshot.photoOverrideJpeg
                    )
                snapshot.photoHidden ->
                    ContactPhotoOverrides.hide(app, newKey)
            }
        } catch (t: Throwable) {
        }
        if (!contact.customRingtone.isNullOrBlank() &&
            created.contactId != null
        ) {
            try {
                ContactsWriter.setCustomRingtone(
                    app, created.contactId, contact.customRingtone
                )
            } catch (t: Throwable) {
            }
        }
        return newKey
    }

    private fun readBytes(context: Context, uri: String): ByteArray? =
        try {
            context.contentResolver.openInputStream(Uri.parse(uri))
                ?.use { it.readBytes() }
                ?.takeIf { it.isNotEmpty() }
        } catch (t: Throwable) {
            null
        }
}
