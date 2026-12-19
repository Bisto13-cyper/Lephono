package com.lephono.bisto.data

import android.content.ContentProviderOperation
import android.content.ContentValues
import android.content.Context
import android.provider.ContactsContract

/**
 * The fields the provider does hold: a birthday (Event, TYPE_BIRTHDAY) and links
 * (Website). Read on the contact screen, written back through Data rows.
 */
object ContactExtras {

    data class Extras(val birthday: String?, val websites: List<String>)

    fun load(context: Context, contactId: Long): Extras {
        var birthday: String? = null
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
                    }
                }
            }
        } catch (t: Throwable) {
        }
        return Extras(birthday, sites)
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
}
