package com.lephono.bisto.core

import java.text.Normalizer
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * General Tree Builder (Batch B): several named trees, each rooted at
 * "self", built from independent nodes. A node is an *instance* that
 * references a contact (lookup key + name/number snapshot); the same
 * contact may appear as many independent nodes in one tree or across
 * trees, and removing a node never touches the contact.
 *
 * Structure per node:
 *  - unlimited ordered children below it (unlimited depth), and
 *  - at most one LEFT side node and one RIGHT side node beside it,
 *    each with its own typed relation and its own nested subtree
 *    (children + side nodes), distinct from the children below.
 *
 * Every non-root node carries the relation it holds to its anchor
 * (the node it hangs from, whether as child, left or right). Relation
 * types are managed in Settings > Contacts > Tree > Relationship
 * Manager: built-in defaults plus user customs, each with a
 * repeatable flag that is ENFORCED here — a non-repeatable relation
 * (Father, Mother, Husband, …) may occur at most once among the nodes
 * directly attached to one anchor. A repeatable relation may also
 * carry a user-set maximum ([RelationDef.maxCount], 0 = unlimited),
 * so "limited-repeat" types (e.g. at most two Wives per node) are
 * enforced the same way. Enforcement is per node instance, not per
 * contact, because nodes are independent.
 *
 * Pure logic, no Android imports: migration from the old single
 * [FamilyTree], layout, search, reorder and undo history are all
 * unit-testable.
 */
object TreeBuilder {

    const val SELF = "self"

    data class RelationDef(
        val id: String,
        /** User-given name for custom relations; "" for built-ins (localised by id). */
        val customName: String = "",
        val repeatable: Boolean = true,
        val builtin: Boolean = false,
        /**
         * Limited-repeat cap: the most nodes carrying this relation that
         * may be attached to one anchor. 0 = no explicit cap (unlimited
         * when [repeatable], once when not). Ignored while
         * [repeatable] is false, where the cap is always 1; the stored
         * value is kept so turning repeatable back on restores it.
         */
        val maxCount: Int = 0
    ) {
        /**
         * The cap actually enforced per anchor, or null for unlimited:
         * non-repeatable is always 1, repeatable honours [maxCount]
         * when set. A repeatable cap of 1 is honoured as 1 (the
         * Manager UI steers users to non-repeatable for that instead).
         */
        val effectiveLimit: Int?
            get() = when {
                !repeatable -> 1
                maxCount > 0 -> maxCount.coerceAtMost(MAX_RELATION_COUNT)
                else -> null
            }
    }

    /** Sanity ceiling for a user-set [RelationDef.maxCount]. */
    const val MAX_RELATION_COUNT = 999

    /** Built-in relation types with their default repeatable flags. */
    val DEFAULT_RELATIONS: List<RelationDef> = listOf(
        RelationDef("father", repeatable = false, builtin = true),
        RelationDef("mother", repeatable = false, builtin = true),
        RelationDef("parent", repeatable = false, builtin = true),
        RelationDef("grandfather", repeatable = false, builtin = true),
        RelationDef("grandmother", repeatable = false, builtin = true),
        RelationDef("grandparent", repeatable = true, builtin = true),
        RelationDef("husband", repeatable = false, builtin = true),
        RelationDef("wife", repeatable = false, builtin = true),
        RelationDef("spouse", repeatable = false, builtin = true),
        RelationDef("son", repeatable = true, builtin = true),
        RelationDef("daughter", repeatable = true, builtin = true),
        RelationDef("child", repeatable = true, builtin = true),
        RelationDef("grandson", repeatable = true, builtin = true),
        RelationDef("granddaughter", repeatable = true, builtin = true),
        RelationDef("grandchild", repeatable = true, builtin = true),
        RelationDef("brother", repeatable = true, builtin = true),
        RelationDef("sister", repeatable = true, builtin = true),
        RelationDef("sibling", repeatable = true, builtin = true),
        RelationDef("uncle", repeatable = true, builtin = true),
        RelationDef("aunt", repeatable = true, builtin = true),
        RelationDef("uncle_aunt", repeatable = true, builtin = true),
        RelationDef("nephew", repeatable = true, builtin = true),
        RelationDef("niece", repeatable = true, builtin = true),
        RelationDef("nephew_niece", repeatable = true, builtin = true),
        RelationDef("cousin", repeatable = true, builtin = true),
        RelationDef("partner", repeatable = true, builtin = true),
        RelationDef("friend", repeatable = true, builtin = true),
        RelationDef("colleague", repeatable = true, builtin = true),
        RelationDef("manager", repeatable = false, builtin = true),
        RelationDef("employee", repeatable = true, builtin = true),
        RelationDef("member", repeatable = true, builtin = true),
        RelationDef("family", repeatable = true, builtin = true)
    )

    data class Node(
        val id: String,
        val contactKey: String,
        val name: String,
        val number: String = "",
        /** Relation this node holds to its anchor; [SELF] for a root. */
        val relationId: String = SELF,
        val children: List<String> = emptyList(),
        val leftId: String? = null,
        val rightId: String? = null,
        val collapsed: Boolean = false
    ) {
        /** Directly attached node ids: children, then left, then right. */
        val attached: List<String>
            get() = children + listOfNotNull(leftId, rightId)
    }

    data class Tree(
        val id: String,
        val name: String,
        val rootId: String = "",
        val nodes: Map<String, Node> = emptyMap()
    ) {
        fun node(id: String?): Node? = id?.let { nodes[it] }
        val root: Node? get() = nodes[rootId]
    }

    data class Workspace(
        val trees: List<Tree> = emptyList(),
        val activeTreeId: String = "",
        val relationships: List<RelationDef> = DEFAULT_RELATIONS
    ) {
        val activeTree: Tree?
            get() = trees.firstOrNull { it.id == activeTreeId } ?: trees.firstOrNull()
        fun tree(id: String): Tree? = trees.firstOrNull { it.id == id }
        fun relation(id: String): RelationDef? =
            relationships.firstOrNull { it.id == id }
    }

