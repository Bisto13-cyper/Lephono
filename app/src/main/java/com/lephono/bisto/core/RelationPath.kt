package com.lephono.bisto.core

/**
 * Item 14 (1.9.28): relationship path finder, pure logic. Pick two
 * contacts; find the shortest chain between them over BOTH relation
 * systems — the Relationship Graph edges (ContactMeta relations) and
 * the Tree Builder edges (every named tree) — without merging the
 * two systems' storage: each step remembers which system it came
 * from, and the UI labels it accordingly. Graph ≠ Tree Builder
 * still holds; this only reads both.
 *
 * Direction semantics match the stored models: an edge A -> B of
 * kind "wife" means B is A's wife. Traversing an edge backwards
 * therefore reports the inverse role ("husband"), never the same
 * word — see [Relations.inverseKind] and [inverseTreeKind].
 */
object RelationPath {

    enum class Source { GRAPH, TREE }

    /** One stored directed edge, normalised from either system. */
    data class Edge(
        val fromKey: String,
        val toKey: String,
        /** Relation kind/id of the target relative to the source. */
        val kind: String,
        /** User wording for custom relations; "" for built-ins. */
        val label: String = "",
        /** Reverse wording for custom reciprocal graph edges. */
        val inverseLabel: String = "",
        val source: Source = Source.GRAPH
    )

    /** One hop of a found path, in walk order. */
    data class Step(
        val fromKey: String,
        val toKey: String,
        /** Kind of [toKey] relative to [fromKey] along this hop. */
        val kind: String,
        val label: String,
        val source: Source,
        /** True when the stored edge points the other way. */
        val reversed: Boolean
    )

    sealed class Result {
        /** Same contact picked twice: a zero-hop path. */
        data class Same(val key: String) : Result()

        data class Found(val steps: List<Step>) : Result() {
            /** Contact keys in walk order, start first, end last. */
            val keys: List<String>
                get() = if (steps.isEmpty()) {
                    emptyList()
                } else {
                    listOf(steps.first().fromKey) + steps.map { it.toKey }
                }
            val hops: Int get() = steps.size
        }

        object NoPath : Result()
    }

    /** Graph edges as stored (keyed by source in ContactMeta). */
    fun fromGraph(
        edgesBySource: Map<String, List<Relations.Edge>>
    ): List<Edge> = edgesBySource.values.flatten().map { edge ->
        Edge(
            fromKey = edge.fromKey,
            toKey = edge.toKey,
            kind = edge.kind,
            label = edge.label,
            inverseLabel = edge.inverseLabel,
            source = Source.GRAPH
        )
    }

    /**
     * Tree edges from every named tree: an attached node's
     * relationId is its relation to its anchor, so the edge runs
     * anchor -> node with that kind. Nodes without a contact key
     * (name-only placeholders) cannot be a path endpoint or a bridge
     * between contacts, so they are skipped; the same contact in
     * several trees/nodes is one person and bridges them all.
     */
    fun fromTree(workspace: TreeBuilder.Workspace): List<Edge> {
        val out = ArrayList<Edge>()
        for (tree in workspace.trees) {
            for (node in tree.nodes.values) {
                if (node.contactKey.isBlank()) continue
                for (attachedId in node.attached) {
                    val attached = tree.nodes[attachedId] ?: continue
                    if (attached.contactKey.isBlank()) continue
                    if (attached.contactKey == node.contactKey) continue
                    val def = workspace.relation(attached.relationId)
                    out.add(
                        Edge(
                            fromKey = node.contactKey,
                            toKey = attached.contactKey,
                            kind = attached.relationId,
                            label = def?.customName ?: "",
                            source = Source.TREE
                        )
                    )
                }
            }
        }
        return out
    }

    /**
     * Inverse of a Tree Builder relation id, neutral where gender is
     * unknown (father -> child, uncle -> nephew/niece), mirroring
     * [Relations.inverseKind] for the graph kinds and extending it
     * with the tree-only kinds. Custom ids invert to themselves;
     * their wording is the owner's label either way.
     */
    fun inverseTreeKind(kind: String): String = when (kind) {
        "grandfather", "grandmother", "grandparent" -> "grandchild"
        "grandson", "granddaughter", "grandchild" -> "grandparent"
        "uncle", "aunt", "uncle_aunt" -> "nephew_niece"
        "nephew", "niece", "nephew_niece" -> "uncle_aunt"
        "cousin" -> "cousin"
        "partner" -> "partner"
        "manager" -> "employee"
        "employee" -> "manager"
        "member" -> "member"
        else -> Relations.inverseKind(kind)
    }

    private fun inverseOf(edge: Edge): Pair<String, String> =
        if (edge.source == Source.TREE) {
            inverseTreeKind(edge.kind) to edge.label
        } else {
            val kind = Relations.inverseKind(edge.kind)
            val label = when {
                edge.kind == Relations.CUSTOM ->
                    edge.inverseLabel.ifBlank { edge.label }
                else -> ""
            }
            kind to label
        }

    /**
     * Shortest path (fewest hops) from [fromKey] to [toKey] over
     * [edges], traversing each stored edge either way. Breadth-first,
     * so the first time the target is reached is a shortest chain;
     * neighbours are visited graph-before-tree then by key, so the
     * answer is deterministic when several shortest chains exist.
     * Self-edges and blank keys are ignored.
     */
    fun find(edges: List<Edge>, fromKey: String, toKey: String): Result {
        if (fromKey.isBlank() || toKey.isBlank()) return Result.NoPath
        if (fromKey == toKey) return Result.Same(fromKey)

        // Adjacency with the hop as it would be walked.
        val adjacency = HashMap<String, MutableList<Step>>()
        fun add(step: Step) {
            adjacency.getOrPut(step.fromKey) { ArrayList() }.add(step)
        }
        val seenStored = HashSet<Edge>()
        for (edge in edges) {
            if (edge.fromKey.isBlank() || edge.toKey.isBlank()) continue
            if (edge.fromKey == edge.toKey) continue
            if (!seenStored.add(edge)) continue
            add(
                Step(
                    edge.fromKey, edge.toKey, edge.kind, edge.label,
                    edge.source, reversed = false
                )
            )
            val (inverseKind, inverseLabel) = inverseOf(edge)
            add(
                Step(
                    edge.toKey, edge.fromKey, inverseKind, inverseLabel,
                    edge.source, reversed = true
                )
            )
        }
        for (steps in adjacency.values) {
            steps.sortWith(
                compareBy<Step> { it.source.ordinal }
                    .thenBy { it.toKey }
                    .thenBy { it.kind }
            )
        }

        val previous = HashMap<String, Step>()
        val visited = HashSet<String>()
        val queue = ArrayDeque<String>()
        visited.add(fromKey)
        queue.add(fromKey)
        while (queue.isNotEmpty()) {
            val current = queue.removeFirst()
            for (step in adjacency[current].orEmpty()) {
                if (!visited.add(step.toKey)) continue
                previous[step.toKey] = step
                if (step.toKey == toKey) {
                    val path = ArrayList<Step>()
                    var cursor: String? = toKey
                    while (cursor != null && cursor != fromKey) {
                        val hop = previous[cursor] ?: break
                        path.add(hop)
                        cursor = hop.fromKey
                    }
                    path.reverse()
                    return Result.Found(path)
                }
                queue.add(step.toKey)
            }
        }
        return Result.NoPath
    }
}
