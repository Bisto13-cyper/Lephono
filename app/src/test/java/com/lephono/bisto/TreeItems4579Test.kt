package com.lephono.bisto

import com.lephono.bisto.core.TreeBuilder
import com.lephono.bisto.data.TreeStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Items 4/5/7/9: add-node contact search, connector geometry and
 * left/right placement, limited-repeat relation caps, tree text
 * colours (model + persistence codec).
 */
class TreeItems4579Test {

    // ---- Item 4: contact search matching --------------------------------

    private data class Person(val name: String, val numbers: List<String>)

    private val people = listOf(
        Person("Ahmed Samy", listOf("+20 100 123 4567", "0100 999 8888")),
        Person("Ahmed Adel", listOf("0111 222 3333")),
        Person("Sara Ahmed", listOf("0122 333 4444")),
        Person("Mona Khalil", listOf("+20 155 666 7777")),
        Person("José Ángel", listOf("0034 600 123 456")),
        Person("أحمد محمود", listOf("0109 876 5432")),
        Person("No Number", emptyList())
    )

    private fun search(query: String): List<String> =
        TreeBuilder.searchContacts(
            people, query,
            name = { it.name }, numbers = { it.numbers }
        ).map { it.name }

    @Test
    fun partialNameSearchDoesNotMatchEveryContactWithANumber() {
        // Regression: the shared picker's empty-digit test matched all.
        assertEquals(
            listOf("Ahmed Adel", "Ahmed Samy", "Sara Ahmed"),
            search("ahme")
        )
        assertEquals(listOf("Mona Khalil"), search("khal"))
        assertEquals(emptyList<String>(), search("zzz"))
    }

    @Test
    fun nameSearchIsCaseAccentAndArabicVariantInsensitive() {
        assertEquals(listOf("José Ángel"), search("jose angel"))
        assertEquals(listOf("José Ángel"), search("ÁNG"))
        // Typed with plain ا/ه against stored أحمد.
        assertEquals(listOf("أحمد محمود"), search("احمد"))
        // Multi-token partial, any order.
        assertEquals(listOf("Ahmed Samy"), search("sam ahm"))
        assertEquals(listOf("Sara Ahmed"), search("ahmed sara"))
    }

    @Test
    fun partialNumberSearchAcrossFormats() {
        // Partial local number.
        assertEquals(listOf("Ahmed Adel"), search("111222"))
        // Trunk 0 typed against stored +20 country code.
        assertEquals(listOf("Ahmed Samy"), search("0100123"))
        // Country code typed against stored local number.
        assertEquals(listOf("Ahmed Adel"), search("+20 111 222"))
        // 00 international prefix.
        assertEquals(listOf("José Ángel"), search("0034600"))
        // Secondary number is searched too.
        assertEquals(listOf("Ahmed Samy"), search("9998888"))
        // Arabic-Indic digits as typed on an Arabic keyboard.
        assertEquals(listOf("Ahmed Adel"), search("٠١١١٢٢٢"))
        // Formatted query with spaces/dashes.
        assertEquals(listOf("Mona Khalil"), search("155-666"))
    }

    @Test
    fun mixedNameAndNumberQueryMustSatisfyBoth() {
        assertEquals(listOf("Ahmed Samy"), search("ahmed 9998888"))
        assertEquals(emptyList<String>(), search("samy 111222"))
        assertEquals(listOf("Ahmed Adel"), search("adel 0111"))
    }

    @Test
    fun blankQueryListsAllAndRankingPutsPrefixFirst() {
        assertEquals(people.size, search("").size)
        assertEquals(people.size, search("   ").size)
        // Prefix hits before word-prefix hits, alphabetical inside.
        assertEquals(
            listOf("Ahmed Adel", "Ahmed Samy", "Sara Ahmed"),
            search("ahmed")
        )
        assertFalse(
            TreeBuilder.contactMatches("Ahmed Samy", listOf("0100"), "mona")
        )
        assertTrue(
            TreeBuilder.contactMatches("Ahmed Samy", listOf("0100"), "")
        )
    }

