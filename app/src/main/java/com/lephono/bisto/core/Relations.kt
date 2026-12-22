package com.lephono.bisto.core

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure relationship-graph logic (Batch 4, spec §6). No Android imports so the
 * inverse-label table, reciprocal bookkeeping and layout are unit-testable.
 *
 * Direction semantics, matching the stored model: an edge A -> B labelled
 * "wife" means **B is A's wife** (the label is the target's role relative to
 * the source). The reciprocal edge B -> A must therefore carry the inverse
 * role ("husband"), never the same word again. Where the other person's
 * gender is unknown the inverse is the neutral role (child / parent /
 * sibling) rather than a guess.
 */
object Relations {

    // Built-in kinds. spouse/family/colleague/custom pre-date the graph and
    // keep their stored values; the rest are new in Batch 4.
    const val WIFE = "wife"
    const val HUSBAND = "husband"
    const val SPOUSE = "spouse"
    const val FATHER = "father"
    const val MOTHER = "mother"
    const val PARENT = "parent"
    const val SON = "son"
    const val DAUGHTER = "daughter"
    const val CHILD = "child"
    const val BROTHER = "brother"
    const val SISTER = "sister"
    const val SIBLING = "sibling"
    const val FAMILY = "family"
    const val FRIEND = "friend"
    const val COLLEAGUE = "colleague"
    const val CUSTOM = "custom"

    val KINDS = listOf(
        WIFE, HUSBAND, SPOUSE, FATHER, MOTHER, PARENT, SON, DAUGHTER, CHILD,
        BROTHER, SISTER, SIBLING, FAMILY, FRIEND, COLLEAGUE, CUSTOM
    )

    // How the reverse direction is handled.
    const val MODE_ONEWAY = "oneway"
    const val MODE_RECIPROCAL = "reciprocal"
    const val MODE_CUSTOM_RECIPROCAL = "custom_reciprocal"
    val MODES = listOf(MODE_ONEWAY, MODE_RECIPROCAL, MODE_CUSTOM_RECIPROCAL)

    /**
     * The role the source holds relative to the target, i.e. the kind the
     * reverse edge must carry. Gendered kinds invert to the neutral role
     * when the other side's gender is not recorded (father -> child, not a
     * guessed son/daughter); symmetric kinds invert to themselves.
     */
    fun inverseKind(kind: String): String = when (kind) {
        WIFE -> HUSBAND
        HUSBAND -> WIFE
        SPOUSE -> SPOUSE
        FATHER, MOTHER, PARENT -> CHILD
        SON, DAUGHTER, CHILD -> PARENT
        BROTHER, SISTER, SIBLING -> SIBLING
        FAMILY -> FAMILY
        FRIEND -> FRIEND
        COLLEAGUE -> COLLEAGUE
        else -> CUSTOM
    }

    /** One directed edge. [label] is only meaningful for [CUSTOM]. */
    data class Edge(
        val fromKey: String,
        val toKey: String,
        val toName: String,
        val kind: String,
        val label: String = "",
        val mode: String = MODE_ONEWAY,
        /** Wording for the reverse direction (custom reciprocal). */
        val inverseLabel: String = "",
        /** Links the two halves of a reciprocal pair; "" for one-way/legacy. */
        val pairId: String = ""
    )

    /**
     * Build an edge from stored fields. Legacy records (pre-Batch 4) have no
     * mode/inverse/pair fields at all: they load as one-way, exactly the
     * behaviour they were created with, and are never rewritten silently.
     */
    fun fromStored(
        fromKey: String,
        toKey: String,
        toName: String,
        kind: String?,
        label: String?,
        mode: String?,
        inverseLabel: String?,
        pairId: String?
    ): Edge = Edge(
        fromKey = fromKey,
        toKey = toKey,
        toName = toName,
        kind = kind?.takeIf { it.isNotBlank() } ?: CUSTOM,
        label = label ?: "",
        mode = mode?.takeIf { it in MODES } ?: MODE_ONEWAY,
        inverseLabel = inverseLabel ?: "",
        pairId = pairId ?: ""
    )

    enum class Problem { SELF, DUPLICATE, CONTRADICTORY, NOT_FOUND }

