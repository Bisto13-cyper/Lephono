package com.lephono.bisto.data

import android.content.Context
import com.lephono.bisto.core.FamilyTree
import org.json.JSONArray
import org.json.JSONObject

/**
 * Persisted Family Tree (see [FamilyTree]): its own SharedPreferences file,
 * completely separate from the relationship graph's ContactMeta store and
 * from contact groups. Members are contact references (lookup key +
 * snapshot); nothing here writes to the contacts provider.
 */
object FamilyTreeStore {

    private const val KEY = "tree_v1"

    private fun prefs(context: Context) =
        context.applicationContext
            .getSharedPreferences("lephono_family_tree", Context.MODE_PRIVATE)

    fun load(context: Context): FamilyTree.State = try {
        decode(prefs(context).getString(KEY, null))
    } catch (t: Throwable) {
        FamilyTree.State()
    }

    fun save(context: Context, state: FamilyTree.State) {
        prefs(context).edit().putString(KEY, encode(state)).apply()
    }

    fun clear(context: Context) {
        prefs(context).edit().remove(KEY).apply()
    }

    // ---- JSON (tolerant decode: bad rows are skipped, never fatal) ----

    fun encode(state: FamilyTree.State): String {
        val members = JSONArray()
        for (member in state.members.values.sortedBy { it.lookupKey }) {
            members.put(
                JSONObject()
                    .put("key", member.lookupKey)
                    .put("name", member.name)
                    .put("number", member.number)
            )
        }
        val edges = JSONArray()
        for (edge in state.edges) {
            edges.put(
                JSONObject()
                    .put("from", edge.fromKey)
                    .put("to", edge.toKey)
                    .put("kind", edge.kind)
            )
        }
        return JSONObject()
            .put("root", state.rootKey)
            .put("members", members)
            .put("edges", edges)
            .toString()
    }

    fun decode(raw: String?): FamilyTree.State {
        if (raw.isNullOrBlank()) return FamilyTree.State()
        return try {
            val root = JSONObject(raw)
            val members = LinkedHashMap<String, FamilyTree.Member>()
            val memberArray = root.optJSONArray("members") ?: JSONArray()
            for (i in 0 until memberArray.length()) {
                val o = memberArray.optJSONObject(i) ?: continue
                val key = o.optString("key")
                if (key.isBlank() || key in members) continue
                members[key] = FamilyTree.Member(
                    lookupKey = key,
                    name = o.optString("name"),
                    number = o.optString("number")
                )
            }
            val edges = ArrayList<FamilyTree.Edge>()
            val seen = HashSet<Pair<String, String>>()
            val edgeArray = root.optJSONArray("edges") ?: JSONArray()
            for (i in 0 until edgeArray.length()) {
                val o = edgeArray.optJSONObject(i) ?: continue
                val from = o.optString("from")
                val to = o.optString("to")
                val kind = o.optString("kind")
                if (from !in members || to !in members || from == to ||
                    kind.isBlank() || !seen.add(from to to)
                ) {
                    continue
                }
                edges.add(FamilyTree.Edge(from, to, kind))
            }
            // Repair a missing inverse half rather than rendering a
            // one-sided relationship (e.g. after a partial write).
            val repaired = ArrayList(edges)
            for (edge in edges) {
                if (seen.add(edge.toKey to edge.fromKey)) {
                    repaired.add(
                        FamilyTree.Edge(
                            edge.toKey, edge.fromKey,
                            FamilyTree.inverseKind(edge.kind)
                        )
                    )
                }
            }
            val rootKey = root.optString("root")
                .takeIf { it in members }
                ?: members.keys.firstOrNull() ?: ""
            FamilyTree.State(members, repaired, rootKey)
        } catch (t: Throwable) {
            FamilyTree.State()
        }
    }
}