    enum class Slot { CHILD, LEFT, RIGHT }

    enum class Problem {
        NOT_FOUND, SIDE_OCCUPIED, NON_REPEATABLE, UNKNOWN_RELATION,
        ROOT, DUPLICATE_ID, INVALID, RELATION_IN_USE, BUILTIN,
        /** A limited-repeat cap ([RelationDef.maxCount]) is already full. */
        RELATION_LIMIT
    }

    sealed class Result {
        data class Ok(val workspace: Workspace, val nodeId: String = "") : Result()
        data class Failed(val problem: Problem, val detail: String = "") : Result()
    }

    private fun ok(ws: Workspace, nodeId: String = "") = Result.Ok(ws, nodeId)
    private fun fail(p: Problem, detail: String = "") = Result.Failed(p, detail)

    /** Missing built-ins are (re)added; user flag edits and customs are kept. */
    fun ensureDefaults(ws: Workspace): Workspace {
        val byId = ws.relationships.associateBy { it.id }
        val merged = (DEFAULT_RELATIONS.map { def ->
            byId[def.id]?.copy(builtin = true, customName = "") ?: def
        } + ws.relationships.filter { rel ->
            DEFAULT_RELATIONS.none { it.id == rel.id }
        }).map { rel ->
            // A restored/hand-edited cap outside the sane range is
            // clamped, never trusted as-is.
            rel.copy(maxCount = rel.maxCount.coerceIn(0, MAX_RELATION_COUNT))
        }
        val active = when {
            ws.trees.any { it.id == ws.activeTreeId } -> ws.activeTreeId
            else -> ws.trees.firstOrNull()?.id ?: ""
        }
        return ws.copy(relationships = merged, activeTreeId = active)
    }

    // ---- Trees ---------------------------------------------------------------

    fun createTree(
        ws: Workspace, treeId: String, name: String, root: Node
    ): Result {
        if (treeId.isBlank() || root.id.isBlank()) return fail(Problem.INVALID)
        if (ws.tree(treeId) != null) return fail(Problem.DUPLICATE_ID)
        val tree = Tree(
            id = treeId,
            name = name.trim(),
            rootId = root.id,
            nodes = mapOf(root.id to root.copy(relationId = SELF))
        )
        return ok(
            ws.copy(trees = ws.trees + tree, activeTreeId = treeId), root.id
        )
    }

    fun renameTree(ws: Workspace, treeId: String, name: String): Result {
        if (name.isBlank()) return fail(Problem.INVALID)
        if (ws.tree(treeId) == null) return fail(Problem.NOT_FOUND)
        return ok(ws.copy(trees = ws.trees.map {
            if (it.id == treeId) it.copy(name = name.trim()) else it
        }))
    }

    fun deleteTree(ws: Workspace, treeId: String): Result {
        if (ws.tree(treeId) == null) return fail(Problem.NOT_FOUND)
        val trees = ws.trees.filterNot { it.id == treeId }
        return ok(
            ws.copy(
                trees = trees,
                activeTreeId = if (ws.activeTreeId == treeId) {
                    trees.firstOrNull()?.id ?: ""
                } else {
                    ws.activeTreeId
                }
            )
        )
    }

    fun setActive(ws: Workspace, treeId: String): Workspace =
        if (ws.tree(treeId) != null) ws.copy(activeTreeId = treeId) else ws

    /** Previous/next tree, wrapping around. No-op with fewer than two trees. */
    fun stepActive(ws: Workspace, delta: Int): Workspace {
        if (ws.trees.size < 2) return ws
        val index = ws.trees.indexOfFirst { it.id == ws.activeTreeId }
            .takeIf { it >= 0 } ?: 0
        val next = Math.floorMod(index + delta, ws.trees.size)
        return ws.copy(activeTreeId = ws.trees[next].id)
    }

    private fun replaceTree(ws: Workspace, tree: Tree): Workspace =
        ws.copy(trees = ws.trees.map { if (it.id == tree.id) tree else it })

    // ---- Nodes ---------------------------------------------------------------

    /** The anchor a node hangs from, and through which slot. Null for root/orphan. */
    fun parentOf(tree: Tree, nodeId: String): Pair<String, Slot>? {
        for (node in tree.nodes.values) {
            if (nodeId in node.children) return node.id to Slot.CHILD
            if (node.leftId == nodeId) return node.id to Slot.LEFT
            if (node.rightId == nodeId) return node.id to Slot.RIGHT
        }
        return null
    }

    /** Node plus everything nested under/beside it. Iterative: any depth. */
    fun subtreeIds(tree: Tree, nodeId: String): Set<String> {
        val out = LinkedHashSet<String>()
        val stack = ArrayDeque<String>()
        if (nodeId in tree.nodes) stack.add(nodeId)
        while (stack.isNotEmpty()) {
            val id = stack.removeLast()
            if (!out.add(id)) continue
            tree.nodes[id]?.attached?.forEach { stack.add(it) }
        }
        return out
    }

    /** Nodes reachable from the root without passing a collapsed node. */
    fun visibleIds(tree: Tree): Set<String> {
        val out = LinkedHashSet<String>()
        val stack = ArrayDeque<String>()
        if (tree.rootId in tree.nodes) stack.add(tree.rootId)
        while (stack.isNotEmpty()) {
            val id = stack.removeLast()
            if (!out.add(id)) continue
            val node = tree.nodes[id] ?: continue
            if (!node.collapsed) node.attached.forEach { stack.add(it) }
        }
        return out
    }

    /**
     * How many nodes directly attached to [anchorId] (children and both
     * side nodes share one count) already carry [relationId].
     * [exceptNodeId] is the node being edited, which never counts
     * against itself. -1 when the anchor does not exist.
     */
    fun relationCountOnAnchor(
        tree: Tree, anchorId: String, relationId: String,
        exceptNodeId: String? = null
    ): Int {
        val anchor = tree.nodes[anchorId] ?: return -1
        return anchor.attached.count { id ->
            id != exceptNodeId && tree.nodes[id]?.relationId == relationId
        }
    }