    sealed class Result {
        data class Ok(val edges: Map<String, List<Edge>>) : Result()
        data class Failed(val problem: Problem) : Result()
    }

    private fun MutableMap<String, MutableList<Edge>>.put(edge: Edge) {
        getOrPut(edge.fromKey) { ArrayList() }.add(edge)
    }

    private fun copyOf(
        edges: Map<String, List<Edge>>
    ): MutableMap<String, MutableList<Edge>> =
        edges.mapValues { ArrayList(it.value) }.toMutableMap()

    /** The reverse half a reciprocal [edge] requires, given the source name. */
    fun reverseOf(edge: Edge, fromName: String): Edge = Edge(
        fromKey = edge.toKey,
        toKey = edge.fromKey,
        toName = fromName,
        kind = if (edge.mode == MODE_CUSTOM_RECIPROCAL) CUSTOM
        else inverseKind(edge.kind),
        label = when {
            edge.mode == MODE_CUSTOM_RECIPROCAL -> edge.inverseLabel
            edge.kind == CUSTOM -> edge.inverseLabel.ifBlank { edge.label }
            else -> ""
        },
        mode = edge.mode,
        inverseLabel = if (edge.kind == CUSTOM) edge.label else "",
        pairId = edge.pairId
    )

    /**
     * Add [edge] (with its reverse half when reciprocal) to [edges], keyed by
     * source lookup key. Invariants: no self-edges; at most one directed edge
     * per ordered pair, so a second kind towards the same person is a
     * duplicate to edit, not stack; a reciprocal add whose reverse direction
     * already exists as an unrelated edge is contradictory unless it already
     * says exactly what the reverse half would say, in which case the two
     * are adopted as a pair.
     */
    fun add(
        edges: Map<String, List<Edge>>,
        edge: Edge,
        fromName: String,
        newPairId: () -> String
    ): Result {
        if (edge.fromKey == edge.toKey) return Result.Failed(Problem.SELF)
        val existingForward = edges[edge.fromKey].orEmpty()
            .firstOrNull { it.toKey == edge.toKey }
        if (existingForward != null) return Result.Failed(Problem.DUPLICATE)

        val reciprocal = edge.mode != MODE_ONEWAY
        val pairId = if (reciprocal) edge.pairId.ifBlank { newPairId() } else ""
        val forward = edge.copy(pairId = pairId)
        val work = copyOf(edges)
        work.put(forward)
        if (reciprocal) {
            val reverse = reverseOf(forward, fromName)
            val existingReverse = edges[edge.toKey].orEmpty()
                .firstOrNull { it.toKey == edge.fromKey }
            when {
                existingReverse == null -> work.put(reverse)
                existingReverse.kind == reverse.kind &&
                    existingReverse.label == reverse.label -> {
                    // Adopt: link the pre-existing reverse as the pair half.
                    val list = work.getOrPut(edge.toKey) { ArrayList() }
                    val i = list.indexOf(existingReverse)
                    list[i] = existingReverse.copy(
                        mode = forward.mode,
                        inverseLabel = reverse.inverseLabel,
                        pairId = pairId
                    )
                }
                else -> return Result.Failed(Problem.CONTRADICTORY)
            }
        }
        return Result.Ok(work)
    }

    /**
     * Remove [edge]; a reciprocal pair half (same pairId, reverse direction)
     * goes with it so the two directions never disagree. A legacy one-way
     * edge removes only itself.
     */
    fun remove(edges: Map<String, List<Edge>>, edge: Edge): Result {
        val forward = edges[edge.fromKey].orEmpty()
            .firstOrNull { it.toKey == edge.toKey }
            ?: return Result.Failed(Problem.NOT_FOUND)
        val work = copyOf(edges)
        work[edge.fromKey]?.remove(forward)
        if (forward.pairId.isNotBlank()) {
            work[edge.toKey]?.removeAll {
                it.toKey == edge.fromKey && it.pairId == forward.pairId
            }
        }
        return Result.Ok(work)
    }

