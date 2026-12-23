package com.lephono.bisto.data

import android.content.Context
import com.lephono.bisto.core.TagDefs
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Lephono-local contact tags (1.9, completed Batch 10 / spec §13): named,
 * coloured, categorised labels. Global definitions are managed in Settings
 * (Contacts > Tags) and seeded once with examples (Family/Friend/Work,
 * Mobile/Home/Office, Personal/Work) the user can edit or delete. A tag
 * created inline for one contact stays contact-specific unless the user
 * explicitly makes it global — creating it never alters the global list.
 * Phone/email-category tags can attach to one specific number/address.
 *
 * Tags are descriptive labels only; they are not relationship links (that
 * is ContactMeta relations + the Relationship Graph). The system provider
 * has no tag concept, so definitions and assignments live app-private in
 * their own preferences file, keyed by contact lookup key. Nothing leaves
 * the device and other apps never see tags. Pre-Batch-10 data (flat tags,
 * id assignments) loads unchanged as general-category global tags.
 */
object ContactTags {

    data class Tag(
        val id: String,
        val name: String,
        val color: Int,
        val category: String = TagDefs.GENERAL,
        /** True for a definition that exists only for one contact. */
        val local: Boolean = false
    )

    /** A phone/email tag attached to one specific field value. */
    data class FieldTag(val tagId: String, val kind: String, val value: String)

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
    private const val KEY_SEEDED = "seeded_v10"
    private const val PREFIX_ASSIGN = "assign_"
    private const val PREFIX_LOCAL = "local_"
    private const val PREFIX_FIELD = "field_"

    /** Legacy prefix marking a tag created inline in the editor. */
    const val STAGED_PREFIX = "staged:"

    /** Prefix of a contact-specific definition id. */
    const val LOCAL_PREFIX = "local:"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Global definitions, seeding the spec examples exactly once. */
    fun all(context: Context): List<Tag> {
        val stored = readTags(prefs(context).getString(KEY_TAGS, null), local = false)
        if (prefs(context).getBoolean(KEY_SEEDED, false)) return stored
        val have = stored.map { TagDefs.key(it.category, it.name) }.toSet()
        var nextColor = stored.size
        val seeded = TagDefs.SEEDS
            .filter { TagDefs.key(it.category, it.name) !in have }
            .map { seed ->
                Tag(
                    UUID.randomUUID().toString(), seed.name,
                    PALETTE[nextColor++ % PALETTE.size], seed.category
                )
            }
        val merged = (stored + seeded).sortedWith(
            compareBy({ it.category.lowercase() }, { it.name.lowercase() })
        )
        prefs(context).edit().putBoolean(KEY_SEEDED, true).apply()
        store(context, merged)
        return merged
    }

