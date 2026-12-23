package com.lephono.bisto.core

/**
 * Family Tree (1.9.14): a hierarchical family structure that is fully
 * independent of the relationship graph ([Relations] / ContactMeta). It has
 * its own members and edges and its own store; adding someone here never
 * creates a graph relation, and graph relations never appear here.
 *
 * Members are *references* to contacts (lookup key + name/number snapshot):
 * a contact can be a member at most once, and removing a member never
 * touches the contact itself. Every relationship is stored in both
 * directions with the correct inverse kind (father <-> child,
 * grandfather <-> grandchild, uncle -> nephew/niece, …), so the tree reads
 * consistently from any member's point of view.
 *
 * Direction semantics match [Relations]: an edge A -> B labelled "father"
 * means **B is A's father**.
 */
object FamilyTree {

    const val FATHER = "father"
    const val MOTHER = "mother"
    const val PARENT = "parent"
    const val GRANDFATHER = "grandfather"
    const val GRANDMOTHER = "grandmother"
    const val GRANDPARENT = "grandparent"
    const val SON = "son"
    const val DAUGHTER = "daughter"
    const val CHILD = "child"
    const val GRANDSON = "grandson"
    const val GRANDDAUGHTER = "granddaughter"
    const val GRANDCHILD = "grandchild"
    const val BROTHER = "brother"
    const val SISTER = "sister"
    const val SIBLING = "sibling"
    const val HUSBAND = "husband"
    const val WIFE = "wife"
    const val SPOUSE = "spouse"
    const val UNCLE = "uncle"
    const val AUNT = "aunt"
    const val UNCLE_AUNT = "uncle_aunt"
    const val NEPHEW = "nephew"
    const val NIECE = "niece"
    const val NEPHEW_NIECE = "nephew_niece"
    const val COUSIN = "cousin"

    /** Kinds offered when adding a relative, ancestors first. */
    val KINDS = listOf(
        FATHER, MOTHER, PARENT,
        GRANDFATHER, GRANDMOTHER, GRANDPARENT,
        UNCLE, AUNT,
        BROTHER, SISTER, SIBLING,
        HUSBAND, WIFE, SPOUSE,
        COUSIN,
        SON, DAUGHTER, CHILD,
        NEPHEW, NIECE,
        GRANDSON, GRANDDAUGHTER, GRANDCHILD
    )

    /** The kind the reverse edge must carry (neutral where gender is unknown). */
    fun inverseKind(kind: String): String = when (kind) {
        FATHER, MOTHER, PARENT -> CHILD
        GRANDFATHER, GRANDMOTHER, GRANDPARENT -> GRANDCHILD
        SON, DAUGHTER, CHILD -> PARENT
        GRANDSON, GRANDDAUGHTER, GRANDCHILD -> GRANDPARENT
        BROTHER, SISTER, SIBLING -> SIBLING
        HUSBAND -> WIFE
        WIFE -> HUSBAND
        SPOUSE -> SPOUSE
        UNCLE, AUNT, UNCLE_AUNT -> NEPHEW_NIECE
        NEPHEW, NIECE, NEPHEW_NIECE -> UNCLE_AUNT
        COUSIN -> COUSIN
        else -> SIBLING
    }

    /**
     * Generation of the member relative to the anchor: parents one row up
     * (-1), grandparents two (-2), children +1, grandchildren +2,
     * siblings/spouses/cousins on the same row.
     */
    fun generationDelta(kind: String): Int = when (kind) {
        FATHER, MOTHER, PARENT, UNCLE, AUNT, UNCLE_AUNT -> -1
        GRANDFATHER, GRANDMOTHER, GRANDPARENT -> -2
        SON, DAUGHTER, CHILD, NEPHEW, NIECE, NEPHEW_NIECE -> 1
        GRANDSON, GRANDDAUGHTER, GRANDCHILD -> 2
        else -> 0
    }

    fun isParentKind(kind: String): Boolean =
        kind in setOf(FATHER, MOTHER, PARENT)

    fun isChildKind(kind: String): Boolean =
        kind in setOf(SON, DAUGHTER, CHILD)

    fun isSpouseKind(kind: String): Boolean =
        kind in setOf(HUSBAND, WIFE, SPOUSE)

    data class Member(
        val lookupKey: String,
        val name: String,
        val number: String = ""
    )

