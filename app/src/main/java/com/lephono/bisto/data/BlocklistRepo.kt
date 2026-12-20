package com.lephono.bisto.data

import android.content.ContentValues
import com.lephono.bisto.core.Phones

/**
 * Numbers the owner does not want. Android only lets a call-blocking list stop incoming
 * calls for the app that holds the phone role, so this list is honest about what it does:
 * it hides the number from the call log and refuses to dial it.
 */
class BlocklistRepo(private val db: Db) {

    fun all(): Set<String> {
        val out = LinkedHashSet<String>()
        db.readableDatabase.rawQuery("SELECT number FROM blocked ORDER BY number", null).use { c ->
            while (c.moveToNext()) out.add(c.getString(0))
        }
        return out
    }

    fun add(number: String) {
        val values = ContentValues().apply {
            put("number", Phones.normalize(number))
            put("added", System.currentTimeMillis())
        }
        db.writableDatabase.insertWithOnConflict("blocked", null, values, 5)
    }

    fun remove(number: String) {
        db.writableDatabase.delete("blocked", "number = ?", arrayOf(Phones.normalize(number)))
    }
}