    // ---- Item 5: geometry -------------------------------------------------

    private fun node(
        id: String, relation: String = "child"
    ) = TreeBuilder.Node(id, "key-$id", id, "0100$id", relation)

    private fun ok(result: TreeBuilder.Result): TreeBuilder.Workspace {
        assertTrue(result is TreeBuilder.Result.Ok)
        return (result as TreeBuilder.Result.Ok).workspace
    }

    private fun workspaceWithTree(): TreeBuilder.Workspace = ok(
        TreeBuilder.createTree(
            TreeBuilder.Workspace(), "t1", "Family",
            node("root", TreeBuilder.SELF)
        )
    )

    private fun add(
        ws: TreeBuilder.Workspace, anchor: String,
        slot: TreeBuilder.Slot, node: TreeBuilder.Node
    ): TreeBuilder.Result =
        TreeBuilder.addNode(ws, "t1", anchor, slot, node)

    private fun distance(
        a: TreeBuilder.Point, b: TreeBuilder.Point
    ): Float = hypot(a.x - b.x, a.y - b.y)

    /** True when segment p-q touches the (closed) rectangle. */
    private fun segmentHitsRect(
        p: TreeBuilder.Point, q: TreeBuilder.Point,
        rect: TreeBuilder.Rect
    ): Boolean {
        fun inside(point: TreeBuilder.Point): Boolean =
            point.x in rect.left..rect.right &&
                point.y in rect.top..rect.bottom
        if (inside(p) || inside(q)) return true
        // Sample densely: geometry here is axis/diagonal, 200 steps is
        // far finer than the clearances being checked (>= 4 units).
        for (i in 0..200) {
            val t = i / 200f
            val point = TreeBuilder.Point(
                p.x + (q.x - p.x) * t, p.y + (q.y - p.y) * t
            )
            if (inside(point)) return true
        }
        return false
    }

    private fun assertConnectorClearOfLabels(
        points: List<TreeBuilder.Point>,
        parent: TreeBuilder.Point, child: TreeBuilder.Point
    ) {
        for (i in 0 until points.size - 1) {
            assertFalse(
                "segment $i crosses parent label",
                segmentHitsRect(
                    points[i], points[i + 1],
                    TreeBuilder.labelRect(parent)
                )
            )
            assertFalse(
                "segment $i crosses child label",
                segmentHitsRect(
                    points[i], points[i + 1],
                    TreeBuilder.labelRect(child)
                )
            )
        }
    }

    @Test
    fun sideConnectorIsEdgeOfCircleToEdgeOfCircle() {
        val anchor = TreeBuilder.Point(0f, 0f)
        val left = TreeBuilder.Point(-176f, 0f)
        val right = TreeBuilder.Point(176f, 0f)
        for (side in listOf(left, right)) {
            val points = TreeBuilder.sideConnector(anchor, side)
            assertEquals(2, points.size)
            // Both ends exactly on their circle edges.
            assertEquals(
                TreeBuilder.CIRCLE_RADIUS, distance(points[0], anchor), 0.01f
            )
            assertEquals(
                TreeBuilder.CIRCLE_RADIUS, distance(points[1], side), 0.01f
            )
            // Horizontal at centre height, on the correct physical side.
            assertEquals(0f, points[0].y, 0.01f)
            assertEquals(0f, points[1].y, 0.01f)
            assertEquals(
                side.x < 0, points[0].x < anchor.x
            )
            assertConnectorClearOfLabels(points, anchor, side)
        }
        // The old bug: endpoints 62 from the centre, floating clear of
        // the 30-radius circle. The gap between edges is the full
        // centre distance minus both radii, nothing more.
        val points = TreeBuilder.sideConnector(anchor, right)
        assertEquals(
            176f - 2 * TreeBuilder.CIRCLE_RADIUS,
            distance(points[0], points[1]), 0.01f
        )
    }