    /**
     * True when [relationId] may still be attached to [anchorId]:
     * unknown relations and missing anchors never, unlimited repeatable
     * relations always, and capped relations (non-repeatable = cap 1,
     * limited-repeat = [RelationDef.maxCount]) only while the count
     * already attached to the anchor is below the cap
     * ([exceptNodeId] is the node being edited, which does not block
     * itself — so re-saving a node at a full cap stays allowed).
     */
    fun relationAllowed(
        ws: Workspace, tree: Tree, anchorId: String,
        relationId: String, exceptNodeId: String? = null
    ): Boolean {
        val def = ws.relation(relationId) ?: return false
        val count = relationCountOnAnchor(tree, anchorId, relationId, exceptNodeId)
        if (count < 0) return false
        val limit = def.effectiveLimit ?: return true
        return count < limit
    }

    /**
     * The failure for attaching [def] past its cap: the historic
     * once-only problem for non-repeatable types, the limit problem
     * (whose message names the cap) for limited-repeat types.
     */
    private fun limitProblem(def: RelationDef): Problem =
        if (!def.repeatable) Problem.NON_REPEATABLE
        else Problem.RELATION_LIMIT

    /**
     * Attach a brand-new independent node to [anchorId] as a child, or as
     * its single left/right side node. The same contact may be added any
     * number of times; only the node id must be fresh.
     */
    fun addNode(
        ws: Workspace, treeId: String, anchorId: String,
        slot: Slot, node: Node
    ): Result {
        val tree = ws.tree(treeId) ?: return fail(Problem.NOT_FOUND)
        val anchor = tree.nodes[anchorId] ?: return fail(Problem.NOT_FOUND)
        if (node.id.isBlank()) return fail(Problem.INVALID)
        if (node.id in tree.nodes) return fail(Problem.DUPLICATE_ID)
        if (ws.relation(node.relationId) == null) {
            return fail(Problem.UNKNOWN_RELATION, node.relationId)
        }
        when (slot) {
            Slot.LEFT -> if (anchor.leftId != null) {
                return fail(Problem.SIDE_OCCUPIED)
            }
            Slot.RIGHT -> if (anchor.rightId != null) {
                return fail(Problem.SIDE_OCCUPIED)
            }
            Slot.CHILD -> Unit
        }
        if (!relationAllowed(ws, tree, anchorId, node.relationId)) {
            return fail(
                limitProblem(ws.relation(node.relationId)!!), node.relationId
            )
        }
        val newAnchor = when (slot) {
            Slot.CHILD -> anchor.copy(children = anchor.children + node.id)
            Slot.LEFT -> anchor.copy(leftId = node.id)
            Slot.RIGHT -> anchor.copy(rightId = node.id)
        }
        val nodes = tree.nodes + (anchorId to newAnchor) + (node.id to node)
        return ok(replaceTree(ws, tree.copy(nodes = nodes)), node.id)
    }

    /** Change a node's relation to its anchor, repeatable flag enforced. */
    fun editRelation(
        ws: Workspace, treeId: String, nodeId: String, relationId: String
    ): Result {
        val tree = ws.tree(treeId) ?: return fail(Problem.NOT_FOUND)
        val node = tree.nodes[nodeId] ?: return fail(Problem.NOT_FOUND)
        if (nodeId == tree.rootId) return fail(Problem.ROOT)
        if (ws.relation(relationId) == null) {
            return fail(Problem.UNKNOWN_RELATION, relationId)
        }
        val anchorId = parentOf(tree, nodeId)?.first
            ?: return fail(Problem.NOT_FOUND)
        if (!relationAllowed(ws, tree, anchorId, relationId, exceptNodeId = nodeId)) {
            return fail(limitProblem(ws.relation(relationId)!!), relationId)
        }
        val nodes = tree.nodes + (nodeId to node.copy(relationId = relationId))
        return ok(replaceTree(ws, tree.copy(nodes = nodes)), nodeId)
    }

    /** Remove a node and its whole nested branch. The root stays. */
    fun removeNode(ws: Workspace, treeId: String, nodeId: String): Result {
        val tree = ws.tree(treeId) ?: return fail(Problem.NOT_FOUND)
        if (nodeId !in tree.nodes) return fail(Problem.NOT_FOUND)
        if (nodeId == tree.rootId) return fail(Problem.ROOT)
        val gone = subtreeIds(tree, nodeId)
        val nodes = tree.nodes
            .filterKeys { it !in gone }
            .mapValues { (_, node) ->
                node.copy(
                    children = node.children.filterNot { it in gone },
                    leftId = node.leftId?.takeIf { it !in gone },
                    rightId = node.rightId?.takeIf { it !in gone }
                )
            }
        return ok(replaceTree(ws, tree.copy(nodes = nodes)))
    }

    /**
     * Reorder a branch: a child swaps with its previous/next sibling; a
     * side node moves to the other side (swapping with whatever is there).
     */
    fun moveBranch(
        ws: Workspace, treeId: String, nodeId: String, delta: Int
    ): Result {
        val tree = ws.tree(treeId) ?: return fail(Problem.NOT_FOUND)
        val (anchorId, slot) = parentOf(tree, nodeId)
            ?: return fail(Problem.NOT_FOUND)
        val anchor = tree.nodes.getValue(anchorId)
        val newAnchor = when (slot) {
            Slot.CHILD -> {
                val index = anchor.children.indexOf(nodeId)
                val target = index + delta
                if (index < 0 || target !in anchor.children.indices) {
                    return fail(Problem.INVALID)
                }
                val children = anchor.children.toMutableList()
                children[index] = children[target]
                children[target] = nodeId
                anchor.copy(children = children)
            }
            Slot.LEFT, Slot.RIGHT -> {
                if (delta == 0) return fail(Problem.INVALID)
                anchor.copy(leftId = anchor.rightId, rightId = anchor.leftId)
            }
        }
        val nodes = tree.nodes + (anchorId to newAnchor)
        return ok(replaceTree(ws, tree.copy(nodes = nodes)), nodeId)
    }

