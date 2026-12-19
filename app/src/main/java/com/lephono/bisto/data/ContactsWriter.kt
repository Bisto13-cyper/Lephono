package com.lephono.bisto.data

import android.content.ContentProviderOperation
import android.content.Context
import android.provider.ContactsContract

/**
 * Writes to the system contacts provider. Everything here needs WRITE_CONTACTS, and every
 * call is wrapped so a refused permission is a false return, never a crash.
 */
object ContactsWriter {

    fun add(context: Context, name: String, number: String): Boolean {
        return try {
            val ops = ArrayList<ContentProviderOperation>()
            val rawIndex = 0
            ops.add(
                ContentProviderOperation.newInsert(ContactsContract.RawContacts.CONTENT_URI)
                    .withValue(ContactsContract.RawContacts.ACCOUNT_TYPE, null)
                    .withValue(ContactsContract.RawContacts.ACCOUNT_NAME, null)
                    .build()
            )
            ops.add(
                ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                    .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, rawIndex)
                    .withValue(
                        ContactsContract.Data.MIMETYPE,
                        ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE
                    )
                    .withValue(
                        ContactsContract.CommonDataKinds.StructuredName.DISPLAY_NAME,
                        name
                    )
                    .build()
            )
            if (number.isNotBlank()) {
                ops.add(
                    ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                        .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, rawIndex)
                        .withValue(
                            ContactsContract.Data.MIMETYPE,
                            ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE
                        )
                        .withValue(ContactsContract.CommonDataKinds.Phone.NUMBER, number)
                        .withValue(
                            ContactsContract.CommonDataKinds.Phone.TYPE,
                            ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE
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

    fun rename(context: Context, lookupKey: String, newName: String): Boolean {
        return try {
            val rawId = rawContactId(context, lookupKey) ?: return false
            val values = android.content.ContentValues().apply {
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

    fun addNumber(context: Context, lookupKey: String, number: String): Boolean {
        return try {
            val rawId = rawContactId(context, lookupKey) ?: return false
            val values = android.content.ContentValues().apply {
                put(ContactsContract.Data.RAW_CONTACT_ID, rawId)
                put(
                    ContactsContract.Data.MIMETYPE,
                    ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE
                )
                put(ContactsContract.CommonDataKinds.Phone.NUMBER, number)
                put(ContactsContract.CommonDataKinds.Phone.TYPE, ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE)
            }
            context.contentResolver.insert(ContactsContract.Data.CONTENT_URI, values) != null
        } catch (t: Throwable) {
            false
        }
    }

    fun delete(context: Context, lookupKey: String): Boolean {
        return try {
            val uri = android.net.Uri.withAppendedPath(
                ContactsContract.Contacts.CONTENT_LOOKUP_URI, lookupKey
            )
            context.contentResolver.delete(uri, null, null) > 0
        } catch (t: Throwable) {
            false
        }
    }

    fun rawContactId(context: Context, lookupKey: String): Long? {
        val uri = android.net.Uri.withAppendedPath(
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
