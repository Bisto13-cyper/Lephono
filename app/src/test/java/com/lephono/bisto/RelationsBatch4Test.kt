package com.lephono.bisto

import com.lephono.bisto.core.Relations
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RelationsBatch4Test {

    private var pairCounter = 0
    private fun pairId() = "pair-${++pairCounter}"

    private fun ok(result: Relations.Result): Map<String, List<Relations.Edge>> {
        assertTrue(result is Relations.Result.Ok)
        return (result as Relations.Result.Ok).edges
    }

    private fun failed(result: Relations.Result): Relations.Problem {
        assertTrue(result is Relations.Result.Failed)
        return (result as Relations.Result.Failed).problem
    }

    @Test
    fun inverseLabelsAreDirectionCorrect() {
        // Spouse pair: never the same gendered word both ways.
        assertEquals(Relations.HUSBAND, Relations.inverseKind(Relations.WIFE))
        assertEquals(Relations.WIFE, Relations.inverseKind(Relations.HUSBAND))
        assertEquals(Relations.SPOUSE, Relations.inverseKind(Relations.SPOUSE))
        // Parent/child: gender unknown on the other side -> neutral inverse.
        assertEquals(Relations.CHILD, Relations.inverseKind(Relations.FATHER))
        assertEquals(Relations.CHILD, Relations.inverseKind(Relations.MOTHER))
        assertEquals(Relations.CHILD, Relations.inverseKind(Relations.PARENT))
        assertEquals(Relations.PARENT, Relations.inverseKind(Relations.SON))
        assertEquals(Relations.PARENT, Relations.inverseKind(Relations.DAUGHTER))
        assertEquals(Relations.PARENT, Relations.inverseKind(Relations.CHILD))
        // Siblings invert to the neutral sibling, symmetric kinds to themselves.
        assertEquals(Relations.SIBLING, Relations.inverseKind(Relations.BROTHER))
        assertEquals(Relations.SIBLING, Relations.inverseKind(Relations.SISTER))
        assertEquals(Relations.SIBLING, Relations.inverseKind(Relations.SIBLING))
        assertEquals(Relations.FAMILY, Relations.inverseKind(Relations.FAMILY))
        assertEquals(Relations.FRIEND, Relations.inverseKind(Relations.FRIEND))
        assertEquals(
            Relations.COLLEAGUE, Relations.inverseKind(Relations.COLLEAGUE)
        )
        assertEquals(Relations.CUSTOM, Relations.inverseKind(Relations.CUSTOM))
    }

    @Test
    fun reciprocalWifeCreatesHusbandReverse() {
        val edges = ok(
            Relations.add(
                emptyMap(),
                Relations.Edge(
                    "p1", "p2", "P2", Relations.WIFE,
                    mode = Relations.MODE_RECIPROCAL
                ),
                fromName = "P1"
            ) { pairId() }
        )
        val forward = edges.getValue("p1").single()
        val reverse = edges.getValue("p2").single()
        assertEquals(Relations.WIFE, forward.kind)
        assertEquals(Relations.HUSBAND, reverse.kind)
        assertEquals("p1", reverse.toKey)
        assertEquals("P1", reverse.toName)
        assertEquals(forward.pairId, reverse.pairId)
        assertTrue(forward.pairId.isNotBlank())
    }

    @Test
    fun oneWayCreatesNoReverse() {
        val edges = ok(
            Relations.add(
                emptyMap(),
                Relations.Edge("a", "b", "B", Relations.FATHER),
                fromName = "A"
            ) { pairId() }
        )
        assertEquals(1, edges.getValue("a").size)
        assertTrue(edges["b"].isNullOrEmpty())
        assertEquals("", edges.getValue("a").single().pairId)
    }

    @Test
    fun customReciprocalKeepsBothWordings() {
        val edges = ok(
            Relations.add(
                emptyMap(),
                Relations.Edge(
                    "a", "b", "B", Relations.CUSTOM,
                    label = "mentor",
                    mode = Relations.MODE_CUSTOM_RECIPROCAL,
                    inverseLabel = "student"
                ),
                fromName = "A"
            ) { pairId() }
        )
        assertEquals("mentor", edges.getValue("a").single().label)
        val reverse = edges.getValue("b").single()
        assertEquals(Relations.CUSTOM, reverse.kind)
        assertEquals("student", reverse.label)
        assertEquals("mentor", reverse.inverseLabel)
    }

    @Test
    fun duplicateAndSelfAndContradictoryAreRejected() {
        val base = ok(
            Relations.add(
                emptyMap(),
                Relations.Edge("a", "b", "B", Relations.FRIEND),
                fromName = "A"
            ) { pairId() }
        )
        // Second kind towards the same person: duplicate, edit instead.
        assertEquals(
            Relations.Problem.DUPLICATE,
            failed(
                Relations.add(
                    base,
                    Relations.Edge("a", "b", "B", Relations.COLLEAGUE),
                    fromName = "A"
                ) { pairId() }
            )
        )
        assertEquals(
            Relations.Problem.SELF,
            failed(
                Relations.add(
                    base,
                    Relations.Edge("a", "a", "A", Relations.FRIEND),
                    fromName = "A"
                ) { pairId() }
            )
        )
        // Reciprocal whose reverse already says something else.
        val oneWayBack = ok(
            Relations.add(
                base,
                Relations.Edge("b", "a", "A", Relations.COLLEAGUE),
                fromName = "B"
            ) { pairId() }
        )
        val withC = ok(
            Relations.add(
                oneWayBack,
                Relations.Edge(
                    "c", "b", "B", Relations.WIFE,
                    mode = Relations.MODE_RECIPROCAL
                ),
                fromName = "C"
            ) { pairId() }
        )
        assertEquals(Relations.HUSBAND, withC.getValue("b")
            .first { it.toKey == "c" }.kind)
        // b -> a exists as colleague; a reciprocal wife a->b needs husband.
        assertEquals(
            Relations.Problem.CONTRADICTORY,
            failed(
                Relations.add(
                    oneWayBack.filterKeys { it != "a" },
                    Relations.Edge(
                        "a", "b", "B", Relations.WIFE,
                        mode = Relations.MODE_RECIPROCAL
                    ),
                    fromName = "A"
                ) { pairId() }
            )
        )
    }

    @Test
    fun matchingExistingReverseIsAdoptedAsPair() {
        var edges = ok(
            Relations.add(
                emptyMap(),
                Relations.Edge("b", "a", "A", Relations.HUSBAND),
                fromName = "B"
            ) { pairId() }
        )
        edges = ok(
            Relations.add(
                edges,
                Relations.Edge(
                    "a", "b", "B", Relations.WIFE,
                    mode = Relations.MODE_RECIPROCAL
                ),
                fromName = "A"
            ) { pairId() }
        )
        val forward = edges.getValue("a").single()
        val reverse = edges.getValue("b").single()
        assertEquals(forward.pairId, reverse.pairId)
        assertEquals(Relations.MODE_RECIPROCAL, reverse.mode)
    }

    @Test
    fun removeDeletesBothPairHalves() {
        var edges = ok(
            Relations.add(
                emptyMap(),
                Relations.Edge(
                    "a", "b", "B", Relations.FATHER,
                    mode = Relations.MODE_RECIPROCAL
                ),
                fromName = "A"
            ) { pairId() }
        )
        assertEquals(Relations.CHILD, edges.getValue("b").single().kind)
        edges = ok(Relations.remove(edges, edges.getValue("a").single()))
        assertTrue(edges["a"].isNullOrEmpty())
        assertTrue(edges["b"].isNullOrEmpty())
        assertEquals(
            Relations.Problem.NOT_FOUND,
            failed(
                Relations.remove(
                    edges, Relations.Edge("a", "b", "B", Relations.FATHER)
                )
            )
        )
    }

    @Test
    fun editKeepsPairConsistentAndIsAtomicOnFailure() {
        val edges = ok(
            Relations.add(
                emptyMap(),
                Relations.Edge(
                    "a", "b", "B", Relations.WIFE,
                    mode = Relations.MODE_RECIPROCAL
                ),
                fromName = "A"
            ) { pairId() }
        )
        val old = edges.getValue("a").single()
        val edited = ok(
            Relations.edit(
                edges, old,
                old.copy(kind = Relations.SPOUSE),
                fromName = "A"
            ) { pairId() }
        )
        assertEquals(Relations.SPOUSE, edited.getValue("a").single().kind)
        assertEquals(Relations.SPOUSE, edited.getValue("b").single().kind)
        assertEquals(old.pairId, edited.getValue("a").single().pairId)

        // Switching to one-way drops the reverse half.
        val oneWay = ok(
            Relations.edit(
                edited, edited.getValue("a").single(),
                edited.getValue("a").single()
                    .copy(mode = Relations.MODE_ONEWAY),
                fromName = "A"
            ) { pairId() }
        )
        assertTrue(oneWay["b"].isNullOrEmpty())

        // A failing edit reports the problem; caller keeps the old map.
        assertEquals(
            Relations.Problem.SELF,
            failed(
                Relations.edit(
                    edges, old, old.copy(toKey = "a"),
                    fromName = "A"
                ) { pairId() }
            )
        )
    }

    @Test
    fun legacyStoredRelationLoadsAsOneWay() {
        // Pre-Batch-4 JSON had only k/n/kind/l: mode/inverse/pair absent.
        val edge = Relations.fromStored(
            fromKey = "a", toKey = "b", toName = "B",
            kind = "spouse", label = "",
            mode = null, inverseLabel = null, pairId = null
        )
        assertEquals(Relations.MODE_ONEWAY, edge.mode)
        assertEquals("", edge.inverseLabel)
        assertEquals("", edge.pairId)
        // Unknown/garbage mode also falls back to one-way, never crashes.
        assertEquals(
            Relations.MODE_ONEWAY,
            Relations.fromStored("a", "b", "B", null, null, "bogus", "", "")
                .mode
        )
        assertEquals(
            Relations.CUSTOM,
            Relations.fromStored("a", "b", "B", null, null, null, "", "").kind
        )
    }

    @Test
    fun layoutsAreDeterministicAndDistinct() {
        val keys = listOf("c", "a", "b", "d", "e")
        val ring1 = Relations.circularLayout(keys)
        val ring2 = Relations.circularLayout(keys.reversed())
        assertEquals(ring1, ring2)
        assertEquals(keys.size, ring1.values.distinct().size)

        val edges = listOf(
            Relations.Edge("a", "b", "B", Relations.FAMILY),
            Relations.Edge("b", "c", "C", Relations.FAMILY),
            Relations.Edge("c", "d", "D", Relations.FAMILY)
        )
        val force1 = Relations.forceLayout(keys, edges)
        val force2 = Relations.forceLayout(keys.reversed(), edges.reversed())
        assertEquals(force1, force2)
        assertEquals(keys.size, force1.size)
        for (p in force1.values) {
            assertTrue(p.x.isFinite() && p.y.isFinite())
        }
        assertTrue(Relations.circularLayout(emptyList()).isEmpty())
        assertEquals(
            Relations.Point(0f, 0f),
            Relations.circularLayout(listOf("only")).getValue("only")
        )
    }

    @Test
    fun labelsForContactDescribeTheContactNotTheOtherPerson() {
        // Reciprocal wife/husband pair: each row shows its own role once.
        val pair = mapOf(
            "a" to listOf(
                Relations.Edge(
                    "a", "b", "B", Relations.WIFE,
                    mode = Relations.MODE_RECIPROCAL, pairId = "p1"
                )
            ),
            "b" to listOf(
                Relations.Edge(
                    "b", "a", "A", Relations.HUSBAND,
                    mode = Relations.MODE_RECIPROCAL, pairId = "p1"
                )
            )
        )
        assertEquals(
            listOf(Relations.WIFE to ""),
            Relations.labelsForContact(pair, "b")
        )
        assertEquals(
            listOf(Relations.HUSBAND to ""),
            Relations.labelsForContact(pair, "a")
        )
        // One-way incoming still describes the target; several relations
        // dedupe; a custom edge without reverse wording invents nothing.
        val mixed = mapOf(
            "a" to listOf(
                Relations.Edge("a", "b", "B", Relations.MOTHER),
                Relations.Edge(
                    "a", "c", "C", Relations.CUSTOM, label = "manager"
                )
            ),
            "d" to listOf(Relations.Edge("d", "b", "B", Relations.MOTHER))
        )
        assertEquals(
            listOf(Relations.MOTHER to ""),
            Relations.labelsForContact(mixed, "b")
        )
        assertEquals(
            listOf(Relations.CUSTOM to "manager"),
            Relations.labelsForContact(mixed, "c")
        )
        assertEquals(
            listOf(Relations.CHILD to ""),
            Relations.labelsForContact(mixed, "a")
        )
        assertTrue(Relations.labelsForContact(mixed, "nobody").isEmpty())
    }
}