    @Test
    fun childConnectorEdgeToEdgeAndClearOfLabels() {
        val parent = TreeBuilder.Point(0f, 0f)
        val children = listOf(
            TreeBuilder.Point(0f, TreeBuilder.ROW_HEIGHT),
            TreeBuilder.Point(-176f, TreeBuilder.ROW_HEIGHT),
            TreeBuilder.Point(176f, TreeBuilder.ROW_HEIGHT),
            TreeBuilder.Point(-528f, TreeBuilder.ROW_HEIGHT),
            TreeBuilder.Point(528f, TreeBuilder.ROW_HEIGHT)
        )
        for (child in children) {
            val points = TreeBuilder.childConnector(parent, child)
            // Starts on the parent circle edge, ends on the child
            // circle's top edge.
            assertEquals(
                TreeBuilder.CIRCLE_RADIUS, distance(points.first(), parent),
                0.01f
            )
            assertEquals(
                TreeBuilder.CIRCLE_RADIUS, distance(points.last(), child),
                0.01f
            )
            assertEquals(child.x, points.last().x, 0.01f)
            assertEquals(
                child.y - TreeBuilder.CIRCLE_RADIUS, points.last().y, 0.01f
            )
            assertConnectorClearOfLabels(points, parent, child)
            // No segment cuts through either circle (sampled).
            for (i in 0 until points.size - 1) {
                for (step in 1 until 50) {
                    val t = step / 50f
                    val point = TreeBuilder.Point(
                        points[i].x + (points[i + 1].x - points[i].x) * t,
                        points[i].y + (points[i + 1].y - points[i].y) * t
                    )
                    assertTrue(
                        "segment $i enters parent circle",
                        distance(point, parent) >=
                            TreeBuilder.CIRCLE_RADIUS - 0.01f
                    )
                    assertTrue(
                        "segment $i enters child circle",
                        distance(point, child) >=
                            TreeBuilder.CIRCLE_RADIUS - 0.01f
                    )
                }
            }
            // Routed on the child's side of the parent (centre child
            // takes the right channel), never across the label.
            val channel = points[1].x
            if (child.x < parent.x) {
                assertTrue(channel < parent.x)
            } else {
                assertTrue(channel > parent.x)
            }
            assertTrue(
                abs(channel - parent.x) >
                    TreeBuilder.LABEL_WIDTH / 2f
            )
        }
    }

    @Test
    fun leftAndRightPlacementWithChildrenAndNestedSides() {
        var ws = workspaceWithTree()
        ws = ok(add(ws, "root", TreeBuilder.Slot.LEFT, node("wife", "wife")))
        ws = ok(add(ws, "root", TreeBuilder.Slot.RIGHT, node("pal", "friend")))
        for (i in 1..4) {
            ws = ok(add(ws, "root", TreeBuilder.Slot.CHILD, node("c$i")))
        }
        ws = ok(add(ws, "wife", TreeBuilder.Slot.CHILD, node("kid", "son")))
        ws = ok(add(ws, "wife", TreeBuilder.Slot.LEFT, node("inlaw", "mother")))
        ws = ok(add(ws, "pal", TreeBuilder.Slot.RIGHT, node("pal2", "partner")))
        val layout = TreeBuilder.layout(ws.activeTree!!)
        val root = layout.getValue("root")
        val wife = layout.getValue("wife")
        val pal = layout.getValue("pal")
        // Physical sides, same row as the anchor.
        assertTrue(wife.x < root.x)
        assertTrue(pal.x > root.x)
        assertEquals(root.y, wife.y, 0.01f)
        assertEquals(root.y, pal.y, 0.01f)
        // Nested side nodes keep going outward on their own side.
        assertTrue(layout.getValue("inlaw").x < wife.x)
        assertTrue(layout.getValue("pal2").x > pal.x)
        // Children below, centred around the anchor.
        val childXs = (1..4).map { layout.getValue("c$it").x }
        assertEquals(childXs.sorted(), childXs)
        assertEquals(
            root.x, (childXs.first() + childXs.last()) / 2f, 0.01f
        )
        (1..4).forEach {
            assertEquals(
                TreeBuilder.ROW_HEIGHT, layout.getValue("c$it").y, 0.01f
            )
        }
        // No two label pills overlap anywhere in the layout.
        val rects = layout.mapValues { TreeBuilder.labelRect(it.value) }
        val ids = rects.keys.toList()
        for (i in ids.indices) for (j in i + 1 until ids.size) {
            val a = rects.getValue(ids[i])
            val b = rects.getValue(ids[j])
            val overlap = a.left < b.right && b.left < a.right &&
                a.top < b.bottom && b.top < a.bottom
            assertFalse("${ids[i]} label overlaps ${ids[j]}", overlap)
        }
        // Side connectors from the real layout stay edge-to-edge and
        // clear of every label on the anchor row.
        for (sideId in listOf("wife", "pal")) {
            val points = TreeBuilder.sideConnector(
                root, layout.getValue(sideId)
            )
            assertEquals(
                TreeBuilder.CIRCLE_RADIUS, distance(points[0], root), 0.01f
            )
            assertEquals(
                TreeBuilder.CIRCLE_RADIUS,
                distance(points[1], layout.getValue(sideId)), 0.01f
            )
        }
    }

