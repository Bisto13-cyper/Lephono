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
        /** Item 2.1: Organization department (optional). */
        val department: String = "",
        /** Legacy/formatted address text; structured parts below win. */
        val address: String = "",
        // Item 2.1 structured address parts, every one optional.
        val street: String = "",
        val city: String = "",
        val country: String = "",
        val postalCode: String = "",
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

            if (draft.company.isNotBlank() || draft.jobTitle.isNotBlank() ||
                draft.department.isNotBlank()
            ) {
                data(ContactsContract.CommonDataKinds.Organization.CONTENT_ITEM_TYPE) {
                    if (draft.company.isNotBlank()) withValue(
                        ContactsContract.CommonDataKinds.Organization.COMPANY,
                        draft.company.trim()
                    )
                    if (draft.jobTitle.isNotBlank()) withValue(
                        ContactsContract.CommonDataKinds.Organization.TITLE,
                        draft.jobTitle.trim()
                    )
                    if (draft.department.isNotBlank()) withValue(
                        ContactsContract.CommonDataKinds.Organization.DEPARTMENT,
                        draft.department.trim()
                    )
                    withValue(
                        ContactsContract.CommonDataKinds.Organization.TYPE,
                        ContactsContract.CommonDataKinds.Organization.TYPE_WORK
                    )
                }
            }

            val postal = com.lephono.bisto.core.ContactProfile.AddressInfo(
                street = draft.street, city = draft.city,
                country = draft.country, postalCode = draft.postalCode,
                formatted = draft.address
            ).normalized()
            if (postal.hasStructured || postal.formatted.isNotBlank()) {
                data(ContactsContract.CommonDataKinds.StructuredPostal.CONTENT_ITEM_TYPE) {
                    withValue(
                        ContactsContract.CommonDataKinds.StructuredPostal.FORMATTED_ADDRESS,
                        postal.displayText()
                    )
                    if (postal.street.isNotBlank()) withValue(
                        ContactsContract.CommonDataKinds.StructuredPostal.STREET,
                        postal.street
                    )
                    if (postal.city.isNotBlank()) withValue(
                        ContactsContract.CommonDataKinds.StructuredPostal.CITY,
                        postal.city
                    )
                    if (postal.country.isNotBlank()) withValue(
                        ContactsContract.CommonDataKinds.StructuredPostal.COUNTRY,
                        postal.country
                    )
                    if (postal.postalCode.isNotBlank()) withValue(
                        ContactsContract.CommonDataKinds.StructuredPostal.POSTCODE,
                        postal.postalCode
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

    /**
     * Rename on every raw contact that will take it. The old version wrote
     * only the first raw contact, which for an aggregated old device contact
     * is often a read-only messenger/SIM row, so the rename silently failed.
     */
    fun rename(context: Context, lookupKey: String, newName: String): Boolean {
        val clean = newName.trim()
        if (clean.isBlank()) return false
        var ok = false
        for (raw in rawContacts(context, lookupKey)) {
            try {
                val values = ContentValues().apply {
                    put(
                        ContactsContract.CommonDataKinds.StructuredName.DISPLAY_NAME,
                        clean
                    )
                    put(
                        ContactsContract.CommonDataKinds.StructuredName.GIVEN_NAME,
                        clean
                    )
                }
                val updated = context.contentResolver.update(
                    ContactsContract.Data.CONTENT_URI,
                    values,
                    "${ContactsContract.Data.RAW_CONTACT_ID} = ? AND " +
                        "${ContactsContract.Data.MIMETYPE} = ?",
                    arrayOf(
                        raw.id.toString(),
                        ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE
                    )
                )
                if (updated > 0) ok = true
            } catch (t: Throwable) {
            }
        }
        if (!ok) {
            // No structured-name row anywhere (number-only raw contact):
            // insert one on the most writable raw contact.
            val rawId = bestRawContactId(context, lookupKey) ?: return false
            try {
                val values = ContentValues().apply {
                    put(ContactsContract.Data.RAW_CONTACT_ID, rawId)
                    put(
                        ContactsContract.Data.MIMETYPE,
                        ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE
                    )
                    put(
                        ContactsContract.CommonDataKinds.StructuredName.DISPLAY_NAME,
                        clean
                    )
                    put(
                        ContactsContract.CommonDataKinds.StructuredName.GIVEN_NAME,
                        clean
                    )
                }
                ok = context.contentResolver.insert(
                    ContactsContract.Data.CONTENT_URI, values
                ) != null
            } catch (t: Throwable) {
            }
        }
        return ok
    }

    fun addNumber(
        context: Context,
        lookupKey: String,
        number: String,
        type: Int = ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE,
        label: String = ""
    ): Boolean {
        return try {
            val rawId = bestRawContactId(context, lookupKey) ?: return false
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
            val rawId = bestRawContactId(context, lookupKey) ?: return false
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
            val rawId = bestRawContactId(context, lookupKey) ?: return false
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


    /** One raw contact behind an aggregated contact. */
    data class RawInfo(
        val id: Long,
        val accountName: String?,
        val accountType: String?,
        val writable: Boolean
    )

    /** Aggregated contact id for [lookupKey], or null when it cannot be found. */
    fun contactId(context: Context, lookupKey: String): Long? {
        return try {
            val uri = Uri.withAppendedPath(
                ContactsContract.Contacts.CONTENT_LOOKUP_URI, lookupKey
            )
            context.contentResolver.query(
                uri, arrayOf(ContactsContract.Contacts._ID), null, null, null
            )?.use { c -> if (c.moveToFirst()) c.getLong(0) else null }
        } catch (t: Throwable) {
            null
        }
    }

    /**
     * Every raw contact behind [lookupKey], writable sources first. Editing
     * must try these in order: the first raw contact of an old aggregated
     * contact is frequently a read-only messenger/SIM row, and writing only
     * there (the old behaviour) made the whole contact look uneditable.
     */
    fun rawContacts(context: Context, lookupKey: String): List<RawInfo> {
        val id = contactId(context, lookupKey) ?: return emptyList()
        val out = ArrayList<RawInfo>()
        try {
            context.contentResolver.query(
                ContactsContract.RawContacts.CONTENT_URI,
                arrayOf(
                    ContactsContract.RawContacts._ID,
                    ContactsContract.RawContacts.ACCOUNT_NAME,
                    ContactsContract.RawContacts.ACCOUNT_TYPE
                ),
                "${ContactsContract.RawContacts.CONTACT_ID} = ? AND " +
                    "${ContactsContract.RawContacts.DELETED} = 0",
                arrayOf(id.toString()),
                null
            )?.use { c ->
                while (c.moveToNext()) {
                    val account = ContactAccount(c.getString(1), c.getString(2))
                    out.add(
                        RawInfo(
                            c.getLong(0), account.name, account.type,
                            isWritableSource(account)
                        )
                    )
                }
            }
        } catch (t: Throwable) {
        }
        return out.sortedWith(
            compareByDescending<RawInfo> { it.writable }.thenBy { it.id }
        )
    }

    /** The raw contact most likely to accept a write, or null when none exists. */
    fun bestRawContactId(context: Context, lookupKey: String): Long? =
        rawContacts(context, lookupKey).firstOrNull()?.id
            ?: rawContactId(context, lookupKey)

    private data class DataRow(
        val id: Long,
        val rawId: Long,
        val value: String,
        val type: Int,
        val label: String
    )

    private fun dataRows(
        context: Context,
        lookupKey: String,
        mimeType: String,
        valueColumn: String,
        typeColumn: String?,
        labelColumn: String?
    ): List<DataRow> {
        val id = contactId(context, lookupKey) ?: return emptyList()
        val projection = arrayOf(
            ContactsContract.Data._ID,
            ContactsContract.Data.RAW_CONTACT_ID,
            valueColumn,
            typeColumn ?: ContactsContract.Data.DATA2,
            labelColumn ?: ContactsContract.Data.DATA3
        )
        val out = ArrayList<DataRow>()
        try {
            context.contentResolver.query(
                ContactsContract.Data.CONTENT_URI,
                projection,
                "${ContactsContract.Data.CONTACT_ID} = ? AND " +
                    "${ContactsContract.Data.MIMETYPE} = ?",
                arrayOf(id.toString(), mimeType),
                null
            )?.use { c ->
                while (c.moveToNext()) {
                    out.add(
                        DataRow(
                            id = c.getLong(0),
                            rawId = c.getLong(1),
                            value = c.getString(2)?.trim().orEmpty(),
                            type = if (c.isNull(3)) 0 else c.getInt(3),
                            label = c.getString(4)?.trim().orEmpty()
                        )
                    )
                }
            }
        } catch (t: Throwable) {
        }
        return out
    }

    private fun deleteDataRow(context: Context, rowId: Long): Boolean = try {
        val uri = Uri.withAppendedPath(
            ContactsContract.Data.CONTENT_URI, rowId.toString()
        )
        context.contentResolver.delete(uri, null, null) > 0
    } catch (t: Throwable) {
        false
    }

    private fun insertDataRow(
        context: Context,
        lookupKey: String,
        mimeType: String,
        fill: ContentValues.() -> Unit
    ): Boolean {
        // Try writable raw contacts first, then the rest: an account that
        // refuses one field must not sink the whole staged save.
        for (raw in rawContacts(context, lookupKey)) {
            try {
                val values = ContentValues().apply {
                    put(ContactsContract.Data.RAW_CONTACT_ID, raw.id)
                    put(ContactsContract.Data.MIMETYPE, mimeType)
                    fill()
                }
                if (context.contentResolver.insert(
                        ContactsContract.Data.CONTENT_URI, values
                    ) != null
                ) {
                    return true
                }
            } catch (t: Throwable) {
            }
        }
        return false
    }

    /**
     * Make the provider's phone rows match [desired] (staged editing): rows
     * that did not change are left untouched on whichever raw contact holds
     * them, removed rows are deleted one by one, new rows are inserted on
     * the most writable raw contact. False when some change was refused.
     */
    fun syncPhones(
        context: Context,
        lookupKey: String,
        desired: List<PhoneEntry>
    ): Boolean {
        val want = desired
            .map {
                PhoneEntry(
                    it.number.trim(), it.type,
                    if (it.type == ContactsContract.CommonDataKinds.Phone.TYPE_CUSTOM) {
                        it.label.trim()
                    } else {
                        ""
                    }
                )
            }
            .filter { it.number.isNotBlank() }
            .distinct()
        val existing = dataRows(
            context, lookupKey,
            ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE,
            ContactsContract.CommonDataKinds.Phone.NUMBER,
            ContactsContract.CommonDataKinds.Phone.TYPE,
            ContactsContract.CommonDataKinds.Phone.LABEL
        ).filter { it.value.isNotBlank() }
        var ok = true
        val matched = HashSet<Long>()
        val toInsert = ArrayList<PhoneEntry>()
        for (entry in want) {
            val row = existing.firstOrNull { candidate ->
                candidate.id !in matched &&
                    candidate.value == entry.number &&
                    candidate.type == entry.type &&
                    (entry.type !=
                        ContactsContract.CommonDataKinds.Phone.TYPE_CUSTOM ||
                        candidate.label == entry.label)
            }
            if (row == null) toInsert.add(entry) else matched.add(row.id)
        }
        for (row in existing) {
            if (row.id !in matched && !deleteDataRow(context, row.id)) ok = false
        }
        for (entry in toInsert) {
            val inserted = insertDataRow(
                context, lookupKey,
                ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE
            ) {
                put(ContactsContract.CommonDataKinds.Phone.NUMBER, entry.number)
                put(ContactsContract.CommonDataKinds.Phone.TYPE, entry.type)
                if (entry.label.isNotBlank()) {
                    put(ContactsContract.CommonDataKinds.Phone.LABEL, entry.label)
                }
            }
            if (!inserted) ok = false
        }
        return ok
    }

    /** Email twin of [syncPhones]. */
    fun syncEmails(
        context: Context,
        lookupKey: String,
        desired: List<EmailEntry>
    ): Boolean {
        val want = desired
            .map {
                EmailEntry(
                    it.address.trim(), it.type,
                    if (it.type == ContactsContract.CommonDataKinds.Email.TYPE_CUSTOM) {
                        it.label.trim()
                    } else {
                        ""
                    }
                )
            }
            .filter { it.address.isNotBlank() }
            .distinctBy { Triple(it.address.lowercase(), it.type, it.label) }
        val existing = dataRows(
            context, lookupKey,
            ContactsContract.CommonDataKinds.Email.CONTENT_ITEM_TYPE,
            ContactsContract.CommonDataKinds.Email.ADDRESS,
            ContactsContract.CommonDataKinds.Email.TYPE,
            ContactsContract.CommonDataKinds.Email.LABEL
        ).filter { it.value.isNotBlank() }
        var ok = true
        val matched = HashSet<Long>()
        val toInsert = ArrayList<EmailEntry>()
        for (entry in want) {
            val row = existing.firstOrNull { candidate ->
                candidate.id !in matched &&
                    candidate.value.equals(entry.address, ignoreCase = true) &&
                    candidate.type == entry.type &&
                    (entry.type !=
                        ContactsContract.CommonDataKinds.Email.TYPE_CUSTOM ||
                        candidate.label == entry.label)
            }
            if (row == null) toInsert.add(entry) else matched.add(row.id)
        }
        for (row in existing) {
            if (row.id !in matched && !deleteDataRow(context, row.id)) ok = false
        }
        for (entry in toInsert) {
            val inserted = insertDataRow(
                context, lookupKey,
                ContactsContract.CommonDataKinds.Email.CONTENT_ITEM_TYPE
            ) {
                put(ContactsContract.CommonDataKinds.Email.ADDRESS, entry.address)
                put(ContactsContract.CommonDataKinds.Email.TYPE, entry.type)
                if (entry.label.isNotBlank()) {
                    put(ContactsContract.CommonDataKinds.Email.LABEL, entry.label)
                }
            }
            if (!inserted) ok = false
        }
        return ok
    }

    /** Website twin of [syncPhones] (links are plain URL rows). */
    fun syncWebsites(
        context: Context,
        lookupKey: String,
        desired: List<String>
    ): Boolean {
        val want = desired.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        val existing = dataRows(
            context, lookupKey,
            ContactsContract.CommonDataKinds.Website.CONTENT_ITEM_TYPE,
            ContactsContract.CommonDataKinds.Website.URL,
            ContactsContract.CommonDataKinds.Website.TYPE,
            null
        ).filter { it.value.isNotBlank() }
        var ok = true
        val matched = HashSet<Long>()
        val toInsert = ArrayList<String>()
        for (url in want) {
            val row = existing.firstOrNull {
                it.id !in matched && it.value == url
            }
            if (row == null) toInsert.add(url) else matched.add(row.id)
        }
        for (row in existing) {
            if (row.id !in matched && !deleteDataRow(context, row.id)) ok = false
        }
        for (url in toInsert) {
            val inserted = insertDataRow(
                context, lookupKey,
                ContactsContract.CommonDataKinds.Website.CONTENT_ITEM_TYPE
            ) {
                put(ContactsContract.CommonDataKinds.Website.URL, url)
                put(
                    ContactsContract.CommonDataKinds.Website.TYPE,
                    ContactsContract.CommonDataKinds.Website.TYPE_HOMEPAGE
                )
            }
            if (!inserted) ok = false
        }
        return ok
    }

    /**
     * Make system-group membership match [desiredGroupIds]: membership rows
     * for other groups are deleted, missing ones inserted on the most
     * writable raw contact. A group from a foreign account may refuse; that
     * is reported, not fatal to the rest of the save.
     */
    fun setSystemGroups(
        context: Context,
        lookupKey: String,
        desiredGroupIds: Set<Long>
    ): Boolean {
        val id = contactId(context, lookupKey) ?: return desiredGroupIds.isEmpty()
        val existing = ArrayList<Pair<Long, Long>>() // row id to group id
        try {
            context.contentResolver.query(
                ContactsContract.Data.CONTENT_URI,
                arrayOf(
                    ContactsContract.Data._ID,
                    ContactsContract.CommonDataKinds.GroupMembership.GROUP_ROW_ID
                ),
                "${ContactsContract.Data.CONTACT_ID} = ? AND " +
                    "${ContactsContract.Data.MIMETYPE} = ?",
                arrayOf(
                    id.toString(),
                    ContactsContract.CommonDataKinds.GroupMembership.CONTENT_ITEM_TYPE
                ),
                null
            )?.use { c ->
                while (c.moveToNext()) {
                    if (!c.isNull(1)) existing.add(c.getLong(0) to c.getLong(1))
                }
            }
        } catch (t: Throwable) {
        }
        var ok = true
        val have = existing.map { it.second }.toSet()
        for ((rowId, groupId) in existing) {
            if (groupId !in desiredGroupIds && !deleteDataRow(context, rowId)) {
                ok = false
            }
        }
        for (groupId in desiredGroupIds - have) {
            val inserted = insertDataRow(
                context, lookupKey,
                ContactsContract.CommonDataKinds.GroupMembership.CONTENT_ITEM_TYPE
            ) {
                put(
                    ContactsContract.CommonDataKinds.GroupMembership.GROUP_ROW_ID,
                    groupId
                )
            }
            if (!inserted) ok = false
        }
        return ok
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