    /** Directed edge; both halves of a pair are always stored. */
    data class Edge(val fromKey: String, val toKey: String, val kind: String)

    data class State(
        val members: Map<String, Member> = emptyMap(),
        val edges: List<Edge> = emptyList(),
        val rootKey: String = ""
    ) {
        fun member(key: String): Member? = members[key]
        fun edgesFrom(key: String): List<Edge> = edges.filter { it.fromKey == key }
        fun edgeBetween(from: String, to: String): Edge? =
            edges.firstOrNull { it.fromKey == from && it.toKey == to }
    }

    enum class Problem { SELF, DUPLICATE, CONTRADICTORY, NOT_FOUND, UNKNOWN_ANCHOR }

    sealed class Result {
        data class Ok(val state: State) : Result()
        data class Failed(val problem: Problem) : Result()
    }

    /** Add the root ("me") or refresh its snapshot; never duplicates. */
    fun setRoot(state: State, member: Member): State =
        state.copy(
            members = state.members + (member.lookupKey to member),
            rootKey = member.lookupKey
        )

    /**
     * Add [member] as [anchorKey]'s [kind] relative. An already-present
     * contact is reused (no duplicate member) and simply gains the edge.
     * Fails on self, an existing relationship between the pair, or a
     * generation contradiction (e.g. making a parent also a child, or a
     * spouse of their own parent) — those must be edited, not stacked.
     */
    fun addRelative(
        state: State,
        anchorKey: String,
        member: Member,
        kind: String
    ): Result {
        if (anchorKey == member.lookupKey) return Result.Failed(Problem.SELF)
        if (anchorKey !in state.members && state.members.isNotEmpty()) {
            return Result.Failed(Problem.UNKNOWN_ANCHOR)
        }
        if (state.edgeBetween(anchorKey, member.lookupKey) != null ||
            state.edgeBetween(member.lookupKey, anchorKey) != null
        ) {
            return Result.Failed(Problem.DUPLICATE)
        }
        val generations = generations(state)
        val anchorGen = generations[anchorKey]
        val memberGen = generations[member.lookupKey]
        if (anchorGen != null && memberGen != null &&
            memberGen != anchorGen + generationDelta(kind)
        ) {
            return Result.Failed(Problem.CONTRADICTORY)
        }
        val members = state.members + (member.lookupKey to member)
        val edges = state.edges +
            Edge(anchorKey, member.lookupKey, kind) +
            Edge(member.lookupKey, anchorKey, inverseKind(kind))
        return Result.Ok(
            state.copy(
                members = members,
                edges = edges,
                rootKey = state.rootKey.ifBlank { anchorKey }
            )
        )
    }

    /** Change the relationship between a pair, keeping both halves inverse. */
    fun editRelation(
        state: State,
        anchorKey: String,
        memberKey: String,
        kind: String
    ): Result {
        if (anchorKey == memberKey) return Result.Failed(Problem.SELF)
        if (state.edgeBetween(anchorKey, memberKey) == null) {
            return Result.Failed(Problem.NOT_FOUND)
        }
        val without = state.copy(
            edges = state.edges.filterNot {
                (it.fromKey == anchorKey && it.toKey == memberKey) ||
                    (it.fromKey == memberKey && it.toKey == anchorKey)
            }
        )
        val generations = generations(without)
        val anchorGen = generations[anchorKey]
        val memberGen = generations[memberKey]
        if (anchorGen != null && memberGen != null &&
            memberGen != anchorGen + generationDelta(kind)
        ) {
            return Result.Failed(Problem.CONTRADICTORY)
        }
        return Result.Ok(
            without.copy(
                edges = without.edges +
                    Edge(anchorKey, memberKey, kind) +
                    Edge(memberKey, anchorKey, inverseKind(kind))
            )
        )
    }

    /** Remove only the relationship pair; both members stay in the tree. */
    fun removeRelation(state: State, anchorKey: String, memberKey: String): Result {
        if (state.edgeBetween(anchorKey, memberKey) == null) {
            return Result.Failed(Problem.NOT_FOUND)
        }
        return Result.Ok(
            state.copy(
                edges = state.edges.filterNot {
                    (it.fromKey == anchorKey && it.toKey == memberKey) ||
                        (it.fromKey == memberKey && it.toKey == anchorKey)
                }
            )
        )
    }

