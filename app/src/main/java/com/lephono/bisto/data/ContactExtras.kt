package com.lephono.bisto.data

import android.content.ContentValues
import android.content.Context
import android.provider.CallLog
import android.provider.ContactsContract
import android.provider.Telephony
import com.lephono.bisto.core.Contact
import com.lephono.bisto.core.Phones

/**
 * The fields the provider does hold: a birthday (Event, TYPE_BIRTHDAY) and links
 * (Website). Read on the contact screen, written back through Data rows.
 */
object ContactExtras {

    data class Extras(
        val birthday: String?,
        val websites: List<String>,
        val note: String = "",
        val company: String = "",
        val jobTitle: String = "",
        /** Provider formatted address (legacy single-field address). */
        val address: String = "",
        val nickname: String = "",
        // 1.9.26 item 2.1: structured Job/Address parts, all optional.
        // Department is Organization.DEPARTMENT; street/city/country/
        // postal are the StructuredPostal columns beside the formatted
        // address. The map link is Lephono-local (ContactMeta.mapLink).
        val department: String = "",
        val street: String = "",
        val city: String = "",
        val country: String = "",
        val postalCode: String = ""
    ) {
        val job: com.lephono.bisto.core.ContactProfile.JobInfo
            get() = com.lephono.bisto.core.ContactProfile.JobInfo(
                jobTitle, company, department
            )

        fun addressInfo(mapLink: String = "") =
            com.lephono.bisto.core.ContactProfile.AddressInfo(
                street = street, city = city, country = country,
                postalCode = postalCode, mapLink = mapLink,
                formatted = address
            )
    }

    /** One row of the detail-screen interaction timeline. */
    data class HistoryItem(
        val kind: Int,
        val date: Long,
        val title: String,
        val body: String
    ) {
        companion object {
            const val KIND_CALL = 0
            const val KIND_SMS_IN = 1
            const val KIND_SMS_OUT = 2
            const val KIND_NOTE = 3
        }
    }

    fun load(context: Context, contactId: Long): Extras {
        var birthday: String? = null
        var note = ""
        var company = ""
        var jobTitle = ""
        var address = ""
        var nickname = ""
        var department = ""
        var street = ""
        var city = ""
        var country = ""
        var postalCode = ""
        val sites = ArrayList<String>()
        try {
            // Most kinds below keep their value in data1; data2 is the type.
            // Organisation title lives in data4, department in data5.
            // StructuredPostal: formatted data1, street data4, city
            // data7, postcode data9, country data10. The old projection
            // read Website.URL from the type column and took any Event
            // (anniversary included) as the birthday.
            context.contentResolver.query(
                ContactsContract.Data.CONTENT_URI,
                arrayOf(
                    ContactsContract.Data.MIMETYPE,
                    ContactsContract.Data.DATA1,
                    ContactsContract.Data.DATA2,
                    ContactsContract.Data.DATA4,
                    ContactsContract.Data.DATA5,
                    ContactsContract.Data.DATA7,
                    ContactsContract.Data.DATA9,
                    ContactsContract.Data.DATA10
                ),
                "${ContactsContract.Data.CONTACT_ID} = ?",
                arrayOf(contactId.toString()),
                null
            )?.use { c ->
                while (c.moveToNext()) {
                    val value = c.getString(1)
                    when (c.getString(0)) {
                        ContactsContract.CommonDataKinds.Event.CONTENT_ITEM_TYPE -> {
                            val type = if (c.isNull(2)) 0 else c.getInt(2)
                            if (type ==
                                ContactsContract.CommonDataKinds.Event.TYPE_BIRTHDAY &&
                                !value.isNullOrBlank()
                            ) {
                                birthday = value
                            }
                        }
                        ContactsContract.CommonDataKinds.Website.CONTENT_ITEM_TYPE -> {
                            if (!value.isNullOrBlank()) sites.add(value)
                        }
                        ContactsContract.CommonDataKinds.Note.CONTENT_ITEM_TYPE -> {
                            if (!value.isNullOrBlank()) note = value
                        }
                        ContactsContract.CommonDataKinds.Organization.CONTENT_ITEM_TYPE -> {
                            if (!value.isNullOrBlank()) company = value
                            val title = c.getString(3)
                            if (!title.isNullOrBlank()) jobTitle = title
                            val dept = c.getString(4)
                            if (!dept.isNullOrBlank()) department = dept
                        }
                        ContactsContract.CommonDataKinds.StructuredPostal.CONTENT_ITEM_TYPE -> {
                            if (!value.isNullOrBlank()) address = value
                            c.getString(3)?.takeIf { it.isNotBlank() }
                                ?.let { street = it }
                            c.getString(5)?.takeIf { it.isNotBlank() }
                                ?.let { city = it }
                            c.getString(6)?.takeIf { it.isNotBlank() }
                                ?.let { postalCode = it }
                            c.getString(7)?.takeIf { it.isNotBlank() }
                                ?.let { country = it }
                        }
                        ContactsContract.CommonDataKinds.Nickname.CONTENT_ITEM_TYPE -> {
                            if (!value.isNullOrBlank()) nickname = value
                        }
                    }
                }
            }
        } catch (t: Throwable) {
        }
        return Extras(
            birthday, sites.distinct(), note, company, jobTitle, address,
            nickname, department, street, city, country, postalCode
        )
    }