    fun setCollapsed(
        ws: Workspace, treeId: String, nodeId: String, collapsed: Boolean
    ): Result {
        val tree = ws.tree(treeId) ?: return fail(Problem.NOT_FOUND)
        val node = tree.nodes[nodeId] ?: return fail(Problem.NOT_FOUND)
        val nodes = tree.nodes + (nodeId to node.copy(collapsed = collapsed))
        return ok(replaceTree(ws, tree.copy(nodes = nodes)), nodeId)
    }

    fun setAllCollapsed(ws: Workspace, treeId: String, collapsed: Boolean): Result {
        val tree = ws.tree(treeId) ?: return fail(Problem.NOT_FOUND)
        val nodes = tree.nodes.mapValues { (_, node) ->
            // Leaves have nothing to hide; keep their flag clean.
            node.copy(collapsed = collapsed && node.attached.isNotEmpty())
        }
        return ok(replaceTree(ws, tree.copy(nodes = nodes)))
    }

    /** Expand every ancestor of [nodeId] so a search hit becomes visible. */
    fun expandAncestors(ws: Workspace, treeId: String, nodeId: String): Workspace {
        val tree = ws.tree(treeId) ?: return ws
        var nodes = tree.nodes
        var current = nodeId
        val seen = HashSet<String>()
        while (seen.add(current)) {
            val anchorId = parentOf(tree.copy(nodes = nodes), current)?.first
                ?: break
            val anchor = nodes[anchorId] ?: break
            if (anchor.collapsed) {
                nodes = nodes + (anchorId to anchor.copy(collapsed = false))
            }
            current = anchorId
        }
        return replaceTree(ws, tree.copy(nodes = nodes))
    }

    /** Nodes matching name, number or relation label, in tree order. */
    fun search(
        tree: Tree, query: String, relationLabel: (String) -> String
    ): List<Node> {
        val q = query.trim().lowercase()
        if (q.isBlank()) return emptyList()
        val digits = normalizeSearchDigits(q)
        val order = ArrayList<String>()
        val stack = ArrayDeque<String>()
        if (tree.rootId in tree.nodes) stack.add(tree.rootId)
        val seen = HashSet<String>()
        while (stack.isNotEmpty()) {
            val id = stack.removeLast()
            if (!seen.add(id)) continue
            order.add(id)
            // Reverse so children come out in their stored order.
            tree.nodes[id]?.attached?.asReversed()?.forEach { stack.add(it) }
        }
        return order.mapNotNull { tree.nodes[it] }.filter { node ->
            node.name.lowercase().contains(q) ||
                relationLabel(node.relationId).lowercase().contains(q) ||
                (digits.isNotEmpty() && numberMatches(digits, node.number))
        }
    }

    // ---- Add-node contact search -------------------------------------------------
    //
    // As-you-type matching for the contact picker behind "add node"
    // (and choosing a new tree's root). This replaces reuse of the
    // shared picker, whose number test compared digit strings without
    // guarding the empty case: a letters-only query produced "" and
    // every number "contains" "", so typing a partial name matched
    // every contact that had a number. Matching here is explicit:
    // letter tokens must appear in the (normalised) name, digit tokens
    // must appear in one of the numbers, and a mixed query must
    // satisfy both. An empty query matches everything (the picker
    // shows the full list before typing).

    /**
     * Name normalisation for search: case-folded, accents and Arabic
     * vowel marks stripped, common Arabic letter variants folded
     * (أ/إ/آ→ا, ى→ي, ة→ه, ؤ→و, ئ→ي), tatweel removed, and anything
     * that is not a letter or digit becomes a single space.
     */
    fun normalizeSearchText(text: String): String {
        val decomposed = Normalizer.normalize(text, Normalizer.Form.NFD)
        val out = StringBuilder(decomposed.length)
        for (ch in decomposed) {
            when {
                Character.getType(ch) == Character.NON_SPACING_MARK.toInt() ->
                    Unit
                ch == 'ـ' -> Unit // tatweel
                ch == 'أ' || ch == 'إ' || ch == 'آ' || ch == 'ٱ' ->
                    out.append('ا')
                ch == 'ى' -> out.append('ي')
                ch == 'ة' -> out.append('ه')
                ch == 'ؤ' -> out.append('و')
                ch == 'ئ' -> out.append('ي')
                ch.isLetterOrDigit() -> out.append(ch.lowercaseChar())
                else -> out.append(' ')
            }
        }
        return out.toString().trim().replace(Regex("\\s+"), " ")
    }

    /** ASCII digits only; Arabic-Indic (٠-٩) and Eastern (۰-۹) fold too. */
    fun normalizeSearchDigits(text: String): String {
        val out = StringBuilder(text.length)
        for (ch in text) {
            when (ch) {
                in '0'..'9' -> out.append(ch)
                in '٠'..'٩' -> out.append('0' + (ch - '٠'))
                in '۰'..'۹' -> out.append('0' + (ch - '۰'))
                in '０'..'９' -> out.append('0' + (ch - '０'))
                else -> Unit
            }
        }
        return out.toString()
    }