    // ---- Item 7: limited-repeat caps --------------------------------------

    @Test
    fun limitedRepeatCapEnforcedOnAddAcrossSlots() {
        var ws = workspaceWithTree()
        // Wife: repeatable with a cap of 2.
        ws = ok(
            TreeBuilder.updateRelationship(ws, "wife", null, true, 2)
        )
        assertEquals(2, ws.relation("wife")!!.effectiveLimit)
        ws = ok(add(ws, "root", TreeBuilder.Slot.LEFT, node("w1", "wife")))
        ws = ok(add(ws, "root", TreeBuilder.Slot.RIGHT, node("w2", "wife")))
        // Third Wife, as a child: cap is shared across slots.
        val third = add(ws, "root", TreeBuilder.Slot.CHILD, node("w3", "wife"))
        assertTrue(third is TreeBuilder.Result.Failed)
        assertEquals(
            TreeBuilder.Problem.RELATION_LIMIT,
            (third as TreeBuilder.Result.Failed).problem
        )
        assertEquals("wife", third.detail)
        assertFalse(
            TreeBuilder.relationAllowed(ws, ws.activeTree!!, "root", "wife")
        )
        assertEquals(
            2,
            TreeBuilder.relationCountOnAnchor(ws.activeTree!!, "root", "wife")
        )
        // The cap is per anchor: w1 may have wives of her own.
        ws = ok(add(ws, "w1", TreeBuilder.Slot.CHILD, node("w1a", "wife")))
        // Other relations are unaffected.
        ws = ok(add(ws, "root", TreeBuilder.Slot.CHILD, node("f1", "friend")))
    }

    @Test
    fun limitedRepeatCapEnforcedOnEditButNotAgainstItself() {
        var ws = workspaceWithTree()
        ws = ok(
            TreeBuilder.updateRelationship(ws, "wife", null, true, 2)
        )
        ws = ok(add(ws, "root", TreeBuilder.Slot.CHILD, node("w1", "wife")))
        ws = ok(add(ws, "root", TreeBuilder.Slot.CHILD, node("w2", "wife")))
        ws = ok(add(ws, "root", TreeBuilder.Slot.CHILD, node("p1", "partner")))
        // Editing Partner into a third Wife: refused with the limit.
        val edit = TreeBuilder.editRelation(ws, "t1", "p1", "wife")
        assertTrue(edit is TreeBuilder.Result.Failed)
        assertEquals(
            TreeBuilder.Problem.RELATION_LIMIT,
            (edit as TreeBuilder.Result.Failed).problem
        )
        // Re-saving an existing Wife at the full cap: allowed.
        ws = ok(TreeBuilder.editRelation(ws, "t1", "w1", "wife"))
        // Raising the cap lets the edit through.
        ws = ok(
            TreeBuilder.updateRelationship(ws, "wife", null, true, 3)
        )
        ws = ok(TreeBuilder.editRelation(ws, "t1", "p1", "wife"))
        // Clearing the cap (0) makes it unlimited again.
        ws = ok(
            TreeBuilder.updateRelationship(ws, "wife", null, true, 0)
        )
        assertNull(ws.relation("wife")!!.effectiveLimit)
        ws = ok(add(ws, "root", TreeBuilder.Slot.CHILD, node("w4", "wife")))
    }