    /**
     * Job/Address parts for every contact that has any, keyed by
     * contact id — one provider query for backup collection instead of
     * one [load] per contact. Only the item-2.1 fields are filled.
     */
    fun loadProfiles(context: Context): Map<Long, Extras> {
        val out = HashMap<Long, Extras>()
        try {
            context.contentResolver.query(
                ContactsContract.Data.CONTENT_URI,
                arrayOf(
                    ContactsContract.Data.CONTACT_ID,
                    ContactsContract.Data.MIMETYPE,
                    ContactsContract.Data.DATA1,
                    ContactsContract.Data.DATA4,
                    ContactsContract.Data.DATA5,
                    ContactsContract.Data.DATA7,
                    ContactsContract.Data.DATA9,
                    ContactsContract.Data.DATA10
                ),
                "${ContactsContract.Data.MIMETYPE} IN (?, ?)",
                arrayOf(
                    ContactsContract.CommonDataKinds.Organization
                        .CONTENT_ITEM_TYPE,
                    ContactsContract.CommonDataKinds.StructuredPostal
                        .CONTENT_ITEM_TYPE
                ),
                null
            )?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getLong(0)
                    val cur = out[id] ?: Extras(null, emptyList())
                    fun keep(old: String, v: String?) =
                        v?.takeIf { it.isNotBlank() } ?: old
                    out[id] = when (c.getString(1)) {
                        ContactsContract.CommonDataKinds.Organization
                            .CONTENT_ITEM_TYPE -> cur.copy(
                            company = keep(cur.company, c.getString(2)),
                            jobTitle = keep(cur.jobTitle, c.getString(3)),
                            department = keep(cur.department, c.getString(4))
                        )
                        else -> cur.copy(
                            address = keep(cur.address, c.getString(2)),
                            street = keep(cur.street, c.getString(3)),
                            city = keep(cur.city, c.getString(5)),
                            postalCode = keep(cur.postalCode, c.getString(6)),
                            country = keep(cur.country, c.getString(7))
                        )
                    }
                }
            }
        } catch (t: Throwable) {
        }
        return out
    }

    /**
     * Set one single-value field (note/company/job title/address/nickname)
     * for CSV merge: update the existing Data row's column in place where
     * possible — sibling columns (e.g. organisation title next to company)
     * are preserved — and only insert a new row when no existing row can be
     * updated. Nothing is deleted, so a refused write loses nothing.
     */
    private fun setSingleValue(
        context: Context,
        lookupKey: String,
        mimeType: String,
        column: String,
        value: String,
        insertExtras: ContentValues.() -> Unit = {}
    ): Boolean {
        val clean = value.trim()
        val contactId = ContactsWriter.contactId(context, lookupKey)
            ?: return false
        val rowIds = ArrayList<Long>()
        try {
            context.contentResolver.query(
                ContactsContract.Data.CONTENT_URI,
                arrayOf(ContactsContract.Data._ID),
                "${ContactsContract.Data.CONTACT_ID} = ? AND " +
                    "${ContactsContract.Data.MIMETYPE} = ?",
                arrayOf(contactId.toString(), mimeType),
                null
            )?.use { c -> while (c.moveToNext()) rowIds.add(c.getLong(0)) }
        } catch (t: Throwable) {
        }
        var updatedAny = false
        for (rowId in rowIds) {
            try {
                val uri = android.net.Uri.withAppendedPath(
                    ContactsContract.Data.CONTENT_URI, rowId.toString()
                )
                val values = ContentValues().apply { put(column, clean) }
                if (context.contentResolver.update(uri, values, null, null) > 0) {
                    // Aggregated contacts can hold the field on several
                    // raw contacts; update every writable row so the old
                    // value cannot win on read-back.
                    updatedAny = true
                }
            } catch (t: Throwable) {
            }
        }
        if (updatedAny) return true
        if (clean.isBlank()) return rowIds.isEmpty()
        for (raw in ContactsWriter.rawContacts(context, lookupKey)) {
            try {
                val values = ContentValues().apply {
                    put(ContactsContract.Data.RAW_CONTACT_ID, raw.id)
                    put(ContactsContract.Data.MIMETYPE, mimeType)
                    put(column, clean)
                    insertExtras()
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

    fun setNote(context: Context, lookupKey: String, note: String): Boolean =
        setSingleValue(
            context, lookupKey,
            ContactsContract.CommonDataKinds.Note.CONTENT_ITEM_TYPE,
            ContactsContract.CommonDataKinds.Note.NOTE, note
        )

    fun setCompany(context: Context, lookupKey: String, company: String): Boolean =
        setSingleValue(
            context, lookupKey,
            ContactsContract.CommonDataKinds.Organization.CONTENT_ITEM_TYPE,
            ContactsContract.CommonDataKinds.Organization.COMPANY, company
        ) {
            put(
                ContactsContract.CommonDataKinds.Organization.TYPE,
                ContactsContract.CommonDataKinds.Organization.TYPE_WORK
            )
        }

    fun setJobTitle(context: Context, lookupKey: String, title: String): Boolean =
        setSingleValue(
            context, lookupKey,
            ContactsContract.CommonDataKinds.Organization.CONTENT_ITEM_TYPE,
            ContactsContract.CommonDataKinds.Organization.TITLE, title
        ) {
            put(
                ContactsContract.CommonDataKinds.Organization.TYPE,
                ContactsContract.CommonDataKinds.Organization.TYPE_WORK
            )
        }

    fun setAddress(context: Context, lookupKey: String, address: String): Boolean =
        setSingleValue(
            context, lookupKey,
            ContactsContract.CommonDataKinds.StructuredPostal.CONTENT_ITEM_TYPE,
            ContactsContract.CommonDataKinds.StructuredPostal.FORMATTED_ADDRESS,
            address
        ) {
            put(
                ContactsContract.CommonDataKinds.StructuredPostal.TYPE,
                ContactsContract.CommonDataKinds.StructuredPostal.TYPE_HOME
            )
        }

    fun setDepartment(context: Context, lookupKey: String, department: String): Boolean =
        setSingleValue(
            context, lookupKey,
            ContactsContract.CommonDataKinds.Organization.CONTENT_ITEM_TYPE,
            ContactsContract.CommonDataKinds.Organization.DEPARTMENT,
            department
        ) {
            put(
                ContactsContract.CommonDataKinds.Organization.TYPE,
                ContactsContract.CommonDataKinds.Organization.TYPE_WORK
            )
        }

    private fun setPostalPart(
        context: Context,
        lookupKey: String,
        column: String,
        value: String
    ): Boolean = setSingleValue(
        context, lookupKey,
        ContactsContract.CommonDataKinds.StructuredPostal.CONTENT_ITEM_TYPE,
        column, value
    ) {
        put(
            ContactsContract.CommonDataKinds.StructuredPostal.TYPE,
            ContactsContract.CommonDataKinds.StructuredPostal.TYPE_HOME
        )
    }

    fun setStreet(context: Context, lookupKey: String, street: String): Boolean =
        setPostalPart(
            context, lookupKey,
            ContactsContract.CommonDataKinds.StructuredPostal.STREET, street
        )

    fun setCity(context: Context, lookupKey: String, city: String): Boolean =
        setPostalPart(
            context, lookupKey,
            ContactsContract.CommonDataKinds.StructuredPostal.CITY, city
        )

    fun setCountry(context: Context, lookupKey: String, country: String): Boolean =
        setPostalPart(
            context, lookupKey,
            ContactsContract.CommonDataKinds.StructuredPostal.COUNTRY, country
        )

    fun setPostalCode(context: Context, lookupKey: String, postalCode: String): Boolean =
        setPostalPart(
            context, lookupKey,
            ContactsContract.CommonDataKinds.StructuredPostal.POSTCODE,
            postalCode
        )

    /**
     * Write the whole Job + Address (item 2.1) for an existing contact:
     * every part through its provider column, the formatted address
     * re-synced from the structured parts (or cleared with them, so a
     * stale legacy formatted address cannot resurrect a deleted
     * address). Partial is fine — blank parts clear only themselves.
     * False when any part was refused by every raw contact.
     */
    fun setJobAndAddress(
        context: Context,
        lookupKey: String,
        job: com.lephono.bisto.core.ContactProfile.JobInfo,
        address: com.lephono.bisto.core.ContactProfile.AddressInfo
    ): Boolean {
        val j = job.normalized()
        val a = address.normalized()
        var ok = true
        if (!setJobTitle(context, lookupKey, j.title)) ok = false
        if (!setCompany(context, lookupKey, j.company)) ok = false
        if (!setDepartment(context, lookupKey, j.department)) ok = false
        if (!setStreet(context, lookupKey, a.street)) ok = false
        if (!setCity(context, lookupKey, a.city)) ok = false
        if (!setCountry(context, lookupKey, a.country)) ok = false
        if (!setPostalCode(context, lookupKey, a.postalCode)) ok = false
        if (!setAddress(context, lookupKey, a.displayText())) ok = false
        return ok
    }

    fun setNickname(context: Context, lookupKey: String, nickname: String): Boolean =
        setSingleValue(
            context, lookupKey,
            ContactsContract.CommonDataKinds.Nickname.CONTENT_ITEM_TYPE,
            ContactsContract.CommonDataKinds.Nickname.NAME, nickname
        )

    /**
     * Write the birthday Event row, trying every raw contact (writable
     * first). Only birthday events are touched — the old version deleted
     * every Event row on the first raw contact, anniversaries included.
     * False means the account(s) refused; the caller then keeps the value
     * Lephono-locally (ContactMeta.localBirthday) so the save still sticks.
     */
    fun setBirthday(context: Context, lookupKey: String, date: String): Boolean {
        val clean = date.trim()
        val contactId = ContactsWriter.contactId(context, lookupKey) ?: return false
        // Remove existing birthday rows wherever they live, one by one so a
        // read-only row cannot block removing the writable ones.
        var removedAll = true
        try {
            val rowIds = ArrayList<Long>()
            context.contentResolver.query(
                ContactsContract.Data.CONTENT_URI,
                arrayOf(ContactsContract.Data._ID),
                "${ContactsContract.Data.CONTACT_ID} = ? AND " +
                    "${ContactsContract.Data.MIMETYPE} = ? AND " +
                    "${ContactsContract.CommonDataKinds.Event.TYPE} = ?",
                arrayOf(
                    contactId.toString(),
                    ContactsContract.CommonDataKinds.Event.CONTENT_ITEM_TYPE,
                    ContactsContract.CommonDataKinds.Event.TYPE_BIRTHDAY.toString()
                ),
                null
            )?.use { c -> while (c.moveToNext()) rowIds.add(c.getLong(0)) }
            for (rowId in rowIds) {
                try {
                    val uri = android.net.Uri.withAppendedPath(
                        ContactsContract.Data.CONTENT_URI, rowId.toString()
                    )
                    if (context.contentResolver.delete(uri, null, null) <= 0) {
                        removedAll = false
                    }
                } catch (t: Throwable) {
                    removedAll = false
                }
            }
        } catch (t: Throwable) {
            removedAll = false
        }
        if (clean.isBlank()) return removedAll
        for (raw in ContactsWriter.rawContacts(context, lookupKey)) {
            try {
                val values = ContentValues().apply {
                    put(ContactsContract.Data.RAW_CONTACT_ID, raw.id)
                    put(
                        ContactsContract.Data.MIMETYPE,
                        ContactsContract.CommonDataKinds.Event.CONTENT_ITEM_TYPE
                    )
                    put(
                        ContactsContract.CommonDataKinds.Event.TYPE,
                        ContactsContract.CommonDataKinds.Event.TYPE_BIRTHDAY
                    )
                    put(ContactsContract.CommonDataKinds.Event.START_DATE, clean)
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

    fun addWebsite(context: Context, lookupKey: String, url: String): Boolean {
        for (raw in ContactsWriter.rawContacts(context, lookupKey)) {
            try {
                val values = ContentValues().apply {
                    put(ContactsContract.Data.RAW_CONTACT_ID, raw.id)
                    put(
                        ContactsContract.Data.MIMETYPE,
                        ContactsContract.CommonDataKinds.Website.CONTENT_ITEM_TYPE
                    )
                    put(ContactsContract.CommonDataKinds.Website.URL, url)
                    put(
                        ContactsContract.CommonDataKinds.Website.TYPE,
                        ContactsContract.CommonDataKinds.Website.TYPE_HOMEPAGE
                    )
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
     * Write a contact photo to the provider, trying in order:
     *  1. the aggregated contact's display-photo URI (the route the system
     *     contacts app uses; the provider picks a raw contact that can hold
     *     a full-size photo and derives the thumbnail),
     *  2. updating an existing Photo data row in place on each raw contact,
     *  3. inserting a Photo row on each raw contact, writable sources first.
     *
     * The old version deleted + inserted on the FIRST raw contact only and
     * ignored failure: for old aggregated contacts that first row is often
     * a read-only messenger/SIM raw contact, so the photo never changed and
     * the contact looked uneditable. False here means every provider route
     * was refused; the caller must fall back to [ContactPhotoOverrides] so
     * the owner's save still succeeds inside Lephono.
     */
    fun setPhoto(context: Context, lookupKey: String, jpeg: ByteArray): Boolean {
        if (jpeg.isEmpty()) return false
        val contactId = ContactsWriter.contactId(context, lookupKey) ?: return false

        // 1. Display photo.
        try {
            val contactUri = android.content.ContentUris.withAppendedId(
                ContactsContract.Contacts.CONTENT_URI, contactId
            )
            val displayPhotoUri = android.net.Uri.withAppendedPath(
                contactUri, ContactsContract.Contacts.Photo.DISPLAY_PHOTO
            )
            val written = context.contentResolver
                .openOutputStream(displayPhotoUri, "w")?.use { out ->
                    out.write(jpeg)
                    true
                } ?: false
            if (written && hasProviderPhoto(context, contactId)) return true
        } catch (t: Throwable) {
        }

        val raws = ContactsWriter.rawContacts(context, lookupKey)
        // 2. Update an existing Photo row in place (keeps its row id, which
        //    some sync adapters require instead of delete + insert).
        for (raw in raws) {
            try {
                val values = ContentValues().apply {
                    put(ContactsContract.CommonDataKinds.Photo.PHOTO, jpeg)
                }
                val updated = context.contentResolver.update(
                    ContactsContract.Data.CONTENT_URI,
                    values,
                    "${ContactsContract.Data.RAW_CONTACT_ID} = ? AND " +
                        "${ContactsContract.Data.MIMETYPE} = ?",
                    arrayOf(
                        raw.id.toString(),
                        ContactsContract.CommonDataKinds.Photo.CONTENT_ITEM_TYPE
                    )
                )
                if (updated > 0) return true
            } catch (t: Throwable) {
            }
        }
        // 3. Insert a fresh Photo row.
        for (raw in raws) {
            try {
                val values = ContentValues().apply {
                    put(ContactsContract.Data.RAW_CONTACT_ID, raw.id)
                    put(
                        ContactsContract.Data.MIMETYPE,
                        ContactsContract.CommonDataKinds.Photo.CONTENT_ITEM_TYPE
                    )
                    put(ContactsContract.CommonDataKinds.Photo.PHOTO, jpeg)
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
     * Remove the provider photo: Photo rows on every raw contact plus the
     * display photo. False when a row survives (read-only account); the
     * caller then hides it with a local tombstone override.
     */
    fun clearPhoto(context: Context, lookupKey: String): Boolean {
        val contactId = ContactsWriter.contactId(context, lookupKey) ?: return false
        try {
            val contactUri = android.content.ContentUris.withAppendedId(
                ContactsContract.Contacts.CONTENT_URI, contactId
            )
            val displayPhotoUri = android.net.Uri.withAppendedPath(
                contactUri, ContactsContract.Contacts.Photo.DISPLAY_PHOTO
            )
            context.contentResolver.delete(displayPhotoUri, null, null)
        } catch (t: Throwable) {
        }
        for (raw in ContactsWriter.rawContacts(context, lookupKey)) {
            try {
                context.contentResolver.delete(
                    ContactsContract.Data.CONTENT_URI,
                    "${ContactsContract.Data.RAW_CONTACT_ID} = ? AND " +
                        "${ContactsContract.Data.MIMETYPE} = ?",
                    arrayOf(
                        raw.id.toString(),
                        ContactsContract.CommonDataKinds.Photo.CONTENT_ITEM_TYPE
                    )
                )
            } catch (t: Throwable) {
            }
        }
        return !hasProviderPhoto(context, contactId)
    }

    private fun hasProviderPhoto(context: Context, contactId: Long): Boolean {
        return try {
            context.contentResolver.query(
                ContactsContract.Data.CONTENT_URI,
                arrayOf(ContactsContract.Data._ID),
                "${ContactsContract.Data.CONTACT_ID} = ? AND " +
                    "${ContactsContract.Data.MIMETYPE} = ?",
                arrayOf(
                    contactId.toString(),
                    ContactsContract.CommonDataKinds.Photo.CONTENT_ITEM_TYPE
                ),
                null
            )?.use { it.moveToFirst() } ?: false
        } catch (t: Throwable) {
            false
        }
    }

    /**
     * Full interaction history for [contact]: every call-log row and SMS whose
     * number matches one of the contact's numbers (normalised tail match, the
     * same rule name lookup uses), notes attached to those calls, and the
     * provider note. Newest first; the undated provider note sorts last.
     * Scans are capped so a huge log cannot stall the detail screen.
     */
    fun history(context: Context, contact: Contact, limit: Int = 300): List<HistoryItem> {
        val tails = contact.numbers.map { Phones.tail(it.normalized) }
            .filter { it.length >= 7 }.toSet()
        val normalized = contact.numbers.map { it.normalized }.toSet()
        if (tails.isEmpty() && normalized.isEmpty()) {
            val note = load(context, contact.id).note
            return if (note.isBlank()) emptyList()
            else listOf(HistoryItem(HistoryItem.KIND_NOTE, 0L, "", note))
        }
        fun matches(number: String): Boolean {
            val n = Phones.normalize(number)
            return n in normalized || Phones.tail(n) in tails
        }
        val out = ArrayList<HistoryItem>()
        val callNotes = try {
            CallNotes.all(context)
        } catch (t: Throwable) {
            emptyMap()
        }
        try {
            context.contentResolver.query(
                CallLog.Calls.CONTENT_URI,
                arrayOf(
                    CallLog.Calls._ID, CallLog.Calls.NUMBER, CallLog.Calls.DATE,
                    CallLog.Calls.DURATION, CallLog.Calls.TYPE
                ),
                null, null, "${CallLog.Calls.DATE} DESC"
            )?.use { c ->
                var scanned = 0
                while (c.moveToNext() && scanned < 4000 && out.size < limit) {
                    scanned++
                    val number = c.getString(1) ?: continue
                    if (!matches(number)) continue
                    val type = c.getInt(4)
                    val duration = c.getLong(3)
                    val label = when (type) {
                        CallLog.Calls.INCOMING_TYPE -> "incoming"
                        CallLog.Calls.OUTGOING_TYPE -> "outgoing"
                        CallLog.Calls.MISSED_TYPE -> "missed"
                        CallLog.Calls.REJECTED_TYPE -> "rejected"
                        else -> "call"
                    }
                    val detail = buildString {
                        append(number)
                        if (duration > 0) append(" · ").append(duration).append("s")
                        callNotes[c.getLong(0)]?.let { append("\n").append(it) }
                    }
                    out.add(
                        HistoryItem(HistoryItem.KIND_CALL, c.getLong(2), label, detail)
                    )
                }
            }
        } catch (t: Throwable) {
        }
        try {
            context.contentResolver.query(
                Telephony.Sms.CONTENT_URI,
                arrayOf(
                    Telephony.Sms.ADDRESS, Telephony.Sms.BODY,
                    Telephony.Sms.DATE, Telephony.Sms.TYPE
                ),
                null, null, "${Telephony.Sms.DATE} DESC"
            )?.use { c ->
                var scanned = 0
                var sms = 0
                while (c.moveToNext() && scanned < 4000 && sms < limit) {
                    scanned++
                    val address = c.getString(0) ?: continue
                    if (!matches(address)) continue
                    sms++
                    val outgoing = c.getInt(3) == Telephony.Sms.MESSAGE_TYPE_SENT ||
                        c.getInt(3) == Telephony.Sms.MESSAGE_TYPE_OUTBOX
                    out.add(
                        HistoryItem(
                            if (outgoing) HistoryItem.KIND_SMS_OUT
                            else HistoryItem.KIND_SMS_IN,
                            c.getLong(2),
                            if (outgoing) "sms_out" else "sms_in",
                            c.getString(1) ?: ""
                        )
                    )
                }
            }
        } catch (t: Throwable) {
        }
        val providerNote = load(context, contact.id).note
        if (providerNote.isNotBlank()) {
            out.add(HistoryItem(HistoryItem.KIND_NOTE, 0L, "note", providerNote))
        }
        return out.sortedByDescending { it.date }.take(limit)
    }
}
