package com.lephono.bisto.data

import android.content.ContentProviderOperation
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.ContactsContract

/**
 * Writes to the system contacts provider. Everything here needs WRITE_CONTACTS, and every
 * call is wrapped so a refused permission is a false / null return, never a crash.
 *
 * A new contact is written exactly like an existing one: a RawContact under the same
 * account/source the owner's contacts already live in (see [accounts] / [addFull]),
 * with the same Data rows the detail screen reads back — structured name parts, every
 * phone with its type/label, emails, photo, note, birthday, website, organisation,
 * address and group memberships. The old writer saved only the first number, under a
 * null (device-only) account, so new contacts silently differed from existing ones.
 */
object ContactsWriter {

    /** One phone row: [type] is a ContactsContract Phone TYPE_*, [label] the custom label. */
    data class PhoneEntry(
        val number: String,
        val type: Int = ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE,
        val label: String = ""
    )

    /** One email row: [type] is a ContactsContract Email TYPE_*, [label] the custom label. */
    data class EmailEntry(
        val address: String,
        val type: Int = ContactsContract.CommonDataKinds.Email.TYPE_HOME,
        val label: String = ""
    )

    /**
     * Where a raw contact lives. Both null = device-only ("local") storage, which is
     * what the old writer always used even when every existing contact was synced.
     */
    data class ContactAccount(val name: String?, val type: String?) {
        val isLocal: Boolean get() = name.isNullOrBlank() && type.isNullOrBlank()
        val label: String
            get() = when {
                // Empty for device-only: the UI shows R.string.device_only.
                isLocal -> ""
                !name.isNullOrBlank() -> name
                else -> type ?: ""
            }
    }