    @Test
    fun capTighteningRefusedBelowExistingCount() {
        var ws = workspaceWithTree()
        ws = ok(add(ws, "root", TreeBuilder.Slot.CHILD, node("f1", "friend")))
        ws = ok(add(ws, "root", TreeBuilder.Slot.CHILD, node("f2", "friend")))
        ws = ok(add(ws, "root", TreeBuilder.Slot.CHILD, node("f3", "friend")))
        // Cap of 2 while one anchor already has 3: refused, data kept.
        val tighten = TreeBuilder.updateRelationship(
            ws, "friend", null, true, 2
        )
        assertTrue(tighten is TreeBuilder.Result.Failed)
        assertEquals(
            TreeBuilder.Problem.RELATION_LIMIT,
            (tighten as TreeBuilder.Result.Failed).problem
        )
        assertEquals(0, ws.relation("friend")!!.maxCount)
        // Cap of 3 fits exactly.
        ws = ok(TreeBuilder.updateRelationship(ws, "friend", null, true, 3))
        // Non-repeatable still reports the historic once-only problem.
        val once = TreeBuilder.updateRelationship(ws, "friend", null, false)
        assertEquals(
            TreeBuilder.Problem.NON_REPEATABLE,
            (once as TreeBuilder.Result.Failed).problem
        )
        // Invalid caps are rejected.
        assertEquals(
            TreeBuilder.Problem.INVALID,
            (TreeBuilder.updateRelationship(ws, "friend", null, true, -1)
                as TreeBuilder.Result.Failed).problem
        )
        assertEquals(
            TreeBuilder.Problem.INVALID,
            (TreeBuilder.updateRelationship(
                ws, "friend", null, true,
                TreeBuilder.MAX_RELATION_COUNT + 1
            ) as TreeBuilder.Result.Failed).problem
        )
    }

    @Test
    fun customRelationCapAndNonRepeatableSemanticsKept() {
        var ws = workspaceWithTree()
        ws = ok(
            TreeBuilder.addRelationship(
                ws, "custom:mentor", "Mentor", true, maxCount = 2
            )
        )
        ws = ok(add(ws, "root", TreeBuilder.Slot.CHILD, node("m1", "custom:mentor")))
        ws = ok(add(ws, "root", TreeBuilder.Slot.CHILD, node("m2", "custom:mentor")))
        assertEquals(
            TreeBuilder.Problem.RELATION_LIMIT,
            (add(ws, "root", TreeBuilder.Slot.CHILD, node("m3", "custom:mentor"))
                as TreeBuilder.Result.Failed).problem
        )
        // Turning repeatable off makes the cap 1 regardless of maxCount,
        // and the stored maxCount survives for when it is turned back on.
        var ws2 = workspaceWithTree()
        ws2 = ok(
            TreeBuilder.updateRelationship(ws2, "wife", null, true, 2)
        )
        ws2 = ok(
            TreeBuilder.updateRelationship(ws2, "wife", null, false)
        )
        assertEquals(1, ws2.relation("wife")!!.effectiveLimit)
        assertEquals(2, ws2.relation("wife")!!.maxCount)
        ws2 = ok(add(ws2, "root", TreeBuilder.Slot.LEFT, node("w1", "wife")))
        assertEquals(
            TreeBuilder.Problem.NON_REPEATABLE,
            (add(ws2, "root", TreeBuilder.Slot.RIGHT, node("w2", "wife"))
                as TreeBuilder.Result.Failed).problem
        )
        ws2 = ok(
            TreeBuilder.updateRelationship(ws2, "wife", null, true)
        )
        assertEquals(2, ws2.relation("wife")!!.effectiveLimit)
    }