    private fun readTags(raw: String?, local: Boolean): List<Tag> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val array = JSONArray(raw)
            val out = ArrayList<Tag>(array.length())
            for (i in 0 until array.length()) {
                val o = array.optJSONObject(i) ?: continue
                val id = o.optString("id")
                val name = o.optString("name").trim()
                if (id.isBlank() || name.isBlank()) continue
                out.add(
                    Tag(
                        id, name, o.optInt("color", PALETTE[0]),
                        TagDefs.normalizeCategory(o.optString("category")),
                        local
                    )
                )
            }
            out.sortedWith(
                compareBy({ it.category.lowercase() }, { it.name.lowercase() })
            )
        } catch (t: Throwable) {
            emptyList()
        }
    }

    private fun encodeTags(tags: List<Tag>): String {
        val array = JSONArray()
        tags.forEach { tag ->
            array.put(
                JSONObject().put("id", tag.id).put("name", tag.name)
                    .put("color", tag.color)
                    .put("category", TagDefs.normalizeCategory(tag.category))
            )
        }
        return array.toString()
    }

    private fun store(context: Context, tags: List<Tag>) {
        prefs(context).edit().putString(KEY_TAGS, encodeTags(tags)).apply()
    }

    /** Every category in use plus the built-ins, built-ins first. */
    fun categories(context: Context): List<String> {
        val used = all(context).map { it.category }
        val extra = used.filter { cat ->
            TagDefs.BUILT_IN_CATEGORIES.none { it.equals(cat, ignoreCase = true) }
        }.distinctBy { it.lowercase() }.sortedBy { it.lowercase() }
        return TagDefs.BUILT_IN_CATEGORIES + extra
    }

    /**
     * Create a global tag, or return the existing one when the same
     * category + name is already taken (case-insensitive) so duplicates
     * can never form. The same name in another category is a different
     * tag. Null only for a blank name.
     */
    fun create(
        context: Context, name: String, color: Int = PALETTE[0],
        category: String = TagDefs.GENERAL
    ): Tag? {
        val clean = TagDefs.normalizeName(name)
        if (clean.isBlank()) return null
        val cat = TagDefs.normalizeCategory(category)
        val existing = all(context)
        existing.firstOrNull { TagDefs.sameDefinition(it.category, it.name, cat, clean) }
            ?.let { return it }
        val tag = Tag(UUID.randomUUID().toString(), clean, color, cat)
        store(context, existing + tag)
        return tag
    }

    /** Rename; false for a blank name or a clash inside the same category. */
    fun rename(context: Context, id: String, name: String): Boolean {
        val clean = TagDefs.normalizeName(name)
        if (clean.isBlank()) return false
        val tags = all(context)
        val self = tags.firstOrNull { it.id == id } ?: return false
        if (tags.any {
                it.id != id &&
                    TagDefs.sameDefinition(it.category, it.name, self.category, clean)
            }
        ) {
            return false
        }
        store(context, tags.map { if (it.id == id) it.copy(name = clean) else it })
        return true
    }

    /** Move a global tag to another category; false on a clash there. */
    fun recategorize(context: Context, id: String, category: String): Boolean {
        val cat = TagDefs.normalizeCategory(category)
        val tags = all(context)
        val self = tags.firstOrNull { it.id == id } ?: return false
        if (tags.any {
                it.id != id &&
                    TagDefs.sameDefinition(it.category, it.name, cat, self.name)
            }
        ) {
            return false
        }
        store(context, tags.map { if (it.id == id) it.copy(category = cat) else it })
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
            val fields = fieldTagsFor(context, lookupKey)
            if (fields.any { it.tagId == id }) {
                editor.putString(
                    PREFIX_FIELD + lookupKey,
                    encodeFieldTags(fields.filter { it.tagId != id })
                )
            }
        }
        editor.apply()
    }

    // ---- Contact-specific definitions -----------------------------------
    // Stored per contact, never in the global list. Their ids join the
    // same assignment set, so filtering/counts keep working; only the
    // definition lookup knows the difference.

    fun localFor(context: Context, lookupKey: String): List<Tag> =
        if (lookupKey.isBlank()) emptyList()
        else readTags(
            prefs(context).getString(PREFIX_LOCAL + lookupKey, null), local = true
        )

    /** Global definitions plus this contact's own, for the editor. */
    fun allForContact(context: Context, lookupKey: String): List<Tag> =
        all(context) + localFor(context, lookupKey)

    /**
     * Create (or reuse) a contact-specific tag. The global definitions are
     * not read for writing and never change here.
     */
    fun createLocal(
        context: Context, lookupKey: String, name: String,
        color: Int = PALETTE[0], category: String = TagDefs.GENERAL
    ): Tag? {
        val clean = TagDefs.normalizeName(name)
        if (clean.isBlank() || lookupKey.isBlank()) return null
        val cat = TagDefs.normalizeCategory(category)
        val existing = localFor(context, lookupKey)
        existing.firstOrNull {
            TagDefs.sameDefinition(it.category, it.name, cat, clean)
        }?.let { return it }
        val tag = Tag(
            LOCAL_PREFIX + UUID.randomUUID().toString(), clean, color, cat,
            local = true
        )
        prefs(context).edit()
            .putString(PREFIX_LOCAL + lookupKey, encodeTags(existing + tag))
            .apply()
        return tag
    }

    /** Drop local definitions the contact no longer carries. */
    private fun pruneLocal(context: Context, lookupKey: String, keepIds: Set<String>) {
        val existing = localFor(context, lookupKey)
        if (existing.isEmpty()) return
        val kept = existing.filter { it.id in keepIds }
        val editor = prefs(context).edit()
        if (kept.isEmpty()) {
            editor.remove(PREFIX_LOCAL + lookupKey)
        } else if (kept.size != existing.size) {
            editor.putString(PREFIX_LOCAL + lookupKey, encodeTags(kept))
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
        return allForContact(context, lookupKey).filter { it.id in ids }
    }

    /** Replace one contact's assignments. Staged ids must be resolved first. */
    fun setFor(context: Context, lookupKey: String, ids: Set<String>) {
        val clean = ids.filter { it.isNotBlank() && !TagDefs.isStaged(it) }
        pruneLocal(context, lookupKey, clean.toSet())
        val fields = fieldTagsFor(context, lookupKey)
            .filter { it.tagId in clean }
        prefs(context).edit().apply {
            if (fields.isEmpty()) remove(PREFIX_FIELD + lookupKey)
            else putString(PREFIX_FIELD + lookupKey, encodeFieldTags(fields))
        }.apply()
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

    /** Every contact-specific definition, keyed by contact lookup key (backup). */
    fun locals(context: Context): Map<String, List<Tag>> {
        val out = HashMap<String, List<Tag>>()
        for (key in prefs(context).all.keys) {
            if (key.startsWith(PREFIX_LOCAL)) {
                val lookupKey = key.removePrefix(PREFIX_LOCAL)
                val tags = localFor(context, lookupKey)
                if (tags.isNotEmpty()) out[lookupKey] = tags
            }
        }
        return out
    }

    /** Every phone/email field attachment, keyed by lookup key (backup). */
    fun allFieldTags(context: Context): Map<String, List<FieldTag>> {
        val out = HashMap<String, List<FieldTag>>()
        for (key in prefs(context).all.keys) {
            if (key.startsWith(PREFIX_FIELD)) {
                val lookupKey = key.removePrefix(PREFIX_FIELD)
                val fields = fieldTagsFor(context, lookupKey)
                if (fields.isNotEmpty()) out[lookupKey] = fields
            }
        }
        return out
    }

    /**
     * Merge a backup's tags in (restore): global definitions de-duplicate
     * by category+name (ids remapped), contact-local definitions merge per
     * contact the same way, assignments and field attachments union.
     * Nothing existing is removed. Returns definitions added.
     */
    fun importAll(
        context: Context,
        global: List<Tag>,
        locals: Map<String, List<Tag>>,
        assignments: Map<String, Set<String>>,
        fieldTags: Map<String, List<FieldTag>>
    ): Int {
        var added = 0
        val remap = HashMap<String, String>()
        val mergedGlobal = all(context).toMutableList()
        for (tag in global) {
            val existing = mergedGlobal.firstOrNull {
                it.id == tag.id ||
                    TagDefs.sameDefinition(it.category, it.name, tag.category, tag.name)
            }
            if (existing != null) {
                remap[tag.id] = existing.id
            } else {
                mergedGlobal.add(tag.copy(local = false))
                remap[tag.id] = tag.id
                added++
            }
        }
        store(context, mergedGlobal)
        for ((lookupKey, tags) in locals) {
            if (lookupKey.isBlank()) continue
            val merged = localFor(context, lookupKey).toMutableList()
            for (tag in tags) {
                val existing = merged.firstOrNull {
                    it.id == tag.id ||
                        TagDefs.sameDefinition(it.category, it.name, tag.category, tag.name)
                }
                if (existing != null) {
                    remap[tag.id] = existing.id
                } else {
                    val localTag = tag.copy(local = true)
                    merged.add(localTag)
                    remap[tag.id] = localTag.id
                    added++
                }
            }
            prefs(context).edit()
                .putString(PREFIX_LOCAL + lookupKey, encodeTags(merged)).apply()
        }
        for ((lookupKey, ids) in assignments) {
            if (lookupKey.isBlank()) continue
            val mapped = ids.map { remap[it] ?: it }.toSet()
            setFor(context, lookupKey, idsFor(context, lookupKey) + mapped)
        }
        for ((lookupKey, fields) in fieldTags) {
            if (lookupKey.isBlank()) continue
            val mapped = fields.map { it.copy(tagId = remap[it.tagId] ?: it.tagId) }
            val existing = fieldTagsFor(context, lookupKey)
            setFieldTags(context, lookupKey, existing + mapped)
            // Field tags imply the assignment exists.
            val ids = idsFor(context, lookupKey) + mapped.map { it.tagId }
            setFor(context, lookupKey, ids)
            setFieldTags(context, lookupKey, existing + mapped)
        }
        return added
    }

    /** How many contacts carry [id] (Settings delete confirmation). */
    fun countFor(context: Context, id: String): Int =
        assignments(context).values.count { id in it }

    // ---- Field attachment ------------------------------------------------
    // A phone/email-category tag may pin to one number/address. Stored
    // beside the assignment; matching is by normalised value so harmless
    // reformatting of the number keeps the attachment.

    fun fieldTagsFor(context: Context, lookupKey: String): List<FieldTag> {
        val raw = prefs(context).getString(PREFIX_FIELD + lookupKey, null)
            ?: return emptyList()
        return try {
            val array = JSONArray(raw)
            val out = ArrayList<FieldTag>(array.length())
            for (i in 0 until array.length()) {
                val o = array.optJSONObject(i) ?: continue
                val tagId = o.optString("t")
                val kind = o.optString("k")
                val value = o.optString("v")
                if (tagId.isBlank() || value.isBlank()) continue
                if (kind != TagDefs.PHONE && kind != TagDefs.EMAIL) continue
                out.add(FieldTag(tagId, kind, value))
            }
            out
        } catch (t: Throwable) {
            emptyList()
        }
    }

    private fun encodeFieldTags(fields: List<FieldTag>): String {
        val array = JSONArray()
        fields.forEach { f ->
            array.put(
                JSONObject().put("t", f.tagId).put("k", f.kind)
                    .put("v", f.value)
            )
        }
        return array.toString()
    }

    /**
     * Replace one contact's field attachments (ids already resolved).
     * De-duplication is per attachment, so the same tag can label several
     * numbers/addresses of one contact independently.
     */
    fun setFieldTags(context: Context, lookupKey: String, fields: List<FieldTag>) {
        val clean = fields.filter {
            it.tagId.isNotBlank() && it.value.isNotBlank() &&
                (it.kind == TagDefs.PHONE || it.kind == TagDefs.EMAIL)
        }.distinctBy { TagDefs.attachmentKey(it.tagId, it.kind, it.value) }
        val editor = prefs(context).edit()
        if (clean.isEmpty()) {
            editor.remove(PREFIX_FIELD + lookupKey)
        } else {
            editor.putString(PREFIX_FIELD + lookupKey, encodeFieldTags(clean))
        }
        editor.apply()
    }

    /**
     * Migrate legacy contact-level phone/email tags onto the first field
     * (see [TagDefs.legacyFieldAttachments]) and return the contact's full
     * attachment list. Idempotent; tags with no field to land on stay as
     * legacy contact-level assignments.
     */
    fun migrateLegacyFieldTags(
        context: Context,
        lookupKey: String,
        phones: List<String>,
        emails: List<String>
    ): List<FieldTag> {
        if (lookupKey.isBlank()) return emptyList()
        val existing = fieldTagsFor(context, lookupKey)
        val assigned = tagsFor(context, lookupKey).map { it.id to it.category }
        val additions = TagDefs.legacyFieldAttachments(
            assigned,
            existing.map { TagDefs.FieldAttachment(it.tagId, it.kind, it.value) },
            phones, emails
        ).map { FieldTag(it.tagId, it.kind, it.value) }
        if (additions.isEmpty()) return existing
        val merged = existing + additions
        setFieldTags(context, lookupKey, merged)
        return fieldTagsFor(context, lookupKey)
    }

    /** Tags attached to one specific field value, in definition order. */
    fun tagsForField(
        context: Context, lookupKey: String, kind: String, value: String
    ): List<Tag> {
        val ids = fieldTagsFor(context, lookupKey)
            .filter { it.kind == kind && TagDefs.fieldMatches(kind, it.value, value) }
            .map { it.tagId }.toSet()
        if (ids.isEmpty()) return emptyList()
        return allForContact(context, lookupKey).filter { it.id in ids }
    }

    /**
     * Turn editor-staged selections into real tag ids at Save time.
     * `staged-local:` entries become definitions belonging to this contact
     * only; `staged-global:` entries join the global list because the user
     * asked for that. Returns old-id -> new-id for every entry so field
     * attachments staged against a temporary id can be remapped. This is
     * what keeps "no changes until Save" true for an invented tag.
     */
    fun resolveStagedMapped(
        context: Context, lookupKey: String, selected: Set<String>
    ): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        for (id in selected) {
            val staged = TagDefs.decodeStaged(id)
            if (staged == null) {
                if (id.isNotBlank()) out[id] = id
                continue
            }
            // Same colour the staged chip showed in the editor.
            val color = PALETTE[Math.floorMod(
                TagDefs.key(staged.category, staged.name).hashCode(), PALETTE.size
            )]
            val created = if (staged.global) {
                create(context, staged.name, color, staged.category)
            } else {
                createLocal(context, lookupKey, staged.name, color, staged.category)
            }
            created?.let { out[id] = it.id }
        }
        return out
    }

    fun resolveStaged(
        context: Context, lookupKey: String, selected: Set<String>
    ): Set<String> =
        resolveStagedMapped(context, lookupKey, selected).values.toSet()
}