    /**
     * Partial-number test: [queryDigits] (already normalised) inside
     * [number]'s digits, tolerating formatting, a leading trunk 0
     * typed against a stored country code (0100… vs +20 100…) and the
     * reverse (full international typed, local stored), plus the
     * 00 international prefix on either side.
     */
    fun numberMatches(queryDigits: String, number: String): Boolean {
        if (queryDigits.isEmpty()) return false
        val stored = normalizeSearchDigits(number)
        if (stored.isEmpty()) return false
        val queryVariants = LinkedHashSet<String>()
        queryVariants.add(queryDigits)
        queryVariants.add(queryDigits.removePrefix("00"))
        queryVariants.add(queryDigits.removePrefix("0"))
        // Partial international query against a locally stored number
        // ("+20 111 222" vs "0111 222 …"): also try dropping a 1-3
        // digit country code. Guarded to longer queries so a short
        // partial cannot match by accident.
        if (queryDigits.length >= 8) {
            for (ccLength in 1..3) {
                val rest = queryDigits.drop(ccLength)
                if (rest.length >= 6) {
                    queryVariants.add(rest)
                    queryVariants.add("0$rest")
                }
            }
        }
        val storedVariants = LinkedHashSet<String>()
        storedVariants.add(stored)
        storedVariants.add(stored.removePrefix("00"))
        storedVariants.add(stored.removePrefix("0"))
        for (q in queryVariants) {
            if (q.isEmpty()) continue
            for (n in storedVariants) {
                if (n.isNotEmpty() && n.contains(q)) return true
            }
        }
        // Full international query against a locally stored number (and
        // vice versa): the local form is the tail of the other side.
        // Only for near-complete numbers, so short partials cannot
        // match by accident.
        val localQuery = queryDigits.removePrefix("00").removePrefix("0")
        val localStored = stored.removePrefix("00").removePrefix("0")
        if (localStored.length >= 7 &&
            queryDigits.length > localStored.length &&
            queryDigits.endsWith(localStored)
        ) {
            return true
        }
        if (localQuery.length >= 7 &&
            stored.length > localQuery.length &&
            stored.endsWith(localQuery)
        ) {
            return true
        }
        return false
    }

    /**
     * One contact against an as-you-type [query]: every letter part
     * must match as a partial (normalised) name, and all digits in
     * the query together must match as a partial number on any of
     * [numbers] (so "+20 111 222" works as typed). Blank query
     * matches (full list).
     */
    fun contactMatches(name: String, numbers: List<String>, query: String): Boolean {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return true
        val normalizedName = normalizeSearchText(name)
        // Letter parts must all appear in the name (partial, any
        // order). All digits in the query form ONE partial number, so
        // a formatted "+20 111 222" or "0100 123" is matched as a
        // whole instead of token by token.
        val letterParts = trimmed.split(Regex("\\s+"))
            .map { token -> token.filter { it.isLetter() } }
            .filter { it.isNotEmpty() }
        val nameOk = letterParts.all { part ->
            normalizedName.contains(normalizeSearchText(part))
        }
        if (!nameOk) return false
        val digits = normalizeSearchDigits(trimmed)
        if (digits.isEmpty()) return true
        return numbers.any { numberMatches(digits, it) } ||
            normalizedName.contains(digits)
    }

    /**
     * Ranked picker results: name-prefix hits first, then word-prefix,
     * then other name hits, then number-only hits; alphabetical inside
     * each band. Eligibility (lookup key present, de-duplication) is
     * the caller's validation and is applied before this is called.
     */
    fun <T> searchContacts(
        items: List<T>,
        query: String,
        limit: Int = 60,
        name: (T) -> String,
        numbers: (T) -> List<String>
    ): List<T> {
        val normalizedQuery = normalizeSearchText(query)
        fun rank(item: T): Int {
            if (normalizedQuery.isEmpty()) return 0
            val normalizedName = normalizeSearchText(name(item))
            return when {
                normalizedName.startsWith(normalizedQuery) -> 0
                normalizedName.split(' ').any {
                    it.startsWith(normalizedQuery)
                } -> 1
                normalizedName.contains(normalizedQuery) -> 2
                else -> 3 // matched by number (or mixed tokens)
            }
        }
        return items
            .filter { contactMatches(name(it), numbers(it), query) }
            .sortedWith(
                compareBy<T> { rank(it) }
                    .thenBy { normalizeSearchText(name(it)) }
            )
            .take(limit.coerceAtLeast(0))
    }

    // ---- Relationship Manager --------------------------------------------------

    /** How many nodes across all trees carry [relationId]. */
    fun usageCount(ws: Workspace, relationId: String): Int =
        ws.trees.sumOf { tree ->
            tree.nodes.values.count { it.relationId == relationId }
        }

    fun addRelationship(
        ws: Workspace, id: String, name: String, repeatable: Boolean,
        maxCount: Int = 0
    ): Result {
        if (id.isBlank() || name.isBlank()) return fail(Problem.INVALID)
        if (maxCount !in 0..MAX_RELATION_COUNT) return fail(Problem.INVALID)
        if (ws.relation(id) != null) return fail(Problem.DUPLICATE_ID)
        val def = RelationDef(
            id, name.trim(), repeatable, builtin = false, maxCount = maxCount
        )
        return ok(ws.copy(relationships = ws.relationships + def))
    }

    /**
     * Rename a custom relation and/or change its repeatable flag and
     * limited-repeat cap ([maxCount] null keeps the stored cap, 0
     * clears it to unlimited). Tightening the cap — switching to
     * non-repeatable, or lowering [maxCount] — is refused while some
     * anchor already carries the relation more times than the new cap
     * allows: the definition must never describe a lie, and existing
     * nodes are never silently removed to satisfy it.
     */
    fun updateRelationship(
        ws: Workspace, id: String, name: String?, repeatable: Boolean,
        maxCount: Int? = null
    ): Result {
        val def = ws.relation(id) ?: return fail(Problem.NOT_FOUND)
        if (maxCount != null && maxCount !in 0..MAX_RELATION_COUNT) {
            return fail(Problem.INVALID)
        }
        val updated = def.copy(
            customName = if (def.builtin) "" else (name?.trim() ?: def.customName),
            repeatable = repeatable,
            maxCount = maxCount ?: def.maxCount
        )
        val newLimit = updated.effectiveLimit
        val oldLimit = def.effectiveLimit
        // Only a tightening is checked against existing nodes, so a
        // rename (or loosening) still works on restored/migrated data
        // that already sits over its cap.
        if (newLimit != null &&
            (oldLimit == null || newLimit < oldLimit)
        ) {
            for (tree in ws.trees) {
                for (node in tree.nodes.values) {
                    val count = node.attached.count {
                        tree.nodes[it]?.relationId == id
                    }
                    if (count > newLimit) {
                        return fail(limitProblem(updated), id)
                    }
                }
            }
        }
        if (!def.builtin && updated.customName.isBlank()) {
            return fail(Problem.INVALID)
        }
        return ok(ws.copy(relationships = ws.relationships.map {
            if (it.id == id) updated else it
        }))
    }

