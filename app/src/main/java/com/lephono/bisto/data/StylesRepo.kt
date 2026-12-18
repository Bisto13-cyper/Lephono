package com.lephono.bisto.data

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import com.lephono.bisto.core.ContactStyle

class StylesRepo(private val db: Db) {

    fun all(): Map<String, ContactStyle> {
        val out = HashMap<String, ContactStyle>()
        db.readableDatabase.rawQuery(
            "SELECT lookup_key, colour, ring_mode, line_sub_id, note FROM style",
            null
        ).use { c ->
            while (c.moveToNext()) {
                val s = ContactStyle(
                    lookupKey = c.getString(0),
                    colour = c.getInt(1),
                    ringMode = c.getInt(2),
                    lineSubId = c.getInt(3),
                    note = c.getString(4) ?: ""
                )
                out[s.lookupKey] = s
            }
        }
        return out
    }

    fun put(style: ContactStyle) {
        val values = ContentValues().apply {
            put("lookup_key", style.lookupKey)
            put("colour", style.colour)
            put("ring_mode", style.ringMode)
            put("line_sub_id", style.lineSubId)
            put("note", style.note)
        }
        db.writableDatabase.insertWithOnConflict("style", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }
}
