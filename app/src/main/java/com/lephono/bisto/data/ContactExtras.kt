package com.lephono.bisto.data

import android.content.ContentProviderOperation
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
        val company: String = ""
    )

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
        val sites = ArrayList<String>()
        try {
            context.contentResolver.query(
                ContactsContract.Data.CONTENT_URI,
                arrayOf(
                    ContactsContract.Data.MIMETYPE,
                    ContactsContract.CommonDataKinds.Event.START_DATE,
                    ContactsContract.CommonDataKinds.Website.URL
                ),
                "${ContactsContract.Data.CONTACT_ID} = ?",
                arrayOf(contactId.toString()),
                null
            )?.use { c ->
                while (c.moveToNext()) {
                    when (c.getString(0)) {
                        ContactsContract.CommonDataKinds.Event.CONTENT_ITEM_TYPE -> {
                            val v = c.getString(1)
                            if (!v.isNullOrBlank()) birthday = v
                        }
                        ContactsContract.CommonDataKinds.Website.CONTENT_ITEM_TYPE -> {
                            val v = c.getString(2)
                            if (!v.isNullOrBlank()) sites.add(v)
                        }
                        ContactsContract.CommonDataKinds.Note.CONTENT_ITEM_TYPE -> {
                            val v = c.getString(1)
                            if (!v.isNullOrBlank()) note = v
                        }
                        ContactsContract.CommonDataKinds.Organization.CONTENT_ITEM_TYPE -> {
                            val v = c.getString(1)
                            if (!v.isNullOrBlank()) company = v
                        }
                    }
                }
            }
        } catch (t: Throwable) {
        }
        return Extras(birthday, sites, note, company)
    }

    fun setBirthday(context: Context, lookupKey: String, date: String): Boolean {
        val rawId = ContactsWriter.rawContactId(context, lookupKey) ?: return false
        return try {
            context.contentResolver.delete(
                ContactsContract.Data.CONTENT_URI,
                "${ContactsContract.Data.RAW_CONTACT_ID} = ? AND ${ContactsContract.Data.MIMETYPE} = ?",
                arrayOf(
                    rawId.toString(),
                    ContactsContract.CommonDataKinds.Event.CONTENT_ITEM_TYPE
                )
            )
            if (date.isBlank()) return true
            val values = ContentValues().apply {
                put(ContactsContract.Data.RAW_CONTACT_ID, rawId)
                put(
                    ContactsContract.Data.MIMETYPE,
                    ContactsContract.CommonDataKinds.Event.CONTENT_ITEM_TYPE
                )
                put(
                    ContactsContract.CommonDataKinds.Event.TYPE,
                    ContactsContract.CommonDataKinds.Event.TYPE_BIRTHDAY
                )
                put(ContactsContract.CommonDataKinds.Event.START_DATE, date)
            }
            context.contentResolver.insert(ContactsContract.Data.CONTENT_URI, values) != null
        } catch (t: Throwable) {
            false
        }
    }

    fun addWebsite(context: Context, lookupKey: String, url: String): Boolean {
        val rawId = ContactsWriter.rawContactId(context, lookupKey) ?: return false
        return try {
            val values = ContentValues().apply {
                put(ContactsContract.Data.RAW_CONTACT_ID, rawId)
                put(
                    ContactsContract.Data.MIMETYPE,
                    ContactsContract.CommonDataKinds.Website.CONTENT_ITEM_TYPE
                )
                put(ContactsContract.CommonDataKinds.Website.URL, url)
                put(ContactsContract.CommonDataKinds.Website.TYPE, ContactsContract.CommonDataKinds.Website.TYPE_HOMEPAGE)
            }
            context.contentResolver.insert(ContactsContract.Data.CONTENT_URI, values) != null
        } catch (t: Throwable) {
            false
        }
    }

    fun setPhoto(context: Context, lookupKey: String, jpeg: ByteArray): Boolean {
        val rawId = ContactsWriter.rawContactId(context, lookupKey) ?: return false
        return try {
            val values = ContentValues().apply {
                put(ContactsContract.Data.RAW_CONTACT_ID, rawId)
                put(
                    ContactsContract.Data.MIMETYPE,
                    ContactsContract.CommonDataKinds.Photo.CONTENT_ITEM_TYPE
                )
                put(ContactsContract.CommonDataKinds.Photo.PHOTO, jpeg)
            }
            val ops = ArrayList<ContentProviderOperation>()
            ops.add(
                ContentProviderOperation.newDelete(ContactsContract.Data.CONTENT_URI)
                    .withSelection(
                        "${ContactsContract.Data.RAW_CONTACT_ID} = ? AND ${ContactsContract.Data.MIMETYPE} = ?",
                        arrayOf(
                            rawId.toString(),
                            ContactsContract.CommonDataKinds.Photo.CONTENT_ITEM_TYPE
                        )
                    )
                    .build()
            )
            ops.add(
                ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                    .withValues(values)
                    .build()
            )
            context.contentResolver.applyBatch(ContactsContract.AUTHORITY, ops)
            true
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
