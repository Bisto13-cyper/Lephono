package com.lephono.bisto.data

import android.content.Context
import android.provider.ContactsContract
import com.lephono.bisto.core.Contact
import com.lephono.bisto.core.EmailRow
import com.lephono.bisto.core.Group
import com.lephono.bisto.core.PhoneRow
import com.lephono.bisto.core.Phones
import com.lephono.bisto.core.T9
import java.text.Collator
import java.util.Locale

class ContactsRepo(private val context: Context) {

    data class Result(val contacts: List<Contact>, val groups: List<Group>)

    fun load(): Result {
        val membership = HashMap<Long, MutableList<Long>>()
        val systemGroups = readSystemGroups()
        readMembership(membership)

        val builder = LinkedHashMap<Long, MutableContact>()
        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
            ContactsContract.Contacts.LOOKUP_KEY,
            ContactsContract.Contacts.DISPLAY_NAME_PRIMARY,
            ContactsContract.CommonDataKinds.Phone.NUMBER,
            ContactsContract.CommonDataKinds.Phone.TYPE,
            ContactsContract.CommonDataKinds.Phone.LABEL,
            ContactsContract.Contacts.STARRED,
            ContactsContract.Contacts.PHOTO_THUMBNAIL_URI
        )
        try {
            context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                projection, null, null, null
            )?.use { c ->
                val iId = c.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.CONTACT_ID)
                val iLookup = c.getColumnIndexOrThrow(ContactsContract.Contacts.LOOKUP_KEY)
                val iName = c.getColumnIndexOrThrow(ContactsContract.Contacts.DISPLAY_NAME_PRIMARY)
                val iNumber = c.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.NUMBER)
                val iType = c.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.TYPE)
                val iLabel = c.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.LABEL)
                val iStar = c.getColumnIndexOrThrow(ContactsContract.Contacts.STARRED)
                val iPhoto = c.getColumnIndexOrThrow(ContactsContract.Contacts.PHOTO_THUMBNAIL_URI)
                while (c.moveToNext()) {
                    val id = c.getLong(iId)
                    val raw = c.getString(iNumber) ?: continue
                    val name = c.getString(iName) ?: ""
                    val row = builder.getOrPut(id) {
                        MutableContact(
                            id = id,
                            lookupKey = c.getString(iLookup) ?: id.toString(),
                            name = name,
                            starred = c.getInt(iStar) == 1,
                            photoUri = c.getString(iPhoto)
                        )
                    }
                    if (row.name.isEmpty() && name.isNotEmpty()) row.name = name
                    row.numbers.add(
                        PhoneRow(
                            number = raw,
                            normalized = Phones.normalize(raw),
                            type = c.getInt(iType),
                            label = c.getString(iLabel) ?: ""
                        )
                    )
                }
            }
        } catch (t: Throwable) {
            return Result(emptyList(), systemGroups)
        }

        readEmails(builder)
        readContactStats(builder)

        // Contacts with no phone row (name/email-only, as the add form now allows)
        // must appear in the list exactly like phoned ones; the Phone query above
        // alone made them invisible everywhere in Lephono.
        readPhonelessContacts(builder)

        // Lephono-local photo overrides (provider refused the photo write,
        // or a removal tombstone) win over the provider thumbnail.
        val photoOverrides = ContactPhotoOverrides.all(context)
        val collator = Collator.getInstance(Locale.getDefault())
        val contacts = builder.values.map { m ->
            Contact(
                id = m.id,
                lookupKey = m.lookupKey,
                name = m.name.ifBlank { m.numbers.firstOrNull()?.number ?: "" },
                numbers = m.numbers.distinctBy { Triple(it.normalized, it.type, it.label) },
                starred = m.starred,
                photoUri = if (photoOverrides.containsKey(m.lookupKey)) {
                    photoOverrides[m.lookupKey]
                } else {
                    m.photoUri
                },
                groupIds = membership[m.id] ?: emptyList(),
                sortKey = T9.normalizeName(m.name),
                keys = T9.keysFor(m.name),
                emails = m.emails.distinctBy { it.address.lowercase() },
                lastContacted = m.lastContacted,
                timesContacted = m.timesContacted,
                customRingtone = m.customRingtone
            )
        }.sortedWith { a, b ->
            val byName = collator.compare(a.name, b.name)
            if (byName != 0) byName else a.id.compareTo(b.id)
        }

        val counts = HashMap<Long, Int>()
        membership.forEach { (_, gids) -> gids.forEach { counts[it] = (counts[it] ?: 0) + 1 } }
        val groups = systemGroups.map { g -> g.copy(count = counts[g.id] ?: 0) }
        return Result(contacts, groups)
    }

    /** Merge visible contacts that have no phone number into [builder]. */
    private fun readPhonelessContacts(builder: LinkedHashMap<Long, MutableContact>) {
        val projection = arrayOf(
            ContactsContract.Contacts._ID,
            ContactsContract.Contacts.LOOKUP_KEY,
            ContactsContract.Contacts.DISPLAY_NAME_PRIMARY,
            ContactsContract.Contacts.STARRED,
            ContactsContract.Contacts.PHOTO_THUMBNAIL_URI,
            ContactsContract.Contacts.LAST_TIME_CONTACTED,
            ContactsContract.Contacts.TIMES_CONTACTED,
            ContactsContract.Contacts.CUSTOM_RINGTONE
        )
        try {
            context.contentResolver.query(
                ContactsContract.Contacts.CONTENT_URI,
                projection,
                "${ContactsContract.Contacts.HAS_PHONE_NUMBER} = 0 AND " +
                    "${ContactsContract.Contacts.IN_VISIBLE_GROUP} = 1",
                null, null
            )?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getLong(0)
                    if (builder.containsKey(id)) continue
                    val name = c.getString(2) ?: continue
                    if (name.isBlank()) continue
                    builder[id] = MutableContact(
                        id = id,
                        lookupKey = c.getString(1) ?: id.toString(),
                        name = name,
                        starred = c.getInt(3) == 1,
                        photoUri = c.getString(4),
                        lastContacted = if (!c.isNull(5)) c.getLong(5) else 0L,
                        timesContacted = if (!c.isNull(6)) c.getInt(6) else 0,
                        customRingtone = c.getString(7)
                    )
                }
            }
        } catch (t: Throwable) {
        }
    }

    /**
     * LAST_TIME_CONTACTED / TIMES_CONTACTED / CUSTOM_RINGTONE from the Contacts
     * table itself (the Phone view does not reliably expose them; putting them
     * in that projection could fail the whole contacts load on some builds).
     */
    private fun readContactStats(builder: LinkedHashMap<Long, MutableContact>) {
        try {
            context.contentResolver.query(
                ContactsContract.Contacts.CONTENT_URI,
                arrayOf(
                    ContactsContract.Contacts._ID,
                    ContactsContract.Contacts.LAST_TIME_CONTACTED,
                    ContactsContract.Contacts.TIMES_CONTACTED,
                    ContactsContract.Contacts.CUSTOM_RINGTONE,
                    ContactsContract.Contacts.PHOTO_THUMBNAIL_URI,
                    ContactsContract.Contacts.PHOTO_URI
                ),
                null, null, null
            )?.use { c ->
                while (c.moveToNext()) {
                    val row = builder[c.getLong(0)] ?: continue
                    if (!c.isNull(1)) row.lastContacted = c.getLong(1)
                    if (!c.isNull(2)) row.timesContacted = c.getInt(2)
                    row.customRingtone = c.getString(3)
                    // Old device contacts may carry only a full-size display
                    // photo (no thumbnail row); without this fallback they
                    // showed initials even though a photo exists.
                    if (row.photoUri.isNullOrBlank()) {
                        row.photoUri = c.getString(4) ?: c.getString(5)
                    }
                }
            }
        } catch (t: Throwable) {
        }
    }

    private fun readSystemGroups(): List<Group> {
        val out = ArrayList<Group>()
        // ACCOUNT_NAME / ACCOUNT_TYPE / DATA_SET say where each group lives
        // (Google account, device, SIM, another app's account) for the 1.9
        // source badge. Read them defensively: a build that refuses one of
        // these columns must still return the groups themselves.
        val withAccount = arrayOf(
            ContactsContract.Groups._ID,
            ContactsContract.Groups.TITLE,
            ContactsContract.Groups.DELETED,
            ContactsContract.Groups.ACCOUNT_NAME,
            ContactsContract.Groups.ACCOUNT_TYPE,
            ContactsContract.Groups.DATA_SET
        )
        val basic = arrayOf(
            ContactsContract.Groups._ID,
            ContactsContract.Groups.TITLE,
            ContactsContract.Groups.DELETED
        )
        for (projection in listOf(withAccount, basic)) {
            try {
                context.contentResolver.query(
                    ContactsContract.Groups.CONTENT_URI, projection, null, null, null
                )?.use { c ->
                    val iId = c.getColumnIndexOrThrow(ContactsContract.Groups._ID)
                    val iTitle = c.getColumnIndexOrThrow(ContactsContract.Groups.TITLE)
                    val iDel = c.getColumnIndexOrThrow(ContactsContract.Groups.DELETED)
                    val iName = c.getColumnIndex(ContactsContract.Groups.ACCOUNT_NAME)
                    val iType = c.getColumnIndex(ContactsContract.Groups.ACCOUNT_TYPE)
                    val iSet = c.getColumnIndex(ContactsContract.Groups.DATA_SET)
                    fun text(index: Int): String? =
                        if (index >= 0 && !c.isNull(index)) {
                            c.getString(index)?.trim()?.ifBlank { null }
                        } else {
                            null
                        }
                    while (c.moveToNext()) {
                        val title = c.getString(iTitle) ?: continue
                        if (c.getInt(iDel) == 1) continue
                        if (title.isBlank()) continue
                        out.add(
                            Group(
                                id = c.getLong(iId),
                                title = title,
                                system = true,
                                count = 0,
                                accountName = text(iName),
                                accountType = text(iType),
                                dataSet = text(iSet)
                            )
                        )
                    }
                }
                if (out.isNotEmpty() || projection === basic) break
            } catch (t: Throwable) {
                out.clear()
            }
        }
        return out.sortedWith(
            compareBy<Group> { it.title.lowercase() }
                .thenBy { it.accountName?.lowercase() ?: "" }
                .thenBy { it.id }
        )
    }

    private fun readMembership(out: HashMap<Long, MutableList<Long>>) {
        val projection = arrayOf(
            ContactsContract.Data.CONTACT_ID,
            ContactsContract.CommonDataKinds.GroupMembership.GROUP_ROW_ID
        )
        val selection = "${ContactsContract.Data.MIMETYPE} = ?"
        val args = arrayOf(ContactsContract.CommonDataKinds.GroupMembership.CONTENT_ITEM_TYPE)
        try {
            context.contentResolver.query(
                ContactsContract.Data.CONTENT_URI, projection, selection, args, null
            )?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getLong(0)
                    val gid = c.getLong(1)
                    out.getOrPut(id) { ArrayList() }.add(gid)
                }
            }
        } catch (t: Throwable) {
        }
    }

    private class MutableContact(
        val id: Long,
        val lookupKey: String,
        var name: String,
        val starred: Boolean,
        var photoUri: String?,
        var lastContacted: Long = 0L,
        var timesContacted: Int = 0,
        var customRingtone: String? = null
    ) {
        val numbers = ArrayList<PhoneRow>()
        val emails = ArrayList<EmailRow>()
    }

    /**
     * Attach every email row to its contact, creating a builder entry for
     * email-only contacts the phone query never saw (name from the email row).
     */
    private fun readEmails(builder: LinkedHashMap<Long, MutableContact>) {
        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Email.CONTACT_ID,
            ContactsContract.Contacts.LOOKUP_KEY,
            ContactsContract.Contacts.DISPLAY_NAME_PRIMARY,
            ContactsContract.CommonDataKinds.Email.ADDRESS,
            ContactsContract.CommonDataKinds.Email.TYPE,
            ContactsContract.CommonDataKinds.Email.LABEL,
            ContactsContract.Contacts.STARRED,
            ContactsContract.Contacts.PHOTO_THUMBNAIL_URI
        )
        try {
            context.contentResolver.query(
                ContactsContract.CommonDataKinds.Email.CONTENT_URI,
                projection, null, null, null
            )?.use { c ->
                while (c.moveToNext()) {
                    val address = c.getString(3)?.trim().orEmpty()
                    if (address.isEmpty()) continue
                    val id = c.getLong(0)
                    val row = builder.getOrPut(id) {
                        MutableContact(
                            id = id,
                            lookupKey = c.getString(1) ?: id.toString(),
                            name = c.getString(2) ?: address,
                            starred = c.getInt(6) == 1,
                            photoUri = c.getString(7)
                        )
                    }
                    row.emails.add(
                        EmailRow(address, c.getInt(4), c.getString(5) ?: "")
                    )
                }
            }
        } catch (t: Throwable) {
        }
    }
}