    /**
     * Remove a member and every edge touching them. The contact itself is
     * untouched. Removing the root promotes the first remaining member.
     */
    fun removeMember(state: State, key: String): State {
        if (key !in state.members) return state
        val members = state.members - key
        return state.copy(
            members = members,
            edges = state.edges.filterNot { it.fromKey == key || it.toKey == key },
            rootKey = if (state.rootKey == key) {
                members.keys.sorted().firstOrNull() ?: ""
            } else {
                state.rootKey
            }
        )
    }

    /**
     * Generation per member (root = 0, ancestors negative). Constraints
     * propagate along edges; disconnected members form their own component
     * starting at 0 so they still render in a sensible row.
     */
    fun generations(state: State): Map<String, Int> {
        val result = HashMap<String, Int>()
        val adjacency = HashMap<String, MutableList<Pair<String, Int>>>()
        for (edge in state.edges) {
            adjacency.getOrPut(edge.fromKey) { ArrayList() }
                .add(edge.toKey to generationDelta(edge.kind))
        }
        val starts = listOf(state.rootKey) +
            state.members.keys.sorted().filter { it != state.rootKey }
        for (start in starts) {
            if (start.isBlank() || start !in state.members || start in result) {
                continue
            }
            result[start] = 0
            val queue = ArrayDeque<String>()
            queue.add(start)
            while (queue.isNotEmpty()) {
                val key = queue.removeFirst()
                val gen = result.getValue(key)
                for ((next, delta) in adjacency[key].orEmpty()) {
                    if (next !in result && next in state.members) {
                        result[next] = gen + delta
                        queue.add(next)
                    }
                }
            }
        }
        return result
    }

    data class Point(val x: Float, val y: Float)

    /**
     * Hierarchical layout: one row per generation (ancestors above the
     * root, descendants below), members ordered within a row by the
     * average position of their relatives (barycentre passes) so parents
     * sit over their children and spouses stay adjacent. Deterministic.
     */
    fun layout(
        state: State,
        columnSpacing: Float = 190f,
        rowSpacing: Float = 185f
    ): Map<String, Point> {
        if (state.members.isEmpty()) return emptyMap()
        val gens = generations(state)
        val rows = state.members.keys
            .groupBy { gens[it] ?: 0 }
            .toSortedMap()
        // Initial order: root first in its row, then by name.
        val order = HashMap<Int, MutableList<String>>()
        for ((gen, keys) in rows) {
            order[gen] = keys.sortedWith(
                compareBy<String> { if (it == state.rootKey) 0 else 1 }
                    .thenBy { state.members[it]?.name?.lowercase() ?: it }
            ).toMutableList()
        }
        fun positions(): Map<String, Float> {
            val pos = HashMap<String, Float>()
            for ((_, keys) in order) {
                keys.forEachIndexed { index, key ->
                    pos[key] = (index - (keys.size - 1) / 2f) * columnSpacing
                }
            }
            return pos
        }
        val neighbours = HashMap<String, MutableSet<String>>()
        for (edge in state.edges) {
            neighbours.getOrPut(edge.fromKey) { HashSet() }.add(edge.toKey)
            neighbours.getOrPut(edge.toKey) { HashSet() }.add(edge.fromKey)
        }
        // Barycentre ordering passes, top row down then bottom row up.
        repeat(4) { pass ->
            val pos = positions()
            val genOrder = if (pass % 2 == 0) order.keys.sorted()
            else order.keys.sortedDescending()
            for (gen in genOrder) {
                val keys = order.getValue(gen)
                val scored = keys.map { key ->
                    val linked = neighbours[key].orEmpty()
                        .mapNotNull { pos[it] }
                    val score = if (linked.isEmpty()) {
                        pos[key] ?: 0f
                    } else {
                        linked.average().toFloat()
                    }
                    key to score
                }
                order[gen] = scored
                    .sortedWith(
                        compareBy<Pair<String, Float>> { it.second }
                            .thenBy {
                                state.members[it.first]?.name?.lowercase()
                                    ?: it.first
                            }
                    )
                    .map { it.first }
                    .toMutableList()
            }
        }
        val pos = positions()
        return state.members.keys.associateWith { key ->
            Point(pos[key] ?: 0f, (gens[key] ?: 0) * rowSpacing)
        }
    }
}
