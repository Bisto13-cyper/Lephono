package com.lephono.bisto.data

import android.content.ContentValues
import com.lephono.bisto.core.Phones

/**
 * Numbers (and alphanumeric SMS sender IDs) the owner does not want. This one list is
 * consulted by every blocking surface so they can never disagree:
 *  - LephonoCallScreeningService rejects matching calls before they ring
 *    (dialer / call-screening role),
 *  - SmsDeliverReceiver drops matching texts instead of storing them
 *    (default-SMS role),
 *  - Recent hides them and the dialler refuses to dial them.
 */
class BlocklistRepo(private val db: Db) {

    fun all(): Set<String> {
        val out = LinkedHashSet<String>()
        db.readableDatabase.rawQuery("SELECT number FROM blocked ORDER BY number", null).use { c ->
            while (c.moveToNext()) out.add(c.getString(0))
        }
        return out
    }

    data class Entry(val number: String, val added: Long)

    /** Blocked entries with when they were added, newest first (for the list UI). */
    fun entries(): List<Entry> {
        val out = ArrayList<Entry>()
        db.readableDatabase.rawQuery(
            "SELECT number, added FROM blocked ORDER BY added DESC, number", null
        ).use { c ->
            while (c.moveToNext()) out.add(Entry(c.getString(0), c.getLong(1)))
        }
        return out
    }

    /**
     * Block [number]. Real numbers are stored normalised; an alphanumeric sender ID
     * (no digits, e.g. a bank's SMS name) is stored trimmed as-is so SMS from it can
     * be dropped too. Returns the stored key, or null for blank input.
     */
    fun add(number: String): String? {
        val key = keyFor(number) ?: return null
        val values = ContentValues().apply {
            put("number", key)
            put("added", System.currentTimeMillis())
        }
        db.writableDatabase.insertWithOnConflict("blocked", null, values, 5)
        return key
    }

    fun remove(number: String) {
        val key = keyFor(number) ?: return
        db.writableDatabase.delete("blocked", "number = ?", arrayOf(key))
    }

    fun clear() {
        db.writableDatabase.delete("blocked", null, null)
    }

    /** True when [number] (or sender ID) is on the list, national form included. */
    fun isBlocked(number: String): Boolean = matches(number, all())

    companion object {
        /** Storage key for a number / sender ID, or null when there is nothing to block. */
        fun keyFor(raw: String): String? {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return null
            val normalized = Phones.normalize(trimmed)
            return if (Phones.digits(normalized).isNotEmpty()) normalized else trimmed
        }

        /**
         * Same matching the call-screening service uses (ScreeningPrefs.matchesBlocked):
         * exact normalised equality, or one side a >=9-digit suffix of the other
         * (national vs international form). Sender IDs match case-insensitively.
         */
        fun matches(raw: String, blocked: Set<String>): Boolean {
            if (raw.isBlank() || blocked.isEmpty()) return false
            val key = keyFor(raw) ?: return false
            if (blocked.contains(key)) return true
            if (Phones.digits(key).isEmpty()) {
                return blocked.any { it.equals(key, ignoreCase = true) }
            }
            val digits = Phones.digits(key)
            if (digits.length < 9) return false
            return blocked.any { entry ->
                val e = Phones.digits(entry)
                e.length >= 9 && (digits.endsWith(e) || e.endsWith(digits))
            }
        }
    }
}