    /**
     * Delete a custom relation. Built-ins cannot be deleted (their flag
     * can be changed), and a relation still used by any node is blocked
     * rather than silently orphaning those nodes.
     */
    fun deleteRelationship(ws: Workspace, id: String): Result {
        val def = ws.relation(id) ?: return fail(Problem.NOT_FOUND)
        if (def.builtin) return fail(Problem.BUILTIN, id)
        val used = usageCount(ws, id)
        if (used > 0) return fail(Problem.RELATION_IN_USE, used.toString())
        return ok(ws.copy(relationships = ws.relationships.filterNot { it.id == id }))
    }

    // ---- Sanitize (decode / restore) -------------------------------------------

    /**
     * Keep only what is reachable from the root, first claim wins: a node
     * referenced twice (or in a cycle) keeps its first slot, dangling
     * references are dropped. Deterministic and lossless for valid trees.
     */
    fun sanitize(tree: Tree): Tree {
        if (tree.rootId !in tree.nodes) {
            return tree.copy(rootId = "", nodes = emptyMap())
        }
        val claimed = LinkedHashSet<String>()
        val cleaned = LinkedHashMap<String, Node>()
        // Iterative DFS in stored order (children, left, right).
        val stack = ArrayDeque<String>()
        stack.add(tree.rootId)
        claimed.add(tree.rootId)
        while (stack.isNotEmpty()) {
            val id = stack.removeLast()
            val node = tree.nodes[id] ?: continue
            fun claim(ref: String?): String? =
                ref?.takeIf { it in tree.nodes && claimed.add(it) }
            val children = node.children.mapNotNull { claim(it) }
            val left = claim(node.leftId)
            val right = claim(node.rightId)
            cleaned[id] = node.copy(
                relationId = if (id == tree.rootId) SELF else node.relationId,
                children = children, leftId = left, rightId = right
            )
            // Push reversed so traversal follows stored order.
            listOfNotNull(right, left).forEach { stack.add(it) }
            children.asReversed().forEach { stack.add(it) }
        }
        return tree.copy(nodes = cleaned)
    }

    fun sanitize(ws: Workspace): Workspace = ensureDefaults(
        ws.copy(trees = ws.trees.map { sanitize(it) })
    )

    /**
     * Backup-restore merge: restored trees replace same-id trees and new
     * ones are appended (nothing local is deleted), restored relation
     * definitions win by id, and the restored active tree is honoured.
     */
    fun merge(current: Workspace, restored: Workspace): Workspace {
        val restoredById = restored.trees.associateBy { it.id }
        val trees = current.trees.map { restoredById[it.id] ?: it } +
            restored.trees.filter { r -> current.trees.none { it.id == r.id } }
        val restoredRels = restored.relationships.associateBy { it.id }
        val rels = current.relationships.map { restoredRels[it.id] ?: it } +
            restored.relationships.filter { r ->
                current.relationships.none { it.id == r.id }
            }
        return sanitize(
            Workspace(
                trees = trees,
                activeTreeId = restored.activeTreeId
                    .takeIf { id -> trees.any { it.id == id } }
                    ?: current.activeTreeId,
                relationships = rels
            )
        )
    }

    // ---- Undo / redo -------------------------------------------------------------

    /** Snapshot history; every mutation pushes, undo/redo walk it. */
    data class History(
        val past: List<Workspace> = emptyList(),
        val present: Workspace,
        val future: List<Workspace> = emptyList()
    ) {
        val canUndo: Boolean get() = past.isNotEmpty()
        val canRedo: Boolean get() = future.isNotEmpty()

        fun push(next: Workspace): History =
            if (next == present) this else History(
                past = (past + present).takeLast(MAX),
                present = next,
                future = emptyList()
            )

        fun undo(): History {
            val previous = past.lastOrNull() ?: return this
            return History(past.dropLast(1), previous, listOf(present) + future)
        }

        fun redo(): History {
            val next = future.firstOrNull() ?: return this
            return History(past + present, next, future.drop(1))
        }

        companion object { const val MAX = 60 }
    }

    // ---- Migration from the old single Family Tree -------------------------------

    /**
     * Convert the legacy [FamilyTree.State] graph into one named tree.
     * Breadth-first from the old root: each member becomes one node
     * carrying its relation to the member it was reached from; spouse
     * relations take a side slot when free, everything else becomes a
     * child. Members in disconnected components are attached under the
     * root as "family" so nobody is lost. Cross edges that a tree
     * cannot hold (e.g. father<->mother when both already hang from the
     * root) are the only legacy data not carried over; repeatable flags
     * are not enforced against migrated data, only against new edits.
     */
    fun migrateFamilyTree(
        state: FamilyTree.State, treeId: String, treeName: String
    ): Workspace {
        if (state.members.isEmpty()) {
            return Workspace(relationships = DEFAULT_RELATIONS)
        }
        val rootKey = state.rootKey.takeIf { it in state.members }
            ?: state.members.keys.sorted().first()
        fun nodeId(key: String) = "legacy:$key"
        val nodes = LinkedHashMap<String, Node>()
        fun makeNode(key: String, relationId: String): Node {
            val member = state.members.getValue(key)
            return Node(
                id = nodeId(key),
                contactKey = member.lookupKey,
                name = member.name,
                number = member.number,
                relationId = relationId
            )
        }
        nodes[nodeId(rootKey)] = makeNode(rootKey, SELF)
        val placed = HashSet<String>()
        placed.add(rootKey)
        val queue = ArrayDeque<String>()
        queue.add(rootKey)

        fun attach(anchorKey: String, memberKey: String, kind: String) {
            val relationId = kind.takeIf { k ->
                DEFAULT_RELATIONS.any { it.id == k }
            } ?: "family"
            val anchor = nodes.getValue(nodeId(anchorKey))
            val spouse = FamilyTree.isSpouseKind(kind)
            val updated = when {
                spouse && anchor.rightId == null ->
                    anchor.copy(rightId = nodeId(memberKey))
                spouse && anchor.leftId == null ->
                    anchor.copy(leftId = nodeId(memberKey))
                else -> anchor.copy(children = anchor.children + nodeId(memberKey))
            }
            nodes[nodeId(anchorKey)] = updated
            nodes[nodeId(memberKey)] = makeNode(memberKey, relationId)
            placed.add(memberKey)
            queue.add(memberKey)
        }

        while (true) {
            while (queue.isNotEmpty()) {
                val anchorKey = queue.removeFirst()
                // Spouse edges first so they can claim a side slot before
                // the same member is reached as somebody's child/parent.
                val edges = state.edgesFrom(anchorKey)
                    .sortedBy { if (FamilyTree.isSpouseKind(it.kind)) 0 else 1 }
                for (edge in edges) {
                    if (edge.toKey in state.members && edge.toKey !in placed) {
                        attach(anchorKey, edge.toKey, edge.kind)
                    }
                }
            }
            val remaining = state.members.keys.filter { it !in placed }
                .sorted()
            if (remaining.isEmpty()) break
            // Disconnected component: hang its first member under the root.
            attach(rootKey, remaining.first(), "family")
        }

        val tree = Tree(
            id = treeId, name = treeName,
            rootId = nodeId(rootKey), nodes = nodes
        )
        return Workspace(
            trees = listOf(tree),
            activeTreeId = treeId,
            relationships = DEFAULT_RELATIONS
        )
    }