    /**
     * Everything the add-contact form can collect. [account] null means "same source
     * as existing contacts" (auto); pass [ContactAccount] with nulls for device-only.
     * [systemGroupIds] are provider group row ids, applied best-effort after the main
     * insert (a group from another account must not sink the whole contact).
     * Lephono's own groups are membership-by-lookup-key and are applied by the caller
     * with [CreatedContact.lookupKey].
     */
    data class NewContact(
        val givenName: String = "",
        val middleName: String = "",
        val familyName: String = "",
        val prefix: String = "",
        val suffix: String = "",
        val nickname: String = "",
        val phones: List<PhoneEntry> = emptyList(),
        val emails: List<EmailEntry> = emptyList(),
        val photoJpeg: ByteArray? = null,
        val note: String = "",
        val birthday: String = "",
        val websites: List<String> = emptyList(),
        val company: String = "",
        val jobTitle: String = "",
        val address: String = "",
        val starred: Boolean = false,
        val systemGroupIds: List<Long> = emptyList(),
        val account: ContactAccount? = null
    ) {
        /** Display name composed the way the provider would, falling back to a number/email. */
        val displayName: String
            get() = listOf(prefix, givenName, middleName, familyName, suffix)
                .map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" ")
                .ifBlank { phones.firstOrNull { it.number.isNotBlank() }?.number?.trim() ?: "" }
                .ifBlank { emails.firstOrNull { it.address.isNotBlank() }?.address?.trim() ?: "" }
    }

    data class CreatedContact(
        val rawContactId: Long,
        val contactId: Long?,
        val lookupKey: String?,
        val account: ContactAccount,
        /** True when the wanted account refused the insert and a fallback was used. */
        val usedFallbackAccount: Boolean
    )

    /**
     * Accounts existing contacts live in, most-used first. Read-only messenger and SIM
     * sources are left out: writing a full contact (photo, emails, …) to them either
     * fails outright or silently drops fields, which is the opposite of "exactly like
     * existing contacts". Device-only is included when any local contact exists.
     */
    fun accounts(context: Context): List<ContactAccount> {
        val counts = LinkedHashMap<ContactAccount, Int>()
        try {
            context.contentResolver.query(
                ContactsContract.RawContacts.CONTENT_URI,
                arrayOf(
                    ContactsContract.RawContacts.ACCOUNT_NAME,
                    ContactsContract.RawContacts.ACCOUNT_TYPE
                ),
                "${ContactsContract.RawContacts.DELETED} = 0",
                null,
                null
            )?.use { c ->
                while (c.moveToNext()) {
                    val account = ContactAccount(c.getString(0), c.getString(1))
                    if (isWritableSource(account)) {
                        counts[account] = (counts[account] ?: 0) + 1
                    }
                }
            }
        } catch (t: Throwable) {
        }
        return counts.entries
            .sortedWith(
                compareByDescending<Map.Entry<ContactAccount, Int>> { it.value }
                    .thenBy { it.key.isLocal }
            )
            .map { it.key }
    }

    /** The account a new contact should join to match existing ones, or null = local. */
    fun defaultAccount(context: Context): ContactAccount? =
        accounts(context).firstOrNull { !it.isLocal }

    private fun isWritableSource(account: ContactAccount): Boolean {
        if (account.isLocal) return true
        val type = (account.type ?: "").lowercase()
        // SIM/USIM stores hold name+number only; messenger sync adapters are read-only.
        if ("sim" in type || "usim" in type) return false
        val readOnly = listOf(
            "whatsapp", "telegram", "signal", "messenger", "facebook",
            "instagram", "viber", "imo", "skype"
        )
        return readOnly.none { it in type }
    }

    /**
     * Insert [draft] as one atomic batch. With no explicit account the candidates are
     * the existing contacts' accounts, most-used first, then device-only; a candidate
     * that refuses (read-only adapter, field it cannot store, …) falls through to the
     * next instead of losing the contact, and [CreatedContact.usedFallbackAccount]
     * says so. An explicit account is tried first, then the same fallbacks.
     */
    fun addFull(context: Context, draft: NewContact): CreatedContact? {
        if (draft.displayName.isBlank()) return null
        val existing = accounts(context)
        val candidates = ArrayList<ContactAccount>()
        draft.account?.let { candidates.add(it) }
        for (account in existing) if (account !in candidates) candidates.add(account)
        val local = ContactAccount(null, null)
        if (local !in candidates) candidates.add(local)

        candidates.forEachIndexed { index, account ->
            val created = tryInsert(context, draft, account) ?: return@forEachIndexed
            // Best-effort extras that must never sink the contact itself.
            if (draft.systemGroupIds.isNotEmpty()) {
                addToSystemGroups(context, created.rawContactId, draft.systemGroupIds)
            }
            if (draft.starred && created.contactId != null) {
                setStarred(context, created.contactId, true)
            }
            return created.copy(usedFallbackAccount = index > 0)
        }
        return null
    }

    private fun tryInsert(
        context: Context,
        draft: NewContact,
        account: ContactAccount
    ): CreatedContact? {
        return try {
            val ops = ArrayList<ContentProviderOperation>()
            val rawIndex = 0
            ops.add(
                ContentProviderOperation.newInsert(ContactsContract.RawContacts.CONTENT_URI)
                    .withValue(ContactsContract.RawContacts.ACCOUNT_TYPE, account.type)
                    .withValue(ContactsContract.RawContacts.ACCOUNT_NAME, account.name)
                    .build()
            )

            fun data(mimeType: String, fill: ContentProviderOperation.Builder.() -> Unit) {
                val builder = ContentProviderOperation
                    .newInsert(ContactsContract.Data.CONTENT_URI)
                    .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, rawIndex)
                    .withValue(ContactsContract.Data.MIMETYPE, mimeType)
                builder.fill()
                ops.add(builder.build())
            }

            data(ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE) {
                withValue(
                    ContactsContract.CommonDataKinds.StructuredName.DISPLAY_NAME,
                    draft.displayName
                )
                if (draft.givenName.isNotBlank()) withValue(
                    ContactsContract.CommonDataKinds.StructuredName.GIVEN_NAME,
                    draft.givenName.trim()
                )
                if (draft.middleName.isNotBlank()) withValue(
                    ContactsContract.CommonDataKinds.StructuredName.MIDDLE_NAME,
                    draft.middleName.trim()
                )
                if (draft.familyName.isNotBlank()) withValue(
                    ContactsContract.CommonDataKinds.StructuredName.FAMILY_NAME,
                    draft.familyName.trim()
                )
                if (draft.prefix.isNotBlank()) withValue(
                    ContactsContract.CommonDataKinds.StructuredName.PREFIX,
                    draft.prefix.trim()
                )
                if (draft.suffix.isNotBlank()) withValue(
                    ContactsContract.CommonDataKinds.StructuredName.SUFFIX,
                    draft.suffix.trim()
                )
            }

            if (draft.nickname.isNotBlank()) {
                data(ContactsContract.CommonDataKinds.Nickname.CONTENT_ITEM_TYPE) {
                    withValue(
                        ContactsContract.CommonDataKinds.Nickname.NAME,
                        draft.nickname.trim()
                    )
                }
            }

            draft.phones.filter { it.number.isNotBlank() }.forEachIndexed { i, phone ->
                data(ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE) {
                    withValue(
                        ContactsContract.CommonDataKinds.Phone.NUMBER,
                        phone.number.trim()
                    )
                    withValue(ContactsContract.CommonDataKinds.Phone.TYPE, phone.type)
                    if (phone.label.isNotBlank()) withValue(
                        ContactsContract.CommonDataKinds.Phone.LABEL,
                        phone.label.trim()
                    )
                    if (i == 0) {
                        withValue(ContactsContract.Data.IS_PRIMARY, 1)
                        withValue(ContactsContract.Data.IS_SUPER_PRIMARY, 1)
                    }
                }
            }

            draft.emails.filter { it.address.isNotBlank() }.forEachIndexed { i, email ->
                data(ContactsContract.CommonDataKinds.Email.CONTENT_ITEM_TYPE) {
                    withValue(
                        ContactsContract.CommonDataKinds.Email.ADDRESS,
                        email.address.trim()
                    )
                    withValue(ContactsContract.CommonDataKinds.Email.TYPE, email.type)
                    if (email.label.isNotBlank()) withValue(
                        ContactsContract.CommonDataKinds.Email.LABEL,
                        email.label.trim()
                    )
                    if (i == 0) withValue(ContactsContract.Data.IS_PRIMARY, 1)
                }
            }

            draft.photoJpeg?.takeIf { it.isNotEmpty() }?.let { jpeg ->
                data(ContactsContract.CommonDataKinds.Photo.CONTENT_ITEM_TYPE) {
                    withValue(ContactsContract.CommonDataKinds.Photo.PHOTO, jpeg)
                }
            }

            if (draft.note.isNotBlank()) {
                data(ContactsContract.CommonDataKinds.Note.CONTENT_ITEM_TYPE) {
                    withValue(
                        ContactsContract.CommonDataKinds.Note.NOTE,
                        draft.note.trim()
                    )
                }
            }

            if (draft.birthday.isNotBlank()) {
                data(ContactsContract.CommonDataKinds.Event.CONTENT_ITEM_TYPE) {
                    withValue(
                        ContactsContract.CommonDataKinds.Event.TYPE,
                        ContactsContract.CommonDataKinds.Event.TYPE_BIRTHDAY
                    )
                    withValue(
                        ContactsContract.CommonDataKinds.Event.START_DATE,
                        draft.birthday.trim()
                    )
                }
            }

            for (site in draft.websites.filter { it.isNotBlank() }) {
                data(ContactsContract.CommonDataKinds.Website.CONTENT_ITEM_TYPE) {
                    withValue(ContactsContract.CommonDataKinds.Website.URL, site.trim())
                    withValue(
                        ContactsContract.CommonDataKinds.Website.TYPE,
                        ContactsContract.CommonDataKinds.Website.TYPE_HOMEPAGE
                    )
                }
            }

            if (draft.company.isNotBlank() || draft.jobTitle.isNotBlank()) {
                data(ContactsContract.CommonDataKinds.Organization.CONTENT_ITEM_TYPE) {
                    if (draft.company.isNotBlank()) withValue(
                        ContactsContract.CommonDataKinds.Organization.COMPANY,
                        draft.company.trim()
                    )
                    if (draft.jobTitle.isNotBlank()) withValue(
                        ContactsContract.CommonDataKinds.Organization.TITLE,
                        draft.jobTitle.trim()
                    )
                    withValue(
                        ContactsContract.CommonDataKinds.Organization.TYPE,
                        ContactsContract.CommonDataKinds.Organization.TYPE_WORK
                    )
                }
            }

            if (draft.address.isNotBlank()) {
                data(ContactsContract.CommonDataKinds.StructuredPostal.CONTENT_ITEM_TYPE) {
                    withValue(
                        ContactsContract.CommonDataKinds.StructuredPostal.FORMATTED_ADDRESS,
                        draft.address.trim()
                    )
                    withValue(
                        ContactsContract.CommonDataKinds.StructuredPostal.TYPE,
                        ContactsContract.CommonDataKinds.StructuredPostal.TYPE_HOME
                    )
                }
            }

            val results = context.contentResolver.applyBatch(ContactsContract.AUTHORITY, ops)
            val rawUri = results.firstOrNull()?.uri ?: return null
            val rawId = rawUri.lastPathSegment?.toLongOrNull() ?: return null
            val (contactId, lookupKey) = contactIdAndLookup(context, rawId)
            CreatedContact(rawId, contactId, lookupKey, account, usedFallbackAccount = false)
        } catch (t: Throwable) {
            null
        }
    }

    private fun contactIdAndLookup(context: Context, rawId: Long): Pair<Long?, String?> {
        var contactId: Long? = null
        try {
            context.contentResolver.query(
                ContactsContract.RawContacts.CONTENT_URI,
                arrayOf(ContactsContract.RawContacts.CONTACT_ID),
                "${ContactsContract.RawContacts._ID} = ?",
                arrayOf(rawId.toString()),
                null
            )?.use { c -> if (c.moveToFirst() && !c.isNull(0)) contactId = c.getLong(0) }
        } catch (t: Throwable) {
        }
        var lookupKey: String? = null
        val id = contactId
        if (id != null) {
            try {
                context.contentResolver.query(
                    ContactsContract.Contacts.CONTENT_URI,
                    arrayOf(ContactsContract.Contacts.LOOKUP_KEY),
                    "${ContactsContract.Contacts._ID} = ?",
                    arrayOf(id.toString()),
                    null
                )?.use { c -> if (c.moveToFirst()) lookupKey = c.getString(0) }
            } catch (t: Throwable) {
            }
        }
        return contactId to lookupKey
    }

    /** GroupMembership rows, one batch; failures (foreign-account group) are ignored. */
    fun addToSystemGroups(context: Context, rawContactId: Long, groupIds: List<Long>): Boolean {
        return try {
            val ops = ArrayList<ContentProviderOperation>()
            for (groupId in groupIds.distinct()) {
                ops.add(
                    ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                        .withValue(ContactsContract.Data.RAW_CONTACT_ID, rawContactId)
                        .withValue(
                            ContactsContract.Data.MIMETYPE,
                            ContactsContract.CommonDataKinds.GroupMembership.CONTENT_ITEM_TYPE
                        )
                        .withValue(
                            ContactsContract.CommonDataKinds.GroupMembership.GROUP_ROW_ID,
                            groupId
                        )
                        .build()
                )
            }
            context.contentResolver.applyBatch(ContactsContract.AUTHORITY, ops)
            true
        } catch (t: Throwable) {
            false
        }
    }

    fun setStarred(context: Context, contactId: Long, starred: Boolean): Boolean {
        return try {
            val uri = Uri.withAppendedPath(
                ContactsContract.Contacts.CONTENT_URI, contactId.toString()
            )
            val values = ContentValues().apply {
                put(ContactsContract.Contacts.STARRED, if (starred) 1 else 0)
            }
            context.contentResolver.update(uri, values, null, null) > 0
        } catch (t: Throwable) {
            false
        }
    }

    /**
     * Simple name+number insert kept for undo / import / save-from-Recent callers.
     * Now goes through [addFull], so it lands in the same account as existing
     * contacts instead of always device-only.
     */
    fun add(context: Context, name: String, number: String): Boolean {
        val parts = name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        val draft = NewContact(
            givenName = parts.firstOrNull() ?: name.trim(),
            familyName = parts.drop(1).joinToString(" "),
            phones = if (number.isBlank()) emptyList() else listOf(PhoneEntry(number.trim()))
        )
        return addFull(context, draft) != null
    }

    fun rename(context: Context, lookupKey: String, newName: String): Boolean {
        return try {
            val rawId = rawContactId(context, lookupKey) ?: return false
            val values = ContentValues().apply {
                put(ContactsContract.CommonDataKinds.StructuredName.DISPLAY_NAME, newName)
                put(ContactsContract.CommonDataKinds.StructuredName.GIVEN_NAME, newName)
            }
            val updated = context.contentResolver.update(
                ContactsContract.Data.CONTENT_URI,
                values,
                "${ContactsContract.Data.RAW_CONTACT_ID} = ? AND ${ContactsContract.Data.MIMETYPE} = ?",
                arrayOf(
                    rawId.toString(),
                    ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE
                )
            )
            updated > 0
        } catch (t: Throwable) {
            false
        }
    }

    fun addNumber(
        context: Context,
        lookupKey: String,
        number: String,
        type: Int = ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE,
        label: String = ""
    ): Boolean {
        return try {
            val rawId = rawContactId(context, lookupKey) ?: return false
            val values = ContentValues().apply {
                put(ContactsContract.Data.RAW_CONTACT_ID, rawId)
                put(
                    ContactsContract.Data.MIMETYPE,
                    ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE
                )
                put(ContactsContract.CommonDataKinds.Phone.NUMBER, number)
                put(ContactsContract.CommonDataKinds.Phone.TYPE, type)
                if (label.isNotBlank()) {
                    put(ContactsContract.CommonDataKinds.Phone.LABEL, label)
                }
            }
            context.contentResolver.insert(ContactsContract.Data.CONTENT_URI, values) != null
        } catch (t: Throwable) {
            false
        }
    }

    fun addEmail(
        context: Context,
        lookupKey: String,
        address: String,
        type: Int = ContactsContract.CommonDataKinds.Email.TYPE_HOME,
        label: String = ""
    ): Boolean {
        return try {
            val rawId = rawContactId(context, lookupKey) ?: return false
            val values = ContentValues().apply {
                put(ContactsContract.Data.RAW_CONTACT_ID, rawId)
                put(
                    ContactsContract.Data.MIMETYPE,
                    ContactsContract.CommonDataKinds.Email.CONTENT_ITEM_TYPE
                )
                put(ContactsContract.CommonDataKinds.Email.ADDRESS, address.trim())
                put(ContactsContract.CommonDataKinds.Email.TYPE, type)
                if (label.isNotBlank()) {
                    put(ContactsContract.CommonDataKinds.Email.LABEL, label)
                }
            }
            context.contentResolver.insert(ContactsContract.Data.CONTENT_URI, values) != null
        } catch (t: Throwable) {
            false
        }
    }

    fun deleteEmail(context: Context, lookupKey: String, address: String): Boolean {
        return try {
            val rawId = rawContactId(context, lookupKey) ?: return false
            context.contentResolver.delete(
                ContactsContract.Data.CONTENT_URI,
                "${ContactsContract.Data.RAW_CONTACT_ID} = ? AND " +
                    "${ContactsContract.Data.MIMETYPE} = ? AND " +
                    "${ContactsContract.CommonDataKinds.Email.ADDRESS} = ?",
                arrayOf(
                    rawId.toString(),
                    ContactsContract.CommonDataKinds.Email.CONTENT_ITEM_TYPE,
                    address
                )
            ) > 0
        } catch (t: Throwable) {
            false
        }
    }

    /**
     * Per-contact ringtone on the provider row (CUSTOM_RINGTONE), so the
     * system dialer honours it too. Null/blank clears back to the default.
     * A copy also lives in ContactMeta, since some sync adapters drop it.
     */
    fun setCustomRingtone(context: Context, contactId: Long, uri: String?): Boolean {
        return try {
            val contactUri = Uri.withAppendedPath(
                ContactsContract.Contacts.CONTENT_URI, contactId.toString()
            )
            val values = ContentValues().apply {
                if (uri.isNullOrBlank()) {
                    putNull(ContactsContract.Contacts.CUSTOM_RINGTONE)
                } else {
                    put(ContactsContract.Contacts.CUSTOM_RINGTONE, uri)
                }
            }
            context.contentResolver.update(contactUri, values, null, null) > 0
        } catch (t: Throwable) {
            false
        }
    }

    fun delete(context: Context, lookupKey: String): Boolean {
        return try {
            val uri = Uri.withAppendedPath(
                ContactsContract.Contacts.CONTENT_LOOKUP_URI, lookupKey
            )
            context.contentResolver.delete(uri, null, null) > 0
        } catch (t: Throwable) {
            false
        }
    }

    fun rawContactId(context: Context, lookupKey: String): Long? {
        val uri = Uri.withAppendedPath(
            ContactsContract.Contacts.CONTENT_LOOKUP_URI, lookupKey
        )
        context.contentResolver.query(
            uri, arrayOf(ContactsContract.Contacts._ID), null, null, null
        )?.use { c ->
            if (!c.moveToFirst()) return null
            val contactId = c.getLong(0)
            context.contentResolver.query(
                ContactsContract.RawContacts.CONTENT_URI,
                arrayOf(ContactsContract.RawContacts._ID),
                "${ContactsContract.RawContacts.CONTACT_ID} = ?",
                arrayOf(contactId.toString()),
                null
            )?.use { r ->
                if (r.moveToFirst()) return r.getLong(0)
            }
        }
        return null
    }
}