    /**
     * Replace [old] with [new] atomically: on any problem the original map
     * is returned untouched via [Result.Failed]. Changing target, kind,
     * label or mode all go through here so pair halves stay consistent.
     */
    fun edit(
        edges: Map<String, List<Edge>>,
        old: Edge,
        new: Edge,
        fromName: String,
        newPairId: () -> String
    ): Result {
        val removed = remove(edges, old)
        if (removed is Result.Failed) return removed
        // Keep the pair identity across an edit of the same two people.
        val candidate = if (
            new.fromKey == old.fromKey && new.toKey == old.toKey &&
            new.mode != MODE_ONEWAY
        ) new.copy(pairId = old.pairId) else new
        return add((removed as Result.Ok).edges, candidate, fromName, newPairId)
    }

    /** Every lookup key touched by at least one edge. */
    fun involvedKeys(edges: Map<String, List<Edge>>): Set<String> {
        val out = LinkedHashSet<String>()
        for ((from, list) in edges) for (e in list) {
            out.add(from); out.add(e.toKey)
        }
        return out
    }

    // ---- Layout (deterministic; positions in graph units) ----

    data class Point(val x: Float, val y: Float)

    /** Even ring layout; keys sorted so the result never depends on input order. */
    fun circularLayout(keys: Collection<String>): Map<String, Point> {
        val sorted = keys.distinct().sorted()
        if (sorted.isEmpty()) return emptyMap()
        if (sorted.size == 1) return mapOf(sorted[0] to Point(0f, 0f))
        val radius = max(150f, sorted.size * 34f)
        return sorted.mapIndexed { i, key ->
            val angle = 2.0 * PI * i / sorted.size - PI / 2.0
            key to Point(
                (radius * cos(angle)).toFloat(),
                (radius * sin(angle)).toFloat()
            )
        }.toMap()
    }

    /**
     * Deterministic force layout seeded from the ring: fixed iteration count,
     * no randomness, sorted node order — same graph in, same picture out.
     * Springs pull related contacts together, repulsion keeps nodes apart.
     */
    fun forceLayout(
        keys: Collection<String>,
        edges: List<Edge>,
        iterations: Int = 160
    ): Map<String, Point> {
        val sorted = keys.distinct().sorted()
        if (sorted.size <= 2) return circularLayout(sorted)
        val pos = circularLayout(sorted).toMutableMap()
        val links = edges
            .filter { it.fromKey in pos && it.toKey in pos && it.fromKey != it.toKey }
            .map { it.fromKey to it.toKey }
            .distinctBy { setOf(it.first, it.second) }
        val restLength = 190f
        repeat(iterations) { step ->
            val cooling = 1f - step.toFloat() / iterations
            val force = sorted.associateWith { Point(0f, 0f) }.toMutableMap()
            // Repulsion between every pair.
            for (i in sorted.indices) for (j in i + 1 until sorted.size) {
                val a = pos.getValue(sorted[i]); val b = pos.getValue(sorted[j])
                var dx = a.x - b.x; var dy = a.y - b.y
                var dist = sqrt(dx * dx + dy * dy)
                if (dist < 1f) { dx = 1f; dy = 0f; dist = 1f }
                val push = min(90000f / (dist * dist), 24f) * cooling
                val fx = dx / dist * push; val fy = dy / dist * push
                force[sorted[i]] = force.getValue(sorted[i]).let {
                    Point(it.x + fx, it.y + fy)
                }
                force[sorted[j]] = force.getValue(sorted[j]).let {
                    Point(it.x - fx, it.y - fy)
                }
            }
            // Springs along relationship edges.
            for ((aKey, bKey) in links) {
                val a = pos.getValue(aKey); val b = pos.getValue(bKey)
                val dx = b.x - a.x; val dy = b.y - a.y
                val dist = max(sqrt(dx * dx + dy * dy), 1f)
                val pull = (dist - restLength) * 0.012f * cooling
                val fx = dx / dist * pull; val fy = dy / dist * pull
                force[aKey] = force.getValue(aKey).let { Point(it.x + fx, it.y + fy) }
                force[bKey] = force.getValue(bKey).let { Point(it.x - fx, it.y - fy) }
            }
            // Gentle centring so disconnected clusters stay in view.
            for (key in sorted) {
                val p = pos.getValue(key); val f = force.getValue(key)
                pos[key] = Point(
                    p.x + f.x - p.x * 0.002f * cooling,
                    p.y + f.y - p.y * 0.002f * cooling
                )
            }
        }
        return pos
    }
}