    // ---- Text colours --------------------------------------------------------------
    //
    // Independently configurable colours for the tree's fixed text.
    // A null colour means "theme default": the UI resolves it from the
    // current Material colour scheme (onSurface / onSurfaceVariant /
    // onPrimary as appropriate), which is contrast-safe in both light
    // and dark mode. A set colour is an ARGB value the user picked and
    // is used verbatim. Persisted by TreeStore outside the workspace,
    // so undo/redo of tree edits never reverts a colour choice.

    data class TextColors(
        /** Node name labels. */
        val nameArgb: Long? = null,
        /** Relationship labels (including the hidden-count suffix). */
        val relationArgb: Long? = null,
        /** Other fixed tree text: circle initials, tree name/count. */
        val otherArgb: Long? = null
    ) {
        val isDefault: Boolean
            get() = nameArgb == null && relationArgb == null &&
                otherArgb == null
    }

    /** Parse "#RRGGBB" / "RRGGBB" / "#AARRGGBB" to ARGB, or null. */
    fun parseHexColor(text: String): Long? {
        val hex = text.trim().removePrefix("#")
        if (hex.length != 6 && hex.length != 8) return null
        if (!hex.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) {
            return null
        }
        val value = hex.toLongOrNull(16) ?: return null
        return if (hex.length == 6) 0xFF000000L or value else value
    }

    /** "#RRGGBB" for an ARGB value (alpha dropped; colours are opaque). */
    fun formatHexColor(argb: Long): String =
        "#%06X".format(argb and 0xFFFFFFL)

    // ---- Node geometry -------------------------------------------------------------
    //
    // One coordinate system for layout, node visuals and connectors:
    // layout units, node centres from [layout]. The UI multiplies
    // every value here — positions, circle, label and connector
    // points alike — by the same zoom scale, so connectors stay
    // attached edge-of-circle to edge-of-circle at any pan/zoom and
    // labels never cover a connector. (Previously node visuals were a
    // fixed 124dp while positions scaled, and side connectors started
    // 62dp from the centre — floating 32dp clear of the 30dp-radius
    // circle — while child connectors started inside the label pill.)

    /** Layout box width per node; labels and channels fit inside it. */
    const val NODE_BOX_WIDTH = 150f
    const val ROW_HEIGHT = 175f
    const val CIRCLE_RADIUS = 30f
    const val LABEL_WIDTH = 124f
    const val LABEL_HEIGHT = 34f
    /** Gap between circle bottom and label top. */
    const val LABEL_GAP = 8f
    /** Child-connector side channel, clear of the label (half = 62). */
    const val CHANNEL_X = 68f

    data class Rect(
        val left: Float, val top: Float,
        val right: Float, val bottom: Float
    )

    /** The label pill under a node centred at [centre]. */
    fun labelRect(centre: Point): Rect = Rect(
        left = centre.x - LABEL_WIDTH / 2f,
        top = centre.y + CIRCLE_RADIUS + LABEL_GAP,
        right = centre.x + LABEL_WIDTH / 2f,
        bottom = centre.y + CIRCLE_RADIUS + LABEL_GAP + LABEL_HEIGHT
    )

    /** Point on [centre]'s circle edge towards [toward]. */
    fun circleEdgePoint(centre: Point, toward: Point): Point {
        val dx = toward.x - centre.x
        val dy = toward.y - centre.y
        val length = hypot(dx, dy)
        if (length == 0f) return Point(centre.x, centre.y + CIRCLE_RADIUS)
        return Point(
            centre.x + dx / length * CIRCLE_RADIUS,
            centre.y + dy / length * CIRCLE_RADIUS
        )
    }

    /**
     * Side-node connector: a straight horizontal line from the edge of
     * the anchor's circle to the edge of the side node's circle. Side
     * nodes share the anchor's row in [layout], so the line runs at
     * circle-centre height, clear above both labels. Physical left
     * stays left and right stays right in every locale: the UI draws
     * in absolute canvas coordinates, never mirrored.
     */
    fun sideConnector(anchor: Point, side: Point): List<Point> = listOf(
        circleEdgePoint(anchor, side),
        circleEdgePoint(side, anchor)
    )

