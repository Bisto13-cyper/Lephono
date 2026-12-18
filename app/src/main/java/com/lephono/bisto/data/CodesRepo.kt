package com.lephono.bisto.data

import android.content.ContentValues
import com.lephono.bisto.core.CodeEntry

class CodesRepo(private val db: Db) {

    fun all(): List<CodeEntry> {
        val out = ArrayList<CodeEntry>()
        db.readableDatabase.rawQuery(
            "SELECT id, label, kind, payload, payload_iv, note, note_iv, created, last_used, uses FROM codes ORDER BY label COLLATE NOCASE",
            null
        ).use { c ->
            while (c.moveToNext()) {
                val payload = Crypto.decrypt(c.getBlob(3), c.getBlob(4))
                val note = if (c.isNull(5) || c.isNull(6)) "" else Crypto.decrypt(c.getBlob(5), c.getBlob(6))
                out.add(
                    CodeEntry(
                        id = c.getLong(0),
                        label = c.getString(1),
                        kind = c.getInt(2),
                        payload = payload,
                        note = note,
                        created = c.getLong(7),
                        lastUsed = c.getLong(8),
                        uses = c.getInt(9)
                    )
                )
            }
        }
        return out
    }

    fun add(label: String, kind: Int, payload: String, note: String): Long {
        val (ct, iv) = Crypto.encrypt(payload)
        val notePair = if (note.isBlank()) null else Crypto.encrypt(note)
        val values = ContentValues().apply {
            put("label", label)
            put("kind", kind)
            put("payload", ct)
            put("payload_iv", iv)
            if (notePair != null) {
                put("note", notePair.first)
                put("note_iv", notePair.second)
            }
            put("created", System.currentTimeMillis())
        }
        return db.writableDatabase.insert("codes", null, values)
    }

    fun delete(id: Long) {
        db.writableDatabase.delete("codes", "id = ?", arrayOf(id.toString()))
    }

    fun markUsed(id: Long) {
        db.writableDatabase.execSQL(
            "UPDATE codes SET uses = uses + 1, last_used = ? WHERE id = ?",
            arrayOf(System.currentTimeMillis(), id)
        )
    }
}
