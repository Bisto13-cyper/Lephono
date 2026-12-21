package com.lephono.bisto.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Lephono-local contact tags (1.9): named, coloured labels managed in Settings
 * and assigned to contacts from the add/edit screens. The system provider has
 * no tag concept (groups are the closest thing and mean something else), so
 * definitions and assignments live app-private in their own preferences file,
 * keyed by contact lookup key like styles/groups/meta. Nothing leaves the
 * device and other apps never see tags.
 */
object ContactTags {

    data class Tag(val id: String, val name: String, val color: Int)

    /** Swatches offered in Settings and the inline tag creator (ARGB). */
    val PALETTE: List<Int> = listOf(
        0xFF5B8DEF.toInt(), // blue
        0xFF34A853.toInt(), // green
        0xFFF29900.toInt(), // amber
        0xFFE8710A.toInt(), // orange
        0xFFD93025.toInt(), // red
        0xFF9334E6.toInt(), // purple
        0xFFE91E63.toInt(), // pink
        0xFF00897B.toInt(), // teal
        0xFF6D4C41.toInt(), // brown
        0xFF5F6368.toInt() // grey
    )

    private const val PREFS = "lephono_contact_tags"
    private const val KEY_TAGS = "tags"
    private const val PREFIX_ASSIGN = "assign_"

    /** Prefix marking a tag created inline in the editor, not yet persisted. */
    const val STAGED_PREFIX = "staged:"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun all(context: Context): List<Tag> {
        val raw = prefs(context).getString(KEY_TAGS, null) ?: return emptyList()
        return try {
            val array = JSONArray(raw)
            val out = ArrayList<Tag>(array.length())
            for (i in 0 until array.length()) {
                val o = array.optJSONObject(i) ?: continue
                val id = o.optString("id")
                val name = o.optString("name").trim()
                if (id.isBlank() || name.isBlank()) continue
                out.add(Tag(id, name, o.optInt("color", PALETTE[0])))
            }
            out.sortedBy { it.name.lowercase() }
        } catch (t: Throwable) {
            emptyList()
        }
    }

    private fun store(context: Context, tags: List<Tag>) {
        val array = JSONArray()
        tags.forEach { tag ->
            array.put(
                JSONObject().put("id", tag.id).put("name", tag.name)
                    .put("color", tag.color)
            )
        }
        prefs(context).edit().putString(KEY_TAGS, array.toString()).apply()
    }

    /**
     * Create a tag, or return the existing one when the name is already taken
     * (case-insensitive) so the inline creator can never make duplicates.
     * Null only for a blank name.
     */
    fun create(context: Context, name: String, color: Int = PALETTE[0]): Tag? {
        val clean = name.trim()
        if (clean.isBlank()) return null
        val existing = all(context)
        existing.firstOrNull { it.name.equals(clean, ignoreCase = true) }
            ?.let { return it }
        val tag = Tag(UUID.randomUUID().toString(), clean, color)
        store(context, existing + tag)
        return tag
    }

    /** Rename; false for a blank name or a name another tag already has. */
    fun rename(context: Context, id: String, name: String): Boolean {
        val clean = name.trim()
        if (clean.isBlank()) return false
        val tags = all(context)
        if (tags.any { it.id != id && it.name.equals(clean, ignoreCase = true) }) {
            return false
        }
        if (tags.none { it.id == id }) return false
        store(context, tags.map { if (it.id == id) it.copy(name = clean) else it })
        return true
    }

    fun recolor(context: Context, id: String, color: Int) {
        val tags = all(context)
        if (tags.none { it.id == id }) return
        store(context, tags.map { if (it.id == id) it.copy(color = color) else it })
    }

    /** Delete the definition and strip it from every contact's assignments. */
    fun delete(context: Context, id: String) {
        store(context, all(context).filter { it.id != id })
        val editor = prefs(context).edit()
        for ((lookupKey, ids) in assignments(context)) {
            if (id in ids) {
                val next = ids - id
                if (next.isEmpty()) {
                    editor.remove(PREFIX_ASSIGN + lookupKey)
                } else {
                    editor.putString(
                        PREFIX_ASSIGN + lookupKey,
                        JSONArray(next.toList()).toString()
                    )
                }
            }
        }
        editor.apply()
    }

    fun idsFor(context: Context, lookupKey: String): Set<String> {
        val raw = prefs(context).getString(PREFIX_ASSIGN + lookupKey, null)
            ?: return emptySet()
        return try {
            val array = JSONArray(raw)
            val out = LinkedHashSet<String>()
            for (i in 0 until array.length()) {
                array.optString(i).takeIf { it.isNotBlank() }?.let { out.add(it) }
            }
            out
        } catch (t: Throwable) {
            emptySet()
        }
    }

    fun tagsFor(context: Context, lookupKey: String): List<Tag> {
        val ids = idsFor(context, lookupKey)
        if (ids.isEmpty()) return emptyList()
        return all(context).filter { it.id in ids }
    }

    /** Replace one contact's assignments. Staged ids must be resolved first. */
    fun setFor(context: Context, lookupKey: String, ids: Set<String>) {
        val clean = ids.filter { it.isNotBlank() && !it.startsWith(STAGED_PREFIX) }
        val editor = prefs(context).edit()
        if (clean.isEmpty()) {
            editor.remove(PREFIX_ASSIGN + lookupKey)
        } else {
            editor.putString(
                PREFIX_ASSIGN + lookupKey,
                JSONArray(clean).toString()
            )
        }
        editor.apply()
    }

    /** Every assignment, keyed by contact lookup key (list filtering). */
    fun assignments(context: Context): Map<String, Set<String>> {
        val out = HashMap<String, Set<String>>()
        for (key in prefs(context).all.keys) {
            if (key.startsWith(PREFIX_ASSIGN)) {
                val lookupKey = key.removePrefix(PREFIX_ASSIGN)
                val ids = idsFor(context, lookupKey)
                if (ids.isNotEmpty()) out[lookupKey] = ids
            }
        }
        return out
    }

    /** How many contacts carry [id] (Settings delete confirmation). */
    fun countFor(context: Context, id: String): Int =
        assignments(context).values.count { id in it }

    /**
     * Turn editor-staged selections into real tag ids at Save time: entries
     * created inline (`staged:<name>`) become real tags now, everything else
     * passes through. This is what keeps "no changes until Save" true even
     * for a tag invented while editing.
     */
    fun resolveStaged(context: Context, selected: Set<String>): Set<String> {
        val out = LinkedHashSet<String>()
        for (id in selected) {
            if (id.startsWith(STAGED_PREFIX)) {
                val name = id.removePrefix(STAGED_PREFIX)
                // Same colour the staged chip showed in the editor.
                val color = PALETTE[Math.floorMod(name.hashCode(), PALETTE.size)]
                create(context, name, color)?.let { out.add(it.id) }
            } else if (id.isNotBlank()) {
                out.add(id)
            }
        }
        return out
    }
}
