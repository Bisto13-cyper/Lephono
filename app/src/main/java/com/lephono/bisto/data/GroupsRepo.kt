package com.lephono.bisto.data

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import com.lephono.bisto.core.Group
import com.lephono.bisto.core.Phones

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

    fun rename(id: Long, title: String): Boolean {
        if (title.isBlank()) return false
        val values = ContentValues().apply { put("title", title.trim()) }
        return db.writableDatabase.update("grp", values, "id = ?", arrayOf(id.toString())) > 0
    }

    /** [image] is an app-private file:// URI from GroupImages, or null to clear it. */
    fun setImage(id: Long, image: String?): Boolean {
        val values = ContentValues()
        if (image == null) values.putNull("image") else values.put("image", image)
        return db.writableDatabase.update("grp", values, "id = ?", arrayOf(id.toString())) > 0
    }

    fun imageOf(id: Long): String? {
        db.readableDatabase.rawQuery(
            "SELECT image FROM grp WHERE id = ?", arrayOf(id.toString())
        ).use { c ->
            if (c.moveToFirst() && !c.isNull(0)) return c.getString(0)
        }
        return null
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

    // ---- Members that are bare numbers (not saved contacts) -------------------
    // grp_member is keyed by lookup_key; a number member uses a synthetic
    // "number:<normalized>" key so no schema change is needed and existing
    // membership reads keep working. The UI resolves such keys to a number row,
    // and group call/message include them alongside contact members.

    fun setMemberNumber(groupId: Long, number: String, member: Boolean) {
        val key = numberKey(number) ?: return
        setMember(groupId, key, member)
    }

    fun memberNumbers(groupId: Long): List<String> =
        members(groupId).mapNotNull { numberFromKey(it) }.sorted()

    companion object {
        const val NUMBER_KEY_PREFIX = "number:"

        /** Synthetic membership key for a bare [number], or null when it has no digits. */
        fun numberKey(number: String): String? {
            val normalized = Phones.normalize(number)
            return if (Phones.digits(normalized).isEmpty()) null
            else NUMBER_KEY_PREFIX + normalized
        }

        fun isNumberKey(key: String): Boolean = key.startsWith(NUMBER_KEY_PREFIX)

        fun numberFromKey(key: String): String? =
            if (isNumberKey(key)) key.removePrefix(NUMBER_KEY_PREFIX)
                .takeIf { it.isNotBlank() }
            else null
    }
}