    /**
     * Child connector: edge of the parent's circle to edge of the
     * child's circle, routed around the parent's label pill instead of
     * behind it. It leaves the circle on its lower flank (50° from
     * vertical, towards the child's side), runs to a channel just
     * clear of the label, down to the mid-row bus, across, and into
     * the top edge of the child's circle. Every segment stays clear
     * of both label pills and of the horizontal side connector.
     */
    fun childConnector(parent: Point, child: Point): List<Point> {
        val sign = if (child.x >= parent.x) 1f else -1f
        val angle = Math.toRadians(50.0)
        val start = Point(
            parent.x + sign * CIRCLE_RADIUS * sin(angle).toFloat(),
            parent.y + CIRCLE_RADIUS * cos(angle).toFloat()
        )
        val channelX = parent.x + sign * CHANNEL_X
        // Above the label top (centre + 38), below the circle bottom.
        val jogY = parent.y + CIRCLE_RADIUS + LABEL_GAP / 2f
        val busY = maxOf(
            (parent.y + child.y) / 2f,
            labelRect(parent).bottom + 6f
        )
        val points = listOf(
            start,
            Point(channelX, jogY),
            Point(channelX, busY),
            Point(child.x, busY),
            Point(child.x, child.y - CIRCLE_RADIUS)
        )
        return points.filterIndexed { index, point ->
            index == 0 || point != points[index - 1]
        }
    }

    // ---- Layout ------------------------------------------------------------------

    data class Point(val x: Float, val y: Float)

    private class Block(
        val positions: MutableMap<String, Point>,
        val leftContour: MutableMap<Int, Float>,
        val rightContour: MutableMap<Int, Float>
    ) {
        fun shift(dx: Float, dy: Float, depthDelta: Int = 0): Block {
            val pos = positions.mapValues { (_, p) -> Point(p.x + dx, p.y + dy) }
                .toMutableMap()
            val left = leftContour.entries.associate { (d, v) ->
                (d + depthDelta) to (v + dx)
            }.toMutableMap()
            val right = rightContour.entries.associate { (d, v) ->
                (d + depthDelta) to (v + dx)
            }.toMutableMap()
            return Block(pos, left, right)
        }

        fun absorb(other: Block) {
            positions.putAll(other.positions)
            for ((d, v) in other.leftContour) {
                leftContour[d] = minOf(leftContour[d] ?: Float.MAX_VALUE, v)
            }
            for ((d, v) in other.rightContour) {
                rightContour[d] = maxOf(rightContour[d] ?: -Float.MAX_VALUE, v)
            }
        }
    }

    /**
     * Tidy layout: children in a row below their anchor, centred on it;
     * the left/right side subtrees sit on the anchor's own row, pushed
     * out past everything already placed at each depth (contour merge),
     * so nested side branches never overlap the children below.
     * Collapsed branches are hidden. Coordinates are node centres,
     * root at (0, 0), y growing downwards by [rowHeight] per level.
     */
    fun layout(
        tree: Tree,
        nodeWidth: Float = NODE_BOX_WIDTH,
        rowHeight: Float = ROW_HEIGHT,
        gap: Float = 26f
    ): Map<String, Point> {
        if (tree.rootId !in tree.nodes) return emptyMap()
        return layoutNode(tree, tree.rootId, nodeWidth, rowHeight, gap, HashSet())
            .positions
    }

    private fun layoutNode(
        tree: Tree, nodeId: String,
        nodeWidth: Float, rowHeight: Float, gap: Float,
        visiting: MutableSet<String>
    ): Block {
        val half = nodeWidth / 2f
        val block = Block(
            mutableMapOf(nodeId to Point(0f, 0f)),
            mutableMapOf(0 to -half),
            mutableMapOf(0 to half)
        )
        val node = tree.nodes[nodeId] ?: return block
        if (node.collapsed || !visiting.add(nodeId)) return block

        // Children first, side by side below, then centred on the anchor.
        val childBlocks = node.children
            .filter { it in tree.nodes }
            .map { layoutNode(tree, it, nodeWidth, rowHeight, gap, visiting) }
        if (childBlocks.isNotEmpty()) {
            val placed = ArrayList<Block>()
            var rightContour = HashMap<Int, Float>()
            for (child in childBlocks) {
                var shift = 0f
                if (placed.isNotEmpty()) {
                    shift = -Float.MAX_VALUE
                    for ((depth, leftEdge) in child.leftContour) {
                        val existing = rightContour[depth + 1] ?: continue
                        shift = maxOf(shift, existing + gap - leftEdge)
                    }
                    if (shift == -Float.MAX_VALUE) shift = 0f
                }
                val moved = child.shift(shift, rowHeight, depthDelta = 1)
                placed.add(moved)
                for ((d, v) in moved.rightContour) {
                    rightContour[d] = maxOf(rightContour[d] ?: -Float.MAX_VALUE, v)
                }
            }
            // Anchor x of first/last child = their root positions.
            val firstX = placed.first().let {
                it.positions[node.children.first { c -> c in tree.nodes }]!!.x
            }
            val lastX = placed.last().let {
                it.positions[node.children.last { c -> c in tree.nodes }]!!.x
            }
            val centreShift = -(firstX + lastX) / 2f
            placed.forEach { block.absorb(it.shift(centreShift, 0f)) }
        }

        // Side subtrees on the anchor's row, clear of all contours.
        node.leftId?.takeIf { it in tree.nodes }?.let { leftId ->
            val side = layoutNode(tree, leftId, nodeWidth, rowHeight, gap, visiting)
            var shift = Float.MAX_VALUE
            for ((depth, rightEdge) in side.rightContour) {
                val existing = block.leftContour[depth] ?: continue
                shift = minOf(shift, existing - gap - rightEdge)
            }
            if (shift == Float.MAX_VALUE) shift = -(nodeWidth + gap)
            block.absorb(side.shift(shift, 0f))
        }
        node.rightId?.takeIf { it in tree.nodes }?.let { rightId ->
            val side = layoutNode(tree, rightId, nodeWidth, rowHeight, gap, visiting)
            var shift = -Float.MAX_VALUE
            for ((depth, leftEdge) in side.leftContour) {
                val existing = block.rightContour[depth] ?: continue
                shift = maxOf(shift, existing + gap - leftEdge)
            }
            if (shift == -Float.MAX_VALUE) shift = nodeWidth + gap
            block.absorb(side.shift(shift, 0f))
        }
        visiting.remove(nodeId)
        return block
    }
}
