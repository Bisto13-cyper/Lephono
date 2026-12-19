package com.lephono.bisto.data

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import com.lephono.bisto.core.Group

/** Lephono's own groups. The phone's groups are read from the provider and shown read-only. */
class GroupsRepo(private val db: Db) {

    fun all(): List<Group> {
        val out = ArrayList<Group>()
        db.readableDatabase.rawQuery(
            "SELECT g.id, g.title, (SELECT COUNT(*) FROM grp_member m WHERE m.group_id = g.id), g.image " +
                "FROM grp g ORDER BY g.title COLLATE NOCASE",
            null
        ).use { c ->
            while (c.moveToNext()) {
                out.add(
                    Group(
                        id = c.getLong(0),
                        title = c.getString(1),
                        system = false,
                        count = c.getInt(2),
                        image = if (c.isNull(3)) null else c.getString(3)
                    )
                )
            }
        }
        return out
    }

    fun add(title: String, image: String? = null): Long {
        val values = ContentValues().apply {
            put("title", title)
            if (image != null) put("image", image)
        }
        return db.writableDatabase.insert("grp", null, values)
    }

    fun delete(id: Long) {
        db.writableDatabase.delete("grp_member", "group_id = ?", arrayOf(id.toString()))
        db.writableDatabase.delete("grp", "id = ?", arrayOf(id.toString()))
    }

    fun members(groupId: Long): Set<String> {
        val out = HashSet<String>()
        db.readableDatabase.rawQuery(
            "SELECT lookup_key FROM grp_member WHERE group_id = ?",
            arrayOf(groupId.toString())
        ).use { c -> while (c.moveToNext()) out.add(c.getString(0)) }
        return out
    }

    fun setMember(groupId: Long, lookupKey: String, member: Boolean) {
        if (member) {
            val values = ContentValues().apply {
                put("group_id", groupId)
                put("lookup_key", lookupKey)
            }
            db.writableDatabase.insertWithOnConflict(
                "grp_member", null, values, SQLiteDatabase.CONFLICT_IGNORE
            )
        } else {
            db.writableDatabase.delete(
                "grp_member", "group_id = ? AND lookup_key = ?",
                arrayOf(groupId.toString(), lookupKey)
            )
        }
    }

    fun membership(): Map<Long, Set<String>> {
        val out = HashMap<Long, MutableSet<String>>()
        db.readableDatabase.rawQuery("SELECT group_id, lookup_key FROM grp_member", null).use { c ->
            while (c.moveToNext()) {
                out.getOrPut(c.getLong(0)) { HashSet() }.add(c.getString(1))
            }
        }
        return out
    }
}
