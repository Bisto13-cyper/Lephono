package com.lephono.bisto.data

import android.content.Context
import com.lephono.bisto.core.TreeBuilder
import org.json.JSONArray
import org.json.JSONObject

/**
 * Persisted Tree Builder workspace (see [TreeBuilder]): all named trees,
 * the active tree and the Relationship Manager definitions, autosaved on
 * every edit so the builder restores exactly as left.
 *
 * First load after the upgrade migrates the legacy single Family Tree
 * ([FamilyTreeStore]) into one named tree and saves it in the new
 * format; the legacy store is left untouched as a fallback. The same
 * JSON shape is what Backup carries (v5+, still current in v6): the
 * workspace — including each relation's limited-repeat cap
 * ([TreeBuilder.RelationDef.maxCount]) — is embedded via [toJson] /
 * [fromJson], so the cap round-trips through backup/restore with no
 * Backup-side change. Tree text colours live under their own key in
 * the same preferences file (wiped with all app data, like the
 * workspace); Backup carries them as a "textColors" object inside
 * its trees section (item 4), using [encodeTextColors] /
 * [decodeTextColors], so they survive export -> wipe -> restore.
 */
object TreeStore {

    private const val KEY = "tree_builder_v1"
    private const val TEXT_COLORS_KEY = "tree_text_colors_v1"

    private fun prefs(context: Context) =
        context.applicationContext
            .getSharedPreferences("lephono_tree_builder", Context.MODE_PRIVATE)

    fun load(context: Context, migratedTreeName: String): TreeBuilder.Workspace {
        return try {
            val raw = prefs(context).getString(KEY, null)
            if (!raw.isNullOrBlank()) {
                decode(raw)
            } else {
                val legacy = FamilyTreeStore.load(context)
                val migrated = TreeBuilder.migrateFamilyTree(
                    legacy, treeId = "tree:legacy", treeName = migratedTreeName
                )
                if (migrated.trees.isNotEmpty()) save(context, migrated)
                migrated
            }
        } catch (t: Throwable) {
            TreeBuilder.Workspace()
        }
    }

    fun save(context: Context, workspace: TreeBuilder.Workspace) {
        prefs(context).edit().putString(KEY, encode(workspace)).apply()
    }

    fun clear(context: Context) {
        prefs(context).edit().remove(KEY).apply()
    }

    // ---- Tree text colours (own key: not undoable; in backup) ----

    fun loadTextColors(context: Context): TreeBuilder.TextColors = try {
        decodeTextColors(prefs(context).getString(TEXT_COLORS_KEY, null))
    } catch (t: Throwable) {
        TreeBuilder.TextColors()
    }

    fun saveTextColors(context: Context, colors: TreeBuilder.TextColors) {
        prefs(context).edit()
            .putString(TEXT_COLORS_KEY, encodeTextColors(colors))
            .apply()
    }

    fun encodeTextColors(colors: TreeBuilder.TextColors): String =
        JSONObject()
            .put("name", colors.nameArgb ?: JSONObject.NULL)
            .put("relation", colors.relationArgb ?: JSONObject.NULL)
            .put("other", colors.otherArgb ?: JSONObject.NULL)
            .toString()

    fun decodeTextColors(raw: String?): TreeBuilder.TextColors {
        if (raw.isNullOrBlank()) return TreeBuilder.TextColors()
        return try {
            val o = JSONObject(raw)
            fun colour(key: String): Long? =
                if (o.isNull(key)) null
                else o.optLong(key, Long.MIN_VALUE)
                    .takeIf { it != Long.MIN_VALUE }
            TreeBuilder.TextColors(
                nameArgb = colour("name"),
                relationArgb = colour("relation"),
                otherArgb = colour("other")
            )
        } catch (t: Throwable) {
            TreeBuilder.TextColors()
        }
    }

    // ---- JSON (tolerant decode: bad rows are skipped, never fatal) ----

    fun encode(workspace: TreeBuilder.Workspace): String =
        toJson(workspace).toString()

    fun decode(raw: String?): TreeBuilder.Workspace {
        if (raw.isNullOrBlank()) return TreeBuilder.Workspace()
        return try {
            fromJson(JSONObject(raw))
        } catch (t: Throwable) {
            TreeBuilder.Workspace()
        }
    }