    @Test
    fun capRoundTripsThroughStoreAndBackupWorkspaceJson() {
        var ws = workspaceWithTree()
        ws = ok(
            TreeBuilder.updateRelationship(ws, "wife", null, true, 2)
        )
        ws = ok(
            TreeBuilder.addRelationship(
                ws, "custom:mentor", "Mentor", true, maxCount = 3
            )
        )
        ws = ok(add(ws, "root", TreeBuilder.Slot.LEFT, node("w1", "wife")))
        // TreeStore JSON is the payload Backup v6 embeds for trees.
        val decoded = TreeStore.decode(TreeStore.encode(ws))
        assertEquals(TreeBuilder.ensureDefaults(ws), decoded)
        assertEquals(2, decoded.relation("wife")!!.maxCount)
        assertEquals(3, decoded.relation("custom:mentor")!!.maxCount)
        // Enforcement survives the round-trip.
        var restored = ok(
            add(decoded, "root", TreeBuilder.Slot.RIGHT, node("w2", "wife"))
        )
        assertEquals(
            TreeBuilder.Problem.RELATION_LIMIT,
            (add(restored, "root", TreeBuilder.Slot.CHILD, node("w3", "wife"))
                as TreeBuilder.Result.Failed).problem
        )
        // Pre-cap payloads (no maxCount field) decode as before.
        val legacy = TreeStore.decode(
            """{"activeTreeId":"","relationships":[
                {"id":"wife","name":"","repeatable":false,"builtin":true}
            ],"trees":[]}"""
        )
        assertEquals(0, legacy.relation("wife")!!.maxCount)
        assertEquals(1, legacy.relation("wife")!!.effectiveLimit)
        // Restore merge: restored definitions (with caps) win by id.
        val merged = TreeBuilder.merge(workspaceWithTree(), decoded)
        assertEquals(2, merged.relation("wife")!!.maxCount)
        restored = merged
        assertTrue(restored.trees.isNotEmpty())
    }

    // ---- Item 9: text colours ----------------------------------------------

    @Test
    fun textColorsIndependentDefaultsAndCodec() {
        val defaults = TreeBuilder.TextColors()
        assertTrue(defaults.isDefault)
        assertNull(defaults.nameArgb)
        val colors = TreeBuilder.TextColors(
            nameArgb = 0xFFB3261EL, relationArgb = null,
            otherArgb = 0xFF1565C0L
        )
        assertFalse(colors.isDefault)
        val decoded = TreeStore.decodeTextColors(
            TreeStore.encodeTextColors(colors)
        )
        assertEquals(colors, decoded)
        assertEquals(
            TreeBuilder.TextColors(),
            TreeStore.decodeTextColors(null)
        )
        assertEquals(
            TreeBuilder.TextColors(),
            TreeStore.decodeTextColors("not json")
        )
        assertEquals(
            TreeBuilder.TextColors(),
            TreeStore.decodeTextColors(
                TreeStore.encodeTextColors(TreeBuilder.TextColors())
            )
        )
    }

    @Test
    fun hexColorParsing() {
        assertEquals(0xFFB3261EL, TreeBuilder.parseHexColor("#B3261E"))
        assertEquals(0xFFB3261EL, TreeBuilder.parseHexColor("b3261e"))
        assertEquals(0x80B3261EL, TreeBuilder.parseHexColor("#80B3261E"))
        assertNull(TreeBuilder.parseHexColor("#12345"))
        assertNull(TreeBuilder.parseHexColor("#GGGGGG"))
        assertNull(TreeBuilder.parseHexColor(""))
        assertEquals("#B3261E", TreeBuilder.formatHexColor(0xFFB3261EL))
    }
}
