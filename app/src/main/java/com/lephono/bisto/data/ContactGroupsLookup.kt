package com.lephono.bisto.data

import android.content.Context
import android.provider.ContactsContract
import com.lephono.bisto.core.Phones

/**
 * 1.9.28 items 9/47 helper: which groups a caller belongs to, as
 * [com.lephono.bisto.core.Group.hideKey] values ("my:<id>" Lephono
 * groups, "sys:<id>" provider groups) — the same keys the ringtone /
 * vibration stores are keyed by, so a group tuned in Settings is the
 * group matched here.
 *
 * Lephono membership is keyed by contact lookup key, plus bare-number
 * members ("number:<normalized>", see GroupsRepo). Provider membership
 * is read through ContactsContract.Data group-membership rows for the
 * contact the lookup key resolves to. Every failure (no permission,
 * unknown contact) yields fewer keys, never a crash mid-ring.
 */
object ContactGroupsLookup {

    fun groupKeysFor(
        context: Context,
        lookupKey: String,
        number: String
    ): List<String> {
        val keys = LinkedHashSet<String>()
        // Lephono groups.
        try {
            val db = Db(context.applicationContext)
            try {
                val membership = GroupsRepo(db).membership()
                val numberKey = GroupsRepo.numberKey(number)
                for ((groupId, members) in membership) {
                    if ((lookupKey.isNotBlank() && lookupKey in members) ||
                        (numberKey != null && numberKey in members)
                    ) {
                        keys += "my:$groupId"
                    }
                }
            } finally {
                try {
                    db.close()
                } catch (t: Throwable) {
                }
            }
        } catch (t: Throwable) {
        }
        // Provider (system/Google/SIM) groups.
        if (lookupKey.isNotBlank()) {
            keys += systemGroupKeys(context, lookupKey)
        }
        return keys.sorted()
    }

    private fun systemGroupKeys(context: Context, lookupKey: String): List<String> {
        return try {
            val resolver = context.contentResolver
            val contactId = resolver.query(
                ContactsContract.Contacts.CONTENT_URI,
                arrayOf(ContactsContract.Contacts._ID),
                "${ContactsContract.Contacts.LOOKUP_KEY} = ?",
                arrayOf(lookupKey),
                null
            )?.use { c -> if (c.moveToFirst()) c.getLong(0) else null }
                ?: return emptyList()
            val out = ArrayList<String>()
            resolver.query(
                ContactsContract.Data.CONTENT_URI,
                arrayOf(
                    ContactsContract.CommonDataKinds.GroupMembership.GROUP_ROW_ID
                ),
                "${ContactsContract.Data.CONTACT_ID} = ? AND " +
                    "${ContactsContract.Data.MIMETYPE} = ?",
                arrayOf(
                    contactId.toString(),
                    ContactsContract.CommonDataKinds.GroupMembership
                        .CONTENT_ITEM_TYPE
                ),
                null
            )?.use { c ->
                while (c.moveToNext()) {
                    if (!c.isNull(0)) out += "sys:${c.getLong(0)}"
                }
            }
            out
        } catch (t: Throwable) {
            emptyList()
        }
    }

    /**
     * The contact's existing per-contact ringtone (item 9's top layer):
     * Lephono's ContactMeta mirror first, then the provider
     * CUSTOM_RINGTONE the contact screen also writes. Null = none set,
     * so group/SIM layers may apply.
     */
    fun contactRingtoneUri(context: Context, lookupKey: String): String? {
        if (lookupKey.isBlank()) return null
        try {
            ContactMeta.load(context, lookupKey).ringtoneUri
                ?.takeIf { it.isNotBlank() }?.let { return it }
        } catch (t: Throwable) {
        }
        return try {
            context.contentResolver.query(
                ContactsContract.Contacts.CONTENT_URI,
                arrayOf(ContactsContract.Contacts.CUSTOM_RINGTONE),
                "${ContactsContract.Contacts.LOOKUP_KEY} = ?",
                arrayOf(lookupKey),
                null
            )?.use { c ->
                if (c.moveToFirst() && !c.isNull(0)) {
                    c.getString(0)?.takeIf { it.isNotBlank() }
                } else {
                    null
                }
            }
        } catch (t: Throwable) {
            null
        }
    }

    /** Digits-only sanity for callers that only have a raw number. */
    fun hasNumber(number: String): Boolean =
        Phones.digits(number).length >= 3
}