    fun toJson(workspace: TreeBuilder.Workspace): JSONObject {
        val relationships = JSONArray()
        for (rel in workspace.relationships) {
            relationships.put(
                JSONObject()
                    .put("id", rel.id)
                    .put("name", rel.customName)
                    .put("repeatable", rel.repeatable)
                    .put("builtin", rel.builtin)
                    .put("maxCount", rel.maxCount)
            )
        }
        val trees = JSONArray()
        for (tree in workspace.trees) {
            val nodes = JSONArray()
            for (node in tree.nodes.values) {
                nodes.put(
                    JSONObject()
                        .put("id", node.id)
                        .put("contactKey", node.contactKey)
                        .put("name", node.name)
                        .put("number", node.number)
                        .put("relationId", node.relationId)
                        .put("children", JSONArray(node.children))
                        .put("leftId", node.leftId ?: JSONObject.NULL)
                        .put("rightId", node.rightId ?: JSONObject.NULL)
                        .put("collapsed", node.collapsed)
                )
            }
            trees.put(
                JSONObject()
                    .put("id", tree.id)
                    .put("name", tree.name)
                    .put("rootId", tree.rootId)
                    .put("nodes", nodes)
            )
        }
        return JSONObject()
            .put("activeTreeId", workspace.activeTreeId)
            .put("relationships", relationships)
            .put("trees", trees)
    }

    fun fromJson(root: JSONObject): TreeBuilder.Workspace {
        val relationships = ArrayList<TreeBuilder.RelationDef>()
        val relArray = root.optJSONArray("relationships") ?: JSONArray()
        for (i in 0 until relArray.length()) {
            val o = relArray.optJSONObject(i) ?: continue
            val id = o.optString("id")
            if (id.isBlank() || relationships.any { it.id == id }) continue
            relationships.add(
                TreeBuilder.RelationDef(
                    id = id,
                    customName = o.optString("name"),
                    repeatable = o.optBoolean("repeatable", true),
                    builtin = o.optBoolean("builtin", false),
                    // Absent in pre-cap payloads: 0 = unlimited/once
                    // exactly as the repeatable flag already meant.
                    maxCount = o.optInt("maxCount", 0)
                        .coerceIn(0, TreeBuilder.MAX_RELATION_COUNT)
                )
            )
        }
        val trees = ArrayList<TreeBuilder.Tree>()
        val treeArray = root.optJSONArray("trees") ?: JSONArray()
        for (i in 0 until treeArray.length()) {
            val o = treeArray.optJSONObject(i) ?: continue
            val treeId = o.optString("id")
            if (treeId.isBlank() || trees.any { it.id == treeId }) continue
            val nodes = LinkedHashMap<String, TreeBuilder.Node>()
            val nodeArray = o.optJSONArray("nodes") ?: JSONArray()
            for (j in 0 until nodeArray.length()) {
                val n = nodeArray.optJSONObject(j) ?: continue
                val nodeId = n.optString("id")
                if (nodeId.isBlank() || nodeId in nodes) continue
                val children = ArrayList<String>()
                val childArray = n.optJSONArray("children") ?: JSONArray()
                for (k in 0 until childArray.length()) {
                    childArray.optString(k).takeIf { it.isNotBlank() }
                        ?.let { children.add(it) }
                }
                nodes[nodeId] = TreeBuilder.Node(
                    id = nodeId,
                    contactKey = n.optString("contactKey"),
                    name = n.optString("name"),
                    number = n.optString("number"),
                    relationId = n.optString("relationId")
                        .ifBlank { TreeBuilder.SELF },
                    children = children,
                    leftId = n.optString("leftId").takeIf { it.isNotBlank() },
                    rightId = n.optString("rightId").takeIf { it.isNotBlank() },
                    collapsed = n.optBoolean("collapsed", false)
                )
            }
            trees.add(
                TreeBuilder.Tree(
                    id = treeId,
                    name = o.optString("name"),
                    rootId = o.optString("rootId"),
                    nodes = nodes
                )
            )
        }
        return TreeBuilder.sanitize(
            TreeBuilder.Workspace(
                trees = trees,
                activeTreeId = root.optString("activeTreeId"),
                relationships = relationships.ifEmpty {
                    TreeBuilder.DEFAULT_RELATIONS
                }
            )
        )
    }
}
